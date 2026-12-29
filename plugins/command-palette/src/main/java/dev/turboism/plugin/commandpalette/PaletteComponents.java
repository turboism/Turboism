package dev.turboism.plugin.commandpalette;

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Insets;
import java.util.function.Supplier;
import javax.swing.DefaultListSelectionModel;
import javax.swing.JTextField;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;

/**
 * Package-private UI helpers and HTML highlight markup utilities for {@link CommandPaletteDialog}.
 */
final class PaletteComponents {

    private PaletteComponents() {}

    /** Prevents mouse presses or programmatic selection intervals from landing on section headers. */
    static final class SelectableRowSelectionModel extends DefaultListSelectionModel {

        private final ListModel<PaletteRow> model;

        SelectableRowSelectionModel(final ListModel<PaletteRow> model) {
            this.model = model;
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        }

        @Override
        public void setSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.setSelectionInterval(index0, index1);
        }

        @Override
        public void addSelectionInterval(final int index0, final int index1) {
            if (index1 >= 0
                    && index1 < model.getSize()
                    && !model.getElementAt(index1).isSelectable()) {
                return;
            }
            super.addSelectionInterval(index0, index1);
        }
    }

    /**
     * Input field painting two kinds of gray hint text after the user text: the
     * localized placeholder while the field is empty, and the remaining completion
     * suffix of the top match while a completion exists (accepted with {@code Tab}).
     */
    static final class HintField extends JTextField {

        private final Supplier<String> hintText;
        private String ghost;

        HintField(final Supplier<String> hintText) {
            this.hintText = hintText;
        }

        void setGhost(final String value) {
            ghost = value;
            repaint();
        }

        String ghost() {
            return ghost;
        }

        @Override
        protected void paintComponent(final Graphics graphics) {
            super.paintComponent(graphics);
            final String text = getText();
            final String hint;
            if (text.isEmpty()) {
                hint = hintText.get();
            } else if (ghost != null) {
                hint = ghost;
            } else {
                return;
            }
            final FontMetrics metrics = graphics.getFontMetrics(getFont());
            final Insets insets = getInsets();
            final int x = insets.left + metrics.stringWidth(text) + (text.isEmpty() ? 0 : 2);
            final int y = (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            final Color listBg = uiColor("List.background", Color.WHITE);
            final Color listFg = uiColor("List.foreground", Color.BLACK);
            graphics.setColor(PaletteColors.secondaryForeground(listBg, listFg, false));
            graphics.setFont(getFont());
            graphics.drawString(hint, x, y);
        }
    }

    /**
     * Wraps matched characters in a bold, contrast-verified font tag. Normal text carries
     * no color tag so it keeps the label foreground.
     */
    static String markup(final String text, final int[] hits, final String highlightHex) {
        if (hits.length == 0) {
            return "<html>" + escape(text) + "</html>";
        }
        final boolean[] marked = new boolean[text.length()];
        for (final int hit : hits) {
            if (hit >= 0 && hit < marked.length) {
                marked[hit] = true;
            }
        }
        final StringBuilder html = new StringBuilder("<html>");
        boolean open = false;
        for (int index = 0; index < text.length(); index++) {
            if (marked[index] && !open) {
                html.append("<b><font color='").append(highlightHex).append("'>");
                open = true;
            } else if (!marked[index] && open) {
                html.append("</font></b>");
                open = false;
            }
            html.append(escape(text.charAt(index)));
        }
        if (open) {
            html.append("</font></b>");
        }
        return html.append("</html>").toString();
    }

    private static String escape(final String text) {
        final StringBuilder out = new StringBuilder(text.length() + 8);
        for (int index = 0; index < text.length(); index++) {
            out.append(escape(text.charAt(index)));
        }
        return out.toString();
    }

    private static String escape(final char character) {
        return switch (character) {
            case '&' -> "&amp;";
            case '<' -> "&lt;";
            case '>' -> "&gt;";
            default -> String.valueOf(character);
        };
    }

    private static Color uiColor(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value != null ? value : fallback;
    }
}
