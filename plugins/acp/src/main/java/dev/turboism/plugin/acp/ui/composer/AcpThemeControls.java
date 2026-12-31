package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.controls.AcpPopupPositioner;
import dev.turboism.plugin.acp.ui.controls.AcpThemePalette;
import dev.turboism.plugin.acp.ui.controls.AcpThemeTreeApplier;
import dev.turboism.plugin.acp.ui.controls.AcpThemedComponentUIs;
import dev.turboism.plugin.acp.ui.controls.AcpThemedMenuItemPainter;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Point;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.plaf.basic.BasicPopupMenuUI;

/**
 * Reusable Swing controls and painters that read semantic colors dynamically from {@link
 * AcpChatTheme} so live theme switches update every frame, dialog, scrollbar, and popup.
 */
public final class AcpThemeControls {

    static final int SCROLL_ITEM_THRESHOLD = 8;
    static final int FILTER_ITEM_THRESHOLD = 10;
    static final int MAX_POPUP_SCROLL_HEIGHT = 252;
    /** Client property storing a button's associated themed popup menu. */
    public static final String POPUP_PROPERTY = "acp.popup-menu";
    /** Client property opting a component out of recursive foreground tinting. */
    public static final String PRESERVE_FOREGROUND_PROPERTY = "acp.preserve-foreground";
    /** Client property marking a label to track {@link AcpChatTheme#muted()}. */
    public static final String MUTED_FOREGROUND_PROPERTY = "acp.muted-foreground";

    private static final int MIN_POPUP_WIDTH = AcpThemedMenuItemPainter.MIN_POPUP_WIDTH;
    private static final int MAX_POPUP_WIDTH = AcpThemedMenuItemPainter.MAX_POPUP_WIDTH;
    private static final int POPUP_GAP = 4;
    private static final int POPUP_INSET = AcpThemedMenuItemPainter.POPUP_INSET;
    private static final int MENU_ITEM_HEIGHT = AcpThemedMenuItemPainter.MENU_ITEM_HEIGHT;
    /** Corner arc diameter in pixels for rounded themed buttons. */
    public static final int BUTTON_CORNER_ARC = 8;

    private static final int SCROLLBAR_WIDTH = AcpThemedComponentUIs.SCROLLBAR_WIDTH;

    private static final AcpThemePalette PALETTE = new AcpThemePalette(
            AcpChatTheme::background,
            AcpChatTheme::surface,
            AcpChatTheme::foreground,
            AcpChatTheme::muted,
            AcpChatTheme::border,
            AcpChatTheme::accent,
            AcpChatTheme::selectedSession,
            AcpChatTheme::inputBackground,
            AcpChatTheme::inputOutline,
            AcpChatTheme::messageSurface,
            AcpChatTheme::ink,
            AcpChatTheme::highlight,
            AcpChatTheme::selectionBackground,
            AcpChatTheme::selectionForeground);

    private static final AcpPopupPositioner.Host POPUP_HOST = AcpThemePopupSupport.createPopupHost();

    private AcpThemeControls() {}

    /** Visual emphasis variants for themed ACP buttons. */
    public enum ButtonVariant {
        /** High-emphasis filled primary action button. */
        PRIMARY,
        /** Soft accent-tinted action button. */
        TINTED,
        /** Accent-colored foreground action button. */
        ACCENT,
        /** Outlined secondary surface button. */
        SECONDARY,
        /** Borderless subtle toolbar or icon button. */
        GHOST
    }

    /**
     * Installs sleek themed scrollbars on a scroll pane without native arrow buttons.
     *
     * @param scroll target scroll pane
     * @param compact {@code true} for slim scrollbars
     */
    public static void configureScrollPane(final JScrollPane scroll, final boolean compact) {
        AcpThemeTreeApplier.configureScrollPane(scroll, compact, PALETTE);
    }

    /**
     * Applies semantic button painting that updates automatically across theme changes.
     *
     * @param button target button
     * @param variant visual emphasis variant
     */
    public static void styleButton(final AbstractButton button, final ButtonVariant variant) {
        AcpThemeTreeApplier.styleButton(button, variant, PALETTE);
    }

