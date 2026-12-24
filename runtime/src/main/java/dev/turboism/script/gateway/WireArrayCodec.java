package dev.turboism.script.gateway;

import dev.turboism.script.shm.SharedMemoryArena;
import java.lang.reflect.Array;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Metadata-driven parser, validator, compatibility scorer, and decoder for binary array wire
 * payloads ({@code $arr} and {@code $shm}) exchanged between CPython and the Java SDK gateway.
 *
 * <p>Consumes the NumPy {@code dt} (dtype string) and {@code sh} (shape) wire fields to:
 * <ul>
 *   <li>Preserve zero-overhead bulk-copy fast paths for exact-match 1D arrays.</li>
 *   <li>Perform bounds-checked, endianness-aware safe numeric conversions when source and target
 *       element types differ safely (for example, {@code <i8} to {@code int[]}).</li>
 *   <li>Reconstruct nested multi-dimensional primitive arrays ({@code double[][]}, {@code int[][]},
 *       {@code float[][]}, {@code byte[][]}, and higher ranks) from flat row-major buffers.</li>
 *   <li>Fail fast with {@link IllegalArgumentException} on missing/malformed metadata, buffer size
 *       mismatches, incompatible types, or integer range overflows.</li>
 * </ul>
 */
final class WireArrayCodec {

    private static final int EXACT_MATCH_SCORE = 10;
    private static final int CONVERTIBLE_MATCH_SCORE = 8;
    private static final int INCOMPATIBLE_SCORE = -1;
    private static final int MAX_EMPTY_CONTAINER_SLOTS = 65_536;

    private WireArrayCodec() {}

    enum Kind {
        SIGNED_INT,
        UNSIGNED_INT,
        FLOAT,
        BOOL
    }

    record Dtype(String raw, ByteOrder byteOrder, Kind kind, int itemSize) {

        static Dtype parse(final Object rawDt) {
            if (!(rawDt instanceof String dt) || dt.length() != 3) {
                throw new IllegalArgumentException(
                        "Missing or invalid array dtype 'dt': " + (rawDt == null ? "null" : rawDt));
            }
            final char orderChar = dt.charAt(0);
            final char kindChar = dt.charAt(1);
            final char sizeChar = dt.charAt(2);

            final int itemSize =
                    switch (sizeChar) {
                        case '1' -> 1;
                        case '2' -> 2;
                        case '4' -> 4;
                        case '8' -> 8;
                        default -> throw new IllegalArgumentException("Unsupported array dtype width in 'dt': " + dt);
                    };

            final ByteOrder byteOrder =
                    switch (orderChar) {
                        case '<' -> ByteOrder.LITTLE_ENDIAN;
                        case '>' -> ByteOrder.BIG_ENDIAN;
                        case '=' -> ByteOrder.nativeOrder();
                        case '|' -> {
                            if (itemSize != 1) {
                                throw new IllegalArgumentException(
                                        "Byte-order '|' is only valid for 1-byte dtypes, got: " + dt);
                            }
                            yield ByteOrder.LITTLE_ENDIAN;
                        }
                        default -> throw new IllegalArgumentException("Unsupported byte-order prefix in 'dt': " + dt);
                    };

            final Kind kind =
                    switch (kindChar) {
                        case 'i' -> Kind.SIGNED_INT;
                        case 'u' -> Kind.UNSIGNED_INT;
                        case 'f' -> {
                            if (itemSize != 4 && itemSize != 8) {
                                throw new IllegalArgumentException(
                                        "Unsupported floating-point dtype width in 'dt': " + dt);
                            }
                            yield Kind.FLOAT;
                        }
                        case 'b' -> {
                            if (itemSize != 1) {
                                throw new IllegalArgumentException("Unsupported boolean dtype width in 'dt': " + dt);
                            }
                            yield Kind.BOOL;
                        }
                        default -> throw new IllegalArgumentException("Unsupported type code in 'dt': " + dt);
                    };

            return new Dtype(dt, byteOrder, kind, itemSize);
        }

        boolean isInteger() {
            return kind == Kind.SIGNED_INT || kind == Kind.UNSIGNED_INT;
        }

        boolean isSingleByteInteger() {
            return itemSize == 1 && isInteger();
        }
    }

    record Metadata(Dtype dtype, int[] shape, int elementCount, int expectedByteLength) {

