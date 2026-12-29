package dev.turboism.plugin.turbomesh.domain.features;

import dev.turboism.plugin.turbomesh.domain.model.DomainMask;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry/texture-independent feature analysis over one shape mask: a chamfer distance
 * field, multi-scale boundary corner detection, a mask structure-tensor direction field, and the
 * assembled vertex-interest density field. Everything is deterministic array math — the same
 * mask and options always produce the same analysis.
 */
public final class MeshFeatureAnalyzer {

    /**
     * One protected boundary corner: ring index, ring vertex index, position, sharpest scale.
     *
     * @param ring the ring
     * @param vertex the vertex
     * @param at the at
     * @param turn the turn
     * @param scale the scale
     */
    public record Corner(int ring, int vertex, Point2 at, double turn, int scale) {}

    /**
     * Complete analysis snapshot for one mask. Arrays are cell-indexed ({@code y * width + x}).
     *
     * @param mask the mask
     * @param density the density
     * @param direction the direction
     * @param coherence the coherence
     * @param textureEdge the texture edge
     * @param cornerDistanceCells the corner distance cells
     * @param corners the corners
     */
    public record Analysis(
            DomainMask mask,
            float[] density,
            float[] direction,
            float[] coherence,
            float[] textureEdge,
            float[] cornerDistanceCells,
            List<List<Corner>> corners) {

        /**
         * Local material width in UV units: twice the distance to the nearest empty cell.
         *
         * @param cell the cell
         * @return the width at cell
         */
        public double widthAtCell(final int cell) {
            return 2.0 * mask.distanceTransform()[cell] * mask.cellUv();
        }
    }

    private MeshFeatureAnalyzer() {}

    /**
     * Runs the full analysis. {@code rings} are the closed boundary polylines (not repeating the
     * first vertex) of the shape being placed.
     *
     * @param mask the mask
     * @param rings the rings
     * @param options the options
     * @return the analyze
     */
    public static Analysis analyze(
            final DomainMask mask, final List<List<Point2>> rings, final FeatureOptions options) {
        final int w = mask.width();
        final int h = mask.height();
        final int n = w * h;
        final float[] dist = mask.distanceTransform();
        final double cellUv = mask.cellUv();

        // 1. Multi-scale corner detection per ring.
        final List<List<Corner>> corners = new ArrayList<>(rings.size());
        final boolean[] cornerCell = new boolean[n];
        for (int r = 0; r < rings.size(); r++) {
            final List<Corner> detected = detectCorners(r, rings.get(r), options);
            corners.add(detected);
            for (final Corner c : detected) {
                final int cell = mask.cellAtUv(c.at().x(), c.at().y());
                if (cell >= 0) {
                    markNeighborhood(cornerCell, cell, w, h, 1);
                }
            }
        }

        // 2. Corner proximity field: chamfer distance to any corner-marked cell.
        final float[] cornerDist = chamfer(cornerCell, w, h);

        // 3. Direction field. The mask structure tensor gives the alpha-silhouette direction;
        //    pixel-sourced masks additionally contribute a texture structure tensor over Lab
        //    gradients, which wins wherever its coherence is higher (artwork edges beat the
        //    occupancy silhouette at describing local artwork direction).
        final int n2 = w * h;
        final float[] direction = new float[n2];
        final float[] coherence = new float[n2];
        structureTensor(mask, direction, coherence);
        final float[] textureEdge = new float[n2];
        if (mask.hasTextureChannels() && options.weightTexture() > 0.0) {
            textureTensor(mask, direction, coherence, textureEdge, options);
        }

        // 4. Density assembly.
        final float[] density = new float[n2];
        final double bandCells = Math.max(1.0, options.boundaryBandUv() / cellUv);
        final double cornerBandCells = Math.max(1.0, options.cornerBandUv() / cellUv);
        final double narrowCells = options.narrowWidthUv() / cellUv;
        for (int c = 0; c < n2; c++) {
            if (!mask.solidCell(c)) {
                continue;
            }
            final double boundary = Math.exp(-dist[c] / bandCells);
            final double corner = Math.exp(-cornerDist[c] / cornerBandCells);
            final double widthUv = 2.0 * dist[c] * cellUv;
            final double narrow = Math.max(0.0, Math.min(1.0, 1.0 - widthUv / options.narrowWidthUv()));
            double d = options.baseDensity()
                    + options.weightBoundary() * boundary
                    + options.weightCorner() * corner
                    + options.weightNarrow() * narrow
                    + options.weightTexture() * textureEdge[c];
            density[c] = (float) Math.max(0.0, Math.min(1.0, d));
        }
        return new Analysis(mask, density, direction, coherence, textureEdge, cornerDist, corners);
    }

