package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-owned lifecycle coordinator for the semantic Part opacity operation. */
public final class PartLifecycleCoordinator implements AutoCloseable {

    /** Operation id. */
    public static final String OPERATION_ID = "cubism.model.part.set-opacity";
    /** Name operation id. */
    public static final String NAME_OPERATION_ID = "cubism.model.part.set-name";
    /** Visibility operation id. */
    public static final String VISIBILITY_OPERATION_ID = "cubism.model.part.set-visible";
    /** Lock operation id. */
    public static final String LOCK_OPERATION_ID = "cubism.model.part.set-locked";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final LifecycleReentrancyGuard opacityGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Part opacity lifecycle is not allowed.");
    private final LifecycleReentrancyGuard nameGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Part name lifecycle is not allowed.");
    private final LifecycleReentrancyGuard visibilityGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Part visibility lifecycle is not allowed.");
    private final LifecycleReentrancyGuard lockGuard =
            new LifecycleReentrancyGuard("Recursive Cubism Part lock lifecycle is not allowed.");

    /** Creates a new {@code PartLifecycleCoordinator} instance. */
    public PartLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a new {@code PartLifecycleCoordinator} instance.
     *
     * @param executors the executors
     */
    public PartLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Part",
                executors,
                "Part lifecycle already belongs to another Runtime event broker.",
                "Cubism Part lifecycle hook failed safely: ",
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
     * Registers a plugin's Part hooks, replacing any earlier registration under the same plugin id and
     * shutting down that plugin's pending callback queue first.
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
     * Removes every registration owned by the given plugin id and shuts down its callback queue.
     * Unknown ids are ignored.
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
     * Runs the Part opacity write pipeline: interceptors may rewrite the requested value in
     * registration order, the surviving value is passed to {@code nativeOperation}, and the
     * before/after opacity read back from the Part is published to observers asynchronously.
     * Non-finite interceptor results are ignored and logged; hook failures never propagate.
     *
     * <p>Runs on the calling host thread and refuses re-entry from within another Part opacity write.
     *
     * @param part the Part being written
     * @param requestedOpacity opacity requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective opacity
     * @throws NullPointerException when {@code part} or {@code nativeOperation} is null
     * @throws IllegalArgumentException when the effective opacity is not finite
     * @throws IllegalStateException when invoked from within another Part opacity write on this thread
     */
    public void setOpacity(final Part part, final float requestedOpacity, final Consumer<Float> nativeOperation) {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        opacityGuard.runGuarded(() -> setOpacityGuarded(part, requestedOpacity, nativeOperation));
    }

    /**
     * Runs the Part rename pipeline: interceptors may substitute the name, and a null or blank result
     * aborts that hook (logged) leaving the previous effective name in place. The name read back from
     * the Part after the write is published to observers asynchronously.
     *
     * <p>Runs on the calling host thread and refuses re-entry from within another Part rename.
     *
     * @param part the Part being renamed
     * @param requestedName name requested by the caller, before interception; must not be blank
     * @param nativeOperation performs the actual Editor-side write with the effective name
     * @throws NullPointerException when {@code part}, {@code requestedName} or {@code nativeOperation}
     *     is null
     * @throws IllegalArgumentException when {@code requestedName} is blank
     * @throws IllegalStateException when invoked from within another Part rename on this thread
     */
    public void setName(final Part part, final String requestedName, final Consumer<String> nativeOperation) {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        nameGuard.runGuarded(() -> setNameGuarded(part, requestedName, nativeOperation));
    }

    /**
     * Runs the Part visibility write pipeline: interceptors may cancel or rewrite the requested
     * visibility value, the surviving value is passed to {@code nativeOperation}, and the
     * before/after visibility read back from the Part is published to observers asynchronously.
     *
     * @param part the Part being written
     * @param requestedVisible visibility requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective visibility
     */
    public void setVisible(final Part part, final boolean requestedVisible, final Consumer<Boolean> nativeOperation) {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        visibilityGuard.runGuarded(() -> setVisibleGuarded(part, requestedVisible, nativeOperation));
    }

