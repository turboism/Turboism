package dev.turboism.adapter.cubism.editor.history.decoder.swing;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded write-footprint pre-scanner for compound Swing undo edits decoded at {@code ADD_EDIT_TIP}.
 *
 * <p>Identifies earlier writers targeting the same live host object, table cell, or composite key,
 * as well as writers preceding unknown children or incomplete/truncated scans, so the caller can
 * withhold live post-state reads for those entries and let post-{@code undo()} lazy refresh
 * populate their true intermediate post-state.</p>
 */
public final class SwingUndoWriteFootprintScanner {

    private SwingUndoWriteFootprintScanner() {}

    /** Sink used by contextual leaf inspectors to report live write targets in execution order. */
    public interface TargetCollector {
        /**
         * Records a write to a host object identified by reference identity.
         *
         * @param target host target object (ignored if {@code null})
         */
        void recordIdentity(Object target);

        /**
         * Records a write to a sub-entry keyed by {@code (owner identity, subKey value)}.
         *
         * @param owner owning host object (ignored if {@code null})
         * @param subKey sub-entry key compared by {@link Object#equals} (ignored if {@code null})
         */
        void recordComposite(Object owner, Object subKey);

        /**
         * Records a write to a Swing table cell keyed by {@code (table identity, row, col)}.
         *
         * @param table host table object (ignored if {@code null})
         * @param row cell row index
         * @param col cell column index
         */
        void recordTableCell(Object table, int row, int col);

        /**
         * Records a write to a value-keyed target within a logical namespace.
         *
         * @param namespace logical target namespace (ignored if {@code null})
         * @param key target key compared by {@link Object#equals} (ignored if {@code null})
         */
        void recordValue(String namespace, Object key);
    }

    /** Classification returned by {@link NodeInspector#inspect(Object, TargetCollector)}. */
    public sealed interface NodeStep permits NodeStep.Children, NodeStep.Delegate, NodeStep.Leaf {
        /**
         * Container node whose child edits execute in list order.
         *
         * @param children ordered child edits
         */
        record Children(List<?> children) implements NodeStep {
            /**
             * Validates that {@code children} is non-null.
             *
             * @param children ordered child edits
             */
            public Children {
                children = Objects.requireNonNull(children, "children");
            }
        }

        /**
         * Wrapper node that delegates to a single inner edit at {@code depth + 1}.
         *
         * @param target delegated inner edit
         */
        record Delegate(Object target) implements NodeStep {}

        /** Leaf classification for non-container nodes. */
        enum Leaf implements NodeStep {
            /** Unrecognized edit or unreadable container acting as an ordering barrier. */
            UNKNOWN,
            /** Known non-contextual Tier-2 edit that does not read live post-state. */
            NON_CONTEXTUAL,
            /** Contextual Tier-2 edit whose target extractor ran against the supplied collector. */
            CONTEXTUAL_EXTRACTED,
            /** Contextual Tier-2 edit with no extractor or unresolvable target (withheld + barrier). */
            CONTEXTUAL_UNRESOLVABLE
        }
    }

    /** Callback classifying one Swing undo node without coupling this scanner to host reflection. */
    @FunctionalInterface
    public interface NodeInspector {
        /**
         * Classifies {@code edit} and, when it is a contextual Tier-2 leaf, emits its write targets
         * to {@code collector}.
         *
         * @param edit host Swing undo node
         * @param collector target collector for contextual leaves
         * @return step describing how traversal should proceed
         */
        NodeStep inspect(Object edit, TargetCollector collector);
    }

    /**
     * Result of a bounded write-footprint pre-scan.
     *
     * @param withholdAll {@code true} when truncation, null children, cycles, errors, or budget
     *     exhaustion prevented a complete scan and every live read in the group must be withheld
     * @param withheldEdits identity-backed set of specific leaf edits whose live post-state reads
     *     must be withheld when {@code withholdAll} is {@code false}
     */
    public record ScanResult(boolean withholdAll, Set<Object> withheldEdits) {
        /**
         * Validates that {@code withheldEdits} is non-null.
         *
         * @param withholdAll whether every live read in the group must be withheld
         * @param withheldEdits identity-backed set of leaf edits whose live reads must be withheld
         */
        public ScanResult {
            withheldEdits = Objects.requireNonNull(withheldEdits, "withheldEdits");
        }
    }

