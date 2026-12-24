package dev.turboism.sdk.cubism.mesh;

import dev.turboism.sdk.CubismEditor;

/**
 * The mirror axis as it stands during one edit.
 *
 * <p>{@code enabled} reflects the host's own mirror toggle, not a Turboism setting. A plugin
 * deciding whether to contribute should consult this rather than inventing its own condition.</p>
 *
 * @param enabled the enabled
 * @param angleDegrees the angle degrees
 */
@CubismEditor
public record MirrorAxisState(boolean enabled, float angleDegrees) {

    /**
     * Creates a new {@code MirrorAxisState} instance.
     *
     * @param enabled the enabled
     * @param angleDegrees the angle degrees
     */
    public MirrorAxisState {
        if (!Float.isFinite(angleDegrees)) {
            throw new IllegalArgumentException("mirror axis angle must be finite");
        }
    }
}