    /**
     * Runs the Part lock-state write pipeline: interceptors may cancel or rewrite the requested
     * lock state, the surviving value is passed to {@code nativeOperation}, and the before/after
     * lock state read back from the Part is published to observers asynchronously.
     *
     * @param part the Part being written
     * @param requestedLocked lock state requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective lock state
     */
    public void setLocked(final Part part, final boolean requestedLocked, final Consumer<Boolean> nativeOperation) {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        lockGuard.runGuarded(() -> setLockedGuarded(part, requestedLocked, nativeOperation));
    }

    private void setOpacityGuarded(
            final Part part, final float requestedOpacity, final Consumer<Float> nativeOperation) {
        float effectiveOpacity = requestedOpacity;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (LifecycleRegistrationSupport.isObserved(broker, PartOpacityEvent.Before.class)) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            final RuntimeEventBroker.TransformResult<Float> result = broker.publishRuntimeCancellableTransform(
                    PartOpacityEvent.Before.class,
                    effectiveOpacity,
                    candidate -> {
                        final PartOpacityEvent.Before.Callback callback =
                                PartOpacityEvent.Before.openCallback(detached, requestedOpacity, candidate);
                        return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                    },
                    event -> ((PartOpacityEvent.Before) event).opacity());
            if (result.isCancelled()) {
                return;
            }
            effectiveOpacity = result.value();
        } else if (broker == null) {
            effectiveOpacity = dispatchLegacyBeforeOpacity(part, effectiveOpacity);
        }

