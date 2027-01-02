package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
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
import dev.turboism.sdk.cubism.model.Point2;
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
public final class DeformerLifecycleCoordinator implements AutoCloseable, DeferredSemanticLifecycleScope.VetoGuarded {
    /** Opacity operation id. */
    public static final String OPACITY_OPERATION_ID = "cubism.model.deformer.set-opacity";
    /** Visibility operation id. */
    public static final String VISIBILITY_OPERATION_ID = "cubism.model.deformer.set-visible";
    /** Lock operation id. */
    public static final String LOCK_OPERATION_ID = "cubism.model.deformer.set-locked";
    /** Warp grid operation id. */
    public static final String WARP_GRID_OPERATION_ID = "cubism.model.warp-deformer.replace-grid";
    /** Rotation angle operation id. */
    public static final String ROTATION_ANGLE_OPERATION_ID = "cubism.model.rotation-deformer.set-base-angle";
    /** Rotation form operation id. */
    public static final String ROTATION_FORM_OPERATION_ID = "cubism.model.rotation-deformer.replace-form";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final LifecycleReentrancyGuard reentrancyGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Deformer lifecycle is not allowed: ");

    /** Creates a new {@code DeformerLifecycleCoordinator} instance. */
    public DeformerLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a new {@code DeformerLifecycleCoordinator} instance.
     *
     * @param executors the executors
     */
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

    /**
     * Attaches the session event broker used by the preview plugin runtime.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
    }

    /** {@return whether any legacy plugin hooks are currently registered} */
    public boolean hasLegacyHooks() {
        return registrations.hasRegistrations();
    }

