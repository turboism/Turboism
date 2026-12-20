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
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    private static byte[] assertDoesNotThrowEncode(final Object value) {
        try {
            return MessagePackCodec.encode(value);
        } catch (IOException unexpected) {
            throw new AssertionError(unexpected);
        }
    }
}
