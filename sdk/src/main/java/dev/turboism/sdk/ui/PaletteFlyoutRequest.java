package dev.turboism.sdk.ui;

/**
 * Request to display a live workspace palette tab inside the shared vertical-toolbar flyout.
 *
 * @param paletteId host palette identifier to borrow into the flyout
 * @param toolbarId vertical-toolbar contribution ID owning the anchor button
 * @param buttonId vertical-toolbar button ID anchoring the flyout position
 */
public record PaletteFlyoutRequest(String paletteId, String toolbarId, String buttonId) {

    /**
     * Creates a new {@code PaletteFlyoutRequest} instance.
     *
     * @param paletteId the palette ID
     * @param toolbarId the toolbar ID
     * @param buttonId the button ID
     */
    public PaletteFlyoutRequest {
        if (paletteId == null || paletteId.isBlank()) {
            throw new IllegalArgumentException("paletteId must not be null or blank");
        }
        if (toolbarId == null || toolbarId.isBlank()) {
            throw new IllegalArgumentException("toolbarId must not be null or blank");
        }
        if (buttonId == null || buttonId.isBlank()) {
            throw new IllegalArgumentException("buttonId must not be null or blank");
        }
    }
}
