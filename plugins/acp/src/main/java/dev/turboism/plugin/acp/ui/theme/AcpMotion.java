package dev.turboism.plugin.acp.ui.theme;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Shared Swing motion primitives implementing desktop continuity curves, interruptible tracks,
 * and Reduce Motion fallbacks without external dependencies.
 */
public final class AcpMotion {

    /** Nominal frame interval in milliseconds for desktop animation timing. */
    public static final int FRAME_INTERVAL_MS = 16;
    /** Fallback opacity fade duration in milliseconds under Reduce Motion. */
    public static final int REDUCE_MOTION_FADE_MS = 150;

    /** Default popup expansion duration in milliseconds. */
    public static final int POPUP_EXPAND_MS = 220;
    /** Keyboard-triggered popup expansion duration in milliseconds. */
    public static final int POPUP_EXPAND_KEYBOARD_MS = 160;
    /** Popup highlight glide duration in milliseconds. */
    public static final int POPUP_HIGHLIGHT_MS = 140;
    /** Per-item stagger delay in milliseconds inside opening popups. */
    public static final int POPUP_ITEM_STAGGER_MS = 25;
    /** Maximum number of popup items receiving stagger offsets. */
    public static final int POPUP_MAX_STAGGER_ITEMS = 8;

    /** Pointer-triggered tab pill slide duration in milliseconds. */
    public static final int TAB_PILL_MS = 260;
    /** Keyboard-triggered tab pill slide duration in milliseconds. */
    public static final int TAB_PILL_KEYBOARD_MS = 200;

    /** Send/stop submit button morph duration in milliseconds. */
    public static final int SUBMIT_MORPH_MS = 220;
    /** Composer focus ring transition duration in milliseconds. */
    public static final int FOCUS_RING_MS = 180;

    /** Pointer-triggered session pill slide duration in milliseconds. */
    public static final int SESSION_PILL_MS = 220;
    /** Keyboard-triggered session pill slide duration in milliseconds. */
    public static final int SESSION_PILL_KEYBOARD_MS = 150;
    /** Transcript pane switch fade duration in milliseconds. */
    public static final int PANE_FADE_MS = 160;

    /** Filter list reflow animation duration in milliseconds. */
    public static final int FILTER_REFLOW_MS = 180;
    /** Collapsible strip expand/collapse duration in milliseconds. */
    public static final int STRIP_EXPAND_MS = 240;
    /** Attachment card reflow duration in milliseconds. */
    public static final int CARD_REFLOW_MS = 200;
    /** Expandable details reveal duration in milliseconds. */
    public static final int DETAILS_EXPAND_MS = 240;
    /** Smooth scroll-to-bottom duration in milliseconds. */
    public static final int SCROLL_TO_BOTTOM_MS = 200;
    /** Disclosure reveal fade duration in milliseconds. */
    public static final int DISCLOSURE_FADE_MS = 180;

    /** Normalized progress point where outgoing content reaches zero alpha. */
    public static final double EXIT_FADE_END = 0.30;
    /** Normalized progress point where incoming content begins fading in. */
    public static final double ENTER_FADE_START = 0.45;
    /** Fraction of popup open duration after which staggered items begin fading in. */
    public static final double STAGGER_START_RATIO = 0.45;

    /** Emphasized desktop deceleration curve for primary transitions. */
    public static final Curve EMPHASIZED = new CubicBezier(0.32, 0.72, 0.0, 1.0);
    /** Standard ease-in-out curve for symmetric transitions. */
    public static final Curve EASE_IN_OUT = new CubicBezier(0.42, 0.0, 0.58, 1.0);
    /** Linear clamped curve used for reduced-motion opacity fades. */
    public static final Curve LINEAR = t -> clamp01(t);

    private static final String REDUCE_MOTION_PROPERTY = "turboism.acp.reduceMotion";
    private static final String WIN_ANIMATION_PROPERTY = "win.clientarea.animation";
    private static final String ENV_REDUCE_MOTION = "REDUCE_MOTION";
    private static final String ENV_PREFERS_REDUCED = "PREFERS_REDUCED_MOTION";
    private static final double SOLVER_EPSILON = 1e-6;
    private static final int NEWTON_ITERATIONS = 6;
    private static final int BISECTION_ITERATIONS = 16;
    private static final int MAX_CHANNEL = 255;

    private static volatile Boolean reduceMotionOverride;

    private AcpMotion() {}

    /** Easing curve mapping normalized time in {@code [0, 1]} to eased progress. */
    @FunctionalInterface
    public interface Curve {
        /**
         * Evaluates the curve at a normalized time fraction.
         *
         * @param fraction normalized input progress in {@code [0, 1]}
         * @return eased progress value
         */
        double sample(double fraction);
    }

    /**
     * Overrides Reduce Motion detection for deterministic tests; pass {@code null} to restore detection.
     *
     * @param override forced Reduce Motion flag, or {@code null} to clear
     */
    public static void setReduceMotionOverride(final Boolean override) {
        reduceMotionOverride = override;
    }