    /**
     * Styles a single-line text field with a dynamic theme-aware border and palette.
     *
     * @param field target text field
     */
    public static void styleTextField(final JTextField field) {
        AcpThemeTreeApplier.styleTextField(field, PALETTE);
    }

    /**
     * Styles a combo box and its dropdown list to follow {@link AcpChatTheme}.
     *
     * @param combo target combo box
     */
    public static void styleComboBox(final JComboBox<?> combo) {
        AcpThemeTreeApplier.styleComboBox(combo, PALETTE);
    }

    /**
     * Applies a theme-aware titled section border whose label remains legible in dark mode.
     *
     * @param panel target section panel
     * @param title localized section heading
     */
    public static void styleTitledSection(final JPanel panel, final String title) {
        AcpThemeTreeApplier.styleTitledSection(panel, title, PALETTE);
    }

    /**
     * Creates a 1px border whose stroke resolves {@link AcpChatTheme#border()} on each paint.
     *
     * @return dynamic themed line border
     */
    public static javax.swing.border.Border dynamicLineBorder() {
        return new AcpThemedComponentUIs.DynamicLineBorder(PALETTE);
    }

    /**
     * Creates a rounded surface card that repaints dynamically across theme changes.
     *
     * @param layout card layout manager
     * @return themed section card panel
     */
    public static JPanel createSectionCard(final java.awt.LayoutManager layout) {
        return new AcpThemedComponentUIs.SectionCardPanel(Objects.requireNonNull(layout, "layout"), PALETTE);
    }

    /**
     * Marks a label to track {@link AcpChatTheme#muted()} across theme refreshes.
     *
     * @param label target label
     * @return the styled label
     */
    public static JLabel styleMutedLabel(final JLabel label) {
        Objects.requireNonNull(label, "label");
        label.putClientProperty(MUTED_FOREGROUND_PROPERTY, Boolean.TRUE);
        label.setForeground(AcpChatTheme.muted());
        return label;
    }

    /**
     * Recursively applies semantic colors and themed scrollbars across a Swing component tree.
     *
     * @param component root component to style
     */
    public static void applyThemeTree(final Component component) {
        AcpThemeTreeApplier.applyThemeTree(
                component,
                PALETTE,
                PRESERVE_FOREGROUND_PROPERTY,
                MUTED_FOREGROUND_PROPERTY,
                AcpThemeControls::attachedPopup);
    }

    /**
     * Associates a popup menu with a trigger button so theme refreshes reach it.
     *
     * @param button trigger button
     * @param popup popup menu to attach
     */
    public static void attachPopup(final AbstractButton button, final JPopupMenu popup) {
        Objects.requireNonNull(button, "button");
        button.putClientProperty(POPUP_PROPERTY, popup);
    }

    /**
     * Returns the popup menu attached to a button, if any.
     *
     * @param button trigger button
     * @return attached popup menu, or {@code null}
     */
    public static JPopupMenu attachedPopup(final AbstractButton button) {
        if (button == null) return null;
        final Object attached = button.getClientProperty(POPUP_PROPERTY);
        return attached instanceof JPopupMenu popup ? popup : button.getComponentPopupMenu();
    }

    /**
     * Shows or toggles a popup anchored to {@code invoker}, opening upward when space below the
     * control is insufficient so bottom-docked composer menus never clip off the display.
     *
     * @param invoker anchor component
     * @param popup popup menu to show
     */
    public static void showPopup(final JComponent invoker, final JPopupMenu popup) {
        AcpPopupPositioner.showPopup(invoker, popup, POPUP_HOST);
    }

    /**
     * Shows {@code popup} at invoker coordinates {@code (x, y)}, clamped to the screen's usable bounds.
     *
     * @param invoker anchor component
     * @param popup popup menu to show
     * @param x horizontal offset relative to {@code invoker}
     * @param y vertical offset relative to {@code invoker}
     */
    public static void showPopupAt(final JComponent invoker, final JPopupMenu popup, final int x, final int y) {
        AcpPopupPositioner.showPopupAt(invoker, popup, x, y, POPUP_HOST);
    }

