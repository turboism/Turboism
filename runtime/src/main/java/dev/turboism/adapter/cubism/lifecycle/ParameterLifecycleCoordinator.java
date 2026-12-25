package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runtime-owned lifecycle coordinator for the semantic parameter set-value operation. */
public final class ParameterLifecycleCoordinator implements AutoCloseable {

    public static final String OPERATION_ID = "cubism.model.parameter.set-value";
    private static final ThreadLocal<Integer> AMBIENT_TRANSACTION_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final ThreadLocal<Boolean> parameterWriteActive = ThreadLocal.withInitial(() -> false);
    private final ThreadLocal<NativeInvocation> nativeInvocation = new ThreadLocal<>();

    public ParameterLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    public ParameterLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Parameter",
                executors,
                "Parameter lifecycle already belongs to another Runtime event broker.",
                "Cubism parameter lifecycle hook failed safely: ",
                PluginHooks::descriptor,
                PluginHooks::logger,
                LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
    }

    /** Attaches the session event broker used by the preview plugin runtime. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
    }

    /**
     * Registers a plugin's parameter hooks, replacing any earlier registration under the same plugin id
     * and shutting down that plugin's pending callback queue first.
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
     * Runs the parameter value write pipeline: intercept-capable hooks may rewrite the requested value
     * in registration order, the surviving value is passed to {@code nativeOperation}, and the
     * before/after values read back from the parameter are published to observers asynchronously.
     *
     * <p>Non-finite interceptor results are ignored and logged; hook failures are logged and never
     * propagate. Runs on the calling host thread and refuses re-entry, so a hook must not write the
     * parameter again from inside its own callback.
     *
     * @param parameter the parameter being written
     * @param requestedValue value requested by the caller, before interception
     * @param nativeOperation performs the actual Editor-side write with the effective value
     * @throws NullPointerException when {@code parameter} or {@code nativeOperation} is null
     * @throws IllegalStateException when invoked from within another parameter write on this thread
     */
    public void setValue(final Parameter parameter, final float requestedValue, final Consumer<Float> nativeOperation) {
        Objects.requireNonNull(parameter, "parameter");
        Objects.requireNonNull(nativeOperation, "nativeOperation");
        if (parameterWriteActive.get()) {
            throw new IllegalStateException("Recursive Cubism parameter set-value lifecycle is not allowed.");
        }
        parameterWriteActive.set(true);
        try {
            setValueGuarded(parameter, requestedValue, nativeOperation);
        } finally {
            parameterWriteActive.remove();
        }
    }

    /**
     * Whether a native palette write can still reach an observer: a registered plugin hook or a
     * {@link ParameterValueEvent} subscriber. When this is false the native ingress can skip the
     * whole lifecycle — it would only read the old value, run an empty interceptor pass and publish
     * nothing — so nothing anyone can observe changes. Registration is not otherwise accounted for:
     * the per-plugin intercept/observe flags only gate callbacks that already exist.
     */
    boolean nativeWriteObservable() {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            return broker.hasObserversFor(ParameterValueEvent.Before.class)
                    || broker.hasObserversFor(ParameterValueEvent.On.class)
                    || broker.hasObserversFor(ParameterValueEvent.After.class);
        }
        return !registrations.registrations().isEmpty();
    }

    NativeInvocation beginNative(final Parameter parameter, final float requestedValue) {
        Objects.requireNonNull(parameter, "parameter");
        if (parameterWriteActive.get()) {
            final NativeInvocation correlated =
                    new NativeInvocation(parameter, requestedValue, parameter.getValue(), true, false);
            nativeInvocation.set(correlated);
            return correlated;
        }
        if (nativeInvocation.get() != null) {
            throw new IllegalStateException("Recursive native parameter lifecycle is not allowed.");
        }
        final RuntimeEventBroker.TransformResult<Float> result = transformBefore(parameter, requestedValue);
        final NativeInvocation invocation =
                new NativeInvocation(parameter, result.value(), parameter.getValue(), false, result.isCancelled());
        nativeInvocation.set(invocation);
        return invocation;
    }

    // Token currency is identity: only the exact invocation instance may complete the lifecycle.
    @SuppressWarnings("ReferenceEquality")
    void completeNative(final NativeInvocation invocation, final boolean succeeded) {
        if (nativeInvocation.get() != invocation) {
            throw new IllegalStateException("Native parameter lifecycle token is not current.");
        }
        nativeInvocation.remove();
        if (!succeeded || invocation.correlated() || invocation.vetoed()) {
            return;
        }
        publishCompletion(
                invocation.parameter(),
                invocation.oldValue(),
                invocation.parameter().getValue());
    }

    private void setValueGuarded(
            final Parameter parameter, final float requestedValue, final Consumer<Float> nativeOperation) {
        final RuntimeEventBroker.TransformResult<Float> result = transformBefore(parameter, requestedValue);
        if (result.isCancelled()) {
            return;
        }
        final float effectiveValue = result.value();
        final float oldValue = parameter.getValue();
        nativeOperation.accept(effectiveValue);
        final float finalValue = parameter.getValue();
        publishCompletion(parameter, oldValue, finalValue);
    }

    @SuppressWarnings("deprecation") // Dispatches legacy ParameterHooks in standalone mode
    private RuntimeEventBroker.TransformResult<Float> transformBefore(
            final Parameter parameter, final float requestedValue) {
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (!broker.hasObserversFor(ParameterValueEvent.Before.class)) {
                return new RuntimeEventBroker.TransformResult<>(requestedValue, java.util.Optional.empty());
            }
            final Parameter detached = DetachedParameter.capture(parameter, parameter.getValue());
            return broker.publishRuntimeCancellableTransform(
                    ParameterValueEvent.Before.class,
                    requestedValue,
                    candidate -> {
                        final ParameterValueEvent.Before.Callback callback =
                                ParameterValueEvent.Before.openCallback(detached, requestedValue, candidate);
                        return new RuntimeEventBroker.TransformCallback() {
                            @Override
                            public ParameterValueEvent.Before event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    },
                    event -> ((ParameterValueEvent.Before) event).value());
        }
        float effectiveValue = requestedValue;
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.interceptAllowed()) {
                continue;
            }
            for (ParameterHooks hook : plugin.entrypoints()) {
                try {
                    final float transformed = hook.beforeSetParameterValue(parameter, effectiveValue);
                    if (Float.isFinite(transformed)) {
                        effectiveValue = transformed;
                    } else {
                        plugin.logger().warn("Ignored non-finite beforeSetParameterValue result for " + OPERATION_ID);
                    }
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "beforeSetParameterValue", failure);
                }
            }
        }
        return new RuntimeEventBroker.TransformResult<>(effectiveValue, java.util.Optional.empty());
    }

    /**
     * Runs grouped authoring work while suppressing asynchronous completion observers on this thread.
     *
     * <p>Interceptors still run so parameter locks remain enforced, while intermediate batch writes
     * do not trigger post-transaction partner drift or extra Undo entries.</p>
     */
    public static <T> T runWithSuppressedCompletionObservers(final ScopedWork<T> work) throws Exception {
        Objects.requireNonNull(work, "work");
        final int previousDepth = AMBIENT_TRANSACTION_DEPTH.get();
        AMBIENT_TRANSACTION_DEPTH.set(previousDepth + 1);
        try {
            return work.run();
        } finally {
            if (previousDepth == 0) {
                AMBIENT_TRANSACTION_DEPTH.remove();
            } else {
                AMBIENT_TRANSACTION_DEPTH.set(previousDepth);
            }
        }
    }

    /** Returns whether grouped authoring completion suppression is active on the calling thread. */
    public static boolean completionObserversSuppressed() {
        return AMBIENT_TRANSACTION_DEPTH.get() > 0;
    }

    /** Callback executed within a completion-observer suppression scope. */
    @FunctionalInterface
    public interface ScopedWork<T> {
        /** Runs the scoped authoring callback and returns its result. */
        T run() throws Exception;
    }

    private void publishCompletion(final Parameter parameter, final float oldValue, final float finalValue) {
        if (completionObserversSuppressed()) {
            return;
        }
        final boolean changed = Float.compare(oldValue, finalValue) != 0;
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final boolean hasOn = changed && broker.hasObserversFor(ParameterValueEvent.On.class);
            final boolean hasAfter = broker.hasObserversFor(ParameterValueEvent.After.class);
            if (!hasOn && !hasAfter) {
                return;
            }
            final Parameter detached = DetachedParameter.capture(parameter, finalValue);
            if (hasOn) {
                broker.publishRuntime(new ParameterValueEvent.On(detached, oldValue, finalValue));
            }
            if (hasAfter) {
                broker.publishRuntime(new ParameterValueEvent.After(detached, finalValue));
            }
            return;
        }
        publishLegacyCompletion(parameter, oldValue, finalValue, changed);
    }

    @SuppressWarnings("deprecation") // Dispatches legacy ParameterHooks in standalone mode
    private void publishLegacyCompletion(
            final Parameter parameter, final float oldValue, final float finalValue, final boolean changed) {
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) {
                continue;
            }
            final List<? extends ParameterHooks> entrypoints = plugin.entrypoints();
            registrations.submit(registration, OPERATION_ID, () -> {
                for (ParameterHooks hook : entrypoints) {
                    if (changed) {
                        try {
                            hook.onParameterValueChanged(parameter, oldValue, finalValue);
                        } catch (Throwable failure) {
                            FatalErrors.rethrowIfFatal(failure);
                            registrations.logHookFailure(plugin, "onParameterValueChanged", failure);
                        }
                    }
                    try {
                        hook.afterSetParameterValue(parameter, finalValue);
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        registrations.logHookFailure(plugin, "afterSetParameterValue", failure);
                    }
                }
            });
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

    /**
     * One plugin's participation in the parameter lifecycle.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param entrypoints the plugin's parameter hooks, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param interceptAllowed whether this plugin's {@code before*} hooks may rewrite requested values
     * @param observeAllowed whether this plugin receives asynchronous {@code after*}/{@code on*} callbacks
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings("deprecation") // Retains legacy ParameterHooks entrypoints for standalone compatibility
            List<? extends ParameterHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /**
         * Registers a plugin with both interception and observation permitted.
         *
         * @param descriptor identity of the owning plugin
         * @param entrypoints the plugin's parameter hooks
         * @param logger sink for hook failures raised by this plugin
         */
        @SuppressWarnings("deprecation") // Retains legacy ParameterHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends ParameterHooks> entrypoints,
                final PluginLogger logger) {
            this(descriptor, entrypoints, logger, true, true);
        }

        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }

    record NativeInvocation(
            Parameter parameter, float effectiveValue, float oldValue, boolean correlated, boolean vetoed) {
        NativeInvocation {
            parameter = Objects.requireNonNull(parameter, "parameter");
        }
    }
}
