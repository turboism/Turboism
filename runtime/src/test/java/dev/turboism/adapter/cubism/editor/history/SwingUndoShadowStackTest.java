package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.ReferenceQueue;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.Test;

final class SwingUndoShadowStackTest {

    private static final class NamedEdit extends AbstractUndoableEdit {
        private final String name;
        private final boolean significant;
        private boolean alive = true;

        private NamedEdit(final String name) {
            this(name, true);
        }

        private NamedEdit(final String name, final boolean significant) {
            this.name = name;
            this.significant = significant;
        }

        @Override
        public boolean isSignificant() {
            return significant;
        }

        @Override
        public boolean canUndo() {
            return alive;
        }

        @Override
        public boolean canRedo() {
            return false;
        }

        @Override
        public void die() {
            alive = false;
            super.die();
        }

        @Override
        public String getUndoPresentationName() {
            return "Undo " + name;
        }

        @Override
        public String getRedoPresentationName() {
            return "Redo " + name;
        }
    }

    private static final class HostileEdit extends AbstractUndoableEdit {
        private final Throwable failure;

        private HostileEdit(final Throwable failure) {
            this.failure = failure;
        }

        private RuntimeException throwFailure() {
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure);
        }

        @Override
        public boolean canUndo() {
            throw throwFailure();
        }

        @Override
        public boolean canRedo() {
            throw throwFailure();
        }

        @Override
        public boolean isSignificant() {
            throw throwFailure();
        }

        @Override
        public String getUndoPresentationName() {
            throw throwFailure();
        }

