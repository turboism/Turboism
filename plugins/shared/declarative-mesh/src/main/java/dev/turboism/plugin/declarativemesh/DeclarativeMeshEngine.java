package dev.turboism.plugin.declarativemesh;

import dev.turboism.plugin.declarativemesh.geometry.ContourTracer;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.MeshTopologyValidator;
import dev.turboism.plugin.declarativemesh.geometry.MeshTopologyValidator.QualityReport;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.solver.ContourOffsetGridSolver;
import dev.turboism.plugin.declarativemesh.solver.FeatureAnchoredPatchSolver;
import dev.turboism.plugin.declarativemesh.solver.MedialAxisStripSolver;
import dev.turboism.plugin.declarativemesh.solver.PolarRadialSolver;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic in-process semantic ArtMesh solver orchestrating all four coordinate spaces,
 * primitive placement engines, orphan pruning, and manifold validation.
 */
public final class DeclarativeMeshEngine {

    private static final int MIN_SOLVE_PADDING_PX = 8;
    private static final int MARGIN_PADDING_SLACK_PX = 6;
    private static final int TRIANGLE_STRIDE = 3;
    private static final double MIN_PIXEL_TRI_AREA = 1.0e-5;

    private DeclarativeMeshEngine() {}

    /**
     * Complete deterministic solve output paired with its mandatory pre-write quality report.
     *
     * @param geometry Level 4 Cubism ArtMesh geometry
     * @param cropLocalVertices corresponding vertices in crop-local pixel coordinates
     * @param context isolated cropped alpha mask and four-level coordinate chain
     * @param quality manifold and coverage validation report
     * @param recipe resolved declarative topology recipe
     */
    public record SolveResult(
            ArtMeshGeometry geometry,
            List<Point2> cropLocalVertices,
            CroppedAlphaContext context,
            QualityReport quality,
            DeclarativeMeshRecipe recipe) {

        /**
         * Reports whether every manifold quality gate passed and the geometry is safe to commit.
         *
         * @return {@code true} when {@link #quality()} reports zero violations
         */
        public boolean isWritable() {
            return quality.passed();
        }
    }

    /**
     * Solves one declarative ArtMesh recipe deterministically from the existing geometry and
     * source texture pixels.
     *
     * @param existing current ArtMesh geometry supplying UV-to-model correspondence
     * @param texture source texture raster and host UV-to-pixel affine
     * @param recipe validated declarative topology recipe
     * @return solved Level 4 geometry and manifold validation report
     */
    public static SolveResult solve(
            final ArtMeshGeometry existing, final TexturePixels texture, final DeclarativeMeshRecipe recipe) {
        Objects.requireNonNull(existing, "existing");
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(recipe, "recipe");

        final int padding =
                Math.max(MIN_SOLVE_PADDING_PX, (int) Math.ceil(recipe.outerMarginPx()) + MARGIN_PADDING_SLACK_PX);
        final CroppedAlphaContext context =
                CoordinateFrames.extract(existing, texture, recipe.alphaThreshold(), padding);
        return solveCropped(context, recipe);
    }

    /**
     * Solves one declarative recipe directly against an already-extracted {@link CroppedAlphaContext}.
     *
     * @param context pre-extracted cropped alpha context
     * @param recipe validated declarative topology recipe
     * @return solved Level 4 geometry and manifold validation report
     */
    public static SolveResult solveCropped(final CroppedAlphaContext context, final DeclarativeMeshRecipe recipe) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(recipe, "recipe");

        final PolarRadialSolver.PixelMesh rawMesh =
                switch (recipe.topology()) {
                    case CONCENTRIC_RADIAL -> PolarRadialSolver.solve(context, recipe);
                    case MEDIAL_AXIS_STRIP -> MedialAxisStripSolver.solve(context, recipe);
                    case CONTOUR_OFFSET_GRID -> ContourOffsetGridSolver.solve(context, recipe);
                    case FEATURE_ANCHORED_PATCH -> FeatureAnchoredPatchSolver.solve(context, recipe);
                };

