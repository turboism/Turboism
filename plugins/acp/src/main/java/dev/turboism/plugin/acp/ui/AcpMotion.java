package dev.turboism.plugin.acp.ui;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.swing.Timer;

/**
 * Shared Swing motion primitives implementing desktop continuity curves, interruptible tracks,
 * and Reduce Motion fallbacks without external dependencies.
 */
final class AcpMotion {

    static final int FRAME_INTERVAL_MS = 16;
    static final int REDUCE_MOTION_FADE_MS = 150;

    static final int POPUP_EXPAND_MS = 220;
    static final int POPUP_EXPAND_KEYBOARD_MS = 160;
    static final int POPUP_HIGHLIGHT_MS = 140;
    static final int POPUP_ITEM_STAGGER_MS = 25;
    static final int POPUP_MAX_STAGGER_ITEMS = 8;

    static final int TAB_PILL_MS = 260;
    static final int TAB_PILL_KEYBOARD_MS = 200;

    static final int SUBMIT_MORPH_MS = 220;
    static final int FOCUS_RING_MS = 180;
    static final int STATUS_COLOR_MS = 200;
    static final int PULSE_PERIOD_MS = 1200;

    static final int SESSION_PILL_MS = 220;
    static final int SESSION_PILL_KEYBOARD_MS = 150;
    static final int PANE_FADE_MS = 160;

    static final int FILTER_REFLOW_MS = 180;
    static final int STRIP_EXPAND_MS = 240;
    static final int CARD_REFLOW_MS = 200;
    static final int DETAILS_EXPAND_MS = 240;
    static final int SCROLL_TO_BOTTOM_MS = 200;
    static final int DISCLOSURE_FADE_MS = 180;
    static final int TYPEWRITER_FADE_MS = 220;

    static final double EXIT_FADE_END = 0.30;
    static final double ENTER_FADE_START = 0.45;
    static final double STAGGER_START_RATIO = 0.45;

    static final Curve EMPHASIZED = new CubicBezier(0.32, 0.72, 0.0, 1.0);
    static final Curve EASE_IN_OUT = new CubicBezier(0.42, 0.0, 0.58, 1.0);
    static final Curve LINEAR = t -> clamp01(t);

    private static final String REDUCE_MOTION_PROPERTY = "turboism.acp.reduceMotion";
    private static final String WIN_ANIMATION_PROPERTY = "win.clientarea.animation";
    private static final String ENV_REDUCE_MOTION = "REDUCE_MOTION";
    private static final String ENV_PREFERS_REDUCED = "PREFERS_REDUCED_MOTION";
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final double VALUE_EPSILON = 1e-4;
    private static final double SOLVER_EPSILON = 1e-6;
    private static final int NEWTON_ITERATIONS = 6;
    private static final int BISECTION_ITERATIONS = 16;
    private static final int MAX_CHANNEL = 255;

    private static volatile Boolean reduceMotionOverride;

    private AcpMotion() {}

    @FunctionalInterface
    interface Curve {
        double sample(double fraction);
    }

    /** Overrides Reduce Motion detection for deterministic tests; pass null to restore detection. */
    static void setReduceMotionOverride(final Boolean override) {
        reduceMotionOverride = override;
    }

    /** Reports whether animations should remove spatial motion and keep only short opacity fades. */
    static boolean isReduceMotion() {
        final Boolean override = reduceMotionOverride;
        if (override != null) return override;
        final String property = System.getProperty(REDUCE_MOTION_PROPERTY);
        if (property != null) return Boolean.parseBoolean(property);
        if (isTruthyEnv(System.getenv(ENV_REDUCE_MOTION)) || isTruthyEnv(System.getenv(ENV_PREFERS_REDUCED))) {
            return true;
        }
        try {
            final Object winAnim = Toolkit.getDefaultToolkit().getDesktopProperty(WIN_ANIMATION_PROPERTY);
            if (Boolean.FALSE.equals(winAnim)) return true;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            // Headless or restricted environments fall back to normal motion.
        }
        return false;
    }