        @Override
        public String getRedoPresentationName() {
            throw throwFailure();
        }
    }

    private static final class HostileUndoManager extends UndoManager {
        private final Throwable failure;

        private HostileUndoManager(final Throwable failure) {
            this.failure = failure;
        }

        private RuntimeException throwFailure() {
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(failure);
        }

        @Override
        public synchronized String getUndoPresentationName() {
            throw throwFailure();
        }

        @Override
        public synchronized String getRedoPresentationName() {
            throw throwFailure();
        }
    }

    @Test
    void identityWeakKeyComparesByIdentityAndStopsMatchingAfterClearOrGc() {
        final String first = new String("same-value");
        final String second = new String("same-value");
        final ReferenceQueue<Object> queue = new ReferenceQueue<>();

        final SwingUndoShadowStack.IdentityWeakKey key1 = new SwingUndoShadowStack.IdentityWeakKey(first, queue);
        final SwingUndoShadowStack.IdentityWeakKey key1Lookup = new SwingUndoShadowStack.IdentityWeakKey(first);
        final SwingUndoShadowStack.IdentityWeakKey key2 = new SwingUndoShadowStack.IdentityWeakKey(second, queue);

        assertEquals(key1, key1);
        assertEquals(key1, key1Lookup);
        assertEquals(key1.hashCode(), key1Lookup.hashCode());
        assertNotEquals(key1, key2);
        assertNotEquals(key1, "not-a-key");

        final Map<SwingUndoShadowStack.IdentityWeakKey, String> map = new HashMap<>();
        map.put(key1, "first");
        map.put(key2, "second");
        assertEquals("first", map.get(new SwingUndoShadowStack.IdentityWeakKey(first)));
        assertEquals("second", map.get(new SwingUndoShadowStack.IdentityWeakKey(second)));

        // Clearing simulates GC clearing the weak referent: key still equals itself (for ReferenceQueue removal)
        // but no longer equals a live lookup key or another cleared key.
        final int originalHash = key1.hashCode();
        key1.clear();
        assertEquals(originalHash, key1.hashCode());
        assertEquals(key1, key1);
        assertNotEquals(key1, key1Lookup);
        assertNotEquals(key1Lookup, key1);
        assertEquals("first", map.remove(key1));
        assertFalse(map.containsKey(key1Lookup));
        assertTrue(map.containsKey(new SwingUndoShadowStack.IdentityWeakKey(second)));
    }

    @Test
    void trimForLimitHandlesOddAndEvenWindowsAndNegativeUnboundedCap() {
        // Odd limit = 3, 6 edits [0,1,2,3,4,5], cursor = 3 -> window centers on cursor-1=2 -> keep [1,2,3], cursor=2
        final SwingUndoShadowStack oddMiddle = new SwingUndoShadowStack(false);
        final List<NamedEdit> edits = List.of(
                new NamedEdit("e0"),
                new NamedEdit("e1"),
                new NamedEdit("e2"),
                new NamedEdit("e3"),
                new NamedEdit("e4"),
                new NamedEdit("e5"));
        for (final NamedEdit edit : edits) {
            oddMiddle.applyAddEdit(edit, oddMiddle.peekTail(), Boolean.TRUE, Boolean.TRUE, 100);
        }
        oddMiddle.setCursor(3);
        oddMiddle.trimForLimit(3);
        assertEquals(List.of(edits.get(1), edits.get(2), edits.get(3)), oddMiddle.liveEdits());
        assertEquals(2, oddMiddle.cursor());

        // Even limit = 4, 6 edits [0,1,2,3,4,5], cursor = 3 -> halfLimit=2, keepFrom=0->1, keepTo=4 -> [1,2,3,4],
        // cursor=2
        final SwingUndoShadowStack evenMiddle = new SwingUndoShadowStack(false);
        for (final NamedEdit edit : edits) {
            evenMiddle.applyAddEdit(edit, evenMiddle.peekTail(), Boolean.TRUE, Boolean.TRUE, 100);
        }
        evenMiddle.setCursor(3);
        evenMiddle.trimForLimit(4);
        assertEquals(List.of(edits.get(1), edits.get(2), edits.get(3), edits.get(4)), evenMiddle.liveEdits());
        assertEquals(2, evenMiddle.cursor());

        // Cursor at end (6) with even limit = 4 -> keeps tail [2,3,4,5], cursor = 4
        final SwingUndoShadowStack evenEnd = new SwingUndoShadowStack(false);
        for (final NamedEdit edit : edits) {
            evenEnd.applyAddEdit(edit, evenEnd.peekTail(), Boolean.TRUE, Boolean.TRUE, 100);
        }
        evenEnd.trimForLimit(4);
        assertEquals(List.of(edits.get(2), edits.get(3), edits.get(4), edits.get(5)), evenEnd.liveEdits());
        assertEquals(4, evenEnd.cursor());

        // Cursor at start (0) with odd limit = 3 -> keeps head [0,1,2], cursor = 0
        final SwingUndoShadowStack oddStart = new SwingUndoShadowStack(false);
        for (final NamedEdit edit : edits) {
            oddStart.applyAddEdit(edit, oddStart.peekTail(), Boolean.TRUE, Boolean.TRUE, 100);
        }
        oddStart.setCursor(0);
        oddStart.trimForLimit(3);
        assertEquals(List.of(edits.get(0), edits.get(1), edits.get(2)), oddStart.liveEdits());
        assertEquals(0, oddStart.cursor());

        // Limit == 0 clears stack completely
        oddStart.trimForLimit(0);
        assertEquals(0, oddStart.size());
        assertEquals(0, oddStart.cursor());

        // Negative limit caps at MAX_UNBOUNDED_EDITS (256)
        final SwingUndoShadowStack unbounded = new SwingUndoShadowStack(false);
        final int total = SwingUndoShadowStack.MAX_UNBOUNDED_EDITS + 10;
        final Object[] strongRefs = new Object[total];
        for (int i = 0; i < total; i++) {
            strongRefs[i] = new NamedEdit("u" + i);
            unbounded.applyAddEdit(strongRefs[i], unbounded.peekTail(), Boolean.TRUE, Boolean.TRUE, -1);
        }
        assertEquals(SwingUndoShadowStack.MAX_UNBOUNDED_EDITS, unbounded.size());
        assertEquals(SwingUndoShadowStack.MAX_UNBOUNDED_EDITS, unbounded.cursor());
        assertSame(strongRefs[10], unbounded.editAt(0));
        assertSame(strongRefs[total - 1], unbounded.editAt(SwingUndoShadowStack.MAX_UNBOUNDED_EDITS - 1));
    }

    @Test
    void applyAddEditHandlesAbsorptionReplacementRedoTruncationAndLimitZero() {
        final SwingUndoShadowStack stack = new SwingUndoShadowStack(true);
        final NamedEdit first = new NamedEdit("first");
        final NamedEdit absorbed = new NamedEdit("absorbed");
        final NamedEdit replacement = new NamedEdit("replacement");
        final NamedEdit second = new NamedEdit("second");
        final NamedEdit third = new NamedEdit("third");

        // Append first
        stack.applyAddEdit(first, stack.peekTail(), Boolean.TRUE, null, 10);
        assertEquals(List.of(first), stack.liveEdits());
        assertEquals(1, stack.cursor());

        // Absorbed: incomingAlive == false, tailAlive != false -> tail stays, incoming not appended
        stack.applyAddEdit(absorbed, stack.peekTail(), Boolean.FALSE, Boolean.TRUE, 10);
        assertEquals(List.of(first), stack.liveEdits());
        assertEquals(1, stack.cursor());

        // Replacement: tailAlive == false, incomingAlive == true -> tail replaced in place
        stack.applyAddEdit(replacement, stack.peekTail(), Boolean.TRUE, Boolean.FALSE, 10);
        assertEquals(List.of(replacement), stack.liveEdits());
        assertEquals(1, stack.cursor());

        // Append second, undo, then add third -> truncates redo tail (second)
        stack.applyAddEdit(second, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        assertEquals(2, stack.size());
        stack.onUndo(10, false);
        assertEquals(1, stack.cursor());
        stack.applyAddEdit(third, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        assertEquals(List.of(replacement, third), stack.liveEdits());
        assertEquals(2, stack.cursor());

        // Limit 0 discards all
        stack.applyAddEdit(new NamedEdit("discarded"), stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 0);
        assertEquals(0, stack.size());
        assertEquals(0, stack.cursor());
    }

    @Test
    void undoOrRedoReconcilesByPresentationNamesAndFallsBackToBoundary() {
        final SwingUndoShadowStack stack = new SwingUndoShadowStack(true);
        final NamedEdit e1 = new NamedEdit("Alpha");
        final NamedEdit insig = new NamedEdit("Insig", false);
        final NamedEdit e2 = new NamedEdit("Beta");
        final NamedEdit e3 = new NamedEdit("Gamma");

        stack.applyAddEdit(e1, stack.peekTail(), Boolean.TRUE, null, 10);
        stack.applyAddEdit(insig, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        stack.applyAddEdit(e2, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        stack.applyAddEdit(e3, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        assertEquals(4, stack.cursor());

        // Cursor at end -> candidate undo is index 3 (e3), but manager state says undo="Undo Alpha", redo="Redo Beta"
        // which matches pos=1 (or pos=2, closest to 3 is pos=2 since insig is at index 1).
        final int delta = stack.onUndoOrRedo(10, true, true, "Undo Alpha", "Redo Beta", false);
        assertEquals(2, stack.cursor());
        assertEquals(-2, delta);

        // When presentation names don't match any position, falls back to boundary reconciliation:
        // canUndo=false, canRedo=true -> cursor snaps to 0
        final int boundaryDelta = stack.onUndoOrRedo(10, false, true, "NoMatch", "NoMatch", false);
        assertEquals(0, stack.cursor());
        assertEquals(-2, boundaryDelta);

        // Step redo skips insignificant edit only when stepping over significant edits:
        // from 0 -> significant index 0 (e1) -> cursor becomes 1
        stack.onRedo(10, false);
        assertEquals(1, stack.cursor());
        // from 1 -> next significant at/after 1 is index 2 (e2, skipping insig at 1) -> cursor becomes 3
        stack.onRedo(10, false);
        assertEquals(3, stack.cursor());
        // undo from 3 -> significant before 3 is index 2 (e2) -> cursor becomes 2
        stack.onUndo(10, false);
        assertEquals(2, stack.cursor());
        // undo from 2 -> significant before 2 is index 0 (e1, skipping insig at 1) -> cursor becomes 0
        stack.onUndo(10, false);
        assertEquals(0, stack.cursor());
    }

    @Test
    void pruneDeadPreviouslyAliveEntriesPreservesInitiallyDeadEntries() {
        // An entry that was already dead when added (pruneIfDead == false) is preserved by
        // pruneDeadPreviouslyAliveEntries().
        final SwingUndoShadowStack initiallyDeadStack = new SwingUndoShadowStack(false);
        final NamedEdit initiallyDead = new NamedEdit("initiallyDead");
        initiallyDead.die();
        initiallyDeadStack.applyAddEdit(initiallyDead, initiallyDeadStack.peekTail(), Boolean.FALSE, null, 10);
        initiallyDeadStack.pruneDeadPreviouslyAliveEntries();
        assertEquals(List.of(initiallyDead), initiallyDeadStack.liveEdits());
        assertEquals(1, initiallyDeadStack.cursor());

        // Entries that were alive when added (pruneIfDead == true) and later die are pruned,
        // and cursor adjusts for entries removed before it.
        final SwingUndoShadowStack stack = new SwingUndoShadowStack(false);
        final NamedEdit becomesDead = new NamedEdit("becomesDead");
        final NamedEdit staysAlive = new NamedEdit("staysAlive");

        stack.applyAddEdit(becomesDead, stack.peekTail(), Boolean.TRUE, null, 10);
        stack.applyAddEdit(staysAlive, stack.peekTail(), Boolean.TRUE, Boolean.TRUE, 10);
        assertEquals(2, stack.size());
        assertEquals(2, stack.cursor());

        becomesDead.die();
        stack.pruneDeadPreviouslyAliveEntries();

        assertEquals(List.of(staysAlive), stack.liveEdits());
        assertEquals(1, stack.cursor());
    }

    @Test
    void defensiveHelpersFallbackOnRuntimeExceptionAndRethrowFatalErrors() {
        final UndoableEdit runtimeHostile = new HostileEdit(new IllegalStateException("boom"));
        assertNull(SwingUndoShadowStack.safeIsAlive(runtimeHostile));
        assertNull(SwingUndoShadowStack.safeEditUndoPresentationName(runtimeHostile));
        assertNull(SwingUndoShadowStack.safeEditRedoPresentationName(runtimeHostile));
        assertTrue(SwingUndoShadowStack.isSignificantEdit(runtimeHostile));
        assertTrue(SwingUndoShadowStack.isSignificantEdit(new Object()));

        final UndoManager runtimeHostileManager = new HostileUndoManager(new IllegalStateException("boom"));
        assertNull(SwingUndoShadowStack.safeUndoPresentationName(runtimeHostileManager));
        assertNull(SwingUndoShadowStack.safeRedoPresentationName(runtimeHostileManager));

        final UndoableEdit fatalHostile = new HostileEdit(new OutOfMemoryError("fatal"));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.safeIsAlive(fatalHostile));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.safeEditUndoPresentationName(fatalHostile));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.safeEditRedoPresentationName(fatalHostile));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.isSignificantEdit(fatalHostile));

        final UndoManager fatalHostileManager = new HostileUndoManager(new OutOfMemoryError("fatal"));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.safeUndoPresentationName(fatalHostileManager));
        assertThrows(OutOfMemoryError.class, () -> SwingUndoShadowStack.safeRedoPresentationName(fatalHostileManager));
    }
}