    /**
     * Multi-scale corner detection: a vertex is a corner when the chordal turn over a window of
     * {@code scale} vertices on both sides exceeds the threshold; the finest qualifying scale
     * wins, and neighbors within that scale are suppressed as one corner cluster.
     */
    static List<Corner> detectCorners(final int ring, final List<Point2> poly, final FeatureOptions options) {
        final int n = poly.size();
        final List<Corner> out = new ArrayList<>();
        if (n < 5) {
            return out;
        }
        final Corner[] best = new Corner[n];
        for (int scale = 1; scale <= options.cornerScales(); scale++) {
            if (2 * scale + 1 > n) {
                break;
            }
            for (int i = 0; i < n; i++) {
                if (best[i] != null) {
                    continue; // already claimed by a finer scale
                }
                final Point2 prev = poly.get((i - scale + n) % n);
                final Point2 cur = poly.get(i);
                final Point2 next = poly.get((i + scale) % n);
                final double ux = cur.x() - prev.x();
                final double uy = cur.y() - prev.y();
                final double vx = next.x() - cur.x();
                final double vy = next.y() - cur.y();
                final double lu = Math.hypot(ux, uy);
                final double lv = Math.hypot(vx, vy);
                if (lu < 1.0e-9 || lv < 1.0e-9) {
                    continue;
                }
                final double turn = Math.acos(Math.max(-1.0, Math.min(1.0, (ux * vx + uy * vy) / (lu * lv))));
                if (turn < options.cornerTurnRadians()) {
                    continue;
                }
                best[i] = new Corner(ring, i, cur, turn, scale);
            }
        }
        // Non-maximum suppression: within `scale` vertices of an accepted corner, drop weaker ones.
        final boolean[] dropped = new boolean[n];
        for (int i = 0; i < n; i++) {
            final Corner c = best[i];
            if (c == null || dropped[i]) {
                continue;
            }
            for (int k = 1; k <= c.scale() && k < n; k++) {
                dropped[(i + k) % n] = true;
                dropped[(i - k + n) % n] = true;
            }
            out.add(c);
        }
        out.sort((a, b) -> Integer.compare(a.vertex(), b.vertex()));
        return out;
    }

    /** Gradient-structure tensor over the solid field; direction = feature-line orientation. */
    private static void structureTensor(final DomainMask mask, final float[] direction, final float[] coherence) {
        final int w = mask.width();
        final int h = mask.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        final int window = 3;
        final int[] rowA = new int[w];
        final int[] rowB = new int[w];
        final int[] rowD = new int[w];
        final int[] rowCnt = new int[w];
        final int[][] horizA = new int[window][w];
        final int[][] horizB = new int[window][w];
        final int[][] horizD = new int[window][w];
        final int[][] horizCnt = new int[window][w];

        int nextRow = 0;
        for (int y = 0; y < h; y++) {
            final int neededMaxRow = Math.min(h - 1, y + 1);
            while (nextRow <= neededMaxRow) {
                computeStructureRow(mask, w, h, nextRow, rowA, rowB, rowD, rowCnt);
                final int slot = nextRow % window;
                boxSumHorizontalRadius1(rowA, horizA[slot], w);
                boxSumHorizontalRadius1(rowB, horizB[slot], w);
                boxSumHorizontalRadius1(rowD, horizD[slot], w);
                boxSumHorizontalRadius1(rowCnt, horizCnt[slot], w);
                nextRow++;
            }
            final int s0 = Math.max(0, y - 1) % window;
            final int s1 = y % window;
            final int s2 = Math.min(h - 1, y + 1) % window;
            final int[] ha0 = horizA[s0];
            final int[] ha1 = horizA[s1];
            final int[] ha2 = horizA[s2];
            final int[] hb0 = horizB[s0];
            final int[] hb1 = horizB[s1];
            final int[] hb2 = horizB[s2];
            final int[] hd0 = horizD[s0];
            final int[] hd1 = horizD[s1];
            final int[] hd2 = horizD[s2];
            final int[] hc0 = horizCnt[s0];
            final int[] hc1 = horizCnt[s1];
            final int[] hc2 = horizCnt[s2];
            final int rowOffset = y * w;
            for (int x = 0; x < w; x++) {
                final int c = rowOffset + x;
                if (!mask.solidCell(c)) {
                    continue;
                }
                final int count = hc0[x] + hc1[x] + hc2[x];
                if (count == 0) {
                    continue;
                }
                final double invCount = 1.0 / count;
                final double a = (ha0[x] + ha1[x] + ha2[x]) * invCount;
                final double b = (hb0[x] + hb1[x] + hb2[x]) * invCount;
                final double d = (hd0[x] + hd1[x] + hd2[x]) * invCount;
                final double trace = a + d;
                if (trace < 1.0e-12) {
                    continue; // flat interior: no direction signal
                }
                final double disc = Math.sqrt(Math.max(0.0, (a - d) * (a - d) + 4.0 * b * b));
                final double lambda1 = (trace + disc) * 0.5;
                final double lambda2 = Math.max(0.0, (trace - disc) * 0.5);
                final float coh = (float) ((lambda1 - lambda2) / (lambda1 + lambda2));
                coherence[c] = coh;
                if (b == 0.0 && a >= d) {
                    // Dominant gradient along x: feature lines run vertically.
                    direction[c] = (float) (Math.PI / 2.0);
                } else if (b == 0.0) {
                    direction[c] = 0.0f;
                } else {
                    // Dominant gradient eigenvector angle, rotated 90 degrees onto the line.
                    final double theta = 0.5 * Math.atan2(2.0 * b, a - d) + Math.PI / 2.0;
                    direction[c] = (float) theta;
                }
            }
        }
    }

