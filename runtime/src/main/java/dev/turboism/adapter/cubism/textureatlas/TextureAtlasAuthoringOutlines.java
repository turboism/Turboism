package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
    static Map<?, ?> drawableUses(final VerifiedMemberResolver resolver, final Object manager) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return drawableUses(handles, manager);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static Map<?, ?> drawableUses(final GeneratedTextureAtlasCallSites handles, final Object manager) {
        try {
            final Object handler = handles.editorModelTextureManagerHandler().invoke(manager);
            final Object uses = handles.textureManagerHandlerDrawableUses().invoke(handler);
            return uses instanceof Map<?, ?> map ? map : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Missing selectors, unsupported drawable kinds and degenerate geometry use full image bounds. */
    static TextureAtlasOutline read(final VerifiedMemberResolver resolver, final Object manager, final Object image) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return read(handles, drawableUses(handles, manager), image);
        }
    }

    /** Reads one image outline using a pre-resolved {@code drawable-uses} map. */
    static TextureAtlasOutline read(
            final VerifiedMemberResolver resolver, final Map<?, ?> drawableUses, final Object image) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return read(handles, drawableUses, image);
        }
    }

    static TextureAtlasOutline read(
            final GeneratedTextureAtlasCallSites handles, final Map<?, ?> drawableUses, final Object image) {
        try {
            final int width = ((Number) handles.imageWidth().invoke(image)).intValue();
            final int height = ((Number) handles.imageHeight().invoke(image)).intValue();
            return read(handles, drawableUses, image, width, height, true);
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
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return read(handles, drawableUses, image, width, height, true);
        }
    }

    static TextureAtlasOutline read(
            final GeneratedTextureAtlasCallSites handles,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height) {
        return read(handles, drawableUses, image, width, height, true);
    }

    /** Package-private entry point allowing tests to compare fast half-edge extraction against Area CSG. */
    static TextureAtlasOutline read(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height,
            final boolean useFastPath) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return read(handles, drawableUses, image, width, height, useFastPath);
        }
    }

    static TextureAtlasOutline read(
            final GeneratedTextureAtlasCallSites handles,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height,
            final boolean useFastPath) {
        final OutlineInputs inputs = inspect(handles, drawableUses, image, width, height);
        return inputs == null ? null : extract(inputs, useFastPath);
    }

    /**
     * Captures transient geometry inputs and computes a primitive-only fingerprint for one image in
     * a single pass over its referencing ArtMesh sources.
     */
    static OutlineInputs inspect(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return inspect(handles, drawableUses, image, width, height);
        }
    }

    static OutlineInputs inspect(
            final GeneratedTextureAtlasCallSites handles,
            final Map<?, ?> drawableUses,
            final Object image,
            final int width,
            final int height) {
        if (drawableUses == null || width <= 0 || height <= 0) return null;
        try {
            final Object guid = handles.imageGuid().invoke(image);
            return inspectWithGuid(handles, drawableUses, image, guid, width, height);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Overload avoiding a repeat {@code image.guid} lookup when the caller already resolved it. */
    static OutlineInputs inspectWithGuid(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> drawableUses,
            final Object image,
            final Object guid,
            final int width,
            final int height) {
        try (GeneratedTextureAtlasCallSites handles = GeneratedTextureAtlasCallSites.bind(resolver)) {
            return inspectWithGuid(handles, drawableUses, image, guid, width, height);
        }
    }

    static OutlineInputs inspectWithGuid(
            final GeneratedTextureAtlasCallSites handles,
            final Map<?, ?> drawableUses,
            final Object image,
            final Object guid,
            final int width,
            final int height) {
        if (drawableUses == null || width <= 0 || height <= 0) return null;
        try {
            if (!(drawableUses.get(guid) instanceof Iterable<?> sources)) return null;
            final Object raw = handles.imageLocalToCanvas().invoke(image);
            if (!(raw instanceof AffineTransform transform)) return null;
            final double[] matrix = new double[6];
            transform.getMatrix(matrix);
            final long m0 = Double.doubleToLongBits(matrix[0]);
            final long m1 = Double.doubleToLongBits(matrix[1]);
            final long m2 = Double.doubleToLongBits(matrix[2]);
            final long m3 = Double.doubleToLongBits(matrix[3]);
            final long m4 = Double.doubleToLongBits(matrix[4]);
            final long m5 = Double.doubleToLongBits(matrix[5]);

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
            final List<MeshData> meshes = new ArrayList<>();
            for (Object source : sources) {
                if (!handles.editorModelArtMeshSourceClass().isInstance(source)) return null;
                final Object positions =
                        handles.editorModelArtMeshSourcePositions().invoke(source);
                final Object indices = handles.editorModelArtMeshSourceIndices().invoke(source);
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
                for (int i = 0; i < xy.length; i++) {
                    final int bits = Float.floatToRawIntBits(xy[i]);
                    hashA = hashA * 0x9E3779B97F4A7C15L + bits;
                    hashB = hashB * 0xBF58476D1CE4E5B9L + (bits ^ i);
                }
                hashA = mixA(hashA, triangles.length);
                hashB = mixB(hashB, triangles.length);
                for (int i = 0; i < triangles.length; i++) {
                    final int index = triangles[i];
                    hashA = hashA * 0x9E3779B97F4A7C15L + index;
                    hashB = hashB * 0xBF58476D1CE4E5B9L + (index ^ i);
                }
                hashA = mixA(hashA, totalPositions);
                hashB = mixB(hashB, totalIndices);
                meshes.add(new MeshData(xy, triangles));
            }
            final OutlineFingerprint fingerprint = new OutlineFingerprint(
                    width, height, m0, m1, m2, m3, m4, m5, sourceCount, hashA, hashB, totalPositions, totalIndices);
            return new OutlineInputs(fingerprint, transform, width, height, meshes);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Builds the material-local outline from previously inspected geometry inputs. */
    static TextureAtlasOutline extract(final OutlineInputs inputs) {
        return extract(inputs, true);
    }

    private static TextureAtlasOutline extract(final OutlineInputs inputs, final boolean useFastPath) {
        try {
            final AffineTransform inverse = inputs.transform().createInverse();
            final int width = inputs.width();
            final int height = inputs.height();
            final List<PreparedMesh> prepared = new ArrayList<>(inputs.meshes().size());
            for (final MeshData mesh : inputs.meshes()) {
                final float[] xy = mesh.positions();
                final int[] triangles = mesh.indices();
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

            TextureAtlasOutlineExtractor.recordOutlineComputation();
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

    private static long mixA(final long state, final long value) {
        long z = state ^ (value + 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        return z ^ (z >>> 27);
    }

    private static long mixB(final long state, final long value) {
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
