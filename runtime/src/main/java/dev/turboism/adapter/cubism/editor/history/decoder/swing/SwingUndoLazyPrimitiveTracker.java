package dev.turboism.adapter.cubism.editor.history.decoder.swing;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

/**
 * Weak identity tracker recording Swing {@code UndoableEdit} instances that have completed
 * {@code undo()} and populated their lazy primitive after-state fields, without strongly retaining
 * host edit instances.
 */
public final class SwingUndoLazyPrimitiveTracker {

    private static final Object LOCK = new Object();
    private static final ReferenceQueue<Object> COLLECTED_EDITS = new ReferenceQueue<>();
    private static final Set<IdentityWeakKey> POPULATED_EDITS = new HashSet<>();

    private SwingUndoLazyPrimitiveTracker() {}

    /**
     * Weakly records that {@code edit} has completed {@code undo()} and populated its lazy
     * primitive after-state fields, without strongly retaining {@code edit}.
     *
     * @param edit host {@code UndoableEdit} instance whose lazy primitive after-state is populated
     */
    public static void markPopulated(final Object edit) {
        if (edit == null) {
            return;
        }
        synchronized (LOCK) {
            pruneCollectedLocked();
            final IdentityWeakKey lookup = new IdentityWeakKey(edit);
            if (!POPULATED_EDITS.contains(lookup)) {
                POPULATED_EDITS.add(new IdentityWeakKey(edit, COLLECTED_EDITS));
            }
        }
    }

    /**
     * Reports whether {@code edit} was previously recorded as having populated its lazy primitive
     * after-state fields, without retaining a strong reference.
     *
     * @param edit host {@code UndoableEdit} instance to query
     * @return {@code true} if {@code edit} was recorded as populated
     */
    public static boolean wasPopulated(final Object edit) {
        if (edit == null) {
            return false;
        }
        synchronized (LOCK) {
            pruneCollectedLocked();
            return POPULATED_EDITS.contains(new IdentityWeakKey(edit));
        }
    }

    /** Clears all weakly recorded lazy-primitive after-state markers. */
    public static void clear() {
        synchronized (LOCK) {
            POPULATED_EDITS.clear();
            while (COLLECTED_EDITS.poll() != null) {
                // Drain stale reference notifications after reset.
            }
        }
    }

    private static void pruneCollectedLocked() {
        for (Object expired; (expired = COLLECTED_EDITS.poll()) != null; ) {
            POPULATED_EDITS.remove(expired);
        }
    }

    private static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakKey(final Object referent) {
            super(referent);
            this.identityHash = System.identityHashCode(referent);
        }

        private IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object referent = get();
            return referent != null && other instanceof IdentityWeakKey key && referent == key.get();
        }
    }
}
