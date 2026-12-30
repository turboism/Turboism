package dev.turboism.plugin.modelimport3d.scene;

import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.asList;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.checkCancelled;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getBoolean;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getFloat;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getInt;
import static dev.turboism.plugin.modelimport3d.scene.GlbBufferCodec.getString;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Embedded image decoding and glTF PBR material parsing for {@link GlbViewerLoader}. */
final class GlbMaterialTextureLoader {

    private static final int MAX_IMAGE_DIM = 8192;
    private static final long MAX_CUMULATIVE_PIXELS = 67_108_864L; // 64 Mpx

    private GlbMaterialTextureLoader() {}

    static List<ViewerScene.Texture> decodeImages(
            final List<?> imagesJson,
            final List<GlbBufferCodec.BufferView> bufferViews,
            final byte[] binData,
            final BooleanSupplier cancelled) {
        if (imagesJson == null || imagesJson.isEmpty()) {
            return List.of();
        }

        final List<ViewerScene.Texture> textures = new ArrayList<>(imagesJson.size());
        long cumulativePixels = 0;

        for (int i = 0; i < imagesJson.size(); i++) {
            checkCancelled(cancelled);
            final Map<?, ?> imgMap = (Map<?, ?>) imagesJson.get(i);
            if (imgMap.containsKey("uri")) {
                throw new IllegalArgumentException("External URI in image is not permitted: " + imgMap.get("uri"));
            }
            if (!imgMap.containsKey("bufferView")) {
                throw new IllegalArgumentException("Image " + i + " has no bufferView");
            }

            final int bvIdx = ((Number) imgMap.get("bufferView")).intValue();
            if (bvIdx < 0 || bvIdx >= bufferViews.size()) {
                throw new IllegalArgumentException("Image bufferView index out of bounds: " + bvIdx);
            }

            final GlbBufferCodec.BufferView bv = bufferViews.get(bvIdx);
            if (bv.byteOffset() + bv.byteLength() > binData.length) {
                throw new IllegalArgumentException("Image bufferView exceeds binary chunk bounds");
            }

            final ByteArrayInputStream bais = new ByteArrayInputStream(binData, bv.byteOffset(), bv.byteLength());
            try (ImageInputStream iis = ImageIO.createImageInputStream(bais)) {
                if (iis == null) {
                    throw new IllegalArgumentException("Failed to create ImageInputStream for image " + i);
                }
                final Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
                if (!readers.hasNext()) {
                    throw new IllegalArgumentException("Unsupported image format for image " + i);
                }
                final ImageReader reader = readers.next();
                try {
                    final String format = reader.getFormatName().toUpperCase();
                    if (!format.equals("PNG") && !format.equals("JPEG")) {
                        throw new IllegalArgumentException("Only PNG and JPEG images are supported, found: " + format);
                    }
                    reader.setInput(iis, true, true);
                    final int w = reader.getWidth(0);
                    final int h = reader.getHeight(0);
                    if (w <= 0 || h <= 0 || w > MAX_IMAGE_DIM || h > MAX_IMAGE_DIM) {
                        throw new IllegalArgumentException("Image " + i + " dimension exceeds limit: " + w + "x" + h);
                    }

                    final long imagePixels = (long) w * h;
                    if (cumulativePixels + imagePixels > MAX_CUMULATIVE_PIXELS) {
                        throw new IllegalArgumentException("Cumulative decoded pixels exceed budget of "
                                + MAX_CUMULATIVE_PIXELS + ": " + (cumulativePixels + imagePixels));
                    }

                    final BufferedImage img = reader.read(0);
                    if (img == null) {
                        throw new IllegalArgumentException("Failed to decode image " + i);
                    }

                    cumulativePixels += imagePixels;
                    final int[] argb = new int[w * h];
                    img.getRGB(0, 0, w, h, argb, 0, w);
                    textures.add(new ViewerScene.Texture(w, h, argb));
                } finally {
                    reader.dispose();
                }
            } catch (IOException e) {
                throw new IllegalArgumentException("Failed to read image " + i, e);
            }
        }

        return textures;
    }