        static Metadata parse(final Map<?, ?> map) {
            final Dtype dtype = Dtype.parse(map.get("dt"));
            final Object rawShape = map.get("sh");
            if (!(rawShape instanceof List<?> shapeList)) {
                throw new IllegalArgumentException(
                        "Missing or invalid array shape 'sh': " + (rawShape == null ? "null" : rawShape));
            }
            final int[] shape = new int[shapeList.size()];
            int elementCount = 1;
            for (int i = 0; i < shapeList.size(); i++) {
                final int dim = requireNonNegativeInt(shapeList.get(i), "sh[" + i + "]");
                shape[i] = dim;
                try {
                    elementCount = Math.multiplyExact(elementCount, dim);
                } catch (ArithmeticException overflow) {
                    throw new IllegalArgumentException(
                            "Array shape element count overflows int: " + Arrays.toString(shape), overflow);
                }
            }
            final int expectedByteLength;
            try {
                expectedByteLength = Math.multiplyExact(elementCount, dtype.itemSize());
            } catch (ArithmeticException overflow) {
                throw new IllegalArgumentException(
                        "Array byte length overflows int for shape "
                                + Arrays.toString(shape)
                                + " and dt="
                                + dtype.raw(),
                        overflow);
            }
            return new Metadata(dtype, shape, elementCount, expectedByteLength);
        }
    }

    record ArrayTarget(Class<?> arrayType, Class<?> leafType, int dimensions) {

        static ArrayTarget of(final Class<?> arrayType) {
            if (arrayType == null || !arrayType.isArray()) {
                return null;
            }
            Class<?> leaf = arrayType.getComponentType();
            int dims = 1;
            while (leaf.isArray()) {
                leaf = leaf.getComponentType();
                dims++;
            }
            if (leaf != byte.class && leaf != int.class && leaf != float.class && leaf != double.class) {
                return null;
            }
            return new ArrayTarget(arrayType, leaf, dims);
        }
    }

    static boolean isBinaryArrayWireMap(final Object wireValue) {
        return wireValue instanceof Map<?, ?> m && (m.containsKey("$shm") || m.containsKey("$arr"));
    }

    static int compatibilityScore(final Map<?, ?> wireMap, final Class<?> targetType) {
        final ArrayTarget target = ArrayTarget.of(targetType);
        if (target == null) {
            return INCOMPATIBLE_SCORE;
        }
        final Metadata metadata;
        final int actualByteLength;
        try {
            metadata = Metadata.parse(wireMap);
            actualByteLength = extractActualByteLength(wireMap);
        } catch (IllegalArgumentException invalid) {
            return INCOMPATIBLE_SCORE;
        }
        if (actualByteLength != metadata.expectedByteLength()) {
            return INCOMPATIBLE_SCORE;
        }
        if (metadata.shape().length != target.dimensions()) {
            return INCOMPATIBLE_SCORE;
        }
        return scoreDtypeForLeaf(metadata.dtype(), target.leafType());
    }

    static Object decode(
            final Map<?, ?> wireMap, final Class<?> targetArrayType, final SharedMemoryArena sharedMemory) {
        final ArrayTarget target = ArrayTarget.of(targetArrayType);
        if (target == null) {
            throw new IllegalArgumentException("Cannot decode binary array payload into " + targetArrayType.getName());
        }
        final Metadata metadata = Metadata.parse(wireMap);
        final Dtype dtype = metadata.dtype();
        final int[] shape = metadata.shape();
        if (shape.length != target.dimensions()) {
            throw new IllegalArgumentException("Array rank mismatch for "
                    + targetArrayType.getName()
                    + ": expected "
                    + target.dimensions()
                    + "D, got shape "
                    + Arrays.toString(shape)
                    + " ("
                    + shape.length
                    + "D)");
        }
        if (scoreDtypeForLeaf(dtype, target.leafType()) < 0) {
            throw new IllegalArgumentException(
                    "Incompatible array dtype '" + dtype.raw() + "' for target type " + targetArrayType.getName());
        }

        final boolean isShm = wireMap.containsKey("$shm") && wireMap.get("$shm") != null;
        final byte[] inlineBytes;
        final int shmOffset;
        final int actualByteLength;
        if (isShm) {
            if (sharedMemory == null) {
                throw new IllegalArgumentException("Shared-memory arena is not available for $shm payload");
            }
            shmOffset = requireNonNegativeInt(wireMap.get("off"), "off");
            actualByteLength = requireNonNegativeInt(wireMap.get("len"), "len");
            inlineBytes = null;
        } else {
            final Object rawArr = wireMap.get("$arr");
            if (!(rawArr instanceof byte[] bytes)) {
                throw new IllegalArgumentException("Malformed $arr payload: expected byte[], got "
                        + (rawArr == null ? "null" : rawArr.getClass().getName()));
            }
            inlineBytes = bytes;
            shmOffset = 0;
            actualByteLength = bytes.length;
        }

        if (actualByteLength != metadata.expectedByteLength()) {
            throw new IllegalArgumentException("Array buffer length mismatch for dt='"
                    + dtype.raw()
                    + "', shape="
                    + Arrays.toString(shape)
                    + ": expected "
                    + metadata.expectedByteLength()
                    + " bytes, got "
                    + actualByteLength);
        }

        if (target.dimensions() > 1) {
            validateNestedContainerBounds(shape, metadata.elementCount());
        }

        final Object flat = decodeFlat(
                target.leafType(),
                dtype,
                metadata.elementCount(),
                isShm,
                sharedMemory,
                shmOffset,
                actualByteLength,
                inlineBytes);
        if (target.dimensions() == 1) {
            return flat;
        }
        return sliceNested(flat, target.leafType(), targetArrayType, shape, 0, new int[] {0});
    }

