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
        final Object textureManager = callSites.modelSourceTextureManager().invoke(source);
        final List<PsdClipMaskDocumentSnapshot> result = new ArrayList<>();
        for (Object wrapper :
                list(callSites.textureManagerRawImages().invoke(textureManager), "Editor raw image collection")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            if (!callSites.layeredImageClass().isInstance(image)) {
                continue;
            }
            final String documentId = guid(callSites.layeredImageGuid().invoke(image));
            final Object psdFile = callSites.layeredImagePsdFile().invoke(image);
            final String fileName = psdFile instanceof File file ? file.getName() : String.valueOf(psdFile);
            final List<Object> roots =
                    list(callSites.layeredImageChildren().invoke(image), "Editor layered image children collection");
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
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, currentGuard, null);
        for (var objRef : core.artMeshes(identity, source, model)) {
            final Object hostSource = objRef.source();
            final ArtMeshId drawableId = new ArtMeshId(objRef.id());
            final Object extension =
                    callSites.artMeshSourceTextureInputExtension().invoke(hostSource);
            // An ArtMesh without a PSD texture-input extension is not PSD-bound;
            // that is the genuinely optional case and is skipped.
            if (!callSites.textureInputExtensionClass().isInstance(extension)) {
                continue;
            }
            final Object input =
                    callSites.textureInputExtensionModelImageInput().invoke(extension);
            if (!callSites.textureInputModelImageClass().isInstance(input)) {
                continue;
            }
            final Object modelImage =
                    callSites.textureInputModelImageModelImage().invoke(input);
            if (!callSites.modelImageClass().isInstance(modelImage)) {
                continue;
            }
            final Object inputDataValue =
                    callSites.modelImageCurrentLayerInputData().invoke(modelImage);
            // No layer input data is the genuinely optional case for a PSD-bound
            // ArtMesh without a layer binding; only a non-iterable non-null value
            // is a projection error.
            final List<Object> inputDataList =
                    inputDataValue == null ? List.of() : list(inputDataValue, "Editor layer input data collection");
            for (Object inputData : inputDataList) {
                if (!callSites.layerInputDataClass().isInstance(inputData)) {
                    throw new IllegalStateException("Editor layer input data collection contains an invalid value.");
                }
                final Object layer = callSites.layerInputDataLayer().invoke(inputData);
                if (layer == null) {
                    continue;
                }
                if (!callSites.layerEntryClass().isInstance(layer)) {
                    throw new IllegalStateException("Editor layer binding is not a layer entry.");
                }
                bindings.computeIfAbsent(layerId(layer), ignored -> new ArrayList<>())
                        .add(drawableId);
            }
        }
        return bindings;
    }

    private List<PsdLayerSnapshot> layers(final List<Object> entries, final Map<String, List<ArtMeshId>> bindings) {
        final List<PsdLayerSnapshot> result = new ArrayList<>();
        for (int index = 0; index < entries.size(); index++) {
            final Object entry = entries.get(index);
            if (!callSites.layerEntryClass().isInstance(entry)) {
                continue;
            }
            final boolean clipping = booleanValue(callSites.layerEntryClipping().invoke(entry));
            final Optional<String> base = clipping ? nearestBase(entries, index).map(this::layerId) : Optional.empty();
            final List<Object> children = callSites.layerGroupClass().isInstance(entry)
                    ? list(callSites.layerGroupChildren().invoke(entry), "Editor layer group children collection")
                    : List.of();
            result.add(new PsdLayerSnapshot(
                    layerId(entry),
                    layerName(entry),
                    booleanValue(callSites.layerEntryVisible().invoke(entry)),
                    clipping,
                    deduplicate(bindings.getOrDefault(layerId(entry), List.of())),
                    base,
                    layers(children, bindings)));
        }
        return List.copyOf(result);
    }

    private Optional<Object> nearestBase(final List<Object> entries, final int clippingIndex) {
        for (int index = clippingIndex + 1; index < entries.size(); index++) {
            final Object candidate = entries.get(index);
            if (candidate != null
                    && !booleanValue(callSites.layerEntryClipping().invoke(candidate))) {
                return Optional.of(candidate);
            }
        }
        for (int index = clippingIndex - 1; index >= 0; index--) {
            final Object candidate = entries.get(index);
            if (candidate != null
                    && !booleanValue(callSites.layerEntryClipping().invoke(candidate))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    private String layerId(final Object entry) {
        return guid(callSites.layerEntryGuid().invoke(entry));
    }

    private String layerName(final Object entry) {
        final Object value = callSites.layerEntryName().invoke(entry);
        final String name = value instanceof String text ? text.trim() : "";
        return name.isEmpty() ? layerId(entry) : name;
    }

    private String guid(final Object value) {
        final Object raw = callSites.guidValue().invoke(value);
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
     * Releases all prebound PSD snapshot call-site handles owned by this access facade.
     */
    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