    /**
     * Runs a bounded write-footprint pre-scan over {@code childEdits} under {@code parentEdit}.
     *
     * @param parentEdit enclosing container edit
     * @param childEdits direct child edits of {@code parentEdit}
     * @param parentDepth traversal depth of {@code parentEdit}
     * @param maxDepth maximum allowed traversal depth
     * @param maxChildren maximum children scanned per container before marking truncated
     * @param maxNodes maximum total nodes scanned before marking incomplete
     * @param visitedCopy mutable identity set pre-populated with ancestor nodes already visited
     * @param initialNodeCount node count already consumed by ancestors
     * @param inspector callback classifying each visited node
     * @return scan result identifying edits whose live post-state reads must be withheld
     */
    public static ScanResult scan(
            final Object parentEdit,
            final List<?> childEdits,
            final int parentDepth,
            final int maxDepth,
            final int maxChildren,
            final int maxNodes,
            final Set<Object> visitedCopy,
            final int initialNodeCount,
            final NodeInspector inspector) {
        Objects.requireNonNull(childEdits, "childEdits");
        Objects.requireNonNull(visitedCopy, "visitedCopy");
        Objects.requireNonNull(inspector, "inspector");
        final WriteFootprintScan scan = new WriteFootprintScan(
                parentEdit, maxDepth, maxChildren, maxNodes, visitedCopy, initialNodeCount, inspector);
        scan.scanChildren(childEdits, parentDepth);
        if (!scan.complete()) {
            return new ScanResult(true, Set.of());
        }
        final Set<Object> withheld = Collections.newSetFromMap(new IdentityHashMap<>());
        withheld.addAll(scan.selfWithheldEntries());
        for (final WriteFootprintScan.Writer writer : scan.writers()) {
            final Integer visitOrdinal = scan.writerVisitOrdinal(writer.edit());
            final boolean laterUnknownNode = scan.hasUnknownNodeAfter(visitOrdinal);
            final boolean sameTargetConflict = scan.lastWriter(writer.target()) != writer.edit();
            final boolean crossLevelConflict = scan.hasLaterCrossLevelWriter(writer.target(), visitOrdinal);
            if (laterUnknownNode || sameTargetConflict || crossLevelConflict) {
                withheld.add(writer.edit());
            }
        }
        return new ScanResult(false, withheld);
    }

    private static final class WriteFootprintScan {
        private final int maxDepth;
        private final int maxChildren;
        private final int maxNodes;
        private final NodeInspector inspector;
        private final Set<Object> visited;
        private final Map<LiveTargetKey, Object> lastWriters = new HashMap<>();
        private final IdentityHashMap<Object, Integer> maxIdentityWriterOrdinal = new IdentityHashMap<>();
        private final IdentityHashMap<Object, Integer> maxCompositeWriterOrdinalByOwner = new IdentityHashMap<>();
        private final List<Writer> writers = new ArrayList<>();
        private final List<Object> selfWithheldEntries = new ArrayList<>();
        private final IdentityHashMap<Object, Integer> writerVisitOrdinals = new IdentityHashMap<>();
        private int maxUnknownVisitOrdinal = -1;
        private int visits;
        private int nodes;
        private boolean complete = true;

        private WriteFootprintScan(
                final Object rootEdit,
                final int maxDepth,
                final int maxChildren,
                final int maxNodes,
                final Set<Object> visited,
                final int initialNodeCount,
                final NodeInspector inspector) {
            this.maxDepth = maxDepth;
            this.maxChildren = maxChildren;
            this.maxNodes = maxNodes;
            this.inspector = inspector;
            this.visited = visited;
            if (rootEdit != null) {
                this.visited.add(rootEdit);
            }
            this.nodes = initialNodeCount;
        }

        private void scanChildren(final List<?> children, final int parentDepth) {
            final int total = children.size();
            final int limit = Math.min(total, maxChildren);
            if (total > limit) {
                complete = false;
            }
            for (int index = 0; index < limit; index++) {
                final Object child = children.get(index);
                if (child == null) {
                    complete = false;
                    continue;
                }
                scanNode(child, parentDepth + 1);
            }
        }

        private void scanNode(final Object edit, final int depth) {
            if (!enter(edit, depth)) {
                return;
            }
            final int visitOrdinal = visits++;

            try {
                final EntryTargetCollector collector = new EntryTargetCollector(edit, visitOrdinal);
                final NodeStep step = inspector.inspect(edit, collector);
                if (step instanceof NodeStep.Children children) {
                    scanChildren(children.children(), depth);
                    return;
                }
                if (step instanceof NodeStep.Delegate delegate) {
                    scanNode(delegate.target(), depth + 1);
                    return;
                }
                if (step == NodeStep.Leaf.NON_CONTEXTUAL) {
                    return;
                }
                if (step == NodeStep.Leaf.CONTEXTUAL_EXTRACTED) {
                    writerVisitOrdinals.put(edit, visitOrdinal);
                    if (!collector.recordedAny()) {
                        selfWithheldEntries.add(edit);
                        recordUnknown(visitOrdinal);
                    }
                    return;
                }
                if (step == NodeStep.Leaf.CONTEXTUAL_UNRESOLVABLE) {
                    writerVisitOrdinals.put(edit, visitOrdinal);
                    selfWithheldEntries.add(edit);
                    recordUnknown(visitOrdinal);
                    return;
                }
                recordUnknown(visitOrdinal);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                complete = false;
            }
        }

        private boolean enter(final Object node, final int depth) {
            if (node == null || depth > maxDepth || nodes >= maxNodes || !visited.add(node)) {
                complete = false;
                return false;
            }
            nodes++;
            return true;
        }

