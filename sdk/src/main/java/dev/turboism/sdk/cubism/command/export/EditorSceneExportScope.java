package dev.turboism.sdk.cubism.command.export;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable scene selection scope for animation export commands
 * ({@link dev.turboism.sdk.cubism.command.EditorFileCommand#EXPORT_MOTION},
 * {@link dev.turboism.sdk.cubism.command.EditorFileCommand#EXPORT_PNG_SEQUENCE},
 * {@link dev.turboism.sdk.cubism.command.EditorFileCommand#EXPORT_ANIMATED_GIF},
 * and {@link dev.turboism.sdk.cubism.command.EditorFileCommand#EXPORT_VIDEO}).
 *
 * <p>Single-scene export ({@link SelectionMode#ACTIVE_SCENE}) preserves default single-scene behavior.
 * Multi-scene scopes ({@link SelectionMode#EXPORT_FLAGGED_SCENES} and {@link SelectionMode#EXPLICIT_SCENES}) require
 * a bundle-scoped {@link dev.turboism.sdk.ui.UserFileMode#WRITE} grant so all exported artifacts
 * are written deterministically inside the authorized directory.</p>
 *
 * @param mode scene selection mode
 * @param sceneIdentifiers ordered scene GUIDs or scene names when {@code mode == SelectionMode.EXPLICIT_SCENES};
 *     must be empty for other modes
 */
@CubismEditor
public record EditorSceneExportScope(SelectionMode mode, List<String> sceneIdentifiers) {

    private static final EditorSceneExportScope ACTIVE_SCENE_INSTANCE =
            new EditorSceneExportScope(SelectionMode.ACTIVE_SCENE, List.of());
    private static final EditorSceneExportScope EXPORT_FLAGGED_SCENES_INSTANCE =
            new EditorSceneExportScope(SelectionMode.EXPORT_FLAGGED_SCENES, List.of());

    /** Scene selection strategy for animation export commands. */
    @CubismEditor
    public enum SelectionMode {
        /** Export only the currently active animation scene (default). */
        ACTIVE_SCENE,
        /** Export every scene in the active animation whose motion-export flag is enabled. */
        EXPORT_FLAGGED_SCENES,
        /** Export an explicit ordered list of scenes matched by scene GUID or scene name. */
        EXPLICIT_SCENES
    }

    /**
     * Validates the scene selection mode and identifier list.
     *
     * @param mode scene selection mode
     * @param sceneIdentifiers ordered scene GUIDs or scene names for {@link SelectionMode#EXPLICIT_SCENES},
     *     or an empty list for other modes
     * @throws NullPointerException when {@code mode}, {@code sceneIdentifiers}, or any element is {@code null}
     * @throws IllegalArgumentException when {@code sceneIdentifiers} violates the constraints of {@code mode}
     */
    public EditorSceneExportScope {
        mode = Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(sceneIdentifiers, "sceneIdentifiers");
        if (mode == SelectionMode.EXPLICIT_SCENES) {
            if (sceneIdentifiers.isEmpty()) {
                throw new IllegalArgumentException("sceneIdentifiers must be non-empty for EXPLICIT_SCENES");
            }
            for (final String identifier : sceneIdentifiers) {
                Objects.requireNonNull(identifier, "sceneIdentifiers element");
                if (identifier.isBlank()) {
                    throw new IllegalArgumentException("sceneIdentifiers elements must not be blank");
                }
            }
            sceneIdentifiers = List.copyOf(sceneIdentifiers);
        } else {
            if (!sceneIdentifiers.isEmpty()) {
                throw new IllegalArgumentException("sceneIdentifiers must be empty for mode " + mode);
            }
            sceneIdentifiers = List.of();
        }
    }

    /**
     * Returns the default scope targeting only the currently active scene.
     *
     * @return active-scene export scope
     */
    public static EditorSceneExportScope activeScene() {
        return ACTIVE_SCENE_INSTANCE;
    }

    /**
     * Returns a batch scope targeting all scenes in the active animation whose motion-export flag
     * is enabled.
     *
     * @return export-flagged-scenes batch scope
     */
    public static EditorSceneExportScope exportFlaggedScenes() {
        return EXPORT_FLAGGED_SCENES_INSTANCE;
    }

    /**
     * Returns a batch scope targeting the specified scenes by scene GUID or scene name.
     *
     * @param sceneIdentifiers non-empty ordered list of scene GUIDs or scene names
     * @return explicit-scenes batch scope
     */
    public static EditorSceneExportScope explicitScenes(final List<String> sceneIdentifiers) {
        return new EditorSceneExportScope(SelectionMode.EXPLICIT_SCENES, sceneIdentifiers);
    }

    /**
     * Returns {@code true} when this scope selects a multi-scene batch export requiring a
     * bundle-scoped write grant.
     *
     * @return {@code true} for {@link SelectionMode#EXPORT_FLAGGED_SCENES} or {@link SelectionMode#EXPLICIT_SCENES}
     */
    public boolean isMultiScene() {
        return mode != SelectionMode.ACTIVE_SCENE;
    }
}
