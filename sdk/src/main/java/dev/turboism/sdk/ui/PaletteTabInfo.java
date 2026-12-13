package dev.turboism.sdk.ui;

/**
 * Immutable summary of a live workspace palette tab.
 *
 * @param paletteId host palette identifier (for example {@code com.live2d.Deformer} or {@code turboism:...})
 * @param title localized tab display title reported by the host
 * @param custom {@code true} when contributed by a Turboism plugin rather than native Cubism
 */
public record PaletteTabInfo(String paletteId, String title, boolean custom) {

    public PaletteTabInfo {
        if (paletteId == null || paletteId.isBlank()) {
            throw new IllegalArgumentException("paletteId must not be null or blank");
        }
        if (title == null || title.isBlank()) {
            title = paletteId;
        }
    }
}
