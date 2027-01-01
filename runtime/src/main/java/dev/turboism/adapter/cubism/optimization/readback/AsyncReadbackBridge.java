package dev.turboism.adapter.cubism.optimization.readback;

import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.weaving.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.PaintEvent;
import java.awt.event.WindowEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

/**
 * Pipelined pixel-pack-buffer readback for the rewritten JOGL {@code postGL}.
 *
 * <p>Frame N is read asynchronously into {@code PBO[N % 2]} and the caller receives frame N-1 from
 * {@code PBO[(N-1) % 2]}. The panel therefore keeps painting the previous frame and the EDT never
 * waits for the GPU to finish the frame it just queued. The first read after installation or after
 * a panel resize is synchronous, so there is always a real image to deliver.</p>
 *
 * <p>The bridge deliberately references no host type: the rewritten call passes the {@code GL}
 * instance as {@link Object} (assignable at the call site, so the verifier accepts it) and every GL
 * entry point is resolved reflectively once per GL class. Seven reflective calls per painted frame
 * are irrelevant next to a frame that costs tens of milliseconds, and it keeps this module free of
 * a compile-time JOGL dependency.</p>
 *
 * <p>Fail-closed: any doubt (inactive hook, unsupported destination, unmappable buffer, driver
 * error) falls back to the native client-memory read, and every fallback is counted. The GL
 * instance is held weakly, so nothing host-owned is retained.</p>
 */
public final class AsyncReadbackBridge {

    /** Production opt-in switch, persisted by the managed launcher as {@code launcher.asyncReadback}. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.asyncReadback";
    /** Diagnostics slot read by the perf harness; a {@code Supplier<Map<String,Long>>}. */
    public static final String STATS_PROPERTY = "turboism.async-readback.stats";

    private static final int GL_PIXEL_PACK_BUFFER = 0x88EB;
    private static final int GL_READ_ONLY = 0x88B8;
    private static final int GL_STREAM_READ = 0x88E1;
    private static final int GL_PACK_ROW_LENGTH = 0x0D02;
    private static final int GL_PACK_ALIGNMENT = 0x0D05;
    private static final int DEFAULT_PACK_ALIGNMENT = 4;

    private static final int GL_STENCIL_INDEX = 0x1901;
    private static final int GL_DEPTH_COMPONENT = 0x1902;
    private static final int GL_RED = 0x1903;
    private static final int GL_GREEN = 0x1904;
    private static final int GL_BLUE = 0x1905;
    private static final int GL_ALPHA = 0x1906;
    private static final int GL_RGB = 0x1907;
    private static final int GL_RGBA = 0x1908;
    private static final int GL_LUMINANCE = 0x1909;
    private static final int GL_LUMINANCE_ALPHA = 0x190A;
    private static final int GL_BGR = 0x80E0;
    private static final int GL_BGRA = 0x80E1;
    private static final int GL_RG = 0x8227;
    private static final int GL_DEPTH_STENCIL = 0x84F9;
    private static final int GL_RED_INTEGER = 0x8D94;
    private static final int GL_RG_INTEGER = 0x8228;
    private static final int GL_RGB_INTEGER = 0x8D98;
    private static final int GL_RGBA_INTEGER = 0x8D99;
    private static final int GL_BGR_INTEGER = 0x8D9A;
    private static final int GL_BGRA_INTEGER = 0x8D9B;

