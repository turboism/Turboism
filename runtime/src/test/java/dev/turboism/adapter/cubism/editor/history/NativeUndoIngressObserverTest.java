package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class NativeUndoIngressObserverTest {

    @Test
    void classifiesNativeEditUndoAndRedoWithoutReadingTheEventBody() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        assertEquals(1, manager.listenerCount());
        assertEquals(0, observer.drain(), "attaching must not report the pre-existing state");

        final Entry admitted = new Entry("Set Parent Drawable");
        manager.commit(admitted);
        assertEquals(1, observer.notificationCount());
        assertEquals(1, observer.drain());
        assertEquals(NativeUndoIngressObserver.Kind.COMMITTED, observed.get(0).kind());
        assertEquals(Optional.of("Set Parent Drawable"), observed.get(0).label());
        assertEquals(
                Optional.of(admitted),
                observed.get(0).entry(),
                "the consumer needs the admitted entry identity, not just its label");

        manager.undo();
        assertEquals(1, observer.drain());
        assertEquals(NativeUndoIngressObserver.Kind.UNDO, observed.get(1).kind());
        assertEquals(Optional.empty(), observed.get(1).label());

        manager.redo();
        assertEquals(1, observer.drain());
        assertEquals(NativeUndoIngressObserver.Kind.REDO, observed.get(2).kind());

        assertEquals(3, observed.size());
        assertEquals(0, observer.drain(), "an unchanged state must not emit again");
    }

    @Test
    void commitAfterUndoIsNotMisreportedAsRedo() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("First"));
        manager.commit(new Entry("Second"));
        observer.drain();
        observed.clear();

        manager.undo();
        observer.drain();
        manager.commit(new Entry("Forked"));
        observer.drain();

        assertEquals(2, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.UNDO, observed.get(0).kind());
        assertEquals(NativeUndoIngressObserver.Kind.COMMITTED, observed.get(1).kind());
        assertEquals(Optional.of("Forked"), observed.get(1).label());
        assertEquals(2, manager.entries().size(), "the redo tail must have been trimmed");
    }

    @Test
    void recordsANewTipWhenHistoryIsAtCapacity() {
        final Manager manager = new Manager();
        manager.commit(new Entry("Oldest"));
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.entries.remove(0);
        manager.position--;
        final Entry newest = new Entry("Newest");
        manager.commit(newest);

        assertEquals(1, observer.drain());
        assertEquals(NativeUndoIngressObserver.Kind.COMMITTED, observed.get(0).kind());
        assertEquals(Optional.of(newest), observed.get(0).entry());
        assertEquals(1, observer.position());
        assertEquals(1, observer.entryCount());
    }

    @Test
    void coalescesSeveralHostTransitionsIntoOneNetObservation() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("First"));
        manager.commit(new Entry("Second"));
        assertEquals(2, observer.notificationCount());
        assertEquals(1, observer.drain(), "callbacks before a drain collapse into one observation");
        assertEquals(Optional.of("Second"), observed.get(0).label());
    }

    @Test
    void clearingTheWholeHistoryIsClassifiedAsCleared() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("First"));
        observer.drain();
        observed.clear();

        manager.clear();
        assertEquals(1, observer.drain(), "clearing non-empty history must be observed as CLEARED");
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.CLEARED, observed.get(0).kind());
        assertEquals(0, observer.entryCount());
        assertEquals(0, observer.position());
        assertEquals(Optional.empty(), observed.get(0).label());
        assertEquals(Optional.empty(), observed.get(0).entry());
    }

    @Test
    void singleEntryRevertIsClassifiedAsCleared() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("Only Entry"));
        observer.drain();
        observed.clear();

        manager.revert();
        assertEquals(1, observer.drain());
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.CLEARED, observed.get(0).kind());
        assertEquals(0, observer.entryCount());
        assertEquals(0, observer.position());
    }

    @Test
    void multiEntryRevertIsClassifiedAsRevertedAndNotCommitted() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("First"));
        manager.commit(new Entry("Second"));
        observer.drain();
        observed.clear();

        manager.revert();
        assertEquals(1, observer.drain());
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.REVERTED, observed.get(0).kind());
        assertEquals(1, observer.entryCount());
        assertEquals(1, observer.position());
        assertEquals(Optional.empty(), observed.get(0).label());
        assertEquals(Optional.empty(), observed.get(0).entry());
    }

    @Test
    void revertWithRedoTailIsClassifiedAsReverted() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();

        manager.commit(new Entry("First"));
        manager.commit(new Entry("Second"));
        manager.commit(new Entry("Third"));
        observer.drain();
        manager.undo();
        observer.drain();
        observed.clear();

        manager.revert();
        assertEquals(1, observer.drain());
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.REVERTED, observed.get(0).kind());
        assertEquals(1, observer.entryCount());
        assertEquals(1, observer.position());
    }

    @Test
    void sinkFailuresAreRaisedToTheOwnerAndNotIntoTheHost() {
        final Manager manager = new Manager();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, ignored -> {
            throw new IllegalStateException("sink failure");
        });
        observer.attach();

        // The host fires listeners inline without exception isolation: this must not throw.
        manager.commit(new Entry("First"));
        assertEquals(1, observer.notificationCount());
        assertEquals(0, observer.callbackFailureCount());

        // The sink belongs to the owner, so its failure is raised where the owner can see it.
        assertThrows(IllegalStateException.class, observer::drain);
    }

    @Test
    void closeDetachesTheListenerAndIgnoresLaterCallbacks() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();
        assertEquals(1, manager.listenerCount());

        observer.close();
        observer.close();

        assertEquals(0, manager.listenerCount());
        manager.commit(new Entry("After close"));
        assertEquals(0, observer.notificationCount(), "the listener is gone, so nothing is delivered");
        assertEquals(0, observer.drain());
        assertTrue(observed.isEmpty());
    }

    @Test
    void aCallbackThatArrivesAfterCloseIsRejectedInsteadOfReachingTheSink() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();
        // The host may keep the listener until the document closes, so a callback can still arrive
        // after the observer has been closed; that must not reach the sink.
        manager.refuseRemoval();

        observer.close();
        manager.commit(new Entry("After close"));

        assertEquals(1, manager.listenerCount());
        assertEquals(1, observer.rejectedWhileClosedCount());
        assertEquals(0, observer.drain());
        assertTrue(observed.isEmpty());
    }

    @Test
    void attachFailsClosedWhenTheListenerSelectorsAreNotAdmitted() {
        final Manager manager = new Manager();
        final NativeUndoIngressObserver observer =
                new NativeUndoIngressObserver(resolverWithoutIngress(), manager, ignored -> {});

        assertThrows(RuntimeException.class, observer::attach);
        assertEquals(0, manager.listenerCount());
    }

    @Test
    void dormantModeSkipsNotificationsAndDrainAndResyncsBaselineOnWakeup() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final int[] notificationCallbacks = {0};
        final NativeUndoIngressObserver observer =
                new NativeUndoIngressObserver(resolver(), manager, observed::add, () -> notificationCallbacks[0]++);
        observer.attach();
        observer.setDemandEnabled(false);

        manager.commit(new Entry("Skipped 1"));
        manager.commit(new Entry("Skipped 2"));

        assertEquals(0, observer.notificationCount(), "dormant observer must not count notifications");
        assertEquals(0, notificationCallbacks[0], "dormant observer must not request EDT drains");
        assertEquals(0, observer.drain(), "dormant observer must skip drain decoding");
        assertTrue(observed.isEmpty());

        observer.setDemandEnabled(true);
        observer.syncBaseline();

        assertEquals(2, observer.entryCount(), "syncBaseline must advance baseline size");
        assertEquals(2, observer.position(), "syncBaseline must advance baseline position");
        assertEquals(0, observer.drain(), "skipped edits must not be replayed after wakeup");
        assertTrue(observed.isEmpty());

        final Entry afterWakeup = new Entry("After Wakeup");
        manager.commit(afterWakeup);
        assertEquals(1, observer.notificationCount());
        assertEquals(1, notificationCallbacks[0]);
        assertEquals(1, observer.drain());
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.COMMITTED, observed.get(0).kind());
        assertEquals(Optional.of("After Wakeup"), observed.get(0).label());
    }

    @Test
    void drainAfterWakeupWithoutExplicitSyncBaselineResyncsInsteadOfReplayingSkippedEdits() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();
        observer.setDemandEnabled(false);

        manager.commit(new Entry("Skipped"));
        observer.setDemandEnabled(true);

        assertEquals(0, observer.drain(), "first drain after wakeup without syncBaseline must resync quietly");
        assertTrue(observed.isEmpty());
        assertEquals(1, observer.entryCount());
        assertEquals(1, observer.position());

        manager.commit(new Entry("Live Edit"));
        assertEquals(1, observer.drain());
        assertEquals(1, observed.size());
        assertEquals(Optional.of("Live Edit"), observed.get(0).label());
    }

    @Test
    void immediateCommitAfterWakeupBeforeSyncBaselineIsClassifiedAndNotSwallowed() {
        final Manager manager = new Manager();
        final List<NativeUndoIngressObserver.Event> observed = new ArrayList<>();
        final NativeUndoIngressObserver observer = new NativeUndoIngressObserver(resolver(), manager, observed::add);
        observer.attach();
        observer.setDemandEnabled(false);

        manager.commit(new Entry("Skipped Before Wakeup"));
        observer.setDemandEnabled(true);

        // Commit arrives immediately after wakeup, before any deferred syncBaseline() runs.
        final Entry immediate = new Entry("Immediate After Wakeup");
        manager.commit(immediate);
        observer.syncBaseline();

        assertEquals(1, observer.drain(), "post-wakeup commit must not be absorbed into baseline");
        assertEquals(1, observed.size());
        assertEquals(NativeUndoIngressObserver.Kind.COMMITTED, observed.get(0).kind());
        assertEquals(Optional.of("Immediate After Wakeup"), observed.get(0).label());
        assertEquals(Optional.of(immediate), observed.get(0).entry());
    }

    static VerifiedMemberResolver resolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read"),
                List.of(
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(Entry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                Entry.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS, internal(Listener.class)),
                        method(
                                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                                Manager.class,
                                "addUndoStateChangeListener",
                                "(L" + internal(Listener.class) + ";)V"),
                        method(
                                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                Manager.class,
                                "removeUndoStateChangeListener",
                                "(L" + internal(Listener.class) + ";)V")),
                Manager.class.getClassLoader());
    }

    private static VerifiedMemberResolver resolverWithoutIngress() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read"),
                List.of(
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I")),
                Manager.class.getClassLoader());
    }

    /** The verified single-abstract-method host listener shape. */
    public interface Listener {
        void onStateChanged(Object event);
    }

    /** Test double for {@code com.live2d.undo.CUndoManager}. */
    public static final class Manager {
        private final List<Entry> entries = new ArrayList<>();
        private final List<Listener> listeners = new ArrayList<>();
        private int position;
        private boolean refusesRemoval;

        public List<Entry> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public void addUndoStateChangeListener(final Listener listener) {
            listeners.add(listener);
        }

        public void removeUndoStateChangeListener(final Listener listener) {
            if (refusesRemoval) return;
            listeners.remove(listener);
        }

        /** Simulates a host that keeps its listeners until the document closes. */
        public void refuseRemoval() {
            refusesRemoval = true;
        }

        /** Mirrors {@code addEdit}: trims the redo tail, appends, then notifies. */
        public void commit(final Entry entry) {
            if (position < entries.size()) {
                entries.subList(position, entries.size()).clear();
            }
            entries.add(entry);
            position++;
            fire();
        }

        /** Mirrors {@code undo()}. */
        public void undo() {
            position--;
            fire();
        }

        /** Mirrors {@code redo()}. */
        public void redo() {
            position++;
            fire();
        }

        /** Mirrors {@code clear()}. */
        public void clear() {
            entries.clear();
            position = 0;
            fire();
        }

        /** Mirrors {@code revert()}: discards the current undo step and any redo tail, then notifies. */
        public void revert() {
            if (position <= 0) {
                return;
            }
            entries.subList(position - 1, entries.size()).clear();
            position--;
            fire();
        }

        public int listenerCount() {
            return listeners.size();
        }

        private void fire() {
            // The host iterates its listener list inline with no exception isolation.
            for (final Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged(new Object());
            }
        }
    }

    /** Test double for one {@code com.live2d.undo.ACUndoable}. */
    public static class Entry {
        private final String label;

        Entry(final String label) {
            this.label = label;
        }

        public String presentationName() {
            return label;
        }
    }
}
