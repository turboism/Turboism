package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Updates animation fade-in and fade-out durations without opening a dialog
 * (supported on Cubism Editor 5.3.00 and later).
 *
 * @param fadeInMillis fade-in duration in milliseconds ({@link #INHERIT_MILLIS} clears an override to inherit)
 * @param fadeOutMillis fade-out duration in milliseconds ({@link #INHERIT_MILLIS} clears an override to inherit)
 * @param scope target fade scope (defaults to {@link FadeScope#SCENE} when null)
 */
@CubismEditor
public record EditorFadeSettingRequest(int fadeInMillis, int fadeOutMillis, FadeScope scope)
        implements EditorParameterizedRequest {

    /** Sentinel duration ({@code -1}) that clears a fade override so inheritance applies. */
    public static final int INHERIT_MILLIS = -1;

    /** Target scope matching Cubism 5.3's native fade-setting dialog radio options. */
    @CubismEditor
    public enum FadeScope {
        /** Scene-level fade durations stored on {@code CMvMovieInfo}. */
        SCENE,
        /** Per-parameter fade durations on the currently selected timeline parameters. */
        SELECTED_PARAMETERS,
        /** Per-parameter fade durations on all editable parameters of the single selected track. */
        ALL_TRACK_PARAMETERS
    }

    /**
     * Validates that both fade durations are at least {@link #INHERIT_MILLIS} ({@code -1}) and
     * normalizes a null scope to {@link FadeScope#SCENE}.
     *
     * @param fadeInMillis fade-in duration in milliseconds ({@code >= -1})
     * @param fadeOutMillis fade-out duration in milliseconds ({@code >= -1})
     * @param scope target fade scope (defaults to {@link FadeScope#SCENE} when null)
     */
    public EditorFadeSettingRequest {
        if (fadeInMillis < INHERIT_MILLIS) {
            throw new IllegalArgumentException("fadeInMillis must be >= -1");
        }
        if (fadeOutMillis < INHERIT_MILLIS) {
            throw new IllegalArgumentException("fadeOutMillis must be >= -1");
        }
        scope = scope == null ? FadeScope.SCENE : scope;
    }

    /**
     * Creates a scene-scoped fade-setting request.
     *
     * @param fadeInMillis fade-in duration in milliseconds ({@code >= -1})
     * @param fadeOutMillis fade-out duration in milliseconds ({@code >= -1})
     */
    public EditorFadeSettingRequest(final int fadeInMillis, final int fadeOutMillis) {
        this(fadeInMillis, fadeOutMillis, FadeScope.SCENE);
    }

    /**
     * @return the parameterized command this request drives: fade setting
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.FADE_SETTING;
    }
}
