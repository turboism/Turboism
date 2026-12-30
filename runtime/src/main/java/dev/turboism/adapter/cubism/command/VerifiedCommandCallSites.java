package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.function.Function;

/**
 * Lazily bound call sites, field handles, constructors, and class checks for
 * verified Cubism Editor command adapters.
 */
final class VerifiedCommandCallSites extends VerifiedCommandBaseCallSites {

    private final String appInstanceAlias;

    private VerifiedCommandCallSites(final EditorDynamicCallSiteTable table, final String appInstanceAlias) {
        super(table);
        this.appInstanceAlias = appInstanceAlias;
    }

    static VerifiedCommandCallSites open(final VerifiedMemberResolver resolver) {
        return open(resolver, null);
    }

    static VerifiedCommandCallSites open(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        return new VerifiedCommandCallSites(
                new EditorDynamicCallSiteTable(resolver, VerifiedCommandCallSites.class.getName()), appInstanceAlias);
    }

    static <T> T withHandles(
            final VerifiedMemberResolver resolver, final Function<VerifiedCommandCallSites, T> action) {
        try (VerifiedCommandCallSites handles = open(resolver)) {
            return action.apply(handles);
        }
    }

    VerifiedMethodCallSite appInstance() {
        if (appInstanceAlias == null) {
            throw new VerifiedAccessException(
                    "app-controller.instance",
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return table.requireStaticMethod(appInstanceAlias);
    }

    VerifiedMethodCallSite fileResourceManagerRefList() {
        return table.requireMethod("cubism.editor-command.file.resource-manager.ref-list");
    }

    VerifiedMethodCallSite fileResourceManagerRootGroup() {
        return table.requireMethod("cubism.editor-command.file.resource-manager.root-group");
    }

    VerifiedMethodCallSite fileResourceGetSrcFile() {
        return table.requireMethod("cubism.editor-command.file.resource.get-src-file");
    }

    VerifiedMethodCallSite fileResourceSetSrcFile() {
        return table.requireMethod("cubism.editor-command.file.resource.set-src-file");
    }

    VerifiedMethodCallSite fileSaveModel() {
        return table.requireMethod("cubism.editor-command.file.save-model");
    }

    VerifiedMethodCallSite fileSaveScene() {
        return table.requireMethod("cubism.editor-command.file.save-scene");
    }

    VerifiedMethodCallSite fileSceneContent() {
        return table.requireMethod("cubism.editor-command.file.scene-content");
    }

    VerifiedMethodCallSite fileSceneAllSoundTracks() {
        return table.requireMethod("cubism.editor-command.file.scene.all-sound-tracks");
    }

    VerifiedMethodCallSite fileSceneAllTracks() {
        return table.requireMethod("cubism.editor-command.file.scene.all-tracks");
    }

    VerifiedMethodCallSite fileSceneAnimation() {
        return table.requireMethod("cubism.editor-command.file.scene.animation");
    }

    VerifiedMethodCallSite fileSceneMovieInfo() {
        return table.requireMethod("cubism.editor-command.file.scene.movie-info");
    }

    VerifiedMethodCallSite fileSerializeReadXml() {
        return table.requireMethod("cubism.editor-command.file.serialize.read-xml");
    }

    VerifiedMethodCallSite fileSerializeWriteXml() {
        return table.requireMethod("cubism.editor-command.file.serialize.write-xml");
    }

    VerifiedMethodCallSite fileTrackResourceRef() {
        return table.requireMethod("cubism.editor-command.file.track.resource-ref");
    }

    VerifiedMethodCallSite gridAllViewContexts() {
        return table.requireMethod("cubism.editor-command.grid.all-view-contexts");
    }

    VerifiedMethodCallSite gridEntityFromDraw() {
        return table.requireMethod("cubism.editor-command.grid.entity-from-draw");
    }

    VerifiedMethodCallSite gridGetBold() {
        return table.requireMethod("cubism.editor-command.grid.get-bold");
    }

    VerifiedMethodCallSite gridGetColor() {
        return table.requireMethod("cubism.editor-command.grid.get-color");
    }

    VerifiedMethodCallSite gridGetJcolor() {
        return table.requireMethod("cubism.editor-command.grid.get-jcolor");
    }

    VerifiedMethodCallSite gridGetSpacing() {
        return table.requireMethod("cubism.editor-command.grid.get-spacing");
    }

    VerifiedMethodCallSite gridModelingDraw() {
        return table.requireMethod("cubism.editor-command.grid.modeling-draw");
    }

    VerifiedMethodCallSite gridSetColor() {
        return table.requireMethod("cubism.editor-command.grid.set-color");
    }

    VerifiedMethodCallSite gridSetReset() {
        return table.requireMethod("cubism.editor-command.grid.set-reset");
    }

    VerifiedMethodCallSite gridSetSpacing() {
        return table.requireMethod("cubism.editor-command.grid.set-spacing");
    }

    VerifiedMethodCallSite gridUpdateManager() {
        return table.requireMethod("cubism.editor-command.grid.update-manager");
    }

    VerifiedMethodCallSite modelingArtMeshFormGetPositions() {
        return table.requireMethod("cubism.editor-command.modeling.art-mesh-form.get-positions");
    }

    VerifiedMethodCallSite modelingArtMeshFormSetPositions() {
        return table.requireMethod("cubism.editor-command.modeling.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite modelingArtMeshKeyforms() {
        return table.requireMethod("cubism.editor-command.modeling.art-mesh.keyforms");
    }

    VerifiedMethodCallSite modelingControllableAddExtension() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.add-extension");
    }

    VerifiedMethodCallSite modelingControllableGetExtensions() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.get-extensions");
    }

    VerifiedMethodCallSite modelingControllableId() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.id");
    }

