package dev.turboism.adapter.cubism.editor.texture;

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
 * Cubism Editor texture operations.
 */
public final class EditorTextureCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";
    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private record ActiveScope(VerifiedMemberResolver resolver, EditorTextureCallSites handles) {}

    private final EditorDynamicCallSiteTable table;

    private EditorTextureCallSites(final EditorDynamicCallSiteTable table) {
        this.table = table;
    }

    /**
     * Opens a new texture call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site table
     */
    public static EditorTextureCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorTextureCallSites(
                new EditorDynamicCallSiteTable(resolver, EditorTextureCallSites.class.getName()));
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
        return table.isClosed();
    }

    int boundHandleCount() {
        return table.boundHandleCount();
    }

    @Override
    public void close() {
        table.close();
    }

    VerifiedClassCheck appControllerClass() {
        return table.requireClassCheck("cubism.editor-model.app-controller.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh-source.class");
    }

    VerifiedClassCheck artMeshClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh.class");
    }

    VerifiedClassCheck blendClass() {
        return table.requireClassCheck("cubism.editor-model.blend.class");
    }

    VerifiedClassCheck editableMeshExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.editable-mesh-extension.class");
    }

    VerifiedClassCheck layerEntryClass() {
        return table.requireClassCheck("cubism.editor-model.layer-entry.class");
    }

    VerifiedClassCheck layerGroupClass() {
        return table.requireClassCheck("cubism.editor-model.layer-group.class");
    }

    VerifiedClassCheck layerIdentifierClass() {
        return table.requireClassCheck("cubism.editor-model.layer-identifier.class");
    }

    VerifiedClassCheck layerInputDataClass() {
        return table.requireClassCheck("cubism.editor-model.layer-input-data.class");
    }

    VerifiedClassCheck layerSelectorMapClass() {
        return table.requireClassCheck("cubism.editor-model.layer-selector-map.class");
    }

    VerifiedClassCheck layerClass() {
        return table.requireClassCheck("cubism.editor-model.layer.class");
    }

    VerifiedClassCheck layeredImageClass() {
        return table.requireClassCheck("cubism.editor-model.layered-image.class");
    }

    VerifiedClassCheck modelImageFilterEnvClass() {
        return table.requireClassCheck("cubism.editor-model.model-image-filter-env.class");
    }

    VerifiedClassCheck modelImageGroupClass() {
        return table.requireClassCheck("cubism.editor-model.model-image-group.class");
    }

    VerifiedClassCheck modelImageClass() {
        return table.requireClassCheck("cubism.editor-model.model-image.class");
    }

    VerifiedClassCheck modelingDocumentClass() {
        return table.requireClassCheck("cubism.editor-model.modeling-document.class");
    }

    VerifiedClassCheck psdBlendClass() {
        return table.requireClassCheck("cubism.editor-model.psd-blend.class");
    }

    VerifiedClassCheck psdDocumentClass() {
        return table.requireClassCheck("cubism.editor-model.psd-document.class");
    }

    VerifiedClassCheck psdImportProcessClass() {
        return table.requireClassCheck("cubism.editor-model.psd-import-process.class");
    }

    VerifiedClassCheck rectClass() {
        return table.requireClassCheck("cubism.editor-model.rect.class");
    }

    VerifiedClassCheck textureAtlasClass() {
        return table.requireClassCheck("cubism.editor-model.texture-atlas.class");
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-extension.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-model-image.class");
    }

    VerifiedClassCheck textureInputTextureAtlasRegionClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-texture-atlas-region.class");
    }

    VerifiedClassCheck undoListenerClass() {
        return table.requireClassCheck("cubism.editor-model.undo-listener.class");
    }

    VerifiedClassCheck textureAtlasEntryClass() {
        return table.requireClassCheck("cubism.texture-atlas.entry.class");
    }

    VerifiedConstructorCallSite newCaffineCreate() {
        return table.requireConstructor("cubism.editor-model.caffine.create");
    }

    VerifiedConstructorCallSite newConstValueConnectorCreate() {
        return table.requireConstructor("cubism.editor-model.const-value-connector.create");
    }

    VerifiedConstructorCallSite newEmptyFilterCreate() {
        return table.requireConstructor("cubism.editor-model.empty-filter.create");
    }

    VerifiedConstructorCallSite newFilterValueCreate() {
        return table.requireConstructor("cubism.editor-model.filter-value.create");
    }

    VerifiedConstructorCallSite newImageResourceCreate() {
        return table.requireConstructor("cubism.editor-model.image-resource.create");
    }

    VerifiedConstructorCallSite newLayerInputDataCreate() {
        return table.requireConstructor("cubism.editor-model.layer-input-data.create");
    }

    VerifiedConstructorCallSite newLayeredImageWrapperCreate() {
        return table.requireConstructor("cubism.editor-model.layered-image-wrapper.create");
    }

    VerifiedConstructorCallSite newLayeredImageCreate() {
        return table.requireConstructor("cubism.editor-model.layered-image.create");
    }

    VerifiedConstructorCallSite newLayeredImageFromPsd() {
        return table.requireConstructor("cubism.editor-model.layered-image.from-psd");
    }

    VerifiedConstructorCallSite newModelImageGroupCreate() {
        return table.requireConstructor("cubism.editor-model.model-image-group.create");
    }

    VerifiedConstructorCallSite newModelImageGuidCreate() {
        return table.requireConstructor("cubism.editor-model.model-image-guid.create");
    }

    VerifiedConstructorCallSite newModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.model-image.create");
    }

    VerifiedConstructorCallSite newTextureAtlasCreate() {
        return table.requireConstructor("cubism.editor-model.texture-atlas.create");
    }

    VerifiedConstructorCallSite newTextureInputExtensionCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-extension.create");
    }

    VerifiedConstructorCallSite newTextureInputModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-model-image.create");
    }

    VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-texture-atlas-region.create");
    }

    VerifiedConstructorCallSite newTextureUndoLayerInputCreate() {
        return table.requireConstructor("cubism.editor-model.texture-undo.layer-input.create");
    }

    VerifiedConstructorCallSite newTextureUndoRawImageCreate() {
        return table.requireConstructor("cubism.editor-model.texture-undo.raw-image.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveExtensionCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-extension.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-model-image-group.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-model-image.create");
    }

    VerifiedConstructorCallSite newUndoAddRemoveRawImageWrapperCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-raw-image-wrapper.create");
    }

    VerifiedConstructorCallSite newVerifyCollectorCreate() {
        return table.requireConstructor("cubism.editor-model.verify-collector.create");
    }

    VerifiedConstructorCallSite newTextureAtlasAffineCreate() {
        return table.requireConstructor("cubism.texture-atlas.affine.create");
    }

    VerifiedConstructorCallSite newTextureAtlasEntryCreate() {
        return table.requireConstructor("cubism.texture-atlas.entry.create");
    }

    VerifiedConstructorCallSite newTextureAtlasUndoCreate() {
        return table.requireConstructor("cubism.texture-atlas.undo.create");
    }

    VerifiedMethodCallSite editorCommandCanvasEditMode() {
        return table.requireMethod("cubism.editor-command.canvas.edit-mode");
    }

    VerifiedMethodCallSite editorCommandCanvasIsEditing() {
        return table.requireMethod("cubism.editor-command.canvas.is-editing");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return table.requireMethod("cubism.editor-model.app-controller.current-document");
    }

    VerifiedMethodCallSite artMeshSourceSetTexture() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTextureState() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-texture-state");
    }

    VerifiedMethodCallSite artMeshSourceSetUvs() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-uvs");
    }

    VerifiedMethodCallSite artMeshSourceTexture() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    VerifiedMethodCallSite artMeshSourceTextureState() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture-state");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artMeshSource() {
        return table.requireMethod("cubism.editor-model.art-mesh.source");
    }

    VerifiedMethodCallSite blendPsdValue() {
        return table.requireMethod("cubism.editor-model.blend.psd-value");
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return table.requireMethod("cubism.editor-model.cached-image-param.default");
    }

    VerifiedMethodCallSite cachedImageTexture() {
        return table.requireMethod("cubism.editor-model.cached-image.texture");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite completePackUpdateProject() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-project");
    }

    VerifiedMethodCallSite editableMeshExtensionLocked() {
        return table.requireMethod("cubism.editor-model.editable-mesh-extension.locked");
    }

    VerifiedMethodCallSite editableMeshExtensionOwner() {
        return table.requireMethod("cubism.editor-model.editable-mesh-extension.owner");
    }

    VerifiedMethodCallSite filterInstanceSetInput() {
        return table.requireMethod("cubism.editor-model.filter-instance.set-input");
    }

    VerifiedMethodCallSite filterSetAddFilter() {
        return table.requireMethod("cubism.editor-model.filter-set.add-filter");
    }

    VerifiedMethodCallSite filterSetConnectEnvOutput() {
        return table.requireMethod("cubism.editor-model.filter-set.connect-env-output");
    }

    VerifiedMethodCallSite filterSetVerify() {
        return table.requireMethod("cubism.editor-model.filter-set.verify");
    }

    VerifiedMethodCallSite filterValueId() {
        return table.requireMethod("cubism.editor-model.filter-value.id");
    }

    VerifiedMethodCallSite guidValue() {
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return table.requireMethod("cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite imageResourceHeight() {
        return table.requireMethod("cubism.editor-model.image-resource.height");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return table.requireMethod("cubism.editor-model.image-resource.image");
    }

    VerifiedMethodCallSite imageResourceWidth() {
        return table.requireMethod("cubism.editor-model.image-resource.width");
    }

    VerifiedMethodCallSite layerEntryBlend() {
        return table.requireMethod("cubism.editor-model.layer-entry.blend");
    }

    VerifiedMethodCallSite layerEntryClipping() {
        return table.requireMethod("cubism.editor-model.layer-entry.clipping");
    }

    VerifiedMethodCallSite layerEntryGuid() {
        return table.requireMethod("cubism.editor-model.layer-entry.guid");
    }

    VerifiedMethodCallSite layerEntryName() {
        return table.requireMethod("cubism.editor-model.layer-entry.name");
    }

    VerifiedMethodCallSite layerEntryOpacity() {
        return table.requireMethod("cubism.editor-model.layer-entry.opacity");
    }

    VerifiedMethodCallSite layerEntryTransparencyShapes() {
        return table.requireMethod("cubism.editor-model.layer-entry.transparency-shapes");
    }

    VerifiedMethodCallSite layerEntryVisible() {
        return table.requireMethod("cubism.editor-model.layer-entry.visible");
    }

    VerifiedMethodCallSite layerGroupChildren() {
        return table.requireMethod("cubism.editor-model.layer-group.children");
    }

    VerifiedMethodCallSite layerGroupLayerIdentifier() {
        return table.requireMethod("cubism.editor-model.layer-group.layer-identifier");
    }

    VerifiedMethodCallSite layerIdentifierId() {
        return table.requireMethod("cubism.editor-model.layer-identifier.id");
    }

    VerifiedMethodCallSite layerInputDataAffine() {
        return table.requireMethod("cubism.editor-model.layer-input-data.affine");
    }

    VerifiedMethodCallSite layerInputDataClippingOnTexturePx() {
        return table.requireMethod("cubism.editor-model.layer-input-data.clipping-on-texture-px");
    }

    VerifiedMethodCallSite layerInputDataLayer() {
        return table.requireMethod("cubism.editor-model.layer-input-data.layer");
    }

    VerifiedMethodCallSite layerSelectorMapGet() {
        return table.requireMethod("cubism.editor-model.layer-selector-map.get");
    }

    VerifiedMethodCallSite layerSelectorMapImageToLayerInput() {
        return table.requireMethod("cubism.editor-model.layer-selector-map.image-to-layer-input");
    }

    VerifiedMethodCallSite layerBounds() {
        return table.requireMethod("cubism.editor-model.layer.bounds");
    }

    VerifiedMethodCallSite layerLayerIdentifier() {
        return table.requireMethod("cubism.editor-model.layer.layer-identifier");
    }

    VerifiedMethodCallSite layeredImageWrapperImage() {
        return table.requireMethod("cubism.editor-model.layered-image-wrapper.image");
    }

    VerifiedMethodCallSite layeredImageWrapperImportTime() {
        return table.requireMethod("cubism.editor-model.layered-image-wrapper.import-time");
    }

    VerifiedMethodCallSite layeredImageWrapperModifiedTime() {
        return table.requireMethod("cubism.editor-model.layered-image-wrapper.modified-time");
    }

    VerifiedMethodCallSite layeredImageWrapperReplaced() {
        return table.requireMethod("cubism.editor-model.layered-image-wrapper.replaced");
    }

    VerifiedMethodCallSite layeredImageChildren() {
        return table.requireMethod("cubism.editor-model.layered-image.children");
    }

    VerifiedMethodCallSite layeredImageGuid() {
        return table.requireMethod("cubism.editor-model.layered-image.guid");
    }

    VerifiedMethodCallSite layeredImageHeight() {
        return table.requireMethod("cubism.editor-model.layered-image.height");
    }

    VerifiedMethodCallSite layeredImageName() {
        return table.requireMethod("cubism.editor-model.layered-image.name");
    }

    VerifiedMethodCallSite layeredImagePsdDoc() {
        return table.requireMethod("cubism.editor-model.layered-image.psd-doc");
    }

    VerifiedMethodCallSite layeredImagePsdFile() {
        return table.requireMethod("cubism.editor-model.layered-image.psd-file");
    }

    VerifiedMethodCallSite layeredImageSavePsd() {
        return table.requireMethod("cubism.editor-model.layered-image.save-psd");
    }

    VerifiedMethodCallSite layeredImageWidth() {
        return table.requireMethod("cubism.editor-model.layered-image.width");
    }

    VerifiedMethodCallSite modelImageFilterEnvCurrentImageGuid() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.current-image-guid");
    }

    VerifiedMethodCallSite modelImageFilterEnvHasCurrentImageGuid() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.has-current-image-guid");
    }

    VerifiedMethodCallSite modelImageFilterEnvHasLayerInputData() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.has-layer-input-data");
    }

    VerifiedMethodCallSite modelImageFilterEnvLayerInputData() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.layer-input-data");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputImage() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.output-image");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputTransform() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.output-transform");
    }

    VerifiedMethodCallSite modelImageFilterEnvSetCurrentImageGuid() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.set-current-image-guid");
    }

    VerifiedMethodCallSite modelImageGroupAddLinkedLayeredImage() {
        return table.requireMethod("cubism.editor-model.model-image-group.add-linked-layered-image");
    }

    VerifiedMethodCallSite modelImageGroupGroupName() {
        return table.requireMethod("cubism.editor-model.model-image-group.group-name");
    }

    VerifiedMethodCallSite modelImageGroupLinkedRawImageGuids() {
        return table.requireMethod("cubism.editor-model.model-image-group.linked-raw-image-guids");
    }

    VerifiedMethodCallSite modelImageGroupMemo() {
        return table.requireMethod("cubism.editor-model.model-image-group.memo");
    }

    VerifiedMethodCallSite modelImageGroupModelImages() {
        return table.requireMethod("cubism.editor-model.model-image-group.model-images");
    }

    VerifiedMethodCallSite modelImageCurrentLayerInputData() {
        return table.requireMethod("cubism.editor-model.model-image.current-layer-input-data");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return table.requireMethod("cubism.editor-model.model-image.guid");
    }

    VerifiedMethodCallSite modelImageHeight() {
        return table.requireMethod("cubism.editor-model.model-image.height");
    }

    VerifiedMethodCallSite modelImageInputFilter() {
        return table.requireMethod("cubism.editor-model.model-image.input-filter");
    }

    VerifiedMethodCallSite modelImageInputFilterEnv() {
        return table.requireMethod("cubism.editor-model.model-image.input-filter-env");
    }

    VerifiedMethodCallSite modelImageLinkedRawImageGuids() {
        return table.requireMethod("cubism.editor-model.model-image.linked-raw-image-guids");
    }

    VerifiedMethodCallSite modelImageMemo() {
        return table.requireMethod("cubism.editor-model.model-image.memo");
    }

    VerifiedMethodCallSite modelImageName() {
        return table.requireMethod("cubism.editor-model.model-image.name");
    }

    VerifiedMethodCallSite modelImageReset() {
        return table.requireMethod("cubism.editor-model.model-image.reset");
    }

    VerifiedMethodCallSite modelImageSetMemo() {
        return table.requireMethod("cubism.editor-model.model-image.set-memo");
    }

    VerifiedMethodCallSite modelImageWidth() {
        return table.requireMethod("cubism.editor-model.model-image.width");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return table.requireMethod("cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return table.requireMethod("cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return table.requireMethod("cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return table.requireMethod("cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite parameterControllableSourceAllParentDeformers() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.all-parent-deformers");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite psdBlendKey() {
        return table.requireMethod("cubism.editor-model.psd-blend.key");
    }

    VerifiedMethodCallSite psdDocumentParseFile() {
        return table.requireMethod("cubism.editor-model.psd-document.parse-file");
    }

    VerifiedMethodCallSite psdImportProcessReplace() {
        return table.requireMethod("cubism.editor-model.psd-import-process.replace");
    }

    VerifiedMethodCallSite psdRawImageExport() {
        return table.requireMethod("cubism.editor-model.psd.raw-image.export");
    }

    VerifiedMethodCallSite rectHeight() {
        return table.requireMethod("cubism.editor-model.rect.height");
    }

    VerifiedMethodCallSite rectWidth() {
        return table.requireMethod("cubism.editor-model.rect.width");
    }

    VerifiedMethodCallSite rectX() {
        return table.requireMethod("cubism.editor-model.rect.x");
    }

    VerifiedMethodCallSite rectY() {
        return table.requireMethod("cubism.editor-model.rect.y");
    }

    VerifiedMethodCallSite textureAtlasGuid() {
        return table.requireMethod("cubism.editor-model.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureAtlasAtlasVersion() {
        return table.requireMethod("cubism.editor-model.texture-atlas.atlas-version");
    }

    VerifiedMethodCallSite textureAtlasCachedAtlasImage() {
        return table.requireMethod("cubism.editor-model.texture-atlas.cached-atlas-image");
    }

    VerifiedMethodCallSite textureAtlasGuid_method() {
        return table.requireMethod("cubism.editor-model.texture-atlas.guid");
    }

    VerifiedMethodCallSite textureAtlasHeight() {
        return table.requireMethod("cubism.editor-model.texture-atlas.height");
    }

    VerifiedMethodCallSite textureAtlasLockCachedAtlasImage() {
        return table.requireMethod("cubism.editor-model.texture-atlas.lock-cached-atlas-image");
    }

    VerifiedMethodCallSite textureAtlasModelImages() {
        return table.requireMethod("cubism.editor-model.texture-atlas.model-images");
    }

    VerifiedMethodCallSite textureAtlasName() {
        return table.requireMethod("cubism.editor-model.texture-atlas.name");
    }

    VerifiedMethodCallSite textureAtlasWidth() {
        return table.requireMethod("cubism.editor-model.texture-atlas.width");
    }

    VerifiedMethodCallSite textureHandlerAddModelImageGroup() {
        return table.requireMethod("cubism.editor-model.texture-handler.add-model-image-group");
    }

    VerifiedMethodCallSite textureHandlerAddTextureAtlas() {
        return table.requireMethod("cubism.editor-model.texture-handler.add-texture-atlas");
    }

    VerifiedMethodCallSite textureHandlerGenerateRawImagesFromAtlas() {
        return table.requireMethod("cubism.editor-model.texture-handler.generate-raw-images-from-atlas");
    }

    VerifiedMethodCallSite textureHandlerRemoveModelImage() {
        return table.requireMethod("cubism.editor-model.texture-handler.remove-model-image");
    }

    VerifiedMethodCallSite textureHandlerRemoveRawImage() {
        return table.requireMethod("cubism.editor-model.texture-handler.remove-raw-image");
    }

    VerifiedMethodCallSite textureHandlerRemoveTextureAtlas() {
        return table.requireMethod("cubism.editor-model.texture-handler.remove-texture-atlas");
    }

    VerifiedMethodCallSite textureInputExtensionAddInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.add-input");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.current-input");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.current-texture-input-data");
    }

    VerifiedMethodCallSite textureInputExtensionInputs() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.inputs");
    }

    VerifiedMethodCallSite textureInputExtensionModelImageInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.model-image-input");
    }

    VerifiedMethodCallSite textureInputExtensionRemoveInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.remove-input");
    }

    VerifiedMethodCallSite textureInputExtensionSetCurrentInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.set-current-input");
    }

    VerifiedMethodCallSite textureInputExtensionTextureAtlasInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.texture-atlas-input");
    }

    VerifiedMethodCallSite textureInputExtensionTextureInputs() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.texture-inputs");
    }

    VerifiedMethodCallSite textureInputExtensionUpdateArtMeshSourceUvs() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs");
    }

    VerifiedMethodCallSite textureInputModelImageCachedImage() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.cached-image");
    }

    VerifiedMethodCallSite textureInputModelImageModelImage() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.model-image");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid() {
        return table.requireMethod("cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureInputCachedImage() {
        return table.requireMethod("cubism.editor-model.texture-input.cached-image");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return table.requireMethod("cubism.editor-model.texture-manager.all-model-images");
    }

    VerifiedMethodCallSite textureManagerArtMeshUsableModelImageGroups() {
        return table.requireMethod("cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups");
    }

    VerifiedMethodCallSite textureManagerChangeInputToAtlas() {
        return table.requireMethod("cubism.editor-model.texture-manager.change-input-to-atlas");
    }

    VerifiedMethodCallSite textureManagerChangeInputToModelImage() {
        return table.requireMethod("cubism.editor-model.texture-manager.change-input-to-model-image");
    }

    VerifiedMethodCallSite textureManagerHandler() {
        return table.requireMethod("cubism.editor-model.texture-manager.handler");
    }

    VerifiedMethodCallSite textureManagerIsModelImageMode() {
        return table.requireMethod("cubism.editor-model.texture-manager.is-model-image-mode");
    }

    VerifiedMethodCallSite textureManagerModelImageGroups() {
        return table.requireMethod("cubism.editor-model.texture-manager.model-image-groups");
    }

    VerifiedMethodCallSite textureManagerPreviewReductionRatio() {
        return table.requireMethod("cubism.editor-model.texture-manager.preview-reduction-ratio");
    }

    VerifiedMethodCallSite textureManagerRawImages() {
        return table.requireMethod("cubism.editor-model.texture-manager.raw-images");
    }

    VerifiedMethodCallSite textureManagerSetPreviewReductionRatio() {
        return table.requireMethod("cubism.editor-model.texture-manager.set-preview-reduction-ratio");
    }

    VerifiedMethodCallSite textureManagerTextureAtlases() {
        return table.requireMethod("cubism.editor-model.texture-manager.texture-atlases");
    }

    VerifiedMethodCallSite textureUndoForceRedo() {
        return table.requireMethod("cubism.editor-model.texture-undo.force-redo");
    }

    VerifiedMethodCallSite textureUndoUndo() {
        return table.requireMethod("cubism.editor-model.texture-undo.undo");
    }

    VerifiedMethodCallSite textureWrite() {
        return table.requireMethod("cubism.editor-model.texture.write");
    }

    VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return table.requireMethod("cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return table.requireMethod("cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return table.requireMethod("cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite uuUndoLocalSimpleCreate() {
        return table.requireMethod("cubism.editor-model.uu-undo.local-simple-create");
    }

    VerifiedMethodCallSite textureAtlasAffineTranslate() {
        return table.requireMethod("cubism.texture-atlas.affine.translate");
    }

    VerifiedMethodCallSite textureAtlasAtlasEntries() {
        return table.requireMethod("cubism.texture-atlas.atlas.entries");
    }

    VerifiedMethodCallSite textureAtlasEntryImage() {
        return table.requireMethod("cubism.texture-atlas.entry.image");
    }

    VerifiedMethodCallSite textureAtlasEntryTransform() {
        return table.requireMethod("cubism.texture-atlas.entry.transform");
    }

    VerifiedMethodCallSite textureAtlasImageGuid() {
        return table.requireMethod("cubism.texture-atlas.image.guid");
    }

    VerifiedMethodCallSite textureAtlasTextureInputRelinkRebuild() {
        return table.requireMethod("cubism.texture-atlas.texture-input-relink.rebuild");
    }

    VerifiedMethodCallSite textureAtlasTextureManagerChangeInputToAtlas() {
        return table.requireMethod("cubism.texture-atlas.texture-manager.change-input-to-atlas");
    }

    VerifiedMethodCallSite textureAtlasTextureManagerReinitInput() {
        return table.requireMethod("cubism.texture-atlas.texture-manager.reinit-input");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return table.requireMethod("cubism.texture-atlas.undo.force-redo");
    }

    VerifiedMethodCallSite textureWrite_method() {
        return table.requireMethod("cubism.texture.write");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return table.requireStaticField("cubism.editor-model.cached-image-param.companion");
    }

    VerifiedFieldHandle imageColorTypeIntArgb() {
        return table.requireStaticField("cubism.editor-model.image-color-type.int-argb");
    }

    VerifiedFieldHandle imageResourceByteDataBytes() {
        return table.requireStaticField("cubism.editor-model.image-resource.byte-data-bytes");
    }

    VerifiedFieldHandle imageResourceLoadedBytes() {
        return table.requireStaticField("cubism.editor-model.image-resource.loaded-bytes");
    }

    VerifiedFieldHandle imageResourceLoadedCount() {
        return table.requireStaticField("cubism.editor-model.image-resource.loaded-count");
    }

    VerifiedFieldHandle modelImageFilterEnvCompanion() {
        return table.requireStaticField("cubism.editor-model.model-image-filter-env.companion");
    }

    VerifiedFieldHandle psdDocumentCompanion() {
        return table.requireStaticField("cubism.editor-model.psd-document.companion");
    }

    VerifiedFieldHandle psdImportProcessInstance() {
        return table.requireStaticField("cubism.editor-model.psd-import-process.instance");
    }

    VerifiedFieldHandle textureStateModelImage() {
        return table.requireStaticField("cubism.editor-model.texture-state.model-image");
    }

    VerifiedFieldHandle textureStateTextureAtlas() {
        return table.requireStaticField("cubism.editor-model.texture-state.texture-atlas");
    }

    VerifiedFieldHandle uuUndoInstance() {
        return table.requireStaticField("cubism.editor-model.uu-undo.instance");
    }

    VerifiedFieldHandle textureAtlasTextureInputRelinkHelperInstance() {
        return table.requireStaticField("cubism.texture-atlas.texture-input-relink.helper-instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelSourceVerifyStatic() {
        return table.requireStaticMethod("cubism.editor-model.model-source.verify");
    }

    VerifiedMethodCallSite psdProgressDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-model.psd-progress.default");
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
}
