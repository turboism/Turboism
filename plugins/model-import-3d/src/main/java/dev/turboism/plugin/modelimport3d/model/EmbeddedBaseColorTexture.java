package dev.turboism.plugin.modelimport3d.model;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Decoded source texels in glTF UV order (top row first), never resized or flipped. */
public final class EmbeddedBaseColorTexture {
    private final int textureIndex;
    private final int imageIndex;
    private final int width;
    private final int height;
    private final int[] pixels;
    private final int hashCode;

    /**
     * Creates a new {@code EmbeddedBaseColorTexture} instance from boxed ARGB pixels.
     *
     * @param textureIndex the texture index
     * @param imageIndex the image index
     * @param width the width
     * @param height the height
     * @param pixels the pixels
     */
    public EmbeddedBaseColorTexture(int textureIndex, int imageIndex, int width, int height, List<Integer> pixels) {
        this(textureIndex, imageIndex, width, height, toIntArray(pixels), true);
    }

    /**
     * Creates a new {@code EmbeddedBaseColorTexture} instance from primitive ARGB pixels.
     *
     * @param textureIndex the texture index
     * @param imageIndex the image index
     * @param width the width
     * @param height the height
     * @param pixels the pixels
     */
    public EmbeddedBaseColorTexture(int textureIndex, int imageIndex, int width, int height, int[] pixels) {
        this(
                textureIndex,
                imageIndex,
                width,
                height,
                Objects.requireNonNull(pixels, "pixels").clone(),
                true);
    }

    private EmbeddedBaseColorTexture(
            int textureIndex, int imageIndex, int width, int height, int[] ownedPixels, boolean trusted) {
        if (textureIndex < 0
                || imageIndex < 0
                || width <= 0
                || height <= 0
                || (width & (width - 1)) != 0
                || (height & (height - 1)) != 0
                || (long) width * height > AuthorizedImageContent.MAX_RGBA_BYTES / 4L
                || ownedPixels.length != (long) width * height
                || !allOpaque(ownedPixels)) {
            throw new IllegalArgumentException(
                    "opaque power-of-two base-color textures within the RGBA budget required");
        }
        this.textureIndex = textureIndex;
        this.imageIndex = imageIndex;
        this.width = width;
        this.height = height;
        this.pixels = ownedPixels;
        int h = textureIndex;
        h = 31 * h + imageIndex;
        h = 31 * h + width;
        h = 31 * h + height;
        h = 31 * h + Arrays.hashCode(ownedPixels);
        this.hashCode = h;
    }

    private static int[] toIntArray(List<Integer> pixels) {
        Objects.requireNonNull(pixels, "pixels");
        int size = pixels.size();
        int[] copy = new int[size];
        for (int i = 0; i < size; i++) {
            copy[i] = pixels.get(i);
        }
        return copy;
    }

    private static boolean allOpaque(int[] pixels) {
        for (int p : pixels) {
            if ((p >>> 24) != 255) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the texture index.
     *
     * @return the texture index
     */
    public int textureIndex() {
        return textureIndex;
    }

    /**
     * Returns the image index.
     *
     * @return the image index
     */
    public int imageIndex() {
        return imageIndex;
    }

    /**
     * Returns the texture width in pixels.
     *
     * @return the texture width
     */
    public int width() {
        return width;
    }

    /**
     * Returns the texture height in pixels.
     *
     * @return the texture height
     */
    public int height() {
        return height;
    }

    /**
     * Returns an unmodifiable list view of the decoded ARGB pixels.
     *
     * @return an unmodifiable view of the pixels
     */
    public List<Integer> pixels() {
        return new PixelList(pixels);
    }

    /**
     * Returns the packed ARGB pixel at the given linear index without boxing.
     *
     * @param index the zero-based pixel index in row-major order
     * @return the packed ARGB pixel
     */
    public int pixelAt(int index) {
        return pixels[index];
    }

    /**
     * Returns a defensive copy of the packed ARGB pixel array.
     *
     * @return a copy of the decoded ARGB pixels
     */
    public int[] copyPixels() {
        return pixels.clone();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof EmbeddedBaseColorTexture other)) {
            return false;
        }
        return hashCode == other.hashCode
                && textureIndex == other.textureIndex
                && imageIndex == other.imageIndex
                && width == other.width
                && height == other.height
                && Arrays.equals(pixels, other.pixels);
    }

