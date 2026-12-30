package dev.turboism.ui.toolbar;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Objects;

/**
 * Host-neutral descriptor consumed by the horizontal-toolbar provider.
 *
 * <p>Represents either a native icon-button strip ({@link HorizontalToolbarContribution}) or a
 * declarative {@code PanelView} strip ({@link HorizontalPanelContribution}). Exactly one payload is
 * non-null.</p>
 *
 * @param pluginId the plugin id
 * @param contributionId the contribution id
 * @param contribution the icon-button strip payload, or {@code null} for a panel strip
 * @param panelContribution the declarative panel strip payload, or {@code null} for a button strip
 */
public record HorizontalToolbarContributionDescriptor(
        String pluginId,
        String contributionId,
        HorizontalToolbarContribution contribution,
        HorizontalPanelContribution panelContribution) {

    /**
     * Validates the record components.
     *
     * @param pluginId the plugin id
     * @param contributionId the contribution id
     * @param contribution the icon-button strip payload, or {@code null}
     * @param panelContribution the declarative panel strip payload, or {@code null}
     */
    public HorizontalToolbarContributionDescriptor {
        pluginId = Requirements.text(pluginId, "pluginId");
        contributionId = Requirements.text(contributionId, "contributionId");
        if ((contribution == null) == (panelContribution == null)) {
            throw new IllegalArgumentException("Exactly one of contribution or panelContribution must be non-null");
        }
    }

    /**
     * Creates a descriptor for an icon-button horizontal toolbar contribution.
     *
     * @param pluginId the plugin id
     * @param contributionId the contribution id
     * @param contribution the icon-button strip payload
     */
    public HorizontalToolbarContributionDescriptor(
            final String pluginId, final String contributionId, final HorizontalToolbarContribution contribution) {
        this(pluginId, contributionId, Objects.requireNonNull(contribution, "contribution"), null);
    }

    /**
     * Creates a descriptor for a declarative panel horizontal strip contribution.
     *
     * @param pluginId the plugin id
     * @param contributionId the contribution id
     * @param panelContribution the declarative panel strip payload
     */
    public HorizontalToolbarContributionDescriptor(
            final String pluginId, final String contributionId, final HorizontalPanelContribution panelContribution) {
        this(pluginId, contributionId, null, Objects.requireNonNull(panelContribution, "panelContribution"));
    }

    /**
     * Returns {@code true} when this descriptor carries a declarative {@link HorizontalPanelContribution}.
     *
     * @return {@code true} for a panel strip, {@code false} for an icon-button strip
     */
    public boolean isPanel() {
        return panelContribution != null;
    }

    /**
     * Returns the horizontal attachment side for this contribution.
     *
     * @return {@link HorizontalToolbarContribution.HorizontalSide#TOP} or {@code BOTTOM}
     */
    public HorizontalToolbarContribution.HorizontalSide side() {
        return panelContribution != null ? panelContribution.side() : contribution.side();
    }

    /**
     * Projects a validated UI contribution into the host-neutral descriptor the
     * horizontal-toolbar provider consumes.
     *
     * @param contribution a contribution whose family is {@code HORIZONTAL_TOOLBAR} and whose
     *     descriptor is a {@link HorizontalToolbarContribution} or {@link HorizontalPanelContribution}
     * @return the descriptor pairing the owning plugin id with the strip payload
     * @throws NullPointerException if {@code contribution} is {@code null}
     * @throws IllegalArgumentException if the contribution is not a horizontal-toolbar
     *     contribution, or its identity's contribution id disagrees with the payload's own id
     */
    public static HorizontalToolbarContributionDescriptor from(final EditorUiContribution<?> contribution) {
        final EditorUiContribution<?> requested = Objects.requireNonNull(contribution, "contribution");
        if (requested.identity().family() != EditorUiFamily.HORIZONTAL_TOOLBAR) {
            throw new IllegalArgumentException("horizontal-toolbar provider requires HORIZONTAL_TOOLBAR contributions");
        }
        if (requested.descriptor() instanceof HorizontalToolbarContribution strip) {
            if (!requested.identity().contributionId().equals(strip.contributionId())) {
                throw new IllegalArgumentException("horizontal-toolbar identity does not match payload id");
            }
            return new HorizontalToolbarContributionDescriptor(
                    requested.identity().pluginId(), strip.contributionId(), strip);
        }
        if (requested.descriptor() instanceof HorizontalPanelContribution panelStrip) {
            if (!requested.identity().contributionId().equals(panelStrip.contributionId())) {
                throw new IllegalArgumentException("horizontal-toolbar identity does not match payload id");
            }
            return new HorizontalToolbarContributionDescriptor(
                    requested.identity().pluginId(), panelStrip.contributionId(), panelStrip);
        }
        throw new IllegalArgumentException("horizontal-toolbar provider requires HORIZONTAL_TOOLBAR contributions");
    }
}
