package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.ArtPaths;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Verifies ArtPath authoring lifecycle events, permission gating, and create request invariants. */
final class ArtPathAuthoringLifecycleTest {

    @Test
    void artPathLifecycleWritesEmitTypedCubismOperations() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final EditorObjectLifecycleCoordinator coordinator = new EditorObjectLifecycleCoordinator();
            coordinator.semantic().attachEventBroker(broker);
            final RuntimeEventBroker.Owner owner = broker.admit("art-path-events");
            final List<CubismOperation> afterOperations = new CopyOnWriteArrayList<>();
            final CountDownLatch completion = new CountDownLatch(14);
            owner.registerAnnotated(new EntrypointSubscriberCatalog()
                    .inspect(List.of(new AfterSubscriber(afterOperations, completion))));
            owner.activate();

            final StubArtPaths stubArtPaths = new StubArtPaths();
            final CubismModel model = artPathFacade(
                            stubArtPaths, List.of(readPermission(true), writePermission(true)), coordinator)
                    .model()
                    .active();

            final ArtPathGeometry geometry =
                    new ArtPathGeometry(List.of(ArtPathPoint.of(0f, 0f), ArtPathPoint.of(10f, 5f)));
            final ArtPath created = model.artPaths().create("Hair Line", geometry);
            created.setName("Front Hair Line");
            created.setId(new ArtPathId("ArtPathRenamed"));
            created.setVisible(false);
            created.setLocked(true);
            created.setOpacity(0.5f);
            created.setDrawOrder(600);
            created.setControlPoints(List.of(ArtPathPoint.of(1f, 2f), ArtPathPoint.of(3f, 4f)));
            created.setBrushGuid(Optional.of("brush-1"));
            created.setCurveType("CUBIC");
            created.setClosed(true);
            created.setClippingMaskIds(List.of(new ArtMeshId("ArtMeshFace")));
            created.setInvertClippingMask(true);
            model.artPaths().remove(created.id());

            assertTrue(completion.await(2, TimeUnit.SECONDS), "expected 14 AFTER lifecycle events");
            assertEquals(
                    List.of(
                            CubismOperation.CREATE_ART_PATH,
                            CubismOperation.SET_ART_PATH_NAME,
                            CubismOperation.SET_ART_PATH_ID,
                            CubismOperation.SET_ART_PATH_VISIBLE,
                            CubismOperation.SET_ART_PATH_LOCKED,
                            CubismOperation.SET_ART_PATH_OPACITY,
                            CubismOperation.SET_ART_PATH_DRAW_ORDER,
                            CubismOperation.SET_ART_PATH_CONTROL_POINTS,
                            CubismOperation.SET_ART_PATH_BRUSH_GUID,
                            CubismOperation.SET_ART_PATH_CURVE_TYPE,
                            CubismOperation.SET_ART_PATH_CLOSED,
                            CubismOperation.SET_ART_PATH_CLIPPING_MASKS,
                            CubismOperation.SET_ART_PATH_INVERT_CLIPPING_MASK,
                            CubismOperation.DELETE_ART_PATH),
                    afterOperations);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void artPathAuthoringEnforcesReadAndWritePermissions() {
        final boolean[] read = {true};
        final boolean[] write = {false};
        final StubArtPaths stubArtPaths = new StubArtPaths();
        final CubismModel model = artPathFacade(
                        stubArtPaths,
                        List.of(readPermission(read), writePermission(write)),
                        new EditorObjectLifecycleCoordinator())
                .model()
                .active();

        final ArtPathGeometry geometry =
                new ArtPathGeometry(List.of(ArtPathPoint.of(0f, 0f), ArtPathPoint.of(10f, 5f)));
        assertThrows(CubismPermissionException.class, () -> model.artPaths().create("Hair", geometry));
        assertTrue(stubArtPaths.items.isEmpty());

        write[0] = true;
        final ArtPath created = model.artPaths().create("Hair", geometry);
        write[0] = false;
        assertThrows(CubismPermissionException.class, () -> created.setClosed(true));
        assertThrows(CubismPermissionException.class, () -> created.setBrushGuid(Optional.of("b")));
        read[0] = false;
        assertThrows(CubismPermissionException.class, created::controlPoints);
        assertThrows(CubismPermissionException.class, created::clippingMaskIds);
    }

