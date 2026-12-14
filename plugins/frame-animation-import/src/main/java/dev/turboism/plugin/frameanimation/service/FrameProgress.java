package dev.turboism.plugin.frameanimation.service;

/** Reports completed frames within the current import stage. */
@FunctionalInterface
public interface FrameProgress {
    FrameProgress NONE = (stage, completed, total) -> {};
    int START = 0;

    enum Stage { PREPARE, MESHES, TEXTURES, KEYS, COMMIT, DONE }

    void update(Stage stage, int completed, int total);
}
