package dev.turboism.plugin.parameterlock;

import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteRowAction;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconAvailability;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Official Parameter Lock Plugin.
 *
 * <p>Protects Cubism parameter values from accidental slider manipulation, input,
 * or script mutation by replacing candidate values with the current unmodified value in
 * {@link ParameterValueEvent.Before}.</p>
 *
 * <p>Each parameter and parameter group row in the Parameters palette features an independent
 * native lock icon (matching Parts/Deformer row behavior). Parameter group rows recursively
 * control all descendant parameters across nested sub-groups, with cycle prevention. Context-menu
 * actions on the Parameter Tab remain supported as secondary entry points.</p>
 *
 * <p>Host model discovery and UI row action registrations are strictly dispatched on the
 * {@link UiScheduler} thread, while storage persistence runs on a background worker. Activation
 * checks and decoration refreshes are driven strictly by document, project-file, parameter
 * structure, and authoring-transaction lifecycle events with coalesced UI dispatch, using stable
 * document and model identities without redundant override rebuilds or background polling.</p>
 *
 * <p>Locks are workspace-local and persisted across editor sessions in {@code PluginStorage} under
 * {@code StorageRoot.STATE}, scoped by normalized document file identity with fallback to the
 * native model GUID ({@code CModelSource.guid}) for unsaved documents so "Save As" copies remain
 * independent.</p>
 */
public final class ParameterLockPlugin implements CubismPlugin {
    private static final long PRELOAD_BOUNDED_WAIT_MS = 50L;
    private static final int WORKER_CORE_POOL_SIZE = 1;
    private static final int WORKER_MAX_POOL_SIZE = 1;
    private static final long WORKER_KEEP_ALIVE_SECONDS = 0L;
    private static final int MAX_STORAGE_QUEUE_CAPACITY = 256;
    private static final long SHUTDOWN_DRAIN_TIMEOUT_SECONDS = 2L;
    private static final String WORKER_THREAD_NAME = "parameter-lock-worker";
    private static final String PARAM_ROW_KEY_PREFIX = "param:";
    private static final String GROUP_ROW_KEY_PREFIX = "group:";
    private static final String I18N_UNLOCK_PARAMETER = "row.action.unlock_parameter";
    private static final String I18N_LOCK_PARAMETER = "row.action.lock_parameter";
    private static final String I18N_EMPTY_GROUP = "row.action.empty_group";
    private static final String I18N_LOCK_ALL = "row.action.lock_all";
    private static final String I18N_UNLOCK_ALL = "row.action.unlock_all";

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n;
    private volatile ParameterLockState lockState;
    private ParameterLockStorage storage;
    private ExecutorService asyncExecutor;
    private final List<Registration> registrations = new ArrayList<>();
    private final Map<String, AppliedRowDecoration> activeRowDecorations = new ConcurrentHashMap<>();
    private final AtomicBoolean enabled = new AtomicBoolean(false);
    private final AtomicLong epoch = new AtomicLong(0);
    private volatile Map<String, CompletableFuture<ParameterLockData>> activeLoads = new ConcurrentHashMap<>();
    private final Set<CompletableFuture<?>> pendingSaves = ConcurrentHashMap.newKeySet();
    private volatile CompletableFuture<Void> activationReady = CompletableFuture.completedFuture(null);

    private final AtomicBoolean activationCheckScheduled = new AtomicBoolean(false);
    private final AtomicBoolean refreshRequested = new AtomicBoolean(false);
    private volatile ActivationKey currentActivationKey;
    private volatile boolean fullyDecorated = false;

    /** Tracks applied row state so refreshes skip redundant UI override rebuilds. */
    private record AppliedRowDecoration(
            Registration registration, PaletteRowAction.State state, String tooltip, boolean editingDisabled) {
        boolean matches(final PaletteRowAction.State targetState, final String targetTooltip, final boolean disabled) {
            return state == targetState && editingDisabled == disabled && Objects.equals(tooltip, targetTooltip);
        }
    }