    private static final int GL_BYTE = 0x1400;
    private static final int GL_UNSIGNED_BYTE = 0x1401;
    private static final int GL_SHORT = 0x1402;
    private static final int GL_UNSIGNED_SHORT = 0x1403;
    private static final int GL_INT = 0x1404;
    private static final int GL_UNSIGNED_INT = 0x1405;
    private static final int GL_FLOAT = 0x1406;
    private static final int GL_HALF_FLOAT = 0x140B;
    private static final int GL_UNSIGNED_BYTE_3_3_2 = 0x8032;
    private static final int GL_UNSIGNED_SHORT_4_4_4_4 = 0x8033;
    private static final int GL_UNSIGNED_SHORT_5_5_5_1 = 0x8034;
    private static final int GL_UNSIGNED_INT_8_8_8_8 = 0x8035;
    private static final int GL_UNSIGNED_INT_10_10_10_2 = 0x8036;
    private static final int GL_UNSIGNED_BYTE_2_3_3_REV = 0x8362;
    private static final int GL_UNSIGNED_SHORT_5_6_5 = 0x8363;
    private static final int GL_UNSIGNED_SHORT_5_6_5_REV = 0x8364;
    private static final int GL_UNSIGNED_SHORT_4_4_4_4_REV = 0x8365;
    private static final int GL_UNSIGNED_SHORT_1_5_5_5_REV = 0x8366;
    private static final int GL_UNSIGNED_INT_8_8_8_8_REV = 0x8367;
    private static final int GL_UNSIGNED_INT_2_10_10_10_REV = 0x8368;
    private static final int GL_UNSIGNED_INT_24_8 = 0x84FA;
    private static final int GL_UNSIGNED_INT_10F_11F_11F_REV = 0x8C3B;
    private static final int GL_UNSIGNED_INT_5_9_9_9_REV = 0x8C3E;
    private static final int[] CONTINUATION_EVENT_IDS = {
        PaintEvent.PAINT, PaintEvent.UPDATE, MouseEvent.MOUSE_WHEEL, MouseEvent.MOUSE_DRAGGED
    };
    private static final int[] TERMINAL_EVENT_IDS = {
        MouseEvent.MOUSE_RELEASED,
        MouseEvent.MOUSE_PRESSED,
        FocusEvent.FOCUS_LOST,
        WindowEvent.WINDOW_DEACTIVATED,
        WindowEvent.WINDOW_LOST_FOCUS,
        WindowEvent.WINDOW_ICONIFIED
    };

    private static final AtomicBoolean active = new AtomicBoolean();
    private static final LongAdder calls = new LongAdder();
    private static final LongAdder asyncReads = new LongAdder();
    private static final LongAdder syncReads = new LongAdder();
    private static final LongAdder mapped = new LongAdder();
    private static final LongAdder fallbacks = new LongAdder();
    private static final LongAdder bytes = new LongAdder();
    private static final LongAdder failures = new LongAdder();
    private static final LongAdder verified = new LongAdder();
    private static final LongAdder mismatched = new LongAdder();
    private static final LongAdder dragBypassed = new LongAdder();

    private static volatile BooleanSupplier activeCanvasDragSupplier = OptimizationRuntimeSignals::isAnyCanvasDragging;
    private static volatile BooleanSupplier continuationEventSupplier =
            AsyncReadbackBridge::systemHasQueuedContinuationEvent;
    private static final WeakIdentityMap<Object, State> states = new WeakIdentityMap<>();

    private AsyncReadbackBridge() {}

    /**
     * An active pipeline can need a second paint to present the latest parameter value.
     *
     * @return {@code true} if is active
     */
    public static boolean isActive() {
        return active.get();
    }

    static void setActiveCanvasDragSupplierForTest(final BooleanSupplier supplier) {
        activeCanvasDragSupplier = supplier == null ? OptimizationRuntimeSignals::isAnyCanvasDragging : supplier;
    }

    static void setContinuationEventSupplierForTest(final BooleanSupplier supplier) {
        continuationEventSupplier = supplier == null ? AsyncReadbackBridge::systemHasQueuedContinuationEvent : supplier;
    }

