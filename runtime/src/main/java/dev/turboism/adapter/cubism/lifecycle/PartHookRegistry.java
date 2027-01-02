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
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.ArrayList;
import java.util.List;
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
        final List<? extends TurboismPlugin> instances =
                List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
        final PluginDescriptor plugin = Objects.requireNonNull(descriptor, "descriptor");
        final PluginLogger sink = Objects.requireNonNull(logger, "logger");
        final RuntimeEventBroker runtimeBroker = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey eventOwner = Objects.requireNonNull(owner, "owner");
        final List<Registration> installed = new ArrayList<>();
        int entrypointOrdinal = 0;
        for (TurboismPlugin entrypoint : instances) {
            if (!(entrypoint instanceof PartHooks hooks)) {
                entrypointOrdinal++;
                continue;
            }
            if (HookEntrypointSupport.hasPermission(plugin, INTERCEPT_PERMISSION)) {
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        0,
                        entrypoint,
                        "beforeSetPartOpacity",
                        PartOpacityEvent.Before.class,
                        event -> event.setOpacity(hooks.beforeSetPartOpacity(event.part(), event.opacity())),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        3,
                        entrypoint,
                        "beforeSetPartName",
                        PartNameEvent.Before.class,
                        event -> event.setName(hooks.beforeSetPartName(event.part(), event.name())),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        6,
                        entrypoint,
                        "beforeSetPartVisible",
                        PartVisibilityEvent.Before.class,
                        event -> event.setVisible(hooks.beforeSetPartVisible(event.part(), event.visible())),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        9,
                        entrypoint,
                        "beforeSetPartLocked",
                        PartLockEvent.Before.class,
                        event -> event.setLocked(hooks.beforeSetPartLocked(event.part(), event.locked())),
                        sink,
                        installed);
            }
            if (HookEntrypointSupport.hasPermission(plugin, OBSERVE_PERMISSION)) {
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        1,
                        entrypoint,
                        "onPartOpacityChanged",
                        PartOpacityEvent.On.class,
                        event -> hooks.onPartOpacityChanged(event.part(), event.oldOpacity(), event.newOpacity()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        2,
                        entrypoint,
                        "afterSetPartOpacity",
                        PartOpacityEvent.After.class,
                        event -> hooks.afterSetPartOpacity(event.part(), event.finalOpacity()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        4,
                        entrypoint,
                        "onPartNameChanged",
                        PartNameEvent.On.class,
                        event -> hooks.onPartNameChanged(event.part(), event.oldName(), event.newName()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        5,
                        entrypoint,
                        "afterSetPartName",
                        PartNameEvent.After.class,
                        event -> hooks.afterSetPartName(event.part(), event.finalName()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        7,
                        entrypoint,
                        "onPartVisibilityChanged",
                        PartVisibilityEvent.On.class,
                        event -> hooks.onPartVisibilityChanged(event.part(), event.oldVisible(), event.newVisible()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        8,
                        entrypoint,
                        "afterSetPartVisible",
                        PartVisibilityEvent.After.class,
                        event -> hooks.afterSetPartVisible(event.part(), event.finalVisible()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        10,
                        entrypoint,
                        "onPartLockChanged",
                        PartLockEvent.On.class,
                        event -> hooks.onPartLockChanged(event.part(), event.oldLocked(), event.newLocked()),
                        sink,
                        installed);
                support.adapt(
                        runtimeBroker,
                        eventOwner,
                        entrypointOrdinal,
                        11,
                        entrypoint,
                        "afterSetPartLocked",
                        PartLockEvent.After.class,
                        event -> hooks.afterSetPartLocked(event.part(), event.finalLocked()),
                        sink,
                        installed);
            }
            entrypointOrdinal++;
        }
        support.registerAdapters(eventOwner, installed, scope);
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
        final Class<?>[] parameterTypes =
                switch (methodName) {
                    case "beforeSetPartName", "afterSetPartName" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, String.class};
                    case "onPartNameChanged" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, String.class, String.class};
                    case "beforeSetPartOpacity", "afterSetPartOpacity" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, float.class};
                    case "onPartOpacityChanged" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, float.class, float.class};
                    case "beforeSetPartVisible", "afterSetPartVisible", "beforeSetPartLocked", "afterSetPartLocked" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class};
                    case "onPartVisibilityChanged", "onPartLockChanged" ->
                        new Class<?>[] {dev.turboism.sdk.cubism.model.Part.class, boolean.class, boolean.class};
                    default -> throw new IllegalArgumentException("Unknown Part hook method: " + methodName);
                };
        try {
            return HookEntrypointSupport.overrides(entrypoint, methodName, parameterTypes, PART_HOOK_BASES);
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException("Part hook contract is unavailable: " + methodName, failure);
        }
    }
}
