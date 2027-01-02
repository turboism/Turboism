package dev.turboism.adapter.cubism.permission;

import dev.turboism.psd.PsdExportHost;
import dev.turboism.psd.PsdReplaceHost;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Package-private delegate for permission-checked texture, PSD, part, and alias views. */
final class PermissionCheckedModelTexturesAndPartsDelegate {
    private static final String GROUP_IMAGES = "model.textures.withImageGroup";
    private static final String EXPORT_RAW_IMAGE_PSD_OPERATION = "model.textures.exportRawImagePsd";

    private final PermissionCheckedFacadeSupport facade;
    private final PermissionCheckedModel ownerModel;
    private final Object wrapperOwner;
    private final CubismModel delegate;

    PermissionCheckedModelTexturesAndPartsDelegate(
            final PermissionCheckedFacadeSupport facade,
            final PermissionCheckedModel ownerModel,
            final Object wrapperOwner,
            final CubismModel delegate) {
        this.facade = facade;
        this.ownerModel = ownerModel;
        this.wrapperOwner = wrapperOwner;
        this.delegate = delegate;
    }

    dev.turboism.sdk.cubism.model.ModelTextures textures() {
        facade.requireModelRead("model.textures");
        final dev.turboism.sdk.cubism.model.ModelTextures textures = delegate.textures();
        return new dev.turboism.sdk.cubism.model.ModelTextures() {
            @Override
            public List<dev.turboism.sdk.cubism.model.RawTexture> rawImages() {
                facade.requireModelRead("model.textures.rawImages");
                return textures.rawImages();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.ModelImageGroup> modelImageGroups() {
                facade.requireModelRead("model.textures.modelImageGroups");
                return textures.modelImageGroups();
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.AtlasTexture> textureAtlases() {
                facade.requireModelRead("model.textures.textureAtlases");
                return textures.textureAtlases();
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.TexturePixels> atlasPixels(
                    final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
                facade.requireModelRead("model.textures.atlasPixels");
                return textures.atlasPixels(java.util.Objects.requireNonNull(id, "id"));
            }

            @Override
            public dev.turboism.sdk.cubism.model.TextureRelationsSnapshot relations() {
                facade.requireModelRead("model.textures.relations");
                return textures.relations();
            }

            @Override
            public dev.turboism.sdk.cubism.model.TextureSourcesSnapshot sources(
                    final dev.turboism.sdk.cubism.model.TextureSourceQuery query) {
                facade.requireModelRead("model.textures.sources");
                return textures.sources(java.util.Objects.requireNonNull(query, "query"));
            }

            @Override
            public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdExportResult> exportRawImagePsd(
                    final dev.turboism.sdk.cubism.id.RawImageId source) {
                facade.requireModelRead(EXPORT_RAW_IMAGE_PSD_OPERATION);
                facade.requireFileWrite(EXPORT_RAW_IMAGE_PSD_OPERATION);
                final dev.turboism.sdk.cubism.id.RawImageId rawImage =
                        java.util.Objects.requireNonNull(source, "source");
                final RuntimePsdExportService exportService = facade.psdExportService();
                if (exportService != null && textures instanceof PsdExportHost exportHost) {
                    return exportService.exportRawImagePsd(exportHost, rawImage);
                }
                return facade.runProgrammaticExportAsync(
                        ExportLifecycleEvent.Kind.TEXTURE_PSD,
                        ExportLifecycleEvent.Origin.SDK_PSD_EXPORT,
                        delegate.id().value(),
                        Optional.empty(),
                        EXPORT_RAW_IMAGE_PSD_OPERATION,
                        () -> textures.exportRawImagePsd(rawImage),
                        result -> result != null
                                && result.status() == dev.turboism.sdk.cubism.psd.PsdExportResult.Status.EXPORTED);
            }

            @Override
            public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdReplaceResult>
                    replaceRawImagePsd(
                            final dev.turboism.sdk.cubism.id.RawImageId target,
                            final dev.turboism.sdk.cubism.psd.PsdEditFile file,
                            final dev.turboism.sdk.cubism.psd.PsdFileRevision revision) {
                facade.requireModelWrite("model.textures.replaceRawImagePsd");
                facade.requireFileRead("model.textures.replaceRawImagePsd");
                facade.requireFileWrite("model.textures.replaceRawImagePsd");
                final dev.turboism.sdk.cubism.id.RawImageId rawImage =
                        java.util.Objects.requireNonNull(target, "target");
                final dev.turboism.sdk.cubism.psd.PsdEditFile editFile = java.util.Objects.requireNonNull(file, "file");
                final dev.turboism.sdk.cubism.psd.PsdFileRevision token =
                        java.util.Objects.requireNonNull(revision, "revision");
                final RuntimePsdReplaceService replaceService = facade.psdReplaceService();
                final Object vetoGuardedDelegate =
                        replaceService != null && textures instanceof PsdReplaceHost ? textures : null;
                return facade.runVetoGuardedSemantic(
                        vetoGuardedDelegate,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> {
                            if (replaceService != null && textures instanceof PsdReplaceHost replaceHost) {
                                return replaceService.replaceRawImagePsd(replaceHost, rawImage, editFile, token);
                            }
                            return textures.replaceRawImagePsd(rawImage, editFile, token);
                        });
            }

            @Override
            public void addModelImageGroup(final String name) {
                facade.requireModelWrite("model.textures.addModelImageGroup");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.addModelImageGroup(name));
            }

            @Override
            public void removeModelImage(final dev.turboism.sdk.cubism.id.ModelImageId id) {
                facade.requireModelWrite("model.textures.removeModelImage");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeModelImage(id));
            }

            @Override
            public dev.turboism.sdk.cubism.id.TextureAtlasId addTextureAtlas(
                    final String name, final int widthPixels, final int heightPixels) {
                facade.requireModelWrite("model.textures.addTextureAtlas");
                return facade.runVetoGuardedSemantic(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.addTextureAtlas(name, widthPixels, heightPixels));
            }

            @Override
            public void removeTextureAtlas(final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
                facade.requireModelWrite("model.textures.removeTextureAtlas");
                facade.runVetoGuardedSemanticConfirmed(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeTextureAtlas(id));
            }

            @Override
            public void resizeTextureAtlas(
                    final dev.turboism.sdk.cubism.id.TextureAtlasId id, final int widthPixels, final int heightPixels) {
                facade.requireModelWrite("model.textures.resizeTextureAtlas");
                facade.runVetoGuardedSemanticConfirmed(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.resizeTextureAtlas(id, widthPixels, heightPixels));
            }

            @Override
            public void removeRawImage(final dev.turboism.sdk.cubism.id.RawImageId id) {
                facade.requireModelWrite("model.textures.removeRawImage");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.removeRawImage(id));
            }

            @Override
            public boolean supportsAppendTextureAtlasPages() {
                facade.requireModelRead("model.textures.supportsAppendTextureAtlasPages");
                return textures.supportsAppendTextureAtlasPages();
            }

            @Override
            public List<dev.turboism.sdk.cubism.id.TextureAtlasId> appendTextureAtlasPages(
                    final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan plan) {
                facade.requireModelWrite("model.textures.appendTextureAtlasPages");
                final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan checked =
                        java.util.Objects.requireNonNull(plan, "plan");
                return facade.runVetoGuardedSemantic(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.appendTextureAtlasPages(checked));
            }

            @Override
            public void withImageGroup(
                    final String groupName,
                    final List<dev.turboism.sdk.cubism.model.AuthorizedImageContent> images,
                    final Runnable work) {
                facade.requireModelWrite(GROUP_IMAGES);
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.withImageGroup(groupName, images, work));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageBinding registerImageAndBind(
                    final dev.turboism.sdk.cubism.model.AuthorizedImageContent image,
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelWrite("model.textures.registerImageAndBind");
                final dev.turboism.sdk.cubism.model.ModelImageBinding[] bound =
                        new dev.turboism.sdk.cubism.model.ModelImageBinding[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REGISTER_MODEL_IMAGE,
                        ownerModel.id().value(),
                        () -> bound[0] = textures.registerImageAndBind(image, target));
                return bound[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageBinding registerImageAndRebind(
                    final dev.turboism.sdk.cubism.model.AuthorizedImageContent image,
                    final dev.turboism.sdk.cubism.id.ArtMeshId target,
                    final boolean syncSourceUvs,
                    final boolean removePreviousInputs) {
                facade.requireModelWrite("model.textures.registerImageAndRebind");
                final dev.turboism.sdk.cubism.model.ModelImageBinding[] bound =
                        new dev.turboism.sdk.cubism.model.ModelImageBinding[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REGISTER_MODEL_IMAGE,
                        ownerModel.id().value(),
                        () -> bound[0] =
                                textures.registerImageAndRebind(image, target, syncSourceUvs, removePreviousInputs));
                return bound[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageBinding bindModelImage(
                    final dev.turboism.sdk.cubism.id.ModelImageId image,
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelWrite("model.textures.bindModelImage");
                final dev.turboism.sdk.cubism.model.ModelImageBinding[] bound =
                        new dev.turboism.sdk.cubism.model.ModelImageBinding[1];
                facade.runSemanticConfirmed(
                        CubismOperation.BIND_MODEL_IMAGE,
                        ownerModel.id().value(),
                        () -> bound[0] = textures.bindModelImage(image, target));
                return bound[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindModelImage(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target,
                    final dev.turboism.sdk.cubism.id.ModelImageId image,
                    final boolean syncSourceUvs,
                    final boolean removePreviousInputs) {
                facade.requireModelWrite("model.textures.rebindModelImage");
                final dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[] updated =
                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs[1];
                facade.runSemanticConfirmed(
                        CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT,
                        ownerModel.id().value(),
                        () -> updated[0] =
                                textures.rebindModelImage(target, image, syncSourceUvs, removePreviousInputs));
                return updated[0];
            }

            @Override
            public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindTextureAtlasRegion(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target,
                    final dev.turboism.sdk.cubism.id.TextureAtlasId atlas,
                    final boolean syncSourceUvs,
                    final boolean removePreviousInputs) {
                facade.requireModelWrite("model.textures.rebindTextureAtlasRegion");
                return facade.runVetoGuardedSemantic(
                        textures,
                        CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT,
                        ownerModel.id().value(),
                        () -> textures.rebindTextureAtlasRegion(target, atlas, syncSourceUvs, removePreviousInputs));
            }

            @Override
            public java.util.Optional<dev.turboism.sdk.cubism.model.ArtMeshTextureInput> textureInput(
                    final dev.turboism.sdk.cubism.id.ArtMeshId target) {
                facade.requireModelRead("model.textures.textureInput");
                return textures.textureInput(target);
            }

            @Override
            public java.util.Map<
                            dev.turboism.sdk.cubism.id.ArtMeshId,
                            java.util.Optional<dev.turboism.sdk.cubism.model.ArtMeshTextureInput>>
                    textureInputs(final java.util.Collection<dev.turboism.sdk.cubism.id.ArtMeshId> targets) {
                facade.requireModelRead("model.textures.textureInputs");
                return textures.textureInputs(targets);
            }

            @Override
            public boolean supportsTextureInputModeControl() {
                facade.requireModelRead("model.textures.supportsTextureInputModeControl");
                return textures.supportsTextureInputModeControl();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode textureInputMode() {
                facade.requireModelRead("model.textures.textureInputMode");
                return textures.textureInputMode();
            }

            @Override
            public void setTextureInputMode(final dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode mode) {
                facade.requireModelWrite("model.textures.setTextureInputMode");
                final dev.turboism.sdk.cubism.model.ModelTextures.TextureInputMode checked =
                        java.util.Objects.requireNonNull(mode, "mode");
                facade.runVetoGuardedSemanticConfirmed(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.setTextureInputMode(checked));
            }

            @Override
            public boolean supportsPreviewReductionRatioControl() {
                facade.requireModelRead("model.textures.supportsPreviewReductionRatioControl");
                return textures.supportsPreviewReductionRatioControl();
            }

            @Override
            public int previewReductionRatio() {
                facade.requireModelRead("model.textures.previewReductionRatio");
                return textures.previewReductionRatio();
            }

            @Override
            public void setPreviewReductionRatio(final int ratio) {
                facade.requireModelWrite("model.textures.setPreviewReductionRatio");
                facade.runVetoGuardedSemanticConfirmed(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.setPreviewReductionRatio(ratio));
            }

            @Override
            public boolean supportsGenerateRawImagesFromTextureAtlas() {
                facade.requireModelRead("model.textures.supportsGenerateRawImagesFromTextureAtlas");
                return textures.supportsGenerateRawImagesFromTextureAtlas();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelTextures.RawImagesFromAtlasResult
                    generateRawImagesFromTextureAtlas(final List<dev.turboism.sdk.cubism.id.ArtMeshId> targets) {
                facade.requireModelWrite("model.textures.generateRawImagesFromTextureAtlas");
                final List<dev.turboism.sdk.cubism.id.ArtMeshId> checked =
                        java.util.Objects.requireNonNull(targets, "targets");
                return facade.runVetoGuardedSemantic(
                        textures,
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.generateRawImagesFromTextureAtlas(checked));
            }

            @Override
            public boolean supportsModelImageInputAuthoring() {
                facade.requireModelRead("model.textures.supportsModelImageInputAuthoring");
                return textures.supportsModelImageInputAuthoring();
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageRelation switchModelImageRawSource(
                    final dev.turboism.sdk.cubism.id.ModelImageId modelImageId,
                    final dev.turboism.sdk.cubism.id.RawImageId rawImageId) {
                facade.requireModelWrite("model.textures.switchModelImageRawSource");
                final dev.turboism.sdk.cubism.id.ModelImageId checkedModelImage =
                        java.util.Objects.requireNonNull(modelImageId, "modelImageId");
                final dev.turboism.sdk.cubism.id.RawImageId checkedRawImage =
                        java.util.Objects.requireNonNull(rawImageId, "rawImageId");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.switchModelImageRawSource(checkedModelImage, checkedRawImage));
            }

            @Override
            public dev.turboism.sdk.cubism.model.ModelImageRelation updateModelImageLayerInputs(
                    final dev.turboism.sdk.cubism.id.ModelImageId modelImageId,
                    final dev.turboism.sdk.cubism.id.RawImageId rawImageId,
                    final List<dev.turboism.sdk.cubism.id.RawLayerId> layerIds) {
                facade.requireModelWrite("model.textures.updateModelImageLayerInputs");
                final dev.turboism.sdk.cubism.id.ModelImageId checkedModelImage =
                        java.util.Objects.requireNonNull(modelImageId, "modelImageId");
                final dev.turboism.sdk.cubism.id.RawImageId checkedRawImage =
                        java.util.Objects.requireNonNull(rawImageId, "rawImageId");
                final List<dev.turboism.sdk.cubism.id.RawLayerId> checkedLayers =
                        java.util.Objects.requireNonNull(layerIds, "layerIds");
                return facade.runSemanticWithOutcome(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.updateModelImageLayerInputs(checkedModelImage, checkedRawImage, checkedLayers));
            }

            @Override
            public void setModelImageMemo(
                    final dev.turboism.sdk.cubism.id.ModelImageId modelImageId, final String memo) {
                facade.requireModelWrite("model.textures.setModelImageMemo");
                final dev.turboism.sdk.cubism.id.ModelImageId checkedModelImage =
                        java.util.Objects.requireNonNull(modelImageId, "modelImageId");
                final String checkedMemo = java.util.Objects.requireNonNull(memo, "memo");
                facade.runSemanticConfirmed(
                        CubismOperation.UPDATE_MODEL_TEXTURES,
                        delegate.id().value(),
                        () -> textures.setModelImageMemo(checkedModelImage, checkedMemo));
            }
        };
    }

    dev.turboism.sdk.cubism.model.Parts parts() {
        facade.requireModelRead("model.parts");
        final dev.turboism.sdk.cubism.model.Parts parts = delegate.parts();
        return new dev.turboism.sdk.cubism.model.Parts() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Part> all() {
                facade.requireModelRead("model.parts.all");
                return parts.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Part)
                                new PermissionCheckedPart(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part find(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelRead("model.parts.find");
                return new PermissionCheckedPart(facade, wrapperOwner, parts.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.add");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part added = facade.runVetoGuardedSemantic(
                        delegate, CubismOperation.MANAGE_PARTS, subject, () -> parts.add(id));
                return new PermissionCheckedPart(facade, wrapperOwner, added);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(
                    final dev.turboism.sdk.cubism.model.PartId id,
                    final dev.turboism.sdk.cubism.model.PartId parentId) {
                facade.requireModelWrite("model.parts.add");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part added = facade.runVetoGuardedSemantic(
                        delegate, CubismOperation.MANAGE_PARTS, subject, () -> parts.add(id, parentId));
                return new PermissionCheckedPart(facade, wrapperOwner, added);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part copy(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.copy");
                final String subject = id != null ? id.value() : delegate.id().value();
                final dev.turboism.sdk.cubism.model.Part copied = facade.runVetoGuardedSemantic(
                        delegate, CubismOperation.MANAGE_PARTS, subject, () -> parts.copy(id));
                return new PermissionCheckedPart(facade, wrapperOwner, copied);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.PartId id) {
                facade.requireModelWrite("model.parts.remove");
                final String subject = id != null ? id.value() : delegate.id().value();
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_PARTS, subject, () -> parts.remove(id));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part create(
                    final String name, final dev.turboism.sdk.cubism.model.Part parent, final int index) {
                facade.requireModelWrite("model.parts.create");
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final dev.turboism.sdk.cubism.model.Part created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARTS,
                        delegate.id().value(),
                        () -> parts.create(name, unwrappedParent, index));
                return new PermissionCheckedPart(facade, wrapperOwner, created);
            }

            @Override
            public List<dev.turboism.sdk.cubism.model.Part> createMany(
                    final List<String> names, final dev.turboism.sdk.cubism.model.Part parent) {
                facade.requireModelWrite("model.parts.createMany");
                final List<String> checkedNames = List.copyOf(names);
                final dev.turboism.sdk.cubism.model.Part unwrappedParent =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, parent);
                final List<dev.turboism.sdk.cubism.model.Part> created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_PARTS,
                        delegate.id().value(),
                        () -> parts.createMany(checkedNames, unwrappedParent));
                return created.stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Part)
                                new PermissionCheckedPart(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Part part) {
                facade.requireModelWrite("model.parts.remove");
                final dev.turboism.sdk.cubism.model.Part unwrapped =
                        PermissionCheckedUnwrappers.unwrapPart(wrapperOwner, part);
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_PARTS, unwrapped.id().value(), () -> parts.remove(unwrapped));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part create(final String name) {
                return create(name, null, -1);
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(final String id) {
                return add(new dev.turboism.sdk.cubism.model.PartId(id));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Part add(
                    final String id, final dev.turboism.sdk.cubism.model.PartId parentId) {
                return add(new dev.turboism.sdk.cubism.model.PartId(id), parentId);
            }

            @Override
            public dev.turboism.sdk.cubism.model.PartPackageSummary inspectPackage(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile) {
                return facade.partPackages().inspect(sourceFile);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult exportPackage(
                    final dev.turboism.sdk.ui.UserFileHandle destination,
                    final dev.turboism.sdk.cubism.command.EditorOverwritePolicy overwritePolicy,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions options) {
                return facade.partPackages().exportParts(destination, overwritePolicy, options);
            }

            @Override
            public dev.turboism.sdk.cubism.command.EditorCommandResult importPackage(
                    final dev.turboism.sdk.ui.UserFileHandle sourceFile,
                    final dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions options) {
                return facade.partPackages().importParts(sourceFile, options);
            }
        };
    }

    dev.turboism.sdk.cubism.model.Aliases aliases() {
        facade.requireModelRead("model.aliases");
        final dev.turboism.sdk.cubism.model.Aliases values = delegate.aliases();
        return new dev.turboism.sdk.cubism.model.Aliases() {
            @Override
            public List<dev.turboism.sdk.cubism.model.Alias> all() {
                facade.requireModelRead("model.aliases.all");
                return values.all().stream()
                        .map(value -> (dev.turboism.sdk.cubism.model.Alias)
                                new PermissionCheckedAlias(facade, wrapperOwner, value))
                        .toList();
            }

            @Override
            public dev.turboism.sdk.cubism.model.Alias find(final dev.turboism.sdk.cubism.model.AliasId id) {
                facade.requireModelRead("model.aliases.find");
                return new PermissionCheckedAlias(facade, wrapperOwner, values.find(Objects.requireNonNull(id, "id")));
            }

            @Override
            public dev.turboism.sdk.cubism.model.Alias create(
                    final String name,
                    final java.util.Optional<dev.turboism.sdk.cubism.model.PartId> parentPartId,
                    final dev.turboism.sdk.cubism.model.ModelObjectReference referenceObject) {
                facade.requireModelWrite("model.aliases.create");
                final String targetName = Objects.requireNonNull(name, "name");
                final dev.turboism.sdk.cubism.model.Alias created = facade.runVetoGuardedSemantic(
                        delegate,
                        CubismOperation.MANAGE_ALIASES,
                        targetName,
                        () -> values.create(targetName, parentPartId, referenceObject),
                        Objects::nonNull);
                return new PermissionCheckedAlias(facade, wrapperOwner, created);
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.Alias alias) {
                facade.requireModelWrite("model.aliases.remove");
                final dev.turboism.sdk.cubism.model.Alias target =
                        Objects.requireNonNull(alias, "alias") instanceof PermissionCheckedAlias wrapped
                                ? wrapped.delegate
                                : alias;
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_ALIASES, target.id().value(), () -> values.remove(target));
            }

            @Override
            public void remove(final dev.turboism.sdk.cubism.model.AliasId id) {
                facade.requireModelWrite("model.aliases.remove");
                final dev.turboism.sdk.cubism.model.AliasId targetId = Objects.requireNonNull(id, "id");
                facade.runVetoGuardedSemanticConfirmed(
                        delegate, CubismOperation.MANAGE_ALIASES, targetId.value(), () -> values.remove(targetId));
            }

            @Override
            public java.util.Optional<String> providerVersion() {
                facade.requireModelRead("model.aliases.providerVersion");
                return values.providerVersion();
            }
        };
    }
}
