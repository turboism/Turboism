package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.UPDATE_MODEL_INSTANCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorWriteCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Bridges Cubism's scene blending playlists and scene groups to {@link PhysicsSimulatorService}.
 *
 * <p>Every host class and member name is resolved through {@code ReviewedResourceTable.hostSymbol}.
 * Mutations are executed on the Editor host thread inside {@link EditorAuthoringWrite} transaction
 * boundaries with before-state deep-copy compensation, postcondition readback, model instance
 * refresh, and synchronous scene-blending panel refresh.</p>
 */
public final class NativeSceneBlendingBridge {

    private static final String VIEWER_STATE_GETTER = hostSymbol("viewerStateGetter");
    private static final String VIEWER_PANEL_GETTER = hostSymbol("viewerPanelGetter");
    private static final String ANIMATION_FILE_GETTER = hostSymbol("animationFileGetter");

    private static final String SCENE_BLENDING_GETTER = hostSymbol("sceneBlending.settingsGetter");
    private static final String ANIMATION_GETTER = hostSymbol("sceneBlending.animationGetter");
    private static final String SCENES_GETTER = hostSymbol("sceneBlending.scenesGetter");
    private static final String SCENE_NAME_GETTER = hostSymbol("sceneBlending.sceneNameGetter");
    private static final String SCENE_GUID_GETTER = hostSymbol("sceneBlending.sceneGuidGetter");
    private static final String MOVIE_INFO_GETTER = hostSymbol("sceneBlending.movieInfoGetter");
    private static final String MOVIE_DURATION_GETTER = hostSymbol("sceneBlending.movieDurationGetter");
    private static final String MOVIE_FPS_GETTER = hostSymbol("sceneBlending.movieFpsGetter");

    private static final String PLAYLISTS_GETTER = hostSymbol("sceneBlending.playlistsGetter");
    private static final String SCENE_GROUPS_GETTER = hostSymbol("sceneBlending.sceneGroupsGetter");
    private static final String SELECTED_PLAYLIST_GETTER = hostSymbol("sceneBlending.selectedPlaylistGetter");
    private static final String SELECTED_PLAYLIST_SETTER = hostSymbol("sceneBlending.selectedPlaylistSetter");
    private static final String SELECTED_SCENE_GROUP_GETTER = hostSymbol("sceneBlending.selectedSceneGroupGetter");
    private static final String SELECTED_SCENE_GROUP_SETTER = hostSymbol("sceneBlending.selectedSceneGroupSetter");

    private static final String LIST_GETTER = hostSymbol("sceneBlending.listGetter");
    private static final String GUID_GETTER = hostSymbol("sceneBlending.guidGetter");
    private static final String GUID_SETTER = hostSymbol("sceneBlending.guidSetter");
    private static final String GUID_UUID_GETTER = hostSymbol("sceneBlending.guidUuidGetter");
    private static final String NAME_GETTER = hostSymbol("sceneBlending.nameGetter");
    private static final String NAME_SETTER = hostSymbol("sceneBlending.nameSetter");

    private static final String SCENE_GUID_ITEM_GETTER = hostSymbol("sceneBlending.sceneGuidItemGetter");
    private static final String ITEM_TYPE_GETTER = hostSymbol("sceneBlending.itemTypeGetter");
    private static final String ITEM_TYPE_SETTER = hostSymbol("sceneBlending.itemTypeSetter");
    private static final String ITEM_WEIGHT_GETTER = hostSymbol("sceneBlending.itemWeightGetter");
    private static final String ITEM_WEIGHT_SETTER = hostSymbol("sceneBlending.itemWeightSetter");

    private static final String DEEP_COPY_METHOD = hostSymbol("sceneBlending.deepCopyMethod");
    private static final String REINIT_METHOD = hostSymbol("sceneBlending.reinitMethod");

    private static final String PLAYLIST_DATA_CLASS = hostSymbol("sceneBlending.playlistDataClass");
    private static final String PLAYLIST_ITEM_DATA_CLASS = hostSymbol("sceneBlending.playlistItemDataClass");
    private static final String SCENE_GROUP_DATA_CLASS = hostSymbol("sceneBlending.sceneGroupDataClass");
    private static final String SCENE_GROUP_ITEM_DATA_CLASS = hostSymbol("sceneBlending.sceneGroupItemDataClass");
    private static final String SCENE_GROUP_ITEM_TYPE_CLASS = hostSymbol("sceneBlending.sceneGroupItemTypeClass");
    private static final String GUID_CLASS = hostSymbol("sceneBlending.guidClass");
    private static final String SCENE_GUID_CLASS = hostSymbol("sceneBlending.sceneGuidClass");
    private static final String SCENE_GROUP_GUID_CLASS = hostSymbol("sceneBlending.sceneGroupGuidClass");
    private static final String PLAYLIST_GUID_CLASS = hostSymbol("sceneBlending.playlistGuidClass");
    private static final String COPY_CONTEXT_CLASS = hostSymbol("sceneBlending.copyContextClass");
    private static final String SETTINGS_SOURCE_CLASS = hostSymbol("sceneBlending.settingsSourceClass");
    private static final String SCENE_BLENDING_PANEL_CLASS = hostSymbol("sceneBlending.panelClass");
    private static final String SETTINGS_EDIT_CLASS = hostSymbol("sceneBlending.settingsEditClass");
    private static final String SCENE_BLENDING_PANEL_GETTER = hostSymbol("sceneBlending.panelGetter");
    private static final String PANEL_REFRESH_METHOD = hostSymbol("sceneBlending.panelRefreshMethod");
    private static final String PANEL_REFRESH_METHOD_LEGACY = hostSymbol("sceneBlending.panelRefreshMethodLegacy");

