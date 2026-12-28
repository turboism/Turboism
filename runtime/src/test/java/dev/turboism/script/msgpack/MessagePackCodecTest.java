package dev.turboism.script.msgpack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class MessagePackCodecTest {

    @Test
    void roundTripsPrimitivesStringsBinaryArraysAndMaps() throws Exception {
        final Map<String, Object> root = new LinkedHashMap<>();
        root.put("nil", null);
        root.put("boolTrue", true);
        root.put("boolFalse", false);
        root.put("posFixInt", 42L);
        root.put("negFixInt", -17L);
        root.put("int16", -12_345L);
        root.put("int32", 1_000_000L);
        root.put("int64", Long.MAX_VALUE);
        root.put("negInt64", Long.MIN_VALUE);
        root.put("double", 3.141592653589793d);
        root.put("utf8", "Live2D 模型 Python SDK 🚀");
        root.put("longString", "x".repeat(500));
        root.put("binary", new byte[] {0, 1, 2, (byte) 0xFE, (byte) 0xFF});
        root.put("list", List.of(1L, "two", List.of(true, false)));

        final byte[] encoded = MessagePackCodec.encode(root);
        @SuppressWarnings("unchecked")
        final Map<String, Object> decoded = (Map<String, Object>) MessagePackCodec.decode(encoded);

        assertNull(decoded.get("nil"));
        assertEquals(true, decoded.get("boolTrue"));
        assertEquals(false, decoded.get("boolFalse"));
        assertEquals(42L, ((Number) decoded.get("posFixInt")).longValue());
        assertEquals(-17L, ((Number) decoded.get("negFixInt")).longValue());
        assertEquals(-12_345L, ((Number) decoded.get("int16")).longValue());
        assertEquals(1_000_000L, ((Number) decoded.get("int32")).longValue());
        assertEquals(Long.MAX_VALUE, ((Number) decoded.get("int64")).longValue());
        assertEquals(Long.MIN_VALUE, ((Number) decoded.get("negInt64")).longValue());
        assertEquals(3.141592653589793d, ((Number) decoded.get("double")).doubleValue(), 1e-12);
        assertEquals("Live2D 模型 Python SDK 🚀", decoded.get("utf8"));
        assertEquals("x".repeat(500), decoded.get("longString"));
        assertArrayEquals(new byte[] {0, 1, 2, (byte) 0xFE, (byte) 0xFF}, (byte[]) decoded.get("binary"));
        assertEquals(List.of(1L, "two", List.of(true, false)), decoded.get("list"));
    }

    @Test
    void lengthPrefixedFrameStreamRoundTripsMultipleMessagesAndDetectsCleanEof() throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        MessagePackCodec.writeFrame(out, Map.of("op", "hello", "seq", 1L));
        MessagePackCodec.writeFrame(out, Map.of("op", "result", "ok", true));

        final ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        @SuppressWarnings("unchecked")
        final Map<String, Object> first = (Map<String, Object>) MessagePackCodec.readFrame(in);
        @SuppressWarnings("unchecked")
        final Map<String, Object> second = (Map<String, Object>) MessagePackCodec.readFrame(in);
        assertNull(MessagePackCodec.readFrame(in));

        assertEquals("hello", first.get("op"));
        assertEquals(1L, ((Number) first.get("seq")).longValue());
        assertEquals("result", second.get("op"));
        assertEquals(true, second.get("ok"));
    }

    @Test
    void rejectsTruncatedTrailingOversizedAndExcessivelyNestedFrames() {
        assertThrows(EOFException.class, () -> MessagePackCodec.decode(new byte[0]));

        final byte[] valid = assertDoesNotThrowEncode("ok");
        final byte[] withTrailing = new byte[valid.length + 1];
        System.arraycopy(valid, 0, withTrailing, 0, valid.length);
        assertThrows(IOException.class, () -> MessagePackCodec.decode(withTrailing));

        final byte[] oversizedHeader = ByteBuffer.allocate(4)
                .putInt(MessagePackCodec.MAX_FRAME_BYTES + 1)
                .array();
        final IOException frameErr = assertThrows(
                IOException.class, () -> MessagePackCodec.readFrame(new ByteArrayInputStream(oversizedHeader)));
        assertTrue(frameErr.getMessage().contains("Invalid MessagePack frame length")
                || frameErr.getMessage().contains("exceeds"));

        Object nested = "leaf";
        for (int i = 0; i <= MessagePackCodec.MAX_NESTING_DEPTH + 2; i++) {
            final List<Object> wrapper = new ArrayList<>(1);
            wrapper.add(nested);
            nested = wrapper;
        }
        final Object deepGraph = nested;
        assertThrows(IOException.class, () -> MessagePackCodec.encode(deepGraph));
    }

    @Test
    void rejectsOversizedGraphIncrementallyAndNonPrimitiveNumberSubclasses() {
        final byte[] chunk = new byte[4 * 1024 * 1024];
        final List<byte[]> oversized = List.of(chunk, chunk, chunk, chunk, chunk);
        final IOException sizeErr = assertThrows(IOException.class, () -> MessagePackCodec.encode(oversized));
        assertTrue(sizeErr.getMessage().contains("exceeds"));

        assertThrows(IOException.class, () -> MessagePackCodec.encode(BigInteger.valueOf(1234567890123456789L)));
        assertThrows(IOException.class, () -> MessagePackCodec.encode(new BigDecimal("12345.67890123456789")));
    }

    @Test
    void writeFrameAndWriteResponseFrameEmitCompleteFrameInSingleWriteCallAndMatchByteForByte() throws Exception {
        final CountingOutputStream frameOut = new CountingOutputStream();
        final Map<String, Object> responseMap = new LinkedHashMap<>();
        responseMap.put("t", "RES");
        responseMap.put("id", 12345L);
        responseMap.put("ok", Boolean.TRUE);
        responseMap.put("v", List.of("ParamAngleX", 0.75d, Map.of("$h", 99L), "日本語🚀"));
        MessagePackCodec.writeFrame(frameOut, responseMap);
        assertEquals(1, frameOut.writeCalls(), "writeFrame must emit length prefix + payload in one write call");
        assertEquals(1, frameOut.flushCalls());

        final CountingOutputStream directOut = new CountingOutputStream();
        MessagePackCodec.writeResponseFrame(
                directOut, 12345L, List.of("ParamAngleX", 0.75d, Map.of("$h", 99L), "日本語🚀"), List.of());
        assertEquals(
                1, directOut.writeCalls(), "writeResponseFrame must emit length prefix + payload in one write call");
        assertEquals(1, directOut.flushCalls());
        assertArrayEquals(frameOut.toByteArray(), directOut.toByteArray());

        // With inline relCbs
        final CountingOutputStream mapRelOut = new CountingOutputStream();
        responseMap.put("relCbs", List.of(7, 8, 9));
        MessagePackCodec.writeFrame(mapRelOut, responseMap);

        final CountingOutputStream directRelOut = new CountingOutputStream();
        MessagePackCodec.writeResponseFrame(
                directRelOut, 12345L, List.of("ParamAngleX", 0.75d, Map.of("$h", 99L), "日本語🚀"), List.of(7, 8, 9));
        assertEquals(1, directRelOut.writeCalls());
        assertArrayEquals(mapRelOut.toByteArray(), directRelOut.toByteArray());

        @SuppressWarnings("unchecked")
        final Map<String, Object> decoded =
                (Map<String, Object>) MessagePackCodec.readFrame(new ByteArrayInputStream(directRelOut.toByteArray()));
        assertEquals("RES", decoded.get("t"));
        assertEquals(12345L, ((Number) decoded.get("id")).longValue());
        assertEquals(Boolean.TRUE, decoded.get("ok"));
        assertEquals(List.of(7L, 8L, 9L), decoded.get("relCbs"));
    }

    @Test
    void readFrameHandlesChunkedHeaderReadsAndLargePayloadsAboveReusableBufferCap() throws Exception {
        final ByteArrayOutputStream raw = new ByteArrayOutputStream();
        final String largeAscii = "A".repeat(128 * 1024);
        MessagePackCodec.writeResponseFrame(raw, 1L, largeAscii, null);
        MessagePackCodec.writeResponseFrame(raw, 2L, "small-after-large", List.of(42));

        // Feed 1 byte at a time to exercise partial header & payload reads
        final InputStream trickleIn = new InputStream() {
            private final byte[] bytes = raw.toByteArray();
            private int pos;

            @Override
            public int read() {
                return pos < bytes.length ? (bytes[pos++] & 0xFF) : -1;
            }

            @Override
            public int read(final byte[] b, final int off, final int len) {
                if (pos >= bytes.length) {
                    return -1;
                }
                b[off] = bytes[pos++];
                return 1;
            }
        };

        @SuppressWarnings("unchecked")
        final Map<String, Object> first = (Map<String, Object>) MessagePackCodec.readFrame(trickleIn);
        @SuppressWarnings("unchecked")
        final Map<String, Object> second = (Map<String, Object>) MessagePackCodec.readFrame(trickleIn);
        assertNull(MessagePackCodec.readFrame(trickleIn));

        assertEquals(largeAscii, first.get("v"));
        assertEquals("small-after-large", second.get("v"));
        assertEquals(List.of(42L), second.get("relCbs"));
    }

    @Test
    void concurrentFullDuplexReadAndWriteFramesPreserveIntegrity() throws Exception {
        final int frameCount = 200;
        final PipedOutputStream pipeOut = new PipedOutputStream();
        final PipedInputStream pipeIn = new PipedInputStream(pipeOut, 16 * 1024);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<Void> writer = pool.submit((Callable<Void>) () -> {
                for (int i = 0; i < frameCount; i++) {
                    MessagePackCodec.writeResponseFrame(pipeOut, i, "part-" + i, i % 10 == 0 ? List.of(i) : List.of());
                }
                pipeOut.close();
                return null;
            });
            final Future<Integer> reader = pool.submit(() -> {
                int count = 0;
                while (true) {
                    @SuppressWarnings("unchecked")
                    final Map<String, Object> frame = (Map<String, Object>) MessagePackCodec.readFrame(pipeIn);
                    if (frame == null) {
                        break;
                    }
                    assertEquals("RES", frame.get("t"));
                    assertEquals((long) count, ((Number) frame.get("id")).longValue());
                    assertEquals("part-" + count, frame.get("v"));
                    if (count % 10 == 0) {
                        assertEquals(List.of((long) count), frame.get("relCbs"));
                    } else {
                        assertNull(frame.get("relCbs"));
                    }
                    count++;
                }
                return count;
            });
            writer.get();
            assertEquals(frameCount, reader.get());
        } finally {
            pool.shutdownNow();
            pipeIn.close();
            pipeOut.close();
        }
    }

    private static final class CountingOutputStream extends OutputStream {
        private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
        private final AtomicInteger writes = new AtomicInteger();
        private final AtomicInteger flushes = new AtomicInteger();

        @Override
        public void write(final int b) {
            writes.incrementAndGet();
            delegate.write(b);
        }

        @Override
        public void write(final byte[] b, final int off, final int len) {
            writes.incrementAndGet();
            delegate.write(b, off, len);
        }

        @Override
        public void flush() {
            flushes.incrementAndGet();
        }

        private int writeCalls() {
            return writes.get();
        }

        private int flushCalls() {
            return flushes.get();
        }

        private byte[] toByteArray() {
            return delegate.toByteArray();
        }
    }

    private static byte[] assertDoesNotThrowEncode(final Object value) {
        try {
            return MessagePackCodec.encode(value);
        } catch (IOException unexpected) {
            throw new AssertionError(unexpected);
        }
    }
}
