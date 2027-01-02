package dev.turboism.shell.shared;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.UIManager;

/**
 * Reusable footer feedback bar combining a localized status label, a determinate or indeterminate
 * {@link JProgressBar}, contextual Cancel and Retry controls, and {@link UpdateFailureFormatter}
 * error formatting.
 */
public final class ActionFeedback extends JPanel {
    private enum Tone {
        IDLE,
        BUSY,
        SUCCESS,
        ERROR
    }

    /** Localization bundle used for feedback messages and button labels. */
    private final PluginLocalization i18n;
    /** Label displaying the current status text. */
    private final JLabel statusLabel;
    /** Progress bar shown during active operations. */
    private final JProgressBar progressBar;
    /** Optional contextual action button displayed alongside the status message. */
    private final JButton actionButton;
    /** Retry button shown when an error state provides a retry callback. */
    private final JButton retryButton;
    /** Cancel button shown when a busy state provides a cancellation callback. */
    private final JButton cancelButton;
    /** Current visual tone determining foreground and border styling. */
    private Tone tone = Tone.IDLE;
    /** Callback invoked when the contextual action button is clicked. */
    private Runnable actionHandler;
    /** Callback invoked when the cancel button is clicked. */
    private Runnable cancelAction;
    /** Callback invoked when the retry button is clicked. */
    private Runnable retryAction;

