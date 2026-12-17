package dev.turboism.plugin.pasteinplace;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure placement planner for in-place duplication.
 *
 * <p>Given the palette before the native paste, the selected source ids and the palette after the
 * paste, it pairs the newly created subtree roots with their sources and computes the reparent
 * operations that put every copy directly above its source under the same parent. It never touches
 * the host.
 */
final class InPlacePlacementPlanner {

    /** Outcome of one planning attempt. */
    sealed interface Outcome permits Resolved, Planned, Rejected {}

    /** The validated, palette-ordered source selection. */
    record Resolved(List<PaletteTree.Node> sources) implements Outcome {
        Resolved {
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        }
    }

    /** A plan plus non-fatal observations. */
    record Planned(PlacementPlan plan, List<String> warnings) implements Outcome {
        Planned {
            Objects.requireNonNull(plan, "plan");
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    /** A refused plan; {@code code} is stable for tests and status messages. */
    record Rejected(String code, String detail) implements Outcome {
        Rejected {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(detail, "detail");
        }
    }

    private InPlacePlacementPlanner() {}

    /** Validates the selection and returns its sources in palette order. */
    static Outcome resolve(final PaletteTree before, final List<String> selectedIds) {
        final List<PaletteTree.Node> sources = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (final String id : selectedIds) {
            if (!seen.add(id)) {
                continue;
            }
            final Optional<PaletteTree.Node> node = before.node(id);
            if (node.isEmpty()) {
                return new Rejected("unknown-selection", "Selected object is not in the palette: " + id);
            }
            sources.add(node.get());
        }
        if (sources.isEmpty()) {
            return new Rejected("empty-selection", "No supported object is selected.");
        }
        if (sources.stream().anyMatch(node -> node.id().equals(before.root().id()))) {
            return new Rejected("root-selection", "The model root cannot be duplicated in place.");
        }
        final List<String> unsupported = sources.stream()
                .filter(node -> !supportsInPlace(node.kind()))
                .map(PaletteTree.Node::name)
                .toList();
        if (!unsupported.isEmpty()) {
            return new Rejected("unsupported-kind", String.join(", ", unsupported));
        }
        for (final PaletteTree.Node source : sources) {
            for (final PaletteTree.Node other : sources) {
                if (!source.id().equals(other.id()) && before.isAncestor(source.id(), other.id())) {
                    return new Rejected("nested-selection", "Select top-level objects only: " + source.name());
                }
            }
        }
        sources.sort(Comparator.comparingInt(node -> preorderIndex(before, node.id())));
        return new Resolved(sources);
    }

    /** Pairs the pasted objects with the resolved sources and plans the repositioning moves. */
    static Outcome plan(final PaletteTree before, final List<String> selectedIds, final PaletteTree after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(selectedIds, "selectedIds");
        Objects.requireNonNull(after, "after");

        final Outcome resolution = resolve(before, selectedIds);
        if (resolution instanceof Rejected rejected) {
            return rejected;
        }
        final List<PaletteTree.Node> sources = ((Resolved) resolution).sources();

        final Set<String> newIds = new LinkedHashSet<>(after.ids());
        newIds.removeAll(before.ids());
        final List<PaletteTree.Node> copies = newRoots(after, newIds);
        if (copies.size() != sources.size()) {
            return new Rejected(
                    "copy-count",
                    "Pasted " + copies.size() + " top-level object(s) for " + sources.size() + " source(s).");
        }
        final List<String> warnings = new ArrayList<>();
        for (int index = 0; index < sources.size(); index++) {
            final PaletteTree.Node source = sources.get(index);
            final PaletteTree.Node copy = copies.get(index);
            if (copy.kind() != source.kind()) {
                return new Rejected(
                        "copy-kind",
                        "Pasted object kind " + copy.kind() + " does not match source kind " + source.kind() + ".");
            }
            if (!copy.name().equals(source.name())) {
                warnings.add(source.name() + " -> " + copy.name());
            }
        }

        final Map<String, List<String>> current = after.mutableChildren();
        final List<PlacementPlan.Move> moves = new ArrayList<>();
        for (int index = 0; index < sources.size(); index++) {
            final PaletteTree.Node source = sources.get(index);
            final PaletteTree.Node copy = copies.get(index);
            final String parentId = source.parentId();
            if (parentId.isEmpty()) {
                return new Rejected("root-parent", "Source has no addressable parent: " + source.name());
            }
            final String previousParent = parentOf(current, copy.id());
            if (previousParent == null) {
                return new Rejected("detached-copy", "Pasted object is not in the palette: " + copy.name());
            }
            final List<String> previousSiblings = current.get(previousParent);
            final int previousIndex = previousSiblings.indexOf(copy.id());
            if (current.getOrDefault(parentId, List.of()).indexOf(source.id()) < 0) {
                return new Rejected("missing-source", "Source disappeared from its parent: " + source.name());
            }
            previousSiblings.remove(previousIndex);
            final int targetIndex = current.getOrDefault(parentId, List.of()).indexOf(source.id());
            if (previousParent.equals(parentId) && previousIndex == targetIndex) {
                previousSiblings.add(previousIndex, copy.id());
                continue;
            }
            current.computeIfAbsent(parentId, ignored -> new ArrayList<>()).add(targetIndex, copy.id());
            moves.add(new PlacementPlan.Move(copy.id(), parentId, targetIndex));
        }
        return new Planned(new PlacementPlan(moves), warnings);
    }

    private static int preorderIndex(final PaletteTree tree, final String id) {
        final List<String> order = tree.preorder();
        for (int index = 0; index < order.size(); index++) {
            if (order.get(index).equals(id)) {
                return index;
            }
        }
        return Integer.MAX_VALUE;
    }

    private static boolean supportsInPlace(final EditObjectKind kind) {
        return kind == EditObjectKind.PART
                || kind == EditObjectKind.ART_MESH
                || kind == EditObjectKind.WARP_DEFORMER
                || kind == EditObjectKind.ROTATION_DEFORMER;
    }

    /** Returns the new ids that have no new ancestor, in palette pre-order. */
    private static List<PaletteTree.Node> newRoots(final PaletteTree after, final Set<String> newIds) {
        final List<PaletteTree.Node> roots = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (final String id : after.preorder()) {
            if (!newIds.contains(id) || !seen.add(id)) {
                continue;
            }
            final PaletteTree.Node node = after.node(id).orElseThrow();
            if (hasNewAncestor(after, newIds, node.parentId())) {
                continue;
            }
            roots.add(node);
        }
        return roots;
    }

    private static boolean hasNewAncestor(final PaletteTree after, final Set<String> newIds, final String parentId) {
        String current = parentId;
        while (current != null && !current.isEmpty()) {
            if (newIds.contains(current)) {
                return true;
            }
            final Optional<PaletteTree.Node> parent = after.node(current);
            current = parent.map(PaletteTree.Node::parentId).orElse(null);
        }
        return false;
    }

    private static String parentOf(final Map<String, List<String>> children, final String id) {
        for (final Map.Entry<String, List<String>> entry : children.entrySet()) {
            if (entry.getValue().contains(id)) {
                return entry.getKey();
            }
        }
        return null;
    }
}
