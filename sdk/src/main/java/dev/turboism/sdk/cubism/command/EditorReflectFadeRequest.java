package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Reflects the active scene's fade-in and/or fade-out durations onto model tracks without opening
 * a dialog (supported on Cubism Editor 5.3.00 and later).
 *
 * @param applyFadeIn whether to reflect fade-in duration
 * @param applyFadeOut whether to reflect fade-out duration
 */
@CubismEditor
public record EditorReflectFadeRequest(boolean applyFadeIn, boolean applyFadeOut)
        implements EditorParameterizedRequest {

    /**
     * Validates that at least one fade direction is selected.
     *
     * @param applyFadeIn whether to reflect fade-in duration
     * @param applyFadeOut whether to reflect fade-out duration
     */
    public EditorReflectFadeRequest {
        if (!applyFadeIn && !applyFadeOut) {
            throw new IllegalArgumentException("at least one of applyFadeIn or applyFadeOut must be true");
        }
    }

    /**
     * @return the parameterized command this request drives: reflect fade settings
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.REFLECT_FADE;
    }
}
