package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.function.Function;

/** Prebound host call sites, constructors, field handles, and class checks for {@code dev.turboism.adapter.cubism.command}. */
final class VerifiedCommandCallSites extends VerifiedCommandBaseCallSites {

    private final String appInstanceAlias;
    private final VerifiedMethodCallSite appInstance;
    private final VerifiedMethodCallSite fileResourceManagerRefList;
    private final VerifiedMethodCallSite fileResourceManagerRootGroup;
    private final VerifiedMethodCallSite fileResourceGetSrcFile;
    private final VerifiedMethodCallSite fileResourceSetSrcFile;
    private final VerifiedMethodCallSite fileSaveModel;
    private final VerifiedMethodCallSite fileSaveScene;
    private final VerifiedMethodCallSite fileSceneContent;
    private final VerifiedMethodCallSite fileSceneAllSoundTracks;
    private final VerifiedMethodCallSite fileSceneAllTracks;
    private final VerifiedMethodCallSite fileSceneAnimation;
    private final VerifiedMethodCallSite fileSceneMovieInfo;
    private final VerifiedMethodCallSite fileSerializeReadXml;
    private final VerifiedMethodCallSite fileSerializeWriteXml;
    private final VerifiedMethodCallSite fileTrackResourceRef;
    private final VerifiedMethodCallSite gridAllViewContexts;
    private final VerifiedMethodCallSite gridEntityFromDraw;
    private final VerifiedMethodCallSite gridGetBold;
    private final VerifiedMethodCallSite gridGetColor;
    private final VerifiedMethodCallSite gridGetJcolor;
    private final VerifiedMethodCallSite gridGetSpacing;
    private final VerifiedMethodCallSite gridModelingDraw;
    private final VerifiedMethodCallSite gridSetColor;
    private final VerifiedMethodCallSite gridSetReset;
    private final VerifiedMethodCallSite gridSetSpacing;
    private final VerifiedMethodCallSite gridUpdateManager;
    private final VerifiedMethodCallSite modelingArtMeshFormGetPositions;
    private final VerifiedMethodCallSite modelingArtMeshFormSetPositions;
    private final VerifiedMethodCallSite modelingArtMeshKeyforms;
    private final VerifiedMethodCallSite modelingControllableAddExtension;
    private final VerifiedMethodCallSite modelingControllableGetExtensions;
    private final VerifiedMethodCallSite modelingControllableId;
    private final VerifiedMethodCallSite modelingControllableIsVisible;
    private final VerifiedMethodCallSite modelingControllableKeyformGrid;
    private final VerifiedMethodCallSite modelingControllableKeyforms;
    private final VerifiedMethodCallSite modelingDeformerSourceGuid;
    private final VerifiedMethodCallSite modelingDrawableFormGetDrawOrder;
    private final VerifiedMethodCallSite modelingDrawableFormGetOpacity;
    private final VerifiedMethodCallSite modelingDrawableFormSetDrawOrder;
    private final VerifiedMethodCallSite modelingDrawableFormSetOpacity;
    private final VerifiedMethodCallSite modelingEditMode;
    private final VerifiedMethodCallSite modelingEditModeBaseBeginEdit;
    private final VerifiedMethodCallSite modelingEditModeBaseEndEdit;
    private final VerifiedMethodCallSite modelingEditModeBeginEdit;
    private final VerifiedMethodCallSite modelingEditModeEndEdit;
    private final VerifiedMethodCallSite modelingEditModeIsEditing;
    private final VerifiedMethodCallSite modelingEditModeMeshEditorEditDataArtMesh;
    private final VerifiedMethodCallSite modelingEditModeMeshEditorEditDataList;
    private final VerifiedMethodCallSite modelingEditModeMeshEditorUndoManager;
    private final VerifiedMethodCallSite modelingExtendedInterpApply;
    private final VerifiedMethodCallSite modelingIdString;
    private final VerifiedMethodCallSite modelingKeyformGridContainsParameter;
    private final VerifiedMethodCallSite modelingKeyformGridReverseOnParameter;
    private final VerifiedMethodCallSite modelingMeshGeneratorSetInnerDensity;
    private final VerifiedMethodCallSite modelingMeshGeneratorSetMargin;
    private final VerifiedMethodCallSite modelingMeshGeneratorSetOuterDensity;
    private final VerifiedMethodCallSite modelingMeshGeneratorSetting;
    private final VerifiedMethodCallSite modelingMeshGeneratorUpdateMesh;
    private final VerifiedMethodCallSite modelingModelSourceAllArtMeshes;
    private final VerifiedMethodCallSite modelingModelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelingModelGetRotationDeformer;
    private final VerifiedMethodCallSite modelingParamUtilsAddForRotationDeformer;
    private final VerifiedMethodCallSite modelingParameterGuid;
    private final VerifiedMethodCallSite modelingSelectedObjects;
    private final VerifiedMethodCallSite modelingSelector;
    private final VerifiedMethodCallSite modelingUpdateManager;
    private final VerifiedMethodCallSite modelingModelGetObject;
    private final VerifiedMethodCallSite modelingControllableCurrentKeyform;
    private final VerifiedMethodCallSite modelingControllableHandlerCreateUndoKeyformEdit;
    private final VerifiedMethodCallSite modelingDrawableFormBoundsRect;
    private final VerifiedMethodCallSite modelingGrectfGetCenter;
    private final VerifiedMethodCallSite modelingGvector2GetX;
    private final VerifiedMethodCallSite modelingGvector2GetY;
    private final VerifiedMethodCallSite modelingCaffineTranslate;
    private final VerifiedMethodCallSite modelingCaffineScale;
    private final VerifiedMethodCallSite modelingRotationDeformerFormGetScale;
    private final VerifiedMethodCallSite modelingRotationDeformerFormSetScale;
    private final VerifiedMethodCallSite paramCtrlDisplayGetSetting;
    private final VerifiedMethodCallSite paramCtrlDisplayGetTool;
    private final VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerName;
    private final VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerTargetLink;
    private final VerifiedMethodCallSite paramCtrlDisplayIsShowMoveArea;
    private final VerifiedMethodCallSite paramCtrlDisplayIsShowWhenHideTrack;
    private final VerifiedMethodCallSite paramCtrlDisplayIsShowWhenPlayScene;
    private final VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerName;
    private final VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerTargetLink;
    private final VerifiedMethodCallSite paramCtrlDisplaySetShowMoveArea;
    private final VerifiedMethodCallSite paramCtrlDisplaySetShowWhenHideTrack;
    private final VerifiedMethodCallSite paramCtrlDisplaySetShowWhenPlayScene;
    private final VerifiedMethodCallSite resizeGuardActive;
    private final VerifiedMethodCallSite resizeGuardCurrent;
    private final VerifiedMethodCallSite editorHistoryDocumentUndoManager;
    private final VerifiedMethodCallSite editorHistoryManagerPosition;
    private final VerifiedMethodCallSite appControllerCompletePack;
    private final VerifiedMethodCallSite artMeshFormPositions;
    private final VerifiedMethodCallSite completePackRepaintCanvas;
    private final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    private final VerifiedMethodCallSite completePackUpdateParameter;
    private final VerifiedMethodCallSite completePackUpdatePartPalette;
    private final VerifiedMethodCallSite editModeBegin;
    private final VerifiedMethodCallSite editModeCurrentUndo;
    private final VerifiedMethodCallSite editModeEnd;
    private final VerifiedMethodCallSite extendedInterpolationForms;
    private final VerifiedMethodCallSite extendedInterpolationOwner;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite modelSourceAllArtMeshes;
    private final VerifiedMethodCallSite modelSourceCurrentInstance;
    private final VerifiedMethodCallSite modelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelingDocumentEditMode;
    private final VerifiedMethodCallSite modelingDocumentMarkDirty;
    private final VerifiedMethodCallSite parameterControllableSourceExtensions;
    private final VerifiedMethodCallSite trackSourceGuid;
    private final VerifiedMethodCallSite trackSourceName;
    private final VerifiedMethodCallSite undoAdd;
    private final VerifiedMethodCallSite undoGroupUndo;
    private final VerifiedMethodCallSite undoLocalSimpleFactoryCreate;
    private final VerifiedMethodCallSite appControllerMainFrame;
    private final VerifiedMethodCallSite mainFrameWindow;
    private final VerifiedMethodCallSite menuBarSwing;
    private final VerifiedMethodCallSite windowMenuBar;
    private final VerifiedMethodCallSite appControllerInstanceStatic;
    private final VerifiedMethodCallSite autoBackupAppControllerInstanceStatic;
    private final VerifiedMethodCallSite clipmaskAppControllerInstanceStatic;
    private final VerifiedMethodCallSite canvasEndEditDefaultStatic;
    private final VerifiedMethodCallSite fileAppControllerInstanceStatic;
    private final VerifiedMethodCallSite fileCreateSceneFromSoundsExecuteStatic;
    private final VerifiedMethodCallSite fileMediaExportGifStatic;
    private final VerifiedMethodCallSite fileMediaProgressMonitorDefaultStatic;
    private final VerifiedMethodCallSite gridRepaintDefaultStatic;
    private final VerifiedMethodCallSite modelingUpdateInspectorStatic;
    private final VerifiedMethodCallSite modelingAcformTransformDefaultStatic;
    private final VerifiedMethodCallSite modelingCopyableCopyDefaultStatic;
    private final VerifiedMethodCallSite resizeScaleModelStatic;
    private final VerifiedMethodCallSite appControllerInstanceStatic2;
    private final VerifiedMethodCallSite protectedExportAppControllerInstanceStatic;
    private final VerifiedMethodCallSite uiMainToolbarAppControllerInstanceStatic;
    private final VerifiedMethodCallSite uiPanelAppControllerInstanceStatic;
    private final VerifiedMethodCallSite uiStatusBarAppControllerInstanceStatic;
    private final VerifiedMethodCallSite appControllerInstanceStatic3;
    private final VerifiedConstructorCallSite newAnimationCarrayListCreate;
    private final VerifiedConstructorCallSite newCanvasSimpleUndo;
    private final VerifiedConstructorCallSite newCanvasVector2;
    private final VerifiedConstructorCallSite newCanvasVector2Zero;
    private final VerifiedConstructorCallSite newFileMediaArrayListCreate;
    private final VerifiedConstructorCallSite newFileMediaCanvasCreate;
    private final VerifiedConstructorCallSite newFileMediaFrameTimeCreate;
    private final VerifiedConstructorCallSite newFileMediaRenderCtxCreate;
    private final VerifiedConstructorCallSite newFileMotionExporterCreate;
    private final VerifiedConstructorCallSite newFilePartPackageArchiveReaderCreate;
    private final VerifiedConstructorCallSite newFilePartPackageClipboardContextCreate;
    private final VerifiedConstructorCallSite newFilePhysicsExporterCreate;
    private final VerifiedConstructorCallSite newFileResourceLinkedSoundCreate;
    private final VerifiedConstructorCallSite newGridColorCreate;
    private final VerifiedConstructorCallSite newModelingMeshGeneratorCtor;
    private final VerifiedConstructorCallSite newModelingGrectfCtor;
    private final VerifiedConstructorCallSite newModelingCaffineCtor;
    private final VerifiedConstructorCallSite newModelingAffineTransformCtor;
    private final VerifiedFieldHandle animationLipsyncSyncTrackGuidField;
    private final VerifiedFieldHandle animationAttrOptionKeyFadeInMsecStaticField;
    private final VerifiedFieldHandle animationAttrOptionKeyFadeOutMsecStaticField;
    private final VerifiedFieldHandle animationLipsyncCompanionStaticField;
    private final VerifiedFieldHandle animationUndoFactoryInstanceStaticField;
    private final VerifiedFieldHandle canvasCompanionStaticField;
    private final VerifiedFieldHandle configInstanceStaticField;
    private final VerifiedFieldHandle fileCreateSceneFromSoundsInstanceStaticField;
    private final VerifiedFieldHandle fileMediaAppCtrlInstanceStaticField;
    private final VerifiedFieldHandle fileMediaImageUnpremultiplyInstanceStaticField;
    private final VerifiedFieldHandle fileMotionImporterInstanceStaticField;
    private final VerifiedFieldHandle filePartPackageArchiveFormatInstanceStaticField;
    private final VerifiedFieldHandle filePartPackageConstantsInstanceStaticField;
    private final VerifiedFieldHandle filePartPackageDataCompanionStaticField;
    private final VerifiedFieldHandle filePartPackageSerializeDefInstanceStaticField;
    private final VerifiedFieldHandle filePartPackageSerializerCompressFastStaticField;
    private final VerifiedFieldHandle filePartPackageSerializerInstanceStaticField;
    private final VerifiedFieldHandle fileSerializeInstanceStaticField;
    private final VerifiedFieldHandle gridDeveloperSettingStaticField;
    private final VerifiedFieldHandle gridEntityStaticField;
    private final VerifiedFieldHandle modelingAutoBlendOptionGroupSetTargetTypeStaticField;
    private final VerifiedFieldHandle modelingAutoBlendTargetTypeAllDeformerStaticField;
    private final VerifiedFieldHandle modelingAutoBlendTargetTypeAllDrawableStaticField;
    private final VerifiedFieldHandle modelingAutoBlendTargetTypeAllObjectStaticField;
    private final VerifiedFieldHandle modelingAutoBlendTargetTypeSelectedObjectStaticField;
    private final VerifiedFieldHandle modelingExtendedInterpInstanceStaticField;
    private final VerifiedFieldHandle modelingExtendedInterpTypeLinearStaticField;
    private final VerifiedFieldHandle modelingParamUtilsInstanceStaticField;
    private final VerifiedFieldHandle modelingUiEventUpdatedDirectlyStaticField;
    private final VerifiedFieldHandle paramCtrlDisplayAppSettingInstanceStaticField;
    private final VerifiedFieldHandle resizeGuardStaticField;
    private final VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField;
    private final VerifiedFieldHandle animationLipsyncSyncTrackGuidWritableField;
    private final VerifiedClassCheck animationModelTrackClass;
    private final VerifiedClassCheck animationSoundTrackClass;
    private final VerifiedClassCheck canvasEditModeMainClass;
    private final VerifiedClassCheck canvasModelingViewClass;
    private final VerifiedClassCheck canvasSceneViewClass;
    private final VerifiedClassCheck extendedAutoYureExtensionClass;
    private final VerifiedClassCheck extendedClipboardBlendShapeClass;
    private final VerifiedClassCheck extendedClipboardTransferableClass;
    private final VerifiedClassCheck extendedDeformerFormClass;
    private final VerifiedClassCheck extendedDrawableFormClass;
    private final VerifiedClassCheck extendedGlueFormClass;
    private final VerifiedClassCheck extendedParameterControllableSourceClass;
    private final VerifiedClassCheck extendedRotationDeformerFormClass;
    private final VerifiedClassCheck extendedShapeCopyDataClass;
    private final VerifiedClassCheck extendedTextureAtlasClass;
    private final VerifiedClassCheck extendedWarpDeformerClass;
    private final VerifiedClassCheck fileAnimationClass;
    private final VerifiedClassCheck fileMediaSoundTrackClass;
    private final VerifiedClassCheck fileMotionResultSuccessClass;
    private final VerifiedClassCheck filePartPackageDataClass;
    private final VerifiedClassCheck filePartPackageEditModeMainClass;
    private final VerifiedClassCheck filePartPackagePartSourceClass;
    private final VerifiedClassCheck fileResourceFileBaseClass;
    private final VerifiedClassCheck fileResourceLinkedGuideImagesClass;
    private final VerifiedClassCheck fileResourceLinkedMoc3Class;
    private final VerifiedClassCheck fileResourceLinkedSoundClass;
    private final VerifiedClassCheck fileSceneDocumentClass;
    private final VerifiedClassCheck fileTrackLive2dModelClass;
    private final VerifiedClassCheck fileTrackMotionExportableClass;
    private final VerifiedClassCheck modelingArtMeshSourceClass;
    private final VerifiedClassCheck modelingArtMeshClass;
    private final VerifiedClassCheck modelingArtPathSourceClass;
    private final VerifiedClassCheck modelingAutoBlendTargetTypeSelectedObjectClass;
    private final VerifiedClassCheck modelingDeformerSourceClass;
    private final VerifiedClassCheck modelingDrawableSourceClass;
    private final VerifiedClassCheck modelingEditModeMeshEditorClass;
    private final VerifiedClassCheck modelingExtendedInterpTypeLinearClass;
    private final VerifiedClassCheck modelingMeshGeneratorClass;
    private final VerifiedClassCheck modelingParameterControllableSourceClass;
    private final VerifiedClassCheck modelingRotationDeformerSourceClass;
    private final VerifiedClassCheck modelingViewContextFormAnimationViewClass;
    private final VerifiedClassCheck modelingWarpDeformerFormClass;
    private final VerifiedClassCheck modelingDrawableFormClass;
    private final VerifiedClassCheck modelingRotationDeformerFormClass;
    private final VerifiedClassCheck extendedInterpolationClass;

