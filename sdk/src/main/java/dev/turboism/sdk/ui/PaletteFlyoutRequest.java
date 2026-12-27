package dev.turboism.sdk.ui;

/**
 * Request to display a live workspace palette tab inside the shared vertical-toolbar flyout.
 *
 * @param paletteId host palette identifier to borrow into the flyout
 * @param toolbarId vertical-toolbar contribution ID owning the anchor button
 * @param buttonId vertical-toolbar button ID anchoring the flyout position
 * @param syncScrollPosition whether the dock and flyout views share scroll positions
 * @param syncSelection whether the dock and flyout views share selection state
 * @param syncFilter whether the dock and flyout views share one filter box
 * @param syncExpandState whether the dock and flyout views share tree and folder expansion state
 */
public record PaletteFlyoutRequest(
        String paletteId,
        String toolbarId,
        String buttonId,
        boolean syncScrollPosition,
        boolean syncSelection,
        boolean syncFilter,
        boolean syncExpandState) {

    /**
     * Creates a new {@code PaletteFlyoutRequest} instance with default view options.
     *
     * @param paletteId the palette ID
     * @param toolbarId the toolbar ID
     * @param buttonId the button ID
     */
    public PaletteFlyoutRequest(final String paletteId, final String toolbarId, final String buttonId) {
        this(paletteId, toolbarId, buttonId, false, false, false, false);
    }

    /**
     * Creates a new {@code PaletteFlyoutRequest} instance with an explicit scroll sync setting.
     *
     * @param paletteId the palette ID
     * @param toolbarId the toolbar ID
     * @param buttonId the button ID
     * @param syncScrollPosition whether the dock and flyout views share scroll positions
     */
    public PaletteFlyoutRequest(
            final String paletteId, final String toolbarId, final String buttonId, final boolean syncScrollPosition) {
        this(paletteId, toolbarId, buttonId, syncScrollPosition, false, false, false);
    }

    /**
     * Creates a new {@code PaletteFlyoutRequest} instance.
     *
     * @param paletteId the palette ID
     * @param toolbarId the toolbar ID
     * @param buttonId the button ID
     * @param syncScrollPosition whether the dock and flyout views share scroll positions
     * @param syncSelection whether the dock and flyout views share selection state
     * @param syncFilter whether the dock and flyout views share one filter box
     * @param syncExpandState whether the dock and flyout views share tree and folder expansion state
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
