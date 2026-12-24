package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.Objects;

/**
 * Exports the active modeling document as a layered PSD image using an opaque user-file write grant.
 *
 * @param file active non-bundle {@link UserFileMode#WRITE} grant for the target PSD file
 * @param overwritePolicy overwrite policy applied when the target file already exists
 * @param widthPixels output PSD width in pixels ({@code 16..30000})
 * @param heightPixels output PSD height in pixels ({@code 16..30000})
 */
@CubismEditor
public record EditorExportModelAsPsdRequest(
        UserFileHandle file, EditorOverwritePolicy overwritePolicy, int widthPixels, int heightPixels)
        implements EditorParameterizedRequest {

    /** Minimum host-verified export dimension in pixels. */
    public static final int MIN_DIMENSION_PIXELS = 16;
    /** Maximum host-verified export dimension in pixels. */
    public static final int MAX_DIMENSION_PIXELS = 30_000;

    /**
     * Validates the write grant, overwrite policy, and output dimensions.
     *
     * @param file active non-bundle {@link UserFileMode#WRITE} grant for the target PSD file
     * @param overwritePolicy overwrite policy applied when the target file already exists
     * @param widthPixels output PSD width in pixels ({@code 16..30000})
     * @param heightPixels output PSD height in pixels ({@code 16..30000})
     */
    public EditorExportModelAsPsdRequest {
        file = Objects.requireNonNull(file, "file");
        overwritePolicy = Objects.requireNonNull(overwritePolicy, "overwritePolicy");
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
    }

    /**
     * @return the parameterized command this request drives: export model as PSD
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EXPORT_MODEL_AS_PSD;
    }
}
