package dev.turboism.ui.mesh;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.contribution.MeshToolbarContributionDescriptor;
import dev.turboism.ui.contribution.MeshToolbarSliderContributionDescriptor;
import java.util.function.IntConsumer;

/** Toolkit-neutral native mesh-toolbar materialization seam. */
public interface MeshToolbarHostOperations {
    /**
     * Adds one generation-owned tool button and returns its removal handle.
     *
     * @param contribution the contribution
     * @param action the action
     * @return the add button
     */
    ButtonHandle addButton(MeshToolbarContributionDescriptor contribution, Runnable action);

    /**
     * Adds one generation-owned radius control with an isolated change callback.
     *
     * @param contribution the contribution
     * @param onChanged the on changed
     * @return the add slider
     */
    SliderHandle addSlider(MeshToolbarSliderContributionDescriptor contribution, IntConsumer onChanged);

    /**
     * Rebuild signals dispose current controls before the provider rematerializes them.
     *
     * @param reconcile the reconcile
     * @return the on rebuild
     */
    default Registration onRebuild(final Runnable reconcile) {
        return () -> {};
    }

    /** Exact native button ownership and selected-state update. */
    interface ButtonHandle extends Registration {
        /**
         * Synchronizes the native selected state with the custom-tool coordinator.
         *
         * @param selected whether selected is enabled
         */
        void setSelected(boolean selected);
    }

    /** Exact native slider ownership and integer value access. */
    interface SliderHandle extends Registration {
        /**
         * Synchronizes visibility with the active tool of the slider owner.
         *
         * @param visible whether visible is enabled
         */
        void setVisible(boolean visible);

        /**
         * Reads the current native slider value.
         *
         * @return the value
         */
        int value();

        /**
         * Sets a bounded native slider value.
         *
         * @param value the value
         */
        void setValue(int value);
    }
}
