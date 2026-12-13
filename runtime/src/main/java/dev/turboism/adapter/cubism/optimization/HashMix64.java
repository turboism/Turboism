package dev.turboism.adapter.cubism.optimization;

import java.util.Objects;

/**
 * Provides stateless 64-bit SplitMix64 and FNV-1a hashing primitives for hot-path caches and
 * array fingerprints without cryptographic or heap-allocation overhead.
 */
public final class HashMix64 {

    /** Golden-ratio odd increment for SplitMix64 mixing. */
    public static final long SPLITMIX_GAMMA = 0x9E3779B97F4A7C15L;

    /** First SplitMix64 avalanche multiplier. */
    public static final long SPLITMIX_MUL_1 = 0xBF58476D1CE4E5B9L;

    /** Second SplitMix64 avalanche multiplier. */
    public static final long SPLITMIX_MUL_2 = 0x94D049BB133111EBL;

    /** Standard 64-bit FNV-1a offset basis. */
    public static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;

    /** Standard 64-bit FNV-1a prime multiplier. */
    public static final long FNV_PRIME = 0x100000001b3L;

    /** Bit mask that zero-extends a signed 32-bit integer into a 64-bit word. */
    public static final long LOW_INT_MASK = 0xffffffffL;

    private static final int SHIFT_TOP = 30;
    private static final int SHIFT_MID = 27;
    private static final int SHIFT_LOW = 31;
    private static final int SHIFT_HIGH_WORD = 32;
    private static final int BYTE_UNROLL_STRIDE = 8;
    private static final int INT_UNROLL_STRIDE = 4;
    private static final long BYTE_MASK = 0xffL;
    private static final int SHIFT_BYTE_1 = 8;
    private static final int SHIFT_BYTE_2 = 16;
    private static final int SHIFT_BYTE_3 = 24;
    private static final int SHIFT_BYTE_4 = 32;
    private static final int SHIFT_BYTE_5 = 40;
    private static final int SHIFT_BYTE_6 = 48;
    private static final int SHIFT_BYTE_7 = 56;

    private HashMix64() {}

    /**
     * Applies the SplitMix64 finalizer to a 64-bit value.
     *
     * @param value input bits
     * @return avalanche-mixed 64-bit hash
     */
    public static long mix(final long value) {
        long z = value;
        z = (z ^ (z >>> SHIFT_TOP)) * SPLITMIX_MUL_1;
        z = (z ^ (z >>> SHIFT_MID)) * SPLITMIX_MUL_2;
        return z ^ (z >>> SHIFT_LOW);
    }

    /**
     * Combines a running seed and a 64-bit value through one SplitMix64 step.
     *
     * @param seed prior hash state
     * @param value next value to mix
     * @return updated 64-bit hash state
     */
    public static long mixStep(final long seed, final long value) {
        return mix(seed + value + SPLITMIX_GAMMA);
    }

    /**
     * Folds one 64-bit value into a running FNV-1a hash.
     *
     * @param hash prior FNV-1a state
     * @param value next value to fold
     * @return updated FNV-1a state
     */
    public static long fnv1a(final long hash, final long value) {
        return (hash ^ value) * FNV_PRIME;
    }

    /**
     * Mixes four channel values into a single 64-bit color signature.
     *
     * @param r red channel bits
     * @param g green channel bits
     * @param b blue channel bits
     * @param a alpha channel bits
     * @return mixed 64-bit color signature
     */
    public static long mixRgba(final long r, final long g, final long b, final long a) {
        long hash = r * SPLITMIX_GAMMA;
        hash = (hash ^ g) * SPLITMIX_MUL_1;
        hash = (hash ^ b) * SPLITMIX_MUL_2;
        return hash ^ a;
    }

    /**
     * Mixes a 2D integer grid cell coordinate into a well-distributed 64-bit hash.
     *
     * @param cx cell x-coordinate
     * @param cy cell y-coordinate
     * @return mixed 64-bit cell hash
     */
    public static long mixGridCoord(final long cx, final long cy) {
        long h = (cx * SPLITMIX_GAMMA) ^ (cy * SPLITMIX_MUL_1);
        h ^= h >>> SHIFT_HIGH_WORD;
        h *= SPLITMIX_MUL_2;
        h ^= h >>> SHIFT_MID;
        return h;
    }

