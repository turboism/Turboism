package dev.turboism.adapter.cubism.warpalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.live2d.cubism.view.context.action.DeformBrushActionStub;
import com.live2d.cubism.view.context.action.U$b;
import com.live2d.cubism.view.context.action.h$a;
import java.awt.Canvas;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Regression and performance-invariant tests verifying O(1) per-tick caller stack walks
 * and {@link java.lang.invoke.MethodHandle} reflection caching across Warp drag, Deform Brush,
 * bulk rejection ({@code h$a}), ArtMesh vertex drag, brush weight writes, and green bezier ticks.
 */
final class WarpAltCallerCacheAndReflectionTest {

    @BeforeEach
    void setUp() {
        NativeWarpAltMirrorBridge.uninstall();
        NativeArtMeshSymmetryBridge.service().resetSession();
        NativeWarpAltMirrorBridge.resetPointMoveStackWalkCountForTesting();
        NativeArtMeshSymmetryBridge.resetDragCallerWalkCountForTesting();
    }

    @AfterEach
    void tearDown() {
        NativeArtMeshSymmetryBridge.service().resetSession();
        NativeWarpAltMirrorBridge.uninstall();
    }

    @Test
    void handlePointMoveShortCircuitsWithoutStackWalkWhenNoActiveGestureOrInvalidArgs() {
        final GridFixture fixture = new GridFixture(10, 10);
        NativeWarpAltMirrorBridge.install();
        NativeWarpAltMirrorBridge.setWarpRefClassNameForTesting(GridRef.class.getName());
        NativeWarpAltMirrorBridge.setArmedAxis(1);
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            final GridRef ref = fixture.ref(0);
            final Vec target = new Vec(1.0f, 1.0f);

            // No active left-button gesture: zero stack walks.
            assertFalse(U$b.skipNativePointWrite(ref, target, 1.0f));
            assertEquals(0L, NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting());

            // Start gesture, then pass invalid target/weight: zero stack walks.
            press(fixture.view, fixture.canvas, 0, 0);
            assertFalse(U$b.skipNativePointWrite(ref, null, 1.0f));
            assertFalse(U$b.skipNativePointWrite(ref, target, 0.0f));
            assertFalse(U$b.skipNativePointWrite(ref, target, -0.5f));
            assertFalse(U$b.skipNativePointWrite(ref, target, Float.NaN));
            assertEquals(0L, NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting());
        }
    }

    @Test
    void singleTickMultiPointWarpDragPerformsAtMostOneStackWalkAcrossDragBrushAndRejectedBulk() {
        // 25 x 20 = 500 control points
        final GridFixture fixture = new GridFixture(25, 20);
        final DeformBrushActionStub brush = new DeformBrushActionStub();
        NativeWarpAltMirrorBridge.install();
        NativeWarpAltMirrorBridge.setWarpRefClassNameForTesting(GridRef.class.getName());
        NativeWarpAltMirrorBridge.setArmedAxis(1);
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            press(fixture.view, fixture.canvas, 0, 0);

            // Tick 1: 500 points via single-point drag action U$b -> exactly 1 stack walk.
            drag(fixture.view, fixture.canvas, 1, 1);
            NativeWarpAltMirrorBridge.resetPointMoveStackWalkCountForTesting();
            for (int i = 0; i < fixture.pointCount; i++) {
                final GridRef ref = fixture.ref(i);
                final float oldX = fixture.positions[i * 2];
                final float oldY = fixture.positions[i * 2 + 1];
                final Vec target = new Vec(oldX + 1.0f, oldY + 2.0f);
                if (!U$b.skipNativePointWrite(ref, target, 0.5f)) {
                    fixture.positions[i * 2] = oldX + 0.5f;
                    fixture.positions[i * 2 + 1] = oldY + 1.0f;
                }
            }
            assertEquals(
                    1L,
                    NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting(),
                    "Single drag tick over 500 points must walk the stack once");
            // Top-left (row 0, col 0) moved by (+0.5, +1.0); vertical counterpart (row 19, col 0) mirrors dy -> (+0.5,
            // -1.0).
            final int counterpart0 = 19 * 25;
            assertEquals(0.5f, fixture.positions[0], 1e-5f);
            assertEquals(1.0f, fixture.positions[1], 1e-5f);
            assertEquals(0.5f, fixture.positions[counterpart0 * 2], 1e-5f);
            assertEquals(19.0f - 1.0f, fixture.positions[counterpart0 * 2 + 1], 1e-5f);

            // Tick 2: rejected bulk action h$a over 500 points -> 1 stack walk, cached as DENIED, no mutation.
            drag(fixture.view, fixture.canvas, 2, 2);
            NativeWarpAltMirrorBridge.resetPointMoveStackWalkCountForTesting();
            final float[] snapshotBeforeBulk = fixture.positions.clone();
            for (int i = 0; i < fixture.pointCount; i++) {
                final GridRef ref = fixture.ref(i);
                assertFalse(h$a.skipNativePointWrite(ref, new Vec(99f, 99f), 1.0f));
            }
            assertEquals(
                    1L,
                    NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting(),
                    "Rejected bulk transform over 500 points must walk the stack once");
            assertEquals(snapshotBeforeBulk[counterpart0 * 2], fixture.positions[counterpart0 * 2], 1e-6f);
            assertEquals(snapshotBeforeBulk[counterpart0 * 2 + 1], fixture.positions[counterpart0 * 2 + 1], 1e-6f);

            // Tick 3: diagMouseAction resets caller cache so DeformBrushActionStub is re-evaluated and allowed.
            NativeWarpAltMirrorBridge.diagMouseAction(null, null);
            NativeWarpAltMirrorBridge.resetPointMoveStackWalkCountForTesting();
            for (int i = 0; i < fixture.pointCount; i++) {
                final GridRef ref = fixture.ref(i);
                final float oldX = fixture.positions[i * 2];
                final float oldY = fixture.positions[i * 2 + 1];
                final Vec target = new Vec(oldX + 2.0f, oldY + 2.0f);
                if (!brush.skipNativePointWrite(ref, target, 0.5f)) {
                    fixture.positions[i * 2] = oldX + 1.0f;
                    fixture.positions[i * 2 + 1] = oldY + 1.0f;
                }
            }
            assertEquals(
                    1L,
                    NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting(),
                    "Deform brush tick over 500 points must walk the stack once");
            assertEquals(1.5f, fixture.positions[0], 1e-5f);
            assertEquals(2.0f, fixture.positions[1], 1e-5f);
            assertEquals(1.5f, fixture.positions[counterpart0 * 2], 1e-5f);
            assertEquals(19.0f - 2.0f, fixture.positions[counterpart0 * 2 + 1], 1e-5f);
        }
    }

    @Test
    void singleTickMultiVertexArtMeshDragWalksStackOnceAndResetsPerTick() throws Exception {
        final int vertexCount = 500;
        final float[] positions = new float[vertexCount * 2];
        final int[] pairs = new int[vertexCount];
        for (int i = 0; i < vertexCount / 2; i++) {
            final int left = i;
            final int right = vertexCount - 1 - i;
            positions[left * 2] = -(i + 1.0f);
            positions[left * 2 + 1] = i * 0.5f;
            positions[right * 2] = i + 1.0f;
            positions[right * 2 + 1] = i * 0.5f;
            pairs[left] = right;
            pairs[right] = left;
        }

        final DynamicLoader loader = new DynamicLoader(getClass().getClassLoader());
        final Class<?> vectorClass = loader.define("com.live2d.graphics3d.type.GVector2", makeVectorBytes());
        final Class<?> formClass =
                loader.define("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm", makeFormBytes());
        final Class<?> transformClass = loader.define(
                "com.live2d.doc.selection.ITransformBetweenLocalAndCanvas", makeTransformInterfaceBytes());
        final Class<?> baseClass =
                loader.define("com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef", makeBaseMeshRefBytes());
        final Class<?> exClass =
                loader.define("com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRefEx", makeExMeshRefBytes());

        final Object form = formClass.getConstructor().newInstance();
        final Constructor<?> baseCtor = baseClass.getConstructor(int.class, float[].class, Object.class);
        final Constructor<?> exCtor = exClass.getConstructor(baseClass, transformClass, formClass);
        final Constructor<?> vecCtor = vectorClass.getConstructor(float.class, float.class);

        final Object[] refs = new Object[vertexCount];
        for (int i = 0; i < vertexCount; i++) {
            final Object base = baseCtor.newInstance(i, positions, form);
            refs[i] = exCtor.newInstance(base, null, form);
        }

        NativeWarpAltMirrorBridge.install();
        try (var ignored = NativeArtMeshSymmetryBridge.service().participate()) {
            NativeArtMeshSymmetryBridge.service().setEnabled(true);
            final Object state = createArtMeshState(positions, pairs);
            setArtMeshCurrentState(state);

            NativeArtMeshSymmetryBridge.resetDragCallerWalkCountForTesting();
            for (int i = 0; i < vertexCount; i++) {
                final Object target = vecCtor.newInstance(positions[i * 2] - 2.0f, positions[i * 2 + 1] + 4.0f);
                if (!U$b.skipArtMeshWrite(refs[i], target, 0.5f)) {
                    positions[i * 2] = positions[i * 2] - 1.0f;
                    positions[i * 2 + 1] = positions[i * 2 + 1] + 2.0f;
                }
            }
            assertEquals(
                    1L,
                    NativeArtMeshSymmetryBridge.dragCallerWalkCountForTesting(),
                    "ArtMesh tick over 500 vertices must walk the stack once");
            // Vertex 0 moved from (-1, 0) to (-2, 2); mirrored counterpart (499) moved from (1, 0) to (2, 2).
            assertEquals(-2.0f, positions[0], 1e-5f);
            assertEquals(2.0f, positions[1], 1e-5f);
            assertEquals(2.0f, positions[(vertexCount - 1) * 2], 1e-5f);
            assertEquals(2.0f, positions[(vertexCount - 1) * 2 + 1], 1e-5f);
        }
    }

    @Test
    void warpRefClassCacheRefreshesAcrossTestingClassNameChanges() {
        NativeWarpAltMirrorBridge.install();
        NativeWarpAltMirrorBridge.setArmedAxis(1);
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            // First class name
            NativeWarpAltMirrorBridge.setWarpRefClassNameForTesting(
                    NativeWarpAltMirrorBridgeWeightTest.StubWarpPointRef.class.getName());
            final var source1 = new NativeWarpAltMirrorBridgeWeightTest.StubSource(2, 2);
            final var selector1 = new NativeWarpAltMirrorBridgeWeightTest.StubPointSelector();
            selector1.add(
                    new NativeWarpAltMirrorBridgeWeightTest.StubWarpPointRef(
                            source1, 0, new NativeWarpAltMirrorBridgeWeightTest.StubForm()),
                    0.5f,
                    true);
            assertEquals(1, NativeWarpAltMirrorBridge.weightMirrorAppliedCount());

            // Switch class name dynamically on the same ClassLoader
            NativeWarpAltMirrorBridge.setWarpRefClassNameForTesting(GridRef.class.getName());
            final var fixture = new GridFixture(3, 3);
            final var selector2 = new AltPointSelector();
            NativeWarpAltMirrorBridge.mirrorWeightAdd(selector2, fixture.ref(0), 0.8f, true);
            assertEquals(2, NativeWarpAltMirrorBridge.weightMirrorAppliedCount());
            assertEquals(6, NativeWarpAltMirrorBridge.weightMirrorLastCounterpartIndex());
        }
    }

    @Test
    void greenTickSupportsSwitchingBetween5304AndEarlierDeltaAccessors() {
        final var grid = new NativeWarpAltMirrorBridgeGreenTest.StubGrid(4, 4);
        NativeWarpAltMirrorBridgeGreenTest.StubRef.moves.clear();

        // 5.3.04 uses aK() vector delta and must never call scalar aH().
        NativeWarpAltMirrorBridge.install(
                true, WarpAltMirrorHostProfile.forReviewedVersion("5.3.04").orElseThrow());
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            NativeWarpAltMirrorBridge.setArmedAxis(1);
            final var ref = new NativeWarpAltMirrorBridgeGreenTest.StubRef(
                    grid,
                    new NativeWarpAltMirrorBridgeGreenTest.StubVec(0, 0),
                    grid.pts[2][1],
                    2,
                    1,
                    NativeWarpAltMirrorBridgeGreenTest.StubKind.CONTROL_N,
                    true);
            final var action = new NativeWarpAltMirrorBridgeGreenTest.StubAction(
                    new NativeWarpAltMirrorBridgeGreenTest.StubSelection(ref),
                    1.0f,
                    new NativeWarpAltMirrorBridgeGreenTest.StubVec(4f, 6f));
            for (int tick = 0; tick < 5; tick++) {
                NativeWarpAltMirrorBridge.mirrorGreenTick(action, new NativeWarpAltMirrorBridgeGreenTest.Event5304());
            }
            assertEquals(5, NativeWarpAltMirrorBridgeGreenTest.StubRef.moves.size());
        } finally {
            NativeWarpAltMirrorBridge.uninstall();
        }

        // Earlier profile with aH() against Event5304 (where aH() returns primitive float) must fail closed.
        NativeWarpAltMirrorBridgeGreenTest.StubRef.moves.clear();
        NativeWarpAltMirrorBridge.install(true, WarpAltMirrorHostProfile.reviewed5302And5303());
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            NativeWarpAltMirrorBridge.setArmedAxis(1);
            final var ref = new NativeWarpAltMirrorBridgeGreenTest.StubRef(
                    grid,
                    new NativeWarpAltMirrorBridgeGreenTest.StubVec(0, 0),
                    grid.pts[2][1],
                    2,
                    1,
                    NativeWarpAltMirrorBridgeGreenTest.StubKind.CONTROL_N,
                    true);
            final var action = new NativeWarpAltMirrorBridgeGreenTest.StubAction(
                    new NativeWarpAltMirrorBridgeGreenTest.StubSelection(ref),
                    1.0f,
                    new NativeWarpAltMirrorBridgeGreenTest.StubVec(4f, 6f));
            NativeWarpAltMirrorBridge.mirrorGreenTick(action, new NativeWarpAltMirrorBridgeGreenTest.Event5304());
            assertTrue(
                    NativeWarpAltMirrorBridgeGreenTest.StubRef.moves.isEmpty(),
                    "Primitive delta accessor must fail closed without invoking it");
        } finally {
            NativeWarpAltMirrorBridge.uninstall();
        }
    }

    @Test
    void repeatedWarpDragMovePreservesMirrorSemanticsAcrossBoxedAndPrimitivePairs() {
        NativeWarpAltMirrorBridge.install();
        try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
            // Primitive int IndexPair stub
            NativeWarpAltMirrorBridge.setBinderClassNameForTesting(
                    NativeWarpAltMirrorBridgeTest.StubWarpBinder.class.getName());
            final var primBinder = NativeWarpAltMirrorBridgeTest.StubWarpBinder.square3x3();
            final var primHandler = new NativeWarpAltMirrorBridgeTest.CountingHandler(primBinder);
            primBinder.select(0, 0);

            // Non-Alt high-frequency ticks never touch handler.a()
            final var noAlt = new NativeWarpAltMirrorBridgeTest.StubEvent(false, false);
            for (int tick = 0; tick < 200; tick++) {
                NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                        primHandler, new NativeWarpAltMirrorBridgeTest.StubVector(1.0f + tick * 0.01f, 0.5f), noAlt);
            }
            assertEquals(0, primHandler.binderCalls, "Non-Alt drag ticks must skip binder lookup");
            assertEquals(2.0f, primBinder.grid.get(0).get(2).x, 1e-5f);

            // Sub-epsilon jitter with Alt held leaves counterpart unchanged
            final var altOnly = new NativeWarpAltMirrorBridgeTest.StubEvent(true, false);
            for (int tick = 0; tick < 50; tick++) {
                NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                        primHandler, new NativeWarpAltMirrorBridgeTest.StubVector(5.0e-4f, -5.0e-4f), altOnly);
            }
            assertEquals(2.0f, primBinder.grid.get(0).get(2).x, 1e-5f);
            assertEquals(0.0f, primBinder.grid.get(0).get(2).y, 1e-5f);

            // High-frequency vertical Alt drag ticks (dx=+0.1, dy=+0.2 per tick for 100 ticks)
            for (int tick = 1; tick <= 100; tick++) {
                final float draggedX = primBinder.grid.get(0).get(0).x;
                final float draggedY = primBinder.grid.get(0).get(0).y;
                final var target = new NativeWarpAltMirrorBridgeTest.StubVector(draggedX + 0.1f, draggedY + 0.2f);
                NativeWarpAltMirrorBridge.mirrorWarpDragMove(primHandler, target, altOnly);
                primBinder.grid.get(0).get(0).x = target.x;
                primBinder.grid.get(0).get(0).y = target.y;
            }
            assertEquals(2.0f - 10.0f, primBinder.grid.get(0).get(2).x, 1e-3f);
            assertEquals(0.0f + 20.0f, primBinder.grid.get(0).get(2).y, 1e-3f);

            // Center point (1,1) is self-counterpart and stays untouched
            primBinder.select(1, 1);
            final float beforeCenterX = primBinder.grid.get(1).get(1).x;
            final float beforeCenterY = primBinder.grid.get(1).get(1).y;
            NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                    primHandler, new NativeWarpAltMirrorBridgeTest.StubVector(5.0f, 5.0f), altOnly);
            assertEquals(beforeCenterX, primBinder.grid.get(1).get(1).x, 1e-5f);
            assertEquals(beforeCenterY, primBinder.grid.get(1).get(1).y, 1e-5f);

            // Boxed Integer Pair<Integer, Integer> (Kotlin Pair shape) with horizontal Alt+Shift drag
            NativeWarpAltMirrorBridge.setBinderClassNameForTesting(
                    NativeWarpAltMirrorBridgeTest.BoxedPairWarpBinder.class.getName());
            final var boxedBinder = NativeWarpAltMirrorBridgeTest.BoxedPairWarpBinder.square3x3();
            final var boxedHandler = new NativeWarpAltMirrorBridgeTest.StubHandler(boxedBinder);
            final var altShift = new NativeWarpAltMirrorBridgeTest.StubEvent(true, true);
            boxedBinder.select(0, 2);
            for (int tick = 1; tick <= 50; tick++) {
                final float draggedX = boxedBinder.grid.get(0).get(2).x;
                final float draggedY = boxedBinder.grid.get(0).get(2).y;
                final var target = new NativeWarpAltMirrorBridgeTest.StubVector(draggedX + 0.2f, draggedY + 0.1f);
                NativeWarpAltMirrorBridge.mirrorWarpDragMove(boxedHandler, target, altShift);
                boxedBinder.grid.get(0).get(2).x = target.x;
                boxedBinder.grid.get(0).get(2).y = target.y;
            }
            assertEquals(2.0f + 10.0f, boxedBinder.grid.get(2).get(2).x, 1e-3f);
            assertEquals(2.0f - 5.0f, boxedBinder.grid.get(2).get(2).y, 1e-3f);
        }
    }

    @Test
    void benchmarkSingleTickFor500And2000Points() {
        for (int points : new int[] {500, 2000}) {
            final int cols = points == 500 ? 25 : 50;
            final int rows = points / cols;
            final GridFixture fixture = new GridFixture(cols, rows);
            NativeWarpAltMirrorBridge.install();
            NativeWarpAltMirrorBridge.setWarpRefClassNameForTesting(GridRef.class.getName());
            NativeWarpAltMirrorBridge.setArmedAxis(1);
            try (var ignored = NativeWarpAltMirrorBridge.moveParticipation().participate()) {
                press(fixture.view, fixture.canvas, 0, 0);
                // Warmup ticks
                for (int w = 0; w < 5; w++) {
                    drag(fixture.view, fixture.canvas, w + 1, w + 1);
                    for (int i = 0; i < points; i++) {
                        final GridRef ref = fixture.ref(i);
                        U$b.skipNativePointWrite(ref, new Vec(i * 0.01f, i * 0.01f), 0.5f);
                    }
                }
                final int measuredTicks = 20;
                NativeWarpAltMirrorBridge.resetPointMoveStackWalkCountForTesting();
                final long startNanos = System.nanoTime();
                for (int t = 0; t < measuredTicks; t++) {
                    drag(fixture.view, fixture.canvas, 10 + t, 10 + t);
                    for (int i = 0; i < points; i++) {
                        final GridRef ref = fixture.ref(i);
                        U$b.skipNativePointWrite(ref, new Vec(i * 0.01f + t, i * 0.01f + t), 0.5f);
                    }
                }
                final long elapsedNanos = System.nanoTime() - startNanos;
                final double avgTickMs = (elapsedNanos / (double) measuredTicks) / 1_000_000.0;
                assertEquals(
                        measuredTicks,
                        NativeWarpAltMirrorBridge.pointMoveStackWalkCountForTesting(),
                        "Expected O(1) stack walk per tick for P=" + points);
                assertTrue(avgTickMs >= 0.0);
                System.out.printf("WARP_TICK_BENCH P=%d avgTickMs=%.3f walks=%d%n", points, avgTickMs, measuredTicks);
            } finally {
                NativeWarpAltMirrorBridge.uninstall();
            }
        }
    }

    private static void press(final ViewStub view, final Canvas canvas, final int x, final int y) {
        NativeWarpAltMirrorBridge.filterInput(
                view,
                new MouseEvent(
                        canvas,
                        MouseEvent.MOUSE_PRESSED,
                        0,
                        InputEvent.BUTTON1_DOWN_MASK,
                        x,
                        y,
                        1,
                        false,
                        MouseEvent.BUTTON1));
    }

    private static void drag(final ViewStub view, final Canvas canvas, final int x, final int y) {
        NativeWarpAltMirrorBridge.filterInput(
                view,
                new MouseEvent(canvas, MouseEvent.MOUSE_DRAGGED, 1, InputEvent.BUTTON1_DOWN_MASK, x, y, 0, false));
    }

    private static Object createArtMeshState(final float[] positions, final int[] pairs) throws Exception {
        final Class<?> stateType = Class.forName(NativeArtMeshSymmetryBridge.class.getName() + "$State");
        final Constructor<?> ctor = stateType.getDeclaredConstructor();
        ctor.setAccessible(true);
        final Object state = ctor.newInstance();
        setField(state, "axis", new ArtMeshMirrorAxis(new ArtMeshMirrorAxis.Point(0, 0), false));
        setField(state, "vertexGesture", true);
        setField(state, "movement", new NativeWarpPointGesture.Gesture(new Object(), -100, 0));
        final Class<?> pairingType = Class.forName(NativeArtMeshSymmetryBridge.class.getName() + "$Pairing");
        final Constructor<?> pairingCtor = pairingType.getDeclaredConstructor(int[].class);
        pairingCtor.setAccessible(true);
        final Field pairsField = stateType.getDeclaredField("pairs");
        pairsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<float[], Object> pairMap = (Map<float[], Object>) pairsField.get(state);
        pairMap.put(positions, pairingCtor.newInstance((Object) pairs));
        return state;
    }

    @SuppressWarnings("unchecked")
    private static void setArtMeshCurrentState(final Object state) throws Exception {
        final Field current = NativeArtMeshSymmetryBridge.class.getDeclaredField("CURRENT");
        current.setAccessible(true);
        ((ThreadLocal<Object>) current.get(null)).set(state);
    }

    private static void setField(final Object target, final String name, final Object value) throws Exception {
        final Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    // ---- Warp grid stubs ----

    static final class GridFixture {
        final int cols;
        final int rows;
        final int pointCount;
        final float[] positions;
        final GridSource source;
        final GridForm form;
        final GridRef[] refs;
        final ViewStub view = new ViewStub();
        final Canvas canvas = new Canvas();

        GridFixture(final int cols, final int rows) {
            this.cols = cols;
            this.rows = rows;
            this.pointCount = cols * rows;
            this.positions = new float[pointCount * 2];
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    final int idx = r * cols + c;
                    positions[idx * 2] = c;
                    positions[idx * 2 + 1] = r;
                }
            }
            this.source = new GridSource(cols - 1, rows - 1);
            this.form = new GridForm(positions);
            this.refs = new GridRef[pointCount];
            for (int i = 0; i < pointCount; i++) {
                this.refs[i] = new GridRef(source, i, form);
            }
        }

        GridRef ref(final int index) {
            return refs[index];
        }
    }

    public static final class ViewStub {
        public CameraStub getCameraManager() {
            return new CameraStub();
        }

        public EditModeStub getCurrentEditMode() {
            return new EditModeStub();
        }
    }

    public static final class CameraStub {
        public Vec componentToDocument(final com.live2d.type.CPoint point) {
            return new Vec(point.x(), point.y());
        }
    }

    public static final class EditModeStub {
        public ModelStub getCurrentModel() {
            return new ModelStub();
        }
    }

    public static final class ModelStub {}

    public record Vec(float getX, float getY) {}

    public record GridSource(int getCol, int getRow) {}

    public record GridForm(float[] positions) {}

    public record GridRef(GridSource d, int a, GridForm f) {
        public float[] g() {
            return f.positions();
        }

        public Vec getPosOnCanvas(final ModelStub model) {
            return new Vec(g()[a * 2], g()[a * 2 + 1]);
        }
    }

    static final class AltPointSelector {
        public GridRef getCompatible(final GridRef ref) {
            return null;
        }

        public boolean add(final GridRef ref, final float weight, final boolean reorder) {
            return true;
        }

        public void setWeight(final GridRef ref, final float weight) {}
    }

    // ---- Dynamic ArtMesh bytecode stubs ----

    static final class DynamicLoader extends ClassLoader {
        DynamicLoader(final ClassLoader parent) {
            super(parent);
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    private static byte[] makeVectorBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/graphics3d/type/GVector2", null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "x", "F", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "y", "F", null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.FLOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "x", "F");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.FLOAD, 2);
        mv.visitFieldInsn(Opcodes.PUTFIELD, "com/live2d/graphics3d/type/GVector2", "y", "F");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 3);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getX", "()F", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "com/live2d/graphics3d/type/GVector2", "x", "F");
        mv.visitInsn(Opcodes.FRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getY", "()F", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "com/live2d/graphics3d/type/GVector2", "y", "F");
        mv.visitInsn(Opcodes.FRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] makeFormBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm",
                null,
                "java/lang/Object",
                null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "setUpdated", "()V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] makeBaseMeshRefBytes() {
        final String owner = "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRef";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "idx", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "pos", "[F", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "form", "Ljava/lang/Object;", null, null)
                .visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I[FLjava/lang/Object;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, owner, "idx", "I");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitFieldInsn(Opcodes.PUTFIELD, owner, "pos", "[F");
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitFieldInsn(Opcodes.PUTFIELD, owner, "form", "Ljava/lang/Object;");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(2, 4);
        mv.visitEnd();

        // a() -> int index
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "()I", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, "idx", "I");
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        // h() -> float[] positions
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "h", "()[F", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, owner, "pos", "[F");
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        // i() -> int step
        mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "i", "()I", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        // d() -> source, g() -> form, c() -> coord
        for (String name : new String[] {"d", "g", "c"}) {
            mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()Ljava/lang/Object;", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, owner, "form", "Ljava/lang/Object;");
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(1, 1);
            mv.visitEnd();
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] makeTransformInterfaceBytes() {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                "com/live2d/doc/selection/ITransformBetweenLocalAndCanvas",
                null,
                "java/lang/Object",
                null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] makeExMeshRefBytes() {
        final String base = "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRef";
        final String owner = "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRefEx";
        final String transformDesc = "Lcom/live2d/doc/selection/ITransformBetweenLocalAndCanvas;";
        final String formDesc = "Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm;";
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, base, null);

        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_PUBLIC, "<init>", "(L" + base + ";" + transformDesc + formDesc + ")V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.GETFIELD, base, "idx", "I");
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitFieldInsn(Opcodes.GETFIELD, base, "pos", "[F");
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, base, "<init>", "(I[FLjava/lang/Object;)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(4, 4);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
