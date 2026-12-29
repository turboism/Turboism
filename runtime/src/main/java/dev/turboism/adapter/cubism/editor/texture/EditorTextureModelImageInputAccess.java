package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.RawLayerId;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.RawLayerBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Dedicated sub-accessor for {@code CModelImage} active raw-source switching,
 * {@code CLayerSelectorMap} layer-input composition, and {@code CModelImage} memo authoring.
 *
 * <p>All reads, pre-validations, mutations, and refreshes execute event-driven on the
 * Editor EDT via {@link EditorHostThread#dispatch}. All host symbols are resolved exclusively
 * through externalized {@link VerifiedMemberResolver} aliases.</p>
 */
final class EditorTextureModelImageInputAccess {

    private static final String OPERATION_ID = "cubism.texture.write";
    private static final String UNDO_LABEL_SWITCH_RAW_SOURCE = "Turboism: Switch Model Image Raw Source";
    private static final String UNDO_LABEL_UPDATE_LAYER_INPUTS = "Turboism: Update Model Image Layer Inputs";
    private static final String UNDO_LABEL_SET_MEMO = "Turboism: Set Model Image Memo";

    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String WRAPPER_IMAGE = "cubism.editor-model.layered-image-wrapper.image";

    private static final String LAYERED_IMAGE_CLASS = "cubism.editor-model.layered-image.class";
    private static final String LAYERED_IMAGE_GUID = "cubism.editor-model.layered-image.guid";
    private static final String LAYERED_IMAGE_CHILDREN = "cubism.editor-model.layered-image.children";
    private static final String LAYER_ENTRY_CLASS = "cubism.editor-model.layer-entry.class";
    private static final String LAYER_ENTRY_GUID = "cubism.editor-model.layer-entry.guid";
    private static final String LAYER_GROUP_CLASS = "cubism.editor-model.layer-group.class";
    private static final String LAYER_GROUP_CHILDREN = "cubism.editor-model.layer-group.children";
    private static final String LAYER_CLASS = "cubism.editor-model.layer.class";

    private static final String MODEL_IMAGE_CLASS = "cubism.editor-model.model-image.class";
    private static final String MODEL_IMAGE_GUID = "cubism.editor-model.model-image.guid";
    private static final String MODEL_IMAGE_NAME = "cubism.editor-model.model-image.name";
    private static final String MODEL_IMAGE_WIDTH = "cubism.editor-model.model-image.width";
    private static final String MODEL_IMAGE_HEIGHT = "cubism.editor-model.model-image.height";
    private static final String MODEL_IMAGE_MEMO = "cubism.editor-model.model-image.memo";
    private static final String MODEL_IMAGE_SET_MEMO = "cubism.editor-model.model-image.set-memo";
    private static final String MODEL_IMAGE_RESET = "cubism.editor-model.model-image.reset";
    private static final String MODEL_IMAGE_LINKED_RAW = "cubism.editor-model.model-image.linked-raw-image-guids";
    private static final String MODEL_IMAGE_INPUT_FILTER_ENV = "cubism.editor-model.model-image.input-filter-env";

    private static final String FILTER_ENV_CLASS = "cubism.editor-model.model-image-filter-env.class";
    private static final String FILTER_ENV_HAS_CURRENT =
            "cubism.editor-model.model-image-filter-env.has-current-image-guid";
    private static final String FILTER_ENV_CURRENT = "cubism.editor-model.model-image-filter-env.current-image-guid";
    private static final String FILTER_ENV_SET_CURRENT =
            "cubism.editor-model.model-image-filter-env.set-current-image-guid";
    private static final String FILTER_ENV_HAS_LAYER_INPUT =
            "cubism.editor-model.model-image-filter-env.has-layer-input-data";
    private static final String FILTER_ENV_LAYER_INPUT = "cubism.editor-model.model-image-filter-env.layer-input-data";

    private static final String SELECTOR_MAP_CLASS = "cubism.editor-model.layer-selector-map.class";
    private static final String SELECTOR_MAP_GET = "cubism.editor-model.layer-selector-map.get";
    private static final String SELECTOR_MAP_IMAGE_INPUTS =
            "cubism.editor-model.layer-selector-map.image-to-layer-input";
    private static final String LAYER_INPUT_CLASS = "cubism.editor-model.layer-input-data.class";
    private static final String LAYER_INPUT_CREATE = "cubism.editor-model.layer-input-data.create";
    private static final String LAYER_INPUT_LAYER = "cubism.editor-model.layer-input-data.layer";
    private static final String LAYER_INPUT_AFFINE = "cubism.editor-model.layer-input-data.affine";
    private static final String LAYER_INPUT_CLIPPING = "cubism.editor-model.layer-input-data.clipping-on-texture-px";
    private static final String CAFFINE_CREATE = "cubism.editor-model.caffine.create";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String UNDO_FORCE_REDO = "cubism.editor-model.texture-undo.force-redo";
    private static final String LAYER_INPUT_UNDO_CREATE = "cubism.editor-model.texture-undo.layer-input.create";
    private static final String UU_UNDO_INSTANCE = "cubism.editor-model.uu-undo.instance";
    private static final String UU_UNDO_CREATE = "cubism.editor-model.uu-undo.local-simple-create";

    private static final String UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String UPDATE_PART_PALETTE = "cubism.editor-model.complete-pack.update-part-palette";
    private static final String UPDATE_PROJECT = "cubism.editor-model.complete-pack.update-project";
    private static final String REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorTextureRelationsAccess relationAccess;
    private final EditorTextureCallSites callSites;

    EditorTextureModelImageInputAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final EditorTextureRelationsAccess relationAccess,
            final EditorTextureCallSites callSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = authoringWriter;
        this.relationAccess = Objects.requireNonNull(relationAccess, "relationAccess");
        this.callSites = Objects.requireNonNull(callSites, "callSites");
    }

    boolean supportsModelImageInputAuthoring(final String identity, final Object model) {
        modelGuard.requireCurrent(identity, model);
        return modelImageInputWriteAuthorized();
    }

    ModelImageRelation switchModelImageRawSource(
            final String identity,
            final Object source,
            final Object model,
            final ModelImageId modelImageId,
            final RawImageId rawImageId) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(rawImageId, "rawImageId");
        return EditorHostThread.dispatch("Cubism model image raw source switch", () -> {
            requireModelImageInputWriteAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object manager = textureManager(source);
            final Object modelImage = findModelImage(manager, modelImageId);
            final RawImageRef rawRef = findRawImage(manager, rawImageId);
            final Object filterEnv = requireFilterEnv(modelImage);
            final Object previousGuid = currentRawImageGuid(filterEnv);
            if (previousGuid != null && rawImageId.value().equals(guidValue(previousGuid, "current raw image"))) {
                return readRelation(identity, source, model, modelImageId, modelImage);
            }

            final Object app = callSites.appControllerInstanceStatic().invokeStatic();
            final Object uuUndo = callSites.uuUndoInstance().readStatic();
            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_SWITCH_RAW_SOURCE)
                    .subject("texture:model-image-raw-source:" + modelImageId.value())
                    .refusalLabel("Switch Model Image Raw Source")
                    .admit((edit, transactionLabel) -> {
                        final Object undoable = callSites
                                .uuUndoLocalSimpleCreate()
                                .invoke(
                                        uuUndo,
                                        transactionLabel,
                                        Boolean.FALSE,
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                            callSites
                                                    .modelImageFilterEnvSetCurrentImageGuid()
                                                    .invoke(filterEnv, rawRef.guid);
                                            callSites.modelImageReset().invoke(modelImage);
                                            return null;
                                        }),
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                            callSites
                                                    .modelImageFilterEnvSetCurrentImageGuid()
                                                    .invoke(filterEnv, previousGuid);
                                            callSites.modelImageReset().invoke(modelImage);
                                            return null;
                                        }),
                                        null);
                        final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
                        if (!Boolean.TRUE.equals(accepted)) {
                            throw new IllegalStateException("Cubism rejected the raw-source switch Undo entry.");
                        }
                        attachFullRefreshListener(undoable, source, app, null);
                    })
                    .mutate(() -> {
                        callSites.modelImageFilterEnvSetCurrentImageGuid().invoke(filterEnv, rawRef.guid);
                        callSites.modelImageReset().invoke(modelImage);
                    })
                    .verifyApplied(() -> currentRawImageMatches(filterEnv, rawImageId))
                    .refresh(fullRefreshRequirements())
                    .build());
            return readRelation(identity, source, model, modelImageId, modelImage);
        });
    }

    ModelImageRelation updateModelImageLayerInputs(
            final String identity,
            final Object source,
            final Object model,
            final ModelImageId modelImageId,
            final RawImageId rawImageId,
            final List<RawLayerId> layerIds) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(rawImageId, "rawImageId");
        Objects.requireNonNull(layerIds, "layerIds");
        final Set<RawLayerId> distinctCheck = new LinkedHashSet<>();
        for (final RawLayerId layerId : layerIds) {
            Objects.requireNonNull(layerId, "layerId");
            if (!distinctCheck.add(layerId)) {
                throw new IllegalArgumentException("Duplicate raw layer ID: " + layerId.value());
            }
        }
        final List<RawLayerId> requestedLayerIds = List.copyOf(layerIds);
        return EditorHostThread.dispatch("Cubism model image layer inputs write", () -> {
            requireModelImageInputWriteAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object manager = textureManager(source);
            final Object modelImage = findModelImage(manager, modelImageId);
            final RawImageRef rawRef = findRawImage(manager, rawImageId);
            final Object filterEnv = requireFilterEnv(modelImage);
            final Object selectorMap = requireSelectorMap(filterEnv);

            final Object existingRaw = callSites.layerSelectorMapGet().invoke(selectorMap, rawRef.guid);
            final List<?> existingList;
            if (existingRaw == null) {
                existingList = null;
            } else if (existingRaw instanceof List<?> list) {
                existingList = list;
            } else {
                throw new IllegalStateException("Invalid raw-image layer inputs collection.");
            }

            final Map<RawLayerId, Object> existingByLayerId = new LinkedHashMap<>();
            final List<RawLayerId> existingOrder = new ArrayList<>();
            if (existingList != null) {
                for (final Object layerInput : existingList) {
                    requireInstance(LAYER_INPUT_CLASS, layerInput, "model image layer input");
                    final Object layer = callSites.layerInputDataLayer().invoke(layerInput);
                    requireInstance(LAYER_ENTRY_CLASS, layer, "model image layer entry");
                    final RawLayerId existingId =
                            new RawLayerId(guidValue(callSites.layerEntryGuid().invoke(layer), "raw layer"));
                    existingByLayerId.put(existingId, layerInput);
                    existingOrder.add(existingId);
                }
            }

            if (requestedLayerIds.isEmpty()) {
                if (existingList == null) {
                    return readRelation(identity, source, model, modelImageId, modelImage);
                }
            } else {
                final Map<RawLayerId, Object> layersById = collectRawLayers(rawRef.image);
                for (final RawLayerId layerId : requestedLayerIds) {
                    final Object layerEntry = layersById.get(layerId);
                    if (layerEntry == null) {
                        throw new NoSuchElementException("Raw layer '"
                                + layerId.value()
                                + "' does not belong to raw image: "
                                + rawImageId.value());
                    }
                    if (!callSites.layerClass().isInstance(layerEntry)) {
                        throw new IllegalArgumentException("Raw layer '" + layerId.value() + "' is not a pixel layer.");
                    }
                }
                if (existingList != null && existingOrder.equals(requestedLayerIds)) {
                    return readRelation(identity, source, model, modelImageId, modelImage);
                }
            }

            final List<Object> preparedUndoables = new ArrayList<>();
            if (existingList != null) {
                preparedUndoables.add(callSites
                        .newTextureUndoLayerInputCreate()
                        .construct(selectorMap, rawRef.guid, null, Boolean.FALSE));
            }
            if (!requestedLayerIds.isEmpty()) {
                final Map<RawLayerId, Object> layersById = collectRawLayers(rawRef.image);
                final List<Object> desiredInputs = new ArrayList<>(requestedLayerIds.size());
                for (final RawLayerId layerId : requestedLayerIds) {
                    final Object preserved = existingByLayerId.get(layerId);
                    if (preserved != null) {
                        desiredInputs.add(preserved);
                    } else {
                        final Object layerObj = layersById.get(layerId);
                        final Object affine = callSites.newCaffineCreate().construct();
                        desiredInputs.add(callSites.newLayerInputDataCreate().construct(layerObj, affine, null));
                    }
                }
                preparedUndoables.add(callSites
                        .newTextureUndoLayerInputCreate()
                        .construct(selectorMap, rawRef.guid, desiredInputs, Boolean.TRUE));
            }

            final Object app = callSites.appControllerInstanceStatic().invokeStatic();
            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_UPDATE_LAYER_INPUTS)
                    .subject("texture:model-image-layer-inputs:" + modelImageId.value())
                    .refusalLabel("Update Model Image Layer Inputs")
                    .admit((edit, transactionLabel) -> {
                        for (final Object undoable : preparedUndoables) {
                            final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
                            if (!Boolean.TRUE.equals(accepted)) {
                                throw new IllegalStateException(
                                        "Cubism rejected the model-image layer-input Undo entry.");
                            }
                            callSites.textureUndoForceRedo().invoke(undoable);
                        }
                        callSites.modelImageReset().invoke(modelImage);
                        attachFullRefreshListener(edit, source, app, modelImage);
                    })
                    .mutate(() -> {})
                    .verifyApplied(() -> layerInputsMatch(selectorMap, rawRef.guid, requestedLayerIds))
                    .refresh(fullRefreshRequirements())
                    .build());
            return readRelation(identity, source, model, modelImageId, modelImage);
        });
    }

    void setModelImageMemo(
            final String identity,
            final Object source,
            final Object model,
            final ModelImageId modelImageId,
            final String memo) {
        Objects.requireNonNull(modelImageId, "modelImageId");
        Objects.requireNonNull(memo, "memo");
        EditorHostThread.dispatch("Cubism model image memo write", () -> {
            requireModelImageInputWriteAuthorization();
            modelGuard.requireCurrent(identity, model);
            final Object manager = textureManager(source);
            final Object modelImage = findModelImage(manager, modelImageId);
            final String previousMemo = readMemo(modelImage);
            if (previousMemo.equals(memo)) {
                return null;
            }
            final Object app = callSites.appControllerInstanceStatic().invokeStatic();
            final Object uuUndo = callSites.uuUndoInstance().readStatic();
            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, UNDO_LABEL_SET_MEMO)
                    .subject("texture:model-image-memo:" + modelImageId.value())
                    .refusalLabel("Set Model Image Memo")
                    .admit((edit, transactionLabel) -> {
                        final Object undoable = callSites
                                .uuUndoLocalSimpleCreate()
                                .invoke(
                                        uuUndo,
                                        transactionLabel,
                                        Boolean.FALSE,
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                            callSites.modelImageSetMemo().invoke(modelImage, memo);
                                            return null;
                                        }),
                                        resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                            callSites.modelImageSetMemo().invoke(modelImage, previousMemo);
                                            return null;
                                        }),
                                        null);
                        final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
                        if (!Boolean.TRUE.equals(accepted)) {
                            throw new IllegalStateException("Cubism rejected the model-image memo Undo entry.");
                        }
                        attachFullRefreshListener(undoable, source, app, null);
                    })
                    .mutate(() -> callSites.modelImageSetMemo().invoke(modelImage, memo))
                    .verifyApplied(() -> memo.equals(readMemo(modelImage)))
                    .refresh(fullRefreshRequirements())
                    .build());
            return null;
        });
    }

    private boolean modelImageInputWriteAuthorized() {
        return authoringWriter != null
                && resolver.authorizesFeature(
                        EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                        EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                        EditorTextureSelectorContract.MODEL_IMAGE_INPUT_WRITE_REQUIRED_ALIASES);
    }

    private void requireModelImageInputWriteAuthorization() {
        if (!modelImageInputWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Model-image input authoring is unavailable without its verified transaction contract.");
        }
    }

    private static EnumSet<EditorRefreshRequirement> fullRefreshRequirements() {
        return EnumSet.of(
                EditorRefreshRequirement.MODEL_INSTANCES,
                EditorRefreshRequirement.PART_PALETTE,
                EditorRefreshRequirement.PROJECT_PALETTE,
                EditorRefreshRequirement.CANVAS,
                EditorRefreshRequirement.MARK_DIRTY);
    }

    private void attachFullRefreshListener(
            final Object undoable, final Object source, final Object app, final Object modelImageToReset) {
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            if (modelImageToReset != null) {
                callSites.modelImageReset().invoke(modelImageToReset);
            }
            callSites.modelSourceUpdateInstances().invoke(source);
            final Object completePack = callSites.appControllerCompletePack().invoke(app);
            callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
            callSites.completePackUpdateProject().invoke(completePack);
            callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            return null;
        });
        callSites.undoAddListener().invoke(undoable, listener);
    }

    private ModelImageRelation readRelation(
            final String identity,
            final Object source,
            final Object model,
            final ModelImageId modelImageId,
            final Object modelImage) {
        final TextureRelationsSnapshot snapshot = relationAccess.relations(identity, source, model);
        if (snapshot.availability() == TextureRelationsSnapshot.Availability.AVAILABLE) {
            for (final ModelImageRelation relation : snapshot.modelImages()) {
                if (modelImageId.equals(relation.id())) {
                    return relation;
                }
            }
        }
        return readRelationDirectly(modelImageId, modelImage);
    }

    private ModelImageRelation readRelationDirectly(final ModelImageId id, final Object modelImage) {
        final String name = stringValue(callSites.modelImageName().invoke(modelImage), "model image name");
        final int width = dimension(callSites.modelImageWidth().invoke(modelImage), "model image width");
        final int height = dimension(callSites.modelImageHeight().invoke(modelImage), "model image height");
        final String memo = readMemo(modelImage);
        final ModelImageEntry entry = new SimpleModelImageEntry(id, name, width, height, memo);
        final List<RawImageId> linkedRawImageIds = new ArrayList<>();
        for (final Object guid :
                list(callSites.modelImageLinkedRawImageGuids().invoke(modelImage), "linked raw images")) {
            linkedRawImageIds.add(new RawImageId(guidValue(guid, "linked raw image")));
        }
        final Object filterEnv = callSites.modelImageInputFilterEnv().invoke(modelImage);
        final Optional<RawImageId> currentRawImageId;
        final Map<RawImageId, List<RawLayerBinding>> inputsByRawImage;
        if (filterEnv == null) {
            currentRawImageId = Optional.empty();
            inputsByRawImage = Map.of();
        } else {
            requireInstance(FILTER_ENV_CLASS, filterEnv, "model image filter environment");
            final Object currentGuid = currentRawImageGuid(filterEnv);
            currentRawImageId = currentGuid == null
                    ? Optional.empty()
                    : Optional.of(new RawImageId(guidValue(currentGuid, "current raw image")));
            inputsByRawImage = readLayerInputs(filterEnv);
        }
        return new ModelImageRelation(
                id, entry, List.copyOf(linkedRawImageIds), currentRawImageId, inputsByRawImage, List.of());
    }

    private Map<RawImageId, List<RawLayerBinding>> readLayerInputs(final Object filterEnv) {
        if (!Boolean.TRUE.equals(
                callSites.modelImageFilterEnvHasLayerInputData().invoke(filterEnv))) {
            return Map.of();
        }
        final Object selectorMap = callSites.modelImageFilterEnvLayerInputData().invoke(filterEnv);
        requireInstance(SELECTOR_MAP_CLASS, selectorMap, "model image layer selector map");
        final Object rawMap = callSites.layerSelectorMapImageToLayerInput().invoke(selectorMap);
        if (!(rawMap instanceof Map<?, ?> map)) {
            throw new IllegalStateException("Model image layer selector map is not a map.");
        }
        final Map<RawImageId, List<RawLayerBinding>> values = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            final RawImageId rawImageId = new RawImageId(guidValue(entry.getKey(), "layer selector raw image"));
            final List<RawLayerBinding> bindings = new ArrayList<>();
            final List<?> layerInputs = list(entry.getValue(), "model image layer inputs");
            for (int inputOrder = 0; inputOrder < layerInputs.size(); inputOrder++) {
                final Object layerInput = layerInputs.get(inputOrder);
                requireInstance(LAYER_INPUT_CLASS, layerInput, "model image layer input");
                final Object layer = callSites.layerInputDataLayer().invoke(layerInput);
                requireInstance(LAYER_ENTRY_CLASS, layer, "model image layer entry");
                final RawLayerId rawLayerId =
                        new RawLayerId(guidValue(callSites.layerEntryGuid().invoke(layer), "model image raw layer"));
                bindings.add(new RawLayerBinding(
                        rawImageId,
                        rawLayerId,
                        inputOrder,
                        detailAvailability(callSites.layerInputDataAffine().invoke(layerInput)),
                        detailAvailability(
                                callSites.layerInputDataClippingOnTexturePx().invoke(layerInput))));
            }
            values.put(rawImageId, List.copyOf(bindings));
        }
        return Map.copyOf(values);
    }

    private static RawLayerBinding.DetailAvailability detailAvailability(final Object value) {
        return value == null
                ? RawLayerBinding.DetailAvailability.UNAVAILABLE
                : RawLayerBinding.DetailAvailability.AVAILABLE;
    }

    private Object currentRawImageGuid(final Object filterEnv) {
        if (!Boolean.TRUE.equals(
                callSites.modelImageFilterEnvHasCurrentImageGuid().invoke(filterEnv))) {
            return null;
        }
        return callSites.modelImageFilterEnvCurrentImageGuid().invoke(filterEnv);
    }

    private boolean currentRawImageMatches(final Object filterEnv, final RawImageId expected) {
        final Object currentGuid = currentRawImageGuid(filterEnv);
        return currentGuid != null && expected.value().equals(guidValue(currentGuid, "current raw image"));
    }

    private boolean layerInputsMatch(
            final Object selectorMap, final Object rawImageGuid, final List<RawLayerId> expectedLayerIds) {
        final Object currentRaw = callSites.layerSelectorMapGet().invoke(selectorMap, rawImageGuid);
        if (expectedLayerIds.isEmpty()) {
            return currentRaw == null;
        }
        if (!(currentRaw instanceof List<?> list) || list.size() != expectedLayerIds.size()) {
            return false;
        }
        for (int i = 0; i < list.size(); i++) {
            final Object layerInput = list.get(i);
            if (!callSites.layerInputDataClass().isInstance(layerInput)) {
                return false;
            }
            final Object layer = callSites.layerInputDataLayer().invoke(layerInput);
            if (!callSites.layerEntryClass().isInstance(layer)) {
                return false;
            }
            final String actualId = guidValue(callSites.layerEntryGuid().invoke(layer), "raw layer");
            if (!expectedLayerIds.get(i).value().equals(actualId)) {
                return false;
            }
        }
        return true;
    }

    private Map<RawLayerId, Object> collectRawLayers(final Object rawImage) {
        final Map<RawLayerId, Object> index = new LinkedHashMap<>();
        collectRawLayersInto(callSites.layeredImageChildren().invoke(rawImage), index);
        return index;
    }

    private void collectRawLayersInto(final Object childrenRaw, final Map<RawLayerId, Object> index) {
        for (final Object entry : list(childrenRaw, "raw layer")) {
            requireInstance(LAYER_ENTRY_CLASS, entry, "raw layer entry");
            final RawLayerId id =
                    new RawLayerId(guidValue(callSites.layerEntryGuid().invoke(entry), "raw layer"));
            index.put(id, entry);
            if (callSites.layerGroupClass().isInstance(entry)) {
                collectRawLayersInto(callSites.layerGroupChildren().invoke(entry), index);
            }
        }
    }

    private Object requireFilterEnv(final Object modelImage) {
        final Object filterEnv = callSites.modelImageInputFilterEnv().invoke(modelImage);
        if (filterEnv == null) {
            throw new IllegalStateException("Model image filter environment is unavailable.");
        }
        requireInstance(FILTER_ENV_CLASS, filterEnv, "model image filter environment");
        return filterEnv;
    }

    private Object requireSelectorMap(final Object filterEnv) {
        final Object selectorMap = callSites.modelImageFilterEnvLayerInputData().invoke(filterEnv);
        if (selectorMap == null) {
            throw new IllegalStateException("Model image layer-input map is unavailable.");
        }
        requireInstance(SELECTOR_MAP_CLASS, selectorMap, "model image layer selector map");
        return selectorMap;
    }

    private Object findModelImage(final Object manager, final ModelImageId id) {
        for (final Object image : list(callSites.textureManagerAllModelImages().invoke(manager), "model image")) {
            requireInstance(MODEL_IMAGE_CLASS, image, "model image");
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (id.value().equals(guidValue(guid, "model image"))) {
                return image;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    private RawImageRef findRawImage(final Object manager, final RawImageId id) {
        for (final Object wrapper : list(callSites.textureManagerRawImages().invoke(manager), "raw image")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            requireInstance(LAYERED_IMAGE_CLASS, image, "raw image");
            final Object guid = callSites.layeredImageGuid().invoke(image);
            if (id.value().equals(guidValue(guid, "raw image"))) {
                return new RawImageRef(image, guid);
            }
        }
        throw new NoSuchElementException("Cubism raw image is absent: " + id.value());
    }

    private String readMemo(final Object modelImage) {
        final Object raw = callSites.modelImageMemo().invoke(modelImage);
        return raw instanceof String value ? value : "";
    }

    private Object textureManager(final Object source) {
        final Object manager = callSites.modelSourceTextureManager().invoke(source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    private void requireInstance(final String alias, final Object value, final String label) {
        if (!callSites.classCheck(alias).isInstance(value)) {
            throw new IllegalStateException(label + " has an invalid verified host type.");
        }
    }

    private String guidValue(final Object guid, final String label) {
        if (guid == null) {
            throw new IllegalStateException("Editor " + label + " GUID is unavailable.");
        }
        final Object raw = callSites.guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    private static String stringValue(final Object value, final String label) {
        if (!(value instanceof String text)) {
            throw new IllegalStateException("Editor " + label + " is invalid.");
        }
        return text;
    }

    private static int dimension(final Object value, final String label) {
        if (!(value instanceof Integer number) || number < 0) {
            throw new IllegalStateException("Editor " + label + " is invalid.");
        }
        return number;
    }

    private static List<?> list(final Object value, final String label) {
        if (value == null || !(value instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        final List<Object> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    private record RawImageRef(Object image, Object guid) {}

    private record SimpleModelImageEntry(ModelImageId id, String name, int width, int height, String memo)
            implements ModelImageEntry {}
}
