package dev.turboism.plugin.acp.ui.theme;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumMap;
import java.util.Map;
import javax.swing.Icon;

/** Functional UI glyphs share Lucide v0.468.0 geometry and theme tinting. */
public final class AcpIcons {
    /** Named Lucide glyph assets bundled with the ACP plugin. */
    public enum Kind {
        /** Generic agent terminal icon. */
        AGENT("square-terminal"),
        /** Fast mode bolt icon. */
        FAST("zap"),
        /** Plan mode checklist icon. */
        PLAN("list-checks"),
        /** Settings gear icon. */
        SETTINGS("settings"),
        /** Attachment plus icon. */
        ATTACH("plus"),
        /** Prompt send arrow icon. */
        SEND("arrow-up"),
        /** Active turn stop square icon. */
        STOP("square"),
        /** Generic document file icon. */
        FILE("file-text"),
        /** Dismiss or remove cross icon. */
        REMOVE("x");

        private final String asset;

        Kind(final String asset) {
            this.asset = asset;
        }
    }

    /** Visual state for a tool call row in the transcript. */
    public enum ToolStatus {
        /** Tool call succeeded. */
        COMPLETED,
        /** Tool call is currently executing. */
        RUNNING,
        /** Tool call failed with an error. */
        FAILED,
        /** Tool call is waiting for approval or dispatch. */
        PENDING
    }

    private static final int COMPACT_ICON_SIZE = 14;
    private static final int MODE_ICON_SIZE = 16;
    private static final int DEFAULT_ICON_SIZE = 20;
    private static final double LUCIDE_VIEWBOX = 24.0;

    private static final Map<Kind, Icon> ICONS = loadIcons(DEFAULT_ICON_SIZE);
    private static final Map<Kind, Icon> TOOLBAR_ICONS = loadIcons(MODE_ICON_SIZE);
    private static final Map<Kind, Icon> COMPACT_ICONS = loadIcons(COMPACT_ICON_SIZE);

    private AcpIcons() {}

    /**
     * Returns a status icon for a tool call row, painted programmatically in the 16x16 card
     * viewBox and tinted by the provided color.
     *
     * @param status tool execution status
     * @param color glyph tint color
     * @param size square icon dimension in pixels
     * @return tinted tool status icon
     */
    public static Icon toolStatusIcon(final ToolStatus status, final Color color, final int size) {
        return toolStatusIcon(status, color, size, 0.0);
    }

