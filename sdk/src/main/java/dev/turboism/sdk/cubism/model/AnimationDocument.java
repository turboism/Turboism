package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Optional;

/** Read-only projection of one animation file-content document. */
@CubismEditor
public interface AnimationDocument {

    /**
     * Returns the animation file's display name.
     *
     * @return the animation name
     */
    String animationName();

    /**
     * Returns the number of scenes in this animation.
     *
     * @return the scene count
     */
    int sceneCount();

    /**
     * Returns the name of the animation's current scene, when one is selected.
     *
     * @return an optional current scene name
     */
    Optional<String> currentSceneName();

    /**
     * Returns every scene name in scene order.
     *
     * @return the scene names
     */
    List<String> sceneNames();

    /**
     * Returns the scenes with their timelines, tracks, and keyframes, in the
     * animation's scene order. The default rejects the deep read when the
     * active provider lacks exact animation-timeline host mapping.
     * @throws UnsupportedOperationException when the provider lacks exact animation-timeline host mapping
     * @return the scenes
     */
    default List<AnimationScene> scenes() {
        throw new UnsupportedOperationException(
                "Animation scene timelines are unavailable without exact verified host evidence.");
    }

    /**
     * Creates a new empty scene named {@code name} in one host undo step and returns its projection.
     *
     * @param name non-blank scene name
     * @return the newly created scene projection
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
     * Duplicates the scene identified by {@code sceneGuid} with the given {@code newName} in one
     * host undo step and returns the new scene projection.
     *
     * @param sceneGuid non-blank guid of the scene to duplicate
     * @param newName non-blank name for the duplicated scene
     * @return the newly duplicated scene projection
     * @throws IllegalArgumentException when {@code sceneGuid} or {@code newName} is null or blank
     * @throws UnsupportedOperationException when scene duplication lacks exact verified host evidence
     */
    default AnimationScene duplicateScene(final String sceneGuid, final String newName) {
        if (sceneGuid == null || sceneGuid.isBlank()) {
            throw new IllegalArgumentException("sceneGuid must be non-blank");
        }
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("newName must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation scene duplication is unavailable without exact verified host evidence.");
    }

    /**
     * Moves the scene identified by {@code sceneGuid} to {@code targetIndex} in scene order in one
     * host undo step.
     *
     * @param sceneGuid non-blank guid of the scene to move
     * @param targetIndex zero-based destination index in scene order
     * @throws IllegalArgumentException when {@code sceneGuid} is null/blank or {@code targetIndex} is negative
     * @throws UnsupportedOperationException when scene reordering lacks exact verified host evidence
     */
    default void reorderScene(final String sceneGuid, final int targetIndex) {
        if (sceneGuid == null || sceneGuid.isBlank()) {
            throw new IllegalArgumentException("sceneGuid must be non-blank");
        }
        if (targetIndex < 0) {
            throw new IllegalArgumentException("targetIndex must be >= 0");
        }
        throw new UnsupportedOperationException(
                "Animation scene reordering is unavailable without exact verified host evidence.");
    }

    /**
     * Deletes the scene identified by {@code sceneGuid} in one host undo step.
     *
     * @param sceneGuid non-blank guid of the scene to delete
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
