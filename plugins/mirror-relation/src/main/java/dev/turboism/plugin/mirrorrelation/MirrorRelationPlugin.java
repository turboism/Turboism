package dev.turboism.plugin.mirrorrelation;

import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationPersistenceCoordinator;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.ActiveRelation;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.TopologyPrecheck;
import dev.turboism.plugin.mirrorrelation.ui.MirrorRelationDialogCoordinator;
import dev.turboism.plugin.mirrorrelation.ui.MirrorRelationInspectorController;
import dev.turboism.plugin.mirrorrelation.ui.MirrorRelationPartsTreeBridge;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Official Turboism plugin delivering Glue-inspired bidirectional Mirror Relations for ArtMeshes,
 * Warp Deformers, and Rotation Deformers with Parts tree custom object integration.
 */
public final class MirrorRelationPlugin implements CubismPlugin {

    static final String CUSTOM_TYPE_ID = "dev.turboism.mirror-relation";
    private static final String ACTION_DUPLICATE_AND_LINK = "mirror-relation.duplicate-and-link";
    private static final String ACTION_LINK_EXISTING = "mirror-relation.link-existing";
    private static final String ACTION_EDIT_SELECTION = "mirror-relation.edit-selection";
    private static final String ACTION_UNBIND_SELECTION = "mirror-relation.unbind-selection";

    private static final int MENU_PRIORITY_DUPLICATE = 210;
    private static final int MENU_PRIORITY_LINK = 211;
    private static final int MENU_PRIORITY_EDIT = 212;
    private static final int MENU_PRIORITY_UNBIND = 213;
    private static final char MODEL_SCOPE_SEPARATOR = '@';

