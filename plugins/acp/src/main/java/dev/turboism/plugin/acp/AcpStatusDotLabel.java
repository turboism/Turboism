package dev.turboism.plugin.acp;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JLabel;
import javax.swing.Timer;

/** Status indicator that smoothly blends semantic colors and breathes while a task runs. */
final class AcpStatusDotLabel extends JLabel {
    private static final int DOT_DIAMETER = 8;
    private static final double PULSE_MIN_ALPHA = 0.35;
    private static final double PULSE_MAX_ALPHA = 1.0;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double NANOS_PER_MILLIS = 1_000_000.0;
    private static final String DOT_GLYPH = "●";

    private final AcpMotion.Track colorTrack = new AcpMotion.Track(1.0);
    private final Timer pulseTimer;
    private Color previousColor;
    private Color targetColor;
    private long pulseStartNanos;
    private boolean pulsing;

    AcpStatusDotLabel() {
        super(DOT_GLYPH);
        putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
        // ast-grep-ignore: no-repeating-swing-timer (pulsing status dot animation timer)
        this.pulseTimer = new Timer(AcpMotion.FRAME_INTERVAL_MS, ignored -> repaint());
        this.pulseTimer.setCoalesce(true);
    }

    @Override
    public void setForeground(final Color color) {
        final Color current = targetColor != null ? displayedColor() : getForeground();
        super.setForeground(color);
        if (color == null) return;
        if (targetColor == null || targetColor.equals(color)) {
            previousColor = color;
            targetColor = color;
            return;
        }
        previousColor = current == null ? color : current;
        targetColor = color;
        if (AcpMotion.isReduceMotion()) {
            colorTrack.snapTo(1.0);
            repaint();
        } else {
            colorTrack.snapTo(0.0);
            colorTrack.animateTo(1.0, AcpMotion.STATUS_COLOR_MS, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
        }
    }

    void setPulsing(final boolean active) {
        if (pulsing == active) return;
        pulsing = active;
        if (active && !AcpMotion.isReduceMotion()) {
            pulseStartNanos = System.nanoTime();
            if (!pulseTimer.isRunning()) pulseTimer.start();
        } else {
            pulseTimer.stop();
            repaint();
        }
    }

    void stopAnimations() {
        colorTrack.stop();
        pulseTimer.stop();
    }

    private Color displayedColor() {
        if (previousColor == null || targetColor == null) return getForeground();
        return colorTrack.isRunning()
                ? AcpMotion.blendColor(previousColor, targetColor, colorTrack.value())
                : targetColor;
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final Color color = displayedColor();
        if (color == null) return;
        float alpha = 1.0F;
        if (pulsing && !AcpMotion.isReduceMotion()) {
            final double elapsedMs = (System.nanoTime() - pulseStartNanos) / NANOS_PER_MILLIS;
            final double wave = 0.5 + 0.5 * Math.cos(TWO_PI * elapsedMs / AcpMotion.PULSE_PERIOD_MS);
            alpha = (float) AcpMotion.lerp(PULSE_MIN_ALPHA, PULSE_MAX_ALPHA, wave);
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setComposite(AlphaComposite.SrcOver.derive(alpha));
            g.setColor(color);
            final int x = (getWidth() - DOT_DIAMETER) / 2;
            final int y = (getHeight() - DOT_DIAMETER) / 2;
            g.fillOval(x, y, DOT_DIAMETER, DOT_DIAMETER);
        } finally {
            g.dispose();
        }
    }
}
