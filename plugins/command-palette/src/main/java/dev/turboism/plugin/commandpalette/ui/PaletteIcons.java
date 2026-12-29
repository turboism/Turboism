package dev.turboism.plugin.commandpalette.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.Icon;

/** Crisp vector icons used by {@link CommandPaletteDialog}. */
final class PaletteIcons {

    private PaletteIcons() {}

    static Icon pin(final Color color) {
        return new PinIcon(color);
    }

    static Icon search(final Color color) {
        return new SearchIcon(color);
    }

    static Icon warning(final Color color) {
        return new WarningIcon(color);
    }

    /** Crisp 12x12 vector pin icon for pinned command rows. */
    private static final class PinIcon implements Icon {
        private final Color color;

        PinIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Pin head
                g2.fillRoundRect(x + 3, y + 1, 6, 3, 2, 2);
                // Pin collar
                g2.fillRect(x + 4, y + 4, 4, 2);
                g2.drawLine(x + 2, y + 6, x + 10, y + 6);
                // Pin needle
                g2.drawLine(x + 6, y + 6, x + 6, y + 11);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 12;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }

    /** Crisp 14x14 vector magnifying glass icon (avoids platform emoji font inconsistencies). */
    private static final class SearchIcon implements Icon {
        private final Color color;

        SearchIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawOval(x + 1, y + 1, 8, 8);
                g2.drawLine(x + 8, y + 8, x + 12, y + 12);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }

    /** Crisp 14x14 vector warning triangle icon for the inline error banner. */
    private static final class WarningIcon implements Icon {
        private final Color color;

        WarningIcon(final Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                final int[] xs = {x + 7, x + 13, x + 1};
                final int[] ys = {y + 1, y + 12, y + 12};
                g2.drawPolygon(xs, ys, 3);
                g2.drawLine(x + 7, y + 5, x + 7, y + 8);
                g2.fillOval(x + 6, y + 9, 2, 2);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }
}