    /**
     * Computes a deterministic 64-bit SplitMix64 fingerprint over a byte array without allocations.
     *
     * @param bytes input byte array
     * @return 64-bit content fingerprint
     */
    public static long fingerprintBytes(final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        final int len = bytes.length;
        long hash = mix(SPLITMIX_GAMMA ^ len);
        int i = 0;
        for (; i + BYTE_UNROLL_STRIDE <= len; i += BYTE_UNROLL_STRIDE) {
            final long word = (bytes[i] & BYTE_MASK)
                    | ((bytes[i + 1] & BYTE_MASK) << SHIFT_BYTE_1)
                    | ((bytes[i + 2] & BYTE_MASK) << SHIFT_BYTE_2)
                    | ((bytes[i + 3] & BYTE_MASK) << SHIFT_BYTE_3)
                    | ((bytes[i + 4] & BYTE_MASK) << SHIFT_BYTE_4)
                    | ((bytes[i + 5] & BYTE_MASK) << SHIFT_BYTE_5)
                    | ((bytes[i + 6] & BYTE_MASK) << SHIFT_BYTE_6)
                    | ((bytes[i + 7] & BYTE_MASK) << SHIFT_BYTE_7);
            hash = mix(hash ^ word);
        }
        if (i < len) {
            long tail = 0L;
            int shift = 0;
            for (; i < len; i++) {
                tail |= (bytes[i] & BYTE_MASK) << shift;
                shift += SHIFT_BYTE_1;
            }
            hash = mix(hash ^ tail);
        }
        return hash;
    }

    /**
     * Folds a full {@code int[]} into a running 64-bit SplitMix64 fingerprint using 4-way unrolling.
     *
     * @param seed prior hash state
     * @param values input integer array
     * @return updated 64-bit fingerprint
     */
    public static long fingerprintInts(final long seed, final int[] values) {
        Objects.requireNonNull(values, "values");
        return fingerprintInts(seed, values, values.length);
    }

    /**
     * Folds a prefix of an {@code int[]} into a running 64-bit SplitMix64 fingerprint.
     *
     * @param seed prior hash state
     * @param values input integer array
     * @param length number of elements to process
     * @return updated 64-bit fingerprint
     */
    public static long fingerprintInts(final long seed, final int[] values, final int length) {
        Objects.requireNonNull(values, "values");
        long hash = seed;
        int i = 0;
        for (; i + INT_UNROLL_STRIDE <= length; i += INT_UNROLL_STRIDE) {
            final long lo = (values[i] & LOW_INT_MASK) | ((values[i + 1] & LOW_INT_MASK) << Integer.SIZE);
            final long hi = (values[i + 2] & LOW_INT_MASK) | ((values[i + 3] & LOW_INT_MASK) << Integer.SIZE);
            hash = mix(hash ^ lo);
            hash = mix(hash ^ hi);
        }
        for (; i < length; i++) {
            hash = mix(hash ^ (values[i] & LOW_INT_MASK));
        }
        return hash;
    }

    /**
     * Folds a full {@code float[]} into a running 64-bit SplitMix64 fingerprint using raw IEEE-754 bits.
     *
     * @param seed prior hash state
     * @param values input float array
     * @return updated 64-bit fingerprint
     */
    public static long fingerprintFloats(final long seed, final float[] values) {
        Objects.requireNonNull(values, "values");
        final int length = values.length;
        long hash = seed;
        int i = 0;
        for (; i + INT_UNROLL_STRIDE <= length; i += INT_UNROLL_STRIDE) {
            final long lo = (Float.floatToRawIntBits(values[i]) & LOW_INT_MASK)
                    | ((Float.floatToRawIntBits(values[i + 1]) & LOW_INT_MASK) << Integer.SIZE);
            final long hi = (Float.floatToRawIntBits(values[i + 2]) & LOW_INT_MASK)
                    | ((Float.floatToRawIntBits(values[i + 3]) & LOW_INT_MASK) << Integer.SIZE);
            hash = mix(hash ^ lo);
            hash = mix(hash ^ hi);
        }
        for (; i < length; i++) {
            hash = mix(hash ^ (Float.floatToRawIntBits(values[i]) & LOW_INT_MASK));
        }
        return hash;
    }
}