    private static final Set<ObjectKind> SUPPORTED_MENU_KINDS =
            Set.of(ObjectKind.ART_MESH, ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER);
    private static final List<Location> MENU_LOCATIONS =
            List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT);

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n;
    private ObjectMirrorRelationService mirrorService;
    private PartsTreeCustomObjectRegistry partsTreeRegistry;

    private final Map<String, Map<String, ActiveRelation>> activeByModel = new ConcurrentHashMap<>();
    private final Map<String, String> contentIdToModelGuid = new ConcurrentHashMap<>();
    private final Map<String, Long> loadGenerationByModel = new ConcurrentHashMap<>();
    private final Set<String> loadedModelGuids = ConcurrentHashMap.newKeySet();
    private volatile String lastKnownActiveModelGuid;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final MirrorRelationPersistenceCoordinator persistence = new MirrorRelationPersistenceCoordinator(closed);
    private final PluginHost pluginHost = new PluginHost();
    private final MirrorRelationInspectorController inspectorController =
            new MirrorRelationInspectorController(pluginHost);
    private final MirrorRelationDialogCoordinator dialogCoordinator =
            new MirrorRelationDialogCoordinator(pluginHost);

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.i18n = context.localization();
        this.persistence.init(context);
    }

    @Override
    public void enable() {
        this.mirrorService = context.services().require(ObjectMirrorRelationService.class);
        this.partsTreeRegistry = context.services().require(PartsTreeCustomObjectRegistry.class);
        this.persistence.bindArchiveService(this::openModelGuidsSnapshot, this::snapshotDefinitions);

        registerPartsTreeType();
        registerActionsAndContextMenus();
        persistence.loadAxisPreferenceAsync();
        restoreActiveModelRelationsIfNeeded();
        logger.info("MirrorRelationPlugin enabled");
    }

    /**
     * Immediately reacts to Turboism archive setting changes without requiring a restart.
     *
     * @param event archive settings changed event
     */
    @SubscribeEvent
    public void onDocumentArchiveSettingsChanged(final DocumentArchiveSettingsChangedEvent event) {
        if (event != null) {
            persistence.applyArchiveSettings(event.current(), this::openModelGuidsSnapshot, this::snapshotDefinitions);
        }
    }

    /**
     * Observes settled archive lifecycle events to surface load or persist failures.
     *
     * @param event settled archive lifecycle event
     */
    @SubscribeEvent
    public void onDocumentArchiveLifecycleAfter(final DocumentArchiveLifecycleEvent.After event) {
        persistence.observeArchiveLifecycleAfter(event);
    }

    private Set<String> openModelGuidsSnapshot() {
        return persistence.collectOpenModelGuids(
                loadedModelGuids, activeByModel.keySet(), lastKnownActiveModelGuid, activeModelOrNull());
    }

    /**
     * Restores or cleans up mirror relations in response to document open, create, switch, and close events.
     *
     * @param event project document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (closed.get() || !(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        final String documentId = after.documentId().orElse(null);
        switch (after.operation()) {
            case OPEN, CREATE -> dispatchToUi(() -> restoreActiveModelRelations(documentId, true));
            case SWITCH_ACTIVE -> dispatchToUi(() -> restoreSwitchedActiveModel(documentId));
            case CLOSE -> handleModelClosed(documentId);
            case SAVE -> dispatchToUi(() -> handleModelSaved(documentId));
        }
    }

    /** Persists active mirror relations only when the owning model document is saved. */
    private void handleModelSaved(final String documentId) {
        if (closed.get()) {
            return;
        }
        final String mappedGuid =
                (documentId == null || documentId.isBlank()) ? null : contentIdToModelGuid.get(documentId);
        final CubismModel activeModel = activeModelOrNull();
        final String activeGuid = activeModel == null ? null : activeModel.id().value();
        final String targetGuid;
        if (mappedGuid != null && !mappedGuid.isBlank()) {
            if (activeGuid != null
                    && !activeGuid.isBlank()
                    && !mappedGuid.equals(activeGuid)
                    && sameRawModelGuid(mappedGuid, activeGuid)
                    && !loadedModelGuids.contains(activeGuid)) {
                // First save or Save As changed the active document's file-scoped identity.
                migrateModelRelationsInMemory(mappedGuid, activeGuid);
                targetGuid = activeGuid;
            } else {
                targetGuid = mappedGuid;
            }
        } else {
            if (activeGuid == null || activeGuid.isBlank()) {
                return;
            }
            if (lastKnownActiveModelGuid != null
                    && !lastKnownActiveModelGuid.isBlank()
                    && !lastKnownActiveModelGuid.equals(activeGuid)
                    && sameRawModelGuid(lastKnownActiveModelGuid, activeGuid)
                    && !loadedModelGuids.contains(activeGuid)) {
                migrateModelRelationsInMemory(lastKnownActiveModelGuid, activeGuid);
            }
            targetGuid = activeGuid;
        }
        if (documentId != null && !documentId.isBlank()) {
            contentIdToModelGuid.put(documentId, targetGuid);
        }
        loadedModelGuids.add(targetGuid);
        if (activeGuid != null && activeGuid.equals(targetGuid)) {
            lastKnownActiveModelGuid = targetGuid;
        }
        persistModelRelationsAsync(targetGuid);
    }

    private void migrateModelRelationsInMemory(final String fromModelGuid, final String toModelGuid) {
        final List<MirrorRelationDefinition> existing = snapshotDefinitions(fromModelGuid);
        unloadModelRelations(fromModelGuid);
        for (final MirrorRelationDefinition def : existing) {
            activateInMemory(MirrorRelationModelHelper.rebindDefinitionModelGuid(def, toModelGuid));
        }
    }

    private static boolean sameRawModelGuid(final String first, final String second) {
        return MirrorRelationModelHelper.sameRawModelGuid(first, second);
    }

    private void restoreSwitchedActiveModel(final String documentId) {
        if (closed.get()) {
            return;
        }
        final CubismModel activeModel = activeModelOrNull();
        if (activeModel == null) {
            return;
        }
        final String modelGuid = activeModel.id().value();
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        if (documentId != null && !documentId.isBlank()) {
            contentIdToModelGuid.put(documentId, modelGuid);
        }
        lastKnownActiveModelGuid = modelGuid;
        if (loadedModelGuids.add(modelGuid)) {
            loadModelRelationsAsync(modelGuid);
        }
    }

    /**
     * Restores mirror relations for the active model when editor startup completes.
     *
     * @param event editor startup completion event
     */
    @SubscribeEvent
    public void onEditorStartup(final EditorStartupEvent.On event) {
        if (closed.get()) {
            return;
        }
        dispatchToUi(() -> restoreActiveModelRelations(null, false));
    }

    private void restoreActiveModelRelationsIfNeeded() {
        restoreActiveModelRelations(null, false);
    }

    private void restoreActiveModelRelations(final String contentId, final boolean forceReload) {
        if (closed.get()) {
            return;
        }
        final CubismModel activeModel = activeModelOrNull();
        if (activeModel == null) {
            return;
        }
        final String modelGuid = activeModel.id().value();
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        if (contentId != null && !contentId.isBlank()) {
            contentIdToModelGuid.put(contentId, modelGuid);
        }
        lastKnownActiveModelGuid = modelGuid;
        final Map<String, ActiveRelation> existing = activeByModel.get(modelGuid);
        if (existing == null || existing.isEmpty()) {
            loadedModelGuids.add(modelGuid);
            loadModelRelationsAsync(modelGuid);
        } else if (forceReload) {
            loadedModelGuids.add(modelGuid);
            for (final ActiveRelation active : new ArrayList<>(existing.values())) {
                activateInMemory(active.definition);
            }
        }
    }

    @Override
    public void disable() {
        clearAllActiveRelations();
        logger.info("MirrorRelationPlugin disabled");
    }

    @Override
    public void shutdown() {
        closed.set(true);
        clearAllActiveRelations();
        persistence.shutdown();
    }

    private void handleModelClosed(final String contentId) {
        final String mappedGuid =
                (contentId == null || contentId.isBlank()) ? null : contentIdToModelGuid.remove(contentId);
        if (mappedGuid != null) {
            unloadModelRelations(mappedGuid);
        }
        dispatchToUi(() -> {
            if (closed.get()) {
                return;
            }
            if (activeModelOrNull() == null) {
                lastKnownActiveModelGuid = null;
                clearAllActiveRelations();
            } else {
                restoreActiveModelRelations(null, false);
            }
        });
    }

    private void registerPartsTreeType() {
        MirrorRelationPartsTreeBridge.registerType(context, partsTreeRegistry, i18n, CUSTOM_TYPE_ID, pluginHost);
    }

    private void registerActionsAndContextMenus() {
        registerAction(
                ACTION_DUPLICATE_AND_LINK,
                i18n.text("menu.duplicateAndLink"),
                ctx -> ctx.contextMenuSelection()
                        .ifPresent(sel -> SwingUtilities.invokeLater(() -> openDuplicateDialog(sel))));
        registerAction(
                ACTION_LINK_EXISTING,
                i18n.text("menu.linkExisting"),
                ctx -> ctx.contextMenuSelection()
                        .ifPresent(sel -> SwingUtilities.invokeLater(() -> openLinkExistingDialog(sel))));
        registerAction(
                ACTION_EDIT_SELECTION,
                i18n.text("menu.editRelation"),
                ctx -> ctx.contextMenuSelection()
                        .ifPresent(sel -> SwingUtilities.invokeLater(() -> editFromSelection(sel))));
        registerAction(
                ACTION_UNBIND_SELECTION,
                i18n.text("menu.unbindRelation"),
                ctx -> ctx.contextMenuSelection()
                        .ifPresent(sel -> SwingUtilities.invokeLater(() -> unbindFromSelection(sel))));

        final ContextMenuRegistry menus = context.services().require(ContextMenuRegistry.class);
        for (final Location location : MENU_LOCATIONS) {
            final String prefix = "mirror-relation." + location.name().toLowerCase() + ".";
            context.disposableScope()
                    .register(menus.contribute(new ContextMenuContribution(
                            prefix + "duplicate",
                            ACTION_DUPLICATE_AND_LINK,
                            i18n.text("menu.duplicateAndLink"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_DUPLICATE,
                            this::isSingleSupportedSelection)));
            context.disposableScope()
                    .register(menus.contribute(new ContextMenuContribution(
                            prefix + "link",
                            ACTION_LINK_EXISTING,
                            i18n.text("menu.linkExisting"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_LINK,
                            this::isTwoSameKindSupportedSelection)));
            context.disposableScope()
                    .register(menus.contribute(new ContextMenuContribution(
                            prefix + "edit",
                            ACTION_EDIT_SELECTION,
                            i18n.text("menu.editRelation"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_EDIT,
                            this::selectionHasRelation)));
            context.disposableScope()
                    .register(menus.contribute(new ContextMenuContribution(
                            prefix + "unbind",
                            ACTION_UNBIND_SELECTION,
                            i18n.text("menu.unbindRelation"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_UNBIND,
                            this::selectionHasRelation)));
        }
    }

    private boolean isSingleSupportedSelection(final ContextMenuSelection selection) {
        return selection.items().size() == 1
                && SUPPORTED_MENU_KINDS.contains(selection.items().get(0).kind());
    }

    private boolean isTwoSameKindSupportedSelection(final ContextMenuSelection selection) {
        if (selection.items().size() != 2) {
            return false;
        }
        final ObjectKind k0 = selection.items().get(0).kind();
        final ObjectKind k1 = selection.items().get(1).kind();
        return k0 == k1 && SUPPORTED_MENU_KINDS.contains(k0);
    }

    private boolean selectionHasRelation(final ContextMenuSelection selection) {
        if (selection.items().size() != 1) {
            return false;
        }
        final String modelGuid = resolveModelGuid(selection);
        if (modelGuid == null) {
            return false;
        }
        return findRelationForItem(modelGuid, selection.items().get(0)).isPresent();
    }

    private void openDuplicateDialog(final ContextMenuSelection selection) {
        dialogCoordinator.openDuplicateDialog(selection);
    }

    private void openLinkExistingDialog(final ContextMenuSelection selection) {
        dialogCoordinator.openLinkExistingDialog(selection);
    }

    private void openEditDialog(final String modelGuid, final String relationId) {
        dialogCoordinator.openEditDialog(modelGuid, relationId);
    }

    private void handleNodeAction(final String modelGuid, final String relationId, final String actionId) {
        switch (actionId) {
            case MirrorRelationPartsTreeBridge.NODE_ACTION_EDIT ->
                SwingUtilities.invokeLater(() -> openEditDialog(modelGuid, relationId));
            case MirrorRelationPartsTreeBridge.NODE_ACTION_TOGGLE -> {
                final ActiveRelation active = findActive(modelGuid, relationId);
                if (active != null) {
                    setRelationEnabled(modelGuid, relationId, !active.definition.enabled());
                }
            }
            case MirrorRelationPartsTreeBridge.NODE_ACTION_SYNC_AB ->
                runExplicitSync(modelGuid, relationId, MirrorDirection.LEFT_TO_RIGHT);
            case MirrorRelationPartsTreeBridge.NODE_ACTION_SYNC_BA ->
                runExplicitSync(modelGuid, relationId, MirrorDirection.RIGHT_TO_LEFT);
            case MirrorRelationPartsTreeBridge.NODE_ACTION_SELECT_BOTH -> {
                final ActiveRelation active = findActive(modelGuid, relationId);
                if (active != null && mirrorService.isAvailable()) {
                    mirrorService.selectTargets(
                            modelGuid, List.of(active.definition.leftGuid(), active.definition.rightGuid()));
                }
            }
            case MirrorRelationPartsTreeBridge.NODE_ACTION_UNBIND ->
                SwingUtilities.invokeLater(() -> confirmAndUnbind(modelGuid, relationId));
            default -> {}
        }
    }

    private Optional<PanelView> buildRelationInspector(final String modelGuid, final String relationId) {
        return inspectorController.buildRelationInspector(modelGuid, relationId);
    }

    private void handleInspectorAction(
            final String modelGuid,
            final String relationId,
            final String actionId,
            final Optional<UiActionEvent> event) {
        inspectorController.handleInspectorAction(modelGuid, relationId, actionId, event);
    }

    private void commitDefinitionUpdate(final ActiveRelation active, final MirrorRelationDefinition updated) {
        active.definition = updated;
        if (mirrorService.isAvailable()) {
            mirrorService.updateRelation(updated);
        }
        upsertPartsTreeNode(active);
    }

    private void runExplicitSync(final String modelGuid, final String relationId, final MirrorDirection direction) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null || !ensureServicesReady()) {
            return;
        }
        final MirrorSyncResult result = mirrorService.syncNow(active.definition, direction);
        if (result.succeeded()) {
            if (!result.updatedRules().isEmpty()) {
                active.definition = active.definition.withParameterRules(result.updatedRules());
                mirrorService.updateRelation(active.definition);
            }
            notifyStatus(
                    "INFO", i18n.format("status.syncDone", active.definition.displayName(), result.syncedKeyforms()));
        } else {
            notifyStatus("ERROR", i18n.format("status.syncFailed", result.message()));
        }
    }

    private void setRelationEnabled(final String modelGuid, final String relationId, final boolean enabled) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        active.definition = active.definition.withEnabled(enabled);
        active.health = enabled ? MirrorRelationHealthStatus.HEALTHY : MirrorRelationHealthStatus.PAUSED;
        if (mirrorService.isAvailable()) {
            mirrorService.updateRelation(active.definition);
        }
        upsertPartsTreeNode(active);
        notifyStatus(
                "INFO", i18n.format(enabled ? "status.resumed" : "status.paused", active.definition.displayName()));
    }

    private void reparentRelation(
            final String modelGuid, final String relationId, final Optional<PartId> targetPartId) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        active.definition = active.definition.withParentPartId(targetPartId);
        upsertPartsTreeNode(active);
    }

    private void editFromSelection(final ContextMenuSelection selection) {
        final String modelGuid = resolveModelGuid(selection);
        if (modelGuid == null || selection.items().isEmpty()) {
            return;
        }
        findRelationForItem(modelGuid, selection.items().get(0))
                .ifPresent(rel -> openEditDialog(modelGuid, rel.definition.relationId()));
    }

    private void unbindFromSelection(final ContextMenuSelection selection) {
        final String modelGuid = resolveModelGuid(selection);
        if (modelGuid == null || selection.items().isEmpty()) {
            return;
        }
        findRelationForItem(modelGuid, selection.items().get(0))
                .ifPresent(rel -> confirmAndUnbind(modelGuid, rel.definition.relationId()));
    }

    private void confirmAndUnbind(final String modelGuid, final String relationId) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        final int choice = JOptionPane.showConfirmDialog(
                TurboismWindowFactory.editorOwner(),
                i18n.format("unbind.confirmMessage", active.definition.displayName()),
                i18n.text("unbind.confirmTitle"),
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) {
            return;
        }
        unbindRelation(modelGuid, relationId);
    }

    /** Removes only the Mirror Relation metadata and Parts tree node; both native objects stay intact. */
    void unbindRelation(final String modelGuid, final String relationId) {
        final Map<String, ActiveRelation> perModel = activeByModel.get(modelGuid);
        if (perModel == null) {
            return;
        }
        final ActiveRelation removed = perModel.remove(relationId);
        if (removed == null) {
            return;
        }
        if (removed.liveRegistration != null) {
            removed.liveRegistration.close();
        }
        if (partsTreeRegistry.isAvailable()) {
            partsTreeRegistry.removeObject(modelGuid, relationId);
        }
        notifyStatus("INFO", i18n.format("status.unbound", removed.definition.displayName()));
    }

    private void activateAndStore(final MirrorRelationDefinition def) {
        loadedModelGuids.add(def.modelGuid());
        activateInMemory(def);
    }

    private void activateInMemory(final MirrorRelationDefinition def) {
        final Map<String, ActiveRelation> perModel =
                activeByModel.computeIfAbsent(def.modelGuid(), ignored -> new LinkedHashMap<>());
        final ActiveRelation previous = perModel.remove(def.relationId());
        if (previous != null && previous.liveRegistration != null) {
            previous.liveRegistration.close();
        }
        final List<String> duplicateIds = new ArrayList<>();
        for (final ActiveRelation candidate : perModel.values()) {
            if (sameEndpointPair(candidate.definition, def)) {
                duplicateIds.add(candidate.definition.relationId());
            }
        }
        for (final String duplicateId : duplicateIds) {
            final ActiveRelation duplicate = perModel.remove(duplicateId);
            if (duplicate != null && duplicate.liveRegistration != null) {
                duplicate.liveRegistration.close();
            }
            if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
                partsTreeRegistry.removeObject(def.modelGuid(), duplicateId);
            }
        }
        final Registration liveReg = mirrorService.isAvailable()
                ? mirrorService.activateRelation(def, createRelationListener(def.modelGuid()))
                : null;
        final ActiveRelation active = new ActiveRelation(def, liveReg);
        perModel.put(def.relationId(), active);
        upsertPartsTreeNode(active);
    }

    private ActiveRelation findConflictingRelation(
            final String modelGuid, final String firstGuid, final String secondGuid) {
        final Map<String, ActiveRelation> perModel = activeByModel.get(modelGuid);
        if (perModel == null || perModel.isEmpty()) {
            return null;
        }
        for (final ActiveRelation active : perModel.values()) {
            if (linksEndpoint(active.definition, firstGuid)
                    || (secondGuid != null && linksEndpoint(active.definition, secondGuid))) {
                return active;
            }
        }
        return null;
    }

    /** Returns an existing relation that already binds either endpoint in the given model, if any. */
    Optional<MirrorRelationDefinition> findConflictingRelationForTest(
            final String modelGuid, final String firstGuid, final String secondGuid) {
        final ActiveRelation found = findConflictingRelation(modelGuid, firstGuid, secondGuid);
        return found == null ? Optional.empty() : Optional.of(found.definition);
    }

    private static boolean linksEndpoint(final MirrorRelationDefinition def, final String objectGuid) {
        return MirrorRelationModelHelper.linksEndpoint(def, objectGuid);
    }

    private static boolean sameEndpointPair(
            final MirrorRelationDefinition first, final MirrorRelationDefinition second) {
        return MirrorRelationModelHelper.sameEndpointPair(first, second);
    }

    /** Validates topology before opening the link dialog, prioritizing last axis then midpoint axes. */
    TopologyPrecheck precheckLinkTopology(
            final String modelGuid, final MirrorRelationTarget left, final MirrorRelationTarget right) {
        return MirrorRelationModelHelper.precheckLinkTopology(
                mirrorService, persistence.lastPreferredAxis(), modelGuid, left, right);
    }

    private MirrorRelationListener createRelationListener(final String modelGuid) {
        return new MirrorRelationListener() {
            @Override
            public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                dialogCoordinator.showConflictDialog(event);
            }

            @Override
            public void onHealthChanged(final MirrorRelationHealthEvent event) {
                final ActiveRelation active = findActive(modelGuid, event.relationId());
                if (active != null) {
                    active.health = event.status();
                    active.healthMessage = event.message();
                    upsertPartsTreeNode(active);
                }
            }

            @Override
            public void onParametersAutoMapped(final String relationId, final List<MirrorParameterRule> updatedRules) {
                applyAutoMappedParameters(new MirrorParametersAutoMappedEvent(relationId, modelGuid, updatedRules));
            }
        };
    }

    private void applyAutoMappedParameters(final MirrorParametersAutoMappedEvent event) {
        final ActiveRelation active = findActive(event.modelGuid(), event.relationId());
        if (active != null) {
            active.definition = active.definition.withParameterRules(event.updatedRules());
        }
    }

    private void upsertPartsTreeNode(final ActiveRelation active) {
        MirrorRelationPartsTreeBridge.upsertNode(partsTreeRegistry, i18n, CUSTOM_TYPE_ID, active);
    }

    private void loadModelRelationsAsync(final String modelGuid) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final long expectedGen = loadGenerationByModel.getOrDefault(modelGuid, 0L);
        persistence.loadModelRelationsAsync(
                modelGuid,
                expectedGen,
                () -> loadGenerationByModel.getOrDefault(modelGuid, 0L),
                this::dispatchToUi,
                loaded -> {
                    for (final MirrorRelationDefinition def : loaded) {
                        activateInMemory(def);
                    }
                });
    }

    private void persistModelRelationsAsync(final String modelGuid) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        persistence.persistModelRelationsAsync(modelGuid, snapshotDefinitions(modelGuid));
    }

    private void dispatchToUi(final Runnable task) {
        if (context != null && context.uiScheduler() != null) {
            context.uiScheduler().runOnUiThread(task);
        } else {
            SwingUtilities.invokeLater(task);
        }
    }

    /** Activates and persists one relation definition; package-private for lifecycle persistence tests. */
    void activateAndStoreForTest(final MirrorRelationDefinition def) {
        activateAndStore(def);
    }

    /** Awaits all queued storage I/O tasks; package-private for deterministic lifecycle tests. */
    void awaitStorageIdleForTest() {
        persistence.awaitIdleForTest();
    }

    private List<MirrorRelationDefinition> snapshotDefinitions(final String modelGuid) {
        final Map<String, ActiveRelation> perModel = activeByModel.get(modelGuid);
        if (perModel == null || perModel.isEmpty()) {
            return List.of();
        }
        final List<MirrorRelationDefinition> out = new ArrayList<>(perModel.size());
        for (final ActiveRelation active : perModel.values()) {
            out.add(active.definition);
        }
        return List.copyOf(out);
    }

    private void unloadModelRelations(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        loadGenerationByModel.merge(modelGuid, 1L, Long::sum);
        loadedModelGuids.remove(modelGuid);
        contentIdToModelGuid.values().removeIf(modelGuid::equals);
        if (modelGuid.equals(lastKnownActiveModelGuid)) {
            lastKnownActiveModelGuid = null;
        }
        final Map<String, ActiveRelation> removed = activeByModel.remove(modelGuid);
        if (removed != null) {
            for (final ActiveRelation active : removed.values()) {
                if (active.liveRegistration != null) {
                    active.liveRegistration.close();
                }
            }
        }
        if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
            partsTreeRegistry.removeAllForModel(modelGuid);
        }
    }

    private void clearAllActiveRelations() {
        for (final String modelGuid : new ArrayList<>(activeByModel.keySet())) {
            unloadModelRelations(modelGuid);
        }
    }

    private Optional<ActiveRelation> findRelationForItem(final String modelGuid, final ContextMenuSelection.Item item) {
        final Map<String, ActiveRelation> perModel = activeByModel.get(modelGuid);
        if (perModel == null || perModel.isEmpty()) {
            return Optional.empty();
        }
        final MirrorObjectKind kind = toMirrorKind(item.kind());
        final MirrorRelationTarget resolved = kind != null && mirrorService.isAvailable()
                ? mirrorService.resolveTarget(modelGuid, kind, item.id())
                : null;
        final String targetGuid = resolved == null ? item.id() : resolved.objectGuid();
        for (final ActiveRelation active : perModel.values()) {
            final MirrorRelationDefinition def = active.definition;
            if (def.leftGuid().equals(targetGuid)
                    || def.rightGuid().equals(targetGuid)
                    || def.leftId().equals(item.id())
                    || def.rightId().equals(item.id())) {
                return Optional.of(active);
            }
        }
        return Optional.empty();
    }

    private ActiveRelation findActive(final String modelGuid, final String relationId) {
        final Map<String, ActiveRelation> perModel = activeByModel.get(modelGuid);
        return perModel == null ? null : perModel.get(relationId);
    }

    /** Picks the nearest non-root owning Part of object A, falling back to object B, then root. */
    static Optional<PartId> selectNearestParentPart(
            final Optional<PartId> partA, final Optional<PartId> partB, final Set<PartId> validPartIds) {
        return MirrorRelationModelHelper.selectNearestParentPart(partA, partB, validPartIds);
    }

    private String resolveModelGuid(final ContextMenuSelection selection) {
        final CubismModel active = activeModelOrNull();
        if (active != null) {
            return active.id().value();
        }
        return selection == null ? null : selection.documentId();
    }

    private CubismModel activeModelOrNull() {
        try {
            return context.cubism().model().active();
        } catch (final IllegalStateException | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    private boolean ensureServicesReady() {
        if (mirrorService == null || !mirrorService.isAvailable()) {
            notifyStatus("WARNING", i18n.text("status.serviceUnavailable"));
            return false;
        }
        return true;
    }

    private void notifyStatus(final String severity, final String message) {
        try {
            final UiHostCapabilityService ui = context.services().require(UiHostCapabilityService.class);
            if (ui.isAvailable()) {
                ui.notifyStatus(new StatusNotification("mirror-relation.status", severity, message));
            }
        } catch (final RuntimeException ignored) {
            // Status notifications are non-fatal feedback.
        }
    }

    private static MirrorObjectKind toMirrorKind(final ObjectKind kind) {
        return MirrorRelationModelHelper.toMirrorKind(kind);
    }

    private void registerAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration = context.actions().register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return handler;
            }
        });
        context.disposableScope().register(registration);
    }

    private final class PluginHost
            implements MirrorRelationInspectorController.Host,
                    MirrorRelationDialogCoordinator.Host,
                    MirrorRelationPartsTreeBridge.Callbacks {
        @Override
        public boolean ensureServicesReady() {
            return MirrorRelationPlugin.this.ensureServicesReady();
        }

        @Override
        public String resolveModelGuid(final ContextMenuSelection selection) {
            return MirrorRelationPlugin.this.resolveModelGuid(selection);
        }

        @Override
        public CubismModel activeModelOrNull() {
            return MirrorRelationPlugin.this.activeModelOrNull();
        }

        @Override
        public ObjectMirrorRelationService mirrorService() {
            return mirrorService;
        }

        @Override
        public PluginLocalization i18n() {
            return i18n;
        }

        @Override
        public MirrorRelationPersistenceCoordinator persistence() {
            return persistence;
        }

        @Override
        public ActiveRelation findConflictingRelation(
                final String modelGuid, final String firstGuid, final String secondGuid) {
            return MirrorRelationPlugin.this.findConflictingRelation(modelGuid, firstGuid, secondGuid);
        }

        @Override
        public ActiveRelation findActive(final String modelGuid, final String relationId) {
            return MirrorRelationPlugin.this.findActive(modelGuid, relationId);
        }

        @Override
        public void activateAndStore(final MirrorRelationDefinition def) {
            MirrorRelationPlugin.this.activateAndStore(def);
        }

        @Override
        public void upsertPartsTreeNode(final ActiveRelation active) {
            MirrorRelationPlugin.this.upsertPartsTreeNode(active);
        }

        @Override
        public void notifyStatus(final String severity, final String message) {
            MirrorRelationPlugin.this.notifyStatus(severity, message);
        }

        @Override
        public void setRelationEnabled(final String modelGuid, final String relationId, final boolean enabled) {
            MirrorRelationPlugin.this.setRelationEnabled(modelGuid, relationId, enabled);
        }

        @Override
        public void runExplicitSync(final String modelGuid, final String relationId, final MirrorDirection direction) {
            MirrorRelationPlugin.this.runExplicitSync(modelGuid, relationId, direction);
        }

        @Override
        public void openEditDialog(final String modelGuid, final String relationId) {
            MirrorRelationPlugin.this.openEditDialog(modelGuid, relationId);
        }

        @Override
        public void confirmAndUnbind(final String modelGuid, final String relationId) {
            MirrorRelationPlugin.this.confirmAndUnbind(modelGuid, relationId);
        }

        @Override
        public void commitDefinitionUpdate(final ActiveRelation active, final MirrorRelationDefinition updated) {
            MirrorRelationPlugin.this.commitDefinitionUpdate(active, updated);
        }

        @Override
        public void rememberAxisPreference(final MirrorAxisSpec axis) {
            persistence.rememberAxisPreference(axis);
        }

        @Override
        public void handleNodeAction(final String modelGuid, final String relationId, final String actionId) {
            MirrorRelationPlugin.this.handleNodeAction(modelGuid, relationId, actionId);
        }

        @Override
        public void reparentRelation(
                final String modelGuid, final String relationId, final Optional<PartId> targetPartId) {
            MirrorRelationPlugin.this.reparentRelation(modelGuid, relationId, targetPartId);
        }

        @Override
        public Optional<PanelView> buildRelationInspector(final String modelGuid, final String relationId) {
            return MirrorRelationPlugin.this.buildRelationInspector(modelGuid, relationId);
        }

        @Override
        public void handleInspectorAction(
                final String modelGuid,
                final String relationId,
                final String actionId,
                final Optional<UiActionEvent> event) {
            MirrorRelationPlugin.this.handleInspectorAction(modelGuid, relationId, actionId, event);
        }
    }
}
