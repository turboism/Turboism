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
    private static final double LUCIDE_VIEWBOX = 24.0;

    private static final Map<Kind, Icon> ICONS = loadIcons(DEFAULT_ICON_SIZE);
    private static final Map<Kind, Icon> TOOLBAR_ICONS = loadIcons(MODE_ICON_SIZE);
    private static final Map<Kind, Icon> COMPACT_ICONS = loadIcons(COMPACT_ICON_SIZE);

    private AcpIcons() {}

    /** Paints Lucide refresh-cw geometry scaled cleanly to the 16px toolbar icon box. */
    static Icon reload() {
        return new Icon() {
            private static final double ARC_ORIGIN = 3.0;
            private static final double ARC_DIAMETER = 18.0;
            private static final double TOP_ARC_START = 26.0;
            private static final double BOTTOM_ARC_START = 206.0;
            private static final double ARC_EXTENT = 154.0;
            private static final double TOP_HEAD_X = 21.0;
            private static final double TOP_HEAD_Y = 8.0;
            private static final double TOP_HEAD_TOP = 3.0;
            private static final double TOP_HEAD_LEFT = 16.0;
            private static final double BOTTOM_HEAD_X = 3.0;
            private static final double BOTTOM_HEAD_Y = 16.0;
            private static final double BOTTOM_HEAD_BOTTOM = 21.0;
            private static final double BOTTOM_HEAD_RIGHT = 8.0;
            private static final float STROKE = 2.0F;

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
                    final double scale = MODE_ICON_SIZE / LUCIDE_VIEWBOX;
                    g.scale(scale, scale);
                    g.setColor(owner.isEnabled() ? AcpChatTheme.foreground() : AcpChatTheme.muted());
                    g.setRenderingHint(
                            java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(
                            java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new java.awt.BasicStroke(
                            STROKE, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                    g.draw(new java.awt.geom.Arc2D.Double(
                            ARC_ORIGIN,
                            ARC_ORIGIN,
                            ARC_DIAMETER,
                            ARC_DIAMETER,
                            TOP_ARC_START,
                            ARC_EXTENT,
                            java.awt.geom.Arc2D.OPEN));
                    g.draw(new java.awt.geom.Arc2D.Double(
                            ARC_ORIGIN,
                            ARC_ORIGIN,
                            ARC_DIAMETER,
                            ARC_DIAMETER,
                            BOTTOM_ARC_START,
                            ARC_EXTENT,
                            java.awt.geom.Arc2D.OPEN));
                    final var topHead = new java.awt.geom.Path2D.Double();
                    topHead.moveTo(TOP_HEAD_X, TOP_HEAD_TOP);
                    topHead.lineTo(TOP_HEAD_X, TOP_HEAD_Y);
                    topHead.lineTo(TOP_HEAD_LEFT, TOP_HEAD_Y);
                    g.draw(topHead);
                    final var bottomHead = new java.awt.geom.Path2D.Double();
                    bottomHead.moveTo(BOTTOM_HEAD_X, BOTTOM_HEAD_BOTTOM);
                    bottomHead.lineTo(BOTTOM_HEAD_X, BOTTOM_HEAD_Y);
                    bottomHead.lineTo(BOTTOM_HEAD_RIGHT, BOTTOM_HEAD_Y);
                    g.draw(bottomHead);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    static Icon icon(final Kind kind) {
        return ICONS.get(kind);
    }

    /** Returns a 16px themed Lucide glyph for sidebar and title-bar icon buttons. */
    static Icon toolbarIcon(final Kind kind) {
        return TOOLBAR_ICONS.get(kind);
    }

    /** Returns a compact 14px themed glyph for composer pills and inline selectors. */
    static Icon compactIcon(final Kind kind) {
        return COMPACT_ICONS.get(kind);
    }

    private static Map<Kind, Icon> loadIcons(final int defaultSize) {
        final Map<Kind, Icon> result = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            final int size = defaultSize == COMPACT_ICON_SIZE || defaultSize == MODE_ICON_SIZE
                    ? defaultSize
                    : (kind == Kind.FAST || kind == Kind.PLAN ? MODE_ICON_SIZE : defaultSize);
            result.put(kind, AcpThemedIcon.load("/icons/lucide/" + kind.asset + ".png", size));
        }
        return Map.copyOf(result);
    }
}
