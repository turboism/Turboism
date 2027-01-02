package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.adapter.cubism.lifecycle.DeformerLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.DrawableLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.SemanticOperationLifecycleCoordinator;
import dev.turboism.adapter.cubism.permission.PermissionCheckedFacadeSupport;
import dev.turboism.adapter.cubism.permission.PermissionCheckedTestWrappers;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.DeformerShapeLifecycleEvent;
import dev.turboism.sdk.cubism.event.KeyformEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshKeyform;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartKeyform;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Verifies all 29 synchronous-veto lifecycle paths across deformers, drawables, and parts.
 */
final class KeyformAndDeformerShapeLifecycleEventsTest {

    @Test
    void allEightDeformerShapePathsEmitLifecycleAndRespectVeto() throws Exception {
        final List<ShapeCase> cases = List.of(
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.SET_ORIGINAL_SHAPE_AUTO_REFRESH,
                        Optional.empty(),
                        Optional.of(true),
                        warp -> warp.setOriginalShapeAutoRefresh(true)),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.LOCK_ORIGINAL_SHAPE_AUTO_REFRESH,
                        Optional.empty(),
                        Optional.empty(),
                        WarpDeformer::lockOriginalShapeAutoRefresh),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.RESTORE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        WarpDeformer::restoreOriginalShape),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.UPDATE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        WarpDeformer::updateOriginalShape),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.DELETE_ORIGINAL_SHAPE,
                        Optional.empty(),
                        Optional.empty(),
                        WarpDeformer::deleteOriginalShape),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.REPLACE_BEZIER_GRID,
                        Optional.of(3),
                        Optional.empty(),
                        warp -> warp.replaceBezierGrid(new WarpDeformer.BezierGrid(3, 2, 2))),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.SMART_EXPAND,
                        Optional.empty(),
                        Optional.empty(),
                        WarpDeformer::smartExpand),
                new ShapeCase(
                        DeformerShapeLifecycleEvent.Operation.RESHAPE,
                        Optional.of(4),
                        Optional.empty(),
                        warp -> warp.reshape(4)));

        assertEquals(8, cases.size());
        for (ShapeCase testCase : cases) {
            verifyDeformerShapeCase(testCase, false);
            verifyDeformerShapeCase(testCase, true);
        }
    }

    private void verifyDeformerShapeCase(final ShapeCase testCase, final boolean veto) throws Exception {
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final WarpDeformer delegate = stubWarpDeformer(new DeformerId("Warp1"), hostCalls, null);
            final WarpDeformer wrapped = PermissionCheckedTestWrappers.wrapWarpDeformer(
                    harness.facade.permissionSupport(), new Object(), delegate);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<DeformerShapeLifecycleEvent.BeforeVeto> capturedVeto = new AtomicReference<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            final CountDownLatch semanticAfterLatch = new CountDownLatch(1);
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();

            harness.broker.subscribe(harness.ownerKey, DeformerShapeLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto");
                capturedVeto.set(event);
                if (veto) {
                    event.cancel("blocked");
                }
            });
            harness.broker.subscribe(harness.ownerKey, DeformerShapeLifecycleEvent.Before.class, event -> {
                phases.add("Before");
            });
            harness.broker.subscribe(harness.ownerKey, DeformerShapeLifecycleEvent.On.class, event -> {
                phases.add("On");
            });
            harness.broker.subscribe(harness.ownerKey, DeformerShapeLifecycleEvent.After.class, event -> {
                phases.add("After:" + event.succeeded());
                afterLatch.countDown();
            });
            harness.broker.subscribe(harness.ownerKey, CubismOperationLifecycleEvent.class, event -> {
                semanticEvents.add(event);
                if (event instanceof CubismOperationLifecycleEvent.After) {
                    semanticAfterLatch.countDown();
                }
            });

            testCase.invocation.accept(wrapped);

            assertEquals(new DeformerId("Warp1"), capturedVeto.get().deformerId());
            assertEquals(testCase.operation, capturedVeto.get().operation());
            assertEquals(testCase.editLevel, capturedVeto.get().editLevel());
            assertEquals(testCase.autoRefresh, capturedVeto.get().autoRefreshAvailable());

            if (veto) {
                assertEquals(0, hostCalls.get(), "Vetoed " + testCase.operation + " must not call host");
                assertEquals(List.of("BeforeVeto"), phases);
                harness.drainAsync();
                assertTrue(
                        semanticEvents.isEmpty(),
                        "Vetoed " + testCase.operation + " must emit zero CubismOperationLifecycleEvent");
            } else {
                assertEquals(1, hostCalls.get(), "Admitted " + testCase.operation + " must call host once");
                assertTrue(afterLatch.await(5, TimeUnit.SECONDS), "After event timed out for " + testCase.operation);
                assertTrue(
                        semanticAfterLatch.await(5, TimeUnit.SECONDS),
                        "Semantic After event timed out for " + testCase.operation);
                assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
                assertFalse(semanticEvents.isEmpty());
            }
        }
    }

    @Test
    void warpSetCurrentKeyformCanvasPositionsRoutesThroughWarpDeformerGridEvent() throws Exception {
        final List<Point2> initial =
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f), new Point2(1f, 1f));
        final List<Point2> requested =
                List.of(new Point2(2f, 2f), new Point2(3f, 2f), new Point2(2f, 3f), new Point2(3f, 3f));
        final List<Point2> transformed =
                List.of(new Point2(9f, 9f), new Point2(8f, 9f), new Point2(9f, 8f), new Point2(8f, 8f));

        // 1. Transform & admit (write-only permission — must NOT require model.read!)
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final AtomicReference<List<Point2>> received = new AtomicReference<>();
            final AtomicReference<WarpGrid> currentGrid = new AtomicReference<>(new WarpGrid(1, 1, false, initial));
            final WarpDeformer delegate =
                    stubWarpDeformer(new DeformerId("WarpGrid1"), hostCalls, currentGrid, received);
            final WarpDeformer wrapped = PermissionCheckedTestWrappers.wrapWarpDeformer(
                    harness.facade.permissionSupport(), new Object(), delegate);

            final CountDownLatch afterLatch = new CountDownLatch(1);
            final CountDownLatch semanticAfterLatch = new CountDownLatch(1);
            final List<String> phases = new CopyOnWriteArrayList<>();

            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.Before.class, event -> {
                phases.add("Before");
                assertEquals(requested, event.grid().controlPoints());
                event.setGrid(new WarpGrid(1, 1, false, transformed));
            });
            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.On.class, event -> phases.add("On"));
            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.After.class, event -> {
                phases.add("After");
                afterLatch.countDown();
            });
            harness.broker.subscribe(
                    harness.ownerKey,
                    CubismOperationLifecycleEvent.After.class,
                    event -> semanticAfterLatch.countDown());

            wrapped.setCurrentKeyformCanvasPositions(null, requested);

            assertEquals(1, hostCalls.get());
            assertEquals(transformed, received.get());
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertTrue(semanticAfterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(List.of("Before", "On", "After"), phases);
        }

        // 2. Cancel — must suppress host write, On/After, and CubismOperationLifecycleEvent
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final AtomicReference<WarpGrid> currentGrid = new AtomicReference<>(new WarpGrid(1, 1, false, initial));
            final WarpDeformer delegate = stubWarpDeformer(new DeformerId("WarpGrid1"), hostCalls, currentGrid, null);
            final WarpDeformer wrapped = PermissionCheckedTestWrappers.wrapWarpDeformer(
                    harness.facade.permissionSupport(), new Object(), delegate);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();

            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.Before.class, event -> {
                phases.add("Before");
                event.cancel("cancelled");
            });
            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.On.class, event -> phases.add("On"));
            harness.broker.subscribe(harness.ownerKey, WarpDeformerGridEvent.After.class, event -> phases.add("After"));
            harness.broker.subscribe(harness.ownerKey, CubismOperationLifecycleEvent.class, semanticEvents::add);

            wrapped.setCurrentKeyformCanvasPositions(null, requested);

            assertEquals(0, hostCalls.get());
            assertEquals(List.of("Before"), phases);
            harness.drainAsync();
            assertTrue(semanticEvents.isEmpty());
        }
    }

    @Test
    void rotationAddRotationParameterRoutesThroughParameterStructureLifecycleEvent() throws Exception {
        final ParameterId paramId = new ParameterId("ParamAngleZ");
        final DeformerId deformerId = new DeformerId("Rot1");

        // 1. Admitted
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final RotationDeformer delegate = stubRotationDeformer(deformerId, hostCalls);
            final RotationDeformer wrapped = PermissionCheckedTestWrappers.wrapRotationDeformer(
                    harness.facade.permissionSupport(), new Object(), delegate);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            final CountDownLatch semanticAfterLatch = new CountDownLatch(1);

            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto:"
                        + event.operation()
                        + ":"
                        + (event.parameterIds().isEmpty()
                                ? ""
                                : event.parameterIds().get(0).value()));
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.Before.class, event -> {
                phases.add("Before");
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.On.class, event -> {
                phases.add("On");
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.After.class, event -> {
                phases.add("After:" + event.succeeded());
                afterLatch.countDown();
            });
            harness.broker.subscribe(
                    harness.ownerKey,
                    CubismOperationLifecycleEvent.After.class,
                    event -> semanticAfterLatch.countDown());

            wrapped.addRotationParameter("Angle", paramId, 0.0f);

            assertEquals(1, hostCalls.get());
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertTrue(semanticAfterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    List.of("BeforeVeto:ADD_ROTATION_PARAMETER:ParamAngleZ", "Before", "On", "After:true"), phases);
        }

        // 2. Vetoed -> throws ParameterStructureVetoedException, zero host write, zero semantic events
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final RotationDeformer delegate = stubRotationDeformer(deformerId, hostCalls);
            final RotationDeformer wrapped = PermissionCheckedTestWrappers.wrapRotationDeformer(
                    harness.facade.permissionSupport(), new Object(), delegate);

            final List<String> phases = new CopyOnWriteArrayList<>();
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();

            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto");
                event.cancel("no rotation param");
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.Before.class, event -> {
                phases.add("Before");
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.On.class, event -> {
                phases.add("On");
            });
            harness.broker.subscribe(harness.ownerKey, ParameterStructureLifecycleEvent.After.class, event -> {
                phases.add("After");
            });
            harness.broker.subscribe(harness.ownerKey, CubismOperationLifecycleEvent.class, semanticEvents::add);

            assertThrows(
                    ParameterStructureVetoedException.class,
                    () -> wrapped.addRotationParameter("Angle", paramId, 0.0f));

            assertEquals(0, hostCalls.get());
            assertEquals(List.of("BeforeVeto"), phases);
            harness.drainAsync();
            assertTrue(semanticEvents.isEmpty());
        }
    }

    @Test
    void allNineteenKeyformEditPathsEmitLifecycleAndRespectVeto() throws Exception {
        final List<ArtMeshAuthoringSnapshot.Coordinate> artCoords =
                List.of(new ArtMeshAuthoringSnapshot.Coordinate("ParamX", 1.0f));
        final List<PartAuthoringSnapshot.Coordinate> partCoords =
                List.of(new PartAuthoringSnapshot.Coordinate("ParamX", 0.5f));
        final Color color = new Color(0.5f, 0.5f, 0.5f, 1.0f);
        final List<Point2> pts = List.of(new Point2(1f, 2f));

        final List<KeyformCase> cases = List.of(
                // 3 WarpDeformer batch paths
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        "Warp1",
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        0,
                        ctx -> ctx.warp.setOrdinaryKeyformPositions(null, List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        "Warp1",
                        KeyformEditLifecycleEvent.Operation.SET_CANVAS_POSITIONS,
                        Optional.empty(),
                        0,
                        ctx -> ctx.warp.setOrdinaryKeyformCanvasPositions(null, List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.WARP_DEFORMER,
                        "Warp1",
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        0,
                        ctx -> ctx.warp.setOrdinaryKeyformValues(null, List.of())),
                // 2 RotationDeformer batch paths
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        "Rot1",
                        KeyformEditLifecycleEvent.Operation.SET_FORMS,
                        Optional.empty(),
                        0,
                        ctx -> ctx.rotation.setOrdinaryKeyformForms(null, List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ROTATION_DEFORMER,
                        "Rot1",
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        0,
                        ctx -> ctx.rotation.setOrdinaryKeyformValues(null, List.of())),
                // 5 Drawable single-keyform paths
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.of(artCoords.toString()),
                        1,
                        ctx -> ctx.drawable.ordinaryKeyform(artCoords).setPositions(pts)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                        Optional.of(artCoords.toString()),
                        1,
                        ctx -> ctx.drawable.ordinaryKeyform(artCoords).setDrawOrder(500)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_OPACITY,
                        Optional.of(artCoords.toString()),
                        1,
                        ctx -> ctx.drawable.ordinaryKeyform(artCoords).setOpacity(0.5f)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                        Optional.of(artCoords.toString()),
                        1,
                        ctx -> ctx.drawable.ordinaryKeyform(artCoords).setMultiplyColor(color)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_SCREEN_COLOR,
                        Optional.of(artCoords.toString()),
                        1,
                        ctx -> ctx.drawable.ordinaryKeyform(artCoords).setScreenColor(color)),
                // 4 Drawable batch paths
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_POSITIONS,
                        Optional.empty(),
                        0,
                        ctx -> ctx.drawable.setOrdinaryKeyformPositions(null, List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                        Optional.empty(),
                        0,
                        ctx -> ctx.drawable.setOrdinaryKeyformDrawOrders(null, List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_KEYFORMS,
                        Optional.empty(),
                        0,
                        ctx -> ctx.drawable.setOrdinaryKeyforms(null, List.of(), List.of())),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.ART_MESH,
                        "Mesh1",
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        0,
                        ctx -> ctx.drawable.setOrdinaryKeyformValues(null, List.of())),
                // 4 Part single-keyform paths
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        "Part1",
                        KeyformEditLifecycleEvent.Operation.SET_OPACITY,
                        Optional.of(partCoords.toString()),
                        1,
                        ctx -> ctx.part.ordinaryKeyform(partCoords).setOpacity(0.5f)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        "Part1",
                        KeyformEditLifecycleEvent.Operation.SET_DRAW_ORDER,
                        Optional.of(partCoords.toString()),
                        1,
                        ctx -> ctx.part.ordinaryKeyform(partCoords).setDrawOrder(500)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        "Part1",
                        KeyformEditLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                        Optional.of(partCoords.toString()),
                        1,
                        ctx -> ctx.part.ordinaryKeyform(partCoords).setMultiplyColor(color)),
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        "Part1",
                        KeyformEditLifecycleEvent.Operation.SET_SCREEN_COLOR,
                        Optional.of(partCoords.toString()),
                        1,
                        ctx -> ctx.part.ordinaryKeyform(partCoords).setScreenColor(color)),
                // 1 Part batch path
                new KeyformCase(
                        KeyformEditLifecycleEvent.EntityKind.PART,
                        "Part1",
                        KeyformEditLifecycleEvent.Operation.SET_VALUES,
                        Optional.empty(),
                        0,
                        ctx -> ctx.part.setOrdinaryKeyformValues(null, List.of())));

        assertEquals(19, cases.size());
        for (KeyformCase testCase : cases) {
            verifyKeyformCase(testCase, false);
            verifyKeyformCase(testCase, true);
        }
    }

    private void verifyKeyformCase(final KeyformCase testCase, final boolean veto) throws Exception {
        try (Harness harness = new Harness(List.of(readPermission(true), writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final PermissionCheckedFacadeSupport support = harness.facade.permissionSupport();
            final KeyformContext ctx = new KeyformContext(
                    PermissionCheckedTestWrappers.wrapWarpDeformer(
                            support, new Object(), stubWarpDeformer(new DeformerId("Warp1"), hostCalls, null)),
                    PermissionCheckedTestWrappers.wrapRotationDeformer(
                            support, new Object(), stubRotationDeformer(new DeformerId("Rot1"), hostCalls)),
                    PermissionCheckedTestWrappers.wrapDrawable(
                            support, new Object(), stubDrawable(new ArtMeshId("Mesh1"), hostCalls)),
                    PermissionCheckedTestWrappers.wrapPart(
                            support, new Object(), stubPart(new PartId("Part1"), hostCalls)));

            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<KeyformEditLifecycleEvent.BeforeVeto> capturedVeto = new AtomicReference<>();
            final CountDownLatch afterLatch = new CountDownLatch(1);
            final CountDownLatch semanticAfterLatch = new CountDownLatch(1);
            final List<CubismOperationLifecycleEvent> semanticEvents = new CopyOnWriteArrayList<>();

            harness.broker.subscribe(harness.ownerKey, KeyformEditLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("BeforeVeto");
                capturedVeto.set(event);
                if (veto) {
                    event.cancel("blocked");
                }
            });
            harness.broker.subscribe(harness.ownerKey, KeyformEditLifecycleEvent.Before.class, event -> {
                phases.add("Before");
            });
            harness.broker.subscribe(harness.ownerKey, KeyformEditLifecycleEvent.On.class, event -> {
                phases.add("On");
            });
            harness.broker.subscribe(harness.ownerKey, KeyformEditLifecycleEvent.After.class, event -> {
                phases.add("After:" + event.succeeded());
                afterLatch.countDown();
            });
            harness.broker.subscribe(harness.ownerKey, CubismOperationLifecycleEvent.class, event -> {
                semanticEvents.add(event);
                if (event instanceof CubismOperationLifecycleEvent.After) {
                    semanticAfterLatch.countDown();
                }
            });

            testCase.invocation.accept(ctx);

            assertEquals(testCase.entityKind, capturedVeto.get().entityKind());
            assertEquals(testCase.entityId, capturedVeto.get().entityId());
            assertEquals(testCase.operation, capturedVeto.get().operation());
            assertEquals(testCase.coordinateSummary, capturedVeto.get().coordinateSummary());
            assertEquals(testCase.editCount, capturedVeto.get().editCount());

            if (veto) {
                assertEquals(
                        0,
                        hostCalls.get(),
                        "Vetoed " + testCase.entityKind + "." + testCase.operation + " must not call host");
                assertEquals(List.of("BeforeVeto"), phases);
                harness.drainAsync();
                assertTrue(
                        semanticEvents.isEmpty(),
                        "Vetoed " + testCase.entityKind + "." + testCase.operation
                                + " must emit zero CubismOperationLifecycleEvent");
            } else {
                assertEquals(
                        1,
                        hostCalls.get(),
                        "Admitted " + testCase.entityKind + "." + testCase.operation + " must call host once");
                assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
                assertTrue(semanticAfterLatch.await(5, TimeUnit.SECONDS));
                assertEquals(List.of("BeforeVeto", "Before", "On", "After:true"), phases);
                assertFalse(semanticEvents.isEmpty());
            }
        }
    }

    @Test
    void beforeVetoCallbacksRejectOffThreadAndPostCloseInvocation() throws Exception {
        try (Harness harness = new Harness(List.of(writePermission(true)))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final WarpDeformer warp = PermissionCheckedTestWrappers.wrapWarpDeformer(
                    harness.facade.permissionSupport(),
                    new Object(),
                    stubWarpDeformer(new DeformerId("Warp1"), hostCalls, null));

            final AtomicReference<DeformerShapeLifecycleEvent.BeforeVeto> shapeEventRef = new AtomicReference<>();
            final AtomicBoolean shapeOffThreadRejected = new AtomicBoolean();
            harness.broker.subscribe(harness.ownerKey, DeformerShapeLifecycleEvent.BeforeVeto.class, event -> {
                shapeEventRef.set(event);
                final Thread other = new Thread(() -> {
                    try {
                        event.cancel("off-thread");
                    } catch (IllegalStateException expected) {
                        shapeOffThreadRejected.set(true);
                    }
                });
                other.start();
                try {
                    other.join(5_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });

            warp.smartExpand();
            assertTrue(shapeOffThreadRejected.get(), "DeformerShape BeforeVeto callback must reject off-thread cancel");
            assertThrows(IllegalStateException.class, () -> shapeEventRef.get().cancel("post-close"));

            final AtomicReference<KeyformEditLifecycleEvent.BeforeVeto> keyformEventRef = new AtomicReference<>();
            final AtomicBoolean keyformOffThreadRejected = new AtomicBoolean();
            harness.broker.subscribe(harness.ownerKey, KeyformEditLifecycleEvent.BeforeVeto.class, event -> {
                keyformEventRef.set(event);
                final Thread other = new Thread(() -> {
                    try {
                        event.cancel("off-thread");
                    } catch (IllegalStateException expected) {
                        keyformOffThreadRejected.set(true);
                    }
                });
                other.start();
                try {
                    other.join(5_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });

            warp.setOrdinaryKeyformValues(null, List.of());
            assertTrue(keyformOffThreadRejected.get(), "KeyformEdit BeforeVeto callback must reject off-thread cancel");
            assertThrows(
                    IllegalStateException.class, () -> keyformEventRef.get().cancel("post-close"));
        }
    }

    private static WarpDeformer stubWarpDeformer(
            final DeformerId id, final AtomicInteger hostCalls, final AtomicReference<WarpGrid> currentGrid) {
        return stubWarpDeformer(id, hostCalls, currentGrid, null);
    }

    private static WarpDeformer stubWarpDeformer(
            final DeformerId id,
            final AtomicInteger hostCalls,
            final AtomicReference<WarpGrid> currentGrid,
            final AtomicReference<List<Point2>> receivedCanvasPoints) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "id":
                            return id;
                        case "getOpacity":
                            return 1.0f;
                        case "grid":
                            return currentGrid != null ? currentGrid.get() : new WarpGrid(1, 1, false, List.of());
                        case "setCurrentKeyformCanvasPositions":
                            hostCalls.incrementAndGet();
                            @SuppressWarnings("unchecked")
                            final List<Point2> pts = (List<Point2>) args[1];
                            if (receivedCanvasPoints != null) {
                                receivedCanvasPoints.set(pts);
                            }
                            if (currentGrid != null) {
                                final WarpGrid old = currentGrid.get();
                                currentGrid.set(new WarpGrid(old.rows(), old.columns(), old.quadTransform(), pts));
                            }
                            return null;
                        case "setOriginalShapeAutoRefresh":
                        case "lockOriginalShapeAutoRefresh":
                        case "restoreOriginalShape":
                        case "updateOriginalShape":
                        case "deleteOriginalShape":
                        case "replaceBezierGrid":
                        case "smartExpand":
                        case "reshape":
                        case "setOrdinaryKeyformPositions":
                        case "setOrdinaryKeyformCanvasPositions":
                        case "setOrdinaryKeyformValues":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException(
                                    "Unexpected WarpDeformer call: " + method.getName());
                    }
                });
    }

    private static RotationDeformer stubRotationDeformer(final DeformerId id, final AtomicInteger hostCalls) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "id":
                            return id;
                        case "addRotationParameter":
                        case "setOrdinaryKeyformForms":
                        case "setOrdinaryKeyformValues":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException(
                                    "Unexpected RotationDeformer call: " + method.getName());
                    }
                });
    }

    private static Drawable stubDrawable(final ArtMeshId id, final AtomicInteger hostCalls) {
        final ArtMeshKeyform keyform = (ArtMeshKeyform) Proxy.newProxyInstance(
                ArtMeshKeyform.class.getClassLoader(), new Class<?>[] {ArtMeshKeyform.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "snapshot":
                            return new ArtMeshAuthoringSnapshot.Form(
                                    "form-" + hostCalls.get(), List.of(), hostCalls.get());
                        case "setOpacity":
                        case "setDrawOrder":
                        case "setMultiplyColor":
                        case "setScreenColor":
                        case "setPositions":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException(
                                    "Unexpected ArtMeshKeyform call: " + method.getName());
                    }
                });
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "id":
                            return id;
                        case "ordinaryKeyform":
                            return keyform;
                        case "setOrdinaryKeyformPositions":
                        case "setOrdinaryKeyformDrawOrders":
                        case "setOrdinaryKeyforms":
                        case "setOrdinaryKeyformValues":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException("Unexpected Drawable call: " + method.getName());
                    }
                });
    }

    private static Part stubPart(final PartId id, final AtomicInteger hostCalls) {
        final PartKeyform keyform = (PartKeyform) Proxy.newProxyInstance(
                PartKeyform.class.getClassLoader(), new Class<?>[] {PartKeyform.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setOpacity":
                        case "setDrawOrder":
                        case "setMultiplyColor":
                        case "setScreenColor":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException("Unexpected PartKeyform call: " + method.getName());
                    }
                });
        return (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(), new Class<?>[] {Part.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "id":
                            return id;
                        case "ordinaryKeyform":
                            return keyform;
                        case "setOrdinaryKeyformValues":
                            hostCalls.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException("Unexpected Part call: " + method.getName());
                    }
                });
    }

    private record ShapeCase(
            DeformerShapeLifecycleEvent.Operation operation,
            Optional<Integer> editLevel,
            Optional<Boolean> autoRefresh,
            Consumer<WarpDeformer> invocation) {}

    private record KeyformContext(WarpDeformer warp, RotationDeformer rotation, Drawable drawable, Part part) {}

    private record KeyformCase(
            KeyformEditLifecycleEvent.EntityKind entityKind,
            String entityId,
            KeyformEditLifecycleEvent.Operation operation,
            Optional<String> coordinateSummary,
            int editCount,
            Consumer<KeyformContext> invocation) {}

    private static final class Harness implements AutoCloseable {
        final RuntimeScheduler scheduler;
        final RuntimeEventBroker broker;
        final dev.turboism.core.event.PluginEventOwnerKey ownerKey;
        final EditorObjectLifecycleCoordinator objectLifecycle;
        final PartLifecycleCoordinator partLifecycle;
        final CubismFacadeImpl facade;

        Harness(final List<PluginPermission> permissions) {
            this.scheduler = RuntimeTestKit.scheduler();
            this.broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.keyform.shape.lifecycle");
            owner.activate();
            this.ownerKey = owner.key();

            final SemanticOperationLifecycleCoordinator semanticCoordinator =
                    new SemanticOperationLifecycleCoordinator();
            semanticCoordinator.attachEventBroker(broker);
            this.objectLifecycle = new EditorObjectLifecycleCoordinator(
                    new DrawableLifecycleCoordinator(), new DeformerLifecycleCoordinator(), semanticCoordinator);
            this.objectLifecycle.attachEventBroker(broker);
            this.partLifecycle = new PartLifecycleCoordinator();
            this.partLifecycle.attachEventBroker(broker);

            this.facade = CubismFacadeImpl.builder(
                            emptySource(),
                            new CubismPermissionGate("plugin.test", permissions, ignored -> {}, FIXED_CLOCK))
                    .activeScope(() -> true)
                    .editorObjectLifecycle(objectLifecycle)
                    .partLifecycle(partLifecycle)
                    .build();
        }

        void drainAsync() throws InterruptedException {
            Thread.sleep(25L);
        }

        @Override
        public void close() {
            objectLifecycle.close();
            scheduler.shutdown();
        }
    }
}
