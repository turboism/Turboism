package dev.turboism.plugin.viewportsolobar.ui;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Purely event-driven coordinator for non-destructive Rest Pose / Active Pose preview toggling.
 *
 * <p>Uses {@link Parameters#applyTransientValues(Map)} so toggling never creates Undo history or
 * marks the modeling document dirty. No timers or background polling loops are used: all updates
 * are driven by {@link ProjectDocumentLifecycleEvent.Before}, {@link ProjectDocumentLifecycleEvent.After},
 * {@link ProjectFileLifecycleEvent.Before}, {@link ParameterValueEvent.On},
 * {@link ParameterStructureLifecycleEvent.After}, and {@link UiHostCapabilityService#onUiHostReady}.</p>
 */
public final class RestPosePreviewController implements AutoCloseable {

    /** Contribution identifier registered on the top canvas horizontal strip. */
    public static final String CONTRIBUTION_ID = "rest-pose-preview.strip";

    /** Global rebindable action ID toggling Rest Pose preview. */
    public static final String ACTION_TOGGLE = "rest-pose-preview.toggle";

    /** Temporary global action ID bound to Escape while Rest Pose preview is active. */
    public static final String ACTION_EXIT = "rest-pose-preview.exit";

    /** Rebindable default keyboard shortcut for toggling Rest Pose preview. */
    public static final String DEFAULT_TOGGLE_SHORTCUT = "Alt+T";

    /** Keyboard shortcut bound while Rest Pose preview is active to losslessly exit preview. */
    public static final String ESCAPE_SHORTCUT = "Escape";

    /** Chip button control identifier for Rest Pose toggling. */
    public static final String CONTROL_TOGGLE_ID = "rest-pose-preview.toggle";

    private final PluginContext context;
    private final PluginLogger logger;
    private final UiHostCapabilityService uiHost;
    private final DisposableScope scope = new DisposableScope();
    private final Map<String, Map<ParameterId, Float>> savedPosesByDocument = new LinkedHashMap<>();

    private Registration activeContribution;
    private Registration activeEscapeAction;
    private HorizontalStripView lastPublishedView;
    private boolean lastPublishedVisible;
    private String lastActiveDocumentId;
    private boolean started;
    private boolean closed;

    /**
     * Creates a new Rest Pose preview controller bound to {@code context}.
     *
     * @param context plugin runtime context
     */
    public RestPosePreviewController(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(UiHostCapabilityService.unavailable());
    }

    /**
     * Registers the toggle command, subscribes to lifecycle events, and performs an initial refresh.
     */
    public synchronized void start() {
        if (started || closed) {
            return;
        }
        if (!uiHost.isAvailable()) {
            logger.warn("rest-pose-preview: UiHostCapabilityService is unavailable; rest pose preview disabled");
            return;
        }
        started = true;

        scope.register(context.actions()
                .register(
                        ACTION_TOGGLE,
                        ActionRegistry.Action.of(
                                ACTION_TOGGLE,
                                localizedText("restPose.action.toggle", "Toggle Rest Pose Preview"),
                                DEFAULT_TOGGLE_SHORTCUT,
                                actionContext -> toggleRestPose())));

        scope.register(context.eventBus()
                .subscribe(ProjectDocumentLifecycleEvent.Before.class, this::onProjectDocumentBefore));
        scope.register(context.eventBus().subscribe(ProjectFileLifecycleEvent.Before.class, this::onProjectFileBefore));
        scope.register(context.eventBus()
                .subscribe(
                        ProjectDocumentLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        this::onProjectDocumentAfter));
        scope.register(context.eventBus()
                .subscribe(ParameterValueEvent.On.class, EventThreadAffinity.UI, this::onParameterValueChanged));
        scope.register(context.eventBus()
                .subscribe(
                        ParameterStructureLifecycleEvent.After.class,
                        EventThreadAffinity.UI,
                        this::onParameterStructureAfter));
        scope.register(uiHost.onUiHostReady(this::refreshFromHost));

        refreshFromHost();
    }

    /**
     * Refreshes the Rest Pose status capsule from the active modeling document.
     */
    public synchronized void refreshFromHost() {
        if (!started || closed) {
            return;
        }
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        final String documentId = modelIdOrNull(model);
        final Parameters parameters = parametersOrNull(model);
        if (documentId == null || parameters == null || !isTransientPreviewSupported(parameters)) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        lastActiveDocumentId = documentId;
        final boolean previewActive = savedPosesByDocument.containsKey(documentId);
        syncEscapeAction(previewActive);
        publish(buildView(previewActive), true);
    }

    /**
     * Toggles between the saved Active Pose and Rest Pose (all parameters at default value)
     * without writing to Undo history or marking the document dirty.
     */
    public synchronized void toggleRestPose() {
        if (!started || closed) {
            return;
        }
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        final String documentId = modelIdOrNull(model);
        final Parameters parameters = parametersOrNull(model);
        if (documentId == null || parameters == null) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        lastActiveDocumentId = documentId;
        if (savedPosesByDocument.containsKey(documentId)) {
            restoreAndExitPreview(documentId, parameters, true);
        } else {
            enterRestPosePreview(documentId, parameters);
        }
    }

    /**
     * Exits Rest Pose preview for the active document if currently active and losslessly restores
     * the saved Active Pose.
     */
    public synchronized void exitRestPose() {
        if (!started || closed) {
            return;
        }
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        final String documentId = modelIdOrNull(model);
        final Parameters parameters = parametersOrNull(model);
        if (documentId == null || parameters == null) {
            syncEscapeAction(false);
            hideStrip();
            return;
        }
        if (!savedPosesByDocument.containsKey(documentId)) {
            syncEscapeAction(false);
            return;
        }
        restoreAndExitPreview(documentId, parameters, true);
    }

    /**
     * Reports whether Rest Pose preview is currently active for the given document identity.
     *
     * @param documentId model/document identity
     * @return {@code true} if a saved active pose snapshot is currently held for {@code documentId}
     */
    public synchronized boolean isPreviewActive(final String documentId) {
        return documentId != null && savedPosesByDocument.containsKey(documentId);
    }

    private void enterRestPosePreview(final String documentId, final Parameters parameters) {
        try {
            final List<Parameter> allParameters = parameters.all();
            final Map<ParameterId, Float> savedPose = new LinkedHashMap<>(allParameters.size());
            final Map<ParameterId, Float> restPose = new LinkedHashMap<>(allParameters.size());
            for (final Parameter parameter : allParameters) {
                if (parameter == null || parameter.id() == null) {
                    continue;
                }
                final ParameterId id = parameter.id();
                if (!savedPose.containsKey(id)) {
                    savedPose.put(id, Float.valueOf(parameter.getValue()));
                    restPose.put(id, Float.valueOf(parameter.getDefaultValue()));
                }
            }
            parameters.applyTransientValues(restPose);
            savedPosesByDocument.put(documentId, Map.copyOf(savedPose));
            syncEscapeAction(true);
            publish(buildView(true), true);
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            syncEscapeAction(false);
            hideStrip();
        }
    }

    private void restoreAndExitPreview(final String documentId, final Parameters parameters, final boolean publishUi) {
        final Map<ParameterId, Float> savedPose = savedPosesByDocument.remove(documentId);
        syncEscapeAction(false);
        if (savedPose == null) {
            return;
        }
        if (parameters != null && !savedPose.isEmpty()) {
            try {
                parameters.applyTransientValues(savedPose);
            } catch (IllegalStateException | UnsupportedOperationException | NoSuchElementException failure) {
                logger.warn("rest-pose-preview: failed to restore saved active pose: " + failure.getMessage());
                final boolean recovered = recoverAfterRestoreFailure(parameters, savedPose, failure);
                if (publishUi) {
                    if (recovered) {
                        publish(buildView(false), true);
                    } else {
                        hideStrip();
                    }
                }
                return;
            }
        }
        if (publishUi) {
            publish(buildView(false), true);
        }
    }

    private boolean recoverAfterRestoreFailure(
            final Parameters parameters, final Map<ParameterId, Float> savedPose, final RuntimeException failure) {
        final List<Parameter> liveParameters;
        try {
            liveParameters = parameters.all();
        } catch (IllegalStateException | UnsupportedOperationException rereadFailure) {
            logger.warn("rest-pose-preview: failed to re-read native parameters after restore failure: "
                    + rereadFailure.getMessage());
            return false;
        }
        final Map<ParameterId, Float> survivingSavedPose = new LinkedHashMap<>();
        for (final Parameter parameter : liveParameters) {
            if (parameter == null || parameter.id() == null) {
                continue;
            }
            // Force a fresh native read of each live parameter value.
            parameter.getValue();
            final Float savedValue = savedPose.get(parameter.id());
            if (savedValue != null) {
                survivingSavedPose.put(parameter.id(), savedValue);
            }
        }
        if (failure instanceof NoSuchElementException && !survivingSavedPose.isEmpty()) {
            try {
                parameters.applyTransientValues(survivingSavedPose);
                return true;
            } catch (IllegalStateException | UnsupportedOperationException | NoSuchElementException retryFailure) {
                logger.warn("rest-pose-preview: retry restore of surviving parameters failed: "
                        + retryFailure.getMessage());
            }
        }
        return false;
    }

    private synchronized void onProjectDocumentBefore(final ProjectDocumentLifecycleEvent.Before event) {
        if (!started || closed || event == null) {
            return;
        }
        final ProjectDocumentLifecycleEvent.Operation operation = event.operation();
        if (operation != ProjectDocumentLifecycleEvent.Operation.SAVE
                && operation != ProjectDocumentLifecycleEvent.Operation.CLOSE) {
            return;
        }
        restoreActiveDocumentBeforePersistence(
                event.documentId().orElse(null), operation == ProjectDocumentLifecycleEvent.Operation.CLOSE);
    }

    private synchronized void onProjectFileBefore(final ProjectFileLifecycleEvent.Before event) {
        if (!started || closed || event == null) {
            return;
        }
        if (event.operation().kind() != ProjectContentKind.MODEL) {
            return;
        }
        final ProjectFileOperationType operation = event.operation().operation();
        if (operation != ProjectFileOperationType.SAVE && operation != ProjectFileOperationType.CLOSE) {
            return;
        }
        restoreActiveDocumentBeforePersistence(
                event.operation().contentId().orElse(null), operation == ProjectFileOperationType.CLOSE);
    }

    private void restoreActiveDocumentBeforePersistence(final String eventDocumentId, final boolean closing) {
        final CubismModel model = activeModelOrNull();
        final String activeDocId = model != null ? modelIdOrNull(model) : null;
        final Parameters parameters = model != null ? parametersOrNull(model) : null;

        String targetDocId = null;
        if (activeDocId != null && savedPosesByDocument.containsKey(activeDocId)) {
            targetDocId = activeDocId;
        } else if (eventDocumentId != null && savedPosesByDocument.containsKey(eventDocumentId)) {
            targetDocId = eventDocumentId;
        } else if (lastActiveDocumentId != null && savedPosesByDocument.containsKey(lastActiveDocumentId)) {
            targetDocId = lastActiveDocumentId;
        }

        if (targetDocId == null) {
            return;
        }
        restoreAndExitPreview(targetDocId, parameters, !closing);
        if (closing) {
            hideStrip();
        }
    }

    private void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        synchronized (this) {
            if (!started || closed || event == null) {
                return;
            }
            if (event.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
                final String closedDocId = event.documentId().orElse(lastActiveDocumentId);
                if (closedDocId != null) {
                    savedPosesByDocument.remove(closedDocId);
                }
                if (Objects.equals(lastActiveDocumentId, closedDocId)) {
                    lastActiveDocumentId = null;
                }
                syncEscapeAction(false);
                hideStrip();
                return;
            }
        }
        refreshFromHost();
    }

    private synchronized void onParameterValueChanged(final ParameterValueEvent.On event) {
        if (!started || closed || event == null) {
            return;
        }
        final CubismModel model = activeModelOrNull();
        final String activeDocId = model != null ? modelIdOrNull(model) : lastActiveDocumentId;
        if (activeDocId == null || savedPosesByDocument.remove(activeDocId) == null) {
            return;
        }
        // User manually adjusted a parameter during preview: exit preview without overwriting their new value.
        syncEscapeAction(false);
        publish(buildView(false), true);
    }

    private synchronized void onParameterStructureAfter(final ParameterStructureLifecycleEvent.After event) {
        if (!started || closed || event == null || !event.succeeded()) {
            return;
        }
        final ParameterStructureLifecycleEvent.Operation op = event.operation();
        if (op != ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETER
                && op != ParameterStructureLifecycleEvent.Operation.CREATE_PARAMETERS_BATCH
                && op != ParameterStructureLifecycleEvent.Operation.COPY_PARAMETER
                && op != ParameterStructureLifecycleEvent.Operation.REMOVE_PARAMETER
                && op != ParameterStructureLifecycleEvent.Operation.REMOVE_PARAMETERS_BATCH) {
            return;
        }
        final boolean removedByModel = savedPosesByDocument.remove(event.modelIdentity()) != null;
        final CubismModel model = activeModelOrNull();
        final String activeDocId = model != null ? modelIdOrNull(model) : lastActiveDocumentId;
        final boolean removedActive = activeDocId != null && savedPosesByDocument.remove(activeDocId) != null;
        if (!removedByModel && !removedActive) {
            return;
        }
        syncEscapeAction(false);
        if (model != null) {
            publish(buildView(false), true);
        }
    }

    private HorizontalStripView buildView(final boolean previewActive) {
        final String label = previewActive
                ? localizedText("restPose.chip.active", "Rest Pose")
                : localizedText("restPose.chip.inactive", "Rest Pose");
        final String tooltip = previewActive
                ? localizedText(
                        "restPose.chip.tooltip.active",
                        "Rest Pose preview active (no Undo / clean document). Click, press Alt+T, or press Escape to"
                                + " restore Active Pose.")
                : localizedText(
                        "restPose.chip.tooltip.inactive",
                        "Click or press Alt+T to preview Rest Pose without modifying Undo history.");
        final HorizontalStripView.ChipButton chip = new HorizontalStripView.ChipButton(
                CONTROL_TOGGLE_ID, label, null, tooltip, "toggle", ACTION_TOGGLE, "", previewActive, true);
        return new HorizontalStripView(List.of(chip));
    }

    private void syncEscapeAction(final boolean shouldBeRegistered) {
        if (shouldBeRegistered) {
            if (activeEscapeAction != null) {
                return;
            }
            activeEscapeAction = context.actions()
                    .register(
                            ACTION_EXIT,
                            ActionRegistry.Action.of(
                                    ACTION_EXIT,
                                    localizedText("restPose.action.exit", "Exit Rest Pose Preview"),
                                    ESCAPE_SHORTCUT,
                                    actionContext -> exitRestPose()));
        } else {
            final Registration previous = activeEscapeAction;
            activeEscapeAction = null;
            closeQuietly(previous);
        }
    }

    private void hideStrip() {
        publish(HorizontalStripView.empty(), false);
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
        closeQuietly(previous);
    }

    private CubismModel activeModelOrNull() {
        final CubismModelAccess modelAccess = context.cubism().model();
        if (modelAccess == null || !modelAccess.isAvailable()) {
            return null;
        }
        try {
            return modelAccess.active();
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static String modelIdOrNull(final CubismModel model) {
        try {
            final ModelId id = model.id();
            return id != null && id.value() != null && !id.value().isBlank() ? id.value() : null;
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static Parameters parametersOrNull(final CubismModel model) {
        try {
            return model.parameters();
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static boolean isTransientPreviewSupported(final Parameters parameters) {
        try {
            parameters.applyTransientValues(Map.of());
            return true;
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return false;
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

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        if (started && !savedPosesByDocument.isEmpty()) {
            restoreActiveDocumentBeforePersistence(lastActiveDocumentId, true);
        }
        closed = true;
        started = false;
        savedPosesByDocument.clear();
        lastActiveDocumentId = null;
        syncEscapeAction(false);
        final Registration previous = activeContribution;
        activeContribution = null;
        lastPublishedView = null;
        lastPublishedVisible = false;
        closeQuietly(previous);
        try {
            scope.close();
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("RestPosePreviewController close failed", e);
        }
    }
}
