package dev.turboism.ui.toolbar;

import java.util.List;
import java.util.Objects;

/** Native-independent operations required by the palette-toolbar provider. */
public interface PaletteToolbarHostOperations {

    /**
     * Replaces the complete four-Palette contribution snapshot and reconciles it immediately.
     *
     * @param contributions the contributions
     */
    void setContributions(List<ButtonContribution> contributions);

    /** Runs one lifecycle reconciliation immediately. */
    void reconcileNow();

    /** Clears only Toolbar contributions while preserving Filter slots and shared lifecycle polling. */
    void clearContributions();

    /**
     * Returns whether native contribution buttons are currently materialized.
     *
     * @return {@code true} if has live buttons
     */
    boolean hasLiveButtons();

    /**
     * One normalized button and its routed plugin action.
     *
     * @param descriptor the descriptor
     * @param action the action
     */
    record ButtonContribution(PaletteToolbarContributionDescriptor descriptor, Runnable action) {
        /**
         * Creates a new {@code ButtonContribution} instance.
         *
         * @param descriptor the descriptor
         * @param action the action
         */
        public ButtonContribution {
            Objects.requireNonNull(descriptor, "descriptor");
            Objects.requireNonNull(action, "action");
        }
    }
}
