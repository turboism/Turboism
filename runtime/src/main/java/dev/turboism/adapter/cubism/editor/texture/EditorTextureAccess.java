package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.psd.PsdExportHost;
import dev.turboism.psd.PsdReplaceHost;
import dev.turboism.psd.PsdSessionBoundHost;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.model.TextureSourceQuery;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Exact, generation-bound Editor projection of the model texture library.
 *
 * <p>Reads enumerate {@code CTextureManager} state (raw layered images, model
 * image groups, texture atlases). Writes are Editor-authoring operations routed
 * through {@code TextureManagerHandler} undo factories inside the standard Undo
 * envelope: {@code beginEdit} → {@code GroupUndo.addEdit} → side effects →
 * {@code endEdit} with rollback through the native Undo path on failure.</p>
 */
public final class EditorTextureAccess implements AutoCloseable {

    /** Internal adapter constant for append atlas required aliases. */
    public static final Set<String> APPEND_ATLAS_REQUIRED_ALIASES =
            EditorTextureAtlasAppendAccess.APPEND_ATLAS_REQUIRED_ALIASES;

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final LongSupplier generationSupplier;
    private final EditorTextureRelationsAccess relationAccess;
    private final EditorTexturePsdCoordinator psdCoordinator;
    private final EditorTextureAtlasAppendAccess atlasAppendAccess;
    private final EditorTextureRegistrationBindingAccess registrationBindingAccess;
    private final EditorTextureLibraryAccess libraryAccess;
    private final EditorTextureModeAndAtlasRestoreAccess modeAndRestoreAccess;
    private final EditorTextureModelImageInputAccess modelImageInputAccess;

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     */
    public EditorTextureAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this(resolver, modelGuard, () -> 0L, null);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier) {
        this(resolver, modelGuard, generationSupplier, null);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this(resolver, modelGuard, () -> 0L, authoringCoordinator);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringCoordinator authoring coordinator
     * @param bindingSupplier binding supplier
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier) {
        this(resolver, modelGuard, () -> 0L, authoringCoordinator, bindingSupplier);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     * @param authoringCoordinator authoring coordinator
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this(resolver, modelGuard, generationSupplier, authoringCoordinator, null);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     * @param authoringCoordinator authoring coordinator
     * @param bindingSupplier binding supplier
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier) {
        this(resolver, modelGuard, generationSupplier, authoringCoordinator, bindingSupplier, EditorImageLayers::bind);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     * @param authoringCoordinator authoring coordinator
     * @param bindingSupplier binding supplier
     * @param imageLayersBinder image layers binder
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final java.util.function.Function<VerifiedMemberResolver, EditorImageLayers> imageLayersBinder) {
        this(resolver, modelGuard, generationSupplier, authoringCoordinator, bindingSupplier, imageLayersBinder, null);
    }

    /**
     * Creates a new editor texture access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     * @param authoringCoordinator authoring coordinator
     * @param bindingSupplier binding supplier
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final GeneratedEditorTextureCallSites sharedCallSites) {
        this(
                resolver,
                modelGuard,
                generationSupplier,
                authoringCoordinator,
                bindingSupplier,
                EditorImageLayers::bind,
                sharedCallSites);
    }

    /**
     * Creates a new editor texture access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param generationSupplier generation supplier
     * @param authoringCoordinator authoring coordinator
     * @param bindingSupplier binding supplier
     * @param imageLayersBinder image layers binder
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorTextureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final LongSupplier generationSupplier,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final java.util.function.Function<VerifiedMemberResolver, EditorImageLayers> imageLayersBinder,
            final GeneratedEditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorTextureCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.generationSupplier = Objects.requireNonNull(generationSupplier, "generationSupplier");
        this.relationAccess =
                new EditorTextureRelationsAccess(resolver, modelGuard, this.generationSupplier, this.callSites);
        this.psdCoordinator = new EditorTexturePsdCoordinator(
                resolver, modelGuard, this.generationSupplier, this.relationAccess, this.callSites);
        this.registrationBindingAccess = new EditorTextureRegistrationBindingAccess(
                resolver, modelGuard, authoringCoordinator, bindingSupplier, imageLayersBinder, this.callSites);
        // The texture families write through the one authoring envelope; a read-only composition
        // (no coordinator or no binding) never writes.
        final EditorAuthoringWriter authoringWriter = authoringCoordinator == null || bindingSupplier == null
                ? null
                : new CoordinatorAuthoringWriter(authoringCoordinator, resolver, bindingSupplier);
        this.atlasAppendAccess = new EditorTextureAtlasAppendAccess(
                resolver,
                modelGuard,
                authoringWriter,
                EditorTextureAtlasAppendAccess.ArtMeshInputObserver.from(this.registrationBindingAccess),
                this.callSites);
        this.libraryAccess = new EditorTextureLibraryAccess(resolver, modelGuard, authoringWriter, this.callSites);
        this.modeAndRestoreAccess =
                new EditorTextureModeAndAtlasRestoreAccess(resolver, modelGuard, authoringWriter, this.callSites);
        this.modelImageInputAccess = new EditorTextureModelImageInputAccess(
                resolver, modelGuard, authoringWriter, this.relationAccess, this.callSites);
    }

    /**
     * Performs bind psd texture replace lifecycle events on the active editor adapter.
     *
     * @param events events
     */
    public void bindPsdTextureReplaceLifecycleEvents(final PsdTextureReplaceLifecycleEvents events) {
        this.psdCoordinator.bindLifecycleEvents(events);
    }

    /**
     * Performs bind texture atlas lifecycle events on the active editor adapter.
     *
     * @param events events
     */
    public void bindTextureAtlasLifecycleEvents(final TextureAtlasLifecycleEvents events) {
        this.libraryAccess.bindLifecycleEvents(events);
        this.atlasAppendAccess.bindLifecycleEvents(events);
        this.registrationBindingAccess.bindLifecycleEvents(events);
        this.modeAndRestoreAccess.bindLifecycleEvents(events);
    }

    /**
     * Binds the session lifecycle event publisher for model-image and raw-image write operations.
     *
     * @param events lifecycle event publisher
     */
    public void bindModelImageLifecycleEvents(final ModelImageLifecycleEvents events) {
        this.libraryAccess.bindModelImageLifecycleEvents(events);
        this.registrationBindingAccess.bindModelImageLifecycleEvents(events);
        this.modelImageInputAccess.bindModelImageLifecycleEvents(events);
    }

    /**
     * Performs textures on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return textures result
     */
    public ModelTextures textures(final String identity, final Object source, final Object model) {
        requireReadAuthorization();
        modelGuard.requireCurrent(identity, model);
        return new EditorTextures(identity, source, model);
    }

    private boolean readAuthorized() {
        return resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.READ_CAPABILITY_ID,
                EditorTextureSelectorContract.READ_REQUIRED_ALIASES);
    }

    private void requireReadAuthorization() {
        if (!readAuthorized()) {
            throw new UnsupportedOperationException(
                    "Texture-library reading is unavailable without an admitted texture contract.");
        }
    }

    /**
     * Performs supports append texture atlas pages on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     * @return supports append texture atlas pages result
     */
    public boolean supportsAppendTextureAtlasPages(final String identity, final Object model) {
        return atlasAppendAccess.supportsAppendTextureAtlasPages(identity, model);
    }

    /**
     * Performs decode oracle snapshot on the active editor adapter.
     *
     * @return decode oracle snapshot result
     */
    public Map<String, Integer> decodeOracleSnapshot() {
        return registrationBindingAccess.decodeOracleSnapshot();
    }

    /**
     * Performs observed raw image on the active editor adapter.
     *
     * @param after after
     * @param affected affected
     * @param expectedIncoming expected incoming
     * @return observed raw image result
     */
    public static Optional<RawImageId> observedRawImage(
            final TextureRelationsSnapshot after,
            final List<ModelImageId> affected,
            final RawImageId expectedIncoming) {
        return EditorTexturePsdCoordinator.observedRawImage(after, affected, expectedIncoming);
    }

    /**
     * Performs replacement observation failure on the active editor adapter.
     *
     * @param before before
     * @param after after
     * @param target target
     * @param incoming incoming
     * @return replacement observation failure result
     */
    public static PsdReplaceHost.Failure replacementObservationFailure(
            final TextureRelationsSnapshot before,
            final TextureRelationsSnapshot after,
            final RawImageId target,
            final RawImageId incoming) {
        return EditorTexturePsdCoordinator.replacementObservationFailure(before, after, target, incoming);
    }

    private final class EditorTextures
            implements ModelTextures,
                    PsdExportHost,
                    PsdSessionBoundHost,
                    PsdReplaceHost,
                    dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {
        private final String identity;
        private final Object source;
        private final Object model;

        private EditorTextures(final String identity, final Object source, final Object model) {
            this.identity = identity;
            this.source = source;
            this.model = model;
        }

        @Override
        public List<RawTexture> rawImages() {
            return libraryAccess.rawImages(identity, source, model);
        }

        @Override
        public List<ModelImageGroup> modelImageGroups() {
            return libraryAccess.modelImageGroups(identity, source, model);
        }

        @Override
        public List<AtlasTexture> textureAtlases() {
            return libraryAccess.textureAtlases(identity, source, model);
        }

        @Override
        public Optional<dev.turboism.sdk.cubism.model.TexturePixels> atlasPixels(final TextureAtlasId id) {
            return libraryAccess.atlasPixels(identity, source, model, id);
        }

        @Override
        public TextureRelationsSnapshot relations() {
            return relationAccess.relations(identity, source, model);
        }

        @Override
        public TextureSourcesSnapshot sources(final TextureSourceQuery query) {
            return relationAccess.sources(identity, source, model, query);
        }

        @Override
        public Observation exportPsdTo(final RawImageId sourceId, final Path destination, final Runnable admission) {
            return psdCoordinator.exportPsdTo(identity, source, model, sourceId, destination, admission);
        }

        @Override
        public String sessionIdentity() {
            modelGuard.requireCurrent(identity, model);
            return identity;
        }

        @Override
        public long generation() {
            modelGuard.requireCurrent(identity, model);
            return generationSupplier.getAsLong();
        }

        @Override
        public Replacement replaceWithStagedPsd(
                final RawImageId target, final Path stage, final String sourceFileName, final Runnable admission) {
            return psdCoordinator.replaceWithStagedPsd(
                    identity, source, model, target, stage, sourceFileName, admission);
        }

        @Override
        public CompletionStage<PsdExportResult> exportRawImagePsd(final RawImageId source) {
            Objects.requireNonNull(source, "source");
            modelGuard.requireCurrent(identity, model);
            return ModelTextures.super.exportRawImagePsd(source);
        }

        @Override
        public CompletionStage<PsdReplaceResult> replaceRawImagePsd(
                final RawImageId target, final PsdEditFile file, final PsdFileRevision revision) {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(revision, "revision");
            modelGuard.requireCurrent(identity, model);
            return ModelTextures.super.replaceRawImagePsd(target, file, revision);
        }

        @Override
        public void addModelImageGroup(final String name) {
            libraryAccess.addModelImageGroup(identity, source, model, name);
        }

        @Override
        public void removeModelImage(final ModelImageId id) {
            libraryAccess.removeModelImage(identity, source, model, id);
        }

        @Override
        public TextureAtlasId addTextureAtlas(final String name, final int widthPixels, final int heightPixels) {
            return libraryAccess.addTextureAtlas(identity, source, model, name, widthPixels, heightPixels);
        }

        @Override
        public void removeTextureAtlas(final TextureAtlasId id) {
            libraryAccess.removeTextureAtlas(identity, source, model, id);
        }

        @Override
        public void resizeTextureAtlas(final TextureAtlasId id, final int widthPixels, final int heightPixels) {
            atlasAppendAccess.resizeTextureAtlas(identity, source, model, id, widthPixels, heightPixels);
        }

        @Override
        public boolean supportsAppendTextureAtlasPages() {
            return atlasAppendAccess.supportsAppendTextureAtlasPages(identity, model);
        }

        @Override
        public List<TextureAtlasId> appendTextureAtlasPages(final AtlasPageAppendPlan plan) {
            return atlasAppendAccess.appendTextureAtlasPages(identity, source, model, plan);
        }

        @Override
        public void removeRawImage(final RawImageId id) {
            libraryAccess.removeRawImage(identity, source, model, id);
        }

        @Override
        public void withImageGroup(
                final String groupName,
                final List<dev.turboism.sdk.cubism.model.AuthorizedImageContent> images,
                final Runnable work) {
            registrationBindingAccess.withImageGroup(groupName, identity, model, images, work);
        }

        @Override
        public ModelImageBinding registerImageAndBind(final AuthorizedImageContent image, final ArtMeshId target) {
            return registrationBindingAccess.registerImageAndBind(identity, source, model, image, target);
        }

        @Override
        public ModelImageBinding registerImageAndRebind(
                final AuthorizedImageContent image,
                final ArtMeshId target,
                final boolean syncSourceUvs,
                final boolean removePreviousInputs) {
            return registrationBindingAccess.registerImageAndRebind(
                    identity, source, model, image, target, syncSourceUvs, removePreviousInputs);
        }

        @Override
        public Optional<ArtMeshTextureInput> textureInput(final ArtMeshId target) {
            return registrationBindingAccess.textureInput(identity, source, model, target);
        }

        @Override
        public Map<ArtMeshId, Optional<ArtMeshTextureInput>> textureInputs(
                final java.util.Collection<ArtMeshId> targets) {
            return registrationBindingAccess.textureInputs(identity, source, model, targets);
        }

        @Override
        public ModelImageBinding bindModelImage(final ModelImageId image, final ArtMeshId target) {
            return registrationBindingAccess.bindModelImage(identity, source, model, image, target);
        }

        @Override
        public ArtMeshTextureInputs rebindModelImage(
                final ArtMeshId target,
                final ModelImageId image,
                final boolean syncSourceUvs,
                final boolean removePreviousInputs) {
            return registrationBindingAccess.rebindModelImage(
                    identity, source, model, target, image, syncSourceUvs, removePreviousInputs);
        }

        @Override
        public ArtMeshTextureInputs rebindTextureAtlasRegion(
                final ArtMeshId target,
                final TextureAtlasId atlas,
                final boolean syncSourceUvs,
                final boolean removePreviousInputs) {
            return registrationBindingAccess.rebindTextureAtlasRegion(
                    identity, source, model, target, atlas, syncSourceUvs, removePreviousInputs);
        }

        @Override
        public boolean supportsTextureInputModeControl() {
            return modeAndRestoreAccess.supportsTextureInputModeControl(identity, model);
        }

        @Override
        public TextureInputMode textureInputMode() {
            return modeAndRestoreAccess.textureInputMode(identity, source, model);
        }

        @Override
        public void setTextureInputMode(final TextureInputMode mode) {
            modeAndRestoreAccess.setTextureInputMode(identity, source, model, mode);
        }

        @Override
        public boolean supportsPreviewReductionRatioControl() {
            return modeAndRestoreAccess.supportsPreviewReductionRatioControl(identity, model);
        }

        @Override
        public int previewReductionRatio() {
            return modeAndRestoreAccess.previewReductionRatio(identity, source, model);
        }

        @Override
        public void setPreviewReductionRatio(final int ratio) {
            modeAndRestoreAccess.setPreviewReductionRatio(identity, source, model, ratio);
        }

        @Override
        public boolean supportsGenerateRawImagesFromTextureAtlas() {
            return modeAndRestoreAccess.supportsGenerateRawImagesFromTextureAtlas(identity, model);
        }

        @Override
        public RawImagesFromAtlasResult generateRawImagesFromTextureAtlas(final List<ArtMeshId> targets) {
            return modeAndRestoreAccess.generateRawImagesFromTextureAtlas(identity, source, model, targets);
        }

        @Override
        public boolean supportsModelImageInputAuthoring() {
            return modelImageInputAccess.supportsModelImageInputAuthoring(identity, model);
        }

        @Override
        public ModelImageRelation switchModelImageRawSource(
                final ModelImageId modelImageId, final RawImageId rawImageId) {
            return modelImageInputAccess.switchModelImageRawSource(identity, source, model, modelImageId, rawImageId);
        }

        @Override
        public ModelImageRelation updateModelImageLayerInputs(
                final ModelImageId modelImageId, final RawImageId rawImageId, final List<RawLayerId> layerIds) {
            return modelImageInputAccess.updateModelImageLayerInputs(
                    identity, source, model, modelImageId, rawImageId, layerIds);
        }

        @Override
        public void setModelImageMemo(final ModelImageId modelImageId, final String memo) {
            modelImageInputAccess.setModelImageMemo(identity, source, model, modelImageId, memo);
        }
    }

    /**
     * Releases all prebound texture call-site handles owned by this access facade.
     */
    @Override
    public void close() {
        relationAccess.closeCallSites();
        psdCoordinator.closeCallSites();
        atlasAppendAccess.closeCallSites();
        registrationBindingAccess.closeCallSites();
        libraryAccess.closeCallSites();
        modeAndRestoreAccess.closeCallSites();
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
