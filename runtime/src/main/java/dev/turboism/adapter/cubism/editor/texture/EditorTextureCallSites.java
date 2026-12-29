package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.function.Function;

/**
 * Package-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.texture}.
 *
 * <p>Prebinds verified method, constructor, field, and class-check handles once at construction
 * inside a {@link VerifiedCallSiteBundle}, releasing all bound handles when {@link #close()} is
 * called.</p>
 */
public final class EditorTextureCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private record ActiveScope(VerifiedMemberResolver resolver, EditorTextureCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final VerifiedCallSiteBundle bundle;
    private final VerifiedClassCheck appControllerClass;
    private final VerifiedClassCheck artMeshSourceClass;
    private final VerifiedClassCheck artMeshClass;
    private final VerifiedClassCheck blendClass;
    private final VerifiedClassCheck editableMeshExtensionClass;
    private final VerifiedClassCheck layerEntryClass;
    private final VerifiedClassCheck layerGroupClass;
    private final VerifiedClassCheck layerIdentifierClass;
    private final VerifiedClassCheck layerInputDataClass;
    private final VerifiedClassCheck layerSelectorMapClass;
    private final VerifiedClassCheck layerClass;
    private final VerifiedClassCheck layeredImageClass;
    private final VerifiedClassCheck modelImageFilterEnvClass;
    private final VerifiedClassCheck modelImageGroupClass;
    private final VerifiedClassCheck modelImageClass;
    private final VerifiedClassCheck modelingDocumentClass;
    private final VerifiedClassCheck psdBlendClass;
    private final VerifiedClassCheck psdDocumentClass;
    private final VerifiedClassCheck psdImportProcessClass;
    private final VerifiedClassCheck rectClass;
    private final VerifiedClassCheck textureAtlasClass;
    private final VerifiedClassCheck textureInputExtensionClass;
    private final VerifiedClassCheck textureInputModelImageClass;
    private final VerifiedClassCheck textureInputTextureAtlasRegionClass;
    private final VerifiedClassCheck undoListenerClass;
    private final VerifiedClassCheck textureAtlasEntryClass;
    private final VerifiedConstructorCallSite newCaffineCreate;
    private final VerifiedConstructorCallSite newConstValueConnectorCreate;
    private final VerifiedConstructorCallSite newEmptyFilterCreate;
    private final VerifiedConstructorCallSite newFilterValueCreate;
    private final VerifiedConstructorCallSite newImageResourceCreate;
    private final VerifiedConstructorCallSite newLayerInputDataCreate;
    private final VerifiedConstructorCallSite newLayeredImageWrapperCreate;
    private final VerifiedConstructorCallSite newLayeredImageCreate;
    private final VerifiedConstructorCallSite newLayeredImageFromPsd;
    private final VerifiedConstructorCallSite newModelImageGroupCreate;
    private final VerifiedConstructorCallSite newModelImageGuidCreate;
    private final VerifiedConstructorCallSite newModelImageCreate;
    private final VerifiedConstructorCallSite newTextureAtlasCreate;
    private final VerifiedConstructorCallSite newTextureInputExtensionCreate;
    private final VerifiedConstructorCallSite newTextureInputModelImageCreate;
    private final VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate;
    private final VerifiedConstructorCallSite newTextureUndoLayerInputCreate;
    private final VerifiedConstructorCallSite newTextureUndoRawImageCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveRawImageWrapperCreate;
    private final VerifiedConstructorCallSite newVerifyCollectorCreate;
    private final VerifiedConstructorCallSite newTextureAtlasAffineCreate;
    private final VerifiedConstructorCallSite newTextureAtlasEntryCreate;
    private final VerifiedConstructorCallSite newTextureAtlasUndoCreate;
    private final VerifiedMethodCallSite editorCommandCanvasEditMode;
    private final VerifiedMethodCallSite editorCommandCanvasIsEditing;
    private final VerifiedMethodCallSite appControllerCompletePack;
    private final VerifiedMethodCallSite appControllerCurrentDocument;
    private final VerifiedMethodCallSite artMeshSourceSetTexture;
    private final VerifiedMethodCallSite artMeshSourceSetTextureState;
    private final VerifiedMethodCallSite artMeshSourceSetUvs;
    private final VerifiedMethodCallSite artMeshSourceTexture;
    private final VerifiedMethodCallSite artMeshSourceTextureInputExtension;
    private final VerifiedMethodCallSite artMeshSourceTextureState;
    private final VerifiedMethodCallSite artMeshSourceUvs;
    private final VerifiedMethodCallSite artMeshSource;
    private final VerifiedMethodCallSite blendPsdValue;
    private final VerifiedMethodCallSite cachedImageParamDefault;
    private final VerifiedMethodCallSite cachedImageTexture;
    private final VerifiedMethodCallSite completePackRepaintCanvas;
    private final VerifiedMethodCallSite completePackUpdatePartPalette;
    private final VerifiedMethodCallSite completePackUpdateProject;
    private final VerifiedMethodCallSite editableMeshExtensionLocked;
    private final VerifiedMethodCallSite editableMeshExtensionOwner;
    private final VerifiedMethodCallSite filterInstanceSetInput;
    private final VerifiedMethodCallSite filterSetAddFilter;
    private final VerifiedMethodCallSite filterSetConnectEnvOutput;
    private final VerifiedMethodCallSite filterSetVerify;
    private final VerifiedMethodCallSite filterValueId;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite idValue;
    private final VerifiedMethodCallSite imageResourceHeight;
    private final VerifiedMethodCallSite imageResourceImage;
    private final VerifiedMethodCallSite imageResourceWidth;
    private final VerifiedMethodCallSite layerEntryBlend;
    private final VerifiedMethodCallSite layerEntryClipping;
    private final VerifiedMethodCallSite layerEntryGuid;
    private final VerifiedMethodCallSite layerEntryName;
    private final VerifiedMethodCallSite layerEntryOpacity;
    private final VerifiedMethodCallSite layerEntryTransparencyShapes;
    private final VerifiedMethodCallSite layerEntryVisible;
    private final VerifiedMethodCallSite layerGroupChildren;
    private final VerifiedMethodCallSite layerGroupLayerIdentifier;
    private final VerifiedMethodCallSite layerIdentifierId;
    private final VerifiedMethodCallSite layerInputDataAffine;
    private final VerifiedMethodCallSite layerInputDataClippingOnTexturePx;
    private final VerifiedMethodCallSite layerInputDataLayer;
    private final VerifiedMethodCallSite layerSelectorMapGet;
    private final VerifiedMethodCallSite layerSelectorMapImageToLayerInput;
    private final VerifiedMethodCallSite layerBounds;
    private final VerifiedMethodCallSite layerLayerIdentifier;
    private final VerifiedMethodCallSite layeredImageWrapperImage;
    private final VerifiedMethodCallSite layeredImageWrapperImportTime;
    private final VerifiedMethodCallSite layeredImageWrapperModifiedTime;
    private final VerifiedMethodCallSite layeredImageWrapperReplaced;
    private final VerifiedMethodCallSite layeredImageChildren;
    private final VerifiedMethodCallSite layeredImageGuid;
    private final VerifiedMethodCallSite layeredImageHeight;
    private final VerifiedMethodCallSite layeredImageName;
    private final VerifiedMethodCallSite layeredImagePsdDoc;
    private final VerifiedMethodCallSite layeredImagePsdFile;
    private final VerifiedMethodCallSite layeredImageSavePsd;
    private final VerifiedMethodCallSite layeredImageWidth;
    private final VerifiedMethodCallSite modelImageFilterEnvCurrentImageGuid;
    private final VerifiedMethodCallSite modelImageFilterEnvHasCurrentImageGuid;
    private final VerifiedMethodCallSite modelImageFilterEnvHasLayerInputData;
    private final VerifiedMethodCallSite modelImageFilterEnvLayerInputData;
    private final VerifiedMethodCallSite modelImageFilterEnvOutputImage;
    private final VerifiedMethodCallSite modelImageFilterEnvOutputTransform;
    private final VerifiedMethodCallSite modelImageFilterEnvSetCurrentImageGuid;
    private final VerifiedMethodCallSite modelImageGroupAddLinkedLayeredImage;
    private final VerifiedMethodCallSite modelImageGroupGroupName;
    private final VerifiedMethodCallSite modelImageGroupLinkedRawImageGuids;
    private final VerifiedMethodCallSite modelImageGroupMemo;
    private final VerifiedMethodCallSite modelImageGroupModelImages;
    private final VerifiedMethodCallSite modelImageCurrentLayerInputData;
    private final VerifiedMethodCallSite modelImageGuid;
    private final VerifiedMethodCallSite modelImageHeight;
    private final VerifiedMethodCallSite modelImageInputFilter;
    private final VerifiedMethodCallSite modelImageInputFilterEnv;
    private final VerifiedMethodCallSite modelImageLinkedRawImageGuids;
    private final VerifiedMethodCallSite modelImageMemo;
    private final VerifiedMethodCallSite modelImageName;
    private final VerifiedMethodCallSite modelImageReset;
    private final VerifiedMethodCallSite modelImageSetMemo;
    private final VerifiedMethodCallSite modelImageWidth;
    private final VerifiedMethodCallSite modelSourceAllArtMeshes;
    private final VerifiedMethodCallSite modelSourceCurrentInstance;
    private final VerifiedMethodCallSite modelSourceGuid;
    private final VerifiedMethodCallSite modelSourceTextureManager;
    private final VerifiedMethodCallSite modelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelAllArtMeshes;
    private final VerifiedMethodCallSite modelingDocumentModelSource;
    private final VerifiedMethodCallSite parameterControllableSourceAllParentDeformers;
    private final VerifiedMethodCallSite parameterControllableSourceExtensions;
    private final VerifiedMethodCallSite parameterControllableSourceId;
    private final VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy;
    private final VerifiedMethodCallSite psdBlendKey;
    private final VerifiedMethodCallSite psdDocumentParseFile;
    private final VerifiedMethodCallSite psdImportProcessReplace;
    private final VerifiedMethodCallSite psdRawImageExport;
    private final VerifiedMethodCallSite rectHeight;
    private final VerifiedMethodCallSite rectWidth;
    private final VerifiedMethodCallSite rectX;
    private final VerifiedMethodCallSite rectY;
    private final VerifiedMethodCallSite textureAtlasGuid;
    private final VerifiedMethodCallSite textureAtlasAtlasVersion;
    private final VerifiedMethodCallSite textureAtlasCachedAtlasImage;
    private final VerifiedMethodCallSite textureAtlasGuid_method;
    private final VerifiedMethodCallSite textureAtlasHeight;
    private final VerifiedMethodCallSite textureAtlasLockCachedAtlasImage;
    private final VerifiedMethodCallSite textureAtlasModelImages;
    private final VerifiedMethodCallSite textureAtlasName;
    private final VerifiedMethodCallSite textureAtlasWidth;
    private final VerifiedMethodCallSite textureHandlerAddModelImageGroup;
    private final VerifiedMethodCallSite textureHandlerAddTextureAtlas;
    private final VerifiedMethodCallSite textureHandlerGenerateRawImagesFromAtlas;
    private final VerifiedMethodCallSite textureHandlerRemoveModelImage;
    private final VerifiedMethodCallSite textureHandlerRemoveRawImage;
    private final VerifiedMethodCallSite textureHandlerRemoveTextureAtlas;
    private final VerifiedMethodCallSite textureInputExtensionAddInput;
    private final VerifiedMethodCallSite textureInputExtensionCurrentInput;
    private final VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData;
    private final VerifiedMethodCallSite textureInputExtensionInputs;
    private final VerifiedMethodCallSite textureInputExtensionModelImageInput;
    private final VerifiedMethodCallSite textureInputExtensionRemoveInput;
    private final VerifiedMethodCallSite textureInputExtensionSetCurrentInput;
    private final VerifiedMethodCallSite textureInputExtensionTextureAtlasInput;
    private final VerifiedMethodCallSite textureInputExtensionTextureInputs;
    private final VerifiedMethodCallSite textureInputExtensionUpdateArtMeshSourceUvs;
    private final VerifiedMethodCallSite textureInputModelImageCachedImage;
    private final VerifiedMethodCallSite textureInputModelImageModelImage;
    private final VerifiedMethodCallSite textureInputModelImageModelImageGuid;
    private final VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid;
    private final VerifiedMethodCallSite textureInputCachedImage;
    private final VerifiedMethodCallSite textureManagerAllModelImages;
    private final VerifiedMethodCallSite textureManagerArtMeshUsableModelImageGroups;
    private final VerifiedMethodCallSite textureManagerChangeInputToAtlas;
    private final VerifiedMethodCallSite textureManagerChangeInputToModelImage;
    private final VerifiedMethodCallSite textureManagerHandler;
    private final VerifiedMethodCallSite textureManagerIsModelImageMode;
    private final VerifiedMethodCallSite textureManagerModelImageGroups;
    private final VerifiedMethodCallSite textureManagerPreviewReductionRatio;
    private final VerifiedMethodCallSite textureManagerRawImages;
    private final VerifiedMethodCallSite textureManagerSetPreviewReductionRatio;
    private final VerifiedMethodCallSite textureManagerTextureAtlases;
    private final VerifiedMethodCallSite textureUndoForceRedo;
    private final VerifiedMethodCallSite textureUndoUndo;
    private final VerifiedMethodCallSite textureWrite;
    private final VerifiedMethodCallSite undoAdd;
    private final VerifiedMethodCallSite undoAddListener;
    private final VerifiedMethodCallSite undoExecuteUndo;
    private final VerifiedMethodCallSite undoGroupUndo;
    private final VerifiedMethodCallSite uuUndoLocalSimpleCreate;
    private final VerifiedMethodCallSite textureAtlasAffineTranslate;
    private final VerifiedMethodCallSite textureAtlasAtlasEntries;
    private final VerifiedMethodCallSite textureAtlasEntryImage;
    private final VerifiedMethodCallSite textureAtlasEntryTransform;
    private final VerifiedMethodCallSite textureAtlasImageGuid;
    private final VerifiedMethodCallSite textureAtlasTextureInputRelinkRebuild;
    private final VerifiedMethodCallSite textureAtlasTextureManagerChangeInputToAtlas;
    private final VerifiedMethodCallSite textureAtlasTextureManagerReinitInput;
    private final VerifiedMethodCallSite textureAtlasUndoForceRedo;
    private final VerifiedMethodCallSite textureWrite_method;
    private final VerifiedFieldHandle cachedImageParamCompanion;
    private final VerifiedFieldHandle imageColorTypeIntArgb;
    private final VerifiedFieldHandle imageResourceByteDataBytes;
    private final VerifiedFieldHandle imageResourceLoadedBytes;
    private final VerifiedFieldHandle imageResourceLoadedCount;
    private final VerifiedFieldHandle modelImageFilterEnvCompanion;
    private final VerifiedFieldHandle psdDocumentCompanion;
    private final VerifiedFieldHandle psdImportProcessInstance;
    private final VerifiedFieldHandle textureStateModelImage;
    private final VerifiedFieldHandle textureStateTextureAtlas;
    private final VerifiedFieldHandle uuUndoInstance;
    private final VerifiedFieldHandle textureAtlasTextureInputRelinkHelperInstance;
    private final VerifiedMethodCallSite appControllerInstanceStatic;
    private final VerifiedMethodCallSite modelSourceVerifyStatic;
    private final VerifiedMethodCallSite psdProgressDefaultStatic;

    private EditorTextureCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.appControllerClass = bundle.bindClassOptional("cubism.editor-model.app-controller.class");
        this.artMeshSourceClass = bundle.bindClassOptional("cubism.editor-model.art-mesh-source.class");
        this.artMeshClass = bundle.bindClassOptional("cubism.editor-model.art-mesh.class");
        this.blendClass = bundle.bindClassOptional("cubism.editor-model.blend.class");
        this.editableMeshExtensionClass = bundle.bindClassOptional("cubism.editor-model.editable-mesh-extension.class");
        this.layerEntryClass = bundle.bindClassOptional("cubism.editor-model.layer-entry.class");
        this.layerGroupClass = bundle.bindClassOptional("cubism.editor-model.layer-group.class");
        this.layerIdentifierClass = bundle.bindClassOptional("cubism.editor-model.layer-identifier.class");
        this.layerInputDataClass = bundle.bindClassOptional("cubism.editor-model.layer-input-data.class");
        this.layerSelectorMapClass = bundle.bindClassOptional("cubism.editor-model.layer-selector-map.class");
        this.layerClass = bundle.bindClassOptional("cubism.editor-model.layer.class");
        this.layeredImageClass = bundle.bindClassOptional("cubism.editor-model.layered-image.class");
        this.modelImageFilterEnvClass = bundle.bindClassOptional("cubism.editor-model.model-image-filter-env.class");
        this.modelImageGroupClass = bundle.bindClassOptional("cubism.editor-model.model-image-group.class");
        this.modelImageClass = bundle.bindClassOptional("cubism.editor-model.model-image.class");
        this.modelingDocumentClass = bundle.bindClassOptional("cubism.editor-model.modeling-document.class");
        this.psdBlendClass = bundle.bindClassOptional("cubism.editor-model.psd-blend.class");
        this.psdDocumentClass = bundle.bindClassOptional("cubism.editor-model.psd-document.class");
        this.psdImportProcessClass = bundle.bindClassOptional("cubism.editor-model.psd-import-process.class");
        this.rectClass = bundle.bindClassOptional("cubism.editor-model.rect.class");
        this.textureAtlasClass = bundle.bindClassOptional("cubism.editor-model.texture-atlas.class");
        this.textureInputExtensionClass = bundle.bindClassOptional("cubism.editor-model.texture-input-extension.class");
        this.textureInputModelImageClass =
                bundle.bindClassOptional("cubism.editor-model.texture-input-model-image.class");
        this.textureInputTextureAtlasRegionClass =
                bundle.bindClassOptional("cubism.editor-model.texture-input-texture-atlas-region.class");
        this.undoListenerClass = bundle.bindClassOptional("cubism.editor-model.undo-listener.class");
        this.textureAtlasEntryClass = bundle.bindClassOptional("cubism.texture-atlas.entry.class");
        this.newCaffineCreate = bundle.bindConstructorOptional("cubism.editor-model.caffine.create");
        this.newConstValueConnectorCreate =
                bundle.bindConstructorOptional("cubism.editor-model.const-value-connector.create");
        this.newEmptyFilterCreate = bundle.bindConstructorOptional("cubism.editor-model.empty-filter.create");
        this.newFilterValueCreate = bundle.bindConstructorOptional("cubism.editor-model.filter-value.create");
        this.newImageResourceCreate = bundle.bindConstructorOptional("cubism.editor-model.image-resource.create");
        this.newLayerInputDataCreate = bundle.bindConstructorOptional("cubism.editor-model.layer-input-data.create");
        this.newLayeredImageWrapperCreate =
                bundle.bindConstructorOptional("cubism.editor-model.layered-image-wrapper.create");
        this.newLayeredImageCreate = bundle.bindConstructorOptional("cubism.editor-model.layered-image.create");
        this.newLayeredImageFromPsd = bundle.bindConstructorOptional("cubism.editor-model.layered-image.from-psd");
        this.newModelImageGroupCreate = bundle.bindConstructorOptional("cubism.editor-model.model-image-group.create");
        this.newModelImageGuidCreate = bundle.bindConstructorOptional("cubism.editor-model.model-image-guid.create");
        this.newModelImageCreate = bundle.bindConstructorOptional("cubism.editor-model.model-image.create");
        this.newTextureAtlasCreate = bundle.bindConstructorOptional("cubism.editor-model.texture-atlas.create");
        this.newTextureInputExtensionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-extension.create");
        this.newTextureInputModelImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-model-image.create");
        this.newTextureInputTextureAtlasRegionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-texture-atlas-region.create");
        this.newTextureUndoLayerInputCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-undo.layer-input.create");
        this.newTextureUndoRawImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-undo.raw-image.create");
        this.newUndoAddRemoveExtensionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-extension.create");
        this.newUndoAddRemoveModelImageGroupCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-model-image-group.create");
        this.newUndoAddRemoveModelImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-model-image.create");
        this.newUndoAddRemoveRawImageWrapperCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-raw-image-wrapper.create");
        this.newVerifyCollectorCreate = bundle.bindConstructorOptional("cubism.editor-model.verify-collector.create");
        this.newTextureAtlasAffineCreate = bundle.bindConstructorOptional("cubism.texture-atlas.affine.create");
        this.newTextureAtlasEntryCreate = bundle.bindConstructorOptional("cubism.texture-atlas.entry.create");
        this.newTextureAtlasUndoCreate = bundle.bindConstructorOptional("cubism.texture-atlas.undo.create");
        this.editorCommandCanvasEditMode = bundle.bindOptional("cubism.editor-command.canvas.edit-mode");
        this.editorCommandCanvasIsEditing = bundle.bindOptional("cubism.editor-command.canvas.is-editing");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.artMeshSourceSetTexture = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-texture");
        this.artMeshSourceSetTextureState =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-texture-state");
        this.artMeshSourceSetUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-uvs");
        this.artMeshSourceTexture = bundle.bindOptional("cubism.editor-model.art-mesh-source.texture");
        this.artMeshSourceTextureInputExtension =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.texture-input-extension");
        this.artMeshSourceTextureState = bundle.bindOptional("cubism.editor-model.art-mesh-source.texture-state");
        this.artMeshSourceUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.uvs");
        this.artMeshSource = bundle.bindOptional("cubism.editor-model.art-mesh.source");
        this.blendPsdValue = bundle.bindOptional("cubism.editor-model.blend.psd-value");
        this.cachedImageParamDefault = bundle.bindOptional("cubism.editor-model.cached-image-param.default");
        this.cachedImageTexture = bundle.bindOptional("cubism.editor-model.cached-image.texture");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.completePackUpdateProject = bundle.bindOptional("cubism.editor-model.complete-pack.update-project");
        this.editableMeshExtensionLocked = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.locked");
        this.editableMeshExtensionOwner = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.owner");
        this.filterInstanceSetInput = bundle.bindOptional("cubism.editor-model.filter-instance.set-input");
        this.filterSetAddFilter = bundle.bindOptional("cubism.editor-model.filter-set.add-filter");
        this.filterSetConnectEnvOutput = bundle.bindOptional("cubism.editor-model.filter-set.connect-env-output");
        this.filterSetVerify = bundle.bindOptional("cubism.editor-model.filter-set.verify");
        this.filterValueId = bundle.bindOptional("cubism.editor-model.filter-value.id");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.imageResourceHeight = bundle.bindOptional("cubism.editor-model.image-resource.height");
        this.imageResourceImage = bundle.bindOptional("cubism.editor-model.image-resource.image");
        this.imageResourceWidth = bundle.bindOptional("cubism.editor-model.image-resource.width");
        this.layerEntryBlend = bundle.bindOptional("cubism.editor-model.layer-entry.blend");
        this.layerEntryClipping = bundle.bindOptional("cubism.editor-model.layer-entry.clipping");
        this.layerEntryGuid = bundle.bindOptional("cubism.editor-model.layer-entry.guid");
        this.layerEntryName = bundle.bindOptional("cubism.editor-model.layer-entry.name");
        this.layerEntryOpacity = bundle.bindOptional("cubism.editor-model.layer-entry.opacity");
        this.layerEntryTransparencyShapes = bundle.bindOptional("cubism.editor-model.layer-entry.transparency-shapes");
        this.layerEntryVisible = bundle.bindOptional("cubism.editor-model.layer-entry.visible");
        this.layerGroupChildren = bundle.bindOptional("cubism.editor-model.layer-group.children");
        this.layerGroupLayerIdentifier = bundle.bindOptional("cubism.editor-model.layer-group.layer-identifier");
        this.layerIdentifierId = bundle.bindOptional("cubism.editor-model.layer-identifier.id");
        this.layerInputDataAffine = bundle.bindOptional("cubism.editor-model.layer-input-data.affine");
        this.layerInputDataClippingOnTexturePx =
                bundle.bindOptional("cubism.editor-model.layer-input-data.clipping-on-texture-px");
        this.layerInputDataLayer = bundle.bindOptional("cubism.editor-model.layer-input-data.layer");
        this.layerSelectorMapGet = bundle.bindOptional("cubism.editor-model.layer-selector-map.get");
        this.layerSelectorMapImageToLayerInput =
                bundle.bindOptional("cubism.editor-model.layer-selector-map.image-to-layer-input");
        this.layerBounds = bundle.bindOptional("cubism.editor-model.layer.bounds");
        this.layerLayerIdentifier = bundle.bindOptional("cubism.editor-model.layer.layer-identifier");
        this.layeredImageWrapperImage = bundle.bindOptional("cubism.editor-model.layered-image-wrapper.image");
        this.layeredImageWrapperImportTime =
                bundle.bindOptional("cubism.editor-model.layered-image-wrapper.import-time");
        this.layeredImageWrapperModifiedTime =
                bundle.bindOptional("cubism.editor-model.layered-image-wrapper.modified-time");
        this.layeredImageWrapperReplaced = bundle.bindOptional("cubism.editor-model.layered-image-wrapper.replaced");
        this.layeredImageChildren = bundle.bindOptional("cubism.editor-model.layered-image.children");
        this.layeredImageGuid = bundle.bindOptional("cubism.editor-model.layered-image.guid");
        this.layeredImageHeight = bundle.bindOptional("cubism.editor-model.layered-image.height");
        this.layeredImageName = bundle.bindOptional("cubism.editor-model.layered-image.name");
        this.layeredImagePsdDoc = bundle.bindOptional("cubism.editor-model.layered-image.psd-doc");
        this.layeredImagePsdFile = bundle.bindOptional("cubism.editor-model.layered-image.psd-file");
        this.layeredImageSavePsd = bundle.bindOptional("cubism.editor-model.layered-image.save-psd");
        this.layeredImageWidth = bundle.bindOptional("cubism.editor-model.layered-image.width");
        this.modelImageFilterEnvCurrentImageGuid =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.current-image-guid");
        this.modelImageFilterEnvHasCurrentImageGuid =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.has-current-image-guid");
        this.modelImageFilterEnvHasLayerInputData =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.has-layer-input-data");
        this.modelImageFilterEnvLayerInputData =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.layer-input-data");
        this.modelImageFilterEnvOutputImage =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.output-image");
        this.modelImageFilterEnvOutputTransform =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.output-transform");
        this.modelImageFilterEnvSetCurrentImageGuid =
                bundle.bindOptional("cubism.editor-model.model-image-filter-env.set-current-image-guid");
        this.modelImageGroupAddLinkedLayeredImage =
                bundle.bindOptional("cubism.editor-model.model-image-group.add-linked-layered-image");
        this.modelImageGroupGroupName = bundle.bindOptional("cubism.editor-model.model-image-group.group-name");
        this.modelImageGroupLinkedRawImageGuids =
                bundle.bindOptional("cubism.editor-model.model-image-group.linked-raw-image-guids");
        this.modelImageGroupMemo = bundle.bindOptional("cubism.editor-model.model-image-group.memo");
        this.modelImageGroupModelImages = bundle.bindOptional("cubism.editor-model.model-image-group.model-images");
        this.modelImageCurrentLayerInputData =
                bundle.bindOptional("cubism.editor-model.model-image.current-layer-input-data");
        this.modelImageGuid = bundle.bindOptional("cubism.editor-model.model-image.guid");
        this.modelImageHeight = bundle.bindOptional("cubism.editor-model.model-image.height");
        this.modelImageInputFilter = bundle.bindOptional("cubism.editor-model.model-image.input-filter");
        this.modelImageInputFilterEnv = bundle.bindOptional("cubism.editor-model.model-image.input-filter-env");
        this.modelImageLinkedRawImageGuids =
                bundle.bindOptional("cubism.editor-model.model-image.linked-raw-image-guids");
        this.modelImageMemo = bundle.bindOptional("cubism.editor-model.model-image.memo");
        this.modelImageName = bundle.bindOptional("cubism.editor-model.model-image.name");
        this.modelImageReset = bundle.bindOptional("cubism.editor-model.model-image.reset");
        this.modelImageSetMemo = bundle.bindOptional("cubism.editor-model.model-image.set-memo");
        this.modelImageWidth = bundle.bindOptional("cubism.editor-model.model-image.width");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceCurrentInstance = bundle.bindOptional("cubism.editor-model.model-source.current-instance");
        this.modelSourceGuid = bundle.bindOptional("cubism.editor-model.model-source.guid");
        this.modelSourceTextureManager = bundle.bindOptional("cubism.editor-model.model-source.texture-manager");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.modelAllArtMeshes = bundle.bindOptional("cubism.editor-model.model.all-art-meshes");
        this.modelingDocumentModelSource = bundle.bindOptional("cubism.editor-model.modeling-document.model-source");
        this.parameterControllableSourceAllParentDeformers =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.all-parent-deformers");
        this.parameterControllableSourceExtensions =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extensions");
        this.parameterControllableSourceId =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id");
        this.parameterControllableSourceLockedInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
        this.psdBlendKey = bundle.bindOptional("cubism.editor-model.psd-blend.key");
        this.psdDocumentParseFile = bundle.bindOptional("cubism.editor-model.psd-document.parse-file");
        this.psdImportProcessReplace = bundle.bindOptional("cubism.editor-model.psd-import-process.replace");
        this.psdRawImageExport = bundle.bindOptional("cubism.editor-model.psd.raw-image.export");
        this.rectHeight = bundle.bindOptional("cubism.editor-model.rect.height");
        this.rectWidth = bundle.bindOptional("cubism.editor-model.rect.width");
        this.rectX = bundle.bindOptional("cubism.editor-model.rect.x");
        this.rectY = bundle.bindOptional("cubism.editor-model.rect.y");
        this.textureAtlasGuid = bundle.bindOptional("cubism.editor-model.texture-atlas-guid");
        this.textureAtlasAtlasVersion = bundle.bindOptional("cubism.editor-model.texture-atlas.atlas-version");
        this.textureAtlasCachedAtlasImage = bundle.bindOptional("cubism.editor-model.texture-atlas.cached-atlas-image");
        this.textureAtlasGuid_method = bundle.bindOptional("cubism.editor-model.texture-atlas.guid");
        this.textureAtlasHeight = bundle.bindOptional("cubism.editor-model.texture-atlas.height");
        this.textureAtlasLockCachedAtlasImage =
                bundle.bindOptional("cubism.editor-model.texture-atlas.lock-cached-atlas-image");
        this.textureAtlasModelImages = bundle.bindOptional("cubism.editor-model.texture-atlas.model-images");
        this.textureAtlasName = bundle.bindOptional("cubism.editor-model.texture-atlas.name");
        this.textureAtlasWidth = bundle.bindOptional("cubism.editor-model.texture-atlas.width");
        this.textureHandlerAddModelImageGroup =
                bundle.bindOptional("cubism.editor-model.texture-handler.add-model-image-group");
        this.textureHandlerAddTextureAtlas =
                bundle.bindOptional("cubism.editor-model.texture-handler.add-texture-atlas");
        this.textureHandlerGenerateRawImagesFromAtlas =
                bundle.bindOptional("cubism.editor-model.texture-handler.generate-raw-images-from-atlas");
        this.textureHandlerRemoveModelImage =
                bundle.bindOptional("cubism.editor-model.texture-handler.remove-model-image");
        this.textureHandlerRemoveRawImage = bundle.bindOptional("cubism.editor-model.texture-handler.remove-raw-image");
        this.textureHandlerRemoveTextureAtlas =
                bundle.bindOptional("cubism.editor-model.texture-handler.remove-texture-atlas");
        this.textureInputExtensionAddInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.add-input");
        this.textureInputExtensionCurrentInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.current-input");
        this.textureInputExtensionCurrentTextureInputData =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.current-texture-input-data");
        this.textureInputExtensionInputs = bundle.bindOptional("cubism.editor-model.texture-input-extension.inputs");
        this.textureInputExtensionModelImageInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.model-image-input");
        this.textureInputExtensionRemoveInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.remove-input");
        this.textureInputExtensionSetCurrentInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.set-current-input");
        this.textureInputExtensionTextureAtlasInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.texture-atlas-input");
        this.textureInputExtensionTextureInputs =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.texture-inputs");
        this.textureInputExtensionUpdateArtMeshSourceUvs =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs");
        this.textureInputModelImageCachedImage =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.cached-image");
        this.textureInputModelImageModelImage =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.model-image");
        this.textureInputModelImageModelImageGuid =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.model-image-guid");
        this.textureInputTextureAtlasRegionTextureAtlasGuid =
                bundle.bindOptional("cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
        this.textureInputCachedImage = bundle.bindOptional("cubism.editor-model.texture-input.cached-image");
        this.textureManagerAllModelImages = bundle.bindOptional("cubism.editor-model.texture-manager.all-model-images");
        this.textureManagerArtMeshUsableModelImageGroups =
                bundle.bindOptional("cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups");
        this.textureManagerChangeInputToAtlas =
                bundle.bindOptional("cubism.editor-model.texture-manager.change-input-to-atlas");
        this.textureManagerChangeInputToModelImage =
                bundle.bindOptional("cubism.editor-model.texture-manager.change-input-to-model-image");
        this.textureManagerHandler = bundle.bindOptional("cubism.editor-model.texture-manager.handler");
        this.textureManagerIsModelImageMode =
                bundle.bindOptional("cubism.editor-model.texture-manager.is-model-image-mode");
        this.textureManagerModelImageGroups =
                bundle.bindOptional("cubism.editor-model.texture-manager.model-image-groups");
        this.textureManagerPreviewReductionRatio =
                bundle.bindOptional("cubism.editor-model.texture-manager.preview-reduction-ratio");
        this.textureManagerRawImages = bundle.bindOptional("cubism.editor-model.texture-manager.raw-images");
        this.textureManagerSetPreviewReductionRatio =
                bundle.bindOptional("cubism.editor-model.texture-manager.set-preview-reduction-ratio");
        this.textureManagerTextureAtlases = bundle.bindOptional("cubism.editor-model.texture-manager.texture-atlases");
        this.textureUndoForceRedo = bundle.bindOptional("cubism.editor-model.texture-undo.force-redo");
        this.textureUndoUndo = bundle.bindOptional("cubism.editor-model.texture-undo.undo");
        this.textureWrite = bundle.bindOptional("cubism.editor-model.texture.write");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.undoExecuteUndo = bundle.bindOptional("cubism.editor-model.undo.execute-undo");
        this.undoGroupUndo = bundle.bindOptional("cubism.editor-model.undo.group-undo");
        this.uuUndoLocalSimpleCreate = bundle.bindOptional("cubism.editor-model.uu-undo.local-simple-create");
        this.textureAtlasAffineTranslate = bundle.bindOptional("cubism.texture-atlas.affine.translate");
        this.textureAtlasAtlasEntries = bundle.bindOptional("cubism.texture-atlas.atlas.entries");
        this.textureAtlasEntryImage = bundle.bindOptional("cubism.texture-atlas.entry.image");
        this.textureAtlasEntryTransform = bundle.bindOptional("cubism.texture-atlas.entry.transform");
        this.textureAtlasImageGuid = bundle.bindOptional("cubism.texture-atlas.image.guid");
        this.textureAtlasTextureInputRelinkRebuild =
                bundle.bindOptional("cubism.texture-atlas.texture-input-relink.rebuild");
        this.textureAtlasTextureManagerChangeInputToAtlas =
                bundle.bindOptional("cubism.texture-atlas.texture-manager.change-input-to-atlas");
        this.textureAtlasTextureManagerReinitInput =
                bundle.bindOptional("cubism.texture-atlas.texture-manager.reinit-input");
        this.textureAtlasUndoForceRedo = bundle.bindOptional("cubism.texture-atlas.undo.force-redo");
        this.textureWrite_method = bundle.bindOptional("cubism.texture.write");
        this.cachedImageParamCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.cached-image-param.companion");
        this.imageColorTypeIntArgb = bundle.bindStaticFieldOptional("cubism.editor-model.image-color-type.int-argb");
        this.imageResourceByteDataBytes =
                bundle.bindStaticFieldOptional("cubism.editor-model.image-resource.byte-data-bytes");
        this.imageResourceLoadedBytes =
                bundle.bindStaticFieldOptional("cubism.editor-model.image-resource.loaded-bytes");
        this.imageResourceLoadedCount =
                bundle.bindStaticFieldOptional("cubism.editor-model.image-resource.loaded-count");
        this.modelImageFilterEnvCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.model-image-filter-env.companion");
        this.psdDocumentCompanion = bundle.bindStaticFieldOptional("cubism.editor-model.psd-document.companion");
        this.psdImportProcessInstance =
                bundle.bindStaticFieldOptional("cubism.editor-model.psd-import-process.instance");
        this.textureStateModelImage = bundle.bindStaticFieldOptional("cubism.editor-model.texture-state.model-image");
        this.textureStateTextureAtlas =
                bundle.bindStaticFieldOptional("cubism.editor-model.texture-state.texture-atlas");
        this.uuUndoInstance = bundle.bindStaticFieldOptional("cubism.editor-model.uu-undo.instance");
        this.textureAtlasTextureInputRelinkHelperInstance =
                bundle.bindStaticFieldOptional("cubism.texture-atlas.texture-input-relink.helper-instance");
        this.appControllerInstanceStatic = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.modelSourceVerifyStatic = bundle.bindStaticOptional("cubism.editor-model.model-source.verify");
        this.psdProgressDefaultStatic = bundle.bindStaticOptional("cubism.editor-model.psd-progress.default");
    }

    /**
     * Opens a new texture call-site bundle for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site bundle
     */
    public static EditorTextureCallSites open(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, EditorTextureCallSites::new);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final EditorTextureCallSites handles,
            final Function<EditorTextureCallSites, T> action) {
        final ActiveScope previous = ACTIVE_SCOPE.get();
        ACTIVE_SCOPE.set(new ActiveScope(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                ACTIVE_SCOPE.remove();
            } else {
                ACTIVE_SCOPE.set(previous);
            }
        }
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<EditorTextureCallSites, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (EditorTextureCallSites transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    boolean isClosed() {
        return bundle.isClosed();
    }

    @Override
    public void close() {
        bundle.close();
    }

    VerifiedClassCheck appControllerClass() {
        return require(appControllerClass, "cubism.editor-model.app-controller.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return require(artMeshSourceClass, "cubism.editor-model.art-mesh-source.class");
    }

    VerifiedClassCheck artMeshClass() {
        return require(artMeshClass, "cubism.editor-model.art-mesh.class");
    }

    VerifiedClassCheck blendClass() {
        return require(blendClass, "cubism.editor-model.blend.class");
    }

    VerifiedClassCheck editableMeshExtensionClass() {
        return require(editableMeshExtensionClass, "cubism.editor-model.editable-mesh-extension.class");
    }

    VerifiedClassCheck layerEntryClass() {
        return require(layerEntryClass, "cubism.editor-model.layer-entry.class");
    }

    VerifiedClassCheck layerGroupClass() {
        return require(layerGroupClass, "cubism.editor-model.layer-group.class");
    }

    VerifiedClassCheck layerIdentifierClass() {
        return require(layerIdentifierClass, "cubism.editor-model.layer-identifier.class");
    }

    VerifiedClassCheck layerInputDataClass() {
        return require(layerInputDataClass, "cubism.editor-model.layer-input-data.class");
    }

    VerifiedClassCheck layerSelectorMapClass() {
        return require(layerSelectorMapClass, "cubism.editor-model.layer-selector-map.class");
    }

    VerifiedClassCheck layerClass() {
        return require(layerClass, "cubism.editor-model.layer.class");
    }

    VerifiedClassCheck layeredImageClass() {
        return require(layeredImageClass, "cubism.editor-model.layered-image.class");
    }

    VerifiedClassCheck modelImageFilterEnvClass() {
        return require(modelImageFilterEnvClass, "cubism.editor-model.model-image-filter-env.class");
    }

    VerifiedClassCheck modelImageGroupClass() {
        return require(modelImageGroupClass, "cubism.editor-model.model-image-group.class");
    }

    VerifiedClassCheck modelImageClass() {
        return require(modelImageClass, "cubism.editor-model.model-image.class");
    }

    VerifiedClassCheck modelingDocumentClass() {
        return require(modelingDocumentClass, "cubism.editor-model.modeling-document.class");
    }

    VerifiedClassCheck psdBlendClass() {
        return require(psdBlendClass, "cubism.editor-model.psd-blend.class");
    }

    VerifiedClassCheck psdDocumentClass() {
        return require(psdDocumentClass, "cubism.editor-model.psd-document.class");
    }

    VerifiedClassCheck psdImportProcessClass() {
        return require(psdImportProcessClass, "cubism.editor-model.psd-import-process.class");
    }

    VerifiedClassCheck rectClass() {
        return require(rectClass, "cubism.editor-model.rect.class");
    }

    VerifiedClassCheck textureAtlasClass() {
        return require(textureAtlasClass, "cubism.editor-model.texture-atlas.class");
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return require(textureInputExtensionClass, "cubism.editor-model.texture-input-extension.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return require(textureInputModelImageClass, "cubism.editor-model.texture-input-model-image.class");
    }

    VerifiedClassCheck textureInputTextureAtlasRegionClass() {
        return require(
                textureInputTextureAtlasRegionClass, "cubism.editor-model.texture-input-texture-atlas-region.class");
    }

    VerifiedClassCheck undoListenerClass() {
        return require(undoListenerClass, "cubism.editor-model.undo-listener.class");
    }

    VerifiedClassCheck textureAtlasEntryClass() {
        return require(textureAtlasEntryClass, "cubism.texture-atlas.entry.class");
    }

    VerifiedConstructorCallSite newCaffineCreate() {
        return require(newCaffineCreate, "cubism.editor-model.caffine.create");
    }

    VerifiedConstructorCallSite newConstValueConnectorCreate() {
        return require(newConstValueConnectorCreate, "cubism.editor-model.const-value-connector.create");
    }

    VerifiedConstructorCallSite newEmptyFilterCreate() {
        return require(newEmptyFilterCreate, "cubism.editor-model.empty-filter.create");
    }

    VerifiedConstructorCallSite newFilterValueCreate() {
        return require(newFilterValueCreate, "cubism.editor-model.filter-value.create");
    }

    VerifiedConstructorCallSite newImageResourceCreate() {
        return require(newImageResourceCreate, "cubism.editor-model.image-resource.create");
    }

    VerifiedConstructorCallSite newLayerInputDataCreate() {
        return require(newLayerInputDataCreate, "cubism.editor-model.layer-input-data.create");
    }

    VerifiedConstructorCallSite newLayeredImageWrapperCreate() {
        return require(newLayeredImageWrapperCreate, "cubism.editor-model.layered-image-wrapper.create");
    }

    VerifiedConstructorCallSite newLayeredImageCreate() {
        return require(newLayeredImageCreate, "cubism.editor-model.layered-image.create");
    }

    VerifiedConstructorCallSite newLayeredImageFromPsd() {
        return require(newLayeredImageFromPsd, "cubism.editor-model.layered-image.from-psd");
    }

    VerifiedConstructorCallSite newModelImageGroupCreate() {
        return require(newModelImageGroupCreate, "cubism.editor-model.model-image-group.create");
    }

    VerifiedConstructorCallSite newModelImageGuidCreate() {
        return require(newModelImageGuidCreate, "cubism.editor-model.model-image-guid.create");
    }

    VerifiedConstructorCallSite newModelImageCreate() {
        return require(newModelImageCreate, "cubism.editor-model.model-image.create");
    }

    VerifiedConstructorCallSite newTextureAtlasCreate() {
        return require(newTextureAtlasCreate, "cubism.editor-model.texture-atlas.create");
    }

    VerifiedConstructorCallSite newTextureInputExtensionCreate() {
        return require(newTextureInputExtensionCreate, "cubism.editor-model.texture-input-extension.create");
    }

    VerifiedConstructorCallSite newTextureInputModelImageCreate() {
        return require(newTextureInputModelImageCreate, "cubism.editor-model.texture-input-model-image.create");
    }

    VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate() {
        return require(
                newTextureInputTextureAtlasRegionCreate,
                "cubism.editor-model.texture-input-texture-atlas-region.create");
    }

    VerifiedConstructorCallSite newTextureUndoLayerInputCreate() {
        return require(newTextureUndoLayerInputCreate, "cubism.editor-model.texture-undo.layer-input.create");
    }

    VerifiedConstructorCallSite newTextureUndoRawImageCreate() {
        return require(newTextureUndoRawImageCreate, "cubism.editor-model.texture-undo.raw-image.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate() {
        return require(newUndoAddRemoveExtensionCreate, "cubism.editor-model.undo-add-remove-extension.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate() {
        return require(
                newUndoAddRemoveModelImageGroupCreate, "cubism.editor-model.undo-add-remove-model-image-group.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate() {
        return require(newUndoAddRemoveModelImageCreate, "cubism.editor-model.undo-add-remove-model-image.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveRawImageWrapperCreate() {
        return require(
                newUndoAddRemoveRawImageWrapperCreate, "cubism.editor-model.undo-add-remove-raw-image-wrapper.create");
    }

    VerifiedConstructorCallSite newVerifyCollectorCreate() {
        return require(newVerifyCollectorCreate, "cubism.editor-model.verify-collector.create");
    }

    VerifiedConstructorCallSite newTextureAtlasAffineCreate() {
        return require(newTextureAtlasAffineCreate, "cubism.texture-atlas.affine.create");
    }

    VerifiedConstructorCallSite newTextureAtlasEntryCreate() {
        return require(newTextureAtlasEntryCreate, "cubism.texture-atlas.entry.create");
    }

    VerifiedConstructorCallSite newTextureAtlasUndoCreate() {
        return require(newTextureAtlasUndoCreate, "cubism.texture-atlas.undo.create");
    }

    VerifiedMethodCallSite editorCommandCanvasEditMode() {
        return require(editorCommandCanvasEditMode, "cubism.editor-command.canvas.edit-mode");
    }

    VerifiedMethodCallSite editorCommandCanvasIsEditing() {
        return require(editorCommandCanvasIsEditing, "cubism.editor-command.canvas.is-editing");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite artMeshSourceSetTexture() {
        return require(artMeshSourceSetTexture, "cubism.editor-model.art-mesh-source.set-texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTextureState() {
        return require(artMeshSourceSetTextureState, "cubism.editor-model.art-mesh-source.set-texture-state");
    }

    VerifiedMethodCallSite artMeshSourceSetUvs() {
        return require(artMeshSourceSetUvs, "cubism.editor-model.art-mesh-source.set-uvs");
    }

    VerifiedMethodCallSite artMeshSourceTexture() {
        return require(artMeshSourceTexture, "cubism.editor-model.art-mesh-source.texture");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return require(
                artMeshSourceTextureInputExtension, "cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    VerifiedMethodCallSite artMeshSourceTextureState() {
        return require(artMeshSourceTextureState, "cubism.editor-model.art-mesh-source.texture-state");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return require(artMeshSourceUvs, "cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artMeshSource() {
        return require(artMeshSource, "cubism.editor-model.art-mesh.source");
    }

    VerifiedMethodCallSite blendPsdValue() {
        return require(blendPsdValue, "cubism.editor-model.blend.psd-value");
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return require(cachedImageParamDefault, "cubism.editor-model.cached-image-param.default");
    }

    VerifiedMethodCallSite cachedImageTexture() {
        return require(cachedImageTexture, "cubism.editor-model.cached-image.texture");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite completePackUpdateProject() {
        return require(completePackUpdateProject, "cubism.editor-model.complete-pack.update-project");
    }

    VerifiedMethodCallSite editableMeshExtensionLocked() {
        return require(editableMeshExtensionLocked, "cubism.editor-model.editable-mesh-extension.locked");
    }

    VerifiedMethodCallSite editableMeshExtensionOwner() {
        return require(editableMeshExtensionOwner, "cubism.editor-model.editable-mesh-extension.owner");
    }

    VerifiedMethodCallSite filterInstanceSetInput() {
        return require(filterInstanceSetInput, "cubism.editor-model.filter-instance.set-input");
    }

    VerifiedMethodCallSite filterSetAddFilter() {
        return require(filterSetAddFilter, "cubism.editor-model.filter-set.add-filter");
    }

    VerifiedMethodCallSite filterSetConnectEnvOutput() {
        return require(filterSetConnectEnvOutput, "cubism.editor-model.filter-set.connect-env-output");
    }

    VerifiedMethodCallSite filterSetVerify() {
        return require(filterSetVerify, "cubism.editor-model.filter-set.verify");
    }

    VerifiedMethodCallSite filterValueId() {
        return require(filterValueId, "cubism.editor-model.filter-value.id");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite imageResourceHeight() {
        return require(imageResourceHeight, "cubism.editor-model.image-resource.height");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return require(imageResourceImage, "cubism.editor-model.image-resource.image");
    }

    VerifiedMethodCallSite imageResourceWidth() {
        return require(imageResourceWidth, "cubism.editor-model.image-resource.width");
    }

    VerifiedMethodCallSite layerEntryBlend() {
        return require(layerEntryBlend, "cubism.editor-model.layer-entry.blend");
    }

    VerifiedMethodCallSite layerEntryClipping() {
        return require(layerEntryClipping, "cubism.editor-model.layer-entry.clipping");
    }

    VerifiedMethodCallSite layerEntryGuid() {
        return require(layerEntryGuid, "cubism.editor-model.layer-entry.guid");
    }

    VerifiedMethodCallSite layerEntryName() {
        return require(layerEntryName, "cubism.editor-model.layer-entry.name");
    }

    VerifiedMethodCallSite layerEntryOpacity() {
        return require(layerEntryOpacity, "cubism.editor-model.layer-entry.opacity");
    }

    VerifiedMethodCallSite layerEntryTransparencyShapes() {
        return require(layerEntryTransparencyShapes, "cubism.editor-model.layer-entry.transparency-shapes");
    }

    VerifiedMethodCallSite layerEntryVisible() {
        return require(layerEntryVisible, "cubism.editor-model.layer-entry.visible");
    }

    VerifiedMethodCallSite layerGroupChildren() {
        return require(layerGroupChildren, "cubism.editor-model.layer-group.children");
    }

    VerifiedMethodCallSite layerGroupLayerIdentifier() {
        return require(layerGroupLayerIdentifier, "cubism.editor-model.layer-group.layer-identifier");
    }

    VerifiedMethodCallSite layerIdentifierId() {
        return require(layerIdentifierId, "cubism.editor-model.layer-identifier.id");
    }

    VerifiedMethodCallSite layerInputDataAffine() {
        return require(layerInputDataAffine, "cubism.editor-model.layer-input-data.affine");
    }

    VerifiedMethodCallSite layerInputDataClippingOnTexturePx() {
        return require(
                layerInputDataClippingOnTexturePx, "cubism.editor-model.layer-input-data.clipping-on-texture-px");
    }

    VerifiedMethodCallSite layerInputDataLayer() {
        return require(layerInputDataLayer, "cubism.editor-model.layer-input-data.layer");
    }

    VerifiedMethodCallSite layerSelectorMapGet() {
        return require(layerSelectorMapGet, "cubism.editor-model.layer-selector-map.get");
    }

    VerifiedMethodCallSite layerSelectorMapImageToLayerInput() {
        return require(
                layerSelectorMapImageToLayerInput, "cubism.editor-model.layer-selector-map.image-to-layer-input");
    }

    VerifiedMethodCallSite layerBounds() {
        return require(layerBounds, "cubism.editor-model.layer.bounds");
    }

    VerifiedMethodCallSite layerLayerIdentifier() {
        return require(layerLayerIdentifier, "cubism.editor-model.layer.layer-identifier");
    }

    VerifiedMethodCallSite layeredImageWrapperImage() {
        return require(layeredImageWrapperImage, "cubism.editor-model.layered-image-wrapper.image");
    }

    VerifiedMethodCallSite layeredImageWrapperImportTime() {
        return require(layeredImageWrapperImportTime, "cubism.editor-model.layered-image-wrapper.import-time");
    }

    VerifiedMethodCallSite layeredImageWrapperModifiedTime() {
        return require(layeredImageWrapperModifiedTime, "cubism.editor-model.layered-image-wrapper.modified-time");
    }

    VerifiedMethodCallSite layeredImageWrapperReplaced() {
        return require(layeredImageWrapperReplaced, "cubism.editor-model.layered-image-wrapper.replaced");
    }

    VerifiedMethodCallSite layeredImageChildren() {
        return require(layeredImageChildren, "cubism.editor-model.layered-image.children");
    }

    VerifiedMethodCallSite layeredImageGuid() {
        return require(layeredImageGuid, "cubism.editor-model.layered-image.guid");
    }

    VerifiedMethodCallSite layeredImageHeight() {
        return require(layeredImageHeight, "cubism.editor-model.layered-image.height");
    }

    VerifiedMethodCallSite layeredImageName() {
        return require(layeredImageName, "cubism.editor-model.layered-image.name");
    }

    VerifiedMethodCallSite layeredImagePsdDoc() {
        return require(layeredImagePsdDoc, "cubism.editor-model.layered-image.psd-doc");
    }

    VerifiedMethodCallSite layeredImagePsdFile() {
        return require(layeredImagePsdFile, "cubism.editor-model.layered-image.psd-file");
    }

    VerifiedMethodCallSite layeredImageSavePsd() {
        return require(layeredImageSavePsd, "cubism.editor-model.layered-image.save-psd");
    }

    VerifiedMethodCallSite layeredImageWidth() {
        return require(layeredImageWidth, "cubism.editor-model.layered-image.width");
    }

    VerifiedMethodCallSite modelImageFilterEnvCurrentImageGuid() {
        return require(
                modelImageFilterEnvCurrentImageGuid, "cubism.editor-model.model-image-filter-env.current-image-guid");
    }

    VerifiedMethodCallSite modelImageFilterEnvHasCurrentImageGuid() {
        return require(
                modelImageFilterEnvHasCurrentImageGuid,
                "cubism.editor-model.model-image-filter-env.has-current-image-guid");
    }

    VerifiedMethodCallSite modelImageFilterEnvHasLayerInputData() {
        return require(
                modelImageFilterEnvHasLayerInputData,
                "cubism.editor-model.model-image-filter-env.has-layer-input-data");
    }

    VerifiedMethodCallSite modelImageFilterEnvLayerInputData() {
        return require(
                modelImageFilterEnvLayerInputData, "cubism.editor-model.model-image-filter-env.layer-input-data");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputImage() {
        return require(modelImageFilterEnvOutputImage, "cubism.editor-model.model-image-filter-env.output-image");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputTransform() {
        return require(
                modelImageFilterEnvOutputTransform, "cubism.editor-model.model-image-filter-env.output-transform");
    }

    VerifiedMethodCallSite modelImageFilterEnvSetCurrentImageGuid() {
        return require(
                modelImageFilterEnvSetCurrentImageGuid,
                "cubism.editor-model.model-image-filter-env.set-current-image-guid");
    }

    VerifiedMethodCallSite modelImageGroupAddLinkedLayeredImage() {
        return require(
                modelImageGroupAddLinkedLayeredImage, "cubism.editor-model.model-image-group.add-linked-layered-image");
    }

    VerifiedMethodCallSite modelImageGroupGroupName() {
        return require(modelImageGroupGroupName, "cubism.editor-model.model-image-group.group-name");
    }

    VerifiedMethodCallSite modelImageGroupLinkedRawImageGuids() {
        return require(
                modelImageGroupLinkedRawImageGuids, "cubism.editor-model.model-image-group.linked-raw-image-guids");
    }

    VerifiedMethodCallSite modelImageGroupMemo() {
        return require(modelImageGroupMemo, "cubism.editor-model.model-image-group.memo");
    }

    VerifiedMethodCallSite modelImageGroupModelImages() {
        return require(modelImageGroupModelImages, "cubism.editor-model.model-image-group.model-images");
    }

    VerifiedMethodCallSite modelImageCurrentLayerInputData() {
        return require(modelImageCurrentLayerInputData, "cubism.editor-model.model-image.current-layer-input-data");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return require(modelImageGuid, "cubism.editor-model.model-image.guid");
    }

    VerifiedMethodCallSite modelImageHeight() {
        return require(modelImageHeight, "cubism.editor-model.model-image.height");
    }

    VerifiedMethodCallSite modelImageInputFilter() {
        return require(modelImageInputFilter, "cubism.editor-model.model-image.input-filter");
    }

    VerifiedMethodCallSite modelImageInputFilterEnv() {
        return require(modelImageInputFilterEnv, "cubism.editor-model.model-image.input-filter-env");
    }

    VerifiedMethodCallSite modelImageLinkedRawImageGuids() {
        return require(modelImageLinkedRawImageGuids, "cubism.editor-model.model-image.linked-raw-image-guids");
    }

    VerifiedMethodCallSite modelImageMemo() {
        return require(modelImageMemo, "cubism.editor-model.model-image.memo");
    }

    VerifiedMethodCallSite modelImageName() {
        return require(modelImageName, "cubism.editor-model.model-image.name");
    }

    VerifiedMethodCallSite modelImageReset() {
        return require(modelImageReset, "cubism.editor-model.model-image.reset");
    }

    VerifiedMethodCallSite modelImageSetMemo() {
        return require(modelImageSetMemo, "cubism.editor-model.model-image.set-memo");
    }

    VerifiedMethodCallSite modelImageWidth() {
        return require(modelImageWidth, "cubism.editor-model.model-image.width");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return require(modelSourceAllArtMeshes, "cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return require(modelSourceCurrentInstance, "cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return require(modelSourceGuid, "cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return require(modelSourceTextureManager, "cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return require(modelAllArtMeshes, "cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return require(modelingDocumentModelSource, "cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite parameterControllableSourceAllParentDeformers() {
        return require(
                parameterControllableSourceAllParentDeformers,
                "cubism.editor-model.parameter-controllable-source.all-parent-deformers");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return require(
                parameterControllableSourceExtensions, "cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return require(parameterControllableSourceId, "cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return require(
                parameterControllableSourceLockedInHierarchy,
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite psdBlendKey() {
        return require(psdBlendKey, "cubism.editor-model.psd-blend.key");
    }

    VerifiedMethodCallSite psdDocumentParseFile() {
        return require(psdDocumentParseFile, "cubism.editor-model.psd-document.parse-file");
    }

    VerifiedMethodCallSite psdImportProcessReplace() {
        return require(psdImportProcessReplace, "cubism.editor-model.psd-import-process.replace");
    }

    VerifiedMethodCallSite psdRawImageExport() {
        return require(psdRawImageExport, "cubism.editor-model.psd.raw-image.export");
    }

    VerifiedMethodCallSite rectHeight() {
        return require(rectHeight, "cubism.editor-model.rect.height");
    }

    VerifiedMethodCallSite rectWidth() {
        return require(rectWidth, "cubism.editor-model.rect.width");
    }

    VerifiedMethodCallSite rectX() {
        return require(rectX, "cubism.editor-model.rect.x");
    }

    VerifiedMethodCallSite rectY() {
        return require(rectY, "cubism.editor-model.rect.y");
    }

    VerifiedMethodCallSite textureAtlasGuid() {
        return require(textureAtlasGuid, "cubism.editor-model.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureAtlasAtlasVersion() {
        return require(textureAtlasAtlasVersion, "cubism.editor-model.texture-atlas.atlas-version");
    }

    VerifiedMethodCallSite textureAtlasCachedAtlasImage() {
        return require(textureAtlasCachedAtlasImage, "cubism.editor-model.texture-atlas.cached-atlas-image");
    }

    VerifiedMethodCallSite textureAtlasGuid_method() {
        return require(textureAtlasGuid_method, "cubism.editor-model.texture-atlas.guid");
    }

    VerifiedMethodCallSite textureAtlasHeight() {
        return require(textureAtlasHeight, "cubism.editor-model.texture-atlas.height");
    }

    VerifiedMethodCallSite textureAtlasLockCachedAtlasImage() {
        return require(textureAtlasLockCachedAtlasImage, "cubism.editor-model.texture-atlas.lock-cached-atlas-image");
    }

    VerifiedMethodCallSite textureAtlasModelImages() {
        return require(textureAtlasModelImages, "cubism.editor-model.texture-atlas.model-images");
    }

    VerifiedMethodCallSite textureAtlasName() {
        return require(textureAtlasName, "cubism.editor-model.texture-atlas.name");
    }

    VerifiedMethodCallSite textureAtlasWidth() {
        return require(textureAtlasWidth, "cubism.editor-model.texture-atlas.width");
    }

    VerifiedMethodCallSite textureHandlerAddModelImageGroup() {
        return require(textureHandlerAddModelImageGroup, "cubism.editor-model.texture-handler.add-model-image-group");
    }

    VerifiedMethodCallSite textureHandlerAddTextureAtlas() {
        return require(textureHandlerAddTextureAtlas, "cubism.editor-model.texture-handler.add-texture-atlas");
    }

    VerifiedMethodCallSite textureHandlerGenerateRawImagesFromAtlas() {
        return require(
                textureHandlerGenerateRawImagesFromAtlas,
                "cubism.editor-model.texture-handler.generate-raw-images-from-atlas");
    }

    VerifiedMethodCallSite textureHandlerRemoveModelImage() {
        return require(textureHandlerRemoveModelImage, "cubism.editor-model.texture-handler.remove-model-image");
    }

    VerifiedMethodCallSite textureHandlerRemoveRawImage() {
        return require(textureHandlerRemoveRawImage, "cubism.editor-model.texture-handler.remove-raw-image");
    }

    VerifiedMethodCallSite textureHandlerRemoveTextureAtlas() {
        return require(textureHandlerRemoveTextureAtlas, "cubism.editor-model.texture-handler.remove-texture-atlas");
    }

    VerifiedMethodCallSite textureInputExtensionAddInput() {
        return require(textureInputExtensionAddInput, "cubism.editor-model.texture-input-extension.add-input");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentInput() {
        return require(textureInputExtensionCurrentInput, "cubism.editor-model.texture-input-extension.current-input");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData() {
        return require(
                textureInputExtensionCurrentTextureInputData,
                "cubism.editor-model.texture-input-extension.current-texture-input-data");
    }

    VerifiedMethodCallSite textureInputExtensionInputs() {
        return require(textureInputExtensionInputs, "cubism.editor-model.texture-input-extension.inputs");
    }

    VerifiedMethodCallSite textureInputExtensionModelImageInput() {
        return require(
                textureInputExtensionModelImageInput, "cubism.editor-model.texture-input-extension.model-image-input");
    }

    VerifiedMethodCallSite textureInputExtensionRemoveInput() {
        return require(textureInputExtensionRemoveInput, "cubism.editor-model.texture-input-extension.remove-input");
    }

    VerifiedMethodCallSite textureInputExtensionSetCurrentInput() {
        return require(
                textureInputExtensionSetCurrentInput, "cubism.editor-model.texture-input-extension.set-current-input");
    }

    VerifiedMethodCallSite textureInputExtensionTextureAtlasInput() {
        return require(
                textureInputExtensionTextureAtlasInput,
                "cubism.editor-model.texture-input-extension.texture-atlas-input");
    }

    VerifiedMethodCallSite textureInputExtensionTextureInputs() {
        return require(
                textureInputExtensionTextureInputs, "cubism.editor-model.texture-input-extension.texture-inputs");
    }

    VerifiedMethodCallSite textureInputExtensionUpdateArtMeshSourceUvs() {
        return require(
                textureInputExtensionUpdateArtMeshSourceUvs,
                "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs");
    }

    VerifiedMethodCallSite textureInputModelImageCachedImage() {
        return require(textureInputModelImageCachedImage, "cubism.editor-model.texture-input-model-image.cached-image");
    }

    VerifiedMethodCallSite textureInputModelImageModelImage() {
        return require(textureInputModelImageModelImage, "cubism.editor-model.texture-input-model-image.model-image");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return require(
                textureInputModelImageModelImageGuid, "cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid() {
        return require(
                textureInputTextureAtlasRegionTextureAtlasGuid,
                "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureInputCachedImage() {
        return require(textureInputCachedImage, "cubism.editor-model.texture-input.cached-image");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return require(textureManagerAllModelImages, "cubism.editor-model.texture-manager.all-model-images");
    }

    VerifiedMethodCallSite textureManagerArtMeshUsableModelImageGroups() {
        return require(
                textureManagerArtMeshUsableModelImageGroups,
                "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups");
    }

    VerifiedMethodCallSite textureManagerChangeInputToAtlas() {
        return require(textureManagerChangeInputToAtlas, "cubism.editor-model.texture-manager.change-input-to-atlas");
    }

    VerifiedMethodCallSite textureManagerChangeInputToModelImage() {
        return require(
                textureManagerChangeInputToModelImage,
                "cubism.editor-model.texture-manager.change-input-to-model-image");
    }

    VerifiedMethodCallSite textureManagerHandler() {
        return require(textureManagerHandler, "cubism.editor-model.texture-manager.handler");
    }

    VerifiedMethodCallSite textureManagerIsModelImageMode() {
        return require(textureManagerIsModelImageMode, "cubism.editor-model.texture-manager.is-model-image-mode");
    }

    VerifiedMethodCallSite textureManagerModelImageGroups() {
        return require(textureManagerModelImageGroups, "cubism.editor-model.texture-manager.model-image-groups");
    }

    VerifiedMethodCallSite textureManagerPreviewReductionRatio() {
        return require(
                textureManagerPreviewReductionRatio, "cubism.editor-model.texture-manager.preview-reduction-ratio");
    }

    VerifiedMethodCallSite textureManagerRawImages() {
        return require(textureManagerRawImages, "cubism.editor-model.texture-manager.raw-images");
    }

    VerifiedMethodCallSite textureManagerSetPreviewReductionRatio() {
        return require(
                textureManagerSetPreviewReductionRatio,
                "cubism.editor-model.texture-manager.set-preview-reduction-ratio");
    }

    VerifiedMethodCallSite textureManagerTextureAtlases() {
        return require(textureManagerTextureAtlases, "cubism.editor-model.texture-manager.texture-atlases");
    }

    VerifiedMethodCallSite textureUndoForceRedo() {
        return require(textureUndoForceRedo, "cubism.editor-model.texture-undo.force-redo");
    }

    VerifiedMethodCallSite textureUndoUndo() {
        return require(textureUndoUndo, "cubism.editor-model.texture-undo.undo");
    }

    VerifiedMethodCallSite textureWrite() {
        return require(textureWrite, "cubism.editor-model.texture.write");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return require(undoExecuteUndo, "cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return require(undoGroupUndo, "cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite uuUndoLocalSimpleCreate() {
        return require(uuUndoLocalSimpleCreate, "cubism.editor-model.uu-undo.local-simple-create");
    }

    VerifiedMethodCallSite textureAtlasAffineTranslate() {
        return require(textureAtlasAffineTranslate, "cubism.texture-atlas.affine.translate");
    }

    VerifiedMethodCallSite textureAtlasAtlasEntries() {
        return require(textureAtlasAtlasEntries, "cubism.texture-atlas.atlas.entries");
    }

    VerifiedMethodCallSite textureAtlasEntryImage() {
        return require(textureAtlasEntryImage, "cubism.texture-atlas.entry.image");
    }

    VerifiedMethodCallSite textureAtlasEntryTransform() {
        return require(textureAtlasEntryTransform, "cubism.texture-atlas.entry.transform");
    }

    VerifiedMethodCallSite textureAtlasImageGuid() {
        return require(textureAtlasImageGuid, "cubism.texture-atlas.image.guid");
    }

    VerifiedMethodCallSite textureAtlasTextureInputRelinkRebuild() {
        return require(textureAtlasTextureInputRelinkRebuild, "cubism.texture-atlas.texture-input-relink.rebuild");
    }

    VerifiedMethodCallSite textureAtlasTextureManagerChangeInputToAtlas() {
        return require(
                textureAtlasTextureManagerChangeInputToAtlas,
                "cubism.texture-atlas.texture-manager.change-input-to-atlas");
    }

    VerifiedMethodCallSite textureAtlasTextureManagerReinitInput() {
        return require(textureAtlasTextureManagerReinitInput, "cubism.texture-atlas.texture-manager.reinit-input");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return require(textureAtlasUndoForceRedo, "cubism.texture-atlas.undo.force-redo");
    }

    VerifiedMethodCallSite textureWrite_method() {
        return require(textureWrite_method, "cubism.texture.write");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return require(cachedImageParamCompanion, "cubism.editor-model.cached-image-param.companion");
    }

    VerifiedFieldHandle imageColorTypeIntArgb() {
        return require(imageColorTypeIntArgb, "cubism.editor-model.image-color-type.int-argb");
    }

    VerifiedFieldHandle imageResourceByteDataBytes() {
        return require(imageResourceByteDataBytes, "cubism.editor-model.image-resource.byte-data-bytes");
    }

    VerifiedFieldHandle imageResourceLoadedBytes() {
        return require(imageResourceLoadedBytes, "cubism.editor-model.image-resource.loaded-bytes");
    }

    VerifiedFieldHandle imageResourceLoadedCount() {
        return require(imageResourceLoadedCount, "cubism.editor-model.image-resource.loaded-count");
    }

    VerifiedFieldHandle modelImageFilterEnvCompanion() {
        return require(modelImageFilterEnvCompanion, "cubism.editor-model.model-image-filter-env.companion");
    }

    VerifiedFieldHandle psdDocumentCompanion() {
        return require(psdDocumentCompanion, "cubism.editor-model.psd-document.companion");
    }

    VerifiedFieldHandle psdImportProcessInstance() {
        return require(psdImportProcessInstance, "cubism.editor-model.psd-import-process.instance");
    }

    VerifiedFieldHandle textureStateModelImage() {
        return require(textureStateModelImage, "cubism.editor-model.texture-state.model-image");
    }

    VerifiedFieldHandle textureStateTextureAtlas() {
        return require(textureStateTextureAtlas, "cubism.editor-model.texture-state.texture-atlas");
    }

    VerifiedFieldHandle uuUndoInstance() {
        return require(uuUndoInstance, "cubism.editor-model.uu-undo.instance");
    }

    VerifiedFieldHandle textureAtlasTextureInputRelinkHelperInstance() {
        return require(
                textureAtlasTextureInputRelinkHelperInstance,
                "cubism.texture-atlas.texture-input-relink.helper-instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return require(appControllerInstanceStatic, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelSourceVerifyStatic() {
        return require(modelSourceVerifyStatic, "cubism.editor-model.model-source.verify");
    }

    VerifiedMethodCallSite psdProgressDefaultStatic() {
        return require(psdProgressDefaultStatic, "cubism.editor-model.psd-progress.default");
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return switch (alias) {
            case "cubism.editor-command.canvas.edit-mode" -> editorCommandCanvasEditMode();
            case "cubism.editor-command.canvas.is-editing" -> editorCommandCanvasIsEditing();
            case "cubism.editor-model.app-controller.complete-pack" -> appControllerCompletePack();
            case "cubism.editor-model.app-controller.current-document" -> appControllerCurrentDocument();
            case "cubism.editor-model.art-mesh-source.set-texture" -> artMeshSourceSetTexture();
            case "cubism.editor-model.art-mesh-source.set-texture-state" -> artMeshSourceSetTextureState();
            case "cubism.editor-model.art-mesh-source.set-uvs" -> artMeshSourceSetUvs();
            case "cubism.editor-model.art-mesh-source.texture" -> artMeshSourceTexture();
            case "cubism.editor-model.art-mesh-source.texture-input-extension" -> artMeshSourceTextureInputExtension();
            case "cubism.editor-model.art-mesh-source.texture-state" -> artMeshSourceTextureState();
            case "cubism.editor-model.art-mesh-source.uvs" -> artMeshSourceUvs();
            case "cubism.editor-model.art-mesh.source" -> artMeshSource();
            case "cubism.editor-model.blend.psd-value" -> blendPsdValue();
            case "cubism.editor-model.cached-image-param.default" -> cachedImageParamDefault();
            case "cubism.editor-model.cached-image.texture" -> cachedImageTexture();
            case "cubism.editor-model.complete-pack.repaint-canvas" -> completePackRepaintCanvas();
            case "cubism.editor-model.complete-pack.update-part-palette" -> completePackUpdatePartPalette();
            case "cubism.editor-model.complete-pack.update-project" -> completePackUpdateProject();
            case "cubism.editor-model.editable-mesh-extension.locked" -> editableMeshExtensionLocked();
            case "cubism.editor-model.editable-mesh-extension.owner" -> editableMeshExtensionOwner();
            case "cubism.editor-model.filter-instance.set-input" -> filterInstanceSetInput();
            case "cubism.editor-model.filter-set.add-filter" -> filterSetAddFilter();
            case "cubism.editor-model.filter-set.connect-env-output" -> filterSetConnectEnvOutput();
            case "cubism.editor-model.filter-set.verify" -> filterSetVerify();
            case "cubism.editor-model.filter-value.id" -> filterValueId();
            case "cubism.editor-model.guid.value" -> guidValue();
            case "cubism.editor-model.id.value" -> idValue();
            case "cubism.editor-model.image-resource.height" -> imageResourceHeight();
            case "cubism.editor-model.image-resource.image" -> imageResourceImage();
            case "cubism.editor-model.image-resource.width" -> imageResourceWidth();
            case "cubism.editor-model.layer-entry.blend" -> layerEntryBlend();
            case "cubism.editor-model.layer-entry.clipping" -> layerEntryClipping();
            case "cubism.editor-model.layer-entry.guid" -> layerEntryGuid();
            case "cubism.editor-model.layer-entry.name" -> layerEntryName();
            case "cubism.editor-model.layer-entry.opacity" -> layerEntryOpacity();
            case "cubism.editor-model.layer-entry.transparency-shapes" -> layerEntryTransparencyShapes();
            case "cubism.editor-model.layer-entry.visible" -> layerEntryVisible();
            case "cubism.editor-model.layer-group.children" -> layerGroupChildren();
            case "cubism.editor-model.layer-group.layer-identifier" -> layerGroupLayerIdentifier();
            case "cubism.editor-model.layer-identifier.id" -> layerIdentifierId();
            case "cubism.editor-model.layer-input-data.affine" -> layerInputDataAffine();
            case "cubism.editor-model.layer-input-data.clipping-on-texture-px" -> layerInputDataClippingOnTexturePx();
            case "cubism.editor-model.layer-input-data.layer" -> layerInputDataLayer();
            case "cubism.editor-model.layer-selector-map.get" -> layerSelectorMapGet();
            case "cubism.editor-model.layer-selector-map.image-to-layer-input" -> layerSelectorMapImageToLayerInput();
            case "cubism.editor-model.layer.bounds" -> layerBounds();
            case "cubism.editor-model.layer.layer-identifier" -> layerLayerIdentifier();
            case "cubism.editor-model.layered-image-wrapper.image" -> layeredImageWrapperImage();
            case "cubism.editor-model.layered-image-wrapper.import-time" -> layeredImageWrapperImportTime();
            case "cubism.editor-model.layered-image-wrapper.modified-time" -> layeredImageWrapperModifiedTime();
            case "cubism.editor-model.layered-image-wrapper.replaced" -> layeredImageWrapperReplaced();
            case "cubism.editor-model.layered-image.children" -> layeredImageChildren();
            case "cubism.editor-model.layered-image.guid" -> layeredImageGuid();
            case "cubism.editor-model.layered-image.height" -> layeredImageHeight();
            case "cubism.editor-model.layered-image.name" -> layeredImageName();
            case "cubism.editor-model.layered-image.psd-doc" -> layeredImagePsdDoc();
            case "cubism.editor-model.layered-image.psd-file" -> layeredImagePsdFile();
            case "cubism.editor-model.layered-image.save-psd" -> layeredImageSavePsd();
            case "cubism.editor-model.layered-image.width" -> layeredImageWidth();
            case "cubism.editor-model.model-image-filter-env.current-image-guid" ->
                modelImageFilterEnvCurrentImageGuid();
            case "cubism.editor-model.model-image-filter-env.has-current-image-guid" ->
                modelImageFilterEnvHasCurrentImageGuid();
            case "cubism.editor-model.model-image-filter-env.has-layer-input-data" ->
                modelImageFilterEnvHasLayerInputData();
            case "cubism.editor-model.model-image-filter-env.layer-input-data" -> modelImageFilterEnvLayerInputData();
            case "cubism.editor-model.model-image-filter-env.output-image" -> modelImageFilterEnvOutputImage();
            case "cubism.editor-model.model-image-filter-env.output-transform" -> modelImageFilterEnvOutputTransform();
            case "cubism.editor-model.model-image-filter-env.set-current-image-guid" ->
                modelImageFilterEnvSetCurrentImageGuid();
            case "cubism.editor-model.model-image-group.add-linked-layered-image" ->
                modelImageGroupAddLinkedLayeredImage();
            case "cubism.editor-model.model-image-group.group-name" -> modelImageGroupGroupName();
            case "cubism.editor-model.model-image-group.linked-raw-image-guids" -> modelImageGroupLinkedRawImageGuids();
            case "cubism.editor-model.model-image-group.memo" -> modelImageGroupMemo();
            case "cubism.editor-model.model-image-group.model-images" -> modelImageGroupModelImages();
            case "cubism.editor-model.model-image.current-layer-input-data" -> modelImageCurrentLayerInputData();
            case "cubism.editor-model.model-image.guid" -> modelImageGuid();
            case "cubism.editor-model.model-image.height" -> modelImageHeight();
            case "cubism.editor-model.model-image.input-filter" -> modelImageInputFilter();
            case "cubism.editor-model.model-image.input-filter-env" -> modelImageInputFilterEnv();
            case "cubism.editor-model.model-image.linked-raw-image-guids" -> modelImageLinkedRawImageGuids();
            case "cubism.editor-model.model-image.memo" -> modelImageMemo();
            case "cubism.editor-model.model-image.name" -> modelImageName();
            case "cubism.editor-model.model-image.reset" -> modelImageReset();
            case "cubism.editor-model.model-image.set-memo" -> modelImageSetMemo();
            case "cubism.editor-model.model-image.width" -> modelImageWidth();
            case "cubism.editor-model.model-source.all-art-meshes" -> modelSourceAllArtMeshes();
            case "cubism.editor-model.model-source.current-instance" -> modelSourceCurrentInstance();
            case "cubism.editor-model.model-source.guid" -> modelSourceGuid();
            case "cubism.editor-model.model-source.texture-manager" -> modelSourceTextureManager();
            case "cubism.editor-model.model-source.update-instances" -> modelSourceUpdateInstances();
            case "cubism.editor-model.model.all-art-meshes" -> modelAllArtMeshes();
            case "cubism.editor-model.modeling-document.model-source" -> modelingDocumentModelSource();
            case "cubism.editor-model.parameter-controllable-source.all-parent-deformers" ->
                parameterControllableSourceAllParentDeformers();
            case "cubism.editor-model.parameter-controllable-source.extensions" ->
                parameterControllableSourceExtensions();
            case "cubism.editor-model.parameter-controllable-source.id" -> parameterControllableSourceId();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.psd-blend.key" -> psdBlendKey();
            case "cubism.editor-model.psd-document.parse-file" -> psdDocumentParseFile();
            case "cubism.editor-model.psd-import-process.replace" -> psdImportProcessReplace();
            case "cubism.editor-model.psd.raw-image.export" -> psdRawImageExport();
            case "cubism.editor-model.rect.height" -> rectHeight();
            case "cubism.editor-model.rect.width" -> rectWidth();
            case "cubism.editor-model.rect.x" -> rectX();
            case "cubism.editor-model.rect.y" -> rectY();
            case "cubism.editor-model.texture-atlas-guid" -> textureAtlasGuid();
            case "cubism.editor-model.texture-atlas.atlas-version" -> textureAtlasAtlasVersion();
            case "cubism.editor-model.texture-atlas.cached-atlas-image" -> textureAtlasCachedAtlasImage();
            case "cubism.editor-model.texture-atlas.guid" -> textureAtlasGuid_method();
            case "cubism.editor-model.texture-atlas.height" -> textureAtlasHeight();
            case "cubism.editor-model.texture-atlas.lock-cached-atlas-image" -> textureAtlasLockCachedAtlasImage();
            case "cubism.editor-model.texture-atlas.model-images" -> textureAtlasModelImages();
            case "cubism.editor-model.texture-atlas.name" -> textureAtlasName();
            case "cubism.editor-model.texture-atlas.width" -> textureAtlasWidth();
            case "cubism.editor-model.texture-handler.add-model-image-group" -> textureHandlerAddModelImageGroup();
            case "cubism.editor-model.texture-handler.add-texture-atlas" -> textureHandlerAddTextureAtlas();
            case "cubism.editor-model.texture-handler.generate-raw-images-from-atlas" ->
                textureHandlerGenerateRawImagesFromAtlas();
            case "cubism.editor-model.texture-handler.remove-model-image" -> textureHandlerRemoveModelImage();
            case "cubism.editor-model.texture-handler.remove-raw-image" -> textureHandlerRemoveRawImage();
            case "cubism.editor-model.texture-handler.remove-texture-atlas" -> textureHandlerRemoveTextureAtlas();
            case "cubism.editor-model.texture-input-extension.add-input" -> textureInputExtensionAddInput();
            case "cubism.editor-model.texture-input-extension.current-input" -> textureInputExtensionCurrentInput();
            case "cubism.editor-model.texture-input-extension.current-texture-input-data" ->
                textureInputExtensionCurrentTextureInputData();
            case "cubism.editor-model.texture-input-extension.inputs" -> textureInputExtensionInputs();
            case "cubism.editor-model.texture-input-extension.model-image-input" ->
                textureInputExtensionModelImageInput();
            case "cubism.editor-model.texture-input-extension.remove-input" -> textureInputExtensionRemoveInput();
            case "cubism.editor-model.texture-input-extension.set-current-input" ->
                textureInputExtensionSetCurrentInput();
            case "cubism.editor-model.texture-input-extension.texture-atlas-input" ->
                textureInputExtensionTextureAtlasInput();
            case "cubism.editor-model.texture-input-extension.texture-inputs" -> textureInputExtensionTextureInputs();
            case "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs" ->
                textureInputExtensionUpdateArtMeshSourceUvs();
            case "cubism.editor-model.texture-input-model-image.cached-image" -> textureInputModelImageCachedImage();
            case "cubism.editor-model.texture-input-model-image.model-image" -> textureInputModelImageModelImage();
            case "cubism.editor-model.texture-input-model-image.model-image-guid" ->
                textureInputModelImageModelImageGuid();
            case "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid" ->
                textureInputTextureAtlasRegionTextureAtlasGuid();
            case "cubism.editor-model.texture-input.cached-image" -> textureInputCachedImage();
            case "cubism.editor-model.texture-manager.all-model-images" -> textureManagerAllModelImages();
            case "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups" ->
                textureManagerArtMeshUsableModelImageGroups();
            case "cubism.editor-model.texture-manager.change-input-to-atlas" -> textureManagerChangeInputToAtlas();
            case "cubism.editor-model.texture-manager.change-input-to-model-image" ->
                textureManagerChangeInputToModelImage();
            case "cubism.editor-model.texture-manager.handler" -> textureManagerHandler();
            case "cubism.editor-model.texture-manager.is-model-image-mode" -> textureManagerIsModelImageMode();
            case "cubism.editor-model.texture-manager.model-image-groups" -> textureManagerModelImageGroups();
            case "cubism.editor-model.texture-manager.preview-reduction-ratio" -> textureManagerPreviewReductionRatio();
            case "cubism.editor-model.texture-manager.raw-images" -> textureManagerRawImages();
            case "cubism.editor-model.texture-manager.set-preview-reduction-ratio" ->
                textureManagerSetPreviewReductionRatio();
            case "cubism.editor-model.texture-manager.texture-atlases" -> textureManagerTextureAtlases();
            case "cubism.editor-model.texture-undo.force-redo" -> textureUndoForceRedo();
            case "cubism.editor-model.texture-undo.undo" -> textureUndoUndo();
            case "cubism.editor-model.texture.write" -> textureWrite();
            case "cubism.editor-model.undo.add" -> undoAdd();
            case "cubism.editor-model.undo.add-listener" -> undoAddListener();
            case "cubism.editor-model.undo.execute-undo" -> undoExecuteUndo();
            case "cubism.editor-model.undo.group-undo" -> undoGroupUndo();
            case "cubism.editor-model.uu-undo.local-simple-create" -> uuUndoLocalSimpleCreate();
            case "cubism.texture-atlas.affine.translate" -> textureAtlasAffineTranslate();
            case "cubism.texture-atlas.atlas.entries" -> textureAtlasAtlasEntries();
            case "cubism.texture-atlas.entry.image" -> textureAtlasEntryImage();
            case "cubism.texture-atlas.entry.transform" -> textureAtlasEntryTransform();
            case "cubism.texture-atlas.image.guid" -> textureAtlasImageGuid();
            case "cubism.texture-atlas.texture-input-relink.rebuild" -> textureAtlasTextureInputRelinkRebuild();
            case "cubism.texture-atlas.texture-manager.change-input-to-atlas" ->
                textureAtlasTextureManagerChangeInputToAtlas();
            case "cubism.texture-atlas.texture-manager.reinit-input" -> textureAtlasTextureManagerReinitInput();
            case "cubism.texture-atlas.undo.force-redo" -> textureAtlasUndoForceRedo();
            case "cubism.texture.write" -> textureWrite_method();
            default ->
                throw new VerifiedAccessException(
                        alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        };
    }

    VerifiedClassCheck classCheck(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.app-controller.class" -> appControllerClass();
            case "cubism.editor-model.art-mesh-source.class" -> artMeshSourceClass();
            case "cubism.editor-model.art-mesh.class" -> artMeshClass();
            case "cubism.editor-model.blend.class" -> blendClass();
            case "cubism.editor-model.editable-mesh-extension.class" -> editableMeshExtensionClass();
            case "cubism.editor-model.layer-entry.class" -> layerEntryClass();
            case "cubism.editor-model.layer-group.class" -> layerGroupClass();
            case "cubism.editor-model.layer-identifier.class" -> layerIdentifierClass();
            case "cubism.editor-model.layer-input-data.class" -> layerInputDataClass();
            case "cubism.editor-model.layer-selector-map.class" -> layerSelectorMapClass();
            case "cubism.editor-model.layer.class" -> layerClass();
            case "cubism.editor-model.layered-image.class" -> layeredImageClass();
            case "cubism.editor-model.model-image-filter-env.class" -> modelImageFilterEnvClass();
            case "cubism.editor-model.model-image-group.class" -> modelImageGroupClass();
            case "cubism.editor-model.model-image.class" -> modelImageClass();
            case "cubism.editor-model.modeling-document.class" -> modelingDocumentClass();
            case "cubism.editor-model.psd-blend.class" -> psdBlendClass();
            case "cubism.editor-model.psd-document.class" -> psdDocumentClass();
            case "cubism.editor-model.psd-import-process.class" -> psdImportProcessClass();
            case "cubism.editor-model.rect.class" -> rectClass();
            case "cubism.editor-model.texture-atlas.class" -> textureAtlasClass();
            case "cubism.editor-model.texture-input-extension.class" -> textureInputExtensionClass();
            case "cubism.editor-model.texture-input-model-image.class" -> textureInputModelImageClass();
            case "cubism.editor-model.texture-input-texture-atlas-region.class" ->
                textureInputTextureAtlasRegionClass();
            case "cubism.editor-model.undo-listener.class" -> undoListenerClass();
            case "cubism.texture-atlas.entry.class" -> textureAtlasEntryClass();
            default ->
                throw new VerifiedAccessException(
                        alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        };
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        }
        return handle;
    }
}
