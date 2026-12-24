package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable normalized MOC inspection result.
 *
 * @param version the version
 * @param consistency the consistency
 */
@CubismEditor
public record MocInfo(MocVersion version, MocConsistency consistency) {

    /**
     * Creates a new {@code MocInfo} instance.
     *
     * @param version the version
     * @param consistency the consistency
     */
    public MocInfo {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(consistency, "consistency");
    }
}