    /**
     * Stable activation identity based on document, model, and storage scope IDs rather than host
     * wrappers. Host accessors like DynamicCubismModelAccess.active() instantiate a new SessionModel
     * wrapper on every read, so wrapper object identity must not participate in activation checks.
     */
    record ActivationKey(String documentId, String contentId, String modelGuid, String scopeKey) {
        ActivationKey {
            documentId = documentId == null ? "" : documentId;
            contentId = contentId == null ? "" : contentId;
            modelGuid = modelGuid == null ? "" : modelGuid;
            scopeKey = scopeKey == null ? "" : scopeKey;
        }
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.i18n = context.localization();
        this.asyncExecutor = new ThreadPoolExecutor(
                WORKER_CORE_POOL_SIZE,
                WORKER_MAX_POOL_SIZE,
                WORKER_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(MAX_STORAGE_QUEUE_CAPACITY),
                runnable -> {
                    final Thread thread = new Thread(runnable, WORKER_THREAD_NAME);
                    thread.setDaemon(true);
                    return thread;
                });
        this.lockState = new ParameterLockState();
        this.storage = new ParameterLockStorage(context.storage(), logger, asyncExecutor);
        context.disposableScope().register(this::clearRowDecorations);
        logger.info("ParameterLockPlugin initialized");
    }

    @Override
    public void enable() {
        if (!enabled.compareAndSet(false, true)) {
            return;
        }
        final long currentEpoch = epoch.incrementAndGet();
        activationReady = CompletableFuture.allOf(pendingSaves.toArray(CompletableFuture[]::new))
                .handle((ignored, failure) -> null);
        lockState = new ParameterLockState();
        activeLoads = new ConcurrentHashMap<>();
        currentActivationKey = null;
        fullyDecorated = false;
        activationCheckScheduled.set(false);
        refreshRequested.set(false);

        subscribeEvents();

        // Dispatch initial activation check on UI thread to match host thread affinity.
        scheduleActivationCheck(false);
        logger.info("ParameterLockPlugin enabled");
    }

    @Override
    public void disable() {
        if (!enabled.compareAndSet(true, false)) {
            return;
        }
        epoch.incrementAndGet();
        activationCheckScheduled.set(false);
        refreshRequested.set(false);

        clearRowDecorations();
        currentActivationKey = null;
        fullyDecorated = false;

        synchronized (registrations) {
            for (final Registration registration : registrations) {
                try {
                    registration.close();
                } catch (RuntimeException ignored) {
                }
            }
            registrations.clear();
        }
        logger.info("ParameterLockPlugin disabled: enforcement cleared, saved lock files preserved");
    }

    @Override
    public void shutdown() {
        disable();
        if (asyncExecutor != null) {
            try {
                CompletableFuture.allOf(pendingSaves.toArray(CompletableFuture[]::new))
                        .get(SHUTDOWN_DRAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
                logger.warn("Parameter lock persistence did not finish before shutdown: " + failure.getMessage());
            } finally {
                asyncExecutor.shutdown();
            }
        }
        logger.info("ParameterLockPlugin shutdown");
    }

    private void subscribeEvents() {
        final Registration paramSub =
                context.eventBus().subscribe(ParameterValueEvent.Before.class, this::onBeforeSetParameterValue);
        final Registration fileSub =
                context.eventBus().subscribe(ProjectFileLifecycleEvent.On.class, this::onProjectFileLifecycle);
        final Registration docSub = context.eventBus()
                .subscribe(ProjectDocumentLifecycleEvent.After.class, this::onProjectDocumentLifecycle);
        final Registration structureSub = context.eventBus()
                .subscribe(ParameterStructureLifecycleEvent.After.class, this::onParameterStructureLifecycle);
        final Registration txSub = context.eventBus()
                .subscribe(AuthoringTransactionLifecycleEvent.After.class, this::onAuthoringTransactionLifecycle);
        synchronized (registrations) {
            registrations.add(paramSub);
            registrations.add(fileSub);
            registrations.add(docSub);
            registrations.add(structureSub);
            registrations.add(txSub);
        }
        context.disposableScope().register(paramSub);
        context.disposableScope().register(fileSub);
        context.disposableScope().register(docSub);
        context.disposableScope().register(structureSub);
        context.disposableScope().register(txSub);
    }

    // ── Parameter Mutation Interception ──

    private void onBeforeSetParameterValue(final ParameterValueEvent.Before event) {
        if (!enabled.get() || event == null) {
            return;
        }
        final Parameter parameter = event.parameter();
        if (parameter == null) {
            return;
        }
        final String scopeKey = resolveCurrentActiveScopeKey();
        if (scopeKey == null) {
            return;
        }
        if (!lockState.hasLoaded(scopeKey)) {
            triggerAsyncPreload(scopeKey, activeModelGuidOrNull());
        }
        final String paramId = parameter.id().value();
        if (lockState.isLocked(scopeKey, paramId)) {
            event.setValue(parameter.getValue());
        }
    }

    // ── Model Lifecycle Events ──

    private void onProjectFileLifecycle(final ProjectFileLifecycleEvent.On event) {
        if (event == null || event.operation().kind() != ProjectContentKind.MODEL) {
            return;
        }
        final ProjectFileOperationType operation = event.operation().operation();
        if (operation == ProjectFileOperationType.OPEN
                || operation == ProjectFileOperationType.CREATE
                || operation == ProjectFileOperationType.SAVE
                || operation == ProjectFileOperationType.CLOSE) {
            scheduleActivationCheck(false);
        }
    }

    private void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent.After event) {
        if (!enabled.get() || event == null || !event.succeeded()) {
            return;
        }
        switch (event.operation()) {
            case CREATE, OPEN, SAVE, CLOSE, SWITCH_ACTIVE -> scheduleActivationCheck(false);
        }
    }