        if (!Float.isFinite(effectiveOpacity)) {
            throw new IllegalArgumentException("Part opacity must be finite.");
        }
        final boolean legacy = broker == null && registrations.hasRegistrations();
        final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, PartOpacityEvent.On.class);
        final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, PartOpacityEvent.After.class);
        if (!legacy && !hasOn && !hasAfter) {
            nativeOperation.accept(effectiveOpacity);
            return;
        }
        final float oldOpacity = legacy || hasOn ? part.getOpacity() : 0.0F;
        nativeOperation.accept(effectiveOpacity);
        final float finalOpacity = part.getOpacity();
        publishCompletion(broker, part, oldOpacity, finalOpacity, hasOn, hasAfter);
    }

    private void setNameGuarded(final Part part, final String requestedName, final Consumer<String> nativeOperation) {
        String effectiveName = requireName(requestedName);
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (LifecycleRegistrationSupport.isObserved(broker, PartNameEvent.Before.class)) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            final RuntimeEventBroker.TransformResult<String> result = broker.publishRuntimeCancellableTransform(
                    PartNameEvent.Before.class,
                    effectiveName,
                    candidate -> {
                        final PartNameEvent.Before.Callback callback =
                                PartNameEvent.Before.openCallback(detached, requestedName, candidate);
                        return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                    },
                    event -> ((PartNameEvent.Before) event).name(),
                    value -> value != null && !value.isBlank());
            if (result.isCancelled()) {
                return;
            }
            effectiveName = result.value();
        } else if (broker == null) {
            effectiveName = dispatchLegacyBeforeName(part, effectiveName);
        }
        final boolean legacy = broker == null && registrations.hasRegistrations();
        final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, PartNameEvent.On.class);
        final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, PartNameEvent.After.class);
        if (!legacy && !hasOn && !hasAfter) {
            nativeOperation.accept(effectiveName);
            return;
        }
        final String oldName = legacy || hasOn ? part.name() : "";
        nativeOperation.accept(effectiveName);
        final String finalName = part.name();
        publishNameCompletion(broker, part, oldName, finalName, hasOn, hasAfter);
    }

    private void setVisibleGuarded(
            final Part part, final boolean requestedVisible, final Consumer<Boolean> nativeOperation) {
        boolean effectiveVisible = requestedVisible;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (LifecycleRegistrationSupport.isObserved(broker, PartVisibilityEvent.Before.class)) {
            final Part detached = DetachedPart.captureVisible(part, part.visible());
            final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                    PartVisibilityEvent.Before.class,
                    effectiveVisible,
                    candidate -> {
                        final PartVisibilityEvent.Before.Callback callback =
                                PartVisibilityEvent.Before.openCallback(detached, requestedVisible, candidate);
                        return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                    },
                    event -> ((PartVisibilityEvent.Before) event).visible(),
                    Objects::nonNull);
            if (result.isCancelled()) {
                return;
            }
            effectiveVisible = result.value();
        } else if (broker == null) {
            effectiveVisible = dispatchLegacyBeforeBoolean(part, effectiveVisible, false);
        }
        final boolean legacy = broker == null && registrations.hasRegistrations();
        final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, PartVisibilityEvent.On.class);
        final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, PartVisibilityEvent.After.class);
        if (!legacy && !hasOn && !hasAfter) {
            nativeOperation.accept(effectiveVisible);
            return;
        }
        final boolean oldVisible = legacy || hasOn ? part.visible() : false;
        nativeOperation.accept(effectiveVisible);
        final boolean finalVisible = part.visible();
        publishVisibilityCompletion(broker, part, oldVisible, finalVisible, hasOn, hasAfter);
    }

    private void setLockedGuarded(
            final Part part, final boolean requestedLocked, final Consumer<Boolean> nativeOperation) {
        boolean effectiveLocked = requestedLocked;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (LifecycleRegistrationSupport.isObserved(broker, PartLockEvent.Before.class)) {
            final Part detached = DetachedPart.captureLocked(part, part.locked());
            final RuntimeEventBroker.TransformResult<Boolean> result = broker.publishRuntimeCancellableTransform(
                    PartLockEvent.Before.class,
                    effectiveLocked,
                    candidate -> {
                        final PartLockEvent.Before.Callback callback =
                                PartLockEvent.Before.openCallback(detached, requestedLocked, candidate);
                        return LifecycleRegistrationSupport.transformCallback(callback::event, callback::close);
                    },
                    event -> ((PartLockEvent.Before) event).locked(),
                    Objects::nonNull);
            if (result.isCancelled()) {
                return;
            }
            effectiveLocked = result.value();
        } else if (broker == null) {
            effectiveLocked = dispatchLegacyBeforeBoolean(part, effectiveLocked, true);
        }
        final boolean legacy = broker == null && registrations.hasRegistrations();
        final boolean hasOn = LifecycleRegistrationSupport.isObserved(broker, PartLockEvent.On.class);
        final boolean hasAfter = LifecycleRegistrationSupport.isObserved(broker, PartLockEvent.After.class);
        if (!legacy && !hasOn && !hasAfter) {
            nativeOperation.accept(effectiveLocked);
            return;
        }
        final boolean oldLocked = legacy || hasOn ? part.locked() : false;
        nativeOperation.accept(effectiveLocked);
        final boolean finalLocked = part.locked();
        publishLockCompletion(broker, part, oldLocked, finalLocked, hasOn, hasAfter);
    }

    private void publishCompletion(
            final RuntimeEventBroker broker,
            final Part part,
            final float oldOpacity,
            final float finalOpacity,
            final boolean hasOn,
            final boolean hasAfter) {
        final boolean changed = Float.compare(oldOpacity, finalOpacity) != 0;
        if (broker != null) {
            final boolean emitOn = hasOn && changed;
            if (!emitOn && !hasAfter) {
                return;
            }
            final Part detached = DetachedPart.capture(part, part.name(), finalOpacity);
            if (emitOn) {
                broker.publishRuntime(new PartOpacityEvent.On(detached, oldOpacity, finalOpacity));
            }
            if (hasAfter) {
                broker.publishRuntime(new PartOpacityEvent.After(detached, finalOpacity));
            }
            return;
        }
        publishLegacyAsync(new LegacyOpacityEvent(part, oldOpacity, finalOpacity));
    }

    private void publishNameCompletion(
            final RuntimeEventBroker broker,
            final Part part,
            final String oldName,
            final String finalName,
            final boolean hasOn,
            final boolean hasAfter) {
        final boolean changed = !oldName.equals(finalName);
        if (broker != null) {
            final boolean emitOn = hasOn && changed;
            if (!emitOn && !hasAfter) {
                return;
            }
            final Part detached = DetachedPart.capture(part, finalName, part.getOpacity());
            if (emitOn) {
                broker.publishRuntime(new PartNameEvent.On(detached, oldName, finalName));
            }
            if (hasAfter) {
                broker.publishRuntime(new PartNameEvent.After(detached, finalName));
            }
            return;
        }
        publishLegacyAsync(new LegacyNameEvent(part, oldName, finalName));
    }

    private void publishVisibilityCompletion(
            final RuntimeEventBroker broker,
            final Part part,
            final boolean oldVisible,
            final boolean finalVisible,
            final boolean hasOn,
            final boolean hasAfter) {
        final boolean changed = oldVisible != finalVisible;
        if (broker != null) {
            final boolean emitOn = hasOn && changed;
            if (!emitOn && !hasAfter) {
                return;
            }
            final Part detached = DetachedPart.captureVisible(part, finalVisible);
            if (emitOn) {
                broker.publishRuntime(new PartVisibilityEvent.On(detached, oldVisible, finalVisible));
            }
            if (hasAfter) {
                broker.publishRuntime(new PartVisibilityEvent.After(detached, finalVisible));
            }
            return;
        }
        publishLegacyAsync(new LegacyVisibilityEvent(part, oldVisible, finalVisible));
    }

    private void publishLockCompletion(
            final RuntimeEventBroker broker,
            final Part part,
            final boolean oldLocked,
            final boolean finalLocked,
            final boolean hasOn,
            final boolean hasAfter) {
        final boolean changed = oldLocked != finalLocked;
        if (broker != null) {
            final boolean emitOn = hasOn && changed;
            if (!emitOn && !hasAfter) {
                return;
            }
            final Part detached = DetachedPart.captureLocked(part, finalLocked);
            if (emitOn) {
                broker.publishRuntime(new PartLockEvent.On(detached, oldLocked, finalLocked));
            }
            if (hasAfter) {
                broker.publishRuntime(new PartLockEvent.After(detached, finalLocked));
            }
            return;
        }
        publishLegacyAsync(new LegacyLockEvent(part, oldLocked, finalLocked));
    }

    void publishObservedOpacity(final Part detached, final float oldOpacity, final float finalOpacity) {
        if (!Float.isFinite(oldOpacity) || !Float.isFinite(finalOpacity)) return;
        final boolean changed = Float.compare(oldOpacity, finalOpacity) != 0;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (changed && LifecycleRegistrationSupport.isObserved(broker, PartOpacityEvent.On.class)) {
                broker.publishRuntime(new PartOpacityEvent.On(detached, oldOpacity, finalOpacity));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, PartOpacityEvent.After.class)) {
                broker.publishRuntime(new PartOpacityEvent.After(detached, finalOpacity));
            }
            return;
        }
        publishLegacyAsync(new LegacyOpacityEvent(detached, oldOpacity, finalOpacity));
    }

    void publishObservedName(final Part detached, final String oldName, final String finalName) {
        if (oldName == null || finalName == null || finalName.isBlank()) return;
        final boolean changed = !Objects.equals(oldName, finalName);
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (changed && LifecycleRegistrationSupport.isObserved(broker, PartNameEvent.On.class)) {
                broker.publishRuntime(new PartNameEvent.On(detached, oldName, finalName));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, PartNameEvent.After.class)) {
                broker.publishRuntime(new PartNameEvent.After(detached, finalName));
            }
            return;
        }
        publishLegacyAsync(new LegacyNameEvent(detached, oldName, finalName));
    }

    void publishObservedVisible(final Part detached, final boolean oldVisible, final boolean finalVisible) {
        final boolean changed = oldVisible != finalVisible;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (changed && LifecycleRegistrationSupport.isObserved(broker, PartVisibilityEvent.On.class)) {
                broker.publishRuntime(new PartVisibilityEvent.On(detached, oldVisible, finalVisible));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, PartVisibilityEvent.After.class)) {
                broker.publishRuntime(new PartVisibilityEvent.After(detached, finalVisible));
            }
            return;
        }
        publishLegacyAsync(new LegacyVisibilityEvent(detached, oldVisible, finalVisible));
    }

    void publishObservedLocked(final Part detached, final boolean oldLocked, final boolean finalLocked) {
        final boolean changed = oldLocked != finalLocked;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (changed && LifecycleRegistrationSupport.isObserved(broker, PartLockEvent.On.class)) {
                broker.publishRuntime(new PartLockEvent.On(detached, oldLocked, finalLocked));
            }
            if (LifecycleRegistrationSupport.isObserved(broker, PartLockEvent.After.class)) {
                broker.publishRuntime(new PartLockEvent.After(detached, finalLocked));
            }
            return;
        }
        publishLegacyAsync(new LegacyLockEvent(detached, oldLocked, finalLocked));
    }

    @SuppressWarnings("deprecation") // Dispatches legacy PartHooks.beforeSetPartOpacity in standalone mode
    private float dispatchLegacyBeforeOpacity(final Part part, final float initialOpacity) {
        float effectiveOpacity = initialOpacity;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.interceptAllowed()) continue;
            for (PartHooks hook : plugin.entrypoints()) {
                try {
                    final float transformed = hook.beforeSetPartOpacity(part, effectiveOpacity);
                    if (Float.isFinite(transformed)) effectiveOpacity = transformed;
                    else plugin.logger().warn("Ignored non-finite beforeSetPartOpacity result for " + OPERATION_ID);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "beforeSetPartOpacity", failure);
                }
            }
        }
        return effectiveOpacity;
    }

    @SuppressWarnings("deprecation") // Dispatches legacy PartHooks.beforeSetPartName in standalone mode
    private String dispatchLegacyBeforeName(final Part part, final String initialName) {
        String effectiveName = initialName;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.interceptAllowed()) continue;
            for (PartHooks hook : plugin.entrypoints()) {
                try {
                    effectiveName = requireName(hook.beforeSetPartName(part, effectiveName));
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "beforeSetPartName", failure);
                }
            }
        }
        return effectiveName;
    }

    @SuppressWarnings("deprecation") // Dispatches legacy PartHooks visibility/lock before-hooks in standalone mode
    private boolean dispatchLegacyBeforeBoolean(
            final Part part, final boolean initialValue, final boolean lockOperation) {
        boolean effectiveValue = initialValue;
        final String callbackName = lockOperation ? "beforeSetPartLocked" : "beforeSetPartVisible";
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.interceptAllowed()) continue;
            for (PartHooks hook : plugin.entrypoints()) {
                try {
                    effectiveValue = lockOperation
                            ? hook.beforeSetPartLocked(part, effectiveValue)
                            : hook.beforeSetPartVisible(part, effectiveValue);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, callbackName, failure);
                }
            }
        }
        return effectiveValue;
    }

    @SuppressWarnings("deprecation") // Dispatches legacy PartHooks async callbacks in standalone mode
    private void publishLegacyAsync(final LegacyAsyncEvent event) {
        if (event instanceof LegacyOpacityEvent opacity) {
            final boolean changed = Float.compare(opacity.oldOpacity(), opacity.finalOpacity()) != 0;
            registrations.publishAsync(
                    OPERATION_ID,
                    PluginHooks::observeAllowed,
                    PluginHooks::entrypoints,
                    changed,
                    "onPartOpacityChanged",
                    hook -> hook.onPartOpacityChanged(opacity.part(), opacity.oldOpacity(), opacity.finalOpacity()),
                    "afterSetPartOpacity",
                    hook -> hook.afterSetPartOpacity(opacity.part(), opacity.finalOpacity()));
        } else if (event instanceof LegacyNameEvent name) {
            final boolean changed = !Objects.equals(name.oldName(), name.finalName());
            registrations.publishAsync(
                    NAME_OPERATION_ID,
                    PluginHooks::observeAllowed,
                    PluginHooks::entrypoints,
                    changed,
                    "onPartNameChanged",
                    hook -> hook.onPartNameChanged(name.part(), name.oldName(), name.finalName()),
                    "afterSetPartName",
                    hook -> hook.afterSetPartName(name.part(), name.finalName()));
        } else if (event instanceof LegacyVisibilityEvent visibility) {
            final boolean changed = visibility.oldVisible() != visibility.finalVisible();
            registrations.publishAsync(
                    VISIBILITY_OPERATION_ID,
                    PluginHooks::observeAllowed,
                    PluginHooks::entrypoints,
                    changed,
                    "onPartVisibilityChanged",
                    hook -> hook.onPartVisibilityChanged(
                            visibility.part(), visibility.oldVisible(), visibility.finalVisible()),
                    "afterSetPartVisible",
                    hook -> hook.afterSetPartVisible(visibility.part(), visibility.finalVisible()));
        } else if (event instanceof LegacyLockEvent lock) {
            final boolean changed = lock.oldLocked() != lock.finalLocked();
            registrations.publishAsync(
                    LOCK_OPERATION_ID,
                    PluginHooks::observeAllowed,
                    PluginHooks::entrypoints,
                    changed,
                    "onPartLockChanged",
                    hook -> hook.onPartLockChanged(lock.part(), lock.oldLocked(), lock.finalLocked()),
                    "afterSetPartLocked",
                    hook -> hook.afterSetPartLocked(lock.part(), lock.finalLocked()));
        }
    }

    /** Waits for callbacks already accepted by the bounded plugin executors. */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        registrations.close();
    }

    private static String requireName(final String value) {
        final String name = Objects.requireNonNull(value, "name");
        if (name.isBlank()) throw new IllegalArgumentException("Part name must not be blank.");
        return name;
    }

    private sealed interface LegacyAsyncEvent
            permits LegacyOpacityEvent, LegacyNameEvent, LegacyVisibilityEvent, LegacyLockEvent {}

    private record LegacyOpacityEvent(Part part, float oldOpacity, float finalOpacity) implements LegacyAsyncEvent {}

    private record LegacyNameEvent(Part part, String oldName, String finalName) implements LegacyAsyncEvent {}

    private record LegacyVisibilityEvent(Part part, boolean oldVisible, boolean finalVisible)
            implements LegacyAsyncEvent {}

    private record LegacyLockEvent(Part part, boolean oldLocked, boolean finalLocked) implements LegacyAsyncEvent {}

    /**
     * One plugin's participation in the Part lifecycle.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param entrypoints the plugin's Part hooks, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param interceptAllowed whether this plugin's {@code before*} hooks may rewrite requested values
     * @param observeAllowed whether this plugin receives asynchronous {@code after*}/{@code on*} callbacks
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings("deprecation") // Retains legacy PartHooks entrypoints for standalone compatibility
            List<? extends PartHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /**
         * Registers a plugin with both interception and observation permitted.
         *
         * @param descriptor identity of the owning plugin
         * @param entrypoints the plugin's Part hooks
         * @param logger sink for hook failures raised by this plugin
         */
        @SuppressWarnings("deprecation") // Retains legacy PartHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends PartHooks> entrypoints,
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
