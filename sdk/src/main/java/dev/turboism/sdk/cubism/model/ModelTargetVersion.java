package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Optional;

/**
 * Target Live2D Cubism SDK compatibility version configured on a Cubism model.
 *
 * <p>Each constant corresponds to one selectable target version entry in Cubism Editor and carries
 * its numeric version identifier.</p>
 */
@CubismEditor
public enum ModelTargetVersion {

    /** Targets Live2D Cubism SDK 3.0 / Cubism 3.0 (3.2). */
    CUBISM_3_0(3_000),

    /** Targets Live2D Cubism SDK 3.3 / Cubism 3.3. */
    CUBISM_3_3(3_030),

    /** Targets Live2D Cubism SDK 4.0 / Cubism 4.0. */
    CUBISM_4_0(400_000),

    /** Targets Live2D Cubism SDK 4.2 / Cubism 4.2. */
    CUBISM_4_2(4_020_000),

    /** Targets Live2D Cubism SDK 5.0 / Cubism 5.0. */
    CUBISM_5_0(5_000_000),

    /** Targets Live2D Cubism SDK 5.3 / Cubism 5.3. */
    CUBISM_5_3(5_030_000),

    /** Targets the latest Cubism Editor feature set without SDK export constraints. */
    LATEST_NO_SDK(9_000_000);

    private final int versionNumber;

    ModelTargetVersion(final int versionNumber) {
        this.versionNumber = versionNumber;
    }

    /**
     * Returns Cubism Editor's numeric identifier for this target version.
     *
     * @return the version number
     */
    public int versionNumber() {
        return versionNumber;
    }

    /**
     * Resolves a Cubism Editor numeric target version identifier.
     *
     * @param versionNumber numeric version identifier from Cubism Editor
     * @return the matching target version, or empty when unselected or unrecognized
     */
    public static Optional<ModelTargetVersion> fromVersionNumber(final int versionNumber) {
        for (ModelTargetVersion candidate : values()) {
            if (candidate.versionNumber == versionNumber) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }
}