    private void onParameterStructureLifecycle(final ParameterStructureLifecycleEvent.After event) {
        if (!enabled.get() || event == null || !event.succeeded()) {
            return;
        }
        scheduleActivationCheck(true);
    }

    private void onAuthoringTransactionLifecycle(final AuthoringTransactionLifecycleEvent.After event) {
        if (!enabled.get() || event == null) {
            return;
        }
        final AuthoringTransactionOutcome outcome = event.outcome();
        if (outcome == AuthoringTransactionOutcome.ROLLED_BACK
                || outcome == AuthoringTransactionOutcome.RECOVERY_FAILED
                || !event.succeeded()) {
            scheduleActivationCheck(true);
        }
    }

    private void scheduleActivationCheck(final boolean forceRefresh) {
        if (!enabled.get()) {
            return;
        }
        if (forceRefresh) {
            refreshRequested.set(true);
        }
        if (!activationCheckScheduled.compareAndSet(false, true)) {
            return;
        }
        final long currentEpoch = epoch.get();
        boolean dispatched = false;
        try {
            dispatched = dispatchToUi(() -> {
                if (!enabled.get() || epoch.get() != currentEpoch) {
                    return;
                }
                activationCheckScheduled.set(false);
                final boolean needsRefresh = refreshRequested.getAndSet(false);
                checkActivationOnce(currentEpoch, needsRefresh);
            });
        } finally {
            if (!dispatched && epoch.get() == currentEpoch) {
                activationCheckScheduled.set(false);
            }
        }
    }

    // ── Internal Accessors for Tests & Integration ──

    ParameterLockState lockState() {
        return lockState;
    }

    ParameterLockStorage storage() {
        return storage;
    }

    boolean isParameterLocked(final String modelGuid, final String parameterId) {
        return lockState.isLocked(modelGuid, parameterId);
    }

    Map<String, Registration> activeRowRegistrations() {
        final Map<String, Registration> result = new LinkedHashMap<>();
        activeRowDecorations.forEach((key, decoration) -> result.put(key, decoration.registration()));
        return Collections.unmodifiableMap(result);
    }

    boolean isFullyDecorated() {
        return fullyDecorated;
    }

    ActivationKey currentActivationKey() {
        return currentActivationKey;
    }

    UiIconAvailability lockIconAvailability() {
        if (context == null) {
            return UiIconAvailability.SERVICE_UNAVAILABLE;
        }
        final UiResourceService resources =
                context.services().find(UiResourceService.class).orElse(null);
        if (resources == null) {
            return UiIconAvailability.SERVICE_UNAVAILABLE;
        }
        return resources.availability(resources.cubismIcon(CubismIcon.LOCK));
    }

    // ── Activation Checking & Lifecycle Coordination ──

    void checkActivation() {
        checkActivationOnce(epoch.get());
    }

    void checkActivationOnce() {
        checkActivationOnce(epoch.get());
    }

    void checkActivationOnce(final long currentEpoch) {
        checkActivationOnce(currentEpoch, false);
    }

    void checkActivationOnce(final long currentEpoch, final boolean forceRefresh) {
        if (!enabled.get() || epoch.get() != currentEpoch) {
            return;
        }
        final Optional<CubismModel> modelOpt = activeModelOrNull();
        if (modelOpt.isEmpty()) {
            if (currentActivationKey != null) {
                clearRowDecorations();
                currentActivationKey = null;
                fullyDecorated = false;
            }
            return;
        }

        final CubismModel model = modelOpt.get();
        final ActivationKey key = captureActivationKey(model);
        if (key == null) {
            // Defer decoration until document identity resolves to avoid stale-scope registrations.
            if (currentActivationKey != null) {
                clearRowDecorations();
                currentActivationKey = null;
            }
            fullyDecorated = false;
            return;
        }

        if (!Objects.equals(key, currentActivationKey)) {
            clearRowDecorations();
            currentActivationKey = key;
            fullyDecorated = false;
            loadAndDecorateActiveModel(model, key, currentEpoch);
        } else if (!fullyDecorated || forceRefresh) {
            loadAndDecorateActiveModel(model, key, currentEpoch);
        }
    }

