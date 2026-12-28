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
 * @param blendModePolicy blend-mode compatibility policy applied for
 *     {@link Mode#ADD_AS_NEW_LAYERED_IMAGE}; must be
 *     {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION} when {@code mode} is
 *     {@link Mode#REPLACE_RAW_IMAGES}
 */
@CubismEditor
public record EditorPsdReimportOptions(
        Mode mode, List<RawImageId> targetRawImageIds, PsdBlendModePolicy blendModePolicy)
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
     * Creates PSD re-import options using the default
     * {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION} blend-mode policy.
     *
     * @param mode the PSD re-import mode
     * @param targetRawImageIds target raw image identifiers
     */
    public EditorPsdReimportOptions(final Mode mode, final List<RawImageId> targetRawImageIds) {
        this(mode, targetRawImageIds, PsdBlendModePolicy.FOLLOW_TARGET_VERSION);
    }

    /**
     * Validates mode, target raw-image, and blend-mode policy constraints and stores an immutable
     * copy of target IDs.
     *
     * @param mode the PSD re-import mode
     * @param targetRawImageIds target raw image identifiers
     * @param blendModePolicy blend-mode compatibility policy
     * @throws NullPointerException when {@code mode}, {@code targetRawImageIds}, any element, or
     *     {@code blendModePolicy} is {@code null}
     * @throws IllegalArgumentException when {@code targetRawImageIds} violates the mode's cardinality
     *     or uniqueness constraints, or when {@code mode} is {@link Mode#REPLACE_RAW_IMAGES} and
     *     {@code blendModePolicy} is not {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION}
     */
    public EditorPsdReimportOptions {
        mode = Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(targetRawImageIds, "targetRawImageIds");
        blendModePolicy = Objects.requireNonNull(blendModePolicy, "blendModePolicy");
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
            if (blendModePolicy != PsdBlendModePolicy.FOLLOW_TARGET_VERSION) {
                throw new IllegalArgumentException(
                        "REPLACE_RAW_IMAGES does not support blendModePolicy " + blendModePolicy);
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
        return new EditorPsdReimportOptions(
                Mode.REPLACE_RAW_IMAGES, targetRawImageIds, PsdBlendModePolicy.FOLLOW_TARGET_VERSION);
    }

    /**
     * Creates options that add the external PSD as a new layered image in the active model using
     * {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION}.
     *
     * @return validated PSD re-import options in {@link Mode#ADD_AS_NEW_LAYERED_IMAGE} mode
     */
    public static EditorPsdReimportOptions addAsNewLayeredImage() {
        return new EditorPsdReimportOptions(
                Mode.ADD_AS_NEW_LAYERED_IMAGE, List.of(), PsdBlendModePolicy.FOLLOW_TARGET_VERSION);
    }

    /**
     * Creates options that add the external PSD as a new layered image in the active model with an
     * explicit blend-mode compatibility policy.
     *
     * @param blendModePolicy blend-mode compatibility policy applied during PSD import
     * @return validated PSD re-import options in {@link Mode#ADD_AS_NEW_LAYERED_IMAGE} mode
     */
    public static EditorPsdReimportOptions addAsNewLayeredImage(final PsdBlendModePolicy blendModePolicy) {
        return new EditorPsdReimportOptions(Mode.ADD_AS_NEW_LAYERED_IMAGE, List.of(), blendModePolicy);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.REIMPORT_PSD;
    }
}
