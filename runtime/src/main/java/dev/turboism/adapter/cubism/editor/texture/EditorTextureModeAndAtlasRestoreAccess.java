package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ModelTextures;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Dedicated sub-accessor for model-level texture input mode control, preview reduction ratio
 * control, and headless raw-image restoration from locked cached texture atlases.
 *
 * <p>All host reads, pre-validations, mutations, and refreshes execute event-driven on the
 * Editor EDT via {@link EditorHostThread#dispatch}. All host symbols are resolved exclusively
 * through externalized {@link VerifiedMemberResolver} aliases.</p>
 */
final class EditorTextureModeAndAtlasRestoreAccess {

    private static final String OPERATION_ID = "cubism.texture.write";
    private static final String UNDO_LABEL_SET_TEXTURE_INPUT_MODE = "Turboism: Set Texture Input Mode";
    private static final String UNDO_LABEL_SET_PREVIEW_REDUCTION_RATIO = "Turboism: Set Preview Reduction Ratio";
    private static final String UNDO_LABEL_GENERATE_RAW_IMAGES_FROM_ATLAS =
            "Turboism: Generate Raw Images From Texture Atlas";
    private static final Set<Integer> ALLOWED_PREVIEW_REDUCTION_RATIOS = Set.of(1, 2, 4, 8);

    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";

    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String HANDLER = "cubism.editor-model.texture-manager.handler";
    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String MODEL_IMAGE_GROUPS = "cubism.editor-model.texture-manager.model-image-groups";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";

    private static final String IS_MODEL_IMAGE_MODE = "cubism.editor-model.texture-manager.is-model-image-mode";
    private static final String PREVIEW_REDUCTION_RATIO = "cubism.editor-model.texture-manager.preview-reduction-ratio";
    private static final String SET_PREVIEW_REDUCTION_RATIO =
            "cubism.editor-model.texture-manager.set-preview-reduction-ratio";
    private static final String CHANGE_INPUT_TO_MODEL_IMAGE =
            "cubism.editor-model.texture-manager.change-input-to-model-image";
    private static final String CHANGE_INPUT_TO_ATLAS = "cubism.editor-model.texture-manager.change-input-to-atlas";

    private static final String WRAPPER_IMAGE = "cubism.editor-model.layered-image-wrapper.image";
    private static final String LAYERED_IMAGE_CLASS = "cubism.editor-model.layered-image.class";
    private static final String LAYERED_IMAGE_GUID = "cubism.editor-model.layered-image.guid";
    private static final String MODEL_IMAGE_GROUP_CLASS = "cubism.editor-model.model-image-group.class";
    private static final String MODEL_IMAGE_GROUP_NAME = "cubism.editor-model.model-image-group.group-name";
    private static final String TEXTURE_ATLAS_CLASS = "cubism.editor-model.texture-atlas.class";
    private static final String TEXTURE_ATLAS_GUID = "cubism.editor-model.texture-atlas.guid";
    private static final String ATLAS_LOCK_CACHED_IMAGE = "cubism.editor-model.texture-atlas.lock-cached-atlas-image";
    private static final String ATLAS_CACHED_IMAGE = "cubism.editor-model.texture-atlas.cached-atlas-image";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String ALL_ART_MESHES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String LOCKED_IN_HIERARCHY =
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String MESH_TEXTURE_INPUT = "cubism.editor-model.art-mesh-source.texture-input-extension";
    private static final String EXTENSION_CURRENT_INPUT = "cubism.editor-model.texture-input-extension.current-input";
    private static final String ATLAS_REGION_INPUT_CLASS =
            "cubism.editor-model.texture-input-texture-atlas-region.class";
    private static final String ATLAS_REGION_GUID = "cubism.editor-model.texture-atlas-guid";

    private static final String GENERATE_RAW_IMAGES_FROM_ATLAS =
            "cubism.editor-model.texture-handler.generate-raw-images-from-atlas";

    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String UU_UNDO_INSTANCE = "cubism.editor-model.uu-undo.instance";
    private static final String UU_UNDO_CREATE = "cubism.editor-model.uu-undo.local-simple-create";
    private static final String UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String UPDATE_PART_PALETTE = "cubism.editor-model.complete-pack.update-part-palette";
    private static final String UPDATE_PROJECT = "cubism.editor-model.complete-pack.update-project";
    private static final String REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;
    private volatile TextureAtlasLifecycleEvents lifecycleEvents;

    EditorTextureModeAndAtlasRestoreAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, authoringWriter, null);
    }

    EditorTextureModeAndAtlasRestoreAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = authoringWriter;
    }

    void bindLifecycleEvents(final TextureAtlasLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    boolean supportsTextureInputModeControl(final String identity, final Object model) {
        modelGuard.requireCurrent(identity, model);
        return textureInputModeWriteAuthorized();
    }

    boolean supportsPreviewReductionRatioControl(final String identity, final Object model) {
        modelGuard.requireCurrent(identity, model);
        return previewReductionRatioWriteAuthorized();
    }

    boolean supportsGenerateRawImagesFromTextureAtlas(final String identity, final Object model) {
        modelGuard.requireCurrent(identity, model);
        return generateRawImagesAuthorized();
    }

    ModelTextures.TextureInputMode textureInputMode(final String identity, final Object source, final Object model) {
        return EditorHostThread.dispatch("Cubism texture input mode read", () -> {
            modelGuard.requireCurrent(identity, model);
            if (!resolver.authorizesFeature(
                    EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                    EditorTextureSelectorContract.READ_CAPABILITY_ID,
                    Set.of(TEXTURE_MANAGER, IS_MODEL_IMAGE_MODE))) {
                return ModelTextures.TextureInputMode.UNSET;
            }
            return readTextureInputMode(textureManager(source));
        });
    }

    void setTextureInputMode(
            final String identity, final Object source, final Object model, final ModelTextures.TextureInputMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (mode == ModelTextures.TextureInputMode.UNSET) {
            throw new IllegalArgumentException(
                    "TextureInputMode.UNSET cannot be set directly; specify MODEL_IMAGE or TEXTURE_ATLAS.");
        }
        EditorHostThread.dispatch("Cubism texture input mode write", () -> {
            requireTextureInputModeWriteAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object manager = textureManager(source);
            final ModelTextures.TextureInputMode previousMode = readTextureInputMode(manager);
            if (previousMode == mode) {
                return null;
            }
            if (previousMode == ModelTextures.TextureInputMode.UNSET) {
                throw new IllegalStateException(
                        "Cannot switch texture input mode while current mode is UNSET because Undo cannot restore an uninitialized mode.");
            }
            final TextureAtlasLifecycleEvent.Operation operation =
                    TextureAtlasLifecycleEvent.Operation.SET_TEXTURE_INPUT_MODE;
            vetoOrThrow(operation, "Set Texture Input Mode");
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                final TextureAtlasLifecycleEvents events = lifecycleEvents;
                if (events != null) {
                    events.before(operation, Optional.empty());
                }
                boolean succeeded = false;
                try {
                    final Object app = callSites.invokeStatic(APP_INSTANCE);
                    final Object uuUndo = callSites.readStaticField(UU_UNDO_INSTANCE);
                    authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_SET_TEXTURE_INPUT_MODE)
                            .subject("texture:mode:" + mode.name())
                            .refusalLabel("Set Texture Input Mode")
                            .admit((edit, transactionLabel) -> {
                                final Object undoable = callSites.invoke(
                                        UU_UNDO_CREATE,
                                        uuUndo,
                                        transactionLabel,
                                        Boolean.FALSE,
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                            applyTextureInputMode(manager, mode);
                                            return null;
                                        }),
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                            restoreTextureInputMode(manager, previousMode);
                                            return null;
                                        }),
                                        null);
                                final Object accepted = callSites.invoke(UNDO_ADD, edit, undoable, Boolean.TRUE);
                                if (!Boolean.TRUE.equals(accepted)) {
                                    throw new IllegalStateException("Cubism rejected the texture mode Undo entry.");
                                }
                                attachSimpleRefreshListener(undoable, source, app);
                            })
                            .mutate(() -> applyTextureInputMode(manager, mode))
                            .verifyApplied(() -> readTextureInputMode(manager) == mode)
                            .refresh(EnumSet.of(
                                    EditorRefreshRequirement.MODEL_INSTANCES,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY))
                            .build());
                    if (events != null) {
                        events.on(operation);
                    }
                    succeeded = true;
                } finally {
                    if (events != null) {
                        events.after(operation, succeeded, Optional.empty());
                    }
                }
            });
            return null;
        });
    }

    int previewReductionRatio(final String identity, final Object source, final Object model) {
        return EditorHostThread.dispatch("Cubism preview reduction ratio read", () -> {
            modelGuard.requireCurrent(identity, model);
            if (!resolver.authorizesFeature(
                    EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                    EditorTextureSelectorContract.READ_CAPABILITY_ID,
                    Set.of(TEXTURE_MANAGER, PREVIEW_REDUCTION_RATIO))) {
                throw new UnsupportedOperationException(
                        "Preview reduction ratio reading is unavailable without an admitted texture contract.");
            }
            return readPreviewReductionRatio(textureManager(source));
        });
    }

    void setPreviewReductionRatio(final String identity, final Object source, final Object model, final int ratio) {
        validatePreviewReductionRatio(ratio);
        EditorHostThread.dispatch("Cubism preview reduction ratio write", () -> {
            requirePreviewReductionRatioWriteAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object manager = textureManager(source);
            final int previousRatio = readPreviewReductionRatio(manager);
            if (previousRatio == ratio) {
                return null;
            }
            final TextureAtlasLifecycleEvent.Operation operation =
                    TextureAtlasLifecycleEvent.Operation.SET_PREVIEW_REDUCTION_RATIO;
            vetoOrThrow(operation, "Set Preview Reduction Ratio");
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
                final TextureAtlasLifecycleEvents events = lifecycleEvents;
                if (events != null) {
                    events.before(operation, Optional.empty());
                }
                boolean succeeded = false;
                try {
                    final Object app = callSites.invokeStatic(APP_INSTANCE);
                    final Object uuUndo = callSites.readStaticField(UU_UNDO_INSTANCE);
                    authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_SET_PREVIEW_REDUCTION_RATIO)
                            .subject("texture:preview-ratio:" + ratio)
                            .refusalLabel("Set Preview Reduction Ratio")
                            .admit((edit, transactionLabel) -> {
                                final Object undoable = callSites.invoke(
                                        UU_UNDO_CREATE,
                                        uuUndo,
                                        transactionLabel,
                                        Boolean.FALSE,
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                            callSites.invoke(SET_PREVIEW_REDUCTION_RATIO, manager, ratio);
                                            return null;
                                        }),
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                            callSites.invoke(SET_PREVIEW_REDUCTION_RATIO, manager, previousRatio);
                                            return null;
                                        }),
                                        null);
                                final Object accepted = callSites.invoke(UNDO_ADD, edit, undoable, Boolean.TRUE);
                                if (!Boolean.TRUE.equals(accepted)) {
                                    throw new IllegalStateException(
                                            "Cubism rejected the preview reduction ratio Undo entry.");
                                }
                                attachSimpleRefreshListener(undoable, source, app);
                            })
                            .mutate(() -> callSites.invoke(SET_PREVIEW_REDUCTION_RATIO, manager, ratio))
                            .verifyApplied(() -> readPreviewReductionRatio(manager) == ratio)
                            .refresh(EnumSet.of(
                                    EditorRefreshRequirement.MODEL_INSTANCES,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY))
                            .build());
                    if (events != null) {
                        events.on(operation);
                    }
                    succeeded = true;
                } finally {
                    if (events != null) {
                        events.after(operation, succeeded, Optional.empty());
                    }
                }
            });
            return null;
        });
    }

    ModelTextures.RawImagesFromAtlasResult generateRawImagesFromTextureAtlas(
            final String identity, final Object source, final Object model, final List<ArtMeshId> targets) {
        Objects.requireNonNull(targets, "targets");
        for (ArtMeshId target : targets) {
            Objects.requireNonNull(target, "target");
        }
        return EditorHostThread.dispatch("Cubism texture restore from atlas", () -> {
            requireGenerateRawImagesAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object app = callSites.invokeStatic(APP_INSTANCE);
            final Object document = callSites.invoke(CURRENT_DOCUMENT, app);
            if (!callSites.isInstance(MODELING_DOCUMENT_CLASS, document)) {
                throw new IllegalStateException("Active Cubism document is not a modeling document.");
            }
            final Object manager = textureManager(source);
            final Map<String, Object> atlasesByGuid = indexAtlasesByGuid(manager);
            final Map<String, Object> meshesById = indexArtMeshesById(source);

            final List<Object> resolvedMeshSources = new ArrayList<>();
            final List<ArtMeshId> affectedArtMeshIds = new ArrayList<>();
            if (!targets.isEmpty()) {
                final Set<String> seen = new LinkedHashSet<>();
                for (ArtMeshId target : targets) {
                    if (!seen.add(target.value())) {
                        continue;
                    }
                    final Object meshSource = meshesById.get(target.value());
                    if (meshSource == null) {
                        throw new NoSuchElementException("ArtMesh not found: " + target.value());
                    }
                    if (Boolean.TRUE.equals(callSites.invoke(LOCKED_IN_HIERARCHY, meshSource))) {
                        throw new IllegalStateException("ArtMesh is locked in hierarchy: " + target.value());
                    }
                    final Object atlas = resolveAtlasForArtMesh(meshSource, atlasesByGuid);
                    if (!isLockedCachedAtlasReady(atlas)) {
                        throw new IllegalStateException("Target ArtMesh '"
                                + target.value()
                                + "' does not reference a locked cached texture atlas image.");
                    }
                    resolvedMeshSources.add(meshSource);
                    affectedArtMeshIds.add(target);
                }
            } else {
                for (Map.Entry<String, Object> entry : meshesById.entrySet()) {
                    final Object meshSource = entry.getValue();
                    if (Boolean.TRUE.equals(callSites.invoke(LOCKED_IN_HIERARCHY, meshSource))) {
                        continue;
                    }
                    final Object atlas = resolveAtlasForArtMesh(meshSource, atlasesByGuid);
                    if (isLockedCachedAtlasReady(atlas)) {
                        resolvedMeshSources.add(meshSource);
                        affectedArtMeshIds.add(new ArtMeshId(entry.getKey()));
                    }
                }
                if (resolvedMeshSources.isEmpty()) {
                    throw new IllegalStateException(
                            "No eligible unlocked ArtMeshes with a locked cached texture atlas image were found.");
                }
            }

            final TextureAtlasLifecycleEvent.Operation operation =
                    TextureAtlasLifecycleEvent.Operation.GENERATE_RAW_IMAGES_FROM_ATLAS;
            vetoOrThrow(operation, "Generate Raw Images From Texture Atlas");
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        final TextureAtlasLifecycleEvents events = lifecycleEvents;
                        if (events != null) {
                            events.before(operation, Optional.empty());
                        }
                        boolean succeeded = false;
                        try {
                            final Set<String> beforeRawIds = snapshotRawImageIds(manager);
                            final Set<Object> beforeGroups = snapshotModelImageGroups(manager);

                            authoringWriter.apply(
                                    EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_GENERATE_RAW_IMAGES_FROM_ATLAS)
                                            .subject("texture:generate-raw-images-from-atlas")
                                            .refusalLabel("Generate Raw Images From Texture Atlas")
                                            .admit((edit, transactionLabel) -> {
                                                callSites.invoke(
                                                        GENERATE_RAW_IMAGES_FROM_ATLAS,
                                                        handler(source),
                                                        app,
                                                        document,
                                                        resolvedMeshSources,
                                                        edit);
                                                attachFullRefreshListener(edit, source, app);
                                            })
                                            .mutate(() -> {})
                                            .verifyApplied(() -> !collectCreatedRawImageIds(manager, beforeRawIds)
                                                    .isEmpty())
                                            .refresh(EnumSet.of(
                                                    EditorRefreshRequirement.MODEL_INSTANCES,
                                                    EditorRefreshRequirement.PART_PALETTE,
                                                    EditorRefreshRequirement.PROJECT_PALETTE,
                                                    EditorRefreshRequirement.CANVAS,
                                                    EditorRefreshRequirement.MARK_DIRTY))
                                            .build());

                            final List<RawImageId> createdRawImageIds =
                                    collectCreatedRawImageIds(manager, beforeRawIds);

                            String createdGroupName = "";
                            for (Object group : list(MODEL_IMAGE_GROUPS, manager, "model image group")) {
                                if (!callSites.isInstance(MODEL_IMAGE_GROUP_CLASS, group)) {
                                    continue;
                                }
                                if (!beforeGroups.contains(group)) {
                                    final Object rawName = callSites.invoke(MODEL_IMAGE_GROUP_NAME, group);
                                    if (rawName instanceof String value) {
                                        createdGroupName = value;
                                    }
                                    break;
                                }
                            }

                            if (events != null) {
                                events.on(operation);
                            }
                            succeeded = true;
                            return new ModelTextures.RawImagesFromAtlasResult(
                                    List.copyOf(createdRawImageIds), createdGroupName, List.copyOf(affectedArtMeshIds));
                        } finally {
                            if (events != null) {
                                events.after(operation, succeeded, Optional.empty());
                            }
                        }
                    },
                    ignored -> true);
        });
    }

    private void vetoOrThrow(final TextureAtlasLifecycleEvent.Operation operation, final String label) {
        final TextureAtlasLifecycleEvents events = lifecycleEvents;
        if (events == null) {
            return;
        }
        final Optional<String> vetoReason = events.veto(operation, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    private static void validatePreviewReductionRatio(final int ratio) {
        if (!ALLOWED_PREVIEW_REDUCTION_RATIOS.contains(ratio)) {
            throw new IllegalArgumentException("Preview reduction ratio must be 1, 2, 4, or 8, got: " + ratio);
        }
    }

    private ModelTextures.TextureInputMode readTextureInputMode(final Object manager) {
        final Object raw = callSites.invoke(IS_MODEL_IMAGE_MODE, manager);
        if (raw == null) {
            return ModelTextures.TextureInputMode.UNSET;
        }
        if (!(raw instanceof Boolean value)) {
            throw new IllegalStateException("Editor texture input mode returned a non-boolean value.");
        }
        return value ? ModelTextures.TextureInputMode.MODEL_IMAGE : ModelTextures.TextureInputMode.TEXTURE_ATLAS;
    }

    private void applyTextureInputMode(final Object manager, final ModelTextures.TextureInputMode mode) {
        if (mode == ModelTextures.TextureInputMode.MODEL_IMAGE) {
            callSites.invoke(CHANGE_INPUT_TO_MODEL_IMAGE, manager);
        } else if (mode == ModelTextures.TextureInputMode.TEXTURE_ATLAS) {
            callSites.invoke(CHANGE_INPUT_TO_ATLAS, manager);
        } else {
            throw new IllegalArgumentException("Unsupported TextureInputMode: " + mode);
        }
    }

    private void restoreTextureInputMode(final Object manager, final ModelTextures.TextureInputMode previousMode) {
        switch (previousMode) {
            case TEXTURE_ATLAS -> callSites.invoke(CHANGE_INPUT_TO_ATLAS, manager);
            case MODEL_IMAGE -> callSites.invoke(CHANGE_INPUT_TO_MODEL_IMAGE, manager);
            case UNSET -> throw new IllegalStateException("Cannot undo texture input mode transition back to UNSET.");
        }
    }

    private int readPreviewReductionRatio(final Object manager) {
        final Object raw = callSites.invoke(PREVIEW_REDUCTION_RATIO, manager);
        if (!(raw instanceof Integer value)) {
            throw new IllegalStateException("Editor preview reduction ratio returned a non-integer value.");
        }
        return value;
    }

    private boolean textureInputModeWriteAuthorized() {
        return authoringWriter != null
                && resolver.authorizesFeature(
                        EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                        EditorTextureSelectorContract.TEXTURE_INPUT_MODE_REQUIRED_ALIASES);
    }

    private void requireTextureInputModeWriteAuthorization() {
        if (!textureInputModeWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Texture input mode switching is unavailable without its verified transaction contract.");
        }
    }

    private boolean previewReductionRatioWriteAuthorized() {
        return authoringWriter != null
                && resolver.authorizesFeature(
                        EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                        EditorTextureSelectorContract.PREVIEW_REDUCTION_RATIO_REQUIRED_ALIASES);
    }

    private void requirePreviewReductionRatioWriteAuthorization() {
        if (!previewReductionRatioWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Preview reduction ratio control is unavailable without its verified transaction contract.");
        }
    }

    private boolean generateRawImagesAuthorized() {
        return authoringWriter != null
                && resolver.authorizesFeature(
                        EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                        EditorTextureSelectorContract.GENERATE_RAW_IMAGES_FROM_ATLAS_REQUIRED_ALIASES);
    }

    private void requireGenerateRawImagesAuthorization() {
        if (!generateRawImagesAuthorized()) {
            throw new UnsupportedOperationException(
                    "Headless raw-image restoration from texture atlas is unavailable without its verified contract.");
        }
    }

    private void attachSimpleRefreshListener(final Object undoable, final Object source, final Object app) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            callSites.invoke(UPDATE_INSTANCES, source);
            final Object completePack = callSites.invoke(COMPLETE_PACK, app);
            callSites.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
            return null;
        });
        callSites.invoke(UNDO_ADD_LISTENER, undoable, listener);
    }

    private void attachFullRefreshListener(final Object undoable, final Object source, final Object app) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            callSites.invoke(UPDATE_INSTANCES, source);
            final Object completePack = callSites.invoke(COMPLETE_PACK, app);
            callSites.invoke(UPDATE_PART_PALETTE, completePack, Boolean.TRUE);
            callSites.invoke(UPDATE_PROJECT, completePack);
            callSites.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
            return null;
        });
        callSites.invoke(UNDO_ADD_LISTENER, undoable, listener);
    }

    private Map<String, Object> indexAtlasesByGuid(final Object manager) {
        final Map<String, Object> index = new LinkedHashMap<>();
        for (Object atlas : list(TEXTURE_ATLASES, manager, "texture atlas")) {
            if (!callSites.isInstance(TEXTURE_ATLAS_CLASS, atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final String guid = guidValue(callSites.invoke(TEXTURE_ATLAS_GUID, atlas), "texture atlas");
            index.put(guid, atlas);
        }
        return index;
    }

    private Map<String, Object> indexArtMeshesById(final Object source) {
        final Map<String, Object> index = new LinkedHashMap<>();
        for (Object meshSource : list(ALL_ART_MESHES, source, "art mesh")) {
            if (!callSites.isInstance(ART_MESH_SOURCE_CLASS, meshSource)) {
                throw new IllegalStateException("Editor art mesh collection contains an invalid value.");
            }
            final Object idObj = callSites.invoke(SOURCE_ID, meshSource);
            final Object rawId = idObj != null ? callSites.invoke(ID_VALUE, idObj) : null;
            if (rawId instanceof String id && !id.isBlank()) {
                index.put(id, meshSource);
            }
        }
        return index;
    }

    private Object resolveAtlasForArtMesh(final Object meshSource, final Map<String, Object> atlasesByGuid) {
        final Object extension = callSites.invoke(MESH_TEXTURE_INPUT, meshSource);
        if (extension == null) {
            return null;
        }
        final Object currentInput = callSites.invoke(EXTENSION_CURRENT_INPUT, extension);
        if (currentInput == null || !callSites.isInstance(ATLAS_REGION_INPUT_CLASS, currentInput)) {
            return null;
        }
        final Object atlasGuid = callSites.invoke(ATLAS_REGION_GUID, currentInput);
        if (atlasGuid == null) {
            return null;
        }
        final String guid = guidValue(atlasGuid, "texture atlas");
        return atlasesByGuid.get(guid);
    }

    private List<RawImageId> collectCreatedRawImageIds(final Object manager, final Set<String> beforeRawIds) {
        final List<RawImageId> createdRawImageIds = new ArrayList<>();
        for (Object wrapper : list(RAW_IMAGES, manager, "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            if (!callSites.isInstance(LAYERED_IMAGE_CLASS, image)) {
                continue;
            }
            final String rawId = guidValue(callSites.invoke(LAYERED_IMAGE_GUID, image), "raw image");
            if (!beforeRawIds.contains(rawId)) {
                createdRawImageIds.add(new RawImageId(rawId));
            }
        }
        return createdRawImageIds;
    }

    private boolean isLockedCachedAtlasReady(final Object atlas) {
        if (atlas == null) {
            return false;
        }
        final Object locked = callSites.invoke(ATLAS_LOCK_CACHED_IMAGE, atlas);
        if (!Boolean.TRUE.equals(locked)) {
            return false;
        }
        return callSites.invoke(ATLAS_CACHED_IMAGE, atlas) != null;
    }

    private Set<String> snapshotRawImageIds(final Object manager) {
        final Set<String> ids = new HashSet<>();
        for (Object wrapper : list(RAW_IMAGES, manager, "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            if (!callSites.isInstance(LAYERED_IMAGE_CLASS, image)) {
                continue;
            }
            ids.add(guidValue(callSites.invoke(LAYERED_IMAGE_GUID, image), "raw image"));
        }
        return ids;
    }

    private Set<Object> snapshotModelImageGroups(final Object manager) {
        final Set<Object> groups = Collections.newSetFromMap(new IdentityHashMap<>());
        groups.addAll(list(MODEL_IMAGE_GROUPS, manager, "model image group"));
        return groups;
    }

    private Object textureManager(final Object source) {
        final Object manager = callSites.invoke(TEXTURE_MANAGER, source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    private Object handler(final Object source) {
        final Object handler = callSites.invoke(HANDLER, textureManager(source));
        if (handler == null) {
            throw new IllegalStateException("Editor texture handler is unavailable.");
        }
        return handler;
    }

    private List<?> list(final String alias, final Object target, final String label) {
        final Object raw = callSites.invoke(alias, target);
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        return values;
    }

    private String guidValue(final Object guid, final String label) {
        final Object raw = callSites.invoke(GUID_VALUE, guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    void closeCallSites() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
