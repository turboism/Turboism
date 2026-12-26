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
    private TextureAtlasAuthoringOutlines() {}

    /**
     * Resolves the texture-manager drawable-use map once per projection so callers do not
     * repeat the reflective lookups for every image in the model.
     */
    static Map<?, ?> resolveDrawableUses(final VerifiedMemberResolver resolver, final Object manager) {
        try {
            final Object handler = resolver.invoke("cubism.editor-model.texture-manager.handler", manager);
            final Object uses = resolver.invoke("cubism.texture-atlas.texture-manager-handler.drawable-uses", handler);
            return uses instanceof Map<?, ?> map ? map : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Missing selectors, unsupported drawable kinds and degenerate geometry use full image bounds. */
    static TextureAtlasOutline read(final VerifiedMemberResolver resolver, final Object manager, final Object image) {
        try {
            final Map<?, ?> drawableUses = resolveDrawableUses(resolver, manager);
            if (drawableUses == null) return null;
            final int width = ((Number) resolver.invoke("cubism.texture-atlas.image.width", image)).intValue();
            final int height = ((Number) resolver.invoke("cubism.texture-atlas.image.height", image)).intValue();
            return read(resolver, drawableUses, image, width, height, true);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Reads the authoring outline for one image using a pre-resolved drawable-use map and
     * pre-read image dimensions.
     */
    static TextureAtlasOutline read(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height) {
        return read(resolver, drawableUses, image, width, height, true);
    }

    /** Package-private entry point allowing tests to compare fast half-edge extraction against Area CSG. */
    static TextureAtlasOutline read(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height,
            final boolean useFastPath) {
        if (drawableUses == null || width <= 0 || height <= 0) return null;
        try {
            final Object guid = resolver.invoke("cubism.texture-atlas.image.guid", image);
            if (!(drawableUses.get(guid) instanceof Iterable<?> sources)) return null;
            final Object raw = resolver.invoke("cubism.texture-atlas.image.local-to-canvas", image);
            if (!(raw instanceof AffineTransform transform)) return null;
            final AffineTransform inverse = transform.createInverse();

            final List<PreparedMesh> prepared = new ArrayList<>();
            for (Object source : sources) {
                if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", source)) return null;
                final Object positions = resolver.invoke("cubism.editor-model.art-mesh-source.positions", source);
                final Object indices = resolver.invoke("cubism.editor-model.art-mesh-source.indices", source);
                if (!(positions instanceof float[] xy)
                        || !(indices instanceof int[] triangles)
                        || xy.length % 2 != 0
                        || triangles.length % 3 != 0) return null;
                final int vertexCount = xy.length / 2;
                // Validate every referenced vertex index and finiteness up front, even for
                // triangles that will be culled outside image bounds.
                for (int i = 0; i < triangles.length; i++) {
                    final int at = Math.multiplyExact(triangles[i], 2);
                    if (at < 0 || at + 1 >= xy.length || !Float.isFinite(xy[at]) || !Float.isFinite(xy[at + 1])) {
                        return null;
                    }
                }
                if (triangles.length == 0) continue;
                final double[] localXy = new double[xy.length];
                inverse.transform(xy, 0, localXy, 0, vertexCount);
                prepared.add(new PreparedMesh(localXy, triangles));
            }
            if (prepared.isEmpty()) return null;

            if (!useFastPath) {
                return extractWithAreaFallback(prepared, width, height);
            }
            return extractFast(prepared, width, height);
        } catch (RuntimeException | NoninvertibleTransformException unavailable) {
            return null;
        }
    }

    private static TextureAtlasOutline extractFast(
            final List<PreparedMesh> prepared, final int width, final int height) {
        final List<TriangleMeshBoundaryExtractor.MeshBoundary> fastBoundaries = new ArrayList<>(prepared.size());
        final List<Area> fallbackAreas = new ArrayList<>();

        for (final PreparedMesh mesh : prepared) {
            final TriangleMeshBoundaryExtractor.MeshBoundary boundary =
                    TriangleMeshBoundaryExtractor.extractIndexed(mesh.localXy(), mesh.triangles(), width, height);
            if (boundary == null) {
                final Area area = buildMeshArea(mesh, width, height);
                if (area != null && !area.isEmpty()) {
                    fallbackAreas.add(area);
                }
            } else if (!boundary.outerRings().isEmpty()) {
                fastBoundaries.add(boundary);
            }
        }

        if (fastBoundaries.isEmpty() && fallbackAreas.isEmpty()) {
            return null;
        }

        // Fast path: all meshes extracted cleanly and have pairwise disjoint AABBs.
        if (fallbackAreas.isEmpty() && !hasOverlappingAabbs(fastBoundaries)) {
            final List<double[][]> allRings = new ArrayList<>();
            for (final TriangleMeshBoundaryExtractor.MeshBoundary boundary : fastBoundaries) {
                if (boundary.isWithinBounds(width, height)) {
                    allRings.addAll(boundary.allRings());
                } else if (!boundary.hasHoles() && boundary.outerRings().size() == 1) {
                    final double[][] clipped = TriangleMeshBoundaryExtractor.clipSimpleRingToRect(
                            boundary.outerRings().get(0), width, height);
                    if (clipped != null) {
                        if (clipped.length >= 3) {
                            allRings.add(clipped);
                        }
                    } else {
                        final Area clippedArea =
                                TriangleMeshBoundaryExtractor.clipBoundaryWithArea(boundary, width, height);
                        final var extracted = TextureAtlasOutlineExtractor.extractFromArea(clippedArea);
                        if (extracted != null) {
                            allRings.addAll(extracted.outline().rings());
                        }
                    }
                } else {
                    final Area clippedArea =
                            TriangleMeshBoundaryExtractor.clipBoundaryWithArea(boundary, width, height);
                    final var extracted = TextureAtlasOutlineExtractor.extractFromArea(clippedArea);
                    if (extracted != null) {
                        allRings.addAll(extracted.outline().rings());
                    }
                }
            }
            final var extraction = TextureAtlasOutlineExtractor.extractFromRings(allRings);
            return extraction == null ? null : extraction.outline();
        }

        // Overlapping meshes or non-manifold fallback: union the compact extracted boundary Areas
        // (1 Area per fast mesh) alongside any fallback Areas, then clip once to image bounds.
        final List<Shape> areasToUnion = new ArrayList<>(fastBoundaries.size() + fallbackAreas.size());
        boolean anyOverhang = !fallbackAreas.isEmpty();
        for (final TriangleMeshBoundaryExtractor.MeshBoundary boundary : fastBoundaries) {
            if (!boundary.isWithinBounds(width, height)) {
                anyOverhang = true;
            }
            final Area area = boundary.toArea();
            if (!area.isEmpty()) {
                areasToUnion.add(area);
            }
        }
        areasToUnion.addAll(fallbackAreas);
        final Area union = TextureAtlasOutlineExtractor.unionAreas(areasToUnion);
        if (union == null || union.isEmpty()) return null;
        if (anyOverhang) {
            union.intersect(new Area(new Rectangle2D.Double(0, 0, width, height)));
        }
        final var extraction = TextureAtlasOutlineExtractor.extractFromArea(union);
        return extraction == null ? null : extraction.outline();
    }

    private static TextureAtlasOutline extractWithAreaFallback(
            final List<PreparedMesh> prepared, final int width, final int height) {
        final List<Shape> shapes = new ArrayList<>();
        for (final PreparedMesh mesh : prepared) {
            appendInBoundsTriangles(mesh, width, height, shapes);
        }
        // ArtMesh vertices may overhang the PSD layer. Only pixels inside
        // the source bitmap belong to the atlas image being packed.
        final Area union = TextureAtlasOutlineExtractor.unionAreas(shapes);
        if (union == null || union.isEmpty()) return null;
        union.intersect(new Area(new Rectangle2D.Double(0, 0, width, height)));
        final var extraction = TextureAtlasOutlineExtractor.extractFromArea(union);
        return extraction == null ? null : extraction.outline();
    }

    private static Area buildMeshArea(final PreparedMesh mesh, final int width, final int height) {
        final List<Shape> shapes = new ArrayList<>(mesh.triangles().length / 3);
        appendInBoundsTriangles(mesh, width, height, shapes);
        return TextureAtlasOutlineExtractor.unionAreas(shapes);
    }

    private static void appendInBoundsTriangles(
            final PreparedMesh mesh, final int width, final int height, final List<Shape> shapes) {
        final double[] localXy = mesh.localXy();
        final int[] triangles = mesh.triangles();
        for (int i = 0; i < triangles.length; i += 3) {
            final int i0 = triangles[i] * 2;
            final int i1 = triangles[i + 1] * 2;
            final int i2 = triangles[i + 2] * 2;
            final double x0 = localXy[i0];
            final double y0 = localXy[i0 + 1];
            final double x1 = localXy[i1];
            final double y1 = localXy[i1 + 1];
            final double x2 = localXy[i2];
            final double y2 = localXy[i2 + 1];
            final double minX = Math.min(x0, Math.min(x1, x2));
            final double maxX = Math.max(x0, Math.max(x1, x2));
            final double minY = Math.min(y0, Math.min(y1, y2));
            final double maxY = Math.max(y0, Math.max(y1, y2));
            if (maxX <= 0.0 || minX >= width || maxY <= 0.0 || minY >= height) continue;
            final Path2D.Double triangle = new Path2D.Double(Path2D.WIND_NON_ZERO, 4);
            triangle.moveTo(x0, y0);
            triangle.lineTo(x1, y1);
            triangle.lineTo(x2, y2);
            triangle.closePath();
            shapes.add(triangle);
        }
    }

    private static boolean hasOverlappingAabbs(final List<TriangleMeshBoundaryExtractor.MeshBoundary> boundaries) {
        final int n = boundaries.size();
        if (n <= 1) return false;
        for (int i = 0; i < n; i++) {
            final var a = boundaries.get(i);
            for (int j = i + 1; j < n; j++) {
                final var b = boundaries.get(j);
                if (a.minX() <= b.maxX() && a.maxX() >= b.minX() && a.minY() <= b.maxY() && a.maxY() >= b.minY()) {
                    return true;
                }
            }
        }
        return false;
    }

    private record PreparedMesh(double[] localXy, int[] triangles) {}
}
