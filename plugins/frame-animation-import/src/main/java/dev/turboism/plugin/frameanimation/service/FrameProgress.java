package dev.turboism.plugin.frameanimation.service;

/** Reports completed frames within the current import stage. */
@FunctionalInterface
public interface FrameProgress {
    /** None. */
    FrameProgress NONE = (stage, completed, total) -> {};
    /** Start. */
    int START = 0;

    /** Identifies the current preparation or transaction step. */
    enum Stage {
        /** Prepare. */
        PREPARE,
        /** Meshes. */
        MESHES,
        /** Textures. */
        TEXTURES,
        /** Keys. */
        KEYS,
        /** Commit. */
        COMMIT,
        /** Done. */
        DONE
    }

    /**
     * Reports the number of complete frames in the current stage.
     *
     * @param stage the stage
     * @param completed the completed
     * @param total the total
     */
    void update(Stage stage, int completed, int total);
}
