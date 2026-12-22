package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.hook.DeformerHooks;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-owned lifecycle coordinator for Warp and Rotation Deformer authoring writes. */
public final class DeformerLifecycleCoordinator implements AutoCloseable {
    public static final String OPACITY_OPERATION_ID = "cubism.model.deformer.set-opacity";
    public static final String VISIBILITY_OPERATION_ID = "cubism.model.deformer.set-visible";
    public static final String LOCK_OPERATION_ID = "cubism.model.deformer.set-locked";
    public static final String WARP_GRID_OPERATION_ID = "cubism.model.warp-deformer.replace-grid";
    public static final String ROTATION_ANGLE_OPERATION_ID = "cubism.model.rotation-deformer.set-base-angle";
    public static final String ROTATION_FORM_OPERATION_ID = "cubism.model.rotation-deformer.replace-form";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final ThreadLocal<Boolean> lifecycleActive = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<NativeInvocation> nativeInvocation = new ThreadLocal<>();

    public DeformerLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    public DeformerLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Deformer",
                executors,
                "Deformer lifecycle already belongs to another Runtime event broker.",
                "Cubism Deformer lifecycle hook failed safely: ",
                PluginHooks::descriptor,
                PluginHooks::logger,
                LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
    }

    /** Attaches the session event broker used by the preview plugin runtime. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
    }

    /**
     * Registers a plugin's Deformer hooks, replacing any registration previously made under the same
     * plugin id and shutting down that plugin's pending callback queue before the new one is installed.
     *
     * @param plugin descriptor, entrypoints and logger for the registering plugin
     * @throws NullPointerException when {@code plugin} is null
     */
    public void register(final PluginHooks plugin) {
        registrations.register(plugin);
    }

    void register(final Object token, final PluginHooks plugin) {
        registrations.register(token, plugin);
    }

    /**
     * Removes every registration owned by the given plugin id and shuts down its callback queue, so no
     * further observer callbacks are delivered for it. Unknown ids are ignored.
     *
     * @param pluginId id of the plugin to detach
     * @throws NullPointerException when {@code pluginId} is null
     * @throws IllegalArgumentException when {@code pluginId} is blank
     */
    public void unregister(final String pluginId) {
        registrations.unregister(pluginId);
    }

    void unregister(final String pluginId, final Object token) {
        registrations.unregister(pluginId, token);
    }

    /**
     * Runs the opacity write pipeline: intercept-capable hooks may rewrite the requested value in
     * registration order, the surviving value is handed to {@code nativeOperation}, and the actual
     * before/after values read back from the Deformer are published to observers asynchronously.
     *
     * <p>Non-finite values returned by an interceptor are ignored (and logged) rather than applied;
     * hook failures are logged and never propagate to the caller. Runs on the calling host thread and
     * refuses re-entry.
     *
     * @param deformer the Deformer being written
     * @param requested opacity requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalArgumentException when the effective opacity is not finite
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void setOpacity(final Deformer deformer, final float requested, final Consumer<Float> nativeOperation) {
        runGuarded(OPACITY_OPERATION_ID, () -> {
            float effective = requested;
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            final float transformed = hook.beforeSetDeformerOpacity(deformer, effective);
                            if (Float.isFinite(transformed)) effective = transformed;
                            else
                                plugin.logger()
                                        .warn("Ignored non-finite beforeSetDeformerOpacity result for "
                                                + OPACITY_OPERATION_ID);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeSetDeformerOpacity", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                effective = broker.publishRuntimeTransform(
                        DeformerOpacityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerOpacityEvent.Before.Callback callback =
                                    DeformerOpacityEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public DeformerOpacityEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((DeformerOpacityEvent.Before) event).opacity());
            }
            if (!Float.isFinite(effective)) throw new IllegalArgumentException("Deformer opacity must be finite.");
            final float oldValue = deformer.getOpacity();
            nativeOperation.accept(effective);
            final float newValue = deformer.getOpacity();
            publish(OPACITY_OPERATION_ID, hook -> {
                if (Float.compare(oldValue, newValue) != 0) hook.onDeformerOpacityChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerOpacity(deformer, newValue);
            });
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, newValue);
                if (Float.compare(oldValue, newValue) != 0) {
                    broker.publishRuntime(new DeformerOpacityEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new DeformerOpacityEvent.After(detached, newValue));
            }
        });
    }

    /**
     * Runs the visibility write pipeline: interceptors may rewrite the requested flag, the effective
     * value is applied through {@code nativeOperation}, and the observed before/after state is
     * published to observers asynchronously. Hook failures are logged, not propagated.
     *
     * @param deformer the Deformer being written
     * @param requested visibility requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void setVisible(final Deformer deformer, final boolean requested, final Consumer<Boolean> nativeOperation) {
        runGuarded(VISIBILITY_OPERATION_ID, () -> {
            boolean effective = requested;
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            effective = hook.beforeSetDeformerVisible(deformer, effective);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeSetDeformerVisible", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                effective = broker.publishRuntimeTransform(
                        DeformerVisibilityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerVisibilityEvent.Before.Callback callback =
                                    DeformerVisibilityEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public DeformerVisibilityEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((DeformerVisibilityEvent.Before) event).visible(),
                        ignored -> true);
            }
            final boolean oldValue = deformer.visible();
            nativeOperation.accept(effective);
            final boolean newValue = deformer.visible();
            publish(VISIBILITY_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDeformerVisibilityChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerVisible(deformer, newValue);
            });
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                if (oldValue != newValue) {
                    broker.publishRuntime(new DeformerVisibilityEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new DeformerVisibilityEvent.After(detached, newValue));
            }
        });
    }

    /**
     * Runs the lock-flag write pipeline: interceptors may rewrite the requested flag, the effective
     * value is applied through {@code nativeOperation}, and the observed before/after state is
     * published to observers asynchronously. Hook failures are logged, not propagated.
     *
     * @param deformer the Deformer being written
     * @param requested lock state requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void setLocked(final Deformer deformer, final boolean requested, final Consumer<Boolean> nativeOperation) {
        runGuarded(LOCK_OPERATION_ID, () -> {
            boolean effective = requested;
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            effective = hook.beforeSetDeformerLocked(deformer, effective);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeSetDeformerLocked", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                effective = broker.publishRuntimeTransform(
                        DeformerLockEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerLockEvent.Before.Callback callback =
                                    DeformerLockEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public DeformerLockEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((DeformerLockEvent.Before) event).locked(),
                        ignored -> true);
            }
            final boolean oldValue = deformer.locked();
            nativeOperation.accept(effective);
            final boolean newValue = deformer.locked();
            publish(LOCK_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDeformerLockChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerLocked(deformer, newValue);
            });
            if (broker != null) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                if (oldValue != newValue) {
                    broker.publishRuntime(new DeformerLockEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new DeformerLockEvent.After(detached, newValue));
            }
        });
    }

    /**
     * Runs the Warp Deformer grid replacement pipeline. Interceptors may substitute the grid but must
     * not return null; a null result aborts that hook (logged) and leaves the previous effective grid
     * in place. Observers see the grid actually read back from the Deformer after the write.
     *
     * @param deformer the Warp Deformer being written
     * @param requested grid requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective grid
     * @throws NullPointerException when {@code requested} is null
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void replaceGrid(
            final WarpDeformer deformer, final WarpGrid requested, final Consumer<WarpGrid> nativeOperation) {
        runGuarded(WARP_GRID_OPERATION_ID, () -> {
            WarpGrid effective = Objects.requireNonNull(requested, "grid");
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            effective = Objects.requireNonNull(
                                    hook.beforeReplaceWarpDeformerGrid(deformer, effective),
                                    "beforeReplaceWarpDeformerGrid result");
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeReplaceWarpDeformerGrid", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final WarpDeformer detached =
                        DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), deformer.grid());
                effective = broker.publishRuntimeTransform(
                        WarpDeformerGridEvent.Before.class,
                        effective,
                        candidate -> {
                            final WarpDeformerGridEvent.Before.Callback callback =
                                    WarpDeformerGridEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public WarpDeformerGridEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((WarpDeformerGridEvent.Before) event).grid(),
                        Objects::nonNull);
            }
            final WarpGrid oldValue = deformer.grid();
            nativeOperation.accept(effective);
            final WarpGrid newValue = deformer.grid();
            publish(WARP_GRID_OPERATION_ID, hook -> {
                if (!oldValue.equals(newValue)) hook.onWarpDeformerGridChanged(deformer, oldValue, newValue);
                hook.afterReplaceWarpDeformerGrid(deformer, newValue);
            });
            if (broker != null) {
                final WarpDeformer detached = DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), newValue);
                if (!oldValue.equals(newValue)) {
                    broker.publishRuntime(new WarpDeformerGridEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new WarpDeformerGridEvent.After(detached, newValue));
            }
        });
    }

    /**
     * Runs the Rotation Deformer base-angle write pipeline. Non-finite interceptor results are ignored
     * and logged; the effective angle must still be finite when the native write is reached.
     *
     * @param deformer the Rotation Deformer being written
     * @param requested base angle requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective angle
     * @throws IllegalArgumentException when the effective base angle is not finite
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void setBaseAngle(
            final RotationDeformer deformer, final float requested, final Consumer<Float> nativeOperation) {
        runGuarded(ROTATION_ANGLE_OPERATION_ID, () -> {
            float effective = requested;
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            final float transformed = hook.beforeSetRotationDeformerBaseAngle(deformer, effective);
                            if (Float.isFinite(transformed)) effective = transformed;
                            else
                                plugin.logger()
                                        .warn("Ignored non-finite beforeSetRotationDeformerBaseAngle result for "
                                                + ROTATION_ANGLE_OPERATION_ID);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeSetRotationDeformerBaseAngle", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), deformer.form());
                effective = broker.publishRuntimeTransform(
                        RotationDeformerBaseAngleEvent.Before.class,
                        effective,
                        candidate -> {
                            final RotationDeformerBaseAngleEvent.Before.Callback callback =
                                    RotationDeformerBaseAngleEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public RotationDeformerBaseAngleEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((RotationDeformerBaseAngleEvent.Before) event).angle());
            }
            if (!Float.isFinite(effective))
                throw new IllegalArgumentException("Rotation Deformer base angle must be finite.");
            final float oldValue = deformer.baseAngle();
            nativeOperation.accept(effective);
            final float newValue = deformer.baseAngle();
            publish(ROTATION_ANGLE_OPERATION_ID, hook -> {
                if (Float.compare(oldValue, newValue) != 0)
                    hook.onRotationDeformerBaseAngleChanged(deformer, oldValue, newValue);
                hook.afterSetRotationDeformerBaseAngle(deformer, newValue);
            });
            if (broker != null) {
                final RotationDeformer detached =
                        DetachedRotationDeformer.capture(deformer, deformer.getOpacity(), newValue, deformer.form());
                if (Float.compare(oldValue, newValue) != 0) {
                    broker.publishRuntime(new RotationDeformerBaseAngleEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new RotationDeformerBaseAngleEvent.After(detached, newValue));
            }
        });
    }

    /**
     * Runs the Rotation Deformer form replacement pipeline. Interceptors may substitute the form but
     * must not return null; a null result aborts that hook (logged) and keeps the previous effective
     * form. Observers see the form actually read back from the Deformer after the write.
     *
     * @param deformer the Rotation Deformer being written
     * @param requested form requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective form
     * @throws NullPointerException when {@code requested} is null
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    public void replaceForm(
            final RotationDeformer deformer,
            final RotationDeformerForm requested,
            final Consumer<RotationDeformerForm> nativeOperation) {
        runGuarded(ROTATION_FORM_OPERATION_ID, () -> {
            RotationDeformerForm effective = Objects.requireNonNull(requested, "form");
            for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
                final PluginHooks plugin = registration.plugin();
                if (plugin.interceptAllowed())
                    for (DeformerHooks hook : plugin.entrypoints()) {
                        try {
                            effective = Objects.requireNonNull(
                                    hook.beforeReplaceRotationDeformerForm(deformer, effective),
                                    "beforeReplaceRotationDeformerForm result");
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "beforeReplaceRotationDeformerForm", failure);
                        }
                    }
            }
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), deformer.form());
                effective = broker.publishRuntimeTransform(
                        RotationDeformerFormEvent.Before.class,
                        effective,
                        candidate -> {
                            final RotationDeformerFormEvent.Before.Callback callback =
                                    RotationDeformerFormEvent.Before.openCallback(detached, requested, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public RotationDeformerFormEvent.Before event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((RotationDeformerFormEvent.Before) event).form(),
                        Objects::nonNull);
            }
            final RotationDeformerForm oldValue = deformer.form();
            nativeOperation.accept(effective);
            final RotationDeformerForm newValue = deformer.form();
            publish(ROTATION_FORM_OPERATION_ID, hook -> {
                if (!oldValue.equals(newValue)) hook.onRotationDeformerFormChanged(deformer, oldValue, newValue);
                hook.afterReplaceRotationDeformerForm(deformer, newValue);
            });
            if (broker != null) {
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), newValue);
                if (!oldValue.equals(newValue)) {
                    broker.publishRuntime(new RotationDeformerFormEvent.On(detached, oldValue, newValue));
                }
                broker.publishRuntime(new RotationDeformerFormEvent.After(detached, newValue));
            }
        });
    }

    private void runGuarded(final String operationId, final Runnable operation) {
        if (lifecycleActive.get()) {
            throw new IllegalStateException("Recursive Cubism Deformer lifecycle is not allowed: " + operationId);
        }
        lifecycleActive.set(true);
        try {
            operation.run();
        } finally {
            lifecycleActive.remove();
        }
    }

    /** Returns whether any plugin hook or event subscriber can observe a native Deformer write. */
    boolean nativeWriteObservable() {
        if (!registrations.registrations().isEmpty()) {
            return true;
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        return broker != null
                && (broker.hasObserversFor(DeformerOpacityEvent.Before.class)
                        || broker.hasObserversFor(DeformerOpacityEvent.On.class)
                        || broker.hasObserversFor(DeformerOpacityEvent.After.class)
                        || broker.hasObserversFor(DeformerVisibilityEvent.Before.class)
                        || broker.hasObserversFor(DeformerVisibilityEvent.On.class)
                        || broker.hasObserversFor(DeformerVisibilityEvent.After.class)
                        || broker.hasObserversFor(DeformerLockEvent.Before.class)
                        || broker.hasObserversFor(DeformerLockEvent.On.class)
                        || broker.hasObserversFor(DeformerLockEvent.After.class)
                        || broker.hasObserversFor(RotationDeformerBaseAngleEvent.Before.class)
                        || broker.hasObserversFor(RotationDeformerBaseAngleEvent.On.class)
                        || broker.hasObserversFor(RotationDeformerBaseAngleEvent.After.class));
    }

    NativeInvocation beginNativeOpacity(final Deformer deformer, final float requested) {
        Objects.requireNonNull(deformer, "deformer");
        if (lifecycleActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedFloat(NativeKind.OPACITY, deformer, requested);
        }
        float effective = requested;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (plugin.interceptAllowed())
                for (DeformerHooks hook : plugin.entrypoints()) {
                    try {
                        final float transformed = hook.beforeSetDeformerOpacity(deformer, effective);
                        if (Float.isFinite(transformed)) effective = transformed;
                        else
                            plugin.logger()
                                    .warn("Ignored non-finite beforeSetDeformerOpacity result for "
                                            + OPACITY_OPERATION_ID);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "beforeSetDeformerOpacity", failure);
                    }
                }
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(DeformerOpacityEvent.Before.class)) {
            final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
            effective = broker.publishRuntimeTransform(
                    DeformerOpacityEvent.Before.class,
                    effective,
                    candidate -> {
                        final DeformerOpacityEvent.Before.Callback callback =
                                DeformerOpacityEvent.Before.openCallback(detached, requested, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public DeformerOpacityEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((DeformerOpacityEvent.Before) event).opacity());
        }
        if (!Float.isFinite(effective)) {
            effective = requested;
        }
        final NativeInvocation invocation =
                NativeInvocation.floatValue(NativeKind.OPACITY, deformer, effective, deformer.getOpacity());
        nativeInvocation.set(invocation);
        return invocation;
    }

    NativeInvocation beginNativeVisible(final Deformer deformer, final boolean requested) {
        Objects.requireNonNull(deformer, "deformer");
        if (lifecycleActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedFlag(NativeKind.VISIBLE, deformer, requested);
        }
        boolean effective = requested;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (plugin.interceptAllowed())
                for (DeformerHooks hook : plugin.entrypoints()) {
                    try {
                        effective = hook.beforeSetDeformerVisible(deformer, effective);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "beforeSetDeformerVisible", failure);
                    }
                }
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(DeformerVisibilityEvent.Before.class)) {
            final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
            effective = broker.publishRuntimeTransform(
                    DeformerVisibilityEvent.Before.class,
                    effective,
                    candidate -> {
                        final DeformerVisibilityEvent.Before.Callback callback =
                                DeformerVisibilityEvent.Before.openCallback(detached, requested, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public DeformerVisibilityEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((DeformerVisibilityEvent.Before) event).visible(),
                    ignored -> true);
        }
        final NativeInvocation invocation =
                NativeInvocation.flag(NativeKind.VISIBLE, deformer, effective, deformer.visible());
        nativeInvocation.set(invocation);
        return invocation;
    }

    NativeInvocation beginNativeLocked(final Deformer deformer, final boolean requested) {
        Objects.requireNonNull(deformer, "deformer");
        if (lifecycleActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedFlag(NativeKind.LOCKED, deformer, requested);
        }
        boolean effective = requested;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (plugin.interceptAllowed())
                for (DeformerHooks hook : plugin.entrypoints()) {
                    try {
                        effective = hook.beforeSetDeformerLocked(deformer, effective);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "beforeSetDeformerLocked", failure);
                    }
                }
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(DeformerLockEvent.Before.class)) {
            final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
            effective = broker.publishRuntimeTransform(
                    DeformerLockEvent.Before.class,
                    effective,
                    candidate -> {
                        final DeformerLockEvent.Before.Callback callback =
                                DeformerLockEvent.Before.openCallback(detached, requested, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public DeformerLockEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((DeformerLockEvent.Before) event).locked(),
                    ignored -> true);
        }
        final NativeInvocation invocation =
                NativeInvocation.flag(NativeKind.LOCKED, deformer, effective, deformer.locked());
        nativeInvocation.set(invocation);
        return invocation;
    }

    NativeInvocation beginNativeBaseAngle(final RotationDeformer deformer, final float requested) {
        Objects.requireNonNull(deformer, "deformer");
        if (lifecycleActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedFloat(NativeKind.BASE_ANGLE, deformer, requested);
        }
        float effective = requested;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (plugin.interceptAllowed())
                for (DeformerHooks hook : plugin.entrypoints()) {
                    try {
                        final float transformed = hook.beforeSetRotationDeformerBaseAngle(deformer, effective);
                        if (Float.isFinite(transformed)) effective = transformed;
                        else
                            plugin.logger()
                                    .warn("Ignored non-finite beforeSetRotationDeformerBaseAngle result for "
                                            + ROTATION_ANGLE_OPERATION_ID);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "beforeSetRotationDeformerBaseAngle", failure);
                    }
                }
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(RotationDeformerBaseAngleEvent.Before.class)) {
            final RotationDeformer detached = DetachedRotationDeformer.capture(
                    deformer, deformer.getOpacity(), deformer.baseAngle(), deformer.form());
            effective = broker.publishRuntimeTransform(
                    RotationDeformerBaseAngleEvent.Before.class,
                    effective,
                    candidate -> {
                        final RotationDeformerBaseAngleEvent.Before.Callback callback =
                                RotationDeformerBaseAngleEvent.Before.openCallback(detached, requested, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public RotationDeformerBaseAngleEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((RotationDeformerBaseAngleEvent.Before) event).angle());
        }
        if (!Float.isFinite(effective)) {
            effective = requested;
        }
        final NativeInvocation invocation =
                NativeInvocation.floatValue(NativeKind.BASE_ANGLE, deformer, effective, deformer.baseAngle());
        nativeInvocation.set(invocation);
        return invocation;
    }

    @SuppressWarnings("ReferenceEquality")
    void completeNative(final NativeInvocation invocation, final boolean succeeded) {
        if (invocation.correlated()) {
            return;
        }
        if (nativeInvocation.get() != invocation) {
            return;
        }
        nativeInvocation.remove();
        if (!succeeded) {
            return;
        }
        final Deformer deformer = invocation.deformer();
        final RuntimeEventBroker broker = registrations.eventBroker();
        switch (invocation.kind()) {
            case OPACITY -> {
                final float oldValue = invocation.oldFloat();
                final float newValue = deformer.getOpacity();
                publish(OPACITY_OPERATION_ID, hook -> {
                    if (Float.compare(oldValue, newValue) != 0)
                        hook.onDeformerOpacityChanged(deformer, oldValue, newValue);
                    hook.afterSetDeformerOpacity(deformer, newValue);
                });
                if (broker != null) {
                    final Deformer detached = DetachedDeformer.capture(deformer, newValue);
                    if (Float.compare(oldValue, newValue) != 0) {
                        broker.publishRuntime(new DeformerOpacityEvent.On(detached, oldValue, newValue));
                    }
                    broker.publishRuntime(new DeformerOpacityEvent.After(detached, newValue));
                }
            }
            case VISIBLE -> {
                final boolean oldValue = invocation.oldFlag();
                final boolean newValue = deformer.visible();
                publish(VISIBILITY_OPERATION_ID, hook -> {
                    if (oldValue != newValue) hook.onDeformerVisibilityChanged(deformer, oldValue, newValue);
                    hook.afterSetDeformerVisible(deformer, newValue);
                });
                if (broker != null) {
                    final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                    if (oldValue != newValue) {
                        broker.publishRuntime(new DeformerVisibilityEvent.On(detached, oldValue, newValue));
                    }
                    broker.publishRuntime(new DeformerVisibilityEvent.After(detached, newValue));
                }
            }
            case LOCKED -> {
                final boolean oldValue = invocation.oldFlag();
                final boolean newValue = deformer.locked();
                publish(LOCK_OPERATION_ID, hook -> {
                    if (oldValue != newValue) hook.onDeformerLockChanged(deformer, oldValue, newValue);
                    hook.afterSetDeformerLocked(deformer, newValue);
                });
                if (broker != null) {
                    final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                    if (oldValue != newValue) {
                        broker.publishRuntime(new DeformerLockEvent.On(detached, oldValue, newValue));
                    }
                    broker.publishRuntime(new DeformerLockEvent.After(detached, newValue));
                }
            }
            case BASE_ANGLE -> {
                if (!(deformer instanceof RotationDeformer rotation)) {
                    return;
                }
                final float oldValue = invocation.oldFloat();
                final float newValue = rotation.baseAngle();
                publish(ROTATION_ANGLE_OPERATION_ID, hook -> {
                    if (Float.compare(oldValue, newValue) != 0)
                        hook.onRotationDeformerBaseAngleChanged(rotation, oldValue, newValue);
                    hook.afterSetRotationDeformerBaseAngle(rotation, newValue);
                });
                if (broker != null) {
                    final RotationDeformer detached = DetachedRotationDeformer.capture(
                            rotation, rotation.getOpacity(), newValue, rotation.form());
                    if (Float.compare(oldValue, newValue) != 0) {
                        broker.publishRuntime(new RotationDeformerBaseAngleEvent.On(detached, oldValue, newValue));
                    }
                    broker.publishRuntime(new RotationDeformerBaseAngleEvent.After(detached, newValue));
                }
            }
        }
    }

    enum NativeKind {
        OPACITY,
        VISIBLE,
        LOCKED,
        BASE_ANGLE
    }

    record NativeInvocation(
            NativeKind kind,
            Deformer deformer,
            float effectiveFloat,
            float oldFloat,
            boolean effectiveFlag,
            boolean oldFlag,
            boolean correlated) {
        static NativeInvocation floatValue(
                final NativeKind kind, final Deformer deformer, final float effective, final float oldValue) {
            return new NativeInvocation(kind, deformer, effective, oldValue, false, false, false);
        }

        static NativeInvocation correlatedFloat(final NativeKind kind, final Deformer deformer, final float requested) {
            return new NativeInvocation(kind, deformer, requested, requested, false, false, true);
        }

        static NativeInvocation flag(
                final NativeKind kind, final Deformer deformer, final boolean effective, final boolean oldValue) {
            return new NativeInvocation(kind, deformer, 0f, 0f, effective, oldValue, false);
        }

        static NativeInvocation correlatedFlag(
                final NativeKind kind, final Deformer deformer, final boolean requested) {
            return new NativeInvocation(kind, deformer, 0f, 0f, requested, requested, true);
        }
    }

    private void publish(final String operationId, final HookCall call) {
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            final List<? extends DeformerHooks> hooks = plugin.entrypoints();
            registrations.submit(registration, operationId, () -> {
                for (DeformerHooks hook : hooks) {
                    try {
                        call.invoke(hook);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, operationId, failure);
                    }
                }
            });
        }
    }

    /**
     * Blocks until every observer callback queued so far has finished. Intended for tests and for
     * shutdown sequencing; it makes no guarantee about callbacks submitted after the call begins.
     */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        registrations.close();
    }

    @FunctionalInterface
    private interface HookCall {
        void invoke(DeformerHooks hook);
    }

    /**
     * One plugin's participation in the Deformer lifecycle.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param entrypoints the plugin's Deformer hook implementations, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param interceptAllowed whether this plugin's {@code before*} hooks may rewrite requested values
     * @param observeAllowed whether this plugin receives asynchronous {@code after*}/{@code on*} callbacks
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            List<? extends DeformerHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /**
         * Registers a plugin with both interception and observation permitted.
         *
         * @param descriptor identity of the owning plugin
         * @param entrypoints the plugin's Deformer hook implementations
         * @param logger sink for hook failures raised by this plugin
         */
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends DeformerHooks> entrypoints,
                final PluginLogger logger) {
            this(descriptor, entrypoints, logger, true, true);
        }

        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