    /**
     * Creates a new {@link ActionFeedback} instance.
     *
     * @param i18n the i18n
     */
    public ActionFeedback(final PluginLocalization i18n) {
        super(new BorderLayout(8, 0));
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)));

        this.statusLabel = new JLabel(" ");

        this.progressBar = new JProgressBar(0, 100);
        this.progressBar.setIndeterminate(true);
        this.progressBar.setPreferredSize(new Dimension(140, 14));
        this.progressBar.setVisible(false);

        this.actionButton = new JButton();
        this.actionButton.setVisible(false);
        this.actionButton.setEnabled(false);
        this.actionButton.addActionListener(ignored -> {
            final Runnable action = actionHandler;
            if (action != null) {
                action.run();
            }
        });

        this.retryButton = new JButton(i18n.text("updates.install.retry"));
        this.retryButton.setVisible(false);
        this.retryButton.addActionListener(ignored -> {
            final Runnable action = retryAction;
            if (action != null) {
                action.run();
            }
        });

        this.cancelButton = new JButton(i18n.text("common.cancel"));
        this.cancelButton.setVisible(false);
        this.cancelButton.setEnabled(false);
        this.cancelButton.addActionListener(ignored -> {
            final Runnable action = cancelAction;
            if (action != null) {
                action.run();
            }
        });

        final JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        right.add(this.progressBar);
        right.add(this.actionButton);
        right.add(this.retryButton);
        right.add(this.cancelButton);

        add(this.statusLabel, BorderLayout.CENTER);
        add(right, BorderLayout.EAST);
        applyThemeColors();
    }
    /**
     * Displays a neutral idle status and hides progress and recovery controls.
     *
     * @param text the text
     */
    public void showIdle(final String text) {
        tone = Tone.IDLE;
        statusLabel.setText(nonEmpty(text));
        progressBar.setVisible(false);
        progressBar.setIndeterminate(false);
        clearActions();
        applyThemeColors();
    }
    /**
     * Displays a success status and hides progress and recovery controls.
     *
     * @param text the text
     */
    public void showSuccess(final String text) {
        showSuccess(text, null, null);
    }
    /**
     * Displays a success status with an optional contextual action button.
     *
     * @param text the text
     * @param actionLabel the action label
     * @param onAction the on action
     */
    public void showSuccess(final String text, final String actionLabel, final Runnable onAction) {
        tone = Tone.SUCCESS;
        statusLabel.setText(nonEmpty(text));
        progressBar.setVisible(false);
        progressBar.setIndeterminate(false);
        setCancelAction(null);
        setRetryAction(null);
        setAction(actionLabel, onAction);
        applyThemeColors();
    }
    /**
     * Displays an indeterminate busy state without a cancel action.
     *
     * @param text the text
     */
    public void showBusy(final String text) {
        showBusy(text, null);
    }
    /**
     * Displays an indeterminate busy state with an optional cancel action.
     *
     * @param text the text
     * @param onCancel the on cancel
     */
    public void showBusy(final String text, final Runnable onCancel) {
        tone = Tone.BUSY;
        statusLabel.setText(nonEmpty(text));
        progressBar.setIndeterminate(true);
        progressBar.setVisible(true);
        setAction(null, null);
        setCancelAction(onCancel);
        setRetryAction(null);
        applyThemeColors();
    }
    /**
     * Displays determinate progress (0..100) with an optional cancel action.
     *
     * @param text the text
     * @param percent the percent
     * @param onCancel the on cancel
     */
    public void showProgress(final String text, final int percent, final Runnable onCancel) {
        tone = Tone.BUSY;
        statusLabel.setText(nonEmpty(text));
        if (percent < 0) {
            progressBar.setIndeterminate(true);
        } else {
            progressBar.setIndeterminate(false);
            progressBar.setValue(Math.max(0, Math.min(100, percent)));
        }
        progressBar.setVisible(true);
        setAction(null, null);
        setCancelAction(onCancel);
        setRetryAction(null);
        applyThemeColors();
    }
    /**
     * Displays an already-formatted error message with an optional retry action.
     *
     * @param message the message
     * @param onRetry the on retry
     */
    public void showError(final String message, final Runnable onRetry) {
        showError(message, onRetry, null, null);
    }
    /**
     * Displays an already-formatted error message with an optional retry and contextual action.
     *
     * @param message the message
     * @param onRetry the on retry
     * @param actionLabel the action label
     * @param onAction the on action
     */
    public void showError(
            final String message, final Runnable onRetry, final String actionLabel, final Runnable onAction) {
        tone = Tone.ERROR;
        statusLabel.setText(nonEmpty(message));
        progressBar.setVisible(false);
        progressBar.setIndeterminate(false);
        setCancelAction(null);
        setRetryAction(onRetry);
        setAction(actionLabel, onAction);
        applyThemeColors();
    }
    /**
     * Formats a thrown exception via {@link UpdateFailureFormatter} and displays an error state.
     *
     * @param formatKey the format key
     * @param failure the failure
     * @param onRetry the on retry
     */
    public void showFailure(final String formatKey, final Throwable failure, final Runnable onRetry) {
        final String reason = UpdateFailureFormatter.format(i18n, failure);
        showError(formatError(formatKey, reason), onRetry);
    }
    /**
     * Renders a structured {@link OperationResult} using {@link ShellResultLocalizer}: cancellations
     * render in neutral idle tone, accepted results render in success tone, and rejected results
     * render in error tone with an optional retry action.
     * @param result the result
     * @param failureFormatKey the failure format key
     * @param onRetry the on retry
     */
    public void showOperationResult(
            final OperationResult result, final String failureFormatKey, final Runnable onRetry) {
        if (ShellResultLocalizer.isCancellation(result)) {
            showIdle(ShellResultLocalizer.formatCancellation(i18n, result));
            return;
        }
        if (result != null && result.accepted()) {
            showSuccess(ShellResultLocalizer.formatAccepted(i18n, result));
            return;
        }
        final String reason = ShellResultLocalizer.formatRejected(i18n, result);
        showError(formatError(failureFormatKey, reason), onRetry);
    }

    /**
     * Returns whether idle tone.
     *
     * @return the result
     */
    public boolean isIdleTone() {
        return tone == Tone.IDLE;
    }

    /**
     * Returns whether success tone.
     *
     * @return the result
     */
    public boolean isSuccessTone() {
        return tone == Tone.SUCCESS;
    }

    /**
     * Returns whether error tone.
     *
     * @return the result
     */
    public boolean isErrorTone() {
        return tone == Tone.ERROR;
    }

    /**
     * Sets cancel enabled.
     *
     * @param enabled the enabled
     */
    public void setCancelEnabled(final boolean enabled) {
        cancelButton.setEnabled(enabled);
    }

    /**
     * Handles status text.
     *
     * @return the result
     */
    public String statusText() {
        return statusLabel.getText();
    }

    /**
     * Handles status label.
     *
     * @return the result
     */
    public JLabel statusLabel() {
        return statusLabel;
    }

    /**
     * Handles progress bar.
     *
     * @return the result
     */
    public JProgressBar progressBar() {
        return progressBar;
    }

    /**
     * Handles action button.
     *
     * @return the result
     */
    public JButton actionButton() {
        return actionButton;
    }

    /**
     * Handles cancel button.
     *
     * @return the result
     */
    public JButton cancelButton() {
        return cancelButton;
    }

    /**
     * Handles retry button.
     *
     * @return the result
     */
    public JButton retryButton() {
        return retryButton;
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (statusLabel != null) {
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, ShellThemeTokens.borderColor()),
                    BorderFactory.createEmptyBorder(6, 12, 6, 12)));
            applyThemeColors();
        }
    }

    private String formatError(final String formatKey, final String reason) {
        if (formatKey == null || formatKey.isBlank()) {
            return reason;
        }
        final String template = i18n.text(formatKey);
        if (template.contains("{0}")) {
            return i18n.format(formatKey, reason);
        }
        return template + " " + reason;
    }

    private void clearActions() {
        setAction(null, null);
        setCancelAction(null);
        setRetryAction(null);
    }

    private void setAction(final String label, final Runnable onAction) {
        this.actionHandler = onAction;
        final boolean active = onAction != null && label != null && !label.isBlank();
        actionButton.setText(active ? label : "");
        actionButton.setVisible(active);
        actionButton.setEnabled(active);
    }

    private void setCancelAction(final Runnable onCancel) {
        this.cancelAction = onCancel;
        final boolean active = onCancel != null;
        cancelButton.setVisible(active);
        cancelButton.setEnabled(active);
    }

    private void setRetryAction(final Runnable onRetry) {
        this.retryAction = onRetry;
        final boolean active = onRetry != null;
        retryButton.setVisible(active);
        retryButton.setEnabled(active);
    }

    private void applyThemeColors() {
        final boolean dark = ShellThemeTokens.isDark(this);
        final Color defaultFg = UIManager.getColor("Label.foreground");
        final Color color =
                switch (tone) {
                    case IDLE -> ShellThemeTokens.mutedForeground(dark);
                    case BUSY -> defaultFg != null ? defaultFg : (dark ? Color.WHITE : Color.BLACK);
                    case SUCCESS -> ShellThemeTokens.successForeground(dark);
                    case ERROR -> ShellThemeTokens.errorForeground(dark);
                };
        statusLabel.setForeground(color);
    }

    private static String nonEmpty(final String text) {
        return text == null || text.isBlank() ? " " : text;
    }
}
