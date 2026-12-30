package dev.turboism.adapter.cubism.core.composition;

/**
 * Defensive copy and domain-validation helpers for raw Cubism Core primitive and nested arrays.
 *
 * <p>Every helper returns a defensive copy so no Core-owned array crosses into adapter snapshots,
 * and throws {@link IllegalArgumentException} when the array shape or element domain is invalid.</p>
 */
public final class CoreArrayValidation {

    private CoreArrayValidation() {}

    /**
     * Validates and copies a finite {@code float[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static float[] exactFloatArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof float[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        final float[] copy = array.clone();
        for (float element : copy) {
            if (!Float.isFinite(element)) {
                throw new IllegalArgumentException(message);
            }
        }
        return copy;
    }

    /**
     * Validates and copies an {@code int[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static int[] exactIntArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof int[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        return array.clone();
    }

    /**
     * Validates and copies an {@code int[]} of exact length whose elements are non-negative.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static int[] exactNonNegativeIntArray(final Object value, final int expectedLength, final String message) {
        final int[] copy = exactIntArray(value, expectedLength, message);
        for (int element : copy) {
            if (element < 0) {
                throw new IllegalArgumentException(message);
            }
        }
        return copy;
    }

    /**
     * Validates and copies an {@code int[]} of exact length whose elements are {@code >= -1}.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static int[] exactIndexArray(final Object value, final int expectedLength, final String message) {
        final int[] copy = exactIntArray(value, expectedLength, message);
        for (int element : copy) {
            if (element < -1) {
                throw new IllegalArgumentException(message);
            }
        }
        return copy;
    }

    /**
     * Validates and copies a {@code byte[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static byte[] exactByteArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof byte[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        return array.clone();
    }

    /**
     * Validates and copies a non-negative {@code int[][]} with exact outer and per-row lengths.
     *
     * @param value candidate nested array object
     * @param count required outer length
     * @param lengths required length per inner row
     * @param message validation error message
     * @return defensive copy of the validated nested array
     */
    public static int[][] exactNestedIntArrays(
            final Object value, final int count, final int[] lengths, final String message) {
        if (!(value instanceof int[][] arrays) || arrays.length != count) {
            throw new IllegalArgumentException(message);
        }
        final int[][] copy = new int[count][];
        for (int index = 0; index < count; index++) {
            if (arrays[index] == null || arrays[index].length != lengths[index]) {
                throw new IllegalArgumentException(message);
            }
            copy[index] = arrays[index].clone();
            for (int element : copy[index]) {
                if (element < 0) {
                    throw new IllegalArgumentException(message);
                }
            }
        }
        return copy;
    }

    /**
     * Validates and copies a non-negative {@code short[][]} with exact outer and per-row lengths.
     *
     * @param value candidate nested array object
     * @param count required outer length
     * @param lengths required length per inner row
     * @param message validation error message
     * @return defensive copy of the validated nested array
     */
    public static short[][] exactNestedShortArrays(
            final Object value, final int count, final int[] lengths, final String message) {
        if (!(value instanceof short[][] arrays) || arrays.length != count) {
            throw new IllegalArgumentException(message);
        }
        final short[][] copy = new short[count][];
        for (int index = 0; index < count; index++) {
            if (arrays[index] == null || arrays[index].length != lengths[index]) {
                throw new IllegalArgumentException(message);
            }
            copy[index] = arrays[index].clone();
            for (short element : copy[index]) {
                if (element < 0) {
                    throw new IllegalArgumentException(message);
                }
            }
        }
        return copy;
    }

    /**
     * Validates and copies a finite {@code float[][]} with exact outer and per-row lengths.
     *
     * @param value candidate nested array object
     * @param count required outer length
     * @param lengths required length per inner row
     * @param message validation error message
     * @return defensive copy of the validated nested array
     */
    public static float[][] exactNestedFloatArrays(
            final Object value, final int count, final int[] lengths, final String message) {
        if (!(value instanceof float[][] arrays) || arrays.length != count) {
            throw new IllegalArgumentException(message);
        }
        final float[][] copy = new float[count][];
        for (int index = 0; index < count; index++) {
            copy[index] = exactFloatArray(arrays[index], lengths[index], message);
        }
        return copy;
    }

    /**
     * Validates and copies a {@code boolean[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static boolean[] exactBooleanArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof boolean[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        return array.clone();
    }

    /**
     * Validates and copies a {@code String[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static String[] exactStringArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof String[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        return array.clone();
    }

    /**
     * Validates and copies an {@code Object[]} of exact length.
     *
     * @param value candidate array object
     * @param expectedLength required array length
     * @param message validation error message
     * @return defensive copy of the validated array
     */
    public static Object[] exactObjectArray(final Object value, final int expectedLength, final String message) {
        if (!(value instanceof Object[] array) || array.length != expectedLength) {
            throw new IllegalArgumentException(message);
        }
        return array.clone();
    }

    /**
     * Validates and copies parameter key-value rows against declared key counts.
     *
     * @param value candidate nested float array object
     * @param expectedLength required outer length
     * @param keyCounts required length per parameter row
     * @return defensive copy of the validated key values
     */
    public static float[][] exactKeyValues(final Object value, final int expectedLength, final int[] keyCounts) {
        if (!(value instanceof float[][] rows) || rows.length != expectedLength) {
            throw new IllegalArgumentException("Core parameter key values have an invalid representation.");
        }
        final float[][] copy = new float[expectedLength][];
        for (int index = 0; index < expectedLength; index++) {
            final float[] row = rows[index];
            if (row == null || row.length != keyCounts[index]) {
                throw new IllegalArgumentException("Core parameter key values do not match their declared counts.");
            }
            copy[index] = row.clone();
            for (float element : copy[index]) {
                if (!Float.isFinite(element)) {
                    throw new IllegalArgumentException("Core parameter key values have an invalid representation.");
                }
            }
        }
        return copy;
    }
}
