package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.controls.AcpPopupPositioner;
import dev.turboism.plugin.acp.ui.controls.AcpThemePalette;
import dev.turboism.plugin.acp.ui.controls.AcpThemeTreeApplier;
import dev.turboism.plugin.acp.ui.controls.AcpThemedComponentUIs;
import dev.turboism.plugin.acp.ui.controls.AcpThemedMenuItemPainter;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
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

    public static final int SCROLL_ITEM_THRESHOLD = 8;
    public static final int FILTER_ITEM_THRESHOLD = 10;
    public static final int MAX_POPUP_SCROLL_HEIGHT = 252;
    public static final String POPUP_PROPERTY = "acp.popup-menu";
    public static final String PRESERVE_FOREGROUND_PROPERTY = "acp.preserve-foreground";
    public static final String MUTED_FOREGROUND_PROPERTY = "acp.muted-foreground";
    private static final int MIN_POPUP_WIDTH = AcpThemedMenuItemPainter.MIN_POPUP_WIDTH;
    private static final int MAX_POPUP_WIDTH = AcpThemedMenuItemPainter.MAX_POPUP_WIDTH;
    private static final int POPUP_GAP = 4;
    private static final int POPUP_INSET = AcpThemedMenuItemPainter.POPUP_INSET;
    private static final int MENU_ITEM_HEIGHT = AcpThemedMenuItemPainter.MENU_ITEM_HEIGHT;
    private static final int MENU_CORNER_ARC = 8;
    public static final int BUTTON_CORNER_ARC = 8;
    private static final int SCROLLBAR_WIDTH = AcpThemedComponentUIs.SCROLLBAR_WIDTH;
    private static final int HOVER_ALPHA = AcpThemedComponentUIs.HOVER_ALPHA;
    private static final double POPUP_REVEAL_MIN_RATIO = 0.72;
    private static final int POPUP_SLIDE_OFFSET_PX = 8;
    private static final double POPUP_OPACITY_RAMP = 0.45;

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

    private static final AcpPopupPositioner.Host POPUP_HOST = new AcpPopupPositioner.Host() {
        @Override
        public void applyThemeTree(final JPopupMenu popup) {
            AcpThemeControls.applyThemeTree(popup);
        }

        @Override
        public void prepareForShow(final JPopupMenu popup) {
            if (popup instanceof ThemedPopupMenu themed) {
                themed.prepareForShow();
            }
        }

        @Override
        public void setOpensUpward(final JPopupMenu popup, final boolean opensUpward) {
            if (popup instanceof AnimatedPopupMenu animated) {
                animated.opensUpward = opensUpward;
            }
        }

        @Override
        public void onShown(final JPopupMenu popup, final boolean opensUpward) {
            if (popup instanceof AnimatedPopupMenu animated) {
                animated.startOpenAnimation(
                        opensUpward,
                        AcpMotion.effectiveDurationMs(AcpMotion.POPUP_EXPAND_MS, AcpMotion.POPUP_EXPAND_KEYBOARD_MS));
            }
            if (popup instanceof ThemedPopupMenu themed) {
                themed.focusInitialControl();
            }
        }

        @Override
        public Rectangle workArea(final GraphicsConfiguration configuration) {
            return dev.turboism.sdk.ui.window.TurboismWindowBounds.workArea(configuration);
        }
    };

    private AcpThemeControls() {}

    public enum ButtonVariant {
        PRIMARY,
        TINTED,
        ACCENT,
        SECONDARY,
        GHOST
    }

    /** Installs sleek themed scrollbars on a scroll pane without native arrow buttons. */
    public static void configureScrollPane(final JScrollPane scroll, final boolean compact) {
        AcpThemeTreeApplier.configureScrollPane(scroll, compact, PALETTE);
    }

    /** Applies semantic button painting that updates automatically across theme changes. */
    public static void styleButton(final AbstractButton button, final ButtonVariant variant) {
        AcpThemeTreeApplier.styleButton(button, variant, PALETTE);
    }

    /** Styles a single-line text field with a dynamic theme-aware border and palette. */
    public static void styleTextField(final JTextField field) {
        AcpThemeTreeApplier.styleTextField(field, PALETTE);
    }

    /** Styles a combo box and its dropdown list to follow {@link AcpChatTheme}. */
    public static void styleComboBox(final JComboBox<?> combo) {
        AcpThemeTreeApplier.styleComboBox(combo, PALETTE);
    }

    /** Applies a theme-aware titled section border whose label remains legible in dark mode. */
    public static void styleTitledSection(final JPanel panel, final String title) {
        AcpThemeTreeApplier.styleTitledSection(panel, title, PALETTE);
    }

    /** Creates a 1px border whose stroke resolves {@link AcpChatTheme#border()} on each paint. */
    public static javax.swing.border.Border dynamicLineBorder() {
        return new AcpThemedComponentUIs.DynamicLineBorder(PALETTE);
    }

    /** Creates a rounded surface card that repaints dynamically across theme changes. */
    public static JPanel createSectionCard(final java.awt.LayoutManager layout) {
        return new AcpThemedComponentUIs.SectionCardPanel(Objects.requireNonNull(layout, "layout"), PALETTE);
    }

    /** Marks a label to track {@link AcpChatTheme#muted()} across theme refreshes. */
    public static JLabel styleMutedLabel(final JLabel label) {
        Objects.requireNonNull(label, "label");
        label.putClientProperty(MUTED_FOREGROUND_PROPERTY, Boolean.TRUE);
        label.setForeground(AcpChatTheme.muted());
        return label;
    }

    /** Recursively applies semantic colors and themed scrollbars across a Swing component tree. */
    public static void applyThemeTree(final Component component) {
        AcpThemeTreeApplier.applyThemeTree(
                component,
                PALETTE,
                PRESERVE_FOREGROUND_PROPERTY,
                MUTED_FOREGROUND_PROPERTY,
                AcpThemeControls::attachedPopup);
    }

    public static void attachPopup(final AbstractButton button, final JPopupMenu popup) {
        Objects.requireNonNull(button, "button");
        button.putClientProperty(POPUP_PROPERTY, popup);
    }

    public static JPopupMenu attachedPopup(final AbstractButton button) {
        if (button == null) return null;
        final Object attached = button.getClientProperty(POPUP_PROPERTY);
        return attached instanceof JPopupMenu popup ? popup : button.getComponentPopupMenu();
    }

    /**
     * Shows or toggles a popup anchored to {@code invoker}, opening upward when space below the
     * control is insufficient so bottom-docked composer menus never clip off the display.
     */
    public static void showPopup(final JComponent invoker, final JPopupMenu popup) {
        AcpPopupPositioner.showPopup(invoker, popup, POPUP_HOST);
    }

    /** Shows {@code popup} at invoker coordinates {@code (x, y)}, clamped to the screen's usable bounds. */
    public static void showPopupAt(final JComponent invoker, final JPopupMenu popup, final int x, final int y) {
        AcpPopupPositioner.showPopupAt(invoker, popup, x, y, POPUP_HOST);
    }

    /**
     * Panel that smoothly expands and collapses its height while fading content along the
     * desktop continuity timing windows, collapsing to a pure opacity fade under Reduce Motion.
     */
    public static class CollapsibleStripPanel extends JPanel {
        private final AcpMotion.Track expandTrack = new AcpMotion.Track(0.0);
        private boolean targetExpanded;

        public CollapsibleStripPanel(final java.awt.LayoutManager layout) {
            super(layout);
            setOpaque(false);
            setVisible(false);
        }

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
            final double progress = AcpMotion.clamp01(expandTrack.value());
            final float alpha = AcpMotion.isReduceMotion()
                    ? (float) progress
                    : targetExpanded ? AcpMotion.enterAlpha(progress) : AcpMotion.exitAlpha(1.0 - progress);
            if (alpha <= 0.0F) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.clipRect(0, 0, getWidth(), getHeight());
                g.setComposite(AlphaComposite.SrcOver.derive(alpha));
                super.paint(g);
            } finally {
                g.dispose();
            }
        }
    }

    /**
     * Popup menu base that unfolds from its anchor edge without shifting click targets and falls
     * back to a short opacity fade under Reduce Motion.
     */
    public static class AnimatedPopupMenu extends JPopupMenu {
        private final AcpMotion.Track openTrack = new AcpMotion.Track(1.0);
        private int openDurationMs;
        boolean opensUpward;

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

        public void startOpenAnimation(final boolean upward, final int durationMs) {
            opensUpward = upward;
            openDurationMs = durationMs;
            openTrack.snapTo(0.0);
            final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
            openTrack.animateTo(1.0, durationMs, curve, this::repaint, this::repaint);
        }

        public void stopAnimations() {
            openTrack.snapTo(1.0);
        }

        public boolean isOpening() {
            return openTrack.isRunning();
        }

        public long openElapsedMillis() {
            return openTrack.elapsedMillis();
        }

        public int openDurationMillis() {
            return openDurationMs;
        }

        public double openProgressForTest() {
            return openTrack.value();
        }

        @Override
        public void paint(final Graphics graphics) {
            if (!openTrack.isRunning() && openTrack.value() >= 1.0) {
                super.paint(graphics);
                return;
            }
            final double progress = AcpMotion.clamp01(openTrack.value());
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                if (AcpMotion.isReduceMotion()) {
                    g.setComposite(AlphaComposite.SrcOver.derive((float) progress));
                    super.paint(g);
                    return;
                }
                final int width = getWidth();
                final int height = getHeight();
                if (width <= 0 || height <= 0) {
                    super.paint(g);
                    return;
                }
                final int revealHeight = Math.max(1, (int)
                        Math.round(height * (POPUP_REVEAL_MIN_RATIO + (1.0 - POPUP_REVEAL_MIN_RATIO) * progress)));
                final int clipY = opensUpward ? height - revealHeight : 0;
                final int slideY = (int) Math.round((1.0 - progress) * POPUP_SLIDE_OFFSET_PX * (opensUpward ? 1 : -1));
                final float alpha = (float) AcpMotion.clamp01(progress / POPUP_OPACITY_RAMP);
                g.clipRect(0, clipY, width, revealHeight);
                g.setComposite(AlphaComposite.SrcOver.derive(alpha));
                g.translate(0, slideY);
                super.paint(g);
                g.translate(0, -slideY);
                g.setColor(AcpChatTheme.border());
                g.drawRect(0, clipY, width - 1, revealHeight - 1);
            } finally {
                g.dispose();
            }
        }
    }

    /**
     * Bounded, theme-styled popup menu. Small option sets stay flat for zero overhead; large sets
     * (such as 20–100 model choices) automatically gain a compact scroll viewport and instant
     * filter input so the popup never grows taller than {@link #MAX_POPUP_SCROLL_HEIGHT}.
     */
    public static final class ThemedPopupMenu extends AnimatedPopupMenu {
        private final List<ThemedMenuItem> choices = new ArrayList<>();
        private final List<Component> footerItems = new ArrayList<>();
        private final String filterPlaceholder;
        private final AcpMotion.Track highlightY = new AcpMotion.Track(-1.0);
        private final AcpMotion.Track highlightHeight = new AcpMotion.Track(0.0);
        private final AcpMotion.Track filterFlipTrack = new AcpMotion.Track(1.0);
        private JTextField filterField;
        private JPanel listContainer;
        private JScrollPane scrollPane;
        private ThemedMenuItem highlightedItem;
        private boolean highlightVisible;
        private boolean built;

        public ThemedPopupMenu() {
            this("");
        }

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

        public ThemedMenuItem addChoice(
                final String label, final boolean selected, final Icon icon, final Runnable onSelect) {
            return addChoice(label, "", selected, icon, onSelect);
        }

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

        public JMenuItem addFooterAction(final String name, final String label, final Runnable onSelect) {
            final ThemedMenuItem item = new ThemedMenuItem(label, "", false, null, this, onSelect);
            if (name != null && !name.isBlank()) item.setName(name);
            footerItems.add(item);
            return item;
        }
        /** Finalizes the layout as either a flat compact menu or a bounded scrollable list. */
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
                    final double progress = AcpMotion.clamp01(filterFlipTrack.value());
                    final boolean reduceMotion = AcpMotion.isReduceMotion();
                    for (int i = getComponentCount() - 1; i >= 0; i--) {
                        final Component child = getComponent(i);
                        if (!child.isVisible()) continue;
                        final int dy = child instanceof ThemedMenuItem item && !reduceMotion
                                ? (int) Math.round(item.flipDeltaY * (1.0 - progress))
                                : 0;
                        final float alpha = child instanceof ThemedMenuItem item && item.flipEntering
                                ? AcpMotion.enterAlpha(progress)
                                : 1.0F;
                        if (alpha <= 0.0F) continue;
                        final Graphics2D cg = (Graphics2D) graphics.create();
                        try {
                            cg.translate(child.getX(), child.getY() + dy);
                            cg.clipRect(0, 0, child.getWidth(), child.getHeight());
                            if (alpha < 1.0F) {
                                cg.setComposite(AlphaComposite.SrcOver.derive(alpha));
                            }
                            child.paint(cg);
                        } finally {
                            cg.dispose();
                        }
                    }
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

        public List<ThemedMenuItem> selectableItems() {
            return List.copyOf(choices);
        }

        public boolean isScrollableMenu() {
            return scrollPane != null;
        }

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

        public void focusInitialControl() {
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

        public boolean paintsSlidingHighlight(final ThemedMenuItem item) {
            final Container host = listContainer != null ? listContainer : this;
            return item != null && item.getParent() == host && highlightVisible;
        }

        public int visibleIndexOf(final ThemedMenuItem item) {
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
            final int x = highlightedItem.getX();
            final int width = highlightedItem.getWidth();
            final int y = (int) Math.round(highlightY.value());
            final int height = (int) Math.round(highlightHeight.value());
            if (width <= 0 || height <= 2) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AcpThemePalette.withAlpha(AcpChatTheme.accent(), HOVER_ALPHA));
                g.fillRoundRect(x, y + 1, width, height - 2, MENU_CORNER_ARC, MENU_CORNER_ARC);
            } finally {
                g.dispose();
            }
        }

        public void setKeyboardHighlight(final ThemedMenuItem target) {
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

        public void applyFilter(final String rawQuery) {
            if (listContainer == null || scrollPane == null) return;
            final String query = rawQuery == null ? "" : rawQuery.strip().toLowerCase(Locale.ROOT);
            final boolean captureFlip = isShowing() && listContainer.getHeight() > 0;
            final double activeProgress = AcpMotion.clamp01(filterFlipTrack.value());
            final java.util.Map<ThemedMenuItem, Double> previousY = new java.util.IdentityHashMap<>();
            if (captureFlip) {
                for (ThemedMenuItem item : choices) {
                    if (item.isVisible()) {
                        final double currentOffset =
                                filterFlipTrack.isRunning() ? item.flipDeltaY * (1.0 - activeProgress) : 0.0;
                        previousY.put(item, item.getY() + currentOffset);
                    }
                }
            }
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
                boolean hasMotion = false;
                for (ThemedMenuItem item : choices) {
                    if (!item.isVisible()) {
                        item.flipDeltaY = 0.0;
                        item.flipEntering = false;
                        continue;
                    }
                    final Double oldY = previousY.get(item);
                    if (oldY == null) {
                        item.flipDeltaY = 0.0;
                        item.flipEntering = true;
                        hasMotion = true;
                    } else {
                        item.flipDeltaY = oldY - item.getY();
                        item.flipEntering = false;
                        if (Math.abs(item.flipDeltaY) >= 1.0) hasMotion = true;
                    }
                }
                if (hasMotion) {
                    final int durationMs =
                            AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.FILTER_REFLOW_MS;
                    filterFlipTrack.snapTo(0.0);
                    filterFlipTrack.animateTo(1.0, durationMs, AcpMotion.EASE_IN_OUT, listContainer::repaint, () -> {
                        for (ThemedMenuItem item : choices) {
                            item.flipDeltaY = 0.0;
                            item.flipEntering = false;
                        }
                        listContainer.repaint();
                    });
                }
            }
            repaint();
        }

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
        private final String secondaryText;
        private final boolean selectedChoice;
        private final ThemedPopupMenu owner;
        private final Runnable onSelect;
        private boolean keyboardHighlighted;
        double flipDeltaY;
        boolean flipEntering;

        public ThemedMenuItem(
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

        public boolean matchesQuery(final String lowerQuery) {
            return Objects.requireNonNullElse(getText(), "")
                            .toLowerCase(Locale.ROOT)
                            .contains(lowerQuery)
                    || secondaryText.toLowerCase(Locale.ROOT).contains(lowerQuery);
        }

        public String secondaryLabel() {
            return secondaryText;
        }

        public void activateSelection() {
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

    public static String truncateEnd(final String text, final FontMetrics metrics, final int maxWidth) {
        return AcpThemedMenuItemPainter.truncateEnd(text, metrics, maxWidth);
    }
}
