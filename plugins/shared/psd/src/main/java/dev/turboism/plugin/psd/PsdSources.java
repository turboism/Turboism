package dev.turboism.plugin.psd;

import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import java.util.*;

/**
 * Keeps external PSD metadata immutable across preview and commit.
 *
 * @param documentIds selected in-model PSD document IDs; empty with no external files selects all
 *     model PSDs
 * @param external externally loaded PSD document snapshots to bind against model layers and meshes
 */
public record PsdSources(Set<String> documentIds, List<PsdClipMaskDocumentSnapshot> external) {
    /** File extension accepted for external PSD files. */
    public static final String EXTENSION = "psd";

    /** Maximum number of external PSD files allowed in a single selection. */
    public static final int MAX_FILES = 16;

    private static final String PREFIX = "external:";
    private static final String INVALID = "Invalid PSD selection";
    private static final String READ_ERROR = "Cannot read PSD layer metadata";
    private static final String PARENT = "..", SUBSTITUTE = "_", SEPARATOR = ":", FOLDER = "/";

    /**
     * Defensively copies {@code documentIds} and {@code external} and validates the external file
     * limit.
     *
     * @param documentIds selected in-model PSD document IDs
     * @param external externally loaded PSD document snapshots
     * @throws IllegalArgumentException if {@code external} exceeds {@link #MAX_FILES}
     */
    public PsdSources {
        documentIds = Set.copyOf(documentIds);
        external = List.copyOf(external);
        if (external.size() > MAX_FILES) throw new IllegalArgumentException(INVALID);
    }

    /**
     * Reads layer metadata from an authorized external PSD handle into a snapshot.
     *
     * <p>Requires a worker thread because the authorized metadata read blocks until completion.
     *
     * @param files authorized user-file access service used to read PSD layers
     * @param handle authorized handle pointing to the external PSD file
     * @param ordinal zero-based selection ordinal used to construct a stable synthetic document ID
     * @return immutable snapshot of the external PSD's layer metadata
     * @throws IllegalArgumentException if the PSD metadata is truncated or unavailable
     */
    public static PsdClipMaskDocumentSnapshot read(UserFileAccessService files, UserFileHandle handle, int ordinal) {
        String name = handle.displayName();
        var result = files.readPsdLayers(handle).toCompletableFuture().join();
        if (result.truncated() || result.value().isEmpty()) throw new IllegalArgumentException(READ_ERROR);
        return new PsdClipMaskDocumentSnapshot(
                PREFIX + ordinal + SEPARATOR + name,
                name.replace(PARENT, SUBSTITUTE),
                result.value().orElseThrow());
    }

    /**
     * Resolves selected model PSDs and binds external PSD layers to matching model ArtMesh IDs.
     *
     * <p>Uses all model PSDs for an empty selection and rejects stale document IDs.
     *
     * @param documents available in-model PSD document snapshots
     * @param meshes model drawables used as fallback name targets when no model PSD filename
     *     matches an external PSD
     * @return resolved list of model and bound external PSD document snapshots
     * @throws IllegalArgumentException if any ID in {@link #documentIds()} is absent from {@code
     *     documents}
     */
    public List<PsdClipMaskDocumentSnapshot> resolve(
            List<PsdClipMaskDocumentSnapshot> documents, List<Drawable> meshes) {
        if (documentIds.isEmpty() && external.isEmpty()) return documents;
        var result = new ArrayList<PsdClipMaskDocumentSnapshot>();
        var missing = new HashSet<>(documentIds);
        for (var doc : documents) {
            if (missing.remove(doc.documentId())) result.add(doc);
        }
        if (!missing.isEmpty()) throw new IllegalArgumentException(INVALID);
        for (var file : external) {
            var scope = documents.stream()
                    .filter(doc -> {
                        String path = doc.relativePath();
                        return path.substring(path.lastIndexOf(FOLDER) + FOLDER.length())
                                .equalsIgnoreCase(file.relativePath());
                    })
                    .toList();
            var bindings = new Bindings();
            for (var doc : scope.isEmpty() ? documents : scope) bindings.index(doc.layers(), List.of());
            if (scope.isEmpty()) {
                for (var mesh : meshes) bindings.meshes.merge(mesh.name(), List.of(mesh.id()), Bindings::ambiguous);
            }
            var unique = new Bindings();
            unique.index(file.layers(), List.of());
            result.add(new PsdClipMaskDocumentSnapshot(
                    file.documentId(), file.relativePath(), bindings.bind(file.layers(), List.of(), unique)));
        }
        return List.copyOf(result);
    }

    private static final class Bindings {
        private final Map<List<String>, List<ArtMeshId>> paths = new HashMap<>();
        private final Map<String, List<ArtMeshId>> names = new HashMap<>(), meshes = new HashMap<>();
        private final Set<List<String>> repeatedPaths = new HashSet<>();
        private final Set<String> repeatedNames = new HashSet<>();

        private static List<ArtMeshId> ambiguous(List<ArtMeshId> first, List<ArtMeshId> second) {
            return List.of();
        }

        private static List<String> path(List<String> parent, String name) {
            var key = new ArrayList<>(parent);
            key.add(name);
            return key;
        }

        void index(List<PsdLayerSnapshot> layers, List<String> parent) {
            for (var layer : layers) {
                var key = path(parent, layer.name());
                if (paths.containsKey(key)) repeatedPaths.add(key);
                if (names.containsKey(layer.name())) repeatedNames.add(layer.name());
                paths.merge(key, layer.artMeshIds(), Bindings::ambiguous);
                names.merge(layer.name(), layer.artMeshIds(), Bindings::ambiguous);
                index(layer.children(), key);
            }
        }

        List<PsdLayerSnapshot> bind(List<PsdLayerSnapshot> layers, List<String> parent, Bindings unique) {
            var result = new ArrayList<PsdLayerSnapshot>();
            for (var layer : layers) {
                var key = path(parent, layer.name());
                List<ArtMeshId> ids = List.of();
                if (!unique.repeatedPaths.contains(key) && layer.children().isEmpty()) {
                    if (paths.containsKey(key)) ids = paths.get(key);
                    else if (!unique.repeatedNames.contains(layer.name()))
                        ids = names.getOrDefault(layer.name(), meshes.getOrDefault(layer.name(), List.of()));
                }
                result.add(new PsdLayerSnapshot(
                        layer.layerId(),
                        layer.name(),
                        layer.visible(),
                        layer.clipping(),
                        ids,
                        layer.clippingBaseLayerId(),
                        bind(layer.children(), key, unique)));
            }
            return result;
        }
    }
}
