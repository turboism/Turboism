package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-owned lifecycle coordinator for the semantic Part opacity operation. */
public final class PartLifecycleCoordinator implements AutoCloseable {

    public static final String OPERATION_ID = "cubism.model.part.set-opacity";
    public static final String NAME_OPERATION_ID = "cubism.model.part.set-name";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final ThreadLocal<Boolean> partWriteActive = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<Boolean> partNameWriteActive = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<NativeInvocation> nativeInvocation = new ThreadLocal<>();

    public PartLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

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

    /** Attaches the session event broker used by the preview plugin runtime. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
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
        if (partWriteActive.get()) {
            throw new IllegalStateException("Recursive Cubism Part opacity lifecycle is not allowed.");
        }
        partWriteActive.set(true);
        try {
            setOpacityGuarded(part, requestedOpacity, nativeOperation);
        } finally {
            partWriteActive.remove();
        }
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
        if (partNameWriteActive.get()) {
            throw new IllegalStateException("Recursive Cubism Part name lifecycle is not allowed.");
        }
        partNameWriteActive.set(true);
        try {
            setNameGuarded(part, requestedName, nativeOperation);
        } finally {
            partNameWriteActive.remove();
        }
    }

    private void setOpacityGuarded(
            final Part part, final float requestedOpacity, final Consumer<Float> nativeOperation) {
        float effectiveOpacity = requestedOpacity;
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
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            effectiveOpacity = broker.publishRuntimeTransform(
                    PartOpacityEvent.Before.class,
                    effectiveOpacity,
                    candidate -> {
                        final PartOpacityEvent.Before.Callback callback =
                                PartOpacityEvent.Before.openCallback(detached, requestedOpacity, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public PartOpacityEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((PartOpacityEvent.Before) event).opacity());
        }

        if (!Float.isFinite(effectiveOpacity)) {
            throw new IllegalArgumentException("Part opacity must be finite.");
        }
        final float oldOpacity = part.getOpacity();
        nativeOperation.accept(effectiveOpacity);
        final float finalOpacity = part.getOpacity();
        publishCompletion(part, oldOpacity, finalOpacity);
    }

    private void setNameGuarded(final Part part, final String requestedName, final Consumer<String> nativeOperation) {
        String effectiveName = requireName(requestedName);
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
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            effectiveName = broker.publishRuntimeTransform(
                    PartNameEvent.Before.class,
                    effectiveName,
                    candidate -> {
                        final PartNameEvent.Before.Callback callback =
                                PartNameEvent.Before.openCallback(detached, requestedName, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public PartNameEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((PartNameEvent.Before) event).name(),
                    value -> value != null && !value.isBlank());
        }
        final String oldName = part.name();
        nativeOperation.accept(effectiveName);
        final String finalName = part.name();
        publishNameCompletion(part, oldName, finalName);
    }

    private void publishCompletion(final Part part, final float oldOpacity, final float finalOpacity) {
        final boolean changed = Float.compare(oldOpacity, finalOpacity) != 0;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            final List<? extends PartHooks> entrypoints = plugin.entrypoints();
            registrations.submit(registration, OPERATION_ID, () -> {
                for (PartHooks hook : entrypoints) {
                    if (changed) {
                        try {
                            hook.onPartOpacityChanged(part, oldOpacity, finalOpacity);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "onPartOpacityChanged", failure);
                        }
                    }
                    try {
                        hook.afterSetPartOpacity(part, finalOpacity);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "afterSetPartOpacity", failure);
                    }
                }
            });
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final Part detached = DetachedPart.capture(part, part.name(), finalOpacity);
            if (changed) {
                broker.publishRuntime(new PartOpacityEvent.On(detached, oldOpacity, finalOpacity));
            }
            broker.publishRuntime(new PartOpacityEvent.After(detached, finalOpacity));
        }
    }

    private void publishNameCompletion(final Part part, final String oldName, final String finalName) {
        final boolean changed = !oldName.equals(finalName);
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            final List<? extends PartHooks> entrypoints = plugin.entrypoints();
            registrations.submit(registration, NAME_OPERATION_ID, () -> {
                for (PartHooks hook : entrypoints) {
                    if (changed) {
                        try {
                            hook.onPartNameChanged(part, oldName, finalName);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "onPartNameChanged", failure);
                        }
                    }
                    try {
                        hook.afterSetPartName(part, finalName);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "afterSetPartName", failure);
                    }
                }
            });
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final Part detached = DetachedPart.capture(part, finalName, part.getOpacity());
            if (changed) {
                broker.publishRuntime(new PartNameEvent.On(detached, oldName, finalName));
            }
            broker.publishRuntime(new PartNameEvent.After(detached, finalName));
        }
    }

    /** Returns whether any plugin hook or event subscriber can observe a native Part write. */
    boolean nativeWriteObservable() {
        if (!registrations.registrations().isEmpty()) {
            return true;
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        return broker != null
                && (broker.hasObserversFor(PartOpacityEvent.Before.class)
                        || broker.hasObserversFor(PartOpacityEvent.On.class)
                        || broker.hasObserversFor(PartOpacityEvent.After.class)
                        || broker.hasObserversFor(PartNameEvent.Before.class)
                        || broker.hasObserversFor(PartNameEvent.On.class)
                        || broker.hasObserversFor(PartNameEvent.After.class));
    }

    NativeInvocation beginNativeOpacity(final Part part, final float requestedOpacity) {
        Objects.requireNonNull(part, "part");
        if (partWriteActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedOpacity(part, requestedOpacity);
        }
        float effectiveOpacity = requestedOpacity;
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
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(PartOpacityEvent.Before.class)) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            effectiveOpacity = broker.publishRuntimeTransform(
                    PartOpacityEvent.Before.class,
                    effectiveOpacity,
                    candidate -> {
                        final PartOpacityEvent.Before.Callback callback =
                                PartOpacityEvent.Before.openCallback(detached, requestedOpacity, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public PartOpacityEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((PartOpacityEvent.Before) event).opacity());
        }
        if (!Float.isFinite(effectiveOpacity)) {
            effectiveOpacity = requestedOpacity;
        }
        final NativeInvocation invocation = NativeInvocation.opacity(part, effectiveOpacity, part.getOpacity());
        nativeInvocation.set(invocation);
        return invocation;
    }

    NativeInvocation beginNativeName(final Part part, final String requestedName) {
        Objects.requireNonNull(part, "part");
        if (partNameWriteActive.get() || nativeInvocation.get() != null) {
            return NativeInvocation.correlatedName(part, requestedName);
        }
        if (requestedName == null || requestedName.isBlank()) {
            return NativeInvocation.correlatedName(part, requestedName);
        }
        String effectiveName = requestedName;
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
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null && broker.hasObserversFor(PartNameEvent.Before.class)) {
            final Part detached = DetachedPart.capture(part, part.name(), part.getOpacity());
            effectiveName = broker.publishRuntimeTransform(
                    PartNameEvent.Before.class,
                    effectiveName,
                    candidate -> {
                        final PartNameEvent.Before.Callback callback =
                                PartNameEvent.Before.openCallback(detached, requestedName, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public PartNameEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((PartNameEvent.Before) event).name(),
                    value -> value != null && !value.isBlank());
        }
        final NativeInvocation invocation = NativeInvocation.name(part, effectiveName, part.name());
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
        final Part part = invocation.part();
        switch (invocation.kind()) {
            case OPACITY -> publishCompletion(part, invocation.oldOpacity(), part.getOpacity());
            case NAME -> publishNameCompletion(part, invocation.oldName(), part.name());
        }
    }

    enum NativeKind {
        OPACITY,
        NAME
    }

    record NativeInvocation(
            NativeKind kind,
            Part part,
            float effectiveOpacity,
            float oldOpacity,
            String effectiveName,
            String oldName,
            boolean correlated) {
        static NativeInvocation opacity(final Part part, final float effective, final float oldValue) {
            return new NativeInvocation(NativeKind.OPACITY, part, effective, oldValue, null, null, false);
        }

        static NativeInvocation correlatedOpacity(final Part part, final float requested) {
            return new NativeInvocation(NativeKind.OPACITY, part, requested, requested, null, null, true);
        }

        static NativeInvocation name(final Part part, final String effective, final String oldValue) {
            return new NativeInvocation(NativeKind.NAME, part, 0f, 0f, effective, oldValue, false);
        }

        static NativeInvocation correlatedName(final Part part, final String requested) {
            return new NativeInvocation(NativeKind.NAME, part, 0f, 0f, requested, requested, true);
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
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends PartHooks> entrypoints,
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
