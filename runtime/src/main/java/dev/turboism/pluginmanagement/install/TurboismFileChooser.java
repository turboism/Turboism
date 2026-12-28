package dev.turboism.pluginmanagement.install;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Component;
import java.awt.HeadlessException;
import javax.swing.JDialog;
import javax.swing.JFileChooser;

/** JFileChooser whose dialog carries the Turboism window icon. */
public final class TurboismFileChooser extends JFileChooser {
    @Override
    protected JDialog createDialog(final Component parent) throws HeadlessException {
        final JDialog dialog = super.createDialog(parent);
        TurboismWindowFactory.style(dialog);
        return dialog;
    }
}
