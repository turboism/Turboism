package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable group projection; intentionally has no fabricated group GUID.
 *
 * @param group the group
 * @param modelImageIds the model image IDs
 * @param linkedRawImageIds the linked raw image IDs
 * @param projectTreeVisible the project tree visible
 */
@CubismEditor
public record ModelImageGroupRelation(
        ModelImageGroup group,
        List<ModelImageId> modelImageIds,
        List<RawImageId> linkedRawImageIds,
        Optional<Boolean> projectTreeVisible) {
    /**
     * Creates a new {@code ModelImageGroupRelation} instance.
     *
     * @param group the group
     * @param modelImageIds the model image IDs
     * @param linkedRawImageIds the linked raw image IDs
     * @param projectTreeVisible the project tree visible
     */
    public ModelImageGroupRelation {
        group = Objects.requireNonNull(group, "group");
        modelImageIds = List.copyOf(Objects.requireNonNull(modelImageIds, "modelImageIds"));
        linkedRawImageIds = List.copyOf(Objects.requireNonNull(linkedRawImageIds, "linkedRawImageIds"));
        projectTreeVisible = Objects.requireNonNull(projectTreeVisible, "projectTreeVisible");
    }

    /**
     * Returns the group's display name, not a stable resource identity.
     *
     * @return the group name
     */
    public String groupName() {
        return group.groupName();
    }

    /**
     * Returns the memo captured in the group projection.
     *
     * @return the memo
     */
    public String memo() {
        return group.memo();
    }
}
