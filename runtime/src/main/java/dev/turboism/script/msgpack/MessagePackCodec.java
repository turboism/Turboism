package dev.turboism.script.msgpack;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bounded, deterministic MessagePack v5 binary codec and length-prefixed frame transport for the
 * out-of-process Python SDK gateway.
 *
 * <p>Frames on the wire carry a 4-byte big-endian payload length followed by one MessagePack value.
 * Decoding enforces explicit payload, nesting, collection, and string bounds so an untrusted worker
 * process cannot exhaust host JVM heap or stack memory.</p>
 */
public final class MessagePackCodec {

    /** Maximum frame payload size (16 MiB; bulk numerical arrays use shared-memory arenas). */
    public static final int MAX_FRAME_BYTES = 16 * 1024 * 1024;

    /** Maximum recursive nesting depth for maps and arrays. */
    public static final int MAX_NESTING_DEPTH = 64;

    /** Maximum element count in a single array or map. */
    public static final int MAX_COLLECTION_ELEMENTS = 131_072;

    private static final int INITIAL_ENCODE_BUFFER_BYTES = 256;

    private MessagePackCodec() {}

    /**
     * Encodes {@code value} into a raw MessagePack byte array.
     *
     * @param value supported value ({@code null}, {@link Boolean}, primitive {@link Number} wrappers,
     *     {@link String}, {@code byte[]}, {@link List}, or {@link Map})
     * @return encoded MessagePack bytes
     * @throws IOException when {@code value} contains an unsupported type or exceeds frame bounds
     */
    public static byte[] encode(final Object value) throws IOException {
        final BoundedByteOutput out = new BoundedByteOutput(INITIAL_ENCODE_BUFFER_BYTES, MAX_FRAME_BYTES);
        packValue(out, value, 0);
        return out.toByteArray();
    }

