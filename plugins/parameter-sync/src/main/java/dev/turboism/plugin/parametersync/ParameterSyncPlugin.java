package dev.turboism.plugin.parametersync;

import dev.turboism.plugin.parametersync.domain.ParameterSyncData;
import dev.turboism.plugin.parametersync.domain.SyncRuleSet;
import dev.turboism.plugin.parametersync.service.ParameterSyncEngine;
import dev.turboism.plugin.parametersync.service.ParameterSyncStorage;
import dev.turboism.plugin.parametersync.ui.ParameterSyncDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Parameter Sync Plugin entrypoint.
 *
 * <p>Enables real-time synchronized value propagation between Cubism parameters
 * according to user-defined mapping rules, with cross-session persistence and
 * re-entrancy cycle prevention.</p>
 */
public final class ParameterSyncPlugin implements CubismPlugin {

    /** Action open sync. */
    public static final String ACTION_OPEN_SYNC = "parameter-sync.open";
    /** Action open manager. */
    public static final String ACTION_OPEN_MANAGER = "parameter-sync.open-manager";
    /** Action quick sync. */
    public static final String ACTION_QUICK_SYNC = "parameter-sync.quick-sync";
    /** Action toggle global. */
    public static final String ACTION_TOGGLE_GLOBAL = "parameter-sync.toggle-global";

    /** Context menu sync id. */
    public static final String CONTEXT_MENU_SYNC_ID = "parameter-sync.menu.sync";
    /** Context menu manager id. */
    public static final String CONTEXT_MENU_MANAGER_ID = "parameter-sync.menu.manager";
    /** Context menu quick sync id. */
    public static final String CONTEXT_MENU_QUICK_SYNC_ID = "parameter-sync.menu.quick-sync";

    private static final int MENU_PRIORITY = 85;
    private static final int WORKER_POOL_SIZE = 1;
    private static final int WORKER_QUEUE_CAPACITY = 64;
    private static final long WORKER_KEEP_ALIVE_SECONDS = 0L;
    private static final long SHUTDOWN_AWAIT_SECONDS = 2L;
    private static final float VALUE_CHANGE_TOLERANCE = 1e-4f;
    private static final String SYNC_TRANSACTION_LABEL = "Turboism: Parameter Sync";
    private static final String WORKER_THREAD_NAME = "parameter-sync-worker";

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n;
    private ExecutorService asyncExecutor;
    private ParameterSyncStorage storage;
    private ParameterSyncEngine engine;

    private final Map<String, SyncRuleSet> modelRuleSets = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<SyncRuleSet>> activeLoads = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<?>> pendingSaves = ConcurrentHashMap.newKeySet();
    private final Set<String> loadedGuids = ConcurrentHashMap.newKeySet();
    private final List<Registration> registrations = new ArrayList<>();
    private final AtomicBoolean enabled = new AtomicBoolean(false);

