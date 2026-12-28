package dev.turboism.adapter.cubism.deformertree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectHandler;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.ui.deformertree.DeformerTreeCustomObjectCoordinator;
import dev.turboism.ui.deformertree.DeformerTreeSyntheticEntry;
import dev.turboism.ui.deformertree.NativeDeformerTreeCustomObjectBridge;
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

final class DeformerTreeCustomObjectAdapterTest {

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
        final AtomicInteger updateDeformerPaletteCalls = new AtomicInteger();
    }

    public static final class StubDeformerPanel {
        final StubCompletePack completePack = new StubCompletePack();
        final StubModelSource modelSource;
        final Object model = new Object();

        StubDeformerPanel(final StubModelSource modelSource) {
            this.modelSource = modelSource;
        }
    }

    public static final class StubControllableSource {
        final String guid;

        StubControllableSource(final String guid) {
            this.guid = guid;
        }
    }

    public static final class StubDeformerGuid {
        final UUID uuid;

        public StubDeformerGuid(final UUID uuid) {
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
    void shortCircuitsOnAfterBuildTreeWhenEmptyWhileCapturingCompletePack() throws Throwable {
        final AtomicInteger completePackCalls = new AtomicInteger();
        final AtomicInteger modelSourceCalls = new AtomicInteger();
        final AtomicInteger modelGuidCalls = new AtomicInteger();

        final StubDocument doc = new StubDocument(new File("models/deformer-tree-fastpath.cmo3"));
        final StubModelSource modelSource = new StubModelSource(RAW_MODEL_GUID, doc);
        final StubDeformerPanel panel = new StubDeformerPanel(modelSource);
        final StubTreeNode rootNode = new StubTreeNode("root", List.of(), panel.model);

        final DeformerTreeCustomObjectAdapter adapter =
                createAdapter(completePackCalls, modelSourceCalls, modelGuidCalls);

        try (DeformerTreeCustomObjectCoordinator coordinator = new DeformerTreeCustomObjectCoordinator();
                AutoCloseable ignored = NativeDeformerTreeCustomObjectBridge.install(coordinator)) {
            adapter.onAfterBuildTree(panel, rootNode);
            assertEquals(1, completePackCalls.get());
            assertEquals(0, modelSourceCalls.get());
            assertEquals(0, modelGuidCalls.get());
            assertTrue(rootNode.children.isEmpty());

            final String scopedModelId = CubismModelIdentity.resolveForModelSource(modelSource, RAW_MODEL_GUID);
            registerBoneType(coordinator);
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-root", "virtual-bone", "SpineRoot")
                            .status(DeformerTreeCustomObjectStatus.ACTIVE)
                            .build());

            adapter.requestDeformerPaletteRefresh();
            SwingUtilities.invokeAndWait(() -> {});
            assertEquals(1, panel.completePack.updateDeformerPaletteCalls.get());

            adapter.onAfterBuildTree(panel, rootNode);
            assertEquals(2, completePackCalls.get());
            assertEquals(1, modelSourceCalls.get());
            assertEquals(1, modelGuidCalls.get());
            assertEquals(1, rootNode.children.size());
            final StubTreeNode injected = assertInstanceOf(StubTreeNode.class, rootNode.children.get(0));
            final DeformerTreeSyntheticEntry entry =
                    assertInstanceOf(DeformerTreeSyntheticEntry.class, injected.userObject);
            assertEquals("bone-root", entry.object().objectId());
            assertEquals("SpineRoot", injected.name);
        }
    }

    @Test
    void nestsBoneUnderNativeDeformerChildBoneUnderParentBoneAndRenestsNativeChildren() throws Throwable {
        final StubDocument doc = new StubDocument(new File("models/deformer-tree-hierarchy.cmo3"));
        final StubModelSource modelSource = new StubModelSource(RAW_MODEL_GUID, doc);
        final StubDeformerPanel panel = new StubDeformerPanel(modelSource);

        final StubControllableSource nativeParentSrc = new StubControllableSource("guid-native-parent");
        final StubControllableSource nativeChildMeshSrc = new StubControllableSource("guid-native-mesh");
        final StubTreeNode nativeParentNode = new StubTreeNode(nativeParentSrc, List.of(), panel.model);
        final StubTreeNode nativeChildMeshNode = new StubTreeNode(nativeChildMeshSrc, List.of(), panel.model);
        final StubTreeNode rootNode =
                new StubTreeNode("root", List.of(nativeParentNode, nativeChildMeshNode), panel.model);

        final DeformerTreeCustomObjectAdapter adapter =
                createAdapter(new AtomicInteger(), new AtomicInteger(), new AtomicInteger());

        try (DeformerTreeCustomObjectCoordinator coordinator = new DeformerTreeCustomObjectCoordinator();
                AutoCloseable ignored = NativeDeformerTreeCustomObjectBridge.install(coordinator)) {
            final String scopedModelId = CubismModelIdentity.resolveForModelSource(modelSource, RAW_MODEL_GUID);
            registerBoneType(coordinator);

            // parentBone is nested under nativeParentSrc
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-upper", "virtual-bone", "UpperArm")
                            .parentNativeDeformerGuid(Optional.of("guid-native-parent"))
                            .build());
            // childBone is nested under bone-upper and adopts nativeChildMeshSrc as its child
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-lower", "virtual-bone", "LowerArm")
                            .parentObjectId(Optional.of("bone-upper"))
                            .childNativeObjectGuids(List.of("guid-native-mesh"))
                            .build());

            adapter.onAfterBuildTree(panel, rootNode);

            // Root should now only contain nativeParentNode (nativeChildMeshNode moved under bone-lower).
            assertEquals(1, rootNode.children.size());
            assertEquals(nativeParentNode, rootNode.children.get(0));

            // nativeParentNode -> bone-upper
            assertEquals(1, nativeParentNode.children.size());
            final StubTreeNode upperNode = assertInstanceOf(StubTreeNode.class, nativeParentNode.children.get(0));
            assertEquals("UpperArm", upperNode.name);

            // bone-upper -> bone-lower
            assertEquals(1, upperNode.children.size());
            final StubTreeNode lowerNode = assertInstanceOf(StubTreeNode.class, upperNode.children.get(0));
            assertEquals("LowerArm", lowerNode.name);

            // bone-lower -> nativeChildMeshNode
            assertEquals(1, lowerNode.children.size());
            assertEquals(nativeChildMeshNode, lowerNode.children.get(0));
        }
    }

    @Test
    void guardsAgainstNativeAncestorCyclesAndBoneCycles() throws Throwable {
        final StubDocument doc = new StubDocument(new File("models/deformer-tree-cycles.cmo3"));
        final StubModelSource modelSource = new StubModelSource(RAW_MODEL_GUID, doc);
        final StubDeformerPanel panel = new StubDeformerPanel(modelSource);

        final StubControllableSource nativeParentSrc = new StubControllableSource("guid-native-parent");
        final StubTreeNode nativeParentNode = new StubTreeNode(nativeParentSrc, List.of(), panel.model);
        final StubTreeNode rootNode = new StubTreeNode("root", List.of(nativeParentNode), panel.model);

        final DeformerTreeCustomObjectAdapter adapter =
                createAdapter(new AtomicInteger(), new AtomicInteger(), new AtomicInteger());

        try (DeformerTreeCustomObjectCoordinator coordinator = new DeformerTreeCustomObjectCoordinator();
                AutoCloseable ignored = NativeDeformerTreeCustomObjectBridge.install(coordinator)) {
            final String scopedModelId = CubismModelIdentity.resolveForModelSource(modelSource, RAW_MODEL_GUID);
            registerBoneType(coordinator);

            // bone-a has nativeParent as parent AND tries to adopt nativeParent as its child (cycle!)
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-a", "virtual-bone", "BoneA")
                            .parentNativeDeformerGuid(Optional.of("guid-native-parent"))
                            .childNativeObjectGuids(List.of("guid-native-parent"))
                            .build());
            // bone-b and bone-c form a synthetic parent cycle -> must safely fall back to root
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-b", "virtual-bone", "BoneB")
                            .parentObjectId(Optional.of("bone-c"))
                            .build());
            coordinator.upsertObject(
                    "dev.turboism.test.plugin",
                    DeformerTreeCustomObject.builder(scopedModelId, "bone-c", "virtual-bone", "BoneC")
                            .parentObjectId(Optional.of("bone-b"))
                            .build());

            adapter.onAfterBuildTree(panel, rootNode);

            // nativeParentNode must remain under root, and bone-a must NOT have re-nested nativeParentNode under itself
            assertTrue(rootNode.children.contains(nativeParentNode));
            assertEquals(1, nativeParentNode.children.size());
            final StubTreeNode boneANode = assertInstanceOf(StubTreeNode.class, nativeParentNode.children.get(0));
            assertTrue(boneANode.children.isEmpty());
            // bone-b and bone-c fell back safely to root
            assertEquals(3, rootNode.children.size());
        }
    }

    private static void registerBoneType(final DeformerTreeCustomObjectCoordinator coordinator) {
        coordinator.registerType(
                "dev.turboism.test.plugin",
                new DeformerTreeCustomObjectType(
                        "virtual-bone",
                        "Bone Deformer",
                        Optional.empty(),
                        List.of(),
                        new DeformerTreeCustomObjectHandler() {}));
    }

    private static DeformerTreeCustomObjectAdapter createAdapter(
            final AtomicInteger completePackCalls,
            final AtomicInteger modelSourceCalls,
            final AtomicInteger modelGuidCalls)
            throws Exception {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final Map<String, Class<?>> classes = Map.of(
                "controllableSourceClass", StubControllableSource.class,
                "treeNodeBaseClass", StubTreeNode.class);
        final Map<String, MethodHandle> handles = new HashMap<>();
        handles.put(
                "panelGetCompletePack",
                lookup.findStatic(
                                DeformerTreeCustomObjectAdapterTest.class,
                                "panelGetCompletePack",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(completePackCalls));
        handles.put(
                "panelGetModelSource",
                lookup.findStatic(
                                DeformerTreeCustomObjectAdapterTest.class,
                                "panelGetModelSource",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(modelSourceCalls));
        handles.put(
                "panelGetModel",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "panelGetModel",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "modelSourceGetGuid",
                lookup.findStatic(
                                DeformerTreeCustomObjectAdapterTest.class,
                                "modelSourceGetGuid",
                                MethodType.methodType(Object.class, AtomicInteger.class, Object.class))
                        .bindTo(modelGuidCalls));
        handles.put(
                "modelSourceGetRootPart",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "modelSourceGetRootPart",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "controllableGetGuid",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "controllableGetGuid",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "guidGetUuidString",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "asString",
                        MethodType.methodType(String.class, Object.class)));
        handles.put(
                "packUpdateDeformerPalette",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "packUpdateDeformerPalette",
                        MethodType.methodType(void.class, Object.class, boolean.class)));
        handles.put(
                "nodeGetUserObject",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeGetUserObject",
                        MethodType.methodType(Object.class, Object.class)));
        handles.put(
                "nodeSetUserObject",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetUserObject",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        handles.put(
                "nodeSetGuid",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetGuid",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        handles.put(
                "nodeGetChildren",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeGetChildren",
                        MethodType.methodType(List.class, Object.class)));
        handles.put(
                "nodeSetChildren",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetChildren",
                        MethodType.methodType(void.class, Object.class, List.class)));
        handles.put(
                "nodeSetName",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetName",
                        MethodType.methodType(void.class, Object.class, String.class)));
        handles.put(
                "nodeSetVisible",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetVisible",
                        MethodType.methodType(void.class, Object.class, Boolean.class)));
        handles.put(
                "nodeSetLocked",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetLocked",
                        MethodType.methodType(void.class, Object.class, Boolean.class)));
        handles.put(
                "nodeSetId",
                lookup.findStatic(
                        DeformerTreeCustomObjectAdapterTest.class,
                        "nodeSetId",
                        MethodType.methodType(void.class, Object.class, Object.class)));
        return new DeformerTreeCustomObjectAdapter(
                classes::get, handles::get, StubDeformerGuid.class.getConstructor(UUID.class));
    }

    private static Object panelGetCompletePack(final AtomicInteger counter, final Object panel) {
        counter.incrementAndGet();
        return ((StubDeformerPanel) panel).completePack;
    }

    private static Object panelGetModelSource(final AtomicInteger counter, final Object panel) {
        counter.incrementAndGet();
        return ((StubDeformerPanel) panel).modelSource;
    }

    private static Object panelGetModel(final Object panel) {
        return ((StubDeformerPanel) panel).model;
    }

    private static Object modelSourceGetGuid(final AtomicInteger counter, final Object modelSource) {
        counter.incrementAndGet();
        return ((StubModelSource) modelSource).guid;
    }

    private static Object modelSourceGetRootPart(final Object modelSource) {
        return ((StubModelSource) modelSource).rootPart;
    }

    private static Object controllableGetGuid(final Object source) {
        return ((StubControllableSource) source).guid;
    }

    private static String asString(final Object value) {
        return String.valueOf(value);
    }

    private static void packUpdateDeformerPalette(final Object pack, final boolean force) {
        ((StubCompletePack) pack).updateDeformerPaletteCalls.incrementAndGet();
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

    private static List<Object> nodeGetChildren(final Object node) {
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
