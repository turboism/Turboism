package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Shared install/restore/teardown lifecycle for selector- and profile-driven hook installers whose
 * targets load lazily and need no {@link WeaveSpec} digest attestation.
 *
 * <p>When installed inside an active {@link BatchRetransform} weave batch using
 * {@link #DEFAULT_RETRANSFORM}, this session's {@link BatchRetransform.Participant} advertises
 * {@link BatchRetransform.Participant#supportsParallelPrepare() supportsParallelPrepare() == true}
 * and runs transformer construction via {@link Builder#transformerFactory(Supplier)} plus target
 * internal-name resolution inside {@link BatchRetransform.Participant#prepareReadOnly()}. Any
 * supplier passed to {@link Builder#transformerFactory(Supplier)} must therefore be thread-safe
 * and read-only; bridge publication, transformer registration, and loaded-class collection remain
 * serial on the phase thread inside {@link BatchRetransform.Participant#prepareAndRegister()}.</p>
 */
public final class HookInstallSession implements AutoCloseable {

    /** Bootstrap contract type {@code RestorePolicy}. */
    public enum RestorePolicy {
        /** Removes transformers and uninstalls bridges without retransforming owners. */
        NONE,
        /**
         * Removes transformers once, retransforms loaded owners before uninstalling bridges, and
         * retains open state for retry if restoration fails.
         */
        RETRYABLE_BEFORE_BRIDGE_CLOSE,
        /** Removes transformers, retransforms loaded owners, and wraps restoration failures. */
        ALWAYS,
        /** Removes transformers, uninstalls bridges, and swallows non-fatal restoration failures. */
        BEST_EFFORT_AFTER_BRIDGE_UNINSTALL
    }

    /** Bootstrap contract type {@code LoadedRetransform}. */
    @FunctionalInterface
    public interface LoadedRetransform {
        /**
         * Executes {@code retransform}.
         *
         * @param instrumentation the instrumentation
         * @param loadedClasses the loadedClasses
         * @param targetClassNames the targetClassNames
         * @param hostClassLoader the hostClassLoader
         * @throws Exception if the operation fails
         */
        public void retransform(
                Instrumentation instrumentation,
                LoadedClassIndex loadedClasses,
                Collection<String> targetClassNames,
                ClassLoader hostClassLoader)
                throws Exception;
    }

    /** Constant {@code DEFAULT_RETRANSFORM}. */
    public static final LoadedRetransform DEFAULT_RETRANSFORM = (instrumentation, loaded, targets, loader) ->
            VerifiedHookInstallerSupport.retransformIfLoaded(instrumentation, loaded, targets, loader);

    private final Instrumentation instrumentation;
    private final ClassLoader hostClassLoader;
    private final LoadedClassIndex loadedClasses;
    private final Supplier<List<ClassFileTransformer>> transformerFactory;
    private final Collection<String> targetClassNames;
    private final Runnable installBridge;
    private final Runnable uninstallBridge;
    private final LoadedRetransform retransformOnInstall;
    private final Consumer<List<Class<?>>> afterRetransform;
    private final RestorePolicy restorePolicy;
    private final boolean useSnapshotOnRestore;
    private final String retransformUnavailableMessage;
    private final String installFailureMessage;
    private final String restoreFailureMessage;
    private final AtomicBoolean installed = new AtomicBoolean();
    private final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
    private List<Class<?>> stagedInstallTargets = List.of();
    private volatile PreparedWeave preparedWeave;
    private boolean transformersRemoved;

    private HookInstallSession(final Builder builder) {
        this.instrumentation = Objects.requireNonNull(builder.instrumentation, "instrumentation");
        this.hostClassLoader = Objects.requireNonNull(builder.hostClassLoader, "hostClassLoader");
        this.loadedClasses = builder.loadedClasses;
        this.transformerFactory = Objects.requireNonNull(builder.transformerFactory, "transformerFactory");
        this.targetClassNames =
                List.copyOf(new LinkedHashSet<>(Objects.requireNonNull(builder.targetClassNames, "targetClassNames")));
        this.installBridge = builder.installBridge != null ? builder.installBridge : () -> {};
        this.uninstallBridge = builder.uninstallBridge != null ? builder.uninstallBridge : () -> {};
        this.retransformOnInstall =
                builder.retransformOnInstall != null ? builder.retransformOnInstall : DEFAULT_RETRANSFORM;
        this.afterRetransform = builder.afterRetransform;
        this.restorePolicy = Objects.requireNonNull(builder.restorePolicy, "restorePolicy");
        this.useSnapshotOnRestore = builder.useSnapshotOnRestore;
        this.retransformUnavailableMessage =
                Objects.requireNonNull(builder.retransformUnavailableMessage, "retransformUnavailableMessage");
        this.installFailureMessage = builder.installFailureMessage;
        this.restoreFailureMessage = builder.restoreFailureMessage;
    }

    /**
     * Executes {@code builder}.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param targetClassNames the targetClassNames
     * @return the result
     */
    public static Builder builder(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Collection<String> targetClassNames) {
        return new Builder(instrumentation, hostClassLoader, targetClassNames);
    }

    /**
     * Installs bridges, registers transformers, and retransforms already-loaded owners, wrapping any
     * non-fatal failure in {@link IllegalStateException} when configured.
     */
    public void installWrapped() {
        try {
            install();
        } catch (Exception failure) {
            if (failure instanceof IllegalStateException ise
                    && installFailureMessage != null
                    && installFailureMessage.equals(ise.getMessage())) {
                throw ise;
            }
            throw new IllegalStateException(
                    Objects.requireNonNull(installFailureMessage, "installFailureMessage"), failure);
        }
    }

    /**
     * Installs bridges, registers transformers, and retransforms already-loaded owners, returning
     * {@code false} when retransformation is unavailable or installation fails.
     * @return the result
     */
    public boolean installQuietly() {
        if (!installed.compareAndSet(false, true)) {
            return true;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            return false;
        }
        try {
            runInstall();
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rollbackOnInstallFailure(failure);
            installed.set(false);
            return false;
        }
    }

    /**
     * Installs bridges, registers transformers, and retransforms already-loaded owners.
     *
     * @throws Exception when retransformation is unavailable or installation fails
     */
    public void install() throws Exception {
        if (!installed.compareAndSet(false, true)) {
            return;
        }
        if (!instrumentation.isRetransformClassesSupported()) {
            installed.set(false);
            throw new IllegalStateException(retransformUnavailableMessage);
        }
        try {
            runInstall();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rollbackOnInstallFailure(failure);
            if (failure instanceof Exception exception) {
                throw exception;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(
                    installFailureMessage != null ? installFailureMessage : "Hook installation failed", failure);
        }
    }

    private void runInstall() throws Exception {
        if (retransformOnInstall == DEFAULT_RETRANSFORM && BatchRetransform.isWeaveBatchActive()) {
            BatchRetransform.deferOrWeave(new BatchRetransform.Participant() {
                @Override
                public Instrumentation instrumentation() {
                    return instrumentation;
                }

                @Override
                public boolean supportsParallelPrepare() {
                    return true;
                }

                @Override
                public void prepareReadOnly() {
                    HookInstallSession.this.prepareReadOnlyForWeave();
                }

                @Override
                public List<Class<?>> prepareAndRegister() {
                    return HookInstallSession.this.prepareAndRegisterForWeave();
                }

                @Override
                public void finishAfterRetransform() {
                    HookInstallSession.this.finishAfterInstallRetransform();
                }

                @Override
                public void weave() throws Exception {
                    HookInstallSession.this.weaveInline();
                }

                @Override
                public void resetAfterBatchRollback() {
                    HookInstallSession.this.resetAfterBatchRollback();
                }
            });
            return;
        }
        installBridge.run();
        final List<ClassFileTransformer> built = transformerFactory.get();
        activeTransformers.clear();
        transformersRemoved = false;
        final Set<String> targetInternalNames = toInternalNames(targetClassNames);
        for (final ClassFileTransformer transformer : built) {
            activeTransformers.add(transformer);
            HookInstrumentation.addTargetedTransformer(instrumentation, transformer, true, targetInternalNames);
        }
        if (retransformOnInstall == DEFAULT_RETRANSFORM) {
            final List<Class<?>> targets = collectLoadedTargets(loadedClasses());
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
            if (afterRetransform != null) {
                afterRetransform.accept(targets);
            }
        } else {
            retransformOnInstall.retransform(instrumentation, loadedClasses(), targetClassNames, hostClassLoader);
        }
    }

    private void prepareReadOnlyForWeave() {
        final List<ClassFileTransformer> built = List.copyOf(transformerFactory.get());
        final Set<String> targetInternalNames = toInternalNames(targetClassNames);
        preparedWeave = new PreparedWeave(built, targetInternalNames);
    }

    private synchronized List<Class<?>> prepareAndRegisterForWeave() {
        installed.set(true);
        final PreparedWeave prepared = preparedWeave;
        preparedWeave = null;
        installBridge.run();
        final List<ClassFileTransformer> built = prepared != null ? prepared.transformers() : transformerFactory.get();
        final Set<String> targetInternalNames =
                prepared != null ? prepared.targetInternalNames() : toInternalNames(targetClassNames);
        activeTransformers.clear();
        transformersRemoved = false;
        for (final ClassFileTransformer transformer : built) {
            activeTransformers.add(transformer);
            HookInstrumentation.addTargetedTransformer(instrumentation, transformer, true, targetInternalNames);
        }
        final List<Class<?>> targets = collectLoadedTargets(loadedClasses());
        stagedInstallTargets = targets;
        return targets;
    }

    private synchronized void finishAfterInstallRetransform() {
        final List<Class<?>> targets = stagedInstallTargets;
        stagedInstallTargets = List.of();
        if (afterRetransform != null) {
            afterRetransform.accept(targets);
        }
    }

    private synchronized void weaveInline() throws Exception {
        try {
            final List<Class<?>> targets = prepareAndRegisterForWeave();
            if (!targets.isEmpty()) {
                BatchRetransform.retransformWithFallback(instrumentation, targets);
            }
            finishAfterInstallRetransform();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rollbackOnInstallFailure(failure);
            installed.set(false);
            if (failure instanceof Exception exception) {
                throw exception;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(
                    installFailureMessage != null ? installFailureMessage : "Hook installation failed", failure);
        }
    }

    private synchronized void resetAfterBatchRollback() {
        preparedWeave = null;
        close();
        stagedInstallTargets = List.of();
    }

    private List<Class<?>> collectLoadedTargets(final LoadedClassIndex index) {
        if (targetClassNames.isEmpty()) {
            return List.of();
        }
        final List<Class<?>> targets = new ArrayList<>();
        for (final Class<?> loaded : index.select(targetClassNames, hostClassLoader)) {
            if (instrumentation.isModifiableClass(loaded)) {
                targets.add(loaded);
            }
        }
        return targets.isEmpty() ? List.of() : List.copyOf(targets);
    }

    private static Set<String> toInternalNames(final Collection<String> binaryNames) {
        if (binaryNames.isEmpty()) {
            return Set.of();
        }
        final Set<String> internalNames = new LinkedHashSet<>(binaryNames.size());
        for (final String binaryName : binaryNames) {
            if (binaryName != null && !binaryName.isEmpty()) {
                internalNames.add(binaryName.replace('.', '/'));
            }
        }
        return internalNames;
    }

    private void rollbackOnInstallFailure(final Throwable failure) {
        try {
            close();
        } catch (Throwable cleanupFailure) {
            FatalErrors.rethrowIfFatal(cleanupFailure);
            failure.addSuppressed(cleanupFailure);
        }
    }

    @Override
    public synchronized void close() {
        preparedWeave = null;
        if (restorePolicy == RestorePolicy.RETRYABLE_BEFORE_BRIDGE_CLOSE) {
            closeRetryable();
            return;
        }
        if (!installed.compareAndSet(true, false)) {
            return;
        }
        removeActiveTransformers();
        switch (restorePolicy) {
            case NONE -> uninstallBridge.run();
            case ALWAYS -> {
                final List<Class<?>> targets = collectLoadedTargetsForRestore();
                BatchRetransform.restoreOrDefer(
                        instrumentation,
                        targets,
                        uninstallBridge,
                        failure -> new IllegalStateException(
                                restoreFailureMessage != null ? restoreFailureMessage : "Hook restoration failed",
                                failure));
            }
            case BEST_EFFORT_AFTER_BRIDGE_UNINSTALL -> {
                uninstallBridge.run();
                BatchRetransform.restoreBestEffortOrDefer(instrumentation, collectLoadedTargetsForRestore());
            }
            case RETRYABLE_BEFORE_BRIDGE_CLOSE -> throw new AssertionError();
        }
    }

    private void closeRetryable() {
        if (!installed.get()) {
            return;
        }
        if (!transformersRemoved) {
            removeActiveTransformers();
            transformersRemoved = true;
        }
        final List<Class<?>> targets = collectLoadedTargetsForRestore();
        BatchRetransform.restoreOrDefer(
                instrumentation,
                targets,
                () -> {
                    synchronized (HookInstallSession.this) {
                        uninstallBridge.run();
                        installed.set(false);
                    }
                },
                failure -> new IllegalStateException(
                        restoreFailureMessage != null ? restoreFailureMessage : "Hook restoration failed", failure));
    }

    private void removeActiveTransformers() {
        for (int index = activeTransformers.size() - 1; index >= 0; index--) {
            instrumentation.removeTransformer(activeTransformers.get(index));
        }
        activeTransformers.clear();
    }

    private List<Class<?>> collectLoadedTargetsForRestore() {
        final LoadedClassIndex index =
                useSnapshotOnRestore ? loadedClasses() : LoadedClassIndex.snapshot(instrumentation);
        return collectLoadedTargets(index);
    }

    private LoadedClassIndex loadedClasses() {
        return loadedClasses != null ? loadedClasses : LoadedClassIndex.snapshot(instrumentation);
    }

    private record PreparedWeave(List<ClassFileTransformer> transformers, Set<String> targetInternalNames) {}

    /** Bootstrap contract type {@code Builder}. */
    public static final class Builder {
        private final Instrumentation instrumentation;
        private final ClassLoader hostClassLoader;
        private final Collection<String> targetClassNames;
        private LoadedClassIndex loadedClasses;
        private Supplier<List<ClassFileTransformer>> transformerFactory;
        private Runnable installBridge;
        private Runnable uninstallBridge;
        private LoadedRetransform retransformOnInstall;
        private Consumer<List<Class<?>>> afterRetransform;
        private RestorePolicy restorePolicy = RestorePolicy.NONE;
        private boolean useSnapshotOnRestore;
        private String retransformUnavailableMessage = "Class retransformation is unavailable.";
        private String installFailureMessage;
        private String restoreFailureMessage;

        private Builder(
                final Instrumentation instrumentation,
                final ClassLoader hostClassLoader,
                final Collection<String> targetClassNames) {
            this.instrumentation = instrumentation;
            this.hostClassLoader = hostClassLoader;
            this.targetClassNames = targetClassNames;
        }

        /**
         * Executes {@code loadedClasses}.
         *
         * @param loadedClasses the loadedClasses
         * @return the result
         */
        public Builder loadedClasses(final LoadedClassIndex loadedClasses) {
            this.loadedClasses = loadedClasses;
            return this;
        }

        /**
         * Executes {@code transformer}.
         *
         * @param transformer the transformer
         * @return the result
         */
        public Builder transformer(final ClassFileTransformer transformer) {
            final List<ClassFileTransformer> fixed = List.of(Objects.requireNonNull(transformer, "transformer"));
            this.transformerFactory = () -> fixed;
            return this;
        }

        /**
         * Executes {@code transformers}.
         *
         * @param transformers the transformers
         * @return the result
         */
        public Builder transformers(final List<ClassFileTransformer> transformers) {
            final List<ClassFileTransformer> fixed = List.copyOf(Objects.requireNonNull(transformers, "transformers"));
            this.transformerFactory = () -> fixed;
            return this;
        }

        /**
         * Configures the supplier that constructs the {@link ClassFileTransformer} instances for
         * this session.
         *
         * <p><strong>Concurrency contract:</strong> when a {@link BatchRetransform} weave batch is
         * active with {@link #DEFAULT_RETRANSFORM}, {@link HookInstallSession} returns {@code true}
         * from {@link BatchRetransform.Participant#supportsParallelPrepare()} and invokes this
         * supplier concurrently on a phase worker thread during
         * {@link BatchRetransform.Participant#prepareReadOnly()}. Implementations must therefore be
         * thread-safe, strictly read-only (no bridge publication, instrumentation registration, or
         * mutation of shared state), and safe to re-invoke if a batch rollback replays the hook
         * inline.</p>
         *
         * @param transformerFactory thread-safe, read-only supplier of transformers to register
         * @return this builder
         */
        public Builder transformerFactory(final Supplier<List<ClassFileTransformer>> transformerFactory) {
            this.transformerFactory = transformerFactory;
            return this;
        }

        /**
         * Executes {@code bridge}.
         *
         * @param installBridge the installBridge
         * @param uninstallBridge the uninstallBridge
         * @return the result
         */
        public Builder bridge(final Runnable installBridge, final Runnable uninstallBridge) {
            this.installBridge = installBridge;
            this.uninstallBridge = uninstallBridge;
            return this;
        }

        /**
         * Executes {@code retransformOnInstall}.
         *
         * @param retransformOnInstall the retransformOnInstall
         * @return the result
         */
        public Builder retransformOnInstall(final LoadedRetransform retransformOnInstall) {
            this.retransformOnInstall = retransformOnInstall;
            return this;
        }

        /**
         * Executes {@code afterRetransform}.
         *
         * @param afterRetransform the afterRetransform
         * @return the result
         */
        public Builder afterRetransform(final Consumer<List<Class<?>>> afterRetransform) {
            this.afterRetransform = afterRetransform;
            return this;
        }

        /**
         * Executes {@code restorePolicy}.
         *
         * @param restorePolicy the restorePolicy
         * @return the result
         */
        public Builder restorePolicy(final RestorePolicy restorePolicy) {
            this.restorePolicy = restorePolicy;
            return this;
        }

        /**
         * Executes {@code useSnapshotOnRestore}.
         *
         * @return the result
         */
        public Builder useSnapshotOnRestore() {
            this.useSnapshotOnRestore = true;
            return this;
        }

        /**
         * Executes {@code retransformUnavailableMessage}.
         *
         * @param retransformUnavailableMessage the retransformUnavailableMessage
         * @return the result
         */
        public Builder retransformUnavailableMessage(final String retransformUnavailableMessage) {
            this.retransformUnavailableMessage = retransformUnavailableMessage;
            return this;
        }

        /**
         * Executes {@code installFailureMessage}.
         *
         * @param installFailureMessage the installFailureMessage
         * @return the result
         */
        public Builder installFailureMessage(final String installFailureMessage) {
            this.installFailureMessage = installFailureMessage;
            return this;
        }

        /**
         * Executes {@code restoreFailureMessage}.
         *
         * @param restoreFailureMessage the restoreFailureMessage
         * @return the result
         */
        public Builder restoreFailureMessage(final String restoreFailureMessage) {
            this.restoreFailureMessage = restoreFailureMessage;
            return this;
        }

        /**
         * Executes {@code build}.
         *
         * @return the result
         */
        public HookInstallSession build() {
            return new HookInstallSession(this);
        }
    }
}
