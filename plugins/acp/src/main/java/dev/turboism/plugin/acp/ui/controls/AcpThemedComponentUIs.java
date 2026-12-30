package dev.turboism.plugin.acp.ui.controls;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.Objects;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.plaf.basic.BasicComboPopup;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.ComboPopup;

/** Theme-aware Swing UI delegates, borders, separators, and section cards for ACP windows. */
public final class AcpThemedComponentUIs {

    public static final int CARD_CORNER_ARC = 10;
    public static final int CARD_VERTICAL_PADDING = 12;
    public static final int CARD_HORIZONTAL_PADDING = 14;
    public static final int BUTTON_CORNER_ARC = 8;
    public static final int TINTED_BUTTON_ARC = 16;
    public static final int SCROLLBAR_WIDTH = 8;
    public static final int COMPACT_SCROLLBAR_WIDTH = 6;
    public static final int SCROLLBAR_MIN_THUMB = 24;
    public static final int SCROLLBAR_MARGIN = 1;
    public static final int SCROLLBAR_ARC = 6;
    public static final int HOVER_ALPHA = 38;
    public static final int PRESSED_ALPHA = 64;
    public static final String COMBO_CHEVRON = "▾";
    public static final String VARIANT_PROPERTY = "acp.button-variant";

    private AcpThemedComponentUIs() {}

    public static final class ThemedSeparator extends JSeparator {
        private final AcpThemePalette palette;

