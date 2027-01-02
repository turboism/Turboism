package dev.turboism.adapter.cubism.optimization.warpdeform.support;

/**
 * Allocation-free primitive math facade for warp grid inversion, Bezier subdivision, and Coons patch evaluation.
 */
public final class WarpDeformMath {

    private WarpDeformMath() {}

    /**
     * Computes horizontal and vertical subdivision counts matching {@code bezier.a} and {@code CBezierGrid}.
     *
     * @param nwX top-left anchor X
     * @param nwY top-left anchor Y
     * @param nwCeX top-left east handle X
     * @param nwCeY top-left east handle Y
     * @param nwCsX top-left south handle X
     * @param nwCsY top-left south handle Y
     * @param neX top-right anchor X
     * @param neY top-right anchor Y
     * @param neCwX top-right west handle X
     * @param neCwY top-right west handle Y
     * @param neCsX top-right south handle X
     * @param neCsY top-right south handle Y
     * @param swX bottom-left anchor X
     * @param swY bottom-left anchor Y
     * @param swCeX bottom-left east handle X
     * @param swCeY bottom-left east handle Y
     * @param swCnX bottom-left north handle X
     * @param swCnY bottom-left north handle Y
     * @param seX bottom-right anchor X
     * @param seY bottom-right anchor Y
     * @param seCwX bottom-right west handle X
     * @param seCwY bottom-right west handle Y
     * @param seCnX bottom-right north handle X
     * @param seCnY bottom-right north handle Y
     * @param offsetPow logarithmic subdivision bias from {@code CBezierGrid.OFF_SET}
     * @param minDiv minimum division count from {@code CBezierGrid.MIN_DIV}
     * @param maxDiv maximum division count from {@code CBezierGrid.MAX_DIV}
     * @return packed division counts {@code (divX << 16) | divY}
     */
    public static int computeCellDivisions(
            final float nwX,
            final float nwY,
            final float nwCeX,
            final float nwCeY,
            final float nwCsX,
            final float nwCsY,
            final float neX,
            final float neY,
            final float neCwX,
            final float neCwY,
            final float neCsX,
            final float neCsY,
            final float swX,
            final float swY,
            final float swCeX,
            final float swCeY,
            final float swCnX,
            final float swCnY,
            final float seX,
            final float seY,
            final float seCwX,
            final float seCwY,
            final float seCnX,
            final float seCnY,
            final int offsetPow,
            final int minDiv,
            final int maxDiv) {
        return WarpDeformBezierMath.computeCellDivisions(
                nwX, nwY, nwCeX, nwCeY, nwCsX, nwCsY, neX, neY, neCwX, neCwY, neCsX, neCsY, swX, swY, swCeX, swCeY,
                swCnX, swCnY, seX, seY, seCwX, seCwY, seCnX, seCnY, offsetPow, minDiv, maxDiv);
    }

    /**
     * Builds the `(divX + 1) * (divY + 1) * 2` corner lattice for one Bezier patch into reusable scratch.
     *
     * <p>Matches {@code bezier.d.b(...)} float arithmetic and Coons-like interior control projection order.</p>
     *
     * @return thread-local scratch array containing row-major XY corners `(row * (divX + 1) + col)`
     * @param nwX the nw x
     * @param nwY the nw y
     * @param nwCeX the nw ce x
     * @param nwCeY the nw ce y
     * @param nwCsX the nw cs x
     * @param nwCsY the nw cs y
     * @param neX the ne x
     * @param neY the ne y
     * @param neCwX the ne cw x
     * @param neCwY the ne cw y
     * @param neCsX the ne cs x
     * @param neCsY the ne cs y
     * @param swX the sw x
     * @param swY the sw y
     * @param swCeX the sw ce x
     * @param swCeY the sw ce y
     * @param swCnX the sw cn x
     * @param swCnY the sw cn y
     * @param seX the se x
     * @param seY the se y
     * @param seCwX the se cw x
     * @param seCwY the se cw y
     * @param seCnX the se cn x
     * @param seCnY the se cn y
     * @param divX the div x
     * @param divY the div y
     */
    public static float[] buildPatchCornerLattice(
            final float nwX,
            final float nwY,
            final float nwCeX,
            final float nwCeY,
            final float nwCsX,
            final float nwCsY,
            final float neX,
            final float neY,
            final float neCwX,
            final float neCwY,
            final float neCsX,
            final float neCsY,
            final float swX,
            final float swY,
            final float swCeX,
            final float swCeY,
            final float swCnX,
            final float swCnY,
            final float seX,
            final float seY,
            final float seCwX,
            final float seCwY,
            final float seCnX,
            final float seCnY,
            final int divX,
            final int divY) {
        return WarpDeformBezierMath.buildPatchCornerLattice(
                nwX, nwY, nwCeX, nwCeY, nwCsX, nwCsY, neX, neY, neCwX, neCwY, neCsX, neCsY, swX, swY, swCeX, swCeY,
                swCnX, swCnY, seX, seY, seCwX, seCwY, seCnX, seCnY, divX, divY);
    }