    /** Detects whether the active AWT dispatch originated from a keyboard event. */
    static boolean isKeyboardTriggered() {
        final AWTEvent current = EventQueue.getCurrentEvent();
        return current instanceof KeyEvent;
    }

    /** Selects desktop duration, shortening keyboard triggers and clamping to fade duration under Reduce Motion. */
    static int effectiveDurationMs(final int normalMs, final int keyboardMs) {
        if (isReduceMotion()) return REDUCE_MOTION_FADE_MS;
        return isKeyboardTriggered() ? keyboardMs : normalMs;
    }

    static double clamp01(final double value) {
        if (value <= 0.0) return 0.0;
        if (value >= 1.0) return 1.0;
        return value;
    }

    static double lerp(final double start, final double end, final double fraction) {
        return start + (end - start) * fraction;
    }

    /** Fades outgoing content from 1.0 to 0.0 within the first 30% of transition progress. */
    static float exitAlpha(final double progress) {
        if (progress <= 0.0) return 1.0F;
        if (progress >= EXIT_FADE_END) return 0.0F;
        return (float) clamp01(1.0 - progress / EXIT_FADE_END);
    }

    /** Fades incoming content from 0.0 to 1.0 once 45% of spatial movement completes. */
    static float enterAlpha(final double progress) {
        if (progress <= ENTER_FADE_START) return 0.0F;
        if (progress >= 1.0) return 1.0F;
        return (float) clamp01((progress - ENTER_FADE_START) / (1.0 - ENTER_FADE_START));
    }

    /** Computes staggered item opacity after the container reaches 45% of its opening duration. */
    static float staggeredAlpha(final long elapsedMs, final int index, final int totalDurationMs, final int staggerMs) {
        if (totalDurationMs <= 0) return 1.0F;
        final int clampedIndex = Math.max(0, Math.min(index, POPUP_MAX_STAGGER_ITEMS));
        final double startMs = totalDurationMs * STAGGER_START_RATIO + clampedIndex * (double) staggerMs;
        final double fadeSpanMs = Math.max(1.0, totalDurationMs * (1.0 - STAGGER_START_RATIO));
        return (float) clamp01((elapsedMs - startMs) / fadeSpanMs);
    }