    /**
     * Registers a listener notified whenever legacy plugin hook registrations change.
     *
     * @param listener callback invoked after hook registrations are added, removed, or cleared
     */
    public void addLegacyHookChangeListener(final Runnable listener) {
        registrations.addRegistrationListener(listener);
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void setOpacity(final Deformer deformer, final float requested, final Consumer<Float> nativeOperation) {
        reentrancyGuard.runGuarded(OPACITY_OPERATION_ID, () -> {
            float effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerOpacityEvent.Before.class)) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                final RuntimeEventBroker.TransformResult<Float> result = broker.publishRuntimeCancellableTransform(
                        DeformerOpacityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerOpacityEvent.Before.Callback callback =
                                    DeformerOpacityEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DeformerOpacityEvent.Before) event).opacity());
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            if (!Float.isFinite(effective)) throw new IllegalArgumentException("Deformer opacity must be finite.");
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DeformerOpacityEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, DeformerOpacityEvent.After.class);
            final float oldValue = legacy || hasOn ? deformer.getOpacity() : 0.0F;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final float newValue = deformer.getOpacity();
            if (broker != null) {
                final boolean emitOn = hasOn && Float.compare(oldValue, newValue) != 0;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Deformer detached = DetachedDeformer.capture(deformer, newValue);
                if (emitOn) {
                    broker.publishRuntime(new DeformerOpacityEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DeformerOpacityEvent.After(detached, newValue));
                }
                return;
            }
            publish(OPACITY_OPERATION_ID, hook -> {
                if (Float.compare(oldValue, newValue) != 0) hook.onDeformerOpacityChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerOpacity(deformer, newValue);
            });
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void setVisible(final Deformer deformer, final boolean requested, final Consumer<Boolean> nativeOperation) {
        reentrancyGuard.runGuarded(VISIBILITY_OPERATION_ID, () -> {
            boolean effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerVisibilityEvent.Before.class)) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                        DeformerVisibilityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerVisibilityEvent.Before.Callback callback =
                                    DeformerVisibilityEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DeformerVisibilityEvent.Before) event).visible(),
                        ignored -> true);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DeformerVisibilityEvent.On.class);
            final boolean hasAfter =
                    LifecycleRegistrationSupport.isObserved(broker, DeformerVisibilityEvent.After.class);
            final boolean oldValue = legacy || hasOn ? deformer.visible() : false;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final boolean newValue = deformer.visible();
            if (broker != null) {
                final boolean emitOn = hasOn && oldValue != newValue;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                if (emitOn) {
                    broker.publishRuntime(new DeformerVisibilityEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DeformerVisibilityEvent.After(detached, newValue));
                }
                return;
            }
            publish(VISIBILITY_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDeformerVisibilityChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerVisible(deformer, newValue);
            });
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void setLocked(final Deformer deformer, final boolean requested, final Consumer<Boolean> nativeOperation) {
        reentrancyGuard.runGuarded(LOCK_OPERATION_ID, () -> {
            boolean effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerLockEvent.Before.class)) {
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                        DeformerLockEvent.Before.class,
                        effective,
                        candidate -> {
                            final DeformerLockEvent.Before.Callback callback =
                                    DeformerLockEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DeformerLockEvent.Before) event).locked(),
                        ignored -> true);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DeformerLockEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, DeformerLockEvent.After.class);
            final boolean oldValue = legacy || hasOn ? deformer.locked() : false;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final boolean newValue = deformer.locked();
            if (broker != null) {
                final boolean emitOn = hasOn && oldValue != newValue;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Deformer detached = DetachedDeformer.capture(deformer, deformer.getOpacity());
                if (emitOn) {
                    broker.publishRuntime(new DeformerLockEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DeformerLockEvent.After(detached, newValue));
                }
                return;
            }
            publish(LOCK_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDeformerLockChanged(deformer, oldValue, newValue);
                hook.afterSetDeformerLocked(deformer, newValue);
            });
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void replaceGrid(
            final WarpDeformer deformer, final WarpGrid requested, final Consumer<WarpGrid> nativeOperation) {
        reentrancyGuard.runGuarded(WARP_GRID_OPERATION_ID, () -> {
            WarpGrid effective = Objects.requireNonNull(requested, "grid");
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.Before.class)) {
                final WarpDeformer detached =
                        DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), deformer.grid());
                final RuntimeEventBroker.TransformResult<WarpGrid> result = broker.publishRuntimeCancellableTransform(
                        WarpDeformerGridEvent.Before.class,
                        effective,
                        candidate -> {
                            final WarpDeformerGridEvent.Before.Callback callback =
                                    WarpDeformerGridEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((WarpDeformerGridEvent.Before) event).grid(),
                        Objects::nonNull);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.After.class);
            final WarpGrid oldValue = legacy || hasOn ? deformer.grid() : null;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final WarpGrid newValue = deformer.grid();
            if (broker != null) {
                final boolean emitOn = hasOn && !oldValue.equals(newValue);
                if (!emitOn && !hasAfter) {
                    return;
                }
                final WarpDeformer detached = DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), newValue);
                if (emitOn) {
                    broker.publishRuntime(new WarpDeformerGridEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new WarpDeformerGridEvent.After(detached, newValue));
                }
                return;
            }
            publish(WARP_GRID_OPERATION_ID, hook -> {
                if (!oldValue.equals(newValue)) hook.onWarpDeformerGridChanged(deformer, oldValue, newValue);
                hook.afterReplaceWarpDeformerGrid(deformer, newValue);
            });
        });
    }

    /**
     * Runs the Warp Deformer current-keyform canvas-positions write pipeline through
     * {@link WarpDeformerGridEvent}. Interceptors may cancel or substitute the candidate grid; when
     * cancelled, this method returns cleanly without entering {@link DeferredSemanticLifecycleScope}
     * or invoking {@code nativeOperation}.
     *
     * @param deformer the Warp Deformer being written
     * @param requested canvas positions requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective canvas positions
     * @throws NullPointerException when {@code deformer}, {@code requested}, or {@code nativeOperation} is null
     * @throws IllegalStateException when invoked from within another Deformer lifecycle operation
     */
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void setCurrentKeyformCanvasPositions(
            final WarpDeformer deformer, final List<Point2> requested, final Consumer<List<Point2>> nativeOperation) {
        Objects.requireNonNull(deformer, "deformer");
        Objects.requireNonNull(requested, "canvasPositions");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        reentrancyGuard.runGuarded(WARP_GRID_OPERATION_ID, () -> {
            List<Point2> effective = List.copyOf(requested);
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.Before.class)) {
                final WarpGrid current = deformer.grid();
                final WarpGrid requestedGrid =
                        new WarpGrid(current.rows(), current.columns(), current.quadTransform(), effective);
                final WarpDeformer detached = DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), current);
                final RuntimeEventBroker.TransformResult<WarpGrid> result = broker.publishRuntimeCancellableTransform(
                        WarpDeformerGridEvent.Before.class,
                        requestedGrid,
                        candidate -> {
                            final WarpDeformerGridEvent.Before.Callback callback =
                                    WarpDeformerGridEvent.Before.openCallback(detached, requestedGrid, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((WarpDeformerGridEvent.Before) event).grid(),
                        Objects::nonNull);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value().controlPoints();
            } else if (broker == null && registrations.hasRegistrations()) {
                final WarpGrid current = deformer.grid();
                WarpGrid effectiveGrid =
                        new WarpGrid(current.rows(), current.columns(), current.quadTransform(), effective);
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
                    final PluginHooks plugin = registration.plugin();
                    if (plugin.interceptAllowed())
                        for (DeformerHooks hook : plugin.entrypoints()) {
                            try {
                                effectiveGrid = Objects.requireNonNull(
                                        hook.beforeReplaceWarpDeformerGrid(deformer, effectiveGrid),
                                        "beforeReplaceWarpDeformerGrid result");
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                registrations.logHookFailure(plugin, "beforeReplaceWarpDeformerGrid", failure);
                            }
                        }
                }
                effective = effectiveGrid.controlPoints();
            }
            final List<Point2> finalEffective = effective;
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        final boolean legacy = broker == null && registrations.hasRegistrations();
                        final boolean hasOn =
                                LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.On.class);
                        final boolean hasAfter =
                                LifecycleRegistrationSupport.isObserved(broker, WarpDeformerGridEvent.After.class);
                        final WarpGrid oldValue = legacy || hasOn ? deformer.grid() : null;
                        nativeOperation.accept(finalEffective);
                        if (!legacy && !hasOn && !hasAfter) {
                            return Boolean.TRUE;
                        }
                        final WarpGrid newValue = deformer.grid();
                        if (broker != null) {
                            final boolean emitOn = hasOn && !oldValue.equals(newValue);
                            if (!emitOn && !hasAfter) {
                                return Boolean.TRUE;
                            }
                            final WarpDeformer detached =
                                    DetachedWarpDeformer.capture(deformer, deformer.getOpacity(), newValue);
                            if (emitOn) {
                                broker.publishRuntime(new WarpDeformerGridEvent.On(detached, oldValue, newValue));
                            }
                            if (hasAfter) {
                                broker.publishRuntime(new WarpDeformerGridEvent.After(detached, newValue));
                            }
                            return Boolean.TRUE;
                        }
                        publish(WARP_GRID_OPERATION_ID, hook -> {
                            if (!oldValue.equals(newValue))
                                hook.onWarpDeformerGridChanged(deformer, oldValue, newValue);
                            hook.afterReplaceWarpDeformerGrid(deformer, newValue);
                        });
                        return Boolean.TRUE;
                    },
                    Boolean::booleanValue);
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void setBaseAngle(
            final RotationDeformer deformer, final float requested, final Consumer<Float> nativeOperation) {
        reentrancyGuard.runGuarded(ROTATION_ANGLE_OPERATION_ID, () -> {
            float effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, RotationDeformerBaseAngleEvent.Before.class)) {
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), deformer.form());
                final RuntimeEventBroker.TransformResult<Float> result = broker.publishRuntimeCancellableTransform(
                        RotationDeformerBaseAngleEvent.Before.class,
                        effective,
                        candidate -> {
                            final RotationDeformerBaseAngleEvent.Before.Callback callback =
                                    RotationDeformerBaseAngleEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((RotationDeformerBaseAngleEvent.Before) event).angle());
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            if (!Float.isFinite(effective))
                throw new IllegalArgumentException("Rotation Deformer base angle must be finite.");
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn =
                    LifecycleRegistrationSupport.isObserved(broker, RotationDeformerBaseAngleEvent.On.class);
            final boolean hasAfter =
                    LifecycleRegistrationSupport.isObserved(broker, RotationDeformerBaseAngleEvent.After.class);
            final float oldValue = legacy || hasOn ? deformer.baseAngle() : 0.0F;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final float newValue = deformer.baseAngle();
            if (broker != null) {
                final boolean emitOn = hasOn && Float.compare(oldValue, newValue) != 0;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final RotationDeformer detached =
                        DetachedRotationDeformer.capture(deformer, deformer.getOpacity(), newValue, deformer.form());
                if (emitOn) {
                    broker.publishRuntime(new RotationDeformerBaseAngleEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new RotationDeformerBaseAngleEvent.After(detached, newValue));
                }
                return;
            }
            publish(ROTATION_ANGLE_OPERATION_ID, hook -> {
                if (Float.compare(oldValue, newValue) != 0)
                    hook.onRotationDeformerBaseAngleChanged(deformer, oldValue, newValue);
                hook.afterSetRotationDeformerBaseAngle(deformer, newValue);
            });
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
    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    public void replaceForm(
            final RotationDeformer deformer,
            final RotationDeformerForm requested,
            final Consumer<RotationDeformerForm> nativeOperation) {
        reentrancyGuard.runGuarded(ROTATION_FORM_OPERATION_ID, () -> {
            RotationDeformerForm effective = Objects.requireNonNull(requested, "form");
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, RotationDeformerFormEvent.Before.class)) {
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), deformer.form());
                final RuntimeEventBroker.TransformResult<RotationDeformerForm> result =
                        broker.publishRuntimeCancellableTransform(
                                RotationDeformerFormEvent.Before.class,
                                effective,
                                candidate -> {
                                    final RotationDeformerFormEvent.Before.Callback callback =
                                            RotationDeformerFormEvent.Before.openCallback(
                                                    detached, requested, candidate);
                                    return LifecycleRegistrationSupport.transformCallback(
                                            callback::event, callback::close);
                                },
                                event -> ((RotationDeformerFormEvent.Before) event).form(),
                                Objects::nonNull);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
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
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, RotationDeformerFormEvent.On.class);
            final boolean hasAfter =
                    LifecycleRegistrationSupport.isObserved(broker, RotationDeformerFormEvent.After.class);
            final RotationDeformerForm oldValue = legacy || hasOn ? deformer.form() : null;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final RotationDeformerForm newValue = deformer.form();
            if (broker != null) {
                final boolean emitOn = hasOn && !oldValue.equals(newValue);
                if (!emitOn && !hasAfter) {
                    return;
                }
                final RotationDeformer detached = DetachedRotationDeformer.capture(
                        deformer, deformer.getOpacity(), deformer.baseAngle(), newValue);
                if (emitOn) {
                    broker.publishRuntime(new RotationDeformerFormEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new RotationDeformerFormEvent.After(detached, newValue));
                }
                return;
            }
            publish(ROTATION_FORM_OPERATION_ID, hook -> {
                if (!oldValue.equals(newValue)) hook.onRotationDeformerFormChanged(deformer, oldValue, newValue);
                hook.afterReplaceRotationDeformerForm(deformer, newValue);
            });
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    private void publish(final String operationId, final Consumer<DeformerHooks> call) {
        registrations.publishAsync(operationId, PluginHooks::observeAllowed, PluginHooks::entrypoints, call);
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    void publishObservedOpacity(final Deformer detached, final float oldValue, final float newValue) {
        if (!Float.isFinite(oldValue) || !Float.isFinite(newValue)) return;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = Float.compare(oldValue, newValue) != 0
                    && LifecycleRegistrationSupport.isObserved(broker, DeformerOpacityEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DeformerOpacityEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerOpacityEvent.After.class)) {
                broker.publishRuntime(new DeformerOpacityEvent.After(detached, newValue));
            }
            return;
        }
        publish(OPACITY_OPERATION_ID, hook -> {
            if (Float.compare(oldValue, newValue) != 0) hook.onDeformerOpacityChanged(detached, oldValue, newValue);
            hook.afterSetDeformerOpacity(detached, newValue);
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    void publishObservedVisible(final Deformer detached, final boolean oldValue, final boolean newValue) {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = oldValue != newValue
                    && LifecycleRegistrationSupport.isObserved(broker, DeformerVisibilityEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DeformerVisibilityEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerVisibilityEvent.After.class)) {
                broker.publishRuntime(new DeformerVisibilityEvent.After(detached, newValue));
            }
            return;
        }
        publish(VISIBILITY_OPERATION_ID, hook -> {
            if (oldValue != newValue) hook.onDeformerVisibilityChanged(detached, oldValue, newValue);
            hook.afterSetDeformerVisible(detached, newValue);
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    void publishObservedLocked(final Deformer detached, final boolean oldValue, final boolean newValue) {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn =
                    oldValue != newValue && LifecycleRegistrationSupport.isObserved(broker, DeformerLockEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DeformerLockEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DeformerLockEvent.After.class)) {
                broker.publishRuntime(new DeformerLockEvent.After(detached, newValue));
            }
            return;
        }
        publish(LOCK_OPERATION_ID, hook -> {
            if (oldValue != newValue) hook.onDeformerLockChanged(detached, oldValue, newValue);
            hook.afterSetDeformerLocked(detached, newValue);
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DeformerHooks in standalone mode
    void publishObservedBaseAngle(final RotationDeformer detached, final float oldValue, final float newValue) {
        if (!Float.isFinite(oldValue) || !Float.isFinite(newValue)) return;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = Float.compare(oldValue, newValue) != 0
                    && LifecycleRegistrationSupport.isObserved(broker, RotationDeformerBaseAngleEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new RotationDeformerBaseAngleEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, RotationDeformerBaseAngleEvent.After.class)) {
                broker.publishRuntime(new RotationDeformerBaseAngleEvent.After(detached, newValue));
            }
            return;
        }
        publish(ROTATION_ANGLE_OPERATION_ID, hook -> {
            if (Float.compare(oldValue, newValue) != 0) {
                hook.onRotationDeformerBaseAngleChanged(detached, oldValue, newValue);
            }
            hook.afterSetRotationDeformerBaseAngle(detached, newValue);
        });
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
            @SuppressWarnings("deprecation") // Retains legacy DeformerHooks entrypoints for standalone compatibility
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
        @SuppressWarnings("deprecation") // Retains legacy DeformerHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends DeformerHooks> entrypoints,
                final PluginLogger logger) {
            this(descriptor, entrypoints, logger, true, true);
        }

        /**
         * Creates a new {@code PluginHooks} instance.
         *
         * @param descriptor the descriptor
         * @param entrypoints the entrypoints
         * @param logger the logger
         * @param interceptAllowed whether intercept allowed is enabled
         * @param observeAllowed whether observe allowed is enabled
         */
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
