package dev.turboism.plugin.viewportsolobar.ui;

import dev.turboism.plugin.viewportsolobar.model.SoloPresetConfig;
import dev.turboism.plugin.viewportsolobar.model.SoloPresetMode;
import dev.turboism.plugin.viewportsolobar.model.SoloPresetSpec;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Purely event-driven coordinator for the modeling viewport solo bar.
 *
 * <p>No timers or background polling loops are used: all updates are driven by
 * {@link ModelingSoloStateChangedEvent}, {@link SelectionChangedEvent},
 * {@link ProjectDocumentLifecycleEvent.After}, and {@link UiHostCapabilityService#onUiHostReady}.</p>
 */
public final class ViewportSoloBarController implements AutoCloseable {

    /** Contribution identifier registered on the top canvas horizontal strip. */
    public static final String CONTRIBUTION_ID = "viewport-solo-bar.strip";

    /** Rebindable default keyboard shortcut for toggling viewport solo mode. */
    public static final String DEFAULT_TOGGLE_SHORTCUT = "Alt+/";

    /** Status notification identifier used for viewport solo feedback messages. */
    public static final String STATUS_NOTIFICATION_ID = "viewport-solo-bar.status";

    private final PluginContext context;
    private final PluginLogger logger;
    private final UiHostCapabilityService uiHost;
    private final SelectionQueryService selectionQuery;
    private final SoloPresetConfig presetConfig;
    private final ViewportSoloBarViewBuilder viewBuilder;
    private final DisposableScope scope = new DisposableScope();

    private Registration activeContribution;
    private Registration activeStatusNotification;
    private HorizontalStripView lastPublishedView;
    private boolean lastPublishedVisible;
    private ModelingSoloState lastObservedState;
    private SelectionSummary lastObservedSelection = SelectionSummary.empty();
    private SoloPresetMode selectedMode;
    private boolean started;
    private boolean closed;

    /**
     * Creates a new controller bound to {@code context} using the bundled preset configuration.
     *
     * @param context plugin runtime context
     */
    public ViewportSoloBarController(final PluginContext context) {
        this(context, SoloPresetConfig.loadDefault());
    }

    /**
     * Creates a new controller bound to {@code context} with an explicit preset configuration.
     *
     * @param context plugin runtime context
     * @param presetConfig externalized solo preset configuration
     */
    public ViewportSoloBarController(final PluginContext context, final SoloPresetConfig presetConfig) {
        this.context = Objects.requireNonNull(context, "context");
        this.presetConfig = Objects.requireNonNull(presetConfig, "presetConfig");
        this.logger = context.logger();
        this.uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(UiHostCapabilityService.unavailable());
        this.selectionQuery = context.selectionQuery();
        this.viewBuilder = new ViewportSoloBarViewBuilder(context.localization());
        this.selectedMode = presetConfig.defaultMode();
    }

    /**
     * Registers global and widget actions, subscribes to lifecycle events, and performs an initial refresh.
     */
    public synchronized void start() {
        if (started || closed) {
            return;
        }
        if (!uiHost.isAvailable()) {
            logger.warn("viewport-solo-bar: UiHostCapabilityService is unavailable; solo bar disabled");
            return;
        }
        started = true;

        final PluginLocalization loc = context.localization();
        scope.register(context.actions()
                .register(
                        ViewportSoloBarViewBuilder.ACTION_TOGGLE,
                        ActionRegistry.Action.of(
                                ViewportSoloBarViewBuilder.ACTION_TOGGLE,
                                loc.text("solo.action.toggle", "Toggle Viewport Solo"),
                                DEFAULT_TOGGLE_SHORTCUT,
                                actionContext -> toggleSolo())));
        scope.register(context.actions()
                .register(
                        ViewportSoloBarViewBuilder.ACTION_UPDATE_TARGETS,
                        ActionRegistry.Action.of(
                                ViewportSoloBarViewBuilder.ACTION_UPDATE_TARGETS,
                                loc.text("solo.action.updateTargets", "Update Solo Targets from Selection"),
                                actionContext -> updateTargetsFromSelection())));
        scope.register(context.actions()
                .register(
                        ViewportSoloBarViewBuilder.ACTION_MODE_DIM,
                        ActionRegistry.Action.of(
                                ViewportSoloBarViewBuilder.ACTION_MODE_DIM,
                                loc.text("solo.action.modeDim", "Solo Preset: Dim Background"),
                                actionContext -> selectPreset(SoloPresetMode.DIM))));
        scope.register(context.actions()
                .register(
                        ViewportSoloBarViewBuilder.ACTION_MODE_HIDE,
                        ActionRegistry.Action.of(
                                ViewportSoloBarViewBuilder.ACTION_MODE_HIDE,
                                loc.text("solo.action.modeHide", "Solo Preset: Hide Background"),
                                actionContext -> selectPreset(SoloPresetMode.HIDE))));
        scope.register(context.actions()
                .register(
                        ViewportSoloBarViewBuilder.ACTION_PRESET_MENU,
                        ActionRegistry.Action.internalWidget(
                                ViewportSoloBarViewBuilder.ACTION_PRESET_MENU,
                                loc.text("solo.action.presetMenu", "Select Solo Preset or Display Option"),
                                this::handlePresetMenuAction)));

        scope.register(context.eventBus()
                .subscribe(ModelingSoloStateChangedEvent.class, EventThreadAffinity.UI, this::onSoloStateChanged));
        scope.register(context.eventBus()
                .subscribe(SelectionChangedEvent.class, EventThreadAffinity.UI, this::onSelectionChanged));
        scope.register(context.eventBus()
                .subscribe(
                        ProjectDocumentLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        this::onProjectDocumentAfter));
        scope.register(uiHost.onUiHostReady(this::refreshFromHost));

        refreshFromHost();
    }

    /**
     * Refreshes the solo strip from the active modeling view and current selection.
     */
    public synchronized void refreshFromHost() {
        if (!started || closed) {
            return;
        }
        final ModelingSoloService soloService = activeSoloServiceOrNull();
        if (soloService == null || !isServiceAvailable(soloService)) {
            hideStrip();
            return;
        }
        try {
            final ModelingSoloState state = soloService.state();
            lastObservedSelection = currentSelectionOrEmpty();
            applyObservedState(state);
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        }
    }

    /**
     * Atomically toggles modeling-view solo mode using the current selection when entering solo mode.
     *
     * <p>When solo mode is inactive and no model objects are selected, this method is a safe no-op
     * and leaves existing solo targets untouched.</p>
     */
    public synchronized void toggleSolo() {
        if (!started || closed) {
            return;
        }
        final ModelingSoloService soloService = activeSoloServiceOrNull();
        if (soloService == null || !isServiceAvailable(soloService)) {
            hideStrip();
            return;
        }
        try {
            final ModelingSoloState current = soloService.state();
            if (current.active()) {
                final ModelingSoloUpdateRequest exitRequest = new ModelingSoloUpdateRequest(
                        Optional.of(false), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
                applyObservedState(soloService.update(exitRequest));
                return;
            }
            final List<String> selectedIds = selectedModelObjectIds();
            if (selectedIds.isEmpty()) {
                applyObservedState(current);
                notifyStatus(
                        "INFO",
                        "solo.status.emptySelection",
                        "Select one or more model objects to isolate in solo mode.");
                return;
            }
            final ModelingSoloUpdateRequest enterRequest = new ModelingSoloUpdateRequest(
                    Optional.of(true), Optional.of(selectedIds), Optional.empty(), Optional.empty(), Optional.empty());
            applyObservedState(soloService.update(enterRequest));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        } catch (IllegalArgumentException failure) {
            logger.warn("viewport-solo-bar: failed to toggle solo mode: " + failure.getMessage());
            notifyStatus("WARNING", "solo.status.toggleFailed", "Failed to toggle solo mode.");
        }
    }

    /**
     * Replaces the solo target set with the currently selected model objects.
     *
     * <p>If solo mode is inactive, enters solo mode with the selected objects while preserving
     * existing solo display settings. If nothing is selected, performs no update.</p>
     */
    public synchronized void updateTargetsFromSelection() {
        if (!started || closed) {
            return;
        }
        final ModelingSoloService soloService = activeSoloServiceOrNull();
        if (soloService == null || !isServiceAvailable(soloService)) {
            hideStrip();
            return;
        }
        try {
            final ModelingSoloState current = soloService.state();
            final List<String> selectedIds = selectedModelObjectIds();
            if (selectedIds.isEmpty()) {
                applyObservedState(current);
                notifyStatus(
                        "INFO",
                        "solo.status.emptySelection",
                        "Select one or more model objects to isolate in solo mode.");
                return;
            }
            final ModelingSoloUpdateRequest request;
            if (current.active()) {
                request = new ModelingSoloUpdateRequest(
                        Optional.empty(),
                        Optional.of(selectedIds),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
            } else {
                request = new ModelingSoloUpdateRequest(
                        Optional.of(true),
                        Optional.of(selectedIds),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
            }
            applyObservedState(soloService.update(request));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        } catch (IllegalArgumentException failure) {
            logger.warn("viewport-solo-bar: failed to update solo targets: " + failure.getMessage());
            notifyStatus("WARNING", "solo.status.updateTargetsFailed", "Failed to update solo targets.");
        }
    }

    /**
     * Selects the {@code Dim} or {@code Hide} background preset and applies it to the active modeling view.
     *
     * @param mode target preset mode
     */
    public synchronized void selectPreset(final SoloPresetMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (!started || closed) {
            return;
        }
        selectedMode = mode;
        final ModelingSoloService soloService = activeSoloServiceOrNull();
        if (soloService == null || !isServiceAvailable(soloService)) {
            hideStrip();
            return;
        }
        try {
            final ModelingSoloState current = soloService.state();
            final SoloPresetSpec spec = presetConfig.preset(mode);
            final ModelingSoloUpdateRequest request =
                    spec.toUpdateRequest(Optional.empty(), Optional.empty(), current.supportsDisplayControls());
            applyObservedState(soloService.update(request));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        } catch (IllegalArgumentException failure) {
            logger.warn("viewport-solo-bar: failed to apply solo preset: " + failure.getMessage());
            notifyStatus("WARNING", "solo.status.presetFailed", "Failed to apply solo preset.");
        }
    }

    private synchronized void toggleDisplayControl(final boolean opacityControl) {
        if (!started || closed) {
            return;
        }
        final ModelingSoloService soloService = activeSoloServiceOrNull();
        if (soloService == null || !isServiceAvailable(soloService)) {
            hideStrip();
            return;
        }
        try {
            final ModelingSoloState current = soloService.state();
            if (!current.supportsDisplayControls()) {
                return;
            }
            final ModelingSoloUpdateRequest request;
            if (opacityControl) {
                final boolean nextOpacity = !current.applyOpacity().orElse(false);
                request = new ModelingSoloUpdateRequest(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.of(nextOpacity),
                        Optional.empty());
            } else {
                final boolean nextColor = !current.applyColor().orElse(false);
                request = new ModelingSoloUpdateRequest(
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(nextColor));
            }
            applyObservedState(soloService.update(request));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        } catch (IllegalArgumentException failure) {
            logger.warn("viewport-solo-bar: failed to toggle solo display control: " + failure.getMessage());
            notifyStatus("WARNING", "solo.status.displayControlFailed", "Failed to toggle solo display control.");
        }
    }

    private void handlePresetMenuAction(final ActionRegistry.ActionContext actionContext) {
        final Optional<UiActionEvent> uiEvent = actionContext.uiEvent();
        if (uiEvent.isEmpty() || !(uiEvent.get().value() instanceof UiActionEvent.SelectionValue selectionValue)) {
            return;
        }
        switch (selectionValue.value()) {
            case ViewportSoloBarViewBuilder.MENU_VALUE_MODE_DIM -> selectPreset(SoloPresetMode.DIM);
            case ViewportSoloBarViewBuilder.MENU_VALUE_MODE_HIDE -> selectPreset(SoloPresetMode.HIDE);
            case ViewportSoloBarViewBuilder.MENU_VALUE_TOGGLE_OPACITY -> toggleDisplayControl(true);
            case ViewportSoloBarViewBuilder.MENU_VALUE_TOGGLE_COLOR -> toggleDisplayControl(false);
            default -> {}
        }
    }

    private synchronized void onSoloStateChanged(final ModelingSoloStateChangedEvent event) {
        if (!started || closed || event == null) {
            return;
        }
        lastObservedSelection = currentSelectionOrEmpty();
        applyObservedState(event.currentState());
    }

    private synchronized void onSelectionChanged(final SelectionChangedEvent event) {
        if (!started || closed || event == null) {
            return;
        }
        lastObservedSelection = event.currentSelection();
        if (lastObservedState == null) {
            refreshFromHost();
            return;
        }
        publish(viewBuilder.build(lastObservedState, selectedMode, hasSelection(lastObservedSelection)), true);
    }

    private void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        synchronized (this) {
            if (!started || closed) {
                return;
            }
            if (event.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
                lastObservedSelection = SelectionSummary.empty();
                hideStrip();
                return;
            }
            lastObservedState = null;
        }
        refreshFromHost();
    }

    private void applyObservedState(final ModelingSoloState state) {
        lastObservedState = state;
        selectedMode = presetConfig.inferMode(state);
        publish(viewBuilder.build(state, selectedMode, hasSelection(lastObservedSelection)), true);
    }

    private void hideStrip() {
        lastObservedState = null;
        publish(ViewportSoloBarViewBuilder.emptyView(), false);
    }

    private ModelingSoloService activeSoloServiceOrNull() {
        final CubismModelAccess modelAccess = context.cubism().model();
        if (modelAccess == null || !modelAccess.isAvailable()) {
            return null;
        }
        try {
            final CubismModel model = modelAccess.active();
            return model != null ? model.modelingSolo() : null;
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private boolean isServiceAvailable(final ModelingSoloService service) {
        try {
            return service.isAvailable();
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return false;
        }
    }

    private SelectionSummary currentSelectionOrEmpty() {
        if (!selectionQuery.isAvailable()) {
            return SelectionSummary.empty();
        }
        try {
            final SelectionSummary summary = selectionQuery.currentSelection();
            return summary != null ? summary : SelectionSummary.empty();
        } catch (CubismServiceException | IllegalStateException | UnsupportedOperationException ignored) {
            return SelectionSummary.empty();
        }
    }

    private List<String> selectedModelObjectIds() {
        final SelectionSummary summary = currentSelectionOrEmpty();
        lastObservedSelection = summary;
        final List<ModelObjectId> ids = summary.selectedModelObjectIds();
        if (ids.isEmpty()) {
            return List.of();
        }
        final List<String> values = new ArrayList<>(ids.size());
        for (final ModelObjectId id : ids) {
            if (id != null && id.value() != null && !id.value().isBlank()) {
                values.add(id.value());
            }
        }
        return List.copyOf(values);
    }

    private static boolean hasSelection(final SelectionSummary summary) {
        return summary != null && !summary.selectedModelObjectIds().isEmpty();
    }

    private void notifyStatus(final String severity, final String key, final String fallback) {
        if (!uiHost.isAvailable()) {
            return;
        }
        final String message = localizedText(key, fallback);
        if (message == null || message.isBlank()) {
            return;
        }
        try {
            final Registration next =
                    uiHost.notifyStatus(new StatusNotification(STATUS_NOTIFICATION_ID, severity, message));
            final Registration previous = activeStatusNotification;
            activeStatusNotification = next;
            closeQuietly(previous);
        } catch (RuntimeException ignored) {
            // Best-effort status feedback must never break solo operations.
        }
    }

    private String localizedText(final String key, final String fallback) {
        final PluginLocalization loc = context.localization();
        if (loc != null && loc.isAvailable() && loc.contains(key)) {
            final String resolved = loc.text(key, fallback);
            if (resolved != null && !resolved.isBlank()) {
                return resolved;
            }
        }
        return fallback;
    }

    private static void closeQuietly(final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException ignored) {
            // Best-effort teardown.
        }
    }

    private void publish(final HorizontalStripView view, final boolean visible) {
        if (activeContribution != null && visible == lastPublishedVisible && Objects.equals(view, lastPublishedView)) {
            return;
        }
        final HorizontalPanelContribution contribution = new HorizontalPanelContribution(
                CONTRIBUTION_ID, view, HorizontalToolbarContribution.HorizontalSide.TOP, visible);
        final Registration next = uiHost.contributeHorizontalPanel(contribution);
        final Registration previous = activeContribution;
        activeContribution = next;
        lastPublishedView = view;
        lastPublishedVisible = visible;
        if (previous != null) {
            previous.close();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        started = false;
        lastObservedState = null;
        lastObservedSelection = SelectionSummary.empty();
        final Registration previous = activeContribution;
        activeContribution = null;
        lastPublishedView = null;
        lastPublishedVisible = false;
        if (previous != null) {
            previous.close();
        }
        final Registration previousStatus = activeStatusNotification;
        activeStatusNotification = null;
        closeQuietly(previousStatus);
        try {
            scope.close();
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("ViewportSoloBarController close failed", e);
        }
    }
}
