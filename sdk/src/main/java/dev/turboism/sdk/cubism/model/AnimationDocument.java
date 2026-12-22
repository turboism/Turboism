package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Optional;

/** Projection of one animation file-content document. */
@CubismEditor
public interface AnimationDocument {

    /** Returns the animation file's display name. */
    String animationName();

    /** Returns the number of scenes in this animation. */
    int sceneCount();

    /** Returns the name of the animation's current scene, when one is selected. */
    Optional<String> currentSceneName();

    /** Returns every scene name in scene order. */
    List<String> sceneNames();

    /**
     * Returns the scenes with their timelines, tracks, and keyframes, in the
     * animation's scene order. The default rejects the deep read when the
     * active provider lacks exact animation-timeline host mapping.
     * @throws UnsupportedOperationException when the provider lacks exact animation-timeline host mapping
     */
    default List<AnimationScene> scenes() {
        throw new UnsupportedOperationException(
                "Animation scene timelines are unavailable without exact verified host evidence.");
    }

    /**
     * Creates a new scene with {@code name} in this animation document in one
     * host undo step and returns the newly created scene.
     *
     * @param name non-blank display name for the new scene
     * @return the newly created scene
     * @throws IllegalArgumentException when {@code name} is null or blank
     * @throws UnsupportedOperationException when scene creation lacks exact verified host evidence
     */
    default AnimationScene createScene(final String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("scene name must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene creation is unavailable without exact verified host evidence.");
    }

    /**
     * Deletes the scene identified by {@code sceneGuid} from this animation
     * document in one host undo step.
     *
     * @param sceneGuid non-blank host-assigned guid of the scene to delete
     * @throws IllegalArgumentException when {@code sceneGuid} is null or blank
     * @throws UnsupportedOperationException when scene deletion lacks exact verified host evidence
     */
    default void deleteScene(final String sceneGuid) {
        if (sceneGuid == null || sceneGuid.isBlank()) {
            throw new IllegalArgumentException("sceneGuid must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene deletion is unavailable without exact verified host evidence.");
    }
}
