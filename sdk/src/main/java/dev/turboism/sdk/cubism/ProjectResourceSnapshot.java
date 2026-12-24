package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * A non-document asset referenced by one project content entry.
 *
 * @param resourceId the resource ID
 * @param name the name
 * @param kind the kind
 * @param relativePath the relative path
 */
@CubismEditor
public record ProjectResourceSnapshot(
        String resourceId, String name, ResourceKind kind, Optional<String> relativePath) {
    /**
     * Creates a new {@code ProjectResourceSnapshot} instance.
     *
     * @param resourceId the resource ID
     * @param name the name
     * @param kind the kind
     * @param relativePath the relative path
     */
    public ProjectResourceSnapshot {
        resourceId = ProjectContracts.requireText(resourceId, "resourceId");
        name = ProjectContracts.requireText(name, "name");
        kind = Objects.requireNonNull(kind, "kind");
        relativePath = Objects.requireNonNull(relativePath, "relativePath");
        relativePath.ifPresent(value -> requireRelativePath(value, "relativePath"));
    }

    private static void requireRelativePath(final String value, final String name) {
        final String normalized = ProjectContracts.requireText(value, name).replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) {
            throw new IllegalArgumentException(name + " must be relative without parent segments");
        }
    }
}
