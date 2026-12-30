package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host call sites, field handles, and class checks for {@link EditorObjectHierarchyEditAccess}. */
final class EditorObjectHierarchyEditCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorObjectCallSites constructors;
    final VerifiedMethodCallSite modelSourceRootPart;
    final VerifiedClassCheck partSourceClass;
    final VerifiedMethodCallSite parameterControllableSourceSetLocalName;
    final VerifiedClassCheck glueSourceClass;
    final VerifiedMethodCallSite glueSourceSetLocalName;
    final VerifiedMethodCallSite parameterControllableSourceHandler;
    final VerifiedClassCheck partHandlerClass;
    final VerifiedMethodCallSite modelSourceAllObjects;
    final VerifiedMethodCallSite modelSourceParts;
    final VerifiedClassCheck artMeshSourceClass;
    final VerifiedMethodCallSite partSourceChildren;
    final VerifiedMethodCallSite modelSourceTextureManager;
    final VerifiedMethodCallSite modelImageGuidEmpty;
    final VerifiedClassCheck modelImageGroupClass;
    final VerifiedMethodCallSite drawableFormSetDrawOrder;
    final VerifiedMethodCallSite drawableFormSetOpacity;
    final VerifiedClassCheck textureInputExtensionClass;
    final VerifiedMethodCallSite textureInputExtensionAddInput;
    final VerifiedMethodCallSite textureInputExtensionSetCurrentInput;
    final VerifiedMethodCallSite parameterControllableSourceAddExtension;
    final VerifiedFieldHandle textureStateModelImage;
    final VerifiedMethodCallSite appControllerInstance;
    final VerifiedMethodCallSite modelSourceUpdateInstances;
    final VerifiedMethodCallSite partHandlerAddPartChild;
    final VerifiedMethodCallSite undoAddListener;
    final VerifiedMethodCallSite cachedImageParamDefault;
    final VerifiedFieldHandle cachedImageParamCompanion;
    final VerifiedMethodCallSite textureInputModelImageCachedImage;
    final VerifiedMethodCallSite cachedImageTexture;
    final VerifiedMethodCallSite artMeshSourceSetTexture;
    final VerifiedMethodCallSite artMeshSourceSetTextureState;
    final VerifiedMethodCallSite undoExecuteUndo;
    final VerifiedMethodCallSite modelSourceCanvas;
    final VerifiedMethodCallSite imageCanvasWidth;
    final VerifiedMethodCallSite imageCanvasHeight;
    final VerifiedMethodCallSite textureManagerAllModelImages;
    final VerifiedClassCheck modelImageClass;
    final VerifiedMethodCallSite modelImageGuid;
    final VerifiedMethodCallSite textureManagerModelImageGroups;
    final VerifiedMethodCallSite modelImageGroupGroupName;
    final VerifiedFieldHandle imageColorTypeIntArgb;
    final VerifiedMethodCallSite imageResourceImage;
    final VerifiedFieldHandle modelImageFilterEnvCompanion;
    final VerifiedMethodCallSite modelImageFilterEnvOutputImage;
    final VerifiedMethodCallSite modelImageFilterEnvOutputTransform;
    final VerifiedMethodCallSite modelImageInputFilter;
    final VerifiedMethodCallSite filterValueId;
    final VerifiedMethodCallSite filterSetAddFilter;
    final VerifiedMethodCallSite filterInstanceSetInput;
    final VerifiedMethodCallSite filterSetConnectEnvOutput;
    final VerifiedMethodCallSite filterSetVerify;
    final VerifiedMethodCallSite textureAtlasUndoForceRedo;
    final VerifiedMethodCallSite modelImageGroupModelImages;
    final VerifiedMethodCallSite guidValue;
    final VerifiedClassCheck artPathSourceClass;
    final VerifiedMethodCallSite artPathSourceSetBrushGuid;
    final VerifiedMethodCallSite artPathLineAlgorithmValueOf;
    final VerifiedMethodCallSite artPathSourceSetLineAlgorithm;
    final VerifiedMethodCallSite artPathLineAlignmentValueOf;
    final VerifiedMethodCallSite artPathSourceSetLineAlignment;
    final VerifiedMethodCallSite artPathSourceDivNum;
    final VerifiedMethodCallSite artPathSourceSetDivNum;
    final VerifiedMethodCallSite coordTypeCanvas;
    final VerifiedMethodCallSite artMeshSourceGuid;
    final VerifiedMethodCallSite artPathPointCurvePosition;
    final VerifiedMethodCallSite splineCurvePointSetPoint;
    final VerifiedMethodCallSite artPathPointSetWidth;
    final VerifiedMethodCallSite artPathPointSetOpacity;
    final VerifiedMethodCallSite artPathPointColor;
    final VerifiedMethodCallSite floatColorSetRed;
    final VerifiedMethodCallSite floatColorSetGreen;
    final VerifiedMethodCallSite floatColorSetBlue;
    final VerifiedMethodCallSite floatColorSetAlpha;
    final VerifiedMethodCallSite artPathPointSetCorner;
    final VerifiedMethodCallSite cArrayListAdd;
    final VerifiedMethodCallSite artPathFormSetPositions;
    final VerifiedMethodCallSite artPathSourceSetClosed;
    final VerifiedMethodCallSite appControllerCurrentDocument;
    final VerifiedMethodCallSite modelingDocumentSelector;
    final VerifiedMethodCallSite parameterControllableSourceSelection;
    final VerifiedMethodCallSite selectorReplaceSelected;
    final VerifiedMethodCallSite selectorSelected;
    final VerifiedMethodCallSite parameterControllableSourceGuid;
    final VerifiedMethodCallSite updateManagerSetSelection;
    final VerifiedMethodCallSite appControllerUpdateManager;
    final VerifiedMethodCallSite artMeshSourceSetPositions;
    final VerifiedMethodCallSite artMeshSourceSetUvs;
    final VerifiedMethodCallSite artMeshSourceSetIndices;
    final VerifiedClassCheck editableMeshExtensionClass;
    final VerifiedMethodCallSite editableMeshExtensionOwner;
    final VerifiedMethodCallSite editableMeshExtensionLocked;
    final VerifiedMethodCallSite editableMeshInitByIndices;
    final VerifiedMethodCallSite editableMeshExtensionMesh;
    final VerifiedMethodCallSite artMeshFormSetPositions;
    final VerifiedMethodCallSite warpSourceSetRow;
    final VerifiedMethodCallSite warpSourceSetCol;
    final VerifiedMethodCallSite warpSourceSetQuadTransform;
    final VerifiedMethodCallSite warpFormSetPositions;
    final VerifiedMethodCallSite rotationFormSetAngle;
    final VerifiedMethodCallSite rotationFormSetOriginX;
    final VerifiedMethodCallSite rotationFormSetOriginY;
    final VerifiedMethodCallSite rotationFormSetScale;
    final VerifiedMethodCallSite rotationFormSetReflectX;
    final VerifiedMethodCallSite rotationFormSetReflectY;
    final VerifiedMethodCallSite formSetGuid;
    final VerifiedMethodCallSite keyformGridSourceImportCubism21;
    final VerifiedMethodCallSite parameterControllableSourceSetKeyformGridSource;
    final VerifiedClassCheck warpSourceClass;
    final VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid;
    final VerifiedClassCheck rotationSourceClass;
    final VerifiedMethodCallSite partSourceAddChild;
    final VerifiedMethodCallSite appControllerCommandDelete;
    final VerifiedMethodCallSite appControllerCommandDeleteDeformerAndSetParam;
    final VerifiedMethodCallSite modelSourceAllDeformers;
    final VerifiedMethodCallSite modelingDocumentModelSource;
    final VerifiedMethodCallSite modelSourceCurrentInstance;
    final VerifiedMethodCallSite parameterControllableSourceLocalName;
    final VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource;
    final VerifiedMethodCallSite partSourceParent;
    final VerifiedMethodCallSite parameterControllableSourceAllParentDeformers;
    final VerifiedMethodCallSite partSourceHandler;
    final VerifiedClassCheck parameterControllableHandlerClass;
    final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit;
    final VerifiedMethodCallSite modelSourceHandler;
    final VerifiedMethodCallSite modelHandlerAddSourceUndo;
    final VerifiedMethodCallSite undoAdd;
    final VerifiedMethodCallSite appControllerCompletePack;
    final VerifiedMethodCallSite completePackRepaintCanvas;
    final VerifiedMethodCallSite parameterControllableSourceId;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite artPathSourceKeyforms;
    final VerifiedMethodCallSite partSourceKeyforms;
    final VerifiedMethodCallSite glueSourceKeyforms;
    final VerifiedMethodCallSite artMeshSourceKeyforms;
    final VerifiedMethodCallSite warpSourceKeyforms;
    final VerifiedMethodCallSite rotationSourceKeyforms;
    final VerifiedMethodCallSite modelSourceAllArtMeshes;
    final VerifiedMethodCallSite modelSourceAllArtPaths;
    final VerifiedMethodCallSite modelSourceAllGlues;
    final VerifiedMethodCallSite completePackUpdatePartPalette;
    final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    final VerifiedMethodCallSite partSourceSetId;
    final VerifiedMethodCallSite drawableSourceSetId;
    final VerifiedMethodCallSite deformerSourceSetId;
    final VerifiedMethodCallSite glueSourceSetId;
    final VerifiedMethodCallSite partSourceLocalName;
    final VerifiedMethodCallSite partSourceSetLocalName;
    final VerifiedMethodCallSite partSourceCreateUndoForBasicSettings;
    final VerifiedMethodCallSite modelSourceUpdateVisibleLockHierarchy;
    final VerifiedMethodCallSite parameterSourceName;
    final VerifiedMethodCallSite parameterSourceSetName;
    final VerifiedMethodCallSite completePackUpdateParameterPalette;

    private EditorObjectHierarchyEditCallSites(
            final VerifiedCallSiteBundle bundle, final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.modelSourceRootPart = bundle.bindOptional("cubism.editor-model.model-source.root-part");
        this.partSourceClass = bundle.bindClassOptional("cubism.editor-model.part-source.class");
        this.parameterControllableSourceSetLocalName =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-local-name");
        this.glueSourceClass = bundle.bindClassOptional("cubism.editor-model.glue-source.class");
        this.glueSourceSetLocalName = bundle.bindOptional("cubism.editor-model.glue-source.set-local-name");
        this.parameterControllableSourceHandler =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.handler");
        this.partHandlerClass = bundle.bindClassOptional("cubism.editor-model.part-handler.class");
        this.modelSourceAllObjects = bundle.bindOptional("cubism.editor-model.model-source.all-objects");
        this.modelSourceParts = bundle.bindOptional("cubism.editor-model.model-source.parts");
        this.artMeshSourceClass = bundle.bindClassOptional("cubism.editor-model.art-mesh-source.class");
        this.partSourceChildren = bundle.bindOptional("cubism.editor-model.part-source.children");
        this.modelSourceTextureManager = bundle.bindOptional("cubism.editor-model.model-source.texture-manager");
        this.modelImageGuidEmpty = bundle.bindStaticOptional("cubism.editor-model.model-image-guid.empty");
        this.modelImageGroupClass = bundle.bindClassOptional("cubism.editor-model.model-image-group.class");
        this.drawableFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.set-draw-order");
        this.drawableFormSetOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.set-opacity");
        this.textureInputExtensionClass = bundle.bindClassOptional("cubism.editor-model.texture-input-extension.class");
        this.textureInputExtensionAddInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.add-input");
        this.textureInputExtensionSetCurrentInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.set-current-input");
        this.parameterControllableSourceAddExtension =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.add-extension");
        this.textureStateModelImage = bundle.bindStaticFieldOptional("cubism.editor-model.texture-state.model-image");
        this.appControllerInstance = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.partHandlerAddPartChild = bundle.bindOptional("cubism.editor-model.part-handler.add-part-child");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.cachedImageParamDefault = bundle.bindOptional("cubism.editor-model.cached-image-param.default");
        this.cachedImageParamCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.cached-image-param.companion");
        this.textureInputModelImageCachedImage =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.cached-image");
        this.cachedImageTexture = bundle.bindOptional("cubism.editor-model.cached-image.texture");
        this.artMeshSourceSetTexture = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-texture");
        this.artMeshSourceSetTextureState =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-texture-state");
        this.undoExecuteUndo = bundle.bindOptional("cubism.editor-model.undo.execute-undo");
        this.modelSourceCanvas = bundle.bindOptional("cubism.editor-model.model-source.canvas");
        this.imageCanvasWidth = bundle.bindOptional("cubism.editor-model.image-canvas.width");
        this.imageCanvasHeight = bundle.bindOptional("cubism.editor-model.image-canvas.height");
        this.textureManagerAllModelImages = bundle.bindOptional("cubism.editor-model.texture-manager.all-model-images");
        this.modelImageClass = bundle.bindClassOptional("cubism.editor-model.model-image.class");
        this.modelImageGuid = bundle.bindOptional("cubism.editor-model.model-image.guid");
        this.textureManagerModelImageGroups =
                bundle.bindOptional("cubism.editor-model.texture-manager.model-image-groups");
        this.modelImageGroupGroupName = bundle.bindOptional("cubism.editor-model.model-image-group.group-name");
        this.imageColorTypeIntArgb = bundle.bindStaticFieldOptional("cubism.editor-model.image-color-type.int-argb");
        this.imageResourceImage = bundle.bindOptional("cubism.editor-model.image-resource.image");
        this.modelImageFilterEnvCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.model-image-filter-env.companion");
        this.modelImageFilterEnvOutputImage =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.output-image");
        this.modelImageFilterEnvOutputTransform =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.output-transform");
        this.modelImageInputFilter = bundle.bindOptional("cubism.editor-model.model-image.input-filter");
        this.filterValueId = bundle.bindOptional("cubism.editor-model.filter-value.id");
        this.filterSetAddFilter = bundle.bindOptional("cubism.editor-model.filter-set.add-filter");
        this.filterInstanceSetInput = bundle.bindOptional("cubism.editor-model.filter-instance.set-input");
        this.filterSetConnectEnvOutput = bundle.bindOptional("cubism.editor-model.filter-set.connect-env-output");
        this.filterSetVerify = bundle.bindOptional("cubism.editor-model.filter-set.verify");
        this.textureAtlasUndoForceRedo = bundle.bindOptional("cubism.texture-atlas.undo.force-redo");
        this.modelImageGroupModelImages = bundle.bindOptional("cubism.editor-model.model-image-group.model-images");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.artPathSourceClass = bundle.bindClassOptional("cubism.editor-model.art-path-source.class");
        this.artPathSourceSetBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-source.set-brush-guid");
        this.artPathLineAlgorithmValueOf =
                bundle.bindStaticOptional("cubism.editor-model.art-path-line-algorithm.value-of");
        this.artPathSourceSetLineAlgorithm =
                bundle.bindOptional("cubism.editor-model.art-path-source.set-line-algorithm");
        this.artPathLineAlignmentValueOf =
                bundle.bindStaticOptional("cubism.editor-model.art-path-line-alignment.value-of");
        this.artPathSourceSetLineAlignment =
                bundle.bindOptional("cubism.editor-model.art-path-source.set-line-alignment");
        this.artPathSourceDivNum = bundle.bindOptional("cubism.editor-model.art-path-source.div-num");
        this.artPathSourceSetDivNum = bundle.bindOptional("cubism.editor-model.art-path-source.set-div-num");
        this.coordTypeCanvas = bundle.bindStaticOptional("cubism.editor-model.coord-type.canvas");
        this.artMeshSourceGuid = bundle.bindOptional("cubism.editor-model.art-mesh-source.guid");
        this.artPathPointCurvePosition = bundle.bindOptional("cubism.editor-model.art-path-point.curve-position");
        this.splineCurvePointSetPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.set-point");
        this.artPathPointSetWidth = bundle.bindOptional("cubism.editor-model.art-path-point.set-width");
        this.artPathPointSetOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.set-opacity");
        this.artPathPointColor = bundle.bindOptional("cubism.editor-model.art-path-point.color");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.artPathPointSetCorner = bundle.bindOptional("cubism.editor-model.art-path-point.set-corner");
        this.cArrayListAdd = bundle.bindOptional("cubism.editor-model.c-array-list.add");
        this.artPathFormSetPositions = bundle.bindOptional("cubism.editor-model.art-path-form.set-positions");
        this.artPathSourceSetClosed = bundle.bindOptional("cubism.editor-model.art-path-source.set-closed");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.modelingDocumentSelector = bundle.bindOptional("cubism.editor-model.modeling-document.selector");
        this.parameterControllableSourceSelection =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.selection");
        this.selectorReplaceSelected = bundle.bindOptional("cubism.editor-model.selector.replace-selected");
        this.selectorSelected = bundle.bindOptional("cubism.editor-model.selector.selected");
        this.parameterControllableSourceGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.guid");
        this.updateManagerSetSelection = bundle.bindOptional("cubism.editor-model.update-manager.set-selection");
        this.appControllerUpdateManager = bundle.bindOptional("cubism.editor-model.app-controller.update-manager");
        this.artMeshSourceSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-positions");
        this.artMeshSourceSetUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-uvs");
        this.artMeshSourceSetIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-indices");
        this.editableMeshExtensionClass = bundle.bindClassOptional("cubism.editor-model.editable-mesh-extension.class");
        this.editableMeshExtensionOwner = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.owner");
        this.editableMeshExtensionLocked = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.locked");
        this.editableMeshInitByIndices = bundle.bindOptional("cubism.editor-model.editable-mesh.init-by-indices");
        this.editableMeshExtensionMesh = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.mesh");
        this.artMeshFormSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.set-positions");
        this.warpSourceSetRow = bundle.bindOptional("cubism.editor-model.warp-source.set-row");
        this.warpSourceSetCol = bundle.bindOptional("cubism.editor-model.warp-source.set-col");
        this.warpSourceSetQuadTransform = bundle.bindOptional("cubism.editor-model.warp-source.set-quad-transform");
        this.warpFormSetPositions = bundle.bindOptional("cubism.editor-model.warp-form.set-positions");
        this.rotationFormSetAngle = bundle.bindOptional("cubism.editor-model.rotation-form.set-angle");
        this.rotationFormSetOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-x");
        this.rotationFormSetOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-y");
        this.rotationFormSetScale = bundle.bindOptional("cubism.editor-model.rotation-form.set-scale");
        this.rotationFormSetReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-x");
        this.rotationFormSetReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-y");
        this.formSetGuid = bundle.bindOptional("cubism.editor-model.form.set-guid");
        this.keyformGridSourceImportCubism21 =
                bundle.bindOptional("cubism.editor-model.keyform-grid-source.import-cubism21");
        this.parameterControllableSourceSetKeyformGridSource =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source");
        this.warpSourceClass = bundle.bindClassOptional("cubism.editor-model.warp-source.class");
        this.parameterControllableSourceSetTargetDeformerGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-target-deformer-guid");
        this.rotationSourceClass = bundle.bindClassOptional("cubism.editor-model.rotation-source.class");
        this.partSourceAddChild = bundle.bindOptional("cubism.editor-model.part-source.add-child");
        this.appControllerCommandDelete = bundle.bindOptional("cubism.editor-model.app-controller.command-delete");
        this.appControllerCommandDeleteDeformerAndSetParam =
                bundle.bindOptional("cubism.editor-model.app-controller.command-delete-deformer-and-set-param");
        this.modelSourceAllDeformers = bundle.bindOptional("cubism.editor-model.model-source.all-deformers");
        this.modelingDocumentModelSource = bundle.bindOptional("cubism.editor-model.modeling-document.model-source");
        this.modelSourceCurrentInstance = bundle.bindOptional("cubism.editor-model.model-source.current-instance");
        this.parameterControllableSourceLocalName =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.local-name");
        this.parameterControllableSourceTargetDeformerSource =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.target-deformer-source");
        this.partSourceParent = bundle.bindOptional("cubism.editor-model.part-source.parent");
        this.parameterControllableSourceAllParentDeformers =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.all-parent-deformers");
        this.partSourceHandler = bundle.bindOptional("cubism.editor-model.part-source.handler");
        this.parameterControllableHandlerClass =
                bundle.bindClassOptional("cubism.editor-model.parameter-controllable-handler.class");
        this.parameterControllableHandlerCreateUndoForAllEdit =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
        this.modelSourceHandler = bundle.bindOptional("cubism.editor-model.model-source.handler");
        this.modelHandlerAddSourceUndo = bundle.bindOptional("cubism.editor-model.model-handler.add-source-undo");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.parameterControllableSourceId =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.artPathSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-path-source.keyforms");
        this.partSourceKeyforms = bundle.bindOptional("cubism.editor-model.part-source.keyforms");
        this.glueSourceKeyforms = bundle.bindOptional("cubism.editor-model.glue-source.keyforms");
        this.artMeshSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-mesh-source.keyforms");
        this.warpSourceKeyforms = bundle.bindOptional("cubism.editor-model.warp-source.keyforms");
        this.rotationSourceKeyforms = bundle.bindOptional("cubism.editor-model.rotation-source.keyforms");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceAllArtPaths = bundle.bindOptional("cubism.editor-model.model-source.all-art-paths");
        this.modelSourceAllGlues = bundle.bindOptional("cubism.editor-model.model-source.all-glues");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.partSourceSetId = bundle.bindOptional("cubism.editor-model.part-source.set-id");
        this.drawableSourceSetId = bundle.bindOptional("cubism.editor-model.drawable-source.set-id");
        this.deformerSourceSetId = bundle.bindOptional("cubism.editor-model.deformer-source.set-id");
        this.glueSourceSetId = bundle.bindOptional("cubism.editor-model.glue-source.set-id");
        this.partSourceLocalName = bundle.bindOptional("cubism.editor-model.part-source.local-name");
        this.partSourceSetLocalName = bundle.bindOptional("cubism.editor-model.part-source.set-local-name");
        this.partSourceCreateUndoForBasicSettings =
                bundle.bindOptional("cubism.editor-model.part-source.create-undo-for-basic-settings");
        this.modelSourceUpdateVisibleLockHierarchy =
                bundle.bindOptional("cubism.editor-model.model-source.update-visible-lock-hierarchy");
        this.parameterSourceName = bundle.bindOptional("cubism.editor-model.parameter-source.name");
        this.parameterSourceSetName = bundle.bindOptional("cubism.editor-model.parameter-source.set-name");
        this.completePackUpdateParameterPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-parameter");
    }

    static EditorObjectHierarchyEditCallSites bind(final VerifiedMemberResolver resolver) {
        return bind(resolver, null);
    }

    static EditorObjectHierarchyEditCallSites bind(
            final VerifiedMemberResolver resolver, final EditorObjectCallSites sharedObjectCallSites) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new EditorObjectHierarchyEditCallSites(
                        bundle,
                        sharedObjectCallSites != null
                                ? sharedObjectCallSites
                                : bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite modelSourceRootPart() {
        return require(modelSourceRootPart, "cubism.editor-model.model-source.root-part");
    }

    VerifiedClassCheck partSourceClass() {
        return require(partSourceClass, "cubism.editor-model.part-source.class");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocalName() {
        return require(
                parameterControllableSourceSetLocalName,
                "cubism.editor-model.parameter-controllable-source.set-local-name");
    }

    VerifiedClassCheck glueSourceClass() {
        return require(glueSourceClass, "cubism.editor-model.glue-source.class");
    }

    VerifiedMethodCallSite glueSourceSetLocalName() {
        return require(glueSourceSetLocalName, "cubism.editor-model.glue-source.set-local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return require(parameterControllableSourceHandler, "cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedClassCheck partHandlerClass() {
        return require(partHandlerClass, "cubism.editor-model.part-handler.class");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return require(modelSourceAllObjects, "cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return require(modelSourceParts, "cubism.editor-model.model-source.parts");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return require(artMeshSourceClass, "cubism.editor-model.art-mesh-source.class");
    }

    VerifiedMethodCallSite partSourceChildren() {
        return require(partSourceChildren, "cubism.editor-model.part-source.children");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return require(modelSourceTextureManager, "cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelImageGuidEmpty() {
        return require(modelImageGuidEmpty, "cubism.editor-model.model-image-guid.empty");
    }

    VerifiedClassCheck modelImageGroupClass() {
        return require(modelImageGroupClass, "cubism.editor-model.model-image-group.class");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return require(drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return require(textureInputExtensionClass, "cubism.editor-model.texture-input-extension.class");
    }

    VerifiedMethodCallSite textureInputExtensionAddInput() {
        return require(textureInputExtensionAddInput, "cubism.editor-model.texture-input-extension.add-input");
    }

    VerifiedMethodCallSite textureInputExtensionSetCurrentInput() {
        return require(
                textureInputExtensionSetCurrentInput, "cubism.editor-model.texture-input-extension.set-current-input");
    }

    VerifiedMethodCallSite parameterControllableSourceAddExtension() {
        return require(
                parameterControllableSourceAddExtension,
                "cubism.editor-model.parameter-controllable-source.add-extension");
    }

    VerifiedFieldHandle textureStateModelImage() {
        return require(textureStateModelImage, "cubism.editor-model.texture-state.model-image");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return require(appControllerInstance, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite partHandlerAddPartChild() {
        return require(partHandlerAddPartChild, "cubism.editor-model.part-handler.add-part-child");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return require(cachedImageParamDefault, "cubism.editor-model.cached-image-param.default");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return require(cachedImageParamCompanion, "cubism.editor-model.cached-image-param.companion");
    }

    VerifiedMethodCallSite textureInputModelImageCachedImage() {
        return require(textureInputModelImageCachedImage, "cubism.editor-model.texture-input-model-image.cached-image");
    }

    VerifiedMethodCallSite cachedImageTexture() {
        return require(cachedImageTexture, "cubism.editor-model.cached-image.texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTexture() {
        return require(artMeshSourceSetTexture, "cubism.editor-model.art-mesh-source.set-texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTextureState() {
        return require(artMeshSourceSetTextureState, "cubism.editor-model.art-mesh-source.set-texture-state");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return require(undoExecuteUndo, "cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite modelSourceCanvas() {
        return require(modelSourceCanvas, "cubism.editor-model.model-source.canvas");
    }

    VerifiedMethodCallSite imageCanvasWidth() {
        return require(imageCanvasWidth, "cubism.editor-model.image-canvas.width");
    }

    VerifiedMethodCallSite imageCanvasHeight() {
        return require(imageCanvasHeight, "cubism.editor-model.image-canvas.height");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return require(textureManagerAllModelImages, "cubism.editor-model.texture-manager.all-model-images");
    }

    VerifiedClassCheck modelImageClass() {
        return require(modelImageClass, "cubism.editor-model.model-image.class");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return require(modelImageGuid, "cubism.editor-model.model-image.guid");
    }

    VerifiedMethodCallSite textureManagerModelImageGroups() {
        return require(textureManagerModelImageGroups, "cubism.editor-model.texture-manager.model-image-groups");
    }

    VerifiedMethodCallSite modelImageGroupGroupName() {
        return require(modelImageGroupGroupName, "cubism.editor-model.model-image-group.group-name");
    }

    VerifiedFieldHandle imageColorTypeIntArgb() {
        return require(imageColorTypeIntArgb, "cubism.editor-model.image-color-type.int-argb");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return require(imageResourceImage, "cubism.editor-model.image-resource.image");
    }

    VerifiedFieldHandle modelImageFilterEnvCompanion() {
        return require(modelImageFilterEnvCompanion, "cubism.editor-model.model-image-filter-env.companion");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputImage() {
        return require(modelImageFilterEnvOutputImage, "cubism.editor-model.model-image-filter-env.output-image");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputTransform() {
        return require(
                modelImageFilterEnvOutputTransform, "cubism.editor-model.model-image-filter-env.output-transform");
    }

    VerifiedMethodCallSite modelImageInputFilter() {
        return require(modelImageInputFilter, "cubism.editor-model.model-image.input-filter");
    }

    VerifiedMethodCallSite filterValueId() {
        return require(filterValueId, "cubism.editor-model.filter-value.id");
    }

    VerifiedMethodCallSite filterSetAddFilter() {
        return require(filterSetAddFilter, "cubism.editor-model.filter-set.add-filter");
    }

    VerifiedMethodCallSite filterInstanceSetInput() {
        return require(filterInstanceSetInput, "cubism.editor-model.filter-instance.set-input");
    }

    VerifiedMethodCallSite filterSetConnectEnvOutput() {
        return require(filterSetConnectEnvOutput, "cubism.editor-model.filter-set.connect-env-output");
    }

    VerifiedMethodCallSite filterSetVerify() {
        return require(filterSetVerify, "cubism.editor-model.filter-set.verify");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return require(textureAtlasUndoForceRedo, "cubism.texture-atlas.undo.force-redo");
    }

    VerifiedMethodCallSite modelImageGroupModelImages() {
        return require(modelImageGroupModelImages, "cubism.editor-model.model-image-group.model-images");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedClassCheck artPathSourceClass() {
        return require(artPathSourceClass, "cubism.editor-model.art-path-source.class");
    }

    VerifiedMethodCallSite artPathSourceSetBrushGuid() {
        return require(artPathSourceSetBrushGuid, "cubism.editor-model.art-path-source.set-brush-guid");
    }

    VerifiedMethodCallSite artPathLineAlgorithmValueOf() {
        return require(artPathLineAlgorithmValueOf, "cubism.editor-model.art-path-line-algorithm.value-of");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlgorithm() {
        return require(artPathSourceSetLineAlgorithm, "cubism.editor-model.art-path-source.set-line-algorithm");
    }

    VerifiedMethodCallSite artPathLineAlignmentValueOf() {
        return require(artPathLineAlignmentValueOf, "cubism.editor-model.art-path-line-alignment.value-of");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlignment() {
        return require(artPathSourceSetLineAlignment, "cubism.editor-model.art-path-source.set-line-alignment");
    }

    VerifiedMethodCallSite artPathSourceDivNum() {
        return require(artPathSourceDivNum, "cubism.editor-model.art-path-source.div-num");
    }

    VerifiedMethodCallSite artPathSourceSetDivNum() {
        return require(artPathSourceSetDivNum, "cubism.editor-model.art-path-source.set-div-num");
    }

    VerifiedMethodCallSite coordTypeCanvas() {
        return require(coordTypeCanvas, "cubism.editor-model.coord-type.canvas");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return require(artMeshSourceGuid, "cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return require(artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return require(splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return require(artPathPointSetWidth, "cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return require(artPathPointSetOpacity, "cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return require(artPathPointSetCorner, "cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite cArrayListAdd() {
        return require(cArrayListAdd, "cubism.editor-model.c-array-list.add");
    }

    VerifiedMethodCallSite artPathFormSetPositions() {
        return require(artPathFormSetPositions, "cubism.editor-model.art-path-form.set-positions");
    }

    VerifiedMethodCallSite artPathSourceSetClosed() {
        return require(artPathSourceSetClosed, "cubism.editor-model.art-path-source.set-closed");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite modelingDocumentSelector() {
        return require(modelingDocumentSelector, "cubism.editor-model.modeling-document.selector");
    }

    VerifiedMethodCallSite parameterControllableSourceSelection() {
        return require(
                parameterControllableSourceSelection, "cubism.editor-model.parameter-controllable-source.selection");
    }

    VerifiedMethodCallSite selectorReplaceSelected() {
        return require(selectorReplaceSelected, "cubism.editor-model.selector.replace-selected");
    }

    VerifiedMethodCallSite selectorSelected() {
        return require(selectorSelected, "cubism.editor-model.selector.selected");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return require(parameterControllableSourceGuid, "cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite updateManagerSetSelection() {
        return require(updateManagerSetSelection, "cubism.editor-model.update-manager.set-selection");
    }

    VerifiedMethodCallSite appControllerUpdateManager() {
        return require(appControllerUpdateManager, "cubism.editor-model.app-controller.update-manager");
    }

    VerifiedMethodCallSite artMeshSourceSetPositions() {
        return require(artMeshSourceSetPositions, "cubism.editor-model.art-mesh-source.set-positions");
    }

    VerifiedMethodCallSite artMeshSourceSetUvs() {
        return require(artMeshSourceSetUvs, "cubism.editor-model.art-mesh-source.set-uvs");
    }

    VerifiedMethodCallSite artMeshSourceSetIndices() {
        return require(artMeshSourceSetIndices, "cubism.editor-model.art-mesh-source.set-indices");
    }

    VerifiedClassCheck editableMeshExtensionClass() {
        return require(editableMeshExtensionClass, "cubism.editor-model.editable-mesh-extension.class");
    }

    VerifiedMethodCallSite editableMeshExtensionOwner() {
        return require(editableMeshExtensionOwner, "cubism.editor-model.editable-mesh-extension.owner");
    }

    VerifiedMethodCallSite editableMeshExtensionLocked() {
        return require(editableMeshExtensionLocked, "cubism.editor-model.editable-mesh-extension.locked");
    }

    VerifiedMethodCallSite editableMeshInitByIndices() {
        return require(editableMeshInitByIndices, "cubism.editor-model.editable-mesh.init-by-indices");
    }

    VerifiedMethodCallSite editableMeshExtensionMesh() {
        return require(editableMeshExtensionMesh, "cubism.editor-model.editable-mesh-extension.mesh");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return require(artMeshFormSetPositions, "cubism.editor-model.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite warpSourceSetRow() {
        return require(warpSourceSetRow, "cubism.editor-model.warp-source.set-row");
    }

    VerifiedMethodCallSite warpSourceSetCol() {
        return require(warpSourceSetCol, "cubism.editor-model.warp-source.set-col");
    }

    VerifiedMethodCallSite warpSourceSetQuadTransform() {
        return require(warpSourceSetQuadTransform, "cubism.editor-model.warp-source.set-quad-transform");
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return require(warpFormSetPositions, "cubism.editor-model.warp-form.set-positions");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return require(rotationFormSetAngle, "cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return require(rotationFormSetOriginX, "cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return require(rotationFormSetOriginY, "cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return require(rotationFormSetScale, "cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return require(rotationFormSetReflectX, "cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return require(rotationFormSetReflectY, "cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite formSetGuid() {
        return require(formSetGuid, "cubism.editor-model.form.set-guid");
    }

    VerifiedMethodCallSite keyformGridSourceImportCubism21() {
        return require(keyformGridSourceImportCubism21, "cubism.editor-model.keyform-grid-source.import-cubism21");
    }

    VerifiedMethodCallSite parameterControllableSourceSetKeyformGridSource() {
        return require(
                parameterControllableSourceSetKeyformGridSource,
                "cubism.editor-model.parameter-controllable-source.set-keyform-grid-source");
    }

    VerifiedClassCheck warpSourceClass() {
        return require(warpSourceClass, "cubism.editor-model.warp-source.class");
    }

    VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid() {
        return require(
                parameterControllableSourceSetTargetDeformerGuid,
                "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid");
    }

    VerifiedClassCheck rotationSourceClass() {
        return require(rotationSourceClass, "cubism.editor-model.rotation-source.class");
    }

    VerifiedMethodCallSite partSourceAddChild() {
        return require(partSourceAddChild, "cubism.editor-model.part-source.add-child");
    }

    VerifiedMethodCallSite appControllerCommandDelete() {
        return require(appControllerCommandDelete, "cubism.editor-model.app-controller.command-delete");
    }

    VerifiedMethodCallSite appControllerCommandDeleteDeformerAndSetParam() {
        return require(
                appControllerCommandDeleteDeformerAndSetParam,
                "cubism.editor-model.app-controller.command-delete-deformer-and-set-param");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return require(modelSourceAllDeformers, "cubism.editor-model.model-source.all-deformers");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return require(modelingDocumentModelSource, "cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return require(modelSourceCurrentInstance, "cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return require(
                parameterControllableSourceLocalName, "cubism.editor-model.parameter-controllable-source.local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return require(
                parameterControllableSourceTargetDeformerSource,
                "cubism.editor-model.parameter-controllable-source.target-deformer-source");
    }

    VerifiedMethodCallSite partSourceParent() {
        return require(partSourceParent, "cubism.editor-model.part-source.parent");
    }

    VerifiedMethodCallSite parameterControllableSourceAllParentDeformers() {
        return require(
                parameterControllableSourceAllParentDeformers,
                "cubism.editor-model.parameter-controllable-source.all-parent-deformers");
    }

    VerifiedMethodCallSite partSourceHandler() {
        return require(partSourceHandler, "cubism.editor-model.part-source.handler");
    }

    VerifiedClassCheck parameterControllableHandlerClass() {
        return require(parameterControllableHandlerClass, "cubism.editor-model.parameter-controllable-handler.class");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return require(
                parameterControllableHandlerCreateUndoForAllEdit,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return require(modelSourceHandler, "cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelHandlerAddSourceUndo() {
        return require(modelHandlerAddSourceUndo, "cubism.editor-model.model-handler.add-source-undo");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return require(parameterControllableSourceId, "cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite artPathSourceKeyforms() {
        return require(artPathSourceKeyforms, "cubism.editor-model.art-path-source.keyforms");
    }

    VerifiedMethodCallSite partSourceKeyforms() {
        return require(partSourceKeyforms, "cubism.editor-model.part-source.keyforms");
    }

    VerifiedMethodCallSite glueSourceKeyforms() {
        return require(glueSourceKeyforms, "cubism.editor-model.glue-source.keyforms");
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return require(artMeshSourceKeyforms, "cubism.editor-model.art-mesh-source.keyforms");
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return require(warpSourceKeyforms, "cubism.editor-model.warp-source.keyforms");
    }

    VerifiedMethodCallSite rotationSourceKeyforms() {
        return require(rotationSourceKeyforms, "cubism.editor-model.rotation-source.keyforms");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return require(modelSourceAllArtMeshes, "cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceAllArtPaths() {
        return require(modelSourceAllArtPaths, "cubism.editor-model.model-source.all-art-paths");
    }

    VerifiedMethodCallSite modelSourceAllGlues() {
        return require(modelSourceAllGlues, "cubism.editor-model.model-source.all-glues");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite partSourceSetId() {
        return require(partSourceSetId, "cubism.editor-model.part-source.set-id");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return require(drawableSourceSetId, "cubism.editor-model.drawable-source.set-id");
    }

    VerifiedMethodCallSite deformerSourceSetId() {
        return require(deformerSourceSetId, "cubism.editor-model.deformer-source.set-id");
    }

    VerifiedMethodCallSite glueSourceSetId() {
        return require(glueSourceSetId, "cubism.editor-model.glue-source.set-id");
    }

    VerifiedMethodCallSite keyformsSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.art-path-source.keyforms" -> artPathSourceKeyforms();
            case "cubism.editor-model.part-source.keyforms" -> partSourceKeyforms();
            case "cubism.editor-model.glue-source.keyforms" -> glueSourceKeyforms();
            case "cubism.editor-model.art-mesh-source.keyforms" -> artMeshSourceKeyforms();
            case "cubism.editor-model.warp-source.keyforms" -> warpSourceKeyforms();
            case "cubism.editor-model.rotation-source.keyforms" -> rotationSourceKeyforms();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported keyforms alias: " + alias,
                        null);
        };
    }

    VerifiedMethodCallSite registeredSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.model-source.parts" -> modelSourceParts();
            case "cubism.editor-model.model-source.all-art-meshes" -> modelSourceAllArtMeshes();
            case "cubism.editor-model.model-source.all-art-paths" -> modelSourceAllArtPaths();
            case "cubism.editor-model.model-source.all-deformers" -> modelSourceAllDeformers();
            case "cubism.editor-model.model-source.all-glues" -> modelSourceAllGlues();
            case "cubism.editor-model.part-source.children" -> partSourceChildren();
            case "cubism.editor-model.texture-manager.model-image-groups" -> textureManagerModelImageGroups();
            case "cubism.editor-model.model-image-group.model-images" -> modelImageGroupModelImages();
            default -> throw resolutionError(alias, "Unsupported registered collection alias: " + alias);
        };
    }

    VerifiedMethodCallSite paletteSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.complete-pack.update-part-palette" -> completePackUpdatePartPalette();
            case "cubism.editor-model.complete-pack.update-deformer-palette" -> completePackUpdateDeformerPalette();
            default -> throw resolutionError(alias, "Unsupported palette refresh alias: " + alias);
        };
    }

    VerifiedMethodCallSite idSetterSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.set-id" -> partSourceSetId();
            case "cubism.editor-model.drawable-source.set-id" -> drawableSourceSetId();
            case "cubism.editor-model.deformer-source.set-id" -> deformerSourceSetId();
            case "cubism.editor-model.glue-source.set-id" -> glueSourceSetId();
            default -> throw resolutionError(alias, "Unsupported object ID setter alias: " + alias);
        };
    }

    @Override
    public void close() {
        bundle.close();
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw resolutionError(alias, "Verified host selector is unavailable in the access plan.");
        }
        return handle;
    }

    private static VerifiedAccessException resolutionError(final String alias, final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }

    VerifiedMethodCallSite partSourceLocalName() {
        return require(partSourceLocalName, "cubism.editor-model.part-source.local-name");
    }

    VerifiedMethodCallSite partSourceSetLocalName() {
        return require(partSourceSetLocalName, "cubism.editor-model.part-source.set-local-name");
    }

    VerifiedMethodCallSite partSourceCreateUndoForBasicSettings() {
        return require(
                partSourceCreateUndoForBasicSettings, "cubism.editor-model.part-source.create-undo-for-basic-settings");
    }

    VerifiedMethodCallSite modelSourceUpdateVisibleLockHierarchy() {
        return require(
                modelSourceUpdateVisibleLockHierarchy,
                "cubism.editor-model.model-source.update-visible-lock-hierarchy");
    }

    VerifiedMethodCallSite parameterSourceName() {
        return require(parameterSourceName, "cubism.editor-model.parameter-source.name");
    }

    VerifiedMethodCallSite parameterSourceSetName() {
        return require(parameterSourceSetName, "cubism.editor-model.parameter-source.set-name");
    }

    VerifiedMethodCallSite completePackUpdateParameterPalette() {
        return require(completePackUpdateParameterPalette, "cubism.editor-model.complete-pack.update-parameter");
    }

    EditorObjectCallSites constructors() {
        return constructors;
    }
}
