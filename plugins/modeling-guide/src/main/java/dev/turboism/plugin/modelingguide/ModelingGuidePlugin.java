package dev.turboism.plugin.modelingguide;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Free-angle native modeling guides with persistent per-model angle overrides and a main-toolbar
 * direction-constraint toggle.
 *
 * <p>Native guides stay owned by Cubism. The plugin stores runtime angles in the shared gauge
 * service and persists them per model in plugin storage. Project open, history commits and guide
 * snapshot changes reconcile the stored map with the live guides.</p>
 */
public final class ModelingGuidePlugin implements TurboismPlugin {

    static final String ACTION_CONSTRAINT_TOGGLE = "modeling-guide.constraint.toggle";
    static final String ACTION_ANGLE_APPLY = "modeling-guide.angle.apply";
    static final String TOOLBAR_CONTRIBUTION_ID = "modeling-guide.direction-constraint";
    static final String PANEL_ID = "modeling-guide.angles";
    static final String ANGLE_INPUT_PREFIX = "modeling-guide.angle.";

    private static final String PANEL_PLACEMENT = "side";
    private static final int PANEL_PRIORITY = 60;
    private static final int TOOLBAR_ORDER = 40;
    private static final String ICON_OFF = "icons/direction-constraint-off.png";
    private static final String ICON_ON = "icons/direction-constraint-on.png";
    private static final String ANGLE_FORMAT = "%.1f";
    private static final Duration SNAPSHOT_SYNC_DEBOUNCE = Duration.ofMillis(120);

