package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed options for {@link EditorFileCommand#IMPORT_SCENE_FROM_ANIMATION}, controlling optional
 * source-scene filtering, host-aligned space-delimited tag suffixing, and whether imported scenes
 * are automatically opened as editor tabs.
 *
 * @param sceneNames optional exact source scene names to import; empty when no name filter is
 *     applied. When both {@code sceneNames} and {@code sceneGuids} are empty, all scenes in the
 *     source {@code .can3} file are imported.
 * @param sceneGuids optional exact source scene GUID strings to import; empty when no GUID filter
 *     is applied. When both {@code sceneNames} and {@code sceneGuids} are empty, all scenes in the
 *     source {@code .can3} file are imported.
 * @param tagSuffix optional tag suffix appended to each imported scene's tag (joined by a single
 *     space when the existing tag is non-blank, or written directly when the existing tag is
 *     blank); blank values are normalized to {@link Optional#empty()}
 * @param openImportedScenes whether to open each imported scene tab immediately after adding it to
 *     the target animation document (defaults to {@code false})
 */
@CubismEditor
public record EditorSceneImportOptions(
        List<String> sceneNames, List<String> sceneGuids, Optional<String> tagSuffix, boolean openImportedScenes)
        implements EditorFileCommandOptions {

    /**
     * Validates and normalizes scene import options and defensively copies filter lists.
     *
     * @param sceneNames optional list of exact scene names (no nulls, blanks, or duplicates)
     * @param sceneGuids optional list of exact scene GUIDs (no nulls, blanks, or duplicates)
     * @param tagSuffix optional tag suffix; blank values normalize to {@link Optional#empty()}
     * @param openImportedScenes whether to open imported scenes in editor tabs
     * @throws NullPointerException when {@code sceneNames}, {@code sceneGuids}, {@code tagSuffix},
     *     or any list element is {@code null}
     * @throws IllegalArgumentException when any entry in {@code sceneNames} or {@code sceneGuids}
     *     is blank or duplicated
     */
    public EditorSceneImportOptions {
        sceneNames = validateIdentifiers(sceneNames, "sceneNames");
        sceneGuids = validateIdentifiers(sceneGuids, "sceneGuids");
        tagSuffix =
                Objects.requireNonNull(tagSuffix, "tagSuffix").map(String::trim).filter(value -> !value.isEmpty());
    }

    /**
     * Returns default scene import options: import all scenes from the source {@code .can3} file,
     * leave scene tags unchanged, and do not open imported scene tabs.
     *
     * @return default scene import options
     */
    public static EditorSceneImportOptions defaults() {
        return new EditorSceneImportOptions(List.of(), List.of(), Optional.empty(), false);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION;
    }

    private static List<String> validateIdentifiers(final List<String> values, final String fieldName) {
        Objects.requireNonNull(values, fieldName);
        final LinkedHashSet<String> seen = new LinkedHashSet<>(values.size());
        for (final String value : values) {
            Objects.requireNonNull(value, fieldName + " element");
            if (value.isBlank()) {
                throw new IllegalArgumentException(fieldName + " must not contain blank entries");
            }
            if (!seen.add(value)) {
                throw new IllegalArgumentException("duplicate entry in " + fieldName + ": " + value);
            }
        }
        return List.copyOf(values);
    }
}
