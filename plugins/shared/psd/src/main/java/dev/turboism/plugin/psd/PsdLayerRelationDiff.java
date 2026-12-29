package dev.turboism.plugin.psd;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.RawImageDetails;
import dev.turboism.sdk.cubism.model.RawLayerDetails;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Stateless diff calculator comparing pre- and post-replacement {@link TextureRelationsSnapshot}
 * instances for a replaced raw layered image.
 */
public final class PsdLayerRelationDiff {

    private PsdLayerRelationDiff() {}

    /**
     * Flattened immutable summary of one raw layer entry.
     *
     * @param rawLayerId host raw-layer identifier
     * @param psdLayerId optional numeric PSD layer identifier
     * @param name layer display name
     * @param entryKind layer entry kind ({@code PIXEL} or {@code GROUP})
     */
    public record LayerSummary(
            String rawLayerId, Optional<String> psdLayerId, String name, RawLayerDetails.EntryKind entryKind) {

        /**
         * Validates non-null layer summary fields.
         *
         * @param rawLayerId host raw-layer identifier
         * @param psdLayerId optional numeric PSD layer identifier
         * @param name layer display name
         * @param entryKind layer entry kind
         */
        public LayerSummary {
            rawLayerId = Objects.requireNonNull(rawLayerId, "rawLayerId");
            psdLayerId = Objects.requireNonNull(psdLayerId, "psdLayerId");
            name = Objects.requireNonNull(name, "name");
            entryKind = Objects.requireNonNull(entryKind, "entryKind");
        }

        /**
         * Converts this layer summary into a JSON-encodable map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("rawLayerId", rawLayerId);
            out.put("psdLayerId", psdLayerId.orElse(null));
            out.put("name", name);
            out.put("entryKind", entryKind.name());
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Structured diff of layers and affected texture-graph dependents for one PSD replacement.
     *
     * @param beforeAvailable whether a pre-replace relations snapshot was available
     * @param afterAvailable whether a post-replace relations snapshot was available
     * @param addedLayers layers present after replacement that were absent before
     * @param removedLayers layers present before replacement that are absent after
     * @param retainedLayers layers present both before and after replacement
     * @param affectedModelImageIds model images linked to the replaced raw image
     * @param affectedArtMeshIds ArtMeshes referencing any affected model image
     */
    public record Result(
            boolean beforeAvailable,
            boolean afterAvailable,
            List<LayerSummary> addedLayers,
            List<LayerSummary> removedLayers,
            List<LayerSummary> retainedLayers,
            List<ModelImageId> affectedModelImageIds,
            List<ArtMeshId> affectedArtMeshIds) {

        /**
         * Validates and defensively copies result collections.
         *
         * @param beforeAvailable whether a pre-replace relations snapshot was available
         * @param afterAvailable whether a post-replace relations snapshot was available
         * @param addedLayers added layer summaries
         * @param removedLayers removed layer summaries
         * @param retainedLayers retained layer summaries
         * @param affectedModelImageIds affected model image identifiers
         * @param affectedArtMeshIds affected ArtMesh identifiers
         */
        public Result {
            addedLayers = List.copyOf(Objects.requireNonNull(addedLayers, "addedLayers"));
            removedLayers = List.copyOf(Objects.requireNonNull(removedLayers, "removedLayers"));
            retainedLayers = List.copyOf(Objects.requireNonNull(retainedLayers, "retainedLayers"));
            affectedModelImageIds = List.copyOf(Objects.requireNonNull(affectedModelImageIds, "affectedModelImageIds"));
            affectedArtMeshIds = List.copyOf(Objects.requireNonNull(affectedArtMeshIds, "affectedArtMeshIds"));
        }

        /**
         * Converts this diff result into a JSON-encodable map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("beforeAvailable", beforeAvailable);
            out.put("afterAvailable", afterAvailable);
            out.put("addedLayers", addedLayers.stream().map(LayerSummary::toMap).toList());
            out.put(
                    "removedLayers",
                    removedLayers.stream().map(LayerSummary::toMap).toList());
            out.put(
                    "retainedLayers",
                    retainedLayers.stream().map(LayerSummary::toMap).toList());
            out.put("addedCount", addedLayers.size());
            out.put("removedCount", removedLayers.size());
            out.put("retainedCount", retainedLayers.size());
            out.put(
                    "affectedModelImageIds",
                    affectedModelImageIds.stream().map(ModelImageId::value).toList());
            out.put(
                    "affectedArtMeshIds",
                    affectedArtMeshIds.stream().map(ArtMeshId::value).toList());
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Computes a structured layer and affected-dependent diff between {@code before} and {@code after}
     * relation snapshots.
     *
     * @param before optional pre-replace relation snapshot
     * @param after optional post-replace relation snapshot
     * @param beforeRawImageId raw image identifier before replacement
     * @param afterRawImageId raw image identifier after replacement
     * @return immutable diff result
     */
    public static Result diff(
            final Optional<TextureRelationsSnapshot> before,
            final Optional<TextureRelationsSnapshot> after,
            final RawImageId beforeRawImageId,
            final RawImageId afterRawImageId) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(beforeRawImageId, "beforeRawImageId");
        Objects.requireNonNull(afterRawImageId, "afterRawImageId");

        final boolean beforeAvailable =
                before.isPresent() && before.orElseThrow().isAvailable();
        final boolean afterAvailable = after.isPresent() && after.orElseThrow().isAvailable();

        final Map<String, LayerSummary> beforeLayers =
                beforeAvailable ? flattenLayers(before.orElseThrow().rawImage(beforeRawImageId)) : Map.of();
        final Map<String, LayerSummary> afterLayers =
                afterAvailable ? flattenLayers(after.orElseThrow().rawImage(afterRawImageId)) : Map.of();

        final List<LayerSummary> added = new ArrayList<>();
        final List<LayerSummary> retained = new ArrayList<>();
        final List<LayerSummary> removed = new ArrayList<>();

        for (final Map.Entry<String, LayerSummary> entry : afterLayers.entrySet()) {
            if (beforeLayers.containsKey(entry.getKey())) {
                retained.add(entry.getValue());
            } else {
                added.add(entry.getValue());
            }
        }
        for (final Map.Entry<String, LayerSummary> entry : beforeLayers.entrySet()) {
            if (!afterLayers.containsKey(entry.getKey())) {
                removed.add(entry.getValue());
            }
        }

        final Set<ModelImageId> affectedModelImages = new LinkedHashSet<>();
        final Set<ArtMeshId> affectedArtMeshes = new LinkedHashSet<>();

        if (afterAvailable) {
            collectDependents(after.orElseThrow(), afterRawImageId, affectedModelImages, affectedArtMeshes);
        }
        if (beforeAvailable) {
            collectDependents(before.orElseThrow(), beforeRawImageId, affectedModelImages, affectedArtMeshes);
        }

        return new Result(
                beforeAvailable,
                afterAvailable,
                added,
                removed,
                retained,
                List.copyOf(affectedModelImages),
                List.copyOf(affectedArtMeshes));
    }

    private static void collectDependents(
            final TextureRelationsSnapshot snapshot,
            final RawImageId rawImageId,
            final Set<ModelImageId> modelImageOut,
            final Set<ArtMeshId> artMeshOut) {
        for (final ModelImageRelation relation : snapshot.modelImages()) {
            final boolean matchesCurrent =
                    relation.currentRawImageId().filter(rawImageId::equals).isPresent();
            final boolean matchesLinked = relation.linkedRawImageIds().contains(rawImageId);
            if (matchesCurrent || matchesLinked) {
                modelImageOut.add(relation.id());
                artMeshOut.addAll(relation.usingArtMeshIds());
            }
        }
        if (!modelImageOut.isEmpty()) {
            for (final ArtMeshTextureInputs meshInputs : snapshot.artMeshInputs()) {
                for (final TextureInputBinding input : meshInputs.inputs()) {
                    if (input.kind() == TextureInputBinding.Kind.MODEL_IMAGE
                            && input.modelImageId()
                                    .filter(modelImageOut::contains)
                                    .isPresent()) {
                        artMeshOut.add(meshInputs.id());
                        break;
                    }
                }
            }
        }
    }

    private static Map<String, LayerSummary> flattenLayers(final Optional<RawImageDetails> maybeRaw) {
        if (maybeRaw.isEmpty()) {
            return Map.of();
        }
        final Map<String, LayerSummary> result = new LinkedHashMap<>();
        flattenRecursive(maybeRaw.orElseThrow().layers(), result);
        return result;
    }

    private static void flattenRecursive(
            final List<RawLayerDetails> layers, final Map<String, LayerSummary> accumulator) {
        for (final RawLayerDetails layer : layers) {
            final String key = layerKey(layer);
            accumulator.putIfAbsent(
                    key, new LayerSummary(layer.id().value(), layer.psdLayerId(), layer.name(), layer.entryKind()));
            if (!layer.children().isEmpty()) {
                flattenRecursive(layer.children(), accumulator);
            }
        }
    }

    private static String layerKey(final RawLayerDetails layer) {
        if (layer.psdLayerId().isPresent() && !layer.psdLayerId().orElseThrow().isBlank()) {
            return "psd:" + layer.entryKind().name() + ":" + layer.psdLayerId().orElseThrow();
        }
        return "raw:" + layer.entryKind().name() + ":" + layer.id().value();
    }
}
