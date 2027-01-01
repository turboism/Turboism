package dev.turboism.plugin.skinningweighttools.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.ArtMeshItem;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.test.fake.FakeDrawable;
import dev.turboism.test.fake.FakeModel;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Unit and performance regression tests for metadata-only {@link SkinningModelSnapshot#capture},
 * single-target lazy geometry reading, and {@link SkinningCanvasOverlayCoordinator} caching.
 */
final class SkinningModelSnapshotTest {

    @Test
    void captureOpensReadScopeAndAvoidsGeometryReads() {
        final CountingReadScopeModel model = new CountingReadScopeModel();
        final AtomicInteger authoringCalls = new AtomicInteger();
        final AtomicInteger geometryCalls = new AtomicInteger();

        final int drawableCount = 600;
        for (int i = 0; i < drawableCount; i++) {
            final String id = "ArtMesh_" + i;
            final String name = i == 0 ? id : "Layer " + i;
            model.drawables.add(new CountingDrawable(id, name, authoringCalls, geometryCalls, 3, 1, 1));
        }
        model.addGlue(stubGlue(
                "Glue_0",
                "Seam 0",
                "ArtMesh_0",
                "ArtMesh_1",
                List.of(new GlueVertexBinding(0, 1, 1.0F, 0.5F), new GlueVertexBinding(1, 2, 0.7F, 0.3F))));

        final SkinningModelSnapshot snapshot = SkinningModelSnapshot.capture(model);

        assertEquals(1, model.openReadScopeCalls.get(), "capture() must open a ReadScope");
        assertEquals(1, model.closeReadScopeCalls.get(), "capture() must close the ReadScope");
        assertEquals(0, authoringCalls.get(), "capture() must not call authoringSnapshot()");
        assertEquals(0, geometryCalls.get(), "capture() must not call geometry()");
        assertEquals(drawableCount, snapshot.artMeshes().size());
        assertEquals(1, snapshot.glues().size());
        assertTrue(snapshot.sourcePositionsByMeshId().isEmpty());
        assertTrue(snapshot.keyformPositionsByMeshId().isEmpty());

        final ArtMeshItem first = snapshot.artMeshes().get(0);
        assertEquals(-1, first.vertexCount());
        assertEquals("ArtMesh_0", first.displayLabel());

        final ArtMeshItem second = snapshot.artMeshes().get(1);
        assertEquals(-1, second.vertexCount());
        assertEquals("Layer 1 (ArtMesh_1)", second.displayLabel());

        assertEquals("Glue_0", snapshot.glues().get(0).id());
        assertEquals("Seam 0", snapshot.glues().get(0).name());
        assertEquals("ArtMesh_0", snapshot.glues().get(0).drawableAId());
        assertEquals("ArtMesh_1", snapshot.glues().get(0).drawableBId());
        assertEquals(2, snapshot.glues().get(0).bindingCount());
    }

    @Test
    void readTargetVertexPositionsReadsOnlyRequestedSpaceInsideReadScope() {
        final CountingReadScopeModel model = new CountingReadScopeModel();
        final AtomicInteger otherAuthoringCalls = new AtomicInteger();
        final AtomicInteger otherGeometryCalls = new AtomicInteger();
        final AtomicInteger targetAuthoringCalls = new AtomicInteger();
        final AtomicInteger targetGeometryCalls = new AtomicInteger();

        model.drawables.add(
                new CountingDrawable("MeshOther", "Other", otherAuthoringCalls, otherGeometryCalls, 4, 1, 2));
        model.drawables.add(
                new CountingDrawable("MeshTarget", "Target", targetAuthoringCalls, targetGeometryCalls, 4, 1, 2));

        final List<Point2> sourcePositions =
                SkinningModelSnapshot.readTargetVertexPositions(model, "MeshTarget", GeometrySpace.SOURCE);
        assertEquals(4, sourcePositions.size());
        assertEquals(new Point2(0.0F, 0.0F), sourcePositions.get(0));
        assertEquals(1, model.openReadScopeCalls.get());
        assertEquals(1, model.closeReadScopeCalls.get());
        assertEquals(1, targetAuthoringCalls.get(), "SOURCE must call authoringSnapshot() once on target");
        assertEquals(0, targetGeometryCalls.get(), "SOURCE must not call geometry()");
        assertEquals(0, otherAuthoringCalls.get(), "Non-target drawable must not be queried");
        assertEquals(0, otherGeometryCalls.get(), "Non-target drawable must not be queried");

        final List<Point2> keyformPositions =
                SkinningModelSnapshot.readTargetVertexPositions(model, "MeshTarget", GeometrySpace.CURRENT_KEYFORM);
        assertEquals(4, keyformPositions.size());
        assertEquals(new Point2(10.0F, 10.0F), keyformPositions.get(0));
        assertEquals(2, model.openReadScopeCalls.get());
        assertEquals(2, model.closeReadScopeCalls.get());
        assertEquals(1, targetAuthoringCalls.get(), "CURRENT_KEYFORM must not call authoringSnapshot()");
        assertEquals(1, targetGeometryCalls.get(), "CURRENT_KEYFORM must call geometry() once on target");
        assertEquals(0, otherAuthoringCalls.get());
        assertEquals(0, otherGeometryCalls.get());

        // Missing target degrades gracefully to empty list
        assertTrue(SkinningModelSnapshot.readTargetVertexPositions(model, "DoesNotExist", GeometrySpace.SOURCE)
                .isEmpty());
    }

    @Test
    void overlayCoordinatorResolvesLazilyCachesUntilInvalidatedAndSkipsWhenEmptyOrNotReady() {
        final SkinningCanvasOverlayCoordinator coordinator = new SkinningCanvasOverlayCoordinator();
        final AtomicReference<CanvasOverlayScene> lastScene = new AtomicReference<>();
        final AtomicInteger clearCalls = new AtomicInteger();
        final AtomicInteger resolverCalls = new AtomicInteger();

        final SkinningModelSnapshot metadataSnapshot = new SkinningModelSnapshot(
                "model-1", "Hero", List.of(new ArtMeshItem("MeshTarget", "Target", -1)), List.of(), Map.of(), Map.of());

        final WeightTransferPreview emptyUnmatchedPreview = new WeightTransferPreview(
                "MeshSrc",
                "MeshTarget",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                4,
                0,
                List.of(),
                false,
                List.of("G1"),
                0,
                4,
                4);
        final WeightTransferPreview withUnmatchedPreview = new WeightTransferPreview(
                "MeshSrc",
                "MeshTarget",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                2,
                2,
                List.of(1, 2),
                false,
                List.of("G1"),
                0,
                4,
                2);

        final List<Point2> lazyPositions =
                List.of(new Point2(0, 0), new Point2(10, 20), new Point2(30, 40), new Point2(50, 60));

        // 1. No surface attached -> 0 resolver calls even when unmatched indices exist
        assertEquals(
                SkinningCanvasOverlayCoordinator.PublishStatus.UNAVAILABLE,
                coordinator.publishUnmatchedPreview(
                        withUnmatchedPreview,
                        metadataSnapshot,
                        (id, space) -> {
                            resolverCalls.incrementAndGet();
                            return lazyPositions;
                        },
                        null));
        assertEquals(0, resolverCalls.get(), "Must not resolve geometry when overlay surface is unavailable");

        // 2. Attach render-ready surface
        coordinator.attachSurfaceForTest(new SimpleOverlaySurface(true, lastScene, clearCalls));

        // 3. Empty unmatched list -> 0 resolver calls, clears overlay
        assertEquals(
                SkinningCanvasOverlayCoordinator.PublishStatus.CLEARED,
                coordinator.publishUnmatchedPreview(
                        emptyUnmatchedPreview,
                        metadataSnapshot,
                        (id, space) -> {
                            resolverCalls.incrementAndGet();
                            return lazyPositions;
                        },
                        null));
        assertEquals(0, resolverCalls.get(), "Must not resolve geometry when unmatched list is empty");
        assertEquals(1, clearCalls.get());

        // 4. Non-empty unmatched list -> resolves once and publishes points
        assertEquals(
                SkinningCanvasOverlayCoordinator.PublishStatus.PUBLISHED,
                coordinator.publishUnmatchedPreview(
                        withUnmatchedPreview,
                        metadataSnapshot,
                        (id, space) -> {
                            resolverCalls.incrementAndGet();
                            return lazyPositions;
                        },
                        null));
        assertEquals(1, resolverCalls.get());
        assertNotNull(lastScene.get());
        assertFalse(lastScene.get().isEmpty());
        assertEquals(
                List.of(new Point2(10, 20), new Point2(30, 40)),
                lastScene.get().pointLayers().get(0).points());

        // 5. Repeat preview for same target & space -> served from cache (still 1 resolver call)
        assertEquals(
                SkinningCanvasOverlayCoordinator.PublishStatus.PUBLISHED,
                coordinator.publishUnmatchedPreview(
                        withUnmatchedPreview,
                        metadataSnapshot,
                        (id, space) -> {
                            resolverCalls.incrementAndGet();
                            return lazyPositions;
                        },
                        null));
        assertEquals(1, resolverCalls.get(), "Cached single-target positions must avoid redundant reads");

        // 6. After model invalidation -> cache cleared, next preview re-reads once
        coordinator.invalidateGeometryCache();
        assertEquals(
                SkinningCanvasOverlayCoordinator.PublishStatus.PUBLISHED,
                coordinator.publishUnmatchedPreview(
                        withUnmatchedPreview,
                        metadataSnapshot,
                        (id, space) -> {
                            resolverCalls.incrementAndGet();
                            return lazyPositions;
                        },
                        null));
        assertEquals(2, resolverCalls.get(), "Cache invalidation must force fresh geometry read");
    }

    @Test
    void metadataCaptureOutperformsEagerCaptureAt600Meshes() {
        final int drawableCount = 600;
        final int keyframesPerMesh = 12;
        final int verticesPerMesh = 200;
        final int trianglesPerMesh = 350;

        final CountingReadScopeModel model = new CountingReadScopeModel();
        final AtomicInteger authoringCalls = new AtomicInteger();
        final AtomicInteger geometryCalls = new AtomicInteger();
        for (int i = 0; i < drawableCount; i++) {
            model.drawables.add(new CountingDrawable(
                    "ArtMesh_" + i,
                    "Mesh " + i,
                    authoringCalls,
                    geometryCalls,
                    verticesPerMesh,
                    keyframesPerMesh,
                    trianglesPerMesh));
        }

        // Warmup JIT
        for (int i = 0; i < 5; i++) {
            final SkinningModelSnapshot meta = SkinningModelSnapshot.capture(model);
            assertEquals(drawableCount, meta.artMeshes().size());
            final SkinningModelSnapshot eager = captureEagerReference(model);
            assertEquals(drawableCount, eager.artMeshes().size());
        }

        final int samples = 7;
        final long[] metaTimesNs = new long[samples];
        final long[] eagerTimesNs = new long[samples];
        final long[] metaAllocBytes = new long[samples];
        final long[] eagerAllocBytes = new long[samples];

        for (int i = 0; i < samples; i++) {
            final long allocBeforeMeta = currentThreadAllocatedBytes();
            final long t0 = System.nanoTime();
            final SkinningModelSnapshot meta = SkinningModelSnapshot.capture(model);
            final long t1 = System.nanoTime();
            final long allocAfterMeta = currentThreadAllocatedBytes();
            assertEquals(drawableCount, meta.artMeshes().size());
            metaTimesNs[i] = t1 - t0;
            metaAllocBytes[i] = Math.max(0L, allocAfterMeta - allocBeforeMeta);

            final long allocBeforeEager = currentThreadAllocatedBytes();
            final long t2 = System.nanoTime();
            final SkinningModelSnapshot eager = captureEagerReference(model);
            final long t3 = System.nanoTime();
            final long allocAfterEager = currentThreadAllocatedBytes();
            assertEquals(drawableCount, eager.artMeshes().size());
            eagerTimesNs[i] = t3 - t2;
            eagerAllocBytes[i] = Math.max(0L, allocAfterEager - allocBeforeEager);
        }

        Arrays.sort(metaTimesNs);
        Arrays.sort(eagerTimesNs);
        Arrays.sort(metaAllocBytes);
        Arrays.sort(eagerAllocBytes);

        final long metaMedianNs = metaTimesNs[samples / 2];
        final long eagerMedianNs = eagerTimesNs[samples / 2];
        final long metaMedianAlloc = metaAllocBytes[samples / 2];
        final long eagerMedianAlloc = eagerAllocBytes[samples / 2];

        final double speedup = (double) eagerMedianNs / Math.max(1L, metaMedianNs);
        assertTrue(
                speedup >= 100.0,
                String.format(
                        "Expected >=100x speedup for metadata-only capture at D=600 (meta=%.3f ms, eager=%.3f ms, speedup=%.1fx)",
                        metaMedianNs / 1_000_000.0, eagerMedianNs / 1_000_000.0, speedup));

        if (eagerMedianAlloc > 0L && metaMedianAlloc > 0L) {
            final double allocRatio = (double) eagerMedianAlloc / metaMedianAlloc;
            assertTrue(
                    metaMedianAlloc < 1_000_000L,
                    String.format(
                            "Expected metadata capture allocation < 1 MB, got %.3f MB",
                            metaMedianAlloc / (1024.0 * 1024.0)));
            assertTrue(
                    allocRatio >= 100.0,
                    String.format(
                            "Expected >=100x allocation reduction at D=600 (meta=%.4f MB, eager=%.2f MB, ratio=%.1fx)",
                            metaMedianAlloc / (1024.0 * 1024.0), eagerMedianAlloc / (1024.0 * 1024.0), allocRatio));
        }
    }

    /** Reference eager implementation mirroring the pre-optimization capture path for benchmark comparison. */
    private static SkinningModelSnapshot captureEagerReference(final CubismModel model) {
        final String id = model.id().value();
        final String name = model.name();
        final List<ArtMeshItem> meshes = new ArrayList<>();
        final Map<String, List<Point2>> sourcePos = new LinkedHashMap<>();
        final Map<String, List<Point2>> keyformPos = new LinkedHashMap<>();
        for (final Drawable drawable : model.drawables().all()) {
            final String meshId = drawable.id().value();
            final String meshName = drawable.name();
            final List<Point2> srcPts =
                    List.copyOf(drawable.authoringSnapshot().sourceGeometry().positions());
            final List<Point2> kfPts = List.copyOf(drawable.geometry().positions());
            sourcePos.put(meshId, srcPts);
            keyformPos.put(meshId, kfPts);
            meshes.add(new ArtMeshItem(meshId, meshName, srcPts.size()));
        }
        return new SkinningModelSnapshot(id, name, meshes, List.of(), sourcePos, keyformPos);
    }

    private static long currentThreadAllocatedBytes() {
        final java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            return sunBean.getCurrentThreadAllocatedBytes();
        }
        return -1L;
    }

    private static final class CountingReadScopeModel extends FakeModel {
        final AtomicInteger openReadScopeCalls = new AtomicInteger();
        final AtomicInteger closeReadScopeCalls = new AtomicInteger();

        @Override
        public ReadScope openReadScope() {
            openReadScopeCalls.incrementAndGet();
            return closeReadScopeCalls::incrementAndGet;
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<Drawable> all() {
                    return List.copyOf(drawables);
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    for (final Drawable d : drawables) {
                        if (d.id().equals(id)) {
                            return d;
                        }
                    }
                    throw new NoSuchElementException(id.value());
                }
            };
        }
    }

    private static final class CountingDrawable extends FakeDrawable {
        private final AtomicInteger authoringCalls;
        private final AtomicInteger geometryCalls;
        private final int vertexCount;
        private final int keyframeCount;
        private final int triangleCount;

        CountingDrawable(
                final String id,
                final String name,
                final AtomicInteger authoringCalls,
                final AtomicInteger geometryCalls,
                final int vertexCount,
                final int keyframeCount,
                final int triangleCount) {
            super(id, name);
            this.authoringCalls = authoringCalls;
            this.geometryCalls = geometryCalls;
            this.vertexCount = vertexCount;
            this.keyframeCount = keyframeCount;
            this.triangleCount = triangleCount;
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            authoringCalls.incrementAndGet();
            final ArtMeshGeometry source = buildGeometry(0.0F);
            final List<Float> keys = new ArrayList<>(keyframeCount);
            final List<ArtMeshAuthoringSnapshot.Form> forms = new ArrayList<>(keyframeCount);
            final List<ArtMeshAuthoringSnapshot.Cell> cells = new ArrayList<>(keyframeCount);
            final String paramGuid = "param-" + id().value();
            for (int k = 0; k < keyframeCount; k++) {
                final float keyVal = (float) k;
                final String formGuid = "form-" + id().value() + "-" + k;
                keys.add(keyVal);
                final List<Point2> formPositions = new ArrayList<>(vertexCount);
                for (int v = 0; v < vertexCount; v++) {
                    formPositions.add(new Point2(v + keyVal, v * 0.5F + keyVal));
                }
                forms.add(new ArtMeshAuthoringSnapshot.Form(formGuid, formPositions, 500));
                cells.add(new ArtMeshAuthoringSnapshot.Cell(
                        formGuid, List.of(new ArtMeshAuthoringSnapshot.Coordinate(paramGuid, keyVal))));
            }
            final List<ArtMeshAuthoringSnapshot.Axis> axes = List.of(new ArtMeshAuthoringSnapshot.Axis(
                    paramGuid, new ParameterId("ParamAngleX"), 0.0F, 0.0F, Math.max(1.0F, keyframeCount), keys));
            return new ArtMeshAuthoringSnapshot(id(), "src-" + id().value(), source, axes, cells, forms, List.of());
        }

        @Override
        public ArtMeshGeometry geometry() {
            geometryCalls.incrementAndGet();
            return buildGeometry(10.0F);
        }

        private ArtMeshGeometry buildGeometry(final float offset) {
            final List<Point2> positions = new ArrayList<>(vertexCount);
            final List<Point2> uvs = new ArrayList<>(vertexCount);
            for (int v = 0; v < vertexCount; v++) {
                positions.add(new Point2(v + offset, v + offset));
                uvs.add(new Point2(0.0F, 0.0F));
            }
            final List<Integer> indices = new ArrayList<>(triangleCount * 3);
            for (int t = 0; t < triangleCount; t++) {
                indices.add(t % vertexCount);
                indices.add((t + 1) % vertexCount);
                indices.add((t + 2) % vertexCount);
            }
            return new ArtMeshGeometry(positions, uvs, indices);
        }
    }

    private static Glue stubGlue(
            final String id,
            final String name,
            final String drawableAId,
            final String drawableBId,
            final List<GlueVertexBinding> bindings) {
        return new Glue() {
            @Override
            public GlueId id() {
                return new GlueId(id);
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public int drawableA() {
                return 0;
            }

            @Override
            public int drawableB() {
                return 1;
            }

            @Override
            public IntSequence parameters() {
                return new IntSequence() {
                    @Override
                    public int size() {
                        return 0;
                    }

                    @Override
                    public int get(final int index) {
                        throw new IndexOutOfBoundsException(index);
                    }
                };
            }

            @Override
            public ArtMeshId drawableAId() {
                return new ArtMeshId(drawableAId);
            }

            @Override
            public ArtMeshId drawableBId() {
                return new ArtMeshId(drawableBId);
            }

            @Override
            public List<GlueVertexBinding> vertexBindings() {
                return bindings;
            }
        };
    }

    private static final class SimpleOverlaySurface implements CanvasOverlaySurface {
        private final boolean renderReady;
        private final AtomicReference<CanvasOverlayScene> lastScene;
        private final AtomicInteger clearCalls;

        SimpleOverlaySurface(
                final boolean renderReady,
                final AtomicReference<CanvasOverlayScene> lastScene,
                final AtomicInteger clearCalls) {
            this.renderReady = renderReady;
            this.lastScene = lastScene;
            this.clearCalls = clearCalls;
        }

        @Override
        public OverlayContribution contribution() {
            return new OverlayContribution("test", "modeling-canvas", 1);
        }

        @Override
        public void setScene(final CanvasOverlayScene scene) {
            lastScene.set(scene);
            if (scene.isEmpty()) {
                clearCalls.incrementAndGet();
            }
        }

        @Override
        public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
            return () -> {};
        }

        @Override
        public boolean isRenderReady() {
            return renderReady;
        }

        @Override
        public boolean isPointerDispatchReady() {
            return false;
        }

        @Override
        public void close() {}
    }
}
