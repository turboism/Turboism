package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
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
     * Returns the target export environment configured on this animation document.
     *
     * @return the document target version
     * @throws UnsupportedOperationException when document target version access lacks exact verified host evidence
     */
    @CubismEditor
    default AnimationTargetVersion targetVersion() {
        throw new UnsupportedOperationException(
                "Animation document target version access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets the target export environment on this animation document in one host undo step.
     *
     * @param targetVersion non-null animation target version
     * @throws NullPointerException when {@code targetVersion} is {@code null}
     * @throws UnsupportedOperationException when document target version writes lack exact verified host evidence
     */
    @CubismEditor
    default void setTargetVersion(final AnimationTargetVersion targetVersion) {
        java.util.Objects.requireNonNull(targetVersion, "targetVersion");
        throw new UnsupportedOperationException(
                "Animation document target version writes are unavailable without exact verified host evidence.");
    }

    /**
     * Returns whether legacy smooth-curve interpolation mode is enabled on this animation document.
     *
     * @return {@code true} if legacy smooth-curve mode is enabled
     * @throws UnsupportedOperationException when smooth-curve legacy mode access lacks exact verified host evidence
     */
    @CubismEditor
    default boolean smoothCurveLegacyMode() {
        throw new UnsupportedOperationException(
                "Animation document smooth-curve legacy mode access is unavailable without exact verified host evidence.");
    }

    /**
     * Sets whether legacy smooth-curve interpolation mode is enabled on this animation document in
     * one host undo step.
     *
     * @param smoothCurveLegacyMode {@code true} to enable legacy smooth-curve mode
     * @throws UnsupportedOperationException when smooth-curve legacy mode writes lack exact verified host evidence
     */
    @CubismEditor
    default void setSmoothCurveLegacyMode(final boolean smoothCurveLegacyMode) {
        throw new UnsupportedOperationException(
                "Animation document smooth-curve legacy mode writes are unavailable without exact verified host evidence.");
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

    /**
     * Returns a read-only snapshot of this animation document's resource tree, referencing tracks,
     * and broken-link diagnostics.
     *
     * @return the resource tree snapshot
     * @throws UnsupportedOperationException when resource tree inspection lacks exact verified host evidence
     */
    default AnimationResourceTree resources() {
        throw new UnsupportedOperationException(
                "Animation resource tree inspection is unavailable without exact verified host evidence.");
    }

    /**
     * Renames the resource entry identified by {@code resourceGuid} in one host undo step.
     *
     * @param resourceGuid non-blank GUID of the resource entry to rename
     * @param newName non-blank new display name
     * @return the updated resource entry projection
     * @throws IllegalArgumentException when {@code resourceGuid} or {@code newName} is null or blank
     * @throws UnsupportedOperationException when resource renaming lacks exact verified host evidence
     */
    default AnimationResourceEntry renameResource(final String resourceGuid, final String newName) {
        if (resourceGuid == null || resourceGuid.isBlank()) {
            throw new IllegalArgumentException("resourceGuid must be non-blank");
        }
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("newName must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation resource renaming is unavailable without exact verified host evidence.");
    }

    /**
     * Relinks a file-backed resource entry identified by {@code resourceGuid} to the authorized
     * read file {@code file}, reloads it, and updates the resource map in one host undo step.
     *
     * @param resourceGuid non-blank GUID of the resource entry to relink
     * @param file active {@link UserFileMode#READ} handle pointing to the replacement file or directory
     * @return the updated resource entry projection
     * @throws IllegalArgumentException when {@code resourceGuid} is null/blank or {@code file} is not an active read grant
     * @throws UnsupportedOperationException when resource relinking lacks exact verified host evidence
     */
    default AnimationResourceEntry relinkResource(final String resourceGuid, final UserFileHandle file) {
        if (resourceGuid == null || resourceGuid.isBlank()) {
            throw new IllegalArgumentException("resourceGuid must be non-blank");
        }
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        if (file.state() != UserFileHandleState.ACTIVE) {
            throw new IllegalArgumentException("file grant must be active");
        }
        if (file.mode() != UserFileMode.READ) {
            throw new IllegalArgumentException("file grant mode must be READ");
        }
        throw new UnsupportedOperationException(
                "Animation resource relinking is unavailable without exact verified host evidence.");
    }

    /**
     * Creates a new resource group under {@code parentGroupGuid} (or the root group when null or
     * blank) at {@code index} ({@code -1} appends to the end) in one host undo step.
     *
     * @param parentGroupGuid optional parent group GUID, or null/blank for the root group
     * @param name non-blank display name for the new group
     * @param index insertion index ({@code >= 0}, or {@code -1} to append)
     * @return the newly created resource group projection
     * @throws IllegalArgumentException when {@code name} is null/blank or {@code index < -1}
     * @throws UnsupportedOperationException when resource group creation lacks exact verified host evidence
     */
    default AnimationResourceGroup createResourceGroup(
            final String parentGroupGuid, final String name, final int index) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must be non-blank");
        }
        if (index < -1) {
            throw new IllegalArgumentException("index must be >= -1");
        }
        throw new UnsupportedOperationException(
                "Animation resource group creation is unavailable without exact verified host evidence.");
    }

    /**
     * Renames the resource group identified by {@code groupGuid} in one host undo step.
     *
     * @param groupGuid non-blank GUID of the resource group to rename
     * @param newName non-blank new display name
     * @return the updated resource group projection
     * @throws IllegalArgumentException when {@code groupGuid} or {@code newName} is null or blank
     * @throws UnsupportedOperationException when resource group renaming lacks exact verified host evidence
     */
    default AnimationResourceGroup renameResourceGroup(final String groupGuid, final String newName) {
        if (groupGuid == null || groupGuid.isBlank()) {
            throw new IllegalArgumentException("groupGuid must be non-blank");
        }
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("newName must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation resource group renaming is unavailable without exact verified host evidence.");
    }

    /**
     * Moves a resource entry or child group identified by {@code entryGuid} into
     * {@code targetGroupGuid} (or the root group when null or blank) at {@code index} ({@code -1}
     * appends to the end) in one host undo step.
     *
     * @param entryGuid non-blank GUID of the resource entry or group to move
     * @param targetGroupGuid optional destination group GUID, or null/blank for the root group
     * @param index insertion index ({@code >= 0}, or {@code -1} to append)
     * @throws IllegalArgumentException when {@code entryGuid} is null/blank or {@code index < -1}
     * @throws UnsupportedOperationException when moving resource entries lacks exact verified host evidence
     */
    default void moveResourceEntry(final String entryGuid, final String targetGroupGuid, final int index) {
        if (entryGuid == null || entryGuid.isBlank()) {
            throw new IllegalArgumentException("entryGuid must be non-blank");
        }
        if (index < -1) {
            throw new IllegalArgumentException("index must be >= -1");
        }
        throw new UnsupportedOperationException(
                "Animation resource entry reordering is unavailable without exact verified host evidence.");
    }

    /**
     * Removes an empty non-root resource group identified by {@code groupGuid} in one host undo
     * step.
     *
     * @param groupGuid non-blank GUID of the resource group to remove
     * @throws IllegalArgumentException when {@code groupGuid} is null or blank
     * @throws UnsupportedOperationException when resource group removal lacks exact verified host evidence
     */
    default void removeResourceGroup(final String groupGuid) {
        if (groupGuid == null || groupGuid.isBlank()) {
            throw new IllegalArgumentException("groupGuid must be non-blank");
        }
        throw new UnsupportedOperationException(
                "Animation resource group removal is unavailable without exact verified host evidence.");
    }
}
