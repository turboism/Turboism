package dev.turboism.exportsettings.dialog;

import dev.turboism.exportsettings.host.ProtectedExportChooserPrompt;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.EdtDispatchException;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.util.Locale;
import java.util.Objects;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Swing {@link JFileChooser} and {@link JOptionPane} implementation of
 * {@link ProtectedExportChooserPrompt}.
 *
 * <p>Lives in {@code dev.turboism.exportsettings.dialog} so the {@code host} layer remains free of
 * Swing dialog widgets.</p>
 */
public final class SwingProtectedExportChooserPrompt implements ProtectedExportChooserPrompt {

    /** Shared stateless Swing chooser prompt instance. */
    public static final SwingProtectedExportChooserPrompt INSTANCE = new SwingProtectedExportChooserPrompt();

    private static final String MOC3_EXTENSION = ".moc3";
    private static final String CMO3_EXTENSION = ".cmo3";
    private static final String EXPORT_DIALOG_TITLE = "Export Protected MOC3";
    private static final String MOC3_FILTER_DESCRIPTION = "Cubism Model (*.moc3)";
    private static final String MOC3_FILTER_EXTENSION = "moc3";
    private static final String OVERWRITE_DIALOG_TITLE = "Confirm Overwrite";

    private SwingProtectedExportChooserPrompt() {}

    @Override
    public File chooseExportDestination(final Object parentWindow, final File sourceFile) {
        Objects.requireNonNull(sourceFile, "sourceFile");
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        try {
            return EdtDispatch.call(
                    "protected export destination chooser", () -> promptOnEdt(parentWindow, sourceFile));
        } catch (EdtDispatchException failure) {
            return null;
        }
    }

    private static File promptOnEdt(final Object rawParent, final File sourceFile) {
        final Component parent = rawParent instanceof Component component ? component : null;
        final String name = sourceFile.getName();
        final String stem =
                name.endsWith(CMO3_EXTENSION) ? name.substring(0, name.length() - CMO3_EXTENSION.length()) : name;
        final JFileChooser chooser = new JFileChooser(sourceFile.getParentFile());
        chooser.setDialogTitle(EXPORT_DIALOG_TITLE);
        chooser.setFileFilter(new FileNameExtensionFilter(MOC3_FILTER_DESCRIPTION, MOC3_FILTER_EXTENSION));
        chooser.setSelectedFile(new File(sourceFile.getParentFile(), stem + MOC3_EXTENSION));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        final File picked = chooser.getSelectedFile();
        if (picked == null) {
            return null;
        }
        final File target = picked.getName().toLowerCase(Locale.ROOT).endsWith(MOC3_EXTENSION)
                ? picked
                : new File(picked.getParentFile(), picked.getName() + MOC3_EXTENSION);
        if (target.exists()) {
            final int confirm = JOptionPane.showConfirmDialog(
                    parent,
                    "Overwrite existing file \"" + target.getName() + "\"?",
                    OVERWRITE_DIALOG_TITLE,
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) {
                return null;
            }
        }
        return target;
    }
}
