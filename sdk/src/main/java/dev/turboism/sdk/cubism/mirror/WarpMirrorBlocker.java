package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One typed rejection detail of a {@link WarpMirrorResult}.
 *
 * @param code machine-readable rejection code
 * @param reason human-readable diagnostic, never {@code null}
 */
@CubismEditor
public record WarpMirrorBlocker(WarpMirrorBlockerCode code, String reason) {
    /**
     * Creates a new {@code WarpMirrorBlocker} instance.
     *
     * @param code the code
     * @param reason the reason
     */
    public WarpMirrorBlocker {
        code = Objects.requireNonNull(code, "code");
        reason = Objects.requireNonNull(reason, "reason");
    }
}