    private static final String OPERATION_PLAYLISTS = "Read physics playlists";
    private static final String OPERATION_MANAGE_PLAYLISTS = "Manage physics playlists";
    private static final String OP_MANAGE_PLAYLISTS = "cubism.model.physics.manage-playlists";
    private static final String LABEL_MANAGE_PLAYLISTS = "Turboism: Manage Physics Playlists";
    private static final String SUBJECT_SCENE_BLENDING = "physics:scene-blending";

    private static final String KIND_SCENE = "scene";
    private static final String KIND_SCENE_GROUP = "scene_group";
    private static final String BLEND_ADDITIVE = "ADDITIVE";
    private static final String BLEND_OVERWRITE = "OVERWRITE";
    private static final float DEFAULT_ITEM_WEIGHT = 1.0F;
    private static final float WEIGHT_TOLERANCE = 1.0E-4F;

    private static final String ERR_NO_ANIMATION = "The Physics Simulator has no linked animation document.";
    private static final String ERR_PLAYLIST_MISSING = "The requested playlist or scene group does not exist.";
    private static final String ERR_SCENE_MISSING = "The requested scene or scene group does not exist.";
    private static final String ERR_INDEX_OUT_OF_RANGE = "The requested item index is out of range.";

    private NativeSceneBlendingBridge() {}

    /** Reads playlists and scene groups of the linked animation document. */
    static PhysicsSimulatorService.PlaylistCatalog playlists() {
        return EditorHostThread.dispatch(OPERATION_PLAYLISTS, () -> {
            final NativePhysicsWindowController.ViewerWindow window = NativePhysicsWindowController.ViewerWindow.find();
            final LinkedAnimation linked = resolveLinkedAnimation(window);
            if (linked == null) {
                return new PhysicsSimulatorService.PlaylistCatalog(false, false, "", "", List.of(), List.of());
            }
            return catalogOf(linked.animation(), linked.settings());
        });
    }

