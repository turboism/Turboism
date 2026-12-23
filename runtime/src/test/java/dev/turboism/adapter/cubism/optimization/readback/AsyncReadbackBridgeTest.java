package dev.turboism.adapter.cubism.optimization.readback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.AWTEvent;
import java.awt.EventQueue;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.PaintEvent;
import java.awt.event.WindowEvent;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Behavioural test for the pipelined readback bridge using a fake GL implementation.
 *
 * <p>The fake records one "frame" per asynchronous read and hands the bound pixel-pack buffer back
 * from {@code glMapBuffer}, so the test observes exactly what the panel would paint: the frame that
 * was queued one call earlier. The bridge is reflective, so the fake only needs the public JOGL
 * method names and signatures.</p>
 */
class AsyncReadbackBridgeTest {

    private static final int WIDTH = 4;
    private static final int HEIGHT = 3;
    private static final int GL_PACK_ROW_LENGTH = 0x0D02;
    private static final int GL_PACK_ALIGNMENT = 0x0D05;
    private static final int PIXEL_FORMAT_RED = 0x1903;
    private static final int PIXEL_FORMAT_RGB = 0x1907;
    private static final int PIXEL_FORMAT_RGBA = 0x1908;
    private static final int PIXEL_FORMAT_BGRA = 0x80E1;
    private static final int PIXEL_TYPE_UNSIGNED_BYTE = 0x1401;
    private static final int PIXEL_TYPE_UNSIGNED_SHORT = 0x1403;
    private static final int PIXEL_TYPE_FLOAT = 0x1406;
    private static final int PIXEL_TYPE_UNSIGNED_SHORT_5_6_5 = 0x8363;

