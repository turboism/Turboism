package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;

/**
 * Compatibility fallback view shown on Cubism 5.0.00–5.0.06 or whenever
 * {@code ModelTemplateService} reports unavailable.
 */
public final class LegacyFallbackPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient JButton applyFileButton;
    private final transient JButton retryButton;
    private final transient JLabel statusLabel = new JLabel();

    /**
     * Creates the Cubism 5.0 compatibility fallback panel.
     *
     * @param text localization function
     * @param onApplyLegacyFile action triggered when the user chooses a {@code .cmo3} file to apply
     * @param onRetryDetection action triggered when the user retries full service detection
     */
    public LegacyFallbackPanel(
            final Function<String, String> text, final Runnable onApplyLegacyFile, final Runnable onRetryDetection) {
        super(new BorderLayout(0, 14));
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(onApplyLegacyFile, "onApplyLegacyFile");
        Objects.requireNonNull(onRetryDetection, "onRetryDetection");

        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));

        final TurboismThemeTokens.BannerColors info = TurboismThemeTokens.infoBanner();
        final JPanel noticeCard = new JPanel(new BorderLayout(0, 8));
        noticeCard.setBackground(info.background());
        noticeCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(info.border()), BorderFactory.createEmptyBorder(14, 16, 14, 16)));

        final JLabel titleLabel = new JLabel(text.apply("legacy.title"));
        titleLabel.setFont(
                titleLabel.getFont().deriveFont(Font.BOLD, titleLabel.getFont().getSize2D() + 2f));
        titleLabel.setForeground(info.foreground());

        final JTextArea bodyArea = new JTextArea(text.apply("legacy.description"));
        bodyArea.setEditable(false);
        bodyArea.setFocusable(false);
        bodyArea.setLineWrap(true);
        bodyArea.setWrapStyleWord(true);
        bodyArea.setOpaque(false);
        bodyArea.setForeground(info.foreground());
        bodyArea.setPreferredSize(new Dimension(540, 88));

        noticeCard.add(titleLabel, BorderLayout.NORTH);
        noticeCard.add(bodyArea, BorderLayout.CENTER);
        add(noticeCard, BorderLayout.NORTH);

        final JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        actionRow.setOpaque(false);
        applyFileButton = new JButton(text.apply("legacy.button.applyCmo3"));
        applyFileButton.addActionListener(e -> onApplyLegacyFile.run());
        retryButton = new JButton(text.apply("legacy.button.retry"));
        retryButton.addActionListener(e -> onRetryDetection.run());
        actionRow.add(applyFileButton);
        actionRow.add(retryButton);
        add(actionRow, BorderLayout.CENTER);

        statusLabel.setForeground(TurboismThemeTokens.textMuted());
        statusLabel.setText(text.apply("legacy.status.ready"));
        add(statusLabel, BorderLayout.SOUTH);
    }

    /**
     * Updates the status strip text and visual tone.
     *
     * @param message localized status message
     * @param warning {@code true} to highlight as a warning/error
     */
    public void setStatus(final String message, final boolean warning) {
        statusLabel.setText(message == null ? "" : message);
        statusLabel.setForeground(
                warning ? TurboismThemeTokens.warningBanner().foreground() : TurboismThemeTokens.textPrimary());
    }

    /**
     * Returns the current status strip text (primarily for tests).
     *
     * @return current status text
     */
    public String statusText() {
        return statusLabel.getText();
    }

    /**
     * Enables or disables the apply button while an asynchronous file request is in flight.
     *
     * @param busy {@code true} while awaiting file selection or command execution
     */
    public void setBusy(final boolean busy) {
        applyFileButton.setEnabled(!busy);
        retryButton.setEnabled(!busy);
    }
}
