package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Batch-edits opacity and/or draw order across all keyforms of the currently selected ArtPaths
 * without opening a dialog.
 *
 * @param opacity optional opacity in {@code [0.0, 1.0]} to apply across ArtPath keyforms
 * @param drawOrder optional draw order in {@code [0, 1000]} to apply across ArtPath keyforms
 */
@CubismEditor
public record EditorEditMultiKeyForArtPathRequest(Optional<Float> opacity, Optional<Integer> drawOrder)
        implements EditorParameterizedRequest {

    /**
     * Validates that at least one property is present and within valid Cubism bounds.
     *
     * @param opacity optional opacity in {@code [0.0, 1.0]} to apply across ArtPath keyforms
     * @param drawOrder optional draw order in {@code [0, 1000]} to apply across ArtPath keyforms
     */
    public EditorEditMultiKeyForArtPathRequest {
        opacity = Objects.requireNonNull(opacity, "opacity");
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        if (opacity.isEmpty() && drawOrder.isEmpty()) {
            throw new IllegalArgumentException("at least one of opacity or drawOrder must be present");
        }
        if (opacity.isPresent()) {
            final float value = opacity.get();
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("opacity must be finite and within [0.0, 1.0]");
            }
        }
        if (drawOrder.isPresent()) {
            final int value = drawOrder.get();
            if (value < 0 || value > 1000) {
                throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
            }
        }
    }

    /**
     * @return the parameterized command this request drives: batch-edit ArtPath keyforms
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH;
    }
}
