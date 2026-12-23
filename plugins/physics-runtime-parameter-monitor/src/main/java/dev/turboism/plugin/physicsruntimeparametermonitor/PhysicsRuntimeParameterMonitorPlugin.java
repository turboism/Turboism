package dev.turboism.plugin.physicsruntimeparametermonitor;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelItem;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceService;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SectionTone;
import dev.turboism.sdk.ui.surface.SlotPosition;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Renders a collapsible input/output parameter monitor above the Physics Simulator parameter list
 * through {@link HostPanelSurfaceService}, reusing native parameter rows and persisting section
 * collapse state across editor restarts.
 */
public final class PhysicsRuntimeParameterMonitorPlugin extends AbstractTurboismPlugin {

    private static final String SECTION_GROUP = "group";
    private static final String SECTION_INPUTS = "inputs";
    private static final String SECTION_OUTPUTS = "outputs";
    private static final String COLLAPSED_INDICATOR = "▸ ";
    private static final String EXPANDED_INDICATOR = "▾ ";
    private static final String TITLE_SEPARATOR = ": ";

    private static final String KEY_GROUP = "monitor.group";
    private static final String KEY_INPUTS = "monitor.inputs";
    private static final String KEY_OUTPUTS = "monitor.outputs";
    private static final String KEY_NONE = "monitor.none";
    private static final String KEY_UNSELECTED = "monitor.unselected";
    private static final String KEY_GROUP_TOOLTIP = "monitor.group-tooltip";
    private static final String KEY_INPUT_TOOLTIP = "monitor.input-tooltip";
    private static final String KEY_OUTPUT_TOOLTIP = "monitor.output-tooltip";

    private static final String FALLBACK_GROUP = "Group";
    private static final String FALLBACK_INPUTS = "Inputs";
    private static final String FALLBACK_OUTPUTS = "Outputs";
    private static final String FALLBACK_NONE = "None";
    private static final String FALLBACK_UNSELECTED = "No group selected";
    private static final String FALLBACK_GROUP_TOOLTIP = "Current physics group";
    private static final String FALLBACK_INPUT_TOOLTIP = "Input parameters of the current physics group";
    private static final String FALLBACK_OUTPUT_TOOLTIP = "Output parameters across all physics groups";

    private final CollapseStateStore.Persistence customPersistence;
    private final Map<HostPanelSurface, SurfaceBinding> bindings = new IdentityHashMap<>();
    private CollapseStateStore collapseState;
    private boolean enabled;

    /** Creates the plugin using standard user preferences for section collapse persistence. */
    public PhysicsRuntimeParameterMonitorPlugin() {
        this(null);
    }

    PhysicsRuntimeParameterMonitorPlugin(final CollapseStateStore.Persistence customPersistence) {
        this.customPersistence = customPersistence;
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (enabled) return;
        final PluginContext active = context();
        collapseState = customPersistence == null
                ? CollapseStateStore.userPreferences(active.logger())
                : new CollapseStateStore(customPersistence);
        final HostPanelSurfaceService surfaces = active.services().require(HostPanelSurfaceService.class);
        disposalScope()
                .register(surfaces.subscribeSurfaces(
                        HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, this::onSurfaceEvent));
        enabled = true;
        active.logger().info("Physics runtime parameter monitor enabled");
    }

    @Override
    public synchronized void disable() throws Exception {
        enabled = false;
        releaseAllBindings();
        collapseState = null;
        super.disable();
    }

    @Override
    public synchronized void shutdown() throws Exception {
        enabled = false;
        releaseAllBindings();
        collapseState = null;
        super.shutdown();
    }

    private synchronized void onSurfaceEvent(final HostPanelSurfaceEvent event) {
        if (!enabled || event == null) return;
        final HostPanelSurface surface = event.surface();
        if (event.kind() == HostPanelSurfaceEvent.Kind.CLOSED) {
            releaseBinding(surface);
            return;
        }
        if (bindings.containsKey(surface)) return;
        final PhysicsSimulatorParameterState initial =
                surface.physicsParameterState().orElse(PhysicsSimulatorParameterState.EMPTY);
        final Registration slotHandle = surface.attachSectionedContent(
                SlotPosition.TOP,
                buildSections(initial, collapseState.current()),
                sectionId -> onSectionHeaderClicked(sectionId));
        final SurfaceBinding binding = new SurfaceBinding(surface, slotHandle, initial);
        bindings.put(surface, binding);
        binding.stateSubscription =
                surface.subscribePhysicsParameterState(state -> onPhysicsStateChanged(surface, state));
    }