    @AfterEach
    void disarm() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(null);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(null);
        AsyncReadbackBridge.uninstall();
    }

    @Test
    void eventQueueInspectionDetectsContinuationBacklogAndTerminalBoundaries() {
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(null));
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith()));
        assertTrue(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith(PaintEvent.PAINT)));
        assertTrue(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith(PaintEvent.UPDATE)));
        assertTrue(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith(MouseEvent.MOUSE_WHEEL)));
        assertTrue(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith(MouseEvent.MOUSE_DRAGGED)));
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(
                queueWith(MouseEvent.MOUSE_WHEEL, MouseEvent.MOUSE_RELEASED)));
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(
                queueWith(MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_RELEASED)));
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(queueWith(PaintEvent.PAINT, FocusEvent.FOCUS_LOST)));
        assertFalse(AsyncReadbackBridge.hasQueuedContinuationEvent(
                queueWith(PaintEvent.PAINT, WindowEvent.WINDOW_DEACTIVATED)));
    }

    @Test
    void activeCanvasDragBypassesPipeliningAndTerminalRepaintsFlushSynchronously() {
        final AtomicBoolean dragging = new AtomicBoolean(false);
        final AtomicBoolean continuationQueued = new AtomicBoolean(false);
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(dragging::get);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(continuationQueued::get);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        // Discrete non-drag repaints without queued continuation stay synchronous and never allocate PBOs.
        final IntBuffer discrete1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, discrete1);
        assertValues(discrete1, 1, "first discrete repaint must deliver exact current frame");
        assertEquals(0, gl.genBufferCalls, "discrete repaint must not allocate PBOs");

        final IntBuffer discrete2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, discrete2);
        assertValues(discrete2, 2, "subsequent discrete repaint must deliver exact current frame");
        assertEquals(0, gl.genBufferCalls, "discrete repaints must not allocate PBOs");

        // Queued non-drag continuation events prime and pipeline asynchronously.
        continuationQueued.set(true);
        final IntBuffer streamPrime = IntBuffer.allocate(WIDTH * HEIGHT + WIDTH);
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, streamPrime);
        assertValues(streamPrime, 3, "first streaming frame must prime synchronously");

        final IntBuffer streamPipe1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, streamPipe1);
        assertValues(streamPipe1, 3, "second streaming frame must deliver pipelined N-1 frame");

        final IntBuffer streamPipe2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, streamPipe2);
        assertValues(streamPipe2, 4, "steady non-drag streaming continues 1-frame pipelining");

        // Active canvas drag overrides continuation backlog for zero-lag frame N pixels.
        dragging.set(true);
        final IntBuffer drag1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, drag1);
        assertValues(drag1, 6, "active drag must deliver exact current frame with zero lag");

        final IntBuffer drag2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, drag2);
        assertValues(drag2, 7, "subsequent drag frames stay synchronous with zero lag");

        // Drag release with drained queue delivers exact frame N synchronously.
        dragging.set(false);
        continuationQueued.set(false);
        final IntBuffer release = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, release);
        assertValues(release, 8, "drag release must deliver exact current frame synchronously");

        // Resuming queued non-drag streaming re-primes cleanly via savedPrime without reallocating PBOs.
        continuationQueued.set(true);
        final IntBuffer resumePrime = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, resumePrime);
        assertValues(resumePrime, 9, "first resumed stream frame re-primes synchronously via savedPrime");

        final IntBuffer resumeSaved = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, resumeSaved);
        assertValues(resumeSaved, 9, "second resumed stream frame delivers saved re-prime frame without GPU mapping");

        final IntBuffer resumed = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, resumed);
        assertValues(resumed, 10, "next map must deliver the frame queued after re-prime");

        // Final frame when continuation queue drains immediately flushes exact frame N synchronously.
        continuationQueued.set(false);
        final IntBuffer tail = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, tail);
        assertValues(tail, 12, "terminal repaint must flush exact current frame synchronously");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(2L, stats.get("dragBypassed"));
        assertEquals(5L, stats.get("asyncReads"), "re-prime must not queue a second copy of the synchronous frame");
        assertEquals(3L, stats.get("maps"), "the saved re-prime frame needs no GPU mapping");
        assertEquals(1, gl.genBufferCalls, "PBOs must be allocated only once for the context");
        assertEquals(0, gl.deleteBufferCalls);
        assertEquals(2, gl.liveBufferCount());
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
        assertEquals(0L, stats.get("mismatched"));
    }

    @Test
    void deliversThePreviousFrameDuringContinuousNonDragStreamingAndNeverFallsBack() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer first = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, first);
        assertValues(first, 1, "first paint must be the real current frame");

        final IntBuffer second = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, second);
        assertValues(second, 1, "second paint must deliver the frame queued one call earlier");

        final IntBuffer third = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, third);
        assertValues(third, 2, "third paint must deliver the second frame");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(1L, stats.get("active"));
        assertEquals(3L, stats.get("calls"));
        assertEquals(3L, stats.get("asyncReads"));
        assertEquals(2L, stats.get("maps"));
        assertEquals(1L, stats.get("syncReads"), "only the priming paint reads synchronously");
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
    }

    @Test
    void inactiveBridgeReadsSynchronously() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        final FakeGl gl = new FakeGl();
        final IntBuffer first = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, first);
        assertValues(first, 1, "an inactive bridge must pass the real frame through");
        assertEquals(0L, AsyncReadbackBridge.snapshot().get("asyncReads"));
        assertEquals(0, gl.genBufferCalls);
    }

    @Test
    void resizeReallocatesAndReprimes() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());

        final IntBuffer resized = IntBuffer.allocate(WIDTH * HEIGHT * 2);
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT * 2, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, resized);
        assertValues(resized, 3, "a resize must prime the new buffers with the current frame");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(2L, stats.get("syncReads"), "initial prime plus resize prime");
        assertEquals(2, gl.genBufferCalls, "resize must allocate a fresh pair of PBOs");
        assertEquals(1, gl.deleteBufferCalls, "resize must delete the previous pair of PBOs");
        assertEquals(2, gl.liveBufferCount());
    }

    @Test
    void multiContextInterleavingIsolatesPboStateWithoutLeaksOrRepriming() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl glA = new FakeGl();
        final FakeGl glB = new FakeGl();

        final IntBuffer a1 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, a1);
        assertValues(a1, 1, "glA first frame primes synchronously");

        final IntBuffer b1 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b1);
        assertValues(b1, 1, "glB first frame primes synchronously");

        final IntBuffer a2 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, a2);
        assertValues(a2, 1, "glA second frame must pipeline without re-priming after glB painted");

        final IntBuffer b2 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b2);
        assertValues(b2, 1, "glB second frame must pipeline without re-priming after glA painted");

        final IntBuffer a3 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, a3);
        assertValues(a3, 2, "glA third frame delivers glA frame 2");

        final IntBuffer b3 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b3);
        assertValues(b3, 2, "glB third frame delivers glB frame 2");

        assertEquals(1, glA.genBufferCalls, "glA must allocate PBOs once");
        assertEquals(0, glA.deleteBufferCalls, "glA must not leak or recreate PBOs on context switch");
        assertEquals(2, glA.liveBufferCount());
        assertEquals(1, glB.genBufferCalls, "glB must allocate PBOs once");
        assertEquals(0, glB.deleteBufferCalls, "glB must not leak or recreate PBOs on context switch");
        assertEquals(2, glB.liveBufferCount());

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(2L, stats.get("syncReads"), "only one priming read per GL context");
        assertEquals(4L, stats.get("maps"));
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
    }

    @Test
    void nullMapBufferPermanentlyFallsBackForFailedContextOnly() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl broken = new FakeGl();
        final FakeGl healthy = new FakeGl();

        final IntBuffer b1 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b1);
        assertValues(b1, 1, "broken context primes normally on first frame");

        final IntBuffer h1 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, h1);
        assertValues(h1, 1, "healthy context primes normally");

        broken.returnNullOnMap = true;
        final IntBuffer b2 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b2);
        assertValues(b2, 2, "null mapBuffer must fall back to synchronous current frame");
        assertEquals(0, broken.bound, "pixel-pack buffer must be unbound after null map failure");
        assertEquals(1, broken.deleteBufferCalls, "allocated PBOs must be deleted once on map failure");
        assertEquals(0, broken.liveBufferCount(), "no PBOs should remain allocated on failed context");

        // Even if mapBuffer would succeed later, the failed context stays permanently synchronous.
        broken.returnNullOnMap = false;
        final IntBuffer b3 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b3);
        assertValues(b3, 3, "failed context must remain permanently on synchronous fallback");

        final IntBuffer b4 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, b4);
        assertValues(b4, 4, "failed context must never re-enter pipelining");

        assertEquals(1, broken.genBufferCalls, "failed context must never re-allocate PBOs");
        assertEquals(1, broken.deleteBufferCalls, "failed context must delete PBOs only once");
        assertEquals(0, broken.liveBufferCount());

        // The other GL context remains completely unaffected and keeps pipelining.
        final IntBuffer h2 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, h2);
        assertValues(h2, 1, "healthy context must continue pipelining N-1");
        final IntBuffer h3 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, h3);
        assertValues(h3, 2, "healthy context must continue pipelining frame 2");
        assertEquals(1, healthy.genBufferCalls);
        assertEquals(0, healthy.deleteBufferCalls);
        assertEquals(2, healthy.liveBufferCount());

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(3L, stats.get("fallbacks"), "initial map failure plus two permanent fallback frames");
        assertEquals(2L, stats.get("maps"), "only the healthy context mapped buffers");
    }

    @Test
    void verificationMismatchPermanentlyFallsBackAndDeletesBuffersOnce() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer f1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f1);
        assertValues(f1, 1, "first frame primes synchronously");

        gl.corruptMappedPixels = true;
        final IntBuffer f2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f2);
        assertEquals(0, gl.bound, "pixel-pack buffer must be unbound after verification mismatch");
        assertEquals(1, gl.deleteBufferCalls, "verification mismatch must delete PBOs once");
        assertEquals(0, gl.liveBufferCount());

        gl.corruptMappedPixels = false;
        final IntBuffer f3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f3);
        assertValues(f3, 3, "mismatched context must permanently read synchronously");

        final IntBuffer f4 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f4);
        assertValues(f4, 4, "mismatched context must not retry pipelining");

        assertEquals(1, gl.genBufferCalls, "mismatched context must never re-allocate PBOs");
        assertEquals(1, gl.deleteBufferCalls, "mismatched context must delete PBOs only once");
        assertEquals(0, gl.liveBufferCount());

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(1L, stats.get("failures"));
        assertTrue(stats.get("mismatched") > 0L);
        assertEquals(2L, stats.get("fallbacks"));
    }

    @Test
    void nonFatalExceptionDuringPipeliningCleansUpAndFallsBackPermanently() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer f1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f1);
        assertValues(f1, 1, "first frame primes synchronously");

        gl.throwOnAsyncRead = true;
        gl.throwOnDeleteBuffers = true;
        final IntBuffer f2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f2);
        assertValues(f2, 2, "exception during pipelining must still deliver current frame synchronously");
        assertEquals(0, gl.bound, "pixel-pack buffer must be unbound on exception");
        assertEquals(1, gl.deleteBufferCalls, "cleanup must attempt deleteBuffers once even if it throws");

        gl.throwOnAsyncRead = false;
        gl.throwOnDeleteBuffers = false;
        final IntBuffer f3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f3);
        assertValues(f3, 3, "context that threw must remain permanently synchronous");
        assertEquals(1, gl.genBufferCalls, "context that threw must not re-allocate PBOs");
        assertEquals(1, gl.deleteBufferCalls, "context that threw must not call deleteBuffers again");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(1L, stats.get("failures"));
        assertEquals(2L, stats.get("fallbacks"));
    }

    private static EventQueue queueWith(final int... eventIds) {
        final Set<Integer> present = new java.util.HashSet<>();
        for (final int id : eventIds) {
            present.add(id);
        }
        return new EventQueue() {
            @Override
            public AWTEvent peekEvent(final int id) {
                return present.contains(id) ? new AWTEvent(this, id) {} : null;
            }
        };
    }

    private static IntBuffer frameBuffer() {
        return IntBuffer.allocate(WIDTH * HEIGHT);
    }

    private static void assertValues(final IntBuffer buffer, final int expected, final String message) {
        for (int i = 0; i < buffer.capacity(); i++) {
            assertEquals(expected, buffer.get(i), message + " (index " + i + ")");
        }
        assertEquals(0, buffer.position(), "delivered buffers must be rewound");
    }

    /** Minimal GL surface: one frame counter, one bound buffer name, direct pixel-pack buffers. */
    public static final class FakeGl {
        private final Map<Integer, ByteBuffer> pixelPacks = new HashMap<>();
        private int nextName = 1;
        private int bound;
        private int frame;
        private int currentFrame;
        private boolean asyncQueuedForCurrentFrame;
        private int genBufferCalls;
        private int deleteBufferCalls;
        private boolean returnNullOnMap;
        private boolean corruptMappedPixels;
        private boolean throwOnAsyncRead;
        private boolean throwOnDeleteBuffers;

        int liveBufferCount() {
            return pixelPacks.size();
        }

        public void glBindBuffer(final int target, final int name) {
            bound = name;
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final long offset) {
            if (throwOnAsyncRead) {
                throw new IllegalStateException("simulated driver error during async readPixels");
            }
            currentFrame = ++frame;
            asyncQueuedForCurrentFrame = true;
            final ByteBuffer pixels = pixelPacks.get(bound);
            if (pixels == null) {
                throw new IllegalStateException("pixel-pack buffer not allocated: " + bound);
            }
            fill(pixels, currentFrame);
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final Buffer destination) {
            if (!asyncQueuedForCurrentFrame) {
                currentFrame = ++frame;
            }
            asyncQueuedForCurrentFrame = false;
            destination.position(0);
            if (destination instanceof IntBuffer ints) {
                for (int i = 0; i < ints.capacity(); i++) {
                    ints.put(i, currentFrame);
                }
            } else {
                throw new IllegalStateException("unexpected destination: " + destination.getClass());
            }
        }

        public ByteBuffer glMapBuffer(final int target, final int access) {
            if (returnNullOnMap) {
                return null;
            }
            asyncQueuedForCurrentFrame = false;
            final ByteBuffer pixels = pixelPacks.get(bound);
            if (corruptMappedPixels && pixels != null) {
                final ByteBuffer corrupted = ByteBuffer.allocateDirect(pixels.capacity());
                fill(corrupted, 9999);
                return corrupted;
            }
            return pixels;
        }

        public boolean glUnmapBuffer(final int target) {
            return true;
        }

        public void glGenBuffers(final int count, final int[] names, final int offset) {
            genBufferCalls++;
            for (int i = 0; i < count; i++) {
                names[offset + i] = nextName++;
            }
        }

        public void glBufferData(final int target, final long size, final Buffer data, final int usage) {
            final ByteBuffer pixels = ByteBuffer.allocateDirect((int) size);
            fill(pixels, 0);
            pixelPacks.put(bound, pixels);
        }

        public void glDeleteBuffers(final int count, final int[] names, final int offset) {
            deleteBufferCalls++;
            if (throwOnDeleteBuffers) {
                throw new IllegalStateException("simulated driver error during glDeleteBuffers");
            }
            for (int i = 0; i < count; i++) {
                pixelPacks.remove(names[offset + i]);
            }
        }

        private static void fill(final ByteBuffer pixels, final int value) {
            final IntBuffer ints =
                    pixels.order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
            for (int i = 0; i < ints.capacity(); i++) {
                ints.put(i, value);
            }
        }
    }

    @Test
    void snapshotIsPublishedWhileInstalled() {
        AsyncReadbackBridge.install();
        assertTrue(
                System.getProperties().get(AsyncReadbackBridge.STATS_PROPERTY)
                        instanceof java.util.function.Supplier<?>);
        AsyncReadbackBridge.uninstall();
        assertEquals(null, System.getProperties().get(AsyncReadbackBridge.STATS_PROPERTY));
    }

    @Test
    void nonFourByteFormatsAndRowAlignmentSizeAndCopyAccurately() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();

        // 3x2 RGB UNSIGNED_BYTE (3 BPP): rowBytes=9, default alignment=4 -> stride=12 -> 24 bytes.
        final ConfigurableGl rgbDefaultAlign = new ConfigurableGl(false);
        final ByteBuffer rgb1 = ByteBuffer.allocate(24);
        AsyncReadbackBridge.read(rgbDefaultAlign, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, rgb1);
        assertEquals(24L, rgbDefaultAlign.lastBufferDataSize, "default alignment=4 must pad 9-byte rows to 12 bytes");
        assertByteFill(rgb1, 24, (byte) 1, "prime frame must deliver frame 1 bytes");

        final ByteBuffer rgb2 = ByteBuffer.allocate(24);
        AsyncReadbackBridge.read(rgbDefaultAlign, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, rgb2);
        assertByteFill(rgb2, 24, (byte) 1, "second frame must deliver pipelined frame 1 bytes");

        final ByteBuffer rgb3 = ByteBuffer.allocate(24);
        AsyncReadbackBridge.read(rgbDefaultAlign, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, rgb3);
        assertByteFill(rgb3, 24, (byte) 2, "third frame must deliver pipelined frame 2 bytes");

        // Custom GL_PACK_ALIGNMENT=1 -> 3x2 RGB = 18 bytes; alignment=8 -> stride=16 -> 32 bytes.
        final ConfigurableGl customAlign = new ConfigurableGl(true);
        customAlign.packAlignment = 1;
        final ByteBuffer packed1 = ByteBuffer.allocate(18);
        AsyncReadbackBridge.read(customAlign, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, packed1);
        assertEquals(18L, customAlign.lastBufferDataSize, "alignment=1 must allocate exact 18 bytes");
        assertByteFill(packed1, 18, (byte) 1, "alignment=1 prime frame");

        customAlign.packAlignment = 8;
        final ByteBuffer aligned8 = ByteBuffer.allocate(32);
        AsyncReadbackBridge.read(customAlign, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, aligned8);
        assertEquals(32L, customAlign.lastBufferDataSize, "alignment=8 must pad 9-byte rows to 16 bytes");
        assertByteFill(aligned8, 32, (byte) 2, "alignment=8 re-prime frame");

        // 2x2 RGBA UNSIGNED_SHORT (8 BPP) into ShortBuffer (16 shorts = 32 bytes).
        final ConfigurableGl rgba16 = new ConfigurableGl(true);
        final ShortBuffer s1 = ShortBuffer.allocate(16);
        final ShortBuffer s2 = ShortBuffer.allocate(16);
        final ShortBuffer s3 = ShortBuffer.allocate(16);
        AsyncReadbackBridge.read(rgba16, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_UNSIGNED_SHORT, s1);
        assertEquals(32L, rgba16.lastBufferDataSize, "RGBA UNSIGNED_SHORT must allocate 8 bytes per pixel");
        assertShortFill(s1, 16, (short) 1, "ShortBuffer prime");
        AsyncReadbackBridge.read(rgba16, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_UNSIGNED_SHORT, s2);
        assertShortFill(s2, 16, (short) 1, "ShortBuffer pipelined frame 1");
        AsyncReadbackBridge.read(rgba16, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_UNSIGNED_SHORT, s3);
        assertShortFill(s3, 16, (short) 2, "ShortBuffer pipelined frame 2");

        // 2x2 RGBA FLOAT (16 BPP) into FloatBuffer (16 floats = 64 bytes).
        final ConfigurableGl rgbaFloat = new ConfigurableGl(true);
        final FloatBuffer fl1 = FloatBuffer.allocate(16);
        final FloatBuffer fl2 = FloatBuffer.allocate(16);
        final FloatBuffer fl3 = FloatBuffer.allocate(16);
        AsyncReadbackBridge.read(rgbaFloat, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_FLOAT, fl1);
        assertEquals(64L, rgbaFloat.lastBufferDataSize, "RGBA FLOAT must allocate 16 bytes per pixel");
        assertFloatFill(fl1, 16, 1.0f, "FloatBuffer prime");
        AsyncReadbackBridge.read(rgbaFloat, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_FLOAT, fl2);
        assertFloatFill(fl2, 16, 1.0f, "FloatBuffer pipelined frame 1");
        AsyncReadbackBridge.read(rgbaFloat, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_FLOAT, fl3);
        assertFloatFill(fl3, 16, 2.0f, "FloatBuffer pipelined frame 2");

        // Packed RGB565 (2 BPP): 2x2 -> rowBytes=4, stride=4 -> 8 bytes = 4 shorts.
        final ConfigurableGl rgb565 = new ConfigurableGl(true);
        final ShortBuffer p1 = ShortBuffer.allocate(4);
        final ShortBuffer p2 = ShortBuffer.allocate(4);
        AsyncReadbackBridge.read(rgb565, 0, 0, 2, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_SHORT_5_6_5, p1);
        assertEquals(8L, rgb565.lastBufferDataSize, "RGB565 must allocate 2 bytes per pixel");
        AsyncReadbackBridge.read(rgb565, 0, 0, 2, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_SHORT_5_6_5, p2);
        assertShortFill(p2, 4, (short) 1, "RGB565 pipelined frame 1");

        // 1 BPP GL_RED UNSIGNED_BYTE with alignment=1: 3x1 = 3 bytes.
        final ConfigurableGl red1 = new ConfigurableGl(true);
        red1.packAlignment = 1;
        final ByteBuffer r1 = ByteBuffer.allocate(3);
        final ByteBuffer r2 = ByteBuffer.allocate(3);
        AsyncReadbackBridge.read(red1, 0, 0, 3, 1, PIXEL_FORMAT_RED, PIXEL_TYPE_UNSIGNED_BYTE, r1);
        assertEquals(3L, red1.lastBufferDataSize, "1 BPP RED with alignment=1 must allocate 3 bytes");
        AsyncReadbackBridge.read(red1, 0, 0, 3, 1, PIXEL_FORMAT_RED, PIXEL_TYPE_UNSIGNED_BYTE, r2);
        assertByteFill(r2, 3, (byte) 1, "1 BPP RED pipelined frame 1");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
    }

    @Test
    void undersizedBuffersAndInvalidParametersFallBackWithoutFailingContext() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final ConfigurableGl gl = new ConfigurableGl(true);

        // 1. Undersized ByteBuffer for 3x2 RGB (needs 24 bytes with alignment=4).
        final ByteBuffer smallBytes = ByteBuffer.allocate(18);
        AsyncReadbackBridge.read(gl, 0, 0, 3, 2, PIXEL_FORMAT_RGB, PIXEL_TYPE_UNSIGNED_BYTE, smallBytes);
        assertByteFill(smallBytes, 18, (byte) 1, "undersized ByteBuffer falls back synchronously");

        // 2. Undersized IntBuffer for 4x3 BGRA (needs 12 ints).
        final IntBuffer smallInts = IntBuffer.allocate(4);
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, smallInts);
        assertValues(smallInts, 2, "undersized IntBuffer falls back synchronously");

        // 3. Undersized ShortBuffer for 2x2 RGBA UNSIGNED_SHORT (needs 16 shorts).
        final ShortBuffer smallShorts = ShortBuffer.allocate(8);
        AsyncReadbackBridge.read(gl, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_UNSIGNED_SHORT, smallShorts);
        assertShortFill(smallShorts, 8, (short) 3, "undersized ShortBuffer falls back synchronously");

        // 4. Undersized FloatBuffer for 2x2 RGBA FLOAT (needs 16 floats).
        final FloatBuffer smallFloats = FloatBuffer.allocate(4);
        AsyncReadbackBridge.read(gl, 0, 0, 2, 2, PIXEL_FORMAT_RGBA, PIXEL_TYPE_FLOAT, smallFloats);
        assertFloatFill(smallFloats, 4, 4.0f, "undersized FloatBuffer falls back synchronously");

        // 5. Non-positive dimensions.
        AsyncReadbackBridge.read(gl, 0, 0, 0, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, -1, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());

        // 6. Overflowing dimensions.
        AsyncReadbackBridge.read(
                gl, 0, 0, 1_000_000, 1_000_000, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());

        // 7. Unknown format / type.
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x9999, PIXEL_TYPE_UNSIGNED_BYTE, frameBuffer());
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, 0x9999, frameBuffer());

        // 8. Non-zero GL_PACK_ROW_LENGTH.
        gl.packRowLength = 16;
        final IntBuffer rowLenBuf = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, rowLenBuf);
        assertValues(rowLenBuf, 10, "non-zero GL_PACK_ROW_LENGTH must fall back synchronously");
        gl.packRowLength = 0;

        assertEquals(0, gl.genBufferCalls, "none of the invalid reads should have allocated PBOs");

        // Context must NOT be permanently failed: subsequent valid reads still pipeline!
        final IntBuffer valid1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, valid1);
        assertValues(valid1, 11, "valid read after fallbacks must prime synchronously");

        final IntBuffer valid2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, valid2);
        assertValues(valid2, 11, "subsequent valid read must pipeline frame 11");

        final IntBuffer valid3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, valid3);
        assertValues(valid3, 12, "subsequent valid read must pipeline frame 12");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(10L, stats.get("fallbacks"), "each invalid call must count as a fallback");
        assertEquals(0L, stats.get("failures"), "fail-closed fallbacks must not mark context failures");
        assertEquals(2L, stats.get("maps"));
        assertEquals(1, gl.genBufferCalls);
    }

    @Test
    void movingOriginReprimesSynchronouslyWithoutStalePixelsOrPboReallocation() {
        final AtomicBoolean continuationQueued = new AtomicBoolean(true);
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(continuationQueued::get);
        AsyncReadbackBridge.install();
        final ConfigurableGl gl = new ConfigurableGl(true);
        gl.encodeOriginInPixels = true;

        // Prime and pipeline at (0, 0).
        final IntBuffer f1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f1);
        assertValues(f1, ConfigurableGl.encodePixel(0, 0, 1), "initial prime at (0, 0)");

        final IntBuffer f2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, f2);
        assertValues(f2, ConfigurableGl.encodePixel(0, 0, 1), "pipelined frame 1 at (0, 0)");

        // Move origin to (10, 20) with identical width and height: must re-prime synchronously, not deliver (0, 0).
        final IntBuffer moved1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 10, 20, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, moved1);
        assertValues(moved1, ConfigurableGl.encodePixel(10, 20, 3), "origin move must deliver fresh (10, 20) frame");
        assertEquals(1, gl.genBufferCalls, "origin move with same dimensions must reuse existing PBOs");

        final IntBuffer moved2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 10, 20, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, moved2);
        assertValues(moved2, ConfigurableGl.encodePixel(10, 20, 3), "second read at (10, 20) pipelines frame 3");

        // Trigger savedPrime at (10, 20): drain queue -> resume at (10, 20) -> then immediately move to (30, 40).
        continuationQueued.set(false);
        final IntBuffer terminal = frameBuffer();
        AsyncReadbackBridge.read(gl, 10, 20, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, terminal);
        assertValues(terminal, ConfigurableGl.encodePixel(10, 20, 5), "terminal flush at (10, 20)");

        continuationQueued.set(true);
        final IntBuffer resumeSavedPrime = frameBuffer();
        AsyncReadbackBridge.read(
                gl, 10, 20, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, resumeSavedPrime);
        assertValues(resumeSavedPrime, ConfigurableGl.encodePixel(10, 20, 6), "savedPrime at (10, 20)");

        // Next call moves to (30, 40): must NOT return stale savedPrime from (10, 20)!
        final IntBuffer movedAfterSavedPrime = frameBuffer();
        AsyncReadbackBridge.read(
                gl, 30, 40, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, movedAfterSavedPrime);
        assertValues(
                movedAfterSavedPrime,
                ConfigurableGl.encodePixel(30, 40, 7),
                "origin move after savedPrime must deliver fresh (30, 40) pixels");
        assertEquals(1, gl.genBufferCalls, "origin move must still reuse existing PBOs");

        // Swapping width and height (4x3 -> 3x4, same byte size) must reallocate PBOs and re-prime.
        final IntBuffer swapped = frameBuffer();
        AsyncReadbackBridge.read(gl, 30, 40, HEIGHT, WIDTH, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, swapped);
        assertValues(swapped, ConfigurableGl.encodePixel(30, 40, 8), "dimension swap must re-prime synchronously");
        assertEquals(2, gl.genBufferCalls, "dimension swap must reallocate PBOs");
        assertEquals(1, gl.deleteBufferCalls, "dimension swap must delete previous PBOs");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
        assertEquals(0L, stats.get("mismatched"));
    }

    @Test
    void concurrentMixedGlClassesShareCacheWithoutRaces() throws Exception {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> false);
        AsyncReadbackBridge.setContinuationEventSupplierForTest(() -> true);
        AsyncReadbackBridge.install();

        final int threadCount = 6;
        final int iterations = 100;
        final ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch ready = new CountDownLatch(threadCount);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threadCount; t++) {
                final int worker = t;
                futures.add(pool.submit(() -> {
                    final Object gl =
                            switch (worker % 3) {
                                case 0 -> new FakeGl();
                                case 1 -> new ConfigurableGl(true);
                                default -> new AlternateFakeGl();
                            };
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    for (int i = 0; i < iterations; i++) {
                        final IntBuffer out = frameBuffer();
                        AsyncReadbackBridge.read(
                                gl, 0, 0, WIDTH, HEIGHT, PIXEL_FORMAT_BGRA, PIXEL_TYPE_UNSIGNED_BYTE, out);
                        assertTrue(out.get(0) > 0, "expected valid frame data");
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (final Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals((long) threadCount * iterations, stats.get("calls"));
        assertEquals(0L, stats.get("failures"), "concurrent distinct GL classes must never race in GlCalls");
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("mismatched"));
    }

    private static void assertByteFill(
            final ByteBuffer buffer, final int expectedBytes, final byte expected, final String message) {
        for (int i = 0; i < expectedBytes; i++) {
            assertEquals(expected, buffer.get(i), message + " (byte " + i + ")");
        }
        assertEquals(0, buffer.position(), "delivered ByteBuffer must be rewound");
    }

    private static void assertShortFill(
            final ShortBuffer buffer, final int expectedShorts, final short expected, final String message) {
        for (int i = 0; i < expectedShorts; i++) {
            assertEquals(expected, buffer.get(i), message + " (short " + i + ")");
        }
        assertEquals(0, buffer.position(), "delivered ShortBuffer must be rewound");
    }

    private static void assertFloatFill(
            final FloatBuffer buffer, final int expectedFloats, final float expected, final String message) {
        for (int i = 0; i < expectedFloats; i++) {
            assertEquals(expected, buffer.get(i), message + " (float " + i + ")");
        }
        assertEquals(0, buffer.position(), "delivered FloatBuffer must be rewound");
    }

    /** Second distinct GL class with full format/buffer/alignment support for sizing and origin tests. */
    public static final class ConfigurableGl {
        private final Map<Integer, ByteBuffer> pixelPacks = new HashMap<>();
        private final boolean exposeGetIntegerv;
        private int nextName = 1;
        private int bound;
        private int frame;
        private int currentFrame;
        private boolean asyncQueuedForCurrentFrame;
        int genBufferCalls;
        int deleteBufferCalls;
        long lastBufferDataSize;
        int packAlignment = 4;
        int packRowLength;
        boolean encodeOriginInPixels;

        ConfigurableGl(final boolean exposeGetIntegerv) {
            this.exposeGetIntegerv = exposeGetIntegerv;
        }

        static int encodePixel(final int x, final int y, final int frame) {
            return (x << 16) | (y << 8) | frame;
        }

        public void glGetIntegerv(final int pname, final int[] params, final int offset) {
            if (!exposeGetIntegerv) {
                return;
            }
            if (pname == GL_PACK_ALIGNMENT) {
                params[offset] = packAlignment;
            } else if (pname == GL_PACK_ROW_LENGTH) {
                params[offset] = packRowLength;
            }
        }

        public void glBindBuffer(final int target, final int name) {
            bound = name;
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final long offset) {
            currentFrame = ++frame;
            asyncQueuedForCurrentFrame = true;
            final ByteBuffer pixels = pixelPacks.get(bound);
            if (pixels == null) {
                throw new IllegalStateException("pixel-pack buffer not allocated: " + bound);
            }
            fillByType(pixels, x, y, format, type, currentFrame);
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final Buffer destination) {
            if (!asyncQueuedForCurrentFrame) {
                currentFrame = ++frame;
            }
            asyncQueuedForCurrentFrame = false;
            destination.position(0);
            final int intVal = encodeOriginInPixels ? encodePixel(x, y, currentFrame) : currentFrame;
            if (destination instanceof IntBuffer ints) {
                for (int i = 0; i < ints.capacity(); i++) {
                    ints.put(i, intVal);
                }
            } else if (destination instanceof ByteBuffer bytes) {
                for (int i = 0; i < bytes.capacity(); i++) {
                    bytes.put(i, (byte) currentFrame);
                }
            } else if (destination instanceof ShortBuffer shorts) {
                for (int i = 0; i < shorts.capacity(); i++) {
                    shorts.put(i, (short) currentFrame);
                }
            } else if (destination instanceof FloatBuffer floats) {
                for (int i = 0; i < floats.capacity(); i++) {
                    floats.put(i, (float) currentFrame);
                }
            } else {
                throw new IllegalStateException("unexpected destination: " + destination.getClass());
            }
        }

        public ByteBuffer glMapBuffer(final int target, final int access) {
            asyncQueuedForCurrentFrame = false;
            return pixelPacks.get(bound);
        }

        public boolean glUnmapBuffer(final int target) {
            return true;
        }

        public void glGenBuffers(final int count, final int[] names, final int offset) {
            genBufferCalls++;
            for (int i = 0; i < count; i++) {
                names[offset + i] = nextName++;
            }
        }

        public void glBufferData(final int target, final long size, final Buffer data, final int usage) {
            lastBufferDataSize = size;
            pixelPacks.put(bound, ByteBuffer.allocateDirect((int) size));
        }

        public void glDeleteBuffers(final int count, final int[] names, final int offset) {
            deleteBufferCalls++;
            for (int i = 0; i < count; i++) {
                pixelPacks.remove(names[offset + i]);
            }
        }

        private void fillByType(
                final ByteBuffer pixels, final int x, final int y, final int format, final int type, final int value) {
            final ByteBuffer view = pixels.duplicate().order(ByteOrder.nativeOrder());
            view.clear();
            if (type == PIXEL_TYPE_UNSIGNED_SHORT || type == PIXEL_TYPE_UNSIGNED_SHORT_5_6_5) {
                final ShortBuffer shorts = view.asShortBuffer();
                for (int i = 0; i < shorts.capacity(); i++) {
                    shorts.put(i, (short) value);
                }
            } else if (type == PIXEL_TYPE_FLOAT) {
                final FloatBuffer floats = view.asFloatBuffer();
                for (int i = 0; i < floats.capacity(); i++) {
                    floats.put(i, (float) value);
                }
            } else if (format == PIXEL_FORMAT_BGRA && type == PIXEL_TYPE_UNSIGNED_BYTE) {
                final IntBuffer ints = view.asIntBuffer();
                final int encoded = encodeOriginInPixels ? encodePixel(x, y, value) : value;
                for (int i = 0; i < ints.capacity(); i++) {
                    ints.put(i, encoded);
                }
            } else {
                for (int i = 0; i < view.capacity(); i++) {
                    view.put(i, (byte) value);
                }
            }
        }
    }

    /** Third distinct GL class (no glGetIntegerv) for concurrent ClassValue cache testing. */
    public static final class AlternateFakeGl {
        private final FakeGl delegate = new FakeGl();

        public void glBindBuffer(final int target, final int name) {
            delegate.glBindBuffer(target, name);
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final long offset) {
            delegate.glReadPixels(x, y, width, height, format, type, offset);
        }

        public void glReadPixels(
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final Buffer destination) {
            delegate.glReadPixels(x, y, width, height, format, type, destination);
        }

        public ByteBuffer glMapBuffer(final int target, final int access) {
            return delegate.glMapBuffer(target, access);
        }

        public boolean glUnmapBuffer(final int target) {
            return delegate.glUnmapBuffer(target);
        }

        public void glGenBuffers(final int count, final int[] names, final int offset) {
            delegate.glGenBuffers(count, names, offset);
        }

        public void glBufferData(final int target, final long size, final Buffer data, final int usage) {
            delegate.glBufferData(target, size, data, usage);
        }

        public void glDeleteBuffers(final int count, final int[] names, final int offset) {
            delegate.glDeleteBuffers(count, names, offset);
        }
    }
}
