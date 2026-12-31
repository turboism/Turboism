package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.function.BooleanSupplier;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Morphs the circular submit disc and icon smoothly between send and stop modes. */
public final class AcpSubmitSlotPanel extends JPanel {
    private static final int DISC_DIAMETER = 34;
    private static final int GLYPH_OFFSET = 8;
    private static final double MIN_GLYPH_SCALE = 0.65;

    private final transient AcpMotion.Track morphTrack = new AcpMotion.Track(0.0);
    private final transient BooleanSupplier sendEnabled;
    private final transient BooleanSupplier cancelEnabled;
    private transient boolean stopMode;

    /**
     * Creates a submit slot panel tracking send and cancel button availability.
     *
     * @param sendEnabled supplier reporting whether sending is enabled
     * @param cancelEnabled supplier reporting whether cancellation is enabled
     */
    public AcpSubmitSlotPanel(final BooleanSupplier sendEnabled, final BooleanSupplier cancelEnabled) {
        super(new CardLayout());
        this.sendEnabled = sendEnabled;
        this.cancelEnabled = cancelEnabled;
        setOpaque(false);
    }

    /**
     * Switches the slot between send and stop modes with a morph transition.
     *
     * @param stop {@code true} for stop mode, {@code false} for send mode
     */
    public void setStopMode(final boolean stop) {
        final boolean changed = stopMode != stop;
        stopMode = stop;
        ((CardLayout) getLayout()).show(this, stop ? "stop" : "send");
        if (!changed) return;
        final double target = stop ? 1.0 : 0.0;
        final int durationMs = AcpMotion.isReduceMotion() ? AcpMotion.REDUCE_MOTION_FADE_MS : AcpMotion.SUBMIT_MORPH_MS;
        final AcpMotion.Curve curve = AcpMotion.isReduceMotion() ? AcpMotion.LINEAR : AcpMotion.EMPHASIZED;
        morphTrack.animateTo(target, durationMs, curve, this::repaint, this::repaint);
    }

    /** Stops any active morph transition. */
    public void stopAnimations() {
        morphTrack.stop();
    }

    @Override
    public void paint(final Graphics graphics) {
        if (!morphTrack.isRunning()) {
            super.paint(graphics);
            return;
        }
        final double value = AcpMotion.clamp01(morphTrack.value());
        final double progress = stopMode ? value : 1.0 - value;
        final boolean reduceMotion = AcpMotion.isReduceMotion();
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final boolean canSend = sendEnabled.getAsBoolean();
            final boolean canCancel = cancelEnabled.getAsBoolean();
            final Color sendDisc = canSend ? AcpChatTheme.foreground() : AcpChatTheme.surface();
            final Color stopDisc = canCancel ? AcpChatTheme.error() : AcpChatTheme.surface();
            g.setColor(AcpMotion.blendColor(sendDisc, stopDisc, value));
            g.fillOval(1, 1, DISC_DIAMETER, DISC_DIAMETER);

            final Color sendGlyph = canSend ? AcpChatTheme.inputBackground() : AcpChatTheme.muted();
            final Color stopGlyph = canCancel ? AcpChatTheme.inputBackground() : AcpChatTheme.muted();
            final AcpIcons.Kind outKind = stopMode ? AcpIcons.Kind.SEND : AcpIcons.Kind.STOP;
            final AcpIcons.Kind inKind = stopMode ? AcpIcons.Kind.STOP : AcpIcons.Kind.SEND;
            final Color outColor = stopMode ? sendGlyph : stopGlyph;
            final Color inColor = stopMode ? stopGlyph : sendGlyph;

            final float outAlpha = AcpMotion.exitAlpha(progress);
            if (outAlpha > 0.0F) {
                final double scale = reduceMotion ? 1.0 : AcpMotion.lerp(1.0, MIN_GLYPH_SCALE, progress);
                paintMorphGlyph(g, outKind, outColor, outAlpha, scale);
            }
            final float inAlpha = AcpMotion.enterAlpha(progress);
            if (inAlpha > 0.0F) {
                final double scale = reduceMotion ? 1.0 : AcpMotion.lerp(MIN_GLYPH_SCALE, 1.0, progress);
                paintMorphGlyph(g, inKind, inColor, inAlpha, scale);
            }
        } finally {
            g.dispose();
        }
    }

    private void paintMorphGlyph(
            final Graphics2D graphics,
            final AcpIcons.Kind kind,
            final Color color,
            final float alpha,
            final double scale) {
        final Graphics2D layer = (Graphics2D) graphics.create();
        try {
            layer.setComposite(AlphaComposite.SrcOver.derive(alpha));
            final double center = getWidth() / 2.0;
            layer.translate(center, getHeight() / 2.0);
            layer.scale(scale, scale);
            layer.translate(-center, -getHeight() / 2.0);
            final JLabel glyph = new JLabel();
            glyph.setForeground(color);
            AcpIcons.icon(kind).paintIcon(glyph, layer, GLYPH_OFFSET, GLYPH_OFFSET);
        } finally {
            layer.dispose();
        }
    }
}