    VerifiedMethodCallSite modelingControllableIsVisible() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.is-visible");
    }

    VerifiedMethodCallSite modelingControllableKeyformGrid() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.keyform-grid");
    }

    VerifiedMethodCallSite modelingControllableKeyforms() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.keyforms");
    }

    VerifiedMethodCallSite modelingDeformerSourceGuid() {
        return table.requireMethod("cubism.editor-command.modeling.deformer-source.guid");
    }

    VerifiedMethodCallSite modelingDrawableFormGetDrawOrder() {
        return table.requireMethod("cubism.editor-command.modeling.drawable-form.get-draw-order");
    }

    VerifiedMethodCallSite modelingDrawableFormGetOpacity() {
        return table.requireMethod("cubism.editor-command.modeling.drawable-form.get-opacity");
    }

    VerifiedMethodCallSite modelingDrawableFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-command.modeling.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite modelingDrawableFormSetOpacity() {
        return table.requireMethod("cubism.editor-command.modeling.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite modelingEditMode() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode");
    }

    VerifiedMethodCallSite modelingEditModeBaseBeginEdit() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.base.begin-edit");
    }

    VerifiedMethodCallSite modelingEditModeBaseEndEdit() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.base.end-edit");
    }

    VerifiedMethodCallSite modelingEditModeBeginEdit() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.begin-edit");
    }

    VerifiedMethodCallSite modelingEditModeEndEdit() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.end-edit");
    }

    VerifiedMethodCallSite modelingEditModeIsEditing() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.is-editing");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorEditDataArtMesh() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorEditDataList() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorUndoManager() {
        return table.requireMethod("cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager");
    }

    VerifiedMethodCallSite modelingExtendedInterpApply() {
        return table.requireMethod("cubism.editor-command.modeling.extended-interp.apply");
    }

    VerifiedMethodCallSite modelingIdString() {
        return table.requireMethod("cubism.editor-command.modeling.id.string");
    }

    VerifiedMethodCallSite modelingKeyformGridContainsParameter() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-grid.contains-parameter");
    }

    VerifiedMethodCallSite modelingKeyformGridReverseOnParameter() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetInnerDensity() {
        return table.requireMethod("cubism.editor-command.modeling.mesh-generator.set-inner-density");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetMargin() {
        return table.requireMethod("cubism.editor-command.modeling.mesh-generator.set-margin");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetOuterDensity() {
        return table.requireMethod("cubism.editor-command.modeling.mesh-generator.set-outer-density");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetting() {
        return table.requireMethod("cubism.editor-command.modeling.mesh-generator.setting");
    }

    VerifiedMethodCallSite modelingMeshGeneratorUpdateMesh() {
        return table.requireMethod("cubism.editor-command.modeling.mesh-generator.update-mesh");
    }

    VerifiedMethodCallSite modelingModelSourceAllArtMeshes() {
        return table.requireMethod("cubism.editor-command.modeling.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelingModelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-command.modeling.model-source.update-instances");
    }

    VerifiedMethodCallSite modelingModelGetRotationDeformer() {
        return table.requireMethod("cubism.editor-command.modeling.model.get-rotation-deformer");
    }

    VerifiedMethodCallSite modelingParamUtilsAddForRotationDeformer() {
        return table.requireMethod("cubism.editor-command.modeling.param-utils.add-for-rotation-deformer");
    }

    VerifiedMethodCallSite modelingParameterGuid() {
        return table.requireMethod("cubism.editor-command.modeling.parameter.guid");
    }

    VerifiedMethodCallSite modelingSelectedObjects() {
        return table.requireMethod("cubism.editor-command.modeling.selected-objects");
    }

    VerifiedMethodCallSite modelingSelector() {
        return table.requireMethod("cubism.editor-command.modeling.selector");
    }

    VerifiedMethodCallSite modelingUpdateManager() {
        return table.requireMethod("cubism.editor-command.modeling.update-manager");
    }

    VerifiedMethodCallSite paramCtrlDisplayGetSetting() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.get-setting");
    }

    VerifiedMethodCallSite paramCtrlDisplayGetTool() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.get-tool");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerName() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.is-show-marker-name");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerTargetLink() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.is-show-marker-target-link");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMoveArea() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.is-show-move-area");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowWhenHideTrack() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.is-show-when-hide-track");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowWhenPlayScene() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.is-show-when-play-scene");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerName() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.set-show-marker-name");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerTargetLink() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.set-show-marker-target-link");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMoveArea() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.set-show-move-area");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowWhenHideTrack() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.set-show-when-hide-track");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowWhenPlayScene() {
        return table.requireMethod("cubism.editor-command.param-ctrl-display.set-show-when-play-scene");
    }

    VerifiedMethodCallSite resizeGuardActive() {
        return table.requireMethod("cubism.editor-command.resize.guard-active");
    }

    VerifiedMethodCallSite resizeGuardCurrent() {
        return table.requireMethod("cubism.editor-command.resize.guard-current");
    }

    VerifiedMethodCallSite editorHistoryDocumentUndoManager() {
        return table.requireMethod("cubism.editor-history.document.undo-manager");
    }

    VerifiedMethodCallSite editorHistoryManagerPosition() {
        return table.requireMethod("cubism.editor-history.manager.position");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite editModeBegin() {
        return table.requireMethod("cubism.editor-model.edit-mode.begin");
    }

    VerifiedMethodCallSite editModeCurrentUndo() {
        return table.requireMethod("cubism.editor-model.edit-mode.current-undo");
    }

    VerifiedMethodCallSite editModeEnd() {
        return table.requireMethod("cubism.editor-model.edit-mode.end");
    }

    VerifiedMethodCallSite extendedInterpolationForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.forms");
    }

    VerifiedMethodCallSite extendedInterpolationOwner() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.owner");
    }

    VerifiedMethodCallSite guidValue() {
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return table.requireMethod("cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelingDocumentEditMode() {
        return table.requireMethod("cubism.editor-model.modeling-document.edit-mode");
    }

    VerifiedMethodCallSite modelingDocumentMarkDirty() {
        return table.requireMethod("cubism.editor-model.modeling-document.mark-dirty");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return table.requireMethod("cubism.editor-model.track-source.guid");
    }

    VerifiedMethodCallSite trackSourceName() {
        return table.requireMethod("cubism.editor-model.track-source.name");
    }

    VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return table.requireMethod("cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite undoLocalSimpleFactoryCreate() {
        return table.requireMethod("cubism.editor-model.undo.local-simple-factory-create");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return table.requireMethod("cubism.ui-top-menu.app-controller.main-frame");
    }

    VerifiedMethodCallSite mainFrameWindow() {
        return table.requireMethod("cubism.ui-top-menu.main-frame.window");
    }

    VerifiedMethodCallSite menuBarSwing() {
        return table.requireMethod("cubism.ui-top-menu.menu-bar.swing");
    }

    VerifiedMethodCallSite windowMenuBar() {
        return table.requireMethod("cubism.ui-top-menu.window.menu-bar");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.app-controller.instance");
    }

    VerifiedMethodCallSite autoBackupAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.auto-backup.app-controller.instance");
    }

    VerifiedMethodCallSite clipmaskAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.clipmask.app-controller.instance");
    }

    VerifiedMethodCallSite canvasEndEditDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-command.canvas.end-edit-default");
    }

    VerifiedMethodCallSite fileAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.editor-command.file.app-controller.instance");
    }

    VerifiedMethodCallSite fileCreateSceneFromSoundsExecuteStatic() {
        return table.requireStaticMethod("cubism.editor-command.file.create-scene-from-sounds.execute");
    }

    VerifiedMethodCallSite fileMediaExportGifStatic() {
        return table.requireStaticMethod("cubism.editor-command.file.media.export-gif");
    }

    VerifiedMethodCallSite fileMediaProgressMonitorDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-command.file.media.progress-monitor.default");
    }

    VerifiedMethodCallSite gridRepaintDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-command.grid.repaint-default");
    }

    VerifiedMethodCallSite modelingUpdateInspectorStatic() {
        return table.requireStaticMethod("cubism.editor-command.modeling.update-inspector");
    }

    VerifiedMethodCallSite resizeScaleModelStatic() {
        return table.requireStaticMethod("cubism.editor-command.resize.scale-model");
    }

    VerifiedMethodCallSite appControllerInstanceStatic2() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite protectedExportAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.protected-export.app-controller.instance");
    }

    VerifiedMethodCallSite uiMainToolbarAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.ui-main-toolbar.app-controller.instance");
    }

    VerifiedMethodCallSite uiPanelAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.ui-panel.app-controller.instance");
    }

    VerifiedMethodCallSite uiStatusBarAppControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.ui-status-bar.app-controller.instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic3() {
        return table.requireStaticMethod("cubism.ui-top-menu.app-controller.instance");
    }

    VerifiedConstructorCallSite newAnimationCarrayListCreate() {
        return table.requireConstructor("cubism.editor-command.animation.carray-list.create");
    }

    VerifiedConstructorCallSite newCanvasSimpleUndo() {
        return table.requireConstructor("cubism.editor-command.canvas.simple-undo");
    }

    VerifiedConstructorCallSite newCanvasVector2() {
        return table.requireConstructor("cubism.editor-command.canvas.vector2");
    }

    VerifiedConstructorCallSite newCanvasVector2Zero() {
        return table.requireConstructor("cubism.editor-command.canvas.vector2-zero");
    }

    VerifiedConstructorCallSite newFileMediaArrayListCreate() {
        return table.requireConstructor("cubism.editor-command.file.media.array-list-create");
    }

    VerifiedConstructorCallSite newFileMediaCanvasCreate() {
        return table.requireConstructor("cubism.editor-command.file.media.canvas-create");
    }

    VerifiedConstructorCallSite newFileMediaFrameTimeCreate() {
        return table.requireConstructor("cubism.editor-command.file.media.frame-time-create");
    }

    VerifiedConstructorCallSite newFileMediaRenderCtxCreate() {
        return table.requireConstructor("cubism.editor-command.file.media.render-ctx-create");
    }

    VerifiedConstructorCallSite newFileMotionExporterCreate() {
        return table.requireConstructor("cubism.editor-command.file.motion.exporter-create");
    }

    VerifiedConstructorCallSite newFilePartPackageArchiveReaderCreate() {
        return table.requireConstructor("cubism.editor-command.file.part-package.archive-reader-create");
    }

    VerifiedConstructorCallSite newFilePartPackageClipboardContextCreate() {
        return table.requireConstructor("cubism.editor-command.file.part-package.clipboard-context-create");
    }

    VerifiedConstructorCallSite newFilePhysicsExporterCreate() {
        return table.requireConstructor("cubism.editor-command.file.physics.exporter-create");
    }

    VerifiedConstructorCallSite newFileResourceLinkedSoundCreate() {
        return table.requireConstructor("cubism.editor-command.file.resource.linked-sound-create");
    }

    VerifiedConstructorCallSite newGridColorCreate() {
        return table.requireConstructor("cubism.editor-command.grid.color-create");
    }

    VerifiedConstructorCallSite newModelingMeshGeneratorCtor() {
        return table.requireConstructor("cubism.editor-command.modeling.mesh-generator.ctor");
    }

    VerifiedFieldHandle animationLipsyncSyncTrackGuidField() {
        return table.requireField("cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedFieldHandle animationAttrOptionKeyFadeInMsecStaticField() {
        return table.requireStaticField("cubism.editor-command.animation.attr.option-key-fade-in-msec");
    }

    VerifiedFieldHandle animationAttrOptionKeyFadeOutMsecStaticField() {
        return table.requireStaticField("cubism.editor-command.animation.attr.option-key-fade-out-msec");
    }

    VerifiedFieldHandle animationLipsyncCompanionStaticField() {
        return table.requireStaticField("cubism.editor-command.animation.lipsync.companion");
    }

    VerifiedFieldHandle animationUndoFactoryInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.animation.undo-factory.instance");
    }

    VerifiedFieldHandle canvasCompanionStaticField() {
        return table.requireStaticField("cubism.editor-command.canvas.companion");
    }

    VerifiedFieldHandle configInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.config.instance");
    }

    VerifiedFieldHandle fileCreateSceneFromSoundsInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.create-scene-from-sounds.instance");
    }

    VerifiedFieldHandle fileMediaAppCtrlInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.media.app-ctrl-instance");
    }

    VerifiedFieldHandle fileMediaImageUnpremultiplyInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.media.image-unpremultiply.instance");
    }

    VerifiedFieldHandle fileMotionImporterInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.motion.importer-instance");
    }

    VerifiedFieldHandle filePartPackageArchiveFormatInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.archive-format-instance");
    }

    VerifiedFieldHandle filePartPackageConstantsInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.constants-instance");
    }

    VerifiedFieldHandle filePartPackageDataCompanionStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.data-companion");
    }

    VerifiedFieldHandle filePartPackageSerializeDefInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.serialize-def-instance");
    }

    VerifiedFieldHandle filePartPackageSerializerCompressFastStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.serializer-compress-fast");
    }

    VerifiedFieldHandle filePartPackageSerializerInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.part-package.serializer-instance");
    }

    VerifiedFieldHandle fileSerializeInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.file.serialize.instance");
    }

    VerifiedFieldHandle gridDeveloperSettingStaticField() {
        return table.requireStaticField("cubism.editor-command.grid.developer-setting");
    }

    VerifiedFieldHandle gridEntityStaticField() {
        return table.requireStaticField("cubism.editor-command.grid.entity");
    }

    VerifiedFieldHandle modelingAutoBlendOptionGroupSetTargetTypeStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllDeformerStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllDrawableStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllObjectStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeSelectedObjectStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedFieldHandle modelingExtendedInterpInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.extended-interp.instance");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeLinearStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.extended-interp.type.linear");
    }

    VerifiedFieldHandle modelingParamUtilsInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.param-utils.instance");
    }

    VerifiedFieldHandle modelingUiEventUpdatedDirectlyStaticField() {
        return table.requireStaticField("cubism.editor-command.modeling.ui-event.updated-directly");
    }

    VerifiedFieldHandle paramCtrlDisplayAppSettingInstanceStaticField() {
        return table.requireStaticField("cubism.editor-command.param-ctrl-display.app-setting-instance");
    }

    VerifiedFieldHandle resizeGuardStaticField() {
        return table.requireStaticField("cubism.editor-command.resize.guard");
    }

    VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField() {
        return table.requireStaticField("cubism.editor-model.undo.local-simple-factory-instance");
    }

    VerifiedFieldHandle animationLipsyncSyncTrackGuidWritableField() {
        return table.requireWritableField("cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedClassCheck animationModelTrackClass() {
        return table.requireClassCheck("cubism.editor-command.animation.model-track.class");
    }

    VerifiedClassCheck animationSoundTrackClass() {
        return table.requireClassCheck("cubism.editor-command.animation.sound-track.class");
    }

    VerifiedClassCheck canvasEditModeMainClass() {
        return table.requireClassCheck("cubism.editor-command.canvas.edit-mode-main");
    }

    VerifiedClassCheck canvasModelingViewClass() {
        return table.requireClassCheck("cubism.editor-command.canvas.modeling-view");
    }

    VerifiedClassCheck canvasSceneViewClass() {
        return table.requireClassCheck("cubism.editor-command.canvas.scene-view");
    }

    VerifiedClassCheck extendedAutoYureExtensionClass() {
        return table.requireClassCheck("cubism.editor-command.extended.auto-yure-extension.class");
    }

    VerifiedClassCheck extendedClipboardBlendShapeClass() {
        return table.requireClassCheck("cubism.editor-command.extended.clipboard-blend-shape.class");
    }

    VerifiedClassCheck extendedClipboardTransferableClass() {
        return table.requireClassCheck("cubism.editor-command.extended.clipboard-transferable.class");
    }

    VerifiedClassCheck extendedDeformerFormClass() {
        return table.requireClassCheck("cubism.editor-command.extended.deformer-form.class");
    }

    VerifiedClassCheck extendedDrawableFormClass() {
        return table.requireClassCheck("cubism.editor-command.extended.drawable-form.class");
    }

    VerifiedClassCheck extendedGlueFormClass() {
        return table.requireClassCheck("cubism.editor-command.extended.glue-form.class");
    }

    VerifiedClassCheck extendedParameterControllableSourceClass() {
        return table.requireClassCheck("cubism.editor-command.extended.parameter-controllable-source.class");
    }

    VerifiedClassCheck extendedRotationDeformerFormClass() {
        return table.requireClassCheck("cubism.editor-command.extended.rotation-deformer-form.class");
    }

    VerifiedClassCheck extendedShapeCopyDataClass() {
        return table.requireClassCheck("cubism.editor-command.extended.shape-copy-data.class");
    }

    VerifiedClassCheck extendedTextureAtlasClass() {
        return table.requireClassCheck("cubism.editor-command.extended.texture-atlas.class");
    }

    VerifiedClassCheck extendedWarpDeformerClass() {
        return table.requireClassCheck("cubism.editor-command.extended.warp-deformer.class");
    }

    VerifiedClassCheck fileAnimationClass() {
        return table.requireClassCheck("cubism.editor-command.file.animation.class");
    }

    VerifiedClassCheck fileMediaSoundTrackClass() {
        return table.requireClassCheck("cubism.editor-command.file.media.sound-track");
    }

    VerifiedClassCheck fileMotionResultSuccessClass() {
        return table.requireClassCheck("cubism.editor-command.file.motion.result-success");
    }

    VerifiedClassCheck filePartPackageDataClass() {
        return table.requireClassCheck("cubism.editor-command.file.part-package.data-class");
    }

    VerifiedClassCheck filePartPackageEditModeMainClass() {
        return table.requireClassCheck("cubism.editor-command.file.part-package.edit-mode-main");
    }

    VerifiedClassCheck filePartPackagePartSourceClass() {
        return table.requireClassCheck("cubism.editor-command.file.part-package.part-source");
    }

    VerifiedClassCheck fileResourceFileBaseClass() {
        return table.requireClassCheck("cubism.editor-command.file.resource.file-base");
    }

    VerifiedClassCheck fileResourceLinkedGuideImagesClass() {
        return table.requireClassCheck("cubism.editor-command.file.resource.linked-guide-images");
    }

    VerifiedClassCheck fileResourceLinkedMoc3Class() {
        return table.requireClassCheck("cubism.editor-command.file.resource.linked-moc3");
    }

    VerifiedClassCheck fileResourceLinkedSoundClass() {
        return table.requireClassCheck("cubism.editor-command.file.resource.linked-sound");
    }

    VerifiedClassCheck fileSceneDocumentClass() {
        return table.requireClassCheck("cubism.editor-command.file.scene-document");
    }

    VerifiedClassCheck fileTrackLive2dModelClass() {
        return table.requireClassCheck("cubism.editor-command.file.track.live2d-model");
    }

    VerifiedClassCheck fileTrackMotionExportableClass() {
        return table.requireClassCheck("cubism.editor-command.file.track.motion-exportable");
    }

    VerifiedClassCheck modelingArtMeshSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.art-mesh-source.class");
    }

    VerifiedClassCheck modelingArtMeshClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.art-mesh.class");
    }

    VerifiedClassCheck modelingArtPathSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.art-path-source.class");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeSelectedObjectClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedClassCheck modelingDeformerSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.deformer-source.class");
    }

    VerifiedClassCheck modelingDrawableSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.drawable-source.class");
    }

    VerifiedClassCheck modelingEditModeMeshEditorClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.edit-mode.mesh-editor.class");
    }

    VerifiedClassCheck modelingExtendedInterpTypeLinearClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.extended-interp.type.linear");
    }

    VerifiedClassCheck modelingMeshGeneratorClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.mesh-generator.class");
    }

    VerifiedClassCheck modelingParameterControllableSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.parameter-controllable-source.class");
    }

    VerifiedClassCheck modelingRotationDeformerSourceClass() {
        return table.requireClassCheck("cubism.editor-command.modeling.rotation-deformer-source.class");
    }

    VerifiedClassCheck extendedInterpolationClass() {
        return table.requireClassCheck("cubism.editor-model.extended-interpolation.class");
    }

    VerifiedClassCheck animationJavaSoundTrackClass() {
        return table.requireClassCheck("cubism.editor-command.animation.java-sound-track.class");
    }

    VerifiedClassCheck animationSceneTrackClass() {
        return table.requireClassCheck("cubism.editor-command.animation.scene-track.class");
    }

    VerifiedMethodCallSite animationJavaSoundTrackGetSoundLevel() {
        return table.requireMethod("cubism.editor-command.animation.java-sound-track.get-sound-level");
    }

    VerifiedMethodCallSite animationSceneTrackGetSoundLevel() {
        return table.requireMethod("cubism.editor-command.animation.scene-track.get-sound-level");
    }

    VerifiedMethodCallSite animationSoundTrackGetStartFrame() {
        return table.requireMethod("cubism.editor-command.animation.sound-track.get-start-frame");
    }

    VerifiedMethodCallSite animationTrackGetStart() {
        return table.requireMethod("cubism.editor-command.animation.track.get-start");
    }

    VerifiedMethodCallSite animationTrackGetEnd() {
        return table.requireMethod("cubism.editor-command.animation.track.get-end");
    }

    VerifiedMethodCallSite animationTrackGetMute() {
        return table.requireMethod("cubism.editor-command.animation.track.get-mute");
    }

    VerifiedMethodCallSite animationTrackGetSoundEffect() {
        return table.requireMethod("cubism.editor-command.animation.track.get-sound-effect");
    }

    VerifiedFieldHandle animationSoundEffectAttrVolumeField() {
        return table.requireField("cubism.editor-command.animation.sound-effect.attr-volume");
    }

    VerifiedMethodCallSite animationMovieInfoGetFps() {
        return table.requireMethod("cubism.editor-command.animation.movie-info.get-fps");
    }

    VerifiedMethodCallSite animationMovieSoundLevelGetLevel01() {
        return table.requireMethod("cubism.editor-command.animation.movie-sound-level.get-level01");
    }

    VerifiedClassCheck animationProgressClass() {
        return table.requireClassCheck("cubism.editor-command.animation.progress.class");
    }

    VerifiedMethodCallSite animationAttrFGetValueData() {
        return table.requireMethod("cubism.editor-command.animation.attr-f.get-value-data");
    }

    VerifiedMethodCallSite animationAttrFGetKeyFrames() {
        return table.requireMethod("cubism.editor-command.animation.attr-f.get-key-frames");
    }

    VerifiedClassCheck animationMutableSequenceClass() {
        return table.requireClassCheck("cubism.editor-command.animation.mutable-sequence.class");
    }

    VerifiedMethodCallSite animationMutableSequenceRemoveDoubleValueAuto() {
        return table.requireMethod("cubism.editor-command.animation.mutable-sequence.remove-double-value-auto");
    }

    VerifiedMethodCallSite animationMutableSequenceSetDoubleValueAuto() {
        return table.requireMethod("cubism.editor-command.animation.mutable-sequence.set-double-value-auto");
    }

    VerifiedMethodCallSite animationMutableSequenceGetDoubleValue() {
        return table.requireMethod("cubism.editor-command.animation.mutable-sequence.get-double-value");
    }

    VerifiedMethodCallSite animationMutableSequenceForceUpdate() {
        return table.requireMethod("cubism.editor-command.animation.mutable-sequence.force-update");
    }

    VerifiedMethodCallSite animationLipsyncVolumeTypeTrackOutput() {
        return table.requireStaticMethod("cubism.editor-command.animation.lipsync.volume-type-track-output");
    }

    VerifiedMethodCallSite animationLipsyncVolumeTypeSoundSource() {
        return table.requireStaticMethod("cubism.editor-command.animation.lipsync.volume-type-sound-source");
    }
}
