package dev.turboism.adapter.cubism.mirror;

import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure parameter counterpart naming inference, value-inversion math, and default rule planning for
 * Mirror Relations.
 */
public final class MirrorParameterMapper {

    private static final float RANGE_EPSILON = 1.0E-6f;
    private static final float SNAP_EPSILON = 1.0E-4f;
    private static final double DECIMAL_ROUND_SCALE = 10000.0;

    private static final Pattern DELIMITED_LR = Pattern.compile("(?<![A-Za-z0-9])([LR])(?![A-Za-z0-9])");
    private static final Pattern TRAILING_LR = Pattern.compile("([_\\-\\s])([LR])$");
    private static final Pattern CAMEL_LR = Pattern.compile(
            "(Eye|Brow|Arm|Hand|Leg|Foot|Ear|Wing|Cheek|Shoulder|Hair|Horn|Ribbon|Sleeve|Collar|Side|Part|Warp|Rot|Mesh)(L|R)(?=[A-Z0-9_\\-]|$)");

    private static final String[][] TOKEN_PAIRS = {
        {"Left", "Right"},
        {"LEFT", "RIGHT"},
        {"left", "right"},
        {"左", "右"}
    };

    private static final String[] VERTICAL_AXIS_INVERT_TOKENS = {
        "anglex", "anglez", "bodyanglex", "bodyanglez", "eyeballx", "roll", "tilt", "yaw", "左右", "横", "倾斜"
    };
    private static final String[] HORIZONTAL_AXIS_INVERT_TOKENS = {
        "angley", "bodyangley", "eyebally", "pitch", "上下", "纵"
    };

    private MirrorParameterMapper() {}

    /**
     * Infers a mirrored L/R counterpart identifier or display name when a clear side token exists.
     *
     * @param source original identifier or display name
     * @return mirrored counterpart suggestion, or empty when no L/R token is recognized
     */
    public static Optional<String> suggestCounterpart(final String source) {
        if (source == null || source.isBlank()) {
            return Optional.empty();
        }
        for (final String[] pair : TOKEN_PAIRS) {
            if (source.contains(pair[0])) {
                return Optional.of(source.replace(pair[0], pair[1]));
            }
            if (source.contains(pair[1])) {
                return Optional.of(source.replace(pair[1], pair[0]));
            }
        }
        final Matcher camel = CAMEL_LR.matcher(source);
        if (camel.find()) {
            final String swapped = "L".equals(camel.group(2)) ? "R" : "L";
            return Optional.of(source.substring(0, camel.start(2)) + swapped + source.substring(camel.end(2)));
        }
        final Matcher trailing = TRAILING_LR.matcher(source);
        if (trailing.find()) {
            final String swapped = "L".equals(trailing.group(2)) ? "R" : "L";
            return Optional.of(source.substring(0, trailing.start(2)) + swapped + source.substring(trailing.end(2)));
        }
        final Matcher delimited = DELIMITED_LR.matcher(source);
        if (delimited.find()) {
            final String swapped = "L".equals(delimited.group(1)) ? "R" : "L";
            return Optional.of(source.substring(0, delimited.start(1)) + swapped + source.substring(delimited.end(1)));
        }
        return Optional.empty();
    }

    /**
     * Suggests a mirrored object display name for Entry 1 duplication.
     *
     * @param sourceName original object display name
     * @return inferred mirrored name (or {@code sourceName + "_Mirror"} when no L/R token exists)
     */
    public static String suggestMirroredObjectName(final String sourceName) {
        final String base = sourceName == null || sourceName.isBlank() ? "Object" : sourceName.trim();
        return suggestCounterpart(base).orElse(base + "_Mirror");
    }

    /**
     * Suggests whether key values on {@code parameterId} should invert across {@code axis}.
     *
     * @param parameterId parameter ID string
     * @param displayName parameter display name
     * @param axis reflection axis
     * @return {@code true} when parameter motion typically reverses across the mirror plane
     */
    public static boolean suggestInvertValues(
            final String parameterId, final String displayName, final MirrorAxisSpec axis) {
        Objects.requireNonNull(axis, "axis");
        if (!axis.mirrorPosition()) {
            return false;
        }
        final String combined = ((parameterId == null ? "" : parameterId)
                        + " "
                        + (displayName == null ? "" : displayName))
                .toLowerCase(Locale.ROOT);
        final String[] tokens =
                axis.isPrimarilyVertical() ? VERTICAL_AXIS_INVERT_TOKENS : HORIZONTAL_AXIS_INVERT_TOKENS;
        for (final String token : tokens) {
            if (combined.contains(token)) {
                return true;
            }
        }
        if (axis.isPrimarilyVertical() && (combined.endsWith("x") || combined.endsWith("_x"))) {
            return true;
        }
        return !axis.isPrimarilyVertical() && (combined.endsWith("y") || combined.endsWith("_y"));
    }

