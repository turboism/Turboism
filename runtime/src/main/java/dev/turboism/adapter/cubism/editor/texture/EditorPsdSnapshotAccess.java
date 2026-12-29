package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPsdSnapshotSelectorContract;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exact-version projection from Editor PSD resources to immutable Turboism snapshots. */
public final class EditorPsdSnapshotAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorCurrentGuard currentGuard;
    private final Object readCoreLock = new Object();
    private EditorObjectReadCore objectReadCore;
    private boolean closed;

    /**
     * Creates a new editor psd snapshot access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     */
    public EditorPsdSnapshotAccess(final VerifiedMemberResolver resolver, final EditorCurrentGuard currentGuard) {
        this(resolver, currentGuard, null);
    }

    /**
     * Creates a new editor psd snapshot access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorPsdSnapshotAccess(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard currentGuard,
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
    }

    /**
     * Performs snapshots on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return snapshots result
     */
    public List<PsdClipMaskDocumentSnapshot> snapshots(final String identity, final Object source, final Object model) {
        requireAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Map<String, List<ArtMeshId>> bindings = artMeshBindings(identity, source, model);
        final Object textureManager = callSites.invoke("cubism.editor-model.model-source.texture-manager", source);
        final List<PsdClipMaskDocumentSnapshot> result = new ArrayList<>();
        for (Object wrapper : list(
                callSites.invoke("cubism.editor-model.texture-manager.raw-images", textureManager),
                "Editor raw image collection")) {
            final Object image = callSites.invoke("cubism.editor-model.layered-image-wrapper.image", wrapper);
            if (!callSites.isInstance("cubism.editor-model.layered-image.class", image)) {
                continue;
            }
            final String documentId = guid(callSites.invoke("cubism.editor-model.layered-image.guid", image));
            final Object psdFile = callSites.invoke("cubism.editor-model.layered-image.psd-file", image);
            final String fileName = psdFile instanceof File file ? file.getName() : String.valueOf(psdFile);
            final List<Object> roots = list(
                    callSites.invoke("cubism.editor-model.layered-image.children", image),
                    "Editor layered image children collection");
            result.add(new PsdClipMaskDocumentSnapshot(documentId, safeFileName(fileName), layers(roots, bindings)));
        }
        currentGuard.requireCurrent(identity, model);
        return List.copyOf(result);
    }

    private Map<String, List<ArtMeshId>> artMeshBindings(
            final String identity, final Object source, final Object model) {
        // Bindings are keyed by the verified layer GUID string, not by host
        // object identity, so distinct wrapper instances of the same layer
        // still resolve to the same stable identity.
        final Map<String, List<ArtMeshId>> bindings = new LinkedHashMap<>();
        final EditorObjectReadCore core = objectReadCore();
        for (var objRef : core.artMeshes(identity, source, model)) {
            final Object hostSource = objRef.source();
            final ArtMeshId drawableId = new ArtMeshId(objRef.id());
            final Object extension =
                    callSites.invoke("cubism.editor-model.art-mesh-source.texture-input-extension", hostSource);
            // An ArtMesh without a PSD texture-input extension is not PSD-bound;
            // that is the genuinely optional case and is skipped.
            if (!callSites.isInstance("cubism.editor-model.texture-input-extension.class", extension)) {
                continue;
            }
            final Object input =
                    callSites.invoke("cubism.editor-model.texture-input-extension.model-image-input", extension);
            if (!callSites.isInstance("cubism.editor-model.texture-input-model-image.class", input)) {
                continue;
            }
            final Object modelImage =
                    callSites.invoke("cubism.editor-model.texture-input-model-image.model-image", input);
            if (!callSites.isInstance("cubism.editor-model.model-image.class", modelImage)) {
                continue;
            }
            final Object inputDataValue =
                    callSites.invoke("cubism.editor-model.model-image.current-layer-input-data", modelImage);
            // No layer input data is the genuinely optional case for a PSD-bound
            // ArtMesh without a layer binding; only a non-iterable non-null value
            // is a projection error.
            final List<Object> inputDataList =
                    inputDataValue == null ? List.of() : list(inputDataValue, "Editor layer input data collection");
            for (Object inputData : inputDataList) {
                if (!callSites.isInstance("cubism.editor-model.layer-input-data.class", inputData)) {
                    throw new IllegalStateException("Editor layer input data collection contains an invalid value.");
                }
                final Object layer = callSites.invoke("cubism.editor-model.layer-input-data.layer", inputData);
                if (layer == null) {
                    continue;
                }
                if (!callSites.isInstance("cubism.editor-model.layer-entry.class", layer)) {
                    throw new IllegalStateException("Editor layer binding is not a layer entry.");
                }
                bindings.computeIfAbsent(layerId(layer), ignored -> new ArrayList<>())
                        .add(drawableId);
            }
        }
        return bindings;
    }

    private List<PsdLayerSnapshot> layers(final List<Object> entries, final Map<String, List<ArtMeshId>> bindings) {
        final int size = entries.size();
        if (size == 0) {
            return List.of();
        }
        final boolean[] isLayerEntry = new boolean[size];
        final boolean[] clippingFlags = new boolean[size];
        final boolean[] clippingEvaluated = new boolean[size];
        final String[] layerIds = new String[size];
        boolean hasClippingLayer = false;
        boolean pendingForwardBase = false;
        for (int index = 0; index < size; index++) {
            final Object entry = entries.get(index);
            if (entry != null && callSites.isInstance("cubism.editor-model.layer-entry.class", entry)) {
                isLayerEntry[index] = true;
                final boolean clipping =
                        booleanValue(callSites.invoke("cubism.editor-model.layer-entry.clipping", entry));
                clippingFlags[index] = clipping;
                clippingEvaluated[index] = true;
                if (clipping) {
                    hasClippingLayer = true;
                    pendingForwardBase = true;
                } else {
                    pendingForwardBase = false;
                }
            } else if (entry != null && pendingForwardBase) {
                final boolean clipping =
                        booleanValue(callSites.invoke("cubism.editor-model.layer-entry.clipping", entry));
                clippingFlags[index] = clipping;
                clippingEvaluated[index] = true;
                if (!clipping) {
                    pendingForwardBase = false;
                }
            }
        }
        final int[] nextBaseIndex;
        if (hasClippingLayer) {
            nextBaseIndex = new int[size];
            int nearestRightBase = -1;
            boolean pendingBackwardBase = false;
            for (int index = size - 1; index >= 0; index--) {
                if (clippingEvaluated[index]) {
                    if (!clippingFlags[index]) {
                        nearestRightBase = index;
                        pendingBackwardBase = false;
                    } else if (isLayerEntry[index]) {
                        nextBaseIndex[index] = nearestRightBase;
                        if (nearestRightBase == -1) {
                            pendingBackwardBase = true;
                        }
                    }
                } else if (pendingBackwardBase) {
                    final Object entry = entries.get(index);
                    if (entry != null) {
                        final boolean clipping =
                                booleanValue(callSites.invoke("cubism.editor-model.layer-entry.clipping", entry));
                        clippingFlags[index] = clipping;
                        clippingEvaluated[index] = true;
                        if (!clipping) {
                            nearestRightBase = index;
                            pendingBackwardBase = false;
                        }
                    }
                }
            }
        } else {
            nextBaseIndex = null;
        }
        final List<PsdLayerSnapshot> result = new ArrayList<>();
        int nearestLeftBase = -1;
        for (int index = 0; index < size; index++) {
            if (clippingEvaluated[index] && !clippingFlags[index]) {
                nearestLeftBase = index;
            }
            if (!isLayerEntry[index]) {
                continue;
            }
            final Object entry = entries.get(index);
            final boolean clipping = clippingFlags[index];
            final Optional<String> base;
            if (clipping) {
                final int baseIndex = nextBaseIndex[index] != -1 ? nextBaseIndex[index] : nearestLeftBase;
                base = baseIndex != -1 ? Optional.of(resolveLayerId(entries, layerIds, baseIndex)) : Optional.empty();
            } else {
                base = Optional.empty();
            }
            final List<Object> children = callSites.isInstance("cubism.editor-model.layer-group.class", entry)
                    ? list(
                            callSites.invoke("cubism.editor-model.layer-group.children", entry),
                            "Editor layer group children collection")
                    : List.of();
            final String id = resolveLayerId(entries, layerIds, index);
            result.add(new PsdLayerSnapshot(
                    id,
                    layerName(entry, id),
                    booleanValue(callSites.invoke("cubism.editor-model.layer-entry.visible", entry)),
                    clipping,
                    deduplicate(bindings.getOrDefault(id, List.of())),
                    base,
                    layers(children, bindings)));
        }
        return List.copyOf(result);
    }

    private EditorObjectReadCore objectReadCore() {
        synchronized (readCoreLock) {
            if (closed) {
                throw new IllegalStateException("EditorPsdSnapshotAccess is closed.");
            }
            if (objectReadCore == null) {
                objectReadCore = new EditorObjectReadCore(resolver, currentGuard, null);
            }
            return objectReadCore;
        }
    }

    private String resolveLayerId(final List<Object> entries, final String[] layerIds, final int index) {
        String id = layerIds[index];
        if (id == null) {
            id = layerId(entries.get(index));
            layerIds[index] = id;
        }
        return id;
    }

    private String layerId(final Object entry) {
        return guid(callSites.invoke("cubism.editor-model.layer-entry.guid", entry));
    }

    private String layerName(final Object entry, final String fallbackId) {
        final Object value = callSites.invoke("cubism.editor-model.layer-entry.name", entry);
        final String name = value instanceof String text ? text.trim() : "";
        return name.isEmpty() ? fallbackId : name;
    }

    private String guid(final Object value) {
        final Object raw = callSites.invoke("cubism.editor-model.guid.value", value);
        final String text = raw instanceof String string ? string.trim() : "";
        if (text.isEmpty()) {
            throw new IllegalStateException("Verified PSD identity is unavailable.");
        }
        return text;
    }

    private void requireAuthorized() {
        if (!resolver.authorizesFeature(
                EditorPsdSnapshotSelectorContract.ADAPTER_SLICE_ID,
                EditorPsdSnapshotSelectorContract.CAPABILITY_ID,
                EditorPsdSnapshotSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "PSD snapshots are unavailable without exact verified host evidence.");
        }
    }

    private static List<ArtMeshId> deduplicate(final List<ArtMeshId> ids) {
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static String safeFileName(final String value) {
        final String name = value == null ? "" : new File(value).getName();
        return name.isBlank() ? "unknown.psd" : name;
    }

    private static boolean booleanValue(final Object value) {
        if (value instanceof Boolean result) {
            return result;
        }
        throw new IllegalStateException("Verified PSD boolean value is invalid.");
    }

    private static List<Object> list(final Object value, final String label) {
        if (value == null || !(value instanceof Iterable<?> iterable)) {
            throw new IllegalStateException(label + " must be an iterable.");
        }
        final List<Object> result = new ArrayList<>();
        iterable.forEach(result::add);
        return result;
    }

    /**
     * Releases the reused object read core and any prebound PSD snapshot call-site handles owned by this access facade.
     */
    @Override
    public void close() {
        final EditorObjectReadCore core;
        synchronized (readCoreLock) {
            closed = true;
            core = objectReadCore;
            objectReadCore = null;
        }
        try {
            if (core != null) {
                core.close();
            }
        } finally {
            if (ownsCallSites) {
                callSites.close();
            }
        }
    }
}
