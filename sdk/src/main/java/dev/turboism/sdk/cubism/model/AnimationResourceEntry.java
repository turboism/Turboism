package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only projection of a resource leaf entry inside an animation document's resource manager.
 *
 * @param guid stable GUID of this resource entry
 * @param name display name of this resource entry
 * @param customName optional user-assigned custom display name
 * @param parentGroupGuid optional GUID of the enclosing resource group
 * @param kind classified resource kind
 * @param sourcePath optional external source file or directory path for file-backed resources
 * @param valid whether the host reports this resource reference as valid
 * @param available whether the host reports this resource as currently available
 * @param referencingTracks tracks across all scenes that reference this resource entry
 */
@CubismEditor
public record AnimationResourceEntry(
        String guid,
        String name,
        Optional<String> customName,
        Optional<String> parentGroupGuid,
        AnimationResourceKind kind,
        Optional<String> sourcePath,
        boolean valid,
        boolean available,
        List<AnimationResourceTrackRef> referencingTracks) {

    /**
     * Validates and defensively copies resource entry metadata.
     *
     * @param guid stable GUID of this resource entry
     * @param name display name of this resource entry
     * @param customName optional user-assigned custom display name
     * @param parentGroupGuid optional GUID of the enclosing resource group
     * @param kind classified resource kind
     * @param sourcePath optional external source file or directory path
     * @param valid whether the host reports this resource reference as valid
     * @param available whether the host reports this resource as currently available
     * @param referencingTracks tracks across all scenes that reference this resource entry
     */
    public AnimationResourceEntry {
        guid = Objects.requireNonNull(guid, "guid");
        name = Objects.requireNonNull(name, "name");
        customName = Objects.requireNonNull(customName, "customName");
        parentGroupGuid = Objects.requireNonNull(parentGroupGuid, "parentGroupGuid");
        kind = Objects.requireNonNull(kind, "kind");
        sourcePath = Objects.requireNonNull(sourcePath, "sourcePath");
        referencingTracks = List.copyOf(Objects.requireNonNull(referencingTracks, "referencingTracks"));
    }

    /**
     * Reports whether this resource entry has a broken or unavailable external link.
     *
     * @return {@code true} if {@code !valid || !available}
     */
    public boolean isBroken() {
        return !valid || !available;
    }
}
