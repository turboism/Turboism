package dev.turboism.adapter.cubism.partstree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.ui.partstree.NativePartsTreeCustomObjectBridge;
import dev.turboism.ui.partstree.PartsTreeCustomObjectCoordinator;
import dev.turboism.ui.partstree.PartsTreeSyntheticEntry;
import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

final class PartsTreeCustomObjectAdapterTest {

    private static final String RAW_MODEL_GUID = "91f72ac0-bd7f-4431-8011-be1ee7131e8a";

    public static final class StubDocument {
        private final File file;

        StubDocument(final File file) {
            this.file = file;
        }

        public File getFile() {
            return file;
        }
    }

    public static final class StubModelSource {
        private final String guid;
        private final StubDocument document;
        final Object rootPart = new Object();

        StubModelSource(final String guid, final StubDocument document) {
            this.guid = guid;
            this.document = document;
        }

        public StubDocument getDocument() {
            return document;
        }
    }

    public static final class StubCompletePack {
        final AtomicInteger updatePartPaletteCalls = new AtomicInteger();
    }

    public static final class StubPartsPanel {
        final StubCompletePack completePack = new StubCompletePack();
        final StubModelSource modelSource;
        final Object model = new Object();

        StubPartsPanel(final StubModelSource modelSource) {
            this.modelSource = modelSource;
        }
    }

    public static final class StubPartGuid {
        final UUID uuid;

        public StubPartGuid(final UUID uuid) {
            this.uuid = uuid;
        }
    }

    public static final class StubTreeNode {
        Object userObject;
        List<Object> children;
        final Object model;
        String name;
        Boolean visible;
        Boolean locked;
        Object guid;
        Object id;

        public StubTreeNode(final Object userObject, final List<?> children, final Object model) {
            this.userObject = userObject;
            this.children = new ArrayList<>(children);
            this.model = model;
        }
    }

