package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent.Operation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.util.List;
import java.util.Objects;

/** Package-private delegate for OW motion, user-data, model-settings, bookmark, preview, project, and diagnostics services. */
final class CubismFacadeOwAndAnimationDelegate {

    private static final String OW_MOTIONS_READ = "owMotions.read";
    private static final String OW_MOTIONS_WRITE = "owMotions.write";
    private static final String OW_USER_DATA_READ = "owUserData.read";
    private static final String OW_USER_DATA_WRITE = "owUserData.write";
    private static final String OW_MODEL_SETTINGS_READ = "owModelSettings.read";
    private static final String OW_MODEL_SETTINGS_WRITE = "owModelSettings.write";
    private static final String OW_PREVIEW_READ = "owPreview.read";
    private static final String OW_PREVIEW_WRITE = "owPreview.write";
    private static final String OW_PROJECT_READ = "owProject.read";
    private static final String OW_PROJECT_WRITE = "owProject.write";
    private static final String OW_PROJECT_SAVE_AS = "owProject.saveProjectAs";
    private static final String OW_DIAGNOSTICS_READ = "owDiagnostics.read";
    private static final String ANIMATION_BOOKMARKS_READ = "animation.bookmarks.read";
    private static final String ANIMATION_BOOKMARKS_WRITE = "animation.bookmarks.write";

    private final CubismFacadeImpl facade;

    CubismFacadeOwAndAnimationDelegate(final CubismFacadeImpl facade) {
        this.facade = facade;
    }

    dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions() {
        return owMotions(facade.editorBridgeServices.owMotions());
    }

    dev.turboism.sdk.cubism.owmotion.OwMotionService owMotions(
            final dev.turboism.sdk.cubism.owmotion.OwMotionService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owmotion.OwMotionService unavailable =
                dev.turboism.sdk.cubism.owmotion.OwMotionService.unavailable();
        return new dev.turboism.sdk.cubism.owmotion.OwMotionService() {
            @Override
            public List<MotionGroupSnapshot> listGroups() {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listGroups();
                return live.listGroups();
            }

            @Override
            public List<MotionSnapshot> listMotions() {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listMotions();
                return live.listMotions();
            }

            @Override
            public List<MotionSnapshot> listMotions(final String groupName) {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listMotions(groupName);
                return live.listMotions(groupName);
            }

            @Override
            public MotionSnapshot motion(final String motionId) {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.motion(motionId);
                return live.motion(motionId);
            }

            @Override
            public MotionSnapshot importMotion(final String groupName, final java.nio.file.Path sourceFile) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.importMotion(groupName, sourceFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.IMPORT_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        groupName,
                        "Import OW Motion",
                        () -> live.importMotion(groupName, sourceFile));
            }

            @Override
            public MotionSnapshot importMotion(
                    final String groupName, final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                facade.requireFileRead(OW_MOTIONS_WRITE);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!facade.source.isHostPresent()) return unavailable.importMotion(groupName, sourceFile);
                final java.nio.file.Path resolved = facade.resolveOwReadSource(sourceFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.IMPORT_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        groupName,
                        "Import OW Motion",
                        () -> live.importMotion(groupName, resolved));
            }