    private VerifiedCommandCallSites(final VerifiedCallSiteBundle bundle, final String appInstanceAlias) {
        super(bundle);
        this.appInstanceAlias = appInstanceAlias;
        this.appInstance = appInstanceAlias == null ? null : bundle.bindStaticOptional(appInstanceAlias);
        this.fileResourceManagerRefList = bundle.bindOptional("cubism.editor-command.file.resource-manager.ref-list");
        this.fileResourceManagerRootGroup =
                bundle.bindOptional("cubism.editor-command.file.resource-manager.root-group");
        this.fileResourceGetSrcFile = bundle.bindOptional("cubism.editor-command.file.resource.get-src-file");
        this.fileResourceSetSrcFile = bundle.bindOptional("cubism.editor-command.file.resource.set-src-file");
        this.fileSaveModel = bundle.bindOptional("cubism.editor-command.file.save-model");
        this.fileSaveScene = bundle.bindOptional("cubism.editor-command.file.save-scene");
        this.fileSceneContent = bundle.bindOptional("cubism.editor-command.file.scene-content");
        this.fileSceneAllSoundTracks = bundle.bindOptional("cubism.editor-command.file.scene.all-sound-tracks");
        this.fileSceneAllTracks = bundle.bindOptional("cubism.editor-command.file.scene.all-tracks");
        this.fileSceneAnimation = bundle.bindOptional("cubism.editor-command.file.scene.animation");
        this.fileSceneMovieInfo = bundle.bindOptional("cubism.editor-command.file.scene.movie-info");
        this.fileSerializeReadXml = bundle.bindOptional("cubism.editor-command.file.serialize.read-xml");
        this.fileSerializeWriteXml = bundle.bindOptional("cubism.editor-command.file.serialize.write-xml");
        this.fileTrackResourceRef = bundle.bindOptional("cubism.editor-command.file.track.resource-ref");
        this.gridAllViewContexts = bundle.bindOptional("cubism.editor-command.grid.all-view-contexts");
        this.gridEntityFromDraw = bundle.bindOptional("cubism.editor-command.grid.entity-from-draw");
        this.gridGetBold = bundle.bindOptional("cubism.editor-command.grid.get-bold");
        this.gridGetColor = bundle.bindOptional("cubism.editor-command.grid.get-color");
        this.gridGetJcolor = bundle.bindOptional("cubism.editor-command.grid.get-jcolor");
        this.gridGetSpacing = bundle.bindOptional("cubism.editor-command.grid.get-spacing");
        this.gridModelingDraw = bundle.bindOptional("cubism.editor-command.grid.modeling-draw");
        this.gridSetColor = bundle.bindOptional("cubism.editor-command.grid.set-color");
        this.gridSetReset = bundle.bindOptional("cubism.editor-command.grid.set-reset");
        this.gridSetSpacing = bundle.bindOptional("cubism.editor-command.grid.set-spacing");
        this.gridUpdateManager = bundle.bindOptional("cubism.editor-command.grid.update-manager");
        this.modelingArtMeshFormGetPositions =
                bundle.bindOptional("cubism.editor-command.modeling.art-mesh-form.get-positions");
        this.modelingArtMeshFormSetPositions =
                bundle.bindOptional("cubism.editor-command.modeling.art-mesh-form.set-positions");
        this.modelingArtMeshKeyforms = bundle.bindOptional("cubism.editor-command.modeling.art-mesh.keyforms");
        this.modelingControllableAddExtension =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.add-extension");
        this.modelingControllableGetExtensions =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.get-extensions");
        this.modelingControllableId = bundle.bindOptional("cubism.editor-command.modeling.controllable.id");
        this.modelingControllableIsVisible =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.is-visible");
        this.modelingControllableKeyformGrid =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.keyform-grid");
        this.modelingControllableKeyforms = bundle.bindOptional("cubism.editor-command.modeling.controllable.keyforms");
        this.modelingDeformerSourceGuid = bundle.bindOptional("cubism.editor-command.modeling.deformer-source.guid");
        this.modelingDrawableFormGetDrawOrder =
                bundle.bindOptional("cubism.editor-command.modeling.drawable-form.get-draw-order");
        this.modelingDrawableFormGetOpacity =
                bundle.bindOptional("cubism.editor-command.modeling.drawable-form.get-opacity");
        this.modelingDrawableFormSetDrawOrder =
                bundle.bindOptional("cubism.editor-command.modeling.drawable-form.set-draw-order");
        this.modelingDrawableFormSetOpacity =
                bundle.bindOptional("cubism.editor-command.modeling.drawable-form.set-opacity");
        this.modelingEditMode = bundle.bindOptional("cubism.editor-command.modeling.edit-mode");
        this.modelingEditModeBaseBeginEdit =
                bundle.bindOptional("cubism.editor-command.modeling.edit-mode.base.begin-edit");
        this.modelingEditModeBaseEndEdit =
                bundle.bindOptional("cubism.editor-command.modeling.edit-mode.base.end-edit");
        this.modelingEditModeBeginEdit = bundle.bindOptional("cubism.editor-command.modeling.edit-mode.begin-edit");
        this.modelingEditModeEndEdit = bundle.bindOptional("cubism.editor-command.modeling.edit-mode.end-edit");
        this.modelingEditModeIsEditing = bundle.bindOptional("cubism.editor-command.modeling.edit-mode.is-editing");
        this.modelingEditModeMeshEditorEditDataArtMesh =
                bundle.bindOptional("cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh");
        this.modelingEditModeMeshEditorEditDataList =
                bundle.bindOptional("cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list");
        this.modelingEditModeMeshEditorUndoManager =
                bundle.bindOptional("cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager");
        this.modelingExtendedInterpApply = bundle.bindOptional("cubism.editor-command.modeling.extended-interp.apply");
        this.modelingIdString = bundle.bindOptional("cubism.editor-command.modeling.id.string");
        this.modelingKeyformGridContainsParameter =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-grid.contains-parameter");
        this.modelingKeyformGridReverseOnParameter =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
        this.modelingMeshGeneratorSetInnerDensity =
                bundle.bindOptional("cubism.editor-command.modeling.mesh-generator.set-inner-density");
        this.modelingMeshGeneratorSetMargin =
                bundle.bindOptional("cubism.editor-command.modeling.mesh-generator.set-margin");
        this.modelingMeshGeneratorSetOuterDensity =
                bundle.bindOptional("cubism.editor-command.modeling.mesh-generator.set-outer-density");
        this.modelingMeshGeneratorSetting =
                bundle.bindOptional("cubism.editor-command.modeling.mesh-generator.setting");
        this.modelingMeshGeneratorUpdateMesh =
                bundle.bindOptional("cubism.editor-command.modeling.mesh-generator.update-mesh");
        this.modelingModelSourceAllArtMeshes =
                bundle.bindOptional("cubism.editor-command.modeling.model-source.all-art-meshes");
        this.modelingModelSourceUpdateInstances =
                bundle.bindOptional("cubism.editor-command.modeling.model-source.update-instances");
        this.modelingModelGetRotationDeformer =
                bundle.bindOptional("cubism.editor-command.modeling.model.get-rotation-deformer");
        this.modelingParamUtilsAddForRotationDeformer =
                bundle.bindOptional("cubism.editor-command.modeling.param-utils.add-for-rotation-deformer");
        this.modelingParameterGuid = bundle.bindOptional("cubism.editor-command.modeling.parameter.guid");
        this.modelingSelectedObjects = bundle.bindOptional("cubism.editor-command.modeling.selected-objects");
        this.modelingSelector = bundle.bindOptional("cubism.editor-command.modeling.selector");
        this.modelingUpdateManager = bundle.bindOptional("cubism.editor-command.modeling.update-manager");
        this.modelingModelGetObject = bundle.bindOptional("cubism.editor-command.modeling.model.get-object");
        this.modelingControllableCurrentKeyform =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.current-keyform");
        this.modelingControllableHandlerCreateUndoKeyformEdit =
                bundle.bindOptional("cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit");
        this.modelingDrawableFormBoundsRect =
                bundle.bindOptional("cubism.editor-command.modeling.drawable-form.bounds-rect");
        this.modelingGrectfGetCenter = bundle.bindOptional("cubism.editor-command.modeling.grectf.get-center");
        this.modelingGvector2GetX = bundle.bindOptional("cubism.editor-command.modeling.gvector2.get-x");
        this.modelingGvector2GetY = bundle.bindOptional("cubism.editor-command.modeling.gvector2.get-y");
        this.modelingCaffineTranslate = bundle.bindOptional("cubism.editor-command.modeling.caffine.translate");
        this.modelingCaffineScale = bundle.bindOptional("cubism.editor-command.modeling.caffine.scale");
        this.modelingRotationDeformerFormGetScale =
                bundle.bindOptional("cubism.editor-command.modeling.rotation-deformer-form.get-scale");
        this.modelingRotationDeformerFormSetScale =
                bundle.bindOptional("cubism.editor-command.modeling.rotation-deformer-form.set-scale");
        this.paramCtrlDisplayGetSetting = bundle.bindOptional("cubism.editor-command.param-ctrl-display.get-setting");
        this.paramCtrlDisplayGetTool = bundle.bindOptional("cubism.editor-command.param-ctrl-display.get-tool");
        this.paramCtrlDisplayIsShowMarkerName =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.is-show-marker-name");
        this.paramCtrlDisplayIsShowMarkerTargetLink =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.is-show-marker-target-link");
        this.paramCtrlDisplayIsShowMoveArea =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.is-show-move-area");
        this.paramCtrlDisplayIsShowWhenHideTrack =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.is-show-when-hide-track");
        this.paramCtrlDisplayIsShowWhenPlayScene =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.is-show-when-play-scene");
        this.paramCtrlDisplaySetShowMarkerName =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.set-show-marker-name");
        this.paramCtrlDisplaySetShowMarkerTargetLink =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.set-show-marker-target-link");
        this.paramCtrlDisplaySetShowMoveArea =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.set-show-move-area");
        this.paramCtrlDisplaySetShowWhenHideTrack =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.set-show-when-hide-track");
        this.paramCtrlDisplaySetShowWhenPlayScene =
                bundle.bindOptional("cubism.editor-command.param-ctrl-display.set-show-when-play-scene");
        this.resizeGuardActive = bundle.bindOptional("cubism.editor-command.resize.guard-active");
        this.resizeGuardCurrent = bundle.bindOptional("cubism.editor-command.resize.guard-current");
        this.editorHistoryDocumentUndoManager = bundle.bindOptional("cubism.editor-history.document.undo-manager");
        this.editorHistoryManagerPosition = bundle.bindOptional("cubism.editor-history.manager.position");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.artMeshFormPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.positions");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.completePackUpdateParameter = bundle.bindOptional("cubism.editor-model.complete-pack.update-parameter");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.editModeBegin = bundle.bindOptional("cubism.editor-model.edit-mode.begin");
        this.editModeCurrentUndo = bundle.bindOptional("cubism.editor-model.edit-mode.current-undo");
        this.editModeEnd = bundle.bindOptional("cubism.editor-model.edit-mode.end");
        this.extendedInterpolationForms = bundle.bindOptional("cubism.editor-model.extended-interpolation.forms");
        this.extendedInterpolationOwner = bundle.bindOptional("cubism.editor-model.extended-interpolation.owner");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceCurrentInstance = bundle.bindOptional("cubism.editor-model.model-source.current-instance");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.modelingDocumentEditMode = bundle.bindOptional("cubism.editor-model.modeling-document.edit-mode");
        this.modelingDocumentMarkDirty = bundle.bindOptional("cubism.editor-model.modeling-document.mark-dirty");
        this.parameterControllableSourceExtensions =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extensions");
        this.trackSourceGuid = bundle.bindOptional("cubism.editor-model.track-source.guid");
        this.trackSourceName = bundle.bindOptional("cubism.editor-model.track-source.name");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoGroupUndo = bundle.bindOptional("cubism.editor-model.undo.group-undo");
        this.undoLocalSimpleFactoryCreate = bundle.bindOptional("cubism.editor-model.undo.local-simple-factory-create");
        this.appControllerMainFrame = bundle.bindOptional("cubism.ui-top-menu.app-controller.main-frame");
        this.mainFrameWindow = bundle.bindOptional("cubism.ui-top-menu.main-frame.window");
        this.menuBarSwing = bundle.bindOptional("cubism.ui-top-menu.menu-bar.swing");
        this.windowMenuBar = bundle.bindOptional("cubism.ui-top-menu.window.menu-bar");
        this.appControllerInstanceStatic = bundle.bindStaticOptional("cubism.app-controller.instance");
        this.autoBackupAppControllerInstanceStatic =
                bundle.bindStaticOptional("cubism.auto-backup.app-controller.instance");
        this.clipmaskAppControllerInstanceStatic = bundle.bindStaticOptional("cubism.clipmask.app-controller.instance");
        this.canvasEndEditDefaultStatic = bundle.bindStaticOptional("cubism.editor-command.canvas.end-edit-default");
        this.fileAppControllerInstanceStatic =
                bundle.bindStaticOptional("cubism.editor-command.file.app-controller.instance");
        this.fileCreateSceneFromSoundsExecuteStatic =
                bundle.bindStaticOptional("cubism.editor-command.file.create-scene-from-sounds.execute");
        this.fileMediaExportGifStatic = bundle.bindStaticOptional("cubism.editor-command.file.media.export-gif");
        this.fileMediaProgressMonitorDefaultStatic =
                bundle.bindStaticOptional("cubism.editor-command.file.media.progress-monitor.default");
        this.gridRepaintDefaultStatic = bundle.bindStaticOptional("cubism.editor-command.grid.repaint-default");
        this.modelingUpdateInspectorStatic =
                bundle.bindStaticOptional("cubism.editor-command.modeling.update-inspector");
        this.modelingAcformTransformDefaultStatic =
                bundle.bindStaticOptional("cubism.editor-command.modeling.acform.transform-default");
        this.modelingCopyableCopyDefaultStatic =
                bundle.bindStaticOptional("cubism.editor-command.modeling.copyable.copy-default");
        this.resizeScaleModelStatic = bundle.bindStaticOptional("cubism.editor-command.resize.scale-model");
        this.appControllerInstanceStatic2 = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.protectedExportAppControllerInstanceStatic =
                bundle.bindStaticOptional("cubism.protected-export.app-controller.instance");
        this.uiMainToolbarAppControllerInstanceStatic =
                bundle.bindStaticOptional("cubism.ui-main-toolbar.app-controller.instance");
        this.uiPanelAppControllerInstanceStatic = bundle.bindStaticOptional("cubism.ui-panel.app-controller.instance");
        this.uiStatusBarAppControllerInstanceStatic =
                bundle.bindStaticOptional("cubism.ui-status-bar.app-controller.instance");
        this.appControllerInstanceStatic3 = bundle.bindStaticOptional("cubism.ui-top-menu.app-controller.instance");
        this.newAnimationCarrayListCreate =
                bundle.bindConstructorOptional("cubism.editor-command.animation.carray-list.create");
        this.newCanvasSimpleUndo = bundle.bindConstructorOptional("cubism.editor-command.canvas.simple-undo");
        this.newCanvasVector2 = bundle.bindConstructorOptional("cubism.editor-command.canvas.vector2");
        this.newCanvasVector2Zero = bundle.bindConstructorOptional("cubism.editor-command.canvas.vector2-zero");
        this.newFileMediaArrayListCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.media.array-list-create");
        this.newFileMediaCanvasCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.media.canvas-create");
        this.newFileMediaFrameTimeCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.media.frame-time-create");
        this.newFileMediaRenderCtxCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.media.render-ctx-create");
        this.newFileMotionExporterCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.motion.exporter-create");
        this.newFilePartPackageArchiveReaderCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.part-package.archive-reader-create");
        this.newFilePartPackageClipboardContextCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.part-package.clipboard-context-create");
        this.newFilePhysicsExporterCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.physics.exporter-create");
        this.newFileResourceLinkedSoundCreate =
                bundle.bindConstructorOptional("cubism.editor-command.file.resource.linked-sound-create");
        this.newGridColorCreate = bundle.bindConstructorOptional("cubism.editor-command.grid.color-create");
        this.newModelingMeshGeneratorCtor =
                bundle.bindConstructorOptional("cubism.editor-command.modeling.mesh-generator.ctor");
        this.newModelingGrectfCtor = bundle.bindConstructorOptional("cubism.editor-command.modeling.grectf.ctor");
        this.newModelingCaffineCtor = bundle.bindConstructorOptional("cubism.editor-command.modeling.caffine.ctor");
        this.newModelingAffineTransformCtor =
                bundle.bindConstructorOptional("cubism.editor-command.modeling.affine-transform.ctor");
        this.animationLipsyncSyncTrackGuidField =
                bundle.bindFieldOptional("cubism.editor-command.animation.lipsync.sync-track-guid");
        this.animationAttrOptionKeyFadeInMsecStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.animation.attr.option-key-fade-in-msec");
        this.animationAttrOptionKeyFadeOutMsecStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.animation.attr.option-key-fade-out-msec");
        this.animationLipsyncCompanionStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.animation.lipsync.companion");
        this.animationUndoFactoryInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.animation.undo-factory.instance");
        this.canvasCompanionStaticField = bundle.bindStaticFieldOptional("cubism.editor-command.canvas.companion");
        this.configInstanceStaticField = bundle.bindStaticFieldOptional("cubism.editor-command.config.instance");
        this.fileCreateSceneFromSoundsInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.create-scene-from-sounds.instance");
        this.fileMediaAppCtrlInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.media.app-ctrl-instance");
        this.fileMediaImageUnpremultiplyInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.media.image-unpremultiply.instance");
        this.fileMotionImporterInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.motion.importer-instance");
        this.filePartPackageArchiveFormatInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.archive-format-instance");
        this.filePartPackageConstantsInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.constants-instance");
        this.filePartPackageDataCompanionStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.data-companion");
        this.filePartPackageSerializeDefInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.serialize-def-instance");
        this.filePartPackageSerializerCompressFastStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.serializer-compress-fast");
        this.filePartPackageSerializerInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.part-package.serializer-instance");
        this.fileSerializeInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.file.serialize.instance");
        this.gridDeveloperSettingStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.grid.developer-setting");
        this.gridEntityStaticField = bundle.bindStaticFieldOptional("cubism.editor-command.grid.entity");
        this.modelingAutoBlendOptionGroupSetTargetTypeStaticField = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
        this.modelingAutoBlendTargetTypeAllDeformerStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
        this.modelingAutoBlendTargetTypeAllDrawableStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
        this.modelingAutoBlendTargetTypeAllObjectStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.target-type.all-object");
        this.modelingAutoBlendTargetTypeSelectedObjectStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
        this.modelingExtendedInterpInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.extended-interp.instance");
        this.modelingExtendedInterpTypeLinearStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.extended-interp.type.linear");
        this.modelingParamUtilsInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.param-utils.instance");
        this.modelingUiEventUpdatedDirectlyStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.ui-event.updated-directly");
        this.paramCtrlDisplayAppSettingInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-command.param-ctrl-display.app-setting-instance");
        this.resizeGuardStaticField = bundle.bindStaticFieldOptional("cubism.editor-command.resize.guard");
        this.undoLocalSimpleFactoryInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-model.undo.local-simple-factory-instance");
        this.animationLipsyncSyncTrackGuidWritableField =
                bundle.bindWritableFieldOptional("cubism.editor-command.animation.lipsync.sync-track-guid");
        this.animationModelTrackClass = bundle.bindClassOptional("cubism.editor-command.animation.model-track.class");
        this.animationSoundTrackClass = bundle.bindClassOptional("cubism.editor-command.animation.sound-track.class");
        this.canvasEditModeMainClass = bundle.bindClassOptional("cubism.editor-command.canvas.edit-mode-main");
        this.canvasModelingViewClass = bundle.bindClassOptional("cubism.editor-command.canvas.modeling-view");
        this.canvasSceneViewClass = bundle.bindClassOptional("cubism.editor-command.canvas.scene-view");
        this.extendedAutoYureExtensionClass =
                bundle.bindClassOptional("cubism.editor-command.extended.auto-yure-extension.class");
        this.extendedClipboardBlendShapeClass =
                bundle.bindClassOptional("cubism.editor-command.extended.clipboard-blend-shape.class");
        this.extendedClipboardTransferableClass =
                bundle.bindClassOptional("cubism.editor-command.extended.clipboard-transferable.class");
        this.extendedDeformerFormClass = bundle.bindClassOptional("cubism.editor-command.extended.deformer-form.class");
        this.extendedDrawableFormClass = bundle.bindClassOptional("cubism.editor-command.extended.drawable-form.class");
        this.extendedGlueFormClass = bundle.bindClassOptional("cubism.editor-command.extended.glue-form.class");
        this.extendedParameterControllableSourceClass =
                bundle.bindClassOptional("cubism.editor-command.extended.parameter-controllable-source.class");
        this.extendedRotationDeformerFormClass =
                bundle.bindClassOptional("cubism.editor-command.extended.rotation-deformer-form.class");
        this.extendedShapeCopyDataClass =
                bundle.bindClassOptional("cubism.editor-command.extended.shape-copy-data.class");
        this.extendedTextureAtlasClass = bundle.bindClassOptional("cubism.editor-command.extended.texture-atlas.class");
        this.extendedWarpDeformerClass = bundle.bindClassOptional("cubism.editor-command.extended.warp-deformer.class");
        this.fileAnimationClass = bundle.bindClassOptional("cubism.editor-command.file.animation.class");
        this.fileMediaSoundTrackClass = bundle.bindClassOptional("cubism.editor-command.file.media.sound-track");
        this.fileMotionResultSuccessClass =
                bundle.bindClassOptional("cubism.editor-command.file.motion.result-success");
        this.filePartPackageDataClass = bundle.bindClassOptional("cubism.editor-command.file.part-package.data-class");
        this.filePartPackageEditModeMainClass =
                bundle.bindClassOptional("cubism.editor-command.file.part-package.edit-mode-main");
        this.filePartPackagePartSourceClass =
                bundle.bindClassOptional("cubism.editor-command.file.part-package.part-source");
        this.fileResourceFileBaseClass = bundle.bindClassOptional("cubism.editor-command.file.resource.file-base");
        this.fileResourceLinkedGuideImagesClass =
                bundle.bindClassOptional("cubism.editor-command.file.resource.linked-guide-images");
        this.fileResourceLinkedMoc3Class = bundle.bindClassOptional("cubism.editor-command.file.resource.linked-moc3");
        this.fileResourceLinkedSoundClass =
                bundle.bindClassOptional("cubism.editor-command.file.resource.linked-sound");
        this.fileSceneDocumentClass = bundle.bindClassOptional("cubism.editor-command.file.scene-document");
        this.fileTrackLive2dModelClass = bundle.bindClassOptional("cubism.editor-command.file.track.live2d-model");
        this.fileTrackMotionExportableClass =
                bundle.bindClassOptional("cubism.editor-command.file.track.motion-exportable");
        this.modelingArtMeshSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.art-mesh-source.class");
        this.modelingArtMeshClass = bundle.bindClassOptional("cubism.editor-command.modeling.art-mesh.class");
        this.modelingArtPathSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.art-path-source.class");
        this.modelingAutoBlendTargetTypeSelectedObjectClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
        this.modelingDeformerSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.deformer-source.class");
        this.modelingDrawableSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.drawable-source.class");
        this.modelingEditModeMeshEditorClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.edit-mode.mesh-editor.class");
        this.modelingExtendedInterpTypeLinearClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.extended-interp.type.linear");
        this.modelingMeshGeneratorClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.mesh-generator.class");
        this.modelingParameterControllableSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.parameter-controllable-source.class");
        this.modelingRotationDeformerSourceClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.rotation-deformer-source.class");
        this.modelingViewContextFormAnimationViewClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.view-context.form-animation-view");
        this.modelingWarpDeformerFormClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.warp-deformer-form.class");
        this.modelingDrawableFormClass = bundle.bindClassOptional("cubism.editor-command.modeling.drawable-form.class");
        this.modelingRotationDeformerFormClass =
                bundle.bindClassOptional("cubism.editor-command.modeling.rotation-deformer-form.class");
        this.extendedInterpolationClass = bundle.bindClassOptional("cubism.editor-model.extended-interpolation.class");
        registerMethod("cubism.editor-command.file.resource-manager.ref-list", fileResourceManagerRefList);
        registerMethod("cubism.editor-command.file.resource-manager.root-group", fileResourceManagerRootGroup);
        registerMethod("cubism.editor-command.file.resource.get-src-file", fileResourceGetSrcFile);
        registerMethod("cubism.editor-command.file.resource.set-src-file", fileResourceSetSrcFile);
        registerMethod("cubism.editor-command.file.save-model", fileSaveModel);
        registerMethod("cubism.editor-command.file.save-scene", fileSaveScene);
        registerMethod("cubism.editor-command.file.scene-content", fileSceneContent);
        registerMethod("cubism.editor-command.file.scene.all-sound-tracks", fileSceneAllSoundTracks);
        registerMethod("cubism.editor-command.file.scene.all-tracks", fileSceneAllTracks);
        registerMethod("cubism.editor-command.file.scene.animation", fileSceneAnimation);
        registerMethod("cubism.editor-command.file.scene.movie-info", fileSceneMovieInfo);
        registerMethod("cubism.editor-command.file.serialize.read-xml", fileSerializeReadXml);
        registerMethod("cubism.editor-command.file.serialize.write-xml", fileSerializeWriteXml);
        registerMethod("cubism.editor-command.file.track.resource-ref", fileTrackResourceRef);
        registerMethod("cubism.editor-command.grid.all-view-contexts", gridAllViewContexts);
        registerMethod("cubism.editor-command.grid.entity-from-draw", gridEntityFromDraw);
        registerMethod("cubism.editor-command.grid.get-bold", gridGetBold);
        registerMethod("cubism.editor-command.grid.get-color", gridGetColor);
        registerMethod("cubism.editor-command.grid.get-jcolor", gridGetJcolor);
        registerMethod("cubism.editor-command.grid.get-spacing", gridGetSpacing);
        registerMethod("cubism.editor-command.grid.modeling-draw", gridModelingDraw);
        registerMethod("cubism.editor-command.grid.set-color", gridSetColor);
        registerMethod("cubism.editor-command.grid.set-reset", gridSetReset);
        registerMethod("cubism.editor-command.grid.set-spacing", gridSetSpacing);
        registerMethod("cubism.editor-command.grid.update-manager", gridUpdateManager);
        registerMethod("cubism.editor-command.modeling.art-mesh-form.get-positions", modelingArtMeshFormGetPositions);
        registerMethod("cubism.editor-command.modeling.art-mesh-form.set-positions", modelingArtMeshFormSetPositions);
        registerMethod("cubism.editor-command.modeling.art-mesh.keyforms", modelingArtMeshKeyforms);
        registerMethod("cubism.editor-command.modeling.controllable.add-extension", modelingControllableAddExtension);
        registerMethod("cubism.editor-command.modeling.controllable.get-extensions", modelingControllableGetExtensions);
        registerMethod("cubism.editor-command.modeling.controllable.id", modelingControllableId);
        registerMethod("cubism.editor-command.modeling.controllable.is-visible", modelingControllableIsVisible);
        registerMethod("cubism.editor-command.modeling.controllable.keyform-grid", modelingControllableKeyformGrid);
        registerMethod("cubism.editor-command.modeling.controllable.keyforms", modelingControllableKeyforms);
        registerMethod("cubism.editor-command.modeling.deformer-source.guid", modelingDeformerSourceGuid);
        registerMethod("cubism.editor-command.modeling.drawable-form.get-draw-order", modelingDrawableFormGetDrawOrder);
        registerMethod("cubism.editor-command.modeling.drawable-form.get-opacity", modelingDrawableFormGetOpacity);
        registerMethod("cubism.editor-command.modeling.drawable-form.set-draw-order", modelingDrawableFormSetDrawOrder);
        registerMethod("cubism.editor-command.modeling.drawable-form.set-opacity", modelingDrawableFormSetOpacity);
        registerMethod("cubism.editor-command.modeling.edit-mode", modelingEditMode);
        registerMethod("cubism.editor-command.modeling.edit-mode.base.begin-edit", modelingEditModeBaseBeginEdit);
        registerMethod("cubism.editor-command.modeling.edit-mode.base.end-edit", modelingEditModeBaseEndEdit);
        registerMethod("cubism.editor-command.modeling.edit-mode.begin-edit", modelingEditModeBeginEdit);
        registerMethod("cubism.editor-command.modeling.edit-mode.end-edit", modelingEditModeEndEdit);
        registerMethod("cubism.editor-command.modeling.edit-mode.is-editing", modelingEditModeIsEditing);
        registerMethod(
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh",
                modelingEditModeMeshEditorEditDataArtMesh);
        registerMethod(
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list",
                modelingEditModeMeshEditorEditDataList);
        registerMethod(
                "cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager",
                modelingEditModeMeshEditorUndoManager);
        registerMethod("cubism.editor-command.modeling.extended-interp.apply", modelingExtendedInterpApply);
        registerMethod("cubism.editor-command.modeling.id.string", modelingIdString);
        registerMethod(
                "cubism.editor-command.modeling.keyform-grid.contains-parameter", modelingKeyformGridContainsParameter);
        registerMethod(
                "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter",
                modelingKeyformGridReverseOnParameter);
        registerMethod(
                "cubism.editor-command.modeling.mesh-generator.set-inner-density",
                modelingMeshGeneratorSetInnerDensity);
        registerMethod("cubism.editor-command.modeling.mesh-generator.set-margin", modelingMeshGeneratorSetMargin);
        registerMethod(
                "cubism.editor-command.modeling.mesh-generator.set-outer-density",
                modelingMeshGeneratorSetOuterDensity);
        registerMethod("cubism.editor-command.modeling.mesh-generator.setting", modelingMeshGeneratorSetting);
        registerMethod("cubism.editor-command.modeling.mesh-generator.update-mesh", modelingMeshGeneratorUpdateMesh);
        registerMethod("cubism.editor-command.modeling.model-source.all-art-meshes", modelingModelSourceAllArtMeshes);
        registerMethod(
                "cubism.editor-command.modeling.model-source.update-instances", modelingModelSourceUpdateInstances);
        registerMethod("cubism.editor-command.modeling.model.get-rotation-deformer", modelingModelGetRotationDeformer);
        registerMethod(
                "cubism.editor-command.modeling.param-utils.add-for-rotation-deformer",
                modelingParamUtilsAddForRotationDeformer);
        registerMethod("cubism.editor-command.modeling.parameter.guid", modelingParameterGuid);
        registerMethod("cubism.editor-command.modeling.selected-objects", modelingSelectedObjects);
        registerMethod("cubism.editor-command.modeling.selector", modelingSelector);
        registerMethod("cubism.editor-command.modeling.update-manager", modelingUpdateManager);
        registerMethod("cubism.editor-command.param-ctrl-display.get-setting", paramCtrlDisplayGetSetting);
        registerMethod("cubism.editor-command.param-ctrl-display.get-tool", paramCtrlDisplayGetTool);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.is-show-marker-name", paramCtrlDisplayIsShowMarkerName);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.is-show-marker-target-link",
                paramCtrlDisplayIsShowMarkerTargetLink);
        registerMethod("cubism.editor-command.param-ctrl-display.is-show-move-area", paramCtrlDisplayIsShowMoveArea);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.is-show-when-hide-track",
                paramCtrlDisplayIsShowWhenHideTrack);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.is-show-when-play-scene",
                paramCtrlDisplayIsShowWhenPlayScene);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.set-show-marker-name", paramCtrlDisplaySetShowMarkerName);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.set-show-marker-target-link",
                paramCtrlDisplaySetShowMarkerTargetLink);
        registerMethod("cubism.editor-command.param-ctrl-display.set-show-move-area", paramCtrlDisplaySetShowMoveArea);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.set-show-when-hide-track",
                paramCtrlDisplaySetShowWhenHideTrack);
        registerMethod(
                "cubism.editor-command.param-ctrl-display.set-show-when-play-scene",
                paramCtrlDisplaySetShowWhenPlayScene);
        registerMethod("cubism.editor-command.resize.guard-active", resizeGuardActive);
        registerMethod("cubism.editor-command.resize.guard-current", resizeGuardCurrent);
        registerMethod("cubism.editor-history.document.undo-manager", editorHistoryDocumentUndoManager);
        registerMethod("cubism.editor-history.manager.position", editorHistoryManagerPosition);
        registerMethod("cubism.editor-model.app-controller.complete-pack", appControllerCompletePack);
        registerMethod("cubism.editor-model.art-mesh-form.positions", artMeshFormPositions);
        registerMethod("cubism.editor-model.complete-pack.repaint-canvas", completePackRepaintCanvas);
        registerMethod("cubism.editor-model.complete-pack.update-deformer-palette", completePackUpdateDeformerPalette);
        registerMethod("cubism.editor-model.complete-pack.update-parameter", completePackUpdateParameter);
        registerMethod("cubism.editor-model.complete-pack.update-part-palette", completePackUpdatePartPalette);
        registerMethod("cubism.editor-model.edit-mode.begin", editModeBegin);
        registerMethod("cubism.editor-model.edit-mode.current-undo", editModeCurrentUndo);
        registerMethod("cubism.editor-model.edit-mode.end", editModeEnd);
        registerMethod("cubism.editor-model.extended-interpolation.forms", extendedInterpolationForms);
        registerMethod("cubism.editor-model.extended-interpolation.owner", extendedInterpolationOwner);
        registerMethod("cubism.editor-model.guid.value", guidValue);
        registerMethod("cubism.editor-model.model-source.all-art-meshes", modelSourceAllArtMeshes);
        registerMethod("cubism.editor-model.model-source.current-instance", modelSourceCurrentInstance);
        registerMethod("cubism.editor-model.model-source.update-instances", modelSourceUpdateInstances);
        registerMethod("cubism.editor-model.modeling-document.edit-mode", modelingDocumentEditMode);
        registerMethod("cubism.editor-model.modeling-document.mark-dirty", modelingDocumentMarkDirty);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.extensions", parameterControllableSourceExtensions);
        registerMethod("cubism.editor-model.track-source.guid", trackSourceGuid);
        registerMethod("cubism.editor-model.track-source.name", trackSourceName);
        registerMethod("cubism.editor-model.undo.add", undoAdd);
        registerMethod("cubism.editor-model.undo.group-undo", undoGroupUndo);
        registerMethod("cubism.editor-model.undo.local-simple-factory-create", undoLocalSimpleFactoryCreate);
        registerMethod("cubism.ui-top-menu.app-controller.main-frame", appControllerMainFrame);
        registerMethod("cubism.ui-top-menu.main-frame.window", mainFrameWindow);
        registerMethod("cubism.ui-top-menu.menu-bar.swing", menuBarSwing);
        registerMethod("cubism.ui-top-menu.window.menu-bar", windowMenuBar);
        registerMethod("cubism.app-controller.instance", appControllerInstanceStatic);
        registerMethod("cubism.auto-backup.app-controller.instance", autoBackupAppControllerInstanceStatic);
        registerMethod("cubism.clipmask.app-controller.instance", clipmaskAppControllerInstanceStatic);
        registerMethod("cubism.editor-command.canvas.end-edit-default", canvasEndEditDefaultStatic);
        registerMethod("cubism.editor-command.file.app-controller.instance", fileAppControllerInstanceStatic);
        registerMethod(
                "cubism.editor-command.file.create-scene-from-sounds.execute", fileCreateSceneFromSoundsExecuteStatic);
        registerMethod("cubism.editor-command.file.media.export-gif", fileMediaExportGifStatic);
        registerMethod(
                "cubism.editor-command.file.media.progress-monitor.default", fileMediaProgressMonitorDefaultStatic);
        registerMethod("cubism.editor-command.grid.repaint-default", gridRepaintDefaultStatic);
        registerMethod("cubism.editor-command.modeling.update-inspector", modelingUpdateInspectorStatic);
        registerMethod("cubism.editor-command.modeling.model.get-object", modelingModelGetObject);
        registerMethod(
                "cubism.editor-command.modeling.controllable.current-keyform", modelingControllableCurrentKeyform);
        registerMethod(
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit",
                modelingControllableHandlerCreateUndoKeyformEdit);
        registerMethod("cubism.editor-command.modeling.drawable-form.bounds-rect", modelingDrawableFormBoundsRect);
        registerMethod("cubism.editor-command.modeling.grectf.get-center", modelingGrectfGetCenter);
        registerMethod("cubism.editor-command.modeling.gvector2.get-x", modelingGvector2GetX);
        registerMethod("cubism.editor-command.modeling.gvector2.get-y", modelingGvector2GetY);
        registerMethod("cubism.editor-command.modeling.caffine.translate", modelingCaffineTranslate);
        registerMethod("cubism.editor-command.modeling.caffine.scale", modelingCaffineScale);
        registerMethod(
                "cubism.editor-command.modeling.rotation-deformer-form.get-scale",
                modelingRotationDeformerFormGetScale);
        registerMethod(
                "cubism.editor-command.modeling.rotation-deformer-form.set-scale",
                modelingRotationDeformerFormSetScale);
        registerMethod("cubism.editor-command.modeling.acform.transform-default", modelingAcformTransformDefaultStatic);
        registerMethod("cubism.editor-command.modeling.copyable.copy-default", modelingCopyableCopyDefaultStatic);
        registerMethod("cubism.editor-command.resize.scale-model", resizeScaleModelStatic);
        registerMethod("cubism.editor-model.app-controller.instance", appControllerInstanceStatic2);
        registerMethod("cubism.protected-export.app-controller.instance", protectedExportAppControllerInstanceStatic);
        registerMethod("cubism.ui-main-toolbar.app-controller.instance", uiMainToolbarAppControllerInstanceStatic);
        registerMethod("cubism.ui-panel.app-controller.instance", uiPanelAppControllerInstanceStatic);
        registerMethod("cubism.ui-status-bar.app-controller.instance", uiStatusBarAppControllerInstanceStatic);
        registerMethod("cubism.ui-top-menu.app-controller.instance", appControllerInstanceStatic3);
        registerField("cubism.editor-command.animation.lipsync.sync-track-guid", animationLipsyncSyncTrackGuidField);
        registerField(
                "cubism.editor-command.animation.attr.option-key-fade-in-msec",
                animationAttrOptionKeyFadeInMsecStaticField);
        registerField(
                "cubism.editor-command.animation.attr.option-key-fade-out-msec",
                animationAttrOptionKeyFadeOutMsecStaticField);
        registerField("cubism.editor-command.animation.lipsync.companion", animationLipsyncCompanionStaticField);
        registerField("cubism.editor-command.animation.undo-factory.instance", animationUndoFactoryInstanceStaticField);
        registerField("cubism.editor-command.canvas.companion", canvasCompanionStaticField);
        registerField("cubism.editor-command.config.instance", configInstanceStaticField);
        registerField(
                "cubism.editor-command.file.create-scene-from-sounds.instance",
                fileCreateSceneFromSoundsInstanceStaticField);
        registerField("cubism.editor-command.file.media.app-ctrl-instance", fileMediaAppCtrlInstanceStaticField);
        registerField(
                "cubism.editor-command.file.media.image-unpremultiply.instance",
                fileMediaImageUnpremultiplyInstanceStaticField);
        registerField("cubism.editor-command.file.motion.importer-instance", fileMotionImporterInstanceStaticField);
        registerField(
                "cubism.editor-command.file.part-package.archive-format-instance",
                filePartPackageArchiveFormatInstanceStaticField);
        registerField(
                "cubism.editor-command.file.part-package.constants-instance",
                filePartPackageConstantsInstanceStaticField);
        registerField(
                "cubism.editor-command.file.part-package.data-companion", filePartPackageDataCompanionStaticField);
        registerField(
                "cubism.editor-command.file.part-package.serialize-def-instance",
                filePartPackageSerializeDefInstanceStaticField);
        registerField(
                "cubism.editor-command.file.part-package.serializer-compress-fast",
                filePartPackageSerializerCompressFastStaticField);
        registerField(
                "cubism.editor-command.file.part-package.serializer-instance",
                filePartPackageSerializerInstanceStaticField);
        registerField("cubism.editor-command.file.serialize.instance", fileSerializeInstanceStaticField);
        registerField("cubism.editor-command.grid.developer-setting", gridDeveloperSettingStaticField);
        registerField("cubism.editor-command.grid.entity", gridEntityStaticField);
        registerField(
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type",
                modelingAutoBlendOptionGroupSetTargetTypeStaticField);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer",
                modelingAutoBlendTargetTypeAllDeformerStaticField);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable",
                modelingAutoBlendTargetTypeAllDrawableStaticField);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-type.all-object",
                modelingAutoBlendTargetTypeAllObjectStaticField);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object",
                modelingAutoBlendTargetTypeSelectedObjectStaticField);
        registerField(
                "cubism.editor-command.modeling.extended-interp.instance", modelingExtendedInterpInstanceStaticField);
        registerField(
                "cubism.editor-command.modeling.extended-interp.type.linear",
                modelingExtendedInterpTypeLinearStaticField);
        registerField("cubism.editor-command.modeling.param-utils.instance", modelingParamUtilsInstanceStaticField);
        registerField(
                "cubism.editor-command.modeling.ui-event.updated-directly", modelingUiEventUpdatedDirectlyStaticField);
        registerField(
                "cubism.editor-command.param-ctrl-display.app-setting-instance",
                paramCtrlDisplayAppSettingInstanceStaticField);
        registerField("cubism.editor-command.resize.guard", resizeGuardStaticField);
        registerField(
                "cubism.editor-model.undo.local-simple-factory-instance", undoLocalSimpleFactoryInstanceStaticField);
        registerClass("cubism.editor-command.animation.model-track.class", animationModelTrackClass);
        registerClass("cubism.editor-command.animation.sound-track.class", animationSoundTrackClass);
        registerClass("cubism.editor-command.canvas.edit-mode-main", canvasEditModeMainClass);
        registerClass("cubism.editor-command.canvas.modeling-view", canvasModelingViewClass);
        registerClass("cubism.editor-command.canvas.scene-view", canvasSceneViewClass);
        registerClass("cubism.editor-command.extended.auto-yure-extension.class", extendedAutoYureExtensionClass);
        registerClass("cubism.editor-command.extended.clipboard-blend-shape.class", extendedClipboardBlendShapeClass);
        registerClass(
                "cubism.editor-command.extended.clipboard-transferable.class", extendedClipboardTransferableClass);
        registerClass("cubism.editor-command.extended.deformer-form.class", extendedDeformerFormClass);
        registerClass("cubism.editor-command.extended.drawable-form.class", extendedDrawableFormClass);
        registerClass("cubism.editor-command.extended.glue-form.class", extendedGlueFormClass);
        registerClass(
                "cubism.editor-command.extended.parameter-controllable-source.class",
                extendedParameterControllableSourceClass);
        registerClass("cubism.editor-command.extended.rotation-deformer-form.class", extendedRotationDeformerFormClass);
        registerClass("cubism.editor-command.extended.shape-copy-data.class", extendedShapeCopyDataClass);
        registerClass("cubism.editor-command.extended.texture-atlas.class", extendedTextureAtlasClass);
        registerClass("cubism.editor-command.extended.warp-deformer.class", extendedWarpDeformerClass);
        registerClass("cubism.editor-command.file.animation.class", fileAnimationClass);
        registerClass("cubism.editor-command.file.media.sound-track", fileMediaSoundTrackClass);
        registerClass("cubism.editor-command.file.motion.result-success", fileMotionResultSuccessClass);
        registerClass("cubism.editor-command.file.part-package.data-class", filePartPackageDataClass);
        registerClass("cubism.editor-command.file.part-package.edit-mode-main", filePartPackageEditModeMainClass);
        registerClass("cubism.editor-command.file.part-package.part-source", filePartPackagePartSourceClass);
        registerClass("cubism.editor-command.file.resource.file-base", fileResourceFileBaseClass);
        registerClass("cubism.editor-command.file.resource.linked-guide-images", fileResourceLinkedGuideImagesClass);
        registerClass("cubism.editor-command.file.resource.linked-moc3", fileResourceLinkedMoc3Class);
        registerClass("cubism.editor-command.file.resource.linked-sound", fileResourceLinkedSoundClass);
        registerClass("cubism.editor-command.file.scene-document", fileSceneDocumentClass);
        registerClass("cubism.editor-command.file.track.live2d-model", fileTrackLive2dModelClass);
        registerClass("cubism.editor-command.file.track.motion-exportable", fileTrackMotionExportableClass);
        registerClass("cubism.editor-command.modeling.art-mesh-source.class", modelingArtMeshSourceClass);
        registerClass("cubism.editor-command.modeling.art-mesh.class", modelingArtMeshClass);
        registerClass("cubism.editor-command.modeling.art-path-source.class", modelingArtPathSourceClass);
        registerClass(
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object",
                modelingAutoBlendTargetTypeSelectedObjectClass);
        registerClass("cubism.editor-command.modeling.deformer-source.class", modelingDeformerSourceClass);
        registerClass("cubism.editor-command.modeling.drawable-source.class", modelingDrawableSourceClass);
        registerClass("cubism.editor-command.modeling.edit-mode.mesh-editor.class", modelingEditModeMeshEditorClass);
        registerClass(
                "cubism.editor-command.modeling.extended-interp.type.linear", modelingExtendedInterpTypeLinearClass);
        registerClass("cubism.editor-command.modeling.mesh-generator.class", modelingMeshGeneratorClass);
        registerClass(
                "cubism.editor-command.modeling.parameter-controllable-source.class",
                modelingParameterControllableSourceClass);
        registerClass(
                "cubism.editor-command.modeling.rotation-deformer-source.class", modelingRotationDeformerSourceClass);
        registerClass(
                "cubism.editor-command.modeling.view-context.form-animation-view",
                modelingViewContextFormAnimationViewClass);
        registerClass("cubism.editor-command.modeling.warp-deformer-form.class", modelingWarpDeformerFormClass);
        registerClass("cubism.editor-command.modeling.drawable-form.class", modelingDrawableFormClass);
        registerClass("cubism.editor-command.modeling.rotation-deformer-form.class", modelingRotationDeformerFormClass);
        registerClass("cubism.editor-model.extended-interpolation.class", extendedInterpolationClass);
    }

    static VerifiedCommandCallSites open(final VerifiedMemberResolver resolver) {
        return open(resolver, null);
    }

    static VerifiedCommandCallSites open(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        return VerifiedCallSiteBundle.build(resolver, b -> new VerifiedCommandCallSites(b, appInstanceAlias));
    }

    static <T> T withHandles(
            final VerifiedMemberResolver resolver, final Function<VerifiedCommandCallSites, T> action) {
        try (VerifiedCommandCallSites handles = open(resolver)) {
            return action.apply(handles);
        }
    }

    VerifiedMethodCallSite appInstance() {
        return require(appInstance, appInstanceAlias == null ? "app-controller.instance" : appInstanceAlias);
    }

    VerifiedMethodCallSite fileResourceManagerRefList() {
        return require(fileResourceManagerRefList, "cubism.editor-command.file.resource-manager.ref-list");
    }

    VerifiedMethodCallSite fileResourceManagerRootGroup() {
        return require(fileResourceManagerRootGroup, "cubism.editor-command.file.resource-manager.root-group");
    }

    VerifiedMethodCallSite fileResourceGetSrcFile() {
        return require(fileResourceGetSrcFile, "cubism.editor-command.file.resource.get-src-file");
    }

    VerifiedMethodCallSite fileResourceSetSrcFile() {
        return require(fileResourceSetSrcFile, "cubism.editor-command.file.resource.set-src-file");
    }

    VerifiedMethodCallSite fileSaveModel() {
        return require(fileSaveModel, "cubism.editor-command.file.save-model");
    }

    VerifiedMethodCallSite fileSaveScene() {
        return require(fileSaveScene, "cubism.editor-command.file.save-scene");
    }

    VerifiedMethodCallSite fileSceneContent() {
        return require(fileSceneContent, "cubism.editor-command.file.scene-content");
    }

    VerifiedMethodCallSite fileSceneAllSoundTracks() {
        return require(fileSceneAllSoundTracks, "cubism.editor-command.file.scene.all-sound-tracks");
    }

    VerifiedMethodCallSite fileSceneAllTracks() {
        return require(fileSceneAllTracks, "cubism.editor-command.file.scene.all-tracks");
    }

    VerifiedMethodCallSite fileSceneAnimation() {
        return require(fileSceneAnimation, "cubism.editor-command.file.scene.animation");
    }

    VerifiedMethodCallSite fileSceneMovieInfo() {
        return require(fileSceneMovieInfo, "cubism.editor-command.file.scene.movie-info");
    }

    VerifiedMethodCallSite fileSerializeReadXml() {
        return require(fileSerializeReadXml, "cubism.editor-command.file.serialize.read-xml");
    }

    VerifiedMethodCallSite fileSerializeWriteXml() {
        return require(fileSerializeWriteXml, "cubism.editor-command.file.serialize.write-xml");
    }

    VerifiedMethodCallSite fileTrackResourceRef() {
        return require(fileTrackResourceRef, "cubism.editor-command.file.track.resource-ref");
    }

    VerifiedMethodCallSite gridAllViewContexts() {
        return require(gridAllViewContexts, "cubism.editor-command.grid.all-view-contexts");
    }

    VerifiedMethodCallSite gridEntityFromDraw() {
        return require(gridEntityFromDraw, "cubism.editor-command.grid.entity-from-draw");
    }

    VerifiedMethodCallSite gridGetBold() {
        return require(gridGetBold, "cubism.editor-command.grid.get-bold");
    }

    VerifiedMethodCallSite gridGetColor() {
        return require(gridGetColor, "cubism.editor-command.grid.get-color");
    }

    VerifiedMethodCallSite gridGetJcolor() {
        return require(gridGetJcolor, "cubism.editor-command.grid.get-jcolor");
    }

    VerifiedMethodCallSite gridGetSpacing() {
        return require(gridGetSpacing, "cubism.editor-command.grid.get-spacing");
    }

    VerifiedMethodCallSite gridModelingDraw() {
        return require(gridModelingDraw, "cubism.editor-command.grid.modeling-draw");
    }

    VerifiedMethodCallSite gridSetColor() {
        return require(gridSetColor, "cubism.editor-command.grid.set-color");
    }

    VerifiedMethodCallSite gridSetReset() {
        return require(gridSetReset, "cubism.editor-command.grid.set-reset");
    }

    VerifiedMethodCallSite gridSetSpacing() {
        return require(gridSetSpacing, "cubism.editor-command.grid.set-spacing");
    }

    VerifiedMethodCallSite gridUpdateManager() {
        return require(gridUpdateManager, "cubism.editor-command.grid.update-manager");
    }

    VerifiedMethodCallSite modelingArtMeshFormGetPositions() {
        return require(modelingArtMeshFormGetPositions, "cubism.editor-command.modeling.art-mesh-form.get-positions");
    }

    VerifiedMethodCallSite modelingArtMeshFormSetPositions() {
        return require(modelingArtMeshFormSetPositions, "cubism.editor-command.modeling.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite modelingArtMeshKeyforms() {
        return require(modelingArtMeshKeyforms, "cubism.editor-command.modeling.art-mesh.keyforms");
    }

    VerifiedMethodCallSite modelingControllableAddExtension() {
        return require(modelingControllableAddExtension, "cubism.editor-command.modeling.controllable.add-extension");
    }

    VerifiedMethodCallSite modelingControllableGetExtensions() {
        return require(modelingControllableGetExtensions, "cubism.editor-command.modeling.controllable.get-extensions");
    }

    VerifiedMethodCallSite modelingControllableId() {
        return require(modelingControllableId, "cubism.editor-command.modeling.controllable.id");
    }

    VerifiedMethodCallSite modelingControllableIsVisible() {
        return require(modelingControllableIsVisible, "cubism.editor-command.modeling.controllable.is-visible");
    }

    VerifiedMethodCallSite modelingControllableKeyformGrid() {
        return require(modelingControllableKeyformGrid, "cubism.editor-command.modeling.controllable.keyform-grid");
    }

    VerifiedMethodCallSite modelingControllableKeyforms() {
        return require(modelingControllableKeyforms, "cubism.editor-command.modeling.controllable.keyforms");
    }

    VerifiedMethodCallSite modelingDeformerSourceGuid() {
        return require(modelingDeformerSourceGuid, "cubism.editor-command.modeling.deformer-source.guid");
    }

    VerifiedMethodCallSite modelingDrawableFormGetDrawOrder() {
        return require(modelingDrawableFormGetDrawOrder, "cubism.editor-command.modeling.drawable-form.get-draw-order");
    }

    VerifiedMethodCallSite modelingDrawableFormGetOpacity() {
        return require(modelingDrawableFormGetOpacity, "cubism.editor-command.modeling.drawable-form.get-opacity");
    }

    VerifiedMethodCallSite modelingDrawableFormSetDrawOrder() {
        return require(modelingDrawableFormSetDrawOrder, "cubism.editor-command.modeling.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite modelingDrawableFormSetOpacity() {
        return require(modelingDrawableFormSetOpacity, "cubism.editor-command.modeling.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite modelingEditMode() {
        return require(modelingEditMode, "cubism.editor-command.modeling.edit-mode");
    }

    VerifiedMethodCallSite modelingEditModeBaseBeginEdit() {
        return require(modelingEditModeBaseBeginEdit, "cubism.editor-command.modeling.edit-mode.base.begin-edit");
    }

    VerifiedMethodCallSite modelingEditModeBaseEndEdit() {
        return require(modelingEditModeBaseEndEdit, "cubism.editor-command.modeling.edit-mode.base.end-edit");
    }

    VerifiedMethodCallSite modelingEditModeBeginEdit() {
        return require(modelingEditModeBeginEdit, "cubism.editor-command.modeling.edit-mode.begin-edit");
    }

    VerifiedMethodCallSite modelingEditModeEndEdit() {
        return require(modelingEditModeEndEdit, "cubism.editor-command.modeling.edit-mode.end-edit");
    }

    VerifiedMethodCallSite modelingEditModeIsEditing() {
        return require(modelingEditModeIsEditing, "cubism.editor-command.modeling.edit-mode.is-editing");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorEditDataArtMesh() {
        return require(
                modelingEditModeMeshEditorEditDataArtMesh,
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-art-mesh");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorEditDataList() {
        return require(
                modelingEditModeMeshEditorEditDataList,
                "cubism.editor-command.modeling.edit-mode.mesh-editor.edit-data-list");
    }

    VerifiedMethodCallSite modelingEditModeMeshEditorUndoManager() {
        return require(
                modelingEditModeMeshEditorUndoManager,
                "cubism.editor-command.modeling.edit-mode.mesh-editor.undo-manager");
    }

    VerifiedMethodCallSite modelingExtendedInterpApply() {
        return require(modelingExtendedInterpApply, "cubism.editor-command.modeling.extended-interp.apply");
    }

    VerifiedMethodCallSite modelingIdString() {
        return require(modelingIdString, "cubism.editor-command.modeling.id.string");
    }

    VerifiedMethodCallSite modelingKeyformGridContainsParameter() {
        return require(
                modelingKeyformGridContainsParameter, "cubism.editor-command.modeling.keyform-grid.contains-parameter");
    }

    VerifiedMethodCallSite modelingKeyformGridReverseOnParameter() {
        return require(
                modelingKeyformGridReverseOnParameter,
                "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetInnerDensity() {
        return require(
                modelingMeshGeneratorSetInnerDensity,
                "cubism.editor-command.modeling.mesh-generator.set-inner-density");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetMargin() {
        return require(modelingMeshGeneratorSetMargin, "cubism.editor-command.modeling.mesh-generator.set-margin");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetOuterDensity() {
        return require(
                modelingMeshGeneratorSetOuterDensity,
                "cubism.editor-command.modeling.mesh-generator.set-outer-density");
    }

    VerifiedMethodCallSite modelingMeshGeneratorSetting() {
        return require(modelingMeshGeneratorSetting, "cubism.editor-command.modeling.mesh-generator.setting");
    }

    VerifiedMethodCallSite modelingMeshGeneratorUpdateMesh() {
        return require(modelingMeshGeneratorUpdateMesh, "cubism.editor-command.modeling.mesh-generator.update-mesh");
    }

    VerifiedMethodCallSite modelingModelSourceAllArtMeshes() {
        return require(modelingModelSourceAllArtMeshes, "cubism.editor-command.modeling.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelingModelSourceUpdateInstances() {
        return require(
                modelingModelSourceUpdateInstances, "cubism.editor-command.modeling.model-source.update-instances");
    }

    VerifiedMethodCallSite modelingModelGetRotationDeformer() {
        return require(modelingModelGetRotationDeformer, "cubism.editor-command.modeling.model.get-rotation-deformer");
    }

    VerifiedMethodCallSite modelingParamUtilsAddForRotationDeformer() {
        return require(
                modelingParamUtilsAddForRotationDeformer,
                "cubism.editor-command.modeling.param-utils.add-for-rotation-deformer");
    }

    VerifiedMethodCallSite modelingParameterGuid() {
        return require(modelingParameterGuid, "cubism.editor-command.modeling.parameter.guid");
    }

    VerifiedMethodCallSite modelingSelectedObjects() {
        return require(modelingSelectedObjects, "cubism.editor-command.modeling.selected-objects");
    }

    VerifiedMethodCallSite modelingSelector() {
        return require(modelingSelector, "cubism.editor-command.modeling.selector");
    }

    VerifiedMethodCallSite modelingUpdateManager() {
        return require(modelingUpdateManager, "cubism.editor-command.modeling.update-manager");
    }

    VerifiedMethodCallSite paramCtrlDisplayGetSetting() {
        return require(paramCtrlDisplayGetSetting, "cubism.editor-command.param-ctrl-display.get-setting");
    }

    VerifiedMethodCallSite paramCtrlDisplayGetTool() {
        return require(paramCtrlDisplayGetTool, "cubism.editor-command.param-ctrl-display.get-tool");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerName() {
        return require(
                paramCtrlDisplayIsShowMarkerName, "cubism.editor-command.param-ctrl-display.is-show-marker-name");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMarkerTargetLink() {
        return require(
                paramCtrlDisplayIsShowMarkerTargetLink,
                "cubism.editor-command.param-ctrl-display.is-show-marker-target-link");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowMoveArea() {
        return require(paramCtrlDisplayIsShowMoveArea, "cubism.editor-command.param-ctrl-display.is-show-move-area");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowWhenHideTrack() {
        return require(
                paramCtrlDisplayIsShowWhenHideTrack,
                "cubism.editor-command.param-ctrl-display.is-show-when-hide-track");
    }

    VerifiedMethodCallSite paramCtrlDisplayIsShowWhenPlayScene() {
        return require(
                paramCtrlDisplayIsShowWhenPlayScene,
                "cubism.editor-command.param-ctrl-display.is-show-when-play-scene");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerName() {
        return require(
                paramCtrlDisplaySetShowMarkerName, "cubism.editor-command.param-ctrl-display.set-show-marker-name");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMarkerTargetLink() {
        return require(
                paramCtrlDisplaySetShowMarkerTargetLink,
                "cubism.editor-command.param-ctrl-display.set-show-marker-target-link");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowMoveArea() {
        return require(paramCtrlDisplaySetShowMoveArea, "cubism.editor-command.param-ctrl-display.set-show-move-area");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowWhenHideTrack() {
        return require(
                paramCtrlDisplaySetShowWhenHideTrack,
                "cubism.editor-command.param-ctrl-display.set-show-when-hide-track");
    }

    VerifiedMethodCallSite paramCtrlDisplaySetShowWhenPlayScene() {
        return require(
                paramCtrlDisplaySetShowWhenPlayScene,
                "cubism.editor-command.param-ctrl-display.set-show-when-play-scene");
    }

    VerifiedMethodCallSite resizeGuardActive() {
        return require(resizeGuardActive, "cubism.editor-command.resize.guard-active");
    }

    VerifiedMethodCallSite resizeGuardCurrent() {
        return require(resizeGuardCurrent, "cubism.editor-command.resize.guard-current");
    }

    VerifiedMethodCallSite editorHistoryDocumentUndoManager() {
        return require(editorHistoryDocumentUndoManager, "cubism.editor-history.document.undo-manager");
    }

    VerifiedMethodCallSite editorHistoryManagerPosition() {
        return require(editorHistoryManagerPosition, "cubism.editor-history.manager.position");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return require(completePackUpdateParameter, "cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite editModeBegin() {
        return require(editModeBegin, "cubism.editor-model.edit-mode.begin");
    }

    VerifiedMethodCallSite editModeCurrentUndo() {
        return require(editModeCurrentUndo, "cubism.editor-model.edit-mode.current-undo");
    }

    VerifiedMethodCallSite editModeEnd() {
        return require(editModeEnd, "cubism.editor-model.edit-mode.end");
    }

    VerifiedMethodCallSite extendedInterpolationForms() {
        return require(extendedInterpolationForms, "cubism.editor-model.extended-interpolation.forms");
    }

    VerifiedMethodCallSite extendedInterpolationOwner() {
        return require(extendedInterpolationOwner, "cubism.editor-model.extended-interpolation.owner");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return require(modelSourceAllArtMeshes, "cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return require(modelSourceCurrentInstance, "cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelingDocumentEditMode() {
        return require(modelingDocumentEditMode, "cubism.editor-model.modeling-document.edit-mode");
    }

    VerifiedMethodCallSite modelingDocumentMarkDirty() {
        return require(modelingDocumentMarkDirty, "cubism.editor-model.modeling-document.mark-dirty");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return require(
                parameterControllableSourceExtensions, "cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedMethodCallSite trackSourceName() {
        return require(trackSourceName, "cubism.editor-model.track-source.name");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return require(undoGroupUndo, "cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite undoLocalSimpleFactoryCreate() {
        return require(undoLocalSimpleFactoryCreate, "cubism.editor-model.undo.local-simple-factory-create");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return require(appControllerMainFrame, "cubism.ui-top-menu.app-controller.main-frame");
    }

    VerifiedMethodCallSite mainFrameWindow() {
        return require(mainFrameWindow, "cubism.ui-top-menu.main-frame.window");
    }

    VerifiedMethodCallSite menuBarSwing() {
        return require(menuBarSwing, "cubism.ui-top-menu.menu-bar.swing");
    }

    VerifiedMethodCallSite windowMenuBar() {
        return require(windowMenuBar, "cubism.ui-top-menu.window.menu-bar");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return require(appControllerInstanceStatic, "cubism.app-controller.instance");
    }

    VerifiedMethodCallSite autoBackupAppControllerInstanceStatic() {
        return require(autoBackupAppControllerInstanceStatic, "cubism.auto-backup.app-controller.instance");
    }

    VerifiedMethodCallSite clipmaskAppControllerInstanceStatic() {
        return require(clipmaskAppControllerInstanceStatic, "cubism.clipmask.app-controller.instance");
    }

    VerifiedMethodCallSite canvasEndEditDefaultStatic() {
        return require(canvasEndEditDefaultStatic, "cubism.editor-command.canvas.end-edit-default");
    }

    VerifiedMethodCallSite fileAppControllerInstanceStatic() {
        return require(fileAppControllerInstanceStatic, "cubism.editor-command.file.app-controller.instance");
    }

    VerifiedMethodCallSite fileCreateSceneFromSoundsExecuteStatic() {
        return require(
                fileCreateSceneFromSoundsExecuteStatic, "cubism.editor-command.file.create-scene-from-sounds.execute");
    }

    VerifiedMethodCallSite fileMediaExportGifStatic() {
        return require(fileMediaExportGifStatic, "cubism.editor-command.file.media.export-gif");
    }

    VerifiedMethodCallSite fileMediaProgressMonitorDefaultStatic() {
        return require(
                fileMediaProgressMonitorDefaultStatic, "cubism.editor-command.file.media.progress-monitor.default");
    }

    VerifiedMethodCallSite gridRepaintDefaultStatic() {
        return require(gridRepaintDefaultStatic, "cubism.editor-command.grid.repaint-default");
    }

    VerifiedMethodCallSite modelingUpdateInspectorStatic() {
        return require(modelingUpdateInspectorStatic, "cubism.editor-command.modeling.update-inspector");
    }

    VerifiedMethodCallSite resizeScaleModelStatic() {
        return require(resizeScaleModelStatic, "cubism.editor-command.resize.scale-model");
    }

    VerifiedMethodCallSite appControllerInstanceStatic2() {
        return require(appControllerInstanceStatic2, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite protectedExportAppControllerInstanceStatic() {
        return require(protectedExportAppControllerInstanceStatic, "cubism.protected-export.app-controller.instance");
    }

    VerifiedMethodCallSite uiMainToolbarAppControllerInstanceStatic() {
        return require(uiMainToolbarAppControllerInstanceStatic, "cubism.ui-main-toolbar.app-controller.instance");
    }

    VerifiedMethodCallSite uiPanelAppControllerInstanceStatic() {
        return require(uiPanelAppControllerInstanceStatic, "cubism.ui-panel.app-controller.instance");
    }

    VerifiedMethodCallSite uiStatusBarAppControllerInstanceStatic() {
        return require(uiStatusBarAppControllerInstanceStatic, "cubism.ui-status-bar.app-controller.instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic3() {
        return require(appControllerInstanceStatic3, "cubism.ui-top-menu.app-controller.instance");
    }

    VerifiedConstructorCallSite newAnimationCarrayListCreate() {
        return require(newAnimationCarrayListCreate, "cubism.editor-command.animation.carray-list.create");
    }

    VerifiedConstructorCallSite newCanvasSimpleUndo() {
        return require(newCanvasSimpleUndo, "cubism.editor-command.canvas.simple-undo");
    }

    VerifiedConstructorCallSite newCanvasVector2() {
        return require(newCanvasVector2, "cubism.editor-command.canvas.vector2");
    }

    VerifiedConstructorCallSite newCanvasVector2Zero() {
        return require(newCanvasVector2Zero, "cubism.editor-command.canvas.vector2-zero");
    }

    VerifiedConstructorCallSite newFileMediaArrayListCreate() {
        return require(newFileMediaArrayListCreate, "cubism.editor-command.file.media.array-list-create");
    }

    VerifiedConstructorCallSite newFileMediaCanvasCreate() {
        return require(newFileMediaCanvasCreate, "cubism.editor-command.file.media.canvas-create");
    }

    VerifiedConstructorCallSite newFileMediaFrameTimeCreate() {
        return require(newFileMediaFrameTimeCreate, "cubism.editor-command.file.media.frame-time-create");
    }

    VerifiedConstructorCallSite newFileMediaRenderCtxCreate() {
        return require(newFileMediaRenderCtxCreate, "cubism.editor-command.file.media.render-ctx-create");
    }

    VerifiedConstructorCallSite newFileMotionExporterCreate() {
        return require(newFileMotionExporterCreate, "cubism.editor-command.file.motion.exporter-create");
    }

    VerifiedConstructorCallSite newFilePartPackageArchiveReaderCreate() {
        return require(
                newFilePartPackageArchiveReaderCreate, "cubism.editor-command.file.part-package.archive-reader-create");
    }

    VerifiedConstructorCallSite newFilePartPackageClipboardContextCreate() {
        return require(
                newFilePartPackageClipboardContextCreate,
                "cubism.editor-command.file.part-package.clipboard-context-create");
    }

    VerifiedConstructorCallSite newFilePhysicsExporterCreate() {
        return require(newFilePhysicsExporterCreate, "cubism.editor-command.file.physics.exporter-create");
    }

    VerifiedConstructorCallSite newFileResourceLinkedSoundCreate() {
        return require(newFileResourceLinkedSoundCreate, "cubism.editor-command.file.resource.linked-sound-create");
    }

    VerifiedConstructorCallSite newGridColorCreate() {
        return require(newGridColorCreate, "cubism.editor-command.grid.color-create");
    }

    VerifiedConstructorCallSite newModelingMeshGeneratorCtor() {
        return require(newModelingMeshGeneratorCtor, "cubism.editor-command.modeling.mesh-generator.ctor");
    }

    VerifiedFieldHandle animationLipsyncSyncTrackGuidField() {
        return require(animationLipsyncSyncTrackGuidField, "cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedFieldHandle animationAttrOptionKeyFadeInMsecStaticField() {
        return require(
                animationAttrOptionKeyFadeInMsecStaticField,
                "cubism.editor-command.animation.attr.option-key-fade-in-msec");
    }

    VerifiedFieldHandle animationAttrOptionKeyFadeOutMsecStaticField() {
        return require(
                animationAttrOptionKeyFadeOutMsecStaticField,
                "cubism.editor-command.animation.attr.option-key-fade-out-msec");
    }

    VerifiedFieldHandle animationLipsyncCompanionStaticField() {
        return require(animationLipsyncCompanionStaticField, "cubism.editor-command.animation.lipsync.companion");
    }

    VerifiedFieldHandle animationUndoFactoryInstanceStaticField() {
        return require(
                animationUndoFactoryInstanceStaticField, "cubism.editor-command.animation.undo-factory.instance");
    }

    VerifiedFieldHandle canvasCompanionStaticField() {
        return require(canvasCompanionStaticField, "cubism.editor-command.canvas.companion");
    }

    VerifiedFieldHandle configInstanceStaticField() {
        return require(configInstanceStaticField, "cubism.editor-command.config.instance");
    }

    VerifiedFieldHandle fileCreateSceneFromSoundsInstanceStaticField() {
        return require(
                fileCreateSceneFromSoundsInstanceStaticField,
                "cubism.editor-command.file.create-scene-from-sounds.instance");
    }

    VerifiedFieldHandle fileMediaAppCtrlInstanceStaticField() {
        return require(fileMediaAppCtrlInstanceStaticField, "cubism.editor-command.file.media.app-ctrl-instance");
    }

    VerifiedFieldHandle fileMediaImageUnpremultiplyInstanceStaticField() {
        return require(
                fileMediaImageUnpremultiplyInstanceStaticField,
                "cubism.editor-command.file.media.image-unpremultiply.instance");
    }

    VerifiedFieldHandle fileMotionImporterInstanceStaticField() {
        return require(fileMotionImporterInstanceStaticField, "cubism.editor-command.file.motion.importer-instance");
    }

    VerifiedFieldHandle filePartPackageArchiveFormatInstanceStaticField() {
        return require(
                filePartPackageArchiveFormatInstanceStaticField,
                "cubism.editor-command.file.part-package.archive-format-instance");
    }

    VerifiedFieldHandle filePartPackageConstantsInstanceStaticField() {
        return require(
                filePartPackageConstantsInstanceStaticField,
                "cubism.editor-command.file.part-package.constants-instance");
    }

    VerifiedFieldHandle filePartPackageDataCompanionStaticField() {
        return require(
                filePartPackageDataCompanionStaticField, "cubism.editor-command.file.part-package.data-companion");
    }

    VerifiedFieldHandle filePartPackageSerializeDefInstanceStaticField() {
        return require(
                filePartPackageSerializeDefInstanceStaticField,
                "cubism.editor-command.file.part-package.serialize-def-instance");
    }

    VerifiedFieldHandle filePartPackageSerializerCompressFastStaticField() {
        return require(
                filePartPackageSerializerCompressFastStaticField,
                "cubism.editor-command.file.part-package.serializer-compress-fast");
    }

    VerifiedFieldHandle filePartPackageSerializerInstanceStaticField() {
        return require(
                filePartPackageSerializerInstanceStaticField,
                "cubism.editor-command.file.part-package.serializer-instance");
    }

    VerifiedFieldHandle fileSerializeInstanceStaticField() {
        return require(fileSerializeInstanceStaticField, "cubism.editor-command.file.serialize.instance");
    }

    VerifiedFieldHandle gridDeveloperSettingStaticField() {
        return require(gridDeveloperSettingStaticField, "cubism.editor-command.grid.developer-setting");
    }

    VerifiedFieldHandle gridEntityStaticField() {
        return require(gridEntityStaticField, "cubism.editor-command.grid.entity");
    }

    VerifiedFieldHandle modelingAutoBlendOptionGroupSetTargetTypeStaticField() {
        return require(
                modelingAutoBlendOptionGroupSetTargetTypeStaticField,
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllDeformerStaticField() {
        return require(
                modelingAutoBlendTargetTypeAllDeformerStaticField,
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllDrawableStaticField() {
        return require(
                modelingAutoBlendTargetTypeAllDrawableStaticField,
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeAllObjectStaticField() {
        return require(
                modelingAutoBlendTargetTypeAllObjectStaticField,
                "cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedFieldHandle modelingAutoBlendTargetTypeSelectedObjectStaticField() {
        return require(
                modelingAutoBlendTargetTypeSelectedObjectStaticField,
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedFieldHandle modelingExtendedInterpInstanceStaticField() {
        return require(
                modelingExtendedInterpInstanceStaticField, "cubism.editor-command.modeling.extended-interp.instance");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeLinearStaticField() {
        return require(
                modelingExtendedInterpTypeLinearStaticField,
                "cubism.editor-command.modeling.extended-interp.type.linear");
    }

    VerifiedFieldHandle modelingParamUtilsInstanceStaticField() {
        return require(modelingParamUtilsInstanceStaticField, "cubism.editor-command.modeling.param-utils.instance");
    }

    VerifiedFieldHandle modelingUiEventUpdatedDirectlyStaticField() {
        return require(
                modelingUiEventUpdatedDirectlyStaticField, "cubism.editor-command.modeling.ui-event.updated-directly");
    }

    VerifiedFieldHandle paramCtrlDisplayAppSettingInstanceStaticField() {
        return require(
                paramCtrlDisplayAppSettingInstanceStaticField,
                "cubism.editor-command.param-ctrl-display.app-setting-instance");
    }

    VerifiedFieldHandle resizeGuardStaticField() {
        return require(resizeGuardStaticField, "cubism.editor-command.resize.guard");
    }

    VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField() {
        return require(
                undoLocalSimpleFactoryInstanceStaticField, "cubism.editor-model.undo.local-simple-factory-instance");
    }

    VerifiedFieldHandle animationLipsyncSyncTrackGuidWritableField() {
        return require(
                animationLipsyncSyncTrackGuidWritableField, "cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedClassCheck animationModelTrackClass() {
        return require(animationModelTrackClass, "cubism.editor-command.animation.model-track.class");
    }

    VerifiedClassCheck animationSoundTrackClass() {
        return require(animationSoundTrackClass, "cubism.editor-command.animation.sound-track.class");
    }

    VerifiedClassCheck canvasEditModeMainClass() {
        return require(canvasEditModeMainClass, "cubism.editor-command.canvas.edit-mode-main");
    }

    VerifiedClassCheck canvasModelingViewClass() {
        return require(canvasModelingViewClass, "cubism.editor-command.canvas.modeling-view");
    }

    VerifiedClassCheck canvasSceneViewClass() {
        return require(canvasSceneViewClass, "cubism.editor-command.canvas.scene-view");
    }

    VerifiedClassCheck extendedAutoYureExtensionClass() {
        return require(extendedAutoYureExtensionClass, "cubism.editor-command.extended.auto-yure-extension.class");
    }

    VerifiedClassCheck extendedClipboardBlendShapeClass() {
        return require(extendedClipboardBlendShapeClass, "cubism.editor-command.extended.clipboard-blend-shape.class");
    }

    VerifiedClassCheck extendedClipboardTransferableClass() {
        return require(
                extendedClipboardTransferableClass, "cubism.editor-command.extended.clipboard-transferable.class");
    }

    VerifiedClassCheck extendedDeformerFormClass() {
        return require(extendedDeformerFormClass, "cubism.editor-command.extended.deformer-form.class");
    }

    VerifiedClassCheck extendedDrawableFormClass() {
        return require(extendedDrawableFormClass, "cubism.editor-command.extended.drawable-form.class");
    }

    VerifiedClassCheck extendedGlueFormClass() {
        return require(extendedGlueFormClass, "cubism.editor-command.extended.glue-form.class");
    }

    VerifiedClassCheck extendedParameterControllableSourceClass() {
        return require(
                extendedParameterControllableSourceClass,
                "cubism.editor-command.extended.parameter-controllable-source.class");
    }

    VerifiedClassCheck extendedRotationDeformerFormClass() {
        return require(
                extendedRotationDeformerFormClass, "cubism.editor-command.extended.rotation-deformer-form.class");
    }

    VerifiedClassCheck extendedShapeCopyDataClass() {
        return require(extendedShapeCopyDataClass, "cubism.editor-command.extended.shape-copy-data.class");
    }

    VerifiedClassCheck extendedTextureAtlasClass() {
        return require(extendedTextureAtlasClass, "cubism.editor-command.extended.texture-atlas.class");
    }

    VerifiedClassCheck extendedWarpDeformerClass() {
        return require(extendedWarpDeformerClass, "cubism.editor-command.extended.warp-deformer.class");
    }

    VerifiedClassCheck fileAnimationClass() {
        return require(fileAnimationClass, "cubism.editor-command.file.animation.class");
    }

    VerifiedClassCheck fileMediaSoundTrackClass() {
        return require(fileMediaSoundTrackClass, "cubism.editor-command.file.media.sound-track");
    }

    VerifiedClassCheck fileMotionResultSuccessClass() {
        return require(fileMotionResultSuccessClass, "cubism.editor-command.file.motion.result-success");
    }

    VerifiedClassCheck filePartPackageDataClass() {
        return require(filePartPackageDataClass, "cubism.editor-command.file.part-package.data-class");
    }

    VerifiedClassCheck filePartPackageEditModeMainClass() {
        return require(filePartPackageEditModeMainClass, "cubism.editor-command.file.part-package.edit-mode-main");
    }

    VerifiedClassCheck filePartPackagePartSourceClass() {
        return require(filePartPackagePartSourceClass, "cubism.editor-command.file.part-package.part-source");
    }

    VerifiedClassCheck fileResourceFileBaseClass() {
        return require(fileResourceFileBaseClass, "cubism.editor-command.file.resource.file-base");
    }

    VerifiedClassCheck fileResourceLinkedGuideImagesClass() {
        return require(fileResourceLinkedGuideImagesClass, "cubism.editor-command.file.resource.linked-guide-images");
    }

    VerifiedClassCheck fileResourceLinkedMoc3Class() {
        return require(fileResourceLinkedMoc3Class, "cubism.editor-command.file.resource.linked-moc3");
    }

    VerifiedClassCheck fileResourceLinkedSoundClass() {
        return require(fileResourceLinkedSoundClass, "cubism.editor-command.file.resource.linked-sound");
    }

    VerifiedClassCheck fileSceneDocumentClass() {
        return require(fileSceneDocumentClass, "cubism.editor-command.file.scene-document");
    }

    VerifiedClassCheck fileTrackLive2dModelClass() {
        return require(fileTrackLive2dModelClass, "cubism.editor-command.file.track.live2d-model");
    }

    VerifiedClassCheck fileTrackMotionExportableClass() {
        return require(fileTrackMotionExportableClass, "cubism.editor-command.file.track.motion-exportable");
    }

    VerifiedClassCheck modelingArtMeshSourceClass() {
        return require(modelingArtMeshSourceClass, "cubism.editor-command.modeling.art-mesh-source.class");
    }

    VerifiedClassCheck modelingArtMeshClass() {
        return require(modelingArtMeshClass, "cubism.editor-command.modeling.art-mesh.class");
    }

    VerifiedClassCheck modelingArtPathSourceClass() {
        return require(modelingArtPathSourceClass, "cubism.editor-command.modeling.art-path-source.class");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeSelectedObjectClass() {
        return require(
                modelingAutoBlendTargetTypeSelectedObjectClass,
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedClassCheck modelingDeformerSourceClass() {
        return require(modelingDeformerSourceClass, "cubism.editor-command.modeling.deformer-source.class");
    }

    VerifiedClassCheck modelingDrawableSourceClass() {
        return require(modelingDrawableSourceClass, "cubism.editor-command.modeling.drawable-source.class");
    }

    VerifiedClassCheck modelingEditModeMeshEditorClass() {
        return require(modelingEditModeMeshEditorClass, "cubism.editor-command.modeling.edit-mode.mesh-editor.class");
    }

    VerifiedClassCheck modelingExtendedInterpTypeLinearClass() {
        return require(
                modelingExtendedInterpTypeLinearClass, "cubism.editor-command.modeling.extended-interp.type.linear");
    }

    VerifiedClassCheck modelingMeshGeneratorClass() {
        return require(modelingMeshGeneratorClass, "cubism.editor-command.modeling.mesh-generator.class");
    }

    VerifiedClassCheck modelingParameterControllableSourceClass() {
        return require(
                modelingParameterControllableSourceClass,
                "cubism.editor-command.modeling.parameter-controllable-source.class");
    }

    VerifiedClassCheck modelingRotationDeformerSourceClass() {
        return require(
                modelingRotationDeformerSourceClass, "cubism.editor-command.modeling.rotation-deformer-source.class");
    }

    VerifiedClassCheck modelingViewContextFormAnimationViewClass() {
        return require(
                modelingViewContextFormAnimationViewClass,
                "cubism.editor-command.modeling.view-context.form-animation-view");
    }

    VerifiedClassCheck modelingWarpDeformerFormClass() {
        return require(modelingWarpDeformerFormClass, "cubism.editor-command.modeling.warp-deformer-form.class");
    }

    VerifiedClassCheck modelingDrawableFormClass() {
        return require(modelingDrawableFormClass, "cubism.editor-command.modeling.drawable-form.class");
    }

    VerifiedClassCheck modelingRotationDeformerFormClass() {
        return require(
                modelingRotationDeformerFormClass, "cubism.editor-command.modeling.rotation-deformer-form.class");
    }

    VerifiedMethodCallSite modelingModelGetObject() {
        return require(modelingModelGetObject, "cubism.editor-command.modeling.model.get-object");
    }

    VerifiedMethodCallSite modelingControllableCurrentKeyform() {
        return require(
                modelingControllableCurrentKeyform, "cubism.editor-command.modeling.controllable.current-keyform");
    }

    VerifiedMethodCallSite modelingControllableHandlerCreateUndoKeyformEdit() {
        return require(
                modelingControllableHandlerCreateUndoKeyformEdit,
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit");
    }

    VerifiedMethodCallSite modelingDrawableFormBoundsRect() {
        return require(modelingDrawableFormBoundsRect, "cubism.editor-command.modeling.drawable-form.bounds-rect");
    }

    VerifiedMethodCallSite modelingGrectfGetCenter() {
        return require(modelingGrectfGetCenter, "cubism.editor-command.modeling.grectf.get-center");
    }

    VerifiedMethodCallSite modelingGvector2GetX() {
        return require(modelingGvector2GetX, "cubism.editor-command.modeling.gvector2.get-x");
    }

    VerifiedMethodCallSite modelingGvector2GetY() {
        return require(modelingGvector2GetY, "cubism.editor-command.modeling.gvector2.get-y");
    }

    VerifiedMethodCallSite modelingCaffineTranslate() {
        return require(modelingCaffineTranslate, "cubism.editor-command.modeling.caffine.translate");
    }

    VerifiedMethodCallSite modelingCaffineScale() {
        return require(modelingCaffineScale, "cubism.editor-command.modeling.caffine.scale");
    }

    VerifiedMethodCallSite modelingRotationDeformerFormGetScale() {
        return require(
                modelingRotationDeformerFormGetScale,
                "cubism.editor-command.modeling.rotation-deformer-form.get-scale");
    }

    VerifiedMethodCallSite modelingRotationDeformerFormSetScale() {
        return require(
                modelingRotationDeformerFormSetScale,
                "cubism.editor-command.modeling.rotation-deformer-form.set-scale");
    }

    VerifiedMethodCallSite modelingAcformTransformDefaultStatic() {
        return require(modelingAcformTransformDefaultStatic, "cubism.editor-command.modeling.acform.transform-default");
    }

    VerifiedMethodCallSite modelingCopyableCopyDefaultStatic() {
        return require(modelingCopyableCopyDefaultStatic, "cubism.editor-command.modeling.copyable.copy-default");
    }

    VerifiedConstructorCallSite newModelingGrectfCtor() {
        return require(newModelingGrectfCtor, "cubism.editor-command.modeling.grectf.ctor");
    }

    VerifiedConstructorCallSite newModelingCaffineCtor() {
        return require(newModelingCaffineCtor, "cubism.editor-command.modeling.caffine.ctor");
    }

    VerifiedConstructorCallSite newModelingAffineTransformCtor() {
        return require(newModelingAffineTransformCtor, "cubism.editor-command.modeling.affine-transform.ctor");
    }

    VerifiedClassCheck extendedInterpolationClass() {
        return require(extendedInterpolationClass, "cubism.editor-model.extended-interpolation.class");
    }
}