    /** Mutates playlists or scene groups of the linked animation document. */
    static PhysicsSimulatorService.PlaylistCatalog managePlaylists(
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        Objects.requireNonNull(request, "request");
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.MANAGE_PLAYLISTS,
                playlistSubjectId(request),
                () -> EditorHostThread.dispatch(OPERATION_MANAGE_PLAYLISTS, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    final NativePhysicsWindowController.ViewerWindow window =
                            NativePhysicsWindowController.ViewerWindow.find();
                    final LinkedAnimation linked = resolveLinkedAnimation(window);
                    if (linked == null) {
                        throw new UnsupportedOperationException(ERR_NO_ANIMATION);
                    }
                    return managePlaylists(context, window, linked.animation(), linked.settings(), authoring, request);
                }),
                result -> result != null && result.available());
    }

    private static Optional<String> playlistSubjectId(final PhysicsSimulatorService.PlaylistMutationRequest request) {
        return PhysicsSimulatorWriteCoordinator.optionalSubject(request.targetId())
                .or(() -> PhysicsSimulatorWriteCoordinator.optionalSubject(request.name()))
                .or(() ->
                        request.action() != null ? Optional.of(request.action().name()) : Optional.empty());
    }

    /** Package-private transactional entry point used by production dispatch and unit tests. */
    static PhysicsSimulatorService.PlaylistCatalog managePlaylists(
            final NativePhysicsSimulatorBridge.HostContext context,
            final NativePhysicsWindowController.ViewerWindow window,
            final Object animation,
            final Object settings,
            final PhysicsAuthoringRuntime authoring,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(request, "request");
        final ClassLoader loader = window != null && window.viewer() != null
                ? window.viewer().getClass().getClassLoader()
                : settings.getClass().getClassLoader();
        final PhysicsSimulatorService.PlaylistCatalog beforeCatalog = catalogOf(animation, settings);
        final Object beforeSnapshot = deepCopyOrNull(loader, settings);
        final Object sceneBlendingPanel = sceneBlendingPanel(window);
        final Object nativeSettingsEdit = createNativeSettingsEdit(loader, sceneBlendingPanel, settings);

        final Runnable applyAndRefresh = () -> {
            applyPlaylistMutation(loader, animation, settings, request);
            refreshAfterChange(context, sceneBlendingPanel);
        };
        final Runnable restoreAndRefresh = () -> {
            restoreSettings(loader, settings, beforeSnapshot, nativeSettingsEdit);
            refreshAfterChange(context, sceneBlendingPanel);
        };

        if (authoring != null) {
            authoring
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(OP_MANAGE_PLAYLISTS, LABEL_MANAGE_PLAYLISTS)
                            .subject(SUBJECT_SCENE_BLENDING)
                            .refusalLabel("PhysicsSimulator.managePlaylists")
                            .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                    edit,
                                    transactionLabel,
                                    settings,
                                    () -> refreshAfterChange(context, sceneBlendingPanel)))
                            .mutate(applyAndRefresh)
                            .verifyApplied(() -> isMutationApplied(animation, settings, beforeCatalog, request))
                            .compensate(restoreAndRefresh)
                            .restored(() -> catalogOf(animation, settings).equals(beforeCatalog))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(
                                    () -> authoring.notifyCommitted(SUBJECT_SCENE_BLENDING, LABEL_MANAGE_PLAYLISTS))
                            .build());
        } else {
            applyAndRefresh.run();
        }
        return catalogOf(animation, settings);
    }

    /** Reads the currently selected playlist GUID from the simulator window, or empty string if unlinked. */
    static String selectedPlaylistId(final NativePhysicsWindowController.ViewerWindow window) {
        final LinkedAnimation linked = resolveLinkedAnimation(window);
        return linked == null ? "" : guidText(invoke(linked.settings(), SELECTED_PLAYLIST_GETTER));
    }

    /** Reads the currently selected scene group GUID from the simulator window, or empty string if unlinked. */
    static String selectedSceneGroupId(final NativePhysicsWindowController.ViewerWindow window) {
        final LinkedAnimation linked = resolveLinkedAnimation(window);
        return linked == null ? "" : guidText(invoke(linked.settings(), SELECTED_SCENE_GROUP_GETTER));
    }

    /** Selects a playlist by GUID on the linked animation document. */
    static void selectPlaylist(final NativePhysicsWindowController.ViewerWindow window, final String playlistId) {
        final LinkedAnimation linked = resolveLinkedAnimation(window);
        if (linked == null) {
            throw new UnsupportedOperationException(ERR_NO_ANIMATION);
        }
        for (final Object playlist : asList(invoke(linked.settings(), PLAYLISTS_GETTER))) {
            if (playlist != null && playlistId.equals(guidText(invoke(playlist, GUID_GETTER)))) {
                invoke(linked.settings(), SELECTED_PLAYLIST_SETTER, invoke(playlist, GUID_GETTER));
                return;
            }
        }
        throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
    }

    /** Selects a scene group by GUID on the linked animation document. */
    static void selectSceneGroup(final NativePhysicsWindowController.ViewerWindow window, final String sceneGroupId) {
        final LinkedAnimation linked = resolveLinkedAnimation(window);
        if (linked == null) {
            throw new UnsupportedOperationException(ERR_NO_ANIMATION);
        }
        for (final Object sceneGroup : asList(invoke(linked.settings(), SCENE_GROUPS_GETTER))) {
            if (sceneGroup != null && sceneGroupId.equals(guidText(invoke(sceneGroup, GUID_GETTER)))) {
                invoke(linked.settings(), SELECTED_SCENE_GROUP_SETTER, invoke(sceneGroup, GUID_GETTER));
                return;
            }
        }
        throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
    }

    /** Projects native scene blending settings and linked animation scenes into the SDK catalog. */
    static PhysicsSimulatorService.PlaylistCatalog catalogOf(final Object animation, final Object settings) {
        final Map<String, SceneInfo> scenesById = scenesById(animation);
        final List<?> rawSceneGroups = asList(invoke(settings, SCENE_GROUPS_GETTER));
        final Map<String, String> sceneGroupNamesById = new LinkedHashMap<>();
        final Map<String, Float> sceneGroupDurationsById = new LinkedHashMap<>();
        final List<PhysicsSimulatorService.SceneGroupEntry> sceneGroups = new ArrayList<>();

        for (final Object sceneGroup : rawSceneGroups) {
            if (sceneGroup == null) {
                continue;
            }
            final String groupId = guidText(invoke(sceneGroup, GUID_GETTER));
            final String groupName = nameOf(sceneGroup);
            final List<PhysicsSimulatorService.PlaylistItemEntry> legacyItems = new ArrayList<>();
            final List<PhysicsSimulatorService.SceneGroupItemEntry> blendItems = new ArrayList<>();
            float maxDuration = 0.0F;
            for (final Object item : asList(invoke(sceneGroup, LIST_GETTER))) {
                if (item == null) {
                    continue;
                }
                final String sceneId = guidText(invoke(item, SCENE_GUID_ITEM_GETTER));
                final SceneInfo sceneInfo = scenesById.get(sceneId);
                final String sceneName = sceneInfo != null ? sceneInfo.name() : "";
                final float duration = sceneInfo != null ? sceneInfo.durationSeconds() : 0.0F;
                if (duration > maxDuration) {
                    maxDuration = duration;
                }
                final PhysicsSimulatorService.SceneGroupBlendMode blendMode =
                        blendModeOf(invoke(item, ITEM_TYPE_GETTER));
                final float weight = readFloat(invoke(item, ITEM_WEIGHT_GETTER), DEFAULT_ITEM_WEIGHT);
                legacyItems.add(
                        new PhysicsSimulatorService.PlaylistItemEntry(sceneId, sceneName, KIND_SCENE, duration));
                blendItems.add(new PhysicsSimulatorService.SceneGroupItemEntry(
                        sceneId, sceneName, blendMode, weight, duration));
            }
            sceneGroupNamesById.put(groupId, groupName);
            sceneGroupDurationsById.put(groupId, Float.valueOf(maxDuration));
            sceneGroups.add(new PhysicsSimulatorService.SceneGroupEntry(groupId, groupName, legacyItems, blendItems));
        }

        final List<PhysicsSimulatorService.PlaylistEntry> playlists = new ArrayList<>();
        for (final Object playlist : asList(invoke(settings, PLAYLISTS_GETTER))) {
            if (playlist == null) {
                continue;
            }
            final String playlistId = guidText(invoke(playlist, GUID_GETTER));
            final String playlistName = nameOf(playlist);
            final List<PhysicsSimulatorService.PlaylistItemEntry> items = new ArrayList<>();
            for (final Object item : asList(invoke(playlist, LIST_GETTER))) {
                if (item == null) {
                    continue;
                }
                final Object rawGuid = invoke(item, GUID_GETTER);
                final String itemId = guidText(rawGuid);
                final boolean isGroup = isSceneGroupGuid(rawGuid, itemId, scenesById, sceneGroupNamesById);
                final String kind = isGroup ? KIND_SCENE_GROUP : KIND_SCENE;
                final String itemName;
                final float duration;
                if (isGroup) {
                    itemName = sceneGroupNamesById.getOrDefault(itemId, "");
                    duration = sceneGroupDurationsById.getOrDefault(itemId, Float.valueOf(0.0F));
                } else {
                    final SceneInfo sceneInfo = scenesById.get(itemId);
                    itemName = sceneInfo != null ? sceneInfo.name() : "";
                    duration = sceneInfo != null ? sceneInfo.durationSeconds() : 0.0F;
                }
                items.add(new PhysicsSimulatorService.PlaylistItemEntry(itemId, itemName, kind, duration));
            }
            playlists.add(new PhysicsSimulatorService.PlaylistEntry(playlistId, playlistName, items));
        }

        return new PhysicsSimulatorService.PlaylistCatalog(
                true,
                true,
                guidText(invoke(settings, SELECTED_PLAYLIST_GETTER)),
                guidText(invoke(settings, SELECTED_SCENE_GROUP_GETTER)),
                playlists,
                sceneGroups);
    }

    /** Applies one playlist or scene-group mutation directly against native settings. */
    static void applyPlaylistMutation(
            final ClassLoader loader,
            final Object animation,
            final Object settings,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final List<?> playlists = mutableList(invoke(settings, PLAYLISTS_GETTER));
        final List<?> sceneGroups = mutableList(invoke(settings, SCENE_GROUPS_GETTER));
        switch (request.action()) {
            case CREATE_PLAYLIST -> listAdd(playlists, newNamed(loader, PLAYLIST_DATA_CLASS, request.name()));
            case CREATE_SCENE_GROUP -> listAdd(sceneGroups, newNamed(loader, SCENE_GROUP_DATA_CLASS, request.name()));
            case RENAME_PLAYLIST -> rename(playlists, request);
            case RENAME_SCENE_GROUP -> rename(sceneGroups, request);
            case DUPLICATE_PLAYLIST -> duplicateEntry(loader, playlists, request, PLAYLIST_GUID_CLASS);
            case DUPLICATE_SCENE_GROUP -> duplicateEntry(loader, sceneGroups, request, SCENE_GROUP_GUID_CLASS);
            case DELETE_PLAYLIST -> removeEntry(playlists, request.targetId());
            case DELETE_SCENE_GROUP -> removeEntry(sceneGroups, request.targetId());
            case SELECT_PLAYLIST -> selectEntry(playlists, settings, request, SELECTED_PLAYLIST_SETTER);
            case SELECT_SCENE_GROUP -> selectEntry(sceneGroups, settings, request, SELECTED_SCENE_GROUP_SETTER);
            case ADD_PLAYLIST_ITEM -> addPlaylistItem(loader, animation, playlists, sceneGroups, request);
            case REMOVE_PLAYLIST_ITEM -> removeItem(playlists, request);
            case REORDER_PLAYLIST_ITEM -> reorderItem(playlists, request);
            case ADD_SCENE_GROUP_ITEM -> addSceneGroupItem(loader, animation, sceneGroups, request);
            case UPDATE_SCENE_GROUP_ITEM -> updateSceneGroupItem(loader, sceneGroups, request);
            case REMOVE_SCENE_GROUP_ITEM -> removeItem(sceneGroups, request);
            case REORDER_SCENE_GROUP_ITEM -> reorderItem(sceneGroups, request);
        }
    }

    private static boolean isMutationApplied(
            final Object animation,
            final Object settings,
            final PhysicsSimulatorService.PlaylistCatalog before,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final PhysicsSimulatorService.PlaylistCatalog after = catalogOf(animation, settings);
        return switch (request.action()) {
            case CREATE_PLAYLIST, DUPLICATE_PLAYLIST ->
                after.playlists().size() == before.playlists().size() + 1;
            case CREATE_SCENE_GROUP, DUPLICATE_SCENE_GROUP ->
                after.sceneGroups().size() == before.sceneGroups().size() + 1;
            case DELETE_PLAYLIST ->
                after.playlists().size() == before.playlists().size() - 1;
            case DELETE_SCENE_GROUP ->
                after.sceneGroups().size() == before.sceneGroups().size() - 1;
            case RENAME_PLAYLIST ->
                after.playlists().stream()
                        .anyMatch(
                                p -> request.targetId().equals(p.id()) && Objects.equals(request.newName(), p.name()));
            case RENAME_SCENE_GROUP ->
                after.sceneGroups().stream()
                        .anyMatch(
                                g -> request.targetId().equals(g.id()) && Objects.equals(request.newName(), g.name()));
            case SELECT_PLAYLIST -> request.targetId().equals(after.selectedPlaylistId());
            case SELECT_SCENE_GROUP -> request.targetId().equals(after.selectedSceneGroupId());
            case ADD_PLAYLIST_ITEM ->
                playlistSize(after, request.targetId()) == playlistSize(before, request.targetId()) + 1;
            case REMOVE_PLAYLIST_ITEM ->
                playlistSize(after, request.targetId()) == playlistSize(before, request.targetId()) - 1;
            case REORDER_PLAYLIST_ITEM ->
                playlistSize(after, request.targetId()) == playlistSize(before, request.targetId())
                        && verifyPlaylistReorder(before, after, request);
            case ADD_SCENE_GROUP_ITEM ->
                sceneGroupSize(after, request.targetId()) == sceneGroupSize(before, request.targetId()) + 1;
            case UPDATE_SCENE_GROUP_ITEM -> verifySceneGroupItemUpdated(after, request);
            case REMOVE_SCENE_GROUP_ITEM ->
                sceneGroupSize(after, request.targetId()) == sceneGroupSize(before, request.targetId()) - 1;
            case REORDER_SCENE_GROUP_ITEM ->
                sceneGroupSize(after, request.targetId()) == sceneGroupSize(before, request.targetId())
                        && verifySceneGroupReorder(before, after, request);
        };
    }

    private static int playlistSize(final PhysicsSimulatorService.PlaylistCatalog catalog, final String playlistId) {
        return catalog.playlists().stream()
                .filter(p -> playlistId.equals(p.id()))
                .findFirst()
                .map(p -> p.items().size())
                .orElse(-1);
    }

    private static int sceneGroupSize(
            final PhysicsSimulatorService.PlaylistCatalog catalog, final String sceneGroupId) {
        return catalog.sceneGroups().stream()
                .filter(g -> sceneGroupId.equals(g.id()))
                .findFirst()
                .map(g -> g.blendItems().size())
                .orElse(-1);
    }

    private static boolean verifyPlaylistReorder(
            final PhysicsSimulatorService.PlaylistCatalog before,
            final PhysicsSimulatorService.PlaylistCatalog after,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final var beforeList = before.playlists().stream()
                .filter(p -> request.targetId().equals(p.id()))
                .findFirst()
                .map(PhysicsSimulatorService.PlaylistEntry::items)
                .orElse(List.of());
        final var afterList = after.playlists().stream()
                .filter(p -> request.targetId().equals(p.id()))
                .findFirst()
                .map(PhysicsSimulatorService.PlaylistEntry::items)
                .orElse(List.of());
        if (request.itemIndex() < 0
                || request.itemIndex() >= beforeList.size()
                || request.targetIndex() < 0
                || request.targetIndex() >= afterList.size()) {
            return false;
        }
        return Objects.equals(beforeList.get(request.itemIndex()), afterList.get(request.targetIndex()));
    }

    private static boolean verifySceneGroupReorder(
            final PhysicsSimulatorService.PlaylistCatalog before,
            final PhysicsSimulatorService.PlaylistCatalog after,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final var beforeList = before.sceneGroups().stream()
                .filter(g -> request.targetId().equals(g.id()))
                .findFirst()
                .map(PhysicsSimulatorService.SceneGroupEntry::blendItems)
                .orElse(List.of());
        final var afterList = after.sceneGroups().stream()
                .filter(g -> request.targetId().equals(g.id()))
                .findFirst()
                .map(PhysicsSimulatorService.SceneGroupEntry::blendItems)
                .orElse(List.of());
        if (request.itemIndex() < 0
                || request.itemIndex() >= beforeList.size()
                || request.targetIndex() < 0
                || request.targetIndex() >= afterList.size()) {
            return false;
        }
        return Objects.equals(beforeList.get(request.itemIndex()), afterList.get(request.targetIndex()));
    }

    private static boolean verifySceneGroupItemUpdated(
            final PhysicsSimulatorService.PlaylistCatalog after,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final var group = after.sceneGroups().stream()
                .filter(g -> request.targetId().equals(g.id()))
                .findFirst()
                .orElse(null);
        if (group == null
                || request.itemIndex() < 0
                || request.itemIndex() >= group.blendItems().size()) {
            return false;
        }
        final PhysicsSimulatorService.SceneGroupItemEntry item =
                group.blendItems().get(request.itemIndex());
        if (request.blendMode() != null && item.blendMode() != request.blendMode()) {
            return false;
        }
        if (request.weight() != null && Math.abs(item.weight() - request.weight()) > WEIGHT_TOLERANCE) {
            return false;
        }
        return true;
    }

    private static void rename(final List<?> entries, final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object entry = findById(entries, request.targetId());
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        invoke(entry, NAME_SETTER, request.newName());
    }

    private static void duplicateEntry(
            final ClassLoader loader,
            final List<?> entries,
            final PhysicsSimulatorService.PlaylistMutationRequest request,
            final String guidClassName) {
        final Object source = findById(entries, request.targetId());
        if (source == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final Object copy = invoke(source, DEEP_COPY_METHOD, newCopyContext(loader));
        final Object freshGuid = newInstance(type(loader, guidClassName), new Class<?>[0]);
        invoke(copy, GUID_SETTER, freshGuid);
        if (request.newName() != null && !request.newName().isBlank()) {
            invoke(copy, NAME_SETTER, request.newName());
        }
        listAdd(entries, copy);
    }

    private static void removeEntry(final List<?> entries, final String targetId) {
        final Object entry = findById(entries, targetId);
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        entries.remove(entry);
    }

    private static void selectEntry(
            final List<?> entries,
            final Object settings,
            final PhysicsSimulatorService.PlaylistMutationRequest request,
            final String setter) {
        final Object entry = findById(entries, request.targetId());
        if (entry == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        invoke(settings, setter, invoke(entry, GUID_GETTER));
    }

    private static void addPlaylistItem(
            final ClassLoader loader,
            final Object animation,
            final List<?> playlists,
            final List<?> sceneGroups,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object playlist = findById(playlists, request.targetId());
        if (playlist == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final String itemId = request.itemId();
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalArgumentException(ERR_SCENE_MISSING);
        }
        final Map<String, SceneInfo> scenesById = scenesById(animation);
        final Object concreteGuid;
        if (scenesById.containsKey(itemId)) {
            concreteGuid = newInstance(type(loader, SCENE_GUID_CLASS), new Class<?>[] {String.class}, itemId);
        } else if (findById(sceneGroups, itemId) != null) {
            concreteGuid = newInstance(type(loader, SCENE_GROUP_GUID_CLASS), new Class<?>[] {String.class}, itemId);
        } else {
            throw new IllegalArgumentException(ERR_SCENE_MISSING);
        }
        final Object item = newInstance(
                type(loader, PLAYLIST_ITEM_DATA_CLASS), new Class<?>[] {type(loader, GUID_CLASS)}, concreteGuid);
        listAdd(mutableList(invoke(playlist, LIST_GETTER)), item);
    }

    private static void addSceneGroupItem(
            final ClassLoader loader,
            final Object animation,
            final List<?> sceneGroups,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object sceneGroup = findById(sceneGroups, request.targetId());
        if (sceneGroup == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final String sceneId = request.itemId();
        final Map<String, SceneInfo> scenesById = scenesById(animation);
        if (sceneId == null || sceneId.isBlank() || !scenesById.containsKey(sceneId)) {
            throw new IllegalArgumentException(ERR_SCENE_MISSING);
        }
        final Object sceneGuid = newInstance(type(loader, SCENE_GUID_CLASS), new Class<?>[] {String.class}, sceneId);
        final PhysicsSimulatorService.SceneGroupBlendMode mode = request.blendMode() != null
                ? request.blendMode()
                : PhysicsSimulatorService.SceneGroupBlendMode.OVERWRITE;
        final float weight = request.weight() != null ? request.weight().floatValue() : DEFAULT_ITEM_WEIGHT;
        final Object nativeMode = nativeBlendMode(loader, mode);
        final Object item = newInstance(
                type(loader, SCENE_GROUP_ITEM_DATA_CLASS),
                new Class<?>[] {type(loader, SCENE_GUID_CLASS), type(loader, SCENE_GROUP_ITEM_TYPE_CLASS), float.class},
                sceneGuid,
                nativeMode,
                Float.valueOf(weight));
        listAdd(mutableList(invoke(sceneGroup, LIST_GETTER)), item);
    }

    private static void updateSceneGroupItem(
            final ClassLoader loader,
            final List<?> sceneGroups,
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object sceneGroup = findById(sceneGroups, request.targetId());
        if (sceneGroup == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final List<?> items = mutableList(invoke(sceneGroup, LIST_GETTER));
        if (request.itemIndex() < 0 || request.itemIndex() >= items.size()) {
            throw new IllegalArgumentException(ERR_INDEX_OUT_OF_RANGE);
        }
        final Object item = items.get(request.itemIndex());
        if (request.blendMode() != null) {
            invoke(item, ITEM_TYPE_SETTER, nativeBlendMode(loader, request.blendMode()));
        }
        if (request.weight() != null) {
            invoke(item, ITEM_WEIGHT_SETTER, request.weight());
        }
    }

    private static void removeItem(
            final List<?> containers, final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object container = findById(containers, request.targetId());
        if (container == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final List<?> items = mutableList(invoke(container, LIST_GETTER));
        if (request.itemIndex() < 0 || request.itemIndex() >= items.size()) {
            throw new IllegalArgumentException(ERR_INDEX_OUT_OF_RANGE);
        }
        items.remove(request.itemIndex());
    }

    private static void reorderItem(
            final List<?> containers, final PhysicsSimulatorService.PlaylistMutationRequest request) {
        final Object container = findById(containers, request.targetId());
        if (container == null) {
            throw new IllegalArgumentException(ERR_PLAYLIST_MISSING);
        }
        final List<?> items = mutableList(invoke(container, LIST_GETTER));
        if (request.itemIndex() < 0
                || request.itemIndex() >= items.size()
                || request.targetIndex() < 0
                || request.targetIndex() >= items.size()) {
            throw new IllegalArgumentException(ERR_INDEX_OUT_OF_RANGE);
        }
        if (request.itemIndex() == request.targetIndex()) {
            return;
        }
        final Object moved = items.remove(request.itemIndex());
        listAdd(items, request.targetIndex(), moved);
    }

    private static Object newNamed(final ClassLoader loader, final String className, final String name) {
        final Class<?> targetType = type(loader, className);
        return newInstance(targetType, new Class<?>[] {String.class}, name == null ? "" : name);
    }

    private static Object newCopyContext(final ClassLoader loader) {
        return newInstance(type(loader, COPY_CONTEXT_CLASS), new Class<?>[0]);
    }

    private static Object deepCopyOrNull(final ClassLoader loader, final Object target) {
        try {
            return invoke(target, DEEP_COPY_METHOD, newCopyContext(loader));
        } catch (RuntimeException | LinkageError failure) {
            return null;
        }
    }

    private static Object createNativeSettingsEdit(
            final ClassLoader loader, final Object sceneBlendingPanel, final Object settings) {
        if (sceneBlendingPanel == null || settings == null) {
            return null;
        }
        try {
            return newInstance(
                    type(loader, SETTINGS_EDIT_CLASS),
                    new Class<?>[] {type(loader, SCENE_BLENDING_PANEL_CLASS), type(loader, SETTINGS_SOURCE_CLASS)},
                    sceneBlendingPanel,
                    settings);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static void restoreSettings(
            final ClassLoader loader,
            final Object settings,
            final Object beforeSnapshot,
            final Object nativeSettingsEdit) {
        if (nativeSettingsEdit != null) {
            try {
                invoke(nativeSettingsEdit, "undo");
                return;
            } catch (RuntimeException | LinkageError ignored) {
                // Fall back to direct deep-copy reinit below.
            }
        }
        if (beforeSnapshot != null) {
            invoke(settings, REINIT_METHOD, beforeSnapshot, newCopyContext(loader));
        }
    }

    private static void refreshAfterChange(
            final NativePhysicsSimulatorBridge.HostContext context, final Object sceneBlendingPanel) {
        if (context != null && context.source() != null) {
            invoke(context.source(), UPDATE_MODEL_INSTANCES);
        }
        refreshSceneBlendingPanel(sceneBlendingPanel);
    }

    /** Refreshes the native scene-blending panel synchronously across Cubism 5.0.00-5.3.05. */
    static void refreshSceneBlendingPanel(final Object sceneBlendingPanel) {
        if (sceneBlendingPanel == null) {
            return;
        }
        final Method refresh = findVoidNoArgMethod(sceneBlendingPanel.getClass(), PANEL_REFRESH_METHOD);
        final Method target = refresh != null
                ? refresh
                : findVoidNoArgMethod(sceneBlendingPanel.getClass(), PANEL_REFRESH_METHOD_LEGACY);
        if (target == null) {
            return;
        }
        try {
            HostHandleBinder.invokeMethod(target, sceneBlendingPanel);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // A non-showing or partially initialized panel must not fail an already committed write.
        }
    }

    private static Method findVoidNoArgMethod(final Class<?> owner, final String methodName) {
        final Method candidate = HostHandleBinder.findMethod(owner, methodName);
        if (candidate != null && candidate.getReturnType() == void.class) {
            return candidate;
        }
        return null;
    }

    /** Resolves the live scene-blending panel of an open simulator window, or {@code null}. */
    static Object sceneBlendingPanel(final NativePhysicsWindowController.ViewerWindow window) {
        if (window == null || window.viewer() == null) {
            return null;
        }
        final Object viewerPanel = HostHandleBinder.tryInvokeZeroArg(window.viewer(), VIEWER_PANEL_GETTER);
        if (viewerPanel == null) {
            return null;
        }
        return HostHandleBinder.tryInvokeZeroArg(viewerPanel, SCENE_BLENDING_PANEL_GETTER);
    }

    private static LinkedAnimation resolveLinkedAnimation(final NativePhysicsWindowController.ViewerWindow window) {
        if (window == null || window.viewer() == null) {
            return null;
        }
        final Object viewerState = invoke(window.viewer(), VIEWER_STATE_GETTER);
        if (viewerState == null) {
            return null;
        }
        final Object animationFile = invoke(viewerState, ANIMATION_FILE_GETTER);
        if (animationFile == null) {
            return null;
        }
        final Object animation = invoke(animationFile, ANIMATION_GETTER);
        if (animation == null) {
            return null;
        }
        final Object settings = invoke(animation, SCENE_BLENDING_GETTER);
        return settings == null ? null : new LinkedAnimation(animation, settings);
    }

    private static Map<String, SceneInfo> scenesById(final Object animation) {
        final Map<String, SceneInfo> scenes = new LinkedHashMap<>();
        if (animation == null) {
            return scenes;
        }
        for (final Object scene : asList(invoke(animation, SCENES_GETTER))) {
            if (scene == null) {
                continue;
            }
            final String id = guidText(invoke(scene, SCENE_GUID_GETTER));
            if (id.isEmpty()) {
                continue;
            }
            final Object rawName = HostHandleBinder.tryInvokeZeroArg(scene, SCENE_NAME_GETTER);
            final String name = rawName instanceof String text ? text : "";
            final float duration = durationSecondsOf(scene);
            scenes.put(id, new SceneInfo(id, name, duration));
        }
        return scenes;
    }

    private static float durationSecondsOf(final Object scene) {
        final Object movieInfo = HostHandleBinder.tryInvokeZeroArg(scene, MOVIE_INFO_GETTER);
        if (movieInfo == null) {
            return 0.0F;
        }
        final Object rawDuration = HostHandleBinder.tryInvokeZeroArg(movieInfo, MOVIE_DURATION_GETTER);
        final Object rawFps = HostHandleBinder.tryInvokeZeroArg(movieInfo, MOVIE_FPS_GETTER);
        final double frames = rawDuration instanceof Number number ? number.doubleValue() : 0.0;
        final double fps = rawFps instanceof Number number ? number.doubleValue() : 0.0;
        if (fps <= 0.0 || frames <= 0.0) {
            return 0.0F;
        }
        return (float) (frames / fps);
    }

    private static boolean isSceneGroupGuid(
            final Object rawGuid,
            final String itemId,
            final Map<String, SceneInfo> scenesById,
            final Map<String, String> sceneGroupNamesById) {
        if (rawGuid != null && SCENE_GROUP_GUID_CLASS.equals(rawGuid.getClass().getName())) {
            return true;
        }
        if (rawGuid != null && SCENE_GUID_CLASS.equals(rawGuid.getClass().getName())) {
            return false;
        }
        return sceneGroupNamesById.containsKey(itemId) && !scenesById.containsKey(itemId);
    }

    private static PhysicsSimulatorService.SceneGroupBlendMode blendModeOf(final Object rawType) {
        if (rawType instanceof Enum<?> value && BLEND_ADDITIVE.equalsIgnoreCase(value.name())) {
            return PhysicsSimulatorService.SceneGroupBlendMode.ADDITIVE;
        }
        if (rawType instanceof String text && BLEND_ADDITIVE.equalsIgnoreCase(text)) {
            return PhysicsSimulatorService.SceneGroupBlendMode.ADDITIVE;
        }
        return PhysicsSimulatorService.SceneGroupBlendMode.OVERWRITE;
    }

    private static Object nativeBlendMode(
            final ClassLoader loader, final PhysicsSimulatorService.SceneGroupBlendMode mode) {
        final String constant =
                mode == PhysicsSimulatorService.SceneGroupBlendMode.ADDITIVE ? BLEND_ADDITIVE : BLEND_OVERWRITE;
        final Object[] constants = type(loader, SCENE_GROUP_ITEM_TYPE_CLASS).getEnumConstants();
        if (constants != null) {
            for (final Object candidate : constants) {
                if (candidate instanceof Enum<?> value && constant.equalsIgnoreCase(value.name())) {
                    return candidate;
                }
            }
        }
        throw new IllegalArgumentException("Unknown scene group blend mode: " + constant);
    }

    private static Object findById(final List<?> entries, final String targetId) {
        if (targetId == null) {
            return null;
        }
        for (final Object entry : entries) {
            if (entry != null && targetId.equals(guidText(invoke(entry, GUID_GETTER)))) {
                return entry;
            }
        }
        return null;
    }

    private static List<?> mutableList(final Object value) {
        if (!(value instanceof List<?> list)) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        return list;
    }

    private static void listAdd(final List<?> list, final Object element) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(List.class, "add", Object.class), list, element);
        } catch (ReflectiveOperationException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to append scene blending list entry", failure);
        }
    }

    private static void listAdd(final List<?> list, final int index, final Object element) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(List.class, "add", int.class, Object.class),
                    list,
                    Integer.valueOf(index),
                    element);
        } catch (ReflectiveOperationException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to insert scene blending list entry", failure);
        }
    }

    private static String nameOf(final Object entry) {
        final Object name = invoke(entry, NAME_GETTER);
        return name instanceof String text ? text : "";
    }

    private static String guidText(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = HostHandleBinder.tryInvokeZeroArg(rawGuid, GUID_UUID_GETTER);
        if (value instanceof String text) {
            return text;
        }
        return rawGuid.toString();
    }

    private record LinkedAnimation(Object animation, Object settings) {}

    private record SceneInfo(String id, String name, float durationSeconds) {}
}
