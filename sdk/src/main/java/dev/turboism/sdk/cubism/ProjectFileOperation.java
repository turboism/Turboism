package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable request observed before a model or animation file-content operation.
 *
 * @param kind the kind
 * @param operation the operation
 * @param contentId the content ID
 * @param displayName the display name
 * @param fileName the file name
 */
@CubismEditor
public record ProjectFileOperation(
        ProjectContentKind kind,
        ProjectFileOperationType operation,
        Optional<String> contentId,
        String displayName,
        Optional<String> fileName) {
    /**
     * Creates a new {@code ProjectFileOperation} instance.
     *
     * @param kind the kind
     * @param operation the operation
     * @param contentId the content ID
     * @param displayName the display name
     * @param fileName the file name
     */
    public ProjectFileOperation {
        kind = Objects.requireNonNull(kind, "kind");
        if (kind != ProjectContentKind.MODEL && kind != ProjectContentKind.ANIMATION) {
            throw new IllegalArgumentException("Project file lifecycle supports MODEL and ANIMATION content only");
        }
        operation = Objects.requireNonNull(operation, "operation");
        contentId = Objects.requireNonNull(contentId, "contentId");
        displayName = Objects.requireNonNull(displayName, "displayName");
        fileName = Objects.requireNonNull(fileName, "fileName");
        if (displayName.isBlank()) displayName = "Untitled";
        contentId.ifPresent(value -> ProjectContracts.requireText(value, "contentId"));
        fileName.ifPresent(value -> ProjectContracts.requireText(value, "fileName"));
    }
}
