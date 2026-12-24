package dev.turboism.sdk.ui.appearance;

import java.util.Objects;
import java.util.Optional;

/**
 * Native label-color value plus the host-rendered color when the host exposes one.
 *
 * @param labelColor the label color
 * @param actualColor the actual color
 */
public record NativeLabelColorState(NativeLabelColor labelColor, Optional<UiColor> actualColor) {
    /**
     * Creates a new {@code NativeLabelColorState} instance.
     *
     * @param labelColor the label color
     * @param actualColor the actual color
     */
    public NativeLabelColorState {
        labelColor = Objects.requireNonNull(labelColor, "labelColor");
        actualColor = Objects.requireNonNull(actualColor, "actualColor");
    }
}
