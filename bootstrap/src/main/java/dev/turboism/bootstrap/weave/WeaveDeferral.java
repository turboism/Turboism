package dev.turboism.bootstrap.weave;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Thread-scoped collection of hooks that bound their weave without performing it.
 *
 * <p>Bridge construction dominates host-resolved installation, because every hook resolves its own
 * host classes and member handles. That work is independent per hook, while the retransformation
 * that follows must stay sequential to keep hook order. A batch records the weave of each hook
 * bound inside it, so the phase weaves them afterwards in declaration order.</p>
 */
public final class WeaveDeferral {

    private static final ThreadLocal<Batch> CURRENT = new ThreadLocal<>();

    private WeaveDeferral() {}

    /**
     * Opens the batch of the calling thread without forbidding inline retransformation.
     *
     * @return the batch the caller closes when its binding pass ends
     */
    public static Batch begin() {
        return begin(false);
    }

    /**
     * Opens the batch of the calling thread.
     *
     * @param forbidDirectRetransform when {@code true}, direct {@code retransformClasses} calls on
     *     {@link HookInstrumentation} fail closed so {@code defersWeave() == true} contributors
     *     cannot bypass deferred weaving
     * @return the batch the caller closes when its binding pass ends
     */
    public static Batch begin(final boolean forbidDirectRetransform) {
        final Batch previous = CURRENT.get();
        final Batch batch = new Batch(previous, forbidDirectRetransform);
        CURRENT.set(batch);
        return batch;
    }

    /** @return the batch of the calling thread, or {@code null} when weaves run inline */
    public static Batch current() {
        return CURRENT.get();
    }

    /**
     * @return {@code true} when the calling thread is inside a concurrent/deferred bind pass that
     *     forbids direct {@code retransformClasses} calls
     */
    static boolean isDirectRetransformForbidden() {
        final Batch batch = CURRENT.get();
        return batch != null && batch.forbidDirectRetransform;
    }

    /**
     * Records one bound weave for the phase that owns this batch.
     *
     * @param weave the bound weave that has not run yet
     */
    public static void defer(final DeferredWeave weave) {
        open().weaves.add(weave);
    }

    /**
     * Records one bound verified install for the phase that owns this batch.
     *
     * @param hook the verified install that has not woven yet
     */
    static void defer(final VerifiedInstall<?> hook) {
        final Batch batch = open();
        batch.weaves.add(DeferredWeave.of(hook));
        batch.verified.add(hook);
    }

    private static Batch open() {
        final Batch batch = CURRENT.get();
        if (batch == null) {
            throw new IllegalStateException("weave deferral requires an open batch");
        }
        return batch;
    }

    /**
     * Runs a post-weave action immediately when no deferred weave is pending on this thread, or
     * queues it to run after deferred weaves complete.
     *
     * @param action post-weave callback that inspects woven target state
     */
    public static void afterWeave(final Runnable action) {
        final Batch batch = CURRENT.get();
        if (batch == null || batch.weaves.isEmpty()) {
            action.run();
            return;
        }
        batch.afterWeave.add(action);
    }

    /** The hooks one binding pass bound but did not weave. */
    public static final class Batch implements AutoCloseable {

        private final Batch previous;
        private final boolean forbidDirectRetransform;
        private final AutoCloseable runtimeSinkScope;
        private final List<DeferredWeave> weaves = new ArrayList<>();
        private final List<VerifiedInstall<?>> verified = new ArrayList<>();
        private final List<Runnable> afterWeave = new ArrayList<>();

        private Batch(final Batch previous, final boolean forbidDirectRetransform) {
            this.previous = previous;
            this.forbidDirectRetransform = forbidDirectRetransform;
            this.runtimeSinkScope = BatchRetransform.openWeaveSink(new BatchRetransform.WeaveSink() {
                @Override
                public void defer(final BatchRetransform.Participant participant) {
                    weaves.add(DeferredWeave.of(participant));
                }

                @Override
                public void afterWeave(final Runnable action) {
                    if (weaves.isEmpty()) {
                        action.run();
                    } else {
                        afterWeave.add(action);
                    }
                }
            });
        }

        /** @return the bound weaves in bind order, the view the phase schedules */
        public List<DeferredWeave> weaves() {
            return List.copyOf(weaves);
        }

        /** @return the verified installs in bind order, the typed view of {@link #weaves()} */
        public List<VerifiedInstall<?>> hooks() {
            return List.copyOf(verified);
        }

        /** @return queued post-weave callbacks in registration order */
        public List<Runnable> afterWeave() {
            return List.copyOf(afterWeave);
        }