    /** Linearly blends two RGBA colors while clamping channels to valid 8-bit bounds. */
    static Color blendColor(final Color from, final Color to, final double fraction) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final double t = clamp01(fraction);
        return new Color(
                clampChannel(Math.round(lerp(from.getRed(), to.getRed(), t))),
                clampChannel(Math.round(lerp(from.getGreen(), to.getGreen(), t))),
                clampChannel(Math.round(lerp(from.getBlue(), to.getBlue(), t))),
                clampChannel(Math.round(lerp(from.getAlpha(), to.getAlpha(), t))));
    }

    private static int clampChannel(final long value) {
        return (int) Math.max(0L, Math.min(MAX_CHANNEL, value));
    }

    private static boolean isTruthyEnv(final String value) {
        return "1".equals(value) || "true".equalsIgnoreCase(value);
    }

    /** Exact cubic-bezier evaluator using Newton-Raphson iteration with bisection fallback. */
    private static final class CubicBezier implements Curve {
        private final double x1;
        private final double y1;
        private final double x2;
        private final double y2;

        private CubicBezier(final double x1, final double y1, final double x2, final double y2) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }

        @Override
        public double sample(final double x) {
            if (x <= 0.0) return 0.0;
            if (x >= 1.0) return 1.0;
            final double t = solveParameter(x);
            return clamp01(sampleAxis(t, y1, y2));
        }

        private double solveParameter(final double targetX) {
            double t = targetX;
            for (int i = 0; i < NEWTON_ITERATIONS; i++) {
                final double err = sampleAxis(t, x1, x2) - targetX;
                if (Math.abs(err) < SOLVER_EPSILON) return t;
                final double slope = sampleDerivative(t, x1, x2);
                if (Math.abs(slope) < SOLVER_EPSILON) break;
                t = clamp01(t - err / slope);
            }
            double low = 0.0;
            double high = 1.0;
            t = targetX;
            for (int i = 0; i < BISECTION_ITERATIONS; i++) {
                final double current = sampleAxis(t, x1, x2);
                if (Math.abs(current - targetX) < SOLVER_EPSILON) return t;
                if (current < targetX) low = t;
                else high = t;
                t = 0.5 * (low + high);
            }
            return t;
        }

        private static double sampleAxis(final double t, final double p1, final double p2) {
            final double inv = 1.0 - t;
            return 3.0 * inv * inv * t * p1 + 3.0 * inv * t * t * p2 + t * t * t;
        }

        private static double sampleDerivative(final double t, final double p1, final double p2) {
            final double inv = 1.0 - t;
            return 3.0 * inv * inv * p1 + 6.0 * inv * t * (p2 - p1) + 3.0 * t * t * (1.0 - p2);
        }
    }

    /**
     * Interruptible scalar track driven by a Swing timer on the EDT. Retargeting mid-flight starts
     * from the current interpolated value so animations never wait or lock input.
     */
    static final class Track {
        private final LongSupplier clock;
        private final Timer timer;
        private double startValue;
        private double currentValue;
        private double targetValue;
        private long startNanos;
        private long durationNanos;
        private Curve curve = EMPHASIZED;
        private Runnable onTick = () -> {};
        private Runnable onFinish = () -> {};

        Track(final double initialValue) {
            this(initialValue, System::nanoTime);
        }

        Track(final double initialValue, final LongSupplier clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            this.startValue = initialValue;
            this.currentValue = initialValue;
            this.targetValue = initialValue;
            // ast-grep-ignore: no-repeating-swing-timer (UI motion frame interpolation timer)
            this.timer = new Timer(FRAME_INTERVAL_MS, ignored -> step());
            this.timer.setCoalesce(true);
        }

        double value() {
            return currentValue;
        }

        double target() {
            return targetValue;
        }

        boolean isRunning() {
            return timer.isRunning();
        }

        long elapsedMillis() {
            if (durationNanos <= 0L) return 0L;
            return Math.max(0L, (clock.getAsLong() - startNanos) / NANOS_PER_MILLI);
        }

        /** Jumps immediately to {@code value} and cancels any active timer. */
        void snapTo(final double value) {
            timer.stop();
            startValue = value;
            currentValue = value;
            targetValue = value;
            durationNanos = 0L;
        }

        /** Stops any active timer while retaining the current interpolated value. */
        void stop() {
            timer.stop();
        }

        /** Animates from the current value to {@code target}, seamlessly interrupting prior motion. */
        void animateTo(
                final double target,
                final int durationMs,
                final Curve curve,
                final Runnable onTick,
                final Runnable onFinish) {
            this.curve = Objects.requireNonNull(curve, "curve");
            this.onTick = Objects.requireNonNull(onTick, "onTick");
            this.onFinish = Objects.requireNonNull(onFinish, "onFinish");
            if (durationMs <= 0 || Math.abs(target - currentValue) < VALUE_EPSILON) {
                snapTo(target);
                this.onTick.run();
                this.onFinish.run();
                return;
            }
            this.startValue = currentValue;
            this.targetValue = target;
            this.startNanos = clock.getAsLong();
            this.durationNanos = durationMs * NANOS_PER_MILLI;
            if (!timer.isRunning()) {
                timer.start();
            }
            this.onTick.run();
        }

        /** Advances one frame based on the injected clock; safe to invoke directly in tests. */
        void step() {
            if (durationNanos <= 0L) {
                timer.stop();
                return;
            }
            final double raw = clamp01((double) (clock.getAsLong() - startNanos) / (double) durationNanos);
            final double eased = curve.sample(raw);
            currentValue = lerp(startValue, targetValue, eased);
            if (raw >= 1.0) {
                currentValue = targetValue;
                durationNanos = 0L;
                timer.stop();
                onTick.run();
                onFinish.run();
            } else {
                onTick.run();
            }
        }
    }
}
