package dev.turboism.adapter.cubism.optimization;

import dev.turboism.mapping.verification.ReviewedHostArtifacts;

/**
 * Shared reviewed target-class lookup for GL render-frame and shader error-check owners across
 * reviewed Cubism Editor generations.
 */
public final class GlLifecycleTargets {

    /** Reviewed target-class table that owns the per-generation GL lifecycle owner names. */
    public static final String TARGET_TABLE_NAME = "uniform-location-lifecycle";

    /** Table value id naming the render-scope owner for a reviewed generation. */
    public static final String FRAME_OWNER_ID = "frameOwner";

    /** Table value id naming the shader error-query owner for a reviewed generation. */
    public static final String ERROR_OWNER_ID = "errorOwner";

    private GlLifecycleTargets() {}

    /**
     * Returns whether a declared Editor version has a reviewed GL lifecycle mapping.
     *
     * @param editorVersion declared Cubism Editor version string
     * @return {@code true} if {@code editorVersion} has a reviewed GL lifecycle mapping
     */
    public static boolean supportedEditorVersion(final String editorVersion) {
        return editorVersion != null
                && ReviewedHostArtifacts.reviewedCubismVersions().contains(editorVersion);
    }

    /**
     * Returns the reviewed shader error-query owner for {@code editorVersion}.
     *
     * @param editorVersion declared Cubism Editor version string
     * @return internal class name of the shader error-query owner
     */
    public static String errorOwnerForVersion(final String editorVersion) {
        return ownerForVersion(editorVersion, ERROR_OWNER_ID);
    }

    /**
     * Returns the reviewed render-frame owner for {@code editorVersion}.
     *
     * @param editorVersion declared Cubism Editor version string
     * @return internal class name of the render-frame owner
     */
    public static String frameOwnerForVersion(final String editorVersion) {
        return ownerForVersion(editorVersion, FRAME_OWNER_ID);
    }

    /**
     * Returns the reviewed owner for {@code ownerId} in {@code editorVersion}.
     *
     * @param editorVersion declared Cubism Editor version string
     * @param ownerId table value id identifying the lifecycle owner
     * @return internal class name of the requested lifecycle owner
     */
    public static String ownerForVersion(final String editorVersion, final String ownerId) {
        if (!supportedEditorVersion(editorVersion)) {
            throw new IllegalArgumentException("unreviewed uniform lifecycle Editor");
        }
        return TargetClassTable.value(TARGET_TABLE_NAME, editorVersion, ownerId);
    }
}
