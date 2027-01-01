package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/** Theme-colored input card and compact controls that wrap when the window narrows. */
public final class AcpComposerPanel extends JPanel {

    /** Swing client-property name that both the window and this panel's prompt area read. */
    public static final String PLACEHOLDER_PROPERTY = "JTextField.placeholderText";

    /** Swing client-property name indicating whether an option button represents the active mode. */
    public static final String ACTIVE_MODE_PROPERTY = "acp.active-mode";

    /** Defers active-pill painting to a parent container that draws a shared sliding pill. */
    public static final String SHARED_PILL_HOST_PROPERTY = "acp.shared-pill-host";

    /** Opts a compact button into the trailing menu caret that is painted, never typed into the label. */
    public static final String CARET_PROPERTY = "acp.show-caret";

    private static final int CARET_WIDTH = 9;
    private static final int CARET_HEIGHT = 5;
    private static final int CARET_RESERVED_WIDTH = 12;
    private static final int CARD_CORNER_ARC = 32;
    private static final int TAB_RADIUS = 14;
    private static final int TAB_SLOPE = 18;
    private static final int TAB_BASE_GAP = 5;
    private static final int FLUSH = 0;
    private static final int REVERSE = -1;
    private transient int completionStart;
    private transient int completionDepth;
    private transient Component accessTab;
    private static final int SUBMIT_ICON_SIZE = 36;
    private static final int SUBMIT_DISC_DIAMETER = 34;
    private static final int SUBMIT_GLYPH_OFFSET = 8;
    private static final int OPTION_CORNER_ARC = 8;
    private static final int ACTIVE_FILL_ALPHA = 36;
    private final transient AcpMotion.Track focusTrack = new AcpMotion.Track(0.0);
    private transient boolean inputFocused;

    /** Creates a non-opaque rounded composer card panel. */
    public AcpComposerPanel() {
        setOpaque(false);
    }