    private static int extractActualByteLength(final Map<?, ?> wireMap) {
        if (wireMap.containsKey("$shm")) {
            if (wireMap.get("$shm") == null) {
                throw new IllegalArgumentException("Malformed $shm payload: null arena path");
            }
            requireNonNegativeInt(wireMap.get("off"), "off");
            return requireNonNegativeInt(wireMap.get("len"), "len");
        }
        final Object rawArr = wireMap.get("$arr");
        if (!(rawArr instanceof byte[] bytes)) {
            throw new IllegalArgumentException("Malformed $arr payload: expected byte[]");
        }
        return bytes.length;
    }

    private static int scoreDtypeForLeaf(final Dtype dtype, final Class<?> leafType) {
        if (leafType == byte.class) {
            return dtype.isSingleByteInteger() ? EXACT_MATCH_SCORE : INCOMPATIBLE_SCORE;
        }
        if (leafType == int.class) {
            if (dtype.kind() == Kind.SIGNED_INT && dtype.itemSize() == Integer.BYTES) {
                return EXACT_MATCH_SCORE;
            }
            if (dtype.isInteger()) {
                return CONVERTIBLE_MATCH_SCORE;
            }
            return INCOMPATIBLE_SCORE;
        }
        if (leafType == double.class) {
            if (dtype.kind() == Kind.FLOAT && dtype.itemSize() == Double.BYTES) {
                return EXACT_MATCH_SCORE;
            }
            if (dtype.kind() == Kind.FLOAT || dtype.isInteger()) {
                return CONVERTIBLE_MATCH_SCORE;
            }
            return INCOMPATIBLE_SCORE;
        }
        if (leafType == float.class) {
            if (dtype.kind() == Kind.FLOAT && dtype.itemSize() == Float.BYTES) {
                return EXACT_MATCH_SCORE;
            }
            if (dtype.kind() == Kind.FLOAT || dtype.isInteger()) {
                return CONVERTIBLE_MATCH_SCORE;
            }
            return INCOMPATIBLE_SCORE;
        }
        return INCOMPATIBLE_SCORE;
    }