    private final AtomicBoolean enabled = new AtomicBoolean();
    private final AtomicBoolean syncScheduled = new AtomicBoolean();
    private final AtomicLong loadGeneration = new AtomicLong();
    private final List<Registration> tracked = new ArrayList<>();

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;
    private GuideAngleStore store;
    private volatile ModelingGuideService guideService;
    private volatile Registration panelRegistration;
    private volatile Registration toolbarRegistration;
    private final Object delayedSyncLock = new Object();
    private Registration delayedSync;
    private volatile String loadedModelId;
    private volatile String pendingModelId;
    private volatile Map<String, Float> persistedAngles = Map.of();
    private volatile boolean anglesApplied;
    private volatile boolean observedGuidesForModel;
    private volatile boolean applyingAngles;
    private volatile boolean cleanupRegistered;
    private String renderedFingerprint = "";
    private String persistedGuideFingerprint = "";

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = context.localization();
        this.store = new GuideAngleStore(context.storage(), logger);
    }

    @Override
    public void enable() {
        if (!enabled.compareAndSet(false, true)) {
            return;
        }
        try {
            guideService = context.services().require(ModelingGuideService.class);
            if (!guideService.isAvailable()) {
                throw new IllegalStateException("native modeling guide service is unavailable");
            }
            registerAction(
                    ACTION_CONSTRAINT_TOGGLE,
                    "action.constraint.toggle",
                    event -> scheduleOnUi(this::toggleConstraint));
            registerAction(ACTION_ANGLE_APPLY, "action.angle.apply", this::handleAngleAction);
            track(context.eventBus().subscribe(HistoryLifecycleEvent.After.class, this::onHistoryAfter));
            track(context.eventBus().subscribe(ProjectDocumentLifecycleEvent.After.class, this::onDocumentAfter));
            track(guideService.observe(this::onGuidesObserved));
            if (!cleanupRegistered) {
                context.disposableScope().register(this::cleanupUi);
                cleanupRegistered = true;
            }
            publishToolbar(guideService.isDirectionConstraintEnabled());
            refreshPanel(guideService.guides());
            scheduleSync();
            logger.info("ModelingGuidePlugin enabled");
        } catch (RuntimeException | Error failure) {
            enabled.set(false);
            closeTracked();
            cleanupUi();
            throw failure;
        }
    }

    @Override
    public void disable() {
        if (!enabled.compareAndSet(true, false)) {
            return;
        }
        loadGeneration.incrementAndGet();
        final ModelingGuideService service = guideService;
        if (service != null && service.isAvailable()) {
            try {
                service.setDirectionConstraintEnabled(false);
            } catch (RuntimeException failure) {
                logger.warn("Modeling guide constraint reset failed: " + failure.getMessage());
            }
            try {
                service.resetGuideAngles();
            } catch (RuntimeException failure) {
                logger.warn("Modeling guide angle reset failed: " + failure.getMessage());
            }
        }
        closeTracked();
        cleanupUi();
        loadedModelId = null;
        pendingModelId = null;
        persistedAngles = Map.of();
        anglesApplied = false;
        observedGuidesForModel = false;
        renderedFingerprint = "";
        persistedGuideFingerprint = "";
        logger.info("ModelingGuidePlugin disabled");
    }

    @Override
    public void shutdown() {
        disable();
    }

    private void registerAction(
            final String id,
            final String labelKey,
            final java.util.function.Consumer<ActionRegistry.ActionContext> handler) {
        final String label = localization.text(labelKey, id);
        track(context.actions().register(id, ActionRegistry.Action.of(id, label, handler)));
    }

    private void track(final Registration registration) {
        if (registration == null) {
            return;
        }
        tracked.add(context.disposableScope().register(registration));
    }

    private void closeTracked() {
        for (int index = tracked.size() - 1; index >= 0; index--) {
            closeQuietly(tracked.remove(index));
        }
    }

    private void cleanupUi() {
        synchronized (delayedSyncLock) {
            closeQuietly(delayedSync);
            delayedSync = null;
        }
        final Registration panel = panelRegistration;
        panelRegistration = null;
        closeQuietly(panel);
        final Registration toolbar = toolbarRegistration;
        toolbarRegistration = null;
        closeQuietly(toolbar);
        syncScheduled.set(false);
    }

    private void closeQuietly(final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide registration cleanup failed: " + failure.getMessage());
        }
    }

    private void toggleConstraint() {
        final ModelingGuideService service = guideService;
        if (!enabled.get() || service == null) {
            return;
        }
        try {
            final boolean next = !service.isDirectionConstraintEnabled();
            service.setDirectionConstraintEnabled(next);
            publishToolbar(next);
            logger.info("Modeling guide direction constraint=" + next);
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide constraint toggle failed: " + failure.getMessage());
        }
    }

    private void publishToolbar(final boolean constraintEnabled) {
        if (context == null) {
            return;
        }
        closeQuietly(toolbarRegistration);
        toolbarRegistration = null;
        try {
            final String normal = constraintEnabled ? ICON_ON : ICON_OFF;
            final MainToolbarRegistry.IconVariants icons = MainToolbarRegistry.IconVariants.normal(normal);
            toolbarRegistration = context.services()
                    .require(MainToolbarRegistry.class)
                    .contributeButton(new MainToolbarRegistry.MainToolbarButtonContribution(
                            TOOLBAR_CONTRIBUTION_ID,
                            ACTION_CONSTRAINT_TOGGLE,
                            localization.text("toolbar.constraint.label", "Direction Constraint"),
                            localization.text("toolbar.constraint.tooltip", "Constrain movement along guide lines"),
                            icons,
                            MainToolbarRegistry.Placement.after(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                            TOOLBAR_ORDER));
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide toolbar contribution failed: " + failure.getMessage());
        }
    }

    private void handleAngleAction(final ActionRegistry.ActionContext invocation) {
        final Optional<UiActionEvent> event = invocation == null ? Optional.empty() : invocation.uiEvent();
        if (event.isEmpty() || !(event.get().value() instanceof UiActionEvent.TextValue text)) {
            return;
        }
        final String sourceId = event.get().sourceId();
        if (!sourceId.startsWith(ANGLE_INPUT_PREFIX)) {
            return;
        }
        final String guideId = sourceId.substring(ANGLE_INPUT_PREFIX.length());
        if (guideId.isBlank()) {
            return;
        }
        final String rawAngle = text.value();
        scheduleOnUi(() -> applyAngleText(guideId, rawAngle));
    }

    private void applyAngleText(final String guideId, final String rawAngle) {
        if (!enabled.get()) {
            return;
        }
        final float parsed;
        try {
            parsed = Float.parseFloat(rawAngle.trim().replace(',', '.'));
        } catch (NumberFormatException invalid) {
            logger.warn("Modeling guide angle input rejected: " + rawAngle);
            refreshPanel(guideService.guides());
            return;
        }
        if (!Float.isFinite(parsed)) {
            refreshPanel(guideService.guides());
            return;
        }
        final boolean applied;
        try {
            applied = guideService.setGuideAngle(GuideId.of(guideId), parsed);
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide angle apply failed: " + failure.getMessage());
            refreshPanel(guideService.guides());
            return;
        }
        if (!applied) {
            logger.warn("Modeling guide angle target not found: " + guideId);
            refreshPanel(guideService.guides());
            return;
        }
        final List<ModelingGuide> snapshot = guideService.guides();
        persistSnapshot(snapshot);
        refreshPanel(snapshot);
    }

    private void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        if (!enabled.get() || !event.succeeded()) {
            return;
        }
        if (event.kind() == HistoryLifecycleEvent.Kind.RECORD
                || event.kind() == HistoryLifecycleEvent.Kind.TRANSACTION
                || event.kind() == HistoryLifecycleEvent.Kind.UNDO
                || event.kind() == HistoryLifecycleEvent.Kind.REDO
                || event.kind() == HistoryLifecycleEvent.Kind.MOVE_TO) {
            scheduleSync();
        }
    }

    private void onDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        if (!enabled.get() || !event.succeeded()) {
            return;
        }
        switch (event.operation()) {
            case OPEN, CREATE, SWITCH_ACTIVE, SAVE, CLOSE -> scheduleSync();
        }
    }

    private void onGuidesObserved(final List<ModelingGuide> guides) {
        if (!enabled.get() || applyingAngles) {
            return;
        }
        scheduleDelayedSync();
    }

    private void scheduleDelayedSync() {
        if (!enabled.get()) {
            return;
        }
        synchronized (delayedSyncLock) {
            closeQuietly(delayedSync);
            try {
                delayedSync = context.uiScheduler()
                        .runOnUiThreadLater(
                                () -> {
                                    synchronized (delayedSyncLock) {
                                        delayedSync = null;
                                    }
                                    if (!enabled.get()) {
                                        return;
                                    }
                                    syncScheduled.set(false);
                                    syncOnUi();
                                },
                                SNAPSHOT_SYNC_DEBOUNCE);
            } catch (RuntimeException failure) {
                delayedSync = null;
                scheduleSync();
            }
        }
    }

    private void scheduleSync() {
        if (!enabled.get() || !syncScheduled.compareAndSet(false, true)) {
            return;
        }
        try {
            context.uiScheduler().runOnUiThread(() -> {
                syncScheduled.set(false);
                if (enabled.get()) {
                    syncOnUi();
                }
            });
        } catch (RuntimeException failure) {
            syncScheduled.set(false);
            logger.warn("Modeling guide sync schedule failed: " + failure.getMessage());
        }
    }

    private void scheduleOnUi(final Runnable task) {
        try {
            context.uiScheduler().runOnUiThread(() -> {
                if (enabled.get()) {
                    task.run();
                }
            });
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide UI task failed: " + failure.getMessage());
        }
    }

    private void syncOnUi() {
        if (!enabled.get() || guideService == null) {
            return;
        }
        final String modelId = activeModelId();
        final List<ModelingGuide> guides = guideService.guides();
        if (modelId == null) {
            loadedModelId = null;
            pendingModelId = null;
            persistedAngles = Map.of();
            persistedGuideFingerprint = "";
            anglesApplied = false;
            observedGuidesForModel = false;
            refreshPanel(List.of());
            return;
        }
        if (!modelId.equals(loadedModelId)) {
            if (modelId.equals(pendingModelId)) {
                refreshPanel(guides);
                return;
            }
            beginLoad(modelId, guides);
            return;
        }
        if (!anglesApplied) {
            if (guides.isEmpty()) {
                refreshPanel(guides);
                return;
            }
            applyLoadedAngles(modelId, persistedAngles);
            return;
        }
        reconcileLoaded(modelId, guides);
    }

    private void beginLoad(final String modelId, final List<ModelingGuide> guides) {
        final long generation = loadGeneration.incrementAndGet();
        pendingModelId = modelId;
        loadedModelId = null;
        anglesApplied = false;
        observedGuidesForModel = !guides.isEmpty();
        refreshPanel(guides);
        store.load(modelId).whenComplete((loaded, failure) -> {
            if (!enabled.get() || loadGeneration.get() != generation) {
                return;
            }
            context.uiScheduler().runOnUiThread(() -> {
                if (!enabled.get() || loadGeneration.get() != generation) {
                    return;
                }
                pendingModelId = null;
                if (!modelId.equals(activeModelId())) {
                    scheduleSync();
                    return;
                }
                persistedAngles = Map.copyOf(loaded);
                loadedModelId = modelId;
                final List<ModelingGuide> live = guideService.guides();
                observedGuidesForModel = observedGuidesForModel || !live.isEmpty();
                if (!live.isEmpty()) {
                    applyLoadedAngles(modelId, persistedAngles);
                } else {
                    refreshPanel(live);
                }
            });
        });
    }

    private void applyLoadedAngles(final String modelId, final Map<String, Float> storedAngles) {
        final List<ModelingGuide> guides = guideService.guides();
        if (guides.isEmpty()) {
            refreshPanel(guides);
            return;
        }
        observedGuidesForModel = true;
        final Map<String, Float> desired = new TreeMap<>();
        boolean dirty = false;
        applyingAngles = true;
        try {
            for (final ModelingGuide guide : guides) {
                final String id = guide.id().value();
                final Float stored = storedAngles.get(id);
                final float target;
                if (stored == null) {
                    target = guide.orientation().baseAngleDegrees();
                    dirty = true;
                } else {
                    target = ModelingGuide.normalizeAngleDegrees(stored);
                }
                if (Float.compare(target, guide.angleDegrees()) != 0) {
                    guideService.setGuideAngle(guide.id(), target);
                }
                desired.put(id, ModelingGuide.normalizeAngleDegrees(target));
            }
        } finally {
            applyingAngles = false;
        }
        if (storedAngles.keySet().stream().anyMatch(id -> !desired.containsKey(id))) {
            dirty = true;
        }
        persistedAngles = Map.copyOf(desired);
        anglesApplied = true;
        final List<ModelingGuide> applied = guideService.guides();
        persistedGuideFingerprint = snapshotFingerprint(applied);
        if (dirty) {
            saveModelAngles(modelId, persistedAngles);
        }
        refreshPanel(applied);
    }

    private void reconcileLoaded(final String modelId, final List<ModelingGuide> guides) {
        if (guides.isEmpty()) {
            if (observedGuidesForModel && !persistedAngles.isEmpty()) {
                persistedAngles = Map.of();
                persistedGuideFingerprint = "";
                saveModelAngles(modelId, persistedAngles);
            }
            refreshPanel(guides);
            return;
        }
        observedGuidesForModel = true;
        final Map<String, Float> desired = new TreeMap<>();
        for (final ModelingGuide guide : guides) {
            desired.put(guide.id().value(), ModelingGuide.normalizeAngleDegrees(guide.angleDegrees()));
        }
        final String fingerprint = snapshotFingerprint(guides);
        final boolean changed = !desired.equals(persistedAngles) || !fingerprint.equals(persistedGuideFingerprint);
        persistedAngles = Map.copyOf(desired);
        persistedGuideFingerprint = fingerprint;
        if (changed) {
            saveModelAngles(modelId, persistedAngles);
        }
        refreshPanel(guides);
    }

    private void persistSnapshot(final List<ModelingGuide> snapshot) {
        final String modelId = loadedModelId;
        if (modelId == null || snapshot.isEmpty()) {
            return;
        }
        final Map<String, Float> angles = new TreeMap<>();
        for (final ModelingGuide guide : snapshot) {
            angles.put(guide.id().value(), ModelingGuide.normalizeAngleDegrees(guide.angleDegrees()));
        }
        persistedAngles = Map.copyOf(angles);
        persistedGuideFingerprint = snapshotFingerprint(snapshot);
        saveModelAngles(modelId, persistedAngles);
    }

    private void saveModelAngles(final String modelId, final Map<String, Float> angles) {
        final GuideAngleStore target = store;
        if (target == null || modelId == null || modelId.isBlank()) {
            return;
        }
        target.save(modelId, angles).whenComplete((written, failure) -> {
            if (failure != null) {
                logger.warn("Modeling guide angle save failed: " + failure.getMessage());
            } else if (!Boolean.TRUE.equals(written)) {
                logger.warn("Modeling guide angle save was refused for model " + modelId);
            }
        });
    }

    private String activeModelId() {
        try {
            if (!context.cubism().model().isAvailable()) {
                return null;
            }
            final String value = context.cubism().model().active().id().value();
            return value == null || value.isBlank() ? null : value;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private void refreshPanel(final List<ModelingGuide> guides) {
        final List<ModelingGuide> snapshot = List.copyOf(guides == null ? List.of() : guides);
        final String fingerprint = fingerprint(snapshot);
        if (panelRegistration != null && fingerprint.equals(renderedFingerprint)) {
            return;
        }
        final PanelView content = renderPanel(snapshot);
        try {
            panelRegistration = context.services()
                    .require(UiHostCapabilityService.class)
                    .contributeEmbeddedPanel(new EmbeddedPanelContribution(
                            PANEL_ID,
                            localization.text("panel.title", "Guide Angles"),
                            PANEL_PLACEMENT,
                            PANEL_PRIORITY,
                            PanelView.scroll(content),
                            false));
            renderedFingerprint = fingerprint;
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide panel contribution failed: " + failure.getMessage());
        }
    }

    private PanelView renderPanel(final List<ModelingGuide> guides) {
        final String angleLabel = localization.text("panel.angle.label", "Angle (°)");
        if (guides.isEmpty()) {
            return PanelView.column(
                    PanelView.text(localization.text("panel.title", "Guide Angles")),
                    PanelView.text(
                            localization.text(
                                    "panel.hint",
                                    "Select a guide in Guide Settings, then drag the diamond handle on the canvas to rotate it."),
                            true),
                    PanelView.separator(),
                    PanelView.text(localization.text("panel.empty", "Add guides from the canvas context menu.")));
        }
        final List<PanelView> rows = new ArrayList<>();
        rows.add(PanelView.text(localization.text("panel.title", "Guide Angles")));
        rows.add(PanelView.text(
                localization.text(
                        "panel.hint",
                        "Select a guide in Guide Settings, then drag the diamond handle on the canvas to rotate it."),
                true));
        rows.add(PanelView.separator());
        boolean first = true;
        for (final ModelingGuide guide : guides) {
            if (!first) {
                rows.add(PanelView.separator());
            }
            first = false;
            final String orientation = guide.orientation() == GuideOrientation.HORIZONTAL
                    ? localization.text("panel.orientation.horizontal", "Horizontal")
                    : localization.text("panel.orientation.vertical", "Vertical");
            final String description = orientation + " " + String.format(Locale.ROOT, ANGLE_FORMAT, guide.position());
            rows.add(PanelView.column(
                    PanelView.text(description),
                    PanelView.textInput(
                            ANGLE_INPUT_PREFIX + guide.id().value(),
                            angleLabel,
                            String.format(Locale.ROOT, ANGLE_FORMAT, guide.angleDegrees()),
                            ACTION_ANGLE_APPLY)));
        }
        return PanelView.column(rows.toArray(PanelView[]::new));
    }

    private static String snapshotFingerprint(final List<ModelingGuide> guides) {
        final StringBuilder builder = new StringBuilder();
        for (final ModelingGuide guide : guides) {
            builder.append(guide.id().value())
                    .append('|')
                    .append(guide.orientation().name())
                    .append('|')
                    .append(Float.toString(guide.position()))
                    .append('|')
                    .append(Float.toString(guide.angleDegrees()))
                    .append(';');
        }
        return builder.toString();
    }

    private static String fingerprint(final List<ModelingGuide> guides) {
        final StringBuilder builder = new StringBuilder();
        for (final ModelingGuide guide : guides) {
            builder.append(guide.id().value())
                    .append('|')
                    .append(guide.orientation().name())
                    .append('|')
                    .append(String.format(Locale.ROOT, ANGLE_FORMAT, guide.position()))
                    .append('|')
                    .append(String.format(Locale.ROOT, ANGLE_FORMAT, guide.angleDegrees()))
                    .append(';');
        }
        return builder.toString();
    }
}
