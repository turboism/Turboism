package dev.turboism.adapter.cubism.optimization.modelinstances;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ModelInstanceCoalesceBridgeTest {

    private static final Object DOCUMENT = new Object();

    private static final class EditMode {
        private boolean editing;
        private Undo undo;
    }

    private static final class Undo {
        private int editCount;
    }

    private static final class Source {}

    private static class Host implements ModelInstanceCoalesceBridge.Host {
        private final EditMode edit = new EditMode();
        private Object document = DOCUMENT;

        @Override
        public Object document(final Object source) {
            return document;
        }

        @Override
        public Object editMode(final Object document) {
            return edit;
        }

        @Override
        public boolean editing(final Object editMode) {
            return edit.editing;
        }

        @Override
        public Object currentUndo(final Object editMode) {
            return edit.undo;
        }

        @Override
        public int editCount(final Object undo) {
            return ((Undo) undo).editCount;
        }

        @Override
        public Object editDocument(final Object editMode) {
            return document;
        }
    }

    private static final class FailingHost extends Host {
        @Override
        public Object document(final Object source) {
            throw new IllegalStateException("unavailable");
        }
    }

    private final Host host = new Host();
    private final ModelInstanceCoalesceBridge bridge = new ModelInstanceCoalesceBridge(host, runnable -> {});
    private final Source source = new Source();

    @BeforeEach
    void install() {
        bridge.install();
    }

    @AfterEach
    void close() {
        bridge.close();
        System.getProperties().remove(ModelInstanceCoalesceBridge.ENABLE_PROPERTY);
    }

    @Test
    void repeatedUpdatesInsideOneEditGroupAllRunForMultiObjectEdits() {
        begin(3);

        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);
        assertFalse(
                bridge.beforeUpdate(source),
                "multi-object inspector edits mutate sources under a fixed upfront undo count");
        bridge.afterUpdate(source);
        assertEquals(0L, bridge.snapshot().get("skipped"));
    }

    @Test
    void explicitMutationInvalidatesTheCommittedToken() {
        begin(3);
        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);

        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        ModelInstanceCoalesceBridge.invalidateCurrentThread();

        assertFalse(bridge.beforeUpdate(source), "an explicit mutation must force the next update to run");
    }

    @Test
    void committedGroupSuppressesThePostEndDuplicate() {
        final Undo undo = begin(5);
        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);

        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        assertTrue(bridge.beforeUpdate(source), "the edit just committed at the same count");
        assertEquals(1L, bridge.snapshot().get("skipped"));
        assertEquals(1L, bridge.snapshot().get("committedTokens"));
    }

    @Test
    void theEventBoundaryEndsPostCommitCoalescing() {
        bridge.close();
        final java.util.List<Runnable> boundaries = new java.util.ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(1);
            scoped.beforeUpdate(source);
            scoped.afterUpdate(source);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertTrue(scoped.beforeUpdate(source));
            assertEquals(1, boundaries.size());
            boundaries.get(0).run();
            assertFalse(scoped.beforeUpdate(source), "the next event must not inherit the commit token");
        } finally {
            scoped.close();
        }
    }

    @Test
    void laterCommitOrUndoInvalidatesTheCommittedToken() {
        final Undo first = begin(2);
        bridge.beforeUpdate(source);
        bridge.afterUpdate(source);
        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        final Undo second = begin(1);
        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;
        assertFalse(bridge.beforeUpdate(source), "a newer commit must republish");

        bridge.afterUpdate(source);
        bridge.invalidate();
        assertFalse(bridge.beforeUpdate(source), "undo/redo restore a different model state");
        assertTrue(first != second);
    }

    @Test
    void editsWithoutAGroupFallThroughToNative() {
        host.edit.editing = true;
        host.edit.undo = null;
        assertFalse(bridge.beforeUpdate(source));
        assertFalse(bridge.beforeUpdate(source));
        assertEquals(0L, bridge.snapshot().get("skipped"));
    }

    @Test
    void hostFailuresFallThroughToNative() {
        bridge.close();
        final ModelInstanceCoalesceBridge failing = new ModelInstanceCoalesceBridge(new FailingHost());
        failing.install();
        try {
            assertFalse(failing.beforeUpdate(source));
            assertEquals(1L, failing.snapshot().get("failures"));
        } finally {
            failing.close();
        }
    }

    @Test
    void inheritedIncrementIsNoLongerSkippedWithoutThePreference() {
        begin(1);
        bridge.beforeUpdate(source);
        bridge.afterUpdate(source);
        System.getProperties().put(ModelInstanceCoalesceBridge.ENABLE_PROPERTY, "false");
        assertFalse(bridge.beforeUpdate(source), "disabled coalescing always runs native");
    }

    @Test
    void installOccupiesAndCloseReleasesEverySlot() {
        bridge.close();
        final ModelInstanceCoalesceBridge installed = new ModelInstanceCoalesceBridge(host);
        try {
            installed.install();
            assertThrows(IllegalStateException.class, installed::install);
            assertTrue(System.getProperties().containsKey(ModelInstanceCoalesceBridge.UPDATE_CALLBACK_PROPERTY));
            assertTrue(System.getProperties().containsKey(ModelInstanceCoalesceBridge.INVALIDATE_CALLBACK_PROPERTY));
            assertEquals(
                    Map.of(
                            "updates", 0L,
                            "skipped", 0L,
                            "committedTokens", 0L,
                            "invalidations", 0L,
                            "failures", 0L),
                    installed.snapshot());
        } finally {
            installed.close();
        }
        assertFalse(System.getProperties().containsKey(ModelInstanceCoalesceBridge.UPDATE_CALLBACK_PROPERTY));
        assertFalse(System.getProperties().containsKey(ModelInstanceCoalesceBridge.STATS_PROPERTY));
    }

    @Test
    void eventBoundaryClearsMatchingLastExecutedToken() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(2);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            assertTrue(scoped.hasLastExecuted());

            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;

            assertEquals(1, boundaries.size());
            boundaries.get(0).run();

            assertFalse(
                    scoped.hasLastExecuted(),
                    "clearing the scheduled commit boundary must also clear the matching lastExecuted token");
            assertFalse(scoped.beforeUpdate(source));
        } finally {
            scoped.close();
        }
    }

    @Test
    void staleEventBoundaryPreservesNewerLastExecutedToken() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            final Undo first = begin(1);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertEquals(1, boundaries.size());

            // A newer edit executes before the first commit's EDT boundary runs.
            final Undo second = begin(2);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            assertTrue(first != second);

            boundaries.get(0).run();
            assertTrue(
                    scoped.hasLastExecuted(),
                    "an older boundary callback must not clear a newer edit's lastExecuted token");

            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;

            assertTrue(
                    scoped.beforeUpdate(source), "the newer edit must still coalesce its post-commit duplicate update");
            assertEquals(2, boundaries.size());
            boundaries.get(1).run();
            assertFalse(scoped.hasLastExecuted());
        } finally {
            scoped.close();
        }
    }

    @Test
    void committedEditDoesNotPinClosedDocumentOrUndoGroup() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            final List<WeakReference<Object>> refs = recordEdit(scoped, true);
            assertEquals(1, boundaries.size());

            awaitCollection(refs.get(0));
            awaitCollection(refs.get(1));
            assertNull(refs.get(0).get(), "committed token must not pin a closed document");
            assertNull(refs.get(1).get(), "committed token must not pin its undo group");

            boundaries.get(0).run();
            assertFalse(scoped.hasLastExecuted());
        } finally {
            scoped.close();
        }
    }

    @Test
    void canceledEditDoesNotPinClosedDocumentOrUndoGroup() {
        final List<WeakReference<Object>> refs = recordEdit(bridge, false);
        assertTrue(bridge.hasLastExecuted());

        awaitCollection(refs.get(0));
        awaitCollection(refs.get(1));
        assertNull(refs.get(0).get(), "uncommitted lastExecuted token must not pin a closed document");
        assertNull(refs.get(1).get(), "uncommitted lastExecuted token must not pin its undo group");
    }

    @Test
    void eventBoundaryClearsLastExecutedWhenItsReferentsAreCleared() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(1);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertEquals(1, boundaries.size());

            final List<WeakReference<Object>> staleRefs = recordEdit(scoped, false);
            assertTrue(scoped.hasLastExecuted());
            awaitCollection(staleRefs.get(0));
            awaitCollection(staleRefs.get(1));

            boundaries.get(0).run();
            assertFalse(
                    scoped.hasLastExecuted(),
                    "a boundary callback must drop a lastExecuted token whose weak referents have cleared");
        } finally {
            scoped.close();
        }
    }

    @Test
    void sameRejectsClearedWeakReferences() {
        final Object doc = new Object();
        final Object group = new Object();
        final ModelInstanceCoalesceBridge.Token liveLeft = new ModelInstanceCoalesceBridge.Token(doc, group, 3);
        final ModelInstanceCoalesceBridge.Token liveRight = new ModelInstanceCoalesceBridge.Token(doc, group, 3);
        assertTrue(ModelInstanceCoalesceBridge.same(liveLeft, liveRight));

        final ModelInstanceCoalesceBridge.Token clearedBothLeft = new ModelInstanceCoalesceBridge.Token(null, null, 3);
        final ModelInstanceCoalesceBridge.Token clearedBothRight = new ModelInstanceCoalesceBridge.Token(null, null, 3);
        assertFalse(
                ModelInstanceCoalesceBridge.same(clearedBothLeft, clearedBothRight),
                "two cleared tokens must not match via null == null");

        final ModelInstanceCoalesceBridge.Token clearedDocLeft = new ModelInstanceCoalesceBridge.Token(null, group, 3);
        final ModelInstanceCoalesceBridge.Token clearedDocRight = new ModelInstanceCoalesceBridge.Token(null, group, 3);
        assertFalse(ModelInstanceCoalesceBridge.same(clearedDocLeft, clearedDocRight));

        final ModelInstanceCoalesceBridge.Token clearedGroupLeft = new ModelInstanceCoalesceBridge.Token(doc, null, 3);
        final ModelInstanceCoalesceBridge.Token clearedGroupRight = new ModelInstanceCoalesceBridge.Token(doc, null, 3);
        assertFalse(ModelInstanceCoalesceBridge.same(clearedGroupLeft, clearedGroupRight));

        assertFalse(ModelInstanceCoalesceBridge.same(liveLeft, clearedBothRight));
        assertFalse(ModelInstanceCoalesceBridge.same(null, liveRight));
        assertFalse(ModelInstanceCoalesceBridge.same(liveLeft, null));
    }

    private List<WeakReference<Object>> recordEdit(final ModelInstanceCoalesceBridge target, final boolean commit) {
        final Object ephemeralDoc = new Object();
        final Undo ephemeralUndo = new Undo();
        ephemeralUndo.editCount = 4;
        host.document = ephemeralDoc;
        host.edit.editing = true;
        host.edit.undo = ephemeralUndo;

        assertFalse(target.beforeUpdate(source));
        target.afterUpdate(source);
        if (commit) {
            target.beforeCommit(host.edit);
            target.afterCommit(host.edit);
        }

        host.edit.editing = false;
        host.edit.undo = null;
        host.document = DOCUMENT;
        return List.of(new WeakReference<>(ephemeralDoc), new WeakReference<>(ephemeralUndo));
    }

    private static void awaitCollection(final WeakReference<Object> reference) {
        for (int attempt = 0; attempt < 60 && reference.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(10);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private Undo begin(final int editCount) {
        final Undo undo = new Undo();
        undo.editCount = editCount;
        host.edit.editing = true;
        host.edit.undo = undo;
        return undo;
    }
}