    /**
     * Attaches the protruding access-mode tab component that shapes the top card contour.
     *
     * @param tab access-mode tab component
     */
    public void setAccessTab(final Component tab) {
        accessTab = tab;
        tab.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                repaint();
            }
        });
    }

    private int tabDepth() {
        return getInsets().top + accessTab.getHeight() + TAB_BASE_GAP;
    }

    /**
     * Returns the protruding tab height that overlaps the transcript viewport transparently.
     *
     * @return tab overlap height in pixels
     */
    public int tabOverlapHeight() {
        return accessTab == null || accessTab.getHeight() <= 0 ? 0 : tabDepth();
    }

    /**
     * Mirrors the access tab only when both labels fit without overlap.
     *
     * @param composer optional composer panel providing the access tab geometry
     * @param width available popup width in pixels
     * @param label caption label positioned along the completion tab
     * @param gap horizontal spacing in pixels
     * @return computed completion tab depth in pixels, or zero when flush
     */
    public int fitCompletionTab(
            final AcpComposerPanel composer, final int width, final javax.swing.JLabel label, final int gap) {
        completionDepth = FLUSH;
        final var metrics = label.getFontMetrics(label.getFont());
        int indent = FLUSH;
        if (composer != null && composer.accessTab != null && composer.accessTab.getWidth() > FLUSH) {
            final int start = composer.getInsets().left + composer.accessTab.getWidth() + gap;
            if (start + TAB_SLOPE + metrics.stringWidth(label.getText()) + TAB_RADIUS + TAB_RADIUS <= width
                    && composer.tabDepth() >= metrics.getHeight() + gap) {
                completionStart = start;
                completionDepth = composer.tabDepth();
                indent = start + TAB_SLOPE;
            }
        }
        label.setBorder(javax.swing.BorderFactory.createEmptyBorder(FLUSH, indent, FLUSH, FLUSH));
        final int height = completionDepth == FLUSH ? metrics.getHeight() + gap + gap : completionDepth;
        label.setPreferredSize(new Dimension(width, height));
        return completionDepth;
    }

    @Override
    public boolean contains(final int x, final int y) {
        if (completionDepth > FLUSH) return outline().contains(x, y);
        if (accessTab == null || accessTab.getWidth() <= 0) return super.contains(x, y);
        if (outline().contains(x, y)) return true;
        return containsVisibleInteractiveChild(this, x, y);
    }

    private static boolean containsVisibleInteractiveChild(final Container parent, final int x, final int y) {
        for (int index = 0; index < parent.getComponentCount(); index++) {
            final Component child = parent.getComponent(index);
            if (!child.isVisible() || !child.getBounds().contains(x, y)) continue;
            if (child instanceof JButton) return true;
            if (child instanceof Container container
                    && containsVisibleInteractiveChild(container, x - child.getX(), y - child.getY())) {
                return true;
            }
        }
        return false;
    }

    private java.awt.Shape outline() {
        final int right = getWidth() - 1;
        final int bottom = getHeight() - 1;
        final int radius = CARD_CORNER_ARC / 2;
        final boolean completion = completionDepth > FLUSH;
        if (!completion && (accessTab == null || accessTab.getWidth() <= 0)) {
            return new java.awt.geom.RoundRectangle2D.Double(0, 0, right, bottom, CARD_CORNER_ARC, CARD_CORNER_ARC);
        }
        final int base = completion ? completionDepth : tabDepth();
        final int end = completion
                ? right - completionStart - TAB_SLOPE
                : Math.min(right - radius - TAB_SLOPE, getInsets().left + accessTab.getWidth());
        final var path = new java.awt.geom.Path2D.Double();
        path.moveTo(0, TAB_RADIUS);
        path.quadTo(0, 0, TAB_RADIUS, 0);
        path.lineTo(end, 0);
        path.curveTo(end + TAB_SLOPE, 0, end, base, end + TAB_SLOPE, base);
        path.lineTo(right - radius, base);
        path.quadTo(right, base, right, base + radius);
        path.lineTo(right, bottom - radius);
        path.quadTo(right, bottom, right - radius, bottom);
        path.lineTo(radius, bottom);
        path.quadTo(0, bottom, 0, bottom - radius);
        path.closePath();
        if (completion)
            path.transform(new java.awt.geom.AffineTransform(REVERSE, FLUSH, FLUSH, REVERSE, right, bottom));
        return path;
    }

    /**
     * Animates the composer focus ring to match prompt input focus state.
     *
     * @param focused {@code true} when the prompt area holds focus
     */
    public void setInputFocused(final boolean focused) {
        if (inputFocused == focused) return;
        inputFocused = focused;
        final double target = focused ? 1.0 : 0.0;
        if (AcpMotion.isReduceMotion()) {
            focusTrack.snapTo(target);
            repaint();
        } else {
            focusTrack.animateTo(target, AcpMotion.FOCUS_RING_MS, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
        }
    }

    /** Stops the active focus-ring animation track. */
    public void stopAnimations() {
        focusTrack.stop();
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(AcpChatTheme.composerSurface());
            final java.awt.Shape outline = outline();
            g.fill(outline);
            final double focusProgress = focusTrack.isRunning() ? focusTrack.value() : (inputFocused ? 1.0 : 0.0);
            g.setColor(AcpMotion.blendColor(AcpChatTheme.inputOutline(), AcpChatTheme.highlight(), focusProgress));
            g.draw(outline);
        } finally {
            g.dispose();
        }
        super.paintComponent(graphics);
    }

    /**
     * Builds the circular submit or stop icon rendered inside the composer action button.
     *
     * @param stop {@code true} for the stop glyph, {@code false} for the send glyph
     * @return themed submit icon
     */
    public static Icon submitIcon(final boolean stop) {
        return new Icon() {
            @Override
            public int getIconWidth() {
                return SUBMIT_ICON_SIZE;
            }

            @Override
            public int getIconHeight() {
                return SUBMIT_ICON_SIZE;
            }

            @Override
            public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
                final Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(
                            !component.isEnabled()
                                    ? AcpChatTheme.surface()
                                    : stop ? AcpChatTheme.error() : AcpChatTheme.foreground());
                    g.fillOval(1, 1, SUBMIT_DISC_DIAMETER, SUBMIT_DISC_DIAMETER);
                    g.setColor(!component.isEnabled() ? AcpChatTheme.muted() : AcpChatTheme.inputBackground());
                    final javax.swing.JLabel glyph = new javax.swing.JLabel();
                    glyph.setForeground(g.getColor());
                    AcpIcons.icon(stop ? AcpIcons.Kind.STOP : AcpIcons.Kind.SEND)
                            .paintIcon(glyph, g, SUBMIT_GLYPH_OFFSET, SUBMIT_GLYPH_OFFSET);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    /** Flow layout that wraps child components onto multiple rows within container width. */
    public static final class WrapLayout extends FlowLayout {
        /** Creates a baseline-aligned left-flowing wrapping layout. */
        public WrapLayout() {
            super(FlowLayout.LEFT, 4, 2);
            setAlignOnBaseline(true);
        }

        @Override
        public Dimension preferredLayoutSize(final Container target) {
            synchronized (target.getTreeLock()) {
                final Insets insets = target.getInsets();
                final int available = target.getWidth() > 0
                        ? target.getWidth() - insets.left - insets.right - 2 * getHgap()
                        : Integer.MAX_VALUE;
                int width = 0, height = 0, rowWidth = 0, rowHeight = 0;
                for (Component child : target.getComponents()) {
                    if (!child.isVisible()) continue;
                    final Dimension size = child.getPreferredSize();
                    final int gap = rowWidth == 0 ? 0 : getHgap();
                    if (rowWidth > 0 && rowWidth + gap + size.width > available) {
                        width = Math.max(width, rowWidth);
                        height += rowHeight + getVgap();
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    rowWidth += (rowWidth == 0 ? 0 : getHgap()) + size.width;
                    rowHeight = Math.max(rowHeight, size.height);
                }
                return new Dimension(
                        Math.max(width, rowWidth) + insets.left + insets.right + 2 * getHgap(),
                        height + rowHeight + insets.top + insets.bottom + 2 * getVgap());
            }
        }
    }

    /** Multi-line prompt text area that paints muted placeholder text when empty. */
    public static final class PromptArea extends JTextArea {
        /** Creates a prompt area with default row and column sizing. */
        public PromptArea() {
            super(3, 50);
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (getDocument().getLength() != 0) return;
            final Object placeholder = getClientProperty(PLACEHOLDER_PROPERTY);
            if (!(placeholder instanceof String text)) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setFont(getFont());
                g.setColor(AcpChatTheme.muted());
                final Insets insets = getInsets();
                final var metrics = g.getFontMetrics();
                final int width = getWidth() - insets.left - insets.right;
                if (width <= 0) return;
                final StringBuilder line = new StringBuilder();
                int lineWidth = 0;
                int y = insets.top + metrics.getAscent();
                for (int point : text.codePoints().toArray()) {
                    if (point == '\n') {
                        g.drawString(line.toString(), insets.left, y);
                        y += metrics.getHeight();
                        line.setLength(0);
                        lineWidth = 0;
                        continue;
                    }
                    final int charWidth = metrics.charWidth(point);
                    if (line.length() > 0 && lineWidth + charWidth > width) {
                        g.drawString(line.toString(), insets.left, y);
                        y += metrics.getHeight();
                        line.setLength(0);
                        lineWidth = 0;
                    }
                    line.appendCodePoint(point);
                    lineWidth += charWidth;
                }
                if (line.length() > 0) {
                    g.drawString(line.toString(), insets.left, y);
                }
            } finally {
                g.dispose();
            }
        }
    }

    /** Single-line filter field that paints muted placeholder text when empty. */
    public static final class PromptSearchField extends JTextField {
        private final transient String placeholder;

        /**
         * Creates a single-line search field with muted placeholder text.
         *
         * @param placeholder placeholder text shown when empty
         */
        public PromptSearchField(final String placeholder) {
            this.placeholder = placeholder == null ? "" : placeholder;
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            if (getDocument().getLength() != 0 || placeholder.isEmpty()) return;
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(getFont());
                g.setColor(AcpChatTheme.muted());
                final Insets insets = getInsets();
                final var metrics = g.getFontMetrics();
                final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
                g.drawString(placeholder, insets.left, y);
            } finally {
                g.dispose();
            }
        }
    }

    /** Paints disabled labels from the active palette even under the host's native Swing UI. */
    public static final class OptionButton extends JButton {
        /**
         * Creates a compact option button with rollover painting enabled.
         *
         * @param text button label text
         */
        public OptionButton(final String text) {
            super(text);
            setRolloverEnabled(true);
        }

        @Override
        public Dimension getPreferredSize() {
            final Dimension preferred = super.getPreferredSize();
            if (!showsCaret()) return preferred;
            return new Dimension(preferred.width + CARET_RESERVED_WIDTH, preferred.height);
        }

        private boolean showsCaret() {
            return Boolean.TRUE.equals(getClientProperty(CARET_PROPERTY));
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                final boolean active = Boolean.TRUE.equals(getClientProperty(ACTIVE_MODE_PROPERTY));
                final boolean deferPill = Boolean.TRUE.equals(getClientProperty(SHARED_PILL_HOST_PROPERTY));
                if (active && !deferPill) {
                    final java.awt.Color accent = AcpChatTheme.accent();
                    g.setColor(new java.awt.Color(
                            accent.getRed(), accent.getGreen(), accent.getBlue(), ACTIVE_FILL_ALPHA));
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), OPTION_CORNER_ARC, OPTION_CORNER_ARC);
                    g.setColor(accent);
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, OPTION_CORNER_ARC, OPTION_CORNER_ARC);
                } else if (isEnabled() && (getModel().isRollover() || getModel().isPressed())) {
                    g.setColor(AcpChatTheme.surface());
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), OPTION_CORNER_ARC, OPTION_CORNER_ARC);
                }
                if (hasFocus()) {
                    g.setColor(AcpChatTheme.accent());
                    g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, OPTION_CORNER_ARC, OPTION_CORNER_ARC);
                }
                g.setFont(getFont());
                final Insets insets = getInsets();
                final boolean caret = showsCaret();
                final java.awt.Rectangle view = new java.awt.Rectangle(
                        insets.left,
                        insets.top,
                        getWidth() - insets.left - insets.right - (caret ? CARET_RESERVED_WIDTH : 0),
                        getHeight() - insets.top - insets.bottom);
                final java.awt.Rectangle iconBounds = new java.awt.Rectangle(), textBounds = new java.awt.Rectangle();
                final String text = SwingUtilities.layoutCompoundLabel(
                        this,
                        g.getFontMetrics(),
                        getText(),
                        getIcon(),
                        getVerticalAlignment(),
                        getHorizontalAlignment(),
                        getVerticalTextPosition(),
                        getHorizontalTextPosition(),
                        view,
                        iconBounds,
                        textBounds,
                        getIconTextGap());
                if (getIcon() != null) getIcon().paintIcon(this, g, iconBounds.x, iconBounds.y);
                g.setColor(isEnabled() ? getForeground() : AcpChatTheme.muted());
                javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(
                        g,
                        text,
                        getDisplayedMnemonicIndex(),
                        textBounds.x,
                        textBounds.y + g.getFontMetrics().getAscent());
                if (caret) paintCaret(g, textBounds);
            } finally {
                g.dispose();
            }
        }

        private void paintCaret(final Graphics2D graphics, final java.awt.Rectangle textBounds) {
            final int x = getWidth() - getInsets().right - CARET_WIDTH;
            final int y = textBounds.y + (textBounds.height - CARET_HEIGHT) / 2;
            graphics.setColor(isEnabled() ? AcpChatTheme.muted() : AcpChatTheme.border());
            graphics.fillPolygon(
                    new int[] {x, x + CARET_WIDTH, x + CARET_WIDTH / 2}, new int[] {y, y, y + CARET_HEIGHT}, 3);
        }
    }
}