    /**
     * Panel that smoothly expands and collapses its height while fading content along the
     * desktop continuity timing windows, collapsing to a pure opacity fade under Reduce Motion.
     */
    public static class CollapsibleStripPanel extends JPanel {
        private final transient AcpMotion.Track expandTrack = new AcpMotion.Track(0.0);
        private transient boolean targetExpanded;

        /**
         * Creates an initially collapsed strip panel with the given layout.
         *
         * @param layout panel layout manager
         */
        public CollapsibleStripPanel(final java.awt.LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setVisible(false);
        }

        /**
         * Expands or collapses the strip panel with optional per-frame notification.
         *
         * @param expanded {@code true} to expand, {@code false} to collapse
         * @param durationMs nominal transition duration in milliseconds
         * @param onFrame optional callback invoked on each frame update
         */
        public void setExpanded(final boolean expanded, final int durationMs, final Runnable onFrame) {
            if (targetExpanded == expanded && !expandTrack.isRunning() && isVisible() == expanded) {
                return;
            }
            targetExpanded = expanded;
            final Runnable tick = () -> {
                revalidateAncestors();
                repaint();
                if (onFrame != null) onFrame.run();
            };
            if (!isShowing()
                    && (!expanded || getParent() == null || !getParent().isShowing())) {
                expandTrack.snapTo(expanded ? 1.0 : 0.0);
                setVisible(expanded);
                tick.run();
                return;
            }
            if (expanded) {
                setVisible(true);
            }
            final int effectiveMs = AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : durationMs;
            final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
            expandTrack.animateTo(expanded ? 1.0 : 0.0, effectiveMs, curve, tick, () -> {
                if (!targetExpanded) {
                    setVisible(false);
                }
                tick.run();
            });
        }

        /** Stops any active expand/collapse animation track. */
        public void stopAnimations() {
            expandTrack.stop();
        }

        private void revalidateAncestors() {
            revalidate();
            final Container parent = getParent();
            if (parent != null) {
                parent.revalidate();
                parent.repaint();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            final Dimension preferred = super.getPreferredSize();
            if (!expandTrack.isRunning() || AcpMotion.isReduceMotion()) {
                return preferred;
            }
            final int height = Math.max(0, (int) Math.round(preferred.height * AcpMotion.clamp01(expandTrack.value())));
            return new Dimension(preferred.width, height);
        }

        @Override
        public void paint(final Graphics graphics) {
            if (!expandTrack.isRunning() && expandTrack.value() >= 1.0) {
                super.paint(graphics);
                return;
            }
            AcpThemePopupSupport.paintCollapsibleStrip(
                    this, graphics, expandTrack.value(), targetExpanded, super::paint);
        }
    }

    /**
     * Popup menu base that unfolds from its anchor edge without shifting click targets and falls
     * back to a short opacity fade under Reduce Motion.
     */
    public static class AnimatedPopupMenu extends JPopupMenu {
        private final transient AcpMotion.Track openTrack = new AcpMotion.Track(1.0);
        private transient int openDurationMs;
        transient boolean opensUpward;

        /** Creates an animated popup menu that stops transitions when dismissed. */
        public AnimatedPopupMenu() {
            addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {}

                @Override
                public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {
                    stopAnimations();
                }

                @Override
                public void popupMenuCanceled(final PopupMenuEvent event) {
                    stopAnimations();
                }
            });
        }

        /**
         * Starts the open reveal animation from the anchor edge.
         *
         * @param upward {@code true} when unfolding upward from the anchor
         * @param durationMs nominal reveal duration in milliseconds
         */
        public void startOpenAnimation(final boolean upward, final int durationMs) {
            opensUpward = upward;
            openDurationMs = durationMs;
            openTrack.snapTo(0.0);
            final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
            openTrack.animateTo(1.0, durationMs, curve, this::repaint, this::repaint);
        }

        /** Stops the open animation and snaps to fully visible. */
        public void stopAnimations() {
            openTrack.snapTo(1.0);
        }

        /**
         * Reports whether the open animation is currently running.
         *
         * @return {@code true} while opening
         */
        public boolean isOpening() {
            return openTrack.isRunning();
        }

