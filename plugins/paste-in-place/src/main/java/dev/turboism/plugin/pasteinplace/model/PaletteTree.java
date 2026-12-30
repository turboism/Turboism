package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditObjectNode;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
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
 * Immutable palette-order snapshot of one model document.
 *
 * <p>Ids are the editor-assigned object ids. Children keep the palette order the host reported, so
 * a child's position in {@link #childrenOf(String)} is the index the native palette uses.
 */
public final class PaletteTree {

    /** Synthetic root node identifier used when building from a model directly. */
    public static final String SYNTHETIC_ROOT_ID = "__turboism_model_root__";

    private static final String TEMPORARY_DEFORMER_ID_PREFIX = "TemporaryDeformer";

    /**
     * One palette object.
     *
     * @param id editor-assigned object identifier
     * @param name object display name
     * @param kind object kind
     * @param parentId parent node identifier, or empty for root
     * @param index zero-based sibling index under the parent
     */
    public record Node(String id, String name, EditObjectKind kind, String parentId, int index) {
        /**
         * Validates node fields.
         *
         * @param id editor-assigned object identifier
         * @param name object display name
         * @param kind object kind
         * @param parentId parent node identifier, or empty for root
         * @param index zero-based sibling index under the parent
         */
        public Node {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    /**
     * One transient host-generated deformer excluded from palette-diff planning.
     *
     * @param id transient deformer identifier
     * @param kind deformer object kind
     */
    public record TransientDeformer(String id, EditObjectKind kind) {
        /**
         * Validates transient deformer fields.
         *
         * @param id transient deformer identifier
         * @param kind deformer object kind
         */
        public TransientDeformer {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
        }
    }

    private final Node root;
    private final Map<String, Node> nodes;
    private final Map<String, List<String>> children;
    private final Map<String, EditObjectKind> transientDeformers;

    private PaletteTree(
            final Node root,
            final Map<String, Node> nodes,
            final Map<String, List<String>> children,
            final Map<String, EditObjectKind> transientDeformers) {
        this.root = root;
        this.nodes = Map.copyOf(nodes);
        final Map<String, List<String>> copy = new LinkedHashMap<>();
        children.forEach((parentId, childIds) -> copy.put(parentId, List.copyOf(childIds)));
        this.children = Map.copyOf(copy);
        this.transientDeformers = Map.copyOf(transientDeformers);
    }

    /**
     * Captures the palette tree rooted at the structure root returned by the editor.
     *
     * @param structureRoot root structure node
     * @return immutable palette tree snapshot
     */
    public static PaletteTree of(final EditObjectNode structureRoot) {
        Objects.requireNonNull(structureRoot, "structureRoot");
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Map<String, List<String>> children = new LinkedHashMap<>();
        final Node root = visit(structureRoot, "", 0, nodes, children);
        return new PaletteTree(root, nodes, children, Map.of());
    }

    /**
     * Captures a read-only palette tree directly from {@code model} without opening an EditSession.
     *
     * <p>Avoids {@code ExternalAPI.EditBegin} and {@code CUndoManager.revert()}, which mutate
     * Cubism selection and Undo history when invoked during native Copy/Paste.
     *
     * @param model active Cubism model
     * @return immutable palette tree snapshot
     */
    public static PaletteTree fromModel(final CubismModel model) {
        Objects.requireNonNull(model, "model");
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final Map<String, Node> nodes = new LinkedHashMap<>();
            final Map<String, List<String>> children = new LinkedHashMap<>();
            final Map<String, EditObjectKind> transientDeformers = new LinkedHashMap<>();
            final Node root = new Node(SYNTHETIC_ROOT_ID, "", EditObjectKind.PART, "", 0);
            nodes.put(SYNTHETIC_ROOT_ID, root);
            children.put(SYNTHETIC_ROOT_ID, new ArrayList<>());

            final List<Part> parts = model.parts().all();
            for (final Part part : parts) {
                final String id = part.id().value();
                children.putIfAbsent(id, new ArrayList<>());
            }
            for (final Part part : parts) {
                final String id = part.id().value();
                final String parentId = part.parentId()
                        .map(PartId::value)
                        .filter(children::containsKey)
                        .orElse(SYNTHETIC_ROOT_ID);
                final List<String> siblings = children.get(parentId);
                final int index = siblings.size();
                siblings.add(id);
                nodes.put(id, new Node(id, part.name(), EditObjectKind.PART, parentId, index));
            }
            for (final Deformer deformer : model.warpDeformers().all()) {
                if (isTransientHostDeformer(deformer)) {
                    transientDeformers.put(deformer.id().value(), EditObjectKind.WARP_DEFORMER);
                    continue;
                }
                addLeafNode(
                        deformer.id().value(),
                        deformer.name(),
                        EditObjectKind.WARP_DEFORMER,
                        deformer.parentPartId().map(PartId::value).orElse(SYNTHETIC_ROOT_ID),
                        nodes,
                        children);
            }
            for (final Deformer deformer : model.rotationDeformers().all()) {
                if (isTransientHostDeformer(deformer)) {
                    transientDeformers.put(deformer.id().value(), EditObjectKind.ROTATION_DEFORMER);
                    continue;
                }
                addLeafNode(
                        deformer.id().value(),
                        deformer.name(),
                        EditObjectKind.ROTATION_DEFORMER,
                        deformer.parentPartId().map(PartId::value).orElse(SYNTHETIC_ROOT_ID),
                        nodes,
                        children);
            }
            for (final Drawable drawable : model.drawables().all()) {
                addLeafNode(
                        drawable.id().value(),
                        drawable.name(),
                        EditObjectKind.ART_MESH,
                        drawable.parentPartId().map(PartId::value).orElse(SYNTHETIC_ROOT_ID),
                        nodes,
                        children);
            }
            for (final Part part : parts) {
                final String partId = part.id().value();
                final List<String> paletteOrder = part.paletteChildIds();
                final List<String> currentChildren = children.get(partId);
                if (paletteOrder.isEmpty() || currentChildren == null || currentChildren.size() <= 1) {
                    continue;
                }
                final Set<String> remaining = new LinkedHashSet<>(currentChildren);
                final List<String> reordered = new ArrayList<>(currentChildren.size());
                for (final String childId : paletteOrder) {
                    if (remaining.remove(childId)) {
                        reordered.add(childId);
                    }
                }
                reordered.addAll(remaining);
                children.put(partId, reordered);
                for (int index = 0; index < reordered.size(); index++) {
                    final String childId = reordered.get(index);
                    final Node existing = nodes.get(childId);
                    if (existing != null) {
                        nodes.put(childId, new Node(existing.id(), existing.name(), existing.kind(), partId, index));
                    }
                }
            }
            return new PaletteTree(root, nodes, children, transientDeformers);
        }
    }

