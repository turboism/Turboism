package dev.turboism.plugin.acp.ui.transcript;

import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.Graphics;
import java.awt.Graphics2D;
import javax.swing.JTextPane;

/** Transcript pane that applies subtle opacity transitions inside the conversation split pane. */
public final class AcpAnimatedTranscriptPane extends JTextPane {
    private static final int SESSION_SLIDE_PX = 10;
    private final transient AcpMotion.Track paneFade = new AcpMotion.Track(1.0);
    private final transient AcpMotion.Track revealFade = new AcpMotion.Track(1.0);
    private transient int revealTopY;
    private transient int revealHeight;

    /** Starts a short opacity transition for the entire transcript pane. */
    public void triggerPaneFade() {
        if (!isShowing()) return;
        final int durationMs = AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.PANE_FADE_MS;
        paneFade.snapTo(0.0);
        paneFade.animateTo(1.0, durationMs, AcpMotion.EASE_IN_OUT, this::repaint, this::repaint);
    }

    /**
     * Starts a reveal fade over a newly expanded vertical region.
     *
     * @param topY top y-coordinate of the revealed region
     * @param height height of the revealed region in pixels
     */
    public void triggerRevealFade(final int topY, final int height) {
        if (!isShowing() || height <= 0) return;
        revealTopY = topY;
        revealHeight = height;
        final int durationMs =
                AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.DISCLOSURE_FADE_MS;
        revealFade.snapTo(0.0);
        revealFade.animateTo(1.0, durationMs, AcpMotion.EASE_IN_OUT, this::repaint, () -> {
            revealHeight = 0;
            repaint();
        });
    }

    /** Stops all active pane and reveal fade tracks immediately. */
    public void stopAnimations() {
        paneFade.snapTo(1.0);
        revealFade.snapTo(1.0);
        revealHeight = 0;
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final boolean fadingPane = paneFade.isRunning() || paneFade.value() < 1.0;
        if (!fadingPane) {
            super.paintComponent(graphics);
        } else {
            final Graphics2D g = (Graphics2D) graphics.create();
            try {
                g.setColor(getBackground());
                g.fillRect(0, 0, getWidth(), getHeight());
                final float alpha = (float) AcpMotion.clamp01(paneFade.value());
                if (!AcpMotion.isReduceMotion()) g.translate(0, Math.round(SESSION_SLIDE_PX * (1.0F - alpha)));
                g.setComposite(AlphaComposite.SrcOver.derive(alpha));
                super.paintComponent(g);
            } finally {
                g.dispose();
            }
        }
        if (revealFade.isRunning() && revealHeight > 0) {
            final float veilAlpha = (float) AcpMotion.clamp01(1.0 - revealFade.value());
            if (veilAlpha > 0.0F) {
                final Graphics2D veil = (Graphics2D) graphics.create();
                try {
                    veil.setComposite(AlphaComposite.SrcOver.derive(veilAlpha));
                    veil.setColor(getBackground());
                    veil.fillRect(0, revealTopY, getWidth(), revealHeight);
                } finally {
                    veil.dispose();
                }
            }
        }
    }
}