    /**
     * Decodes a raw MessagePack byte array into Java primitives, {@code byte[]}, {@link List}, and
     * {@link Map}.
     *
     * @param bytes raw MessagePack payload
     * @return decoded object graph
     * @throws IOException when {@code bytes} is malformed, truncated, or exceeds bounds
     */
    public static Object decode(final byte[] bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0) {
            throw new EOFException("Empty MessagePack payload");
        }
        if (bytes.length > MAX_FRAME_BYTES) {
            throw new IOException("MessagePack frame exceeds " + MAX_FRAME_BYTES + " bytes: " + bytes.length);
        }
        final BufferCursor cursor = new BufferCursor(bytes);
        final Object value = unpackValue(cursor, 0);
        if (cursor.remaining() != 0) {
            throw new IOException("Trailing bytes after MessagePack root value: " + cursor.remaining());
        }
        return value;
    }

    /**
     * Writes one 4-byte length-prefixed MessagePack frame to {@code output} and flushes it.
     *
     * @param output destination stream
     * @param value root MessagePack value
     * @throws IOException on encoding or I/O failure
     */
    public static void writeFrame(final OutputStream output, final Object value) throws IOException {
        Objects.requireNonNull(output, "output");
        final byte[] payload = encode(value);
        final byte[] header = ByteBuffer.allocate(4).putInt(payload.length).array();
        output.write(header);
        output.write(payload);
        output.flush();
    }

    /**
     * Reads one 4-byte length-prefixed MessagePack frame from {@code input}.
     *
     * @param input source stream
     * @return decoded frame value, or {@code null} when clean EOF occurs before the first header byte
     * @throws IOException on malformed length, truncated payload, or I/O failure
     */
    public static Object readFrame(final InputStream input) throws IOException {
        Objects.requireNonNull(input, "input");
        final int first = input.read();
        if (first < 0) {
            return null;
        }
        final byte[] header = new byte[4];
        header[0] = (byte) first;
        readFully(input, header, 1, 3);
        final int length = ByteBuffer.wrap(header).getInt();
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw new IOException("Invalid MessagePack frame length: " + length);
        }
        final byte[] payload = new byte[length];
        readFully(input, payload, 0, length);
        return decode(payload);
    }

    private static void readFully(final InputStream input, final byte[] target, final int offset, final int length)
            throws IOException {
        int total = 0;
        while (total < length) {
            final int read = input.read(target, offset + total, length - total);
            if (read < 0) {
                throw new EOFException("Truncated MessagePack frame: expected " + length + " bytes, got " + total);
            }
            total += read;
        }
    }

    private static void packValue(final BoundedByteOutput out, final Object value, final int depth) throws IOException {
        if (depth > MAX_NESTING_DEPTH) {
            throw new IOException("MessagePack encoding exceeded max nesting depth " + MAX_NESTING_DEPTH);
        }
        if (value == null) {
            out.writeByte(0xC0);
        } else if (value instanceof Boolean bool) {
            out.writeByte(bool ? 0xC3 : 0xC2);
        } else if (value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long) {
            packLong(out, ((Number) value).longValue());
        } else if (value instanceof Float || value instanceof Double) {
            packDouble(out, ((Number) value).doubleValue());
        } else if (value instanceof Number) {
            throw new IOException("Unsupported MessagePack Number subclass: "
                    + value.getClass().getName());
        } else if (value instanceof String text) {
            packString(out, text);
        } else if (value instanceof byte[] binary) {
            packBinary(out, binary);
        } else if (value instanceof List<?> list) {
            packArray(out, list, depth + 1);
        } else if (value instanceof Map<?, ?> map) {
            packMap(out, map, depth + 1);
        } else {
            throw new IOException(
                    "Unsupported MessagePack value type: " + value.getClass().getName());
        }
    }

    private static void packLong(final BoundedByteOutput out, final long v) throws IOException {
        if (v >= 0 && v <= 0x7FL) {
            out.writeByte((int) v);
        } else if (v >= -32L && v < 0L) {
            out.writeByte((int) (v & 0xFFL));
        } else if (v >= 0L && v <= 0xFFL) {
            out.writeByte(0xCC);
            out.writeByte((int) v);
        } else if (v >= 0L && v <= 0xFFFFL) {
            out.writeByte(0xCD);
            writeShort(out, (int) v);
        } else if (v >= 0L && v <= 0xFFFF_FFFFL) {
            out.writeByte(0xCE);
            writeInt(out, (int) v);
        } else if (v >= Byte.MIN_VALUE && v <= Byte.MAX_VALUE) {
            out.writeByte(0xD0);
            out.writeByte((int) v & 0xFF);
        } else if (v >= Short.MIN_VALUE && v <= Short.MAX_VALUE) {
            out.writeByte(0xD1);
            writeShort(out, (int) v);
        } else if (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) {
            out.writeByte(0xD2);
            writeInt(out, (int) v);
        } else {
            out.writeByte(0xD3);
            writeLong(out, v);
        }
    }

    private static void packDouble(final BoundedByteOutput out, final double v) throws IOException {
        out.writeByte(0xCB);
        writeLong(out, Double.doubleToRawLongBits(v));
    }

    private static void packString(final BoundedByteOutput out, final String text) throws IOException {
        final byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_FRAME_BYTES) {
            throw new IOException("MessagePack string exceeds maximum length: " + utf8.length);
        }
        final int len = utf8.length;
        if (len <= 31) {
            out.writeByte(0xA0 | len);
        } else if (len <= 0xFF) {
            out.writeByte(0xD9);
            out.writeByte(len);
        } else if (len <= 0xFFFF) {
            out.writeByte(0xDA);
            writeShort(out, len);
        } else {
            out.writeByte(0xDB);
            writeInt(out, len);
        }
        out.writeBytes(utf8);
    }

    private static void packBinary(final BoundedByteOutput out, final byte[] bytes) throws IOException {
        if (bytes.length > MAX_FRAME_BYTES) {
            throw new IOException("MessagePack binary exceeds maximum length: " + bytes.length);
        }
        final int len = bytes.length;
        if (len <= 0xFF) {
            out.writeByte(0xC4);
            out.writeByte(len);
        } else if (len <= 0xFFFF) {
            out.writeByte(0xC5);
            writeShort(out, len);
        } else {
            out.writeByte(0xC6);
            writeInt(out, len);
        }
        out.writeBytes(bytes);
    }

    private static void packArray(final BoundedByteOutput out, final List<?> list, final int depth) throws IOException {
        final int len = list.size();
        if (len > MAX_COLLECTION_ELEMENTS) {
            throw new IOException("MessagePack array exceeds maximum element count: " + len);
        }
        if (len <= 15) {
            out.writeByte(0x90 | len);
        } else if (len <= 0xFFFF) {
            out.writeByte(0xDC);
            writeShort(out, len);
        } else {
            out.writeByte(0xDD);
            writeInt(out, len);
        }
        for (Object item : list) {
            packValue(out, item, depth);
        }
    }

    private static void packMap(final BoundedByteOutput out, final Map<?, ?> map, final int depth) throws IOException {
        final int len = map.size();
        if (len > MAX_COLLECTION_ELEMENTS) {
            throw new IOException("MessagePack map exceeds maximum entry count: " + len);
        }
        if (len <= 15) {
            out.writeByte(0x80 | len);
        } else if (len <= 0xFFFF) {
            out.writeByte(0xDE);
            writeShort(out, len);
        } else {
            out.writeByte(0xDF);
            writeInt(out, len);
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            packValue(out, entry.getKey(), depth);
            packValue(out, entry.getValue(), depth);
        }
    }

    private static void writeShort(final BoundedByteOutput out, final int v) throws IOException {
        out.writeByte((v >>> 8) & 0xFF);
        out.writeByte(v & 0xFF);
    }

    private static void writeInt(final BoundedByteOutput out, final int v) throws IOException {
        out.writeByte((v >>> 24) & 0xFF);
        out.writeByte((v >>> 16) & 0xFF);
        out.writeByte((v >>> 8) & 0xFF);
        out.writeByte(v & 0xFF);
    }

    private static void writeLong(final BoundedByteOutput out, final long v) throws IOException {
        out.writeByte((int) ((v >>> 56) & 0xFFL));
        out.writeByte((int) ((v >>> 48) & 0xFFL));
        out.writeByte((int) ((v >>> 40) & 0xFFL));
        out.writeByte((int) ((v >>> 32) & 0xFFL));
        out.writeByte((int) ((v >>> 24) & 0xFFL));
        out.writeByte((int) ((v >>> 16) & 0xFFL));
        out.writeByte((int) ((v >>> 8) & 0xFFL));
        out.writeByte((int) (v & 0xFFL));
    }

    private static final class BoundedByteOutput {
        private final ByteArrayOutputStream delegate;
        private final int maxBytes;

        private BoundedByteOutput(final int initialCapacity, final int maxBytes) {
            this.delegate = new ByteArrayOutputStream(initialCapacity);
            this.maxBytes = maxBytes;
        }

        private void writeByte(final int b) throws IOException {
            ensureRemaining(1);
            delegate.write(b);
        }

        private void writeBytes(final byte[] bytes) throws IOException {
            ensureRemaining(bytes.length);
            delegate.writeBytes(bytes);
        }

        private void ensureRemaining(final int additional) throws IOException {
            if (additional < 0 || additional > maxBytes - delegate.size()) {
                throw new IOException("Encoded MessagePack frame exceeds " + maxBytes + " bytes");
            }
        }

        private byte[] toByteArray() {
            return delegate.toByteArray();
        }
    }

    private static Object unpackValue(final BufferCursor cursor, final int depth) throws IOException {
        if (depth > MAX_NESTING_DEPTH) {
            throw new IOException("MessagePack decoding exceeded max nesting depth " + MAX_NESTING_DEPTH);
        }
        final int b = cursor.u8();
        if (b <= 0x7F) {
            return Long.valueOf(b);
        }
        if ((b & 0xF0) == 0x80) {
            return unpackMap(cursor, b & 0x0F, depth + 1);
        }
        if ((b & 0xF0) == 0x90) {
            return unpackArray(cursor, b & 0x0F, depth + 1);
        }
        if ((b & 0xE0) == 0xA0) {
            return cursor.utf8(b & 0x1F);
        }
        if (b >= 0xE0) {
            return Long.valueOf((byte) b);
        }
        return switch (b) {
            case 0xC0 -> null;
            case 0xC2 -> Boolean.FALSE;
            case 0xC3 -> Boolean.TRUE;
            case 0xC4 -> cursor.bytes(cursor.u8());
            case 0xC5 -> cursor.bytes(cursor.u16());
            case 0xC6 -> cursor.bytes(cursor.i32NonNegative());
            case 0xCA -> Double.valueOf(Float.intBitsToFloat(cursor.i32()));
            case 0xCB -> Double.valueOf(Double.longBitsToDouble(cursor.i64()));
            case 0xCC -> Long.valueOf(cursor.u8());
            case 0xCD -> Long.valueOf(cursor.u16());
            case 0xCE -> Long.valueOf(cursor.i32() & 0xFFFF_FFFFL);
            case 0xCF -> {
                final long unsigned = cursor.i64();
                if (unsigned < 0L) {
                    throw new IOException("uint64 value overflows signed 64-bit long");
                }
                yield Long.valueOf(unsigned);
            }
            case 0xD0 -> Long.valueOf((byte) cursor.u8());
            case 0xD1 -> Long.valueOf((short) cursor.u16());
            case 0xD2 -> Long.valueOf(cursor.i32());
            case 0xD3 -> Long.valueOf(cursor.i64());
            case 0xD9 -> cursor.utf8(cursor.u8());
            case 0xDA -> cursor.utf8(cursor.u16());
            case 0xDB -> cursor.utf8(cursor.i32NonNegative());
            case 0xDC -> unpackArray(cursor, cursor.u16(), depth + 1);
            case 0xDD -> unpackArray(cursor, cursor.i32NonNegative(), depth + 1);
            case 0xDE -> unpackMap(cursor, cursor.u16(), depth + 1);
            case 0xDF -> unpackMap(cursor, cursor.i32NonNegative(), depth + 1);
            default -> throw new IOException(String.format("Unsupported MessagePack tag 0x%02X", b));
        };
    }

    private static List<Object> unpackArray(final BufferCursor cursor, final int count, final int depth)
            throws IOException {
        if (count > MAX_COLLECTION_ELEMENTS || count > cursor.remaining()) {
            throw new IOException("MessagePack array count out of bounds: " + count);
        }
        final List<Object> items = new ArrayList<>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            items.add(unpackValue(cursor, depth));
        }
        return items;
    }

    private static Map<String, Object> unpackMap(final BufferCursor cursor, final int count, final int depth)
            throws IOException {
        if (count > MAX_COLLECTION_ELEMENTS || count * 2 > cursor.remaining()) {
            throw new IOException("MessagePack map count out of bounds: " + count);
        }
        final Map<String, Object> map = new LinkedHashMap<>(Math.min(count * 2, 1024));
        for (int i = 0; i < count; i++) {
            final Object rawKey = unpackValue(cursor, depth);
            final String key = rawKey instanceof String s ? s : String.valueOf(rawKey);
            final Object val = unpackValue(cursor, depth);
            map.put(key, val);
        }
        return map;
    }

    private static final class BufferCursor {
        private final byte[] data;
        private int pos;

        private BufferCursor(final byte[] data) {
            this.data = data;
        }

        private int remaining() {
            return data.length - pos;
        }

        private void require(final int count) throws EOFException {
            if (count < 0 || pos + count > data.length) {
                throw new EOFException("Truncated MessagePack payload at byte " + pos + " (needed " + count + ")");
            }
        }

        private int u8() throws EOFException {
            require(1);
            return data[pos++] & 0xFF;
        }

        private int u16() throws EOFException {
            require(2);
            final int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        private int i32() throws EOFException {
            require(4);
            final int v = ((data[pos] & 0xFF) << 24)
                    | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8)
                    | (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        private int i32NonNegative() throws IOException {
            final int v = i32();
            if (v < 0 || v > MAX_FRAME_BYTES) {
                throw new IOException("MessagePack length out of bounds: " + v);
            }
            return v;
        }

        private long i64() throws EOFException {
            require(8);
            final long v = ((long) (data[pos] & 0xFF) << 56)
                    | ((long) (data[pos + 1] & 0xFF) << 48)
                    | ((long) (data[pos + 2] & 0xFF) << 40)
                    | ((long) (data[pos + 3] & 0xFF) << 32)
                    | ((long) (data[pos + 4] & 0xFF) << 24)
                    | ((long) (data[pos + 5] & 0xFF) << 16)
                    | ((long) (data[pos + 6] & 0xFF) << 8)
                    | (long) (data[pos + 7] & 0xFF);
            pos += 8;
            return v;
        }

        private byte[] bytes(final int len) throws IOException {
            if (len < 0 || len > MAX_FRAME_BYTES) {
                throw new IOException("MessagePack binary length out of bounds: " + len);
            }
            require(len);
            final byte[] slice = new byte[len];
            System.arraycopy(data, pos, slice, 0, len);
            pos += len;
            return slice;
        }

        private String utf8(final int len) throws IOException {
            if (len < 0 || len > MAX_FRAME_BYTES) {
                throw new IOException("MessagePack string length out of bounds: " + len);
            }
            require(len);
            final String text = new String(data, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return text;
        }
    }
}