    /**
     * Evaluates a local `(u, v)` coordinate against the lattice built by {@link #buildPatchCornerLattice}.
     *
     * @param lattice corner lattice produced by {@link #buildPatchCornerLattice}
     * @param divX patch X division count
     * @param divY patch Y division count
     * @param lu patch-local horizontal coordinate in {@code [0, 1]}
     * @param lv patch-local vertical coordinate in {@code [0, 1]}
     * @param out destination float buffer
     * @param outOffset offset into {@code out}
     */
    public static void evaluatePatchLatticePoint(
            final float[] lattice,
            final int divX,
            final int divY,
            final float lu,
            final float lv,
            final float[] out,
            final int outOffset) {
        WarpDeformBezierMath.evaluatePatchLatticePoint(lattice, divX, divY, lu, lv, out, outOffset);
    }

    /**
     * Scans a simple grid of quad cells to find normalized `(u, v)` coordinates for `(x, y)`.
     *
     * <p>Matches {@code CSimpleGrid.get01_ex_quad} exact scan order and optional nearest-target mode
     * with zero heap allocations.</p>
     *
     * @param points grid vertex array `(row * (col + 1) + ix) * 2`
     * @param col grid column count
     * @param row grid row count
     * @param x query X coordinate
     * @param y query Y coordinate
     * @param targetX preferred normalized X when {@code hasTarget} is true
     * @param targetY preferred normalized Y when {@code hasTarget} is true
     * @param hasTarget whether multiple hits pick the candidate closest to {@code (targetX, targetY)}
     * @param out destination length-2 float array
     * @return {@code out} when inside any grid quad, otherwise {@code null}
     */
    public static float[] get01ExQuad(
            final float[] points,
            final int col,
            final int row,
            final float x,
            final float y,
            final float targetX,
            final float targetY,
            final boolean hasTarget,
            final float[] out) {
        return WarpDeformBezierMath.get01ExQuad(points, col, row, x, y, targetX, targetY, hasTarget, out);
    }

    /**
     * Solves bilinear cell inverse parameters `(u, v)` in `[-tol, 1 + tol]` matching {@code grid.d.b}.
     *
     * @param x0 corner `(0, 0)` X
     * @param y0 corner `(0, 0)` Y
     * @param x1 corner `(1, 0)` X
     * @param y1 corner `(1, 0)` Y
     * @param x2 corner `(0, 1)` X
     * @param y2 corner `(0, 1)` Y
     * @param x3 corner `(1, 1)` X
     * @param y3 corner `(1, 1)` Y
     * @param px query X
     * @param py query Y
     * @param out length-2 destination array receiving cell-local `(u, v)` on match
     * @return {@code true} when a valid root inside `[-tol, 1 + tol]` is found
     */
    public static boolean solveBilinearQuad(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double x3,
            final double y3,
            final double px,
            final double py,
            final float[] out) {
        return WarpDeformBezierMath.solveBilinearQuad(x0, y0, x1, y1, x2, y2, x3, y3, px, py, out);
    }

