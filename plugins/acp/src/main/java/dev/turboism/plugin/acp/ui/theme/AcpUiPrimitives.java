package dev.turboism.plugin.acp.ui.theme;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JViewport;

/** Shared stateless Swing layout and text primitives for ACP UI sub-packages. */
public final class AcpUiPrimitives {

    private static final int CONVERSATION_ARC = 40;
    private static final Pattern GRAPHEME = Pattern.compile("\\X");

    private AcpUiPrimitives() {}

    /** Rounded paper-surface container shared by chat panels and command popups. */
    public static final class PaperPanel extends JPanel {
        /**
         * Creates a rounded paper-surface panel with the given layout.
         *
         * @param layout border layout manager
         */
        public PaperPanel(final BorderLayout layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        public boolean isOptimizedDrawingEnabled() {
            return false;
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(AcpChatTheme.paper());
                g.fillRoundRect(0, 0, getWidth(), getHeight(), CONVERSATION_ARC, CONVERSATION_ARC);
            } finally {
                g.dispose();
            }
        }
    }

    /**
     * Applies compact flat button styling and disables Swing HTML rendering.
     *
     * @param button target button
     */
    public static void configureCompactButton(final JButton button) {
        button.setFont(button.getFont().deriveFont(Font.PLAIN));
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
        button.putClientProperty("html.disable", true);
    }

    /**
     * Recursively tints opaque Swing container backgrounds in a subtree.
     *
     * @param component root component to tint
     * @param color background color to apply
     */
    public static void tintPanels(final Component component, final Color color) {
        if (component instanceof JPanel
                || component instanceof JScrollPane
                || component instanceof JViewport
                || component instanceof JSplitPane) {
            if (component.isOpaque()) component.setBackground(color);
            for (Component child : ((Container) component).getComponents()) tintPanels(child, color);
        }
    }

    /**
     * Expands a component's current size to satisfy a minimum dimension.
     *
     * @param component target component
     * @param minimum minimum required dimensions
     */
    public static void ensureMinimumSize(final Component component, final Dimension minimum) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(minimum, "minimum");
        component.setSize(
                Math.max(component.getWidth(), minimum.width), Math.max(component.getHeight(), minimum.height));
    }

    /**
     * Rounds a requested prefix length up to the next extended grapheme cluster boundary.
     *
     * @param text source character sequence
     * @param requested desired prefix length in UTF-16 code units
     * @return grapheme-safe prefix length
     */
    public static int safePrefixLength(final CharSequence text, final int requested) {
        if (requested <= 0 || text.length() == 0) return 0;
        if (requested >= text.length()) return text.length();
        final Matcher graphemes = GRAPHEME.matcher(text);
        while (graphemes.find()) {
            if (graphemes.end() >= requested) return graphemes.end();
        }
        return text.length();
    }
}
