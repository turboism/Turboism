package dev.turboism.ui.overlay;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.ui.BoundingBoxOverlayButton;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Objects;

/**
 * Runtime-owned descriptor carrying the contribution owner into host adaptation.
 *
 * @param pluginId the plugin id
 * @param button the button
 */
public record BoundingBoxOverlayButtonDescriptor(String pluginId, BoundingBoxOverlayButton button) {
    /**
     * Creates a new {@code BoundingBoxOverlayButtonDescriptor} instance.
     *
     * @param pluginId the plugin id
     * @param button the button
     */
    public BoundingBoxOverlayButtonDescriptor {
        pluginId = Requirements.text(pluginId, "pluginId");
        button = Objects.requireNonNull(button, "button");
    }

    /**
     * Narrows a generic UI contribution to a bounding-box overlay button,
     * carrying the contributing plugin's id along with it.
     *
     * @param contribution contribution to adapt
     * @return a descriptor pairing the contributing plugin with its button
     * @throws IllegalArgumentException if the contribution is not of the
     *     bounding-box overlay button family, or its descriptor is not a
     *     {@link BoundingBoxOverlayButton}
     * @throws NullPointerException if {@code contribution} is {@code null}
     */
    public static BoundingBoxOverlayButtonDescriptor from(final EditorUiContribution<?> contribution) {
        Objects.requireNonNull(contribution, "contribution");
        if (contribution.identity().family() != EditorUiFamily.BOUNDING_BOX_OVERLAY_BUTTON
                || !(contribution.descriptor() instanceof BoundingBoxOverlayButton button)) {
            throw new IllegalArgumentException("bounding-box overlay provider received an incompatible contribution");
        }
        return new BoundingBoxOverlayButtonDescriptor(contribution.identity().pluginId(), button);
    }
}
