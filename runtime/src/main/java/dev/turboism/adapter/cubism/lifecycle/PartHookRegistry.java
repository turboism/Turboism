package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.hook.PartHooks;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Adapts legacy Part hook overrides onto the unified Runtime event broker. */
public final class PartHookRegistry {

    /** Observe permission. */
    public static final String OBSERVE_PERMISSION = ParameterHookRegistry.OBSERVE_PERMISSION;
    /** Intercept permission. */
    public static final String INTERCEPT_PERMISSION = ParameterHookRegistry.INTERCEPT_PERMISSION;

    /** Declaring classes whose callback counts as the inherited no-op, not an override. */
    @SuppressWarnings("deprecation") // Retains PartHooks base reference for override detection
    private static final java.util.Set<Class<?>> PART_HOOK_BASES =
            java.util.Set.of(PartHooks.class, TurboismPlugin.class);

    private static final Map<String, Class<?>[]> PART_HOOK_SIGNATURES = Map.ofEntries(
            Map.entry("beforeSetPartName", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, String.class}),
            Map.entry("afterSetPartName", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, String.class}),
            Map.entry(
                    "onPartNameChanged",
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, String.class, String.class}),
            Map.entry("beforeSetPartOpacity", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, float.class}),
            Map.entry("afterSetPartOpacity", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, float.class}),
            Map.entry(
                    "onPartOpacityChanged",
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, float.class, float.class}),
            Map.entry("beforeSetPartVisible", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class}),
            Map.entry("afterSetPartVisible", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class}),
            Map.entry(
                    "onPartVisibilityChanged",
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class, boolean.class}),
            Map.entry("beforeSetPartLocked", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class}),
            Map.entry("afterSetPartLocked", new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class}),
            Map.entry(
                    "onPartLockChanged",
                    new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class, boolean.class}));

    private final PartLifecycleCoordinator coordinator;
    private final HookRegistrySupport<PartLifecycleCoordinator.PluginHooks> support;

    /**
     * Creates a new {@code PartHookRegistry} instance.
     *
     * @param coordinator the coordinator
     */
    public PartHookRegistry(final PartLifecycleCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.support = new HookRegistrySupport<>(
                "Part hook adapters already registered for ",
                "Part",
                PartHookRegistry::overrides,
                this.coordinator::register,
                this.coordinator::register,
                this.coordinator::unregister,
                this.coordinator::unregister);
    }

    /**
     * Returns the shared coordinator that owns Part lifecycle delivery.
     *
     * @return the coordinator
     */
    public PartLifecycleCoordinator coordinator() {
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
    @SuppressWarnings("deprecation") // Retains legacy PartHooks compatibility registration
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
                PartHooks.class,
                INTERCEPT_PERMISSION,
                OBSERVE_PERMISSION,
                PartLifecycleCoordinator.PluginHooks::new);
    }

    /**
     * Registers legacy overrides as broker subscribers owned by the exact plugin generation.
     * An entrypoint that also declares an annotated handler for a state is not adapted for that state.
     *
     * @param descriptor the descriptor
     * @param entrypoints the entrypoints
     * @param logger the logger
     * @param scope the scope
     * @param broker the broker
     * @param owner the owner
     */
    @SuppressWarnings("deprecation") // Adapts legacy PartHooks overrides onto RuntimeEventBroker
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
                PartHooks.class,
                INTERCEPT_PERMISSION,
                OBSERVE_PERMISSION,
                (hooks, registrar) -> {
                    registrar.adapt(
                            0,
                            "beforeSetPartOpacity",
                            PartOpacityEvent.Before.class,
                            event -> event.setOpacity(hooks.beforeSetPartOpacity(event.part(), event.opacity())));
                    registrar.adapt(
                            3,
                            "beforeSetPartName",
                            PartNameEvent.Before.class,
                            event -> event.setName(hooks.beforeSetPartName(event.part(), event.name())));
                    registrar.adapt(
                            6,
                            "beforeSetPartVisible",
                            PartVisibilityEvent.Before.class,
                            event -> event.setVisible(hooks.beforeSetPartVisible(event.part(), event.visible())));
                    registrar.adapt(
                            9,
                            "beforeSetPartLocked",
                            PartLockEvent.Before.class,
                            event -> event.setLocked(hooks.beforeSetPartLocked(event.part(), event.locked())));
                },
                (hooks, registrar) -> {
                    registrar.adapt(
                            1,
                            "onPartOpacityChanged",
                            PartOpacityEvent.On.class,
                            event -> hooks.onPartOpacityChanged(event.part(), event.oldOpacity(), event.newOpacity()));
                    registrar.adapt(
                            2,
                            "afterSetPartOpacity",
                            PartOpacityEvent.After.class,
                            event -> hooks.afterSetPartOpacity(event.part(), event.finalOpacity()));
                    registrar.adapt(
                            4,
                            "onPartNameChanged",
                            PartNameEvent.On.class,
                            event -> hooks.onPartNameChanged(event.part(), event.oldName(), event.newName()));
                    registrar.adapt(
                            5,
                            "afterSetPartName",
                            PartNameEvent.After.class,
                            event -> hooks.afterSetPartName(event.part(), event.finalName()));
                    registrar.adapt(
                            7,
                            "onPartVisibilityChanged",
                            PartVisibilityEvent.On.class,
                            event -> hooks.onPartVisibilityChanged(
                                    event.part(), event.oldVisible(), event.newVisible()));
                    registrar.adapt(
                            8,
                            "afterSetPartVisible",
                            PartVisibilityEvent.After.class,
                            event -> hooks.afterSetPartVisible(event.part(), event.finalVisible()));
                    registrar.adapt(
                            10,
                            "onPartLockChanged",
                            PartLockEvent.On.class,
                            event -> hooks.onPartLockChanged(event.part(), event.oldLocked(), event.newLocked()));
                    registrar.adapt(
                            11,
                            "afterSetPartLocked",
                            PartLockEvent.After.class,
                            event -> hooks.afterSetPartLocked(event.part(), event.finalLocked()));
                });
    }

    /**
     * Removes legacy Part hooks registered for the plugin identifier.
     *
     * @param pluginId the plugin id
     */
    public void unregister(final String pluginId) {
        support.unregister(pluginId);
    }

    /**
     * Removes Part event adapters owned by the exact plugin generation.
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
                PART_HOOK_SIGNATURES,
                PART_HOOK_BASES,
                "Unknown Part hook method: ",
                "Part hook contract is unavailable: ");
    }
}
