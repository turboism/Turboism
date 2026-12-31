package dev.turboism.plugin.canvasbreadcrumbbar.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolved root-to-selected deformer hierarchy chain along with direct children and multi-selection
 * count.
 *
 * @param path ordered root-to-selected nodes (non-empty)
 * @param extraSelectionCount number of additional selected objects beyond the primary target
 * @param directChildrenByNodeId direct children keyed by parent deformer ID
 */
public record BreadcrumbChain(
        List<BreadcrumbNode> path, int extraSelectionCount, Map<String, List<BreadcrumbNode>> directChildrenByNodeId) {

    /** Default maximum number of visible nodes before middle ancestors collapse into {@code ...}. */
    public static final int DEFAULT_MAX_VISIBLE_NODES = 4;

    /**
     * Validates and defensively copies a breadcrumb chain.
     *
     * @param path ordered root-to-selected nodes
     * @param extraSelectionCount number of additional selected objects
     * @param directChildrenByNodeId direct children keyed by parent deformer ID
     */
    public BreadcrumbChain {
        path = List.copyOf(Objects.requireNonNull(path, "path"));
        if (path.isEmpty()) {
            throw new IllegalArgumentException("path must not be empty");
        }
        if (extraSelectionCount < 0) {
            throw new IllegalArgumentException("extraSelectionCount must not be negative");
        }
        Objects.requireNonNull(directChildrenByNodeId, "directChildrenByNodeId");
        final Map<String, List<BreadcrumbNode>> copied = new LinkedHashMap<>();
        for (final Map.Entry<String, List<BreadcrumbNode>> entry : directChildrenByNodeId.entrySet()) {
            copied.put(Objects.requireNonNull(entry.getKey(), "nodeId"), List.copyOf(entry.getValue()));
        }
        directChildrenByNodeId = Map.copyOf(copied);
    }

    /**
     * Returns direct children of the given node ID, or an empty list when none exist.
     *
     * @param nodeId parent deformer identifier
     * @return immutable list of direct children
     */
    public List<BreadcrumbNode> directChildrenOf(final String nodeId) {
        return directChildrenByNodeId.getOrDefault(nodeId, List.of());
    }

    /**
     * Collapses this chain using {@link #DEFAULT_MAX_VISIBLE_NODES}.
     *
     * @return collapsed view for rendering
     */
    public CollapsedView collapse() {
        return collapse(DEFAULT_MAX_VISIBLE_NODES);
    }

    /**
     * Collapses chains longer than {@code maxVisibleNodes} into
     * {@code [root] > [...] > [parent] > [selected]}.
     *
     * @param maxVisibleNodes maximum uncollapsed path length (at least 4)
     * @return collapsed view for rendering
     */
    public CollapsedView collapse(final int maxVisibleNodes) {
        final int limit = Math.max(4, maxVisibleNodes);
        if (path.size() <= limit) {
            return new CollapsedView(path, List.of(), List.of());
        }
        final BreadcrumbNode root = path.get(0);
        final List<BreadcrumbNode> hidden = path.subList(1, path.size() - 2);
        final List<BreadcrumbNode> tail = List.of(path.get(path.size() - 2), path.get(path.size() - 1));
        return new CollapsedView(List.of(root), hidden, tail);
    }

    /**
     * Rendering projection of a {@link BreadcrumbChain} after optional middle-ancestor collapse.
     *
     * @param leadingNodes nodes rendered before the ellipsis (or the entire path when not collapsed)
     * @param collapsedAncestors hidden middle ancestors placed inside the {@code ...} dropdown
     * @param trailingNodes nodes rendered after the ellipsis ({@code [parent, selected]})
     */
    public record CollapsedView(
            List<BreadcrumbNode> leadingNodes,
            List<BreadcrumbNode> collapsedAncestors,
            List<BreadcrumbNode> trailingNodes) {

        /**
         * Validates and defensively copies a collapsed view.
         *
         * @param leadingNodes leading visible nodes
         * @param collapsedAncestors hidden middle ancestors
         * @param trailingNodes trailing visible nodes
         */
        public CollapsedView {
            leadingNodes = List.copyOf(Objects.requireNonNull(leadingNodes, "leadingNodes"));
            collapsedAncestors = List.copyOf(Objects.requireNonNull(collapsedAncestors, "collapsedAncestors"));
            trailingNodes = List.copyOf(Objects.requireNonNull(trailingNodes, "trailingNodes"));
        }

        /**
         * Returns whether middle ancestors were collapsed into an ellipsis menu.
         *
         * @return {@code true} when collapsed
         */
        public boolean isCollapsed() {
            return !collapsedAncestors.isEmpty();
        }
    }
}
