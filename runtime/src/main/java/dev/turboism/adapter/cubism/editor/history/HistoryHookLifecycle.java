package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
    private final String callbackKey;
    private final List<ClassFileTransformer> transformers;
    private final List<Target> targets;
    private final RestoreMode restoreMode;
    private final InlineFailureFormat inlineFailureFormat;
    private final Messages messages;

    private final AtomicBoolean installed = new AtomicBoolean(false);
    private final List<ClassFileTransformer> registeredTransformers = new ArrayList<>();
    private final List<Class<?>> transformedClasses = new ArrayList<>();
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
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation");
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.callbackKey = Objects.requireNonNull(callbackKey, "callbackKey");
        this.transformers = List.copyOf(Objects.requireNonNull(transformers, "transformers"));
        this.targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        this.restoreMode = Objects.requireNonNull(restoreMode, "restoreMode");
        this.inlineFailureFormat = Objects.requireNonNull(inlineFailureFormat, "inlineFailureFormat");
        this.messages = Objects.requireNonNull(messages, "messages");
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
        for (final ClassFileTransformer transformer : transformers) {
            instrumentation.addTransformer(transformer, true);
            registeredTransformers.add(transformer);
        }
        synchronized (transformedClasses) {
            transformedClasses.clear();
        }
        final List<Class<?>> loadedClasses = new ArrayList<>(targets.size());
        final List<StagedTarget> staged = new ArrayList<>(targets.size());
        for (final Target target : targets) {
            final String binaryName = target.ownerInternalName().replace('/', '.');
            try {
                final Class<?> loaded = HostClassCache.load(hostClassLoader, binaryName, false);
                if (loaded.getClassLoader() != hostClassLoader || !instrumentation.isModifiableClass(loaded)) {
                    throw new IllegalStateException(messages.targetNotModifiablePrefix() + binaryName);
                }
                synchronized (transformedClasses) {
                    transformedClasses.add(loaded);
                }
                loadedClasses.add(loaded);
                staged.add(new StagedTarget(
                        target, binaryName, target.transformationCount().getAsLong()));
            } catch (final ClassNotFoundException missing) {
                if (target.required()) {
                    throw new IllegalStateException(messages.retransformationFailedPrefix() + binaryName, missing);
                }
            } catch (final Exception failure) {
                throw new IllegalStateException(messages.retransformationFailedPrefix() + binaryName, failure);
            }
        }
        stagedTargets = List.copyOf(staged);
        return List.copyOf(loadedClasses);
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
        synchronized (transformedClasses) {
            snapshot = List.copyOf(transformedClasses);
            transformedClasses.clear();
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
