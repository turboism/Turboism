package dev.turboism.plugin.acp.ui;

import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;

/** Keeps ACP window bounds inside the desktop area that the Windows taskbar does not cover. */
final class AcpWindowBounds {
    private AcpWindowBounds() {}

    /** Returns the work area of the screen that displays {@code configuration}. */
    static Rectangle workArea(final GraphicsConfiguration configuration) {
        if (configuration == null) {
            return defaultWorkArea();
        }
        return workArea(configuration.getBounds(), Toolkit.getDefaultToolkit().getScreenInsets(configuration));
    }

    /** Returns the screen area that remains after the operating system reserves its desktop insets. */
    static Rectangle workArea(final Rectangle screen, final Insets insets) {
        final int width = screen.width - insets.left - insets.right;
        final int height = screen.height - insets.top - insets.bottom;
        if (width <= 0 || height <= 0) {
            return new Rectangle(screen);
        }
        return new Rectangle(screen.x + insets.left, screen.y + insets.top, width, height);
    }

    private static Rectangle defaultWorkArea() {
        final Rectangle usable =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (usable == null || usable.width <= 0 || usable.height <= 0) {
            return new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        }
        return new Rectangle(usable);
    }
}
