package dev.turboism.ui;

import dev.turboism.sdk.ui.ColorPickerResultListener;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Color;
import java.awt.Window;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JColorChooser;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;

/** Runtime-owned Swing rendering for the bounded SDK color picker. */
final class RuntimeColorPickerDialogs {

    private RuntimeColorPickerDialogs() {}

    static void openAsync(
            final String id,
            final String title,
            final String initialColorHex,
            final ColorPickerResultListener listener) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            listener.onResult(false, null);
            return;
        }
        final Runnable showTask = () -> show(title, initialColorHex, listener);
        if (SwingUtilities.isEventDispatchThread()) {
            showTask.run();
        } else {
            SwingUtilities.invokeLater(showTask);
        }
    }

    private static void show(
            final String title, final String initialColorHex, final ColorPickerResultListener listener) {
        final Window owner = SwingDialogSupport.activeOwner();
        final Color initial = SwingDialogSupport.parseHexColor(initialColorHex);
        final JColorChooser chooser = new JColorChooser(initial == null ? Color.WHITE : initial);
        final AtomicReference<Color> chosen = new AtomicReference<>();
        final JDialog dialog = JColorChooser.createDialog(
                owner, title, true, chooser, event -> chosen.set(chooser.getColor()), ignored -> {});
        TurboismWindowFactory.style(dialog);
        try {
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }
        final Color value = chosen.get();
        listener.onResult(value != null, value == null ? null : SwingDialogSupport.formatHexColor(value));
    }
}
