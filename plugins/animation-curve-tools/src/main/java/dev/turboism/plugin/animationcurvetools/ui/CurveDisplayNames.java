package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * Resolves localized display names for {@link AnimationEasingPreset}, easing families,
 * {@link AnimationTrackKind}, and {@link ParameterBookmarkConflictPolicy} so raw Java enum
 * constant names are never exposed in the UI.
 */
final class CurveDisplayNames {

    private CurveDisplayNames() {}

    static String presetName(final AnimationEasingPreset preset, final Function<String, String> text) {
        Objects.requireNonNull(preset, "preset");
        Objects.requireNonNull(text, "text");
        return text.apply("easing.preset." + preset.name().toLowerCase(Locale.ROOT));
    }

    static String familyName(final String family, final Function<String, String> text) {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(text, "text");
        return text.apply("easing.family." + family.toLowerCase(Locale.ROOT));
    }

    static String trackKindName(final AnimationTrackKind kind, final Function<String, String> text) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        return text.apply("track.kind." + kind.name().toLowerCase(Locale.ROOT));
    }

    static String bookmarkConflictPolicyName(
            final ParameterBookmarkConflictPolicy policy, final Function<String, String> text) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(text, "text");
        return text.apply("tab.bookmarks.policy." + policy.name().toLowerCase(Locale.ROOT));
    }
}
