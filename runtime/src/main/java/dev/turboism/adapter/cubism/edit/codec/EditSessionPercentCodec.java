package dev.turboism.adapter.cubism.edit.codec;

/**
 * Unified percentage/native-float codec and host read-path normalizer for {@code EditSession}
 * object properties.
 *
 * <p>Live2D Cubism Editor stores {@code opacity} in native {@code [0.0f, 1.0f]} and rotation
 * deformer {@code scale} in native {@code [1.0E-4f, 100.0f]} ({@code 1.0f} = 100%), whereas the
 * Cubism External API 1.1.0 and Turboism {@code EditSession} surface expose both as percentages:
 * {@code opacity} in {@code [0.0, 100.0]} and {@code scale} in {@code [0.01, 10000.0]}. Because
 * Cubism's native form getters ({@code CPartForm}, {@code ACDrawableForm}, {@code ACDeformerForm},
 * {@code CRotationDeformerForm}) do not clamp at the host layer, read-path conversions clamp
 * out-of-range host values to the SDK contract bounds with a warning diagnostic rather than
 * failing {@code GetObject}.</p>
 */
public final class EditSessionPercentCodec {

    private static final System.Logger LOGGER = System.getLogger(EditSessionPercentCodec.class.getName());
    private static final int MIN_DRAW_ORDER = 0;
    private static final int MAX_DRAW_ORDER = 1000;
    private static final double PERCENT_FACTOR = 100.0;
    private static final double MIN_OPACITY_PERCENT = 0.0;
    private static final double MAX_OPACITY_PERCENT = 100.0;
    private static final double MIN_SCALE_PERCENT = 0.01;
    private static final double MAX_SCALE_PERCENT = 10000.0;
    private static final float NATIVE_SCALE_MIN = 1.0E-4f;

    private EditSessionPercentCodec() {}

    /**
     * Normalizes a host draw order into the SDK contract range {@code [0, 1000]}, clamping and
     * logging a warning diagnostic if the Cubism host form returned an out-of-range value.
     *
     * @param hostDrawOrder raw draw order read from a Cubism host form
     * @return draw order clamped to {@code [0, 1000]}
     */
    public static int clampDrawOrder(final int hostDrawOrder) {
        if (hostDrawOrder < MIN_DRAW_ORDER || hostDrawOrder > MAX_DRAW_ORDER) {
            final int clamped = Math.max(MIN_DRAW_ORDER, Math.min(MAX_DRAW_ORDER, hostDrawOrder));
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Clamping out-of-range Cubism host drawOrder {0} to {1} (expected [0, 1000])",
                    hostDrawOrder,
                    clamped);
            return clamped;
        }
        return hostDrawOrder;
    }

    /**
     * Converts a host native opacity ({@code [0.0f, 1.0f]}) to an {@code EditSession} percentage
     * ({@code [0.0, 100.0]}), clamping and logging a warning diagnostic if the host value falls
     * outside {@code [0.0, 1.0]}.
     *
     * @param nativeOpacity host native opacity in {@code [0.0, 1.0]}
     * @return opacity percentage clamped to {@code [0.0, 100.0]}
     * @throws IllegalArgumentException if {@code nativeOpacity} is not finite
     */
    public static double opacityToPercent(final double nativeOpacity) {
        if (!Double.isFinite(nativeOpacity)) {
            throw new IllegalArgumentException("native opacity must be finite");
        }
        final double percent = nativeOpacity * PERCENT_FACTOR;
        if (percent < MIN_OPACITY_PERCENT || percent > MAX_OPACITY_PERCENT) {
            final double clamped = Math.max(MIN_OPACITY_PERCENT, Math.min(MAX_OPACITY_PERCENT, percent));
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Clamping out-of-range Cubism host opacity {0} ({1}%) to {2}% (expected [0.0, 100.0]%)",
                    nativeOpacity,
                    percent,
                    clamped);
            return clamped;
        }
        return percent;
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
     * {@code EditSession} percentage ({@code [0.01, 10000.0]}), clamping and logging a warning
     * diagnostic if the host value falls outside {@code [1.0E-4f, 100.0f]}.
     *
     * @param nativeScale host native scale in {@code [1.0E-4, 100.0]}
     * @return scale percentage clamped to {@code [0.01, 10000.0]}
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
        if (percent < MIN_SCALE_PERCENT || percent > MAX_SCALE_PERCENT) {
            final double clamped = Math.max(MIN_SCALE_PERCENT, Math.min(MAX_SCALE_PERCENT, percent));
            LOGGER.log(
                    System.Logger.Level.WARNING,
                    "Clamping out-of-range Cubism host scale {0} ({1}%) to {2}% (expected [0.01, 10000.0]%)",
                    nativeScale,
                    percent,
                    clamped);
            return clamped;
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