        public ThemedSeparator(final AcpThemePalette palette) {
            this.palette = Objects.requireNonNull(palette, "palette");
            setOpaque(false);
            setPreferredSize(new Dimension(1, 7));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 7));
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            graphics.setColor(palette.border());
            final int y = getHeight() / 2;
            graphics.drawLine(6, y, getWidth() - 6, y);
        }
    }

    public static final class ThemedScrollBarUI extends BasicScrollBarUI {
        private final AcpThemePalette palette;

        public ThemedScrollBarUI(final AcpThemePalette palette) {
            this.palette = Objects.requireNonNull(palette, "palette");
        }

        @Override
        protected void configureScrollBarColors() {
            thumbColor = palette.border();
            trackColor = palette.background();
        }

        @Override
        protected JButton createDecreaseButton(final int orientation) {
            return zeroButton();
        }

        @Override
        protected JButton createIncreaseButton(final int orientation) {
            return zeroButton();
        }

        private static JButton zeroButton() {
            final JButton button = new JButton();
            final Dimension zero = new Dimension(0, 0);
            button.setPreferredSize(zero);
            button.setMinimumSize(zero);
            button.setMaximumSize(zero);
            button.setBorder(BorderFactory.createEmptyBorder());
            button.setContentAreaFilled(false);
            return button;
        }

        @Override
        protected Dimension getMinimumThumbSize() {
            return scrollbar.getOrientation() == SwingConstants.VERTICAL
                    ? new Dimension(SCROLLBAR_WIDTH, SCROLLBAR_MIN_THUMB)
                    : new Dimension(SCROLLBAR_MIN_THUMB, SCROLLBAR_WIDTH);
        }

        @Override
        protected void paintTrack(final Graphics graphics, final JComponent component, final Rectangle trackBounds) {
            // Keep the scrollbar track visually clean against the parent surface.
        }

        @Override
        protected void paintThumb(final Graphics graphics, final JComponent component, final Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final Color color = isDragging
                        ? palette.accent()
                        : isThumbRollover() ? palette.muted() : palette.border();
                g.setColor(color);
                g.fillRoundRect(
                        thumbBounds.x + SCROLLBAR_MARGIN,
                        thumbBounds.y + SCROLLBAR_MARGIN,
                        Math.max(2, thumbBounds.width - 2 * SCROLLBAR_MARGIN),
                        Math.max(2, thumbBounds.height - 2 * SCROLLBAR_MARGIN),
                        SCROLLBAR_ARC,
                        SCROLLBAR_ARC);
            } finally {
                g.dispose();
            }
        }
    }

    public static final class ThemedButtonUI extends BasicButtonUI {
        private final AcpThemePalette palette;

        public ThemedButtonUI(final AcpThemePalette palette) {
            this.palette = Objects.requireNonNull(palette, "palette");
        }

        @Override
        public void paint(final Graphics graphics, final JComponent component) {
            final AbstractButton button = (AbstractButton) component;
            final Object prop = button.getClientProperty(VARIANT_PROPERTY);
            final String variantName = prop instanceof Enum<?> variantEnum ? variantEnum.name() : "SECONDARY";
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                final boolean enabled = button.isEnabled();
                final boolean pressed = enabled && button.getModel().isPressed();
                final boolean rollover = enabled && button.getModel().isRollover();
                final Color textColor;
                switch (variantName) {
                    case "ACCENT" -> {
                        final Color base = palette.selectedSession();
                        g.setColor(pressed ? base.darker() : rollover ? base.brighter() : base);
                        g.fillRoundRect(
                                0, 0, button.getWidth(), button.getHeight(), TINTED_BUTTON_ARC, TINTED_BUTTON_ARC);
                        textColor = Color.WHITE;
                    }
                    case "TINTED" -> {
                        final Color fill = rollover || pressed ? palette.inputOutline() : palette.messageSurface();
                        g.setColor(enabled ? fill : palette.surface());
                        g.fillRoundRect(
                                0, 0, button.getWidth(), button.getHeight(), TINTED_BUTTON_ARC, TINTED_BUTTON_ARC);
                        textColor = !enabled
                                ? palette.muted()
                                : pressed ? palette.ink() : palette.highlight();
                    }
                    case "PRIMARY" -> {
                        final Color base = enabled ? palette.accent() : palette.surface();
                        g.setColor(pressed ? base.darker() : rollover ? base.brighter() : base);
                        g.fillRoundRect(
                                0, 0, button.getWidth(), button.getHeight(), BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
                        if (!enabled) {
                            g.setColor(palette.border());
                            g.drawRoundRect(
                                    0,
                                    0,
                                    button.getWidth() - 1,
                                    button.getHeight() - 1,
                                    BUTTON_CORNER_ARC,
                                    BUTTON_CORNER_ARC);
                        }
                        textColor = enabled ? AcpThemePalette.contrastingForeground(base) : palette.muted();
                    }
                    case "GHOST" -> {
                        if (pressed || rollover) {
                            g.setColor(AcpThemePalette.withAlpha(
                                    palette.accent(), pressed ? PRESSED_ALPHA : HOVER_ALPHA));
                            g.fillRoundRect(
                                    0, 0, button.getWidth(), button.getHeight(), BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
                        }
                        textColor = enabled ? palette.foreground() : palette.muted();
                    }
                    default -> {
                        g.setColor(palette.surface());
                        g.fillRoundRect(
                                0, 0, button.getWidth(), button.getHeight(), BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
                        if (pressed || rollover) {
                            g.setColor(AcpThemePalette.withAlpha(
                                    palette.accent(), pressed ? PRESSED_ALPHA : HOVER_ALPHA));
                            g.fillRoundRect(
                                    0, 0, button.getWidth(), button.getHeight(), BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
                        }
                        g.setColor(button.hasFocus() ? palette.accent() : palette.border());
                        g.drawRoundRect(
                                0,
                                0,
                                button.getWidth() - 1,
                                button.getHeight() - 1,
                                BUTTON_CORNER_ARC,
                                BUTTON_CORNER_ARC);
                        textColor = enabled ? palette.foreground() : palette.muted();
                    }
                }
                g.setFont(button.getFont());
                final Insets insets = button.getInsets();
                final Rectangle view = new Rectangle(
                        insets.left,
                        insets.top,
                        button.getWidth() - insets.left - insets.right,
                        button.getHeight() - insets.top - insets.bottom);
                final Rectangle iconBounds = new Rectangle();
                final Rectangle textBounds = new Rectangle();
                final String clipped = SwingUtilities.layoutCompoundLabel(
                        button,
                        g.getFontMetrics(),
                        button.getText(),
                        button.getIcon(),
                        button.getVerticalAlignment(),
                        button.getHorizontalAlignment(),
                        button.getVerticalTextPosition(),
                        button.getHorizontalTextPosition(),
                        view,
                        iconBounds,
                        textBounds,
                        button.getIconTextGap());
                if (button.getIcon() != null) {
                    button.setForeground(textColor);
                    button.getIcon().paintIcon(button, g, iconBounds.x, iconBounds.y);
                }
                if (clipped != null && !clipped.isEmpty()) {
                    g.setColor(textColor);
                    BasicGraphicsUtils.drawStringUnderlineCharAt(
                            g,
                            clipped,
                            button.getDisplayedMnemonicIndex(),
                            textBounds.x,
                            textBounds.y + g.getFontMetrics().getAscent());
                }
            } finally {
                g.dispose();
            }
        }
    }

    public static final class ThemedComboBoxUI extends BasicComboBoxUI {
        private final AcpThemePalette palette;
        private final Consumer<JScrollPane> configureScroller;

        public ThemedComboBoxUI(final AcpThemePalette palette, final Consumer<JScrollPane> configureScroller) {
            this.palette = Objects.requireNonNull(palette, "palette");
            this.configureScroller = Objects.requireNonNull(configureScroller, "configureScroller");
        }

        @Override
        protected JButton createArrowButton() {
            final JButton arrow = new JButton(COMBO_CHEVRON) {
                @Override
                protected void paintComponent(final Graphics graphics) {
                    final Graphics2D g = (Graphics2D) graphics.create();
                    try {
                        g.setRenderingHint(
                                RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                        g.setFont(getFont());
                        g.setColor(comboBox.isEnabled() ? palette.muted() : palette.border());
                        final FontMetrics metrics = g.getFontMetrics();
                        final int x = (getWidth() - metrics.stringWidth(COMBO_CHEVRON)) / 2;
                        final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                        g.drawString(COMBO_CHEVRON, x, y);
                    } finally {
                        g.dispose();
                    }
                }
            };
            arrow.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
            arrow.setContentAreaFilled(false);
            arrow.setOpaque(false);
            arrow.setFocusable(false);
            return arrow;
        }

        @Override
        protected ComboPopup createPopup() {
            return new BasicComboPopup(comboBox) {
                @Override
                protected JScrollPane createScroller() {
                    final JScrollPane scroller = super.createScroller();
                    configureScroller.accept(scroller);
                    return scroller;
                }

                @Override
                public void show() {
                    setBorder(new DynamicSurfaceBorder(palette));
                    setBackground(palette.surface());
                    list.setBackground(palette.surface());
                    list.setForeground(palette.foreground());
                    list.setSelectionBackground(palette.selectionBackground());
                    list.setSelectionForeground(palette.selectionForeground());
                    super.show();
                }
            };
        }

        @Override
        public void paintCurrentValueBackground(
                final Graphics graphics, final Rectangle bounds, final boolean hasFocus) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(palette.inputBackground());
                g.fillRoundRect(0, 0, comboBox.getWidth(), comboBox.getHeight(), BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
            } finally {
                g.dispose();
            }
        }
    }

    public static final class DynamicOutlineBorder extends AbstractBorder {
        private final JComponent target;
        private final AcpThemePalette palette;

        public DynamicOutlineBorder(final JComponent target, final AcpThemePalette palette) {
            this.target = target;
            this.palette = Objects.requireNonNull(palette, "palette");
        }

        @Override
        public void paintBorder(
                final Component component,
                final Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(target.hasFocus() ? palette.accent() : palette.border());
                g.drawRoundRect(x, y, width - 1, height - 1, BUTTON_CORNER_ARC, BUTTON_CORNER_ARC);
            } finally {
                g.dispose();
            }
        }

        @Override
        public Insets getBorderInsets(final Component component) {
            return new Insets(1, 1, 1, 1);
        }
    }

    public static final class DynamicSurfaceBorder extends AbstractBorder {
        private final AcpThemePalette palette;

        public DynamicSurfaceBorder(final AcpThemePalette palette) {
            this.palette = Objects.requireNonNull(palette, "palette");
        }

        @Override
        public void paintBorder(
                final Component component,
                final Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            graphics.setColor(palette.border());
            graphics.drawRect(x, y, width - 1, height - 1);
        }

        @Override
        public Insets getBorderInsets(final Component component) {
            return new Insets(1, 1, 1, 1);
        }
    }

    public static final class SectionCardPanel extends JPanel {
        private final AcpThemePalette palette;

        public SectionCardPanel(final LayoutManager layout, final AcpThemePalette palette) {
            super(layout);
            this.palette = Objects.requireNonNull(palette, "palette");
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(
                    CARD_VERTICAL_PADDING, CARD_HORIZONTAL_PADDING, CARD_VERTICAL_PADDING, CARD_HORIZONTAL_PADDING));
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(palette.surface());
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, CARD_CORNER_ARC, CARD_CORNER_ARC);
                g.setColor(palette.border());
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, CARD_CORNER_ARC, CARD_CORNER_ARC);
            } finally {
                g.dispose();
            }
            super.paintComponent(graphics);
        }
    }

    public static final class DynamicLineBorder extends AbstractBorder {
        private final AcpThemePalette palette;

        public DynamicLineBorder(final AcpThemePalette palette) {
            this.palette = Objects.requireNonNull(palette, "palette");
        }

        @Override
        public void paintBorder(
                final Component component,
                final Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            graphics.setColor(palette.border());
            graphics.drawRect(x, y, width - 1, height - 1);
        }

        @Override
        public Insets getBorderInsets(final Component component) {
            return new Insets(1, 1, 1, 1);
        }
    }
}
