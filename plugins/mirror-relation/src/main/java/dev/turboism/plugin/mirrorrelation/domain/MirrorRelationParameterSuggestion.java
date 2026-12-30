package dev.turboism.plugin.mirrorrelation.domain;

import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure SDK-side helper suggesting left/right counterpart names, IDs, and default parameter rules
 * in the Mirror Relation configuration dialog.
 */
public final class MirrorRelationParameterSuggestion {

    private static final Pattern CAMEL_LR_PATTERN = Pattern.compile("([a-z0-9])([LR])(?=[A-Z0-9_]|$)");
    private static final String[][] TOKEN_SWAPS = {
        {"_L_", "_R_"},
        {"_R_", "_L_"},
        {"Left", "Right"},
        {"Right", "Left"},
        {"LEFT", "RIGHT"},
        {"RIGHT", "LEFT"},
        {"left", "right"},
        {"right", "left"},
        {"左", "右"},
        {"右", "左"}
    };
    private static final String[][] SUFFIX_SWAPS = {
        {"_L", "_R"},
        {"_R", "_L"},
        {"-L", "-R"},
        {"-R", "-L"},
        {" L", " R"},
        {" R", " L"}
    };
    private static final String[] HORIZONTAL_INVERT_TOKENS = {
        "anglex", "anglez", "bodyanglex", "bodyanglez", "eyeballx", "browlx", "browrx", "mouthform", "x", "roll"
    };
    private static final String[] VERTICAL_INVERT_TOKENS = {"angley", "bodyangley", "eyebally", "y"};

    private MirrorRelationParameterSuggestion() {}

    /**
     * Suggests a mirrored partner name or identifier by swapping L/R or Left/Right markers.
     *
     * @param text source name or identifier
     * @return suggested counterpart, or empty if no directional marker matched
     */
    public static Optional<String> suggestCounterpart(final String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        for (final String[] swap : SUFFIX_SWAPS) {
            if (text.endsWith(swap[0])) {
                return Optional.of(text.substring(0, text.length() - swap[0].length()) + swap[1]);
            }
        }
        for (final String[] swap : TOKEN_SWAPS) {
            if (text.contains(swap[0])) {
                return Optional.of(text.replace(swap[0], swap[1]));
            }
        }
        final Matcher camel = CAMEL_LR_PATTERN.matcher(text);
        if (camel.find()) {
            final String swapped = "L".equals(camel.group(2)) ? "R" : "L";
            return Optional.of(text.substring(0, camel.start(2)) + swapped + text.substring(camel.end(2)));
        }
        return Optional.empty();
    }

    /**
     * Suggests a default display name for a mirrored duplicate when no L/R token exists.
     *
     * @param sourceName original object display name
     * @return suggested mirrored display name
     */
    public static String suggestMirroredObjectName(final String sourceName) {
        return suggestCounterpart(sourceName).orElse(sourceName + " (Mirror)");
    }

    /**
     * Builds a smart initial parameter mapping row for one parameter bound on object A.
     *
     * @param bound parameter bound on source object A
     * @param allModelParams all parameters in the active model
     * @param axis mirror axis specification
     * @param preferCreateIfMissing whether to propose creating a missing counterpart parameter
     * @return suggested initial parameter rule
     */
    public static MirrorParameterRule suggestInitialRule(
            final MirrorBoundParameterInfo bound,
            final List<MirrorBoundParameterInfo> allModelParams,
            final MirrorAxisSpec axis,
            final boolean preferCreateIfMissing) {
        final Optional<String> counterpartId = suggestCounterpart(bound.parameterId());
        final boolean invert = shouldDefaultInvert(bound.parameterId(), bound.name(), axis);
        if (counterpartId.isPresent()) {
            final String candidateId = counterpartId.get();
            for (final MirrorBoundParameterInfo existing : allModelParams) {
                if (candidateId.equals(existing.parameterId())) {
                    return MirrorParameterRule.existingCounterpart(
                            bound.parameterId(), candidateId, false, bound.blendShape());
                }
            }
            if (preferCreateIfMissing) {
                final String suggestedName = suggestCounterpart(bound.name()).orElse(candidateId);
                return new MirrorParameterRule(
                        bound.parameterId(),
                        candidateId,
                        MirrorParameterMode.CREATE_COUNTERPART,
                        false,
                        suggestedName,
                        bound.minValue(),
                        bound.defaultValue(),
                        bound.maxValue(),
                        bound.blendShape());
            }
        }
        return MirrorParameterRule.sameParameter(bound.parameterId(), invert, bound.blendShape());
    }

    private static boolean shouldDefaultInvert(
            final String parameterId, final String displayName, final MirrorAxisSpec axis) {
        if (!axis.mirrorPosition()) {
            return false;
        }
        final String combined = (parameterId + " " + displayName).toLowerCase(Locale.ROOT);
        final String[] tokens = axis.isPrimarilyVertical() ? HORIZONTAL_INVERT_TOKENS : VERTICAL_INVERT_TOKENS;
        for (final String token : tokens) {
            if (token.length() == 1) {
                if (combined.endsWith(token) || combined.contains("_" + token)) {
                    return true;
                }
            } else if (combined.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
