package dev.turboism.plugin.acp.ui.composer;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.util.Objects;
import javax.swing.JLabel;

/** Event-driven static status indicator that distinguishes idle and active task states without timers. */
public final class AcpStatusDotLabel extends JLabel {
    private static final int DOT_DIAMETER = 8;
    private static final double ACTIVE_CORE_DIAMETER = 6.0;
    private static final double ACTIVE_RING_DIAMETER = 10.0;
    private static final float ACTIVE_RING_STROKE = 1.25F;
    private static final float ACTIVE_RING_ALPHA = 0.45F;
    private static final String DOT_GLYPH = "●";

    private transient Color targetColor;
    private transient boolean pulsing;

    /** Creates an idle status dot label preserving its custom foreground tint. */
    public AcpStatusDotLabel() {
        super(DOT_GLYPH);
        putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
    }

    @Override
    public void setForeground(final Color color) {
        final Color current = targetColor != null ? targetColor : getForeground();
        if (Objects.equals(current, color)) {
            return;
        }
        targetColor = color;
        super.setForeground(color);
        if (isShowing()) {
            repaint();
        }
    }

    /**
     * Sets whether the indicator displays the active task ring.
     *
     * @param active {@code true} to display the active task ring
     */
    public void setPulsing(final boolean active) {
        if (pulsing == active) return;
        pulsing = active;
        if (isShowing()) {
            repaint();
        }
    }

    @Override
    public void repaint(final long tm, final int x, final int y, final int width, final int height) {
        if (isShowing()) {
            super.repaint(tm, x, y, width, height);
        }
    }

    private Color displayedColor() {
        return targetColor != null ? targetColor : getForeground();
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final Color color = displayedColor();
        if (color == null) return;
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setColor(color);
            if (pulsing) {
                final double centerX = getWidth() / 2.0;
                final double centerY = getHeight() / 2.0;
                g.setComposite(AlphaComposite.SrcOver.derive(ACTIVE_RING_ALPHA));
                g.setStroke(new BasicStroke(ACTIVE_RING_STROKE));
                g.draw(new Ellipse2D.Double(
                        centerX - ACTIVE_RING_DIAMETER / 2.0,
                        centerY - ACTIVE_RING_DIAMETER / 2.0,
                        ACTIVE_RING_DIAMETER,
                        ACTIVE_RING_DIAMETER));
                g.setComposite(AlphaComposite.SrcOver);
                g.fill(new Ellipse2D.Double(
                        centerX - ACTIVE_CORE_DIAMETER / 2.0,
                        centerY - ACTIVE_CORE_DIAMETER / 2.0,
                        ACTIVE_CORE_DIAMETER,
                        ACTIVE_CORE_DIAMETER));
            } else {
                final int x = (getWidth() - DOT_DIAMETER) / 2;
                final int y = (getHeight() - DOT_DIAMETER) / 2;
                g.fillOval(x, y, DOT_DIAMETER, DOT_DIAMETER);
            }
        } finally {
            g.dispose();
        }
    }
}