    /** Reports whether the AWT queue carries a pending continuation event without a terminal boundary. */
    static boolean hasQueuedContinuationEvent(final EventQueue queue) {
        if (queue == null) {
            return false;
        }
        for (final int terminalId : TERMINAL_EVENT_IDS) {
            if (queue.peekEvent(terminalId) != null) {
                return false;
            }
        }
        for (final int continuationId : CONTINUATION_EVENT_IDS) {
            if (queue.peekEvent(continuationId) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replacement for the GLSL-path {@code GL.glReadPixels(int, int, int, int, int, int, Buffer)}.
     *
     * <p>Called from rewritten JOGL bytecode with the operands already on the stack. The receiver
     * is typed {@link Object} so this module needs no JOGL dependency; a {@code GL} is assignable
     * to it, so the call site verifies.</p>
     *
     * @param gl the gl
     * @param x the x-coordinate
     * @param y the y-coordinate
     * @param width the width
     * @param height the height
     * @param format the format
     * @param type the type
     * @param destination the destination
     */
    public static void read(
            final Object gl,
            final int x,
            final int y,
            final int width,
            final int height,
            final int format,
            final int type,
            final Buffer destination) {
        calls.increment();
        if (!active.get()) {
            nativeRead(gl, x, y, width, height, format, type, destination);
            return;
        }
        if (isCanvasDragging()) {
            // Active drags require immediate frame N pixels so cursor movement has zero lag.
            invalidatePipelinedState(gl);
            dragBypassed.increment();
            nativeRead(gl, x, y, width, height, format, type, destination);
            return;
        }
        if (!hasQueuedContinuationEvent()) {
            // Discrete and terminal repaints stay synchronous so the viewport never settles on frame N-1.
            invalidatePipelinedState(gl);
            nativeRead(gl, x, y, width, height, format, type, destination);
            return;
        }
        try {
            pipelined(gl, x, y, width, height, format, type, destination);
        } catch (final Throwable problem) {
            FatalErrors.rethrowIfFatal(problem);
            failures.increment();
            fallbacks.increment();
            final State current = states.get(gl);
            if (current != null) {
                failContext(gl, current);
            } else {
                unbindPixelPackBuffer(gl);
            }
            nativeRead(gl, x, y, width, height, format, type, destination);
        }
    }

    private static boolean isCanvasDragging() {
        try {
            return activeCanvasDragSupplier.getAsBoolean();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static boolean hasQueuedContinuationEvent() {
        try {
            return continuationEventSupplier.getAsBoolean();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static boolean systemHasQueuedContinuationEvent() {
        if (GraphicsEnvironment.isHeadless() || !EventQueue.isDispatchThread()) {
            return false;
        }
        return hasQueuedContinuationEvent(Toolkit.getDefaultToolkit().getSystemEventQueue());
    }

    private static void invalidatePipelinedState(final Object gl) {
        invalidatePipelinedState(states.get(gl));
    }

    private static void invalidatePipelinedState(final State current) {
        if (current == null) {
            return;
        }
        current.primed = false;
        current.savedPrime = false;
        current.verifyPending = false;
    }

    private static void pipelined(
            final Object gl,
            final int x,
            final int y,
            final int width,
            final int height,
            final int format,
            final int type,
            final Buffer destination) {
        final State current = states.getOrCompute(gl, State::new);
        if (current.failed) {
            fallbacks.increment();
            nativeRead(gl, x, y, width, height, format, type, destination);
            return;
        }
        final int packRowLength = GlCalls.getInteger(gl, GL_PACK_ROW_LENGTH, 0);
        final int packAlignment = GlCalls.getInteger(gl, GL_PACK_ALIGNMENT, DEFAULT_PACK_ALIGNMENT);
        final int expected = packRowLength == 0 ? expectedBytes(width, height, format, type, packAlignment) : -1;
        if (expected <= 0 || !destinationCanHold(destination, expected)) {
            invalidatePipelinedState(current);
            fallbacks.increment();
            nativeRead(gl, x, y, width, height, format, type, destination);
            return;
        }
        if (current.names[0] == 0
                || current.bytes != expected
                || current.width != width
                || current.height != height
                || current.format != format
                || current.type != type) {
            allocate(gl, current, expected);
            current.x = x;
            current.y = y;
            current.width = width;
            current.height = height;
            current.format = format;
            current.type = type;
        } else if (current.x != x || current.y != y) {
            current.x = x;
            current.y = y;
            current.primed = false;
            current.savedPrime = false;
            current.verifyPending = false;
            current.verified = false;
            current.verify = null;
        }

        if (!current.primed
                && current.verified
                && current.verify != null
                && destination instanceof IntBuffer ints
                && ints.limit() >= current.verify.length) {
            nativeRead(gl, x, y, width, height, format, type, destination);
            ints.get(0, current.verify);
            current.savedPrime = true;
            current.primed = true;
            return;
        }

        GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, current.names[current.cur]);
        GlCalls.readPixelsIntoBuffer(gl, x, y, width, height, format, type);
        GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, 0);
        asyncReads.increment();
        bytes.add(expected);

        if (!current.primed) {
            nativeRead(gl, x, y, width, height, format, type, destination);
            current.primed = true;
            captureVerificationFrame(current, destination);
        } else if (current.savedPrime) {
            current.savedPrime = false;
            if (current.verify != null
                    && destination instanceof IntBuffer ints
                    && ints.limit() >= current.verify.length) {
                ints.put(0, current.verify);
                ints.position(0);
            } else {
                nativeRead(gl, x, y, width, height, format, type, destination);
            }
        } else {
            GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, current.names[1 - current.cur]);
            final ByteBuffer image = GlCalls.mapBuffer(gl, GL_PIXEL_PACK_BUFFER);
            if (image == null) {
                failContext(gl, current);
                fallbacks.increment();
                nativeRead(gl, x, y, width, height, format, type, destination);
                return;
            }
            try {
                copy(image, destination, expected);
            } finally {
                GlCalls.unmapBuffer(gl, GL_PIXEL_PACK_BUFFER);
                GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, 0);
            }
            mapped.increment();
            verifyPipelinedFrame(gl, current, destination);
        }
        current.cur = 1 - current.cur;
    }

    /** Client-memory read; JOGL range-checks {@code remaining()}, so always rewind first. */
    private static void nativeRead(
            final Object gl,
            final int x,
            final int y,
            final int width,
            final int height,
            final int format,
            final int type,
            final Buffer destination) {
        destination.position(0);
        GlCalls.readPixelsIntoClient(gl, x, y, width, height, format, type, destination);
        destination.position(0);
        syncReads.increment();
    }

    /**
     * Keeps the primed frame so the first pipelined delivery can be compared against it: both
     * reads see the same FBO, so a mismatch means the pipeline itself is wrong.
     */
    private static void captureVerificationFrame(final State current, final Buffer destination) {
        if (!(destination instanceof IntBuffer ints) || current.bytes % Integer.BYTES != 0) {
            return;
        }
        final int pixels = current.bytes / Integer.BYTES;
        if (ints.limit() < pixels) {
            return;
        }
        if (current.verify == null || current.verify.length != pixels) {
            current.verify = new int[pixels];
        }
        ints.get(0, current.verify);
        current.verifyPending = true;
    }

    private static void verifyPipelinedFrame(final Object gl, final State current, final Buffer destination) {
        if (!current.verifyPending || current.verify == null || !(destination instanceof IntBuffer ints)) {
            return;
        }
        current.verifyPending = false;
        if (ints.limit() < current.verify.length) {
            return;
        }
        int differences = 0;
        for (int i = 0; i < current.verify.length; i++) {
            if (ints.get(i) != current.verify[i]) {
                differences++;
            }
        }
        verified.increment();
        current.verified = differences == 0;
        if (differences != 0) {
            mismatched.add(differences);
            // The pipelined bytes must equal the bytes the synchronous read produced for the same
            // frame. Anything else means the rewrite is not sound here: stop pipelining.
            failContext(gl, current);
            failures.increment();
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "bootstrap",
                    "TURBOISM_ASYNC_READBACK self-check failed: mismatchedInts=" + differences
                            + "; falling back to synchronous readback");
        }
    }

    private static void failContext(final Object gl, final State current) {
        current.failed = true;
        current.primed = false;
        current.savedPrime = false;
        current.verifyPending = false;
        current.verified = false;
        current.verify = null;
        unbindPixelPackBuffer(gl);
        if (current.names[0] != 0 || current.names[1] != 0) {
            try {
                GlCalls.deleteBuffers(gl, current.names);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                // A broken delete must not block synchronous fallback or affect other panels.
            }
            current.names[0] = 0;
            current.names[1] = 0;
        }
        current.bytes = 0;
    }

    private static void unbindPixelPackBuffer(final Object gl) {
        try {
            GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, 0);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // The fallback read is the last resort; a broken unbind must not mask it.
        }
    }

    private static void allocate(final Object gl, final State target, final int expected) {
        if (target.names[0] != 0) {
            GlCalls.deleteBuffers(gl, target.names);
            target.names[0] = 0;
            target.names[1] = 0;
        }
        GlCalls.genBuffers(gl, target.names);
        for (final int name : target.names) {
            GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, name);
            GlCalls.bufferData(gl, GL_PIXEL_PACK_BUFFER, expected, GL_STREAM_READ);
        }
        GlCalls.bindBuffer(gl, GL_PIXEL_PACK_BUFFER, 0);
        target.bytes = expected;
        target.cur = 0;
        target.primed = false;
        target.verify = null;
        target.verifyPending = false;
        target.verified = false;
        target.savedPrime = false;
    }

