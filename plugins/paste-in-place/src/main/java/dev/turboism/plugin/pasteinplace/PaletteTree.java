package dev.turboism.plugin.pasteinplace;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable palette-order snapshot of one model document, captured from {@code GetPartStructure}.
 *
 * <p>Ids are the editor-assigned object ids. Children keep the palette order the host reported, so
 * a child's position in {@link #childrenOf(String)} is the index the native palette uses.
 */
final class PaletteTree {

    /** One palette object. */
    record Node(String id, String name, EditObjectKind kind, String parentId, int index) {
        Node {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    private final Node root;
    private final Map<String, Node> nodes;
    private final Map<String, List<String>> children;

    private PaletteTree(final Node root, final Map<String, Node> nodes, final Map<String, List<String>> children) {
        this.root = root;
        this.nodes = Map.copyOf(nodes);
        final Map<String, List<String>> copy = new LinkedHashMap<>();
        children.forEach((parentId, childIds) -> copy.put(parentId, List.copyOf(childIds)));
        this.children = Map.copyOf(copy);
    }

    /** Captures the palette tree rooted at the structure root returned by the editor. */
    static PaletteTree of(final EditObjectNode structureRoot) {
        Objects.requireNonNull(structureRoot, "structureRoot");
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Map<String, List<String>> children = new LinkedHashMap<>();
        final Node root = visit(structureRoot, "", 0, nodes, children);
        return new PaletteTree(root, nodes, children);
    }

    private static Node visit(
            final EditObjectNode node,
            final String parentId,
            final int index,
            final Map<String, Node> nodes,
            final Map<String, List<String>> children) {
        final String id = node.id().value();
        final List<String> childIds = new ArrayList<>(node.children().size());
        final Node captured = new Node(id, node.name(), node.kind(), parentId, index);
        nodes.put(id, captured);
        children.put(id, childIds);
        for (int childIndex = 0; childIndex < node.children().size(); childIndex++) {
            childIds.add(visit(node.children().get(childIndex), id, childIndex, nodes, children)
                    .id());
        }
        return captured;
    }

    /** Returns the structure root (the model's root Part). */
    Node root() {
        return root;
    }

    /** Returns the node with {@code id}, when this snapshot contains it. */
    Optional<Node> node(final String id) {
        return Optional.ofNullable(nodes.get(id));
    }

    /** Returns the ordered child ids of {@code parentId}; empty for a leaf or unknown parent. */
    List<String> childrenOf(final String parentId) {
        return children.getOrDefault(parentId, List.of());
    }

    /** Returns every id in capture order. */
    Set<String> ids() {
        return new LinkedHashSet<>(nodes.keySet());
    }

    /** Returns whether {@code ancestorId} contains {@code descendantId} at any depth. */
    boolean isAncestor(final String ancestorId, final String descendantId) {
        String current =
                nodes.containsKey(descendantId) ? nodes.get(descendantId).parentId() : null;
        while (current != null && !current.isEmpty()) {
            if (current.equals(ancestorId)) {
                return true;
            }
            final Node parent = nodes.get(current);
            current = parent == null ? null : parent.parentId();
        }
        return false;
    }

    /** Returns the ids in palette pre-order. */
    List<String> preorder() {
        final List<String> order = new ArrayList<>(nodes.size());
        collect(root.id(), order);
        return order;
    }

    private void collect(final String id, final List<String> order) {
        order.add(id);
        for (final String childId : childrenOf(id)) {
            collect(childId, order);
        }
    }

    /** Returns the ordered child-id lists as a mutable simulation state. */
    Map<String, List<String>> mutableChildren() {
        final Map<String, List<String>> state = new HashMap<>();
        children.forEach((parentId, childIds) -> state.put(parentId, new ArrayList<>(childIds)));
        return state;
    }

    /** Returns the parent id of {@code id}, empty for the root or an unknown id. */
    Optional<String> parentOf(final String id) {
        return node(id).map(Node::parentId).filter(parentId -> !parentId.isEmpty());
    }
}
