package dev.turboism.adapter.cubism.warpalt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Behaviour contract of the drag-tick bridge against stub host-shape classes. The
 * bridge reaches the host purely reflectively and recognises the warp binder by the
 * reviewed class name, so each mirror test points the recognition seam at the stub
 * and the negative tests prove the seam is restored afterwards.
 */
final class NativeWarpAltMirrorBridgeTest {

    @BeforeEach
    void pointRecognitionAtTheStub() {
        RuntimeDiagnostics.clear();
        NativeWarpAltMirrorBridge.setBinderClassNameForTesting(StubWarpBinder.class.getName());
        NativeWarpAltMirrorBridge.install();
    }

    @AfterEach
    void tearDown() {
        NativeWarpAltMirrorBridge.uninstall();
        RuntimeDiagnostics.clear();
    }

    @Test
    void ordinaryInputDoesNotReadHostObjectsOrDispatchPerEventDiagnostics() throws Exception {
        final AtomicInteger records = new AtomicInteger();
        NativeWarpAltMirrorBridge.diagnostics(ignored -> records.incrementAndGet());
        final DiagnosticHost host = new DiagnosticHost();
        final CountingInput input = new CountingInput();

        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 10_000; i++) {
                NativeWarpAltMirrorBridge.diagSetAction(host, input);
                NativeWarpAltMirrorBridge.diagMouseAction(host, input);
                NativeWarpAltMirrorBridge.diagInputEvent(host, host);
                NativeWarpAltMirrorBridge.diagPressHit(input);
                NativeWarpAltMirrorBridge.diagDragDispatch(input);
                NativeWarpAltMirrorBridge.diagMoveSelected(input);
                NativeWarpAltMirrorBridge.diagRoute("MOVE", input);
                NativeWarpAltMirrorBridge.diagPointMove(host);
                NativeWarpAltMirrorBridge.diagStrip("LAYOUT");
            }
        });

        assertEquals(0, records.get(), "normal input must not produce per-event log records");
        assertEquals(0, host.reads, "disabled tracing must not inspect the host for diagnostics");
        assertEquals(0, input.reads, "disabled tracing must not read event modifiers");
    }

    @Test
    void explicitTracingReadsOneModifierSnapshotAndResetsInputRunsOnUninstall() {
        final ArrayList<String> records = new ArrayList<>();
        RuntimeDiagnostics.install((level, component, message, failure) -> records.add(level + ":" + message));
        final DiagnosticHost host = new DiagnosticHost();
        final CountingInput input = new CountingInput();

        NativeWarpAltMirrorBridge.diagMoveSelected(input);
        assertEquals(1, input.reads, "one modifier snapshot supplies Alt, Shift and Ctrl");
        NativeWarpAltMirrorBridge.diagInputEvent(host, host);
        NativeWarpAltMirrorBridge.diagInputEvent(host, host);
        assertEquals(2, host.reads);
        assertEquals(2, records.size(), "identical input kinds are coalesced");
        assertTrue(records.stream().allMatch(record -> record.startsWith("TRACE:")));

        NativeWarpAltMirrorBridge.uninstall();
        NativeWarpAltMirrorBridge.diagInputEvent(host, host);
        assertEquals(3, records.size(), "a new session must not inherit the previous input run");
        assertTrue(records.get(2).contains("INPUT_EVENT kind=MOVE"));
    }

    /** Host-shaped accessors expose diagnostic reads without needing a licensed Editor. */
    public static final class DiagnosticHost {
        int reads;

        public String e() {
            reads++;
            return "MOVE";
        }

        public int h() {
            reads++;
            return 0;
        }

        public float[] g() {
            reads++;
            return new float[] {1, 2};
        }
    }

    private static final class CountingInput extends java.awt.event.MouseEvent {
        int reads;

        CountingInput() {
            this(0);
        }

        CountingInput(final int modifiers) {
            super(new java.awt.Canvas(), MOUSE_DRAGGED, 0, modifiers, 0, 0, 0, false);
            // MouseEvent construction itself reads modifiers; count only hook work.
            reads = 0;
        }

        @Override
        public int getModifiersEx() {
            reads++;
            return super.getModifiersEx();
        }
    }

    @Test
    void verticalAltMirrorsXAndFollowsY() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);
        final var registration = participate();

        // dragged (0,0) at (0,0) moves toward (1.5,0.6): dx=1.5, dy=0.6
        // vertical partner of (0,0) in a 3-wide grid is (0,2) at (2,0):
        // x: 2 - 1.5 = 0.5, y: 0 + 0.6 = 0.6
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(true, false));

        assertEquals(0.5f, binder.grid.get(0).get(2).x, 1.0e-4f);
        assertEquals(0.6f, binder.grid.get(0).get(2).y, 1.0e-4f);
        registration.close();
        assertFalse(NativeWarpAltMirrorBridge.moveParticipation().hasParticipants());
    }

    @Test
    void horizontalAltShiftMirrorsYAndFollowsX() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 2);
        final var registration = participate();

        // dragged (0,2) at (2,0) moves toward (2.4,0.8): dx=0.4, dy=0.8
        // horizontal partner of (0,2) in a 3-tall grid is (2,2) at (2,2):
        // x: 2 + 0.4 = 2.4, y: 2 - 0.8 = 1.2
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(2.4f, 0.8f), new StubEvent(true, true));

        assertEquals(2.4f, binder.grid.get(2).get(2).x, 1.0e-4f);
        assertEquals(1.2f, binder.grid.get(2).get(2).y, 1.0e-4f);
        registration.close();
    }

    @Test
    void onAxisCentrePointHasNoCounterpart() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(1, 1); // exact grid centre, self-partner on both axes
        final var registration = participate();

        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.9f, 1.9f), new StubEvent(true, false));

        assertEquals(0.0f, binder.grid.get(1).get(0).x, 1.0e-4f);
        assertEquals(2.0f, binder.grid.get(1).get(2).x, 1.0e-4f);
        registration.close();
    }

    @Test
    void inertWithoutAltOrWithoutParticipationOrWithoutSelection() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);

        // No participant yet: nothing moves even with Alt held.
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(true, false));
        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);

        final var registration = participate();
        // Alt not held: nothing moves.
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(false, false));
        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);

        // No selected point: nothing moves.
        binder.selectedPointIndex = null;
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(true, false));
        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);

        registration.close();
    }

    @Test
    void subEpsilonJitterDoesNotMirror() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);
        final var registration = participate();

        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(5.0e-4f, 5.0e-4f), new StubEvent(true, false));

        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);
        registration.close();
    }

    @Test
    void recognitionIsByTheReviewedClassNameNotByShape() {
        // Shape alone must not be enough: a handler exposing a binder-shaped object
        // whose class is not the reviewed warp binder must be ignored.
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);
        NativeWarpAltMirrorBridge.resetBinderClassName();
        final var registration = participate();

        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(true, false));

        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);
        registration.close();
    }

    @Test
    void nonWarpBinderHandlerIsIgnored() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);
        final var registration = participate();

        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(new Object()), new StubVector(1.5f, 0.6f), new StubEvent(true, false));

        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);
        registration.close();
    }

    @Test
    void dragMoveWithoutAltNeverTouchesHandlerBinderAndReadsModifiersOnce() {
        final StubWarpBinder binder = StubWarpBinder.square3x3();
        binder.select(0, 0);
        final CountingHandler handler = new CountingHandler(binder);
        final CountingEvent noAltEvent = new CountingEvent(false, false);
        final var registration = participate();

        for (int i = 0; i < 64; i++) {
            NativeWarpAltMirrorBridge.mirrorWarpDragMove(handler, new StubVector(1.5f, 0.6f), noAltEvent);
        }

        assertEquals(0, handler.binderCalls, "non-Alt drag ticks must not invoke handler.a()");
        assertEquals(64, noAltEvent.reads(), "each tick reads at most one modifier snapshot");
        assertEquals(2.0f, binder.grid.get(0).get(2).x, 1.0e-4f);

        final CountingEvent altShiftEvent = new CountingEvent(true, true);
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(handler, new StubVector(1.5f, 0.6f), altShiftEvent);
        assertEquals(1, handler.binderCalls, "Alt+Shift tick resolves handler.a() once");
        assertEquals(1, altShiftEvent.reads(), "Alt+Shift tick reads modifier snapshot once for both flags");
        registration.close();
    }

    @Test
    void boxedIntegerPairAndOutOfBoundsOrNonFiniteInputsBehaveSafely() {
        final BoxedPairWarpBinder binder = BoxedPairWarpBinder.square3x3();
        binder.select(0, 0);
        NativeWarpAltMirrorBridge.setBinderClassNameForTesting(BoxedPairWarpBinder.class.getName());
        final var registration = participate();

        // Boxed Integer Pair<Integer, Integer> (Kotlin Pair shape) mirrors identically.
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.5f, 0.6f), new StubEvent(true, false));
        assertEquals(0.5f, binder.grid.get(0).get(2).x, 1.0e-4f);
        assertEquals(0.6f, binder.grid.get(0).get(2).y, 1.0e-4f);

        // Non-finite position coordinates must be rejected before writing counterpart.
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(Float.NaN, 1.0f), new StubEvent(true, false));
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(1.0f, Float.POSITIVE_INFINITY), new StubEvent(true, false));
        assertEquals(0.5f, binder.grid.get(0).get(2).x, 1.0e-4f);
        assertEquals(0.6f, binder.grid.get(0).get(2).y, 1.0e-4f);

        // Out-of-bounds row/column index from toGridIndex must silently fail closed.
        binder.overridePair = new BoxedIndexPair(99, 0);
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(3.0f, 3.0f), new StubEvent(true, false));
        binder.overridePair = new BoxedIndexPair(-1, 0);
        NativeWarpAltMirrorBridge.mirrorWarpDragMove(
                new StubHandler(binder), new StubVector(3.0f, 3.0f), new StubEvent(true, false));
        assertEquals(0.5f, binder.grid.get(0).get(2).x, 1.0e-4f);
        assertEquals(0.6f, binder.grid.get(0).get(2).y, 1.0e-4f);

        registration.close();
    }

    @Test
    void participationRegistryTracksRegistrations() {
        final RuntimeWarpAltMirrorParticipation participation = NativeWarpAltMirrorBridge.moveParticipation();
        assertFalse(participation.hasParticipants());
        final var first = participation.participate();
        final var second = participation.participate();
        assertTrue(participation.hasParticipants());
        first.close();
        assertTrue(participation.hasParticipants());
        second.close();
        assertFalse(participation.hasParticipants());
    }

    private static dev.turboism.sdk.plugin.Registration participate() {
        return NativeWarpAltMirrorBridge.moveParticipation().participate();
    }

    /** Minimal GVector2 shape: getX/setX, getY/setY. */
    static final class StubVector {
        float x;
        float y;

        StubVector(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public void setX(final float value) {
            this.x = value;
        }

        public float getY() {
            return y;
        }

        public void setY(final float value) {
            this.y = value;
        }
    }

    /** Stores the native AWT event; no obfuscated modifier method is invoked. */
    static final class StubEvent {
        private final java.awt.event.InputEvent input;
        private final boolean alt;
        private final boolean shift;

        StubEvent(final boolean alt, final boolean shift) {
            this.input = new java.awt.event.MouseEvent(
                    new java.awt.Canvas(),
                    java.awt.event.MouseEvent.MOUSE_DRAGGED,
                    0,
                    (alt ? java.awt.event.InputEvent.ALT_DOWN_MASK : 0)
                            | (shift ? java.awt.event.InputEvent.SHIFT_DOWN_MASK : 0),
                    0,
                    0,
                    0,
                    false);
            this.alt = alt;
            this.shift = shift;
        }

        public boolean aA() {
            return alt;
        }

        public boolean aB() {
            return shift;
        }
    }

    /** Minimal WarpBinder shape with the reviewed Kotlin accessors. */
    static final class StubWarpBinder {
        final ArrayList<ArrayList<StubVector>> grid = new ArrayList<>();
        Integer selectedPointIndex;

        static StubWarpBinder square3x3() {
            final StubWarpBinder binder = new StubWarpBinder();
            for (int row = 0; row < 3; row++) {
                final ArrayList<StubVector> points = new ArrayList<>();
                for (int column = 0; column < 3; column++) {
                    points.add(new StubVector(column, row));
                }
                binder.grid.add(points);
            }
            return binder;
        }

        void select(final int row, final int column) {
            selectedPointIndex = row * 3 + column;
        }

        public ArrayList<ArrayList<StubVector>> getGridPoints() {
            return grid;
        }

        public Integer getSelectedPointIndex() {
            return selectedPointIndex;
        }

        public int rowPointSize() {
            return grid.get(0).size();
        }

        public int columnPointSize() {
            return grid.size();
        }

        public IndexPair toGridIndex(final int index) {
            return new IndexPair(index / 3, index % 3);
        }
    }

    static final class IndexPair {
        private final int first;
        private final int second;

        IndexPair(final int first, final int second) {
            this.first = first;
            this.second = second;
        }

        public int getFirst() {
            return first;
        }

        public int getSecond() {
            return second;
        }
    }

    /** Minimal temporaryHandler shape: a() returns the binder. */
    static final class StubHandler {
        private final Object binder;

        StubHandler(final Object binder) {
            this.binder = binder;
        }

        public Object a() {
            return binder;
        }
    }

    /** Counting handler stub to assert non-Alt ticks never resolve handler.a(). */
    static final class CountingHandler {
        private final Object binder;
        int binderCalls;

        CountingHandler(final Object binder) {
            this.binder = binder;
        }

        public Object a() {
            binderCalls++;
            return binder;
        }
    }

    /** Counting event stub exposing a CountingInput AWT event field. */
    static final class CountingEvent {
        private final java.awt.event.InputEvent input;

        CountingEvent(final boolean alt, final boolean shift) {
            this.input = new CountingInput((alt ? java.awt.event.InputEvent.ALT_DOWN_MASK : 0)
                    | (shift ? java.awt.event.InputEvent.SHIFT_DOWN_MASK : 0));
        }

        int reads() {
            return ((CountingInput) input).reads;
        }
    }

    /** Kotlin Pair<Int, Int>-shaped stub returning boxed Integer (erased Object) values. */
    static final class BoxedIndexPair {
        private final Integer first;
        private final Integer second;

        BoxedIndexPair(final Integer first, final Integer second) {
            this.first = first;
            this.second = second;
        }

        public Object getFirst() {
            return first;
        }

        public Object getSecond() {
            return second;
        }
    }

    /** WarpBinder stub returning boxed Integer pairs matching Kotlin Pair<Int, Int>. */
    static final class BoxedPairWarpBinder {
        final ArrayList<ArrayList<StubVector>> grid = new ArrayList<>();
        Integer selectedPointIndex;
        BoxedIndexPair overridePair;

        static BoxedPairWarpBinder square3x3() {
            final BoxedPairWarpBinder binder = new BoxedPairWarpBinder();
            for (int row = 0; row < 3; row++) {
                final ArrayList<StubVector> points = new ArrayList<>();
                for (int column = 0; column < 3; column++) {
                    points.add(new StubVector(column, row));
                }
                binder.grid.add(points);
            }
            return binder;
        }

        void select(final int row, final int column) {
            selectedPointIndex = row * 3 + column;
        }

        public ArrayList<ArrayList<StubVector>> getGridPoints() {
            return grid;
        }

        public Integer getSelectedPointIndex() {
            return selectedPointIndex;
        }

        public int rowPointSize() {
            return grid.get(0).size();
        }

        public int columnPointSize() {
            return grid.size();
        }

        public BoxedIndexPair toGridIndex(final int index) {
            return overridePair != null ? overridePair : new BoxedIndexPair(index / 3, index % 3);
        }
    }
}
