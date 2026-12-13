package dev.turboism.sdk.ui.context;

/** Immutable, generation-bound panel-tab context supplied to a Tab action. */
public record PanelTabSelection(long hostGeneration, String panelId, boolean floating) {
    public PanelTabSelection {
        if (hostGeneration <= 0) {
            throw new IllegalArgumentException("hostGeneration must be positive");
        }
        panelId = ContextMenuContracts.requireText(panelId, "panelId");
    }
}
