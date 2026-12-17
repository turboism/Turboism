package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;

/** Stateless curve-frame deformation solver for Deform Path authoring on ArtMesh vertices. */
final class McpDeformPathMath {

    private static final int SAMPLES_PER_SEGMENT = 24;
    private static final double MIN_SEGMENT_LENGTH = 1e-6;
    private static final double HALF = 0.5;
    private static final double ONE = 1.0;
    private static final double HUNDRED = 100.0;
    private static final double MIN_STRENGTH = 0.0;
    private static final double MAX_STRENGTH = 2.0;

    private record Sample(double x, double y, double tx, double ty, double nx, double ny, double s) {}

    private McpDeformPathMath() {}

    /**
     * Deforms {@code vertices} by transporting each vertex from the {@code restCurve} frame to the
     * {@code targetCurve} frame weighted by {@code lineWidth} and {@code lineHardnessPercent}.
     */
    static List<Point2> deform(
            final List<Point2> vertices,
            final List<Point2> restCurve,
            final List<Point2> targetCurve,
            final boolean open,
            final float lineWidth,
            final float lineHardnessPercent,
            final boolean rotateWithTangent,
            final double strength) {
        if (vertices.isEmpty()) return List.of();
        if (restCurve.size() < 2 || restCurve.size() != targetCurve.size()) {
            throw new IllegalArgumentException("restCurve and targetCurve must have matching sizes >= 2");
        }
        final double clampedStrength = Math.max(MIN_STRENGTH, Math.min(MAX_STRENGTH, strength));
        if (clampedStrength == 0.0) return List.copyOf(vertices);

        final List<Sample> restSamples = sampleCurve(restCurve, open);
        final List<Sample> targetSamples = sampleCurve(targetCurve, open);
        final double hardness = Math.max(0.0, Math.min(ONE, lineHardnessPercent / HUNDRED));
        final double width = Math.max(0.0, lineWidth);

        final List<Point2> out = new ArrayList<>(vertices.size());
        for (Point2 v : vertices) {
            final Sample rest = nearestSample(restSamples, v.x(), v.y());
            final double dx = v.x() - rest.x();
            final double dy = v.y() - rest.y();
            final double dist = Math.hypot(dx, dy);
            final double weight = falloffWeight(dist, width, hardness) * clampedStrength;
            if (weight <= 0.0) {
                out.add(v);
                continue;
            }
            final Sample target = sampleAtArc(targetSamples, rest.s());
            final double movedX;
            final double movedY;
            if (rotateWithTangent) {
                final double localT = dx * rest.tx() + dy * rest.ty();
                final double localN = dx * rest.nx() + dy * rest.ny();
                movedX = target.x() + localT * target.tx() + localN * target.nx();
                movedY = target.y() + localT * target.ty() + localN * target.ny();
            } else {
                movedX = v.x() + (target.x() - rest.x());
                movedY = v.y() + (target.y() - rest.y());
            }
            final float finalX = (float) (v.x() + (movedX - v.x()) * weight);
            final float finalY = (float) (v.y() + (movedY - v.y()) * weight);
            out.add(new Point2(finalX, finalY));
        }
        return List.copyOf(out);
    }

    private static double falloffWeight(final double dist, final double width, final double hardness) {
        if (width <= MIN_SEGMENT_LENGTH) return ONE;
        if (dist >= width) return 0.0;
        final double inner = width * hardness;
        if (dist <= inner) return ONE;
        final double t = (dist - inner) / Math.max(MIN_SEGMENT_LENGTH, width - inner);
        return HALF * (ONE + Math.cos(Math.PI * t));
    }

