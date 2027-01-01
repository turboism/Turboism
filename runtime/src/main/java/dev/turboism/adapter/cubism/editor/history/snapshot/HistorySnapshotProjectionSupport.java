package dev.turboism.adapter.cubism.editor.history.snapshot;

import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Leaf primary-snapshot cache, settled-prefix bookkeeping, and move-result factories for
 * {@code EditorHistorySnapshotProvider}.
 */
public final class HistorySnapshotProjectionSupport {

    private HistorySnapshotProjectionSupport() {}

    /**
     * Active native document and undo manager binding pair.
     *
     * @param document active native document object
     * @param manager active native undo manager object
     */
    public record Binding(Object document, Object manager) {
        /**
         * Validates non-null binding members.
         *
         * @param document active native document object
         * @param manager active native undo manager object
         */
        public Binding {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(manager, "manager");
        }
    }

    /**
     * Captured settled-prefix state for reusing previously projected entries below the undo tip.
     *
     * @param previousSnapshot previous primary snapshot, or {@code null}
     * @param previousNativeEntries weak references to previous native entries
     * @param settledPrefixLimit exclusive upper bound of reusable settled entries
     */
    public record SettledPrefixState(
            HistorySnapshot previousSnapshot,
            List<WeakReference<Object>> previousNativeEntries,
            int settledPrefixLimit) {}

    /**
     * Creates a {@link HistoryMoveResult.Outcome#NO_CHANGE} result with an unavailable snapshot.
     *
     * @param diagnosticId diagnostic identifier
     * @return no-change move result
     */
    public static HistoryMoveResult noMove(final String diagnosticId) {
        return new HistoryMoveResult(
                HistoryMoveResult.Outcome.NO_CHANGE, HistorySnapshot.unavailable(), Optional.of(diagnosticId));
    }

    /**
     * Creates a {@link HistoryMoveResult.Outcome#REJECTED_STALE} result for a stale binding.
     *
     * @return stale-binding move result
     */
    public static HistoryMoveResult staleBindingMove() {
        return new HistoryMoveResult(
                HistoryMoveResult.Outcome.REJECTED_STALE,
                HistorySnapshot.unavailable(),
                Optional.of("history.move.binding-stale"));
    }

    /**
     * Creates a {@link HistoryMoveResult.Outcome#FAILED_UNKNOWN_POSITION} result.
     *
     * @return failed-unknown-position move result
     */
    public static HistoryMoveResult failedUnknownPositionMove() {
        return new HistoryMoveResult(
                HistoryMoveResult.Outcome.FAILED_UNKNOWN_POSITION,
                HistorySnapshot.unavailable(),
                Optional.of("history.move.failed-unknown-position"));
    }

    /**
     * Thread-safe O(1) cache and monotonic revision tracker for the primary document's
     * {@link HistorySnapshot}.
     */
    public static final class PrimarySnapshotCache {

        private final Object revisionLock = new Object();
        private long revisionGeneration = -1;
        private long revision;
        private HistorySnapshot lastSnapshot;
        private volatile boolean primaryDirty = true;
        private long primaryMetadataEpoch = -1;
        private WeakReference<Object> primaryResolver = new WeakReference<>(null);
        private WeakReference<Object> primaryDocument = new WeakReference<>(null);
        private WeakReference<Object> primaryManager = new WeakReference<>(null);
        private WeakReference<Object> primaryTip = new WeakReference<>(null);
        private String primaryTipLabel;
        private OptionalInt primaryTipGroupCount = OptionalInt.empty();
        private List<WeakReference<Object>> primaryNativeEntries = List.of();

        /** Creates a new empty primary snapshot cache. */
        public PrimarySnapshotCache() {}

        /** Marks the cached primary snapshot dirty so the next read re-projects. */
        public void markDirty() {
            primaryDirty = true;
        }

        /**
         * Returns the cached primary snapshot when no observable host metadata has changed.
         *
         * @param generation active generation supplier
         * @param currentGeneration expected generation
         * @param currentMetadataEpoch current metadata epoch
         * @param currentResolver current verified resolver
         * @param document active document
         * @param manager active manager
         * @param entryCount current entry count
         * @param position current cursor position
         * @param canUndo current undo availability
         * @param canRedo current redo availability
         * @param tip current tip native entry, or {@code null}
         * @param tipLabelReader reads the live tip presentation name
         * @param groupCountReader reads the live group entry count for a tip group
         * @return cached snapshot, or {@code null} when re-projection is required
         */
        public HistorySnapshot cleanIfUnchanged(
                final LongSupplier generation,
                final long currentGeneration,
                final long currentMetadataEpoch,
                final Object currentResolver,
                final Object document,
                final Object manager,
                final int entryCount,
                final int position,
                final boolean canUndo,
                final boolean canRedo,
                final Object tip,
                final Function<Object, Object> tipLabelReader,
                final Function<Object, OptionalInt> groupCountReader) {
            if (primaryDirty) {
                return null;
            }
            final HistorySnapshot candidate;
            final String cachedTipLabel;
            final OptionalInt cachedTipGroupCount;
            synchronized (revisionLock) {
                candidate = lastSnapshot;
                if (primaryDirty
                        || candidate == null
                        || revisionGeneration != currentGeneration
                        || primaryMetadataEpoch != currentMetadataEpoch
                        || primaryResolver.get() != currentResolver
                        || primaryDocument.get() != document
                        || primaryManager.get() != manager
                        || candidate.entries().size() != entryCount
                        || candidate.position() != position
                        || candidate.canUndo() != canUndo
                        || candidate.canRedo() != canRedo
                        || primaryTip.get() != tip) {
                    return null;
                }
                cachedTipLabel = primaryTipLabel;
                cachedTipGroupCount = primaryTipGroupCount;
            }
            if (tip != null) {
                final Object rawLabel = tipLabelReader.apply(tip);
                if (!(rawLabel instanceof String text) || !Objects.equals(text, cachedTipLabel)) {
                    return null;
                }
                final HistoryEntry cachedTipEntry = candidate.entries().get(position - 1);
                if (cachedTipEntry.detail().group().isPresent()) {
                    if (cachedTipEntry.detail().group().orElseThrow().truncated()) {
                        return null;
                    }
                    final OptionalInt liveCount = groupCountReader.apply(tip);
                    if (liveCount.isPresent()
                            && cachedTipGroupCount.isPresent()
                            && liveCount.getAsInt() != cachedTipGroupCount.getAsInt()) {
                        return null;
                    }
                }
            }
            if (generation.getAsLong() != currentGeneration) {
                return null;
            }
            return candidate;
        }

