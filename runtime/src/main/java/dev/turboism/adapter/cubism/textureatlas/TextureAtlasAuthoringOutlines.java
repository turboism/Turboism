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
import java.util.Map;

/** Material-local union of all source meshes that can sample a model image. */
final class TextureAtlasAuthoringOutlines {
    private TextureAtlasAuthoringOutlines() {}

    /** Missing selectors, unsupported drawable kinds and degenerate geometry use full image bounds. */
    static TextureAtlasOutline read(VerifiedMemberResolver resolver, Object manager, Object image) {
        try {
            Object handler = resolver.invoke("cubism.editor-model.texture-manager.handler", manager);
            Object uses = resolver.invoke("cubism.texture-atlas.texture-manager-handler.drawable-uses", handler);
            Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
            if (!(uses instanceof Map<?, ?> map) || !(map.get(guid) instanceof Iterable<?> sources)) return null;
            Object raw = resolver.invoke("cubism.texture-atlas.image.local-to-canvas", image);
            if (!(raw instanceof AffineTransform transform)) return null;
            AffineTransform inverse = transform.createInverse();
            int width = ((Number) resolver.invoke("cubism.texture-atlas.image.width", image)).intValue();
            int height = ((Number) resolver.invoke("cubism.texture-atlas.image.height", image)).intValue();
            if (width <= 0 || height <= 0) return null;
            var shapes = new ArrayList<Shape>();
            double[] src = new double[6];
            double[] dst = new double[6];
            for (Object source : sources) {
                if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", source)) return null;
                Object positions = resolver.invoke("cubism.editor-model.art-mesh-source.positions", source);
                Object indices = resolver.invoke("cubism.editor-model.art-mesh-source.indices", source);
                if (!(positions instanceof float[] xy)
                        || !(indices instanceof int[] triangles)
                        || xy.length % 2 != 0
                        || triangles.length % 3 != 0) return null;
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
}
