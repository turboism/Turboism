package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.cubism.mesh.MeshCanvasSession;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonSdkGatewayArrayDecodingTest {

    private static final String OWNER_ID = "exec:array-decoding-test";

    @TempDir
    Path tempDir;

    private static Object msgpackRoundTrip(final Object value) throws IOException {
        return MessagePackCodec.decode(MessagePackCodec.encode(value));
    }

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope, final ObjectHandleRegistry handles, final SharedMemoryArena arena) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext ctx = FakePluginContext.builder().build();
        return new PythonSdkGatewaySession(
                OWNER_ID,
                ctx,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                arena,
                (cb, rootCtx, args) -> {},
                Duration.ofSeconds(3));
    }

    private static Map<String, Object> arrWire(final byte[] bytes, final String dtype, final List<?> shape) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("$arr", bytes);
        if (dtype != null) {
            map.put("dt", dtype);
        }
        if (shape != null) {
            map.put("sh", shape);
        }
        return map;
    }

    private static Map<String, Object> shmWire(
            final SharedMemoryArena arena, final byte[] bytes, final String dtype, final int... shape) {
        final SharedMemoryArena.Slice slice = arena.writeBytes(bytes, dtype, new SharedMemoryArena.ListShape(shape));
        assertNotNull(slice, "Expected arena slice allocation to succeed");
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("$shm", slice.path());
        map.put("off", slice.offset());
        map.put("len", slice.length());
        map.put("dt", slice.dtype());
        map.put("sh", java.util.Arrays.stream(shape).boxed().toList());
        return map;
    }

    private static byte[] packLongs(final ByteOrder order, final long... values) {
        final ByteBuffer buf = ByteBuffer.allocate(values.length * Long.BYTES).order(order);
        for (long v : values) {
            buf.putLong(v);
        }
        return buf.array();
    }

    private static byte[] packInts(final ByteOrder order, final int... values) {
        final ByteBuffer buf =
                ByteBuffer.allocate(values.length * Integer.BYTES).order(order);
        for (int v : values) {
            buf.putInt(v);
        }
        return buf.array();
    }

    private static byte[] packShorts(final ByteOrder order, final short... values) {
        final ByteBuffer buf = ByteBuffer.allocate(values.length * Short.BYTES).order(order);
        for (short v : values) {
            buf.putShort(v);
        }
        return buf.array();
    }

    private static byte[] packDoubles(final ByteOrder order, final double... values) {
        final ByteBuffer buf = ByteBuffer.allocate(values.length * Double.BYTES).order(order);
        for (double v : values) {
            buf.putDouble(v);
        }
        return buf.array();
    }

    private static byte[] packFloats(final ByteOrder order, final float... values) {
        final ByteBuffer buf = ByteBuffer.allocate(values.length * Float.BYTES).order(order);
        for (float v : values) {
            buf.putFloat(v);
        }
        return buf.array();
    }

    @Test
    void exactMatch1dFastPathsDecodeAcrossArrAndShm() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            final int[] expectedInts = {0, -1, 42, Integer.MAX_VALUE};
            final byte[] intBytes = packInts(ByteOrder.LITTLE_ENDIAN, expectedInts);
            assertArrayEquals(
                    expectedInts,
                    session.fromWire(msgpackRoundTrip(arrWire(intBytes, "<i4", List.of(4))), int[].class));
            assertArrayEquals(
                    expectedInts, session.fromWire(msgpackRoundTrip(shmWire(arena, intBytes, "<i4", 4)), int[].class));

            final double[] expectedDoubles = {0.0, -1.25, 3.5, 1e9};
            final byte[] doubleBytes = packDoubles(ByteOrder.LITTLE_ENDIAN, expectedDoubles);
            assertArrayEquals(
                    expectedDoubles,
                    session.fromWire(msgpackRoundTrip(arrWire(doubleBytes, "<f8", List.of(4))), double[].class));
            assertArrayEquals(
                    expectedDoubles,
                    session.fromWire(msgpackRoundTrip(shmWire(arena, doubleBytes, "<f8", 4)), double[].class));

            final float[] expectedFloats = {0.5f, -2.25f, 10.0f};
            final byte[] floatBytes = packFloats(ByteOrder.LITTLE_ENDIAN, expectedFloats);
            assertArrayEquals(
                    expectedFloats,
                    session.fromWire(msgpackRoundTrip(arrWire(floatBytes, "<f4", List.of(3))), float[].class));
            assertArrayEquals(
                    expectedFloats,
                    session.fromWire(msgpackRoundTrip(shmWire(arena, floatBytes, "<f4", 3)), float[].class));

            final byte[] expectedBytes = {0, 1, 127, (byte) 0xFF};
            for (final String dt : List.of("|u1", "|i1", "<u1", "<i1")) {
                assertArrayEquals(
                        expectedBytes,
                        session.fromWire(msgpackRoundTrip(arrWire(expectedBytes, dt, List.of(4))), byte[].class));
                assertArrayEquals(
                        expectedBytes,
                        session.fromWire(msgpackRoundTrip(shmWire(arena, expectedBytes, dt, 4)), byte[].class));
            }
        }
    }

    @Test
    void default64BitNumPyConversionsDecodeSafelyAcrossArrAndShm() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            // int64 -> int[]
            final byte[] int64Bytes = packLongs(ByteOrder.LITTLE_ENDIAN, 0L, 1L, 1L, 2L);
            final int[] expectedEdges = {0, 1, 1, 2};
            assertArrayEquals(
                    expectedEdges,
                    session.fromWire(msgpackRoundTrip(arrWire(int64Bytes, "<i8", List.of(4))), int[].class));
            assertArrayEquals(
                    expectedEdges,
                    session.fromWire(msgpackRoundTrip(shmWire(arena, int64Bytes, "<i8", 4)), int[].class));

            // float64 -> float[]
            final byte[] f64Bytes = packDoubles(ByteOrder.LITTLE_ENDIAN, 1.5, -2.25, 0.0);
            final float[] expectedFloats = {1.5f, -2.25f, 0.0f};
            assertArrayEquals(
                    expectedFloats,
                    session.fromWire(msgpackRoundTrip(arrWire(f64Bytes, "<f8", List.of(3))), float[].class));
            assertArrayEquals(
                    expectedFloats,
                    session.fromWire(msgpackRoundTrip(shmWire(arena, f64Bytes, "<f8", 3)), float[].class));

            // float32 -> double[]
            final byte[] f32Bytes = packFloats(ByteOrder.LITTLE_ENDIAN, 0.25f, -4.5f, 8.0f);
            final double[] expectedDoubles = {0.25, -4.5, 8.0};
            assertArrayEquals(
                    expectedDoubles,
                    session.fromWire(msgpackRoundTrip(arrWire(f32Bytes, "<f4", List.of(3))), double[].class));
            assertArrayEquals(
                    expectedDoubles,
                    session.fromWire(msgpackRoundTrip(shmWire(arena, f32Bytes, "<f4", 3)), double[].class));

            // unsigned and narrow integers -> int[] and double[]
            final byte[] u1Bytes = {0, 127, (byte) 200, (byte) 255};
            assertArrayEquals(
                    new int[] {0, 127, 200, 255},
                    session.fromWire(msgpackRoundTrip(arrWire(u1Bytes, "|u1", List.of(4))), int[].class));
            assertArrayEquals(
                    new int[] {0, 127, -56, -1},
                    session.fromWire(msgpackRoundTrip(arrWire(u1Bytes, "|i1", List.of(4))), int[].class));

            final byte[] u2Bytes = packShorts(ByteOrder.LITTLE_ENDIAN, (short) 0, (short) 40000);
            assertArrayEquals(
                    new int[] {0, 40000},
                    session.fromWire(msgpackRoundTrip(arrWire(u2Bytes, "<u2", List.of(2))), int[].class));
            assertArrayEquals(
                    new double[] {0.0, 40000.0},
                    session.fromWire(msgpackRoundTrip(arrWire(u2Bytes, "<u2", List.of(2))), double[].class));

            final byte[] u8Bytes = packLongs(ByteOrder.LITTLE_ENDIAN, 42L, Long.MIN_VALUE);
            assertArrayEquals(
                    new double[] {42.0, 9223372036854775808.0},
                    session.fromWire(msgpackRoundTrip(arrWire(u8Bytes, "<u8", List.of(2))), double[].class));
        }
    }

    @Test
    void bigEndianAndNativeEndianArraysDecodeAccurately() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            final byte[] beInt64 = packLongs(ByteOrder.BIG_ENDIAN, -10L, 0L, 123456L);
            assertArrayEquals(
                    new int[] {-10, 0, 123456},
                    session.fromWire(msgpackRoundTrip(arrWire(beInt64, ">i8", List.of(3))), int[].class));
            assertArrayEquals(
                    new int[] {-10, 0, 123456},
                    session.fromWire(msgpackRoundTrip(shmWire(arena, beInt64, ">i8", 3)), int[].class));

            final byte[] beFloat64 = packDoubles(ByteOrder.BIG_ENDIAN, 1.5, -3.25);
            assertArrayEquals(
                    new double[] {1.5, -3.25},
                    session.fromWire(msgpackRoundTrip(arrWire(beFloat64, ">f8", List.of(2))), double[].class));
            assertArrayEquals(
                    new float[] {1.5f, -3.25f},
                    session.fromWire(msgpackRoundTrip(shmWire(arena, beFloat64, ">f8", 2)), float[].class));

            final byte[] nativeInt32 = packInts(ByteOrder.nativeOrder(), 7, 8, 9);
            assertArrayEquals(
                    new int[] {7, 8, 9},
                    session.fromWire(msgpackRoundTrip(arrWire(nativeInt32, "=i4", List.of(3))), int[].class));
        }
    }

    @Test
    void meshCanvasSessionAcceptsDefaultInt64EdgePairsViaDispatcher() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);
            final AtomicReference<int[]> previewEdges = new AtomicReference<>();
            final AtomicReference<int[]> commitEdges = new AtomicReference<>();

            final MeshCanvasSession canvasSession = new MeshCanvasSession() {
                @Override
                public Point2 anchor() {
                    return new Point2(0.0f, 0.0f);
                }

                @Override
                public Registration observeAnchorMoved(final Consumer<Point2> listener) {
                    return () -> {};
                }

                @Override
                public void showPreview(final List<Point2> vertices, final int[] edgePairs) {
                    previewEdges.set(edgePairs);
                }

                @Override
                public void clearPreview() {}

                @Override
                public List<Integer> commit(final List<Point2> vertices, final int[] edgePairs) {
                    commitEdges.set(edgePairs);
                    return List.of(0, 1, 2);
                }

                @Override
                public void deactivate() {}

                @Override
                public void close() {}
            };

            final Object verticesWire = msgpackRoundTrip(List.of(
                    Map.of("$r", Point2.class.getName(), "f", Map.of("x", 0.0, "y", 0.0)),
                    Map.of("$r", Point2.class.getName(), "f", Map.of("x", 1.0, "y", 0.0)),
                    Map.of("$r", Point2.class.getName(), "f", Map.of("x", 1.0, "y", 1.0))));
            final byte[] int64EdgeBytes = packLongs(ByteOrder.LITTLE_ENDIAN, 0L, 1L, 1L, 2L);
            final Object edgesArrWire = msgpackRoundTrip(arrWire(int64EdgeBytes, "<i8", List.of(4)));
            final Object edgesShmWire = msgpackRoundTrip(shmWire(arena, int64EdgeBytes, "<i8", 4));

            final int showPreviewId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MeshCanvasSession.class.getName(),
                    "showPreview",
                    new Object[] {verticesWire, edgesArrWire},
                    session);
            assertTrue(showPreviewId >= 0, "Expected MeshCanvasSession.showPreview methodId");
            GeneratedSdkDispatcher.INSTANCE.invoke(
                    showPreviewId, canvasSession, new Object[] {verticesWire, edgesArrWire}, session);
            assertArrayEquals(new int[] {0, 1, 1, 2}, previewEdges.get());

            final int commitId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    MeshCanvasSession.class.getName(), "commit", new Object[] {verticesWire, edgesShmWire}, session);
            assertTrue(commitId >= 0, "Expected MeshCanvasSession.commit methodId");
            GeneratedSdkDispatcher.INSTANCE.invoke(
                    commitId, canvasSession, new Object[] {verticesWire, edgesShmWire}, session);
            assertArrayEquals(new int[] {0, 1, 1, 2}, commitEdges.get());
        }
    }

    @Test
    void integerOverflowAndIncompatibleTypesThrowIllegalArgumentException() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            // int64 > Integer.MAX_VALUE
            final byte[] overflowHigh = packLongs(ByteOrder.LITTLE_ENDIAN, 1L, (long) Integer.MAX_VALUE + 1L);
            final IllegalArgumentException highEx = assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(overflowHigh, "<i8", List.of(2))), int[].class));
            assertTrue(highEx.getMessage().contains("<i8"));
            assertTrue(highEx.getMessage().contains("index 1"));

            // int64 < Integer.MIN_VALUE via $shm
            final byte[] overflowLow = packLongs(ByteOrder.LITTLE_ENDIAN, (long) Integer.MIN_VALUE - 1L);
            final IllegalArgumentException lowEx = assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(shmWire(arena, overflowLow, "<i8", 1)), int[].class));
            assertTrue(lowEx.getMessage().contains("<i8"));
            assertTrue(lowEx.getMessage().contains("index 0"));

            // uint32 > Integer.MAX_VALUE
            final byte[] u4Overflow = packInts(ByteOrder.LITTLE_ENDIAN, 0x8000_0000);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(u4Overflow, "<u4", List.of(1))), int[].class));

            // uint64 > Integer.MAX_VALUE
            final byte[] u8Overflow = packLongs(ByteOrder.LITTLE_ENDIAN, Long.MIN_VALUE);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(u8Overflow, "<u8", List.of(1))), int[].class));

            // float64 / float32 / bool -> int[]
            final byte[] f64Bytes = packDoubles(ByteOrder.LITTLE_ENDIAN, 1.0, 2.0);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(f64Bytes, "<f8", List.of(2))), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(shmWire(arena, f64Bytes, "<f8", 2)), int[].class));

            final byte[] f32Bytes = packFloats(ByteOrder.LITTLE_ENDIAN, 1.0f);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(f32Bytes, "<f4", List.of(1))), int[].class));

            final byte[] boolBytes = {0, 1};
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(boolBytes, "|b1", List.of(2))), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(boolBytes, "|b1", List.of(2))), double[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(boolBytes, "|b1", List.of(2))), float[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(boolBytes, "|b1", List.of(2))), byte[].class));

            // multi-byte numeric arrays -> byte[]
            final byte[] i4Bytes = packInts(ByteOrder.LITTLE_ENDIAN, 1, 2);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(i4Bytes, "<i4", List.of(2))), byte[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(shmWire(arena, i4Bytes, "<i4", 2)), byte[].class));

            // object array target rejected
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(msgpackRoundTrip(arrWire(i4Bytes, "<i4", List.of(2))), String[].class));
        }
    }

    @Test
    void malformedMetadataAndTruncatedBuffersFailFast() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);
            final byte[] validBytes = packInts(ByteOrder.LITTLE_ENDIAN, 1, 2);

            // Missing dt or sh
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(validBytes, null, List.of(2)), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(validBytes, "<i4", null), int[].class));

            // Unknown or invalid dt
            for (final String badDt : List.of("", "i4", "<x4", "<f2", "|i4", "|b4", "?i4", "<i3")) {
                assertThrows(
                        IllegalArgumentException.class,
                        () -> session.fromWire(arrWire(validBytes, badDt, List.of(2)), int[].class),
                        "Expected rejection for dt=" + badDt);
            }

            // Negative dimension, non-integer dimension, shape overflow
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(validBytes, "<i4", List.of(-2)), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(validBytes, "<i4", List.of(2.0)), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(new byte[0], "<i4", List.of(100_000, 100_000)), int[][].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(new byte[0], "<f8", List.of(500_000_000)), double[].class));

            // Truncated or oversized buffer
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(new byte[6], "<i4", List.of(2)), int[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(new byte[12], "<i4", List.of(2)), int[].class));

            // Truncated $shm slice
            final Map<String, Object> badShm = shmWire(arena, validBytes, "<i4", 2);
            badShm.put("len", 4);
            assertThrows(IllegalArgumentException.class, () -> session.fromWire(badShm, int[].class));

            // Degenerate huge outer dimension with trailing zero must not OOM
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(new byte[0], "<f8", List.of(1_000_000_000, 0)), double[][].class));

            // $shm without arena configured
            final PythonSdkGatewaySession noShmSession = newSession(scope, new ObjectHandleRegistry(), null);
            final Map<String, Object> validShm = shmWire(arena, validBytes, "<i4", 2);
            assertThrows(IllegalArgumentException.class, () -> noShmSession.fromWire(validShm, int[].class));
        }
    }

    @Test
    void multiDimensionalArraysAndTextureAtlasOutlineDecodeAcrossArrAndShm() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            final byte[] ringF64 = packDoubles(ByteOrder.LITTLE_ENDIAN, 0.0, 0.0, 10.0, 0.0, 10.0, 5.0, 0.0, 5.0);
            final byte[] ringF32 =
                    packFloats(ByteOrder.LITTLE_ENDIAN, 0.0f, 0.0f, 10.0f, 0.0f, 10.0f, 5.0f, 0.0f, 5.0f);

            for (final Object ringWire : List.of(
                    msgpackRoundTrip(arrWire(ringF64, "<f8", List.of(4, 2))),
                    msgpackRoundTrip(shmWire(arena, ringF64, "<f8", 4, 2)),
                    msgpackRoundTrip(arrWire(ringF32, "<f4", List.of(4, 2))),
                    msgpackRoundTrip(shmWire(arena, ringF32, "<f4", 4, 2)))) {
                final int ofMethodId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                        TextureAtlasOutline.class.getName(), "of", new Object[] {ringWire}, session);
                assertTrue(ofMethodId >= 0, "Expected TextureAtlasOutline.of(double[][]) methodId");
                final Object result =
                        GeneratedSdkDispatcher.INSTANCE.invoke(ofMethodId, null, new Object[] {ringWire}, session);
                final TextureAtlasOutline outline = assertInstanceOf(TextureAtlasOutline.class, result);
                assertEquals(1, outline.rings().size());
                final double[][] decodedRing = outline.rings().get(0);
                assertEquals(4, decodedRing.length);
                assertArrayEquals(new double[] {0.0, 0.0}, decodedRing[0]);
                assertArrayEquals(new double[] {10.0, 0.0}, decodedRing[1]);
                assertArrayEquals(new double[] {10.0, 5.0}, decodedRing[2]);
                assertArrayEquals(new double[] {0.0, 5.0}, decodedRing[3]);
            }

            // int[][] from <i8, float[][] from <f8, byte[][] from |u1
            final int[][] int2d = session.fromWire(
                    msgpackRoundTrip(arrWire(packLongs(ByteOrder.LITTLE_ENDIAN, 1, 2, 3, 4), "<i8", List.of(2, 2))),
                    int[][].class);
            assertArrayEquals(new int[] {1, 2}, int2d[0]);
            assertArrayEquals(new int[] {3, 4}, int2d[1]);

            final float[][] float2d = session.fromWire(
                    msgpackRoundTrip(shmWire(arena, packDoubles(ByteOrder.LITTLE_ENDIAN, 1.5, 2.5), "<f8", 1, 2)),
                    float[][].class);
            assertArrayEquals(new float[] {1.5f, 2.5f}, float2d[0]);

            final byte[][] byte2d = session.fromWire(
                    msgpackRoundTrip(arrWire(new byte[] {1, 2, 3, 4, 5, 6}, "|u1", List.of(2, 3))), byte[][].class);
            assertArrayEquals(new byte[] {1, 2, 3}, byte2d[0]);
            assertArrayEquals(new byte[] {4, 5, 6}, byte2d[1]);

            // 3D double[][][]
            final double[][][] cube = session.fromWire(
                    msgpackRoundTrip(arrWire(
                            packDoubles(ByteOrder.LITTLE_ENDIAN, 1, 2, 3, 4, 5, 6, 7, 8), "<f8", List.of(2, 2, 2))),
                    double[][][].class);
            assertEquals(2, cube.length);
            assertArrayEquals(new double[] {1, 2}, cube[0][0]);
            assertArrayEquals(new double[] {3, 4}, cube[0][1]);
            assertArrayEquals(new double[] {5, 6}, cube[1][0]);
            assertArrayEquals(new double[] {7, 8}, cube[1][1]);

            // Empty 2D shape [0, 2]
            final double[][] empty2d =
                    session.fromWire(msgpackRoundTrip(arrWire(new byte[0], "<f8", List.of(0, 2))), double[][].class);
            assertEquals(0, empty2d.length);

            // Rank mismatch rejections
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(ringF64, "<f8", List.of(4, 2)), double[].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(ringF64, "<f8", List.of(8)), double[][].class));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> session.fromWire(arrWire(ringF64, "<f8", List.of(2, 2, 2)), double[][].class));
        }
    }

    @Test
    void compatibilityScoreDifferentiatesExactConvertibleAndIncompatibleOverloads() throws Exception {
        try (DisposableScope scope = new DisposableScope();
                SharedMemoryArena arena = SharedMemoryArena.open(tempDir, 64 * 1024)) {
            final PythonSdkGatewaySession session = newSession(scope, new ObjectHandleRegistry(), arena);

            final Object i4Arr = msgpackRoundTrip(arrWire(packInts(ByteOrder.LITTLE_ENDIAN, 1, 2), "<i4", List.of(2)));
            final Object i8Shm = msgpackRoundTrip(shmWire(arena, packLongs(ByteOrder.LITTLE_ENDIAN, 1, 2), "<i8", 2));
            final Object f8Arr =
                    msgpackRoundTrip(arrWire(packDoubles(ByteOrder.LITTLE_ENDIAN, 1.0, 2.0), "<f8", List.of(2)));
            final Object f4Shm =
                    msgpackRoundTrip(shmWire(arena, packFloats(ByteOrder.LITTLE_ENDIAN, 1.0f, 2.0f), "<f4", 2));
            final Object u1Arr = msgpackRoundTrip(arrWire(new byte[] {1, 2}, "|u1", List.of(2)));
            final Object f8Mat = msgpackRoundTrip(
                    arrWire(packDoubles(ByteOrder.LITTLE_ENDIAN, 0, 0, 1, 0, 1, 1, 0, 1), "<f8", List.of(4, 2)));

            // <i4 1D
            assertEquals(10, session.compatibilityScore(i4Arr, int[].class));
            assertEquals(8, session.compatibilityScore(i4Arr, double[].class));
            assertEquals(8, session.compatibilityScore(i4Arr, float[].class));
            assertEquals(-1, session.compatibilityScore(i4Arr, byte[].class));
            assertEquals(-1, session.compatibilityScore(i4Arr, int[][].class));

            // <i8 1D ($shm)
            assertEquals(8, session.compatibilityScore(i8Shm, int[].class));
            assertEquals(8, session.compatibilityScore(i8Shm, double[].class));
            assertEquals(-1, session.compatibilityScore(i8Shm, byte[].class));

            // <f8 1D
            assertEquals(10, session.compatibilityScore(f8Arr, double[].class));
            assertEquals(8, session.compatibilityScore(f8Arr, float[].class));
            assertEquals(-1, session.compatibilityScore(f8Arr, int[].class));
            assertEquals(-1, session.compatibilityScore(f8Arr, byte[].class));

            // <f4 1D ($shm)
            assertEquals(10, session.compatibilityScore(f4Shm, float[].class));
            assertEquals(8, session.compatibilityScore(f4Shm, double[].class));
            assertEquals(-1, session.compatibilityScore(f4Shm, int[].class));

            // |u1 1D
            assertEquals(10, session.compatibilityScore(u1Arr, byte[].class));
            assertEquals(8, session.compatibilityScore(u1Arr, int[].class));

            // <f8 2D
            assertEquals(10, session.compatibilityScore(f8Mat, double[][].class));
            assertEquals(8, session.compatibilityScore(f8Mat, float[][].class));
            assertEquals(-1, session.compatibilityScore(f8Mat, int[][].class));
            assertEquals(-1, session.compatibilityScore(f8Mat, double[].class));
            assertEquals(-1, session.compatibilityScore(f8Mat, double[][][].class));

            // Malformed metadata or unsupported target
            assertEquals(-1, session.compatibilityScore(arrWire(new byte[8], null, List.of(2)), int[].class));
            assertEquals(-1, session.compatibilityScore(arrWire(new byte[4], "<i4", List.of(2)), int[].class));
            assertEquals(-1, session.compatibilityScore(i4Arr, String[].class));
        }
    }
}
