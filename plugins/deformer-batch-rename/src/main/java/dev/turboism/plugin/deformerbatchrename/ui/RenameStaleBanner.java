package dev.turboism.plugin.deformerbatchrename.ui;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Non-blocking warning banner displayed at the top of the batch-rename workbench when the active
 * model changes externally, when a commit detects snapshot drift, or when no model is open.
 */
public final class RenameStaleBanner extends JPanel {
    private final transient PluginLocalization i18n;
    private final transient JLabel messageLabel = new JLabel();
    private final transient JButton refreshButton;
    private transient boolean refreshing;

    RenameStaleBanner(final PluginLocalization i18n, final Runnable onRefresh) {
        super(new BorderLayout(10, 0));
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(onRefresh, "onRefresh");
        this.refreshButton = new JButton(i18n.text("button.refresh"));
        this.refreshButton.addActionListener(e -> onRefresh.run());

        setOpaque(true);
        applyTheme();

        add(messageLabel, BorderLayout.CENTER);
        add(refreshButton, BorderLayout.EAST);
        setVisible(false);
    }

    /** Applies the current host theme's warning banner colors. */
    void applyTheme() {
        final TurboismThemeTokens.BannerColors colors = TurboismThemeTokens.warningBanner();
        setBackground(colors.background());
        messageLabel.setForeground(colors.foreground());
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(colors.border()), BorderFactory.createEmptyBorder(6, 10, 6, 10)));
    }

    /** Shows the banner with the localized message for {@code messageKey}. */
    void showBanner(final String messageKey) {
        applyTheme();
        final String text = i18n.text(messageKey);
        messageLabel.setText(text);
        messageLabel.setToolTipText(text);
        setVisible(true);
        revalidate();
        repaint();
    }

    /** Hides the banner and resets refreshing button state. */
    public void hideBanner() {
        setRefreshing(false);
        setVisible(false);
        revalidate();
        repaint();
    }

    /** Toggles whether a background snapshot refresh is currently in flight. */
    void setRefreshing(final boolean inFlight) {
        this.refreshing = inFlight;
        refreshButton.setEnabled(!inFlight);
        refreshButton.setText(i18n.text(inFlight ? "button.refreshing" : "button.refresh"));
    }

    boolean isRefreshing() {
        return refreshing;
    }

    /**
     * Returns the banner message label.
     *
     * @return banner message label
     */
    public JLabel messageLabel() {
        return messageLabel;
    }

    /**
     * Returns the in-place refresh button.
     *
     * @return refresh button
     */
    public JButton refreshButton() {
        return refreshButton;
    }
}
