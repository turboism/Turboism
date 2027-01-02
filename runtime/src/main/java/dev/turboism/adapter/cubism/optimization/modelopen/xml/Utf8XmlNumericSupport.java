package dev.turboism.adapter.cubism.optimization.modelopen.xml;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/**
 * Pure ASCII/UTF-8 numeric, UUID, and SWAR byte-scanning helpers used by the XML pull scanner.
 */
public final class Utf8XmlNumericSupport {

    private static final int BYTE_MASK = 0xFF;
    private static final VarHandle LONG_LE_VIEW =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final int SWAR_STEP = Long.BYTES;
    private static final int SWAR_TRAILING_SHIFT = 3;
    private static final long SWAR_ONES = 0x0101_0101_0101_0101L;
    private static final long SWAR_HIGHS = 0x8080_8080_8080_8080L;
    private static final long SWAR_LT_MASK = 0x3C3C_3C3C_3C3C_3C3CL;

    private static final byte BYTE_LT = '<';
    private static final byte BYTE_DASH = '-';
    private static final byte BYTE_SPACE = ' ';
    private static final byte BYTE_PLUS = '+';
    private static final byte BYTE_DOT = '.';
    private static final byte BYTE_ZERO = '0';
    private static final byte BYTE_NINE = '9';

    private static final int RADIX_TEN = 10;
    private static final int UUID_CANONICAL_LENGTH = 36;
    private static final int UUID_DASH_0 = 8;
    private static final int UUID_DASH_1 = 13;
    private static final int UUID_DASH_2 = 18;
    private static final int UUID_DASH_3 = 23;
    private static final int UUID_SEG_0_START = 0;
    private static final int UUID_SEG_0_LEN = 8;
    private static final int UUID_SEG_1_START = 9;
    private static final int UUID_SEG_1_LEN = 4;
    private static final int UUID_SEG_2_START = 14;
    private static final int UUID_SEG_2_LEN = 4;
    private static final int UUID_SEG_3_START = 19;
    private static final int UUID_SEG_3_LEN = 4;
    private static final int UUID_SEG_4_START = 24;
    private static final int UUID_SEG_4_LEN = 12;
    private static final int UUID_SHIFT_32 = 32;
    private static final int UUID_SHIFT_16 = 16;
    private static final int UUID_SHIFT_48 = 48;
    private static final int HEX_NIBBLE_BITS = 4;
    private static final int HEX_TABLE_SIZE = 128;
    private static final byte HEX_INVALID = -1;
    private static final byte[] HEX_NIBBLE_TABLE = buildHexNibbleTable();
    private static final int MAX_EXACT_DOUBLE_DIGITS = 15;
    private static final int MAX_EXACT_POW10 = 22;
    private static final int MAX_SAFE_FAST_INT_DIGITS = 9;
    private static final float POSITIVE_ZERO = 0.0f;
    private static final float NEGATIVE_ZERO = -0.0f;
    private static final long FLOAT_TIE_LOW29_MASK = 0x1FFF_FFFFL;
    private static final long FLOAT_TIE_GUARD_LOW = 0x0FFF_FFFEL;
    private static final long FLOAT_TIE_GUARD_HIGH = 0x1000_0002L;
    private static final double[] POW10_TABLE = buildPow10Table();

    private Utf8XmlNumericSupport() {}