        /**
         * Captures reusable settled-prefix state for the current projection.
         *
         * @param expectedGeneration expected generation
         * @param currentMetadataEpoch current metadata epoch
         * @param resolver active resolver
         * @param document active document
         * @param manager active manager
         * @param position current cursor position
         * @return settled prefix state
         */
        public SettledPrefixState settledPrefixState(
                final long expectedGeneration,
                final long currentMetadataEpoch,
                final Object resolver,
                final Object document,
                final Object manager,
                final int position) {
            final HistorySnapshot previousSnapshot;
            final List<WeakReference<Object>> previousNativeEntries;
            final boolean canReuseSettledPrefix;
            synchronized (revisionLock) {
                previousSnapshot = lastSnapshot;
                previousNativeEntries = primaryNativeEntries;
                canReuseSettledPrefix = previousSnapshot != null
                        && revisionGeneration == expectedGeneration
                        && primaryMetadataEpoch == currentMetadataEpoch
                        && primaryResolver.get() == resolver
                        && primaryDocument.get() == document
                        && primaryManager.get() == manager;
            }
            final int settledPrefixLimit = canReuseSettledPrefix
                    ? Math.max(
                            0,
                            Math.min(
                                    Math.min(previousSnapshot.position() - 1, position - 1),
                                    Math.min(previousSnapshot.entries().size(), previousNativeEntries.size())))
                    : 0;
            return new SettledPrefixState(previousSnapshot, previousNativeEntries, settledPrefixLimit);
        }

        /**
         * Publishes a newly projected snapshot, reusing the previous revision when semantically equal.
         *
         * @param currentGeneration active generation
         * @param currentMetadataEpoch active metadata epoch
         * @param currentResolver active resolver
         * @param document active document
         * @param manager active manager
         * @param tip active tip entry, or {@code null}
         * @param tipLabel active tip label, or {@code null}
         * @param tipGroupCount active tip group count
         * @param nativeEntryRefs weak references to native entries
         * @param position current cursor position
         * @param entries projected entries
         * @param canUndo whether undo is available
         * @param canRedo whether redo is available
         * @param documentId document binding ID
         * @param managerId manager binding ID
         * @param entriesComparator semantic equality predicate for entry lists
         * @return published snapshot
         */
        public HistorySnapshot snapshotFor(
                final long currentGeneration,
                final long currentMetadataEpoch,
                final Object currentResolver,
                final Object document,
                final Object manager,
                final Object tip,
                final String tipLabel,
                final OptionalInt tipGroupCount,
                final List<WeakReference<Object>> nativeEntryRefs,
                final int position,
                final List<HistoryEntry> entries,
                final boolean canUndo,
                final boolean canRedo,
                final String documentId,
                final String managerId,
                final BiPredicate<List<HistoryEntry>, List<HistoryEntry>> entriesComparator) {
            synchronized (revisionLock) {
                if (revisionGeneration != currentGeneration) {
                    revisionGeneration = currentGeneration;
                    revision = 0;
                    lastSnapshot = null;
                }
                final HistorySnapshot previous = lastSnapshot;
                if (previous != null
                        && previous.position() == position
                        && previous.canUndo() == canUndo
                        && previous.canRedo() == canRedo
                        && previous.documentBindingId().equals(documentId)
                        && previous.managerBindingId().equals(managerId)
                        && entriesComparator.test(previous.entries(), entries)) {
                    recordPrimaryCacheLocked(
                            currentMetadataEpoch,
                            currentResolver,
                            document,
                            manager,
                            tip,
                            tipLabel,
                            tipGroupCount,
                            nativeEntryRefs);
                    return previous;
                }
                lastSnapshot = new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE,
                        currentGeneration,
                        ++revision,
                        position,
                        entries,
                        canUndo,
                        canRedo,
                        documentId,
                        managerId);
                recordPrimaryCacheLocked(
                        currentMetadataEpoch,
                        currentResolver,
                        document,
                        manager,
                        tip,
                        tipLabel,
                        tipGroupCount,
                        nativeEntryRefs);
                return lastSnapshot;
            }
        }

        private void recordPrimaryCacheLocked(
                final long metadataEpoch,
                final Object currentResolver,
                final Object document,
                final Object manager,
                final Object tip,
                final String tipLabel,
                final OptionalInt tipGroupCount,
                final List<WeakReference<Object>> nativeEntryRefs) {
            this.primaryMetadataEpoch = metadataEpoch;
            this.primaryResolver = new WeakReference<>(currentResolver);
            this.primaryDocument = new WeakReference<>(document);
            this.primaryManager = new WeakReference<>(manager);
            this.primaryTip = new WeakReference<>(tip);
            this.primaryTipLabel = tipLabel;
            this.primaryTipGroupCount = tipGroupCount;
            this.primaryNativeEntries = nativeEntryRefs;
            this.primaryDirty = false;
        }
    }
}
