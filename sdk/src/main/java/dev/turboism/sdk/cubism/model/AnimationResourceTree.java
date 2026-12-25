package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Read-only snapshot of an animation document's full resource tree and broken-link diagnostics.
 *
 * @param rootGroupGuid optional GUID of the root resource group
 * @param groups all resource groups in pre-order tree traversal order
 * @param entries all resource entries in pre-order tree traversal order
 * @param brokenEntries subset of {@code entries} whose external link is invalid or unavailable
 */
@CubismEditor
public record AnimationResourceTree(
        Optional<String> rootGroupGuid,
        List<AnimationResourceGroup> groups,
        List<AnimationResourceEntry> entries,
        List<AnimationResourceEntry> brokenEntries) {

    /**
     * Validates and defensively copies resource tree collections.
     *
     * @param rootGroupGuid optional GUID of the root resource group
     * @param groups all resource groups in traversal order
     * @param entries all resource entries in traversal order
     * @param brokenEntries subset of entries with invalid or unavailable links
     */
    public AnimationResourceTree {
        rootGroupGuid = Objects.requireNonNull(rootGroupGuid, "rootGroupGuid");
        groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        brokenEntries = List.copyOf(Objects.requireNonNull(brokenEntries, "brokenEntries"));
    }
}
