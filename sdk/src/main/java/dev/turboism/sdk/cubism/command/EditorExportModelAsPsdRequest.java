package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Objects;
import java.util.Optional;

/**
 * Exports the active modeling document as a layered PSD image using an opaque user-file write grant.
 *
 * <p><strong>PSD per-layer background behavior:</strong> Cubism's native PSD exporter fills every
 * exported ArtMesh layer canvas with the supplied background color rather than creating a separate
 * background layer. Leaving {@code backgroundColor} empty preserves the default fully transparent
 * canvas {@code (0, 0, 0, 0)} on every exported layer.</p>
 *
 * @param file active non-bundle {@link UserFileMode#WRITE} grant for the target PSD file
 * @param overwritePolicy overwrite policy applied when the target file already exists
 * @param widthPixels output PSD width in pixels ({@code 16..30000})
 * @param heightPixels output PSD height in pixels ({@code 16..30000})
 * @param backgroundColor optional RGBA background color with each channel in {@code [0.0, 1.0]};
 *     when empty, defaults to a fully transparent canvas {@code (0, 0, 0, 0)}. Note that supplying
 *     a non-transparent color fills every exported ArtMesh layer canvas in Cubism's PSD output
 *     rather than adding a separate background layer
 */
@CubismEditor
public record EditorExportModelAsPsdRequest(
        UserFileHandle file,
        EditorOverwritePolicy overwritePolicy,
        int widthPixels,
        int heightPixels,
        Optional<Color> backgroundColor)
        implements EditorParameterizedRequest {

    /** Minimum host-verified export dimension in pixels. */
    public static final int MIN_DIMENSION_PIXELS = 16;
    /** Maximum host-verified export dimension in pixels. */
    public static final int MAX_DIMENSION_PIXELS = 30_000;

    /**
     * Creates a PSD export request with the default fully transparent background
     * {@code (0, 0, 0, 0)}.
     *
     * @param file active non-bundle {@link UserFileMode#WRITE} grant for the target PSD file
     * @param overwritePolicy overwrite policy applied when the target file already exists
     * @param widthPixels output PSD width in pixels ({@code 16..30000})
     * @param heightPixels output PSD height in pixels ({@code 16..30000})
     */
    public EditorExportModelAsPsdRequest(
            final UserFileHandle file,
            final EditorOverwritePolicy overwritePolicy,
            final int widthPixels,
            final int heightPixels) {
        this(file, overwritePolicy, widthPixels, heightPixels, Optional.empty());
    }

    /**
     * Validates the write grant, overwrite policy, output dimensions, and optional background color.
     *
     * @param file active non-bundle {@link UserFileMode#WRITE} grant for the target PSD file
     * @param overwritePolicy overwrite policy applied when the target file already exists
     * @param widthPixels output PSD width in pixels ({@code 16..30000})
     * @param heightPixels output PSD height in pixels ({@code 16..30000})
     * @param backgroundColor optional RGBA background color with channels in {@code [0.0, 1.0]}
     */
    public EditorExportModelAsPsdRequest {
        file = Objects.requireNonNull(file, "file");
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        backgroundColor = Objects.requireNonNull(backgroundColor, "backgroundColor");
        if (file.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("file grant must be active");
        }
        if (file.mode() != UserFileMode.WRITE) {
            throw new IllegalArgumentException("file grant mode must be WRITE");
        }
        if (file.isBundleGrant()) {
            throw new IllegalArgumentException("bundle-scoped write grant is not valid for PSD export");
        }
        if (widthPixels < MIN_DIMENSION_PIXELS
                || heightPixels < MIN_DIMENSION_PIXELS
                || widthPixels > MAX_DIMENSION_PIXELS
                || heightPixels > MAX_DIMENSION_PIXELS) {
            throw new IllegalArgumentException("export dimensions must be between 16 and 30000 pixels");
        }
        backgroundColor.ifPresent(EditorExportModelAsPsdRequest::validateBackgroundColor);
    }

    private static void validateBackgroundColor(final Color color) {
        validateChannel("red", color.red());
        validateChannel("green", color.green());
        validateChannel("blue", color.blue());
        validateChannel("alpha", color.alpha());
    }

    private static void validateChannel(final String name, final float value) {
        if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
            throw new IllegalArgumentException("backgroundColor " + name + " must be finite and within [0.0, 1.0]");
        }
    }

    /**
     * @return the parameterized command this request drives: export model as PSD
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EXPORT_MODEL_AS_PSD;
    }
}
