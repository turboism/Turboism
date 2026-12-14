package dev.turboism.plugin.frameanimation.service;

/** Reports completed frames within the current import stage. */
@FunctionalInterface
public interface FrameProgress {
    FrameProgress NONE = (stage, completed, total) -> {};
    int START = 0;

    /** Identifies the current preparation or transaction step. */
    enum Stage {
        PREPARE,
        MESHES,
        TEXTURES,
        KEYS,
        COMMIT,
        DONE
    }

    /** Reports the number of complete frames in the current stage. */
    void update(Stage stage, int completed, int total);
}
