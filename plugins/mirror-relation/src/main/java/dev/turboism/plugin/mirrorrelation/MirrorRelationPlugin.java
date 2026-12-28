package dev.turboism.plugin.mirrorrelation;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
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

    private static final String NODE_ACTION_EDIT = "edit";
    private static final String NODE_ACTION_TOGGLE = "toggle-enabled";
    private static final String NODE_ACTION_SYNC_AB = "sync-a-to-b";
    private static final String NODE_ACTION_SYNC_BA = "sync-b-to-a";
    private static final String NODE_ACTION_SELECT_BOTH = "select-both";
    private static final String NODE_ACTION_UNBIND = "unbind";

    private static final int MENU_PRIORITY_DUPLICATE = 210;
    private static final int MENU_PRIORITY_LINK = 211;
    private static final int MENU_PRIORITY_EDIT = 212;
    private static final int MENU_PRIORITY_UNBIND = 213;
    private static final long SHUTDOWN_FLUSH_TIMEOUT_SECONDS = 2L;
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
    private DocumentArchiveExtensionService archiveExtensions = DocumentArchiveExtensionService.unavailable();
    private final AtomicReference<DocumentArchiveSettings> archiveSettings =
            new AtomicReference<>(DocumentArchiveSettings.DEFAULT);

    private final Map<String, Map<String, ActiveRelation>> activeByModel = new ConcurrentHashMap<>();
    private final Map<String, String> contentIdToModelGuid = new ConcurrentHashMap<>();
    private final Map<String, Long> loadGenerationByModel = new ConcurrentHashMap<>();
    private final Set<String> loadedModelGuids = ConcurrentHashMap.newKeySet();
    private volatile String lastKnownActiveModelGuid;
    private volatile MirrorAxisSpec lastPreferredAxis = MirrorAxisSpec.midpointVertical();
    private volatile boolean axisPreferencePersisted;
    private final AtomicBoolean conflictDialogVisible = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ExecutorService storageIo = Executors.newSingleThreadExecutor(runnable -> {
        final Thread t = new Thread(runnable, "mirror-relation-storage");
        t.setDaemon(true);
        return t;
    });

    private static final class ActiveRelation {
        volatile MirrorRelationDefinition definition;
        Registration liveRegistration;
        volatile MirrorRelationHealthStatus health = MirrorRelationHealthStatus.HEALTHY;
        volatile String healthMessage = "";

        ActiveRelation(final MirrorRelationDefinition definition, final Registration liveRegistration) {
            this.definition = definition;
            this.liveRegistration = liveRegistration;
            if (!definition.enabled()) {
                this.health = MirrorRelationHealthStatus.PAUSED;
            }
        }
    }

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.i18n = context.localization();
    }

    @Override
    public void enable() {
        this.mirrorService = context.services().require(ObjectMirrorRelationService.class);
        this.partsTreeRegistry = context.services().require(PartsTreeCustomObjectRegistry.class);
        final Optional<DocumentArchiveExtensionService> foundArchive =
                context.services().find(DocumentArchiveExtensionService.class);
        this.archiveExtensions = foundArchive != null
                ? foundArchive.orElse(DocumentArchiveExtensionService.unavailable())
                : DocumentArchiveExtensionService.unavailable();
        if (this.archiveExtensions.isAvailable()) {
            this.archiveSettings.set(this.archiveExtensions.settings());
            context.disposableScope().register(this.archiveExtensions.onSettingsChanged(this::applyArchiveSettings));
        }

        registerPartsTreeType();
        registerActionsAndContextMenus();
        loadAxisPreferenceAsync();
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
        if (closed.get() || event == null) {
            return;
        }
        applyArchiveSettings(event.current());
    }

    private void applyArchiveSettings(final DocumentArchiveSettings next) {
        if (next == null || closed.get()) {
            return;
        }
        final DocumentArchiveSettings previous = this.archiveSettings.getAndSet(next);
        if (previous.writeConfigToProjectFile() == next.writeConfigToProjectFile()) {
            return;
        }
        if (next.writeConfigToProjectFile()) {
            migrateOpenModelsToArchiveAsync();
        } else {
            migrateOpenModelsFromArchiveToDataAsync();
        }
    }

    private Set<String> openModelGuidsSnapshot() {
        final Set<String> guids = new LinkedHashSet<>(loadedModelGuids);
        guids.addAll(activeByModel.keySet());
        final String lastActive = lastKnownActiveModelGuid;
        if (lastActive != null && !lastActive.isBlank()) {
            guids.add(lastActive);
        }
        final CubismModel active = activeModelOrNull();
        if (active != null && active.id() != null && !active.id().value().isBlank()) {
            guids.add(active.id().value());
        }
        return guids;
    }

    private void migrateOpenModelsToArchiveAsync() {
        if (closed.get() || archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final Set<String> openGuids = openModelGuidsSnapshot();
        if (openGuids.isEmpty()) {
            return;
        }
        final Map<String, String> inMemorySnapshots = new LinkedHashMap<>();
        for (final String modelGuid : openGuids) {
            final List<MirrorRelationDefinition> active = snapshotDefinitions(modelGuid);
            if (!active.isEmpty()) {
                inMemorySnapshots.put(modelGuid, MirrorRelationStore.serialize(active));
            }
        }
        storageIo.submit(() -> {
            if (closed.get() || !archiveSettings.get().writeConfigToProjectFile()) {
                return;
            }
            for (final String modelGuid : openGuids) {
                if (closed.get() || !archiveSettings.get().writeConfigToProjectFile()) {
                    return;
                }
                try {
                    String json = inMemorySnapshots.get(modelGuid);
                    if (json == null) {
                        final StorageReadResult<String> read = context.storage()
                                .readUtf8(
                                        MirrorRelationStore.storagePathForModel(modelGuid),
                                        MirrorRelationStore.MAX_STORE_BYTES)
                                .toCompletableFuture()
                                .join();
                        json = read.value().orElse(null);
                    }
                    if (json != null && !json.isBlank()) {
                        archiveExtensions.writeUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE, json);
                    }
                } catch (final RuntimeException failure) {
                    logger.warn("MirrorRelationPlugin archive migration (DATA -> archive) failed for model " + modelGuid
                            + ": " + failure.getMessage());
                }
            }
        });
    }

    private void migrateOpenModelsFromArchiveToDataAsync() {
        if (closed.get() || archiveExtensions == null || !archiveExtensions.isAvailable()) {
            return;
        }
        final Set<String> openGuids = openModelGuidsSnapshot();
        if (openGuids.isEmpty()) {
            return;
        }
        final Map<String, String> inMemorySnapshots = new LinkedHashMap<>();
        for (final String modelGuid : openGuids) {
            final List<MirrorRelationDefinition> active = snapshotDefinitions(modelGuid);
            if (!active.isEmpty()) {
                inMemorySnapshots.put(modelGuid, MirrorRelationStore.serialize(active));
            }
        }
        storageIo.submit(() -> {
            if (closed.get() || archiveSettings.get().writeConfigToProjectFile()) {
                return;
            }
            for (final String modelGuid : openGuids) {
                if (closed.get() || archiveSettings.get().writeConfigToProjectFile()) {
                    return;
                }
                try {
                    final Optional<String> embedded =
                            archiveExtensions.readUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                    final String jsonToPersist =
                            embedded.filter(s -> !s.isBlank()).orElse(inMemorySnapshots.get(modelGuid));
                    if (jsonToPersist != null && !jsonToPersist.isBlank()) {
                        final StorageWriteResult res = context.storage()
                                .writeUtf8Atomic(MirrorRelationStore.storagePathForModel(modelGuid), jsonToPersist)
                                .toCompletableFuture()
                                .join();
                        if (!res.written()) {
                            logger.warn("MirrorRelationPlugin archive migration (archive -> DATA) write failed for "
                                    + modelGuid + ": "
                                    + res.error()
                                            .map(e -> e.code() + " " + e.message())
                                            .orElse("unknown"));
                        }
                    }
                    archiveExtensions.remove(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                } catch (final RuntimeException failure) {
                    logger.warn("MirrorRelationPlugin archive migration (archive -> DATA) failed for model " + modelGuid
                            + ": " + failure.getMessage());
                }
            }
        });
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
            activateInMemory(rebindDefinitionModelGuid(def, toModelGuid));
        }
    }

    private static MirrorRelationDefinition rebindDefinitionModelGuid(
            final MirrorRelationDefinition def, final String targetModelGuid) {
        return new MirrorRelationDefinition(
                def.relationId(),
                targetModelGuid,
                def.displayName(),
                def.kind(),
                def.leftGuid(),
                def.rightGuid(),
                def.leftId(),
                def.rightId(),
                def.parentPartId(),
                def.axis(),
                def.vertexMapAtoB(),
                def.parameterRules(),
                def.defaultParamPolicy(),
                def.defaultInvertNewParams(),
                def.channels(),
                def.enabled());
    }

    private static boolean sameRawModelGuid(final String first, final String second) {
        return rawModelGuid(first).equals(rawModelGuid(second));
    }

    private static String rawModelGuid(final String scopedModelGuid) {
        final int sep = scopedModelGuid.indexOf(MODEL_SCOPE_SEPARATOR);
        return sep < 0 ? scopedModelGuid : scopedModelGuid.substring(0, sep);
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
        storageIo.shutdown();
        try {
            if (!storageIo.awaitTermination(SHUTDOWN_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                storageIo.shutdownNow();
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            storageIo.shutdownNow();
        }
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
        if (!partsTreeRegistry.isAvailable()) {
            return;
        }
        final List<PartsTreeCustomObjectAction> actions = List.of(
                PartsTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("partstree.action.edit")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_TOGGLE, i18n.text("partstree.action.toggleEnabled")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_SYNC_AB, i18n.text("partstree.action.syncAtoB")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_SYNC_BA, i18n.text("partstree.action.syncBtoA")),
                PartsTreeCustomObjectAction.separatedItem(
                        NODE_ACTION_SELECT_BOTH, i18n.text("partstree.action.selectBoth")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_UNBIND, i18n.text("partstree.action.unbind")));

        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                CUSTOM_TYPE_ID,
                i18n.text("partstree.typeName"),
                Optional.of(MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ACTIVE)),
                actions,
                new PartsTreeCustomObjectHandler() {
                    @Override
                    public void onActivated(final PartsTreeCustomObject object) {
                        SwingUtilities.invokeLater(() -> openEditDialog(object.modelGuid(), object.objectId()));
                    }

                    @Override
                    public void onAction(final PartsTreeCustomObject object, final String actionId) {
                        handleNodeAction(object.modelGuid(), object.objectId(), actionId);
                    }

                    @Override
                    public void onDeleteRequested(final PartsTreeCustomObject object) {
                        SwingUtilities.invokeLater(() -> confirmAndUnbind(object.modelGuid(), object.objectId()));
                    }

                    @Override
                    public void onReparentRequested(
                            final PartsTreeCustomObject object, final Optional<PartId> targetPartId) {
                        reparentRelation(object.modelGuid(), object.objectId(), targetPartId);
                    }

                    @Override
                    public void onVisibilityToggled(final PartsTreeCustomObject object, final boolean visible) {
                        setRelationEnabled(object.modelGuid(), object.objectId(), visible);
                    }

                    @Override
                    public Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
                        return buildRelationInspector(object.modelGuid(), object.objectId());
                    }

                    @Override
                    public void onInspectorAction(
                            final PartsTreeCustomObject object,
                            final String actionId,
                            final Optional<UiActionEvent> event) {
                        handleInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
                    }
                });
        context.disposableScope().register(partsTreeRegistry.registerType(type));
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
        if (!ensureServicesReady()) {
            return;
        }
        final String modelGuid = resolveModelGuid(selection);
        if (modelGuid == null || selection.items().size() != 1) {
            notifyStatus("WARNING", i18n.text("status.noModel"));
            return;
        }
        final ContextMenuSelection.Item item = selection.items().get(0);
        final MirrorObjectKind kind = toMirrorKind(item.kind());
        if (kind == null) {
            return;
        }
        final MirrorRelationTarget left = mirrorService.resolveTarget(modelGuid, kind, item.id());
        if (left == null) {
            return;
        }
        final ActiveRelation existing = findConflictingRelation(modelGuid, left.objectGuid(), null);
        if (existing != null) {
            showDuplicateRelationWarning(existing.definition);
            return;
        }
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, kind, left.objectGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();
        final Optional<PartId> defaultPartId = resolveDefaultParentPartId(kind, left, null, partOptions);

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.DUPLICATE_AND_LINK,
                i18n,
                kind,
                left,
                null,
                boundParams,
                allParams,
                partOptions,
                defaultPartId,
                lastPreferredAxis,
                null,
                null);
        dialog.showModal().ifPresent(result -> {
            rememberAxisPreference(result.axis());
            final DuplicateMirroredResult dup = mirrorService.duplicateMirrored(new DuplicateMirroredRequest(
                    modelGuid,
                    kind,
                    left.objectGuid(),
                    result.mirroredObjectName(),
                    result.parentPartId(),
                    result.axis(),
                    result.parameterRules(),
                    result.channels()));
            if (!dup.succeeded()) {
                notifyStatus("ERROR", i18n.format("status.syncFailed", dup.message()));
                return;
            }
            final MirrorAxisSpec relationAxis = normalizeLinkAxis(result.axis());
            rememberAxisPreference(relationAxis);
            final MirrorRelationDefinition def = new MirrorRelationDefinition(
                    UUID.randomUUID().toString(),
                    modelGuid,
                    result.displayName(),
                    kind,
                    left.objectGuid(),
                    dup.createdGuid(),
                    left.objectId(),
                    dup.createdId(),
                    result.parentPartId(),
                    relationAxis,
                    dup.vertexMapAtoB(),
                    dup.resolvedParameterRules(),
                    result.defaultParamPolicy(),
                    false,
                    result.channels(),
                    true);
            activateAndStore(def);
            notifyStatus("INFO", i18n.format("status.created", def.displayName()));
        });
    }

    private void openLinkExistingDialog(final ContextMenuSelection selection) {
        if (!ensureServicesReady()) {
            return;
        }
        final String modelGuid = resolveModelGuid(selection);
        if (modelGuid == null || selection.items().size() != 2) {
            notifyStatus("WARNING", i18n.text("status.noModel"));
            return;
        }
        final MirrorObjectKind kind = toMirrorKind(selection.items().get(0).kind());
        final MirrorObjectKind kind2 = toMirrorKind(selection.items().get(1).kind());
        if (kind == null || kind != kind2) {
            return;
        }
        final MirrorRelationTarget left = mirrorService.resolveTarget(
                modelGuid, kind, selection.items().get(0).id());
        final MirrorRelationTarget right = mirrorService.resolveTarget(
                modelGuid, kind, selection.items().get(1).id());
        if (left == null || right == null) {
            return;
        }
        final ActiveRelation existing = findConflictingRelation(modelGuid, left.objectGuid(), right.objectGuid());
        if (existing != null) {
            showDuplicateRelationWarning(existing.definition);
            return;
        }
        final TopologyPrecheck precheck = precheckLinkTopology(modelGuid, left, right);
        if (!precheck.result().compatible()) {
            showTopologyCheckFailedDialog(precheck.result());
            return;
        }
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, kind, left.objectGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();
        final Optional<PartId> defaultPartId = resolveDefaultParentPartId(kind, left, right, partOptions);

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.LINK_EXISTING,
                i18n,
                kind,
                left,
                right,
                boundParams,
                allParams,
                partOptions,
                defaultPartId,
                precheck.axis(),
                null,
                axis -> mirrorService.validateTopology(modelGuid, left, right, axis));
        dialog.showModal().ifPresent(result -> {
            rememberAxisPreference(result.axis());
            MirrorRelationDefinition def = new MirrorRelationDefinition(
                    UUID.randomUUID().toString(),
                    modelGuid,
                    result.displayName(),
                    kind,
                    left.objectGuid(),
                    right.objectGuid(),
                    left.objectId(),
                    right.objectId(),
                    result.parentPartId(),
                    result.axis(),
                    result.verifiedVertexMap(),
                    result.parameterRules(),
                    result.defaultParamPolicy(),
                    false,
                    result.channels(),
                    true);
            if (result.initialSyncDirection().isPresent()) {
                final MirrorSyncResult sync =
                        mirrorService.syncNow(def, result.initialSyncDirection().get());
                if (sync.succeeded() && !sync.updatedRules().isEmpty()) {
                    def = def.withParameterRules(sync.updatedRules());
                }
            }
            activateAndStore(def);
            notifyStatus("INFO", i18n.format("status.created", def.displayName()));
        });
    }

    private void openEditDialog(final String modelGuid, final String relationId) {
        if (!ensureServicesReady()) {
            return;
        }
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        final MirrorRelationDefinition existing = active.definition;
        final MirrorRelationTarget left =
                resolveTargetOrPlaceholder(modelGuid, existing.kind(), existing.leftGuid(), existing.leftId());
        final MirrorRelationTarget right =
                resolveTargetOrPlaceholder(modelGuid, existing.kind(), existing.rightGuid(), existing.rightId());
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, existing.kind(), existing.leftGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.EDIT_EXISTING,
                i18n,
                existing.kind(),
                left,
                right,
                boundParams,
                allParams,
                partOptions,
                existing.parentPartId(),
                existing.axis(),
                existing,
                axis -> mirrorService.validateTopology(modelGuid, left, right, axis));
        dialog.showModal().ifPresent(result -> {
            rememberAxisPreference(result.axis());
            final MirrorRelationDefinition updated = new MirrorRelationDefinition(
                    existing.relationId(),
                    existing.modelGuid(),
                    result.displayName(),
                    existing.kind(),
                    existing.leftGuid(),
                    existing.rightGuid(),
                    existing.leftId(),
                    existing.rightId(),
                    result.parentPartId(),
                    result.axis(),
                    result.verifiedVertexMap().isEmpty() ? existing.vertexMapAtoB() : result.verifiedVertexMap(),
                    result.parameterRules(),
                    result.defaultParamPolicy(),
                    existing.defaultInvertNewParams(),
                    result.channels(),
                    result.enabled());
            active.definition = updated;
            active.health = updated.enabled() ? MirrorRelationHealthStatus.HEALTHY : MirrorRelationHealthStatus.PAUSED;
            mirrorService.updateRelation(updated);
            upsertPartsTreeNode(active);
            notifyStatus("INFO", i18n.format("status.updated", updated.displayName()));
        });
    }

    private void handleNodeAction(final String modelGuid, final String relationId, final String actionId) {
        switch (actionId) {
            case NODE_ACTION_EDIT -> SwingUtilities.invokeLater(() -> openEditDialog(modelGuid, relationId));
            case NODE_ACTION_TOGGLE -> {
                final ActiveRelation active = findActive(modelGuid, relationId);
                if (active != null) {
                    setRelationEnabled(modelGuid, relationId, !active.definition.enabled());
                }
            }
            case NODE_ACTION_SYNC_AB -> runExplicitSync(modelGuid, relationId, MirrorDirection.LEFT_TO_RIGHT);
            case NODE_ACTION_SYNC_BA -> runExplicitSync(modelGuid, relationId, MirrorDirection.RIGHT_TO_LEFT);
            case NODE_ACTION_SELECT_BOTH -> {
                final ActiveRelation active = findActive(modelGuid, relationId);
                if (active != null && mirrorService.isAvailable()) {
                    mirrorService.selectTargets(
                            modelGuid, List.of(active.definition.leftGuid(), active.definition.rightGuid()));
                }
            }
            case NODE_ACTION_UNBIND -> SwingUtilities.invokeLater(() -> confirmAndUnbind(modelGuid, relationId));
            default -> {}
        }
    }

    private Optional<PanelView> buildRelationInspector(final String modelGuid, final String relationId) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return Optional.empty();
        }
        final MirrorRelationDefinition def = active.definition;
        final String leftName = resolveEndpointName(modelGuid, def.kind(), def.leftGuid(), def.leftId());
        final String rightName = resolveEndpointName(modelGuid, def.kind(), def.rightGuid(), def.rightId());
        return Optional.of(
                MirrorRelationInspectorView.build(def, active.health, active.healthMessage, leftName, rightName, i18n));
    }

    private void handleInspectorAction(
            final String modelGuid,
            final String relationId,
            final String actionId,
            final Optional<UiActionEvent> event) {
        final ActiveRelation active = findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        final MirrorRelationDefinition def = active.definition;
        switch (actionId) {
            case MirrorRelationInspectorView.ACTION_RENAME -> {
                final String nextName = textPayload(event).trim();
                if (!nextName.isEmpty() && !nextName.equals(def.displayName())) {
                    commitDefinitionUpdate(
                            active,
                            withUpdatedFields(
                                    def,
                                    nextName,
                                    def.axis(),
                                    def.vertexMapAtoB(),
                                    def.defaultParamPolicy(),
                                    def.channels(),
                                    def.enabled()));
                }
            }
            case MirrorRelationInspectorView.ACTION_TOGGLE_ENABLED ->
                setRelationEnabled(modelGuid, relationId, togglePayload(event, !def.enabled()));
            case MirrorRelationInspectorView.ACTION_SELECT_LEFT -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.leftGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SELECT_RIGHT -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.rightGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SELECT_BOTH -> {
                if (mirrorService.isAvailable()) {
                    mirrorService.selectTargets(modelGuid, List.of(def.leftGuid(), def.rightGuid()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_MODE -> {
                final MirrorAxisMode nextMode = parseAxisMode(selectionPayload(event));
                if (nextMode != null && nextMode != def.axis().mode()) {
                    final boolean mirrorPos = def.axis().mirrorPosition();
                    final MirrorAxisSpec nextAxis =
                            switch (nextMode) {
                                case CANVAS_X_ZERO -> MirrorAxisSpec.canvasVertical();
                                case CANVAS_Y_ZERO -> MirrorAxisSpec.canvasHorizontal();
                                case OBJECT_MIDPOINT_X -> MirrorAxisSpec.midpointVertical();
                                case OBJECT_MIDPOINT_Y -> MirrorAxisSpec.midpointHorizontal();
                                case CUSTOM ->
                                    MirrorAxisSpec.custom(
                                            def.axis().pivotX(),
                                            def.axis().pivotY(),
                                            def.axis().angleRadians());
                            };
                    applyAxisChange(active, nextAxis.withMirrorPosition(mirrorPos));
                }
            }
            case MirrorRelationInspectorView.ACTION_MIRROR_POSITION -> {
                final boolean nextMirrorPos = togglePayload(event, !def.axis().mirrorPosition());
                if (nextMirrorPos != def.axis().mirrorPosition()) {
                    applyAxisChange(active, def.axis().withMirrorPosition(nextMirrorPos));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_PIVOT_X -> {
                final Float parsed = parseFiniteFloat(textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            parsed,
                                            def.axis().pivotY(),
                                            def.axis().angleRadians())
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_PIVOT_Y -> {
                final Float parsed = parseFiniteFloat(textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            def.axis().pivotX(),
                                            parsed,
                                            def.axis().angleRadians())
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_AXIS_ANGLE -> {
                final Float parsed = parseFiniteFloat(textPayload(event));
                if (parsed != null) {
                    applyAxisChange(
                            active,
                            MirrorAxisSpec.custom(
                                            def.axis().pivotX(), def.axis().pivotY(), Math.toRadians(parsed))
                                    .withMirrorPosition(def.axis().mirrorPosition()));
                }
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_GEOMETRY -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = togglePayload(event, !ch.geometry());
                commitDefinitionUpdate(
                        active,
                        withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(next, ch.opacity(), ch.drawOrder(), ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_OPACITY -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = togglePayload(event, !ch.opacity());
                commitDefinitionUpdate(
                        active,
                        withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), next, ch.drawOrder(), ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_DRAW_ORDER -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = togglePayload(event, !ch.drawOrder());
                commitDefinitionUpdate(
                        active,
                        withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), ch.opacity(), next, ch.blendShapes()),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_CHANNEL_BLENDSHAPES -> {
                final MirrorSyncChannels ch = def.channels();
                final boolean next = togglePayload(event, !ch.blendShapes());
                commitDefinitionUpdate(
                        active,
                        withUpdatedFields(
                                def,
                                def.displayName(),
                                def.axis(),
                                def.vertexMapAtoB(),
                                def.defaultParamPolicy(),
                                new MirrorSyncChannels(ch.geometry(), ch.opacity(), ch.drawOrder(), next),
                                def.enabled()));
            }
            case MirrorRelationInspectorView.ACTION_DEFAULT_POLICY -> {
                final MirrorDefaultParamPolicy nextPolicy = parseDefaultPolicy(selectionPayload(event));
                if (nextPolicy != null && nextPolicy != def.defaultParamPolicy()) {
                    commitDefinitionUpdate(
                            active,
                            withUpdatedFields(
                                    def,
                                    def.displayName(),
                                    def.axis(),
                                    def.vertexMapAtoB(),
                                    nextPolicy,
                                    def.channels(),
                                    def.enabled()));
                }
            }
            case MirrorRelationInspectorView.ACTION_SYNC_AB ->
                runExplicitSync(modelGuid, relationId, MirrorDirection.LEFT_TO_RIGHT);
            case MirrorRelationInspectorView.ACTION_SYNC_BA ->
                runExplicitSync(modelGuid, relationId, MirrorDirection.RIGHT_TO_LEFT);
            case MirrorRelationInspectorView.ACTION_OPEN_DIALOG ->
                SwingUtilities.invokeLater(() -> openEditDialog(modelGuid, relationId));
            case MirrorRelationInspectorView.ACTION_UNBIND ->
                SwingUtilities.invokeLater(() -> confirmAndUnbind(modelGuid, relationId));
            default -> {}
        }
    }

    private void applyAxisChange(final ActiveRelation active, final MirrorAxisSpec nextAxis) {
        final MirrorRelationDefinition def = active.definition;
        List<Integer> nextVertexMap = def.vertexMapAtoB();
        if (mirrorService.isAvailable()) {
            final MirrorRelationTarget left =
                    resolveTargetOrPlaceholder(def.modelGuid(), def.kind(), def.leftGuid(), def.leftId());
            final MirrorRelationTarget right =
                    resolveTargetOrPlaceholder(def.modelGuid(), def.kind(), def.rightGuid(), def.rightId());
            final TopologyCheckResult check = mirrorService.validateTopology(def.modelGuid(), left, right, nextAxis);
            if (check.compatible() && !check.vertexMapAtoB().isEmpty()) {
                nextVertexMap = check.vertexMapAtoB();
            }
        }
        commitDefinitionUpdate(
                active,
                withUpdatedFields(
                        def,
                        def.displayName(),
                        nextAxis,
                        nextVertexMap,
                        def.defaultParamPolicy(),
                        def.channels(),
                        def.enabled()));
        rememberAxisPreference(nextAxis);
    }

    private void commitDefinitionUpdate(final ActiveRelation active, final MirrorRelationDefinition updated) {
        active.definition = updated;
        if (mirrorService.isAvailable()) {
            mirrorService.updateRelation(updated);
        }
        upsertPartsTreeNode(active);
    }

    private static MirrorRelationDefinition withUpdatedFields(
            final MirrorRelationDefinition base,
            final String displayName,
            final MirrorAxisSpec axis,
            final List<Integer> vertexMapAtoB,
            final MirrorDefaultParamPolicy defaultParamPolicy,
            final MirrorSyncChannels channels,
            final boolean enabled) {
        return new MirrorRelationDefinition(
                base.relationId(),
                base.modelGuid(),
                displayName,
                base.kind(),
                base.leftGuid(),
                base.rightGuid(),
                base.leftId(),
                base.rightId(),
                base.parentPartId(),
                axis,
                vertexMapAtoB,
                base.parameterRules(),
                defaultParamPolicy,
                base.defaultInvertNewParams(),
                channels,
                enabled);
    }

    private String resolveEndpointName(
            final String modelGuid, final MirrorObjectKind kind, final String guid, final String fallbackId) {
        if (mirrorService != null && mirrorService.isAvailable()) {
            final MirrorRelationTarget target = mirrorService.resolveTarget(modelGuid, kind, guid);
            if (target != null && !target.displayName().isBlank()) {
                return target.displayName();
            }
        }
        return fallbackId == null || fallbackId.isBlank() ? guid : fallbackId;
    }

    private static String textPayload(final Optional<UiActionEvent> event) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.TextValue text) {
            return text.value();
        }
        return "";
    }

    private static String selectionPayload(final Optional<UiActionEvent> event) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.SelectionValue sel) {
            return sel.value();
        }
        return "";
    }

    private static boolean togglePayload(final Optional<UiActionEvent> event, final boolean fallback) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.ToggleValue toggle) {
            return toggle.value();
        }
        return fallback;
    }

    private static MirrorAxisMode parseAxisMode(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MirrorAxisMode.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    private static MirrorDefaultParamPolicy parseDefaultPolicy(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MirrorDefaultParamPolicy.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Float parseFiniteFloat(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final float value = Float.parseFloat(raw.trim());
            return Float.isFinite(value) ? value : null;
        } catch (final NumberFormatException ignored) {
            return null;
        }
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
        return objectGuid != null && (objectGuid.equals(def.leftGuid()) || objectGuid.equals(def.rightGuid()));
    }

    private static boolean sameEndpointPair(
            final MirrorRelationDefinition first, final MirrorRelationDefinition second) {
        final String a1 = first.leftGuid();
        final String b1 = first.rightGuid();
        final String a2 = second.leftGuid();
        final String b2 = second.rightGuid();
        return (a1.equals(a2) && b1.equals(b2)) || (a1.equals(b2) && b1.equals(a2));
    }

    private void showDuplicateRelationWarning(final MirrorRelationDefinition existing) {
        final String message = i18n.format("duplicate.message", existing.displayName());
        notifyStatus("WARNING", message);
        JOptionPane.showMessageDialog(
                TurboismWindowFactory.editorOwner(),
                message,
                i18n.text("duplicate.title"),
                JOptionPane.WARNING_MESSAGE);
    }

    /** Validates topology before opening the link dialog, prioritizing last axis then midpoint axes. */
    TopologyPrecheck precheckLinkTopology(
            final String modelGuid, final MirrorRelationTarget left, final MirrorRelationTarget right) {
        final MirrorAxisSpec preferred = normalizeLinkAxis(lastPreferredAxis);
        final boolean mirrorPos = preferred.mirrorPosition();
        final List<MirrorAxisSpec> candidates = new ArrayList<>();
        addUniqueAxis(candidates, preferred);
        addUniqueAxis(candidates, MirrorAxisSpec.midpointVertical().withMirrorPosition(mirrorPos));
        addUniqueAxis(candidates, MirrorAxisSpec.midpointHorizontal().withMirrorPosition(mirrorPos));

        dev.turboism.sdk.cubism.mirror.TopologyCheckResult firstFailure = null;
        for (final MirrorAxisSpec candidate : candidates) {
            final dev.turboism.sdk.cubism.mirror.TopologyCheckResult check =
                    mirrorService.validateTopology(modelGuid, left, right, candidate);
            if (check != null && check.compatible()) {
                return new TopologyPrecheck(candidate, check);
            }
            if (firstFailure == null && check != null) {
                firstFailure = check;
            }
        }
        final dev.turboism.sdk.cubism.mirror.TopologyCheckResult failure = firstFailure != null
                ? firstFailure
                : dev.turboism.sdk.cubism.mirror.TopologyCheckResult.incompatible(
                        "Topology check failed.", "", 0, 0, 0, 0, 0, 0, 0, 0);
        return new TopologyPrecheck(preferred, failure);
    }

    private static MirrorAxisSpec normalizeLinkAxis(final MirrorAxisSpec axis) {
        if (axis == null) {
            return MirrorAxisSpec.midpointVertical();
        }
        return switch (axis.mode()) {
            case CANVAS_X_ZERO -> MirrorAxisSpec.midpointVertical().withMirrorPosition(axis.mirrorPosition());
            case CANVAS_Y_ZERO -> MirrorAxisSpec.midpointHorizontal().withMirrorPosition(axis.mirrorPosition());
            case OBJECT_MIDPOINT_X, OBJECT_MIDPOINT_Y, CUSTOM -> axis;
        };
    }

    private static void addUniqueAxis(final List<MirrorAxisSpec> axes, final MirrorAxisSpec candidate) {
        if (candidate != null && !axes.contains(candidate)) {
            axes.add(candidate);
        }
    }

    private void showTopologyCheckFailedDialog(final dev.turboism.sdk.cubism.mirror.TopologyCheckResult result) {
        final String summary = i18n.format("topology.failed", result.summary());
        final String detail = result.details();
        final String message = (detail == null || detail.isBlank()) ? summary : summary + "\n\n" + detail;
        notifyStatus("WARNING", summary);
        JOptionPane.showMessageDialog(
                TurboismWindowFactory.editorOwner(), message, i18n.text("topology.title"), JOptionPane.ERROR_MESSAGE);
    }

    record TopologyPrecheck(MirrorAxisSpec axis, dev.turboism.sdk.cubism.mirror.TopologyCheckResult result) {}

    private MirrorRelationListener createRelationListener(final String modelGuid) {
        return new MirrorRelationListener() {
            @Override
            public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                showConflictDialog(event);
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

    private void showConflictDialog(final MirrorConflictEvent event) {
        if (!conflictDialogVisible.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                JOptionPane.showMessageDialog(
                        TurboismWindowFactory.editorOwner(),
                        i18n.format("conflict.message", event.leftName(), event.rightName()),
                        i18n.text("conflict.title"),
                        JOptionPane.WARNING_MESSAGE);
            } finally {
                conflictDialogVisible.set(false);
            }
        });
    }

    private void upsertPartsTreeNode(final ActiveRelation active) {
        if (!partsTreeRegistry.isAvailable()) {
            return;
        }
        final MirrorRelationDefinition def = active.definition;
        final PartsTreeCustomObjectStatus status =
                switch (active.health) {
                    case HEALTHY ->
                        def.enabled() ? PartsTreeCustomObjectStatus.ACTIVE : PartsTreeCustomObjectStatus.PAUSED;
                    case PAUSED -> PartsTreeCustomObjectStatus.PAUSED;
                    case TOPOLOGY_MISMATCH -> PartsTreeCustomObjectStatus.WARNING;
                    case MISSING_LEFT, MISSING_RIGHT -> PartsTreeCustomObjectStatus.ERROR;
                };
        final String badge =
                switch (status) {
                    case ACTIVE -> "";
                    case PAUSED -> i18n.text("badge.paused");
                    case WARNING -> i18n.text("badge.topologyBroken");
                    case ERROR -> i18n.text("badge.missing");
                };
        final String tooltip = active.healthMessage.isBlank()
                ? def.displayName() + " (" + def.leftId() + " <-> " + def.rightId() + ")"
                : def.displayName() + " - " + active.healthMessage;

        partsTreeRegistry.upsertObject(
                PartsTreeCustomObject.builder(def.modelGuid(), def.relationId(), CUSTOM_TYPE_ID, def.displayName())
                        .parentPartId(def.parentPartId())
                        .status(status)
                        .statusBadge(badge)
                        .tooltip(tooltip)
                        .visible(def.enabled())
                        .locked(false)
                        .iconOverride(Optional.of(MirrorRelationIcons.forStatus(status)))
                        .linkedTargetGuids(List.of(def.leftGuid(), def.rightGuid()))
                        .build());
    }

    private void loadAxisPreferenceAsync() {
        if (closed.get()) {
            return;
        }
        storageIo.submit(() -> {
            if (closed.get()) {
                return;
            }
            try {
                final StorageReadResult<String> prefRead = context.storage()
                        .readUtf8(
                                MirrorRelationStore.preferencesStoragePath(), MirrorRelationStore.MAX_PREFERENCES_BYTES)
                        .toCompletableFuture()
                        .join();
                prefRead.value()
                        .flatMap(MirrorRelationStore::parseAxisPreference)
                        .ifPresent(axis -> {
                            lastPreferredAxis = axis;
                            axisPreferencePersisted = true;
                        });
                final StorageReadResult<String> read = context.storage()
                        .readUtf8(
                                MirrorRelationStore.preferencesStoragePath(), MirrorRelationStore.MAX_PREFERENCES_BYTES)
                        .toCompletableFuture()
                        .join();
                read.value().flatMap(MirrorRelationStore::parseAxisPreference).ifPresent(axis -> {
                    lastPreferredAxis = axis;
                    axisPreferencePersisted = true;
                });
            } catch (final RuntimeException ignored) {
                // Keep default canvas-vertical axis when preferences cannot be read.
            }
        });
    }

    private void rememberAxisPreference(final MirrorAxisSpec axis) {
        if (axis == null) {
            return;
        }
        lastPreferredAxis = axis;
        axisPreferencePersisted = true;
        if (closed.get()) {
            return;
        }
        final String json = MirrorRelationStore.serializeAxisPreference(axis);
        storageIo.submit(() -> {
            try {
                context.storage()
                        .writeUtf8Atomic(MirrorRelationStore.preferencesStoragePath(), json)
                        .toCompletableFuture()
                        .join();
            } catch (final RuntimeException ignored) {
                // Preference persistence is best-effort.
            }
        });
    }

    private void loadModelRelationsAsync(final String modelGuid) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final long expectedGen = loadGenerationByModel.getOrDefault(modelGuid, 0L);
        storageIo.submit(() -> {
            if (closed.get() || loadGenerationByModel.getOrDefault(modelGuid, 0L) != expectedGen) {
                return;
            }
            try {
                final StorageReadResult<String> prefRead = context.storage()
                        .readUtf8(
                                MirrorRelationStore.preferencesStoragePath(), MirrorRelationStore.MAX_PREFERENCES_BYTES)
                        .toCompletableFuture()
                        .join();
                prefRead.value()
                        .flatMap(MirrorRelationStore::parseAxisPreference)
                        .ifPresent(axis -> {
                            lastPreferredAxis = axis;
                            axisPreferencePersisted = true;
                        });
                Optional<String> rawJson = Optional.empty();
                if (archiveExtensions != null && archiveExtensions.isAvailable()) {
                    try {
                        rawJson = archiveExtensions.readUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                    } catch (final RuntimeException archiveFailure) {
                        logger.warn("MirrorRelationPlugin archive read failed for model " + modelGuid + ": "
                                + archiveFailure.getMessage());
                    }
                }
                if (rawJson.isEmpty()) {
                    final StorageReadResult<String> read = context.storage()
                            .readUtf8(
                                    MirrorRelationStore.storagePathForModel(modelGuid),
                                    MirrorRelationStore.MAX_STORE_BYTES)
                            .toCompletableFuture()
                            .join();
                    if (read.value().isEmpty()) {
                        read.error().ifPresent(err -> {
                            if (err.code() != dev.turboism.sdk.storage.StorageErrorCode.NOT_FOUND) {
                                logger.warn("MirrorRelationPlugin read failed for model " + modelGuid + ": "
                                        + err.code() + " " + err.message());
                            }
                        });
                        return;
                    }
                    rawJson = read.value();
                }
                final List<MirrorRelationDefinition> loaded = MirrorRelationStore.parse(rawJson.get());
                if (loaded.isEmpty()) {
                    return;
                }
                dispatchToUi(() -> {
                    if (!closed.get() && loadGenerationByModel.getOrDefault(modelGuid, 0L) == expectedGen) {
                        for (final MirrorRelationDefinition def : loaded) {
                            activateInMemory(def);
                        }
                        if (!axisPreferencePersisted) {
                            lastPreferredAxis = loaded.get(loaded.size() - 1).axis();
                        }
                        logger.info("MirrorRelationPlugin restored " + loaded.size() + " relation(s) for model "
                                + modelGuid);
                    }
                });
            } catch (final RuntimeException failure) {
                logger.warn("MirrorRelationPlugin could not load persisted relations for model " + modelGuid + ": "
                        + failure.getMessage());
            }
        });
    }

    private void persistModelRelationsAsync(final String modelGuid) {
        if (closed.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final List<MirrorRelationDefinition> snapshot = snapshotDefinitions(modelGuid);
        final String json = MirrorRelationStore.serialize(snapshot);
        storageIo.submit(() -> {
            try {
                if (archiveExtensions != null && archiveExtensions.isAvailable()) {
                    try {
                        if (archiveSettings.get().writeConfigToProjectFile()) {
                            archiveExtensions.writeUtf8(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE, json);
                        } else {
                            archiveExtensions.remove(modelGuid, MirrorRelationStore.ARCHIVE_NAMESPACE);
                        }
                    } catch (final RuntimeException archiveFailure) {
                        logger.warn("MirrorRelationPlugin archive write failed: " + archiveFailure.getMessage());
                    }
                }
                final StorageWriteResult res = context.storage()
                        .writeUtf8Atomic(MirrorRelationStore.storagePathForModel(modelGuid), json)
                        .toCompletableFuture()
                        .join();
                if (!res.written()) {
                    logger.warn("MirrorRelationPlugin failed to persist relations for model " + modelGuid + ": "
                            + res.error().map(e -> e.code() + " " + e.message()).orElse("unknown"));
                }
            } catch (final RuntimeException failure) {
                logger.warn("MirrorRelationPlugin storage write failed: " + failure.getMessage());
            }
        });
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
        try {
            storageIo.submit(() -> {}).get(SHUTDOWN_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            throw new IllegalStateException("Storage I/O did not become idle.", failure);
        }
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

    private MirrorRelationTarget resolveTargetOrPlaceholder(
            final String modelGuid, final MirrorObjectKind kind, final String guid, final String id) {
        final MirrorRelationTarget live = mirrorService.resolveTarget(modelGuid, kind, guid);
        return live != null ? live : new MirrorRelationTarget(kind, guid, id, id.isBlank() ? guid : id);
    }

    private Optional<PartId> resolveDefaultParentPartId(
            final MirrorObjectKind kind,
            final MirrorRelationTarget left,
            final MirrorRelationTarget right,
            final List<MirrorRelationDialog.PartOption> partOptions) {
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            return Optional.empty();
        }
        final Set<PartId> validPartIds = new HashSet<>();
        for (final MirrorRelationDialog.PartOption option : partOptions) {
            option.partId().ifPresent(validPartIds::add);
        }
        final Optional<PartId> partA = resolveObjectParentPartId(model, kind, left);
        final Optional<PartId> partB = resolveObjectParentPartId(model, kind, right);
        return selectNearestParentPart(partA, partB, validPartIds);
    }

    /** Picks the nearest non-root owning Part of object A, falling back to object B, then root. */
    static Optional<PartId> selectNearestParentPart(
            final Optional<PartId> partA, final Optional<PartId> partB, final Set<PartId> validPartIds) {
        if (partA != null && partA.isPresent() && validPartIds.contains(partA.get())) {
            return partA;
        }
        if (partB != null && partB.isPresent() && validPartIds.contains(partB.get())) {
            return partB;
        }
        return Optional.empty();
    }

    private Optional<PartId> resolveObjectParentPartId(
            final CubismModel model, final MirrorObjectKind kind, final MirrorRelationTarget target) {
        if (model == null || target == null || target.objectId().isBlank()) {
            return Optional.empty();
        }
        try {
            return switch (kind) {
                case ART_MESH ->
                    model.drawables().find(new ArtMeshId(target.objectId())).parentPartId();
                case WARP_DEFORMER, ROTATION_DEFORMER ->
                    model.deformers().find(new DeformerId(target.objectId())).parentPartId();
            };
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private List<MirrorRelationDialog.PartOption> collectPartOptions() {
        final List<MirrorRelationDialog.PartOption> options = new ArrayList<>();
        options.add(new MirrorRelationDialog.PartOption(Optional.empty(), i18n.text("dialog.targetPart.root")));
        final CubismModel model = activeModelOrNull();
        if (model != null) {
            try {
                for (final Part part : model.parts().all()) {
                    options.add(new MirrorRelationDialog.PartOption(
                            Optional.of(part.id()),
                            part.name() + " (" + part.id().value() + ")"));
                }
            } catch (final RuntimeException ignored) {
                // Fall back to root Part only when model Parts enumeration is unavailable.
            }
        }
        return options;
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
        return switch (kind) {
            case ART_MESH -> MirrorObjectKind.ART_MESH;
            case WARP_DEFORMER -> MirrorObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> MirrorObjectKind.ROTATION_DEFORMER;
            default -> null;
        };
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
}
