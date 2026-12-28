package dev.turboism.ui.menu;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One plugin-owned item under an arbitrary top-level and nested menu path.
 *
 * @param pluginId the plugin id
 * @param contributionId the contribution id
 * @param nativeItemId the native item id
 * @param rootLabel the root label
 * @param submenuPath the submenu path
 * @param label the label
 * @param actionId the action id
 * @param order the order
 */
public record TopMenuItemDescriptor(
        String pluginId,
        String contributionId,
        String nativeItemId,
        String rootLabel,
        List<String> submenuPath,
        String label,
        String actionId,
        int order) {
    /**
     * Creates a new {@code TopMenuItemDescriptor} instance.
     *
     * @param pluginId the plugin id
     * @param contributionId the contribution id
     * @param nativeItemId the native item id
     * @param rootLabel the root label
     * @param submenuPath the submenu path
     * @param label the label
     * @param actionId the action id
     * @param order the order
     */
    public TopMenuItemDescriptor {
        pluginId = Requirements.text(pluginId, "pluginId");
        contributionId = Requirements.text(contributionId, "contributionId");
        nativeItemId = Requirements.text(nativeItemId, "nativeItemId");
        rootLabel = Requirements.text(rootLabel, "rootLabel");
        submenuPath = List.copyOf(Objects.requireNonNull(submenuPath, "submenuPath"));
        submenuPath.forEach(segment -> Requirements.text(segment, "submenuPath segment"));
        label = Requirements.text(label, "label");
        actionId = Requirements.text(actionId, "actionId");
    }

    static Optional<TopMenuItemDescriptor> from(final EditorUiContribution<?> contribution) {
        Objects.requireNonNull(contribution, "contribution");
        if (contribution.identity().family() != EditorUiFamily.MENU) {
            throw new IllegalArgumentException("top-menu contribution requires MENU identity");
        }
        if (!(contribution.descriptor() instanceof MenuRegistry.MenuContribution payload)) {
            throw new IllegalArgumentException("top-menu contribution payload is not a menu contribution");
        }
        final List<String> path = Arrays.stream(
                        Objects.requireNonNull(payload.menuPath(), "menuPath").split("/", -1))
                .map(String::trim)
                .toList();
        if (path.size() < 2) {
            throw new IllegalArgumentException("top-menu path must contain a top-level menu and a leaf item");
        }
        path.forEach(segment -> Requirements.text(segment, "menuPath segment"));
        final String pluginId = contribution.identity().pluginId();
        final String contributionId = contribution.identity().contributionId();
        return Optional.of(new TopMenuItemDescriptor(
                pluginId,
                contributionId,
                "turboism.menu." + pluginId + "." + contributionId,
                path.get(0),
                path.subList(1, path.size() - 1),
                path.get(path.size() - 1),
                payload.actionId(),
                contribution.order()));
    }
}
