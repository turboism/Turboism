package dev.turboism.shell.market;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Component;
import java.awt.Dimension;
import java.util.List;
import javax.swing.JEditorPane;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;

/** Confirmation dialog helpers for Plugin Market rollback, permission, and dependency prompts. */
public final class MarketConfirmationDialogs {

    private MarketConfirmationDialogs() {}

    /**
     * Returns the localized confirmation dialog button labels for permission and dependency prompts.
     *
     * @param i18n localization helper
     * @return two-element array containing the continue and cancel button labels
     */
    public static Object[] permissionConfirmOptions(final PluginLocalization i18n) {
        return new Object[] {i18n.text("market.permission.confirm.continue"), i18n.text("common.cancel")};
    }

    /**
     * Prompts the user to confirm rolling back an installed plugin to an earlier release.
     *
     * @param parent parent component for modal dialog placement
     * @param i18n localization helper
     * @param pluginName localized plugin display name
     * @param currentVersion currently installed plugin version
     * @param targetVersion target rollback version
     * @param brokenDependents dependent plugins that may break under the target version, or empty/null
     * @return {@code true} if the user confirmed the rollback
     */
    public static boolean confirmRollback(
            final Component parent,
            final PluginLocalization i18n,
            final String pluginName,
            final String currentVersion,
            final String targetVersion,
            final List<String> brokenDependents) {
        final StringBuilder message = new StringBuilder(
                i18n.format("market.rollback.confirm.message", pluginName, currentVersion, targetVersion));
        if (brokenDependents != null && !brokenDependents.isEmpty()) {
            message.append("\n\n").append(i18n.text("market.rollback.confirm.dependents-warning"));
            for (String dep : brokenDependents) {
                message.append("\n- ").append(dep);
            }
        }
        final int choice = JOptionPane.showConfirmDialog(
                parent,
                message.toString(),
                i18n.text("market.rollback.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                brokenDependents != null && !brokenDependents.isEmpty()
                        ? JOptionPane.WARNING_MESSAGE
                        : JOptionPane.QUESTION_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
    }

    /**
     * Displays a scrollable HTML confirmation dialog and returns whether the user chose to continue.
     *
     * @param parent parent component for modal dialog placement
     * @param i18n localization helper
     * @param contentPane pre-populated HTML editor pane
     * @param titleKey localization key for the dialog title
     * @param height preferred scroll pane height in pixels
     * @param warningTone {@code true} to show a warning icon instead of a question icon
     * @return {@code true} if the user selected the continue option
     */
    public static boolean confirmHtmlScrollDialog(
            final Component parent,
            final PluginLocalization i18n,
            final JEditorPane contentPane,
            final String titleKey,
            final int height,
            final boolean warningTone) {
        final JScrollPane scroll = new JScrollPane(contentPane);
        scroll.setPreferredSize(new Dimension(560, height));
        final Object[] options = permissionConfirmOptions(i18n);
        final int choice = JOptionPane.showOptionDialog(
                parent,
                scroll,
                i18n.text(titleKey),
                JOptionPane.OK_CANCEL_OPTION,
                warningTone ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[1]);
        return choice == 0;
    }
}
