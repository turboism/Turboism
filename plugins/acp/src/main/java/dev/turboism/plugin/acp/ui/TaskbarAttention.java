package dev.turboism.plugin.acp.ui;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Asks for the attention of a user who is working in another application.
 *
 * <p>A plugin JVM cannot call the native taskbar flash API, so this class repaints the window icon
 * instead: desktop taskbars refresh the button icon for every window icon change. The flash always
 * restores the untouched product icon, stops on window activation, and expires after a bounded
 * number of cycles so an unnoticed notification never animates forever.</p>
 */
final class TaskbarAttention {
    private static final int FLASH_INTERVAL_MILLIS = 600;
    private static final int FLASH_CYCLES = 12;
    private static final long ACTIVATION_GRACE_NANOS = 300_000_000L;
    private static final float BADGE_DIAMETER_RATIO = 0.52F;
    private static final int MINIMUM_BADGE_DIAMETER = 4;
    private static final int BADGE_SEPARATOR = 1;

    private Window target;
    private Image baseIcon;
    private Image alertIcon;
    private Timer timer;
    private WindowAdapter activationListener;
    private int remainingCycles;
    private boolean alertPhase;
    private long startedNanos;

    /** Starts one flash, immediately from the window thread and queued from a worker thread. */
    void request(final Window window) {
        if (window == null || GraphicsEnvironment.isHeadless()) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> request(window));
            return;
        }
        stop();
        final Image base = currentIcon(window);
        if (base == null) return;
        target = window;
        baseIcon = base;
        alertIcon = alertIcon(base);
        remainingCycles = FLASH_CYCLES;
        startedNanos = System.nanoTime();
        activationListener = new WindowAdapter() {
            @Override
            public void windowActivated(final WindowEvent event) {
                // The request itself may raise the window; only a later activation means the user returned.
                if (System.nanoTime() - startedNanos < ACTIVATION_GRACE_NANOS) return;
                stop();
            }
        };
        window.addWindowListener(activationListener);
        // ast-grep-ignore: no-repeating-swing-timer (taskbar attention flash interval animation)
        timer = new Timer(FLASH_INTERVAL_MILLIS, event -> tick());
        tick();
        timer.start();
    }

    /** Cancels the flash and restores the icon that the window owned before the request. */
    void stop() {
        final Timer active = timer;
        timer = null;
        if (active != null) active.stop();
        final Window window = target;
        final WindowAdapter listener = activationListener;
        target = null;
        activationListener = null;
        if (window != null && listener != null) window.removeWindowListener(listener);
        if (window != null) apply(window, baseIcon);
        baseIcon = null;
        alertIcon = null;
        remainingCycles = 0;
        alertPhase = false;
        startedNanos = 0L;
    }

    boolean isFlashing() {
        return timer != null;
    }

    /** Advances one animation step; the timer owns the cadence in production. */
    void tick() {
        if (target == null || remainingCycles <= 0) {
            stop();
            return;
        }
        remainingCycles--;
        alertPhase = !alertPhase;
        apply(target, alertPhase ? alertIcon : baseIcon);
    }

    private static Image currentIcon(final Window window) {
        if (window instanceof java.awt.Frame frame) {
            final Image owned = frame.getIconImage();
            if (owned != null) return owned;
        }
        return TurboismWindowFactory.windowIcon();
    }

    private static void apply(final Window window, final Image icon) {
        if (icon == null) return;
        try {
            window.setIconImage(icon);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            // A disposed or undecorated window must not break the attention request.
        }
    }

    static Image alertIcon(final Image base) {
        return alertIcon(base, AcpChatTheme.accent(), AcpChatTheme.background());
    }

    /** Adds one accent badge to the top-right corner so the icon stays recognizable while it blinks. */
    static Image alertIcon(final Image base, final Color accent, final Color separator) {
        final int width = base.getWidth(null);
        final int height = base.getHeight(null);
        if (width <= 0 || height <= 0) return base;
        final BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.drawImage(base, 0, 0, null);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final int diameter =
                    Math.max(MINIMUM_BADGE_DIAMETER, Math.round(Math.min(width, height) * BADGE_DIAMETER_RATIO));
            final int x = Math.max(0, width - diameter);
            graphics.setColor(separator);
            graphics.fillOval(
                    x - BADGE_SEPARATOR,
                    0,
                    Math.min(width, diameter + 2 * BADGE_SEPARATOR),
                    Math.min(height, diameter + 2 * BADGE_SEPARATOR));
            graphics.setColor(accent);
            graphics.fillOval(x, 0, Math.min(width, diameter), Math.min(height, diameter));
        } finally {
            graphics.dispose();
        }
        return canvas;
    }
}
