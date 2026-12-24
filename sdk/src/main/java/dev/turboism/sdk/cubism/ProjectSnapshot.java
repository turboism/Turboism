package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of Cubism's current {@code CEProject} session container.
 *
 * <p>The project is not itself a model or animation. Its contents include model files, animation
 * files, layered image/PSD resources, game-data files, and other reviewed project entries;
 * documents are their currently available editor views.</p>
 *
 * @param projectId the project ID
 * @param name the name
 * @param projectDirectory the project directory
 * @param documents the documents
 * @param contents the contents
 */
@CubismEditor
public record ProjectSnapshot(
        String projectId,
        String name,
        Optional<Path> projectDirectory,
        List<DocumentSnapshot> documents,
        List<ProjectContentSnapshot> contents) {
    /**
     * Creates a new {@code ProjectSnapshot} instance.
     *
     * @param projectId the project ID
     * @param name the name
     * @param projectDirectory the project directory
     * @param documents the documents
     * @param contents the contents
     */
    public ProjectSnapshot {
        projectId = ProjectContracts.requireText(projectId, "projectId");
        name = ProjectContracts.requireText(name, "name");
        projectDirectory = Objects.requireNonNull(projectDirectory, "projectDirectory");
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        contents = List.copyOf(Objects.requireNonNull(contents, "contents"));
        if (projectDirectory.isPresent() && projectDirectory.get().isAbsolute()) {
            throw new IllegalArgumentException("projectDirectory must be relative or absent");
        }
    }

    /**
     * Legacy constructor for callers that have not yet separated file content from documents.
     *
     * @param projectId the project ID
     * @param name the name
     * @param projectDirectory the project directory
     * @param documents the documents
     */
    public ProjectSnapshot(
            final String projectId,
            final String name,
            final Optional<Path> projectDirectory,
            final List<DocumentSnapshot> documents) {
        this(projectId, name, projectDirectory, documents, List.of());
    }

    /**
     * Looks up a project content entry by identifier.
     *
     * @param contentId identifier to match exactly against {@link ProjectContentSnapshot#contentId()}
     * @return the first matching entry, or empty when this snapshot captured no such content
     *     (including snapshots built through the legacy constructor, whose content list is always empty)
     * @throws NullPointerException if {@code contentId} is null
     */
    public Optional<ProjectContentSnapshot> content(final String contentId) {
        Objects.requireNonNull(contentId, "contentId");
        return contents.stream()
                .filter(content -> content.contentId().equals(contentId))
                .findFirst();
    }
}
