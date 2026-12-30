package dev.turboism.plugin.modelimport3d.planner;

import dev.turboism.plugin.modelimport3d.model.EmbeddedBaseColorTexture;
import dev.turboism.plugin.modelimport3d.reader.GlbSurfaceReader;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.imageio.ImageIO;

/** Opaque GLB base color and bounded source PNG to sRGB PNG. No lighting or document access. */
public final class SurfaceBaseColorPlan {
    private SurfaceBaseColorPlan() {}

    /** Appearance for 3D model import. */
    public enum Appearance {
        /** Source material option. */
        SOURCE_MATERIAL,
        /** Face colors option. */
        FACE_COLORS
    }

    /** Face palette value. */
    public static final List<Integer> FACE_PALETTE =
            List.of(0xffdc3232, 0xff32c850, 0xff325adc, 0xffdcb432, 0xffbe3cc8, 0xff32c8c8);

    /** Material for 3D model import. */
    public static final class Material {
        private final int argb;
        private final byte[] png;
        private final boolean textured;

        private Material(int argb, byte[] png) {
            this(argb, png, false);
        }

        private Material(int argb, byte[] png, boolean textured) {
            this.argb = argb;
            this.png = png.clone();
            this.textured = textured;
        }

        /**
         * Returns or handles textured.
         *
         * @return the textured result
         */
        public boolean textured() {
            return textured;
        }

        /**
         * Returns or handles argb.
         *
         * @return the argb result
         */
        public int argb() {
            return argb;
        }

        /**
         * Returns or handles png.
         *
         * @return the png result
         */
        public byte[] png() {
            return png.clone();
        }

        /**
         * Returns or handles width.
         *
         * @return the width result
         */
        public int width() {
            return java.nio.ByteBuffer.wrap(png).getInt(16);
        }

        /**
         * Returns or handles height.
         *
         * @return the height result
         */
        public int height() {
            return java.nio.ByteBuffer.wrap(png).getInt(20);
        }

        /**
         * Returns or handles new grant.
         *
         * @return the new grant result
         */
        public AuthorizedImageContent newGrant() {
            return AuthorizedImageContent.ofDimensions(
                    png, "GLB base color " + Integer.toHexString(argb), width(), height());
        }
    }

    /** PatchMaterial for 3D model import. */
    public record PatchMaterial(
            SurfacePatchPlan.Patch source, int surfaceIndex, int sourceMaterial, Material material) {}

    /** Plan for 3D model import. */
    public record Plan(List<PatchMaterial> patches, List<Material> materials) {
        /**
         * Creates a new {@code Plan} instance.
         *
         * @param patches the patches
         * @param materials the materials
         */
        public Plan {
            patches = List.copyOf(patches);
            materials = List.copyOf(materials);
        }
    }

    /**
     * Returns or handles compile.
     *
     * @param surfaces the surfaces
     * @param geometry the geometry
     * @return the compile result
     * @throws IOException if encoding material PNG textures fails
     */
    public static Plan compile(List<GlbSurfaceReader.Surface> surfaces, SurfaceImportPlan.Plan geometry)
            throws IOException {
        return compile(surfaces, geometry, Appearance.SOURCE_MATERIAL);
    }

    /**
     * Returns or handles compile.
     *
     * @param surfaces the surfaces
     * @param geometry the geometry
     * @param appearance the appearance
     * @return the compile result
     * @throws IOException if encoding material PNG textures fails
     */
    public static Plan compile(
            List<GlbSurfaceReader.Surface> surfaces, SurfaceImportPlan.Plan geometry, Appearance appearance)
            throws IOException {
        java.util.Objects.requireNonNull(appearance, "appearance");
        if (surfaces.isEmpty() || geometry.patches().isEmpty())
            throw new IllegalArgumentException("empty material input");
        record MaterialKey(int argb, List<Double> factor, EmbeddedBaseColorTexture texture) {}
        var materials = new LinkedHashMap<MaterialKey, Material>();
        var patches = new ArrayList<PatchMaterial>();
        int index = 0;
        for (int s = 0; s < surfaces.size(); s++) {
            var surface = surfaces.get(s);
            if (appearance == Appearance.SOURCE_MATERIAL
                    && surface.texture() != null
                    && (surface.texture().width() != 256 || surface.texture().height() != 128))
                throw new IllegalArgumentException("large source textures require the source Warp image mapping");
            for (var patch : SurfacePatchPlan.plan(surface)) {
                if (index >= geometry.patches().size()
                        || geometry.patches().get(index).surfaceIndex() != s
                        || !geometry.patches().get(index).source().equals(patch)) {
                    throw new IllegalArgumentException("material source differs from geometry plan");
                }
                int argb = appearance == Appearance.SOURCE_MATERIAL
                        ? argb(surface.baseColor())
                        : FACE_PALETTE.get(index % FACE_PALETTE.size());
                var texture = appearance == Appearance.SOURCE_MATERIAL ? surface.texture() : null;
                // Keep texture source identities and exact linear factors in the key:
                // rounded solid-color bytes cannot identify a textured material.
                var key = new MaterialKey(argb, texture == null ? List.of() : surface.baseColor(), texture);
                var material = materials.get(key);
                if (material == null) {
                    material = new Material(
                            argb,
                            texture == null ? png(argb) : texturedPng(texture, surface.baseColor()),
                            texture != null);
                    materials.put(key, material);
                }
                patches.add(new PatchMaterial(patch, s, surface.material(), material));
                index++;
            }
        }
        if (index != geometry.patches().size()) throw new IllegalArgumentException("material patch inventory differs");
        return new Plan(patches, List.copyOf(materials.values()));
    }

