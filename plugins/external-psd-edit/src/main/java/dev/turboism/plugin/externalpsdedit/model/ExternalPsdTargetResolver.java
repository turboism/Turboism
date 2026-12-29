package dev.turboism.plugin.externalpsdedit.model;

import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.Session;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.SessionKey;
import dev.turboism.plugin.externalpsdedit.model.ExternalPsdSessionModels.TargetSeed;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot.ModelImageSource;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/** Pure relation-graph lookup helpers for external PSD edit target resolution. */
public final class ExternalPsdTargetResolver {

    private ExternalPsdTargetResolver() {}

    /**
     * Builds a target seed for {@code raw} when it maps uniquely to model images in {@code relations}.
     *
     * @param relations texture source relations snapshot
     * @param modelId target Cubism model identifier
     * @param raw raw image identifier
     * @return target seed when unambiguous, otherwise empty
     */
    public static Optional<TargetSeed> targetSeed(
            final TextureSourcesSnapshot relations, final ModelId modelId, final RawImageId raw) {
        return sessionKeyForRaw(relations, modelId, raw).map(key -> new TargetSeed(key, raw));
    }

    /**
     * Resolves a unique session key anchored on the model images referencing {@code raw}.
     *
     * @param relations texture source relations snapshot
     * @param modelId target Cubism model identifier
     * @param raw raw image identifier
     * @return session key when unique and non-empty, otherwise empty
     */
    public static Optional<SessionKey> sessionKeyForRaw(
            final TextureSourcesSnapshot relations, final ModelId modelId, final RawImageId raw) {
        if (relations.rawImages().stream()
                        .filter(value -> value.id().equals(raw))
                        .count()
                != 1) {
            return Optional.empty();
        }
        final List<ModelImageId> imageIds = relations.modelImages().stream()
                .filter(value -> value.currentRawImageId().filter(raw::equals).isPresent())
                .map(ModelImageSource::id)
                .toList();
        if (imageIds.isEmpty() || Set.copyOf(imageIds).size() != imageIds.size()) {
            return Optional.empty();
        }
        return Optional.of(new SessionKey(relations.binding(), modelId, relations.generation(), Set.copyOf(imageIds)));
    }

    /**
     * Finds the single raw image currently backing all {@code imageIds} in {@code relations}.
     *
     * @param relations texture source relations snapshot
     * @param imageIds model image identifiers
     * @return unique raw image identifier, or empty when ambiguous or missing
     */
    public static Optional<RawImageId> uniqueRawForModelImages(
            final TextureSourcesSnapshot relations, final Set<ModelImageId> imageIds) {
        if (imageIds.isEmpty()) {
            return Optional.empty();
        }
        final Set<RawImageId> candidates = new LinkedHashSet<>();
        for (final ModelImageId imageId : imageIds) {
            final List<ModelImageSource> matches = relations.modelImages().stream()
                    .filter(value -> value.id().equals(imageId))
                    .toList();
            if (matches.size() != 1) {
                return Optional.empty();
            }
            final Optional<RawImageId> current = matches.get(0).currentRawImageId();
            if (current.isEmpty()) {
                return Optional.empty();
            }
            candidates.add(current.orElseThrow());
        }
        if (candidates.size() != 1) {
            return Optional.empty();
        }
        final RawImageId raw = candidates.iterator().next();
        return relations.rawImages().stream()
                                .filter(value -> value.id().equals(raw))
                                .count()
                        == 1
                ? Optional.of(raw)
                : Optional.empty();
    }

    /**
     * Resolves the current raw image backing {@code artMesh} via explicit model-image bindings.
     *
     * @param relations texture source relations snapshot
     * @param artMesh target ArtMesh identifier
     * @return resolved raw image identifier, or empty when ambiguous or unresolved
     */
    public static Optional<RawImageId> currentRawImage(
            final TextureSourcesSnapshot relations, final ArtMeshId artMesh) {
        ArtMeshTextureInputs matched = null;
        for (final ArtMeshTextureInputs inputs : relations.artMeshInputs()) {
            if (!inputs.id().equals(artMesh)) {
                continue;
            }
            if (matched != null) {
                return Optional.empty();
            }
            matched = inputs;
        }
        if (matched == null) {
            return Optional.empty();
        }
        final OptionalInt index = matched.currentInputIndex();
        if (index.isEmpty()
                || index.getAsInt() < 0
                || index.getAsInt() >= matched.inputs().size()) {
            return Optional.empty();
        }
        final TextureInputBinding input = matched.inputs().get(index.getAsInt());
        if (!input.isResolved()) {
            return Optional.empty();
        }
        if (input.kind() == TextureInputBinding.Kind.MODEL_IMAGE) {
            return rawForModelImageInput(relations, input);
        }
        if (input.kind() != TextureInputBinding.Kind.ATLAS) {
            return Optional.empty();
        }
        // Atlas packing changes the rendering input, not necessarily the retained source.
        // Follow only explicit model-image links; never choose the first candidate or a name.
        RawImageId source = null;
        for (final TextureInputBinding candidate : matched.inputs()) {
            if (!candidate.isResolved()) {
                return Optional.empty();
            }
            if (candidate.kind() != TextureInputBinding.Kind.MODEL_IMAGE) {
                continue;
            }
            final Optional<RawImageId> raw = rawForModelImageInput(relations, candidate);
            if (raw.isEmpty() || (source != null && !source.equals(raw.orElseThrow()))) {
                return Optional.empty();
            }
            source = raw.orElseThrow();
        }
        return Optional.ofNullable(source);
    }

    /**
     * Verifies that {@code relations} matches {@code session}'s context and binds every anchored model image to
     * {@code observedAfter}.
     *
     * @param session active external edit session
     * @param relations texture relations snapshot reported by the host
     * @param observedAfter raw image identifier observed after replacement
     * @return {@code true} when all anchored model images resolve to {@code observedAfter}
     */
    public static boolean suppliedRelationsMatch(
            final Session session, final TextureRelationsSnapshot relations, final RawImageId observedAfter) {
        if (!relations.isAvailable() || !session.matchesRelationContext(relations.binding(), relations.generation())) {
            return false;
        }
        if (relations.rawImages().stream()
                        .filter(raw -> raw.id().equals(observedAfter))
                        .count()
                != 1) {
            return false;
        }
        for (final ModelImageId id : session.key.modelImageIds()) {
            final List<ModelImageRelation> matches = relations.modelImages().stream()
                    .filter(image -> image.id().equals(id))
                    .toList();
            if (matches.size() != 1
                    || !matches.get(0)
                            .currentRawImageId()
                            .filter(observedAfter::equals)
                            .isPresent()) {
                return false;
            }
        }
        return !session.key.modelImageIds().isEmpty();
    }

    private static Optional<RawImageId> rawForModelImageInput(
            final TextureSourcesSnapshot relations, final TextureInputBinding input) {
        if (!input.isResolved()
                || input.kind() != TextureInputBinding.Kind.MODEL_IMAGE
                || input.modelImageId().isEmpty()) {
            return Optional.empty();
        }
        final ModelImageId modelImageId = input.modelImageId().orElseThrow();
        final List<ModelImageSource> imageMatches = relations.modelImages().stream()
                .filter(value -> value.id().equals(modelImageId))
                .toList();
        if (imageMatches.size() != 1) {
            return Optional.empty();
        }
        return imageMatches.get(0).currentRawImageId();
    }
}
