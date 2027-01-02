package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.TestKotlinMutableProperty;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.Test;

/**
 * End-to-end regression test verifying {@link NativeEditIngress} and
 * {@link EditorHistorySnapshotProvider} / {@link EditorHistorySnapshotSupport} never persist or
 * reuse {@code history.detail.post-state-unavailable} for non-tip {@code PropertyUndo} entries,
 * persist {@link HistoryAction.DetailLevel#FULL} for tip entries, and recover non-tip entries to
 * {@link HistoryAction.DetailLevel#FULL} once host {@code undo()} captures {@code postValue}.
 */
final class PropertyUndoIngressAndSnapshotRecoveryTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void batchedCommitsSkipCachingDegradedNonTipPropertyUndoAndRecoverAfterUndo() {
        final VerifiedMemberResolver resolver = propertyUndoHistoryResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);

        final List<HistoryEntryDetail> observedDetails = new ArrayList<>();
        final NativeEditIngress ingress = new NativeEditIngress(
                resolver,
                manager,
                (op, origin, subject, label) -> {},
                () -> {},
                new HistoryLifecycleEvents(),
                observedDetails::add);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 1L);

        ingress.attach();
        try {
            final ProjectTreeModelImageWrapperDouble wrapper =
                    new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-10"), "FirstRename");
            final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> nameProp =
                    new TestKotlinMutableProperty<>("name", ProjectTreeModelImageWrapperDouble::getName);

            // Commit 1: rename "InitialName" -> "FirstRename" (postValue == prevValue, canRedo == false).
            final PropertyUndoEntry first = new PropertyUndoEntry("Setting", wrapper, nameProp, "InitialName");
            manager.commit(first);

            // Commit 2 arrives before drain(): wrapper advances to "SecondRename".
            wrapper.setName("SecondRename");
            final PropertyUndoEntry second = new PropertyUndoEntry("Setting", wrapper, nameProp, "FirstRename");
            manager.commit(second);

            // Drain coalesces both commits: first is non-tip (withheld), second is tip (live-read).
            assertEquals(1, ingress.drain());

            // Non-tip first entry degraded with post-state-unavailable and MUST NOT be cached.
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(first).isEmpty(),
                    "post-state-unavailable PropertyUndo detail must not be persisted in observed cache");

            // Tip second entry reconstructed live post-state as FULL and IS persisted.
            final HistoryEntryDetail persistedSecond =
                    EditorHistoryMetadataRegistry.observed(second).orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, persistedSecond.detailLevel());
            assertTrue(persistedSecond.degradationCode().isEmpty());
            assertEquals(
                    Optional.of("FirstRename"), persistedSecond.changes().get(0).before());
            assertEquals(
                    Optional.of("SecondRename"),
                    persistedSecond.changes().get(0).after());

            // Mutate wrapper further and project snapshot: second uses cached FULL detail; first stays PARTIAL
            // and still does NOT pollute EditorHistoryMetadataRegistry.
            wrapper.setName("ThirdUncommittedName");
            final HistorySnapshot beforeUndo = provider.snapshot();
            assertEquals(2, beforeUndo.entries().size());

            final HistoryEntryDetail firstBeforeUndo =
                    beforeUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.PARTIAL, firstBeforeUndo.detailLevel());
            assertEquals(Optional.of(POST_STATE_UNAVAILABLE), firstBeforeUndo.degradationCode());
            assertEquals(
                    Optional.of("InitialName"), firstBeforeUndo.changes().get(0).before());
            assertTrue(firstBeforeUndo.changes().get(0).after().isEmpty());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(first).isEmpty(),
                    "snapshot projection must not persist post-state-unavailable PropertyUndo detail");

            final HistoryEntryDetail secondBeforeUndo =
                    beforeUndo.entries().get(1).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, secondBeforeUndo.detailLevel());
            assertEquals(
                    Optional.of("SecondRename"),
                    secondBeforeUndo.changes().get(0).after());

            // Simulate host undo() capturing real postValue="FirstRename" and flipping canRedo=true.
            first.simulateUndo("FirstRename");
            manager.setPosition(0);

            // Snapshot re-decodes first to FULL using authoritative getPostValue().
            final HistorySnapshot afterUndo = provider.snapshot();
            final HistoryEntryDetail firstAfterUndo = afterUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, firstAfterUndo.detailLevel());
            assertTrue(firstAfterUndo.degradationCode().isEmpty());
            assertEquals(
                    Optional.of("InitialName"), firstAfterUndo.changes().get(0).before());
            assertEquals(
                    Optional.of("FirstRename"), firstAfterUndo.changes().get(0).after());
        } finally {
            ingress.close();
            Host.document = null;
        }
    }

    private static VerifiedMemberResolver propertyUndoHistoryResolver() {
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
                                "addUndoStateChangeListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        method(
                                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                Manager.class,
                                "removeUndoStateChangeListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.entry.class", internal(PropertyUndoEntry.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                PropertyUndoEntry.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-history.entry.significant",
                                PropertyUndoEntry.class,
                                "significant",
                                "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.property.class", internal(PropertyUndoEntry.class)),
                        method(
                                "cubism.editor-history.semantic.property.name",
                                PropertyUndoEntry.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        method(
                                "cubism.editor-history.semantic.property.object",
                                PropertyUndoEntry.class,
                                "getObj",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.property.property",
                                PropertyUndoEntry.class,
                                "getProperty",
                                "()Lkotlin/reflect/KMutableProperty1;"),
                        method(
                                "cubism.editor-history.semantic.property.can-redo",
                                PropertyUndoEntry.class,
                                "getCanRedo",
                                "()Z"),
                        method(
                                "cubism.editor-history.semantic.property.previous",
                                PropertyUndoEntry.class,
                                "getPrevValue",
                                "()Ljava/lang/Object;"),
                        method(
                                "cubism.editor-history.semantic.property.post",
                                PropertyUndoEntry.class,
                                "getPostValue",
                                "()Ljava/lang/Object;"),
                        method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.texture-atlas.class", internal(StubAtlas.class)),
                        method(
                                "cubism.editor-model.texture-atlas.guid",
                                StubAtlas.class,
                                "getGuid",
                                desc(GuidDouble.class)),
                        method(
                                "cubism.editor-model.texture-atlas.name",
                                StubAtlas.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.model-image.class", internal(StubModelImage.class)),
                        method(
                                "cubism.editor-model.model-image.guid",
                                StubModelImage.class,
                                "getGuid",
                                desc(GuidDouble.class)),
                        method(
                                "cubism.editor-model.model-image.name",
                                StubModelImage.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.project-tree-model-image-wrapper.class",
                                internal(ProjectTreeModelImageWrapperDouble.class)),
                        method(
                                "cubism.editor-model.project-tree-model-image-wrapper.guid",
                                ProjectTreeModelImageWrapperDouble.class,
                                "getGuid",
                                desc(GuidDouble.class)),
                        method(
                                "cubism.editor-model.project-tree-model-image-wrapper.name",
                                ProjectTreeModelImageWrapperDouble.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.project-tree-model-image-group-wrapper.class",
                                internal(StubGroupWrapper.class)),
                        method(
                                "cubism.editor-model.project-tree-model-image-group-wrapper.name",
                                StubGroupWrapper.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.layered-image-wrapper.class",
                                internal(StubLayeredImageWrapper.class)),
                        method(
                                "cubism.editor-model.layered-image-wrapper.image",
                                StubLayeredImageWrapper.class,
                                "getImage",
                                desc(StubLayeredImage.class)),
                        method(
                                "cubism.editor-model.layered-image.guid",
                                StubLayeredImage.class,
                                "getGuid",
                                desc(GuidDouble.class)),
                        method(
                                "cubism.editor-model.layered-image.name",
                                StubLayeredImage.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.layer-selector-map.class", internal(StubLayerSelectorMap.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.model-image-filter-env.class", internal(StubFilterEnv.class)),
                        method(
                                "cubism.editor-model.model-image-filter-env.current-image-guid",
                                StubFilterEnv.class,
                                "getCurrentImageGuid",
                                desc(GuidDouble.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.texture-input-model-image.class",
                                internal(StubTextureInputModelImage.class)),
                        method(
                                "cubism.editor-model.texture-input-model-image.model-image-guid",
                                StubTextureInputModelImage.class,
                                "getModelImageGuid",
                                desc(GuidDouble.class))),
                PropertyUndoIngressAndSnapshotRecoveryTest.class.getClassLoader());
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
        private final Manager undoManager;

        Document(final Manager undoManager) {
            this.undoManager = undoManager;
        }

        public Manager undoManager() {
            return undoManager;
        }
    }

    public static final class Manager {
        private final List<PropertyUndoEntry> entries = new ArrayList<>();
        private final List<NativeUndoIngressObserverTest.Listener> listeners = new ArrayList<>();
        private int position;

        void commit(final PropertyUndoEntry entry) {
            while (entries.size() > position) {
                entries.remove(entries.size() - 1);
            }
            entries.add(entry);
            position = entries.size();
            for (final NativeUndoIngressObserverTest.Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged(new Object());
            }
        }

        void setPosition(final int position) {
            this.position = position;
        }

        public List<PropertyUndoEntry> entries() {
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

        public void addUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.add(listener);
        }

        public void removeUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.remove(listener);
        }
    }

    public static final class PropertyUndoEntry {
        private final String name;
        private final Object obj;
        private final KMutableProperty1<?, ?> property;
        private final Object prevValue;
        private Object postValue;
        private boolean canRedo;

        PropertyUndoEntry(
                final String name, final Object obj, final KMutableProperty1<?, ?> property, final Object prevValue) {
            this.name = name;
            this.obj = obj;
            this.property = property;
            this.prevValue = prevValue;
            this.postValue = prevValue;
            this.canRedo = false;
        }

        void simulateUndo(final Object capturedPost) {
            this.postValue = capturedPost;
            this.canRedo = true;
        }

        public String getName() {
            return name;
        }

        public boolean significant() {
            return true;
        }

        public Object getObj() {
            return obj;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public boolean getCanRedo() {
            return canRedo;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return postValue;
        }
    }

    public static final class GuidDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class ProjectTreeModelImageWrapperDouble {
        private final GuidDouble guid;
        private String name;

        ProjectTreeModelImageWrapperDouble(final GuidDouble guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        void setName(final String name) {
            this.name = name;
        }
    }

    public static final class StubAtlas {
        public GuidDouble getGuid() {
            return new GuidDouble("a");
        }

        public String getName() {
            return "Atlas";
        }
    }

    public static final class StubModelImage {
        public GuidDouble getGuid() {
            return new GuidDouble("m");
        }

        public String getName() {
            return "Image";
        }
    }

    public static final class StubGroupWrapper {
        public String getName() {
            return "Group";
        }
    }

    public static final class StubLayeredImage {
        public GuidDouble getGuid() {
            return new GuidDouble("l");
        }

        public String getName() {
            return "Layer";
        }
    }

    public static final class StubLayeredImageWrapper {
        public StubLayeredImage getImage() {
            return new StubLayeredImage();
        }
    }

    public static final class StubLayerSelectorMap {}

    public static final class StubFilterEnv {
        public GuidDouble getCurrentImageGuid() {
            return new GuidDouble("m");
        }
    }

    public static final class StubTextureInputModelImage {
        public GuidDouble getModelImageGuid() {
            return new GuidDouble("m");
        }
    }
}