    private static Object decodeFlat(
            final Class<?> leafType,
            final Dtype dtype,
            final int elementCount,
            final boolean isShm,
            final SharedMemoryArena sharedMemory,
            final int shmOffset,
            final int byteLength,
            final byte[] inlineBytes) {
        if (leafType == byte.class) {
            return isShm ? sharedMemory.readBytes(shmOffset, byteLength) : inlineBytes;
        }
        if (leafType == int.class) {
            if (dtype.kind() == Kind.SIGNED_INT
                    && dtype.itemSize() == Integer.BYTES
                    && dtype.byteOrder() == ByteOrder.LITTLE_ENDIAN) {
                if (isShm) {
                    return sharedMemory.readInts(shmOffset, byteLength);
                }
                final int[] out = new int[elementCount];
                ByteBuffer.wrap(inlineBytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .asIntBuffer()
                        .get(out);
                return out;
            }
            final byte[] raw = isShm ? sharedMemory.readBytes(shmOffset, byteLength) : inlineBytes;
            return convertToInts(raw, dtype, elementCount);
        }
        if (leafType == double.class) {
            if (dtype.kind() == Kind.FLOAT
                    && dtype.itemSize() == Double.BYTES
                    && dtype.byteOrder() == ByteOrder.LITTLE_ENDIAN) {
                if (isShm) {
                    return sharedMemory.readDoubles(shmOffset, byteLength);
                }
                final double[] out = new double[elementCount];
                ByteBuffer.wrap(inlineBytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .asDoubleBuffer()
                        .get(out);
                return out;
            }
            final byte[] raw = isShm ? sharedMemory.readBytes(shmOffset, byteLength) : inlineBytes;
            return convertToDoubles(raw, dtype, elementCount);
        }
        if (leafType == float.class) {
            if (dtype.kind() == Kind.FLOAT
                    && dtype.itemSize() == Float.BYTES
                    && dtype.byteOrder() == ByteOrder.LITTLE_ENDIAN) {
                if (isShm) {
                    return sharedMemory.readFloats(shmOffset, byteLength);
                }
                final float[] out = new float[elementCount];
                ByteBuffer.wrap(inlineBytes)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .asFloatBuffer()
                        .get(out);
                return out;
            }
            final byte[] raw = isShm ? sharedMemory.readBytes(shmOffset, byteLength) : inlineBytes;
            return convertToFloats(raw, dtype, elementCount);
        }
        throw new IllegalArgumentException("Unsupported array leaf type: " + leafType.getName());
    }

    private static int[] convertToInts(final byte[] raw, final Dtype dtype, final int elementCount) {
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(dtype.byteOrder());
        final int[] out = new int[elementCount];
        if (dtype.kind() == Kind.SIGNED_INT) {
            switch (dtype.itemSize()) {
                case 1 -> {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.get();
                    }
                }
                case 2 -> {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.getShort();
                    }
                }
                case 4 -> {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.getInt();
                    }
                }
                case 8 -> {
                    for (int i = 0; i < elementCount; i++) {
                        final long value = buf.getLong();
                        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                            throw new IllegalArgumentException("Integer overflow converting dtype '"
                                    + dtype.raw()
                                    + "' to int[] at index "
                                    + i
                                    + ": value "
                                    + value
                                    + " is outside ["
                                    + Integer.MIN_VALUE
                                    + ", "
                                    + Integer.MAX_VALUE
                                    + "]");
                        }
                        out[i] = (int) value;
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported signed int dtype: " + dtype.raw());
            }
            return out;
        }
        if (dtype.kind() == Kind.UNSIGNED_INT) {
            switch (dtype.itemSize()) {
                case 1 -> {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = Byte.toUnsignedInt(buf.get());
                    }
                }
                case 2 -> {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = Short.toUnsignedInt(buf.getShort());
                    }
                }
                case 4 -> {
                    for (int i = 0; i < elementCount; i++) {
                        final long value = Integer.toUnsignedLong(buf.getInt());
                        if (value > Integer.MAX_VALUE) {
                            throw new IllegalArgumentException("Integer overflow converting dtype '"
                                    + dtype.raw()
                                    + "' to int[] at index "
                                    + i
                                    + ": value "
                                    + value
                                    + " exceeds Integer.MAX_VALUE");
                        }
                        out[i] = (int) value;
                    }
                }
                case 8 -> {
                    for (int i = 0; i < elementCount; i++) {
                        final long rawValue = buf.getLong();
                        if (rawValue < 0L || rawValue > Integer.MAX_VALUE) {
                            throw new IllegalArgumentException("Integer overflow converting dtype '"
                                    + dtype.raw()
                                    + "' to int[] at index "
                                    + i
                                    + ": value "
                                    + Long.toUnsignedString(rawValue)
                                    + " exceeds Integer.MAX_VALUE");
                        }
                        out[i] = (int) rawValue;
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported unsigned int dtype: " + dtype.raw());
            }
            return out;
        }
        throw new IllegalArgumentException("Incompatible array dtype '" + dtype.raw() + "' for target type int[]");
    }