    private void loadAndDecorateActiveModel(final CubismModel model, final ActivationKey key, final long currentEpoch) {
        if (!enabled.get() || epoch.get() != currentEpoch || model == null) {
            return;
        }
        final String modelGuid = model.id().value();
        final String scopeKey = key.scopeKey().isBlank() ? modelGuid : key.scopeKey();
        lockState.setActiveModel(scopeKey);

        if (lockState.hasLoaded(scopeKey)) {
            refreshDecorations(model, scopeKey);
            return;
        }

        final CompletableFuture<ParameterLockData> loadFuture = ensureLoaded(scopeKey, modelGuid);
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            try {
                loadFuture.get(PRELOAD_BOUNDED_WAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
                // Bounded wait expired or failed; post-load callback will reconcile when ready.
            }
            if (lockState.hasLoaded(scopeKey)) {
                dispatchToUi(() -> {
                    if (!enabled.get() || epoch.get() != currentEpoch) {
                        return;
                    }
                    final Optional<CubismModel> active = activeModelOrNull();
                    if (active.isPresent()) {
                        final ActivationKey currentKey = captureActivationKey(active.get());
                        if (Objects.equals(currentKey, key)) {
                            refreshDecorations(active.get(), scopeKey);
                        }
                    }
                });
                return;
            }
        }

        try {
            loadFuture
                    .thenAcceptAsync(
                            data -> {
                                dispatchToUi(() -> {
                                    if (!enabled.get() || epoch.get() != currentEpoch) {
                                        return;
                                    }
                                    final Optional<CubismModel> active = activeModelOrNull();
                                    if (active.isPresent()) {
                                        final ActivationKey currentKey = captureActivationKey(active.get());
                                        if (Objects.equals(currentKey, key)) {
                                            refreshDecorations(active.get(), scopeKey);
                                        }
                                    }
                                });
                            },
                            asyncExecutor)
                    .exceptionally(failure -> {
                        logger.warn("Could not decorate model after lock load: " + failure.getMessage());
                        return null;
                    });
        } catch (RejectedExecutionException rejected) {
            logger.warn("Could not schedule post-load decoration: " + rejected.getMessage());
        }
    }

    private ActivationKey captureActivationKey(final CubismModel model) {
        if (model == null) {
            return null;
        }
        final String modelGuid = model.id().value();
        if (modelGuid.isBlank()) {
            return null;
        }
        String docId = "";
        String contentId = "";
        DocumentSnapshot activeDoc = null;
        if (context != null) {
            try {
                final Optional<DocumentSnapshot> docOpt = context.cubism().activeDocument();
                if (docOpt.isPresent()) {
                    activeDoc = docOpt.get();
                    docId = activeDoc.documentId();
                    contentId = activeDoc.contentId().orElse("");
                } else {
                    // Document is not ready yet; defer activation to avoid decorating against stale scope
                    return null;
                }
            } catch (RuntimeException ignored) {
                return null;
            }
        }
        final String scopeKey = ParameterLockStorage.scopeKeyFor(activeDoc, modelGuid);
        return new ActivationKey(docId, contentId, modelGuid, scopeKey == null ? modelGuid : scopeKey);
    }

    // ── Row Leading Action Decoration & Group Hierarchy ──

    void refreshDecorations(final CubismModel model) {
        if (model == null) {
            return;
        }
        refreshDecorations(model, resolveScopeKeyFor(model));
    }