        @Override
        public void close() {
            try {
                runtimeSinkScope.close();
            } catch (Exception ignored) {
                // Thread-local sink restoration never throws checked exceptions.
            }
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /**
     * Manages a {@link VerifiedInstall}'s {@link BridgeLayer} across eager and pure-lazy weaves.
     *
     * <p>For eager hooks (at least one already-loaded target class), the bridge is created and
     * installed strictly before transformer registration. For pure-lazy hooks (only
     * {@link WeaveTarget#onLoad} targets), bridge construction and installation are deferred until
     * the first runtime slot lookup triggers {@link #ensureLazyMaterialized()} via
     * {@link HostSlotRegistry#registerLazyInitializer(String, Runnable)}.</p>
     *
     * @param <T> the bound contract type
     */
    static final class LazyBridgeHandle<T> {

        private final String feature;
        private final BridgeFactory<T> factory;
        private final T contract;
        private final InstallContext context;
        private final Consumer<Throwable> lazyFailureHandler;
        private final Object lock = new Object();
        private final List<AutoCloseable> lazySlotInitializers = new CopyOnWriteArrayList<>();

        private volatile BridgeLayer bridge;
        private volatile boolean installed;
        private volatile boolean lazyMode;
        private volatile boolean lazyFailed;
        private volatile boolean closing;

        LazyBridgeHandle(
                final String feature,
                final BridgeFactory<T> factory,
                final T contract,
                final InstallContext context,
                final Consumer<Throwable> lazyFailureHandler) {
            this.feature = Objects.requireNonNull(feature, "feature");
            this.factory = Objects.requireNonNull(factory, "factory");
            this.contract = contract;
            this.context = Objects.requireNonNull(context, "context");
            this.lazyFailureHandler = Objects.requireNonNull(lazyFailureHandler, "lazyFailureHandler");
        }

        void enableLazyMode() {
            lazyMode = true;
        }

        boolean shouldCaptureLazySlots() {
            return lazyMode && !installed && !lazyFailed && !closing;
        }

        boolean isMaterialized() {
            return bridge != null;
        }

        void materializeAndInstallEagerly() throws Exception {
            final BridgeLayer created;
            synchronized (lock) {
                if (closing) {
                    throw new IllegalStateException(feature + " handle is already closed");
                }
                if (bridge == null) {
                    bridge = Objects.requireNonNull(
                            factory.create(contract, context), feature + " bridge factory returned null");
                }
                created = bridge;
            }
            if (!installed) {
                created.install();
                installed = true;
            }
        }

        void registerLazySlots(final Set<String> slotKeys) {
            if (slotKeys.isEmpty() || !shouldCaptureLazySlots()) {
                return;
            }
            for (final String key : slotKeys) {
                lazySlotInitializers.add(HostSlotRegistry.registerLazyInitializer(key, this::ensureLazyMaterialized));
            }
            if (!shouldCaptureLazySlots()) {
                clearLazySlotInitializers();
            }
        }

        void ensureLazyMaterialized() {
            if (installed || lazyFailed || closing) {
                return;
            }
            Throwable failureToReport = null;
            synchronized (lock) {
                if (installed || lazyFailed || closing) {
                    return;
                }
                try {
                    final BridgeLayer created = Objects.requireNonNull(
                            factory.create(contract, context), feature + " bridge factory returned null");
                    if (closing) {
                        closeQuietly(created);
                        return;
                    }
                    bridge = created;
                    created.install();
                    installed = true;
                    clearLazySlotInitializers();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    lazyFailed = true;
                    clearLazySlotInitializers();
                    final BridgeLayer partial = bridge;
                    bridge = null;
                    if (partial != null) {
                        closeQuietly(partial);
                    }
                    failureToReport = failure;
                }
            }
            if (failureToReport != null) {
                lazyFailureHandler.accept(failureToReport);
            }
        }

        void beginClose() {
            closing = true;
            clearLazySlotInitializers();
        }

        void clearLazySlotInitializers() {
            if (lazySlotInitializers.isEmpty()) {
                return;
            }
            final List<AutoCloseable> handles = new ArrayList<>(lazySlotInitializers);
            lazySlotInitializers.clear();
            for (final AutoCloseable handle : handles) {
                closeQuietly(handle);
            }
        }

        void closeIfMaterialized() throws Exception {
            final BridgeLayer toClose;
            synchronized (lock) {
                toClose = bridge;
                bridge = null;
                installed = false;
            }
            if (toClose != null) {
                toClose.close();
            }
        }

        void reset() {
            clearLazySlotInitializers();
            synchronized (lock) {
                bridge = null;
                installed = false;
                lazyMode = false;
                lazyFailed = false;
                closing = false;
            }
        }

        private static void closeQuietly(final AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
    }
}
