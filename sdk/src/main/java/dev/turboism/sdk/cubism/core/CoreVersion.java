package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;

/**
 * Normalized semantic Cubism Core version.
 *
 * @param major the major
 * @param minor the minor
 * @param patch the patch
 */
@CubismEditor
public record CoreVersion(int major, int minor, int patch) {

    /**
     * Creates a new {@code CoreVersion} instance.
     *
     * @param major the major
     * @param minor the minor
     * @param patch the patch
     */
    public CoreVersion {
        if (major < 0 || minor < 0 || patch < 0) {
            throw new IllegalArgumentException("Core version numbers must be non-negative.");
        }
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch;
    }
}