        long openElapsedMillis() {
            return openTrack.elapsedMillis();
        }

        int openDurationMillis() {
            return openDurationMs;
        }

        /**
         * Returns the current open progress fraction for deterministic tests.
         *
         * @return open progress in {@code [0.0, 1.0]}
         */
        public double openProgressForTest() {
            return openTrack.value();
        }

        @Override
        public void paint(final Graphics graphics) {
            if (!openTrack.isRunning() && openTrack.value() >= 1.0) {
                super.paint(graphics);
                return;
            }
            AcpThemePopupSupport.paintOpeningPopup(this, graphics, openTrack.value(), opensUpward, super::paint);
        }
    }

    /**
     * Bounded, theme-styled popup menu. Small option sets stay flat for zero overhead; large sets
     * (such as 20–100 model choices) automatically gain a compact scroll viewport and instant
     * filter input so the popup stays within its maximum scroll height.
     */
    public static final class ThemedPopupMenu extends AnimatedPopupMenu {
        private final transient List<ThemedMenuItem> choices = new ArrayList<>();
        private final transient List<Component> footerItems = new ArrayList<>();
        private final transient String filterPlaceholder;
        private final transient AcpMotion.Track highlightY = new AcpMotion.Track(-1.0);
        private final transient AcpMotion.Track highlightHeight = new AcpMotion.Track(0.0);
        private final transient AcpMotion.Track filterFlipTrack = new AcpMotion.Track(1.0);
        private transient JTextField filterField;
        private transient JPanel listContainer;
        private transient JScrollPane scrollPane;
        private transient ThemedMenuItem highlightedItem;
        private transient boolean highlightVisible;
        private transient boolean built;

        /** Creates a themed popup menu with an empty filter placeholder. */
        public ThemedPopupMenu() {
            this("");
        }

        /**
         * Creates a themed popup menu with a localized filter field placeholder.
         *
         * @param filterPlaceholder placeholder shown in the filter input for long menus
         */
        public ThemedPopupMenu(final String filterPlaceholder) {
            this.filterPlaceholder = Objects.requireNonNullElse(filterPlaceholder, "");
            setUI(new BasicPopupMenuUI());
            setLightWeightPopupEnabled(false);
            setOpaque(true);
            setBackground(AcpChatTheme.surface());
            setBorder(BorderFactory.createCompoundBorder(
                    new AcpThemedComponentUIs.DynamicSurfaceBorder(PALETTE),
                    BorderFactory.createEmptyBorder(POPUP_INSET, POPUP_INSET, POPUP_INSET, POPUP_INSET)));
            installPopupKeyBindings();
        }

        /**
         * Adds a selectable choice item without a secondary label.
         *
         * @param label primary item text
         * @param selected {@code true} when currently active
         * @param icon optional leading icon
         * @param onSelect callback invoked when selected
         * @return created menu item
         */
        public ThemedMenuItem addChoice(
                final String label, final boolean selected, final Icon icon, final Runnable onSelect) {
            return addChoice(label, "", selected, icon, onSelect);
        }

        /**
         * Adds a selectable choice item with an optional secondary channel tag.
         *
         * @param label primary item text
         * @param secondaryLabel optional trailing badge text
         * @param selected {@code true} when currently active
         * @param icon optional leading icon
         * @param onSelect callback invoked when selected
         * @return created menu item
         */
        public ThemedMenuItem addChoice(
                final String label,
                final String secondaryLabel,
                final boolean selected,
                final Icon icon,
                final Runnable onSelect) {
            final ThemedMenuItem item = new ThemedMenuItem(label, secondaryLabel, selected, icon, this, onSelect);
            choices.add(item);
            return item;
        }

        /**
         * Adds a footer action row separated below the selectable choices.
         *
         * @param name optional Swing component name
         * @param label action label text
         * @param onSelect callback invoked when triggered
         * @return created footer menu item
         */
        public JMenuItem addFooterAction(final String name, final String label, final Runnable onSelect) {
            final ThemedMenuItem item = new ThemedMenuItem(label, "", false, null, this, onSelect);
            if (name != null && !name.isBlank()) item.setName(name);
            footerItems.add(item);
            return item;
        }

        /**
         * Finalizes the layout as either a flat compact menu or a bounded scrollable list.
         *
         * @return this popup menu
         */
        public ThemedPopupMenu finish() {
            if (built) return this;
            built = true;
            removeAll();
            if (choices.size() <= SCROLL_ITEM_THRESHOLD) {
                for (ThemedMenuItem item : choices) add(item);
                if (!footerItems.isEmpty() && !choices.isEmpty()) {
                    add(new AcpThemedComponentUIs.ThemedSeparator(PALETTE));
                }
                for (Component footer : footerItems) add(footer);
                setFocusable(true);
                return this;
            }
            setLayout(new BorderLayout(0, POPUP_INSET));
            listContainer = new JPanel() {
                @Override
                protected void paintComponent(final Graphics graphics) {
                    super.paintComponent(graphics);
                    paintSlidingHighlight(graphics, this);
                }

                @Override
                protected void paintChildren(final Graphics graphics) {
                    if (!filterFlipTrack.isRunning()) {
                        super.paintChildren(graphics);
                        return;
                    }
                    AcpThemePopupSupport.paintFilteredListChildren(this, graphics, filterFlipTrack.value());
                }
            };
            listContainer.setLayout(new BoxLayout(listContainer, BoxLayout.Y_AXIS));
            listContainer.setOpaque(false);
            int preferredWidth = MIN_POPUP_WIDTH;
            for (ThemedMenuItem item : choices) {
                item.setAlignmentX(Component.LEFT_ALIGNMENT);
                item.setMaximumSize(new Dimension(Integer.MAX_VALUE, MENU_ITEM_HEIGHT));
                preferredWidth = Math.max(preferredWidth, item.getPreferredSize().width + SCROLLBAR_WIDTH + 8);
                listContainer.add(item);
            }
            preferredWidth = Math.min(MAX_POPUP_WIDTH, preferredWidth);
            scrollPane = new JScrollPane(
                    listContainer, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scrollPane.setBorder(BorderFactory.createEmptyBorder());
            scrollPane.setOpaque(false);
            scrollPane.getViewport().setOpaque(false);
            configureScrollPane(scrollPane, true);
            final int scrollHeight = Math.min(MAX_POPUP_SCROLL_HEIGHT, choices.size() * MENU_ITEM_HEIGHT);
            scrollPane.setPreferredSize(new Dimension(preferredWidth, scrollHeight));
            if (choices.size() >= FILTER_ITEM_THRESHOLD) {
                filterField = new AcpComposerPanel.PromptSearchField(filterPlaceholder);
                styleTextField(filterField);
                filterField.setPreferredSize(new Dimension(preferredWidth, MENU_ITEM_HEIGHT + 2));
                installFilterBehavior(filterField);
                add(filterField, BorderLayout.NORTH);
            }
            add(scrollPane, BorderLayout.CENTER);
            if (!footerItems.isEmpty()) {
                final JPanel footerPanel = new JPanel();
                footerPanel.setLayout(new BoxLayout(footerPanel, BoxLayout.Y_AXIS));
                footerPanel.setOpaque(false);
                footerPanel.add(new AcpThemedComponentUIs.ThemedSeparator(PALETTE));
                for (Component footer : footerItems) {
                    if (footer instanceof JComponent jc) {
                        jc.setAlignmentX(Component.LEFT_ALIGNMENT);
                        jc.setMaximumSize(new Dimension(Integer.MAX_VALUE, MENU_ITEM_HEIGHT));
                    }
                    footerPanel.add(footer);
                }
                add(footerPanel, BorderLayout.SOUTH);
            }
            setFocusable(true);
            return this;
        }

        /**
         * Returns an immutable list of all selectable choice items.
         *
         * @return choice menu items
         */
        public List<ThemedMenuItem> selectableItems() {
            return List.copyOf(choices);
        }

        /**
         * Reports whether this popup uses a scrollable viewport.
         *
         * @return {@code true} when scrollable
         */
        public boolean isScrollableMenu() {
            return scrollPane != null;
        }

        /** Finalizes layout, refreshes colors, clears filter text, and resets highlight before showing. */
        public void prepareForShow() {
            finish();
            setBackground(AcpChatTheme.surface());
            if (listContainer != null) listContainer.setBackground(AcpChatTheme.surface());
            if (scrollPane != null) {
                scrollPane.setBackground(AcpChatTheme.surface());
                scrollPane.getViewport().setBackground(AcpChatTheme.surface());
            }
            if (filterField != null && !filterField.getText().isEmpty()) {
                filterField.setText("");
            }
            resetInitialHighlight();
            scrollSelectedIntoView();
        }

        void focusInitialControl() {
            SwingUtilities.invokeLater(() -> {
                if (!isShowing()) return;
                if (filterField != null) {
                    filterField.requestFocusInWindow();
                } else {
                    requestFocusInWindow();
                }
            });
        }

        private void resetInitialHighlight() {
            ThemedMenuItem target = null;
            for (ThemedMenuItem item : choices) {
                if (item.isVisible() && item.isEnabled() && item.selectedChoice) {
                    target = item;
                    break;
                }
            }
            if (target == null) {
                for (ThemedMenuItem item : choices) {
                    if (item.isVisible() && item.isEnabled()) {
                        target = item;
                        break;
                    }
                }
            }
            setKeyboardHighlight(target);
        }

        @Override
        public void stopAnimations() {
            super.stopAnimations();
            highlightY.stop();
            highlightHeight.stop();
            filterFlipTrack.snapTo(1.0);
            for (ThemedMenuItem item : choices) {
                item.flipDeltaY = 0.0;
                item.flipEntering = false;
            }
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (listContainer == null) {
                paintSlidingHighlight(graphics, this);
            }
        }

        boolean paintsSlidingHighlight(final ThemedMenuItem item) {
            final Container host = listContainer != null ? listContainer : this;
            return item != null && item.getParent() == host && highlightVisible;
        }

        int visibleIndexOf(final ThemedMenuItem item) {
            int index = 0;
            for (ThemedMenuItem candidate : choices) {
                if (!candidate.isVisible()) continue;
                if (candidate == item) return index;
                index++;
            }
            for (Component footer : footerItems) {
                if (!footer.isVisible()) continue;
                if (footer == item) return index;
                index++;
            }
            return index;
        }

        private void paintSlidingHighlight(final Graphics graphics, final Container host) {
            if (highlightedItem == null || !highlightedItem.isVisible() || highlightedItem.getParent() != host) {
                return;
            }
            if (!highlightVisible || highlightHeight.value() <= 0.0) {
                if (highlightedItem.getHeight() <= 0) return;
                highlightY.snapTo(highlightedItem.getY());
                highlightHeight.snapTo(highlightedItem.getHeight());
                highlightVisible = true;
            }
            AcpThemePopupSupport.paintSlidingHighlightBar(
                    graphics,
                    highlightedItem.getX(),
                    highlightedItem.getWidth(),
                    (int) Math.round(highlightY.value()),
                    (int) Math.round(highlightHeight.value()));
        }

        void setKeyboardHighlight(final ThemedMenuItem target) {
            highlightedItem = target;
            for (ThemedMenuItem item : choices) {
                item.keyboardHighlighted = item == target;
            }
            for (Component footer : footerItems) {
                if (footer instanceof ThemedMenuItem item) {
                    item.keyboardHighlighted = item == target;
                }
            }
            final Container host = listContainer != null ? listContainer : this;
            if (target == null || !target.isVisible() || target.getParent() != host) {
                highlightVisible = false;
                highlightY.stop();
                highlightHeight.stop();
            } else if (target.getHeight() > 0) {
                if (!highlightVisible || highlightHeight.value() <= 0.0 || AcpMotion.isReduceMotion()) {
                    highlightY.snapTo(target.getY());
                    highlightHeight.snapTo(target.getHeight());
                    highlightVisible = true;
                } else {
                    highlightY.animateTo(
                            target.getY(),
                            AcpMotion.POPUP_HIGHLIGHT_MS,
                            AcpMotion.EASE_IN_OUT,
                            host::repaint,
                            host::repaint);
                    highlightHeight.animateTo(
                            target.getHeight(),
                            AcpMotion.POPUP_HIGHLIGHT_MS,
                            AcpMotion.EASE_IN_OUT,
                            host::repaint,
                            host::repaint);
                }
            } else {
                highlightVisible = false;
            }
            repaint();
        }

        private List<ThemedMenuItem> navigableItems() {
            final List<ThemedMenuItem> result = new ArrayList<>();
            for (ThemedMenuItem item : choices) {
                if (item.isVisible() && item.isEnabled()) result.add(item);
            }
            if (filterField != null && !filterField.getText().isBlank()) return result;
            for (Component footer : footerItems) {
                if (footer instanceof ThemedMenuItem item && item.isVisible() && item.isEnabled()) {
                    result.add(item);
                }
            }
            return result;
        }

        private void installPopupKeyBindings() {
            AcpPopupPositioner.installNavigationKeys(
                    this, "acp.popup", this::moveHighlight, this::commitHighlighted, this::closePopup);
        }

        private void closePopup() {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            setVisible(false);
        }

        private void scrollSelectedIntoView() {
            if (scrollPane == null) return;
            for (ThemedMenuItem item : choices) {
                if (item.selectedChoice) {
                    SwingUtilities.invokeLater(() -> {
                        if (item.isShowing()) {
                            listContainer.scrollRectToVisible(item.getBounds());
                        }
                    });
                    break;
                }
            }
        }

        /**
         * Returns the filter text field for scrollable searchable menus, or {@code null} when absent.
         *
         * @return filter text field or {@code null}
         */
        public JTextField filterInput() {
            return filterField;
        }

        private void installFilterBehavior(final JTextField field) {
            field.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(final DocumentEvent event) {
                    applyFilter(field.getText());
                }

                @Override
                public void removeUpdate(final DocumentEvent event) {
                    applyFilter(field.getText());
                }

                @Override
                public void changedUpdate(final DocumentEvent event) {
                    applyFilter(field.getText());
                }
            });
            AcpPopupPositioner.installNavigationKeys(
                    field, "acp.filter", this::moveHighlight, this::commitHighlighted, this::closePopup);
        }

        void applyFilter(final String rawQuery) {
            if (listContainer == null || scrollPane == null) return;
            final String query = rawQuery == null ? "" : rawQuery.strip().toLowerCase(Locale.ROOT);
            final boolean captureFlip = isShowing() && listContainer.getHeight() > 0;
            final java.util.Map<ThemedMenuItem, Double> previousY = captureFlip
                    ? AcpThemePopupSupport.capturePreviousRowY(choices, filterFlipTrack)
                    : java.util.Map.of();
            int visibleCount = 0;
            ThemedMenuItem firstVisible = null;
            ThemedMenuItem selectedVisible = null;
            for (ThemedMenuItem item : choices) {
                final boolean match = query.isEmpty() || item.matchesQuery(query);
                item.setVisible(match);
                if (match) {
                    visibleCount++;
                    if (firstVisible == null) firstVisible = item;
                    if (item.selectedChoice && selectedVisible == null) selectedVisible = item;
                }
            }
            setKeyboardHighlight(query.isEmpty() && selectedVisible != null ? selectedVisible : firstVisible);
            final int height =
                    Math.max(MENU_ITEM_HEIGHT, Math.min(MAX_POPUP_SCROLL_HEIGHT, visibleCount * MENU_ITEM_HEIGHT));
            scrollPane.setPreferredSize(new Dimension(scrollPane.getPreferredSize().width, height));
            listContainer.revalidate();
            scrollPane.revalidate();
            revalidate();
            if (isShowing()) {
                final Dimension pref = getPreferredSize();
                final Component invoker = getInvoker();
                if (opensUpward && invoker != null && invoker.isShowing()) {
                    final Point invokerLoc = invoker.getLocationOnScreen();
                    setLocation(getLocationOnScreen().x, invokerLoc.y - pref.height - POPUP_GAP);
                }
                pack();
                listContainer.doLayout();
            }
            if (captureFlip) {
                AcpThemePopupSupport.startFilterFlipAnimation(choices, previousY, filterFlipTrack, listContainer);
            }
            repaint();
        }

        /**
         * Moves the keyboard highlight by {@code delta} navigable rows with wrap-around.
         *
         * @param delta signed row step
         */
        public void moveHighlight(final int delta) {
            final List<ThemedMenuItem> visible = navigableItems();
            if (visible.isEmpty()) return;
            int current = -1;
            for (int i = 0; i < visible.size(); i++) {
                if (visible.get(i).keyboardHighlighted) {
                    current = i;
                    break;
                }
            }
            final int next =
                    current < 0 ? (delta > 0 ? 0 : visible.size() - 1) : Math.floorMod(current + delta, visible.size());
            final ThemedMenuItem target = visible.get(next);
            setKeyboardHighlight(target);
            if (listContainer != null && target.getParent() == listContainer) {
                listContainer.scrollRectToVisible(target.getBounds());
            }
        }

        /** Activates the currently highlighted menu item, or the first visible item when none is highlighted. */
        public void commitHighlighted() {
            final List<ThemedMenuItem> visible = navigableItems();
            if (visible.isEmpty()) return;
            for (ThemedMenuItem item : visible) {
                if (item.keyboardHighlighted) {
                    item.activateSelection();
                    return;
                }
            }
            visible.get(0).activateSelection();
        }
    }

    /** Theme-painted menu row with hover highlight, optional icon, secondary channel tag, and active checkmark. */
    public static final class ThemedMenuItem extends JMenuItem {
        private final transient String secondaryText;
        private final transient boolean selectedChoice;
        private final transient ThemedPopupMenu owner;
        private final transient Runnable onSelect;
        private transient boolean keyboardHighlighted;
        transient double flipDeltaY;
        transient boolean flipEntering;

        ThemedMenuItem(
                final String label,
                final String secondaryText,
                final boolean selectedChoice,
                final Icon icon,
                final ThemedPopupMenu owner,
                final Runnable onSelect) {
            super(label);
            this.secondaryText = Objects.requireNonNullElse(secondaryText, "").strip();
            this.selectedChoice = selectedChoice;
            this.owner = owner;
            this.onSelect = onSelect;
            AcpThemedMenuItemPainter.installMenuItemBehavior(
                    this,
                    label,
                    this.secondaryText,
                    icon,
                    owner == null ? null : () -> owner.setKeyboardHighlight(this),
                    this::activateSelection,
                    this::invokeSelection);
        }

        boolean matchesQuery(final String lowerQuery) {
            return Objects.requireNonNullElse(getText(), "")
                            .toLowerCase(Locale.ROOT)
                            .contains(lowerQuery)
                    || secondaryText.toLowerCase(Locale.ROOT).contains(lowerQuery);
        }

        /**
         * Returns the optional secondary channel or subtitle label.
         *
         * @return trimmed secondary label, or empty string
         */
        public String secondaryLabel() {
            return secondaryText;
        }

        void activateSelection() {
            doClick(0);
        }

        private void invokeSelection() {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            if (owner != null) owner.setVisible(false);
            if (onSelect != null) onSelect.run();
        }

        @Override
        public Dimension getPreferredSize() {
            return AcpThemedMenuItemPainter.preferredSize(this, selectedChoice, secondaryText);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final float stagger = owner != null && owner.isOpening() && !AcpMotion.isReduceMotion()
                    ? AcpMotion.staggeredAlpha(
                            owner.openElapsedMillis(),
                            owner.visibleIndexOf(this),
                            owner.openDurationMillis(),
                            AcpMotion.POPUP_ITEM_STAGGER_MS)
                    : 1.0F;
            final boolean containerPaintsHighlight = owner != null && owner.paintsSlidingHighlight(this);
            AcpThemedMenuItemPainter.paint(
                    graphics,
                    this,
                    PALETTE,
                    selectedChoice,
                    secondaryText,
                    keyboardHighlighted,
                    containerPaintsHighlight,
                    stagger);
        }
    }

    static String truncateEnd(final String text, final FontMetrics metrics, final int maxWidth) {
        return AcpThemedMenuItemPainter.truncateEnd(text, metrics, maxWidth);
    }
}
