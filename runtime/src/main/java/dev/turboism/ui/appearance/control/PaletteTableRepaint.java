package dev.turboism.ui.appearance.control;

import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JTable;
import javax.swing.SwingUtilities;

/** Refreshes the current palette tables because Swing detaches cell renderers between paints. */
final class PaletteTableRepaint {
    private static final AtomicBoolean PENDING = new AtomicBoolean();

    private PaletteTableRepaint() {}

    /** Coalesces appearance changes without retaining tables from a previous document. */
    static void request() {
        if (!PENDING.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> {
            PENDING.set(false);
            for (final Window window : Window.getWindows()) {
                if (window.isShowing()) refresh(window);
            }
        });
    }

    private static void refresh(final Container parent) {
        for (final Component child : parent.getComponents()) {
            if (!child.isVisible()) continue;
            if (child instanceof JTable table) {
                final String type = table.getClass().getName();
                if (type.startsWith(CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX)
                        || type.startsWith(CubismPaletteHostProfile.PARTS_TABLE_PREFIX)) {
                    table.repaint();
                }
            } else if (child instanceof Container container) {
                refresh(container);
            }
        }
    }
}