    private static void computeStructureRow(
            final DomainMask mask,
            final int w,
            final int h,
            final int y,
            final int[] rowA,
            final int[] rowB,
            final int[] rowD,
            final int[] rowCnt) {
        final int rowOffset = y * w;
        final boolean hasAbove = y > 0;
        final boolean hasBelow = y + 1 < h;
        for (int x = 0; x < w; x++) {
            final int c = rowOffset + x;
            if (!mask.solidCell(c)) {
                rowA[x] = 0;
                rowB[x] = 0;
                rowD[x] = 0;
                rowCnt[x] = 0;
                continue;
            }
            final int sx = (x + 1 < w && mask.solidCell(c + 1) ? 1 : 0) - (x > 0 && mask.solidCell(c - 1) ? 1 : 0);
            final int sy = (hasBelow && mask.solidCell(c + w) ? 1 : 0) - (hasAbove && mask.solidCell(c - w) ? 1 : 0);
            rowA[x] = sx * sx;
            rowB[x] = sx * sy;
            rowD[x] = sy * sy;
            rowCnt[x] = 1;
        }
    }

    /** Edge-clamped 1D horizontal box sum with radius 1 (3-tap window). */
    static void boxSumHorizontalRadius1(final int[] in, final int[] out, final int w) {
        if (w == 1) {
            out[0] = 3 * in[0];
            return;
        }
        out[0] = 2 * in[0] + in[1];
        for (int x = 1; x < w - 1; x++) {
            out[x] = in[x - 1] + in[x] + in[x + 1];
        }
        out[w - 1] = in[w - 2] + 2 * in[w - 1];
    }