    @Test
    void modelObjectCreateRequestArtPathRejectsArtPathAsParent() {
        final ArtPathGeometry geometry =
                new ArtPathGeometry(List.of(ArtPathPoint.of(0f, 0f), ArtPathPoint.of(10f, 5f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ModelObjectCreateRequest.ArtPath(
                        "Child",
                        Optional.of(new ModelObjectReference(ModelObjectKind.ART_PATH, "ArtPathParent")),
                        geometry));
    }

    private static CubismFacadeImpl artPathFacade(
            final ArtPaths artPaths,
            final List<PluginPermission> permissions,
            final EditorObjectLifecycleCoordinator lifecycle) {
        final CubismModel delegate = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                    if ("artPaths".equals(method.getName())) {
                        return artPaths;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        return CubismFacadeImpl.builder(
                        emptySource(), new CubismPermissionGate("plugin.demo", permissions, ignored -> {}, FIXED_CLOCK))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(new PartLifecycleCoordinator())
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(lifecycle)
                .activeScope(() -> true)
                .build();
    }

    public static final class AfterSubscriber {
        private final List<CubismOperation> operations;
        private final CountDownLatch completion;

        AfterSubscriber(final List<CubismOperation> operations, final CountDownLatch completion) {
            this.operations = operations;
            this.completion = completion;
        }

        @SubscribeEvent
        public void onAfter(final CubismOperationLifecycleEvent.After event) {
            operations.add(event.operation().operation());
            completion.countDown();
        }
    }

    private static final class StubArtPaths implements ArtPaths {
        private final List<StubArtPath> items = new ArrayList<>();

        @Override
        public List<ArtPath> all() {
            return List.copyOf(items);
        }

        @Override
        public ArtPath find(final ArtPathId id) {
            return items.stream()
                    .filter(item -> item.id().equals(id))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException(id.value()));
        }

        @Override
        public ArtPath create(
                final String name, final Optional<ModelObjectReference> parent, final ArtPathGeometry geometry) {
            final StubArtPath created = new StubArtPath("ArtPath" + (items.size() + 1), name, geometry);
            items.add(created);
            return created;
        }

        @Override
        public void remove(final ArtPath artPath) {
            items.removeIf(item -> item.id().equals(artPath.id()));
        }

        @Override
        public void remove(final ArtPathId id) {
            items.removeIf(item -> item.id().equals(id));
        }

        @Override
        public Optional<String> providerVersion() {
            return Optional.of("5.3.05");
        }
    }

    private static final class StubArtPath implements ArtPath {
        private ArtPathId id;
        private String name;
        private boolean visible = true;
        private boolean locked;
        private float opacity = 1.0f;
        private int drawOrder = 500;
        private Optional<String> brushGuid;
        private Optional<String> curveType;
        private List<ArtPathPoint> controlPoints;
        private boolean closed;
        private List<ArtMeshId> clippingMaskIds = List.of();
        private boolean invertClippingMask;

        private StubArtPath(final String id, final String name, final ArtPathGeometry geometry) {
            this.id = new ArtPathId(id);
            this.name = name;
            this.brushGuid = geometry.brushGuid();
            this.curveType = geometry.curveType();
            this.controlPoints = geometry.controlPoints();
            this.closed = geometry.closed();
        }

        @Override
        public ArtPathId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int index() {
            return 0;
        }

        @Override
        public Optional<PartId> parentPartId() {
            return Optional.empty();
        }

        @Override
        public Optional<DeformerId> parentDeformerId() {
            return Optional.empty();
        }

        @Override
        public boolean visible() {
            return visible;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public boolean visibleInHierarchy() {
            return visible;
        }

        @Override
        public boolean lockedInHierarchy() {
            return locked;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int drawOrder() {
            return drawOrder;
        }

        @Override
        public Optional<String> brushGuid() {
            return brushGuid;
        }

        @Override
        public Optional<String> curveType() {
            return curveType;
        }

        @Override
        public int controlPointCount() {
            return controlPoints.size();
        }

        @Override
        public List<ArtPathPoint> controlPoints() {
            return controlPoints;
        }

        @Override
        public boolean closed() {
            return closed;
        }

        @Override
        public List<ArtMeshId> clippingMaskIds() {
            return clippingMaskIds;
        }

        @Override
        public boolean invertClippingMask() {
            return invertClippingMask;
        }

        @Override
        public void setName(final String name) {
            this.name = name;
        }

        @Override
        public void setId(final ArtPathId id) {
            this.id = id;
        }

        @Override
        public void setVisible(final boolean visible) {
            this.visible = visible;
        }

        @Override
        public void setLocked(final boolean locked) {
            this.locked = locked;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }

        @Override
        public void setDrawOrder(final int drawOrder) {
            this.drawOrder = drawOrder;
        }

        @Override
        public void setParent(final Part parent, final int index) {}

        @Override
        public void setParent(final Deformer parent, final int index) {}

        @Override
        public void setControlPoints(final List<ArtPathPoint> points) {
            this.controlPoints = List.copyOf(points);
        }

        @Override
        public void setBrushGuid(final Optional<String> brushGuid) {
            this.brushGuid = brushGuid;
        }

        @Override
        public void setCurveType(final String curveType) {
            this.curveType = Optional.of(curveType);
        }

        @Override
        public void setClosed(final boolean closed) {
            this.closed = closed;
        }

        @Override
        public void setClippingMaskIds(final List<ArtMeshId> clippingMaskIds) {
            this.clippingMaskIds = List.copyOf(clippingMaskIds);
        }

        @Override
        public void setInvertClippingMask(final boolean invertClippingMask) {
            this.invertClippingMask = invertClippingMask;
        }
    }
}
