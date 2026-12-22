/*
 * Ported from whitegreen/Dalsoo-Bin-Packing (https://github.com/whitegreen/Dalsoo-Bin-Packing),
 * MIT License, Copyright (c) 2018 Hao Hua. See LICENSE and NOTICE in this module.
 */
package dev.turboism.plugin.atlasdalsoo.dalsoo;

import java.util.Arrays;

/** Incrementally maintained convex hull used to score placements. */
final class Convex implements Cloneable {

    private static final double ZERO_AREA = 1E-6;
    private static final int INITIAL_CAPACITY = 16;

    // Vertices wound clockwise.
    private double[] xs;
    private double[] ys;
    private int size;

    // Reusable scratch buffers for incrementHull; length always matches xs.length.
    private boolean[] visible;
    private double[] nextXs;
    private double[] nextYs;
    private double[] crossings;

    Convex() {
        xs = new double[INITIAL_CAPACITY];
        ys = new double[INITIAL_CAPACITY];
        visible = new boolean[INITIAL_CAPACITY];
        nextXs = new double[INITIAL_CAPACITY];
        nextYs = new double[INITIAL_CAPACITY];
        crossings = new double[INITIAL_CAPACITY];
    }

    Convex(final PackedPoly strip) {
        this(strip.inpts);
    }

    Convex(final double[][] points) {
        this();
        resetFrom(points);
    }

    void resetFrom(final double[][] points) {
        final double area = Geom.signedArea(points);
        if (Math.abs(area) < ZERO_AREA) {
            throw new IllegalArgumentException("degenerate polygon");
        }
        size = 0;
        ensureCapacity(3);
        if (area > 0) {
            xs[0] = points[0][0];
            ys[0] = points[0][1];
            xs[1] = points[1][0];
            ys[1] = points[1][1];
            xs[2] = points[2][0];
            ys[2] = points[2][1];
        } else {
            xs[0] = points[1][0];
            ys[0] = points[1][1];
            xs[1] = points[0][0];
            ys[1] = points[0][1];
            xs[2] = points[2][0];
            ys[2] = points[2][1];
        }
        size = 3;
        for (int i = 3; i < points.length; i++) {
            incrementHull(points[i][0], points[i][1]);
        }
    }

    void copyFrom(final Convex other) {
        size = 0;
        ensureCapacity(other.size);
        System.arraycopy(other.xs, 0, xs, 0, other.size);
        System.arraycopy(other.ys, 0, ys, 0, other.size);
        size = other.size;
    }

    @Override
    public Convex clone() {
        final Convex copy = new Convex();
        copy.copyFrom(this);
        return copy;
    }

    double[][] vertices() {
        final double[][] out = new double[size][2];
        for (int i = 0; i < size; i++) {
            out[i][0] = xs[i];
            out[i][1] = ys[i];
        }
        return out;
    }

    /** Computes hull area directly from primitive arrays with the same operation order as {@link Geom#area}. */
    double area() {
        double sum = 0;
        for (int i = 0; i < size; i++) {
            final int next = i + 1 == size ? 0 : i + 1;
            sum += xs[i] * ys[next] - xs[next] * ys[i];
        }
        return Math.abs(sum * 0.5);
    }

    void incrementHull(final double[] np) {
        incrementHull(np[0], np[1]);
    }

    void incrementHull(final double npx, final double npy) {
        ensureCapacity(size + 1);
        if (Geom.insidePolygon(npx, npy, xs, ys, size, crossings)) {
            return;
        }
        boolean any = false;
        for (int i = 0; i < size; i++) {
            final int next = i + 1 == size ? 0 : i + 1;
            final double q0x = xs[i];
            final double q0y = ys[i];
            final double dx = xs[next] - q0x;
            final double dy = ys[next] - q0y;
            final double ax = npx - q0x;
            final double ay = npy - q0y;
            final boolean vis = -dy * ax + dx * ay > 0;
            visible[i] = vis;
            if (vis) {
                any = true;
            }
        }
        if (!any) {
            return;
        }
        int first = -1;
        for (int i = 0; i < size; i++) {
            final int j = i + 1 == size ? 0 : i + 1;
            if (!visible[i] && visible[j]) {
                first = j;
                break;
            }
        }
        if (first < 0) {
            return; // degenerate visibility set; keep hull unchanged
        }
        int nextSize = 0;
        nextXs[nextSize] = xs[first];
        nextYs[nextSize] = ys[first];
        nextSize++;
        nextXs[nextSize] = npx;
        nextYs[nextSize] = npy;
        nextSize++;
        for (int i = 0; i < size; i++) {
            final int j = (first + i + 1) % size;
            if (!visible[j]) {
                nextXs[nextSize] = xs[j];
                nextYs[nextSize] = ys[j];
                nextSize++;
            }
        }
        final double[] tmpXs = xs;
        xs = nextXs;
        nextXs = tmpXs;
        final double[] tmpYs = ys;
        ys = nextYs;
        nextYs = tmpYs;
        size = nextSize;
    }

    private void ensureCapacity(final int minCapacity) {
        if (xs.length >= minCapacity) {
            return;
        }
        int newCapacity = xs.length;
        while (newCapacity < minCapacity) {
            newCapacity <<= 1;
        }
        xs = size > 0 ? Arrays.copyOf(xs, newCapacity) : new double[newCapacity];
        ys = size > 0 ? Arrays.copyOf(ys, newCapacity) : new double[newCapacity];
        visible = new boolean[newCapacity];
        nextXs = new double[newCapacity];
        nextYs = new double[newCapacity];
        crossings = new double[newCapacity];
    }
}
