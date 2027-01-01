package dev.turboism.adapter.cubism.edit.codec;

/**
 * Unified percentage/native-float codec for {@code EditSession} object properties.
 *
 * <p>Live2D Cubism Editor stores {@code opacity} in native {@code [0.0f, 1.0f]} and rotation
 * deformer {@code scale} in native {@code [1.0E-4f, 100.0f]} ({@code 1.0f} = 100%), whereas the
 * Cubism External API 1.1.0 and Turboism {@code EditSession} surface expose both as percentages:
 * {@code opacity} in {@code [0.0, 100.0]} and {@code scale} in {@code [0.01, 10000.0]}.</p>
 */
public final class EditSessionPercentCodec {

    private static final double PERCENT_FACTOR = 100.0;
    private static final double MIN_OPACITY_PERCENT = 0.0;
    private static final double MAX_OPACITY_PERCENT = 100.0;
    private static final double MIN_SCALE_PERCENT = 0.01;
    private static final double MAX_SCALE_PERCENT = 10000.0;
    private static final float NATIVE_SCALE_MIN = 1.0E-4f;

    private EditSessionPercentCodec() {}

    /**
     * Converts a host native opacity ({@code [0.0f, 1.0f]}) to an {@code EditSession} percentage
     * ({@code [0.0, 100.0]}).
     *
     * @param nativeOpacity host native opacity in {@code [0.0, 1.0]}
     * @return opacity percentage in {@code [0.0, 100.0]}
     * @throws IllegalArgumentException if {@code nativeOpacity} is not finite
     */
    public static double opacityToPercent(final double nativeOpacity) {
        if (!Double.isFinite(nativeOpacity)) {
            throw new IllegalArgumentException("native opacity must be finite");
        }
        return nativeOpacity * PERCENT_FACTOR;
    }

    /**
     * Converts an {@code EditSession} opacity percentage ({@code [0.0, 100.0]}) to a host native
     * {@code float} ({@code [0.0f, 1.0f]}).
     *
     * @param percentOpacity opacity percentage in {@code [0.0, 100.0]}
     * @return host native opacity float in {@code [0.0f, 1.0f]}
     * @throws IllegalArgumentException if {@code percentOpacity} is not finite or outside {@code [0.0, 100.0]}
     */
    public static float opacityToNative(final double percentOpacity) {
        if (!Double.isFinite(percentOpacity)
                || percentOpacity < MIN_OPACITY_PERCENT
                || percentOpacity > MAX_OPACITY_PERCENT) {
            throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + percentOpacity);
        }
        return (float) (percentOpacity / PERCENT_FACTOR);
    }

    /**
     * Converts a host native rotation-deformer scale ({@code [1.0E-4f, 100.0f]}) to an
     * {@code EditSession} percentage ({@code [0.01, 10000.0]}).
     *
     * @param nativeScale host native scale in {@code [1.0E-4, 100.0]}
     * @return scale percentage in {@code [0.01, 10000.0]}
     * @throws IllegalArgumentException if {@code nativeScale} is not finite
     */
    public static double scaleToPercent(final double nativeScale) {
        if (!Double.isFinite(nativeScale)) {
            throw new IllegalArgumentException("native scale must be finite");
        }
        final double percent = nativeScale * PERCENT_FACTOR;
        if ((float) nativeScale >= NATIVE_SCALE_MIN && percent < MIN_SCALE_PERCENT) {
            return MIN_SCALE_PERCENT;
        }
        return percent;
    }

    /**
     * Converts an {@code EditSession} rotation-deformer scale percentage ({@code [0.01, 10000.0]})
     * to a host native {@code float} ({@code [1.0E-4f, 100.0f]}).
     *
     * @param percentScale scale percentage in {@code [0.01, 10000.0]}
     * @return host native scale float in {@code [1.0E-4f, 100.0f]}
     * @throws IllegalArgumentException if {@code percentScale} is not finite or outside {@code [0.01, 10000.0]}
     */
    public static float scaleToNative(final double percentScale) {
        if (!Double.isFinite(percentScale) || percentScale < MIN_SCALE_PERCENT || percentScale > MAX_SCALE_PERCENT) {
            throw new IllegalArgumentException("scale must be in [0.01, 10000.0] percent, got: " + percentScale);
        }
        return (float) (percentScale / PERCENT_FACTOR);
    }
}
