package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.Objects;

/**
 * Maps a Cubism parameter value range {@code [minParam, defaultParam, maxParam]} to an additive
 * bone transform delta {@code [minDelta, defaultDelta, maxDelta]} via piecewise linear interpolation.
 *
 * @param parameterId Cubism parameter identifier (e.g. {@code ParamAngleZ})
 * @param boneId driven bone identifier
 * @param channel target local bone channel
 * @param minParam parameter minimum value
 * @param defaultParam parameter default value
 * @param maxParam parameter maximum value
 * @param minDelta bone channel delta at {@code minParam}
 * @param defaultDelta bone channel delta at {@code defaultParam}
 * @param maxDelta bone channel delta at {@code maxParam}
 */
public record ParameterBoneMapping(
        String parameterId,
        String boneId,
        ParameterBoneChannel channel,
        double minParam,
        double defaultParam,
        double maxParam,
        double minDelta,
        double defaultDelta,
        double maxDelta) {

    /**
     * Validates identifiers and finite range bounds.
     *
     * @param parameterId Cubism parameter ID
     * @param boneId driven bone ID
     * @param channel bone channel
     * @param minParam minimum parameter value
     * @param defaultParam default parameter value
     * @param maxParam maximum parameter value
     * @param minDelta delta at minimum
     * @param defaultDelta delta at default
     * @param maxDelta delta at maximum
     */
    public ParameterBoneMapping {
        if (parameterId == null || parameterId.isBlank()) {
            throw new IllegalArgumentException("parameterId must not be null or blank");
        }
        if (boneId == null || boneId.isBlank()) {
            throw new IllegalArgumentException("boneId must not be null or blank");
        }
        channel = Objects.requireNonNull(channel, "channel");
        if (!Double.isFinite(minParam)
                || !Double.isFinite(defaultParam)
                || !Double.isFinite(maxParam)
                || !Double.isFinite(minDelta)
                || !Double.isFinite(defaultDelta)
                || !Double.isFinite(maxDelta)) {
            throw new IllegalArgumentException("ParameterBoneMapping values must be finite");
        }
        if (minParam > defaultParam || defaultParam > maxParam) {
            throw new IllegalArgumentException("Expected minParam <= defaultParam <= maxParam");
        }
    }

    /**
     * Evaluates the additive bone channel delta for the given parameter value.
     *
     * @param paramValue current Cubism parameter value
     * @return interpolated channel delta
     */
    public double evaluate(final double paramValue) {
        final double clamped = Math.max(minParam, Math.min(maxParam, paramValue));
        if (clamped <= defaultParam) {
            final double span = defaultParam - minParam;
            if (span <= 1e-12) {
                return defaultDelta;
            }
            final double t = (clamped - minParam) / span;
            return minDelta + (defaultDelta - minDelta) * t;
        }
        final double span = maxParam - defaultParam;
        if (span <= 1e-12) {
            return defaultDelta;
        }
        final double t = (clamped - defaultParam) / span;
        return defaultDelta + (maxDelta - defaultDelta) * t;
    }
}
