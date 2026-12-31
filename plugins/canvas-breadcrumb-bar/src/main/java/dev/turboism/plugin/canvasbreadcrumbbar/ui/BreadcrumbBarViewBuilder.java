package dev.turboism.plugin.canvasbreadcrumbbar.ui;

import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbChain;
import dev.turboism.plugin.canvasbreadcrumbbar.model.BreadcrumbNode;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds the declarative single-row {@link HorizontalStripView} representing a
 * {@link BreadcrumbChain}.
 */
public final class BreadcrumbBarViewBuilder {

    /** Action ID dispatched on primary click (select object without viewport focus). */
    public static final String ACTION_SELECT = "canvas-breadcrumb-bar.select";

    /** Action ID dispatched on Shift+click or right-click (select object and focus viewport). */
    public static final String ACTION_FOCUS = "canvas-breadcrumb-bar.focus";

    private static final String SEPARATOR_GLYPH = "\u203A";
    private static final String COLLAPSED_GLYPH = "...";

    private final PluginLocalization localization;

    /**
     * Creates a new view builder.
     *
     * @param localization plugin localization catalog
     */
    public BreadcrumbBarViewBuilder(final PluginLocalization localization) {
        this.localization = Objects.requireNonNull(localization, "localization");
    }

    /**
     * Returns an empty {@link HorizontalStripView} used when the strip is hidden.
     *
     * @return empty strip view
     */
    public static HorizontalStripView emptyView() {
        return HorizontalStripView.empty();
    }

    /**
     * Builds the compact single-row breadcrumb {@link HorizontalStripView} for {@code chain}.
     *
     * @param chain resolved breadcrumb chain
     * @return declarative strip view
     */
    public HorizontalStripView build(final BreadcrumbChain chain) {
        Objects.requireNonNull(chain, "chain");
        final BreadcrumbChain.CollapsedView collapsed = chain.collapse();
        final List<HorizontalStripView.Item> items = new ArrayList<>();

        if (!collapsed.isCollapsed()) {
            final List<BreadcrumbNode> nodes = collapsed.leadingNodes();
            for (int i = 0; i < nodes.size(); i++) {
                final BreadcrumbNode node = nodes.get(i);
                final boolean isSelected = i == nodes.size() - 1;
                final String nextChildId =
                        i + 1 < nodes.size() ? nodes.get(i + 1).id() : null;
                appendNode(items, node, isSelected, nextChildId, chain.directChildrenOf(node.id()), i);
            }
        } else {
            final BreadcrumbNode root = collapsed.leadingNodes().get(0);
            final String rootNextId = collapsed.collapsedAncestors().get(0).id();
            appendNode(items, root, false, rootNextId, chain.directChildrenOf(root.id()), 0);

            final List<HorizontalStripView.MenuItem> hiddenMenuItems =
                    new ArrayList<>(collapsed.collapsedAncestors().size());
            for (final BreadcrumbNode hidden : collapsed.collapsedAncestors()) {
                hiddenMenuItems.add(new HorizontalStripView.MenuItem(
                        hidden.actionToken(),
                        hidden.displayName(),
                        hidden.kind().iconRef(),
                        false,
                        true));
            }
            items.add(new HorizontalStripView.MenuButton(
                    "breadcrumb.collapsed",
                    COLLAPSED_GLYPH,
                    null,
                    format(
                            "breadcrumb.collapsed.tooltip",
                            "Show {0} hidden ancestor(s)",
                            collapsed.collapsedAncestors().size()),
                    hiddenMenuItems,
                    ACTION_SELECT,
                    true));
            items.add(HorizontalStripView.Text.of(SEPARATOR_GLYPH, true));

            final List<BreadcrumbNode> trailing = collapsed.trailingNodes();
            for (int i = 0; i < trailing.size(); i++) {
                final BreadcrumbNode node = trailing.get(i);
                final boolean isSelected = i == trailing.size() - 1;
                final String nextChildId =
                        i + 1 < trailing.size() ? trailing.get(i + 1).id() : null;
                appendNode(items, node, isSelected, nextChildId, chain.directChildrenOf(node.id()), i + 2);
            }
        }

        if (chain.extraSelectionCount() > 0) {
            items.add(new HorizontalStripView.Text(" +" + chain.extraSelectionCount(), true, 0.92f));
        }

        return new HorizontalStripView(items);
    }

    private void appendNode(
            final List<HorizontalStripView.Item> items,
            final BreadcrumbNode node,
            final boolean isSelected,
            final String nextChildId,
            final List<BreadcrumbNode> directChildren,
            final int slotIndex) {
        items.add(new HorizontalStripView.ChipButton(
                "breadcrumb.node." + slotIndex,
                node.displayName(),
                node.kind().iconRef(),
                format(
                        "breadcrumb.node.tooltip",
                        "Click to select {0} (Shift+Click or Right-Click to focus viewport)",
                        node.displayName()),
                node.actionToken(),
                ACTION_SELECT,
                ACTION_FOCUS,
                isSelected,
                true));

        if (!isSelected) {
            if (!directChildren.isEmpty()) {
                items.add(buildChildrenMenuButton(node, directChildren, nextChildId, slotIndex));
            } else {
                items.add(HorizontalStripView.Text.of(SEPARATOR_GLYPH, true));
            }
        } else if (!directChildren.isEmpty()) {
            items.add(buildChildrenMenuButton(node, directChildren, null, slotIndex));
        }
    }

    private HorizontalStripView.MenuButton buildChildrenMenuButton(
            final BreadcrumbNode parent,
            final List<BreadcrumbNode> directChildren,
            final String activeChildId,
            final int slotIndex) {
        final List<HorizontalStripView.MenuItem> menuItems = new ArrayList<>(directChildren.size());
        for (final BreadcrumbNode child : directChildren) {
            menuItems.add(new HorizontalStripView.MenuItem(
                    child.actionToken(),
                    child.displayName(),
                    child.kind().iconRef(),
                    child.id().equals(activeChildId),
                    true));
        }
        return new HorizontalStripView.MenuButton(
                "breadcrumb.children." + slotIndex,
                SEPARATOR_GLYPH,
                null,
                format("breadcrumb.children.tooltip", "Select child of {0}", parent.displayName()),
                menuItems,
                ACTION_SELECT,
                true);
    }

    private String format(final String key, final String fallbackPattern, final Object... args) {
        if (localization.isAvailable() && localization.contains(key)) {
            final String formatted = localization.format(key, args);
            if (formatted != null && !formatted.isBlank()) {
                return formatted;
            }
        }
        String result = fallbackPattern;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
    }
}