    private static int expectedBytes(
            final int width, final int height, final int format, final int type, final int packAlignment) {
        if (width <= 0 || height <= 0) {
            return -1;
        }
        if (packAlignment != 1 && packAlignment != 2 && packAlignment != 4 && packAlignment != 8) {
            return -1;
        }
        final int pixelBytes = bytesPerPixel(format, type);
        if (pixelBytes <= 0) {
            return -1;
        }
        final long rowBytes = (long) width * pixelBytes;
        final long alignedStride = ((rowBytes + packAlignment - 1L) / packAlignment) * packAlignment;
        if (alignedStride <= 0L || alignedStride > Integer.MAX_VALUE / height) {
            return -1;
        }
        return (int) (alignedStride * height);
    }

    private static int bytesPerPixel(final int format, final int type) {
        if (format == GL_DEPTH_STENCIL) {
            return type == GL_UNSIGNED_INT_24_8 ? 4 : -1;
        }
        final int components = formatComponentCount(format);
        if (components <= 0) {
            return -1;
        }
        return switch (type) {
            case GL_BYTE, GL_UNSIGNED_BYTE -> components;
            case GL_SHORT, GL_UNSIGNED_SHORT, GL_HALF_FLOAT -> components * 2;
            case GL_INT, GL_UNSIGNED_INT, GL_FLOAT -> components * 4;
            case GL_UNSIGNED_BYTE_3_3_2, GL_UNSIGNED_BYTE_2_3_3_REV -> components == 3 ? 1 : -1;
            case GL_UNSIGNED_SHORT_5_6_5, GL_UNSIGNED_SHORT_5_6_5_REV -> components == 3 ? 2 : -1;
            case GL_UNSIGNED_SHORT_4_4_4_4,
                    GL_UNSIGNED_SHORT_4_4_4_4_REV,
                    GL_UNSIGNED_SHORT_5_5_5_1,
                    GL_UNSIGNED_SHORT_1_5_5_5_REV -> components == 4 ? 2 : -1;
            case GL_UNSIGNED_INT_8_8_8_8,
                    GL_UNSIGNED_INT_8_8_8_8_REV,
                    GL_UNSIGNED_INT_10_10_10_2,
                    GL_UNSIGNED_INT_2_10_10_10_REV -> components == 4 ? 4 : -1;
            case GL_UNSIGNED_INT_10F_11F_11F_REV, GL_UNSIGNED_INT_5_9_9_9_REV -> components == 3 ? 4 : -1;
            default -> -1;
        };
    }

