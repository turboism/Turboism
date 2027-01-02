package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.hook.ParameterHooks;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Adapts legacy parameter hook overrides onto the unified Runtime event broker. */
public final class ParameterHookRegistry {

    /** Observe permission. */
    public static final String OBSERVE_PERMISSION =
            dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE;
    /** Intercept permission. */
    public static final String INTERCEPT_PERMISSION =
            dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT;

    /** Declaring classes whose callback counts as the inherited no-op, not an override. */
    @SuppressWarnings("deprecation") // Retains ParameterHooks base reference for override detection
    private static final java.util.Set<Class<?>> PARAMETER_HOOK_BASES =
            java.util.Set.of(ParameterHooks.class, TurboismPlugin.class);

    private static final Map<String, Class<?>[]> PARAMETER_HOOK_SIGNATURES = Map.of(
            "beforeSetParameterValue",
            new Class<?>[] {dev.turboism.sdk.cubism.model.Parameter.class, float.class},
            "afterSetParameterValue",
            new Class<?>[] {dev.turboism.sdk.cubism.model.Parameter.class, float.class},
            "onParameterValueChanged",
            new Class<?>[] {dev.turboism.sdk.cubism.model.Parameter.class, float.class, float.class});

    private final ParameterLifecycleCoordinator coordinator;
    private final HookRegistrySupport<ParameterLifecycleCoordinator.PluginHooks> support;

    /**
     * Creates a new {@code ParameterHookRegistry} instance.
     *
     * @param coordinator the coordinator
     */
    public ParameterHookRegistry(final ParameterLifecycleCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.support = new HookRegistrySupport<>(
                "Parameter hook adapters already registered for ",
                "parameter",
                ParameterHookRegistry::overrides,
                this.coordinator::register,
                this.coordinator::register,
                this.coordinator::unregister,
                this.coordinator::unregister);
    }

    /**
     * Returns the shared coordinator that owns parameter lifecycle delivery.
     *
     * @return the coordinator
     */
    public ParameterLifecycleCoordinator coordinator() {
        return coordinator;
    }

    /**
     * Scope-bound compatibility registration retained outside Preview composition.
     *
     * @param descriptor the descriptor
     * @param entrypoints the entrypoints
     * @param logger the logger
     * @param scope the scope
     */
    @SuppressWarnings("deprecation") // Retains legacy ParameterHooks compatibility registration
    public void register(
            final PluginDescriptor descriptor,
            final List<? extends TurboismPlugin> entrypoints,
            final PluginLogger logger,
            final DisposableScope scope) {
        support.registerCompatibility(
                descriptor,
                entrypoints,
                logger,
                scope,
                ParameterHooks.class,
                INTERCEPT_PERMISSION,
                OBSERVE_PERMISSION,
                ParameterLifecycleCoordinator.PluginHooks::new);
    }

    /**
     * Registers legacy overrides as broker subscribers owned by the exact plugin generation.
     * Entrypoints that also declare annotated handlers for a state are not adapted for that state.
     *
     * @param descriptor the descriptor
     * @param entrypoints the entrypoints
     * @param logger the logger
     * @param scope the scope
     * @param broker the broker
     * @param owner the owner
     */
    @SuppressWarnings("deprecation") // Adapts legacy ParameterHooks overrides onto RuntimeEventBroker
    public void register(
            final PluginDescriptor descriptor,
            final List<? extends TurboismPlugin> entrypoints,
            final PluginLogger logger,
            final DisposableScope scope,
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner) {
        support.registerBroker(
                descriptor,
                entrypoints,
                logger,
                scope,
                broker,
                owner,
                ParameterHooks.class,
                INTERCEPT_PERMISSION,
                OBSERVE_PERMISSION,
                (hooks, registrar) -> registrar.adapt(
                        0,
                        "beforeSetParameterValue",
                        ParameterValueEvent.Before.class,
                        event -> event.setValue(hooks.beforeSetParameterValue(event.parameter(), event.value()))),
                (hooks, registrar) -> {
                    registrar.adapt(
                            1,
                            "onParameterValueChanged",
                            ParameterValueEvent.On.class,
                            event -> hooks.onParameterValueChanged(
                                    event.parameter(), event.oldValue(), event.newValue()));
                    registrar.adapt(
                            2,
                            "afterSetParameterValue",
                            ParameterValueEvent.After.class,
                            event -> hooks.afterSetParameterValue(event.parameter(), event.finalValue()));
                });
    }

    /**
     * Removes legacy parameter hooks registered for the plugin identifier.
     *
     * @param pluginId the plugin id
     */
    public void unregister(final String pluginId) {
        support.unregister(pluginId);
    }

    /**
     * Removes parameter event adapters owned by the exact plugin generation.
     *
     * @param owner the owner
     */
    public void unregister(final PluginEventOwnerKey owner) {
        support.unregister(owner);
    }

    private static boolean overrides(final Object entrypoint, final String methodName) {
        return HookEntrypointSupport.overrides(
                entrypoint,
                methodName,
                PARAMETER_HOOK_SIGNATURES,
                PARAMETER_HOOK_BASES,
                "Unknown parameter hook method: ",
                "Parameter hook contract is unavailable: ");
    }
}
