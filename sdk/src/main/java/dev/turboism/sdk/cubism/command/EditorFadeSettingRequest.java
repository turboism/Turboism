package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Updates the active animation scene's fade-in and fade-out durations without opening a dialog
 * (supported on Cubism Editor 5.3.00 and later).
 *
 * @param fadeInMillis non-negative fade-in duration in milliseconds
 * @param fadeOutMillis non-negative fade-out duration in milliseconds
 */
@CubismEditor
public record EditorFadeSettingRequest(int fadeInMillis, int fadeOutMillis) implements EditorParameterizedRequest {

    /**
     * Validates that both fade durations are non-negative.
     *
     * @param fadeInMillis non-negative fade-in duration in milliseconds
     * @param fadeOutMillis non-negative fade-out duration in milliseconds
     */
    public EditorFadeSettingRequest {
        if (fadeInMillis < 0) {
            throw new IllegalArgumentException("fadeInMillis must be >= 0");
        }
        if (fadeOutMillis < 0) {
            throw new IllegalArgumentException("fadeOutMillis must be >= 0");
        }
    }

    /**
     * @return the parameterized command this request drives: fade setting
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.FADE_SETTING;
    }
}
