package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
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
public final class InPlacePlacementPlanner {

    /** Outcome of one planning attempt. */
    public sealed interface Outcome permits Resolved, Planned, Rejected {}

    /**
     * The validated, palette-ordered source selection.
     *
     * @param sources palette-ordered source nodes
     */
    public record Resolved(List<PaletteTree.Node> sources) implements Outcome {
        /**
         * Validates and defensively copies the source node list.
         *
         * @param sources palette-ordered source nodes
         */
        public Resolved {
            sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        }
    }

    /**
     * A plan plus non-fatal observations.
     *
     * @param plan computed placement plan
     * @param warnings non-fatal rename or placement warnings
     */
    public record Planned(PlacementPlan plan, List<String> warnings) implements Outcome {
        /**
         * Validates and defensively copies the planned result.
         *
         * @param plan computed placement plan
         * @param warnings non-fatal rename or placement warnings
         */
        public Planned {
            Objects.requireNonNull(plan, "plan");
            warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        }
    }

    /**
     * A refused plan; {@code code} is stable for tests and status messages.
     *
     * @param code stable rejection code
     * @param detail human-readable rejection detail
     */
    public record Rejected(String code, String detail) implements Outcome {
        /**
         * Validates rejection fields.
         *
         * @param code stable rejection code
         * @param detail human-readable rejection detail
         */
        public Rejected {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(detail, "detail");
        }
    }

    private InPlacePlacementPlanner() {}

    /**
     * Validates the selection and returns its sources in palette order.
     *
     * @param before palette tree before the paste operation
     * @param selectedIds selected object identifiers
     * @return resolved source nodes or a rejection outcome
     */
    public static Outcome resolve(final PaletteTree before, final List<String> selectedIds) {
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
        // Keep only top-level roots when both an ancestor Part and its descendants are selected.
        final List<PaletteTree.Node> topLevel = new ArrayList<>(sources.size());
        for (final PaletteTree.Node candidate : sources) {
            final boolean hasSelectedAncestor = sources.stream()
                    .anyMatch(other ->
                            !other.id().equals(candidate.id()) && before.isAncestor(other.id(), candidate.id()));
            if (!hasSelectedAncestor) {
                topLevel.add(candidate);
            }
        }
        topLevel.sort(Comparator.comparingInt(node -> preorderIndex(before, node.id())));
        return new Resolved(topLevel);
    }

