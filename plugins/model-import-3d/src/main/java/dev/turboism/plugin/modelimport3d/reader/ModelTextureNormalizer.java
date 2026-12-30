package dev.turboism.plugin.modelimport3d.reader;

import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Bounded opaque PNG/JPEG to plain RGB PNG. Keeps decoded size; never resizes. */
public final class ModelTextureNormalizer {
    private static final int MIN_IMAGE_BYTES = 8;
    private static final int BYTES_PER_PIXEL = 4;
    private static final int OPAQUE_ALPHA = 255;
    private static final int ALPHA_SHIFT = 24;

    private ModelTextureNormalizer() {}

    /**
     * Returns or handles png.
     *
     * @param input the input
     * @return the png result
     * @throws IOException if decoding or re-encoding the texture image fails
     */
    public static byte[] png(byte[] input) throws IOException {
        if (input == null || input.length < MIN_IMAGE_BYTES || input.length > AuthorizedImageContent.MAX_PNG_BYTES)
            throw new IllegalArgumentException("Texture file size exceeds limit.");
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IllegalArgumentException("Texture must be PNG or JPEG.");
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png")
                        && !format.equalsIgnoreCase("jpeg")
                        && !format.equalsIgnoreCase("jpg"))
                    throw new IllegalArgumentException("Texture must be PNG or JPEG.");
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0
                        || h <= 0
                        || (w & (w - 1)) != 0
                        || (h & (h - 1)) != 0
                        || (long) w * h > AuthorizedImageContent.MAX_RGBA_BYTES / BYTES_PER_PIXEL)
                    throw new IllegalArgumentException(
                            "Texture dimensions must be powers of two and at most 1,048,576 decoded pixels.");
                var decoded = reader.read(0);
                var rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] dst = ((DataBufferInt) rgb.getRaster().getDataBuffer()).getData();
                decoded.getRGB(0, 0, w, h, dst, 0, w);
                for (int pixel : dst) {
                    if ((pixel >>> ALPHA_SHIFT) != OPAQUE_ALPHA) {
                        throw new IllegalArgumentException("Transparent textures are not supported.");
                    }
                }
                var output = new ByteArrayOutputStream();
                if (!ImageIO.write(rgb, "png", output)) throw new IOException("PNG encoder unavailable");
                byte[] png = output.toByteArray();
                if (png.length > AuthorizedImageContent.MAX_PNG_BYTES)
                    throw new IllegalArgumentException("Normalized PNG exceeds size limit.");
                return png;
            } finally {
                reader.dispose();
            }
        }
    }
}
