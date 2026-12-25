package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only projection of a folder/group node in an animation document's resource tree.
 *
 * @param guid stable GUID of this resource group
 * @param name display name of this resource group
 * @param parentGroupGuid optional GUID of the parent group (empty for the root group)
 * @param childEntryGuids ordered GUIDs of direct child resource entries in this group
 * @param childGroupGuids ordered GUIDs of direct child resource groups in this group
 */
@CubismEditor
public record AnimationResourceGroup(
        String guid,
        String name,
        Optional<String> parentGroupGuid,
        List<String> childEntryGuids,
        List<String> childGroupGuids) {

    /**
     * Validates and defensively copies resource group metadata.
     *
     * @param guid stable GUID of this resource group
     * @param name display name of this resource group
     * @param parentGroupGuid optional GUID of the parent group
     * @param childEntryGuids ordered GUIDs of direct child resource entries
     * @param childGroupGuids ordered GUIDs of direct child resource groups
     */
    public AnimationResourceGroup {
        guid = Objects.requireNonNull(guid, "guid");
        name = Objects.requireNonNull(name, "name");
        parentGroupGuid = Objects.requireNonNull(parentGroupGuid, "parentGroupGuid");
        childEntryGuids = List.copyOf(Objects.requireNonNull(childEntryGuids, "childEntryGuids"));
        childGroupGuids = List.copyOf(Objects.requireNonNull(childGroupGuids, "childGroupGuids"));
    }
}
