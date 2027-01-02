package dev.turboism.adapter.host;

import java.util.List;
import java.util.Objects;

final class SessionModelTextures
        implements dev.turboism.sdk.cubism.model.ModelTextures,
                dev.turboism.psd.PsdExportHost,
                dev.turboism.psd.PsdReplaceHost,
                dev.turboism.psd.PsdSessionBoundHost,
                dev.turboism.core.event.DeferredSemanticLifecycleScope.ConditionalVetoGuarded {
    private final DynamicCubismModelAccess host;
    final long generation;
    final dev.turboism.sdk.cubism.model.ModelTextures delegate;

    SessionModelTextures(
            final DynamicCubismModelAccess host,
            final long generation,
            final dev.turboism.sdk.cubism.model.ModelTextures delegate) {
        this.host = Objects.requireNonNull(host, "host");
        this.generation = generation;
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public boolean isVetoGuarded() {
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.isVetoGuarded(delegate);
    }

    @Override
    public Observation exportPsdTo(
            final dev.turboism.sdk.cubism.id.RawImageId source,
            final java.nio.file.Path destination,
            final Runnable admission) {
        Objects.requireNonNull(admission, "admission");
        return host.guarded(generation, () -> {
            if (!(delegate instanceof dev.turboism.psd.PsdExportHost exportHost)) {
                return Observation.unavailable();
            }
            return exportHost.exportPsdTo(source, destination, () -> host.guardedVoid(generation, admission));
        });
    }

    @Override
    public String sessionIdentity() {
        return host.guarded(generation, () -> {
            if (!(delegate instanceof dev.turboism.psd.PsdSessionBoundHost bound)) {
                throw new IllegalStateException("The captured model session cannot prove a PSD edit binding.");
            }
            return bound.sessionIdentity();
        });
    }

    @Override
    public long generation() {
        return generation;
    }

    @Override
    public dev.turboism.psd.PsdReplaceHost.Replacement replaceWithStagedPsd(
            final dev.turboism.sdk.cubism.id.RawImageId target,
            final java.nio.file.Path stage,
            final String sourceFileName,
            final Runnable admission) {
        Objects.requireNonNull(admission, "admission");
        return host.guarded(generation, () -> {
            if (!(delegate instanceof dev.turboism.psd.PsdReplaceHost replaceHost)) {
                return dev.turboism.psd.PsdReplaceHost.Replacement.unavailable();
            }
            return replaceHost.replaceWithStagedPsd(
                    target, stage, sourceFileName, () -> host.guardedVoid(generation, admission));
        });
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.RawTexture> rawImages() {
        return host.guarded(generation, delegate::rawImages);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.ModelImageGroup> modelImageGroups() {
        return host.guarded(generation, delegate::modelImageGroups);
    }

    @Override
    public List<dev.turboism.sdk.cubism.model.AtlasTexture> textureAtlases() {
        return host.guarded(generation, delegate::textureAtlases);
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.model.TexturePixels> atlasPixels(
            final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
        return host.guarded(generation, () -> delegate.atlasPixels(Objects.requireNonNull(id, "id")));
    }

    @Override
    public dev.turboism.sdk.cubism.model.TextureRelationsSnapshot relations() {
        return host.guarded(generation, delegate::relations);
    }

    @Override
    public dev.turboism.sdk.cubism.model.TextureSourcesSnapshot sources(
            final dev.turboism.sdk.cubism.model.TextureSourceQuery query) {
        return host.guarded(generation, () -> delegate.sources(Objects.requireNonNull(query, "query")));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdExportResult> exportRawImagePsd(
            final dev.turboism.sdk.cubism.id.RawImageId source) {
        return host.guarded(generation, () -> delegate.exportRawImagePsd(Objects.requireNonNull(source, "source")));
    }

    @Override
    public java.util.concurrent.CompletionStage<dev.turboism.sdk.cubism.psd.PsdReplaceResult> replaceRawImagePsd(
            final dev.turboism.sdk.cubism.id.RawImageId target,
            final dev.turboism.sdk.cubism.psd.PsdEditFile file,
            final dev.turboism.sdk.cubism.psd.PsdFileRevision revision) {
        return host.guarded(
                generation,
                () -> delegate.replaceRawImagePsd(
                        Objects.requireNonNull(target, "target"),
                        Objects.requireNonNull(file, "file"),
                        Objects.requireNonNull(revision, "revision")));
    }

    @Override
    public void addModelImageGroup(final String name) {
        host.guardedVoid(generation, () -> delegate.addModelImageGroup(name));
    }

    @Override
    public void removeModelImage(final dev.turboism.sdk.cubism.id.ModelImageId id) {
        host.guardedVoid(generation, () -> delegate.removeModelImage(id));
    }

    @Override
    public dev.turboism.sdk.cubism.id.TextureAtlasId addTextureAtlas(
            final String name, final int widthPixels, final int heightPixels) {
        return host.guarded(generation, () -> delegate.addTextureAtlas(name, widthPixels, heightPixels));
    }

    @Override
    public void removeTextureAtlas(final dev.turboism.sdk.cubism.id.TextureAtlasId id) {
        host.guardedVoid(generation, () -> delegate.removeTextureAtlas(id));
    }

    @Override
    public void resizeTextureAtlas(
            final dev.turboism.sdk.cubism.id.TextureAtlasId id, final int widthPixels, final int heightPixels) {
        host.guardedVoid(generation, () -> delegate.resizeTextureAtlas(id, widthPixels, heightPixels));
    }

    @Override
    public void removeRawImage(final dev.turboism.sdk.cubism.id.RawImageId id) {
        host.guardedVoid(generation, () -> delegate.removeRawImage(id));
    }

    @Override
    public void withImageGroup(
            final String groupName,
            final List<dev.turboism.sdk.cubism.model.AuthorizedImageContent> images,
            final Runnable work) {
        host.guardedVoid(generation, () -> delegate.withImageGroup(groupName, images, work));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelImageBinding registerImageAndBind(
            final dev.turboism.sdk.cubism.model.AuthorizedImageContent image,
            final dev.turboism.sdk.cubism.id.ArtMeshId target) {
        return host.guarded(generation, () -> delegate.registerImageAndBind(image, target));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelImageBinding registerImageAndRebind(
            final dev.turboism.sdk.cubism.model.AuthorizedImageContent image,
            final dev.turboism.sdk.cubism.id.ArtMeshId target,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        return host.guarded(
                generation, () -> delegate.registerImageAndRebind(image, target, syncSourceUvs, removePreviousInputs));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelImageBinding bindModelImage(
            final dev.turboism.sdk.cubism.id.ModelImageId image, final dev.turboism.sdk.cubism.id.ArtMeshId target) {
        return host.guarded(generation, () -> delegate.bindModelImage(image, target));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindModelImage(
            final dev.turboism.sdk.cubism.id.ArtMeshId target,
            final dev.turboism.sdk.cubism.id.ModelImageId image,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        return host.guarded(
                generation, () -> delegate.rebindModelImage(target, image, syncSourceUvs, removePreviousInputs));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ArtMeshTextureInputs rebindTextureAtlasRegion(
            final dev.turboism.sdk.cubism.id.ArtMeshId target,
            final dev.turboism.sdk.cubism.id.TextureAtlasId atlas,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        return host.guarded(
                generation,
                () -> delegate.rebindTextureAtlasRegion(target, atlas, syncSourceUvs, removePreviousInputs));
    }

    @Override
    public java.util.Optional<dev.turboism.sdk.cubism.model.ArtMeshTextureInput> textureInput(
            final dev.turboism.sdk.cubism.id.ArtMeshId target) {
        return host.guarded(generation, () -> delegate.textureInput(target));
    }

    @Override
    public java.util.Map<
                    dev.turboism.sdk.cubism.id.ArtMeshId,
                    java.util.Optional<dev.turboism.sdk.cubism.model.ArtMeshTextureInput>>
            textureInputs(final java.util.Collection<dev.turboism.sdk.cubism.id.ArtMeshId> targets) {
        return host.guarded(generation, () -> delegate.textureInputs(Objects.requireNonNull(targets, "targets")));
    }

    @Override
    public boolean supportsAppendTextureAtlasPages() {
        return host.guarded(generation, delegate::supportsAppendTextureAtlasPages);
    }

    @Override
    public java.util.List<dev.turboism.sdk.cubism.id.TextureAtlasId> appendTextureAtlasPages(
            final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan plan) {
        return host.guarded(
                generation, () -> delegate.appendTextureAtlasPages(java.util.Objects.requireNonNull(plan, "plan")));
    }

    @Override
    public boolean supportsTextureInputModeControl() {
        return host.guarded(generation, delegate::supportsTextureInputModeControl);
    }

    @Override
    public TextureInputMode textureInputMode() {
        return host.guarded(generation, delegate::textureInputMode);
    }

    @Override
    public void setTextureInputMode(final TextureInputMode mode) {
        host.guardedVoid(generation, () -> delegate.setTextureInputMode(Objects.requireNonNull(mode, "mode")));
    }

    @Override
    public boolean supportsPreviewReductionRatioControl() {
        return host.guarded(generation, delegate::supportsPreviewReductionRatioControl);
    }

    @Override
    public int previewReductionRatio() {
        return host.guarded(generation, delegate::previewReductionRatio);
    }

    @Override
    public void setPreviewReductionRatio(final int ratio) {
        host.guardedVoid(generation, () -> delegate.setPreviewReductionRatio(ratio));
    }

    @Override
    public boolean supportsGenerateRawImagesFromTextureAtlas() {
        return host.guarded(generation, delegate::supportsGenerateRawImagesFromTextureAtlas);
    }

    @Override
    public RawImagesFromAtlasResult generateRawImagesFromTextureAtlas(
            final List<dev.turboism.sdk.cubism.id.ArtMeshId> targets) {
        return host.guarded(
                generation,
                () -> delegate.generateRawImagesFromTextureAtlas(Objects.requireNonNull(targets, "targets")));
    }

    @Override
    public boolean supportsModelImageInputAuthoring() {
        return host.guarded(generation, delegate::supportsModelImageInputAuthoring);
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelImageRelation switchModelImageRawSource(
            final dev.turboism.sdk.cubism.id.ModelImageId modelImageId,
            final dev.turboism.sdk.cubism.id.RawImageId rawImageId) {
        return host.guarded(
                generation,
                () -> delegate.switchModelImageRawSource(
                        Objects.requireNonNull(modelImageId, "modelImageId"),
                        Objects.requireNonNull(rawImageId, "rawImageId")));
    }

    @Override
    public dev.turboism.sdk.cubism.model.ModelImageRelation updateModelImageLayerInputs(
            final dev.turboism.sdk.cubism.id.ModelImageId modelImageId,
            final dev.turboism.sdk.cubism.id.RawImageId rawImageId,
            final List<dev.turboism.sdk.cubism.id.RawLayerId> layerIds) {
        return host.guarded(
                generation,
                () -> delegate.updateModelImageLayerInputs(
                        Objects.requireNonNull(modelImageId, "modelImageId"),
                        Objects.requireNonNull(rawImageId, "rawImageId"),
                        Objects.requireNonNull(layerIds, "layerIds")));
    }

    @Override
    public void setModelImageMemo(final dev.turboism.sdk.cubism.id.ModelImageId modelImageId, final String memo) {
        host.guardedVoid(
                generation,
                () -> delegate.setModelImageMemo(
                        Objects.requireNonNull(modelImageId, "modelImageId"), Objects.requireNonNull(memo, "memo")));
    }
}