    /**
     * Evaluates a Coons-blended cubic Bezier patch matching {@code extension.a.f.a(c, c, c, c, float, float)}.
     *
     * @param gridPts packed patch control points with {@value WarpDeformCoonsMath#COONS_CTRL_STRIDE} floats per node
     * @param nwIdx flattened node index of the top-left corner
     * @param neIdx flattened node index of the top-right corner
     * @param swIdx flattened node index of the bottom-left corner
     * @param seIdx flattened node index of the bottom-right corner
     * @param u normalized patch U coordinate
     * @param v normalized patch V coordinate
     * @param out two-element output {@code [x, y]}
     */
    public static void evalCoonsPatch(
            final float[] gridPts,
            final int nwIdx,
            final int neIdx,
            final int swIdx,
            final int seIdx,
            final float u,
            final float v,
            final float[] out) {
        WarpDeformCoonsMath.evalCoonsPatch(gridPts, nwIdx, neIdx, swIdx, seIdx, u, v, out);
    }

    /**
     * Inverts a Coons Bezier patch using the 2D Nelder-Mead solver matching {@code extension.a.f.a(..., GVector2, float, float)}.
     *
     * @param gridPts packed patch control points with {@value WarpDeformCoonsMath#COONS_CTRL_STRIDE} floats per node
     * @param nwIdx flattened node index of the top-left corner
     * @param neIdx flattened node index of the top-right corner
     * @param swIdx flattened node index of the bottom-left corner
     * @param seIdx flattened node index of the bottom-right corner
     * @param targetX target deformed canvas X
     * @param targetY target deformed canvas Y
     * @param u0 initial U guess
     * @param v0 initial V guess
     * @param outUVResidual four-element output {@code [u, v, residualX, residualY]}
     */
    public static void invertCoonsPatch(
            final float[] gridPts,
            final int nwIdx,
            final int neIdx,
            final int swIdx,
            final int seIdx,
            final float targetX,
            final float targetY,
            final float u0,
            final float v0,
            final float[] outUVResidual) {
        WarpDeformCoonsMath.invertCoonsPatch(
                gridPts, nwIdx, neIdx, swIdx, seIdx, targetX, targetY, u0, v0, outUVResidual);
    }

    /**
     * Evaluates a spline-interpolated warp grid matching {@code extension.a.f.a(float[], int, int, float, float)}.
     *
     * @return {@code true} when {@code out[0..1]} was written; {@code false} to fall back to host error checks
     * @param points the points
     * @param col the col
     * @param row the row
     * @param u the u-coordinate
     * @param v the v-coordinate
     * @param out the out
     */
    public static boolean evalBicubicGrid(
            final float[] points, final int col, final int row, final float u, final float v, final float[] out) {
        return WarpDeformCoonsMath.evalBicubicGrid(points, col, row, u, v, out);
    }

    /**
     * Evaluates an entire control-point drag batch matching {@code extension.a.d.a(d, i, i, int, int, float[])}.
     *
     * <p>Writes transformed {@code [x, y]} pairs into {@code outPositions} and updated {@code [u, v]}
     * parameters into {@code outParams} in strict row-major order.</p>
     *
     * @param oldGridPts the old grid pts
     * @param oldCol the old col
     * @param oldRow the old row
     * @param newGridPts the new grid pts
     * @param newCol the new col
     * @param newRow the new row
     * @param prevParams the prev params
     * @param wCol the w col
     * @param wRow the w row
     * @param deformedPoints the deformed points
     * @param outParams the out params
     * @param outPositions the out positions
     */
    public static void evaluateExtensionDragBatch(
            final float[] oldGridPts,
            final int oldCol,
            final int oldRow,
            final float[] newGridPts,
            final int newCol,
            final int newRow,
            final float[] prevParams,
            final int wCol,
            final int wRow,
            final float[] deformedPoints,
            final float[] outParams,
            final float[] outPositions) {
        WarpDeformCoonsMath.evaluateExtensionDragBatch(
                oldGridPts,
                oldCol,
                oldRow,
                newGridPts,
                newCol,
                newRow,
                prevParams,
                wCol,
                wRow,
                deformedPoints,
                outParams,
                outPositions);
    }
}
