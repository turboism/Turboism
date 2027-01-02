package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Memoizes the recursive native decode for settled entries whose projected inputs did not
 * change.
 *
 * <p>The host can rename an entry in place, so every projection still re-reads each entry's
 * label and significance flag; only the decode is reused. A memo is therefore keyed by the
 * exact native entry plus the three inputs that can change its projection: the host label, the
 * significance flag and the entry's immutable metadata values, which a registration in
 * {@link EditorHistoryMetadataRegistry} replaces.</p>
 *
 * <p>A decode reads the entry's own recorded undo/redo data and the ids and display names of
 * the targets it names, never the model state at the cursor, so appending an entry or moving the
 * cursor cannot change an entry the cursor already passed. Those settled entries keep their
 * memo; the undo tip and the redo tail do not, because the host coalesces the tip in place (a
 * {@code ListUndo} or group keeps growing while the edit is open, which the group-count recheck
 * below cannot see) and rewrites the tail on the next edit. Excluding the tail also covers the
 * host filling in a {@code SimpleUndo}'s post state when that entry is undone. A settled row may
 * still name a target by the display name the host had when it was projected, which is the same
 * freeze a commit-time observed detail already has.</p>
 *
 * <p>Every memo is dropped when the generation, resolver, document or manager changes, and a
 * memo the current projection did not read is pruned, so an entry the host dropped (a truncated
 * redo tail) does not linger. The caller still re-checks group growth through
 * {@code observedUsable}.</p>
 *
 * <p>Only decoded details are retained; they hold bounded scalars, never native objects. The
 * native keys are weakly held so an entry the host released is never kept alive here. The memo
 * is read and written only by one projection, which the provider always runs on the editor
 * dispatch thread, so it needs no lock of its own.</p>
 */
final class HistoryDecodedDetailMemo {
    private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
    private final Map<EntryKey, MemoizedDetail> details = new HashMap<>();
    private WeakReference<Object> document = new WeakReference<>(null);
    private WeakReference<Object> manager = new WeakReference<>(null);
    private VerifiedMemberResolver resolver;
    private long generation = Long.MIN_VALUE;
    private long projection;

    void enterHistory(
            final long generation, final VerifiedMemberResolver resolver, final Object document, final Object manager) {
        projection++;
        if (this.generation == generation
                && this.resolver == resolver
                && this.document.get() == document
                && this.manager.get() == manager) {
            return;
        }
        details.clear();
        this.generation = generation;
        this.resolver = resolver;
        this.document = new WeakReference<>(document);
        this.manager = new WeakReference<>(manager);
    }

    /** Returns the memoized detail, or {@code null} when this entry has to be decoded again. */
    MemoizedDetail detailFor(
            final Object entry,
            final String label,
            final boolean significant,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata) {
        removeCollected();
        final EntryKey key = new EntryKey(entry, collected);
        final MemoizedDetail memo = details.get(key);
        if (memo == null) return null;
        if (!memo.label().equals(label)
                || memo.significant() != significant
                || !memo.metadata().equals(metadata)) {
            details.remove(key);
            return null;
        }
        memo.seen = projection;
        return memo;
    }

    void remember(
            final Object entry,
            final String label,
            final boolean significant,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata,
            final HistoryEntryDetail detail,
            final OptionalInt observedNativeGroupCount) {
        removeCollected();
        details.put(
                new EntryKey(entry, collected),
                new MemoizedDetail(label, significant, metadata, detail, observedNativeGroupCount, projection));
    }

    void touch(final Object entry) {
        final MemoizedDetail memo = details.get(new EntryKey(entry, null));
        if (memo != null) {
            memo.seen = projection;
        }
    }

    /** Drops every memo this projection did not read, including a truncated redo tail. */
    void finishProjection() {
        removeCollected();
        final Iterator<MemoizedDetail> memos = details.values().iterator();
        while (memos.hasNext()) {
            if (memos.next().seen != projection) memos.remove();
        }
    }

    int size() {
        removeCollected();
        return details.size();
    }

    private void removeCollected() {
        for (Object expired; (expired = collected.poll()) != null; ) {
            details.remove(expired);
        }
    }

    /**
     * Identifies one native entry by reference identity. A {@link java.util.WeakHashMap} is
     * deliberately not used: host objects may override {@code equals}/{@code hashCode}, while a
     * memo must belong to the exact instance.
     */
    private static final class EntryKey extends WeakReference<Object> {
        private final int identityHash;

        private EntryKey(final Object entry, final ReferenceQueue<Object> queue) {
            super(entry, queue);
            identityHash = System.identityHashCode(entry);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) return true;
            final Object entry = get();
            return entry != null && other instanceof EntryKey key && entry == key.get();
        }
    }

    /** One memoized decode, stamped with the projection that last read it. */
    static final class MemoizedDetail {
        private final String label;
        private final boolean significant;
        private final EditorHistoryMetadataRegistry.EntryMetadata metadata;
        private final HistoryEntryDetail detail;
        private final OptionalInt observedNativeGroupCount;
        private long seen;

        private MemoizedDetail(
                final String label,
                final boolean significant,
                final EditorHistoryMetadataRegistry.EntryMetadata metadata,
                final HistoryEntryDetail detail,
                final OptionalInt observedNativeGroupCount,
                final long seen) {
            this.label = Objects.requireNonNull(label, "label");
            this.significant = significant;
            this.metadata = Objects.requireNonNull(metadata, "metadata");
            this.detail = Objects.requireNonNull(detail, "detail");
            this.observedNativeGroupCount =
                    Objects.requireNonNull(observedNativeGroupCount, "observedNativeGroupCount");
            this.seen = seen;
        }

        private String label() {
            return label;
        }

        private boolean significant() {
            return significant;
        }

        private EditorHistoryMetadataRegistry.EntryMetadata metadata() {
            return metadata;
        }

        HistoryEntryDetail detail() {
            return detail;
        }

        OptionalInt observedNativeGroupCount() {
            return observedNativeGroupCount;
        }
    }
}
