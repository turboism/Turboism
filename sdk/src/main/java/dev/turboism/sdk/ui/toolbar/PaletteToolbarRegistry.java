package dev.turboism.sdk.ui.toolbar;

import dev.turboism.sdk.plugin.Registration;

/**
 * Host-side registry through which a plugin adds buttons to an Editor palette's toolbar.
 *
 * <p>Implementations are supplied by the runtime; plugins never construct one. Contributions are
 * owned by the returned {@link Registration}, which is the only way to take a button away again —
 * there is no remove-by-id operation.</p>
 */
public interface PaletteToolbarRegistry {

    /**
     * Adds one toolbar button to the palette named by the contribution.
     *
     * @param contribution what to add, and where
     * @return a handle whose closure removes the contributed button
     */
    Registration contribute(PaletteToolbarContribution contribution);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static PaletteToolbarRegistry unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}. */
    enum Unavailable implements PaletteToolbarRegistry {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration contribute(final PaletteToolbarContribution contribution) {
            java.util.Objects.requireNonNull(contribution, "contribution");
            throw new UnsupportedOperationException("paletteToolbar registry is not available");
        }
    }

    /**
     * A single toolbar button a plugin wants shown in a palette.
     *
     * @param contributionId identifier the plugin gives this contribution, used to tell its own
     *     contributions apart
     * @param actionId identifier of the action invoked when the button is pressed
     * @param labelKey i18n key resolved against the plugin's message bundle for the button label
     * @param iconResourcePath path of the icon resource within the plugin
     * @param paletteId identifier of the Editor palette whose toolbar receives the button
     * @param anchor placement hint relative to existing toolbar content
     * @param order sort key among contributions sharing the same anchor; lower sorts earlier
     * @param nativeIcon optional native icon reference; when present it takes precedence over the resource path
     */
    record PaletteToolbarContribution(
            String contributionId,
            String actionId,
            String labelKey,
            String iconResourcePath,
            String paletteId,
            String anchor,
            int order,
            dev.turboism.sdk.ui.resource.UiIconRef nativeIcon) {
        /**
         * Creates a contribution using a plugin-owned icon resource.
         *
         * @param contributionId the contribution ID
         * @param actionId the action ID
         * @param labelKey the label key
         * @param iconResourcePath the icon resource path
         * @param paletteId the palette ID
         * @param anchor the anchor
         * @param order the order
         */
        public PaletteToolbarContribution(
                String contributionId,
                String actionId,
                String labelKey,
                String iconResourcePath,
                String paletteId,
                String anchor,
                int order) {
            this(contributionId, actionId, labelKey, iconResourcePath, paletteId, anchor, order, null);
        }
    }
}
