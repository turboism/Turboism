package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.undo.UndoableEdit;

/** Stateless Swing, merge, detail-freshness, and EDT helpers for {@link EditorHistorySnapshotProvider}. */
final class EditorHistorySnapshotSupport {
    private static final int INSIGNIFICANT_PRUNE_MIN_POSITION = 2;
    private static final int MAX_GROUP_DEPTH = 4;
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private EditorHistorySnapshotSupport() {}

    /**
     * Reports whether {@code detail} or any descendant in its bounded {@link HistoryGroup} subtree
     * carries {@code history.detail.post-state-unavailable}, meaning a later {@code undo()} can
     * still populate missing redo post-state.
     */
    static boolean containsPendingPostState(final HistoryEntryDetail detail) {
        if (detail == null) {
            return false;
        }
        if (detail.degradationCode().filter(POST_STATE_UNAVAILABLE::equals).isPresent()) {
            return true;
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isEmpty()) {
            return false;
        }
        for (final HistoryEntryDetail child : group.orElseThrow().children()) {
            if (containsPendingPostState(child)) {
                return true;
            }
        }
        return false;
    }

    static boolean canReuseSettledEntry(
            final HistorySnapshot previousSnapshot,
            final List<java.lang.ref.WeakReference<Object>> previousNativeEntries,
            final int settledPrefixLimit,
            final int index,
            final Object entry) {
        return index < settledPrefixLimit
                && previousNativeEntries.get(index).get() == entry
                && !containsPendingPostState(
                        previousSnapshot.entries().get(index).detail());
    }

