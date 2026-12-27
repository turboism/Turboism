package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Material-local union of all source meshes that can sample a model image. */
final class TextureAtlasAuthoringOutlines {
    private static final long HASH_SEED_A = 0x9E3779B97F4A7C15L;
    private static final long HASH_SEED_B = 0xC2B2AE3D27D4EB4FL;

    private TextureAtlasAuthoringOutlines() {}

    /**
     * Resolves the texture manager's drawable-uses map once per projection so per-image outline
     * reads do not repeat host handler lookups.
     */
    static Map<?, ?> drawableUses(VerifiedMemberResolver resolver, Object manager) {
        try {
            Object handler = resolver.invoke("cubism.editor-model.texture-manager.handler", manager);
            Object uses = resolver.invoke("cubism.texture-atlas.texture-manager-handler.drawable-uses", handler);
            return uses instanceof Map<?, ?> map ? map : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Missing selectors, unsupported drawable kinds and degenerate geometry use full image bounds. */
    static TextureAtlasOutline read(VerifiedMemberResolver resolver, Object manager, Object image) {
        return read(resolver, drawableUses(resolver, manager), image);
    }

    /** Reads one image outline using a pre-resolved {@code drawable-uses} map. */
    static TextureAtlasOutline read(VerifiedMemberResolver resolver, Map<?, ?> drawableUses, Object image) {
        try {
            int width = ((Number) resolver.invoke("cubism.texture-atlas.image.width", image)).intValue();
            int height = ((Number) resolver.invoke("cubism.texture-atlas.image.height", image)).intValue();
            OutlineInputs inputs = inspect(resolver, drawableUses, image, width, height);
            return inputs == null ? null : extract(inputs);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Captures transient geometry inputs and computes a primitive-only fingerprint for one image in
     * a single pass over its referencing ArtMesh sources.
     */
    static OutlineInputs inspect(
            VerifiedMemberResolver resolver, Map<?, ?> drawableUses, Object image, int width, int height) {
        if (drawableUses == null || width <= 0 || height <= 0) return null;
        try {
            Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
            if (!(drawableUses.get(guid) instanceof Iterable<?> sources)) return null;
            Object raw = resolver.invoke("cubism.texture-atlas.image.local-to-canvas", image);
            if (!(raw instanceof AffineTransform transform)) return null;
            double[] matrix = new double[6];
            transform.getMatrix(matrix);
            long m0 = Double.doubleToLongBits(matrix[0]);
            long m1 = Double.doubleToLongBits(matrix[1]);
            long m2 = Double.doubleToLongBits(matrix[2]);
            long m3 = Double.doubleToLongBits(matrix[3]);
            long m4 = Double.doubleToLongBits(matrix[4]);
            long m5 = Double.doubleToLongBits(matrix[5]);

            long hashA = mixA(HASH_SEED_A, width);
            hashA = mixA(hashA, height);
            hashA = mixA(hashA, m0);
            hashA = mixA(hashA, m1);
            hashA = mixA(hashA, m2);
            hashA = mixA(hashA, m3);
            hashA = mixA(hashA, m4);
            hashA = mixA(hashA, m5);

            long hashB = mixB(HASH_SEED_B, height);
            hashB = mixB(hashB, width);
            hashB = mixB(hashB, m5);
            hashB = mixB(hashB, m4);
            hashB = mixB(hashB, m3);
            hashB = mixB(hashB, m2);
            hashB = mixB(hashB, m1);
            hashB = mixB(hashB, m0);

            int sourceCount = 0;
            long totalPositions = 0L;
            long totalIndices = 0L;
            List<MeshData> meshes = new ArrayList<>();
            for (Object source : sources) {
                if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", source)) return null;
                Object positions = resolver.invoke("cubism.editor-model.art-mesh-source.positions", source);
                Object indices = resolver.invoke("cubism.editor-model.art-mesh-source.indices", source);
                if (!(positions instanceof float[] xy)
                        || !(indices instanceof int[] triangles)
                        || xy.length % 2 != 0
                        || triangles.length % 3 != 0) return null;
                sourceCount++;
                totalPositions += xy.length;
                totalIndices += triangles.length;
                hashA = mixA(hashA, sourceCount);
                hashA = mixA(hashA, xy.length);
                hashB = mixB(hashB, sourceCount);
                hashB = mixB(hashB, xy.length);
                for (float value : xy) {
                    int bits = Float.floatToRawIntBits(value);
                    hashA = mixA(hashA, bits);
                    hashB = mixB(hashB, bits);
                }
                hashA = mixA(hashA, triangles.length);
                hashB = mixB(hashB, triangles.length);
                for (int index : triangles) {
                    hashA = mixA(hashA, index);
                    hashB = mixB(hashB, index);
                }
                meshes.add(new MeshData(xy, triangles));
            }
            OutlineFingerprint fingerprint = new OutlineFingerprint(
                    width, height, m0, m1, m2, m3, m4, m5, sourceCount, hashA, hashB, totalPositions, totalIndices);
            return new OutlineInputs(fingerprint, transform, width, height, meshes);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Builds the material-local outline from previously inspected geometry inputs. */
    static TextureAtlasOutline extract(OutlineInputs inputs) {
        try {
            AffineTransform inverse = inputs.transform().createInverse();
            int width = inputs.width();
            int height = inputs.height();
            var shapes = new ArrayList<Shape>();
            double[] src = new double[6];
            double[] dst = new double[6];
            for (MeshData mesh : inputs.meshes()) {
                float[] xy = mesh.positions();
                int[] triangles = mesh.indices();
                for (int i = 0; i < triangles.length; i += 3) {
                    for (int j = 0; j < 3; j++) {
                        int at = Math.multiplyExact(triangles[i + j], 2);
                        if (at < 0 || at + 1 >= xy.length || !Float.isFinite(xy[at]) || !Float.isFinite(xy[at + 1]))
                            return null;
                        src[j * 2] = xy[at];
                        src[j * 2 + 1] = xy[at + 1];
                    }
                    inverse.transform(src, 0, dst, 0, 3);
                    double minX = Math.min(dst[0], Math.min(dst[2], dst[4]));
                    double maxX = Math.max(dst[0], Math.max(dst[2], dst[4]));
                    double minY = Math.min(dst[1], Math.min(dst[3], dst[5]));
                    double maxY = Math.max(dst[1], Math.max(dst[3], dst[5]));
                    if (maxX <= 0.0 || minX >= width || maxY <= 0.0 || minY >= height) continue;
                    Path2D.Double triangle = new Path2D.Double(Path2D.WIND_NON_ZERO, 4);
                    triangle.moveTo(dst[0], dst[1]);
                    triangle.lineTo(dst[2], dst[3]);
                    triangle.lineTo(dst[4], dst[5]);
                    triangle.closePath();
                    shapes.add(triangle);
                }
            }
            // ArtMesh vertices may overhang the PSD layer. Only pixels inside
            // the source bitmap belong to the atlas image being packed.
            Area union = TextureAtlasOutlineExtractor.union(shapes);
            if (union == null || union.isEmpty()) return null;
            union.intersect(new Area(new Rectangle2D.Double(0, 0, width, height)));
            var extraction = TextureAtlasOutlineExtractor.extractFromArea(union);
            return extraction == null ? null : extraction.outline();
        } catch (RuntimeException | NoninvertibleTransformException unavailable) {
            return null;
        }
    }

    private static long mixA(long state, long value) {
        long z = state ^ (value + 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        return z ^ (z >>> 27);
    }

    private static long mixB(long state, long value) {
        long z = (state * 0x94D049BB133111EBL) ^ value;
        z = (z ^ (z >>> 33)) * 0xFF51AFD7ED558CCDL;
        return z ^ (z >>> 33);
    }

    record OutlineFingerprint(
            int width,
            int height,
            long m0,
            long m1,
            long m2,
            long m3,
            long m4,
            long m5,
            int sourceCount,
            long hashA,
            long hashB,
            long totalPositions,
            long totalIndices) {}

    record MeshData(float[] positions, int[] indices) {}

    record OutlineInputs(
            OutlineFingerprint fingerprint, AffineTransform transform, int width, int height, List<MeshData> meshes) {}
}
