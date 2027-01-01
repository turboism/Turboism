package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * End-to-end regression test proving that an earlier {@code SimpleUndo(*_forUndo)} child inside a
 * {@code GroupUndo} targeting the same underlying host object produces
 * {@code history.detail.post-state-unavailable}, is NOT permanently cached by
 * {@link EditorHistorySnapshotProvider}, and recovers to accurate
 * {@link HistoryAction.DetailLevel#FULL} once simulated {@code undo()} populates {@code redo}.
 */
final class GroupUndoWrapperSnapshotRecoveryTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void earlierWrappedSimpleUndoChildIsNotCachedAndRecoversToFullAfterUndoPopulatesRedo() {
        final VerifiedMemberResolver resolver = historyResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);

        final List<HistoryEntryDetail> observedDetails = new ArrayList<>();
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 1L);
        final NativeEditIngress ingress = new NativeEditIngress(
                resolver,
                manager,
                (op, origin, subject, label) -> {},
                () -> {},
                new HistoryLifecycleEvents(),
                observedDetails::add);

        ingress.attach();
        try {
            // Underlying mesh ends at "FinalName" after two sequential edits in one GroupUndo.
            final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("Mesh1"), "FinalName", false, true);
            final ArtMeshBasicDataDouble firstBefore = new ArtMeshBasicDataDouble(mesh, "InitialName", false, true);
            final ArtMeshBasicDataDouble secondBefore = new ArtMeshBasicDataDouble(mesh, "MiddleName", false, true);

            final SimpleEntry firstChild = new SimpleEntry(firstBefore, firstBefore, null);
            final SimpleEntry secondChild = new SimpleEntry(secondBefore, secondBefore, null);
            final GroupEntry group = new GroupEntry("Compound rename", List.of(firstChild, secondChild));

            manager.commit(group);
            assertEquals(1, ingress.drain());

            // At commit time (liveReadAllowed=true): child 0 is PARTIAL with post-state-unavailable;
            // child 1 (final writer) is FULL (MiddleName -> FinalName).
            assertEquals(1, observedDetails.size());
            final HistoryGroup commitGroup = observedDetails.get(0).group().orElseThrow();
            assertEquals(2, commitGroup.children().size());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    commitGroup.children().get(0).detailLevel());
            assertEquals(
                    Optional.of(POST_STATE_UNAVAILABLE),
                    commitGroup.children().get(0).degradationCode());
            assertTrue(commitGroup.children().get(0).changes().isEmpty());
            assertEquals(
                    HistoryAction.DetailLevel.FULL,
                    commitGroup.children().get(1).detailLevel());
            assertEquals(
                    Optional.of("MiddleName"),
                    commitGroup.children().get(1).changes().get(0).before());
            assertEquals(
                    Optional.of("FinalName"),
                    commitGroup.children().get(1).changes().get(0).after());

            // Because child 0 carries post-state-unavailable, the group detail MUST NOT be permanently cached.
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(group).isEmpty(),
                    "GroupUndo containing a post-state-unavailable child must not be permanently cached");

            // Initial snapshot projection (liveReadAllowed=false for uncached entry): neither child
            // fabricates stale post-state and the group still does not pollute the observed cache.
            final HistorySnapshot beforeUndo = provider.snapshot();
            assertEquals(1, beforeUndo.entries().size());
            final HistoryGroup groupBeforeUndo =
                    beforeUndo.entries().get(0).detail().group().orElseThrow();
            assertEquals(2, groupBeforeUndo.children().size());

            final HistoryEntryDetail child0Before = groupBeforeUndo.children().get(0);
            assertEquals(HistoryAction.DetailLevel.PARTIAL, child0Before.detailLevel());
            assertEquals(Optional.of(POST_STATE_UNAVAILABLE), child0Before.degradationCode());
            assertTrue(child0Before.changes().isEmpty());

            final HistoryEntryDetail child1Before = groupBeforeUndo.children().get(1);
            assertEquals(HistoryAction.DetailLevel.PARTIAL, child1Before.detailLevel());
            assertEquals(Optional.of(POST_STATE_UNAVAILABLE), child1Before.degradationCode());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(group).isEmpty(),
                    "Snapshot projection must not permanently cache post-state-unavailable GroupUndo");

            // Simulate host undo(): redo snapshots are populated with each step's true post-state.
            firstChild.setRedo(new ArtMeshBasicDataDouble(mesh, "MiddleName", false, true));
            secondChild.setRedo(new ArtMeshBasicDataDouble(mesh, "FinalName", false, true));
            manager.setPosition(0);

            // Re-project snapshot: child 0 re-decodes to FULL with accurate InitialName -> MiddleName.
            final HistorySnapshot afterUndo = provider.snapshot();
            final HistoryGroup groupAfterUndo =
                    afterUndo.entries().get(0).detail().group().orElseThrow();
            final HistoryEntryDetail child0After = groupAfterUndo.children().get(0);
            assertEquals(HistoryAction.DetailLevel.FULL, child0After.detailLevel());
            assertTrue(child0After.degradationCode().isEmpty());
            assertEquals(
                    Optional.of("InitialName"), child0After.changes().get(0).before());
            assertEquals(Optional.of("MiddleName"), child0After.changes().get(0).after());

            final HistoryEntryDetail child1After = groupAfterUndo.children().get(1);
            assertEquals(HistoryAction.DetailLevel.FULL, child1After.detailLevel());
            assertEquals(Optional.of("MiddleName"), child1After.changes().get(0).before());
            assertEquals(Optional.of("FinalName"), child1After.changes().get(0).after());
        } finally {
            ingress.close();
            Host.document = null;
        }
    }

    private static VerifiedMemberResolver historyResolver() {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read", "cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                List.of(
                        StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(Host.class),
                                "instance",
                                desc(Host.class),
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                Host.class,
                                "currentDocument",
                                desc(Document.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-document.class", internal(Document.class)),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                Document.class,
                                "undoManager",
                                desc(Manager.class)),
                        StaticSelector.classSelector("cubism.editor-history.manager.class", internal(Manager.class)),
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                        method("cubism.editor-history.manager.can-undo", Manager.class, "canUndo", "()Z"),
                        method("cubism.editor-history.manager.can-redo", Manager.class, "canRedo", "()Z"),
                        StaticSelector.classSelector(
                                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                                internal(NativeUndoIngressObserverTest.Listener.class)),
                        method(
                                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                                Manager.class,
                                "addListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        method(
                                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                Manager.class,
                                "removeListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(BaseEntry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                BaseEntry.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-history.entry.significant", BaseEntry.class, "significant", "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.group.class", internal(GroupEntry.class)),
                        method(
                                "cubism.editor-history.semantic.group.edits",
                                GroupEntry.class,
                                "children",
                                "()Ljava/util/List;"),
                        method("cubism.editor-history.semantic.group.count", GroupEntry.class, "count", "()I"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.simple.class", internal(SimpleEntry.class)),
                        method(
                                "cubism.editor-history.semantic.simple.target",
                                SimpleEntry.class,
                                "target",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.simple.undo",
                                SimpleEntry.class,
                                "undo",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.simple.redo",
                                SimpleEntry.class,
                                "redo",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSourceDouble.class)),
                        method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-model.parameter-controllable-source.id",
                                ArtMeshSourceDouble.class,
                                "getId",
                                desc(HostId.class)),
                        method(
                                "cubism.editor-model.parameter-controllable-source.local-name",
                                ArtMeshSourceDouble.class,
                                "getLocalName",
                                "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-model.parameter-controllable-source.locked",
                                ArtMeshSourceDouble.class,
                                "isLocked",
                                "()Z"),
                        method(
                                "cubism.editor-model.parameter-controllable-source.visible",
                                ArtMeshSourceDouble.class,
                                "isVisible",
                                "()Z"),
                        method(
                                "cubism.editor-model.art-mesh-source.culling",
                                ArtMeshSourceDouble.class,
                                "isCulling",
                                "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.basic-data.class",
                                internal(ArtMeshBasicDataDouble.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.basic-data.art-mesh.class",
                                internal(ArtMeshBasicDataDouble.class)),
                        method(
                                "cubism.editor-history.semantic.basic-data.original",
                                ArtMeshBasicDataDouble.class,
                                "getOriginalData",
                                desc(ArtMeshSourceDouble.class)),
                        method(
                                "cubism.editor-history.semantic.basic-data.local-name",
                                ArtMeshBasicDataDouble.class,
                                "getLocalName",
                                "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-history.semantic.basic-data.locked",
                                ArtMeshBasicDataDouble.class,
                                "isLocked",
                                "()Z"),
                        method(
                                "cubism.editor-history.semantic.basic-data.visible",
                                ArtMeshBasicDataDouble.class,
                                "isVisible",
                                "()Z"),
                        method(
                                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                                ArtMeshBasicDataDouble.class,
                                "isCulling",
                                "()Z")),
                GroupUndoWrapperSnapshotRecoveryTest.class.getClassLoader());
    }

    public static final class Host {
        static Document document;

        public static Host instance() {
            return new Host();
        }

        public Document currentDocument() {
            return document;
        }
    }

    public static final class Document {
        private final Manager manager;

        Document(final Manager manager) {
            this.manager = manager;
        }

        public Manager undoManager() {
            return manager;
        }
    }

    public static final class Manager {
        private final List<Object> entries = new ArrayList<>();
        private final List<NativeUndoIngressObserverTest.Listener> listeners = new ArrayList<>();
        private int position;

        void commit(final Object entry) {
            entries.add(entry);
            position = entries.size();
            for (final NativeUndoIngressObserverTest.Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged(new Object());
            }
        }

        void setPosition(final int position) {
            this.position = position;
        }

        public void addListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.add(listener);
        }

        public void removeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.remove(listener);
        }

        public List<Object> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public boolean canUndo() {
            return position > 0;
        }

        public boolean canRedo() {
            return position < entries.size();
        }
    }

    public record HostId(String value) {}

    public abstract static class BaseEntry {
        private final String name;

        BaseEntry(final String name) {
            this.name = name;
        }

        public String presentationName() {
            return name;
        }

        public boolean significant() {
            return true;
        }
    }

    public static final class GroupEntry extends BaseEntry {
        private final List<Object> children;

        GroupEntry(final String name, final List<Object> children) {
            super(name);
            this.children = children;
        }

        public List<Object> children() {
            return children;
        }

        public int count() {
            return children.size();
        }
    }

    public static final class SimpleEntry extends BaseEntry {
        private final Object target;
        private final Object undo;
        private Object redo;

        SimpleEntry(final Object target, final Object undo, final Object redo) {
            super("Simple");
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        void setRedo(final Object redo) {
            this.redo = redo;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    public static final class ArtMeshSourceDouble {
        private final HostId id;
        private final String localName;
        private final boolean locked;
        private final boolean visible;

        ArtMeshSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            this.id = id;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }

        public HostId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isLocked() {
            return locked;
        }

        public boolean isVisible() {
            return visible;
        }

        public boolean isCulling() {
            return false;
        }
    }

    public static final class ArtMeshBasicDataDouble {
        private final ArtMeshSourceDouble originalData;
        private final String localName;
        private final boolean locked;
        private final boolean visible;

        ArtMeshBasicDataDouble(
                final ArtMeshSourceDouble originalData,
                final String localName,
                final boolean locked,
                final boolean visible) {
            this.originalData = originalData;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }

        public ArtMeshSourceDouble getOriginalData() {
            return originalData;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isLocked() {
            return locked;
        }

        public boolean isVisible() {
            return visible;
        }

        public boolean isCulling() {
            return false;
        }
    }
}