    private void refreshDecorations(final CubismModel model, final String scopeKey) {
        if (!enabled.get() || model == null || scopeKey == null || scopeKey.isBlank()) {
            return;
        }
        final Optional<CubismModel> active = activeModelOrNull();
        if (active.isEmpty() || !active.get().id().value().equals(model.id().value())) {
            return;
        }
        final Set<String> activeKeys = new HashSet<>();
        boolean allSucceeded = true;
        int rowsAttempted = 0;

        // 1. Decorate parameters
        try {
            final Parameters parameters = model.parameters();
            if (parameters != null) {
                for (final Parameter parameter : parameters.all()) {
                    rowsAttempted++;
                    final String paramId = parameter.id().value();
                    final String key = PARAM_ROW_KEY_PREFIX + paramId;
                    activeKeys.add(key);

                    final Optional<PaletteEntry> entryOpt;
                    try {
                        entryOpt = parameter.ui().parameterPaletteEntry();
                    } catch (RuntimeException failure) {
                        logger.debug(
                                "Failed to read parameter palette entry for " + paramId + ": " + failure.getMessage());
                        allSucceeded = false;
                        continue;
                    }
                    if (entryOpt.isEmpty()) {
                        allSucceeded = false;
                        continue;
                    }
                    final PaletteEntry entry = entryOpt.get();
                    final boolean locked = lockState.isLocked(scopeKey, paramId);
                    final PaletteRowAction.State state =
                            locked ? PaletteRowAction.State.LOCKED : PaletteRowAction.State.UNLOCKED;
                    final String tooltip = locked ? i18n.text(I18N_UNLOCK_PARAMETER) : i18n.text(I18N_LOCK_PARAMETER);
                    final AppliedRowDecoration existing = activeRowDecorations.get(key);
                    if (existing != null && existing.matches(state, tooltip, locked)) {
                        continue;
                    }
                    final PaletteRowAction action = new PaletteRowAction(
                            new UiIconRef(CubismIcon.LOCK),
                            state,
                            tooltip,
                            () -> handleParameterClick(model, paramId),
                            locked);

                    try {
                        final Registration newReg = entry.overrideLeadingAction(action);
                        final AppliedRowDecoration oldDecoration =
                                activeRowDecorations.put(key, new AppliedRowDecoration(newReg, state, tooltip, locked));
                        if (oldDecoration != null) {
                            try {
                                oldDecoration.registration().close();
                            } catch (RuntimeException ignored) {
                            }
                        }
                    } catch (RuntimeException failure) {
                        allSucceeded = false;
                        logger.warn("Failed to register leading action on parameter " + paramId + ": "
                                + failure.getMessage());
                    }
                }
            }
        } catch (RuntimeException failure) {
            allSucceeded = false;
            logger.debug("Failed to query model parameters: " + failure.getMessage());
        }

        // 2. Decorate parameter groups using a single-pass hierarchy index (O(P + G))
        try {
            final ParameterGroups groups = model.parameterGroups();
            if (groups != null) {
                final List<ParameterGroup> allGroups = groups.all();
                final GroupHierarchyIndex groupIndex = GroupHierarchyIndex.from(allGroups);
                for (final ParameterGroup group : allGroups) {
                    rowsAttempted++;
                    final ParameterGroupId groupIdObj = group.id();
                    final String groupId = groupIdObj.value();
                    final String key = GROUP_ROW_KEY_PREFIX + groupId;
                    activeKeys.add(key);

                    final Optional<PaletteEntry> entryOpt;
                    try {
                        entryOpt = group.ui().parameterPaletteEntry();
                    } catch (RuntimeException failure) {
                        logger.debug("Failed to read group palette entry for " + groupId + ": " + failure.getMessage());
                        allSucceeded = false;
                        continue;
                    }
                    if (entryOpt.isEmpty()) {
                        allSucceeded = false;
                        continue;
                    }
                    final PaletteEntry entry = entryOpt.get();
                    final Set<String> descendantIds = groupIndex.descendantsOf(groupIdObj);
                    final PaletteRowAction.State state;
                    final String tooltip;
                    final Runnable onClick;

                    if (descendantIds.isEmpty()) {
                        state = PaletteRowAction.State.UNLOCKED;
                        tooltip = i18n.text(I18N_EMPTY_GROUP);
                        onClick = () -> {};
                    } else {
                        long lockedCount = 0;
                        for (final String descId : descendantIds) {
                            if (lockState.isLocked(scopeKey, descId)) {
                                lockedCount++;
                            }
                        }
                        if (lockedCount == 0) {
                            state = PaletteRowAction.State.UNLOCKED;
                            tooltip = i18n.text(I18N_LOCK_ALL);
                            onClick = () -> handleGroupClick(model, groupIdObj, true);
                        } else if (lockedCount == descendantIds.size()) {
                            state = PaletteRowAction.State.LOCKED;
                            tooltip = i18n.text(I18N_UNLOCK_ALL);
                            onClick = () -> handleGroupClick(model, groupIdObj, false);
                        } else {
                            state = PaletteRowAction.State.MIXED;
                            tooltip = i18n.text(I18N_LOCK_ALL);
                            onClick = () -> handleGroupClick(model, groupIdObj, true);
                        }
                    }

                    final AppliedRowDecoration existing = activeRowDecorations.get(key);
                    if (existing != null && existing.matches(state, tooltip, false)) {
                        continue;
                    }
                    final PaletteRowAction action =
                            new PaletteRowAction(new UiIconRef(CubismIcon.LOCK), state, tooltip, onClick);

                    try {
                        final Registration newReg = entry.overrideLeadingAction(action);
                        final AppliedRowDecoration oldDecoration =
                                activeRowDecorations.put(key, new AppliedRowDecoration(newReg, state, tooltip, false));
                        if (oldDecoration != null) {
                            try {
                                oldDecoration.registration().close();
                            } catch (RuntimeException ignored) {
                            }
                        }
                    } catch (RuntimeException failure) {
                        allSucceeded = false;
                        logger.warn(
                                "Failed to register leading action on group " + groupId + ": " + failure.getMessage());
                    }
                }
            }
        } catch (RuntimeException failure) {
            allSucceeded = false;
            logger.debug("Failed to query model parameter groups: " + failure.getMessage());
        }

        // 3. Remove stale registrations
        final Iterator<Map.Entry<String, AppliedRowDecoration>> it =
                activeRowDecorations.entrySet().iterator();
        while (it.hasNext()) {
            final Map.Entry<String, AppliedRowDecoration> entry = it.next();
            if (!activeKeys.contains(entry.getKey())) {
                try {
                    entry.getValue().registration().close();
                } catch (RuntimeException ignored) {
                }
                it.remove();
            }
        }

        this.fullyDecorated = allSucceeded && (rowsAttempted == 0 || !activeRowDecorations.isEmpty());
    }