    private static int formatComponentCount(final int format) {
        return switch (format) {
            case GL_STENCIL_INDEX,
                    GL_DEPTH_COMPONENT,
                    GL_RED,
                    GL_GREEN,
                    GL_BLUE,
                    GL_ALPHA,
                    GL_LUMINANCE,
                    GL_RED_INTEGER -> 1;
            case GL_LUMINANCE_ALPHA, GL_RG, GL_RG_INTEGER -> 2;
            case GL_RGB, GL_BGR, GL_RGB_INTEGER, GL_BGR_INTEGER -> 3;
            case GL_RGBA, GL_BGRA, GL_RGBA_INTEGER, GL_BGRA_INTEGER -> 4;
            default -> -1;
        };
    }

    private static boolean destinationCanHold(final Buffer destination, final int expected) {
        if (destination == null || expected <= 0) {
            return false;
        }
        if (destination instanceof ByteBuffer) {
            return destination.capacity() >= expected;
        }
        if (destination instanceof ShortBuffer) {
            return expected % Short.BYTES == 0 && (long) destination.capacity() * Short.BYTES >= expected;
        }
        if (destination instanceof IntBuffer) {
            return expected % Integer.BYTES == 0 && (long) destination.capacity() * Integer.BYTES >= expected;
        }
        if (destination instanceof FloatBuffer) {
            return expected % Float.BYTES == 0 && (long) destination.capacity() * Float.BYTES >= expected;
        }
        return false;
    }

