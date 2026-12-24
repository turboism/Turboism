package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Partial update patch applied to one view's Onion Skin settings.
 *
 * <p>Present fields overwrite the corresponding host setting; empty fields remain unchanged.</p>
 *
 * @param enabled optional enabled toggle
 * @param displayTarget optional Animation display target
 * @param frameInterval optional frame interval ({@code >= 1})
 * @param pastFrameCount optional past frame count ({@code >= 0})
 * @param pastOpacityDropOff optional past opacity drop-off ({@code [0, 10]})
 * @param pastTintColor optional past tint color
 * @param futureFrameCount optional future frame count ({@code >= 0})
 * @param futureOpacityDropOff optional future opacity drop-off ({@code [0, 10]})
 * @param futureTintColor optional future tint color
 * @param offsetX optional horizontal offset in pixels
 * @param offsetY optional vertical offset in pixels
 * @param displayInFront optional front-display flag
 * @param showWhilePlaying optional show-while-playing flag
 * @param modelImageEnabled optional Modeling model-image flag
 * @param lineEnabled optional Modeling trajectory-line flag
 * @param keyformSize optional Modeling keyform ghost range ({@code >= 0})
 * @param modelingColor optional Modeling tint color
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinSettingsPatch(
        Optional<Boolean> enabled,
        Optional<OnionSkinDisplayTarget> displayTarget,
        Optional<Integer> frameInterval,
        Optional<Float> pastFrameCount,
        Optional<Integer> pastOpacityDropOff,
        Optional<OnionSkinColor> pastTintColor,
        Optional<Float> futureFrameCount,
        Optional<Integer> futureOpacityDropOff,
        Optional<OnionSkinColor> futureTintColor,
        Optional<Float> offsetX,
        Optional<Float> offsetY,
        Optional<Boolean> displayInFront,
        Optional<Boolean> showWhilePlaying,
        Optional<Boolean> modelImageEnabled,
        Optional<Boolean> lineEnabled,
        Optional<Float> keyformSize,
        Optional<OnionSkinColor> modelingColor) {

    /**
     * Normalizes null optionals to {@link Optional#empty()} and validates present values.
     *
     * @param enabled optional enabled toggle
     * @param displayTarget optional Animation display target
     * @param frameInterval optional frame interval
     * @param pastFrameCount optional past frame count
     * @param pastOpacityDropOff optional past opacity drop-off
     * @param pastTintColor optional past tint color
     * @param futureFrameCount optional future frame count
     * @param futureOpacityDropOff optional future opacity drop-off
     * @param futureTintColor optional future tint color
     * @param offsetX optional horizontal offset in pixels
     * @param offsetY optional vertical offset in pixels
     * @param displayInFront optional front-display flag
     * @param showWhilePlaying optional show-while-playing flag
     * @param modelImageEnabled optional Modeling model-image flag
     * @param lineEnabled optional Modeling trajectory-line flag
     * @param keyformSize optional Modeling keyform ghost range
     * @param modelingColor optional Modeling tint color
     */
    public OnionSkinSettingsPatch {
        enabled = normalize(enabled);
        displayTarget = normalize(displayTarget);
        frameInterval = normalize(frameInterval);
        pastFrameCount = normalize(pastFrameCount);
        pastOpacityDropOff = normalize(pastOpacityDropOff);
        pastTintColor = normalize(pastTintColor);
        futureFrameCount = normalize(futureFrameCount);
        futureOpacityDropOff = normalize(futureOpacityDropOff);
        futureTintColor = normalize(futureTintColor);
        offsetX = normalize(offsetX);
        offsetY = normalize(offsetY);
        displayInFront = normalize(displayInFront);
        showWhilePlaying = normalize(showWhilePlaying);
        modelImageEnabled = normalize(modelImageEnabled);
        lineEnabled = normalize(lineEnabled);
        keyformSize = normalize(keyformSize);
        modelingColor = normalize(modelingColor);

        frameInterval.ifPresent(v -> {
            if (v < 1) throw new IllegalArgumentException("frameInterval must be >= 1: " + v);
        });
        pastFrameCount.ifPresent(v -> validateNonNegativeFinite("pastFrameCount", v));
        futureFrameCount.ifPresent(v -> validateNonNegativeFinite("futureFrameCount", v));
        pastOpacityDropOff.ifPresent(v -> validateDropOff("pastOpacityDropOff", v));
        futureOpacityDropOff.ifPresent(v -> validateDropOff("futureOpacityDropOff", v));
        offsetX.ifPresent(v -> validateFinite("offsetX", v));
        offsetY.ifPresent(v -> validateFinite("offsetY", v));
        keyformSize.ifPresent(v -> validateNonNegativeFinite("keyformSize", v));
    }

    /**
     * Returns an empty patch that leaves all settings unchanged.
     *
     * @return empty settings patch
     */
    public static OnionSkinSettingsPatch empty() {
        return new OnionSkinSettingsPatch(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Applies this patch to an existing view settings snapshot, returning a new immutable snapshot.
     *
     * @param current existing view settings snapshot
     * @return updated immutable view settings snapshot
     */
    public OnionSkinViewSettings applyTo(final OnionSkinViewSettings current) {
        Objects.requireNonNull(current, "current");
        final OnionSkinFrameSideSettings nextPast = new OnionSkinFrameSideSettings(
                pastFrameCount.orElse(current.past().frameCount()),
                pastOpacityDropOff.orElse(current.past().opacityDropOff()),
                pastTintColor.orElse(current.past().tintColor()));
        final OnionSkinFrameSideSettings nextFuture = new OnionSkinFrameSideSettings(
                futureFrameCount.orElse(current.future().frameCount()),
                futureOpacityDropOff.orElse(current.future().opacityDropOff()),
                futureTintColor.orElse(current.future().tintColor()));
        return new OnionSkinViewSettings(
                current.view(),
                enabled.orElse(current.enabled()),
                displayTarget.orElse(current.displayTarget()),
                frameInterval.orElse(current.frameInterval()),
                nextPast,
                nextFuture,
                offsetX.orElse(current.offsetX()),
                offsetY.orElse(current.offsetY()),
                displayInFront.orElse(current.displayInFront()),
                showWhilePlaying.orElse(current.showWhilePlaying()),
                modelImageEnabled.orElse(current.modelImageEnabled()),
                lineEnabled.orElse(current.lineEnabled()),
                keyformSize.orElse(current.keyformSize()),
                modelingColor.orElse(current.modelingColor()));
    }

    private static <T> Optional<T> normalize(final Optional<T> value) {
        return value == null ? Optional.empty() : value;
    }

    private static void validateFinite(final String name, final float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    private static void validateNonNegativeFinite(final String name, final float value) {
        if (!Float.isFinite(value) || value < 0.0f) {
            throw new IllegalArgumentException(name + " must be finite and >= 0: " + value);
        }
    }

    private static void validateDropOff(final String name, final int value) {
        if (value < OnionSkinFrameSideSettings.MIN_OPACITY_DROP_OFF
                || value > OnionSkinFrameSideSettings.MAX_OPACITY_DROP_OFF) {
            throw new IllegalArgumentException(name + " must be in [0, 10]: " + value);
        }
    }
}
