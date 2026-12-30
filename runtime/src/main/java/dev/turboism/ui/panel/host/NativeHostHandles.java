package dev.turboism.ui.panel.host;

import java.util.Objects;

/**
 * Shared immutable handles for native Cubism dock, palette, floating-frame, and Window-menu objects.
 */
public final class NativeHostHandles {

    private NativeHostHandles() {}

    /**
     * Verified handles to the active Cubism application controller, main frame, dock, and palette manager.
     *
     * @param app native Cubism application controller
     * @param mainFrame native Cubism main frame
     * @param dockManager native Cubism dock manager
     * @param paletteManager native Cubism palette manager
     */
    public record NativeDock(Object app, Object mainFrame, Object dockManager, Object paletteManager) {
        /**
         * Validates non-null native dock handles.
         *
         * @param app native Cubism application controller
         * @param mainFrame native Cubism main frame
         * @param dockManager native Cubism dock manager
         * @param paletteManager native Cubism palette manager
         */
        public NativeDock {
            Objects.requireNonNull(app, "app");
            Objects.requireNonNull(mainFrame, "mainFrame");
            Objects.requireNonNull(dockManager, "dockManager");
            Objects.requireNonNull(paletteManager, "paletteManager");
        }
    }

    /**
     * Verified handle pairing a native palette instance with its dock context and palette identifier.
     *
     * @param dock native dock handles
     * @param palette native palette instance
     * @param paletteId native palette identifier
     */
    public record NativePanel(NativeDock dock, Object palette, Object paletteId) {
        /**
         * Validates non-null native panel handles.
         *
         * @param dock native dock handles
         * @param palette native palette instance
         * @param paletteId native palette identifier
         */
        public NativePanel {
            Objects.requireNonNull(dock, "dock");
            Objects.requireNonNull(palette, "palette");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    /**
     * Tracks a currently floating native palette together with its original dock anchor and frame.
     *
     * @param panel native panel handle
     * @param siblingAnchor sibling palette anchor from the original box, or {@code null}
     * @param originalBox original dock palette box, or {@code null}
     * @param frame native floating palette frame
     * @param floatingBox palette box hosted inside the floating frame
     */
    public record FloatingPanel(
            NativePanel panel, Object siblingAnchor, Object originalBox, Object frame, Object floatingBox) {
        /**
         * Validates non-null floating panel handles.
         *
         * @param panel native panel handle
         * @param siblingAnchor sibling palette anchor from the original box, or {@code null}
         * @param originalBox original dock palette box, or {@code null}
         * @param frame native floating palette frame
         * @param floatingBox palette box hosted inside the floating frame
         */
        public FloatingPanel {
            Objects.requireNonNull(panel, "panel");
            Objects.requireNonNull(frame, "frame");
            Objects.requireNonNull(floatingBox, "floatingBox");
        }
    }

    /**
     * Tracks an installed Window-menu check item and its registration in the host palette-menu map.
     *
     * @param menuBar native host menu bar
     * @param menu native Window menu
     * @param item installed native check menu item
     * @param paletteMenuMap host palette-menu map
     * @param paletteId native palette identifier key
     */
    public record WindowMenuItem(Object menuBar, Object menu, Object item, Object paletteMenuMap, Object paletteId) {
        /**
         * Validates non-null Window-menu handles.
         *
         * @param menuBar native host menu bar
         * @param menu native Window menu
         * @param item installed native check menu item
         * @param paletteMenuMap host palette-menu map
         * @param paletteId native palette identifier key
         */
        public WindowMenuItem {
            Objects.requireNonNull(menuBar, "menuBar");
            Objects.requireNonNull(menu, "menu");
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(paletteMenuMap, "paletteMenuMap");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    /**
     * Snapshot of a floating frame's palette entry returned when the frame begins closing.
     *
     * @param palette native palette instance
     * @param siblingAnchor sibling palette anchor from the original box, or {@code null}
     * @param originalBox original dock palette box, or {@code null}
     */
    public record FloatingEntry(Object palette, Object siblingAnchor, Object originalBox) {
        /**
         * Validates the non-null native palette handle.
         *
         * @param palette native palette instance
         * @param siblingAnchor sibling palette anchor from the original box, or {@code null}
         * @param originalBox original dock palette box, or {@code null}
         */
        public FloatingEntry {
            Objects.requireNonNull(palette, "palette");
        }
    }
}
