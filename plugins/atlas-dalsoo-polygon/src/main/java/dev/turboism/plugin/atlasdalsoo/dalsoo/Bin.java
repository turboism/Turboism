/*
 * Ported from whitegreen/Dalsoo-Bin-Packing (https://github.com/whitegreen/Dalsoo-Bin-Packing),
 * MIT License, Copyright (c) 2018 Hao Hua. See LICENSE and NOTICE in this module.
 * Algorithms adapted from Abeysooriya 2018 and Dalalah 2014 by the upstream project.
 *
 * Turboism extensions: per-poly rotation candidate lists (issued/quarter/free),
 * pre-placed fixed-position obstacles, progress callbacks and cancellation.
 * Overlap tests compare buffered outlines on both sides (margin/2 each) instead of
 * upstream's buffered-candidate vs raw-placed test, which keeps the same
 * minimum-distance guarantee symmetrically.
 */
package dev.turboism.plugin.atlasdalsoo.dalsoo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Single rectangular bin; packs pending polygons around already placed ones. */
final class Bin {

    private static final double AREA_SC = 1E-6;
    private static final int GRID_DIV = 32;

    private final List<PackedPoly> packedPolys = new ArrayList<>();
    private final List<PackedPoly> pendingPolys = new ArrayList<>();
    // Candidates belong to polygon identity, never its position in the area-sorted list.
    private final Map<Integer, double[][]> perPolyTrigos = new HashMap<>();
    private final List<List<PackedPoly>> grid;
    private final StrictRingIndex candidateIndex = new StrictRingIndex();
    private StrictRingIndex[] rotationIndexes = new StrictRingIndex[0];
    private double[][] rotationCentroids = new double[0][];
    private int queryStamp;
    private Convex cntConvex;

    // Reusable per-candidate scratch buffers; never aliased into results or placed polygons.
    private final double[] scratchCossin = new double[2];
    private final double[] scratchRotBb = new double[4];
    private final double[] scratchCandidateBb = new double[4];
    private final double[] scratchCenter = new double[2];
    private final Convex trialConvex = new Convex();
    private final Convex bestConvex = new Convex();

    // Unique Dalalah contact vertices maintained incrementally in placement order.
    private final Set<Contact> seenContacts = new HashSet<>();
    private double[] contactXs = new double[64];
    private double[] contactYs = new double[64];
    private int contactCount;

    private final double binWidth;
    private final double binHeight;
    private final double preferX;
    private final double cellWidth;
    private final double cellHeight;
    private final int gridW;
    private final int gridH;
    private final BooleanSupplier cancelled;
    private final IntConsumer progress;
    private final int candidateVertexLimit;

    /**
     * @param polys        source polygons (locked items keep their issued transform)
     * @param obstacles    already-placed polygons in bin space (never moved)
     * @param trigos       per-poly rotation candidates, same order as {@code polys}
     * @param width        bin width
     * @param height       bin height
     * @param hSkew        horizontal packing preference {@code [0..1]}
     * @param cancelled    cooperative cancellation probe
     * @param progress     called with the packed-item count after each placement
     */
    Bin(
            final List<SourcePoly> polys,
            final List<PackedPoly> obstacles,
            final List<double[][]> trigos,
            final double width,
            final double height,
            final double hSkew,
            final Double segmentMaxLength,
            final BooleanSupplier cancelled,
            final IntConsumer progress,
            final int candidateVertexLimit) {
        if (hSkew < 0 || hSkew > 1) {
            throw new IllegalArgumentException("hSkew must be in [0,1]");
        }
        for (int i = 0; i < polys.size(); i++) {
            final SourcePoly sp = polys.get(i);
            pendingPolys.add(new PackedPoly(sp.id, sp.inpts, sp.outpts, segmentMaxLength));
            perPolyTrigos.put(sp.id, trigos.get(i));
        }
        this.candidateVertexLimit = candidateVertexLimit;
        this.preferX = hSkew;
        this.binWidth = width;
        this.binHeight = height;
        this.cellWidth = Math.max(1.0, width / GRID_DIV);
        this.cellHeight = Math.max(1.0, height / GRID_DIV);
        this.gridW = Math.max(1, (int) Math.ceil(width / cellWidth));
        this.gridH = Math.max(1, (int) Math.ceil(height / cellHeight));
        this.grid = new ArrayList<>(Collections.nCopies(gridW * gridH, null));
        this.cancelled = cancelled == null ? () -> false : cancelled;
        this.progress = progress == null ? i -> {} : progress;
        if (obstacles != null) {
            for (final PackedPoly obstacle : obstacles) {
                packedPolys.add(obstacle);
                gridInsert(obstacle);
                addContactVertices(obstacle);
            }
        }
    }

