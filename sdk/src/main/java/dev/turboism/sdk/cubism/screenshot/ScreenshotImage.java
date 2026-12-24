package dev.turboism.sdk.cubism.screenshot;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Decodable PNG preview image with its pixel dimensions.
 *
 * @param width the width
 * @param height the height
 * @param png the PNG
 */
@CubismEditor
public record ScreenshotImage(int width, int height, byte[] png) {
    private static final int MAX_PNG_BYTES = 1024 * 1024;
    private static final int MIN_PNG_BYTES = 33;
    private static final int IHDR_LENGTH = 13;
    private static final int CHUNK_IHDR = 0x49484452;
    private static final int CHUNK_IDAT = 0x49444154;
    private static final int CHUNK_IEND = 0x49454E44;
    private static final int IEND_CRC32 = 0xAE426082;
    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final int[] CRC32_TABLE = buildCrc32Table();

    /**
     * Creates a new {@code ScreenshotImage} instance.
     *
     * @param width the width
     * @param height the height
     * @param png the PNG
     */
    public ScreenshotImage {
        png = Objects.requireNonNull(png, "png").clone();
        if (png.length == 0 || png.length > MAX_PNG_BYTES) {
            throw new IllegalArgumentException("png must contain between 1 and 1048576 bytes");
        }
        if (!startsWithPngSignature(png)) {
            throw new IllegalArgumentException("png must start with the PNG signature");
        }
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("width and height must be positive");
        }
        if (!isValidPngWithDimensions(png, width, height)) {
            throw new IllegalArgumentException("png must be a readable PNG matching width and height");
        }
    }

    /**
     * Returns a defensive copy of the PNG screenshot bytes.
     *
     * @return the PNG byte array
     */
    @Override
    public byte[] png() {
        return png.clone();
    }

    private static boolean startsWithPngSignature(final byte[] value) {
        if (value.length < PNG_SIGNATURE.length) return false;
        for (int index = 0; index < PNG_SIGNATURE.length; index++) {
            if (value[index] != PNG_SIGNATURE[index]) return false;
        }
        return true;
    }

    private static boolean isValidPngWithDimensions(
            final byte[] value, final int expectedWidth, final int expectedHeight) {
        if (value.length < MIN_PNG_BYTES) return false;
        if (readInt(value, 8) != IHDR_LENGTH || readInt(value, 12) != CHUNK_IHDR) {
            return false;
        }
        final int ihdrWidth = readInt(value, 16);
        final int ihdrHeight = readInt(value, 20);
        if (ihdrWidth != expectedWidth || ihdrHeight != expectedHeight) {
            return false;
        }
        final int bitDepth = value[24] & 0xFF;
        final int colorType = value[25] & 0xFF;
        final int compression = value[26] & 0xFF;
        final int filter = value[27] & 0xFF;
        final int interlace = value[28] & 0xFF;
        if (!isValidColorAndBitDepth(colorType, bitDepth)
                || compression != 0
                || filter != 0
                || (interlace != 0 && interlace != 1)) {
            return false;
        }
        if (readInt(value, 29) != crc32(value, 12, 17)) {
            return false;
        }
        boolean sawIdat = false;
        boolean sawIend = false;
        int offset = MIN_PNG_BYTES;
        while (offset < value.length) {
            if (value.length - offset < 12) {
                return false;
            }
            final int chunkLength = readInt(value, offset);
            if (chunkLength < 0 || chunkLength > value.length - offset - 12) {
                return false;
            }
            final int chunkType = readInt(value, offset + 4);
            if (chunkType == CHUNK_IDAT) {
                sawIdat = true;
            } else if (chunkType == CHUNK_IEND) {
                if (chunkLength != 0 || readInt(value, offset + 8) != IEND_CRC32) {
                    return false;
                }
                sawIend = true;
                break;
            }
            offset += 12 + chunkLength;
        }
        return sawIdat && sawIend;
    }

    private static boolean isValidColorAndBitDepth(final int colorType, final int bitDepth) {
        return switch (colorType) {
            case 0 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
            case 2, 4, 6 -> bitDepth == 8 || bitDepth == 16;
            case 3 -> bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
            default -> false;
        };
    }

    private static int readInt(final byte[] bytes, final int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private static int crc32(final byte[] bytes, final int offset, final int length) {
        int crc = 0xFFFFFFFF;
        final int end = offset + length;
        for (int index = offset; index < end; index++) {
            crc = CRC32_TABLE[(crc ^ bytes[index]) & 0xFF] ^ (crc >>> 8);
        }
        return crc ^ 0xFFFFFFFF;
    }

    private static int[] buildCrc32Table() {
        final int[] table = new int[256];
        for (int n = 0; n < 256; n++) {
            int c = n;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
            }
            table[n] = c;
        }
        return table;
    }
}
