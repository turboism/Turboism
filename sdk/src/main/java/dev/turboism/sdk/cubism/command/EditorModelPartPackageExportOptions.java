package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#EXPORT_MODEL_PART_PACKAGE}.
 *
 * @param partIds non-empty, duplicate-free ordered list of Part IDs to package into {@code .cmp3}
 * @param includeDescendants whether to recursively include all descendants of each selected Part
 */
@CubismEditor
public record EditorModelPartPackageExportOptions(List<PartId> partIds, boolean includeDescendants)
        implements EditorFileCommandOptions {

    /**
     * Validates and defensively copies the requested Part IDs.
     *
     * @param partIds non-empty, duplicate-free list of Part IDs to export
     * @param includeDescendants whether to include all descendants of each Part
     */
    public EditorModelPartPackageExportOptions {
        Objects.requireNonNull(partIds, "partIds");
        if (partIds.isEmpty()) {
            throw new IllegalArgumentException("partIds must not be empty");
        }
        final LinkedHashSet<PartId> seen = new LinkedHashSet<>(partIds.size());
        for (PartId id : partIds) {
            Objects.requireNonNull(id, "partIds element");
            if (!seen.add(id)) {
                throw new IllegalArgumentException("duplicate partId: " + id.value());
            }
        }
        partIds = List.copyOf(partIds);
    }

    /**
     * Creates options exporting the given Part IDs together with all of their descendants.
     *
     * @param partIds non-empty list of Part IDs to export
     * @return options with {@code includeDescendants = true}
     */
    public static EditorModelPartPackageExportOptions ofParts(final List<PartId> partIds) {
        return new EditorModelPartPackageExportOptions(partIds, true);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.EXPORT_MODEL_PART_PACKAGE;
    }
}
