package dev.turboism.ui.toolbar;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Renders and updates {@link HorizontalStripView} in place inside a single-row Swing strip without
 * tearing down unchanged controls.
 */
public final class SwingHorizontalStripRenderer {

    private static final String ITEM_STATE = "turboism.strip.item";
    private static final String BASE_FONT_KEY = "turboism.strip.baseFont";
    private static final String MENU_POPUP_KEY = "turboism.menuPopup";
    private static final int ITEM_GAP = 4;

    private SwingHorizontalStripRenderer() {}

    /**
     * Renders a {@link HorizontalStripView} into a compact single-row {@link JPanel}.
     *
     * @param view strip view model
     * @param action action dispatcher
     * @param iconResolver native icon resolver
     * @param panelAdapter optional adapter for embedded {@link HorizontalStripView.Panel} items
     * @return rendered single-row container
     */
    public static JComponent render(
            final HorizontalStripView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(iconResolver, "iconResolver");
        final JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
        row.setOpaque(false);
        row.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        populateRow(row, view.items(), action, iconResolver, panelAdapter);
        return row;
    }

    /**
     * Updates an existing strip container in place, reusing compatible child components and adding
     * or removing trailing slots as needed.
     *
     * @param container container returned by {@link #render}
     * @param view next strip view model
     * @param action action dispatcher
     * @param iconResolver native icon resolver
     * @param panelAdapter optional adapter for embedded {@link HorizontalStripView.Panel} items
     * @return the updated container
     */
    public static JComponent update(
            final JComponent container,
            final HorizontalStripView view,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(iconResolver, "iconResolver");

        final List<HorizontalStripView.Item> nextItems = view.items();
        if (nextItems.isEmpty()) {
            container.removeAll();
            container.revalidate();
            container.repaint();
            return container;
        }

        final int existingSlots = (container.getComponentCount() + 1) / 2;
        final int common = Math.min(existingSlots, nextItems.size());

        for (int i = 0; i < common; i++) {
            final int compIdx = i * 2;
            final Component existing = container.getComponent(compIdx);
            final HorizontalStripView.Item nextItem = nextItems.get(i);
            final JComponent updated = updateItem(existing, nextItem, action, iconResolver, panelAdapter);
            if (updated != existing) {
                container.remove(compIdx);
                container.add(updated, compIdx);
            }
        }

        if (nextItems.size() > existingSlots) {
            for (int i = existingSlots; i < nextItems.size(); i++) {
                if (i > 0) {
                    container.add(Box.createHorizontalStrut(ITEM_GAP));
                }
                container.add(renderItem(nextItems.get(i), action, iconResolver, panelAdapter));
            }
        } else if (nextItems.size() < existingSlots) {
            final int targetCount = nextItems.size() * 2 - 1;
            while (container.getComponentCount() > targetCount) {
                container.remove(container.getComponentCount() - 1);
            }
        }

        container.revalidate();
        container.repaint();
        return container;
    }

