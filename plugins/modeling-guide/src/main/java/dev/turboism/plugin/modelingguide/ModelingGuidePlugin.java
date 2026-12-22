package dev.turboism.plugin.modelingguide;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Free-angle native modeling guides with persistent per-model angle overrides and a modeling-strip
 * direction-constraint toggle.
 *
 * <p>Native guides stay owned by Cubism. The plugin stores runtime angles in the shared gauge
 * service and persists them per model in plugin storage. Project open, history commits and guide
 * snapshot changes reconcile the stored map with the live guides.</p>
 */
public final class ModelingGuidePlugin implements TurboismPlugin {

    static final String BUTTON_ID = "modeling-guide.direction-constraint";
    static final String RESET_ANGLES_ACTION_ID = "modeling-guide.reset-angles";

    private static final String I18N_RESET_ANGLES = "action.reset_angles";

    private static final int BUTTON_ORDER = 30;
    private static final int STATE_OFF = 0;
    private static final int STATE_ON = 1;
    private static final String ICON_OFF = "icons/direction-constraint-off.png";
    private static final String ICON_ON = "icons/direction-constraint-on.png";
    private static final Duration SNAPSHOT_SYNC_DEBOUNCE = Duration.ofMillis(120);

    private final AtomicBoolean enabled = new AtomicBoolean();
    private final AtomicBoolean syncScheduled = new AtomicBoolean();
    private final AtomicLong loadGeneration = new AtomicLong();
    private final List<Registration> tracked = new ArrayList<>();