    private static void copy(final ByteBuffer source, final Buffer destination, final int expected) {
        if (source.capacity() < expected) {
            throw new IllegalStateException(
                    "mapped pixel-pack buffer too small: " + source.capacity() + " < " + expected);
        }
        final ByteBuffer pixels = source.duplicate();
        pixels.clear();
        pixels.limit(expected);
        pixels.order(ByteOrder.nativeOrder());
        if (destination instanceof ByteBuffer target) {
            if (target.capacity() < expected) {
                throw new IllegalStateException(
                        "destination ByteBuffer too small: " + target.capacity() + " < " + expected);
            }
            target.clear();
            target.put(pixels);
            target.position(0);
        } else if (destination instanceof IntBuffer target) {
            if (expected % Integer.BYTES != 0 || (long) target.capacity() * Integer.BYTES < expected) {
                throw new IllegalStateException("destination IntBuffer cannot hold " + expected + " bytes (capacity="
                        + target.capacity() + ")");
            }
            target.clear();
            final IntBuffer ints = pixels.asIntBuffer();
            target.put(ints);
            target.position(0);
        } else if (destination instanceof ShortBuffer target) {
            if (expected % Short.BYTES != 0 || (long) target.capacity() * Short.BYTES < expected) {
                throw new IllegalStateException("destination ShortBuffer cannot hold " + expected + " bytes (capacity="
                        + target.capacity() + ")");
            }
            target.clear();
            final ShortBuffer shorts = pixels.asShortBuffer();
            target.put(shorts);
            target.position(0);
        } else if (destination instanceof FloatBuffer target) {
            if (expected % Float.BYTES != 0 || (long) target.capacity() * Float.BYTES < expected) {
                throw new IllegalStateException("destination FloatBuffer cannot hold " + expected + " bytes (capacity="
                        + target.capacity() + ")");
            }
            target.clear();
            final FloatBuffer floats = pixels.asFloatBuffer();
            target.put(floats);
            target.position(0);
        } else {
            throw new IllegalStateException("unsupported readback destination: " + destination.getClass());
        }
    }

    /** Arms the pipelined path; the installer calls this only after the rewrite was admitted. */
    public static void install() {
        resetCounters();
        active.set(true);
        OptimizationRuntimeSignals.setAsyncReadbackActive(true);
        HostSlotRegistry.put(
                STATS_PROPERTY, (java.util.function.Supplier<Map<String, Long>>) AsyncReadbackBridge::snapshot);
    }

    /** Disarms the pipelined path and forgets the GL buffer names. */
    public static void uninstall() {
        active.set(false);
        OptimizationRuntimeSignals.setAsyncReadbackActive(false);
        resetCounters();
        HostSlotRegistry.remove(STATS_PROPERTY);
        states.clear();
    }

    private static void resetCounters() {
        calls.reset();
        asyncReads.reset();
        syncReads.reset();
        mapped.reset();
        fallbacks.reset();
        bytes.reset();
        failures.reset();
        verified.reset();
        mismatched.reset();
        dragBypassed.reset();
    }

    /**
     * Work counters for diagnostics; no host object is retained.
     *
     * @return the snapshot
     */
    public static Map<String, Long> snapshot() {
        final Map<String, Long> values = new LinkedHashMap<>();
        values.put("active", active.get() ? 1L : 0L);
        values.put("calls", calls.sum());
        values.put("asyncReads", asyncReads.sum());
        values.put("syncReads", syncReads.sum());
        values.put("maps", mapped.sum());
        values.put("fallbacks", fallbacks.sum());
        values.put("bytes", bytes.sum());
        values.put("failures", failures.sum());
        values.put("verified", verified.sum());
        values.put("mismatched", mismatched.sum());
        values.put("dragBypassed", dragBypassed.sum());
        return values;
    }

    private static final class State {
        final int[] names = new int[2];
        int cur;
        int bytes;
        int x;
        int y;
        int width;
        int height;
        int format;
        int type;
        boolean primed;
        boolean failed;
        int[] verify;
        boolean verifyPending;
        boolean verified;
        /** The verification array also preserves the release frame without a second GPU transfer. */
        boolean savedPrime;
    }

    /** Declarative GL entry points, resolved once per GL class and cached weakly via {@link ClassValue}. */
    private static final class GlCalls {
        private static final String TABLE = "image-readback";
        private static final ReflectCaches.PerClassCache<Methods> CACHE =
                ReflectCaches.perClass(GlCalls::resolveMethods);

        private record Methods(
                MethodHandle bindBuffer,
                MethodHandle readPixelsIntoClient,
                MethodHandle readPixelsIntoBuffer,
                MethodHandle mapBuffer,
                MethodHandle unmapBuffer,
                MethodHandle genBuffers,
                MethodHandle bufferData,
                MethodHandle deleteBuffers,
                MethodHandle getIntegerv) {}

