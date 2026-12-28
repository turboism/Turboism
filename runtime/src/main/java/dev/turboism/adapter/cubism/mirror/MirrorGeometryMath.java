package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import java.util.List;
import java.util.Objects;

/**
 * Pure 2D reflection and coordinate-mapping math for ArtMeshes, Warp Deformers, and Rotation Deformers.
 */
public final class MirrorGeometryMath {

    private static final int POINT_STRIDE = 2;
    private static final float HALF = 0.5f;
    private static final float FULL_CIRCLE_DEGREES = 360.0f;
    private static final float HALF_CIRCLE_DEGREES = 180.0f;
    private static final int RECTANGULAR_SYMMETRY_COUNT = 4;
    private static final int SQUARE_SYMMETRY_COUNT = 8;

    private MirrorGeometryMath() {}

    /**
     * Resolves an infinite 2D reflection line from {@code spec} using origin {@code (0, 0)} as canvas center.
     *
     * @param spec mirror axis configuration
     * @param positionsA flattened {@code x,y} points of object A, or {@code null}
     * @param positionsB flattened {@code x,y} points of object B, or {@code null}
     * @return unit-direction reflection line
     */
    public static MeshMirrorGeometry.Line resolveAxisLine(
            final MirrorAxisSpec spec, final float[] positionsA, final float[] positionsB) {
        return resolveAxisLine(spec, 0.0f, 0.0f, positionsA, positionsB);
    }

    /**
     * Resolves an infinite 2D reflection line from {@code spec} in Cubism canvas coordinates.
     *
     * @param spec mirror axis configuration
     * @param canvasCenterX horizontal canvas center in pixels ({@code pixelWidth * 0.5f})
     * @param canvasCenterY vertical canvas center in pixels ({@code pixelHeight * 0.5f})
     * @param positionsA flattened {@code x,y} points of object A, or {@code null}
     * @param positionsB flattened {@code x,y} points of object B, or {@code null}
     * @return unit-direction reflection line
     */
    public static MeshMirrorGeometry.Line resolveAxisLine(
            final MirrorAxisSpec spec,
            final float canvasCenterX,
            final float canvasCenterY,
            final float[] positionsA,
            final float[] positionsB) {
        Objects.requireNonNull(spec, "spec");
        return switch (spec.mode()) {
            case CANVAS_X_ZERO ->
                new MeshMirrorGeometry.Line(
                        new MeshMirrorGeometry.Point(canvasCenterX, 0.0f), new MeshMirrorGeometry.Point(0.0f, 1.0f));
            case CANVAS_Y_ZERO ->
                new MeshMirrorGeometry.Line(
                        new MeshMirrorGeometry.Point(0.0f, canvasCenterY), new MeshMirrorGeometry.Point(1.0f, 0.0f));
            case OBJECT_MIDPOINT_X -> {
                final float midX = computeMidpointCoordinate(positionsA, positionsB, true);
                yield new MeshMirrorGeometry.Line(
                        new MeshMirrorGeometry.Point(midX, 0.0f), new MeshMirrorGeometry.Point(0.0f, 1.0f));
            }
            case OBJECT_MIDPOINT_Y -> {
                final float midY = computeMidpointCoordinate(positionsA, positionsB, false);
                yield new MeshMirrorGeometry.Line(
                        new MeshMirrorGeometry.Point(0.0f, midY), new MeshMirrorGeometry.Point(1.0f, 0.0f));
            }
            case CUSTOM -> {
                final float dx = (float) Math.cos(spec.angleRadians());
                final float dy = (float) Math.sin(spec.angleRadians());
                final float len = (float) Math.hypot(dx, dy);
                final MeshMirrorGeometry.Point dir = len > 0.0f
                        ? new MeshMirrorGeometry.Point(dx / len, dy / len)
                        : new MeshMirrorGeometry.Point(0.0f, 1.0f);
                yield new MeshMirrorGeometry.Line(new MeshMirrorGeometry.Point(spec.pivotX(), spec.pivotY()), dir);
            }
        };
    }