    private static List<Sample> sampleCurve(final List<Point2> controlPoints, final boolean open) {
        final int n = controlPoints.size();
        final int segments = open ? n - 1 : n;
        final List<double[]> raw = new ArrayList<>(segments * SAMPLES_PER_SEGMENT + 1);
        for (int seg = 0; seg < segments; seg++) {
            final Point2 p0 = pointAt(controlPoints, seg - 1, open);
            final Point2 p1 = pointAt(controlPoints, seg, open);
            final Point2 p2 = pointAt(controlPoints, seg + 1, open);
            final Point2 p3 = pointAt(controlPoints, seg + 2, open);
            final int steps = seg == segments - 1 ? SAMPLES_PER_SEGMENT : SAMPLES_PER_SEGMENT - 1;
            for (int step = 0; step <= steps; step++) {
                final double t = (double) step / SAMPLES_PER_SEGMENT;
                raw.add(catmullRom(p0, p1, p2, p3, t));
            }
        }
        final double[] arc = new double[raw.size()];
        double total = 0.0;
        for (int i = 1; i < raw.size(); i++) {
            total += Math.hypot(raw.get(i)[0] - raw.get(i - 1)[0], raw.get(i)[1] - raw.get(i - 1)[1]);
            arc[i] = total;
        }
        final double invTotal = total > MIN_SEGMENT_LENGTH ? ONE / total : 0.0;
        final List<Sample> samples = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            final double[] prev = raw.get(Math.max(0, i - 1));
            final double[] next = raw.get(Math.min(raw.size() - 1, i + 1));
            double tx = next[0] - prev[0];
            double ty = next[1] - prev[1];
            final double len = Math.hypot(tx, ty);
            if (len > MIN_SEGMENT_LENGTH) {
                tx /= len;
                ty /= len;
            } else {
                tx = ONE;
                ty = 0.0;
            }
            samples.add(new Sample(raw.get(i)[0], raw.get(i)[1], tx, ty, -ty, tx, arc[i] * invTotal));
        }
        return samples;
    }

    private static Point2 pointAt(final List<Point2> points, final int index, final boolean open) {
        final int n = points.size();
        if (open) {
            return points.get(Math.max(0, Math.min(n - 1, index)));
        }
        return points.get(((index % n) + n) % n);
    }

    private static double[] catmullRom(
            final Point2 p0, final Point2 p1, final Point2 p2, final Point2 p3, final double t) {
        final double t2 = t * t;
        final double t3 = t2 * t;
        final double x = HALF
                * ((2.0 * p1.x())
                        + (-p0.x() + p2.x()) * t
                        + (2.0 * p0.x() - 5.0 * p1.x() + 4.0 * p2.x() - p3.x()) * t2
                        + (-p0.x() + 3.0 * p1.x() - 3.0 * p2.x() + p3.x()) * t3);
        final double y = HALF
                * ((2.0 * p1.y())
                        + (-p0.y() + p2.y()) * t
                        + (2.0 * p0.y() - 5.0 * p1.y() + 4.0 * p2.y() - p3.y()) * t2
                        + (-p0.y() + 3.0 * p1.y() - 3.0 * p2.y() + p3.y()) * t3);
        return new double[] {x, y};
    }

    private static Sample nearestSample(final List<Sample> samples, final double x, final double y) {
        Sample best = samples.get(0);
        double bestDistSq = Double.POSITIVE_INFINITY;
        for (Sample sample : samples) {
            final double dx = x - sample.x();
            final double dy = y - sample.y();
            final double distSq = dx * dx + dy * dy;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = sample;
            }
        }
        return best;
    }

    private static Sample sampleAtArc(final List<Sample> samples, final double s) {
        if (s <= 0.0) return samples.get(0);
        final Sample last = samples.get(samples.size() - 1);
        if (s >= ONE) return last;
        int lo = 0;
        int hi = samples.size() - 1;
        while (lo + 1 < hi) {
            final int mid = (lo + hi) >>> 1;
            if (samples.get(mid).s() <= s) lo = mid;
            else hi = mid;
        }
        final Sample a = samples.get(lo);
        final Sample b = samples.get(hi);
        final double span = b.s() - a.s();
        final double t = span > MIN_SEGMENT_LENGTH ? (s - a.s()) / span : 0.0;
        final double x = a.x() + (b.x() - a.x()) * t;
        final double y = a.y() + (b.y() - a.y()) * t;
        double tx = a.tx() + (b.tx() - a.tx()) * t;
        double ty = a.ty() + (b.ty() - a.ty()) * t;
        final double len = Math.hypot(tx, ty);
        if (len > MIN_SEGMENT_LENGTH) {
            tx /= len;
            ty /= len;
        } else {
            tx = a.tx();
            ty = a.ty();
        }
        return new Sample(x, y, tx, ty, -ty, tx, s);
    }
}
