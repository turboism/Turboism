package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of one animation file and its scene documents.
 *
 * @param animationId the animation ID
 * @param name the name
 * @param filePath the file path
 * @param sceneDocumentIds the scene document IDs
 * @param activeSceneDocumentId the active scene document ID
 */
@CubismEditor
public record AnimationSnapshot(
        String animationId,
        String name,
        Optional<Path> filePath,
        List<String> sceneDocumentIds,
        Optional<String> activeSceneDocumentId) {
    /**
     * Creates a new {@code AnimationSnapshot} instance.
     *
     * @param animationId the animation ID
     * @param name the name
     * @param filePath the file path
     * @param sceneDocumentIds the scene document IDs
     * @param activeSceneDocumentId the active scene document ID
     */
    public AnimationSnapshot {
        animationId = ProjectContracts.requireText(animationId, "animationId");
        name = ProjectContracts.requireText(name, "name");
        filePath = Objects.requireNonNull(filePath, "filePath");
        sceneDocumentIds = List.copyOf(Objects.requireNonNull(sceneDocumentIds, "sceneDocumentIds"));
        activeSceneDocumentId = Objects.requireNonNull(activeSceneDocumentId, "activeSceneDocumentId");
        if (filePath.isPresent() && filePath.get().isAbsolute()) {
            throw new IllegalArgumentException("filePath must be relative or absent");
        }
        if (activeSceneDocumentId.isPresent() && !sceneDocumentIds.contains(activeSceneDocumentId.orElseThrow())) {
            throw new IllegalArgumentException("activeSceneDocumentId must identify one of sceneDocumentIds");
        }
    }
}