    /**
     * Texture structure tensor over perceptual Lab gradients plus a multi-scale luminance edge
     * score. Tensor direction overwrites the mask tensor where the texture coherence is higher;
     * the edge score feeds the density field as a soft signal only — artwork edges never become
     * hard constraints on their own.
     */
    private static void textureTensor(
            final DomainMask mask,
            final float[] direction,
            final float[] coherence,
            final float[] textureEdge,
            final FeatureOptions options) {
        final int w = mask.width();
        final int h = mask.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        final int n = w * h;
        // Perceptual Lab per solid cell (D65); gradients of L dominate, a/b weight colour edges.
        final float[] lum = new float[n];
        final float[] aa = new float[n];
        final float[] bb = new float[n];
        final float[] labBuf = new float[3];
        boolean anyTexture = false;
        for (int c = 0; c < n; c++) {
            if (!mask.solidCell(c)) {
                continue;
            }
            final int rgb = mask.rgbAtCell(c);
            srgb8ToLab((rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF, labBuf, 0);
            lum[c] = labBuf[0];
            aa[c] = labBuf[1];
            bb[c] = labBuf[2];
            anyTexture = true;
        }
        if (!anyTexture) {
            return;
        }
        // Lab L spans [0, 100]; textureContrast is normalized so the default 0.25 saturates the
        // edge score near a ~10 L-unit-per-cell gradient (crisp artwork edge) and leaves gentle
        // shading gradients well below it.
        final float contrastRef = (float) (options.textureContrast() * 40.0);
        final int window = 5;
        final double[] rowA = new double[w];
        final double[] rowB = new double[w];
        final double[] rowD = new double[w];
        final int[] rowCnt = new int[w];
        final double[][] horizA = new double[window][w];
        final double[][] horizB = new double[window][w];
        final double[][] horizD = new double[window][w];
        final int[][] horizCnt = new int[window][w];

        int nextRow = 0;
        for (int y = 0; y < h; y++) {
            final int neededMaxRow = Math.min(h - 1, y + 2);
            while (nextRow <= neededMaxRow) {
                computeTextureRow(mask, lum, aa, bb, w, h, nextRow, contrastRef, textureEdge, rowA, rowB, rowD, rowCnt);
                final int slot = nextRow % window;
                boxSumHorizontalRadius2(rowA, horizA[slot], w);
                boxSumHorizontalRadius2(rowB, horizB[slot], w);
                boxSumHorizontalRadius2(rowD, horizD[slot], w);
                boxSumHorizontalRadius2(rowCnt, horizCnt[slot], w);
                nextRow++;
            }
            final int s0 = Math.max(0, y - 2) % window;
            final int s1 = Math.max(0, y - 1) % window;
            final int s2 = y % window;
            final int s3 = Math.min(h - 1, y + 1) % window;
            final int s4 = Math.min(h - 1, y + 2) % window;
            final double[] ha0 = horizA[s0];
            final double[] ha1 = horizA[s1];
            final double[] ha2 = horizA[s2];
            final double[] ha3 = horizA[s3];
            final double[] ha4 = horizA[s4];
            final double[] hb0 = horizB[s0];
            final double[] hb1 = horizB[s1];
            final double[] hb2 = horizB[s2];
            final double[] hb3 = horizB[s3];
            final double[] hb4 = horizB[s4];
            final double[] hd0 = horizD[s0];
            final double[] hd1 = horizD[s1];
            final double[] hd2 = horizD[s2];
            final double[] hd3 = horizD[s3];
            final double[] hd4 = horizD[s4];
            final int[] hc0 = horizCnt[s0];
            final int[] hc1 = horizCnt[s1];
            final int[] hc2 = horizCnt[s2];
            final int[] hc3 = horizCnt[s3];
            final int[] hc4 = horizCnt[s4];
            final int rowOffset = y * w;
            for (int x = 0; x < w; x++) {
                final int c = rowOffset + x;
                if (!mask.solidCell(c)) {
                    continue;
                }
                final int count = hc0[x] + hc1[x] + hc2[x] + hc3[x] + hc4[x];
                if (count == 0) {
                    continue;
                }
                final double invCount = 1.0 / count;
                final double ta = (ha0[x] + ha1[x] + ha2[x] + ha3[x] + ha4[x]) * invCount;
                final double tb = (hb0[x] + hb1[x] + hb2[x] + hb3[x] + hb4[x]) * invCount;
                final double td = (hd0[x] + hd1[x] + hd2[x] + hd3[x] + hd4[x]) * invCount;
                final double trace = ta + td;
                if (trace < 1.0e-12) {
                    continue;
                }
                final double disc = Math.sqrt(Math.max(0.0, (ta - td) * (ta - td) + 4.0 * tb * tb));
                final double lambda1 = (trace + disc) * 0.5;
                final double lambda2 = Math.max(0.0, (trace - disc) * 0.5);
                final float coh = (float) ((lambda1 - lambda2) / (lambda1 + lambda2));
                if (coh > coherence[c]) {
                    coherence[c] = coh;
                    direction[c] = tb == 0.0 && ta >= td
                            ? (float) (Math.PI / 2.0)
                            : (float) (0.5 * Math.atan2(2.0 * tb, ta - td) + Math.PI / 2.0);
                }
            }
        }
    }

    private static void computeTextureRow(
            final DomainMask mask,
            final float[] lum,
            final float[] aa,
            final float[] bb,
            final int w,
            final int h,
            final int y,
            final float contrastRef,
            final float[] textureEdge,
            final double[] rowA,
            final double[] rowB,
            final double[] rowD,
            final int[] rowCnt) {
        final int rowOffset = y * w;
        for (int x = 0; x < w; x++) {
            final int c = rowOffset + x;
            if (!mask.solidCell(c)) {
                rowA[x] = 0.0;
                rowB[x] = 0.0;
                rowD[x] = 0.0;
                rowCnt[x] = 0;
                continue;
            }
            // Two-scale Lab gradient: plain Sobel plus a 2-step Sobel (coarser structures).
            final float lumGx = labGrad(lum, w, h, x, y, 1, 0);
            final float lumGy = labGrad(lum, w, h, x, y, 0, 1);
            final float gx = lumGx + labGrad(aa, w, h, x, y, 1, 0) + labGrad(bb, w, h, x, y, 1, 0);
            final float gy = lumGy + labGrad(aa, w, h, x, y, 0, 1) + labGrad(bb, w, h, x, y, 0, 1);
            final float g2x =
                    labGrad(lum, w, h, x, y, 2, 0) + labGrad(aa, w, h, x, y, 2, 0) + labGrad(bb, w, h, x, y, 2, 0);
            final float g2y =
                    labGrad(lum, w, h, x, y, 0, 2) + labGrad(aa, w, h, x, y, 0, 2) + labGrad(bb, w, h, x, y, 0, 2);
            final float mag = (float) Math.hypot(gx, gy);
            final float mag2 = (float) Math.hypot(g2x, g2y) * 0.5f;
            textureEdge[c] = (float) Math.max(0.0, Math.min(1.0, Math.max(mag, mag2) / contrastRef));
            rowA[x] = (double) lumGx * lumGx;
            rowB[x] = (double) lumGx * lumGy;
            rowD[x] = (double) lumGy * lumGy;
            rowCnt[x] = 1;
        }
    }

    /** Edge-clamped 1D horizontal box sum with radius 2 (5-tap window) for doubles. */
    static void boxSumHorizontalRadius2(final double[] in, final double[] out, final int w) {
        if (w < 5) {
            for (int x = 0; x < w; x++) {
                final int xm2 = Math.max(0, x - 2);
                final int xm1 = Math.max(0, x - 1);
                final int xp1 = Math.min(w - 1, x + 1);
                final int xp2 = Math.min(w - 1, x + 2);
                out[x] = in[xm2] + in[xm1] + in[x] + in[xp1] + in[xp2];
            }
            return;
        }
        out[0] = in[0] + in[0] + in[0] + in[1] + in[2];
        out[1] = in[0] + in[0] + in[1] + in[2] + in[3];
        for (int x = 2; x < w - 2; x++) {
            out[x] = in[x - 2] + in[x - 1] + in[x] + in[x + 1] + in[x + 2];
        }
        out[w - 2] = in[w - 4] + in[w - 3] + in[w - 2] + in[w - 1] + in[w - 1];
        out[w - 1] = in[w - 3] + in[w - 2] + in[w - 1] + in[w - 1] + in[w - 1];
    }

    /** Edge-clamped 1D horizontal box sum with radius 2 (5-tap window) for ints. */
    static void boxSumHorizontalRadius2(final int[] in, final int[] out, final int w) {
        if (w < 5) {
            for (int x = 0; x < w; x++) {
                final int xm2 = Math.max(0, x - 2);
                final int xm1 = Math.max(0, x - 1);
                final int xp1 = Math.min(w - 1, x + 1);
                final int xp2 = Math.min(w - 1, x + 2);
                out[x] = in[xm2] + in[xm1] + in[x] + in[xp1] + in[xp2];
            }
            return;
        }
        out[0] = 3 * in[0] + in[1] + in[2];
        out[1] = 2 * in[0] + in[1] + in[2] + in[3];
        for (int x = 2; x < w - 2; x++) {
            out[x] = in[x - 2] + in[x - 1] + in[x] + in[x + 1] + in[x + 2];
        }
        out[w - 2] = in[w - 4] + in[w - 3] + in[w - 2] + 2 * in[w - 1];
        out[w - 1] = in[w - 3] + in[w - 2] + 3 * in[w - 1];
    }

    /** Central-difference Lab-channel gradient times 0.5 at a given step. */
    private static float labGrad(
            final float[] channel, final int w, final int h, final int x, final int y, final int sx, final int sy) {
        final int x1 = Math.max(0, Math.min(w - 1, x + sx));
        final int y1 = Math.max(0, Math.min(h - 1, y + sy));
        final int x0 = Math.max(0, Math.min(w - 1, x - sx));
        final int y0 = Math.max(0, Math.min(h - 1, y - sy));
        return (channel[y1 * w + x1] - channel[y0 * w + x0]) * 0.5f;
    }

    private static final int SRGB_CHANNEL_LEVELS = 256;
    private static final double[] SRGB_LINEAR_LUT = buildSrgbLinearLut();

    private static double[] buildSrgbLinearLut() {
        final double[] lut = new double[SRGB_CHANNEL_LEVELS];
        for (int i = 0; i < SRGB_CHANNEL_LEVELS; i++) {
            lut[i] = linearize(i / 255.0f);
        }
        return lut;
    }

    /**
     * Converts normalized sRGB channels to D65 CIELAB in a new array.
     *
     * @param r the r value
     * @param g the g value
     * @param b the b value
     * @return the srgb to lab
     */
    public static float[] srgbToLab(final float r, final float g, final float b) {
        final float[] out = new float[3];
        srgbToLab(r, g, b, out, 0);
        return out;
    }

    /**
     * Writes D65 CIELAB coordinates for normalized sRGB channels without allocating.
     *
     * @param r the r value
     * @param g the g value
     * @param b the b value
     * @param out the out
     * @param offset the offset
     */
    public static void srgbToLab(final float r, final float g, final float b, final float[] out, final int offset) {
        linearRgbToLab(linearize(r), linearize(g), linearize(b), out, offset);
    }

    /**
     * Writes D65 CIELAB coordinates for 8-bit sRGB channels using the precomputed LUT.
     *
     * @param r8 the r8
     * @param g8 the g8
     * @param b8 the b8
     * @param out the out
     * @param offset the offset
     */
    public static void srgb8ToLab(final int r8, final int g8, final int b8, final float[] out, final int offset) {
        linearRgbToLab(SRGB_LINEAR_LUT[r8 & 0xFF], SRGB_LINEAR_LUT[g8 & 0xFF], SRGB_LINEAR_LUT[b8 & 0xFF], out, offset);
    }

    private static void linearRgbToLab(
            final double lr, final double lg, final double lb, final float[] out, final int offset) {
        final double x = (0.4124564 * lr + 0.3575761 * lg + 0.1804375 * lb) / 0.95047;
        final double y = 0.2126729 * lr + 0.7151522 * lg + 0.0721750 * lb;
        final double z = (0.0193339 * lr + 0.1191920 * lg + 0.9503041 * lb) / 1.08883;
        final double fx = fLab(x);
        final double fy = fLab(y);
        final double fz = fLab(z);
        out[offset] = (float) (116.0 * fy - 16.0);
        out[offset + 1] = (float) (500.0 * (fx - fy));
        out[offset + 2] = (float) (200.0 * (fy - fz));
    }

    private static double linearize(final double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static double fLab(final double t) {
        return t > 0.008856 ? Math.cbrt(t) : (903.3 * t + 16.0) / 116.0;
    }

    private static void markNeighborhood(
            final boolean[] cells, final int cell, final int w, final int h, final int radius) {
        final int cx = cell % w;
        final int cy = cell / w;
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                final int x = cx + dx;
                final int y = cy + dy;
                if (x >= 0 && y >= 0 && x < w && y < h) {
                    cells[y * w + x] = true;
                }
            }
        }
    }

