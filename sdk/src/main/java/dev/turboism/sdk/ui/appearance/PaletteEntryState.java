package dev.turboism.sdk.ui.appearance;

import java.util.Objects;
import java.util.Optional;

/**
 * Five independent properties of one Cubism palette entry.
 *
 * @param fontSize the font size
 * @param bold the bold
 * @param italic the italic
 * @param textColor the text color
 * @param backgroundColor the background color
 */
public record PaletteEntryState(
        Optional<Float> fontSize,
        Optional<Boolean> bold,
        Optional<Boolean> italic,
        Optional<UiColor> textColor,
        Optional<UiColor> backgroundColor) {

    /**
     * Creates a new {@code PaletteEntryState} instance.
     *
     * @param fontSize the font size
     * @param bold the bold
     * @param italic the italic
     * @param textColor the text color
     * @param backgroundColor the background color
     */
    public PaletteEntryState {
        fontSize = requireFontSize(fontSize);
        bold = Objects.requireNonNull(bold, "bold");
        italic = Objects.requireNonNull(italic, "italic");
        textColor = Objects.requireNonNull(textColor, "textColor");
        backgroundColor = Objects.requireNonNull(backgroundColor, "backgroundColor");
    }

    private static Optional<Float> requireFontSize(final Optional<Float> value) {
        Objects.requireNonNull(value, "fontSize");
        value.ifPresent(size -> {
            if (!Float.isFinite(size) || size < 6.0F || size > 96.0F) {
                throw new IllegalArgumentException("font size must be between 6 and 96 points");
            }
        });
        return value;
    }

    /**
     * @return a state that asserts nothing: every property is absent, so
     *     applying it leaves the palette entry as the Editor styled it
     */
    public static PaletteEntryState empty() {
        return new PaletteEntryState(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }
}
