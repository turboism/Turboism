package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.adapter.cubism.optimization.LoadedClassIndex;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ArtifactJarSession;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Package-private lifecycle helper unifying installation, {@link BatchRetransform} participation,
 * {@link HostSlotRegistry} slot ownership, transformer registration, idempotent close, and failure
 * suppression chaining for verified editor-history bytecode hook installers.
 *
 * <p>Intentionally package-private and free of any {@code org.objectweb.asm} references so the ASM
 * isolation boundary remains intact.</p>
 *
 * @param <R> loader-neutral callback receiver type published in {@link HostSlotRegistry}
 */
final class HistoryHookLifecycle<R> {

    record Target(String ownerInternalName, boolean required, LongSupplier transformationCount) {
        Target {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(transformationCount, "transformationCount");
        }
    }

    enum RestoreMode {
        /**
         * Filters modifiable classes and skips empty restoration sets; outside an active restore
         * batch invokes {@link Instrumentation#retransformClasses(Class[])} directly.
         */
        DIRECT_RETRANSFORM,

        /**
         * Filters modifiable classes and skips empty restoration sets; outside an active restore
         * batch invokes {@link BatchRetransform#retransformWithFallback(Instrumentation, java.util.Collection)}.
         */
        FILTERED_FALLBACK,

        /**
         * Passes the full transformed class snapshot directly to {@link BatchRetransform#restoreOrDefer}
         * or {@link BatchRetransform#retransformWithFallback} without prior modifiability or
         * non-empty filtering.
         */
        UNFILTERED_FALLBACK
    }

    enum InlineFailureFormat {
        FIRST_TARGET,
        JOINED_TARGETS
    }

    record Messages(
            String installationFailed,
            String slotAlreadyOwned,
            String targetNotModifiablePrefix,
            String retransformationFailedPrefix,
            String targetNotPatchedPrefix,
            String cleanupFailed) {
        Messages {
            Objects.requireNonNull(installationFailed, "installationFailed");
            Objects.requireNonNull(slotAlreadyOwned, "slotAlreadyOwned");
            Objects.requireNonNull(targetNotModifiablePrefix, "targetNotModifiablePrefix");
            Objects.requireNonNull(retransformationFailedPrefix, "retransformationFailedPrefix");
            Objects.requireNonNull(targetNotPatchedPrefix, "targetNotPatchedPrefix");
            Objects.requireNonNull(cleanupFailed, "cleanupFailed");
        }
    }

    private record StagedTarget(Target target, String binaryName, long beforeCount) {}

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final Path hostArtifact;
    private final String callbackKey;
    private final List<ClassFileTransformer> transformers;
    private final List<Target> targets;
    private final RestoreMode restoreMode;
    private final InlineFailureFormat inlineFailureFormat;
    private final Messages messages;

    private final AtomicBoolean installed = new AtomicBoolean(false);
    private final List<ClassFileTransformer> registeredTransformers = new ArrayList<>();
    private final List<Class<?>> transformedClasses = new ArrayList<>();
    private final Map<String, Target> lazyTargetsByInternal = new ConcurrentHashMap<>();
    private final Set<String> lazilyTransformedInternalNames = ConcurrentHashMap.newKeySet();
    private volatile Runnable lazyFailureCallback;
    private R publishedReceiver;
    private List<StagedTarget> stagedTargets = List.of();

    HistoryHookLifecycle(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final String callbackKey,
            final List<? extends ClassFileTransformer> transformers,
            final List<Target> targets,
            final RestoreMode restoreMode,
            final InlineFailureFormat inlineFailureFormat,
            final Messages messages) {
        this(
                instrumentation,
                hostClassLoader,
                null,
                callbackKey,
                transformers,
                targets,
                restoreMode,
                inlineFailureFormat,
                messages);
    }

    HistoryHookLifecycle(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path hostArtifact,
            final String callbackKey,
            final List<? extends ClassFileTransformer> transformers,
            final List<Target> targets,
            final RestoreMode restoreMode,
            final InlineFailureFormat inlineFailureFormat,
            final Messages messages) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.hostArtifact = hostArtifact;
        this.callbackKey = Objects.requireNonNull(callbackKey, "callbackKey");
        this.transformers = List.copyOf(Objects.requireNonNull(transformers, "transformers"));
        this.targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        this.restoreMode = Objects.requireNonNull(restoreMode, "restoreMode");
        this.inlineFailureFormat = Objects.requireNonNull(inlineFailureFormat, "inlineFailureFormat");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    void setLazyFailureCallback(final Runnable callback) {
        this.lazyFailureCallback = callback;
    }

