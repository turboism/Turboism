package dev.turboism.ui.contribution;

import dev.turboism.internal.Requirements;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Objects;

/**
 * Stable runtime identity for one plugin-owned Editor UI contribution.
 *
 * @param pluginId the plugin id
 * @param family the family
 * @param contributionId the contribution id
 */
public record EditorUiContributionIdentity(String pluginId, EditorUiFamily family, String contributionId)
        implements Comparable<EditorUiContributionIdentity> {
    /**
     * Creates a new {@code EditorUiContributionIdentity} instance.
     *
     * @param pluginId the plugin id
     * @param family the family
     * @param contributionId the contribution id
     */
    public EditorUiContributionIdentity {
        pluginId = Requirements.text(pluginId, "pluginId");
        family = Objects.requireNonNull(family, "family");
        contributionId = Requirements.text(contributionId, "contributionId");
    }

    @Override
    public int compareTo(final EditorUiContributionIdentity other) {
        int familyOrder = family.compareTo(other.family);
        if (familyOrder != 0) {
            return familyOrder;
        }
        int pluginOrder = pluginId.compareTo(other.pluginId);
        return pluginOrder != 0 ? pluginOrder : contributionId.compareTo(other.contributionId);
    }
}