    /**
     * Parses {@code dst.length} space-separated floats from {@code buf[start..end)} into
     * {@code dst} with bit-exact {@link Float#parseFloat} parity.
     *
     * @param buf source UTF-8 bytes
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @param dst destination float array
     * @return {@code true} when all tokens were parsed, or {@code false} on token underflow
     */
    public static boolean parseFloatArraySlice(final byte[] buf, final int start, final int end, final float[] dst) {
        final int count = dst.length;
        int p = start;
        for (int index = 0; index < count; index++) {
            if (p >= end) {
                dst[index] = parseFloatBytes(buf, p, end);
                return false;
            }
            final int tokenStart = p;
            boolean negative = false;
            final byte signByte = buf[p];
            if (signByte == BYTE_DASH) {
                negative = true;
                p++;
            } else if (signByte == BYTE_PLUS) {
                p++;
            }

            long mantissa = 0L;
            int sigDigits = 0;
            int fracDigits = 0;
            boolean seenDigit = false;
            boolean tokenFallback = false;

            while (p < end) {
                final byte ch = buf[p];
                if (ch >= BYTE_ZERO && ch <= BYTE_NINE) {
                    seenDigit = true;
                    final int digit = ch - BYTE_ZERO;
                    if (mantissa != 0L || digit != 0) {
                        sigDigits++;
                        if (sigDigits > MAX_EXACT_DOUBLE_DIGITS) {
                            tokenFallback = true;
                            break;
                        }
                        mantissa = mantissa * RADIX_TEN + digit;
                    }
                    p++;
                } else {
                    break;
                }
            }

            if (!tokenFallback && p < end && buf[p] == BYTE_DOT) {
                p++;
                final int fracStart = p;
                while (p < end) {
                    final byte ch = buf[p];
                    if (ch >= BYTE_ZERO && ch <= BYTE_NINE) {
                        seenDigit = true;
                        final int digit = ch - BYTE_ZERO;
                        if (mantissa != 0L || digit != 0) {
                            sigDigits++;
                            if (sigDigits > MAX_EXACT_DOUBLE_DIGITS) {
                                tokenFallback = true;
                                break;
                            }
                            mantissa = mantissa * RADIX_TEN + digit;
                        }
                        p++;
                    } else {
                        break;
                    }
                }
                fracDigits = p - fracStart;
            }

            int explicitExp = 0;
            if (!tokenFallback && seenDigit && p < end) {
                final byte expMarker = buf[p];
                if (expMarker == 'e' || expMarker == 'E') {
                    p++;
                    boolean expNeg = false;
                    if (p < end) {
                        final byte expSign = buf[p];
                        if (expSign == BYTE_DASH) {
                            expNeg = true;
                            p++;
                        } else if (expSign == BYTE_PLUS) {
                            p++;
                        }
                    }
                    int expDigits = 0;
                    while (p < end) {
                        final byte ec = buf[p];
                        if (ec >= BYTE_ZERO && ec <= BYTE_NINE) {
                            expDigits++;
                            if (explicitExp > MAX_EXACT_POW10 * RADIX_TEN) {
                                tokenFallback = true;
                                break;
                            }
                            explicitExp = explicitExp * RADIX_TEN + (ec - BYTE_ZERO);
                            p++;
                        } else {
                            break;
                        }
                    }
                    if (expDigits == 0) {
                        tokenFallback = true;
                    } else if (expNeg) {
                        explicitExp = -explicitExp;
                    }
                }
            }

            if (!tokenFallback && seenDigit && (p == end || buf[p] == BYTE_SPACE)) {
                final float fastValue = tryConvertExactFloat(negative, mantissa, explicitExp - fracDigits);
                dst[index] = Float.isNaN(fastValue) ? parseFloatFallback(buf, tokenStart, p) : fastValue;
            } else {
                while (p < end && buf[p] != BYTE_SPACE) {
                    p++;
                }
                dst[index] = parseFloatBytes(buf, tokenStart, p);
            }

            if (index + 1 < count) {
                if (p < end && buf[p] == BYTE_SPACE) {
                    p++;
                } else {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Scans forward from {@code start} to {@code limit} for the next {@code '<'} byte using SWAR.
     *
     * @param buf source byte buffer
     * @param start inclusive start index
     * @param limit exclusive end index
     * @return offset of {@code '<'} or {@code limit} when absent
     */
    public static int findNextLt(final byte[] buf, final int start, final int limit) {
        int p = start;
        final int swarLimit = limit - SWAR_STEP;
        while (p <= swarLimit) {
            final long w = (long) LONG_LE_VIEW.get(buf, p);
            final long x = w ^ SWAR_LT_MASK;
            final long match = (x - SWAR_ONES) & ~x & SWAR_HIGHS;
            if (match != 0L) {
                return p + (Long.numberOfTrailingZeros(match) >>> SWAR_TRAILING_SHIFT);
            }
            p += SWAR_STEP;
        }
        while (p < limit && buf[p] != BYTE_LT) {
            p++;
        }
        return p;
    }

    /**
     * Converts an exact decimal mantissa and base-10 exponent to a float, or returns {@code NaN}
     * when double-rounding, subnormal scaling, or overflow requires JDK fallback.
     *
     * @param negative whether the value is negative
     * @param mantissa non-negative decimal mantissa
     * @param exp10 base-10 exponent
     * @return exact float value or {@code Float.NaN}
     */
    public static float tryConvertExactFloat(final boolean negative, final long mantissa, final int exp10) {
        if (mantissa == 0L) {
            return negative ? NEGATIVE_ZERO : POSITIVE_ZERO;
        }
        if (exp10 < -MAX_EXACT_POW10 || exp10 > MAX_EXACT_POW10) {
            return Float.NaN;
        }
        final double exactDouble =
                exp10 >= 0 ? ((double) mantissa * POW10_TABLE[exp10]) : ((double) mantissa / POW10_TABLE[-exp10]);
        if (exactDouble < Float.MIN_NORMAL || exactDouble > Float.MAX_VALUE) {
            return Float.NaN;
        }
        // Reject values near a float midpoint where double-rounding could shift the final ULP.
        final long low29 = Double.doubleToRawLongBits(exactDouble) & FLOAT_TIE_LOW29_MASK;
        if (low29 > FLOAT_TIE_GUARD_LOW && low29 < FLOAT_TIE_GUARD_HIGH) {
            return Float.NaN;
        }
        final float value = (float) exactDouble;
        return negative ? -value : value;
    }

    /**
     * Parses a float slice from ASCII bytes with bit-exact {@link Float#parseFloat} parity.
     *
     * @param buf source bytes
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return parsed float value
     */
    public static float parseFloatBytes(final byte[] buf, final int start, final int end) {
        int s = start;
        int e = end;
        while (s < e && (buf[s] & BYTE_MASK) <= BYTE_SPACE) {
            s++;
        }
        while (e > s && (buf[e - 1] & BYTE_MASK) <= BYTE_SPACE) {
            e--;
        }
        if (s >= e) {
            return Float.parseFloat("");
        }
        final int trimmedStart = s;
        boolean negative = false;
        final byte signByte = buf[s];
        if (signByte == '-') {
            negative = true;
            s++;
        } else if (signByte == '+') {
            s++;
        }
        if (s >= e) {
            return parseFloatFallback(buf, trimmedStart, e);
        }
        final byte first = buf[s];
        if ((first < '0' || first > '9') && first != '.') {
            return parseFloatFallback(buf, trimmedStart, e);
        }

        long mantissa = 0L;
        int sigDigits = 0;
        int fracDigits = 0;
        boolean seenDigit = false;
        boolean seenDot = false;
        int idx = s;
        while (idx < e) {
            final byte ch = buf[idx];
            if (ch >= '0' && ch <= '9') {
                seenDigit = true;
                final int digit = ch - '0';
                if (mantissa != 0L || digit != 0) {
                    sigDigits++;
                    if (sigDigits > MAX_EXACT_DOUBLE_DIGITS) {
                        return parseFloatFallback(buf, trimmedStart, e);
                    }
                    mantissa = mantissa * RADIX_TEN + digit;
                }
                if (seenDot) {
                    fracDigits++;
                }
                idx++;
            } else if (ch == '.') {
                if (seenDot) {
                    return parseFloatFallback(buf, trimmedStart, e);
                }
                seenDot = true;
                idx++;
            } else {
                break;
            }
        }
        if (!seenDigit) {
            return parseFloatFallback(buf, trimmedStart, e);
        }

        int explicitExp = 0;
        if (idx < e) {
            final byte expMarker = buf[idx];
            if (expMarker != 'e' && expMarker != 'E') {
                return parseFloatFallback(buf, trimmedStart, e);
            }
            idx++;
            if (idx >= e) {
                return parseFloatFallback(buf, trimmedStart, e);
            }
            boolean expNeg = false;
            final byte expSign = buf[idx];
            if (expSign == '-') {
                expNeg = true;
                idx++;
            } else if (expSign == '+') {
                idx++;
            }
            if (idx >= e) {
                return parseFloatFallback(buf, trimmedStart, e);
            }
            while (idx < e) {
                final byte ec = buf[idx];
                if (ec < '0' || ec > '9') {
                    return parseFloatFallback(buf, trimmedStart, e);
                }
                if (explicitExp > MAX_EXACT_POW10 * RADIX_TEN) {
                    return parseFloatFallback(buf, trimmedStart, e);
                }
                explicitExp = explicitExp * RADIX_TEN + (ec - '0');
                idx++;
            }
            if (expNeg) {
                explicitExp = -explicitExp;
            }
        }

        final float fastValue = tryConvertExactFloat(negative, mantissa, explicitExp - fracDigits);
        return Float.isNaN(fastValue) ? parseFloatFallback(buf, trimmedStart, e) : fastValue;
    }

    /**
     * Parses a float slice via {@link Float#parseFloat(String)}.
     *
     * @param buf source bytes
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return parsed float value
     */
    public static float parseFloatFallback(final byte[] buf, final int start, final int end) {
        return Float.parseFloat(new String(buf, start, end - start, StandardCharsets.US_ASCII));
    }

    /**
     * Parses a signed base-10 integer slice from ASCII bytes.
     *
     * @param data source bytes
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return parsed integer value
     */
    public static int parseIntBytes(final byte[] data, final int start, final int end) {
        if (start >= end) {
            return Integer.parseInt("");
        }
        int idx = start;
        boolean negative = false;
        final byte first = data[idx];
        if (first == '-') {
            negative = true;
            idx++;
        } else if (first == '+') {
            idx++;
        }
        final int digitCount = end - idx;
        if (digitCount <= 0 || digitCount > MAX_SAFE_FAST_INT_DIGITS) {
            return Integer.parseInt(new String(data, start, end - start, StandardCharsets.US_ASCII));
        }
        int accum = 0;
        while (idx < end) {
            final byte ch = data[idx++];
            if (ch < '0' || ch > '9') {
                return Integer.parseInt(new String(data, start, end - start, StandardCharsets.US_ASCII));
            }
            accum = accum * RADIX_TEN + (ch - '0');
        }
        return negative ? -accum : accum;
    }

    /**
     * Parses a canonical 36-character ASCII UUID without intermediate substring allocations,
     * falling back to {@link UUID#fromString(String)} for non-canonical formats.
     *
     * @param raw raw UUID string
     * @return parsed UUID
     */
    public static UUID parseUuidFast(final String raw) {
        if (raw.length() == UUID_CANONICAL_LENGTH
                && raw.charAt(UUID_DASH_0) == '-'
                && raw.charAt(UUID_DASH_1) == '-'
                && raw.charAt(UUID_DASH_2) == '-'
                && raw.charAt(UUID_DASH_3) == '-') {
            final long seg0 = parseHexSegment(raw, UUID_SEG_0_START, UUID_SEG_0_LEN);
            final long seg1 = parseHexSegment(raw, UUID_SEG_1_START, UUID_SEG_1_LEN);
            final long seg2 = parseHexSegment(raw, UUID_SEG_2_START, UUID_SEG_2_LEN);
            final long seg3 = parseHexSegment(raw, UUID_SEG_3_START, UUID_SEG_3_LEN);
            final long seg4 = parseHexSegment(raw, UUID_SEG_4_START, UUID_SEG_4_LEN);
            if ((seg0 | seg1 | seg2 | seg3 | seg4) >= 0L) {
                final long msb = (seg0 << UUID_SHIFT_32) | (seg1 << UUID_SHIFT_16) | seg2;
                final long lsb = (seg3 << UUID_SHIFT_48) | seg4;
                return new UUID(msb, lsb);
            }
        }
        return UUID.fromString(raw);
    }

    private static long parseHexSegment(final String raw, final int start, final int count) {
        long value = 0L;
        for (int i = 0; i < count; i++) {
            final char c = raw.charAt(start + i);
            if (c >= HEX_TABLE_SIZE) {
                return HEX_INVALID;
            }
            final int nibble = HEX_NIBBLE_TABLE[c];
            if (nibble < 0) {
                return HEX_INVALID;
            }
            value = (value << HEX_NIBBLE_BITS) | nibble;
        }
        return value;
    }

    private static byte[] buildHexNibbleTable() {
        final byte[] table = new byte[HEX_TABLE_SIZE];
        Arrays.fill(table, HEX_INVALID);
        for (int c = '0'; c <= '9'; c++) {
            table[c] = (byte) (c - '0');
        }
        for (int c = 'a'; c <= 'f'; c++) {
            table[c] = (byte) (c - 'a' + RADIX_TEN);
        }
        for (int c = 'A'; c <= 'F'; c++) {
            table[c] = (byte) (c - 'A' + RADIX_TEN);
        }
        return table;
    }

    private static double[] buildPow10Table() {
        final double[] table = new double[MAX_EXACT_POW10 + 1];
        double current = 1.0d;
        for (int i = 0; i < table.length; i++) {
            table[i] = current;
            current *= RADIX_TEN;
        }
        return table;
    }
}
