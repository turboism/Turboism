package dev.turboism.adapter.cubism.command.export;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/** Package-private variable-width GIF89a LZW encoder and 255-byte sub-block bit writer. */
final class Gif89aLzwEncoder {

    private static final int MAX_LZW_BITS = 12;
    private static final int MAX_LZW_TABLE_SIZE = 1 << MAX_LZW_BITS;
    private static final int LZW_HASH_SIZE = 5003;

    private Gif89aLzwEncoder() {}

    static void writeLzwData(final OutputStream out, final byte[] pixels, final int minCodeSize) throws IOException {
        out.write(minCodeSize & 0xFF);
        final int clearCode = 1 << minCodeSize;
        final int eoiCode = clearCode + 1;
        int nextCode = eoiCode + 1;
        int codeSize = minCodeSize + 1;
        int maxCodeForSize = (1 << codeSize) - 1;

        final int[] hashKeys = new int[LZW_HASH_SIZE];
        final int[] hashCodes = new int[LZW_HASH_SIZE];
        Arrays.fill(hashKeys, -1);

        final BitSubBlockWriter bitWriter = new BitSubBlockWriter(out);
        bitWriter.writeCode(clearCode, codeSize);

        if (pixels.length == 0) {
            bitWriter.writeCode(eoiCode, codeSize);
            bitWriter.finish();
            return;
        }

        int prefix = pixels[0] & 0xFF;
        for (int i = 1; i < pixels.length; i++) {
            final int suffix = pixels[i] & 0xFF;
            final int key = (prefix << 8) | suffix;
            int slot = (key * 31) % LZW_HASH_SIZE;
            if (slot < 0) {
                slot += LZW_HASH_SIZE;
            }
            int foundCode = -1;
            while (hashKeys[slot] != -1) {
                if (hashKeys[slot] == key) {
                    foundCode = hashCodes[slot];
                    break;
                }
                slot++;
                if (slot == LZW_HASH_SIZE) {
                    slot = 0;
                }
            }
            if (foundCode >= 0) {
                prefix = foundCode;
            } else {
                bitWriter.writeCode(prefix, codeSize);
                if (nextCode < MAX_LZW_TABLE_SIZE) {
                    hashKeys[slot] = key;
                    hashCodes[slot] = nextCode;
                    if (nextCode > maxCodeForSize && codeSize < MAX_LZW_BITS) {
                        codeSize++;
                        maxCodeForSize = (1 << codeSize) - 1;
                    }
                    nextCode++;
                } else {
                    bitWriter.writeCode(clearCode, codeSize);
                    Arrays.fill(hashKeys, -1);
                    nextCode = eoiCode + 1;
                    codeSize = minCodeSize + 1;
                    maxCodeForSize = (1 << codeSize) - 1;
                }
                prefix = suffix;
            }
        }
        bitWriter.writeCode(prefix, codeSize);
        bitWriter.writeCode(eoiCode, codeSize);
        bitWriter.finish();
    }

    private static final class BitSubBlockWriter {
        private final OutputStream out;
        private final byte[] block = new byte[255];
        private int blockPos;
        private int bitBuffer;
        private int bitCount;

        BitSubBlockWriter(final OutputStream out) {
            this.out = out;
        }

        void writeCode(final int code, final int codeSize) throws IOException {
            bitBuffer |= (code << bitCount);
            bitCount += codeSize;
            while (bitCount >= 8) {
                block[blockPos++] = (byte) (bitBuffer & 0xFF);
                bitBuffer >>>= 8;
                bitCount -= 8;
                if (blockPos == 255) {
                    flushBlock();
                }
            }
        }

        void finish() throws IOException {
            if (bitCount > 0) {
                block[blockPos++] = (byte) (bitBuffer & 0xFF);
                bitBuffer = 0;
                bitCount = 0;
            }
            if (blockPos > 0) {
                flushBlock();
            }
            out.write(0x00); // Block terminator
        }

        private void flushBlock() throws IOException {
            out.write(blockPos);
            out.write(block, 0, blockPos);
            blockPos = 0;
        }
    }
}
