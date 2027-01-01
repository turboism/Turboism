package dev.turboism.adapter.cubism.optimization;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;

/**
 * Shared reviewed target-class lookup for the {@code uniform-location-lifecycle} frame and error
 * owner classes across reviewed Cubism Editor generations.
 */
public final class GlFrameLifecycleOwners {

    /** Reviewed target-class table that owns per-generation frame and error owner names. */
    public static final String TARGET_TABLE_NAME = "uniform-location-lifecycle";

    /** Table value id naming the render-scope owner for a reviewed generation. */
    public static final String FRAME_OWNER_ID = "frameOwner";

    /** Table value id naming the shader error-query owner for a reviewed generation. */
    public static final String ERROR_OWNER_ID = "errorOwner";

    private GlFrameLifecycleOwners() {}

    /**
     * Returns whether {@code editorVersion} is an admitted reviewed Cubism Editor generation.
     *
     * @param editorVersion the editor version
     * @return {@code true} if supported editor version succeeds
     */
    public static boolean supportedEditorVersion(final String editorVersion) {
        return editorVersion != null
                && ReviewedHostArtifacts.reviewedCubismVersions().contains(editorVersion);
    }

    /**
     * Resolves a reviewed Editor owner id from {@link #TARGET_TABLE_NAME}.
     *
     * @param editorVersion the editor version
     * @param ownerId the owner id
     * @return the owner for version
     */
    public static String ownerForVersion(final String editorVersion, final String ownerId) {
        if (!supportedEditorVersion(editorVersion)) {
            throw new IllegalArgumentException("unreviewed uniform lifecycle Editor");
        }
        return TargetClassTable.value(TARGET_TABLE_NAME, editorVersion, ownerId);
    }

    /**
     * Resolves the render-scope frame owner for {@code editorVersion}.
     *
     * @param editorVersion the editor version
     * @return the frame owner for version
     */
    public static String frameOwnerForVersion(final String editorVersion) {
        return ownerForVersion(editorVersion, FRAME_OWNER_ID);
    }

    /**
     * Resolves the shader error-check owner for {@code editorVersion}.
     *
     * @param editorVersion the editor version
     * @return the error owner for version
     */
    public static String errorOwnerForVersion(final String editorVersion) {
        return ownerForVersion(editorVersion, ERROR_OWNER_ID);
    }
}