    private PluginContext context;
    private PluginLogger logger;
    private GuideAngleStore store;
    private volatile ModelingGuideService guideService;
    private volatile Registration buttonRegistration;
    private final Object delayedSyncLock = new Object();
    private Registration delayedSync;
    private volatile String loadedModelId;
    private volatile String pendingModelId;
    private volatile Map<String, Float> persistedAngles = Map.of();
    private volatile boolean anglesApplied;
    private volatile boolean observedGuidesForModel;
    private volatile boolean applyingAngles;
    private volatile boolean cleanupRegistered;
    private String persistedGuideFingerprint = "";

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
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
            track(context.eventBus().subscribe(HistoryLifecycleEvent.After.class, this::onHistoryAfter));
            track(context.eventBus().subscribe(ProjectDocumentLifecycleEvent.After.class, this::onDocumentAfter));
            track(guideService.observe(this::onGuidesObserved));
            registerResetAnglesAction();
            if (!cleanupRegistered) {
                context.disposableScope().register(this::cleanupUi);
                cleanupRegistered = true;
            }
            contributeConstraintButton(guideService.isDirectionConstraintEnabled());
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
        }
        closeTracked();
        cleanupUi();
        loadedModelId = null;
        pendingModelId = null;
        persistedAngles = Map.of();
        anglesApplied = false;
        observedGuidesForModel = false;
        persistedGuideFingerprint = "";
        logger.info("ModelingGuidePlugin disabled");
    }

    @Override
    public void shutdown() {
        disable();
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
        final Registration button = buttonRegistration;
        buttonRegistration = null;
        closeQuietly(button);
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

    private void registerResetAnglesAction() {
        final ActionRegistry actions = context == null ? null : context.actions();
        if (actions == null) {
            return;
        }
        final String label =
                context.localization() != null ? context.localization().text(I18N_RESET_ANGLES) : "Reset Guide Angles";
        try {
            track(actions.register(
                    RESET_ANGLES_ACTION_ID,
                    ActionRegistry.Action.of(RESET_ANGLES_ACTION_ID, label, ignored -> resetGuideAnglesExplicitly())));
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide reset action registration failed: " + failure.getMessage());
        }
    }

    /** Explicitly resets all guide angles for the active model and persists the reset. */
    void resetGuideAnglesExplicitly() {
        if (!enabled.get() || context == null) {
            return;
        }
        context.uiScheduler().runOnUiThread(() -> {
            final ModelingGuideService service = guideService;
            if (!enabled.get() || service == null || !service.isAvailable()) {
                return;
            }
            applyingAngles = true;
            try {
                service.resetGuideAngles();
            } catch (RuntimeException failure) {
                logger.warn("Modeling guide angle reset failed: " + failure.getMessage());
                return;
            } finally {
                applyingAngles = false;
            }
            final String modelId = activeModelId();
            if (modelId != null) {
                final List<ModelingGuide> live = service.guides();
                loadedModelId = modelId;
                anglesApplied = true;
                observedGuidesForModel = !live.isEmpty();
                reconcileLoaded(modelId, live);
            }
            logger.info("Modeling guide angles explicitly reset");
        });
    }

    private void toggleConstraint() {
        final ModelingGuideService service = guideService;
        if (!enabled.get() || service == null) {
            return;
        }
        try {
            final boolean next = !service.isDirectionConstraintEnabled();
            service.setDirectionConstraintEnabled(next);
            updateConstraintButton(next);
            logger.info("Modeling guide direction constraint=" + next);
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide constraint toggle failed: " + failure.getMessage());
        }
    }

    private void contributeConstraintButton(final boolean constraintEnabled) {
        if (context == null || buttonRegistration != null) {
            return;
        }
        try {
            final Map<Integer, UiRasterImage> icons = Map.of(
                    STATE_OFF, PluginIconImages.load(ModelingGuidePlugin.class, ICON_OFF),
                    STATE_ON, PluginIconImages.load(ModelingGuidePlugin.class, ICON_ON));
            buttonRegistration = context.services()
                    .require(ViewContextMenuRegistry.class)
                    .contributeStateButtons(
                            new ViewContextMenuRegistry.StateButtonContribution(
                                    BUTTON_ID,
                                    icons,
                                    constraintEnabled ? STATE_ON : STATE_OFF,
                                    ignored -> toggleConstraint()),
                            BUTTON_ORDER);
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide strip button contribution failed: " + failure.getMessage());
        }
    }

    private void updateConstraintButton(final boolean constraintEnabled) {
        if (context == null) {
            return;
        }
        try {
            context.services()
                    .require(ViewContextMenuRegistry.class)
                    .updateButtonState(BUTTON_ID, constraintEnabled ? STATE_ON : STATE_OFF);
        } catch (RuntimeException failure) {
            logger.warn("Modeling guide strip button update failed: " + failure.getMessage());
        }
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
            return;
        }
        if (!modelId.equals(loadedModelId)) {
            if (modelId.equals(pendingModelId)) {
                return;
            }
            beginLoad(modelId, guides);
            return;
        }
        if (!anglesApplied) {
            if (guides.isEmpty()) {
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
                }
            });
        });
    }

    private void applyLoadedAngles(final String modelId, final Map<String, Float> storedAngles) {
        final List<ModelingGuide> guides = guideService.guides();
        if (guides.isEmpty()) {
            return;
        }
        observedGuidesForModel = true;
        final Map<String, Float> desired = new TreeMap<>();
        boolean dirty = false;
        applyingAngles = true;
        try {
            for (final ModelingGuide guide : guides) {
                final GuideId id = guide.id();
                final Float stored = storedAngles.get(id.value());
                final float target;
                if (stored == null) {
                    target = baseAngle(guide.orientation());
                    dirty = true;
                } else {
                    target = ModelingGuide.normalizeAngleDegrees(stored);
                }
                if (Float.compare(target, guide.angleDegrees()) != 0) {
                    guideService.setGuideAngle(id, target);
                }
                desired.put(id.value(), ModelingGuide.normalizeAngleDegrees(target));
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
    }

    private void reconcileLoaded(final String modelId, final List<ModelingGuide> guides) {
        if (guides.isEmpty()) {
            if (observedGuidesForModel && !persistedAngles.isEmpty()) {
                persistedAngles = Map.of();
                persistedGuideFingerprint = "";
                saveModelAngles(modelId, persistedAngles);
            }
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

    private static float baseAngle(final GuideOrientation orientation) {
        return orientation.baseAngleDegrees();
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
}