        private void recordUnknown(final int visitOrdinal) {
            maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
        }

        private void recordTarget(final Object edit, final int visitOrdinal, final LiveTargetKey key) {
            writers.add(new Writer(edit, key));
            lastWriters.put(key, edit);
            if (key instanceof IdentityKey identityKey) {
                maxIdentityWriterOrdinal.merge(identityKey.target(), visitOrdinal, Math::max);
            } else if (key instanceof CompositeKey compositeKey) {
                maxCompositeWriterOrdinalByOwner.merge(compositeKey.owner(), visitOrdinal, Math::max);
            }
        }

        private boolean complete() {
            return complete;
        }

        private List<Writer> writers() {
            return writers;
        }

        private List<Object> selfWithheldEntries() {
            return selfWithheldEntries;
        }

        private Integer writerVisitOrdinal(final Object edit) {
            return writerVisitOrdinals.get(edit);
        }

        private boolean hasUnknownNodeAfter(final Integer ordinal) {
            return ordinal != null && maxUnknownVisitOrdinal > ordinal;
        }

        private Object lastWriter(final LiveTargetKey key) {
            return lastWriters.get(key);
        }

        private boolean hasLaterCrossLevelWriter(final LiveTargetKey key, final Integer ordinal) {
            if (ordinal == null) {
                return false;
            }
            if (key instanceof CompositeKey compositeKey) {
                final Integer laterWholeOwner = maxIdentityWriterOrdinal.get(compositeKey.owner());
                return laterWholeOwner != null && laterWholeOwner > ordinal;
            }
            if (key instanceof IdentityKey identityKey) {
                final Integer laterSubEntry = maxCompositeWriterOrdinalByOwner.get(identityKey.target());
                return laterSubEntry != null && laterSubEntry > ordinal;
            }
            return false;
        }

        private final class EntryTargetCollector implements TargetCollector {
            private final Object edit;
            private final int visitOrdinal;
            private boolean recordedAny;

            private EntryTargetCollector(final Object edit, final int visitOrdinal) {
                this.edit = edit;
                this.visitOrdinal = visitOrdinal;
            }

            @Override
            public void recordIdentity(final Object target) {
                if (target != null) {
                    recordTarget(edit, visitOrdinal, new IdentityKey(target));
                    recordedAny = true;
                }
            }

            @Override
            public void recordComposite(final Object owner, final Object subKey) {
                if (owner != null && subKey != null) {
                    recordTarget(edit, visitOrdinal, new CompositeKey(owner, subKey));
                    recordedAny = true;
                }
            }

            @Override
            public void recordTableCell(final Object table, final int row, final int col) {
                if (table != null) {
                    recordTarget(edit, visitOrdinal, new TableCellKey(table, row, col));
                    recordedAny = true;
                }
            }

            @Override
            public void recordValue(final String namespace, final Object key) {
                if (namespace != null && key != null) {
                    recordTarget(edit, visitOrdinal, new ValueKey(namespace, key));
                    recordedAny = true;
                }
            }

            private boolean recordedAny() {
                return recordedAny;
            }
        }

        private record Writer(Object edit, LiveTargetKey target) {}
    }

    private sealed interface LiveTargetKey permits IdentityKey, CompositeKey, TableCellKey, ValueKey {}

    private static final class IdentityKey implements LiveTargetKey {
        private final Object target;

        private IdentityKey(final Object target) {
            this.target = target;
        }

        private Object target() {
            return target;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other || (other instanceof IdentityKey that && this.target == that.target);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(target);
        }
    }

    private static final class CompositeKey implements LiveTargetKey {
        private final Object owner;
        private final Object subKey;

        private CompositeKey(final Object owner, final Object subKey) {
            this.owner = owner;
            this.subKey = subKey;
        }

        private Object owner() {
            return owner;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof CompositeKey that
                            && this.owner == that.owner
                            && Objects.equals(this.subKey, that.subKey));
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(owner) + Objects.hashCode(subKey);
        }
    }

    private static final class TableCellKey implements LiveTargetKey {
        private final Object table;
        private final int row;
        private final int col;

        private TableCellKey(final Object table, final int row, final int col) {
            this.table = table;
            this.row = row;
            this.col = col;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof TableCellKey that
                            && this.table == that.table
                            && this.row == that.row
                            && this.col == that.col);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(table) + row) + col;
        }
    }

    private static final class ValueKey implements LiveTargetKey {
        private final String namespace;
        private final Object key;

        private ValueKey(final String namespace, final Object key) {
            this.namespace = namespace;
            this.key = key;
        }

        @Override
        public boolean equals(final Object other) {
            return this == other
                    || (other instanceof ValueKey that
                            && this.namespace.equals(that.namespace)
                            && Objects.equals(this.key, that.key));
        }

        @Override
        public int hashCode() {
            return 31 * namespace.hashCode() + Objects.hashCode(key);
        }
    }
}
