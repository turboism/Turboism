package dev.turboism.plugin.parameterlock.model;

import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single-pass parameter-group adjacency index with cycle-safe memoized descendant lookup.
 */
public final class ParameterGroupHierarchyIndex {
    private static final ParameterGroupHierarchyIndex EMPTY = new ParameterGroupHierarchyIndex(Map.of());

    private record GroupNode(List<String> directParameterIds, List<ParameterGroupId> childGroupIds) {}

    private final Map<ParameterGroupId, GroupNode> nodesById;
    private final Map<ParameterGroupId, Set<String>> descendantsCache = new HashMap<>();

    private ParameterGroupHierarchyIndex(final Map<ParameterGroupId, GroupNode> nodesById) {
        this.nodesById = nodesById;
    }

    /**
     * Builds a hierarchy index from the provided parameter groups.
     *
     * @param groups parameter groups to index
     * @return immutable hierarchy index
     */
    public static ParameterGroupHierarchyIndex from(final List<ParameterGroup> groups) {
        if (groups == null || groups.isEmpty()) {
            return EMPTY;
        }
        final Map<ParameterGroupId, GroupNode> nodes = new HashMap<>(groups.size());
        for (final ParameterGroup group : groups) {
            if (group == null) {
                continue;
            }
            final ParameterGroupId id;
            try {
                id = group.id();
            } catch (RuntimeException ignored) {
                continue;
            }
            if (id == null) {
                continue;
            }
            final List<String> directParams = new ArrayList<>();
            try {
                for (final ParameterId paramId : group.parameterIds()) {
                    if (paramId != null && !paramId.value().isBlank()) {
                        directParams.add(paramId.value());
                    }
                }
            } catch (RuntimeException ignored) {
            }
            final List<ParameterGroupId> childIds = new ArrayList<>();
            try {
                for (final ParameterGroupId childId : group.childGroupIds()) {
                    if (childId != null) {
                        childIds.add(childId);
                    }
                }
            } catch (RuntimeException ignored) {
            }
            nodes.put(id, new GroupNode(List.copyOf(directParams), List.copyOf(childIds)));
        }
        return new ParameterGroupHierarchyIndex(nodes);
    }

    /**
     * Returns all direct and transitive parameter IDs under the given group.
     *
     * @param groupId root parameter group ID
     * @return unmodifiable set of descendant parameter IDs
     */
    public Set<String> descendantsOf(final ParameterGroupId groupId) {
        if (groupId == null || !nodesById.containsKey(groupId)) {
            return Set.of();
        }
        final Set<String> cached = descendantsCache.get(groupId);
        if (cached != null) {
            return cached;
        }
        final Set<String> result = new LinkedHashSet<>();
        final Set<ParameterGroupId> visited = new HashSet<>();
        final boolean[] hitCycle = new boolean[] {false};
        collect(groupId, visited, result, hitCycle);
        final Set<String> immutable = Collections.unmodifiableSet(result);
        if (!hitCycle[0]) {
            descendantsCache.put(groupId, immutable);
        }
        return immutable;
    }

    private void collect(
            final ParameterGroupId groupId,
            final Set<ParameterGroupId> visited,
            final Set<String> accumulator,
            final boolean[] hitCycle) {
        if (groupId == null) {
            return;
        }
        final Set<String> cached = descendantsCache.get(groupId);
        if (cached != null) {
            accumulator.addAll(cached);
            return;
        }
        if (!visited.add(groupId)) {
            hitCycle[0] = true;
            return;
        }
        final GroupNode node = nodesById.get(groupId);
        if (node == null) {
            return;
        }
        accumulator.addAll(node.directParameterIds());
        for (final ParameterGroupId childId : node.childGroupIds()) {
            collect(childId, visited, accumulator, hitCycle);
        }
    }
}