    /**
     * Returns a status icon for a tool call row with an optional animated loader phase.
     *
     * @param status tool execution status
     * @param color glyph tint color
     * @param size square icon dimension in pixels
     * @param phase normalized rotation phase in {@code [0, 1)} for running indicators
     * @return tinted tool status icon
     */
    public static Icon toolStatusIcon(final ToolStatus status, final Color color, final int size, final double phase) {
        return new Icon() {
            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }

            @Override
            public void paintIcon(
                    final java.awt.Component owner, final java.awt.Graphics graphics, final int x, final int y) {
                final Graphics2D g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    final double scale = size / CARD_VIEWBOX;
                    g.scale(scale, scale);
                    g.setColor(color);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(CARD_STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    switch (status) {
                        case COMPLETED -> paintCheckCircle(g);
                        case RUNNING -> paintLoaderCircle(g, phase);
                        case FAILED -> paintAlertCircle(g);
                        case PENDING -> paintLock(g);
                    }
                } finally {
                    g.dispose();
                }
            }
        };
    }

    /**
     * Status glyphs use the 16x16 viewBox of the transcript card reference (stroke 1.4, round
     * caps), scaled to the requested pixel size.
     */
    private static final double CARD_VIEWBOX = 16.0;

    private static final float CARD_STROKE = 1.4F;

    /** Plain thin check mark. */
    private static void paintCheckCircle(final Graphics2D g) {
        final Path2D.Double check = new Path2D.Double();
        check.moveTo(3.2, 8.4);
        check.lineTo(6.2, 11.4);
        check.lineTo(12.8, 4.4);
        g.draw(check);
    }

    /** Partial arc; the start angle follows {@code phase} so the ring appears to rotate. */
    private static void paintLoaderCircle(final Graphics2D g, final double phase) {
        final double rotation = 360.0 * (phase - Math.floor(phase));
        g.draw(new Arc2D.Double(2.2, 2.2, 11.6, 11.6, 40.0 + rotation, 280.0, Arc2D.OPEN));
    }

    /** Plain crossed X mark, mirroring the check glyph's weight. */
    private static void paintAlertCircle(final Graphics2D g) {
        g.draw(new java.awt.geom.Line2D.Double(4.0, 4.0, 12.0, 12.0));
        g.draw(new java.awt.geom.Line2D.Double(12.0, 4.0, 4.0, 12.0));
    }

    /** Rounded rect body with a shackle arc on top. */
    private static void paintLock(final Graphics2D g) {
        g.draw(new RoundRectangle2D.Double(3.2, 7.0, 9.6, 6.0, 2.0, 2.0));
        final Path2D.Double shackle = new Path2D.Double();
        shackle.moveTo(5.2, 7.0);
        shackle.lineTo(5.2, 5.2);
        shackle.append(new Arc2D.Double(5.2, 2.4, 5.6, 5.6, 0.0, 180.0, Arc2D.OPEN), false);
        shackle.lineTo(10.8, 7.0);
        g.draw(shackle);
    }

    /**
     * Paints Lucide refresh-cw geometry scaled cleanly to the 16px toolbar icon box.
     *
     * @return reload toolbar icon
     */
    public static Icon reload() {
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

    /**
     * Paints Lucide download/export geometry scaled cleanly to the 16px toolbar icon box.
     *
     * @return export toolbar icon
     */
    public static Icon export() {
        return new Icon() {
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
                final var g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    final double scale = MODE_ICON_SIZE / LUCIDE_VIEWBOX;
                    g.scale(scale, scale);
                    g.setColor(owner.isEnabled() ? AcpChatTheme.foreground() : AcpChatTheme.muted());
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    final var tray = new Path2D.Double();
                    tray.moveTo(21.0, 15.0);
                    tray.lineTo(21.0, 19.0);
                    tray.quadTo(21.0, 21.0, 19.0, 21.0);
                    tray.lineTo(5.0, 21.0);
                    tray.quadTo(3.0, 21.0, 3.0, 19.0);
                    tray.lineTo(3.0, 15.0);
                    g.draw(tray);
                    final var arrow = new Path2D.Double();
                    arrow.moveTo(7.0, 10.0);
                    arrow.lineTo(12.0, 15.0);
                    arrow.lineTo(17.0, 10.0);
                    g.draw(arrow);
                    g.draw(new java.awt.geom.Line2D.Double(12.0, 15.0, 12.0, 3.0));
                } finally {
                    g.dispose();
                }
            }
        };
    }

    /**
     * Paints a compact 12px pin glyph tinted with the supplied color for pinned sidebar rows.
     *
     * @param color pin glyph tint color
     * @return tinted pin icon
     */
    public static Icon pin(final Color color) {
        return new Icon() {
            private static final int SIZE = 12;
            private static final float STROKE = 1.9F;

            @Override
            public int getIconWidth() {
                return SIZE;
            }

            @Override
            public int getIconHeight() {
                return SIZE;
            }

            @Override
            public void paintIcon(
                    final java.awt.Component owner, final java.awt.Graphics graphics, final int x, final int y) {
                final var g = (Graphics2D) graphics.create();
                try {
                    g.translate(x, y);
                    final double scale = SIZE / LUCIDE_VIEWBOX;
                    g.scale(scale, scale);
                    g.setColor(color);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setStroke(new BasicStroke(STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    final var head = new Path2D.Double();
                    head.moveTo(12.0, 17.0);
                    head.lineTo(12.0, 22.0);
                    g.draw(head);
                    final var body = new Path2D.Double();
                    body.moveTo(5.0, 17.0);
                    body.lineTo(19.0, 17.0);
                    body.lineTo(17.0, 12.0);
                    body.lineTo(17.0, 6.0);
                    body.lineTo(19.0, 4.0);
                    body.lineTo(5.0, 4.0);
                    body.lineTo(7.0, 6.0);
                    body.lineTo(7.0, 12.0);
                    body.closePath();
                    g.draw(body);
                } finally {
                    g.dispose();
                }
            }
        };
    }

    /**
     * Returns the default-sized themed icon for a Lucide glyph kind.
     *
     * @param kind glyph kind
     * @return themed icon
     */
    public static Icon icon(final Kind kind) {
        return ICONS.get(kind);
    }

    /**
     * Returns a 16px themed Lucide glyph for sidebar and title-bar icon buttons.
     *
     * @param kind glyph kind
     * @return toolbar-sized themed icon
     */
    public static Icon toolbarIcon(final Kind kind) {
        return TOOLBAR_ICONS.get(kind);
    }

    /**
     * Returns a compact 14px themed glyph for composer pills and inline selectors.
     *
     * @param kind glyph kind
     * @return compact themed icon
     */
    public static Icon compactIcon(final Kind kind) {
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
