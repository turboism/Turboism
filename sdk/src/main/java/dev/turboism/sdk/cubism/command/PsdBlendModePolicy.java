package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Blend-mode compatibility policy applied when importing a PSD into a Cubism modeling document.
 *
 * <p>Cubism Editor {@code 5.3.01} and later allow choosing between following the target Cubism
 * version's blend-mode behavior or forcing Cubism {@code 5.2}-or-earlier blend-mode compatibility
 * during PSD import. Earlier Cubism releases ({@code 5.0.00} through {@code 5.3.00}) only support
 * {@link #FOLLOW_TARGET_VERSION}.</p>
 */
@CubismEditor
public enum PsdBlendModePolicy {
    /**
     * Follow the target Cubism Editor version's default blend-mode handling.
     *
     * <p>Supported on all reviewed Cubism releases ({@code 5.0.00} through {@code 5.3.05}).</p>
     */
    FOLLOW_TARGET_VERSION,

    /**
     * Force Cubism {@code 5.2}-or-earlier blend-mode compatibility during PSD import.
     *
     * <p>Requires Cubism Editor {@code 5.3.01} or later; requests specifying this policy on
     * earlier host versions return {@link EditorCommandResult.Status#UNAVAILABLE}.</p>
     */
    FORCE_5_2_EARLIER
}