    private static void addLeafNode(
            final String id,
            final String name,
            final EditObjectKind kind,
            final String requestedParentId,
            final Map<String, Node> nodes,
            final Map<String, List<String>> children) {
        final String parentId = children.containsKey(requestedParentId) ? requestedParentId : SYNTHETIC_ROOT_ID;
        final List<String> siblings = children.get(parentId);
        final int index = siblings.size();
        siblings.add(id);
        children.putIfAbsent(id, new ArrayList<>());
        nodes.put(id, new Node(id, name, kind, parentId, index));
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

    /**
     * Returns the structure root (the model's root Part).
     *
     * @return root palette node
     */
    public Node root() {
        return root;
    }

    /**
     * Returns the node with {@code id}, when this snapshot contains it.
     *
     * @param id object identifier
     * @return matching node, or empty if absent
     */
    public Optional<Node> node(final String id) {
        return Optional.ofNullable(nodes.get(id));
    }

    /**
     * Returns the ordered child ids of {@code parentId}; empty for a leaf or unknown parent.
     *
     * @param parentId parent node identifier
     * @return ordered child identifiers
     */
    public List<String> childrenOf(final String parentId) {
        return children.getOrDefault(parentId, List.of());
    }

    /**
     * Returns every id in capture order.
     *
     * @return ordered set of captured node identifiers
     */
    public Set<String> ids() {
        return new LinkedHashSet<>(nodes.keySet());
    }

    /**
     * Returns whether {@code ancestorId} contains {@code descendantId} at any depth.
     *
     * @param ancestorId candidate ancestor identifier
     * @param descendantId candidate descendant identifier
     * @return {@code true} if {@code ancestorId} is an ancestor of {@code descendantId}
     */
    public boolean isAncestor(final String ancestorId, final String descendantId) {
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

    /**
     * Returns the ids in palette pre-order.
     *
     * @return pre-order list of node identifiers
     */
    public List<String> preorder() {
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

    /**
     * Returns the parent id of {@code id}, empty for the root or an unknown id.
     *
     * @param id child node identifier
     * @return parent identifier, or empty for root/unknown
     */
    public Optional<String> parentOf(final String id) {
        return node(id).map(Node::parentId).filter(parentId -> !parentId.isEmpty());
    }

    /**
     * Returns transient host-generated deformers created after {@code before}.
     *
     * @param before earlier palette snapshot
     * @return newly created transient deformers
     */
    public List<TransientDeformer> newTransientDeformersSince(final PaletteTree before) {
        Objects.requireNonNull(before, "before");
        if (transientDeformers.isEmpty()) {
            return List.of();
        }
        final List<TransientDeformer> added = new ArrayList<>();
        transientDeformers.forEach((id, kind) -> {
            if (!before.transientDeformers.containsKey(id)) {
                added.add(new TransientDeformer(id, kind));
            }
        });
        return List.copyOf(added);
    }

    /** Excludes Cubism's transient multi-selection deformer from palette-diff planning. */
    private static boolean isTransientHostDeformer(final Deformer deformer) {
        return deformer.id().value().startsWith(TEMPORARY_DEFORMER_ID_PREFIX);
    }
}