    /**
     * Maps a key value from source parameter range into destination parameter range with optional
     * range reflection.
     *
     * @param value source key value
     * @param srcMin source parameter minimum
     * @param srcMax source parameter maximum
     * @param dstMin destination parameter minimum
     * @param dstMax destination parameter maximum
     * @param invert whether to mirror normalized progress ({@code t -> 1 - t})
     * @return mapped and cleanly rounded destination key value
     */
    public static float mapKeyValue(
            final float value,
            final float srcMin,
            final float srcMax,
            final float dstMin,
            final float dstMax,
            final boolean invert) {
        final float srcSpan = srcMax - srcMin;
        final float dstSpan = dstMax - dstMin;
        if (Math.abs(srcSpan) <= RANGE_EPSILON || Math.abs(dstSpan) <= RANGE_EPSILON) {
            return dstMin;
        }
        final float t = (value - srcMin) / srcSpan;
        final float mappedT = invert ? (1.0f - t) : t;
        final float raw = dstMin + mappedT * dstSpan;
        final float clamped = Math.max(Math.min(dstMin, dstMax), Math.min(Math.max(dstMin, dstMax), raw));
        if (Math.abs(clamped) <= SNAP_EPSILON) {
            return 0.0f;
        }
        if (Math.abs(clamped - dstMin) <= SNAP_EPSILON) {
            return dstMin;
        }
        if (Math.abs(clamped - dstMax) <= SNAP_EPSILON) {
            return dstMax;
        }
        return (float) (Math.rint(clamped * DECIMAL_ROUND_SCALE) / DECIMAL_ROUND_SCALE);
    }

    /**
     * Builds a recommended {@link MirrorParameterRule} for one source parameter using model metadata
     * and the configured default policy.
     *
     * @param source bound source parameter descriptor
     * @param modelParameters all parameters currently present on the model
     * @param policy default parameter pairing policy
     * @param axis mirror axis specification
     * @param defaultInvert fallback invert flag when auto-heuristic is false
     * @return immutable parameter rule ready for UI editing or immediate execution
     */
    public static MirrorParameterRule buildDefaultRule(
            final MirrorBoundParameterInfo source,
            final List<MirrorBoundParameterInfo> modelParameters,
            final MirrorDefaultParamPolicy policy,
            final MirrorAxisSpec axis,
            final boolean defaultInvert) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(modelParameters, "modelParameters");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(axis, "axis");

        final Optional<String> counterpartId = suggestCounterpart(source.parameterId());
        final Optional<String> counterpartName = suggestCounterpart(source.name());
        final boolean autoInvert = defaultInvert
                || (counterpartId.isEmpty() && suggestInvertValues(source.parameterId(), source.name(), axis));

        if (policy == MirrorDefaultParamPolicy.SAME_PARAMETER) {
            return MirrorParameterRule.sameParameter(source.parameterId(), autoInvert, source.blendShape());
        }

        if (counterpartId.isPresent()) {
            final String candidateId = counterpartId.get();
            for (final MirrorBoundParameterInfo existing : modelParameters) {
                if (existing.parameterId().equals(candidateId) && existing.blendShape() == source.blendShape()) {
                    return MirrorParameterRule.existingCounterpart(
                            source.parameterId(), existing.parameterId(), defaultInvert, source.blendShape());
                }
            }
            if (policy == MirrorDefaultParamPolicy.AUTO_CREATE_COUNTERPART) {
                return new MirrorParameterRule(
                        source.parameterId(),
                        candidateId,
                        MirrorParameterMode.CREATE_COUNTERPART,
                        defaultInvert,
                        counterpartName.orElse(candidateId),
                        source.minValue(),
                        source.defaultValue(),
                        source.maxValue(),
                        source.blendShape());
            }
        }

        return MirrorParameterRule.sameParameter(source.parameterId(), autoInvert, source.blendShape());
    }
}
