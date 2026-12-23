package dev.turboism.adapter.cubism.optimization.readback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;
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

    @AfterEach
    void disarm() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(null);
        AsyncReadbackBridge.uninstall();
    }

    @Test
    void activeCanvasDragPipelinesAndReleaseFlushesSynchronously() {
        final AtomicBoolean dragging = new AtomicBoolean(false);
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(dragging::get);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        // Discrete non-drag repaints stay synchronous and never allocate PBOs.
        final IntBuffer discrete1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, discrete1);
        assertValues(discrete1, 1, "discrete non-drag repaint must deliver exact current frame");
        assertEquals(0, gl.genBufferCalls, "discrete repaint must not allocate PBOs");

        final IntBuffer discrete2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, discrete2);
        assertValues(discrete2, 2, "subsequent discrete repaint must deliver exact current frame");
        assertEquals(0, gl.genBufferCalls, "discrete repaints must not allocate PBOs");

        // Entering active canvas drag primes and pipelines asynchronously.
        dragging.set(true);
        final IntBuffer drag1 = IntBuffer.allocate(WIDTH * HEIGHT + WIDTH);
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, drag1);
        assertValues(drag1, 3, "first drag frame must prime synchronously");

        final IntBuffer drag2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, drag2);
        assertValues(drag2, 3, "second drag frame must deliver pipelined N-1 frame");

        final IntBuffer drag3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, drag3);
        assertValues(drag3, 4, "steady drag frames continue 1-frame pipelining");

        // Releasing drag flushes synchronously on the next non-drag repaint with exact frame N.
        dragging.set(false);
        final IntBuffer release = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, release);
        assertValues(release, 6, "drag release must deliver exact current frame synchronously");

        // Starting another drag re-primes cleanly via savedPrime without reallocating PBOs.
        dragging.set(true);
        final IntBuffer nextDrag1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, nextDrag1);
        assertValues(nextDrag1, 7, "first frame of next drag must re-prime synchronously");

        final IntBuffer nextDrag2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, nextDrag2);
        assertValues(nextDrag2, 7, "second frame of next drag delivers saved re-prime frame");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(3L, stats.get("dragBypassed"));
        assertEquals(4L, stats.get("asyncReads"), "re-prime must not queue a second copy of the synchronous frame");
        assertEquals(2L, stats.get("maps"), "the saved re-prime frame needs no GPU mapping");
        assertEquals(1, gl.genBufferCalls, "PBOs must be allocated only once for the context");
        assertEquals(0, gl.deleteBufferCalls);
        assertEquals(2, gl.liveBufferCount());

        final IntBuffer resumed = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, resumed);
        assertValues(resumed, 8, "the next map must deliver the frame queued after re-prime");
        assertEquals(0L, stats.get("fallbacks"));
        assertEquals(0L, stats.get("failures"));
        assertEquals(0L, stats.get("mismatched"));
    }

    @Test
    void deliversThePreviousFrameDuringDragAndNeverFallsBack() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer first = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, first);
        assertValues(first, 1, "first paint must be the real current frame");

        final IntBuffer second = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, second);
        assertValues(second, 1, "second paint must deliver the frame queued one call earlier");

        final IntBuffer third = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, third);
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
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        final FakeGl gl = new FakeGl();
        final IntBuffer first = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, first);
        assertValues(first, 1, "an inactive bridge must pass the real frame through");
        assertEquals(0L, AsyncReadbackBridge.snapshot().get("asyncReads"));
        assertEquals(0, gl.genBufferCalls);
    }

    @Test
    void resizeReallocatesAndReprimes() {
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();
        final IntBuffer first = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, first);
        final IntBuffer second = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, second);

        final IntBuffer resized = IntBuffer.allocate(WIDTH * HEIGHT * 2);
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT * 2, 0x80E1, 0x1401, resized);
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
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl glA = new FakeGl();
        final FakeGl glB = new FakeGl();

        final IntBuffer a1 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, a1);
        assertValues(a1, 1, "glA first frame primes synchronously");

        final IntBuffer b1 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b1);
        assertValues(b1, 1, "glB first frame primes synchronously");

        final IntBuffer a2 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, a2);
        assertValues(a2, 1, "glA second frame must pipeline without re-priming after glB painted");

        final IntBuffer b2 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b2);
        assertValues(b2, 1, "glB second frame must pipeline without re-priming after glA painted");

        final IntBuffer a3 = frameBuffer();
        AsyncReadbackBridge.read(glA, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, a3);
        assertValues(a3, 2, "glA third frame delivers glA frame 2");

        final IntBuffer b3 = frameBuffer();
        AsyncReadbackBridge.read(glB, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b3);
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
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl broken = new FakeGl();
        final FakeGl healthy = new FakeGl();

        final IntBuffer b1 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b1);
        assertValues(b1, 1, "broken context primes normally on first frame");

        final IntBuffer h1 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, h1);
        assertValues(h1, 1, "healthy context primes normally");

        broken.returnNullOnMap = true;
        final IntBuffer b2 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b2);
        assertValues(b2, 2, "null mapBuffer must fall back to synchronous current frame");
        assertEquals(0, broken.bound, "pixel-pack buffer must be unbound after null map failure");
        assertEquals(1, broken.deleteBufferCalls, "allocated PBOs must be deleted once on map failure");
        assertEquals(0, broken.liveBufferCount(), "no PBOs should remain allocated on failed context");

        // Even if mapBuffer would succeed later, the failed context stays permanently synchronous.
        broken.returnNullOnMap = false;
        final IntBuffer b3 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b3);
        assertValues(b3, 3, "failed context must remain permanently on synchronous fallback");

        final IntBuffer b4 = frameBuffer();
        AsyncReadbackBridge.read(broken, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, b4);
        assertValues(b4, 4, "failed context must never re-enter pipelining");

        assertEquals(1, broken.genBufferCalls, "failed context must never re-allocate PBOs");
        assertEquals(1, broken.deleteBufferCalls, "failed context must delete PBOs only once");
        assertEquals(0, broken.liveBufferCount());

        // The other GL context remains completely unaffected and keeps pipelining.
        final IntBuffer h2 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, h2);
        assertValues(h2, 1, "healthy context must continue pipelining N-1");
        final IntBuffer h3 = frameBuffer();
        AsyncReadbackBridge.read(healthy, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, h3);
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
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer f1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f1);
        assertValues(f1, 1, "first frame primes synchronously");

        gl.corruptMappedPixels = true;
        final IntBuffer f2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f2);
        assertEquals(0, gl.bound, "pixel-pack buffer must be unbound after verification mismatch");
        assertEquals(1, gl.deleteBufferCalls, "verification mismatch must delete PBOs once");
        assertEquals(0, gl.liveBufferCount());

        gl.corruptMappedPixels = false;
        final IntBuffer f3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f3);
        assertValues(f3, 3, "mismatched context must permanently read synchronously");

        final IntBuffer f4 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f4);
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
        AsyncReadbackBridge.setActiveCanvasDragSupplierForTest(() -> true);
        AsyncReadbackBridge.install();
        final FakeGl gl = new FakeGl();

        final IntBuffer f1 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f1);
        assertValues(f1, 1, "first frame primes synchronously");

        gl.throwOnAsyncRead = true;
        gl.throwOnDeleteBuffers = true;
        final IntBuffer f2 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f2);
        assertValues(f2, 2, "exception during pipelining must still deliver current frame synchronously");
        assertEquals(0, gl.bound, "pixel-pack buffer must be unbound on exception");
        assertEquals(1, gl.deleteBufferCalls, "cleanup must attempt deleteBuffers once even if it throws");

        gl.throwOnAsyncRead = false;
        gl.throwOnDeleteBuffers = false;
        final IntBuffer f3 = frameBuffer();
        AsyncReadbackBridge.read(gl, 0, 0, WIDTH, HEIGHT, 0x80E1, 0x1401, f3);
        assertValues(f3, 3, "context that threw must remain permanently synchronous");
        assertEquals(1, gl.genBufferCalls, "context that threw must not re-allocate PBOs");
        assertEquals(1, gl.deleteBufferCalls, "context that threw must not call deleteBuffers again");

        final Map<String, Long> stats = AsyncReadbackBridge.snapshot();
        assertEquals(1L, stats.get("failures"));
        assertEquals(2L, stats.get("fallbacks"));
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
}
