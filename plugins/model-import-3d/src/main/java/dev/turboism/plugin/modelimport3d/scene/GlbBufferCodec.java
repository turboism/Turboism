package dev.turboism.plugin.modelimport3d.scene;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Binary buffer, accessor, and JSON primitive helpers for {@link GlbViewerLoader}. */
final class GlbBufferCodec {

    private GlbBufferCodec() {}

    record BufferView(int buffer, int byteOffset, int byteLength, int byteStride) {}

    record Accessor(
            int bufferView,
            int byteOffset,
            int componentType,
            int count,
            String type,
            int numComponents,
            boolean normalized) {}

    static void checkCancelled(final BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new CancellationException("GLB load cancelled");
        }
    }

    static List<BufferView> parseBufferViews(final List<?> bufferViewsJson, final int binLength) {
        if (bufferViewsJson == null) {
            return List.of();
        }
        final List<BufferView> bvs = new ArrayList<>(bufferViewsJson.size());
        for (int i = 0; i < bufferViewsJson.size(); i++) {
            final Map<?, ?> bvMap = (Map<?, ?>) bufferViewsJson.get(i);
            final int buffer = getInt(bvMap, "buffer", 0);
            if (buffer != 0) {
                throw new IllegalArgumentException("Only buffer index 0 is supported in embedded GLB: " + buffer);
            }
            final int byteOffset = getInt(bvMap, "byteOffset", 0);
            final int byteLength = getInt(bvMap, "byteLength", 0);
            final int byteStride = getInt(bvMap, "byteStride", 0);
            if (byteOffset < 0 || byteLength < 0 || (long) byteOffset + byteLength > binLength) {
                throw new IllegalArgumentException("BufferView " + i + " out of bounds");
            }
            if (byteStride != 0 && (byteStride < 4 || byteStride > 252 || byteStride % 4 != 0)) {
                throw new IllegalArgumentException("BufferView " + i + " invalid byteStride: " + byteStride);
            }
            bvs.add(new BufferView(buffer, byteOffset, byteLength, byteStride));
        }
        return bvs;
    }

    static List<Accessor> parseAccessors(
            final List<?> accessorsJson, final List<BufferView> bufferViews, final int binLength) {
        if (accessorsJson == null) {
            return List.of();
        }
        final List<Accessor> accs = new ArrayList<>(accessorsJson.size());
        for (int i = 0; i < accessorsJson.size(); i++) {
            final Map<?, ?> accMap = (Map<?, ?>) accessorsJson.get(i);
            final int bvIdx = getInt(accMap, "bufferView", -1);
            if (bvIdx < 0 || bvIdx >= bufferViews.size()) {
                throw new IllegalArgumentException("Accessor " + i + " references invalid bufferView: " + bvIdx);
            }
            final int byteOffset = getInt(accMap, "byteOffset", 0);
            if (byteOffset < 0) {
                throw new IllegalArgumentException("Accessor " + i + " byteOffset is negative: " + byteOffset);
            }
            final int componentType = getInt(accMap, "componentType", 0);
            final int count = getInt(accMap, "count", 0);
            if (count < 0) {
                throw new IllegalArgumentException("Accessor " + i + " count is negative: " + count);
            }
            final String type = getString(accMap, "type", "SCALAR");
            final boolean normalized = getBoolean(accMap, "normalized", false);
            final int numComponents =
                    switch (type) {
                        case "SCALAR" -> 1;
                        case "VEC2" -> 2;
                        case "VEC3" -> 3;
                        case "VEC4" -> 4;
                        case "MAT4" -> 16;
                        default -> throw new IllegalArgumentException("Unsupported accessor type: " + type);
                    };

            final int compSize = componentSize(componentType);
            if (byteOffset % compSize != 0) {
                throw new IllegalArgumentException(
                        "Accessor " + i + " byteOffset " + byteOffset + " is not aligned to componentSize " + compSize);
            }

            final BufferView bv = bufferViews.get(bvIdx);
            final int elementSize = numComponents * compSize;
            final int effectiveStride = bv.byteStride != 0 ? bv.byteStride : elementSize;
            if (effectiveStride < elementSize) {
                throw new IllegalArgumentException(
                        "Accessor " + i + " elementSize " + elementSize + " exceeds stride " + effectiveStride);
            }

            if (count > 0) {
                final long requiredBytes = (long) byteOffset + (long) (count - 1) * effectiveStride + elementSize;
                if (requiredBytes > bv.byteLength) {
                    throw new IllegalArgumentException("Accessor " + i + " exceeds bufferView " + bvIdx + ": required="
                            + requiredBytes + " length=" + bv.byteLength);
                }
                if ((long) bv.byteOffset + requiredBytes > binLength) {
                    throw new IllegalArgumentException("Accessor " + i + " exceeds binary chunk length");
                }
            }

            accs.add(new Accessor(bvIdx, byteOffset, componentType, count, type, numComponents, normalized));
        }
        return accs;
    }

    static float[] readTexCoord(
            final Map<?, ?> attrs,
            final int texCoordIndex,
            final List<Accessor> accessors,
            final List<BufferView> bufferViews,
            final byte[] binData,
            final int vertexCount) {
        String key = "TEXCOORD_" + texCoordIndex;
        if (!attrs.containsKey(key)) {
            key = "TEXCOORD_0";
        }
        if (!attrs.containsKey(key)) {
            return new float[vertexCount * 2];
        }

        final int accIdx = ((Number) attrs.get(key)).intValue();
        final Accessor acc = accessors.get(accIdx);
        return readFloatArray(acc, bufferViews, binData);
    }

    static float[] readColorArray(
            final Accessor acc, final List<BufferView> bufferViews, final byte[] binData, final int vertexCount) {
        final BufferView bv = bufferViews.get(acc.bufferView);
        final int compCount = acc.numComponents; // 3 (VEC3) or 4 (VEC4)
        final int compByteSize = componentSize(acc.componentType);
        final int stride = bv.byteStride != 0 ? bv.byteStride : compCount * compByteSize;

        final float[] colors = new float[vertexCount * 4];
        for (int i = 0; i < vertexCount; i++) {
            final int off = bv.byteOffset + acc.byteOffset + i * stride;
            final int c4 = i * 4;
            for (int c = 0; c < compCount; c++) {
                final int compOff = off + c * compByteSize;
                colors[c4 + c] = readNormalizedFloat(binData, compOff, acc.componentType, acc.normalized);
            }
            if (compCount == 3) {
                colors[c4 + 3] = 1.0f; // Alpha defaults to 1.0
            }
        }
        return colors;
    }

    static float[] readFloatArray(final Accessor acc, final List<BufferView> bufferViews, final byte[] binData) {
        final BufferView bv = bufferViews.get(acc.bufferView);
        final int compCount = acc.numComponents;
        final int compByteSize = componentSize(acc.componentType);
        final int stride = bv.byteStride != 0 ? bv.byteStride : compCount * compByteSize;

        final float[] result = new float[acc.count * compCount];
        for (int i = 0; i < acc.count; i++) {
            final int elemOff = bv.byteOffset + acc.byteOffset + i * stride;
            for (int c = 0; c < compCount; c++) {
                final int off = elemOff + c * compByteSize;
                final float val;
                if (acc.componentType == 5126) { // FLOAT
                    val = Float.intBitsToFloat(getIntLE(binData, off));
                } else {
                    val = readNormalizedFloat(binData, off, acc.componentType, acc.normalized);
                }
                if (Float.isNaN(val) || Float.isInfinite(val)) {
                    throw new IllegalArgumentException("NaN or Infinity encountered in float accessor");
                }
                result[i * compCount + c] = val;
            }
        }
        return result;
    }

    static int[] readIntArray(final Accessor acc, final List<BufferView> bufferViews, final byte[] binData) {
        final BufferView bv = bufferViews.get(acc.bufferView);
        final int compCount = acc.numComponents;
        final int compByteSize = componentSize(acc.componentType);
        final int stride = bv.byteStride != 0 ? bv.byteStride : compCount * compByteSize;

        final int[] result = new int[acc.count * compCount];
        for (int i = 0; i < acc.count; i++) {
            final int elemOff = bv.byteOffset + acc.byteOffset + i * stride;
            for (int c = 0; c < compCount; c++) {
                final int off = elemOff + c * compByteSize;
                final int val =
                        switch (acc.componentType) {
                            case 5120 -> binData[off]; // BYTE
                            case 5121 -> binData[off] & 0xFF; // UNSIGNED_BYTE
                            case 5122 -> getShortLE(binData, off); // SHORT
                            case 5123 -> getShortLE(binData, off) & 0xFFFF; // UNSIGNED_SHORT
                            case 5125 -> getIntLE(binData, off); // UNSIGNED_INT
                            default ->
                                throw new IllegalArgumentException(
                                        "Unsupported integer componentType: " + acc.componentType);
                        };
                result[i * compCount + c] = val;
            }
        }
        return result;
    }

    static float readNormalizedFloat(final byte[] b, final int off, final int componentType, final boolean normalized) {
        final float val =
                switch (componentType) {
                    case 5126 -> Float.intBitsToFloat(getIntLE(b, off)); // FLOAT
                    case 5120 -> normalized ? Math.max(-1.0f, (float) b[off] / 127.0f) : (float) b[off]; // BYTE
                    case 5121 -> normalized ? (float) (b[off] & 0xFF) / 255.0f : (float) (b[off] & 0xFF); // UBYTE
                    case 5122 ->
                        normalized
                                ? Math.max(-1.0f, (float) getShortLE(b, off) / 32767.0f)
                                : (float) getShortLE(b, off); // SHORT
                    case 5123 ->
                        normalized
                                ? (float) (getShortLE(b, off) & 0xFFFF) / 65535.0f
                                : (float) (getShortLE(b, off) & 0xFFFF); // USHORT
                    case 5125 -> (float) ((long) getIntLE(b, off) & 0xFFFFFFFFL); // UINT
                    default -> throw new IllegalArgumentException("Unknown componentType: " + componentType);
                };
        if (Float.isNaN(val) || Float.isInfinite(val)) {
            throw new IllegalArgumentException("NaN or Infinity encountered in normalized float");
        }
        return val;
    }

    static int componentSize(final int componentType) {
        return switch (componentType) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> throw new IllegalArgumentException("Unknown componentType size: " + componentType);
        };
    }

    static short getShortLE(final byte[] b, final int off) {
        return (short) ((b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8));
    }

    static int getIntLE(final byte[] b, final int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    static int getInt(final Map<?, ?> map, final String key, final int def) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.intValue() : def;
    }

    static float getFloat(final Map<?, ?> map, final String key, final float def) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.floatValue() : def;
    }

    static float getFloat(final Map<?, ?> map, final String key, final int index, final float def) {
        final Object v = map.get(key);
        if (v instanceof List<?> list && index < list.size()) {
            final Object item = list.get(index);
            return item instanceof Number n ? n.floatValue() : def;
        }
        return def;
    }

    static boolean getBoolean(final Map<?, ?> map, final String key, final boolean def) {
        final Object v = map.get(key);
        return v instanceof Boolean b ? b : def;
    }

    static String getString(final Map<?, ?> map, final String key, final String def) {
        final Object v = map.get(key);
        return v instanceof String s ? s : def;
    }

    static List<?> asList(final Object obj) {
        return obj instanceof List<?> list ? list : null;
    }
}