        private GlCalls() {}

        private static Methods methods(final Object gl) {
            return CACHE.get(gl.getClass());
        }

        private static Methods resolveMethods(final Class<?> type) {
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, type.getClassLoader());
                final MethodHandle bindBuffer = binder.virtual(
                        type, "gl.glBindBuffer", MethodType.methodType(void.class, Object.class, int.class, int.class));
                final MethodHandle readPixelsIntoClient = binder.virtual(
                        type,
                        "gl.glReadPixelsClient",
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                Buffer.class));
                final MethodHandle readPixelsIntoBuffer = binder.virtual(
                        type,
                        "gl.glReadPixelsBuffer",
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                int.class,
                                long.class));
                final MethodHandle mapBuffer = binder.virtual(
                        type,
                        "gl.glMapBuffer",
                        MethodType.methodType(ByteBuffer.class, Object.class, int.class, int.class));
                final MethodHandle unmapBuffer = binder.virtual(
                        type, "gl.glUnmapBuffer", MethodType.methodType(boolean.class, Object.class, int.class));
                final MethodHandle genBuffers = binder.virtual(
                        type,
                        "gl.glGenBuffers",
                        MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
                final MethodHandle bufferData = binder.virtual(
                        type,
                        "gl.glBufferData",
                        MethodType.methodType(
                                void.class, Object.class, int.class, long.class, Buffer.class, int.class));
                final MethodHandle deleteBuffers = binder.virtual(
                        type,
                        "gl.glDeleteBuffers",
                        MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
                final MethodHandle getIntegerv = binder.optionalVirtual(
                        type,
                        "gl.glGetIntegerv",
                        MethodType.methodType(void.class, Object.class, int.class, int[].class, int.class));
                return new Methods(
                        bindBuffer,
                        readPixelsIntoClient,
                        readPixelsIntoBuffer,
                        mapBuffer,
                        unmapBuffer,
                        genBuffers,
                        bufferData,
                        deleteBuffers,
                        getIntegerv);
            } catch (final HostHandles.HostMemberRefused | RuntimeException unavailable) {
                throw new IllegalStateException("readback GL entry points unavailable", unavailable);
            }
        }

        static int getInteger(final Object gl, final int pname, final int defaultValue) {
            final MethodHandle method = methods(gl).getIntegerv();
            if (method == null) {
                return defaultValue;
            }
            final int[] out = {defaultValue};
            try {
                method.invokeExact(gl, pname, out, 0);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
            return out[0];
        }

        static void bindBuffer(final Object gl, final int target, final int name) {
            try {
                methods(gl).bindBuffer().invokeExact(gl, target, name);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static void readPixelsIntoClient(
                final Object gl,
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type,
                final Buffer destination) {
            try {
                methods(gl).readPixelsIntoClient().invokeExact(gl, x, y, width, height, format, type, destination);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static void readPixelsIntoBuffer(
                final Object gl,
                final int x,
                final int y,
                final int width,
                final int height,
                final int format,
                final int type) {
            try {
                methods(gl).readPixelsIntoBuffer().invokeExact(gl, x, y, width, height, format, type, 0L);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static ByteBuffer mapBuffer(final Object gl, final int target) {
            try {
                return (ByteBuffer) methods(gl).mapBuffer().invokeExact(gl, target, GL_READ_ONLY);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback map failed", failure);
            }
        }

        static void unmapBuffer(final Object gl, final int target) {
            try {
                final boolean ignored = (boolean) methods(gl).unmapBuffer().invokeExact(gl, target);
                if (!ignored) {
                    // Driver returned false; caller handles any subsequent read error.
                }
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static void genBuffers(final Object gl, final int[] names) {
            try {
                methods(gl).genBuffers().invokeExact(gl, 2, names, 0);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static void bufferData(final Object gl, final int target, final long size, final int usage) {
            try {
                methods(gl).bufferData().invokeExact(gl, target, size, (Buffer) null, usage);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }

        static void deleteBuffers(final Object gl, final int[] names) {
            try {
                methods(gl).deleteBuffers().invokeExact(gl, 2, names, 0);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("readback GL call failed", failure);
            }
        }
    }
}
