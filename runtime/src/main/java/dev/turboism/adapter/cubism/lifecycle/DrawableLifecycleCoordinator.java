package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.hook.DrawableHooks;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-owned lifecycle coordinator for ArtMesh authoring writes. */
public final class DrawableLifecycleCoordinator implements AutoCloseable {
    /** Opacity operation id. */
    public static final String OPACITY_OPERATION_ID = "cubism.model.art-mesh.set-opacity";
    /** Visibility operation id. */
    public static final String VISIBILITY_OPERATION_ID = "cubism.model.art-mesh.set-visible";
    /** Lock operation id. */
    public static final String LOCK_OPERATION_ID = "cubism.model.art-mesh.set-locked";
    /** Geometry operation id. */
    public static final String GEOMETRY_OPERATION_ID = "cubism.model.art-mesh.replace-geometry";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final LifecycleReentrancyGuard reentrancyGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Drawable lifecycle is not allowed: ");

    /** Creates a new {@code DrawableLifecycleCoordinator} instance. */
    public DrawableLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a new {@code DrawableLifecycleCoordinator} instance.
     *
     * @param executors the executors
     */
    public DrawableLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Drawable",
                executors,
                "Drawable lifecycle already belongs to another Runtime event broker.",
                "Cubism Drawable lifecycle hook failed safely: ",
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
     * Registers a plugin's ArtMesh hooks, replacing any earlier registration made under the same plugin
     * id and shutting down that plugin's pending callback queue before the new one is installed.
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
     * Runs the ArtMesh opacity write pipeline: intercept-capable hooks may rewrite the requested value
     * in registration order, the surviving value is passed to {@code nativeOperation}, and the
     * before/after values read back from the Drawable are published to observers asynchronously.
     *
     * <p>Non-finite interceptor results are ignored and logged; hook failures are logged and never
     * propagate to the caller. Runs on the calling host thread and refuses re-entry.
     *
     * @param drawable the ArtMesh being written
     * @param requested opacity requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalArgumentException when the effective opacity is not finite
     * @throws IllegalStateException when invoked from within another Drawable lifecycle operation
     */
    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    public void setOpacity(final Drawable drawable, final float requested, final Consumer<Float> nativeOperation) {
        reentrancyGuard.runGuarded(OPACITY_OPERATION_ID, () -> {
            float effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.Before.class)) {
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                final RuntimeEventBroker.TransformResult<Float> result = broker.publishRuntimeCancellableTransform(
                        DrawableOpacityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DrawableOpacityEvent.Before.Callback callback =
                                    DrawableOpacityEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DrawableOpacityEvent.Before) event).opacity());
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
                    final PluginHooks plugin = registration.plugin();
                    if (plugin.interceptAllowed()) {
                        for (DrawableHooks hook : plugin.entrypoints()) {
                            try {
                                final float transformed = hook.beforeSetDrawableOpacity(drawable, effective);
                                if (Float.isFinite(transformed)) effective = transformed;
                                else
                                    plugin.logger()
                                            .warn("Ignored non-finite beforeSetDrawableOpacity result for "
                                                    + OPACITY_OPERATION_ID);
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                registrations.logHookFailure(plugin, "beforeSetDrawableOpacity", failure);
                            }
                        }
                    }
                }
            }
            if (!Float.isFinite(effective)) throw new IllegalArgumentException("Drawable opacity must be finite.");
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.After.class);
            final float oldValue = legacy || hasOn ? drawable.getOpacity() : 0.0F;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final float newValue = drawable.getOpacity();
            if (broker != null) {
                final boolean emitOn = hasOn && Float.compare(oldValue, newValue) != 0;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Drawable detached = DetachedDrawable.capture(drawable, newValue);
                if (emitOn) {
                    broker.publishRuntime(new DrawableOpacityEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DrawableOpacityEvent.After(detached, newValue));
                }
                return;
            }
            publish(OPACITY_OPERATION_ID, hook -> {
                if (Float.compare(oldValue, newValue) != 0) hook.onDrawableOpacityChanged(drawable, oldValue, newValue);
                hook.afterSetDrawableOpacity(drawable, newValue);
            });
        });
    }

    /**
     * Runs the ArtMesh visibility write pipeline: interceptors may rewrite the requested flag, the
     * effective value is applied through {@code nativeOperation}, and the observed before/after state
     * is published to observers asynchronously. Hook failures are logged, not propagated.
     *
     * @param drawable the ArtMesh being written
     * @param requested visibility requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalStateException when invoked from within another Drawable lifecycle operation
     */
    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    public void setVisible(final Drawable drawable, final boolean requested, final Consumer<Boolean> nativeOperation) {
        reentrancyGuard.runGuarded(VISIBILITY_OPERATION_ID, () -> {
            boolean effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableVisibilityEvent.Before.class)) {
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                        DrawableVisibilityEvent.Before.class,
                        effective,
                        candidate -> {
                            final DrawableVisibilityEvent.Before.Callback callback =
                                    DrawableVisibilityEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DrawableVisibilityEvent.Before) event).visible(),
                        ignored -> true);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
                    final PluginHooks plugin = registration.plugin();
                    if (plugin.interceptAllowed()) {
                        for (DrawableHooks hook : plugin.entrypoints()) {
                            try {
                                effective = hook.beforeSetDrawableVisible(drawable, effective);
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                registrations.logHookFailure(plugin, "beforeSetDrawableVisible", failure);
                            }
                        }
                    }
                }
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DrawableVisibilityEvent.On.class);
            final boolean hasAfter =
                    LifecycleRegistrationSupport.isObserved(broker, DrawableVisibilityEvent.After.class);
            final boolean oldValue = legacy || hasOn ? drawable.visible() : false;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final boolean newValue = drawable.visible();
            if (broker != null) {
                final boolean emitOn = hasOn && oldValue != newValue;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                if (emitOn) {
                    broker.publishRuntime(new DrawableVisibilityEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DrawableVisibilityEvent.After(detached, newValue));
                }
                return;
            }
            publish(VISIBILITY_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDrawableVisibilityChanged(drawable, oldValue, newValue);
                hook.afterSetDrawableVisible(drawable, newValue);
            });
        });
    }

    /**
     * Runs the ArtMesh lock-flag write pipeline: interceptors may rewrite the requested flag, the
     * effective value is applied through {@code nativeOperation}, and the observed before/after state
     * is published to observers asynchronously. Hook failures are logged, not propagated.
     *
     * @param drawable the ArtMesh being written
     * @param requested lock state requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws IllegalStateException when invoked from within another Drawable lifecycle operation
     */
    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    public void setLocked(final Drawable drawable, final boolean requested, final Consumer<Boolean> nativeOperation) {
        reentrancyGuard.runGuarded(LOCK_OPERATION_ID, () -> {
            boolean effective = requested;
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableLockEvent.Before.class)) {
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                        DrawableLockEvent.Before.class,
                        effective,
                        candidate -> {
                            final DrawableLockEvent.Before.Callback callback =
                                    DrawableLockEvent.Before.openCallback(detached, requested, candidate);
                            return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                        },
                        event -> ((DrawableLockEvent.Before) event).locked(),
                        ignored -> true);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
                    final PluginHooks plugin = registration.plugin();
                    if (plugin.interceptAllowed()) {
                        for (DrawableHooks hook : plugin.entrypoints()) {
                            try {
                                effective = hook.beforeSetDrawableLocked(drawable, effective);
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                registrations.logHookFailure(plugin, "beforeSetDrawableLocked", failure);
                            }
                        }
                    }
                }
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DrawableLockEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, DrawableLockEvent.After.class);
            final boolean oldValue = legacy || hasOn ? drawable.locked() : false;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final boolean newValue = drawable.locked();
            if (broker != null) {
                final boolean emitOn = hasOn && oldValue != newValue;
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                if (emitOn) {
                    broker.publishRuntime(new DrawableLockEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DrawableLockEvent.After(detached, newValue));
                }
                return;
            }
            publish(LOCK_OPERATION_ID, hook -> {
                if (oldValue != newValue) hook.onDrawableLockChanged(drawable, oldValue, newValue);
                hook.afterSetDrawableLocked(drawable, newValue);
            });
        });
    }

    /**
     * Runs the ArtMesh geometry replacement pipeline. Interceptors may substitute the geometry but must
     * not return null; a null result aborts that hook (logged) and keeps the previous effective
     * geometry. Observers see the geometry actually read back from the Drawable after the write.
     *
     * @param drawable the ArtMesh being written
     * @param requested geometry requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective geometry
     * @throws NullPointerException when {@code requested} is null
     * @throws IllegalStateException when invoked from within another Drawable lifecycle operation
     */
    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    public void replaceGeometry(
            final Drawable drawable, final ArtMeshGeometry requested, final Consumer<ArtMeshGeometry> nativeOperation) {
        reentrancyGuard.runGuarded(GEOMETRY_OPERATION_ID, () -> {
            ArtMeshGeometry effective = Objects.requireNonNull(requested, "geometry");
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableGeometryEvent.Before.class)) {
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                final RuntimeEventBroker.TransformResult<ArtMeshGeometry> result =
                        broker.publishRuntimeCancellableTransform(
                                DrawableGeometryEvent.Before.class,
                                effective,
                                candidate -> {
                                    final DrawableGeometryEvent.Before.Callback callback =
                                            DrawableGeometryEvent.Before.openCallback(detached, requested, candidate);
                                    return LifecycleRegistrationSupport.transformCallback(
                                            callback::event, callback::close);
                                },
                                event -> ((DrawableGeometryEvent.Before) event).geometry(),
                                Objects::nonNull);
                if (result.isCancelled()) {
                    return;
                }
                effective = result.value();
            } else if (broker == null) {
                for (LifecycleRegistrationSupport.Registration<PluginHooks> registration :
                        registrations.registrations()) {
                    final PluginHooks plugin = registration.plugin();
                    if (plugin.interceptAllowed()) {
                        for (DrawableHooks hook : plugin.entrypoints()) {
                            try {
                                effective = Objects.requireNonNull(
                                        hook.beforeReplaceDrawableGeometry(drawable, effective),
                                        "beforeReplaceDrawableGeometry result");
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                registrations.logHookFailure(plugin, "beforeReplaceDrawableGeometry", failure);
                            }
                        }
                    }
                }
            }
            final boolean legacy = broker == null && registrations.hasRegistrations();
            final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, DrawableGeometryEvent.On.class);
            final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, DrawableGeometryEvent.After.class);
            final ArtMeshGeometry oldValue = legacy || hasOn ? drawable.geometry() : null;
            nativeOperation.accept(effective);
            if (!legacy && !hasOn && !hasAfter) {
                return;
            }
            final ArtMeshGeometry newValue = drawable.geometry();
            if (broker != null) {
                final boolean emitOn = hasOn && !oldValue.equals(newValue);
                if (!emitOn && !hasAfter) {
                    return;
                }
                final Drawable detached = DetachedDrawable.capture(drawable, drawable.getOpacity());
                if (emitOn) {
                    broker.publishRuntime(new DrawableGeometryEvent.On(detached, oldValue, newValue));
                }
                if (hasAfter) {
                    broker.publishRuntime(new DrawableGeometryEvent.After(detached, newValue));
                }
                return;
            }
            publish(GEOMETRY_OPERATION_ID, hook -> {
                if (!oldValue.equals(newValue)) hook.onDrawableGeometryChanged(drawable, oldValue, newValue);
                hook.afterReplaceDrawableGeometry(drawable, newValue);
            });
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    private void publish(final String operationId, final Consumer<DrawableHooks> call) {
        registrations.publishAsync(operationId, PluginHooks::observeAllowed, PluginHooks::entrypoints, call);
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    void publishObservedOpacity(final Drawable detached, final float oldValue, final float newValue) {
        if (!Float.isFinite(oldValue) || !Float.isFinite(newValue)) return;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = Float.compare(oldValue, newValue) != 0
                    && LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DrawableOpacityEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableOpacityEvent.After.class)) {
                broker.publishRuntime(new DrawableOpacityEvent.After(detached, newValue));
            }
            return;
        }
        publish(OPACITY_OPERATION_ID, hook -> {
            if (Float.compare(oldValue, newValue) != 0) hook.onDrawableOpacityChanged(detached, oldValue, newValue);
            hook.afterSetDrawableOpacity(detached, newValue);
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    void publishObservedVisible(final Drawable detached, final boolean oldValue, final boolean newValue) {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = oldValue != newValue
                    && LifecycleRegistrationSupport.isObserved(broker, DrawableVisibilityEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DrawableVisibilityEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableVisibilityEvent.After.class)) {
                broker.publishRuntime(new DrawableVisibilityEvent.After(detached, newValue));
            }
            return;
        }
        publish(VISIBILITY_OPERATION_ID, hook -> {
            if (oldValue != newValue) hook.onDrawableVisibilityChanged(detached, oldValue, newValue);
            hook.afterSetDrawableVisible(detached, newValue);
        });
    }

    @SuppressWarnings("deprecation") // Dispatches legacy DrawableHooks in standalone mode
    void publishObservedLocked(final Drawable detached, final boolean oldValue, final boolean newValue) {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn =
                    oldValue != newValue && LifecycleRegistrationSupport.isObserved(broker, DrawableLockEvent.On.class);
            if (hasOn) {
                broker.publishRuntime(new DrawableLockEvent.On(detached, oldValue, newValue));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, DrawableLockEvent.After.class)) {
                broker.publishRuntime(new DrawableLockEvent.After(detached, newValue));
            }
            return;
        }
        publish(LOCK_OPERATION_ID, hook -> {
            if (oldValue != newValue) hook.onDrawableLockChanged(detached, oldValue, newValue);
            hook.afterSetDrawableLocked(detached, newValue);
        });
    }

    /**
     * Blocks until every observer callback queued so far has finished. Intended for tests and shutdown
     * sequencing; it makes no guarantee about callbacks submitted after the call begins.
     */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        registrations.close();
    }

    /**
     * One plugin's participation in the ArtMesh lifecycle.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param entrypoints the plugin's ArtMesh hook implementations, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param interceptAllowed whether this plugin's {@code before*} hooks may rewrite requested values
     * @param observeAllowed whether this plugin receives asynchronous {@code after*}/{@code on*} callbacks
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings("deprecation") // Retains legacy DrawableHooks entrypoints for standalone compatibility
            List<? extends DrawableHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /**
         * Registers a plugin with both interception and observation permitted.
         *
         * @param descriptor identity of the owning plugin
         * @param entrypoints the plugin's ArtMesh hook implementations
         * @param logger sink for hook failures raised by this plugin
         */
        @SuppressWarnings("deprecation") // Retains legacy DrawableHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends DrawableHooks> entrypoints,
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
