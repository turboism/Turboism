package dev.turboism.ui.toolbar;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Native-independent operations required by the horizontal-toolbar provider. */
public interface HorizontalToolbarHostOperations {

    /**
     * Attaches the horizontal toolbar contribution and wires its buttons.
     *
     * @param descriptor the contribution to install
     * @param click receives a button's action id on activation
     * @return a registration that removes the toolbar when disposed
     */
    Registration attach(HorizontalToolbarContributionDescriptor descriptor, Consumer<String> click);

    /**
     * Attaches a horizontal toolbar or declarative panel strip and routes actions with optional
     * {@link UiActionEvent} payloads.
     *
     * @param descriptor the contribution to install
     * @param action receives an action id and optional UI action payload on activation
     * @return a registration (optionally implementing {@link UpdatableRegistration}) that removes
     *     the strip when disposed
     */
    default Registration attach(
            final HorizontalToolbarContributionDescriptor descriptor,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        return attach(descriptor, actionId -> action.accept(actionId, Optional.empty()));
    }

    /**
     * Registers a callback fired when the host rebuilds the toolbar area.
     *
     * @param reconcile re-attaches the contribution after a rebuild
     * @return a registration removing the callback when disposed; the default is a no-op
     *         registration for hosts that never rebuild
     */
    default Registration onRebuild(final Runnable reconcile) {
        return () -> {};
    }

    /**
     * Optional registration handle returned by {@link #attach} that supports in-place diff updates
     * for declarative {@link dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution} strips without
     * removing and re-adding the host container.
     */
    interface UpdatableRegistration extends Registration {
        /**
         * Attempts to update the attached strip in place to match {@code descriptor}.
         *
         * @param descriptor the updated contribution descriptor
         * @return {@code true} if updated in place, or {@code false} if the provider should tear
         *     down and re-attach
         */
        boolean update(HorizontalToolbarContributionDescriptor descriptor);
    }
}