    /** Two-pass chamfer distance in cell units to the nearest marked cell. */
    static float[] chamfer(final boolean[] marked, final int w, final int h) {
        final float inf = Float.MAX_VALUE / 4;
        final float[] dist = new float[w * h];
        for (int i = 0; i < dist.length; i++) {
            dist[i] = marked[i] ? 0f : inf;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                relax(dist, w, h, x, y, -1, 0, 1f);
                relax(dist, w, h, x, y, 0, -1, 1f);
                relax(dist, w, h, x, y, -1, -1, 1.4142135f);
                relax(dist, w, h, x, y, 1, -1, 1.4142135f);
            }
        }
        for (int y = h - 1; y >= 0; y--) {
            for (int x = w - 1; x >= 0; x--) {
                relax(dist, w, h, x, y, 1, 0, 1f);
                relax(dist, w, h, x, y, 0, 1, 1f);
                relax(dist, w, h, x, y, 1, 1, 1.4142135f);
                relax(dist, w, h, x, y, -1, 1, 1.4142135f);
            }
        }
        return dist;
    }

    private static void relax(
            final float[] dist,
            final int w,
            final int h,
            final int x,
            final int y,
            final int dx,
            final int dy,
            final float cost) {
        final int nx = x + dx;
        final int ny = y + dy;
        if (nx < 0 || ny < 0 || nx >= w || ny >= h) {
            return;
        }
        final int i = y * w + x;
        final int j = ny * w + nx;
        if (dist[j] + cost < dist[i]) {
            dist[i] = dist[j] + cost;
        }
    }
}
