package dev.turboism.plugin.textureatlasstats;

/**
 * Controlled write and navigation callbacks injected by {@link TextureAtlasStatisticsPlugin} into
 * {@link TextureAtlasStatisticsWindow}.
 */
interface AtlasWindowActions {

    double MIN_SAFE_SCALE = 0.1;
    double MAX_SAFE_SCALE = 4.0;

    /** Result of a quick-scale action on a model image in the active texture-atlas session. */
    record ScaleActionResult(
            boolean applied, boolean clamped, boolean invalidInput, double requestedScale, double appliedScale) {

        static ScaleActionResult unavailable(final double requestedScale) {
            return new ScaleActionResult(false, false, false, requestedScale, 0.0);
        }

        static ScaleActionResult invalid(final double requestedScale) {
            return new ScaleActionResult(false, false, true, requestedScale, 0.0);
        }

        static ScaleActionResult applied(
                final double requestedScale, final double appliedScale, final boolean clamped) {
            return new ScaleActionResult(true, clamped, false, requestedScale, appliedScale);
        }
    }

    /** Triggers a fresh detailed snapshot read and updates both footer bar and window. */
    void refresh();

    /** Reports whether the underlying texture-atlas session is currently available for write operations. */
    boolean isSessionAvailable();

    /** Reports whether {@code ModelSelectionService} is available for ArtMesh viewport focusing. */
    boolean isModelFocusAvailable();

    /** Switches the active texture page in the native texture-atlas editor window. */
    boolean selectPage(int pageIndex);

    /** Selects and focuses the given ArtMesh in the modeling viewport, fail-closed when unavailable. */
    boolean focusArtMesh(String artMeshId);

    /**
     * Updates only the uniform scale factor of {@code modelImageId} via
     * {@code TextureAtlasEditorSession.transformItems(...)}, preserving position, rotation, and page index.
     */
    ScaleActionResult scaleModelImage(String modelImageId, double requestedScale);

    /** Persists updated budget thresholds and immediately re-evaluates statistics. */
    void updateBudget(TextureAtlasBudgetConfig nextConfig);

    /** Resets budget thresholds to defaults, persists them, and immediately re-evaluates statistics. */
    void resetBudget();
}
