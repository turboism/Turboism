package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable details for one raw layered image and its verified layer tree.
 *
 * <p>{@link SourceKind#PSD} is emitted only when the verified typed PSD-document selector returns
 * a non-null document. An ordinary image may still carry a non-null source-file field, and a
 * reopened project may have no PSD document object; both cases remain {@link SourceKind#UNKNOWN}.
 * Classification does not read source-file contents.</p>
 *
 * @param rawImage the raw image
 * @param sourceKind the source kind
 * @param layers the layers
 * @param replaced the replaced
 * @param importedAt the imported at
 * @param sourceModifiedAt the source modified at
 * @param projectTreeVisible the project tree visible
 */
@CubismEditor
public record RawImageDetails(
        RawTexture rawImage,
        SourceKind sourceKind,
        List<RawLayerDetails> layers,
        boolean replaced,
        Optional<String> importedAt,
        Optional<String> sourceModifiedAt,
        Optional<Boolean> projectTreeVisible) {
    /**
     * Creates a new {@code RawImageDetails} instance.
     *
     * @param rawImage the raw image
     * @param sourceKind the source kind
     * @param layers the layers
     * @param replaced the replaced
     * @param importedAt the imported at
     * @param sourceModifiedAt the source modified at
     * @param projectTreeVisible the project tree visible
     */
    public RawImageDetails {
        rawImage = Objects.requireNonNull(rawImage, "rawImage");
        sourceKind = Objects.requireNonNull(sourceKind, "sourceKind");
        layers = List.copyOf(Objects.requireNonNull(layers, "layers"));
        importedAt = textOptional(importedAt, "importedAt");
        sourceModifiedAt = textOptional(sourceModifiedAt, "sourceModifiedAt");
        projectTreeVisible = Objects.requireNonNull(projectTreeVisible, "projectTreeVisible");
    }

    /**
     * Returns the owning raw-image identity, not a layer or model-image ID.
     *
     * @return the ID
     */
    public RawImageId id() {
        return rawImage.id();
    }

    /**
     * Returns captured raw-image metadata; alias for {@link #rawImage()}.
     *
     * @return the raw texture
     */
    public RawTexture rawTexture() {
        return rawImage;
    }

    /**
     * Returns the host replacement flag captured by this snapshot.
     *
     * @return {@code true} if is replaced, otherwise {@code false}
     */
    public boolean isReplaced() {
        return replaced;
    }

    /** Source format identified by a verified host document, not by its filename. */
    public enum SourceKind {
        /** PSD option. */
        PSD,
        /** Unknown option. */
        UNKNOWN
    }

    private static Optional<String> textOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        return value.map(text -> Objects.requireNonNull(text, name));
    }
}
