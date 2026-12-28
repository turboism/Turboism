package dev.turboism.script.msgpack;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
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

    private static final int INITIAL_ENCODE_BUFFER_BYTES = 512;
    private static final int MAX_REUSABLE_BUFFER_BYTES = 64 * 1024;
    private static final int FRAME_HEADER_BYTES = 4;

    private static final byte[] KEY_T = preencodeFixStr("t");
    private static final byte[] KEY_ID = preencodeFixStr("id");
    private static final byte[] KEY_OK = preencodeFixStr("ok");
    private static final byte[] KEY_V = preencodeFixStr("v");
    private static final byte[] KEY_REL_CBS = preencodeFixStr("relCbs");
    private static final byte[] KEY_ERR = preencodeFixStr("err");
    private static final byte[] KEY_M = preencodeFixStr("m");
    private static final byte[] KEY_H = preencodeFixStr("h");
    private static final byte[] KEY_A = preencodeFixStr("a");
    private static final byte[] KEY_O = preencodeFixStr("o");
    private static final byte[] KEY_N = preencodeFixStr("n");
    private static final byte[] KEY_REL = preencodeFixStr("rel");
    private static final byte[] KEY_OWNER = preencodeFixStr("owner");
    private static final byte[] KEY_CTX = preencodeFixStr("ctx");
    private static final byte[] KEY_CB_REQ = preencodeFixStr("cbReq");
    private static final byte[] KEY_SHM_ACK = preencodeFixStr("shmAck");
    private static final byte[] KEY_CODE = preencodeFixStr("code");
    private static final byte[] KEY_MSG = preencodeFixStr("msg");
    private static final byte[] KEY_TYPE = preencodeFixStr("type");
    private static final byte[] KEY_FIELDS = preencodeFixStr("fields");
    private static final byte[] VAL_RES = preencodeFixStr("RES");
    private static final byte[] VAL_INV = preencodeFixStr("INV");
    private static final byte[] VAL_OVL = preencodeFixStr("OVL");
    private static final byte[] VAL_TXB = preencodeFixStr("TXB");
    private static final byte[] VAL_CB = preencodeFixStr("CB");
    private static final byte[] VAL_CBR = preencodeFixStr("CBR");
    private static final byte[] VAL_CB_RELEASE = preencodeFixStr("CB_RELEASE");
    private static final byte[] VAL_FUT_DONE = preencodeFixStr("FUT_DONE");
    private static final byte[] VAL_PING = preencodeFixStr("PING");
    private static final byte[] VAL_PONG = preencodeFixStr("PONG");
    private static final byte[] TAG_H = preencodeFixStr("$h");
    private static final byte[] TAG_R = preencodeFixStr("$r");
    private static final byte[] TAG_E = preencodeFixStr("$e");
    private static final byte[] TAG_CB = preencodeFixStr("$cb");
    private static final byte[] TAG_CBM = preencodeFixStr("$cbm");
    private static final byte[] TAG_CLS = preencodeFixStr("$cls");
    private static final byte[] TAG_SHM = preencodeFixStr("$shm");
    private static final byte[] TAG_FUT = preencodeFixStr("$fut");
    private static final byte[] TAG_STREAM = preencodeFixStr("$stream");
    private static final byte[] TAG_ARR = preencodeFixStr("$arr");
    private static final byte[] TAG_MAP = preencodeFixStr("$map");
    private static final byte[] TAG_P = preencodeFixStr("$p");
    private static final byte[] TAG_T = preencodeFixStr("$t");
    private static final byte[] TAG_ERR = preencodeFixStr("$err");
    private static final byte[] TAG_TX_REF = preencodeFixStr("$tx_ref");

    private static final ThreadLocal<CodecScratch> SCRATCH = ThreadLocal.withInitial(CodecScratch::new);

    private MessagePackCodec() {}

    private static byte[] preencodeFixStr(final String ascii) {
        final byte[] utf8 = ascii.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > 31) {
            throw new IllegalArgumentException("Pre-encoded fixstr exceeds 31 bytes: " + ascii);
        }
        final byte[] encoded = new byte[1 + utf8.length];
        encoded[0] = (byte) (0xA0 | utf8.length);
        System.arraycopy(utf8, 0, encoded, 1, utf8.length);
        return encoded;
    }

    private static byte[] lookupPreencodedString(final String text) {
        final int len = text.length();
        if (len == 0 || len > 10) {
            return null;
        }
        return switch (text) {
            case "t" -> KEY_T;
            case "id" -> KEY_ID;
            case "ok" -> KEY_OK;
            case "v" -> KEY_V;
            case "RES" -> VAL_RES;
            case "INV" -> VAL_INV;
            case "OVL" -> VAL_OVL;
            case "TXB" -> VAL_TXB;
            case "relCbs" -> KEY_REL_CBS;
            case "err" -> KEY_ERR;
            case "m" -> KEY_M;
            case "h" -> KEY_H;
            case "a" -> KEY_A;
            case "o" -> KEY_O;
            case "n" -> KEY_N;
            case "rel" -> KEY_REL;
            case "owner" -> KEY_OWNER;
            case "ctx" -> KEY_CTX;
            case "cbReq" -> KEY_CB_REQ;
            case "shmAck" -> KEY_SHM_ACK;
            case "code" -> KEY_CODE;
            case "msg" -> KEY_MSG;
            case "type" -> KEY_TYPE;
            case "fields" -> KEY_FIELDS;
            case "CB" -> VAL_CB;
            case "CBR" -> VAL_CBR;
            case "CB_RELEASE" -> VAL_CB_RELEASE;
            case "FUT_DONE" -> VAL_FUT_DONE;
            case "PING" -> VAL_PING;
            case "PONG" -> VAL_PONG;
            case "$h" -> TAG_H;
            case "$r" -> TAG_R;
            case "$e" -> TAG_E;
            case "$cb" -> TAG_CB;
            case "$cbm" -> TAG_CBM;
            case "$cls" -> TAG_CLS;
            case "$shm" -> TAG_SHM;
            case "$fut" -> TAG_FUT;
            case "$stream" -> TAG_STREAM;
            case "$arr" -> TAG_ARR;
            case "$map" -> TAG_MAP;
            case "$p" -> TAG_P;
            case "$t" -> TAG_T;
            case "$err" -> TAG_ERR;
            case "$tx_ref" -> TAG_TX_REF;
            default -> null;
        };
    }

    /**
     * Encodes {@code value} into a raw MessagePack byte array.
     *
     * @param value supported value ({@code null}, {@link Boolean}, primitive {@link Number} wrappers,
     *     {@link String}, {@code byte[]}, {@link List}, or {@link Map})
     * @return encoded MessagePack bytes
     * @throws IOException when {@code value} contains an unsupported type or exceeds frame bounds
     */
    public static byte[] encode(final Object value) throws IOException {
        final CodecScratch scratch = SCRATCH.get();
        final boolean borrowed = !scratch.encodeInUse;
        final BoundedByteOutput out = borrowed
                ? scratch.acquireEncodeBuffer(0)
                : new BoundedByteOutput(INITIAL_ENCODE_BUFFER_BYTES, MAX_FRAME_BYTES, 0);
        try {
            packValue(out, value, 0);
            return out.toPayloadByteArray();
        } finally {
            if (borrowed) {
                scratch.releaseEncodeBuffer();
            }
        }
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
        return decodeSlice(bytes, bytes.length);
    }

    private static Object decodeSlice(final byte[] bytes, final int length) throws IOException {
        if (length == 0) {
            throw new EOFException("Empty MessagePack payload");
        }
        if (length > MAX_FRAME_BYTES) {
            throw new IOException("MessagePack frame exceeds " + MAX_FRAME_BYTES + " bytes: " + length);
        }
        final BufferCursor cursor = new BufferCursor(bytes, length);
        final Object value = unpackValue(cursor, 0);
        if (cursor.remaining() != 0) {
            throw new IOException("Trailing bytes after MessagePack root value: " + cursor.remaining());
        }
        return value;
    }

    /**
     * Writes one 4-byte length-prefixed MessagePack frame to {@code output} and flushes it in a
     * single underlying write call.
     *
     * @param output destination stream
     * @param value root MessagePack value
     * @throws IOException on encoding or I/O failure
     */
    public static void writeFrame(final OutputStream output, final Object value) throws IOException {
        Objects.requireNonNull(output, "output");
        final CodecScratch scratch = SCRATCH.get();
        final boolean borrowed = !scratch.encodeInUse;
        final BoundedByteOutput out = borrowed
                ? scratch.acquireEncodeBuffer(FRAME_HEADER_BYTES)
                : new BoundedByteOutput(INITIAL_ENCODE_BUFFER_BYTES, MAX_FRAME_BYTES, FRAME_HEADER_BYTES);
        try {
            packValue(out, value, 0);
            out.writeFrameLengthPrefix();
            output.write(out.buffer(), 0, out.totalLength());
            output.flush();
        } finally {
            if (borrowed) {
                scratch.releaseEncodeBuffer();
            }
        }
    }

    /**
     * Writes a successful {@code RES} RPC response frame directly to {@code output} without
     * allocating an intermediate {@link Map} envelope, in a single underlying write call.
     *
     * @param output destination stream
     * @param reqId correlated request identifier
     * @param wireResult serialized wire return value
     * @param releasedCallbackIds optional callback IDs to release inline (may be {@code null} or empty)
     * @throws IOException on encoding or I/O failure
     */
    public static void writeResponseFrame(
            final OutputStream output,
            final long reqId,
            final Object wireResult,
            final List<Integer> releasedCallbackIds)
            throws IOException {
        Objects.requireNonNull(output, "output");
        final boolean hasRelCbs = releasedCallbackIds != null && !releasedCallbackIds.isEmpty();
        final CodecScratch scratch = SCRATCH.get();
        final boolean borrowed = !scratch.encodeInUse;
        final BoundedByteOutput out = borrowed
                ? scratch.acquireEncodeBuffer(FRAME_HEADER_BYTES)
                : new BoundedByteOutput(INITIAL_ENCODE_BUFFER_BYTES, MAX_FRAME_BYTES, FRAME_HEADER_BYTES);
        try {
            out.writeByte(hasRelCbs ? 0x85 : 0x84);
            out.writeBytes(KEY_T);
            out.writeBytes(VAL_RES);
            out.writeBytes(KEY_ID);
            packLong(out, reqId);
            out.writeBytes(KEY_OK);
            out.writeByte(0xC3);
            out.writeBytes(KEY_V);
            packValue(out, wireResult, 1);
            if (hasRelCbs) {
                out.writeBytes(KEY_REL_CBS);
                packArray(out, releasedCallbackIds, 2);
            }
            out.writeFrameLengthPrefix();
            output.write(out.buffer(), 0, out.totalLength());
            output.flush();
        } finally {
            if (borrowed) {
                scratch.releaseEncodeBuffer();
            }
        }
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
        final CodecScratch scratch = SCRATCH.get();
        final boolean borrowed = !scratch.readInUse;
        final byte[] header;
        if (borrowed) {
            scratch.readInUse = true;
            header = scratch.readHeader;
        } else {
            header = new byte[FRAME_HEADER_BYTES];
        }
        try {
            int firstRead;
            do {
                firstRead = input.read(header, 0, FRAME_HEADER_BYTES);
            } while (firstRead == 0);
            if (firstRead < 0) {
                return null;
            }
            if (firstRead < FRAME_HEADER_BYTES) {
                readFully(input, header, firstRead, FRAME_HEADER_BYTES - firstRead);
            }
            final int length = ((header[0] & 0xFF) << 24)
                    | ((header[1] & 0xFF) << 16)
                    | ((header[2] & 0xFF) << 8)
                    | (header[3] & 0xFF);
            if (length <= 0 || length > MAX_FRAME_BYTES) {
                throw new IOException("Invalid MessagePack frame length: " + length);
            }
            final byte[] payload = borrowed && length <= MAX_REUSABLE_BUFFER_BYTES
                    ? scratch.acquireReadPayload(length)
                    : new byte[length];
            readFully(input, payload, 0, length);
            return decodeSlice(payload, length);
        } finally {
            if (borrowed) {
                scratch.readInUse = false;
            }
        }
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
        final byte[] preencoded = lookupPreencodedString(text);
        if (preencoded != null) {
            out.writeBytes(preencoded);
            return;
        }
        final int charLen = text.length();
        if (isPureAscii(text, charLen)) {
            if (charLen > MAX_FRAME_BYTES) {
                throw new IOException("MessagePack string exceeds maximum length: " + charLen);
            }
            writeStringHeader(out, charLen);
            out.writeAscii(text, charLen);
            return;
        }
        final byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_FRAME_BYTES) {
            throw new IOException("MessagePack string exceeds maximum length: " + utf8.length);
        }
        writeStringHeader(out, utf8.length);
        out.writeBytes(utf8);
    }

    private static boolean isPureAscii(final String text, final int len) {
        for (int i = 0; i < len; i++) {
            if (text.charAt(i) >= 0x80) {
                return false;
            }
        }
        return true;
    }

    private static void writeStringHeader(final BoundedByteOutput out, final int len) throws IOException {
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

    private static final class CodecScratch {
        private final BoundedByteOutput encodeBuffer =
                new BoundedByteOutput(INITIAL_ENCODE_BUFFER_BYTES, MAX_FRAME_BYTES, 0);
        private boolean encodeInUse;
        private final byte[] readHeader = new byte[FRAME_HEADER_BYTES];
        private byte[] readPayload = new byte[INITIAL_ENCODE_BUFFER_BYTES];
        private boolean readInUse;

        private BoundedByteOutput acquireEncodeBuffer(final int payloadStart) {
            encodeInUse = true;
            encodeBuffer.reset(payloadStart);
            return encodeBuffer;
        }

        private void releaseEncodeBuffer() {
            encodeBuffer.shrinkIfExceeds(MAX_REUSABLE_BUFFER_BYTES, INITIAL_ENCODE_BUFFER_BYTES);
            encodeInUse = false;
        }

        private byte[] acquireReadPayload(final int requiredLength) {
            if (readPayload.length < requiredLength) {
                int nextCap = readPayload.length;
                while (nextCap < requiredLength) {
                    nextCap = Math.min(MAX_REUSABLE_BUFFER_BYTES, nextCap << 1);
                    if (nextCap == MAX_REUSABLE_BUFFER_BYTES) {
                        break;
                    }
                }
                readPayload = new byte[Math.max(nextCap, requiredLength)];
            }
            return readPayload;
        }
    }

    private static final class BoundedByteOutput {
        private byte[] buf;
        private int count;
        private int payloadStart;
        private final int maxBytes;

        private BoundedByteOutput(final int initialCapacity, final int maxBytes, final int payloadStart) {
            this.buf = new byte[Math.max(initialCapacity, payloadStart + 16)];
            this.maxBytes = maxBytes;
            this.payloadStart = payloadStart;
            this.count = payloadStart;
        }

        private void reset(final int payloadStart) {
            this.payloadStart = payloadStart;
            this.count = payloadStart;
        }

        private void shrinkIfExceeds(final int maxRetainedBytes, final int resetCapacity) {
            if (buf.length > maxRetainedBytes) {
                buf = new byte[resetCapacity];
            }
            this.payloadStart = 0;
            this.count = 0;
        }

        private void writeByte(final int b) throws IOException {
            ensureRemaining(1);
            buf[count++] = (byte) b;
        }

        private void writeBytes(final byte[] bytes) throws IOException {
            final int len = bytes.length;
            ensureRemaining(len);
            System.arraycopy(bytes, 0, buf, count, len);
            count += len;
        }

        private void writeAscii(final String text, final int len) throws IOException {
            ensureRemaining(len);
            final byte[] target = buf;
            int offset = count;
            for (int i = 0; i < len; i++) {
                target[offset++] = (byte) text.charAt(i);
            }
            count = offset;
        }

        private void ensureRemaining(final int additional) throws IOException {
            final int payloadUsed = count - payloadStart;
            if (additional < 0 || additional > maxBytes - payloadUsed) {
                throw new IOException("Encoded MessagePack frame exceeds " + maxBytes + " bytes");
            }
            final int needed = count + additional;
            if (needed > buf.length) {
                final int maxTotal = payloadStart + maxBytes;
                int nextCap = buf.length << 1;
                if (nextCap < needed || nextCap < 0) {
                    nextCap = needed;
                }
                if (nextCap > maxTotal) {
                    nextCap = maxTotal;
                }
                buf = Arrays.copyOf(buf, nextCap);
            }
        }

        private void writeFrameLengthPrefix() {
            final int payloadLen = count - payloadStart;
            buf[0] = (byte) ((payloadLen >>> 24) & 0xFF);
            buf[1] = (byte) ((payloadLen >>> 16) & 0xFF);
            buf[2] = (byte) ((payloadLen >>> 8) & 0xFF);
            buf[3] = (byte) (payloadLen & 0xFF);
        }

        private byte[] buffer() {
            return buf;
        }

        private int totalLength() {
            return count;
        }

        private byte[] toPayloadByteArray() {
            return Arrays.copyOfRange(buf, payloadStart, count);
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
        private final int limit;
        private int pos;

        private BufferCursor(final byte[] data, final int limit) {
            this.data = data;
            this.limit = limit;
        }

        private int remaining() {
            return limit - pos;
        }

        private void require(final int count) throws EOFException {
            if (count < 0 || pos + count > limit) {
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