    /**
     * Reflects every interleaved {@code (x, y)} coordinate pair across {@code line}.
     *
     * @param line reflection axis with unit direction
     * @param sourceXY source interleaved positions
     * @return reflected interleaved positions
     */
    public static float[] reflectPoints(final MeshMirrorGeometry.Line line, final float[] sourceXY) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(sourceXY, "sourceXY");
        final float[] result = new float[sourceXY.length];
        for (int i = 0; i + 1 < sourceXY.length; i += POINT_STRIDE) {
            final MeshMirrorGeometry.Point mirrored = MeshMirrorGeometry.reflect(line, sourceXY[i], sourceXY[i + 1]);
            result[i] = mirrored.x();
            result[i + 1] = mirrored.y();
        }
        return result;
    }

    /**
     * Reflects source ArtMesh vertices and reorders them according to {@code indexMapSrcToDst}.
     *
     * @param line reflection axis
     * @param sourceXY source flattened vertex coordinates
     * @param indexMapSrcToDst bijective map {@code srcIndex -> dstIndex}
     * @return target flattened vertex coordinates
     */
    public static float[] reflectMappedPositions(
            final MeshMirrorGeometry.Line line, final float[] sourceXY, final int[] indexMapSrcToDst) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(sourceXY, "sourceXY");
        Objects.requireNonNull(indexMapSrcToDst, "indexMapSrcToDst");
        final int vertexCount = indexMapSrcToDst.length;
        if (sourceXY.length != vertexCount * POINT_STRIDE) {
            throw new IllegalArgumentException("Source position count does not match vertex map length.");
        }
        final float[] destination = new float[sourceXY.length];
        for (int srcIndex = 0; srcIndex < vertexCount; srcIndex++) {
            final int dstIndex = indexMapSrcToDst[srcIndex];
            final MeshMirrorGeometry.Point mirrored = MeshMirrorGeometry.reflect(
                    line, sourceXY[srcIndex * POINT_STRIDE], sourceXY[srcIndex * POINT_STRIDE + 1]);
            destination[dstIndex * POINT_STRIDE] = mirrored.x();
            destination[dstIndex * POINT_STRIDE + 1] = mirrored.y();
        }
        return destination;
    }

    /**
     * Transfers per-vertex canvas displacements from {@code sourceXY} relative to {@code sourceBaseXY}
     * onto {@code targetBaseXY} using {@code indexMapSrcToDst} without mirroring direction.
     *
     * @param sourceXY current flattened canvas coordinates of source form
     * @param sourceBaseXY frozen rest canvas coordinates of source object
     * @param targetBaseXY frozen rest canvas coordinates of destination object
     * @param indexMapSrcToDst bijective map {@code srcIndex -> dstIndex}
     * @return translated destination flattened canvas coordinates
     */
    public static float[] translateMappedPositions(
            final float[] sourceXY,
            final float[] sourceBaseXY,
            final float[] targetBaseXY,
            final int[] indexMapSrcToDst) {
        Objects.requireNonNull(sourceXY, "sourceXY");
        Objects.requireNonNull(indexMapSrcToDst, "indexMapSrcToDst");
        final int vertexCount = indexMapSrcToDst.length;
        if (sourceXY.length != vertexCount * POINT_STRIDE) {
            throw new IllegalArgumentException("Source position count does not match vertex map length.");
        }
        final boolean hasBases = sourceBaseXY != null
                && targetBaseXY != null
                && sourceBaseXY.length == sourceXY.length
                && targetBaseXY.length == sourceXY.length;
        final float[] destination = new float[sourceXY.length];
        if (hasBases) {
            for (int srcIndex = 0; srcIndex < vertexCount; srcIndex++) {
                final int dstIndex = indexMapSrcToDst[srcIndex];
                final int s = srcIndex * POINT_STRIDE;
                final int d = dstIndex * POINT_STRIDE;
                destination[d] = targetBaseXY[d] + (sourceXY[s] - sourceBaseXY[s]);
                destination[d + 1] = targetBaseXY[d + 1] + (sourceXY[s + 1] - sourceBaseXY[s + 1]);
            }
            return destination;
        }
        for (int srcIndex = 0; srcIndex < vertexCount; srcIndex++) {
            final int dstIndex = indexMapSrcToDst[srcIndex];
            destination[dstIndex * POINT_STRIDE] = sourceXY[srcIndex * POINT_STRIDE];
            destination[dstIndex * POINT_STRIDE + 1] = sourceXY[srcIndex * POINT_STRIDE + 1];
        }
        return destination;
    }

    /**
     * Translates every interleaved {@code (x, y)} pair by a constant {@code (shiftX, shiftY)} offset.
     *
     * @param sourceXY flattened coordinates
     * @param shiftX horizontal translation
     * @param shiftY vertical translation
     * @return translated flattened coordinates
     */
    public static float[] translatePoints(final float[] sourceXY, final float shiftX, final float shiftY) {
        Objects.requireNonNull(sourceXY, "sourceXY");
        final float[] result = new float[sourceXY.length];
        for (int i = 0; i + 1 < sourceXY.length; i += POINT_STRIDE) {
            result[i] = sourceXY[i] + shiftX;
            result[i + 1] = sourceXY[i + 1] + shiftY;
        }
        return result;
    }

    /**
     * Computes the translation shift moving the centroid of {@code sourceXY} to its reflection across {@code line}.
     *
     * @param line reflection axis
     * @param sourceXY flattened source canvas coordinates
     * @return two-element {@code [shiftX, shiftY]} array
     */
    public static float[] reflectedCentroidShift(final MeshMirrorGeometry.Line line, final float[] sourceXY) {
        Objects.requireNonNull(line, "line");
        if (sourceXY == null || sourceXY.length < POINT_STRIDE) {
            return new float[] {0.0f, 0.0f};
        }
        final int count = sourceXY.length / POINT_STRIDE;
        double cx = 0.0;
        double cy = 0.0;
        for (int i = 0; i + 1 < sourceXY.length; i += POINT_STRIDE) {
            cx += sourceXY[i];
            cy += sourceXY[i + 1];
        }
        final float meanX = (float) (cx / count);
        final float meanY = (float) (cy / count);
        final MeshMirrorGeometry.Point reflected = MeshMirrorGeometry.reflect(line, meanX, meanY);
        return new float[] {reflected.x() - meanX, reflected.y() - meanY};
    }

    /**
     * Returns an identity index map {@code [0, 1, ..., count - 1]}.
     *
     * @param count the count
     * @return the identity map
     */
    public static int[] identityMap(final int count) {
        final int[] map = new int[Math.max(0, count)];
        for (int i = 0; i < map.length; i++) {
            map[i] = i;
        }
        return map;
    }

    /**
     * Computes the exact inverse of a bijective index permutation.
     *
     * @param mapAtoB bijective map {@code a -> b}
     * @return inverse map {@code b -> a}
     */
    public static int[] invertBijection(final int[] mapAtoB) {
        Objects.requireNonNull(mapAtoB, "mapAtoB");
        final int n = mapAtoB.length;
        final int[] inverse = new int[n];
        final boolean[] seen = new boolean[n];
        for (int a = 0; a < n; a++) {
            final int b = mapAtoB[a];
            if (b < 0 || b >= n || seen[b]) {
                throw new IllegalArgumentException("Index mapping is not a valid bijection.");
            }
            seen[b] = true;
            inverse[b] = a;
        }
        return inverse;
    }

    /**
     * Converts a boxed vertex index list into a primitive array.
     *
     * @param boxed list of vertex indices
     * @return primitive index array
     */
    public static int[] toIntArray(final List<Integer> boxed) {
        Objects.requireNonNull(boxed, "boxed");
        final int[] result = new int[boxed.size()];
        for (int i = 0; i < boxed.size(); i++) {
            result[i] = boxed.get(i);
        }
        return result;
    }

    /**
     * Builds the symmetric control-point index map for a Warp Deformer grid.
     *
     * <p>Vertical reflection mirrors columns {@code (r, c) <-> (r, cols - c)}; horizontal reflection
     * mirrors rows {@code (r, c) <-> (rows - r, c)}.</p>
     *
     * @param rows warp grid division rows ({@code pointRows = rows + 1})
     * @param cols warp grid division columns ({@code pointCols = cols + 1})
     * @param primarilyVertical whether the reflection axis is vertical
     * @return symmetric involution map over control point indices
     */
    public static int[] warpGridMirrorMap(final int rows, final int cols, final boolean primarilyVertical) {
        if (rows < 1 || cols < 1) {
            throw new IllegalArgumentException("Warp grid divisions must be positive.");
        }
        final int pointRows = rows + 1;
        final int pointCols = cols + 1;
        final int[] map = new int[pointRows * pointCols];
        for (int r = 0; r < pointRows; r++) {
            for (int c = 0; c < pointCols; c++) {
                final int srcIdx = r * pointCols + c;
                final int dstRow = primarilyVertical ? r : (pointRows - 1 - r);
                final int dstCol = primarilyVertical ? (pointCols - 1 - c) : c;
                map[srcIdx] = dstRow * pointCols + dstCol;
            }
        }
        return map;
    }

    /**
     * Selects the exact lattice symmetry mapping between two Warp Deformers from their live canvas coordinates.
     *
     * <p>Native Cubism reflection preserves stored {@code (row, col)} indices while independent or rotated
     * Warps reverse columns, rows, or axes. Evaluating all valid dihedral grid permutations prevents
     * inside-out child deformation regardless of how both Warps were authored.</p>
     *
     * @param rows warp grid division rows
     * @param cols warp grid division columns
     * @param axisLine reflection line in canvas space
     * @param leftCanvasXY flattened canvas coordinates of Warp A, or {@code null}
     * @param rightCanvasXY flattened canvas coordinates of Warp B, or {@code null}
     * @param primarilyVertical fallback axis orientation when coordinates are absent
     * @return bijective control-point index map {@code indexA -> indexB}
     */
    public static int[] solveWarpGridMirrorMap(
            final int rows,
            final int cols,
            final MeshMirrorGeometry.Line axisLine,
            final float[] leftCanvasXY,
            final float[] rightCanvasXY,
            final boolean primarilyVertical) {
        return solveWarpGridMap(rows, cols, axisLine, leftCanvasXY, rightCanvasXY, primarilyVertical, true);
    }

    /**
     * Selects the exact lattice symmetry mapping between two Warp Deformers for either mirrored or
     * same-side control-point synchronization.
     *
     * @param rows warp grid division rows
     * @param cols warp grid division columns
     * @param axisLine reflection line in canvas space (required only when {@code mirrorPosition} is {@code true})
     * @param leftCanvasXY flattened canvas coordinates of Warp A, or {@code null}
     * @param rightCanvasXY flattened canvas coordinates of Warp B, or {@code null}
     * @param primarilyVertical fallback axis orientation when coordinates are absent
     * @param mirrorPosition {@code true} to match reflected coordinates; {@code false} to match same-side coordinates
     * @return bijective control-point index map {@code indexA -> indexB}
     */
    public static int[] solveWarpGridMap(
            final int rows,
            final int cols,
            final MeshMirrorGeometry.Line axisLine,
            final float[] leftCanvasXY,
            final float[] rightCanvasXY,
            final boolean primarilyVertical,
            final boolean mirrorPosition) {
        final int pointRows = rows + 1;
        final int pointCols = cols + 1;
        final int expectedLen = pointRows * pointCols * POINT_STRIDE;
        if (leftCanvasXY == null
                || rightCanvasXY == null
                || leftCanvasXY.length != expectedLen
                || rightCanvasXY.length != expectedLen
                || axisLine == null) {
            return warpGridMirrorMap(rows, cols, primarilyVertical);
        }
        final float[] referenceLeft = reflectPoints(axisLine, leftCanvasXY);
        final float[] shift = centroidDelta(referenceLeft, rightCanvasXY);
        final int symmetryCount = rows == cols ? SQUARE_SYMMETRY_COUNT : RECTANGULAR_SYMMETRY_COUNT;
        int[] bestMap = null;
        double bestError = Double.POSITIVE_INFINITY;
        for (int symmetry = 0; symmetry < symmetryCount; symmetry++) {
            final int[] candidate = buildWarpSymmetryMap(pointRows, pointCols, symmetry);
            final double error = totalSquaredDistance(referenceLeft, rightCanvasXY, candidate, shift[0], shift[1]);
            if (error < bestError) {
                bestError = error;
                bestMap = candidate;
            }
        }
        if (bestMap != null) {
            return bestMap;
        }
        return warpGridMirrorMap(rows, cols, primarilyVertical);
    }

    /**
     * Reflects a Warp Deformer's flattened control points and reverses mirrored grid indices.
     *
     * @param line reflection axis
     * @param sourceXY source flattened control points
     * @param rows grid division rows
     * @param cols grid division columns
     * @param primarilyVertical whether the reflection axis is vertical
     * @return reflected and index-mirrored control points
     */
    public static float[] reflectWarpPositions(
            final MeshMirrorGeometry.Line line,
            final float[] sourceXY,
            final int rows,
            final int cols,
            final boolean primarilyVertical) {
        final int[] gridMap = warpGridMirrorMap(rows, cols, primarilyVertical);
        return reflectMappedPositions(line, sourceXY, gridMap);
    }

    /**
     * Computes the reflected base angle of a Rotation Deformer across {@code line}.
     *
     * <p>Cubism measures Rotation Deformer angles clockwise from the vertical axis, matching
     * {@code ModelingUtil_Reflection}: horizontal flips negate {@code baseAngle} and vertical flips map
     * {@code baseAngle} to {@code 180 - baseAngle}.</p>
     *
     * @param line reflection axis
     * @param sourceBaseAngleDegrees source rest angle in degrees
     * @return reflected rest angle normalized to {@code [-180, 180)}
     */
    public static float reflectBaseAngle(final MeshMirrorGeometry.Line line, final float sourceBaseAngleDegrees) {
        Objects.requireNonNull(line, "line");
        final double axisFromVerticalDegrees = Math.toDegrees(
                Math.atan2(line.direction().x(), -line.direction().y()));
        return normalizeDegrees((float) (2.0 * axisFromVerticalDegrees - sourceBaseAngleDegrees));
    }

    /**
     * Computes mirrored Rotation Deformer transform parameters from source to destination.
     *
     * @param line reflection axis
     * @param originX source origin X
     * @param originY source origin Y
     * @param angle source rotation angle in degrees
     * @param baseAngleSrc source rest base angle in degrees
     * @param baseAngleDst destination rest base angle in degrees
     * @param scale source scale factor
     * @param reflectX source horizontal flip flag
     * @param reflectY source vertical flip flag
     * @return mirrored rotation transform values
     */
    public static MirroredRotation reflectRotation(
            final MeshMirrorGeometry.Line line,
            final float originX,
            final float originY,
            final float angle,
            final float baseAngleSrc,
            final float baseAngleDst,
            final float scale,
            final boolean reflectX,
            final boolean reflectY) {
        Objects.requireNonNull(line, "line");
        final MeshMirrorGeometry.Point mirroredOrigin = MeshMirrorGeometry.reflect(line, originX, originY);
        final float deltaAngle = angle - baseAngleSrc;
        final float mirroredAngle = baseAngleDst - deltaAngle;
        return new MirroredRotation(mirroredOrigin.x(), mirroredOrigin.y(), mirroredAngle, scale, reflectX, reflectY);
    }

    /**
     * Computes same-direction Rotation Deformer transform parameters by transferring origin and angle
     * deltas relative to frozen rest poses without mirroring direction.
     *
     * @param originX the origin x
     * @param originY the origin y
     * @param srcBaseOriginX the src base origin x
     * @param srcBaseOriginY the src base origin y
     * @param dstBaseOriginX the dst base origin x
     * @param dstBaseOriginY the dst base origin y
     * @param angle the angle
     * @param srcBaseAngle the src base angle
     * @param dstBaseAngle the dst base angle
     * @param scale the scale
     * @param reflectX whether reflect x is enabled
     * @param reflectY whether reflect y is enabled
     * @return the translate rotation
     */
    public static MirroredRotation translateRotation(
            final float originX,
            final float originY,
            final float srcBaseOriginX,
            final float srcBaseOriginY,
            final float dstBaseOriginX,
            final float dstBaseOriginY,
            final float angle,
            final float srcBaseAngle,
            final float dstBaseAngle,
            final float scale,
            final boolean reflectX,
            final boolean reflectY) {
        final float nextOriginX = dstBaseOriginX + (originX - srcBaseOriginX);
        final float nextOriginY = dstBaseOriginY + (originY - srcBaseOriginY);
        final float nextAngle = dstBaseAngle + (angle - srcBaseAngle);
        return new MirroredRotation(nextOriginX, nextOriginY, nextAngle, scale, reflectX, reflectY);
    }

    /**
     * Mirrored Rotation Deformer keyform transform values.
     *
     * @param originX reflected origin X
     * @param originY reflected origin Y
     * @param angle mirrored rotation angle in degrees
     * @param scale preserved scale factor
     * @param reflectX mirrored X reflection flag
     * @param reflectY mirrored Y reflection flag
     */
    public record MirroredRotation(
            float originX, float originY, float angle, float scale, boolean reflectX, boolean reflectY) {}

    private static float computeMidpointCoordinate(
            final float[] positionsA, final float[] positionsB, final boolean xAxis) {
        final int offset = xAxis ? 0 : 1;
        final float[] boundsA = bounds(positionsA, offset);
        final float[] boundsB = bounds(positionsB, offset);
        if (boundsA != null && boundsB != null) {
            final float centerA = (boundsA[0] + boundsA[1]) * HALF;
            final float centerB = (boundsB[0] + boundsB[1]) * HALF;
            return (centerA + centerB) * HALF;
        }
        if (boundsA != null) {
            return (boundsA[0] + boundsA[1]) * HALF;
        }
        if (boundsB != null) {
            return (boundsB[0] + boundsB[1]) * HALF;
        }
        return 0.0f;
    }

    private static float[] bounds(final float[] xy, final int offset) {
        if (xy == null || xy.length < POINT_STRIDE) {
            return null;
        }
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (int i = offset; i < xy.length; i += POINT_STRIDE) {
            final float v = xy[i];
            if (Float.isFinite(v)) {
                if (v < min) min = v;
                if (v > max) max = v;
            }
        }
        return Float.isFinite(min) && Float.isFinite(max) ? new float[] {min, max} : null;
    }

    private static int[] buildWarpSymmetryMap(final int pointRows, final int pointCols, final int symmetry) {
        final int[] map = new int[pointRows * pointCols];
        for (int r = 0; r < pointRows; r++) {
            for (int c = 0; c < pointCols; c++) {
                final int srcIdx = r * pointCols + c;
                final int dstRow;
                final int dstCol;
                switch (symmetry) {
                    case 0 -> {
                        dstRow = r;
                        dstCol = c;
                    }
                    case 1 -> {
                        dstRow = r;
                        dstCol = pointCols - 1 - c;
                    }
                    case 2 -> {
                        dstRow = pointRows - 1 - r;
                        dstCol = c;
                    }
                    case 3 -> {
                        dstRow = pointRows - 1 - r;
                        dstCol = pointCols - 1 - c;
                    }
                    case 4 -> {
                        dstRow = c;
                        dstCol = r;
                    }
                    case 5 -> {
                        dstRow = c;
                        dstCol = pointCols - 1 - r;
                    }
                    case 6 -> {
                        dstRow = pointRows - 1 - c;
                        dstCol = r;
                    }
                    default -> {
                        dstRow = pointRows - 1 - c;
                        dstCol = pointCols - 1 - r;
                    }
                }
                map[srcIdx] = dstRow * pointCols + dstCol;
            }
        }
        return map;
    }

    private static float[] centroidDelta(final float[] sourceXY, final float[] targetXY) {
        final int count = sourceXY.length / POINT_STRIDE;
        if (count == 0) {
            return new float[] {0.0f, 0.0f};
        }
        double sx = 0.0;
        double sy = 0.0;
        double tx = 0.0;
        double ty = 0.0;
        for (int i = 0; i < sourceXY.length; i += POINT_STRIDE) {
            sx += sourceXY[i];
            sy += sourceXY[i + 1];
            tx += targetXY[i];
            ty += targetXY[i + 1];
        }
        return new float[] {(float) ((tx - sx) / count), (float) ((ty - sy) / count)};
    }

    private static double totalSquaredDistance(
            final float[] reflectedLeft,
            final float[] rightCanvas,
            final int[] map,
            final float shiftX,
            final float shiftY) {
        double sum = 0.0;
        for (int src = 0; src < map.length; src++) {
            final int dst = map[src];
            final double dx = (reflectedLeft[src * POINT_STRIDE] + shiftX) - rightCanvas[dst * POINT_STRIDE];
            final double dy = (reflectedLeft[src * POINT_STRIDE + 1] + shiftY) - rightCanvas[dst * POINT_STRIDE + 1];
            sum += dx * dx + dy * dy;
        }
        return sum;
    }

    private static float normalizeDegrees(final float degrees) {
        float value = degrees % FULL_CIRCLE_DEGREES;
        if (value >= HALF_CIRCLE_DEGREES) {
            value -= FULL_CIRCLE_DEGREES;
        } else if (value < -HALF_CIRCLE_DEGREES) {
            value += FULL_CIRCLE_DEGREES;
        }
        return value;
    }
}