    private synchronized void onPhysicsStateChanged(
            final HostPanelSurface surface, final PhysicsSimulatorParameterState state) {
        if (!enabled || state == null) return;
        final SurfaceBinding binding = bindings.get(surface);
        if (binding == null) return;
        binding.latestState = state;
        surface.updateSectionedContent(binding.slotHandle, buildSections(state, collapseState.current()));
    }

    private synchronized void onSectionHeaderClicked(final String sectionId) {
        if (!enabled || collapseState == null) return;
        final CollapseStateStore.Snapshot updated;
        if (SECTION_INPUTS.equals(sectionId)) {
            updated = collapseState.toggleInputs();
        } else if (SECTION_OUTPUTS.equals(sectionId)) {
            updated = collapseState.toggleOutputs();
        } else {
            return;
        }
        for (final SurfaceBinding binding : bindings.values()) {
            binding.surface.updateSectionedContent(binding.slotHandle, buildSections(binding.latestState, updated));
        }
    }

    private List<HostPanelSection> buildSections(
            final PhysicsSimulatorParameterState state, final CollapseStateStore.Snapshot collapse) {
        final PluginLocalization i18n = context().localization();
        final String groupName = state.selectedGroupName().isBlank()
                ? i18n.text(KEY_UNSELECTED, FALLBACK_UNSELECTED)
                : state.selectedGroupName();
        final String noneText = i18n.text(KEY_NONE, FALLBACK_NONE);
        return List.of(
                new HostPanelSection(
                        SECTION_GROUP,
                        i18n.text(KEY_GROUP, FALLBACK_GROUP) + TITLE_SEPARATOR + groupName,
                        i18n.text(KEY_GROUP_TOOLTIP, FALLBACK_GROUP_TOOLTIP),
                        SectionTone.ACCENT_WARM,
                        false,
                        List.of()),
                new HostPanelSection(
                        SECTION_INPUTS,
                        collapsibleTitle(i18n.text(KEY_INPUTS, FALLBACK_INPUTS), collapse.inputsCollapsed()),
                        i18n.text(KEY_INPUT_TOOLTIP, FALLBACK_INPUT_TOOLTIP),
                        SectionTone.ACCENT_COOL,
                        true,
                        collapse.inputsCollapsed()
                                ? List.of()
                                : parameterItems(state.selectedGroupInputParameterIds(), noneText)),
                new HostPanelSection(
                        SECTION_OUTPUTS,
                        collapsibleTitle(i18n.text(KEY_OUTPUTS, FALLBACK_OUTPUTS), collapse.outputsCollapsed()),
                        i18n.text(KEY_OUTPUT_TOOLTIP, FALLBACK_OUTPUT_TOOLTIP),
                        SectionTone.ACCENT_POSITIVE,
                        true,
                        collapse.outputsCollapsed()
                                ? List.of()
                                : parameterItems(state.allOutputParameterIds(), noneText)));
    }

    private static List<HostPanelItem> parameterItems(final List<String> parameterIds, final String emptyText) {
        if (parameterIds.isEmpty()) {
            return List.of(HostPanelItem.text(emptyText, null));
        }
        final List<HostPanelItem> items = new ArrayList<>(parameterIds.size());
        for (final String parameterId : parameterIds) {
            items.add(HostPanelItem.nativeParameterRow(parameterId));
        }
        return items;
    }

    private static String collapsibleTitle(final String title, final boolean collapsed) {
        return (collapsed ? COLLAPSED_INDICATOR : EXPANDED_INDICATOR) + title;
    }

    private void releaseBinding(final HostPanelSurface surface) {
        final SurfaceBinding binding = bindings.remove(surface);
        if (binding != null) {
            binding.close();
        }
    }

    private void releaseAllBindings() {
        final List<SurfaceBinding> active = List.copyOf(bindings.values());
        bindings.clear();
        for (final SurfaceBinding binding : active) {
            binding.close();
        }
    }

    private static final class SurfaceBinding {
        private final HostPanelSurface surface;
        private final Registration slotHandle;
        private PhysicsSimulatorParameterState latestState;
        private Registration stateSubscription;

        private SurfaceBinding(
                final HostPanelSurface surface,
                final Registration slotHandle,
                final PhysicsSimulatorParameterState initialState) {
            this.surface = Objects.requireNonNull(surface, "surface");
            this.slotHandle = Objects.requireNonNull(slotHandle, "slotHandle");
            this.latestState = Objects.requireNonNull(initialState, "initialState");
        }

        private void close() {
            if (stateSubscription != null) {
                stateSubscription.close();
                stateSubscription = null;
            }
            slotHandle.close();
        }
    }
}
