package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link EditorTextureAccessSupport} covering query validation,
 * overload-specific error messages, Undo rollback compensation, refresh listeners,
 * and plugin lifecycle vetoes.
 */
class EditorTextureAccessSupportTest {

    @Test
    void vetoOrThrowHandlesNullAllowedAndVetoedEvents() {
        assertDoesNotThrow(() -> EditorTextureAccessSupport.vetoOrThrow(
                null, TextureAtlasLifecycleEvent.Operation.APPEND_TEXTURE_ATLAS_PAGES, "Atlas append"));

        final TextureAtlasLifecycleEvents events = new TextureAtlasLifecycleEvents();
        assertDoesNotThrow(() -> EditorTextureAccessSupport.vetoOrThrow(
                events, TextureAtlasLifecycleEvent.Operation.APPEND_TEXTURE_ATLAS_PAGES, "Atlas append"));

        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEventBroker.Owner owner = broker.admit("test-plugin");
        broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> event.cancel("blocked"));
        owner.activate();
        events.attachEventBroker(broker);

        final IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> EditorTextureAccessSupport.vetoOrThrow(
                        events, TextureAtlasLifecycleEvent.Operation.APPEND_TEXTURE_ATLAS_PAGES, "Atlas append"));
        assertEquals("Atlas append vetoed by plugin: blocked", thrown.getMessage());
    }

    @Test
    void iterableListAndRawDimensionOverloadsPreserveExactMessages() {
        final Set<String> items = new LinkedHashSet<>(List.of("a", "b"));
        assertEquals(List.of("a", "b"), EditorTextureAccessSupport.list(items, "raw layer"));

        final IllegalStateException nullList =
                assertThrows(IllegalStateException.class, () -> EditorTextureAccessSupport.list(null, "raw layer"));
        assertEquals("Editor raw layer collection is unavailable.", nullList.getMessage());

        final IllegalStateException badList = assertThrows(
                IllegalStateException.class, () -> EditorTextureAccessSupport.list("not-iterable", "raw layer"));
        assertEquals("Editor raw layer collection is unavailable.", badList.getMessage());

        assertEquals(0, EditorTextureAccessSupport.dimension(0, "model image width"));
        assertEquals(512, EditorTextureAccessSupport.dimension(512, "model image width"));

        final IllegalStateException negative = assertThrows(
                IllegalStateException.class, () -> EditorTextureAccessSupport.dimension(-1, "model image width"));
        assertEquals("Editor model image width is invalid.", negative.getMessage());

        final IllegalStateException nonInteger = assertThrows(
                IllegalStateException.class, () -> EditorTextureAccessSupport.dimension("512", "model image width"));
        assertEquals("Editor model image width is invalid.", nonInteger.getMessage());
    }

    @Test
    void guidValueOverloadsDistinguishNullGuidForResolverVsCallSites() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = resolver(host);
        try (GeneratedEditorTextureCallSites callSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            assertEquals("guid-1", EditorTextureAccessSupport.guidValue(resolver, new FakeGuid("guid-1"), "raw image"));
            assertEquals(
                    "guid-1", EditorTextureAccessSupport.guidValue(callSites, new FakeGuid("guid-1"), "raw image"));

            final IllegalStateException nullGuid = assertThrows(
                    IllegalStateException.class,
                    () -> EditorTextureAccessSupport.guidValue(resolver, null, "raw image"));
            assertEquals("Editor raw image GUID is unavailable.", nullGuid.getMessage());

            final IllegalStateException blankResolver = assertThrows(
                    IllegalStateException.class,
                    () -> EditorTextureAccessSupport.guidValue(resolver, new FakeGuid("   "), "raw image"));
            assertEquals("Editor raw image GUID is invalid.", blankResolver.getMessage());

            final IllegalStateException blankCallSites = assertThrows(
                    IllegalStateException.class,
                    () -> EditorTextureAccessSupport.guidValue(callSites, new FakeGuid(""), "raw image"));
            assertEquals("Editor raw image GUID is invalid.", blankCallSites.getMessage());
        }
    }

    @Test
    void callSitesDimensionAndManagerAndHandlerValidateValues() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = resolver(host);
        try (GeneratedEditorTextureCallSites callSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            final FakeSource nullMgrSource = new FakeSource(null);
            assertEquals(
                    "Editor texture manager is unavailable.",
                    assertThrows(
                                    IllegalStateException.class,
                                    () -> EditorTextureAccessSupport.textureManager(callSites, nullMgrSource))
                            .getMessage());
            assertEquals(
                    "Editor texture manager is unavailable.",
                    assertThrows(
                                    IllegalStateException.class,
                                    () -> EditorTextureAccessSupport.textureManager(resolver, nullMgrSource))
                            .getMessage());

            final FakeSource nullHandlerSource = new FakeSource(new FakeManager(null, List.of()));
            assertEquals(
                    "Editor texture handler is unavailable.",
                    assertThrows(
                                    IllegalStateException.class,
                                    () -> EditorTextureAccessSupport.handler(callSites, nullHandlerSource))
                            .getMessage());

            final FakeImage badWidth = new FakeImage(new FakeGuid("img-1"), -4);
            final IllegalStateException badDim = assertThrows(
                    IllegalStateException.class,
                    () -> EditorTextureAccessSupport.dimension(
                            callSites, badWidth, "cubism.editor-model.model-image.width", "model image"));
            assertEquals("Editor model image dimension is invalid.", badDim.getMessage());
        }
    }

    @Test
    void findModelImageAndGuidHandlePresentAbsentAndInvalidEntries() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = resolver(host);
        final FakeGuid guid1 = new FakeGuid("img-1");
        final FakeImage image1 = new FakeImage(guid1, 256);
        final FakeManager validManager = new FakeManager(new Object(), List.of(image1));
        final FakeSource validSource = new FakeSource(validManager);

        try (GeneratedEditorTextureCallSites callSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            assertSame(
                    image1,
                    EditorTextureAccessSupport.findModelImage(callSites, validSource, new ModelImageId("img-1")));
            assertSame(
                    image1,
                    EditorTextureAccessSupport.findModelImage(resolver, validManager, new ModelImageId("img-1")));
            assertSame(
                    guid1,
                    EditorTextureAccessSupport.findModelImageGuid(callSites, validSource, new ModelImageId("img-1")));

            assertThrows(
                    NoSuchElementException.class,
                    () -> EditorTextureAccessSupport.findModelImage(
                            callSites, validSource, new ModelImageId("missing")));
            assertThrows(
                    NoSuchElementException.class,
                    () -> EditorTextureAccessSupport.findModelImage(
                            resolver, validManager, new ModelImageId("missing")));
            assertThrows(
                    NoSuchElementException.class,
                    () -> EditorTextureAccessSupport.findModelImageGuid(
                            callSites, validSource, new ModelImageId("missing")));

            final FakeManager invalidManager = new FakeManager(new Object(), List.of("wrong-type"));
            final FakeSource invalidSource = new FakeSource(invalidManager);
            assertEquals(
                    "Editor model image collection contains an invalid value.",
                    assertThrows(
                                    IllegalStateException.class,
                                    () -> EditorTextureAccessSupport.findModelImage(
                                            callSites, invalidSource, new ModelImageId("img-1")))
                            .getMessage());
            assertEquals(
                    "model image has an invalid verified host type.",
                    assertThrows(
                                    IllegalStateException.class,
                                    () -> EditorTextureAccessSupport.findModelImage(
                                            resolver, invalidManager, new ModelImageId("img-1")))
                            .getMessage());
        }
    }

    @Test
    void registerAppliedUndoRevertsOnRejectionAndPrioritizesFatalError() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = resolver(host);
        try (GeneratedEditorTextureCallSites callSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            final FakeEdit edit = new FakeEdit();
            final FakeUndoable undoable = new FakeUndoable();

            edit.acceptResult = true;
            assertDoesNotThrow(() -> EditorTextureAccessSupport.registerAppliedUndo(callSites, edit, undoable));
            assertEquals(0, undoable.reverts.get());

            edit.acceptResult = false;
            final IllegalStateException rejected = assertThrows(
                    IllegalStateException.class,
                    () -> EditorTextureAccessSupport.registerAppliedUndo(callSites, edit, undoable));
            assertEquals("Cubism rejected the texture Undo entry.", rejected.getMessage());
            assertEquals(1, undoable.reverts.get());

            final FakeUndoable failingUndoable = new FakeUndoable();
            failingUndoable.revertFailure = new IllegalStateException("revert failed");
            edit.addFailure = new IllegalStateException("add failed");

            final RuntimeException propagated = assertThrows(
                    RuntimeException.class,
                    () -> EditorTextureAccessSupport.registerAppliedUndo(callSites, edit, failingUndoable));
            assertEquals(1, failingUndoable.reverts.get());
            assertEquals(1, propagated.getSuppressed().length);

            final FakeUndoable fatalRevertUndoable = new FakeUndoable();
            final OutOfMemoryError fatal = new OutOfMemoryError("fatal revert");
            fatalRevertUndoable.revertFailure = fatal;
            edit.addFailure = null;
            edit.acceptResult = false;

            final OutOfMemoryError promoted = assertThrows(
                    OutOfMemoryError.class,
                    () -> EditorTextureAccessSupport.registerAppliedUndo(callSites, edit, fatalRevertUndoable));
            assertSame(fatal, promoted);
            assertEquals(1, fatalRevertUndoable.reverts.get());
            assertEquals(1, promoted.getSuppressed().length);
            assertEquals("Cubism rejected the texture Undo entry.", promoted.getSuppressed()[0].getMessage());
        }
    }

    @Test
    void attachFullRefreshListenerInvokesOptionalResetAndRefreshSequence() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = resolver(host);
        final FakeSource source = new FakeSource(new FakeManager(new Object(), List.of()));
        final FakeCompletePack pack = new FakeCompletePack(host.events);
        final FakeApp app = new FakeApp(pack);
        final FakeImage image = new FakeImage(new FakeGuid("img-1"), 128, host.events);
        final FakeUndoable undoable = new FakeUndoable();

        try (GeneratedEditorTextureCallSites callSites = GeneratedEditorTextureCallSites.bind(resolver)) {
            EditorTextureAccessSupport.attachFullRefreshListener(resolver, callSites, undoable, source, app);
            undoable.fireListeners();
            assertEquals(
                    List.of("updateInstances", "updatePartPalette:true", "updateProject", "repaintCanvas:true"),
                    host.events);

            host.events.clear();
            final FakeUndoable undoableWithReset = new FakeUndoable();
            EditorTextureAccessSupport.attachFullRefreshListener(resolver, undoableWithReset, source, app, image);
            undoableWithReset.fireListeners();
            assertEquals(
                    List.of(
                            "resetModelImage",
                            "updateInstances",
                            "updatePartPalette:true",
                            "updateProject",
                            "repaintCanvas:true"),
                    host.events);
            assertTrue(undoableWithReset.listeners.size() == 1);
        }
    }

    private static VerifiedMemberResolver resolver(final FakeHost host) {
        final List<StaticSelector> selectors = new ArrayList<>();
        final String m = "cubism.editor-model.";
        selectors.add(StaticSelector.method(
                m + "model-source.texture-manager",
                internal(FakeSource.class),
                "textureManager",
                "()" + type(FakeManager.class)));
        selectors.add(StaticSelector.method(
                m + "model-source.update-instances", internal(FakeSource.class), "updateInstances", "()V"));
        selectors.add(StaticSelector.method(
                m + "texture-manager.handler", internal(FakeManager.class), "handler", "()Ljava/lang/Object;"));
        selectors.add(StaticSelector.method(
                m + "texture-manager.all-model-images",
                internal(FakeManager.class),
                "allModelImages",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(m + "model-image.class", internal(FakeImage.class)));
        selectors.add(StaticSelector.method(
                m + "model-image.guid", internal(FakeImage.class), "guid", "()" + type(FakeGuid.class)));
        selectors.add(StaticSelector.method(
                m + "model-image.width", internal(FakeImage.class), "width", "()Ljava/lang/Object;"));
        selectors.add(StaticSelector.method(m + "model-image.reset", internal(FakeImage.class), "reset", "()V"));
        selectors.add(
                StaticSelector.method(m + "guid.value", internal(FakeGuid.class), "value", "()Ljava/lang/Object;"));
        selectors.add(StaticSelector.method(
                m + "undo.add", internal(FakeEdit.class), "add", "(" + type(FakeUndoable.class) + "Z)Z"));
        selectors.add(StaticSelector.method(
                m + "undo.add-listener",
                internal(FakeUndoable.class),
                "addListener",
                "(" + type(FakeUndoListener.class) + ")V"));
        selectors.add(StaticSelector.method(m + "texture-undo.undo", internal(FakeUndoable.class), "undo", "()V"));
        selectors.add(StaticSelector.classSelector(m + "undo-listener.class", internal(FakeUndoListener.class)));
        selectors.add(StaticSelector.method(
                m + "app-controller.complete-pack",
                internal(FakeApp.class),
                "completePack",
                "()" + type(FakeCompletePack.class)));
        selectors.add(StaticSelector.method(
                m + "complete-pack.update-part-palette",
                internal(FakeCompletePack.class),
                "updatePartPalette",
                "(Z)V"));
        selectors.add(StaticSelector.method(
                m + "complete-pack.update-project", internal(FakeCompletePack.class), "updateProject", "()V"));
        selectors.add(StaticSelector.method(
                m + "complete-pack.repaint-canvas", internal(FakeCompletePack.class), "repaintCanvas", "(Z)V"));
        FakeSource.currentEvents = host.events;
        return TestVerifiedResolvers.create(
                "5.3.02",
                dev.turboism.mapping.verification.selector.EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        dev.turboism.mapping.verification.selector.EditorTextureSelectorContract.READ_CAPABILITY_ID,
                        dev.turboism.mapping.verification.selector.EditorTextureSelectorContract.WRITE_CAPABILITY_ID),
                selectors,
                EditorTextureAccessSupportTest.class.getClassLoader());
    }

    private static final class FakeHost {
        final List<String> events = new ArrayList<>();
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static final class FakeSource {
        static List<String> currentEvents = new ArrayList<>();
        private final FakeManager manager;

        FakeSource(final FakeManager manager) {
            this.manager = manager;
        }

        public FakeManager textureManager() {
            return manager;
        }

        public void updateInstances() {
            currentEvents.add("updateInstances");
        }
    }

    public static final class FakeManager {
        private final Object handler;
        private final List<?> modelImages;

        FakeManager(final Object handler, final List<?> modelImages) {
            this.handler = handler;
            this.modelImages = modelImages;
        }

        public Object handler() {
            return handler;
        }

        public List<?> allModelImages() {
            return modelImages;
        }
    }

    public static final class FakeGuid {
        private final Object value;

        FakeGuid(final Object value) {
            this.value = value;
        }

        public Object value() {
            return value;
        }
    }

    public static final class FakeImage {
        private final FakeGuid guid;
        private final Object width;
        private final List<String> events;

        FakeImage(final FakeGuid guid, final Object width) {
            this(guid, width, new ArrayList<>());
        }

        FakeImage(final FakeGuid guid, final Object width, final List<String> events) {
            this.guid = guid;
            this.width = width;
            this.events = events;
        }

        public FakeGuid guid() {
            return guid;
        }

        public Object width() {
            return width;
        }

        public void reset() {
            events.add("resetModelImage");
        }
    }

    public static final class FakeEdit {
        boolean acceptResult = true;
        Throwable addFailure;

        public boolean add(final FakeUndoable undoable, final boolean force) {
            if (addFailure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (addFailure instanceof Error error) {
                throw error;
            }
            return acceptResult;
        }
    }

    public static final class FakeUndoable {
        final AtomicInteger reverts = new AtomicInteger();
        final List<FakeUndoListener> listeners = new ArrayList<>();
        Throwable revertFailure;

        public void undo() {
            reverts.incrementAndGet();
            if (revertFailure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (revertFailure instanceof Error error) {
                throw error;
            }
        }

        public void addListener(final FakeUndoListener listener) {
            listeners.add(listener);
        }

        void fireListeners() {
            for (final FakeUndoListener listener : listeners) {
                listener.onUndo();
            }
        }
    }

    public static final class FakeApp {
        private final FakeCompletePack pack;

        FakeApp(final FakeCompletePack pack) {
            this.pack = pack;
        }

        public FakeCompletePack completePack() {
            return pack;
        }
    }

    public static final class FakeCompletePack {
        private final List<String> events;

        FakeCompletePack(final List<String> events) {
            this.events = events;
        }

        public void updatePartPalette(final boolean flag) {
            events.add("updatePartPalette:" + flag);
        }

        public void updateProject() {
            events.add("updateProject");
        }

        public void repaintCanvas(final boolean flag) {
            events.add("repaintCanvas:" + flag);
        }
    }
}