    /** MaterialPixels for 3D model import. */
    public record MaterialPixels(int width, int height, int[] pixels) {}

    /**
     * One source material, preserving the existing texture/factor conversion exactly.
     *
     * @param texture the texture
     * @param factor the factor
     * @return the source material result
     * @throws IOException if encoding the material PNG fails
     */
    public static Material sourceMaterial(EmbeddedBaseColorTexture texture, List<Double> factor) throws IOException {
        int color = argb(factor);
        return new Material(
                color, texture == null ? png(color) : encodePng(texturedPixels(texture, factor)), texture != null);
    }

    /**
     * One source material rendered into a packed ARGB array without PNG encoding.
     *
     * @param texture the texture
     * @param factor the factor
     * @return the source material pixels result
     */
    public static MaterialPixels sourceMaterialPixels(EmbeddedBaseColorTexture texture, List<Double> factor) {
        int color = argb(factor);
        return texture == null ? solidPixels(color) : texturedPixels(texture, factor);
    }

    /**
     * Fixed diagnostic colors for visibility probes; never substitutes for a decoded source material.
     *
     * @param argb the argb
     * @return the diagnostic srgb result
     * @throws IOException if encoding the diagnostic PNG fails
     */
    public static Material diagnosticSrgb(int argb) throws IOException {
        if ((argb >>> 24) != 255) throw new IllegalArgumentException("opaque diagnostic color required");
        return new Material(argb, png(argb));
    }

    /**
     * Returns or handles argb.
     *
     * @param linear the linear
     * @return the argb result
     */
    public static int argb(List<Double> linear) {
        if (linear.size() != 4
                || linear.stream().anyMatch(v -> v == null || !Double.isFinite(v) || v < 0 || v > 1)
                || linear.get(3) != 1d)
            throw new IllegalArgumentException("only finite opaque base colors are supported");
        return 0xff000000 | channel(linear.get(0)) << 16 | channel(linear.get(1)) << 8 | channel(linear.get(2));
    }

    private static int channel(double linear) {
        double srgb = linear <= .0032568 ? 12.92 * linear : 1.055 * Math.pow(linear, 1 / 2.4) - .055;
        return (int) Math.round(255 * srgb);
    }

    private static int[] buildChannelLut(double factorChannel) {
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            double srgb = v / 255d;
            double linear = srgb <= .04045 ? srgb / 12.92 : Math.pow((srgb + .055) / 1.055, 2.4);
            lut[v] = channel(linear * factorChannel);
        }
        return lut;
    }

    private static MaterialPixels texturedPixels(EmbeddedBaseColorTexture texture, List<Double> factor) {
        int width = 1, height = 1;
        while (width < texture.width() + 2) width *= 2;
        while (height < texture.height() + 2) height *= 2;
        // A full-budget source image remains unpadded and uses native CLAMP.
        // No source pixel is resized, dropped or shifted without matching UVs.
        int border = 1;
        if ((long) width * height > AuthorizedImageContent.MAX_RGBA_BYTES / 4L) {
            width = texture.width();
            height = texture.height();
            border = 0;
        }
        int srcWidth = texture.width(), srcHeight = texture.height();
        int[] redLut = buildChannelLut(factor.get(0));
        int[] greenLut = buildChannelLut(factor.get(1));
        int[] blueLut = buildChannelLut(factor.get(2));
        int[] pixels = new int[width * height];
        // Pad within budget, otherwise retain the complete clamp-sampled image.
        // Fill added pixels by edge replication; never resample source texels.
        for (int y = 0; y < height; y++) {
            int sy = Math.max(0, Math.min(srcHeight - 1, y - border));
            int srcRow = sy * srcWidth;
            int dstRow = y * width;
            for (int x = 0; x < width; x++) {
                int sx = Math.max(0, Math.min(srcWidth - 1, x - border));
                int source = texture.pixelAt(srcRow + sx);
                pixels[dstRow + x] = 0xff000000
                        | (redLut[(source >>> 16) & 255] << 16)
                        | (greenLut[(source >>> 8) & 255] << 8)
                        | blueLut[source & 255];
            }
        }
        return new MaterialPixels(width, height, pixels);
    }

    private static MaterialPixels solidPixels(int argb) {
        int width = AuthorizedImageContent.REQUIRED_WIDTH, height = AuthorizedImageContent.REQUIRED_HEIGHT;
        int[] pixels = new int[width * height];
        java.util.Arrays.fill(pixels, argb);
        return new MaterialPixels(width, height, pixels);
    }

    private static byte[] texturedPng(EmbeddedBaseColorTexture texture, List<Double> factor) throws IOException {
        return encodePng(texturedPixels(texture, factor));
    }

    private static byte[] png(int argb) throws IOException {
        return encodePng(solidPixels(argb));
    }

    private static byte[] encodePng(MaterialPixels material) throws IOException {
        var image = new BufferedImage(material.width(), material.height(), BufferedImage.TYPE_INT_ARGB);
        try {
            image.setRGB(0, 0, material.width(), material.height(), material.pixels(), 0, material.width());
            var bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", bytes)) throw new IOException("PNG encoder unavailable");
            return bytes.toByteArray();
        } finally {
            image.flush();
        }
    }
}