    /**
     * Pairs the pasted objects with the resolved sources and plans the repositioning moves.
     *
     * @param before palette tree before the native paste
     * @param selectedIds selected source object identifiers
     * @param after palette tree after the native paste
     * @return planned moves or a rejection outcome
     */
    public static Outcome plan(final PaletteTree before, final List<String> selectedIds, final PaletteTree after) {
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
        final Map<String, PaletteTree.Node> matchedCopies = matchCopies(before, sources, after, copies);
        if (matchedCopies == null) {
            return new Rejected("copy-kind", "Pasted object kinds do not match the selected sources.");
        }
        final List<String> warnings = new ArrayList<>();
        final List<PlacementPlan.Pair> pairs = new ArrayList<>(sources.size());
        for (final PaletteTree.Node source : sources) {
            final PaletteTree.Node copy = matchedCopies.get(source.id());
            pairs.add(new PlacementPlan.Pair(source.id(), copy.id(), source.kind()));
            if (!copy.name().equals(source.name())) {
                warnings.add(source.name() + " -> " + copy.name());
            }
        }

        final Map<String, List<String>> current = after.mutableChildren();
        final List<PlacementPlan.Move> moves = new ArrayList<>();
        for (final PaletteTree.Node source : sources) {
            final PaletteTree.Node copy = matchedCopies.get(source.id());
            final String parentId = source.parentId();
            if (parentId.isEmpty()) {
                return new Rejected("root-parent", "Source has no addressable parent: " + source.name());
            }
            final String previousParent = parentOf(current, copy.id());
            if (previousParent == null) {
                return new Rejected("detached-copy", "Pasted object is not in the palette: " + copy.name());
            }
            if (PaletteTree.SYNTHETIC_ROOT_ID.equals(parentId)) {
                if (previousParent.equals(parentId)) {
                    continue;
                }
                return new Rejected("root-parent", "Source has no addressable parent: " + source.name());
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
        return new Planned(new PlacementPlan(moves, pairs), warnings);
    }

    /**
     * Pairs each source with one pasted root of the same kind.
     *
     * <p>Prefers exact name and subtree structure before falling back to derived copy names and
     * palette pre-order, so cross-parent multi-selections do not swap when Cubism pastes in
     * selection order rather than palette order.
     */
    private static Map<String, PaletteTree.Node> matchCopies(
            final PaletteTree before,
            final List<PaletteTree.Node> sources,
            final PaletteTree after,
            final List<PaletteTree.Node> copies) {
        final Map<EditObjectKind, List<PaletteTree.Node>> sourcesByKind = groupByKind(sources);
        final Map<EditObjectKind, List<PaletteTree.Node>> copiesByKind = groupByKind(copies);
        if (!sourcesByKind.keySet().equals(copiesByKind.keySet())) {
            return null;
        }
        for (final Map.Entry<EditObjectKind, List<PaletteTree.Node>> entry : sourcesByKind.entrySet()) {
            if (entry.getValue().size() != copiesByKind.get(entry.getKey()).size()) {
                return null;
            }
        }

        final Map<String, String> sourceSignatures = new HashMap<>();
        for (final PaletteTree.Node source : sources) {
            sourceSignatures.put(source.id(), subtreeSignature(before, source.id()));
        }
        final Map<String, String> copySignatures = new HashMap<>();
        for (final PaletteTree.Node copy : copies) {
            copySignatures.put(copy.id(), subtreeSignature(after, copy.id()));
        }

        final Map<String, PaletteTree.Node> matched = new HashMap<>(sources.size());
        for (final Map.Entry<EditObjectKind, List<PaletteTree.Node>> entry : sourcesByKind.entrySet()) {
            final List<PaletteTree.Node> kindSources = entry.getValue();
            final List<PaletteTree.Node> remainingCopies = new ArrayList<>(copiesByKind.get(entry.getKey()));
            final List<PaletteTree.Node> remainingSources = new ArrayList<>(kindSources);

            assignMatches(
                    remainingSources,
                    remainingCopies,
                    matched,
                    (source, copy) -> copy.name().equals(source.name())
                            && sourceSignatures.get(source.id()).equals(copySignatures.get(copy.id())));
            assignMatches(
                    remainingSources,
                    remainingCopies,
                    matched,
                    (source, copy) -> copy.name().equals(source.name()));

            final List<PaletteTree.Node> longestNameFirst = new ArrayList<>(remainingSources);
            longestNameFirst.sort(
                    Comparator.comparingInt((PaletteTree.Node n) -> n.name().length())
                            .reversed());
            assignMatches(
                    longestNameFirst,
                    remainingCopies,
                    matched,
                    (source, copy) -> isDerivedCopyName(source.name(), copy.name())
                            && sourceSignatures.get(source.id()).equals(copySignatures.get(copy.id())));
            assignMatches(
                    longestNameFirst,
                    remainingCopies,
                    matched,
                    (source, copy) -> isDerivedCopyName(source.name(), copy.name()));
            remainingSources.removeIf(source -> matched.containsKey(source.id()));

            assignMatches(
                    remainingSources,
                    remainingCopies,
                    matched,
                    (source, copy) -> !before.childrenOf(source.id()).isEmpty()
                            && sourceSignatures.get(source.id()).equals(copySignatures.get(copy.id())));

            for (int index = 0; index < remainingSources.size(); index++) {
                matched.put(remainingSources.get(index).id(), remainingCopies.get(index));
            }
        }
        return matched;
    }

    @FunctionalInterface
    private interface NodePairPredicate {
        boolean test(PaletteTree.Node source, PaletteTree.Node copy);
    }

    private static void assignMatches(
            final List<PaletteTree.Node> sources,
            final List<PaletteTree.Node> copies,
            final Map<String, PaletteTree.Node> matched,
            final NodePairPredicate predicate) {
        final List<PaletteTree.Node> resolved = new ArrayList<>();
        for (final PaletteTree.Node source : sources) {
            if (matched.containsKey(source.id())) {
                continue;
            }
            for (int index = 0; index < copies.size(); index++) {
                final PaletteTree.Node copy = copies.get(index);
                if (predicate.test(source, copy)) {
                    matched.put(source.id(), copy);
                    copies.remove(index);
                    resolved.add(source);
                    break;
                }
            }
        }
        sources.removeAll(resolved);
    }

    private static Map<EditObjectKind, List<PaletteTree.Node>> groupByKind(final List<PaletteTree.Node> nodes) {
        final Map<EditObjectKind, List<PaletteTree.Node>> grouped = new EnumMap<>(EditObjectKind.class);
        for (final PaletteTree.Node node : nodes) {
            grouped.computeIfAbsent(node.kind(), ignored -> new ArrayList<>()).add(node);
        }
        return grouped;
    }

    private static boolean isDerivedCopyName(final String sourceName, final String copyName) {
        if (sourceName.isEmpty() || copyName.length() <= sourceName.length() || !copyName.startsWith(sourceName)) {
            return false;
        }
        final char separator = copyName.charAt(sourceName.length());
        return Character.isWhitespace(separator)
                || Character.isDigit(separator)
                || separator == '_'
                || separator == '-'
                || separator == '('
                || separator == '\uFF08';
    }

    private static String subtreeSignature(final PaletteTree tree, final String id) {
        final StringBuilder signature = new StringBuilder();
        appendSignature(tree, id, signature);
        return signature.toString();
    }

    private static void appendSignature(final PaletteTree tree, final String id, final StringBuilder signature) {
        final PaletteTree.Node node = tree.node(id).orElseThrow();
        signature.append(node.kind().name()).append('(');
        for (final String childId : tree.childrenOf(id)) {
            appendSignature(tree, childId, signature);
            signature.append(',');
        }
        signature.append(')');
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
