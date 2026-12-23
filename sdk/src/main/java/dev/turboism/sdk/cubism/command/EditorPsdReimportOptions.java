package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#REIMPORT_PSD}, controlling whether an authorized
 * external PSD replaces matched layers on existing raw images or is added as a new layered image
 * in the active modeling document.
 *
 * @param mode the PSD re-import mode
 * @param targetRawImageIds target raw image identifiers for {@link Mode#REPLACE_RAW_IMAGES}; must
 *     be non-empty and duplicate-free for {@link Mode#REPLACE_RAW_IMAGES}, and empty for
 *     {@link Mode#ADD_AS_NEW_LAYERED_IMAGE}
 */
@CubismEditor
public record EditorPsdReimportOptions(Mode mode, List<RawImageId> targetRawImageIds)
        implements EditorFileCommandOptions {

    /** Mode controlling how an external PSD file is re-imported into the active model. */
    @CubismEditor
    public enum Mode {
        /** Match layers against one or more existing raw images in the active model. */
        REPLACE_RAW_IMAGES,
        /** Add the PSD as a new layered image in the active model without opening a new document. */
        ADD_AS_NEW_LAYERED_IMAGE
    }

    /**
     * Validates mode and target raw-image constraints and stores an immutable copy of target IDs.
     *
     * @param mode the PSD re-import mode
     * @param targetRawImageIds target raw image identifiers
     * @throws NullPointerException when {@code mode}, {@code targetRawImageIds}, or any element is {@code null}
     * @throws IllegalArgumentException when {@code targetRawImageIds} violates the mode's cardinality
     *     or uniqueness constraints
     */
    public EditorPsdReimportOptions {
        mode = Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(targetRawImageIds, "targetRawImageIds");
        for (final RawImageId rawImageId : targetRawImageIds) {
            Objects.requireNonNull(rawImageId, "targetRawImageIds element");
        }
        targetRawImageIds = List.copyOf(targetRawImageIds);
        if (mode == Mode.REPLACE_RAW_IMAGES) {
            if (targetRawImageIds.isEmpty()) {
                throw new IllegalArgumentException("REPLACE_RAW_IMAGES requires at least one target RawImageId");
            }
            if (new LinkedHashSet<>(targetRawImageIds).size() != targetRawImageIds.size()) {
                throw new IllegalArgumentException("REPLACE_RAW_IMAGES targetRawImageIds must not contain duplicates");
            }
        } else if (!targetRawImageIds.isEmpty()) {
            throw new IllegalArgumentException("ADD_AS_NEW_LAYERED_IMAGE does not accept targetRawImageIds");
        }
    }

    /**
     * Creates options that replace matched layers on one or more existing raw images.
     *
     * @param targetRawImageIds non-empty, duplicate-free list of target raw image identifiers
     * @return validated PSD re-import options in {@link Mode#REPLACE_RAW_IMAGES} mode
     */
    public static EditorPsdReimportOptions replaceRawImages(final List<RawImageId> targetRawImageIds) {
        return new EditorPsdReimportOptions(Mode.REPLACE_RAW_IMAGES, targetRawImageIds);
    }

    /**
     * Creates options that add the external PSD as a new layered image in the active model.
     *
     * @return validated PSD re-import options in {@link Mode#ADD_AS_NEW_LAYERED_IMAGE} mode
     */
    public static EditorPsdReimportOptions addAsNewLayeredImage() {
        return new EditorPsdReimportOptions(Mode.ADD_AS_NEW_LAYERED_IMAGE, List.of());
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.REIMPORT_PSD;
    }
}