    synchronized void install(final R receiver) throws Exception {
        Objects.requireNonNull(receiver, "receiver");
        if (!installed.compareAndSet(false, true)) {
            return;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException("Class retransformation is unavailable.");
        }
        try {
            BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                @Override
                public Instrumentation instrumentation() {
                    return instrumentation;
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    return HistoryHookLifecycle.this.prepareAndRegister(receiver);
                }

                @Override
                public void finishAfterRetransform() {
                    HistoryHookLifecycle.this.finishAfterRetransform();
                }

                @Override
                public void weave() {
                    HistoryHookLifecycle.this.weaveInline(receiver);
                }

                @Override
                public void resetAfterBatchRollback() {
                    HistoryHookLifecycle.this.close();
                }

                @Override
                public void setLazyFailureCallback(final Runnable callback) {
                    HistoryHookLifecycle.this.lazyFailureCallback = callback;
                }
            });
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            try {
                close();
            } catch (final Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            if (failure instanceof Exception exception) {
                throw exception;
            }
            throw new IllegalStateException(messages.installationFailed(), failure);
        }
    }

    private synchronized List<Class<?>> prepareAndRegister(final R receiver) {
        installed.set(true);
        if (HostSlotRegistry.putIfAbsent(callbackKey, receiver) != null) {
            throw new IllegalStateException(messages.slotAlreadyOwned());
        }
        publishedReceiver = receiver;
        registeredTransformers.clear();
        lazyTargetsByInternal.clear();
        lazilyTransformedInternalNames.clear();
        synchronized (transformedClasses) {
            transformedClasses.clear();
        }
        final LoadedClassIndex loadedIndex = LoadedClassIndex.snapshot(instrumentation);
        boolean hasUnloadedTarget = false;
        for (final Target target : targets) {
            final String binaryName = target.ownerInternalName().replace('/', '.');
            if (findLoadedTarget(loadedIndex, binaryName) == null) {
                hasUnloadedTarget = true;
                break;
            }
        }
        for (final ClassFileTransformer transformer : transformers) {
            final ClassFileTransformer registered =
                    hasUnloadedTarget ? wrapForLazyVerification(transformer) : transformer;
            instrumentation.addTransformer(registered, true);
            registeredTransformers.add(registered);
        }
        final List<Class<?>> loadedClasses = new ArrayList<>(targets.size());
        final List<StagedTarget> staged = new ArrayList<>(targets.size());
        for (final Target target : targets) {
            final String binaryName = target.ownerInternalName().replace('/', '.');
            try {
                final Class<?> loaded = findLoadedTarget(loadedIndex, binaryName);
                if (loaded != null) {
                    if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                        throw new IllegalStateException(messages.targetNotModifiablePrefix() + binaryName);
                    }
                    synchronized (transformedClasses) {
                        transformedClasses.add(loaded);
                    }
                    loadedClasses.add(loaded);
                    staged.add(new StagedTarget(
                            target, binaryName, target.transformationCount().getAsLong()));
                } else {
                    if (!staticTargetExists(target.ownerInternalName())) {
                        if (target.required()) {
                            throw new IllegalStateException(
                                    messages.retransformationFailedPrefix() + binaryName,
                                    new ClassNotFoundException(binaryName));
                        }
                        continue;
                    }
                    lazyTargetsByInternal.put(target.ownerInternalName(), target);
                }
            } catch (final IllegalStateException failure) {
                throw failure;
            } catch (final Exception failure) {
                throw new IllegalStateException(messages.retransformationFailedPrefix() + binaryName, failure);
            }
        }
        stagedTargets = List.copyOf(staged);
        return List.copyOf(loadedClasses);
    }

    private Class<?> findLoadedTarget(final LoadedClassIndex loadedIndex, final String binaryName) {
        final List<Class<?>> onHostLoader = loadedIndex.select(List.of(binaryName), hostClassLoader);
        if (!onHostLoader.isEmpty()) {
            return onHostLoader.get(0);
        }
        for (final Class<?> candidate : loadedIndex.all()) {
            if (candidate != null && binaryName.equals(candidate.getName())) {
                return candidate;
            }
        }
        return null;
    }

    private boolean staticTargetExists(final String internalName) throws IOException {
        final String entryName = internalName + ".class";
        if (hostArtifact != null) {
            try (ArtifactJarSession.JarHandle handle = ArtifactJarSession.openJar(hostArtifact)) {
                return handle.jar().getJarEntry(entryName) != null;
            }
        }
        return hostClassLoader.getResource(entryName) != null;
    }

    private ClassFileTransformer wrapForLazyVerification(final ClassFileTransformer delegate) {
        if (delegate instanceof TargetedClassFileTransformer targeted) {
            return new TargetedLazyVerifyingTransformer(targeted);
        }
        return new LazyVerifyingTransformer(delegate);
    }

    private byte[] transformWithLazyVerification(
            final ClassFileTransformer delegate,
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer)
            throws IllegalClassFormatException {
        final Target lazyTarget = (classBeingRedefined == null && loader == hostClassLoader && className != null)
                ? lazyTargetsByInternal.get(className)
                : null;
        final boolean delegateOwnsTarget = lazyTarget != null
                && (transformers.size() == 1
                        || (delegate instanceof TargetedClassFileTransformer targeted
                                && targeted.targetInternalNames().contains(className)));
        if (!delegateOwnsTarget) {
            return delegate.transform(
                    module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }
        final long beforeCount = lazyTarget.transformationCount().getAsLong();
        final byte[] result;
        try {
            result = delegate.transform(
                    module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            handleLazyVerificationFailure();
            if (failure instanceof IllegalClassFormatException icfe) {
                throw icfe;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(
                    messages.retransformationFailedPrefix() + className.replace('/', '.'), failure);
        }
        if (result == null || lazyTarget.transformationCount().getAsLong() <= beforeCount) {
            handleLazyVerificationFailure();
            return null;
        }
        lazilyTransformedInternalNames.add(className);
        lazyTargetsByInternal.remove(className);
        return result;
    }

    private void handleLazyVerificationFailure() {
        final Runnable callback = lazyFailureCallback;
        try {
            close();
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
        if (callback != null) {
            callback.run();
        }
    }

    private class LazyVerifyingTransformer implements ClassFileTransformer {
        private final ClassFileTransformer delegate;

        private LazyVerifyingTransformer(final ClassFileTransformer delegate) {
            this.delegate = delegate;
        }

        @Override
        public byte[] transform(
                final Module module,
                final ClassLoader loader,
                final String className,
                final Class<?> classBeingRedefined,
                final ProtectionDomain protectionDomain,
                final byte[] classfileBuffer)
                throws IllegalClassFormatException {
            return transformWithLazyVerification(
                    delegate, module, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
        }
    }

    private final class TargetedLazyVerifyingTransformer extends LazyVerifyingTransformer
            implements TargetedClassFileTransformer {
        private final Set<String> targetNames;

        private TargetedLazyVerifyingTransformer(final TargetedClassFileTransformer delegate) {
            super(delegate);
            this.targetNames = delegate.targetInternalNames();
        }

        @Override
        public Set<String> targetInternalNames() {
            return targetNames;
        }
    }

    private synchronized void finishAfterRetransform() {
        for (final StagedTarget staged : stagedTargets) {
            if (staged.target().transformationCount().getAsLong() <= staged.beforeCount()) {
                throw new IllegalStateException(messages.targetNotPatchedPrefix() + staged.binaryName());
            }
        }
    }

    private synchronized void weaveInline(final R receiver) {
        final List<Class<?>> classesToRetransform = prepareAndRegister(receiver);
        try {
            if (!classesToRetransform.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, classesToRetransform);
            }
            finishAfterRetransform();
        } catch (final Exception failure) {
            throw new IllegalStateException(
                    messages.retransformationFailedPrefix() + formatInlineFailureTargets(), failure);
        }
    }

    private String formatInlineFailureTargets() {
        return switch (inlineFailureFormat) {
            case FIRST_TARGET ->
                stagedTargets.isEmpty() ? "" : stagedTargets.get(0).binaryName();
            case JOINED_TARGETS -> String.join(",", retransformedClassNames());
        };
    }

    synchronized boolean isInstalled() {
        return installed.get();
    }

    List<String> retransformedClassNames() {
        synchronized (transformedClasses) {
            if (transformedClasses.isEmpty()) {
                return List.of();
            }
            return transformedClasses.stream().map(Class::getName).toList();
        }
    }

    synchronized void close() {
        if (!installed.compareAndSet(true, false)) {
            return;
        }
        Throwable failure = null;
        for (final ClassFileTransformer transformer : registeredTransformers) {
            try {
                instrumentation.removeTransformer(transformer);
            } catch (final Throwable removalFailure) {
                FatalErrors.rethrowIfFatal(removalFailure);
                failure = appendFailure(failure, removalFailure);
            }
        }
        registeredTransformers.clear();
        if (publishedReceiver != null) {
            HostSlotRegistry.remove(callbackKey, publishedReceiver);
            publishedReceiver = null;
        }
        final List<Class<?>> snapshot;
        final Set<String> lazyInternalNames = Set.copyOf(lazilyTransformedInternalNames);
        lazyTargetsByInternal.clear();
        lazilyTransformedInternalNames.clear();
        synchronized (transformedClasses) {
            final Set<Class<?>> combined = new LinkedHashSet<>(transformedClasses);
            transformedClasses.clear();
            if (!lazyInternalNames.isEmpty()) {
                final List<String> lazyBinaryNames = lazyInternalNames.stream()
                        .map(name -> name.replace('/', '.'))
                        .toList();
                combined.addAll(
                        LoadedClassIndex.captureFresh(instrumentation).select(lazyBinaryNames, hostClassLoader));
            }
            snapshot = List.copyOf(combined);
        }
        stagedTargets = List.of();

        switch (restoreMode) {
            case DIRECT_RETRANSFORM -> {
                final List<Class<?>> toRestore = snapshot.stream()
                        .filter(instrumentation::isModifiableClass)
                        .toList();
                if (!toRestore.isEmpty()) {
                    if (failure == null && BatchRetransform.isRestoreBatchActive()) {
                        BatchRetransform.restoreOrDefer(
                                instrumentation,
                                toRestore,
                                null,
                                restorationFailure ->
                                        new IllegalStateException(messages.cleanupFailed(), restorationFailure));
                        return;
                    }
                    try {
                        instrumentation.retransformClasses(toRestore.toArray(Class<?>[]::new));
                    } catch (final Throwable restorationFailure) {
                        FatalErrors.rethrowIfFatal(restorationFailure);
                        failure = appendFailure(failure, restorationFailure);
                    }
                }
            }
            case FILTERED_FALLBACK -> {
                final List<Class<?>> toRestore = snapshot.stream()
                        .filter(instrumentation::isModifiableClass)
                        .toList();
                if (!toRestore.isEmpty()) {
                    if (failure == null && BatchRetransform.isRestoreBatchActive()) {
                        BatchRetransform.restoreOrDefer(
                                instrumentation,
                                toRestore,
                                null,
                                restorationFailure ->
                                        new IllegalStateException(messages.cleanupFailed(), restorationFailure));
                        return;
                    }
                    try {
                        BatchRetransform.retransformWithFallback(instrumentation, toRestore);
                    } catch (final Throwable restorationFailure) {
                        FatalErrors.rethrowIfFatal(restorationFailure);
                        failure = appendFailure(failure, restorationFailure);
                    }
                }
            }
            case UNFILTERED_FALLBACK -> {
                if (failure == null && BatchRetransform.isRestoreBatchActive()) {
                    BatchRetransform.restoreOrDefer(
                            instrumentation,
                            snapshot,
                            null,
                            restorationFailure ->
                                    new IllegalStateException(messages.cleanupFailed(), restorationFailure));
                    return;
                }
                try {
                    BatchRetransform.retransformWithFallback(instrumentation, snapshot);
                } catch (final Throwable restorationFailure) {
                    FatalErrors.rethrowIfFatal(restorationFailure);
                    failure = appendFailure(failure, restorationFailure);
                }
            }
        }
        if (failure != null) {
            throw new IllegalStateException(messages.cleanupFailed(), failure);
        }
    }

    private static Throwable appendFailure(final Throwable first, final Throwable next) {
        if (first == null) {
            return next;
        }
        if (first != next) {
            first.addSuppressed(next);
        }
        return first;
    }
}
