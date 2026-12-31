package dev.turboism.plugin.parametersync.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Hidden-by-default inline validation error banner for {@link ParameterSyncDialog}.
 *
 * <p>Displays localized numeric validation feedback using {@link TurboismThemeTokens#errorBanner()}
 * and clears strictly on user-driven events.</p>
 */
final class ParameterSyncValidationBanner {

    /** Outer banner container panel. */
    private final JPanel panel;
    /** Validation error message label. */
    private final JLabel messageLabel;
    /** Dismiss button that clears and hides the banner. */
    private final JButton dismissButton;

    /**
     * Creates a hidden inline validation banner.
     *
     * @param dismissLabel localized label for the dismiss button
     * @param onDismiss callback invoked when the dismiss button is clicked
     */
    ParameterSyncValidationBanner(final String dismissLabel, final Runnable onDismiss) {
        final TurboismThemeTokens.BannerColors colors = TurboismThemeTokens.errorBanner();
        panel = new JPanel(new BorderLayout(8, 0));
        panel.setOpaque(true);

        messageLabel = new JLabel();
        messageLabel.putClientProperty("html.disable", Boolean.TRUE);
        panel.add(messageLabel, BorderLayout.CENTER);

        dismissButton = new JButton(dismissLabel);
        dismissButton.setOpaque(true);
        dismissButton.addActionListener(e -> {
            clear();
            if (onDismiss != null) {
                onDismiss.run();
            }
        });
        panel.add(dismissButton, BorderLayout.EAST);

        applyColors(colors);
        panel.setVisible(false);
    }

    /**
     * Shows the banner with the supplied localized error message.
     *
     * @param message localized error message to display
     */
    void show(final String message) {
        applyColors(TurboismThemeTokens.errorBanner());
        messageLabel.setText(message);
        panel.setVisible(true);
    }

    /**
     * Clears the error message and hides the banner if visible.
     *
     * @return {@code true} when the banner transitioned from visible to hidden
     */
    boolean clear() {
        if (!panel.isVisible()) {
            return false;
        }
        messageLabel.setText("");
        panel.setVisible(false);
        return true;
    }

    JPanel panel() {
        return panel;
    }

    JLabel messageLabel() {
        return messageLabel;
    }

    JButton dismissButton() {
        return dismissButton;
    }

    private void applyColors(final TurboismThemeTokens.BannerColors colors) {
        panel.setBackground(colors.background());
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(colors.border()), BorderFactory.createEmptyBorder(6, 10, 6, 8)));
        messageLabel.setForeground(colors.foreground());
        dismissButton.setBackground(colors.background());
        dismissButton.setForeground(colors.foreground());
        dismissButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(colors.border()), BorderFactory.createEmptyBorder(2, 8, 2, 8)));
    }
}
