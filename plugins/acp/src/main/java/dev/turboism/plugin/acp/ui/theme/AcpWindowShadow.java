package dev.turboism.plugin.acp.ui.theme;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Window;
import java.awt.geom.RoundRectangle2D;
import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.RootPaneContainer;

/**
 * Wraps an undecorated window body with a thin, subtle drop shadow when per-pixel translucency
 * is available, and collapses flush to the screen edges while maximized.
 */
public final class AcpWindowShadow extends JPanel {
    /** Number of concentric shadow stroke layers painted around the window. */
    public static final int SHADOW_LAYERS = 6;
    /** Top shadow inset in pixels when translucent drop shadow is active. */
    public static final int SHADOW_TOP_INSET = 5;
    /** Left and right shadow inset in pixels when translucent drop shadow is active. */
    public static final int SHADOW_SIDE_INSET = 7;
    /** Bottom shadow inset in pixels when translucent drop shadow is active. */
    public static final int SHADOW_BOTTOM_INSET = 9;

    private static final int SHADOW_Y_OFFSET = 2;
    private static final float WINDOW_ARC = 10F;
    private static final int LIGHT_MAX_ALPHA = 24;
    private static final int DARK_MAX_ALPHA = 42;
    private static final int FALLBACK_BORDER_PX = 1;
    private static final Color TRANSPARENT = new Color(0, 0, 0, 0);

    private final transient boolean translucent;
    private transient boolean maximized;

    private AcpWindowShadow(final JPanel body, final boolean translucent) {
        super(new BorderLayout());
        this.translucent = translucent;
        setOpaque(!translucent);
        applyInsets();
        add(body, BorderLayout.CENTER);
    }

    /**
     * Wraps a window body with drop-shadow framing adapted to display translucency support.
     *
     * @param <W> undecorated window type implementing {@link RootPaneContainer}
     * @param frame target window receiving the shadow shell
     * @param body inner content panel
     * @return installed window shadow container
     */
    public static <W extends Window & RootPaneContainer> AcpWindowShadow install(final W frame, final JPanel body) {
        final boolean supported = supportsPerPixelTranslucency(frame);
        if (supported) {
            frame.setBackground(TRANSPARENT);
            frame.getRootPane().setOpaque(false);
        }
        final AcpWindowShadow shell = new AcpWindowShadow(body, supported);
        if (frame instanceof Frame owner) {
            owner.addWindowStateListener(event -> shell.setMaximized(isMaximized(owner)));
            shell.setMaximized(isMaximized(owner));
        }
        return shell;
    }

    /**
     * Reports whether the display device for the given window supports per-pixel translucency.
     *
     * @param window window whose graphics device is inspected
     * @return {@code true} when per-pixel translucency is supported
     */
    public static boolean supportsPerPixelTranslucency(final Window window) {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        try {
            final GraphicsConfiguration gc = window.getGraphicsConfiguration();
            final GraphicsDevice device = gc != null
                    ? gc.getDevice()
                    : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            return device != null
                    && device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Returns whether the translucent drop shadow is currently painted.
     *
     * @return {@code true} when translucent and not maximized
     */
    public boolean isTranslucentShadowActive() {
        return translucent && !maximized;
    }

    /**
     * Updates maximized state to collapse or restore outer shadow insets.
     *
     * @param full {@code true} when the window is maximized
     */
    public void setMaximized(final boolean full) {
        if (maximized == full) {
            return;
        }
        maximized = full;
        applyInsets();
        revalidate();
        repaint();
    }

    private void applyInsets() {
        if (translucent) {
            if (maximized) {
                setBorder(BorderFactory.createEmptyBorder());
            } else {
                setBorder(BorderFactory.createEmptyBorder(
                        SHADOW_TOP_INSET, SHADOW_SIDE_INSET, SHADOW_BOTTOM_INSET, SHADOW_SIDE_INSET));
            }
        } else {
            final int pad = maximized ? 0 : FALLBACK_BORDER_PX;
            setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        }
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        if (!translucent) {
            super.paintComponent(graphics);
            return;
        }
        if (maximized) {
            return;
        }
        final Insets insets = getInsets();
        final int bodyX = insets.left;
        final int bodyY = insets.top;
        final int bodyW = getWidth() - insets.left - insets.right;
        final int bodyH = getHeight() - insets.top - insets.bottom;
        if (bodyW <= 0 || bodyH <= 0) {
            return;
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final int maxAlpha =
                    TurboismThemeTokens.isDark(AcpChatTheme.background()) ? DARK_MAX_ALPHA : LIGHT_MAX_ALPHA;
            for (int layer = SHADOW_LAYERS; layer >= 1; layer--) {
                final double ratio = 1.0 - (double) (layer - 1) / (double) SHADOW_LAYERS;
                final int alpha = (int) Math.round(maxAlpha * ratio * ratio);
                if (alpha <= 0) {
                    continue;
                }
                g.setColor(new Color(0, 0, 0, alpha));
                final float spread = layer;
                final float arc = WINDOW_ARC + spread;
                g.fill(new RoundRectangle2D.Float(
                        bodyX - spread,
                        bodyY - spread + SHADOW_Y_OFFSET,
                        bodyW + spread * 2F,
                        bodyH + spread * 2F,
                        arc,
                        arc));
            }
        } finally {
            g.dispose();
        }
    }

    @Override
    protected void paintChildren(final Graphics graphics) {
        if (!isTranslucentShadowActive()) {
            super.paintChildren(graphics);
            paintHairlineBorder(graphics);
            return;
        }
        final Insets insets = getInsets();
        final int bodyX = insets.left;
        final int bodyY = insets.top;
        final int bodyW = getWidth() - insets.left - insets.right;
        final int bodyH = getHeight() - insets.top - insets.bottom;
        if (bodyW <= 0 || bodyH <= 0) {
            return;
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            final Shape clip = new RoundRectangle2D.Float(bodyX, bodyY, bodyW, bodyH, WINDOW_ARC, WINDOW_ARC);
            g.clip(clip);
            super.paintChildren(g);
        } finally {
            g.dispose();
        }
        paintHairlineBorder(graphics);
    }

    private void paintHairlineBorder(final Graphics graphics) {
        if (maximized) {
            return;
        }
        final Insets insets = getInsets();
        final int bodyX = insets.left;
        final int bodyY = insets.top;
        final int bodyW = getWidth() - insets.left - insets.right;
        final int bodyH = getHeight() - insets.top - insets.bottom;
        if (bodyW <= 1 || bodyH <= 1) {
            return;
        }
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(AcpChatTheme.inputOutline());
            if (translucent) {
                g.draw(new RoundRectangle2D.Float(bodyX, bodyY, bodyW - 1F, bodyH - 1F, WINDOW_ARC, WINDOW_ARC));
            } else {
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            }
        } finally {
            g.dispose();
        }
    }

    private static boolean isMaximized(final Frame frame) {
        return (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
    }
}