    @Override
    public int hashCode() {
        return hashCode;
    }

    @Override
    public String toString() {
        return "EmbeddedBaseColorTexture[textureIndex="
                + textureIndex
                + ", imageIndex="
                + imageIndex
                + ", width="
                + width
                + ", height="
                + height
                + ", pixelCount="
                + pixels.length
                + "]";
    }

    /**
     * Returns or handles decode.
     *
     * @param texture the texture
     * @param image the image
     * @param png the png
     * @return the decode result
     */
    public static EmbeddedBaseColorTexture decode(int texture, int image, byte[] png) {
        // Validate dimensions before invoking a decoder. PNG chunks are bounded
        // and CRC-checked; unsupported profiles/animation are never ignored.
        require(png != null && png.length >= 33, "PNG header bounds");
        var headerBytes = ByteBuffer.wrap(png);
        AuthorizedImageContent.ofDimensions(
                png, "embedded GLB source texture", headerBytes.getInt(16), headerBytes.getInt(20));
        ByteBuffer b = ByteBuffer.wrap(png);
        b.position(8);
        boolean header = false, end = false, idat = false;
        while (b.remaining() >= 12 && !end) {
            int length = b.getInt(), start = b.position(), type = b.getInt();
            require(length >= 0 && length <= b.remaining() - 4, "PNG chunk bounds");
            CRC32 crc = new CRC32();
            crc.update(png, start, length + 4);
            require((int) crc.getValue() == b.getInt(start + 4 + length), "PNG CRC");
            if (!header) {
                require(type == 0x49484452 && length == 13, "PNG IHDR");
                header = true;
                require(
                        (png[start + 12] & 255) == 8
                                && ((png[start + 13] & 255) == 2 || (png[start + 13] & 255) == 6)
                                && png[start + 14] == 0
                                && png[start + 15] == 0
                                && png[start + 16] == 0,
                        "PNG requires 8-bit RGB/RGBA, standard compression/filter and no interlace");
            } else if (type == 0x49444154) idat = true;
            else if (type == 0x49454e44) {
                require(length == 0 && idat, "PNG IEND");
                end = true;
            } else if (type == 0x73524742)
                require(!idat && length == 1 && (png[start + 4] & 255) <= 3, "PNG sRGB chunk");
            else throw new IllegalArgumentException("unsupported PNG chunk; pre-bake as plain sRGB PNG");
            b.position(start + length + 8);
        }
        require(header && idat && end && !b.hasRemaining(), "incomplete/trailing PNG data");
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(png))) {
            var readers = ImageIO.getImageReadersByFormatName("png");
            require(readers.hasNext(), "PNG reader unavailable");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                var decoded = reader.read(0);
                require(decoded != null, "PNG decode");
                int w = decoded.getWidth(), h = decoded.getHeight();
                require(w > 0 && h > 0 && (long) w * h <= AuthorizedImageContent.MAX_RGBA_BYTES / 4L, "PNG dimensions");
                int[] pixels = new int[w * h];
                decoded.getRGB(0, 0, w, h, pixels, 0, w);
                return new EmbeddedBaseColorTexture(texture, image, w, h, pixels, true);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("invalid embedded PNG", e);
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    private static final class PixelList extends AbstractList<Integer> implements RandomAccess {
        private final int[] pixels;

        private PixelList(int[] pixels) {
            this.pixels = pixels;
        }

        @Override
        public Integer get(int index) {
            return pixels[index];
        }

        @Override
        public int size() {
            return pixels.length;
        }
    }
}