            @Override
            public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.assignGroup(motionId, targetGroupName);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.ASSIGN_OW_MOTION_GROUP,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Assign OW Motion Group",
                        () -> live.assignGroup(motionId, targetGroupName));
            }

            @Override
            public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.updateMotionSettings(request);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.UPDATE_OW_MOTION_SETTINGS,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        null,
                        "Update OW Motion Settings",
                        () -> live.updateMotionSettings(request));
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final java.nio.file.Path audioFile) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.bindAudio(motionId, audioFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.BIND_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Bind OW Motion Audio",
                        () -> live.bindAudio(motionId, audioFile));
            }

            @Override
            public MotionSnapshot bindAudio(final String motionId, final dev.turboism.sdk.ui.UserFileHandle audioFile) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                facade.requireFileRead(OW_MOTIONS_WRITE);
                Objects.requireNonNull(audioFile, "audioFile");
                if (!facade.source.isHostPresent()) return unavailable.bindAudio(motionId, audioFile);
                final java.nio.file.Path resolved = facade.resolveOwReadSource(audioFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.BIND_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Bind OW Motion Audio",
                        () -> live.bindAudio(motionId, resolved));
            }

            @Override
            public MotionSnapshot clearAudio(final String motionId) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.clearAudio(motionId);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.CLEAR_OW_MOTION_AUDIO,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Clear OW Motion Audio",
                        () -> live.clearAudio(motionId));
            }

            @Override
            public List<MotionSnapshot> deleteMotion(final String motionId) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.deleteMotion(motionId);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.DELETE_OW_MOTION,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Delete OW Motion",
                        () -> live.deleteMotion(motionId));
            }

            @Override
            public MotionPreviewState previewPlay(final String motionId) {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.previewPlay(motionId);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.PLAY_OW_MOTION_PREVIEW,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        motionId,
                        "Play OW Motion Preview",
                        () -> live.previewPlay(motionId));
            }

            @Override
            public MotionPreviewState previewStop() {
                facade.requireOwWrite(OW_MOTIONS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.previewStop();
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.STOP_OW_MOTION_PREVIEW,
                        CubismOperation.MANAGE_OW_MOTIONS,
                        null,
                        "Stop OW Motion Preview",
                        live::previewStop);
            }

            @Override
            public List<MotionEventSnapshot> listEvents(final String motionId) {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.listEvents(motionId);
                return live.listEvents(motionId);
            }

            @Override
            public List<EventMessageSnapshot> recentEventMessages() {
                facade.requireModelRead(OW_MOTIONS_READ);
                if (!facade.source.isHostPresent()) return unavailable.recentEventMessages();
                return live.recentEventMessages();
            }
        };
    }

    dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData() {
        return owUserData(facade.editorBridgeServices.owUserData());
    }

    dev.turboism.sdk.cubism.owuserdata.OwUserDataService owUserData(
            final dev.turboism.sdk.cubism.owuserdata.OwUserDataService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owuserdata.OwUserDataService unavailable =
                dev.turboism.sdk.cubism.owuserdata.OwUserDataService.unavailable();
        return new dev.turboism.sdk.cubism.owuserdata.OwUserDataService() {
            @Override
            public UserDataSnapshot listUserData() {
                facade.requireModelRead(OW_USER_DATA_READ);
                if (!facade.source.isHostPresent()) return unavailable.listUserData();
                return live.listUserData();
            }

            @Override
            public UserDataSnapshot importUserData(final java.nio.file.Path sourceFile) {
                facade.requireOwWrite(OW_USER_DATA_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.importUserData(sourceFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.IMPORT_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        CubismFacadeAdapters.pathFileName(sourceFile),
                        "Import OW User Data",
                        () -> live.importUserData(sourceFile));
            }

            @Override
            public UserDataSnapshot importUserData(final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                facade.requireOwWrite(OW_USER_DATA_WRITE);
                facade.requireFileRead(OW_USER_DATA_WRITE);
                Objects.requireNonNull(sourceFile, "sourceFile");
                if (!facade.source.isHostPresent()) return unavailable.importUserData(sourceFile);
                final java.nio.file.Path resolved = facade.resolveOwReadSource(sourceFile);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.IMPORT_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        CubismFacadeAdapters.pathFileName(resolved),
                        "Import OW User Data",
                        () -> live.importUserData(resolved));
            }

            @Override
            public UserDataSnapshot unloadUserData() {
                facade.requireOwWrite(OW_USER_DATA_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.unloadUserData();
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.UNLOAD_OW_USER_DATA,
                        CubismOperation.MANAGE_OW_USER_DATA,
                        null,
                        "Unload OW User Data",
                        live::unloadUserData);
            }
        };
    }

    dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings() {
        return owModelSettings(facade.editorBridgeServices.owModelSettings());
    }

    dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks() {
        return animationParameterBookmarks(facade.editorBridgeServices.animationParameterBookmarks());
    }

    dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService animationParameterBookmarks(
            final dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService unavailable =
                dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.unavailable();
        return new dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService() {
            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                facade.requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!facade.source.isHostPresent()) return unavailable.scene();
                return live.scene();
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                facade.requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!facade.source.isHostPresent()) return unavailable.scene(sceneName);
                return live.scene(sceneName);
            }

            @Override
            public java.util.List<ParameterBookmarkSceneSnapshot> scenes() {
                facade.requireModelRead(ANIMATION_BOOKMARKS_READ);
                if (!facade.source.isHostPresent()) return unavailable.scenes();
                return live.scenes();
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                Objects.requireNonNull(request, "request");
                if (!facade.source.isHostPresent()) return unavailable.createLabel(request);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK,
                        request.trackGuid(),
                        () -> live.createLabel(request),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent())
                    return unavailable.renameLabel(sceneName, trackGuid, labelIndex, title);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.renameLabel(sceneName, trackGuid, labelIndex, title),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final java.util.List<dev.turboism.sdk.cubism.id.ParameterId> paramIds) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent())
                    return unavailable.updateLabelParameters(sceneName, trackGuid, labelIndex, paramIds);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
                        trackGuid,
                        () -> live.updateLabelParameters(sceneName, trackGuid, labelIndex, paramIds),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent())
                    return unavailable.updateLabelPosition(sceneName, trackGuid, labelIndex, position);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
                        trackGuid,
                        () -> live.updateLabelPosition(sceneName, trackGuid, labelIndex, position),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.deleteLabel(sceneName, trackGuid, labelIndex);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.deleteLabel(sceneName, trackGuid, labelIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent())
                    return unavailable.moveLabel(sceneName, trackGuid, fromIndex, toIndex);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK,
                        trackGuid,
                        () -> live.moveLabel(sceneName, trackGuid, fromIndex, toIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.moveCarrierTrack(sceneName, trackGuid, toIndex);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                        trackGuid,
                        () -> live.moveCarrierTrack(sceneName, trackGuid, toIndex),
                        result -> result != null);
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                facade.requireModelWrite(ANIMATION_BOOKMARKS_WRITE);
                Objects.requireNonNull(request, "request");
                if (!facade.source.isHostPresent()) return unavailable.copyLabels(request);
                return CubismFacadeAdapters.runVetoGuardedSemantic(
                        facade,
                        live,
                        dev.turboism.sdk.cubism.event.CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                        request.sourceTrackGuid(),
                        () -> live.copyLabels(request),
                        result -> result != null && result.copiedCount() > 0);
            }
        };
    }

    dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService owModelSettings(
            final dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService unavailable =
                dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService.unavailable();
        return new dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService() {
            @Override
            public ModelSettingsCapabilities capabilities() {
                facade.requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!facade.source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public PhysicsSettingsSnapshot readPhysics() {
                facade.requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!facade.source.isHostPresent()) return unavailable.readPhysics();
                return live.readPhysics();
            }

            @Override
            public PhysicsApplyResult applyPhysicsToModel(final float deltaTimeSeconds) {
                facade.requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.applyPhysicsToModel(deltaTimeSeconds);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.APPLY_OW_PHYSICS_TO_MODEL,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        "dt:" + deltaTimeSeconds,
                        "Apply OW Physics To Model",
                        () -> live.applyPhysicsToModel(deltaTimeSeconds));
            }

            @Override
            public ModelSettingsSnapshot readModelSettings() {
                facade.requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!facade.source.isHostPresent()) return unavailable.readModelSettings();
                return live.readModelSettings();
            }

            @Override
            public ModelSettingsSnapshot updateModelSettings(final ModelSettingsUpdateRequest request) {
                facade.requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.updateModelSettings(request);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.UPDATE_OW_MODEL_SETTINGS,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        null,
                        "Update OW Model Settings",
                        () -> live.updateModelSettings(request));
            }

            @Override
            public TextureSettingsSnapshot readTextureSettings() {
                facade.requireModelRead(OW_MODEL_SETTINGS_READ);
                if (!facade.source.isHostPresent()) return unavailable.readTextureSettings();
                return live.readTextureSettings();
            }

            @Override
            public TextureSettingsSnapshot updateTextureSettings(final TextureSettingsUpdateRequest request) {
                facade.requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                Objects.requireNonNull(request, "request");
                if (request.replacementTexture() != null) {
                    facade.requireFileRead(OW_MODEL_SETTINGS_WRITE);
                }
                if (!facade.source.isHostPresent()) return unavailable.updateTextureSettings(request);
                final String subjectId = request.textureIndex() == null ? null : "texture:" + request.textureIndex();
                if (request.replacementTexture() != null) {
                    final java.nio.file.Path resolved = facade.resolveOwReadSource(request.replacementTexture());
                    return CubismFacadeAdapters.runOwWrite(
                            facade,
                            Operation.UPDATE_OW_TEXTURE_SETTINGS,
                            CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                            subjectId,
                            "Update OW Texture Settings",
                            () -> facade.editorBridgeServices.updateTextureSettingsResolved(
                                    live, request.mipmapEnabled(), request.textureIndex(), resolved));
                }
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.UPDATE_OW_TEXTURE_SETTINGS,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        subjectId,
                        "Update OW Texture Settings",
                        () -> live.updateTextureSettings(request));
            }

            @Override
            public TextureEdgeColorExtendResult extendTextureEdgeColor(final TextureEdgeColorExtendRequest request) {
                facade.requireOwWrite(OW_MODEL_SETTINGS_WRITE);
                Objects.requireNonNull(request, "request");
                if (!facade.source.isHostPresent()) return unavailable.extendTextureEdgeColor(request);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.UPDATE_OW_TEXTURE_SETTINGS,
                        CubismOperation.UPDATE_OW_MODEL_SETTINGS,
                        "texture:" + request.textureIndex(),
                        "Extend OW Texture Edge Color",
                        () -> live.extendTextureEdgeColor(request));
            }
        };
    }

    dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview() {
        return owPreview(facade.editorBridgeServices.owPreview());
    }

    dev.turboism.sdk.cubism.owpreview.OwPreviewService owPreview(
            final dev.turboism.sdk.cubism.owpreview.OwPreviewService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owpreview.OwPreviewService unavailable =
                dev.turboism.sdk.cubism.owpreview.OwPreviewService.unavailable();
        return new dev.turboism.sdk.cubism.owpreview.OwPreviewService() {
            @Override
            public PreviewCapabilities capabilities() {
                facade.requireModelRead(OW_PREVIEW_READ);
                if (!facade.source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public PreviewStateSnapshot readState() {
                facade.requireModelRead(OW_PREVIEW_READ);
                if (!facade.source.isHostPresent()) return unavailable.readState();
                return live.readState();
            }

            @Override
            public CameraScaleReadResult getCameraScale() {
                facade.requireModelRead(OW_PREVIEW_READ);
                if (!facade.source.isHostPresent()) return unavailable.getCameraScale();
                return live.getCameraScale();
            }

            @Override
            public PreviewActionResult setCameraScale(final float scale) {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setCameraScale(scale);
                return live.setCameraScale(scale);
            }

            @Override
            public PreviewActionResult showFullModel() {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.showFullModel();
                return live.showFullModel();
            }

            @Override
            public PreviewActionResult centerCamera() {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.centerCamera();
                return live.centerCamera();
            }

            @Override
            public PreviewActionResult clearMouseMotion() {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.clearMouseMotion();
                return live.clearMouseMotion();
            }

            @Override
            public BackgroundColorSnapshot readBackgroundColor() {
                facade.requireModelRead(OW_PREVIEW_READ);
                if (!facade.source.isHostPresent()) return unavailable.readBackgroundColor();
                return live.readBackgroundColor();
            }

            @Override
            public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setBackgroundColor(color);
                return live.setBackgroundColor(color);
            }

            @Override
            public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setTranslucentBackgroundColor(color);
                return live.setTranslucentBackgroundColor(color);
            }

            @Override
            public PreviewActionResult setTranslucent(final boolean translucent) {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setTranslucent(translucent);
                return live.setTranslucent(translucent);
            }

            @Override
            public PreviewActionResult setFps(final int fps) {
                facade.requireOwWrite(OW_PREVIEW_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setFps(fps);
                return live.setFps(fps);
            }

            @Override
            public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
                facade.requireModelRead(OW_PREVIEW_READ);
                if (!facade.source.isHostPresent()) return unavailable.onCameraScaleChanged(listener);
                final CameraScaleSubscription subscription =
                        live instanceof dev.turboism.adapter.cubism.editor.ow.NativeOwPreviewBridge nativeBridge
                                        && facade.pluginEventOwner != null
                                ? nativeBridge.onCameraScaleChanged(facade.pluginEventOwner, listener)
                                : live.onCameraScaleChanged(listener);
                final dev.turboism.sdk.plugin.DisposableScope scope = facade.pluginScope;
                if (scope == null || subscription == null) {
                    return subscription;
                }
                final dev.turboism.sdk.plugin.Registration scopeRegistration;
                try {
                    scopeRegistration = scope.register(subscription);
                } catch (IllegalStateException scopeClosed) {
                    subscription.close();
                    throw scopeClosed;
                }
                return new CameraScaleSubscription() {
                    @Override
                    public boolean active() {
                        return subscription.active();
                    }

                    @Override
                    public String unavailableReason() {
                        return subscription.unavailableReason();
                    }

                    @Override
                    public void close() {
                        scopeRegistration.close();
                    }
                };
            }
        };
    }

    dev.turboism.sdk.cubism.owproject.OwProjectService owProject() {
        return owProject(facade.editorBridgeServices.owProject());
    }

    dev.turboism.sdk.cubism.owproject.OwProjectService owProject(
            final dev.turboism.sdk.cubism.owproject.OwProjectService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owproject.OwProjectService unavailable =
                dev.turboism.sdk.cubism.owproject.OwProjectService.unavailable();
        return new dev.turboism.sdk.cubism.owproject.OwProjectService() {
            @Override
            public ProjectCapabilities capabilities() {
                facade.requireModelRead(OW_PROJECT_READ);
                if (!facade.source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public ProjectStateSnapshot readState() {
                facade.requireModelRead(OW_PROJECT_READ);
                if (!facade.source.isHostPresent()) return unavailable.readState();
                return live.readState();
            }

            @Override
            public ProjectStateSnapshot saveProject() {
                facade.requireOwWrite(OW_PROJECT_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.saveProject();
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.SAVE_OW_PROJECT,
                        CubismOperation.UPDATE_OW_PROJECT,
                        null,
                        "Save OW Project",
                        live::saveProject);
            }

            @Override
            public ProjectStateSnapshot saveProjectAs(final java.nio.file.Path targetFile) {
                facade.requireOwWrite(OW_PROJECT_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                return CubismFacadeAdapters.runOwWriteExport(
                        facade,
                        Operation.SAVE_OW_PROJECT_AS,
                        CubismOperation.UPDATE_OW_PROJECT,
                        CubismFacadeAdapters.pathFileName(targetFile),
                        "Save OW Project As",
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(targetFile),
                        OW_PROJECT_SAVE_AS,
                        () -> live.saveProjectAs(targetFile),
                        result -> result != null && result.projectLoaded());
            }

            @Override
            public ProjectStateSnapshot saveProjectAs(final dev.turboism.sdk.ui.UserFileHandle targetFile) {
                facade.requireOwWrite(OW_PROJECT_WRITE);
                facade.requireFileWrite(OW_PROJECT_WRITE);
                Objects.requireNonNull(targetFile, "targetFile");
                if (!facade.source.isHostPresent()) return unavailable.saveProjectAs(targetFile);
                final java.nio.file.Path resolvedTarget = facade.resolveOwWriteTarget(targetFile);
                return CubismFacadeAdapters.runOwWriteExport(
                        facade,
                        Operation.SAVE_OW_PROJECT_AS,
                        CubismOperation.UPDATE_OW_PROJECT,
                        CubismFacadeAdapters.pathFileName(resolvedTarget),
                        "Save OW Project As",
                        ExportLifecycleEvent.Kind.OW_MODEL_PROJECT,
                        null,
                        ExportLifecycleCoordinator.sanitizeTargetName(resolvedTarget),
                        OW_PROJECT_SAVE_AS,
                        () -> live.saveProjectAs(resolvedTarget),
                        result -> result != null && result.projectLoaded());
            }

            @Override
            public ProjectStateSnapshot setDirty(final boolean dirty) {
                facade.requireOwWrite(OW_PROJECT_WRITE);
                if (!facade.source.isHostPresent()) return unavailable.setDirty(dirty);
                return CubismFacadeAdapters.runOwWrite(
                        facade,
                        Operation.SET_OW_PROJECT_DIRTY,
                        CubismOperation.UPDATE_OW_PROJECT,
                        "dirty:" + dirty,
                        "Set OW Project Dirty",
                        () -> live.setDirty(dirty));
            }
        };
    }

    dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics() {
        return owDiagnostics(facade.editorBridgeServices.owDiagnostics());
    }

    dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService owDiagnostics(
            final dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService live) {
        facade.requireActiveScope();
        Objects.requireNonNull(live, "live");
        final dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService unavailable =
                dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.unavailable();
        return new dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService() {
            @Override
            public DiagnosticsCapabilities capabilities() {
                facade.requireModelRead(OW_DIAGNOSTICS_READ);
                if (!facade.source.isHostPresent()) return unavailable.capabilities();
                return live.capabilities();
            }

            @Override
            public ModelStatisticsSnapshot readStatistics() {
                facade.requireModelRead(OW_DIAGNOSTICS_READ);
                if (!facade.source.isHostPresent()) return unavailable.readStatistics();
                return live.readStatistics();
            }

            @Override
            public RenderOrderSnapshot readRenderOrder() {
                facade.requireModelRead(OW_DIAGNOSTICS_READ);
                if (!facade.source.isHostPresent()) return unavailable.readRenderOrder();
                return live.readRenderOrder();
            }
        };
    }
}