    private void clearRowDecorations() {
        for (final AppliedRowDecoration decoration : activeRowDecorations.values()) {
            if (decoration != null && decoration.registration() != null) {
                try {
                    decoration.registration().close();
                } catch (RuntimeException ignored) {
                }
            }
        }
        activeRowDecorations.clear();
    }

    void handleParameterClick(final CubismModel model, final String paramId) {
        if (!enabled.get() || model == null || paramId == null) {
            return;
        }
        final String modelGuid = model.id().value();
        final String scopeKey = resolveScopeKeyFor(model);
        final boolean newlyLocked = lockState.toggleLock(scopeKey, paramId);
        saveLocksAsync(scopeKey, modelGuid);
        logger.info("Toggled parameter lock for " + paramId + " on scope " + scopeKey + ": locked=" + newlyLocked);
        dispatchToUi(() -> refreshDecorations(model, scopeKey));
    }

    private void handleGroupClick(final CubismModel model, final ParameterGroupId groupId, final boolean lock) {
        if (!enabled.get() || model == null || groupId == null) {
            return;
        }
        final String modelGuid = model.id().value();
        final String scopeKey = resolveScopeKeyFor(model);
        final Set<String> descendantIds = collectDescendantParameterIds(model, groupId);
        if (descendantIds.isEmpty()) {
            return;
        }
        if (lock) {
            lockState.lockAll(scopeKey, descendantIds);
            logger.info("Locked all descendant parameters for group " + groupId.value() + " on scope " + scopeKey + ": "
                    + descendantIds);
        } else {
            lockState.unlockAll(scopeKey, descendantIds);
            logger.info("Unlocked all descendant parameters for group " + groupId.value() + " on scope " + scopeKey
                    + ": " + descendantIds);
        }
        saveLocksAsync(scopeKey, modelGuid);
        dispatchToUi(() -> refreshDecorations(model, scopeKey));
    }

