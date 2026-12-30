package dev.turboism.ui.panel.host;

import java.util.Objects;

/**
 * Shared immutable handles for native Cubism dock, palette, floating-frame, and Window-menu objects.
 */
public final class NativeHostHandles {

    private NativeHostHandles() {}

    /** Verified handles to the active Cubism application controller, main frame, dock, and palette manager. */
    public record NativeDock(Object app, Object mainFrame, Object dockManager, Object paletteManager) {
        public NativeDock {
            Objects.requireNonNull(app, "app");
            Objects.requireNonNull(mainFrame, "mainFrame");
            Objects.requireNonNull(dockManager, "dockManager");
            Objects.requireNonNull(paletteManager, "paletteManager");
        }
    }

    /** Verified handle pairing a native palette instance with its dock context and palette identifier. */
    public record NativePanel(NativeDock dock, Object palette, Object paletteId) {
        public NativePanel {
            Objects.requireNonNull(dock, "dock");
            Objects.requireNonNull(palette, "palette");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    /** Tracks a currently floating native palette together with its original dock anchor and frame. */
    public record FloatingPanel(
            NativePanel panel, Object siblingAnchor, Object originalBox, Object frame, Object floatingBox) {
        public FloatingPanel {
            Objects.requireNonNull(panel, "panel");
            Objects.requireNonNull(frame, "frame");
            Objects.requireNonNull(floatingBox, "floatingBox");
        }
    }

    /** Tracks an installed Window-menu check item and its registration in the host palette-menu map. */
    public record WindowMenuItem(Object menuBar, Object menu, Object item, Object paletteMenuMap, Object paletteId) {
        public WindowMenuItem {
            Objects.requireNonNull(menuBar, "menuBar");
            Objects.requireNonNull(menu, "menu");
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(paletteMenuMap, "paletteMenuMap");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    /** Snapshot of a floating frame's palette entry returned when the frame begins closing. */
    public record FloatingEntry(Object palette, Object siblingAnchor, Object originalBox) {
        public FloatingEntry {
            Objects.requireNonNull(palette, "palette");
        }
    }
}