    static List<ViewerScene.Material> parseMaterials(
            final List<?> materialsJson, final List<?> texturesJson, final int textureCount) {
        if (materialsJson == null || materialsJson.isEmpty()) {
            return List.of();
        }

        final List<ViewerScene.Material> materials = new ArrayList<>(materialsJson.size());
        for (int i = 0; i < materialsJson.size(); i++) {
            final Map<?, ?> mat = (Map<?, ?>) materialsJson.get(i);
            final String name = getString(mat, "name", "material_" + i);

            final float[] baseColorFactor = new float[] {1.0f, 1.0f, 1.0f, 1.0f};
            int baseColorTexture = -1;
            final Map<?, ?> pbr = (Map<?, ?>) mat.get("pbrMetallicRoughness");
            if (pbr != null) {
                final List<?> bcf = asList(pbr.get("baseColorFactor"));
                if (bcf != null && bcf.size() >= 4) {
                    for (int c = 0; c < 4; c++) {
                        baseColorFactor[c] = ((Number) bcf.get(c)).floatValue();
                    }
                }
                if (pbr.containsKey("baseColorTexture") && pbr.get("baseColorTexture") instanceof Map<?, ?> bct) {
                    final int texIdx = getInt(bct, "index", -1);
                    baseColorTexture = mapTextureToImage(texIdx, texturesJson, textureCount);
                }
            }

            int emissiveTexture = -1;
            if (mat.containsKey("emissiveTexture") && mat.get("emissiveTexture") instanceof Map<?, ?> emt) {
                final int texIdx = getInt(emt, "index", -1);
                emissiveTexture = mapTextureToImage(texIdx, texturesJson, textureCount);
            }

            final float[] emissiveFactor = new float[] {0.0f, 0.0f, 0.0f};
            final List<?> emf = asList(mat.get("emissiveFactor"));
            if (emf != null && emf.size() >= 3) {
                for (int c = 0; c < 3; c++) {
                    emissiveFactor[c] = ((Number) emf.get(c)).floatValue();
                }
            }

            boolean unlit = false;
            final Map<?, ?> exts = (Map<?, ?>) mat.get("extensions");
            if (exts != null) {
                if (exts.containsKey("KHR_materials_unlit")) {
                    unlit = true;
                }
                if (exts.containsKey("KHR_materials_emissive_strength")
                        && exts.get("KHR_materials_emissive_strength") instanceof Map<?, ?> ems) {
                    final float strength = getFloat(ems, "emissiveStrength", 1.0f);
                    emissiveFactor[0] *= strength;
                    emissiveFactor[1] *= strength;
                    emissiveFactor[2] *= strength;
                }
            }

            final String alphaMode = getString(mat, "alphaMode", "OPAQUE");
            final float alphaCutoff = getFloat(mat, "alphaCutoff", 0.5f);
            final boolean doubleSided = getBoolean(mat, "doubleSided", false);

            materials.add(new ViewerScene.Material(
                    name,
                    baseColorFactor,
                    baseColorTexture,
                    emissiveTexture,
                    emissiveFactor,
                    alphaMode,
                    alphaCutoff,
                    doubleSided,
                    unlit));
        }

        return materials;
    }

    private static int mapTextureToImage(final int texIdx, final List<?> texturesJson, final int textureCount) {
        if (texIdx < 0 || texturesJson == null || texIdx >= texturesJson.size()) {
            return -1;
        }
        if (texturesJson.get(texIdx) instanceof Map<?, ?> texMap) {
            final int sourceImg = getInt(texMap, "source", -1);
            if (sourceImg >= 0 && sourceImg < textureCount) {
                return sourceImg;
            }
        }
        return -1;
    }
}
