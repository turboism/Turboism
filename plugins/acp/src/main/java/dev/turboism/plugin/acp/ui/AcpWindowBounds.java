package dev.turboism.plugin.acp.ui;

import dev.turboism.sdk.ui.window.TurboismWindowBounds;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Rectangle;

/** Keeps ACP window bounds inside the desktop area that the Windows taskbar does not cover. */
final class AcpWindowBounds {
    private AcpWindowBounds() {}

    /** Returns the work area of the screen that displays {@code configuration}. */
    static Rectangle workArea(final GraphicsConfiguration configuration) {
        return TurboismWindowBounds.workArea(configuration);
    }

    /** Returns the screen area that remains after the operating system reserves its desktop insets. */
    static Rectangle workArea(final Rectangle screen, final Insets insets) {
        return TurboismWindowBounds.workArea(screen, insets);
    }
}