    @Test
    void shortCircuitsOnAfterBuildTreeWhenEmptyWhileCapturingCompletePackForLaterRegistration() throws Throwable {
        final AtomicInteger completePackCalls = new AtomicInteger();
        final AtomicInteger modelSourceCalls = new AtomicInteger();
        final AtomicInteger modelGuidCalls = new AtomicInteger();

        final StubDocument doc = new StubDocument(new File("models/parts-tree-fastpath.cmo3"));
        final StubModelSource modelSource = new StubModelSource(RAW_MODEL_GUID, doc);
        final StubPartsPanel panel = new StubPartsPanel(modelSource);
        final StubTreeNode rootNode = new StubTreeNode("root", List.of(), panel.model);

        final PartsTreeCustomObjectAdapter adapter = createAdapter(completePackCalls, modelSourceCalls, modelGuidCalls);

        try (PartsTreeCustomObjectCoordinator coordinator = new PartsTreeCustomObjectCoordinator();
                AutoCloseable ignored = NativePartsTreeCustomObjectBridge.install(coordinator)) {
            // Zero custom objects: must capture completePack, then return before reading modelSource/GUID/identity.
            adapter.onAfterBuildTree(panel, rootNode);
            assertEquals(1, completePackCalls.get());
            assertEquals(0, modelSourceCalls.get());
            assertEquals(0, modelGuidCalls.get());
            assertTrue(rootNode.children.isEmpty());

            // Dynamically register a custom object for the resolved model identity.
            final String scopedModelId = CubismModelIdentity.resolveForModelSource(modelSource, RAW_MODEL_GUID);
            coordinator.registerType(
                    "dev.turboism.test.plugin",
                    new PartsTreeCustomObjectType(
                            "mirror-relation",
                            "Mirror Relation",
                            Optional.empty(),
                            List.of(),
                            new PartsTreeCustomObjectHandler() {}));
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    PartsTreeCustomObject.builder(scopedModelId, "rel-1", "mirror-relation", "Eye Pair")
                            .status(PartsTreeCustomObjectStatus.ACTIVE)
                            .build());

            // Refresh uses the previously captured completePack without needing appCtrl fallback.
            adapter.requestPartsPaletteRefresh();
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(1, panel.completePack.updatePartPaletteCalls.get());

            // Subsequent build-tree now resolves modelSource/identity and injects the synthetic node.
            adapter.onAfterBuildTree(panel, rootNode);
            assertEquals(2, completePackCalls.get());
            assertEquals(1, modelSourceCalls.get());
            assertEquals(1, modelGuidCalls.get());
            assertEquals(1, rootNode.children.size());
            final StubTreeNode injected = assertInstanceOf(StubTreeNode.class, rootNode.children.get(0));
            final PartsTreeSyntheticEntry entry = assertInstanceOf(PartsTreeSyntheticEntry.class, injected.userObject);
            assertEquals("rel-1", entry.object().objectId());
            assertEquals("Eye Pair", injected.name);
        }
    }

    private static PartsTreeCustomObjectAdapter createAdapter(
            final AtomicInteger completePackCalls,
            final AtomicInteger modelSourceCalls,
            final AtomicInteger modelGuidCalls)
            throws Exception {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Map<String, Class<?>> classes = Map.of(
                "partSourceClass", Void.class,
                "controllableSourceClass", Void.class,
                "treeNodeBaseClass", StubTreeNode.class);
        final Map<String, MethodHandle> handles = new HashMap<>();
        handles.put(
                "panelGetCompletePack",
                lookup.findStatic(
                                PartsTreeCustomObjectAdapterTest.class,
                                "panelGetCompletePack",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(completePackCalls));
        handles.put(
                "panelGetModelSource",
                lookup.findStatic(
                                PartsTreeCustomObjectAdapterTest.class,
                                "panelGetModelSource",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(modelSourceCalls));
        handles.put(
                "panelGetModel",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "panelGetModel",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "modelSourceGetGuid",
                lookup.findStatic(
                                PartsTreeCustomObjectAdapterTest.class,
                                "modelSourceGetGuid",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(modelGuidCalls));
        handles.put(
                "modelSourceGetRootPart",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "modelSourceGetRootPart",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "guidGetUuidString",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "asString",
                        MethodType.methodType(String.class, Object.class)));
        handles.put(
                "packUpdatePartPalette",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "packUpdatePartPalette",
                        MethodType.methodType(void.class, Object.class, boolean.class)));
        handles.put(
                "nodeGetUserObject",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeGetUserObject",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "nodeSetUserObject",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetUserObject",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        handles.put(
                "nodeSetGuid",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetGuid",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        handles.put(
                "nodeGetChildren",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeGetChildren",
                        MethodType.methodType(List.class, Object.class)));
        handles.put(
                "nodeSetChildren",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetChildren",
                        MethodType.methodType(void.class, Object.class, List.class)));
        handles.put(
                "nodeSetName",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetName",
                        MethodType.methodType(void.class, Object.class, String.class)));
        handles.put(
                "nodeSetVisible",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetVisible",
                        MethodType.methodType(void.class, Object.class, Boolean.class)));
        handles.put(
                "nodeSetLocked",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetLocked",
                        MethodType.methodType(void.class, Object.class, Boolean.class)));
        handles.put(
                "nodeSetId",
                lookup.findStatic(
                        PartsTreeCustomObjectAdapterTest.class,
                        "nodeSetId",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        return new PartsTreeCustomObjectAdapter(
                classes::get, handles::get, StubPartGuid.class.getConstructor(UUID.class));
    }

    private static Object panelGetCompletePack(final AtomicInteger counter, final Object panel) {
        counter.incrementAndGet();
        return ((StubPartsPanel) panel).completePack;
    }

    private static Object panelGetModelSource(final AtomicInteger counter, final Object panel) {
        counter.incrementAndGet();
        return ((StubPartsPanel) panel).modelSource;
    }

    private static Object panelGetModel(final Object panel) {
        return ((StubPartsPanel) panel).model;
    }

    private static Object modelSourceGetGuid(final AtomicInteger counter, final Object source) {
        counter.incrementAndGet();
        return ((StubModelSource) source).guid;
    }

    private static Object modelSourceGetRootPart(final Object source) {
        return ((StubModelSource) source).rootPart;
    }

    private static String asString(final Object value) {
        return value == null ? "" : value.toString();
    }

    private static void packUpdatePartPalette(final Object pack, final boolean force) {
        ((StubCompletePack) pack).updatePartPaletteCalls.incrementAndGet();
    }

    private static Object nodeGetUserObject(final Object node) {
        return ((StubTreeNode) node).userObject;
    }

    private static void nodeSetUserObject(final Object node, final Object userObject) {
        ((StubTreeNode) node).userObject = userObject;
    }

    private static void nodeSetGuid(final Object node, final Object guid) {
        ((StubTreeNode) node).guid = guid;
    }

    private static List<?> nodeGetChildren(final Object node) {
        return ((StubTreeNode) node).children;
    }

    private static void nodeSetChildren(final Object node, final List<?> children) {
        ((StubTreeNode) node).children = new ArrayList<>(children);
    }

    private static void nodeSetName(final Object node, final String name) {
        ((StubTreeNode) node).name = name;
    }

    private static void nodeSetVisible(final Object node, final Boolean visible) {
        ((StubTreeNode) node).visible = visible;
    }

    private static void nodeSetLocked(final Object node, final Boolean locked) {
        ((StubTreeNode) node).locked = locked;
    }

    private static void nodeSetId(final Object node, final Object id) {
        ((StubTreeNode) node).id = id;
    }
}
