package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable snapshot of Onion Skin settings across all three Cubism views and active scene markers.
 *
 * @param modeling Modeling view Onion Skin settings
 * @param animation Animation view Onion Skin settings
 * @param formAnimation Form Animation view Onion Skin settings
 * @param markers active animation scene Onion Skin marker state
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinSnapshot(
        OnionSkinViewSettings modeling,
        OnionSkinViewSettings animation,
        OnionSkinViewSettings formAnimation,
        OnionSkinMarkerState markers) {

    /**
     * Validates all snapshot components are non-null and match their expected view.
     *
     * @param modeling Modeling view Onion Skin settings
     * @param animation Animation view Onion Skin settings
     * @param formAnimation Form Animation view Onion Skin settings
     * @param markers active animation scene Onion Skin marker state
     */
    public OnionSkinSnapshot {
        Objects.requireNonNull(modeling, "modeling");
        Objects.requireNonNull(animation, "animation");
        Objects.requireNonNull(formAnimation, "formAnimation");
        Objects.requireNonNull(markers, "markers");
        if (modeling.view() != OnionSkinView.MODELING) {
            throw new IllegalArgumentException("modeling settings must target MODELING");
        }
        if (animation.view() != OnionSkinView.ANIMATION) {
            throw new IllegalArgumentException("animation settings must target ANIMATION");
        }
        if (formAnimation.view() != OnionSkinView.FORM_ANIMATION) {
            throw new IllegalArgumentException("formAnimation settings must target FORM_ANIMATION");
        }
    }

    /**
     * Returns the settings for the requested view.
     *
     * @param view target editor view
     * @return view settings snapshot
     */
    public OnionSkinViewSettings settingsFor(final OnionSkinView view) {
        Objects.requireNonNull(view, "view");
        return switch (view) {
            case MODELING -> modeling;
            case ANIMATION -> animation;
            case FORM_ANIMATION -> formAnimation;
        };
    }

    /**
     * Returns default empty snapshot used when the service is unavailable.
     *
     * @return default Onion Skin snapshot
     */
    public static OnionSkinSnapshot defaults() {
        return new OnionSkinSnapshot(
                OnionSkinViewSettings.defaults(OnionSkinView.MODELING),
                OnionSkinViewSettings.defaults(OnionSkinView.ANIMATION),
                OnionSkinViewSettings.defaults(OnionSkinView.FORM_ANIMATION),
                OnionSkinMarkerState.unavailable());
    }
}