    static boolean isVerifiedInterfaceManager(final Object manager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS)
                || !swingResolver.authorizesFeature(
                        EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        EditorSwingHistorySliceLoader.MANAGER_INTERFACE_READ_ALIASES)) {
            return false;
        }
        try {
            return EditorHistoryCallSiteHelper.withHandles(
                    swingResolver,
                    h -> h.editorSwingHistoryManagerInterfaceClass().isInstance(manager));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean isVerifiedLegacyManager(final Object manager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                Set.of(
                        EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS))) {
            return false;
        }
        try {
            return EditorHistoryCallSiteHelper.withHandles(
                    swingResolver, h -> h.editorSwingHistoryManagerClass().isInstance(manager));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean swingObservedUsable(
            final VerifiedMemberResolver swingResolver,
            final Object edit,
            final SwingUndoDecoderRegistry.SwingDecodeResult cached,
            final boolean settled) {
        return swingObservedUsable(swingResolver, edit, cached, settled, false);
    }

    static boolean swingObservedUsable(
            final VerifiedMemberResolver swingResolver,
            final Object edit,
            final SwingUndoDecoderRegistry.SwingDecodeResult cached,
            final boolean settled,
            final boolean undoObservedSinceCache) {
        if (cached.detail()
                .degradationCode()
                .filter("history.swing.decoder-failed"::equals)
                .isPresent()) {
            return false;
        }
        if (cached.lazyPostStatePending()) {
            if (undoObservedSinceCache) {
                return false;
            }
            if (edit instanceof UndoableEdit undoable) {
                try {
                    if (isPendingBeforeOnly(cached) ? undoable.canUndo() : undoable.canRedo()) {
                        return false;
                    }
                } catch (RuntimeException unavailable) {
                    // Fail closed: keep cached state when host canUndo()/canRedo() throws.
                }
            }
        }
        final Optional<HistoryGroup> group = cached.detail().group();
        if (group.isPresent()) {
            if (settled) {
                return true;
            }
            try {
                if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                        && EditorHistoryCallSiteHelper.withHandles(
                                swingResolver,
                                h -> h.editorSwingHistoryManagerClass().isExactInstance(edit))
                        && swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS)) {
                    final Object rawList = EditorHistoryCallSiteHelper.withHandles(
                            swingResolver,
                            h -> h.editorSwingHistoryManagerEdits().invoke(edit));
                    if (rawList instanceof List<?> childEdits) {
                        return childEdits.size() <= group.orElseThrow().observedChildCount();
                    }
                    return true;
                }
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS)) {
                    return true;
                }
                final Object rawList = EditorHistoryCallSiteHelper.withHandles(
                        swingResolver,
                        h -> h.editorSwingHistoryCompoundEditChildren().read(edit));
                if (!(rawList instanceof List<?> childEdits)) {
                    return true;
                }
                return childEdits.size() <= group.orElseThrow().observedChildCount();
            } catch (RuntimeException unavailable) {
                return true;
            }
        }
        try {
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    && EditorHistoryCallSiteHelper.withHandles(
                            swingResolver,
                            h -> h.editorSwingHistoryManagerClass().isExactInstance(edit))) {
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS)) {
                    return true;
                }
                final Object rawList = EditorHistoryCallSiteHelper.withHandles(
                        swingResolver, h -> h.editorSwingHistoryManagerEdits().invoke(edit));
                if (rawList instanceof List<?> childEdits) {
                    return childEdits.isEmpty();
                }
                return true;
            }
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS)
                    && EditorHistoryCallSiteHelper.withHandles(
                            swingResolver,
                            h -> h.editorSwingHistoryCompoundEditClass().isExactInstance(edit))) {
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS)) {
                    return true;
                }
                final Object rawList = EditorHistoryCallSiteHelper.withHandles(
                        swingResolver,
                        h -> h.editorSwingHistoryCompoundEditChildren().read(edit));
                if (rawList instanceof List<?> childEdits) {
                    return childEdits.isEmpty();
                }
                return true;
            }
            return true;
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private static boolean isPendingBeforeOnly(final SwingUndoDecoderRegistry.SwingDecodeResult cached) {
        return isPendingBeforeOnly(cached.detail(), 0);
    }

    private static boolean isPendingBeforeOnly(final HistoryEntryDetail detail, final int depth) {
        if (detail == null || depth > MAX_GROUP_DEPTH) {
            return false;
        }
        final List<HistoryChange> changes = detail.changes();
        if (changes.size() == 1) {
            final HistoryChange change = changes.get(0);
            if (change.operation() == HistoryChange.Operation.SET) {
                if (change.before().isEmpty() && change.after().isPresent()) {
                    return true;
                }
                if (change.before().isPresent() && change.after().isEmpty()) {
                    return false;
                }
            }
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isEmpty()) {
            return false;
        }
        boolean anyPendingBefore = false;
        for (final HistoryEntryDetail child : group.orElseThrow().children()) {
            if (child.detailLevel() == HistoryAction.DetailLevel.FULL) {
                continue;
            }
            if (containsPendingAfterOnly(child, depth + 1)) {
                return false;
            }
            if (isPendingBeforeOnly(child, depth + 1)) {
                anyPendingBefore = true;
            }
        }
        return anyPendingBefore;
    }

    private static boolean containsPendingAfterOnly(final HistoryEntryDetail detail, final int depth) {
        if (detail == null || depth > MAX_GROUP_DEPTH) {
            return false;
        }
        final List<HistoryChange> changes = detail.changes();
        if (changes.size() == 1) {
            final HistoryChange change = changes.get(0);
            if (change.operation() == HistoryChange.Operation.SET
                    && change.before().isPresent()
                    && change.after().isEmpty()) {
                return true;
            }
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isEmpty()) {
            return false;
        }
        for (final HistoryEntryDetail child : group.orElseThrow().children()) {
            if (child.detailLevel() == HistoryAction.DetailLevel.FULL) {
                continue;
            }
            if (containsPendingAfterOnly(child, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    static boolean readSwingGroupActive(final Object swingUndoManager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS)) {
            return false;
        }
        try {
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    && !EditorHistoryCallSiteHelper.withHandles(
                            swingResolver,
                            h -> h.editorSwingHistoryManagerClass().isInstance(swingUndoManager))) {
                return false;
            }
            return flag(EditorHistoryCallSiteHelper.withHandles(
                    swingResolver, h -> h.editorSwingHistoryManagerGroupActive().read(swingUndoManager)));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static int resolveSwingPosition(
            final List<?> rawEdits,
            final int entryCount,
            final boolean canUndo,
            final boolean canRedo,
            final boolean groupActive) {
        if (entryCount == 0 || (!canUndo && !groupActive)) {
            return 0;
        }
        if (!canRedo && !groupActive) {
            return entryCount;
        }
        int position = 0;
        for (final Object edit : rawEdits) {
            if (edit == null) {
                continue;
            }
            if (edit instanceof javax.swing.undo.UndoableEdit swingEdit && swingEdit.canUndo()) {
                position++;
            } else {
                break;
            }
        }
        return Math.min(position, entryCount);
    }

    static <T> boolean replaceEntriesWithGroup(
            final VerifiedMemberResolver activeResolver,
            final Object manager,
            final List<T> entries,
            final Object group,
            final int start,
            final int position) {
        final List<T> mergedEntries = new ArrayList<>(entries.subList(start, position));
        try {
            for (int index = position - 1; index >= start; index--) {
                entries.remove(index);
            }
            setManagerPosition(activeResolver, manager, start);
            final Object accepted = EditorHistoryCallSiteHelper.withHandles(
                    activeResolver, h -> h.editorHistoryManagerAddEdit().invoke(manager, group));
            final int afterPosition = number(EditorHistoryCallSiteHelper.withHandles(
                    activeResolver, h -> h.editorHistoryManagerPosition().invoke(manager)));
            if (!Boolean.TRUE.equals(accepted) || afterPosition != start + 1) {
                restoreMergedEntries(activeResolver, manager, entries, mergedEntries, start, position);
                return false;
            }
            return true;
        } catch (RuntimeException failure) {
            restoreMergedEntries(activeResolver, manager, entries, mergedEntries, start, position);
            return false;
        }
    }

    /**
     * Resolves the first entry index added after {@code since}, compensating for native
     * {@code CUndoManager.addEdit} pruning trailing insignificant entries before a significant edit.
     */
    static int resolveMergeStart(
            final VerifiedMemberResolver activeResolver,
            final HistorySnapshot since,
            final List<?> entries,
            final int position) {
        final int recordedStart = since.position();
        if (recordedStart < INSIGNIFICANT_PRUNE_MIN_POSITION) {
            return recordedStart;
        }
        final int lastSignificantEnd = lastSignificantEnd(since);
        if (lastSignificantEnd >= recordedStart || lastSignificantEnd > position) {
            return recordedStart;
        }
        return containsSignificantEntry(activeResolver, entries, lastSignificantEnd, position)
                ? lastSignificantEnd
                : recordedStart;
    }

    private static int lastSignificantEnd(final HistorySnapshot snapshot) {
        final List<HistoryEntry> entries = snapshot.entries();
        final int bound = Math.min(snapshot.position(), entries.size());
        for (int index = bound - 1; index >= 0; index--) {
            if (entries.get(index).significant()) {
                return index + 1;
            }
        }
        return 0;
    }

    private static boolean containsSignificantEntry(
            final VerifiedMemberResolver activeResolver,
            final List<?> entries,
            final int startInclusive,
            final int endExclusive) {
        for (int index = startInclusive; index < endExclusive; index++) {
            final Object entry = entries.get(index);
            if (flag(EditorHistoryCallSiteHelper.withHandles(
                    activeResolver, h -> h.editorHistoryEntrySignificant().invoke(entry)))) {
                return true;
            }
        }
        return false;
    }

    private static void setManagerPosition(
            final VerifiedMemberResolver activeResolver, final Object manager, final int position) {
        EditorHistoryCallSiteHelper.withHandles(
                activeResolver, h -> h.editorHistoryManagerSetPosition().invoke(manager, Integer.valueOf(position)));
    }

    private static <T> void restoreMergedEntries(
            final VerifiedMemberResolver activeResolver,
            final Object manager,
            final List<T> entries,
            final List<T> mergedEntries,
            final int start,
            final int originalPosition) {
        try {
            for (int index = entries.size() - 1; index >= start; index--) {
                entries.remove(index);
            }
            for (int index = 0; index < mergedEntries.size(); index++) {
                entries.add(start + index, mergedEntries.get(index));
            }
            setManagerPosition(activeResolver, manager, originalPosition);
        } catch (RuntimeException ignored) {
            // Best-effort rollback of a failed grouping attempt; the host manager stays usable.
        }
    }

    static OptionalInt readGroupCountIfGroup(
            final VerifiedMemberResolver resolver, final Object entry, final HistoryEntryDetail detail) {
        if (detail == null || detail.group().isEmpty()) {
            return OptionalInt.empty();
        }
        return readGroupCount(resolver, entry);
    }

    static OptionalInt readGroupCount(final VerifiedMemberResolver resolver, final Object entry) {
        try {
            final Object rawCount = EditorHistoryCallSiteHelper.withHandles(
                    resolver, h -> h.editorHistorySemanticGroupCount().invoke(entry));
            if (rawCount instanceof Number count) {
                return OptionalInt.of(count.intValue());
            }
        } catch (RuntimeException unavailable) {
            // Fall through to empty when the group count selector is unavailable.
        }
        return OptionalInt.empty();
    }

    /**
     * Decides whether a commit-time observed detail still describes this entry.
     *
     * <p>A group may have been decoded while the host was still appending children. When the live
     * child count exceeds what the observed detail saw, the snapshot decodes again instead of
     * presenting a stale group as complete.</p>
     */
    static boolean observedUsable(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final Optional<HistoryEntryDetail> observed,
            final OptionalInt observedNativeGroupCount,
            final boolean settled) {
        if (observed.isEmpty()) return false;
        if (containsPendingPostState(observed.orElseThrow())) {
            return false;
        }
        final Optional<HistoryGroup> group = observed.orElseThrow().group();
        if (group.isEmpty()) return true;
        if (group.orElseThrow().truncated()) return false;
        if (settled) return true;
        try {
            final Object rawCount = EditorHistoryCallSiteHelper.withHandles(
                    resolver, h -> h.editorHistorySemanticGroupCount().invoke(entry));
            if (!(rawCount instanceof Number count)) return true;
            final int expectedCount =
                    observedNativeGroupCount.orElse(group.orElseThrow().observedChildCount());
            return count.intValue() <= expectedCount;
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    static SwingUndoDecoderRegistry.SwingDecodeResult resolveSwingDecode(
            final VerifiedMemberResolver swingResolver,
            final SwingUndoDecoderRegistry swingDecoders,
            final AtomicLong swingDecodeCount,
            final Object edit,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata,
            final boolean settled) {
        final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> cached = metadata.observedSwing();
        final boolean undoObservedSinceCache =
                metadata.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration();
        if (cached.isPresent()
                && swingObservedUsable(swingResolver, edit, cached.orElseThrow(), settled, undoObservedSinceCache)) {
            return cached.orElseThrow();
        }
        swingDecodeCount.incrementAndGet();
        final SwingUndoDecoderRegistry.SwingDecodeResult decoded =
                swingDecoders.decode(swingResolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        if (decoded.detail()
                .degradationCode()
                .filter("history.swing.decoder-failed"::equals)
                .isEmpty()) {
            EditorHistoryMetadataRegistry.cacheSwingDecode(edit, decoded);
            return EditorHistoryMetadataRegistry.observedSwing(edit).orElse(decoded);
        }
        return decoded;
    }

    static boolean entriesEqual(final List<HistoryEntry> left, final List<HistoryEntry> right) {
        if (left == right) {
            return true;
        }
        final int size = left.size();
        if (size != right.size()) {
            return false;
        }
        for (int index = 0; index < size; index++) {
            if (!Objects.equals(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }

    static int number(final Object value) {
        if (!(value instanceof Integer number)) throw new IllegalStateException("History position is invalid");
        return number;
    }

    static boolean flag(final Object value) {
        if (!(value instanceof Boolean flag)) throw new IllegalStateException("History flag is invalid");
        return flag;
    }

    static <T> T onEdt(final Callable<T> call) throws Exception {
        try {
            return EdtDispatch.callExact("editor history EDT operation", EdtDispatch.DEFAULT_ACCEPT_TIMEOUT, call);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof Exception exception) throw exception;
            // Callers catch Exception only; keep non-fatal Errors reachable behind the same
            // checked wrapper the pre-dispatch handoff produced.
            throw new java.lang.reflect.InvocationTargetException(failure);
        }
    }
}
