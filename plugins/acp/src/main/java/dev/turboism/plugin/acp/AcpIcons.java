package dev.turboism.plugin.acp;

import java.util.EnumMap;
import java.util.Map;
import javax.swing.Icon;

/** Functional UI glyphs share Lucide v0.468.0 geometry and theme tinting. */
final class AcpIcons {
    enum Kind {
        AGENT("square-terminal"),
        FAST("zap"),
        PLAN("list-checks"),
        SETTINGS("settings"),
        ATTACH("plus"),
        SEND("arrow-up"),
        STOP("square"),
        FILE("file-text"),
        REMOVE("x");

        private final String asset;

        Kind(final String asset) {
            this.asset = asset;
        }
    }

    private static final int COMPACT_ICON_SIZE = 14;
    private static final int MODE_ICON_SIZE = 16;
    private static final int DEFAULT_ICON_SIZE = 20;

    private static final Map<Kind, Icon> ICONS = loadIcons(DEFAULT_ICON_SIZE);
    private static final Map<Kind, Icon> COMPACT_ICONS = loadIcons(COMPACT_ICON_SIZE);

    private AcpIcons() {}

    static Icon reload() {
        return new Icon() {
            private static final int INSET = 2;
            private static final int DIAMETER = MODE_ICON_SIZE - INSET * 2;
            private static final int ARROW = 5;
            private static final int START = 60;
            private static final int SWEEP = 300;
            private static final float STROKE = 1.6f;

            @Override
            public int getIconWidth() {
                return MODE_ICON_SIZE;
            }

            @Override
            public int getIconHeight() {
                return MODE_ICON_SIZE;
            }

            @Override
            public void paintIcon(
                    final java.awt.Component owner, final java.awt.Graphics graphics, final int x, final int y) {
                final var g = (java.awt.Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    g.setColor(owner.isEnabled() ? AcpChatTheme.foreground() : AcpChatTheme.muted());
                    g.setRenderingHint(
                            java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setStroke(new java.awt.BasicStroke(STROKE));
                    g.drawArc(INSET, INSET, DIAMETER, DIAMETER, START, SWEEP);
                    final int edge = MODE_ICON_SIZE - INSET;
                    final int middle = MODE_ICON_SIZE / 2;
                    g.drawLine(edge, middle, edge - ARROW, middle);
                    g.drawLine(edge, middle, edge, middle - ARROW);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    static Icon icon(final Kind kind) {
        return ICONS.get(kind);
    }

    /** Returns a compact 14px themed glyph for composer pills and inline selectors. */
    static Icon compactIcon(final Kind kind) {
        return COMPACT_ICONS.get(kind);
    }

    private static Map<Kind, Icon> loadIcons(final int defaultSize) {
        final Map<Kind, Icon> result = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            final int size = defaultSize == COMPACT_ICON_SIZE
                    ? COMPACT_ICON_SIZE
                    : (kind == Kind.FAST || kind == Kind.PLAN ? MODE_ICON_SIZE : defaultSize);
            result.put(kind, AcpThemedIcon.load("/icons/lucide/" + kind.asset + ".png", size));
        }
        return Map.copyOf(result);
    }
}
