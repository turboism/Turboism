package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.CubicCurve2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.util.Objects;
import javax.swing.JComponent;

/**
 * Static Java2D vector thumbnail rendering an {@link AnimationEasingPreset}'s normalized
 * cubic-Bezier curve {@code (0,0) -> (x1,y1) -> (x2,y2) -> (1,1)}.
 */
public final class EasingCurveThumbnail extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final int PADDING = 8;
    private static final float CURVE_STROKE = 2.0f;
    private static final float HANDLE_STROKE = 1.0f;
    private static final double DOT_RADIUS = 2.5;

    private final transient AnimationEasingPreset preset;
    private transient boolean selected;

    /**
     * Creates a static cubic-Bezier thumbnail for {@code preset}.
     *
     * @param preset easing preset to render
     */
    public EasingCurveThumbnail(final AnimationEasingPreset preset) {
        this.preset = Objects.requireNonNull(preset, "preset");
        setPreferredSize(new Dimension(92, 56));
        setMinimumSize(new Dimension(72, 48));
        setOpaque(false);
    }

    /**
     * Returns the preset rendered by this thumbnail.
     *
     * @return the easing preset
     */
    public AnimationEasingPreset preset() {
        return preset;
    }

    /**
     * Updates the selected visual state of this thumbnail.
     *
     * @param selected {@code true} when this preset is currently selected
     */
    public void setSelected(final boolean selected) {
        if (this.selected != selected) {
            this.selected = selected;
            repaint();
        }
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        super.paintComponent(graphics);
        final Graphics2D g2 = (Graphics2D) graphics.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            final int w = getWidth();
            final int h = getHeight();
            final double left = PADDING;
            final double right = Math.max(left + 1, w - PADDING);
            final double top = PADDING;
            final double bottom = Math.max(top + 1, h - PADDING);
            final double spanX = right - left;
            final double spanY = bottom - top;

            // Subtle canvas background & border
            g2.setColor(TurboismThemeTokens.surfaceSubtleBackground());
            g2.fillRoundRect(1, 1, Math.max(0, w - 2), Math.max(0, h - 2), 6, 6);
            g2.setColor(selected ? TurboismThemeTokens.primaryActionBackground() : TurboismThemeTokens.borderColor());
            g2.drawRoundRect(1, 1, Math.max(0, w - 3), Math.max(0, h - 3), 6, 6);

            // Linear reference diagonal
            final Color muted = TurboismThemeTokens.textMuted();
            g2.setColor(new Color(muted.getRed(), muted.getGreen(), muted.getBlue(), 75));
            g2.setStroke(new BasicStroke(
                    1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10.0f, new float[] {3.0f, 3.0f}, 0.0f));
            g2.draw(new Line2D.Double(left, bottom, right, top));

            // Control point coordinates (clamped softly into thumbnail area)
            final double cx1 = left + preset.x1() * spanX;
            final double cy1 = bottom - clampNormalizedY(preset.y1()) * spanY;
            final double cx2 = left + preset.x2() * spanX;
            final double cy2 = bottom - clampNormalizedY(preset.y2()) * spanY;

            // Handle stems
            g2.setColor(new Color(muted.getRed(), muted.getGreen(), muted.getBlue(), 145));
            g2.setStroke(new BasicStroke(HANDLE_STROKE));
            g2.draw(new Line2D.Double(left, bottom, cx1, cy1));
            g2.draw(new Line2D.Double(right, top, cx2, cy2));

            // Main cubic Bezier curve
            final Color curveColor =
                    selected ? TurboismThemeTokens.primaryActionBackground() : TurboismThemeTokens.linkForeground();
            g2.setColor(curveColor);
            g2.setStroke(new BasicStroke(CURVE_STROKE, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(new CubicCurve2D.Double(left, bottom, cx1, cy1, cx2, cy2, right, top));

            // Control point dots
            g2.fill(new Ellipse2D.Double(cx1 - DOT_RADIUS, cy1 - DOT_RADIUS, DOT_RADIUS * 2, DOT_RADIUS * 2));
            g2.fill(new Ellipse2D.Double(cx2 - DOT_RADIUS, cy2 - DOT_RADIUS, DOT_RADIUS * 2, DOT_RADIUS * 2));
        } finally {
            g2.dispose();
        }
    }

    private static double clampNormalizedY(final double y) {
        return Math.max(-0.15, Math.min(1.15, y));
    }
}
