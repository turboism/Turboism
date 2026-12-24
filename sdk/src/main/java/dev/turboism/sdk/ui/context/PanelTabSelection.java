package dev.turboism.sdk.ui.context;

/**
 * Immutable, generation-bound panel-tab context supplied to a Tab action.
 *
 * @param hostGeneration the host generation
 * @param panelId the panel ID
 * @param floating the floating
 */
public record PanelTabSelection(long hostGeneration, String panelId, boolean floating) {
    /**
     * Creates a new {@code PanelTabSelection} instance.
     *
     * @param hostGeneration the host generation
     * @param panelId the panel ID
     * @param floating the floating
     */
    public PanelTabSelection {
        if (hostGeneration <= 0) {
            throw new IllegalArgumentException("hostGeneration must be positive");
        }
        panelId = ContextMenuContracts.requireText(panelId, "panelId");
    }
}