    private final ConcurrentHashMap<String, Float> pendingTargetValues = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Float> lastAppliedValues = new ConcurrentHashMap<>();
    private final AtomicBoolean syncScheduled = new AtomicBoolean(false);
    private final Map<String, Parameter> parameterCache = new ConcurrentHashMap<>();
    private volatile CubismModel cachedActiveModel;
    private volatile String cachedActiveModelGuid;
    private volatile ParameterSyncDialog activeDialog;

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.i18n = context.localization();
        this.asyncExecutor = new ThreadPoolExecutor(
                WORKER_POOL_SIZE,
                WORKER_POOL_SIZE,
                WORKER_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(WORKER_QUEUE_CAPACITY),
                runnable -> {
                    final Thread thread = new Thread(runnable, WORKER_THREAD_NAME);
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
        this.storage = new ParameterSyncStorage(context.storage(), logger, asyncExecutor);
        this.engine = new ParameterSyncEngine();
        logger.info("ParameterSyncPlugin initialized");
    }

    @Override
    public void enable() {
        if (!enabled.compareAndSet(false, true)) {
            return;
        }

        registerAction(ACTION_OPEN_SYNC, i18n.text("action.open.sync"), this::handleOpenSync);
        registerAction(ACTION_OPEN_MANAGER, i18n.text("action.open.sync"), this::handleOpenSync);
        registerAction(ACTION_QUICK_SYNC, i18n.text("action.open.sync"), this::handleOpenSync);
        registerAction(ACTION_TOGGLE_GLOBAL, i18n.text("action.toggle.global"), this::handleToggleGlobal);

        registerContextMenu(CONTEXT_MENU_SYNC_ID, ACTION_OPEN_SYNC, i18n.text("menu.parameter.sync"), MENU_PRIORITY);

        cachedActiveModel = null;
        cachedActiveModelGuid = null;
        parameterCache.clear();
        pendingTargetValues.clear();
        lastAppliedValues.clear();
        syncScheduled.set(false);
        preloadActiveModel();
        logger.info("ParameterSyncPlugin enabled");
    }

    @Override
    public void disable() {
        if (!enabled.compareAndSet(true, false)) {
            return;
        }

        closeActiveDialog();
        cachedActiveModel = null;
        cachedActiveModelGuid = null;
        parameterCache.clear();
        pendingTargetValues.clear();
        lastAppliedValues.clear();
        if (engine != null) {
            engine.suppressionGuard().clear();
        }
        syncScheduled.set(false);

        synchronized (registrations) {
            for (final Registration registration : registrations) {
                try {
                    registration.close();
                } catch (RuntimeException ignored) {
                }
            }
            registrations.clear();
        }
        logger.info("ParameterSyncPlugin disabled");
    }

    @Override
    public void shutdown() {
        disable();
        if (asyncExecutor != null) {
            try {
                CompletableFuture.allOf(pendingSaves.toArray(CompletableFuture[]::new))
                        .get(SHUTDOWN_AWAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException | TimeoutException failure) {
                logger.warn("Parameter sync persistence did not finish before shutdown: " + failure.getMessage());
            } finally {
                asyncExecutor.shutdown();
            }
        }
        logger.info("ParameterSyncPlugin shutdown");
    }

    // ── First-Class Turboism Event System Subscription ──

    /**
     * Subscribes to typed parameter value change events published by the runtime event broker.
     *
     * @param event the event
     */
    @SubscribeEvent
    public void onParameterChanged(final ParameterValueEvent.On event) {
        if (!enabled.get() || event == null) {
            return;
        }
        final Parameter parameter = event.parameter();
        if (parameter == null) {
            return;
        }
        handleParameterValueChanged(parameter, event.newValue());
    }

    private void handleParameterValueChanged(final Parameter parameter, final float newValue) {
        final String paramId = parameter.id().value();

        // 1. Programmatic write suppression: ignore events originating from our own sync writes
        if (engine.suppressionGuard().shouldSuppress(paramId, newValue)) {
            return;
        }
        lastAppliedValues.put(paramId, newValue);

        // 2. Fast active model and rule check (cached, zero full-runtime snapshotting)
        final CubismModel model = getOrResolveActiveModel();
        if (model == null) {
            return;
        }
        final String modelGuid;
        try {
            modelGuid = model.id().value();
        } catch (RuntimeException stale) {
            invalidateModelCache();
            return;
        }
        final SyncRuleSet ruleSet = modelRuleSets.get(modelGuid);
        if (ruleSet == null) {
            if (!loadedGuids.contains(modelGuid)) {
                ensureLoaded(modelGuid);
            }
            return;
        }
        if (!ruleSet.isGlobalEnabled()) {
            return;
        }
        if (ruleSet.findActiveRulesForParameter(paramId).isEmpty()) {
            return;
        }

        // 3. Plan sync in-memory (pure math, ~1 microsecond)
        final ParameterSyncEngine.SyncPlan plan =
                engine.planSync(paramId, newValue, ruleSet, id -> lookupCachedParameter(model, id));
        if (plan.isEmpty()) {
            return;
        }

        // 4. Conflate target values
        pendingTargetValues.putAll(plan.plannedValues());

        // 5. Schedule conflated flush on UI thread
        if (syncScheduled.compareAndSet(false, true)) {
            dispatchToUi(this::flushPendingSync);
        }
    }

    private record PendingWrite(String targetId, Parameter parameter, float currentVal, float targetVal) {}

    private void flushPendingSync() {
        try {
            if (!enabled.get()) {
                pendingTargetValues.clear();
                return;
            }
            final CubismModel model = getOrResolveActiveModel();
            if (model == null) {
                pendingTargetValues.clear();
                return;
            }

            final List<PendingWrite> writes = new ArrayList<>();
            for (final String targetId : new ArrayList<>(pendingTargetValues.keySet())) {
                final Float targetVal = pendingTargetValues.remove(targetId);
                if (targetVal == null) {
                    continue;
                }
                final Optional<Parameter> targetOpt = lookupCachedParameter(model, targetId);
                if (targetOpt.isEmpty()) {
                    continue;
                }
                final Parameter targetParam = targetOpt.get();
                final float currentVal;
                try {
                    currentVal = targetParam.getValue();
                    if (Math.abs(currentVal - targetVal) < VALUE_CHANGE_TOLERANCE) {
                        lastAppliedValues.put(targetId, targetVal);
                        continue;
                    }
                } catch (RuntimeException stale) {
                    parameterCache.remove(targetId);
                    continue;
                }
                writes.add(new PendingWrite(targetId, targetParam, currentVal, targetVal));
            }
            if (writes.isEmpty()) {
                return;
            }

            final AuthoringTransactionService transactions = authoringTransactionsOrNull();
            if (transactions == null) {
                applyPendingWrites(writes);
                return;
            }
            final AuthoringTransactionResult<Void> result =
                    transactions.execute(AuthoringTransactionOptions.of(SYNC_TRANSACTION_LABEL), () -> {
                        applyPendingWrites(writes);
                        return null;
                    });
            if (result.outcome() == AuthoringTransactionOutcome.UNAVAILABLE
                    || result.outcome() == AuthoringTransactionOutcome.REJECTED_SCOPE) {
                applyPendingWrites(writes);
            } else if (!result.successful()) {
                for (final PendingWrite write : writes) {
                    engine.suppressionGuard().clearParameter(write.targetId());
                    lastAppliedValues.remove(write.targetId(), write.targetVal());
                }
                logger.warn("Parameter sync transaction did not commit: outcome="
                        + result.outcome()
                        + result.diagnosticId().map(id -> " diagnostic=" + id).orElse(""));
            }
        } finally {
            syncScheduled.set(false);
            if (!pendingTargetValues.isEmpty() && syncScheduled.compareAndSet(false, true)) {
                dispatchToUi(this::flushPendingSync);
            }
        }
    }

    private AuthoringTransactionService authoringTransactionsOrNull() {
        try {
            return context.cubism().authoringTransactions();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void applyPendingWrites(final List<PendingWrite> writes) {
        for (final PendingWrite write : writes) {
            lastAppliedValues.put(write.targetId(), write.targetVal());
            engine.suppressionGuard().markProgrammaticWrite(write.targetId(), write.targetVal());
            try {
                write.parameter().setValue(write.targetVal());
                final float afterVal = write.parameter().getValue();
                if (Float.compare(write.currentVal(), afterVal) == 0) {
                    engine.suppressionGuard().clearParameter(write.targetId());
                    lastAppliedValues.remove(write.targetId(), write.targetVal());
                }
            } catch (RuntimeException ignored) {
                engine.suppressionGuard().clearParameter(write.targetId());
                lastAppliedValues.remove(write.targetId(), write.targetVal());
            }
        }
    }

    private Optional<Parameter> lookupCachedParameter(final CubismModel model, final String paramId) {
        if (paramId == null || model == null) {
            return Optional.empty();
        }
        final Parameter cached = parameterCache.get(paramId);
        if (cached != null) {
            try {
                // Probe live value state so handles invalidated by same-GUID reloads are evicted.
                cached.getValue();
                return Optional.of(cached);
            } catch (RuntimeException stale) {
                parameterCache.remove(paramId, cached);
            }
        }
        try {
            final Parameter resolved = model.parameters().find(new ParameterId(paramId));
            if (resolved != null) {
                parameterCache.put(paramId, resolved);
            }
            return Optional.ofNullable(resolved);
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private CubismModel getOrResolveActiveModel() {
        final Optional<CubismModel> active = activeModel();
        if (active.isEmpty()) {
            invalidateModelCache();
            return null;
        }
        final CubismModel model = active.get();
        final String guid;
        try {
            guid = model.id().value();
        } catch (RuntimeException failure) {
            invalidateModelCache();
            return null;
        }
        final String previousGuid = cachedActiveModelGuid;
        if (cachedActiveModel == null || !guid.equals(previousGuid)) {
            parameterCache.clear();
            pendingTargetValues.clear();
            lastAppliedValues.clear();
            cachedActiveModelGuid = guid;
            if (!loadedGuids.contains(guid)) {
                ensureLoaded(guid);
            }
        }
        cachedActiveModel = model;
        return model;
    }

    private void invalidateModelCache() {
        cachedActiveModel = null;
        cachedActiveModelGuid = null;
        parameterCache.clear();
    }

    private void closeActiveDialog() {
        final ParameterSyncDialog dialog = activeDialog;
        activeDialog = null;
        if (dialog != null) {
            try {
                dialog.dispose();
            } catch (RuntimeException ignored) {
            }
        }
    }

    // ── Model Lifecycle Events ──

    /**
     * Refreshes or clears the cached active model in response to model file lifecycle events.
     *
     * @param event the project file lifecycle event
     */
    @SubscribeEvent
    public void onProjectFileLifecycle(final ProjectFileLifecycleEvent.On event) {
        if (event == null || event.operation().kind() != ProjectContentKind.MODEL) {
            return;
        }
        final ProjectFileOperationType operation = event.operation().operation();
        if (operation == ProjectFileOperationType.OPEN || operation == ProjectFileOperationType.CREATE) {
            invalidateModelCache();
            preloadActiveModel();
        } else if (operation == ProjectFileOperationType.CLOSE) {
            invalidateModelCache();
        }
    }

    // ── Action Handlers ──

    private void handleOpenSync(final ActionRegistry.ActionContext actionContext) {
        final Optional<CubismModel> activeOpt = activeModel();
        if (activeOpt.isEmpty()) {
            notifyStatus("sync.no-model", "WARN", i18n.text("notify.no.active.model"));
            return;
        }
        final CubismModel model = activeOpt.get();
        final String modelGuid = model.id().value();
        final List<String> targetIds = resolveSelectedParameterIds(model, actionContext);
        final String focusedId = !targetIds.isEmpty() ? targetIds.get(0) : null;

        ensureLoaded(modelGuid)
                .thenAccept(ruleSet -> dispatchToUi(() -> {
                    if (!enabled.get()) {
                        return;
                    }
                    closeActiveDialog();
                    final ParameterSyncDialog dialog = new ParameterSyncDialog(
                            model, focusedId, ruleSet, this::saveRules, i18n, context.eventBus());
                    activeDialog = dialog;
                    dialog.setVisible(true);
                }));
    }

    private void handleToggleGlobal(final ActionRegistry.ActionContext actionContext) {
        final Optional<CubismModel> activeOpt = activeModel();
        if (activeOpt.isEmpty()) {
            notifyStatus("sync.no-model", "WARN", i18n.text("notify.no.active.model"));
            return;
        }
        final String modelGuid = activeOpt.get().id().value();
        ensureLoaded(modelGuid).thenAccept(ruleSet -> {
            final boolean newState = !ruleSet.isGlobalEnabled();
            ruleSet.setGlobalEnabled(newState);
            saveRules(modelGuid);
            final String messageKey = newState ? "notify.global.enabled" : "notify.global.disabled";
            notifyStatus("sync.toggle", "INFO", i18n.text(messageKey));
        });
    }

    // ── Rule Persistence & Cache ──

    /**
     * Returns the cached rule set, creating an empty set when needed.
     *
     * @param modelGuid the model guid
     * @return the rule set
     */
    public SyncRuleSet getRuleSet(final String modelGuid) {
        if (modelGuid == null) {
            return new SyncRuleSet();
        }
        return modelRuleSets.computeIfAbsent(modelGuid, k -> new SyncRuleSet());
    }

    /**
     * Loads and caches synchronization settings for the model, sharing in-flight loads.
     *
     * @param modelGuid the model guid
     * @return the ensure loaded
     */
    public CompletableFuture<SyncRuleSet> ensureLoaded(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return CompletableFuture.completedFuture(new SyncRuleSet());
        }
        if (loadedGuids.contains(modelGuid)) {
            return CompletableFuture.completedFuture(getRuleSet(modelGuid));
        }
        return activeLoads.computeIfAbsent(
                modelGuid,
                guid -> storage.load(guid)
                        .thenApply(data -> {
                            final SyncRuleSet set = getRuleSet(guid);
                            // Restore the persisted state even when no parameter is selected: an
                            // operator who clears every checkbox and pauses synchronization must
                            // still see that paused state after a restart. A slow read never wins
                            // over edits the operator already made in this session.
                            if (data != null) {
                                set.applyLoadedState(data.synchronizedParameterIds(), data.globalEnabled());
                            }
                            loadedGuids.add(guid);
                            return set;
                        })
                        .whenComplete((res, err) -> activeLoads.remove(guid))
                        .toCompletableFuture());
    }

    /**
     * Saves cached synchronization settings; returns false when no model settings exist.
     *
     * @param modelGuid the model guid
     * @return the save rules
     */
    public CompletableFuture<Boolean> saveRules(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return CompletableFuture.completedFuture(false);
        }
        final SyncRuleSet ruleSet = modelRuleSets.get(modelGuid);
        if (ruleSet == null) {
            return CompletableFuture.completedFuture(false);
        }
        loadedGuids.add(modelGuid);
        final ParameterSyncData data =
                ParameterSyncData.of(modelGuid, ruleSet.isGlobalEnabled(), ruleSet.synchronizedIds());
        final CompletableFuture<Boolean> save = storage.save(data).toCompletableFuture();
        pendingSaves.add(save);
        save.whenComplete((ignored, failure) -> pendingSaves.remove(save));
        return save;
    }

    private void preloadActiveModel() {
        activeModel().ifPresent(model -> ensureLoaded(model.id().value()));
    }

    /**
     * Returns the active model when the host model access is available.
     *
     * @return the active model
     */
    public Optional<CubismModel> activeModel() {
        if (context == null) {
            return Optional.empty();
        }
        try {
            final CubismModelAccess access = context.cubism().model();
            if (access == null || !access.isAvailable()) {
                return Optional.empty();
            }
            return Optional.ofNullable(access.active());
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    private void dispatchToUi(final Runnable work) {
        if (context == null) {
            return;
        }
        final UiScheduler scheduler = context.uiScheduler();
        if (scheduler != null) {
            scheduler.runOnUiThread(work);
        } else {
            work.run();
        }
    }

    private void registerAction(
            final String actionId,
            final String label,
            final java.util.function.Consumer<ActionRegistry.ActionContext> handler) {
        if (context == null) {
            return;
        }
        final Registration reg = context.actions().register(actionId, new ActionRegistry.Action() {
            @Override
            public String id() {
                return actionId;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public java.util.function.Consumer<ActionRegistry.ActionContext> handler() {
                return handler;
            }
        });
        synchronized (registrations) {
            registrations.add(reg);
        }
        context.disposableScope().register(reg);
    }

    private void registerContextMenu(final String id, final String actionId, final String label, final int priority) {
        context.services().find(ContextMenuRegistry.class).ifPresent(registry -> {
            final Registration reg = registry.contribute(new ContextMenuContribution(
                    id, actionId, label, "SYNC", Location.PARAMETER_TAB, Set.of(ObjectKind.PARAMETER), priority));
            synchronized (registrations) {
                registrations.add(reg);
            }
            context.disposableScope().register(reg);
        });
    }

    /**
     * Sends a status notification when a UI host service is available.
     *
     * @param id the id
     * @param severity the severity
     * @param message the message
     */
    public void notifyStatus(final String id, final String severity, final String message) {
        if (context == null) {
            return;
        }
        context.services()
                .find(UiHostCapabilityService.class)
                .ifPresent(ui -> ui.notifyStatus(new StatusNotification(id, severity, message)));
    }

    private List<String> resolveSelectedParameterIds(
            final CubismModel model, final ActionRegistry.ActionContext actionContext) {
        final Set<String> result = new HashSet<>();
        if (actionContext != null) {
            actionContext.contextMenuSelection().ifPresent(selection -> {
                for (final ContextMenuSelection.Item item : selection.items()) {
                    if (item.kind() == ObjectKind.PARAMETER) {
                        result.add(item.id());
                    }
                }
            });
        }
        if (result.isEmpty() && context != null) {
            try {
                final SelectionSnapshot selection = context.cubism().runtime().selection();
                selection.activeParameterId().ifPresent(result::add);
            } catch (RuntimeException ignored) {
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the parameter synchronization engine.
     *
     * @return the engine
     */
    public ParameterSyncEngine engine() {
        return engine;
    }

    /**
     * Returns the synchronization settings storage service.
     *
     * @return the storage
     */
    public ParameterSyncStorage storage() {
        return storage;
    }
}
