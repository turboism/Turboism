package dev.turboism.core.io.png;

import java.util.zip.CRC32;

/**
 * RFC 1950 Adler-32 and zlib GF(2) CRC-32 combination helpers for parallel PNG strip assembly.
 */
final class PngChecksumCombiner {

    private static final long ADLER_BASE = 65_521L;
    private static final long ADLER_INITIAL = 1L;
    private static final long ADLER_LOW_MASK = 0xFFFFL;
    private static final int ADLER_HIGH_SHIFT = 16;
    private static final int GF2_DIM = Integer.SIZE;
    private static final long CRC32_POLYNOMIAL = 0xEDB88320L;
    private static final int CRC32_SCAFFOLD_BITS = 2;
    private static final long[] CRC32_FOUR_ZERO_BITS = squarings(createOneZeroBitOperator(), CRC32_SCAFFOLD_BITS);
    private static final ThreadLocal<Crc32CombineScratch> CRC32_COMBINE_SCRATCH =
            ThreadLocal.withInitial(Crc32CombineScratch::new);

    private PngChecksumCombiner() {}

    static long crc32Of(final byte[]... parts) {
        final CRC32 crc = new CRC32();
        for (final byte[] part : parts) {
            crc.update(part);
        }
        return crc.getValue();
    }

    /**
     * Combines two adjacent Adler-32 checksums using RFC 1950 modular arithmetic.
     */
    static long adler32Combine(final long adler1, final long adler2, final long len2) {
        final long rem = len2 % ADLER_BASE;
        long sum1 = adler1 & ADLER_LOW_MASK;
        long sum2 = (rem * sum1) % ADLER_BASE;
        sum1 += (adler2 & ADLER_LOW_MASK) + ADLER_BASE - ADLER_INITIAL;
        sum2 += ((adler1 >>> ADLER_HIGH_SHIFT) & ADLER_LOW_MASK)
                + ((adler2 >>> ADLER_HIGH_SHIFT) & ADLER_LOW_MASK)
                + ADLER_BASE
                - rem;
        if (sum1 >= ADLER_BASE) {
            sum1 -= ADLER_BASE;
        }
        if (sum1 >= ADLER_BASE) {
            sum1 -= ADLER_BASE;
        }
        if (sum2 >= (ADLER_BASE << 1)) {
            sum2 -= (ADLER_BASE << 1);
        }
        if (sum2 >= ADLER_BASE) {
            sum2 -= ADLER_BASE;
        }
        return sum1 | (sum2 << ADLER_HIGH_SHIFT);
    }

    /**
     * Extends a running CRC-32 with {@code len2} bytes whose standalone CRC-32 is {@code crc2}.
     *
     * <p>Implements the reflected GF(2) operator walk that zlib's {@code crc32_combine} documents,
     * so parallel strip checksums concatenate into the checksum of the concatenated bytes. Both
     * inputs and the result use the finalized (post-inversion) CRC-32 form that
     * {@link CRC32#getValue()} reports.</p>
     *
     * @param crc1 finalized CRC-32 of the prefix
     * @param crc2 finalized CRC-32 of the appended bytes
     * @param len2 appended byte count; zero returns {@code crc1} unchanged
     * @return finalized CRC-32 of prefix and appended bytes
     */
    static long crc32Combine(final long crc1, final long crc2, final long len2) {
        if (len2 <= 0L) {
            return crc1;
        }
        final Crc32CombineScratch scratch = CRC32_COMBINE_SCRATCH.get();
        final long[] odd = scratch.odd;
        final long[] even = scratch.even;
        System.arraycopy(CRC32_FOUR_ZERO_BITS, 0, odd, 0, GF2_DIM);

        long crc = crc1;
        long remaining = len2;
        do {
            gf2MatrixSquare(even, odd);
            if ((remaining & 1L) != 0L) {
                crc = gf2MatrixTimes(even, crc);
            }
            remaining >>>= 1;
            if (remaining == 0L) {
                break;
            }
            gf2MatrixSquare(odd, even);
            if ((remaining & 1L) != 0L) {
                crc = gf2MatrixTimes(odd, crc);
            }
            remaining >>>= 1;
        } while (remaining != 0L);
        return crc ^ crc2;
    }

    /**
     * Rolls the per-strip checksums into the checksums of the concatenated IDAT payload.
     */
    static StripChecksums combineStrips(final PngStripCompressor.CompressedStrip[] strips) {
        int idatLength = PngChunkWriter.ZLIB_HEADER_LENGTH + PngChunkWriter.ADLER32_LENGTH;
        long adler = ADLER_INITIAL;
        long crc = PngChunkWriter.IDAT_ZLIB_PREFIX_CRC32;
        for (final PngStripCompressor.CompressedStrip strip : strips) {
            idatLength += strip.length;
            adler = adler32Combine(adler, strip.adler32, strip.uncompressedLength);
            crc = crc32Combine(crc, strip.crc32, strip.length);
        }
        return new StripChecksums(idatLength, adler, crc);
    }

    private static long[] createOneZeroBitOperator() {
        final long[] operator = new long[GF2_DIM];
        operator[0] = CRC32_POLYNOMIAL;
        long row = 1L;
        for (int index = 1; index < GF2_DIM; index++) {
            operator[index] = row;
            row <<= 1;
        }
        return operator;
    }

    private static long gf2MatrixTimes(final long[] matrix, long vector) {
        long sum = 0L;
        int row = 0;
        while (vector != 0L) {
            if ((vector & 1L) != 0L) {
                sum ^= matrix[row];
            }
            vector >>>= 1;
            row++;
        }
        return sum;
    }

    private static void gf2MatrixSquare(final long[] square, final long[] matrix) {
        for (int row = 0; row < GF2_DIM; row++) {
            square[row] = gf2MatrixTimes(matrix, matrix[row]);
        }
    }

    private static long[] squarings(final long[] operator, final int count) {
        final long[] result = new long[GF2_DIM];
        final long[] next = new long[GF2_DIM];
        System.arraycopy(operator, 0, result, 0, GF2_DIM);
        for (int step = 0; step < count; step++) {
            gf2MatrixSquare(next, result);
            System.arraycopy(next, 0, result, 0, GF2_DIM);
        }
        return result;
    }

    private static final class Crc32CombineScratch {
        final long[] odd = new long[GF2_DIM];
        final long[] even = new long[GF2_DIM];
    }

    record StripChecksums(int idatLength, long adler32, long crc32) {}
}
