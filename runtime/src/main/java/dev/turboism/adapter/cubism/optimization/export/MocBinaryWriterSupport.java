package dev.turboism.adapter.cubism.optimization.export;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Provides unsynchronized binary writing and zero-copy byte-list handoff for MOC3 serialization.
 */
public final class MocBinaryWriterSupport {

    private static final int DEFAULT_INITIAL_CAPACITY = 32;
    private static final int BYTE_MASK = 0xFF;
    private static final int SHIFT_8 = 8;
    private static final int SHIFT_16 = 16;
    private static final int SHIFT_24 = 24;
    private static final int SHIFT_32 = 32;
    private static final int SHIFT_40 = 40;
    private static final int SHIFT_48 = 48;
    private static final int SHIFT_56 = 56;
    private static final int SHORT_BYTES = 2;
    private static final int INT_BYTES = 4;
    private static final int LONG_BYTES = 8;
    private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;
    private static final int UNHANDLED_NON_RANDOM_ACCESS = -1;
    private static final int BOOLEAN_TRUE_INT = 1;
    private static final int BOOLEAN_FALSE_INT = 0;
    private static final int ZERO_INT = 0;

    private MocBinaryWriterSupport() {}

    /**
     * Constructs an unsynchronized output stream pre-sized for MOC3 serialization when active.
     *
     * @return pre-sized fast stream during MOC3 export or default-sized fast stream otherwise
     */
    public static ByteArrayOutputStream newOutputStream() {
        final int capacity = MocExportIndexAccelerator.currentBufferInitialCapacity();
        return new FastByteArrayOutputStream(capacity > 0 ? capacity : DEFAULT_INITIAL_CAPACITY);
    }