    private static double[] convertToDoubles(final byte[] raw, final Dtype dtype, final int elementCount) {
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(dtype.byteOrder());
        final double[] out = new double[elementCount];
        switch (dtype.kind()) {
            case FLOAT -> {
                if (dtype.itemSize() == Double.BYTES) {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.getDouble();
                    }
                } else {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.getFloat();
                    }
                }
            }
            case SIGNED_INT -> {
                switch (dtype.itemSize()) {
                    case 1 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.get();
                        }
                    }
                    case 2 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getShort();
                        }
                    }
                    case 4 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getInt();
                        }
                    }
                    case 8 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getLong();
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported signed int dtype: " + dtype.raw());
                }
            }
            case UNSIGNED_INT -> {
                switch (dtype.itemSize()) {
                    case 1 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Byte.toUnsignedInt(buf.get());
                        }
                    }
                    case 2 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Short.toUnsignedInt(buf.getShort());
                        }
                    }
                    case 4 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Integer.toUnsignedLong(buf.getInt());
                        }
                    }
                    case 8 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = unsignedLongToDouble(buf.getLong());
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported unsigned int dtype: " + dtype.raw());
                }
            }
            case BOOL ->
                throw new IllegalArgumentException(
                        "Incompatible array dtype '" + dtype.raw() + "' for target type double[]");
        }
        return out;
    }

    private static float[] convertToFloats(final byte[] raw, final Dtype dtype, final int elementCount) {
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(dtype.byteOrder());
        final float[] out = new float[elementCount];
        switch (dtype.kind()) {
            case FLOAT -> {
                if (dtype.itemSize() == Float.BYTES) {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = buf.getFloat();
                    }
                } else {
                    for (int i = 0; i < elementCount; i++) {
                        out[i] = (float) buf.getDouble();
                    }
                }
            }
            case SIGNED_INT -> {
                switch (dtype.itemSize()) {
                    case 1 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.get();
                        }
                    }
                    case 2 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getShort();
                        }
                    }
                    case 4 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getInt();
                        }
                    }
                    case 8 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = buf.getLong();
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported signed int dtype: " + dtype.raw());
                }
            }
            case UNSIGNED_INT -> {
                switch (dtype.itemSize()) {
                    case 1 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Byte.toUnsignedInt(buf.get());
                        }
                    }
                    case 2 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Short.toUnsignedInt(buf.getShort());
                        }
                    }
                    case 4 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = Integer.toUnsignedLong(buf.getInt());
                        }
                    }
                    case 8 -> {
                        for (int i = 0; i < elementCount; i++) {
                            out[i] = (float) unsignedLongToDouble(buf.getLong());
                        }
                    }
                    default -> throw new IllegalArgumentException("Unsupported unsigned int dtype: " + dtype.raw());
                }
            }
            case BOOL ->
                throw new IllegalArgumentException(
                        "Incompatible array dtype '" + dtype.raw() + "' for target type float[]");
        }
        return out;
    }

    private static double unsignedLongToDouble(final long value) {
        if (value >= 0L) {
            return (double) value;
        }
        return ((double) (value >>> 1)) * 2.0 + (value & 1L);
    }

    private static void validateNestedContainerBounds(final int[] shape, final int elementCount) {
        if (elementCount > 0) {
            return;
        }
        int containerSlots = 1;
        for (int i = 0; i < shape.length - 1; i++) {
            final int dim = shape[i];
            if (dim == 0) {
                return;
            }
            try {
                containerSlots = Math.multiplyExact(containerSlots, dim);
            } catch (ArithmeticException overflow) {
                throw new IllegalArgumentException(
                        "Empty multi-dimensional array shape exceeds container allocation limit: "
                                + Arrays.toString(shape),
                        overflow);
            }
            if (containerSlots > MAX_EMPTY_CONTAINER_SLOTS) {
                throw new IllegalArgumentException(
                        "Empty multi-dimensional array shape exceeds container allocation limit: "
                                + Arrays.toString(shape));
            }
        }
    }

    private static Object sliceNested(
            final Object flat,
            final Class<?> leafType,
            final Class<?> currentArrayType,
            final int[] shape,
            final int depth,
            final int[] cursor) {
        final int dim = shape[depth];
        if (depth == shape.length - 1) {
            final int start = cursor[0];
            final int end = start + dim;
            cursor[0] = end;
            if (leafType == double.class) {
                return Arrays.copyOfRange((double[]) flat, start, end);
            }
            if (leafType == float.class) {
                return Arrays.copyOfRange((float[]) flat, start, end);
            }
            if (leafType == int.class) {
                return Arrays.copyOfRange((int[]) flat, start, end);
            }
            if (leafType == byte.class) {
                return Arrays.copyOfRange((byte[]) flat, start, end);
            }
            throw new IllegalArgumentException("Unsupported array leaf type: " + leafType.getName());
        }
        final Class<?> subArrayType = currentArrayType.getComponentType();
        final Object out = Array.newInstance(subArrayType, dim);
        for (int i = 0; i < dim; i++) {
            Array.set(out, i, sliceNested(flat, leafType, subArrayType, shape, depth + 1, cursor));
        }
        return out;
    }

    private static int requireNonNegativeInt(final Object raw, final String fieldName) {
        if (!(raw instanceof Byte || raw instanceof Short || raw instanceof Integer || raw instanceof Long)) {
            throw new IllegalArgumentException("Expected integer for '"
                    + fieldName
                    + "', got "
                    + (raw == null ? "null" : raw.getClass().getSimpleName()));
        }
        final long value = ((Number) raw).longValue();
        if (value < 0L || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "Field '" + fieldName + "' out of range [0, Integer.MAX_VALUE]: " + value);
        }
        return (int) value;
    }
}
