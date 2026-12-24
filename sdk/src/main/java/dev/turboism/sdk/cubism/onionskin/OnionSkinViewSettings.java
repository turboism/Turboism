package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable Onion Skin configuration snapshot for one Cubism Editor view.
 *
 * @param view target editor view
 * @param enabled whether Onion Skin preview is enabled for this view
 * @param displayTarget display target mode (used by {@link OnionSkinView#ANIMATION})
 * @param frameInterval frame sampling interval ({@code >= 1}, used by {@link OnionSkinView#ANIMATION})
 * @param past past-pose frame range, opacity drop-off, and tint color
 * @param future future-pose frame range, opacity drop-off, and tint color
 * @param offsetX horizontal ghost offset in pixels
 * @param offsetY vertical ghost offset in pixels
 * @param displayInFront whether Onion Skin renders in front of normal layers
 * @param showWhilePlaying whether Onion Skin remains visible during playback
 * @param modelImageEnabled whether model images render in Modeling Onion Skin
 * @param lineEnabled whether trajectory lines render in Modeling Onion Skin
 * @param keyformSize keyform ghost range in Modeling Onion Skin
 * @param modelingColor tint color used by Modeling Onion Skin
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinViewSettings(
        OnionSkinView view,
        boolean enabled,
        OnionSkinDisplayTarget displayTarget,
        int frameInterval,
        OnionSkinFrameSideSettings past,
        OnionSkinFrameSideSettings future,
        float offsetX,
        float offsetY,
        boolean displayInFront,
        boolean showWhilePlaying,
        boolean modelImageEnabled,
        boolean lineEnabled,
        float keyformSize,
        OnionSkinColor modelingColor) {

    /**
     * Validates non-null components, positive frame interval, and finite numeric fields.
     *
     * @param view target editor view
     * @param enabled whether Onion Skin preview is enabled
     * @param displayTarget display target mode
     * @param frameInterval frame sampling interval
     * @param past past-pose frame settings
     * @param future future-pose frame settings
     * @param offsetX horizontal ghost offset in pixels
     * @param offsetY vertical ghost offset in pixels
     * @param displayInFront whether Onion Skin renders in front
     * @param showWhilePlaying whether Onion Skin remains visible during playback
     * @param modelImageEnabled whether model images render in Modeling Onion Skin
     * @param lineEnabled whether trajectory lines render in Modeling Onion Skin
     * @param keyformSize keyform ghost range in Modeling Onion Skin
     * @param modelingColor tint color used by Modeling Onion Skin
     */
    public OnionSkinViewSettings {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(displayTarget, "displayTarget");
        if (frameInterval < 1) {
            throw new IllegalArgumentException("frameInterval must be >= 1: " + frameInterval);
        }
        Objects.requireNonNull(past, "past");
        Objects.requireNonNull(future, "future");
        if (!Float.isFinite(offsetX)) {
            throw new IllegalArgumentException("offsetX must be finite: " + offsetX);
        }
        if (!Float.isFinite(offsetY)) {
            throw new IllegalArgumentException("offsetY must be finite: " + offsetY);
        }
        if (!Float.isFinite(keyformSize) || keyformSize < 0.0f) {
            throw new IllegalArgumentException("keyformSize must be finite and >= 0: " + keyformSize);
        }
        Objects.requireNonNull(modelingColor, "modelingColor");
    }

    /**
     * Returns default Cubism-matching settings for the requested view.
     *
     * @param view target editor view
     * @return default settings for the view
     */
    public static OnionSkinViewSettings defaults(final OnionSkinView view) {
        Objects.requireNonNull(view, "view");
        final OnionSkinColor pastDefault = OnionSkinColor.fromArgb(452919296);
        final OnionSkinColor futureDefault = OnionSkinColor.fromArgb(436211455);
        final OnionSkinColor modelerDefault = OnionSkinColor.fromArgb(1728053247);
        final boolean inFrontDefault = view != OnionSkinView.MODELING;
        return new OnionSkinViewSettings(
                view,
                false,
                OnionSkinDisplayTarget.ALL_FRAMES,
                1,
                new OnionSkinFrameSideSettings(5.0f, 0, pastDefault),
                new OnionSkinFrameSideSettings(5.0f, 0, futureDefault),
                0.0f,
                0.0f,
                inFrontDefault,
                true,
                true,
                true,
                5.0f,
                modelerDefault);
    }
}
