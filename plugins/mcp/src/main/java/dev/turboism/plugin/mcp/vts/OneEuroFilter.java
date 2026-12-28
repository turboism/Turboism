package dev.turboism.plugin.mcp.vts;

/**
 * Pure-Java deterministic 60Hz One-Euro low-pass filter for VTube Studio tracking emulation.
 *
 * <p>Uses a fixed time step {@code dt = 1.0 / 60.0} with zero background timers or polling.</p>
 */
public final class OneEuroFilter {

    /** Fixed simulation frequency in Hz. */
    public static final double FIXED_RATE_HZ = 60.0;

    /** Fixed time step in seconds (1/60s). */
    public static final double FIXED_DT_SECONDS = 1.0 / FIXED_RATE_HZ;

    /** Default derivative cutoff frequency in Hz. */
    public static final double DEFAULT_D_CUTOFF = 1.0;

    private final double minCutoff;
    private final double beta;
    private final double dCutoff;
    private boolean initialized;
    private double prevX;
    private double prevDx;

    /**
     * Creates a deterministic 60Hz OneEuroFilter.
     *
     * @param minCutoff minimum cutoff frequency in Hz (must be positive finite)
     * @param beta speed coefficient (must be non-negative finite)
     * @param dCutoff derivative cutoff frequency in Hz (must be positive finite)
     */
    public OneEuroFilter(final double minCutoff, final double beta, final double dCutoff) {
        if (!Double.isFinite(minCutoff) || minCutoff <= 0.0) {
            throw new IllegalArgumentException("minCutoff must be positive finite");
        }
        if (!Double.isFinite(beta) || beta < 0.0) {
            throw new IllegalArgumentException("beta must be non-negative finite");
        }
        if (!Double.isFinite(dCutoff) || dCutoff <= 0.0) {
            throw new IllegalArgumentException("dCutoff must be positive finite");
        }
        this.minCutoff = minCutoff;
        this.beta = beta;
        this.dCutoff = dCutoff;
    }

    /**
     * Creates a filter derived from a VTube Studio smoothing value in {@code [0, 100]}.
     *
     * <p>Smoothing {@code 0} passes through with very high cutoff; higher smoothing lowers
     * {@code minCutoff} and {@code beta} monotonically.</p>
     *
     * @param vtsSmoothing VTube Studio smoothing parameter (0..100)
     * @return configured deterministic 60Hz filter
     */
    public static OneEuroFilter fromVtsSmoothing(final double vtsSmoothing) {
        final double clamped = Math.max(0.0, Math.min(100.0, Double.isFinite(vtsSmoothing) ? vtsSmoothing : 0.0));
        if (clamped <= 1.0E-6) {
            return new OneEuroFilter(1000.0, 10.0, DEFAULT_D_CUTOFF);
        }
        final double norm = clamped / 100.0;
        final double minCutoff = Math.max(0.15, 18.0 * Math.pow(1.0 - norm, 2.2) + 0.15);
        final double beta = Math.max(0.0, 2.5 * Math.pow(1.0 - norm, 2.0));
        return new OneEuroFilter(minCutoff, beta, DEFAULT_D_CUTOFF);
    }

    /** Resets filter state before a new independent scenario run. */
    public void reset() {
        this.initialized = false;
        this.prevX = 0.0;
        this.prevDx = 0.0;
    }

    /**
     * Advances the filter by one fixed 60Hz step.
     *
     * @param x current raw sample
     * @return filtered sample
     */
    public double filter(final double x) {
        return filter(x, FIXED_DT_SECONDS);
    }

    /**
     * Advances the filter by a specified positive time step {@code dt}.
     *
     * @param x current raw sample
     * @param dt positive time step in seconds
     * @return filtered sample
     */
    public double filter(final double x, final double dt) {
        if (!Double.isFinite(x)) {
            throw new IllegalArgumentException("Input sample must be finite");
        }
        if (!Double.isFinite(dt) || dt <= 0.0) {
            throw new IllegalArgumentException("dt must be positive finite");
        }
        if (!initialized) {
            initialized = true;
            prevX = x;
            prevDx = 0.0;
            return x;
        }
        final double dx = (x - prevX) / dt;
        final double alphaD = alpha(dCutoff, dt);
        final double edx = lowPass(dx, prevDx, alphaD);
        final double cutoff = minCutoff + beta * Math.abs(edx);
        final double alphaX = alpha(cutoff, dt);
        final double filtered = lowPass(x, prevX, alphaX);
        prevX = filtered;
        prevDx = edx;
        return filtered;
    }

    private static double alpha(final double cutoff, final double dt) {
        final double tau = 1.0 / (2.0 * Math.PI * cutoff);
        return 1.0 / (1.0 + tau / dt);
    }

    private static double lowPass(final double x, final double prev, final double a) {
        return a * x + (1.0 - a) * prev;
    }
}
