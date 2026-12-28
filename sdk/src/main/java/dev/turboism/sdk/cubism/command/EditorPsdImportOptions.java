package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Typed options for importing a {@code .psd} file into a new modeling document via
 * {@link EditorFileCommand#OPEN}.
 *
 * <p>These options are only valid when the target file of {@link EditorFileCommand#OPEN} is a
 * {@code .psd} file; passing them for {@code .cmo3} or {@code .can3} files is rejected at dispatch
 * time.</p>
 *
 * @param blendModePolicy blend-mode compatibility policy applied during PSD import; defaults to
 *     {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION}
 * @param previewReductionRatio optional explicit preview reduction ratio ({@code 1}, {@code 2},
 *     {@code 4}, or {@code 8}) applied to the new model's texture manager during import; when
 *     empty, the importer selects a recommended ratio based on the PSD canvas dimensions
 */
@CubismEditor
public record EditorPsdImportOptions(PsdBlendModePolicy blendModePolicy, OptionalInt previewReductionRatio)
        implements EditorFileCommandOptions {

    private static final int RATIO_FULL = 1;
    private static final int RATIO_HALF = 2;
    private static final int RATIO_QUARTER = 4;
    private static final int RATIO_EIGHTH = 8;

    /**
     * Validates that {@code blendModePolicy} and {@code previewReductionRatio} are non-null and
     * that any present preview reduction ratio is one of {@code 1}, {@code 2}, {@code 4}, or
     * {@code 8}.
     *
     * @param blendModePolicy blend-mode compatibility policy
     * @param previewReductionRatio optional preview reduction ratio
     * @throws NullPointerException when {@code blendModePolicy} or {@code previewReductionRatio}
     *     is {@code null}
     * @throws IllegalArgumentException when {@code previewReductionRatio} is present and not one
     *     of {@code 1}, {@code 2}, {@code 4}, or {@code 8}
     */
    public EditorPsdImportOptions {
        blendModePolicy = Objects.requireNonNull(blendModePolicy, "blendModePolicy");
        previewReductionRatio = Objects.requireNonNull(previewReductionRatio, "previewReductionRatio");
        if (previewReductionRatio.isPresent()) {
            final int ratio = previewReductionRatio.getAsInt();
            if (!isValidPreviewReductionRatio(ratio)) {
                throw new IllegalArgumentException("previewReductionRatio must be one of 1, 2, 4, or 8, got: " + ratio);
            }
        }
    }

    /**
     * Returns default PSD import options ({@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION} and
     * automatic preview reduction ratio).
     *
     * @return default PSD import options
     */
    public static EditorPsdImportOptions defaults() {
        return new EditorPsdImportOptions(PsdBlendModePolicy.FOLLOW_TARGET_VERSION, OptionalInt.empty());
    }

    /**
     * Creates PSD import options with an explicit blend-mode policy and automatic preview reduction
     * ratio.
     *
     * @param blendModePolicy blend-mode compatibility policy
     * @return validated PSD import options
     */
    public static EditorPsdImportOptions withBlendModePolicy(final PsdBlendModePolicy blendModePolicy) {
        return new EditorPsdImportOptions(blendModePolicy, OptionalInt.empty());
    }

    /**
     * Creates PSD import options with {@link PsdBlendModePolicy#FOLLOW_TARGET_VERSION} and an
     * explicit preview reduction ratio.
     *
     * @param previewReductionRatio preview reduction ratio ({@code 1}, {@code 2}, {@code 4}, or
     *     {@code 8})
     * @return validated PSD import options
     */
    public static EditorPsdImportOptions withPreviewReductionRatio(final int previewReductionRatio) {
        return new EditorPsdImportOptions(
                PsdBlendModePolicy.FOLLOW_TARGET_VERSION, OptionalInt.of(previewReductionRatio));
    }

    /**
     * Reports whether {@code ratio} is a valid Cubism preview reduction ratio ({@code 1},
     * {@code 2}, {@code 4}, or {@code 8}).
     *
     * @param ratio candidate preview reduction ratio
     * @return {@code true} if {@code ratio} is {@code 1}, {@code 2}, {@code 4}, or {@code 8}
     */
    public static boolean isValidPreviewReductionRatio(final int ratio) {
        return ratio == RATIO_FULL || ratio == RATIO_HALF || ratio == RATIO_QUARTER || ratio == RATIO_EIGHTH;
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.OPEN;
    }
}
