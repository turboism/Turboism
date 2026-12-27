package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import java.util.Objects;

/**
 * Configures and runs auto-yure generation for the active modeling selection without opening a dialog.
 *
 * @param syncLeftRight whether left and right swing parameters are synchronized
 * @param rootDirection root direction mode name (e.g., {@code "TOP"}, {@code "BOTTOM"}, {@code "LEFT"}, {@code "RIGHT"})
 * @param flip whether to invert the swing direction
 * @param parameterId optional explicit target parameter identifier; when {@code null}, the executor
 *     falls back to the active model's first parameter
 * @param leftConfig optional left-side deformation config; when {@code null}, defaults are used
 * @param rightConfig optional right-side deformation config; when {@code null}, mirrors {@code leftConfig} or defaults
 */
@CubismEditor(from = "5.1.00")
public record EditorCreateYureRequest(
        boolean syncLeftRight,
        String rootDirection,
        boolean flip,
        String parameterId,
        YureDeformConfig.Spec leftConfig,
        YureDeformConfig.Spec rightConfig)
        implements EditorParameterizedRequest {

    /**
     * Creates a validated auto-yure request.
     *
     * @param syncLeftRight whether left and right swing parameters are synchronized
     * @param rootDirection root direction mode name (e.g., {@code "TOP"}, {@code "BOTTOM"}, {@code "LEFT"}, {@code "RIGHT"})
     * @param flip whether to invert the swing direction
     * @param parameterId optional explicit target parameter identifier (must not be blank when non-null)
     * @param leftConfig optional left-side deformation config
     * @param rightConfig optional right-side deformation config
     */
    public EditorCreateYureRequest {
        Objects.requireNonNull(rootDirection, "rootDirection");
        if (rootDirection.isBlank()) {
            throw new IllegalArgumentException("rootDirection must not be blank");
        }
        if (parameterId != null) {
            parameterId = parameterId.trim();
            if (parameterId.isEmpty()) {
                throw new IllegalArgumentException("parameterId must not be blank when provided");
            }
        }
    }

    /**
     * Creates a backward-compatible auto-yure request with default parameter selection and sway configs.
     *
     * @param syncLeftRight whether left and right swing parameters are synchronized
     * @param rootDirection root direction mode name
     * @param flip whether to invert the swing direction
     */
    public EditorCreateYureRequest(final boolean syncLeftRight, final String rootDirection, final boolean flip) {
        this(syncLeftRight, rootDirection, flip, null, null, null);
    }

    /**
     * Creates an auto-yure request targeting a specific parameter with default sway deformation configs.
     *
     * @param syncLeftRight whether left and right swing parameters are synchronized
     * @param rootDirection root direction mode name
     * @param flip whether to invert the swing direction
     * @param parameterId target parameter identifier
     */
    public EditorCreateYureRequest(
            final boolean syncLeftRight, final String rootDirection, final boolean flip, final String parameterId) {
        this(syncLeftRight, rootDirection, flip, parameterId, null, null);
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CREATE_YURE;
    }
}