    /** Packs as many pending polygons as fit; unplaced ones stay in {@link #unplacedIds()}. */
    void pack(final boolean abey) {
        checkCancelled();
        Collections.sort(pendingPolys); // ascending by area; iteration goes from the end
        if (!packedPolys.isEmpty()) {
            cntConvex = containerHullOf(packedPolys);
        }
        if (!pendingPolys.isEmpty() && packedPolys.isEmpty()) {
            // origin placement is only valid for an empty bin; with pre-placed
            // obstacles every poly must go through the feasibility-checked path
            packFirstPoly();
        }
        final int size = pendingPolys.size();
        for (int i = 0; i < size; i++) {
            checkCancelled();
            final boolean placed = abey ? packPolyAbey(size - 1 - i) : packPolyDalalah(size - 1 - i);
            if (placed) {
                progress.accept(packedPolys.size());
            }
        }
        pendingPolys.removeIf(Objects::isNull);
    }

    private void checkCancelled() {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) {
            throw new PackingCancelledException();
        }
    }

    private Convex containerHullOf(final List<PackedPoly> placed) {
        final Convex hull = new Convex(placed.get(0));
        for (int i = 1; i < placed.size(); i++) {
            for (final double[] p : placed.get(i).inpts) {
                hull.incrementHull(p);
            }
        }
        return hull;
    }

    private void packFirstPoly() {
        int rotid = -1;
        double minArea = Double.MAX_VALUE;
        final int sid = pendingPolys.size() - 1; // largest first
        final PackedPoly first = pendingPolys.get(sid);
        final double[][] trigos = perPolyTrigos.get(first.id);
        for (int i = 0; i < trigos.length; i++) {
            final double[][] tp = Geom.rotate(first.outpts, trigos[i]);
            final double[] bd = Geom.boundingBox(tp);
            if (bd[2] - bd[0] > binWidth || bd[3] - bd[1] > binHeight) {
                continue;
            }
            double area = AREA_SC * (bd[2] - bd[0]) * (bd[3] - bd[1]);
            final double[] center = Geom.centroid(tp);
            final double len = preferX * (center[0] - bd[0]) + (1 - preferX) * (center[1] - bd[1]);
            area *= len;
            if (minArea > area) {
                minArea = area;
                rotid = i;
            }
        }
        if (rotid < 0) {
            // no rotation fits the empty bin: keep it pending so it surfaces as
            // unplaced instead of a silently out-of-bounds placement
            return;
        }
        final double[][] tp = Geom.rotate(first.outpts, trigos[rotid]);
        final double[] bd = Geom.boundingBox(tp);
        first.fixRotateMove(trigos[rotid], new double[] {-bd[0], -bd[1]});
        pendingPolys.remove(sid);
        perPolyTrigos.remove(first.id);
        placePackedPoly(first);
        if (cntConvex == null) {
            cntConvex = new Convex(first);
        } else {
            for (final double[] p : first.inpts) {
                cntConvex.incrementHull(p);
            }
        }
        progress.accept(packedPolys.size());
    }

    /** Abeysooriya 2018: continuous rotation via edge alignment. */
    private boolean packPolyAbey(final int sid) {
        final PackedPoly poly = pendingPolys.get(sid);
        final double[][] opl = poly.outpts;
        if (perPolyTrigos.get(poly.id).length == 1) {
            // issued-angle lock: continuous search reduces to the dalalah path
            return packPolyDalalah(sid);
        }
        double minArea = Double.MAX_VALUE;
        double[] minCossin = null;
        double[] minTrans = null;
        final double[][] rotated = new double[opl.length][2];
        final double[][] candidate = new double[opl.length][2];
        final double[][] transRotInpoly = new double[poly.inpts.length][2];
        for (int i = 0; i < opl.length; i += vertexStep(opl.length)) { // each vertex of new poly
            checkCancelled();
            final double[] p = opl[i];
            final double[] prev = opl[(i - 1 + opl.length) % opl.length];
            final double[] next = opl[(i + 1) % opl.length];
            final double d0x = prev[0] - p[0];
            final double d0y = prev[1] - p[1];
            final double d2x = next[0] - p[0];
            final double d2y = next[1] - p[1];
            final double mag0 = Math.sqrt(d0x * d0x + d0y * d0y);
            final double mag2 = Math.sqrt(d2x * d2x + d2y * d2y);
            if (mag0 < Geom.PRECISION || mag2 < Geom.PRECISION) {
                continue;
            }
            final double cb0 = d0x / mag0;
            final double sb0 = d0y / mag0;
            final double cb2 = d2x / mag2;
            final double sb2 = d2y / mag2;

            for (final PackedPoly fixed : packedPolys) {
                checkCancelled();
                final double[][] fopl = fixed.outpts;
                final boolean[] edgeValid = fixed.outEdgeValid;
                final double[] fixedCa0 = fixed.outCa0;
                final double[] fixedSa0 = fixed.outSa0;
                final double[] fixedCa2 = fixed.outCa2;
                final double[] fixedSa2 = fixed.outSa2;
                for (int j = 0; j < fopl.length; j += vertexStep(fopl.length)) { // each vertex of each fixed poly
                    if ((j & 63) == 0) {
                        checkCancelled();
                    }
                    if (!edgeValid[j]) {
                        continue;
                    }
                    final double[] v = fopl[j];
                    final double ca0 = fixedCa0[j];
                    final double sa0 = fixedSa0[j];
                    final double ca2 = fixedCa2[j];
                    final double sa2 = fixedSa2[j];

                    for (int h = 0; h < 2; h++) { // two alignment angles
                        if (h == 0) {
                            scratchCossin[0] = ca0 * cb2 + sa0 * sb2; // a0 - b2
                            scratchCossin[1] = sa0 * cb2 - ca0 * sb2;
                        } else {
                            scratchCossin[0] = ca2 * cb0 + sa2 * sb0; // a2 - b0
                            scratchCossin[1] = sa2 * cb0 - ca2 * sb0;
                        }
                        Geom.rotateInto(opl, scratchCossin, rotated);
                        final double tx = v[0] - rotated[i][0];
                        final double ty = v[1] - rotated[i][1];
                        Geom.boundingBoxInto(rotated, scratchRotBb);
                        if (!insideBin(scratchRotBb, tx, ty)) {
                            continue;
                        }
                        translateInto(tx, ty, rotated, candidate);
                        scratchCandidateBb[0] = scratchRotBb[0] + tx;
                        scratchCandidateBb[1] = scratchRotBb[1] + ty;
                        scratchCandidateBb[2] = scratchRotBb[2] + tx;
                        scratchCandidateBb[3] = scratchRotBb[3] + ty;
                        if (isFeasible(candidate, scratchCandidateBb)) {
                            rotateTranslateInto(poly.inpts, scratchCossin, tx, ty, transRotInpoly);
                            trialConvex.copyFrom(cntConvex);
                            for (final double[] trp : transRotInpoly) {
                                trialConvex.incrementHull(trp[0], trp[1]);
                            }
                            final double conarea = AREA_SC * trialConvex.area();
                            Geom.centroidInto(transRotInpoly, scratchCenter);
                            final double area = conarea
                                    * (preferX * Math.abs(scratchCenter[0])
                                            + (1 - preferX) * Math.abs(scratchCenter[1]));
                            if (minArea > area) {
                                minArea = area;
                                if (minCossin == null) {
                                    minCossin = new double[2];
                                    minTrans = new double[2];
                                }
                                minCossin[0] = scratchCossin[0];
                                minCossin[1] = scratchCossin[1];
                                minTrans[0] = tx;
                                minTrans[1] = ty;
                                bestConvex.copyFrom(trialConvex);
                            }
                        }
                    }
                }
            }
        }
        if (minCossin == null) {
            // Sparse anchors can miss every continuous contact on symmetric rings.
            // Retain a bounded discrete/corner search before declaring overflow.
            return candidateVertexLimit > 0 && packPolyDalalah(sid);
        }
        poly.fixRotateMove(minCossin, minTrans);
        pendingPolys.set(sid, null);
        perPolyTrigos.remove(poly.id);
        placePackedPoly(poly);
        cntConvex.copyFrom(bestConvex);
        return true;
    }

    /** Dalalah 2014: discrete rotation candidates. */
    private boolean packPolyDalalah(final int sid) {
        final PackedPoly stp = pendingPolys.get(sid);
        final double[][] trigos = perPolyTrigos.get(stp.id);
        final int rotCount = trigos.length;
        final double[][][] rotatedOutpolys = new double[rotCount][][];
        final double[][][] rotatedInpolys = new double[rotCount][][];
        final double[][] rotatedBbs = new double[rotCount][];
        final double[][] rotatedOutCentroids = ensureRotationCentroids(rotCount);
        final StrictRingIndex[] rotIndexes = ensureRotationIndexes(rotCount);
        // Scratch is local to this search; reusing it cannot mutate a saved hull or placed polygon.
        final double[][] candidate = new double[stp.outpts.length][2];
        final double[][] transRotInpoly = new double[stp.inpts.length][2];
        double minArea = Double.MAX_VALUE;
        int minRotid = -1;
        double[] minTrans = null;
        for (int i = 0; i < rotCount; i++) { // each candidate angle
            final double[][] rotatedOutpoly = Geom.rotate(stp.outpts, trigos[i]);
            final double[][] rotatedInpoly = Geom.rotate(stp.inpts, trigos[i]);
            final double[] rotatedBb = Geom.boundingBox(rotatedOutpoly);
            final double[] rotatedOutCentroid = rotatedOutCentroids[i];
            Geom.centroidInto(rotatedOutpoly, rotatedOutCentroid);
            final StrictRingIndex rotIndex = rotIndexes[i];
            rotIndex.reset(rotatedOutpoly);
            rotatedOutpolys[i] = rotatedOutpoly;
            rotatedInpolys[i] = rotatedInpoly;
            rotatedBbs[i] = rotatedBb;
            for (int anchor = 0; anchor < rotatedOutpoly.length; anchor += vertexStep(rotatedOutpoly.length)) {
                final double[] p = rotatedOutpoly[anchor]; // candidate anchor only
                checkCancelled();
                for (int c = 0; c < contactCount; c++) {
                    final double tx = contactXs[c] - p[0];
                    final double ty = contactYs[c] - p[1];
                    if (!insideBin(rotatedBb, tx, ty)) {
                        continue;
                    }
                    scratchCandidateBb[0] = rotatedBb[0] + tx;
                    scratchCandidateBb[1] = rotatedBb[1] + ty;
                    scratchCandidateBb[2] = rotatedBb[2] + tx;
                    scratchCandidateBb[3] = rotatedBb[3] + ty;
                    if (isFeasibleTranslated(
                            rotatedOutpoly, rotatedOutCentroid, rotIndex, tx, ty, candidate, scratchCandidateBb)) {
                        translateInto(tx, ty, rotatedInpoly, transRotInpoly);
                        final double area = scoreIntoTrial(transRotInpoly, rotatedOutpoly, tx, ty);
                        if (minArea > area) {
                            minArea = area;
                            minRotid = i;
                            if (minTrans == null) {
                                minTrans = new double[2];
                            }
                            minTrans[0] = tx;
                            minTrans[1] = ty;
                            bestConvex.copyFrom(trialConvex);
                        }
                    }
                }
            }
        }
        if (minRotid < 0) {
            // vertex-contact placement can fail even on a nearly empty page
            // (e.g. one large poly vs a dense blob): fall back to a deterministic
            // corner lattice derived from placed bounding boxes and bin edges
            final CornerAxes axes = cornerAxes();
            // Rounded dilation vertices can classify exact contact as overlap. Only after
            // all exact candidates fail, retry just beyond the collision tolerance.
            for (int retry = 0; retry < 2 && minRotid < 0; retry++) {
                final double clearance = retry == 0 ? 0 : Geom.PRECISION * 2;
                for (int i = 0; i < rotCount; i++) {
                    final double[][] rotatedOutpoly = rotatedOutpolys[i];
                    final double[][] rotatedInpoly = rotatedInpolys[i];
                    final double[] bb = rotatedBbs[i];
                    final double[] rotatedOutCentroid = rotatedOutCentroids[i];
                    final StrictRingIndex rotIndex = rotIndexes[i];
                    // Iterate the same y-major Cartesian product without retaining
                    // (2 * placed + 1)^2 small coordinate arrays per rotation.
                    for (final double y : axes.ys) {
                        checkCancelled();
                        for (final double x : axes.xs) {
                            final double tx = x - bb[0] + clearance;
                            final double ty = y - bb[1] + clearance;
                            if (!insideBin(bb, tx, ty)) {
                                continue;
                            }
                            scratchCandidateBb[0] = bb[0] + tx;
                            scratchCandidateBb[1] = bb[1] + ty;
                            scratchCandidateBb[2] = bb[2] + tx;
                            scratchCandidateBb[3] = bb[3] + ty;
                            if (isFeasibleTranslated(
                                    rotatedOutpoly,
                                    rotatedOutCentroid,
                                    rotIndex,
                                    tx,
                                    ty,
                                    candidate,
                                    scratchCandidateBb)) {
                                translateInto(tx, ty, rotatedInpoly, transRotInpoly);
                                final double area = scoreIntoTrial(transRotInpoly, rotatedOutpoly, tx, ty);
                                if (minArea > area) {
                                    minArea = area;
                                    minRotid = i;
                                    if (minTrans == null) {
                                        minTrans = new double[2];
                                    }
                                    minTrans[0] = tx;
                                    minTrans[1] = ty;
                                    bestConvex.copyFrom(trialConvex);
                                }
                            }
                        }
                    }
                }
            }
        }
        if (minRotid < 0) {
            return false;
        }
        stp.fixRotateMove(trigos[minRotid], minTrans);
        pendingPolys.set(sid, null);
        perPolyTrigos.remove(stp.id);
        placePackedPoly(stp);
        if (cntConvex == null) {
            cntConvex = bestConvex.clone();
        } else {
            cntConvex.copyFrom(bestConvex);
        }
        return true;
    }

    /**
     * Candidate top-left anchor points: bin corners plus every placed poly's
     * bounding-box right/top edges crossed with every left/bottom edge — the
     * classic no-fit corner set, deterministic in placement order.
     */
    private CornerAxes cornerAxes() {
        final int size = 1 + 2 * packedPolys.size();
        final double[] xs = new double[size];
        final double[] ys = new double[size];
        int index = 1; // first anchor on each axis is the bin origin
        for (final PackedPoly fixed : packedPolys) {
            xs[index] = fixed.outBb[0];
            xs[index + 1] = fixed.outBb[2];
            ys[index] = fixed.outBb[1];
            ys[index + 1] = fixed.outBb[3];
            index += 2;
        }
        return new CornerAxes(xs, ys);
    }

    private record CornerAxes(double[] xs, double[] ys) {}

    private record Contact(double x, double y) {}

    /** Appends unique contact vertices of {@code poly} in placement order for deterministic ties. */
    private void addContactVertices(final PackedPoly poly) {
        final double[][] outpts = poly.outpts;
        final int step = vertexStep(outpts.length);
        for (int anchor = 0; anchor < outpts.length; anchor += step) {
            final double[] vertex = outpts[anchor];
            final Contact key = new Contact(vertex[0] == 0 ? 0 : vertex[0], vertex[1] == 0 ? 0 : vertex[1]);
            if (seenContacts.add(key)) {
                if (contactCount == contactXs.length) {
                    final int nextCap = contactXs.length << 1;
                    contactXs = Arrays.copyOf(contactXs, nextCap);
                    contactYs = Arrays.copyOf(contactYs, nextCap);
                }
                contactXs[contactCount] = vertex[0];
                contactYs[contactCount] = vertex[1];
                contactCount++;
            }
        }
    }

    /** Scores a feasible placement into {@link #trialConvex}: container-hull growth times distance preference. */
    private double scoreIntoTrial(
            final double[][] transRotInpoly, final double[][] rotatedOutpoly, final double tx, final double ty) {
        if (cntConvex == null) {
            trialConvex.resetFrom(transRotInpoly);
        } else {
            trialConvex.copyFrom(cntConvex);
            for (final double[] trp : transRotInpoly) {
                trialConvex.incrementHull(trp[0], trp[1]);
            }
        }
        final double conarea = AREA_SC * trialConvex.area();
        Geom.centroidTranslatedInto(rotatedOutpoly, tx, ty, scratchCenter);
        return conarea * (preferX * Math.abs(scratchCenter[0]) + (1 - preferX) * Math.abs(scratchCenter[1]));
    }

    private StrictRingIndex[] ensureRotationIndexes(final int rotCount) {
        if (rotationIndexes.length < rotCount) {
            final int prev = rotationIndexes.length;
            rotationIndexes = Arrays.copyOf(rotationIndexes, rotCount);
            for (int i = prev; i < rotCount; i++) {
                rotationIndexes[i] = new StrictRingIndex();
            }
        }
        return rotationIndexes;
    }

    private double[][] ensureRotationCentroids(final int rotCount) {
        if (rotationCentroids.length < rotCount) {
            final int prev = rotationCentroids.length;
            rotationCentroids = Arrays.copyOf(rotationCentroids, rotCount);
            for (int i = prev; i < rotCount; i++) {
                rotationCentroids[i] = new double[2];
            }
        }
        return rotationCentroids;
    }

    /**
     * Feasibility for pure-translation trials of a pre-rotated ring: filters by
     * spatial grid and placed bounding boxes before materializing translated
     * vertices, and reuses the rotation's prepared {@link StrictRingIndex}.
     */
    private boolean isFeasibleTranslated(
            final double[][] rotatedOutpoly,
            final double[] rotatedOutCentroid,
            final StrictRingIndex rotIndex,
            final double tx,
            final double ty,
            final double[][] candidate,
            final double[] bb) {
        if (bb[0] < -Geom.PRECISION
                || bb[2] > binWidth + Geom.PRECISION
                || bb[1] < -Geom.PRECISION
                || bb[3] > binHeight + Geom.PRECISION) {
            return false;
        }
        scratchCenter[0] = rotatedOutCentroid[0] + tx;
        scratchCenter[1] = rotatedOutCentroid[1] + ty;
        boolean translated = false;
        final int stamp = ++queryStamp;
        final int x0 = cellX(bb[0]);
        final int x1 = cellX(bb[2]);
        final int y0 = cellY(bb[1]);
        final int y1 = cellY(bb[3]);
        for (int cy = y0; cy <= y1; cy++) {
            for (int cx = x0; cx <= x1; cx++) {
                final List<PackedPoly> cell = grid.get(cy * gridW + cx);
                if (cell == null) {
                    continue;
                }
                for (final PackedPoly fixed : cell) {
                    if (fixed.lastQuery == stamp) {
                        continue;
                    }
                    fixed.lastQuery = stamp;
                    final double[] fixedBb = fixed.outBb;
                    if (bb[0] > fixedBb[2] || fixedBb[0] > bb[2] || bb[1] > fixedBb[3] || fixedBb[1] > bb[3]) {
                        continue;
                    }
                    if (!translated) {
                        translateInto(tx, ty, rotatedOutpoly, candidate);
                        rotIndex.setTranslation(tx, ty);
                        translated = true;
                    }
                    if (rotatedOutpoly.length < 16 && fixed.outpts.length < 16
                            ? Geom.overlapStrict(candidate, bb, scratchCenter, fixed.outpts, fixedBb, fixed.outCentroid)
                            : Geom.overlapStrict(
                                    candidate,
                                    bb,
                                    scratchCenter,
                                    rotIndex,
                                    fixed.outpts,
                                    fixedBb,
                                    fixed.outCentroid,
                                    fixed.outIndex)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Feasibility: inside the bin and no strict overlap with placed buffered
     * outlines. Strict semantics intentionally admit exact vertex/edge contact,
     * which is how tightly packed placements are found. The overlap scan only
     * visits placed polys whose grid cells intersect the candidate bounding box;
     * skipped pairs would be rejected by {@link Geom#overlapStrict}'s own
     * bounding-box test, so the result is identical to an exhaustive scan.
     */
    private boolean isFeasible(final double[][] poly, final double[] bb) {
        if (bb[0] < -Geom.PRECISION
                || bb[2] > binWidth + Geom.PRECISION
                || bb[1] < -Geom.PRECISION
                || bb[3] > binHeight + Geom.PRECISION) {
            return false;
        }
        Geom.centroidInto(poly, scratchCenter);
        candidateIndex.reset(poly);
        final int stamp = ++queryStamp;
        final int x0 = cellX(bb[0]);
        final int x1 = cellX(bb[2]);
        final int y0 = cellY(bb[1]);
        final int y1 = cellY(bb[3]);
        for (int cy = y0; cy <= y1; cy++) {
            for (int cx = x0; cx <= x1; cx++) {
                final List<PackedPoly> cell = grid.get(cy * gridW + cx);
                if (cell == null) {
                    continue;
                }
                for (final PackedPoly fixed : cell) {
                    if (fixed.lastQuery == stamp) {
                        continue;
                    }
                    fixed.lastQuery = stamp;
                    if (poly.length < 16 && fixed.outpts.length < 16
                            ? Geom.overlapStrict(poly, bb, scratchCenter, fixed.outpts, fixed.outBb, fixed.outCentroid)
                            : Geom.overlapStrict(
                                    poly,
                                    bb,
                                    scratchCenter,
                                    candidateIndex,
                                    fixed.outpts,
                                    fixed.outBb,
                                    fixed.outCentroid,
                                    fixed.outIndex)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Whether the ring at {@code bb} translated by {@code (tx,ty)} stays in the bin. */
    private int vertexStep(final int length) {
        return candidateVertexLimit == 0 ? 1 : Math.max(1, (length - 1) / candidateVertexLimit + 1);
    }

    private boolean insideBin(final double[] bb, final double tx, final double ty) {
        return bb[0] + tx >= -Geom.PRECISION
                && bb[2] + tx <= binWidth + Geom.PRECISION
                && bb[1] + ty >= -Geom.PRECISION
                && bb[3] + ty <= binHeight + Geom.PRECISION;
    }

    private int cellX(final double x) {
        final int c = (int) (x / cellWidth);
        return c < 0 ? 0 : Math.min(c, gridW - 1);
    }

    private int cellY(final double y) {
        final int c = (int) (y / cellHeight);
        return c < 0 ? 0 : Math.min(c, gridH - 1);
    }

    private void gridInsert(final PackedPoly poly) {
        final int x0 = cellX(poly.outBb[0]);
        final int x1 = cellX(poly.outBb[2]);
        final int y0 = cellY(poly.outBb[1]);
        final int y1 = cellY(poly.outBb[3]);
        for (int cy = y0; cy <= y1; cy++) {
            for (int cx = x0; cx <= x1; cx++) {
                final int index = cy * gridW + cx;
                List<PackedPoly> cell = grid.get(index);
                if (cell == null) {
                    cell = new ArrayList<>();
                    grid.set(index, cell);
                }
                cell.add(poly);
            }
        }
    }

    /** Writes rotated and translated coordinates without allocating per vertex; exact IEEE-754 order. */
    private static void rotateTranslateInto(
            final double[][] source, final double[] cosSin, final double tx, final double ty, final double[][] target) {
        final double cos = cosSin[0];
        final double sin = cosSin[1];
        for (int i = 0; i < source.length; i++) {
            final double[] p = source[i];
            final double rx = p[0] * cos - p[1] * sin;
            final double ry = p[0] * sin + p[1] * cos;
            target[i][0] = rx + tx;
            target[i][1] = ry + ty;
        }
    }

    /** Writes candidate coordinates without allocating one array per vertex. */
    private static void translateInto(
            final double tx, final double ty, final double[][] source, final double[][] target) {
        for (int i = 0; i < source.length; i++) {
            target[i][0] = source[i][0] + tx;
            target[i][1] = source[i][1] + ty;
        }
    }

    private void placePackedPoly(final PackedPoly poly) {
        poly.place();
        packedPolys.add(poly);
        gridInsert(poly);
        addContactVertices(poly);
    }

    List<PackedPoly> packedPolys() {
        return packedPolys;
    }

    List<Integer> unplacedIds() {
        final List<Integer> ids = new ArrayList<>();
        for (final PackedPoly p : pendingPolys) {
            if (p != null) {
                ids.add(p.id);
            }
        }
        return ids;
    }
}