    private static void populateRow(
            final JPanel row,
            final List<HorizontalStripView.Item> items,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                row.add(Box.createHorizontalStrut(ITEM_GAP));
            }
            row.add(renderItem(items.get(i), action, iconResolver, panelAdapter));
        }
    }

    private static JComponent renderItem(
            final HorizontalStripView.Item item,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        if (item instanceof HorizontalStripView.ChipButton chip) {
            return renderChipButton(chip, action, iconResolver);
        }
        if (item instanceof HorizontalStripView.MenuButton menu) {
            return renderMenuButton(menu, action, iconResolver);
        }
        if (item instanceof HorizontalStripView.Text text) {
            return renderText(text);
        }
        if (item instanceof HorizontalStripView.Panel panel && panelAdapter != null) {
            final JComponent rendered = panelAdapter.render(panel.content(), action);
            rendered.putClientProperty(ITEM_STATE, panel);
            return rendered;
        }
        return new JLabel();
    }

    private static JComponent updateItem(
            final Component existing,
            final HorizontalStripView.Item next,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        if (existing instanceof JComponent jc) {
            final Object prev = jc.getClientProperty(ITEM_STATE);
            if (prev instanceof HorizontalStripView.ChipButton prevChip
                    && next instanceof HorizontalStripView.ChipButton nextChip
                    && jc instanceof JButton button
                    && prevChip.id().equals(nextChip.id())) {
                applyChipState(button, nextChip, iconResolver);
                return button;
            }
            if (prev instanceof HorizontalStripView.MenuButton prevMenu
                    && next instanceof HorizontalStripView.MenuButton nextMenu
                    && jc instanceof JButton button
                    && prevMenu.id().equals(nextMenu.id())) {
                applyMenuState(button, nextMenu, action, iconResolver);
                return button;
            }
            if (prev instanceof HorizontalStripView.Text
                    && next instanceof HorizontalStripView.Text nextText
                    && jc instanceof JLabel label) {
                applyTextState(label, nextText);
                return label;
            }
            if (prev instanceof HorizontalStripView.Panel
                    && next instanceof HorizontalStripView.Panel nextPanel
                    && panelAdapter != null) {
                final JComponent updated = panelAdapter.update(jc, nextPanel.content(), action);
                updated.putClientProperty(ITEM_STATE, nextPanel);
                return updated;
            }
        }
        return renderItem(next, action, iconResolver, panelAdapter);
    }

    private static JButton renderChipButton(
            final HorizontalStripView.ChipButton chip,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        final JButton button = createCompactFlatButton();
        button.setName(chip.id());
        button.putClientProperty(BASE_FONT_KEY, button.getFont());
        applyChipState(button, chip, iconResolver);
        button.addActionListener(event -> {
            if (!button.isEnabled()) {
                return;
            }
            final Object state = button.getClientProperty(ITEM_STATE);
            if (!(state instanceof HorizontalStripView.ChipButton current)) {
                return;
            }
            final boolean shiftDown = (event.getModifiers() & ActionEvent.SHIFT_MASK) != 0;
            final boolean useSecondary =
                    shiftDown && !current.secondaryActionId().isBlank();
            final String targetAction = useSecondary ? current.secondaryActionId() : current.actionId();
            action.accept(targetAction, Optional.of(UiActionEvent.selection(current.id(), current.value())));
        });
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(final MouseEvent event) {
                if (button.isEnabled()) {
                    button.setContentAreaFilled(true);
                }
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                button.setContentAreaFilled(false);
            }

            @Override
            public void mousePressed(final MouseEvent event) {
                if (!button.isEnabled() || !SwingUtilities.isRightMouseButton(event)) {
                    return;
                }
                final Object state = button.getClientProperty(ITEM_STATE);
                if (state instanceof HorizontalStripView.ChipButton current
                        && !current.secondaryActionId().isBlank()) {
                    action.accept(
                            current.secondaryActionId(),
                            Optional.of(UiActionEvent.selection(current.id(), current.value())));
                }
            }
        });
        return button;
    }

    private static void applyChipState(
            final JButton button,
            final HorizontalStripView.ChipButton chip,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        button.putClientProperty(ITEM_STATE, chip);
        button.setText(chip.label());
        button.setEnabled(chip.enabled());
        button.setToolTipText(chip.tooltip().isBlank() ? null : chip.tooltip());
        button.setIcon(resolveIcon(chip.icon(), chip.enabled(), iconResolver));
        final Object baseFontObj = button.getClientProperty(BASE_FONT_KEY);
        final Font baseFont = baseFontObj instanceof Font f ? f : button.getFont();
        if (baseFont != null) {
            button.setFont(baseFont.deriveFont(chip.emphasized() ? Font.BOLD : Font.PLAIN));
        }
    }

    private static JButton renderMenuButton(
            final HorizontalStripView.MenuButton menu,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        final JButton button = createCompactFlatButton();
        button.setName(menu.id());
        button.putClientProperty(BASE_FONT_KEY, button.getFont());
        applyMenuState(button, menu, action, iconResolver);
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(final MouseEvent event) {
                if (button.isEnabled()) {
                    button.setContentAreaFilled(true);
                }
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                button.setContentAreaFilled(false);
            }
        });
        button.addActionListener(ignored -> {
            final Object state = button.getClientProperty(ITEM_STATE);
            if (!(state instanceof HorizontalStripView.MenuButton current) || !button.isEnabled()) {
                return;
            }
            final JPopupMenu popup = buildPopupMenu(current, action, iconResolver);
            button.putClientProperty(MENU_POPUP_KEY, popup);
            popup.show(button, 0, button.getHeight());
        });
        return button;
    }

    private static void applyMenuState(
            final JButton button,
            final HorizontalStripView.MenuButton menu,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        button.putClientProperty(ITEM_STATE, menu);
        button.setText(menu.label());
        button.setEnabled(menu.enabled());
        button.setToolTipText(menu.tooltip().isBlank() ? null : menu.tooltip());
        button.setIcon(resolveIcon(menu.icon(), menu.enabled(), iconResolver));
        button.putClientProperty(MENU_POPUP_KEY, buildPopupMenu(menu, action, iconResolver));
    }

    private static JPopupMenu buildPopupMenu(
            final HorizontalStripView.MenuButton menu,
            final BiConsumer<String, Optional<UiActionEvent>> action,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        final JPopupMenu popup = new JPopupMenu();
        for (final HorizontalStripView.MenuItem item : menu.items()) {
            final JMenuItem menuItem = new JMenuItem(item.label());
            menuItem.setEnabled(item.enabled());
            menuItem.setIcon(resolveIcon(item.icon(), item.enabled(), iconResolver));
            if (item.selected() && menuItem.getFont() != null) {
                menuItem.setFont(menuItem.getFont().deriveFont(Font.BOLD));
            }
            menuItem.addActionListener(ignored ->
                    action.accept(menu.actionId(), Optional.of(UiActionEvent.selection(menu.id(), item.value()))));
            popup.add(menuItem);
        }
        return popup;
    }

    private static JLabel renderText(final HorizontalStripView.Text text) {
        final JLabel label = new JLabel();
        label.putClientProperty(BASE_FONT_KEY, label.getFont());
        applyTextState(label, text);
        return label;
    }

    private static void applyTextState(final JLabel label, final HorizontalStripView.Text text) {
        label.putClientProperty(ITEM_STATE, text);
        label.setText(text.value());
        final Object baseFontObj = label.getClientProperty(BASE_FONT_KEY);
        final Font baseFont = baseFontObj instanceof Font f ? f : label.getFont();
        if (baseFont != null) {
            label.setFont(baseFont.deriveFont(baseFont.getSize2D() * text.fontScale()));
        }
        if (text.muted()) {
            final Color disabled = UIManager.getColor("Label.disabledForeground");
            if (disabled != null) {
                label.setForeground(disabled);
            }
        }
    }

    private static JButton createCompactFlatButton() {
        final JButton button = new JButton();
        button.setFocusable(false);
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setIconTextGap(4);
        button.setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return button;
    }

    private static Icon resolveIcon(
            final UiIconRef iconRef,
            final boolean enabled,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        if (iconRef == null) {
            return null;
        }
        return iconResolver.apply(iconRef, !enabled).orElse(null);
    }
}