        final PrunedMesh pruned = pruneOrphansAndDegenerates(rawMesh.cropLocalVertices(), rawMesh.triangleIndices());
        final ArtMeshGeometry geometry = context.frames().toArtMeshGeometry(pruned.vertices(), pruned.indices());
        final QualityReport quality = MeshTopologyValidator.validate(
                geometry, pruned.vertices(), context.alphaMask(), context.width(), context.height());
        return new SolveResult(geometry, pruned.vertices(), context, quality, recipe);
    }

    /**
     * Analyzes an ArtMesh silhouette and solves automatically using the recommended declarative
     * primitive.
     *
     * @param existing current ArtMesh geometry
     * @param texture source texture pixels
     * @param outerMarginPx anti-clipping outward margin in pixels
     * @param alphaThreshold alpha visibility threshold in {@code [1, 255]}
     * @return solved geometry and validation report
     */
    public static SolveResult solveAuto(
            final ArtMeshGeometry existing,
            final TexturePixels texture,
            final double outerMarginPx,
            final int alphaThreshold) {
        final int padding = Math.max(MIN_SOLVE_PADDING_PX, (int) Math.ceil(outerMarginPx) + MARGIN_PADDING_SLACK_PX);
        final CroppedAlphaContext context = CoordinateFrames.extract(existing, texture, alphaThreshold, padding);
        final SilhouetteAnalyzer.SilhouetteSummary summary = SilhouetteAnalyzer.analyze(context);
        final DeclarativeMeshRecipe base = summary.recommendedRecipe();
        final DeclarativeMeshRecipe tuned = new DeclarativeMeshRecipe(
                base.schemaVersion(),
                base.topology(),
                outerMarginPx,
                alphaThreshold,
                base.maxVertices(),
                base.concentricRadial(),
                base.medialAxisStrip(),
                base.contourOffsetGrid(),
                base.featureAnchoredPatch());
        return solveCropped(context, tuned);
    }

    /** Drops zero-area triangles and compacts vertex indices so zero orphan vertices remain. */
    private static PrunedMesh pruneOrphansAndDegenerates(
            final List<Point2> vertices, final List<Integer> triangleIndices) {
        final List<Integer> validTris = new ArrayList<>(triangleIndices.size());
        final int[] remap = new int[vertices.size()];
        Arrays.fill(remap, -1);
        final List<Point2> compacted = new ArrayList<>(vertices.size());

        for (int i = 0; i + 2 < triangleIndices.size(); i += TRIANGLE_STRIDE) {
            final int a = triangleIndices.get(i);
            final int b = triangleIndices.get(i + 1);
            final int c = triangleIndices.get(i + 2);
            if (a == b || b == c || c == a) {
                continue;
            }
            final double area = Math.abs(ContourTracer.cross(vertices.get(a), vertices.get(b), vertices.get(c)));
            if (!(area > MIN_PIXEL_TRI_AREA)) {
                continue;
            }
            validTris.add(mapVertex(a, remap, vertices, compacted));
            validTris.add(mapVertex(b, remap, vertices, compacted));
            validTris.add(mapVertex(c, remap, vertices, compacted));
        }
        if (compacted.size() < TRIANGLE_STRIDE || validTris.isEmpty()) {
            throw new IllegalStateException("Declarative solver produced zero non-degenerate triangles");
        }
        return new PrunedMesh(List.copyOf(compacted), List.copyOf(validTris));
    }

    private static int mapVertex(
            final int origIdx, final int[] remap, final List<Point2> source, final List<Point2> compacted) {
        int mapped = remap[origIdx];
        if (mapped < 0) {
            mapped = compacted.size();
            remap[origIdx] = mapped;
            compacted.add(source.get(origIdx));
        }
        return mapped;
    }

    private record PrunedMesh(List<Point2> vertices, List<Integer> indices) {}
}
