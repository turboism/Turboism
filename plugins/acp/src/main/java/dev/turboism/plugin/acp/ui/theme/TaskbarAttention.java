package dev.turboism.plugin.acp.ui.theme;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Taskbar;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.swing.SwingUtilities;

/**
 * Asks for the attention of a user who is working in another application.
 *
 * <p>Uses {@link Taskbar#requestWindowUserAttention(Window)} where supported by the desktop
 * environment and applies a static badged window icon until the window is activated or closed,
 * restoring the untouched product icon without any periodic Swing timer.</p>
 */
public final class TaskbarAttention {
    private static final long ACTIVATION_GRACE_NANOS = 300_000_000L;
    private static final float BADGE_DIAMETER_RATIO = 0.52F;
    private static final int MINIMUM_BADGE_DIAMETER = 4;
    private static final int BADGE_SEPARATOR = 1;

    private final LongSupplier clock;
    private Window target;
    private Image baseIcon;
    private WindowAdapter activationListener;
    private long startedNanos;

    /** Creates a taskbar attention helper using the system monotonic clock. */
    public TaskbarAttention() {
        this(System::nanoTime);
    }

    /**
     * Creates a taskbar attention helper with a custom nanosecond clock.
     *
     * @param clock monotonic nanosecond clock supplier
     */
    public TaskbarAttention(final LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Requests native taskbar attention and applies a static alert badge on the EDT.
     *
     * @param window target window requesting user attention
     */
    public void request(final Window window) {
        if (window == null || GraphicsEnvironment.isHeadless()) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> request(window));
            return;
        }
        stop();
        requestNativeAttention(window);
        final Image base = currentIcon(window);
        if (base == null) return;
        target = window;
        baseIcon = base;
        startedNanos = clock.getAsLong();
        activationListener = new WindowAdapter() {
            @Override
            public void windowActivated(final WindowEvent event) {
                // The request itself may raise the window; only a later activation means the user returned.
                if (clock.getAsLong() - startedNanos < ACTIVATION_GRACE_NANOS) return;
                stop();
            }

            @Override
            public void windowClosing(final WindowEvent event) {
                stop();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                stop();
            }
        };
        window.addWindowListener(activationListener);
        apply(window, alertIcon(base));
    }

    /** Clears the attention badge and restores the icon that the window owned before the request. */
    public void stop() {
        final Window window = target;
        final WindowAdapter listener = activationListener;
        final Image previous = baseIcon;
        target = null;
        activationListener = null;
        baseIcon = null;
        startedNanos = 0L;
        if (window != null && listener != null) window.removeWindowListener(listener);
        if (window != null) apply(window, previous);
    }

    /**
     * Returns whether an attention request is currently active on a window.
     *
     * @return {@code true} while an alert badge is active
     */
    public boolean isFlashing() {
        return target != null;
    }

    private static void requestNativeAttention(final Window window) {
        try {
            if (Taskbar.isTaskbarSupported()) {
                final Taskbar taskbar = Taskbar.getTaskbar();
                if (taskbar.isSupported(Taskbar.Feature.USER_ATTENTION_WINDOW)) {
                    taskbar.requestWindowUserAttention(window);
                }
            }
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable ignored) {
            // Headless, unsupported desktop environments, or disposed windows must not break attention requests.
        }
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

    /**
     * Composites an alert badge onto a base window icon using current theme colors.
     *
     * @param base original window icon
     * @return badged window icon
     */
    public static Image alertIcon(final Image base) {
        return alertIcon(base, AcpChatTheme.accent(), AcpChatTheme.background());
    }

    /**
     * Adds one accent badge to the top-right corner so the icon stays recognizable while active.
     *
     * @param base original window icon
     * @param accent badge fill color
     * @param separator badge outline separator color
     * @return badged window icon
     */
    public static Image alertIcon(final Image base, final Color accent, final Color separator) {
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
