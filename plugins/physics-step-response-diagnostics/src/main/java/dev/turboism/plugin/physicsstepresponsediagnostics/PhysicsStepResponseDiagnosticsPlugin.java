package dev.turboism.plugin.physicsstepresponsediagnostics;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * Renders an event-driven deterministic step-response diagnostics curve inside the Cubism Physics
 * Simulator parameter panel via {@link HostPanelSurfaceService} and
 * {@link PhysicsSimulatorService#simulateTransientAsync}.
 *
 * <p>Uses zero timers or background polling: recalculation is triggered strictly by physics group
 * selection changes, settings revision fingerprint changes, section expansion, or explicit user
 * recalculation clicks. Any in-flight simulation is cancelled before starting a newer run, and
 * collapsed sections skip simulation altogether.</p>
 */
public final class PhysicsStepResponseDiagnosticsPlugin extends AbstractTurboismPlugin {

    static final String SECTION_DIAGNOSTICS = "step-response-diagnostics";
    static final String SECTION_RECALCULATE = "step-response-recalculate";

    private static final String COLLAPSED_INDICATOR = "▸ ";
    private static final String EXPANDED_INDICATOR = "▾ ";
    private static final String TITLE_SEPARATOR = ": ";
    private static final float STEP_DURATION_SECONDS =
            (float) (PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_EXCITATION_FRAMES
                            + PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_DECAY_FRAMES)
                    / 60.0F;
    private static final float STEP_RELEASE_SECONDS =
            (float) PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_EXCITATION_FRAMES / 60.0F;
    private static final float SATURATION_THRESHOLD = 1.0F;
    private static final int DEFAULT_GRAPH_HEIGHT_PX = 112;
    private static final int TRACE_SAMPLE_INTERVAL = 1;
    private static final float PERCENT_SCALE = 100.0F;

    private static final String KEY_TITLE = "diagnostics.title";
    private static final String KEY_TOOLTIP = "diagnostics.tooltip";
    private static final String KEY_RECALCULATE = "diagnostics.recalculate";
    private static final String KEY_RECALCULATING = "diagnostics.recalculating";
    private static final String KEY_RECALCULATE_TOOLTIP = "diagnostics.recalculate-tooltip";
    private static final String KEY_UNSELECTED = "diagnostics.unselected";
    private static final String KEY_SIMULATING = "diagnostics.simulating";
    private static final String KEY_NO_OUTPUTS = "diagnostics.no-outputs";
    private static final String KEY_FAILED = "diagnostics.failed";
    private static final String KEY_UNAVAILABLE = "diagnostics.unavailable";
    private static final String KEY_GRAPH_TOOLTIP = "diagnostics.graph-tooltip";
    private static final String KEY_SERIES_TOOLTIP = "diagnostics.series-tooltip";

    private static final String FALLBACK_TITLE = "Step Response";
    private static final String FALLBACK_TOOLTIP =
            "Click to collapse or expand deterministic step-response diagnostics";
    private static final String FALLBACK_RECALCULATE = "↻ Recalculate Step Response";
    private static final String FALLBACK_RECALCULATING = "↻ Recalculating step response…";
    private static final String FALLBACK_RECALCULATE_TOOLTIP =
            "Re-run 60Hz deterministic hold-and-release step-response simulation";
    private static final String FALLBACK_UNSELECTED = "No physics group selected";
    private static final String FALLBACK_SIMULATING = "Simulating step response…";
    private static final String FALLBACK_NO_OUTPUTS = "No output parameters in selected group";
    private static final String FALLBACK_FAILED = "Step-response simulation failed. Click Recalculate to retry";
    private static final String FALLBACK_UNAVAILABLE = "Physics simulator service unavailable";
    private static final String FALLBACK_GRAPH_TOOLTIP =
            "60Hz step-hold (1.0s) and release (3.5s) response; dashed lines mark ±1.0 bounds and release time";

    private final CollapseStateStore.Persistence customPersistence;
    private final Map<HostPanelSurface, SurfaceBinding> bindings = new IdentityHashMap<>();
    private CollapseStateStore collapseState;
    private PhysicsSimulatorService simulatorService;
    private boolean enabled;

    /** Creates the plugin using standard user preferences for section collapse persistence. */
    public PhysicsStepResponseDiagnosticsPlugin() {
        this(null);
    }

    PhysicsStepResponseDiagnosticsPlugin(final CollapseStateStore.Persistence customPersistence) {
        this.customPersistence = customPersistence;
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (enabled) {
            return;
        }
        final PluginContext active = context();
        collapseState = customPersistence == null
                ? CollapseStateStore.userPreferences(active.logger())
                : new CollapseStateStore(customPersistence);
        simulatorService = active.services().find(PhysicsSimulatorService.class).orElse(null);
        final HostPanelSurfaceService surfaces = active.services().require(HostPanelSurfaceService.class);
        disposalScope()
                .register(surfaces.subscribeSurfaces(
                        HostPanelSurfaceService.PHYSICS_SIMULATOR_PARAMETERS_SURFACE_ID, this::onSurfaceEvent));
        enabled = true;
        active.logger().info("Physics step-response diagnostics enabled");
    }

    @Override
    public synchronized void disable() throws Exception {
        enabled = false;
        releaseAllBindings();
        collapseState = null;
        simulatorService = null;
        super.disable();
    }

    @Override
    public synchronized void shutdown() throws Exception {
        enabled = false;
        releaseAllBindings();
        collapseState = null;
        simulatorService = null;
        super.shutdown();
    }

    private synchronized void onSurfaceEvent(final HostPanelSurfaceEvent event) {
        if (!enabled || event == null) {
            return;
        }
        final HostPanelSurface surface = event.surface();
        if (event.kind() == HostPanelSurfaceEvent.Kind.CLOSED) {
            releaseBinding(surface);
            return;
        }
        if (bindings.containsKey(surface)) {
            return;
        }
        final PhysicsSimulatorParameterState initial =
                surface.physicsParameterState().orElse(PhysicsSimulatorParameterState.EMPTY);
        final SurfaceBinding binding = new SurfaceBinding(surface, initial);
        final List<HostPanelSection> initialSections = buildSections(binding, collapseState.isCollapsed());
        final Registration slotHandle = surface.attachSectionedContent(
                SlotPosition.TOP, initialSections, sectionId -> onSectionHeaderClicked(surface, sectionId));
        binding.slotHandle = slotHandle;
        binding.lastRenderedSections = initialSections;
        bindings.put(surface, binding);
        binding.stateSubscription =
                surface.subscribePhysicsParameterState(state -> onPhysicsStateChanged(surface, state));
        if (!collapseState.isCollapsed()) {
            maybeScheduleSimulationLocked(binding, false);
        }
    }

    private synchronized void onPhysicsStateChanged(
            final HostPanelSurface surface, final PhysicsSimulatorParameterState state) {
        if (!enabled || state == null) {
            return;
        }
        final SurfaceBinding binding = bindings.get(surface);
        if (binding == null) {
            return;
        }
        final boolean targetChanged = !binding.matchesTarget(state);
        binding.latestState = state;
        if (collapseState.isCollapsed()) {
            binding.cancelInFlight();
            renderBindingLocked(binding);
            return;
        }
        if (targetChanged || (binding.latestGraph == null && binding.inFlightFuture == null)) {
            maybeScheduleSimulationLocked(binding, false);
        } else {
            renderBindingLocked(binding);
        }
    }

    private synchronized void onSectionHeaderClicked(final HostPanelSurface surface, final String sectionId) {
        if (!enabled || collapseState == null) {
            return;
        }
        if (SECTION_DIAGNOSTICS.equals(sectionId)) {
            final boolean nowCollapsed = collapseState.toggleCollapsed();
            for (final SurfaceBinding binding : bindings.values()) {
                if (nowCollapsed) {
                    binding.cancelInFlight();
                    renderBindingLocked(binding);
                } else {
                    maybeScheduleSimulationLocked(binding, false);
                }
            }
            return;
        }
        if (SECTION_RECALCULATE.equals(sectionId)) {
            final SurfaceBinding binding = bindings.get(surface);
            if (binding != null && !collapseState.isCollapsed()) {
                maybeScheduleSimulationLocked(binding, true);
            }
        }
    }

    private void maybeScheduleSimulationLocked(final SurfaceBinding binding, final boolean force) {
        final PhysicsSimulatorParameterState state = binding.latestState;
        final String groupId = resolveGroupId(state);
        final String revision = state.settingsRevision();
        if (groupId.isBlank()) {
            binding.cancelInFlight();
            binding.clearGraph(Status.UNSELECTED);
            renderBindingLocked(binding);
            return;
        }
        if (simulatorService == null) {
            binding.cancelInFlight();
            binding.clearGraph(Status.UNAVAILABLE);
            renderBindingLocked(binding);
            return;
        }
        if (!force
                && binding.latestGraph != null
                && groupId.equals(binding.lastSimulatedGroupId)
                && revision.equals(binding.lastSimulatedRevision)) {
            renderBindingLocked(binding);
            return;
        }
        if (!force
                && binding.inFlightFuture != null
                && groupId.equals(binding.lastRequestedGroupId)
                && revision.equals(binding.lastRequestedRevision)) {
            renderBindingLocked(binding);
            return;
        }
        binding.cancelInFlight();
        final long generation = ++binding.generation;
        binding.status = Status.SIMULATING;
        binding.lastRequestedGroupId = groupId;
        binding.lastRequestedRevision = revision;
        if (!groupId.equals(binding.lastSimulatedGroupId)) {
            binding.latestGraph = null;
        }
        renderBindingLocked(binding);

        final PhysicsSimulatorService.TransientSimulationRequest request =
                PhysicsSimulatorService.TransientSimulationRequest.stepHold(List.of(groupId), TRACE_SAMPLE_INTERVAL);
        final CompletionStage<PhysicsSimulatorService.TransientSimulationResult> stage;
        try {
            stage = simulatorService.simulateTransientAsync(request);
        } catch (RuntimeException failure) {
            context().logger().error("Step-response simulation failed for physics group " + groupId, failure);
            binding.clearGraph(Status.FAILED);
            renderBindingLocked(binding);
            return;
        }
        if (stage == null) {
            context()
                    .logger()
                    .warn("Step-response simulation returned a null CompletionStage for physics group " + groupId);
            binding.clearGraph(Status.FAILED);
            renderBindingLocked(binding);
            return;
        }
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future = stage.toCompletableFuture();
        binding.inFlightFuture = future;
        future.whenComplete((result, error) ->
                onSimulationCompleted(binding.surface, generation, groupId, revision, result, error));
    }

    private synchronized void onSimulationCompleted(
            final HostPanelSurface surface,
            final long generation,
            final String groupId,
            final String revision,
            final PhysicsSimulatorService.TransientSimulationResult result,
            final Throwable error) {
        if (!enabled || collapseState == null || collapseState.isCollapsed()) {
            return;
        }
        final SurfaceBinding binding = bindings.get(surface);
        if (binding == null || binding.generation != generation) {
            return;
        }
        binding.inFlightFuture = null;
        if (error != null) {
            if (isCancellation(error)) {
                return;
            }
            context().logger().error("Step-response simulation failed for physics group " + groupId, error);
            binding.clearGraph(Status.FAILED);
            renderBindingLocked(binding);
            return;
        }
        if (result == null) {
            context()
                    .logger()
                    .warn("Step-response simulation completed with a null result for physics group " + groupId);
            binding.clearGraph(Status.FAILED);
            renderBindingLocked(binding);
            return;
        }
        if (!result.available()) {
            binding.clearGraph(Status.UNAVAILABLE);
            renderBindingLocked(binding);
            return;
        }
        if (result.channels().isEmpty()) {
            binding.lastSimulatedGroupId = groupId;
            binding.lastSimulatedRevision = revision;
            binding.clearGraph(Status.NO_OUTPUTS);
            renderBindingLocked(binding);
            return;
        }
        binding.lastSimulatedGroupId = groupId;
        binding.lastSimulatedRevision = revision;
        binding.latestGraph = toResponseGraph(groupId, revision, result);
        binding.status = Status.READY;
        renderBindingLocked(binding);
    }

    private HostPanelItem.ResponseGraph toResponseGraph(
            final String groupId,
            final String revision,
            final PhysicsSimulatorService.TransientSimulationResult result) {
        final PluginLocalization i18n = context().localization();
        final List<HostPanelItem.ResponseSeries> series =
                new ArrayList<>(result.channels().size());
        for (final PhysicsSimulatorService.TransientChannelMetric channel : result.channels()) {
            final float peakFraction = Math.max(channel.peakRatio(), channel.reach());
            final float peakPercent = Math.max(0.0F, peakFraction * PERCENT_SCALE);
            final boolean clipping = peakPercent > PERCENT_SCALE || channel.saturationTimeRatio() > 0.0F;
            final String settleText = String.format(Locale.ROOT, "%.2fs", Math.max(0.0F, channel.settleSeconds()));
            final List<Float> samples = !channel.normalizedSampledTrace().isEmpty()
                    ? channel.normalizedSampledTrace()
                    : channel.sampledTrace();
            final float reachPercent = Math.max(0.0F, channel.reach() * PERCENT_SCALE);
            final String tooltip = formatSeriesTooltip(
                    i18n,
                    channel.parameterId(),
                    String.format(Locale.ROOT, "%.0f", peakPercent),
                    String.format(Locale.ROOT, "%.0f", reachPercent),
                    settleText);
            series.add(new HostPanelItem.ResponseSeries(
                    channel.parameterId(), samples, peakPercent, clipping, settleText, tooltip));
        }
        final String revisionKey = groupId + ":" + revision;
        return HostPanelItem.responseGraph(
                revisionKey,
                STEP_DURATION_SECONDS,
                STEP_RELEASE_SECONDS,
                SATURATION_THRESHOLD,
                result.sampledInputTrace(),
                series,
                DEFAULT_GRAPH_HEIGHT_PX,
                i18n.text(KEY_GRAPH_TOOLTIP, FALLBACK_GRAPH_TOOLTIP));
    }

    private void renderBindingLocked(final SurfaceBinding binding) {
        if (binding.slotHandle == null) {
            return;
        }
        final List<HostPanelSection> nextSections = List.copyOf(buildSections(binding, collapseState.isCollapsed()));
        if (nextSections.equals(binding.lastRenderedSections)) {
            return;
        }
        binding.lastRenderedSections = nextSections;
        binding.surface.updateSectionedContent(binding.slotHandle, nextSections);
    }

    private List<HostPanelSection> buildSections(final SurfaceBinding binding, final boolean collapsed) {
        final PluginLocalization i18n = context().localization();
        final String baseTitle = i18n.text(KEY_TITLE, FALLBACK_TITLE);
        final String groupName = binding.latestState.selectedGroupName();
        final String headerText = groupName.isBlank() ? baseTitle : baseTitle + TITLE_SEPARATOR + groupName;
        final String collapsibleTitle = (collapsed ? COLLAPSED_INDICATOR : EXPANDED_INDICATOR) + headerText;
        if (collapsed) {
            return List.of(new HostPanelSection(
                    SECTION_DIAGNOSTICS,
                    collapsibleTitle,
                    i18n.text(KEY_TOOLTIP, FALLBACK_TOOLTIP),
                    SectionTone.ACCENT_COOL,
                    true,
                    List.of()));
        }
        final List<HostPanelItem> items = new ArrayList<>();
        if (binding.latestGraph != null) {
            items.add(binding.latestGraph);
        } else {
            items.add(HostPanelItem.text(statusText(binding.status, i18n), null));
        }
        final List<HostPanelSection> sections = new ArrayList<>(2);
        sections.add(new HostPanelSection(
                SECTION_DIAGNOSTICS,
                collapsibleTitle,
                i18n.text(KEY_TOOLTIP, FALLBACK_TOOLTIP),
                SectionTone.ACCENT_COOL,
                true,
                items));
        if (!resolveGroupId(binding.latestState).isBlank() && simulatorService != null) {
            final String recalculateTitle = binding.status == Status.SIMULATING
                    ? i18n.text(KEY_RECALCULATING, FALLBACK_RECALCULATING)
                    : i18n.text(KEY_RECALCULATE, FALLBACK_RECALCULATE);
            sections.add(new HostPanelSection(
                    SECTION_RECALCULATE,
                    recalculateTitle,
                    i18n.text(KEY_RECALCULATE_TOOLTIP, FALLBACK_RECALCULATE_TOOLTIP),
                    SectionTone.NEUTRAL,
                    true,
                    List.of()));
        }
        return sections;
    }

    private static String formatSeriesTooltip(
            final PluginLocalization i18n,
            final String parameterId,
            final String peakPercentText,
            final String reachPercentText,
            final String settleText) {
        if (i18n != null && i18n.isAvailable() && i18n.contains(KEY_SERIES_TOOLTIP)) {
            final String formatted =
                    i18n.format(KEY_SERIES_TOOLTIP, parameterId, peakPercentText, reachPercentText, settleText);
            if (formatted != null && !formatted.isBlank()) {
                return formatted;
            }
        }
        return String.format(
                Locale.ROOT,
                "%s: peak %s%% (reach %s%%), settle %s",
                parameterId,
                peakPercentText,
                reachPercentText,
                settleText);
    }

    private static String statusText(final Status status, final PluginLocalization i18n) {
        return switch (status) {
            case UNSELECTED -> i18n.text(KEY_UNSELECTED, FALLBACK_UNSELECTED);
            case SIMULATING -> i18n.text(KEY_SIMULATING, FALLBACK_SIMULATING);
            case NO_OUTPUTS -> i18n.text(KEY_NO_OUTPUTS, FALLBACK_NO_OUTPUTS);
            case FAILED -> i18n.text(KEY_FAILED, FALLBACK_FAILED);
            case UNAVAILABLE -> i18n.text(KEY_UNAVAILABLE, FALLBACK_UNAVAILABLE);
            case READY -> i18n.text(KEY_SIMULATING, FALLBACK_SIMULATING);
        };
    }

    private static String resolveGroupId(final PhysicsSimulatorParameterState state) {
        if (state == null) {
            return "";
        }
        return !state.selectedGroupId().isBlank() ? state.selectedGroupId() : state.selectedGroupName();
    }

    private static boolean isCancellation(final Throwable error) {
        Throwable cursor = error;
        while (cursor instanceof CompletionException && cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        return cursor instanceof CancellationException;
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

    private enum Status {
        UNSELECTED,
        SIMULATING,
        READY,
        NO_OUTPUTS,
        FAILED,
        UNAVAILABLE
    }

    private static final class SurfaceBinding {
        private final HostPanelSurface surface;
        private PhysicsSimulatorParameterState latestState;
        private Registration slotHandle;
        private Registration stateSubscription;
        private CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> inFlightFuture;
        private long generation;
        private String lastRequestedGroupId = "";
        private String lastRequestedRevision = "";
        private String lastSimulatedGroupId = "";
        private String lastSimulatedRevision = "";
        private HostPanelItem.ResponseGraph latestGraph;
        private List<HostPanelSection> lastRenderedSections;
        private Status status = Status.UNSELECTED;

        private SurfaceBinding(final HostPanelSurface surface, final PhysicsSimulatorParameterState initialState) {
            this.surface = Objects.requireNonNull(surface, "surface");
            this.latestState = Objects.requireNonNull(initialState, "initialState");
        }

        private boolean matchesTarget(final PhysicsSimulatorParameterState next) {
            return resolveGroupId(next).equals(lastRequestedGroupId)
                    && next.settingsRevision().equals(lastRequestedRevision);
        }

        private void clearGraph(final Status nextStatus) {
            latestGraph = null;
            status = nextStatus;
        }

        private void cancelInFlight() {
            generation++;
            final CompletableFuture<?> current = inFlightFuture;
            inFlightFuture = null;
            if (current != null) {
                current.cancel(false);
            }
        }

        private void close() {
            cancelInFlight();
            if (stateSubscription != null) {
                stateSubscription.close();
                stateSubscription = null;
            }
            if (slotHandle != null) {
                slotHandle.close();
                slotHandle = null;
            }
        }
    }
}