    static Set<String> collectDescendantParameterIds(final CubismModel model, final ParameterGroupId groupId) {
        if (model == null || groupId == null) {
            return Set.of();
        }
        final ParameterGroups groups;
        try {
            groups = model.parameterGroups();
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
        if (groups == null) {
            return Set.of();
        }
        final List<ParameterGroup> allGroups;
        try {
            allGroups = groups.all();
        } catch (RuntimeException unavailable) {
            return Set.of();
        }
        return GroupHierarchyIndex.from(allGroups).descendantsOf(groupId);
    }

    /**
     * Single-pass parameter-group adjacency index with cycle-safe memoized descendant lookup.
     */
    private static final class GroupHierarchyIndex {
        private static final GroupHierarchyIndex EMPTY = new GroupHierarchyIndex(Map.of());

        private record GroupNode(List<String> directParameterIds, List<ParameterGroupId> childGroupIds) {}

        private final Map<ParameterGroupId, GroupNode> nodesById;
        private final Map<ParameterGroupId, Set<String>> descendantsCache = new HashMap<>();

        private GroupHierarchyIndex(final Map<ParameterGroupId, GroupNode> nodesById) {
            this.nodesById = nodesById;
        }

        static GroupHierarchyIndex from(final List<ParameterGroup> groups) {
            if (groups == null || groups.isEmpty()) {
                return EMPTY;
            }
            final Map<ParameterGroupId, GroupNode> nodes = new HashMap<>(groups.size());
            for (final ParameterGroup group : groups) {
                if (group == null) {
                    continue;
                }
                final ParameterGroupId id;
                try {
                    id = group.id();
                } catch (RuntimeException ignored) {
                    continue;
                }
                if (id == null) {
                    continue;
                }
                final List<String> directParams = new ArrayList<>();
                try {
                    for (final ParameterId paramId : group.parameterIds()) {
                        if (paramId != null && !paramId.value().isBlank()) {
                            directParams.add(paramId.value());
                        }
                    }
                } catch (RuntimeException ignored) {
                }
                final List<ParameterGroupId> childIds = new ArrayList<>();
                try {
                    for (final ParameterGroupId childId : group.childGroupIds()) {
                        if (childId != null) {
                            childIds.add(childId);
                        }
                    }
                } catch (RuntimeException ignored) {
                }
                nodes.put(id, new GroupNode(List.copyOf(directParams), List.copyOf(childIds)));
            }
            return new GroupHierarchyIndex(nodes);
        }

        Set<String> descendantsOf(final ParameterGroupId groupId) {
            if (groupId == null || !nodesById.containsKey(groupId)) {
                return Set.of();
            }
            final Set<String> cached = descendantsCache.get(groupId);
            if (cached != null) {
                return cached;
            }
            final Set<String> result = new LinkedHashSet<>();
            final Set<ParameterGroupId> visited = new HashSet<>();
            final boolean[] hitCycle = new boolean[] {false};
            collect(groupId, visited, result, hitCycle);
            final Set<String> immutable = Collections.unmodifiableSet(result);
            if (!hitCycle[0]) {
                descendantsCache.put(groupId, immutable);
            }
            return immutable;
        }

        private void collect(
                final ParameterGroupId groupId,
                final Set<ParameterGroupId> visited,
                final Set<String> accumulator,
                final boolean[] hitCycle) {
            if (groupId == null) {
                return;
            }
            final Set<String> cached = descendantsCache.get(groupId);
            if (cached != null) {
                accumulator.addAll(cached);
                return;
            }
            if (!visited.add(groupId)) {
                hitCycle[0] = true;
                return;
            }
            final GroupNode node = nodesById.get(groupId);
            if (node == null) {
                return;
            }
            accumulator.addAll(node.directParameterIds());
            for (final ParameterGroupId childId : node.childGroupIds()) {
                collect(childId, visited, accumulator, hitCycle);
            }
        }
    }

    private boolean dispatchToUi(final Runnable task) {
        if (!enabled.get()) {
            return false;
        }
        final PluginContext currentContext = this.context;
        if (currentContext == null) {
            return false;
        }
        final UiScheduler scheduler = currentContext.uiScheduler();
        if (scheduler != null) {
            scheduler.runOnUiThread(() -> {
                if (enabled.get()) {
                    task.run();
                }
            });
        } else {
            task.run();
        }
        return true;
    }

    // ── Internal Helpers ──

    private void triggerAsyncPreload(final String scopeKey, final String modelGuid) {
        ensureLoaded(scopeKey, modelGuid);
    }

    private CompletableFuture<ParameterLockData> ensureLoaded(final String scopeKey, final String modelGuid) {
        return ensureLoaded(scopeKey, modelGuid, lockState, activeLoads);
    }

    private CompletableFuture<ParameterLockData> ensureLoaded(
            final String scopeKey,
            final String modelGuid,
            final ParameterLockState state,
            final Map<String, CompletableFuture<ParameterLockData>> loads) {
        if (state.hasLoaded(scopeKey)) {
            return CompletableFuture.completedFuture(
                    ParameterLockData.of(scopeKey, state.getLockedParameters(scopeKey)));
        }
        // Capture known parameter IDs from current active model in memory if active matches modelGuid
        final Set<String> knownParamIds = captureModelParameterIds(modelGuid);

        return loads.computeIfAbsent(scopeKey, key -> {
            final CompletableFuture<ParameterLockData> outcome = new CompletableFuture<>();
            final CompletableFuture<Void> ready = activationReady;
            // Execute disk IO off the EDT so parameter writes never block UI threads.
            try {
                ready.thenComposeAsync(ignored -> storage.load(key, modelGuid), asyncExecutor)
                        .thenAcceptAsync(
                                data -> {
                                    final Set<String> candidateIds =
                                            data != null ? data.lockedParameterIds() : Set.of();
                                    final Set<String> validIds = !knownParamIds.isEmpty()
                                            ? filterCandidateIds(knownParamIds, candidateIds)
                                            : candidateIds;
                                    state.mergeLoadedLocks(key, validIds);
                                    outcome.complete(data);
                                    loads.remove(key, outcome);
                                },
                                asyncExecutor)
                        .exceptionally(failure -> {
                            logger.warn("Could not load parameter lock state: " + failure.getMessage());
                            // Mark scope loaded with empty defaults so unexpected read errors do not stall state.
                            state.mergeLoadedLocks(key, Set.of());
                            outcome.completeExceptionally(failure);
                            loads.remove(key, outcome);
                            return null;
                        });
            } catch (RejectedExecutionException rejected) {
                logger.warn("Could not schedule parameter lock load: " + rejected.getMessage());
                state.mergeLoadedLocks(key, Set.of());
                outcome.completeExceptionally(rejected);
                loads.remove(key, outcome);
            }
            return outcome;
        });
    }

    private Set<String> captureModelParameterIds(final String targetModelGuid) {
        final Optional<CubismModel> active = activeModelOrNull();
        if (active.isPresent() && active.get().id().value().equals(targetModelGuid)) {
            try {
                final Parameters params = active.get().parameters();
                if (params != null) {
                    final Set<String> ids = new HashSet<>();
                    for (final Parameter p : params.all()) {
                        ids.add(p.id().value());
                    }
                    return Collections.unmodifiableSet(ids);
                }
            } catch (RuntimeException ignored) {
            }
        }
        return Set.of();
    }

    private static Set<String> filterCandidateIds(final Set<String> validModelIds, final Set<String> candidateIds) {
        if (candidateIds == null || candidateIds.isEmpty()) {
            return Set.of();
        }
        final Set<String> filtered = new LinkedHashSet<>();
        for (final String id : candidateIds) {
            if (validModelIds.contains(id)) {
                filtered.add(id);
            }
        }
        return Collections.unmodifiableSet(filtered);
    }

    private void saveLocksAsync(final String scopeKey, final String modelGuid) {
        final ParameterLockState state = lockState;
        final Map<String, CompletableFuture<ParameterLockData>> loads = activeLoads;
        try {
            final CompletableFuture<Boolean> save = ensureLoaded(scopeKey, modelGuid, state, loads)
                    .thenComposeAsync(
                            loaded -> storage.save(ParameterLockData.of(scopeKey, state.getLockedParameters(scopeKey))),
                            asyncExecutor)
                    .toCompletableFuture();
            trackSave(save, scopeKey);
        } catch (RejectedExecutionException rejected) {
            logger.warn("Could not schedule parameter lock save for scope " + scopeKey + ": " + rejected.getMessage());
        }
    }

    private void trackSave(final CompletableFuture<Boolean> save, final String scopeKey) {
        pendingSaves.add(save);
        save.whenComplete((success, failure) -> {
            pendingSaves.remove(save);
            if (failure != null || !Boolean.TRUE.equals(success)) {
                logger.warn("Could not save parameter lock state for scope " + scopeKey);
            }
        });
    }

    private String resolveScopeKeyFor(final CubismModel model) {
        final String modelGuid = model.id().value();
        final String scopeKey = ParameterLockStorage.scopeKeyFor(activeDocumentOrNull(), modelGuid);
        return scopeKey == null ? modelGuid : scopeKey;
    }

    private String resolveCurrentActiveScopeKey() {
        final Optional<CubismModel> model = activeModelOrNull();
        if (model.isPresent()) {
            final String guid = model.get().id().value();
            if (guid != null && !guid.isBlank()) {
                final String scopeKey = ParameterLockStorage.scopeKeyFor(activeDocumentOrNull(), guid);
                if (scopeKey != null && !scopeKey.equals(lockState.activeModel())) {
                    lockState.setActiveModel(scopeKey);
                }
                return scopeKey;
            }
        }
        return null;
    }

    private String activeModelGuidOrNull() {
        return activeModelOrNull().map(m -> m.id().value()).orElse(null);
    }

    private DocumentSnapshot activeDocumentOrNull() {
        if (context == null) {
            return null;
        }
        try {
            return context.cubism().activeDocument().orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Optional<CubismModel> activeModelOrNull() {
        if (context == null) {
            return Optional.empty();
        }
        try {
            final CubismModelAccess access = context.cubism().model();
            if (access != null && access.isAvailable()) {
                return Optional.of(access.active());
            }
        } catch (RuntimeException ignored) {
        }
        return Optional.empty();
    }
}