    /**
     * Appends one byte to {@code out}.
     *
     * @param out target output stream
     * @param value byte value to append
     */
    public static void writeByte(final ByteArrayOutputStream out, final byte value) {
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeByteFast(value);
            return;
        }
        out.write(value & BYTE_MASK);
    }

    /**
     * Appends a 16-bit integer to {@code out} using the requested byte order.
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param value short value to append
     */
    public static void writeShort(final ByteArrayOutputStream out, final boolean littleEndian, final short value) {
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeShortFast(value, littleEndian);
            return;
        }
        final byte[] scratch = new byte[SHORT_BYTES];
        encodeShort(scratch, 0, value, littleEndian);
        out.write(scratch, 0, SHORT_BYTES);
    }

    /**
     * Appends a 32-bit integer to {@code out} using the requested byte order.
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param value integer value to append
     */
    public static void writeInt(final ByteArrayOutputStream out, final boolean littleEndian, final int value) {
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeIntFast(value, littleEndian);
            return;
        }
        final byte[] scratch = new byte[INT_BYTES];
        encodeInt(scratch, 0, value, littleEndian);
        out.write(scratch, 0, INT_BYTES);
    }

    /**
     * Appends an IEEE-754 32-bit float to {@code out} using raw bit representation.
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param value float value to append
     */
    public static void writeFloat(final ByteArrayOutputStream out, final boolean littleEndian, final float value) {
        writeInt(out, littleEndian, Float.floatToRawIntBits(value));
    }

    /**
     * Appends a 64-bit integer to {@code out} using the requested byte order.
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param value long value to append
     */
    public static void writeLong(final ByteArrayOutputStream out, final boolean littleEndian, final long value) {
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeLongFast(value, littleEndian);
            return;
        }
        final byte[] scratch = new byte[LONG_BYTES];
        encodeLong(scratch, 0, value, littleEndian);
        out.write(scratch, 0, LONG_BYTES);
    }

    /**
     * Appends all bytes from {@code data} to {@code out}.
     *
     * @param out target output stream
     * @param data source byte array
     */
    public static void writeBytes(final ByteArrayOutputStream out, final byte[] data) {
        if (data.length == 0) {
            return;
        }
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeBytesFast(data);
            return;
        }
        out.write(data, 0, data.length);
    }

    /**
     * Appends {@code repeat} copies of {@code value} to {@code out}.
     *
     * @param out target output stream
     * @param value byte value to repeat
     * @param repeat non-negative repetition count
     */
    public static void writeFill(final ByteArrayOutputStream out, final byte value, final int repeat) {
        if (repeat <= 0) {
            return;
        }
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeFillFast(value, repeat);
            return;
        }
        final byte[] filled = new byte[repeat];
        if (value != 0) {
            Arrays.fill(filled, value);
        }
        out.write(filled, 0, repeat);
    }

    /**
     * Appends UTF-8 bytes of {@code value}, optionally followed by a 32-bit zero integer.
     *
     * <p>Preserves Cubism's {@code util.c.b.a(String, boolean)} contract where {@code true}
     * writes a 4-byte integer zero via {@code a(Integer.valueOf(0))}.</p>
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param value non-null string to encode as UTF-8
     * @param writeZeroInt true to append a 32-bit zero integer after the UTF-8 bytes
     */
    public static void writeString(
            final ByteArrayOutputStream out,
            final boolean littleEndian,
            final String value,
            final boolean writeZeroInt) {
        final byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        if (out instanceof FastByteArrayOutputStream fast) {
            fast.writeBytesFast(utf8);
            if (writeZeroInt) {
                fast.writeIntFast(ZERO_INT, littleEndian);
            }
            return;
        }
        if (utf8.length > 0) {
            out.write(utf8, 0, utf8.length);
        }
        if (writeZeroInt) {
            writeInt(out, littleEndian, ZERO_INT);
        }
    }

    /**
     * Writes a contiguous prefix of primitive or string elements from {@code list} directly.
     *
     * <p>Returns the first index that requires fallback to {@code util.c.b.a(Object)}, or
     * {@code -1} when {@code list} is not {@link RandomAccess} and the caller must iterate.</p>
     *
     * @param out target output stream
     * @param littleEndian true for little-endian byte order, false for big-endian
     * @param list non-null source list
     * @return next unhandled index in {@code [0, list.size()]}, or {@code -1} for iterator fallback
     */
    public static int writeListFast(final ByteArrayOutputStream out, final boolean littleEndian, final List<?> list) {
        final int size = list.size();
        if (size == 0) {
            return 0;
        }
        if (!(list instanceof RandomAccess) || !(out instanceof FastByteArrayOutputStream fast)) {
            return UNHANDLED_NON_RANDOM_ACCESS;
        }
        final Object first = list.get(0);
        if (first == null) {
            return 0;
        }
        final Class<?> firstClass = first.getClass();
        if (firstClass == Float.class) {
            return writeFloatListPrefix(fast, littleEndian, list, size);
        }
        if (firstClass == Integer.class) {
            return writeIntListPrefix(fast, littleEndian, list, size);
        }
        if (firstClass == Short.class) {
            return writeShortListPrefix(fast, littleEndian, list, size);
        }
        if (firstClass == Byte.class) {
            return writeByteListPrefix(fast, list, size);
        }
        if (firstClass == Long.class) {
            return writeLongListPrefix(fast, littleEndian, list, size);
        }
        if (firstClass == Boolean.class) {
            return writeBooleanListPrefix(fast, littleEndian, list, size);
        }
        if (firstClass == String.class) {
            return writeStringListPrefix(fast, list, size);
        }
        return 0;
    }

    /**
     * Returns a {@link RandomAccess} {@link List} backed directly by the stream's exact bytes.
     *
     * @param out source output stream
     * @return unmodifiable byte list carrier supporting O(1) array extraction
     */
    public static List<Byte> toByteList(final ByteArrayOutputStream out) {
        final byte[] exact =
                (out instanceof FastByteArrayOutputStream fast) ? fast.toExactByteArray() : out.toByteArray();
        return new ByteArrayListCarrier(exact);
    }

    /**
     * Extracts a {@code byte[]} from {@code collection} in O(1) when backed by a carrier list.
     *
     * @param collection non-null byte collection
     * @return backing byte array for carrier lists or freshly copied byte array otherwise
     */
    public static byte[] toByteArray(final Collection<Byte> collection) {
        if (collection == null) {
            throw new NullPointerException("<this>");
        }
        if (collection instanceof ByteArrayListCarrier carrier) {
            return carrier.backingArray();
        }
        final byte[] result = new byte[collection.size()];
        int index = 0;
        for (final Byte value : collection) {
            result[index++] = value.byteValue();
        }
        return result;
    }

    /**
     * Returns a defensive copy of the backing bytes when {@code candidate} is a carrier list.
     *
     * @param candidate candidate byte list, nullable
     * @return cloned byte array for a carrier list, or {@code null} otherwise
     */
    public static byte[] tryCopyByteArray(final List<?> candidate) {
        return candidate instanceof ByteArrayListCarrier carrier
                ? carrier.backingArray().clone()
                : null;
    }

    private static int writeFloatListPrefix(
            final FastByteArrayOutputStream fast, final boolean littleEndian, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size * INT_BYTES);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Float.class) {
                return i;
            }
            fast.writeIntUnchecked(Float.floatToRawIntBits(((Float) element).floatValue()), littleEndian);
        }
        return size;
    }

    private static int writeIntListPrefix(
            final FastByteArrayOutputStream fast, final boolean littleEndian, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size * INT_BYTES);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Integer.class) {
                return i;
            }
            fast.writeIntUnchecked(((Integer) element).intValue(), littleEndian);
        }
        return size;
    }

    private static int writeShortListPrefix(
            final FastByteArrayOutputStream fast, final boolean littleEndian, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size * SHORT_BYTES);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Short.class) {
                return i;
            }
            fast.writeShortUnchecked(((Short) element).shortValue(), littleEndian);
        }
        return size;
    }

    private static int writeByteListPrefix(final FastByteArrayOutputStream fast, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Byte.class) {
                return i;
            }
            fast.writeByteUnchecked(((Byte) element).byteValue());
        }
        return size;
    }

    private static int writeLongListPrefix(
            final FastByteArrayOutputStream fast, final boolean littleEndian, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size * LONG_BYTES);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Long.class) {
                return i;
            }
            fast.writeLongUnchecked(((Long) element).longValue(), littleEndian);
        }
        return size;
    }

    private static int writeBooleanListPrefix(
            final FastByteArrayOutputStream fast, final boolean littleEndian, final List<?> list, final int size) {
        fast.ensureExtraCapacity(size * INT_BYTES);
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != Boolean.class) {
                return i;
            }
            final int encoded = ((Boolean) element).booleanValue() ? BOOLEAN_TRUE_INT : BOOLEAN_FALSE_INT;
            fast.writeIntUnchecked(encoded, littleEndian);
        }
        return size;
    }

    private static int writeStringListPrefix(final FastByteArrayOutputStream fast, final List<?> list, final int size) {
        for (int i = 0; i < size; i++) {
            final Object element = list.get(i);
            if (element == null || element.getClass() != String.class) {
                return i;
            }
            fast.writeBytesFast(((String) element).getBytes(StandardCharsets.UTF_8));
        }
        return size;
    }

    private static void encodeShort(
            final byte[] target, final int offset, final short value, final boolean littleEndian) {
        if (littleEndian) {
            target[offset] = (byte) value;
            target[offset + 1] = (byte) (value >>> SHIFT_8);
        } else {
            target[offset] = (byte) (value >>> SHIFT_8);
            target[offset + 1] = (byte) value;
        }
    }

    private static void encodeInt(final byte[] target, final int offset, final int value, final boolean littleEndian) {
        if (littleEndian) {
            target[offset] = (byte) value;
            target[offset + 1] = (byte) (value >>> SHIFT_8);
            target[offset + 2] = (byte) (value >>> SHIFT_16);
            target[offset + 3] = (byte) (value >>> SHIFT_24);
        } else {
            target[offset] = (byte) (value >>> SHIFT_24);
            target[offset + 1] = (byte) (value >>> SHIFT_16);
            target[offset + 2] = (byte) (value >>> SHIFT_8);
            target[offset + 3] = (byte) value;
        }
    }

    private static void encodeLong(
            final byte[] target, final int offset, final long value, final boolean littleEndian) {
        if (littleEndian) {
            target[offset] = (byte) value;
            target[offset + 1] = (byte) (value >>> SHIFT_8);
            target[offset + 2] = (byte) (value >>> SHIFT_16);
            target[offset + 3] = (byte) (value >>> SHIFT_24);
            target[offset + 4] = (byte) (value >>> SHIFT_32);
            target[offset + 5] = (byte) (value >>> SHIFT_40);
            target[offset + 6] = (byte) (value >>> SHIFT_48);
            target[offset + 7] = (byte) (value >>> SHIFT_56);
        } else {
            target[offset] = (byte) (value >>> SHIFT_56);
            target[offset + 1] = (byte) (value >>> SHIFT_48);
            target[offset + 2] = (byte) (value >>> SHIFT_40);
            target[offset + 3] = (byte) (value >>> SHIFT_32);
            target[offset + 4] = (byte) (value >>> SHIFT_24);
            target[offset + 5] = (byte) (value >>> SHIFT_16);
            target[offset + 6] = (byte) (value >>> SHIFT_8);
            target[offset + 7] = (byte) value;
        }
    }

    private static final class FastByteArrayOutputStream extends ByteArrayOutputStream {

        FastByteArrayOutputStream(final int initialCapacity) {
            super(initialCapacity);
        }

        @Override
        public int size() {
            return count;
        }

        @Override
        public void write(final int b) {
            ensureExtraCapacity(1);
            buf[count++] = (byte) b;
        }

        @Override
        public void write(final byte[] b, final int off, final int len) {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0) {
                return;
            }
            ensureExtraCapacity(len);
            System.arraycopy(b, off, buf, count, len);
            count += len;
        }

        @Override
        public byte[] toByteArray() {
            return Arrays.copyOf(buf, count);
        }

        byte[] toExactByteArray() {
            return Arrays.copyOf(buf, count);
        }

        void writeByteFast(final byte value) {
            ensureExtraCapacity(1);
            buf[count++] = value;
        }

        void writeByteUnchecked(final byte value) {
            buf[count++] = value;
        }

        void writeShortFast(final short value, final boolean littleEndian) {
            ensureExtraCapacity(SHORT_BYTES);
            writeShortUnchecked(value, littleEndian);
        }

        void writeShortUnchecked(final short value, final boolean littleEndian) {
            encodeShort(buf, count, value, littleEndian);
            count += SHORT_BYTES;
        }

        void writeIntFast(final int value, final boolean littleEndian) {
            ensureExtraCapacity(INT_BYTES);
            writeIntUnchecked(value, littleEndian);
        }

        void writeIntUnchecked(final int value, final boolean littleEndian) {
            encodeInt(buf, count, value, littleEndian);
            count += INT_BYTES;
        }

        void writeLongFast(final long value, final boolean littleEndian) {
            ensureExtraCapacity(LONG_BYTES);
            writeLongUnchecked(value, littleEndian);
        }

        void writeLongUnchecked(final long value, final boolean littleEndian) {
            encodeLong(buf, count, value, littleEndian);
            count += LONG_BYTES;
        }

        void writeBytesFast(final byte[] data) {
            final int len = data.length;
            if (len == 0) {
                return;
            }
            ensureExtraCapacity(len);
            System.arraycopy(data, 0, buf, count, len);
            count += len;
        }

        void writeFillFast(final byte value, final int repeat) {
            ensureExtraCapacity(repeat);
            Arrays.fill(buf, count, count + repeat, value);
            count += repeat;
        }

        void ensureExtraCapacity(final int extra) {
            final int minCapacity = count + extra;
            if (minCapacity - buf.length > 0) {
                growBuffer(minCapacity);
            }
        }

        private void growBuffer(final int minCapacity) {
            if (minCapacity < 0) {
                throw new OutOfMemoryError();
            }
            final int oldCapacity = buf.length;
            int newCapacity = oldCapacity << 1;
            if (newCapacity - minCapacity < 0) {
                newCapacity = minCapacity;
            }
            if (newCapacity - MAX_ARRAY_SIZE > 0) {
                newCapacity = minCapacity > MAX_ARRAY_SIZE ? Integer.MAX_VALUE : MAX_ARRAY_SIZE;
            }
            buf = Arrays.copyOf(buf, newCapacity);
        }
    }

    private static final class ByteArrayListCarrier extends AbstractList<Byte> implements RandomAccess {

        private final byte[] bytes;

        ByteArrayListCarrier(final byte[] bytes) {
            this.bytes = bytes;
        }

        byte[] backingArray() {
            return bytes;
        }

        @Override
        public int size() {
            return bytes.length;
        }

        @Override
        public boolean isEmpty() {
            return bytes.length == 0;
        }

        @Override
        public Byte get(final int index) {
            return Byte.valueOf(bytes[index]);
        }

        @Override
        public boolean contains(final Object target) {
            return indexOf(target) >= 0;
        }

        @Override
        public int indexOf(final Object target) {
            if (!(target instanceof Byte boxed)) {
                return -1;
            }
            final byte needle = boxed.byteValue();
            for (int i = 0; i < bytes.length; i++) {
                if (bytes[i] == needle) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int lastIndexOf(final Object target) {
            if (!(target instanceof Byte boxed)) {
                return -1;
            }
            final byte needle = boxed.byteValue();
            for (int i = bytes.length - 1; i >= 0; i--) {
                if (bytes[i] == needle) {
                    return i;
                }
            }
            return -1;
        }
    }
}