    /**
     * Reports whether animations should remove spatial motion and keep only short opacity fades.
     *
     * @return {@code true} when Reduce Motion is enabled
     */
    public static boolean isReduceMotion() {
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

    /**
     * Detects whether the active AWT dispatch originated from a keyboard event.
     *
     * @return {@code true} when the current AWT event is a {@link KeyEvent}
     */
    public static boolean isKeyboardTriggered() {
        final AWTEvent current = EventQueue.getCurrentEvent();
        return current instanceof KeyEvent;
    }

    /**
     * Selects desktop duration, shortening keyboard triggers and clamping to fade duration under Reduce Motion.
     *
     * @param normalMs pointer-triggered duration in milliseconds
     * @param keyboardMs keyboard-triggered duration in milliseconds
     * @return effective transition duration in milliseconds
     */
    public static int effectiveDurationMs(final int normalMs, final int keyboardMs) {
        if (isReduceMotion()) return REDUCE_MOTION_FADE_MS;
        return isKeyboardTriggered() ? keyboardMs : normalMs;
    }

    /**
     * Clamps a scalar value into the closed unit interval {@code [0.0, 1.0]}.
     *
     * @param value input scalar
     * @return clamped value in {@code [0.0, 1.0]}
     */
    public static double clamp01(final double value) {
        if (value <= 0.0) return 0.0;
        if (value >= 1.0) return 1.0;
        return value;
    }

    /**
     * Linearly interpolates between {@code start} and {@code end}.
     *
     * @param start starting value
     * @param end ending value
     * @param fraction interpolation factor
     * @return interpolated scalar
     */
    public static double lerp(final double start, final double end, final double fraction) {
        return start + (end - start) * fraction;
    }

    /**
     * Fades outgoing content from 1.0 to 0.0 within the first 30% of transition progress.
     *
     * @param progress normalized transition progress
     * @return outgoing alpha in {@code [0.0, 1.0]}
     */
    public static float exitAlpha(final double progress) {
        if (progress <= 0.0) return 1.0F;
        if (progress >= EXIT_FADE_END) return 0.0F;
        return (float) clamp01(1.0 - progress / EXIT_FADE_END);
    }

    /**
     * Fades incoming content from 0.0 to 1.0 once 45% of spatial movement completes.
     *
     * @param progress normalized transition progress
     * @return incoming alpha in {@code [0.0, 1.0]}
     */
    public static float enterAlpha(final double progress) {
        if (progress <= ENTER_FADE_START) return 0.0F;
        if (progress >= 1.0) return 1.0F;
        return (float) clamp01((progress - ENTER_FADE_START) / (1.0 - ENTER_FADE_START));
    }

    /**
     * Computes staggered item opacity after the container reaches 45% of its opening duration.
     *
     * @param elapsedMs elapsed opening time in milliseconds
     * @param index zero-based item index
     * @param totalDurationMs total opening duration in milliseconds
     * @param staggerMs per-item stagger offset in milliseconds
     * @return item alpha in {@code [0.0, 1.0]}
     */
    public static float staggeredAlpha(
            final long elapsedMs, final int index, final int totalDurationMs, final int staggerMs) {
        if (totalDurationMs <= 0) return 1.0F;
        final int clampedIndex = Math.max(0, Math.min(index, POPUP_MAX_STAGGER_ITEMS));
        final double startMs = totalDurationMs * STAGGER_START_RATIO + clampedIndex * (double) staggerMs;
        final double fadeSpanMs = Math.max(1.0, totalDurationMs * (1.0 - STAGGER_START_RATIO));
        return (float) clamp01((elapsedMs - startMs) / fadeSpanMs);
    }

    /**
     * Linearly blends two RGBA colors while clamping channels to valid 8-bit bounds.
     *
     * @param from starting color
     * @param to target color
     * @param fraction blend factor in {@code [0.0, 1.0]}
     * @return blended RGBA color
     */
    public static Color blendColor(final Color from, final Color to, final double fraction) {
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
     * Event-driven scalar track that settles immediately to its target value without Swing timers,
     * keeping all ACP UI transitions strictly event-driven with zero periodic EDT wakeups.
     */
    public static final class Track {
        private double currentValue;
        private double targetValue;

        /**
         * Creates a scalar track initialized to {@code initialValue}.
         *
         * @param initialValue initial scalar value
         */
        public Track(final double initialValue) {
            this(initialValue, System::nanoTime);
        }

        /**
         * Creates a scalar track initialized to {@code initialValue} with a custom clock.
         *
         * @param initialValue initial scalar value
         * @param clock monotonic nanosecond clock supplier
         */
        public Track(final double initialValue, final LongSupplier clock) {
            Objects.requireNonNull(clock, "clock");
            this.currentValue = initialValue;
            this.targetValue = initialValue;
        }

        /**
         * Returns the current scalar value.
         *
         * @return current value
         */
        public double value() {
            return currentValue;
        }

        /**
         * Returns the latest target scalar value.
         *
         * @return target value
         */
        public double target() {
            return targetValue;
        }

        /**
         * Reports whether this track is currently animating.
         *
         * @return always {@code false} for event-driven immediate tracks
         */
        public boolean isRunning() {
            return false;
        }

        /**
         * Returns elapsed animation time in milliseconds.
         *
         * @return always {@code 0} for immediate tracks
         */
        public long elapsedMillis() {
            return 0L;
        }

        /**
         * Jumps immediately to {@code value}.
         *
         * @param value new current and target value
         */
        public void snapTo(final double value) {
            currentValue = value;
            targetValue = value;
        }

        /** No-op retained for caller lifecycle hooks; tracks do not own timers. */
        public void stop() {}

        /**
         * Settles immediately to {@code target} and fires the tick and finish callbacks once.
         *
         * @param target destination scalar value
         * @param durationMs nominal transition duration in milliseconds
         * @param curve easing curve
         * @param onTick callback invoked for frame update
         * @param onFinish callback invoked upon completion
         */
        public void animateTo(
                final double target,
                final int durationMs,
                final Curve curve,
                final Runnable onTick,
                final Runnable onFinish) {
            Objects.requireNonNull(curve, "curve");
            Objects.requireNonNull(onTick, "onTick");
            Objects.requireNonNull(onFinish, "onFinish");
            snapTo(target);
            onTick.run();
            onFinish.run();
        }

        /** No-op retained for test compatibility; tracks settle immediately on {@link #animateTo}. */
        public void step() {}
    }
}
