package dev.turboism.shell;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.UIManager;

/**
 * Shared footer bar for settings dialogs combining an inline {@link ActionFeedback} status strip
 * with right-aligned Apply, styled primary OK, and Cancel buttons.
 */
final class SettingsFooterPanel extends JPanel {

    private static final int FEEDBACK_GAP = 4;
    private static final String DEFAULT_BUTTON_BG_KEY = "Button.default.background";
    private static final String DEFAULT_BUTTON_FG_KEY = "Button.default.foreground";
    private static final String BUTTON_TYPE_PROPERTY = "JButton.buttonType";
    private static final String BUTTON_TYPE_DEFAULT = "default";

    private final PluginLocalization i18n;
    private final ActionFeedback feedback;
    private final String idleHintText;
    private final JButton applyButton;
    private final JButton okButton;
    private final JButton cancelButton;
    private boolean dirty;

    SettingsFooterPanel(
            final JDialog target,
            final PluginLocalization i18n,
            final ActionFeedback feedback,
            final BooleanSupplier onApply,
            final BooleanSupplier onOk,
            final Runnable onDismiss) {
        this(target, i18n, feedback, onApply, onOk, onDismiss, onDismiss);
    }

    SettingsFooterPanel(
            final JDialog target,
            final PluginLocalization i18n,
            final ActionFeedback feedback,
            final BooleanSupplier onApply,
            final BooleanSupplier onOk,
            final Runnable onDismiss,
            final Runnable onCancel) {
        super(new BorderLayout(0, FEEDBACK_GAP));
        Objects.requireNonNull(target, "target");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
        Objects.requireNonNull(onApply, "onApply");
        Objects.requireNonNull(onOk, "onOk");
        Objects.requireNonNull(onDismiss, "onDismiss");
        Objects.requireNonNull(onCancel, "onCancel");

        final String initialStatus = feedback.statusText();
        this.idleHintText = initialStatus != null && !initialStatus.isBlank() ? initialStatus : "";
        this.applyButton = new JButton(i18n.text("common.apply"));
        this.applyButton.setEnabled(false);
        this.okButton = new JButton(i18n.text("common.ok"));
        this.cancelButton = new JButton(i18n.text("common.cancel"));
        stylePrimaryConfirmButton(target, okButton);

        applyButton.addActionListener(ignored -> {
            final boolean unused = onApply.getAsBoolean();
        });
        okButton.addActionListener(ignored -> {
            if (onOk.getAsBoolean()) {
                onDismiss.run();
            }
        });
        cancelButton.addActionListener(ignored -> onCancel.run());

        final JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttonPanel.add(applyButton);
        buttonPanel.add(okButton);
        buttonPanel.add(cancelButton);

        add(this.feedback, BorderLayout.NORTH);
        add(buttonPanel, BorderLayout.SOUTH);
    }

    /** Updates Apply button enablement and inline unsaved-changes hint based on form dirty state. */
    void setDirty(final boolean dirty) {
        final boolean wasDirty = this.dirty;
        this.dirty = dirty;
        applyButton.setEnabled(dirty);
        final String unsavedHint = i18n.text(SettingsCloseGuard.UNSAVED_HINT_KEY);
        if (dirty) {
            if (!feedback.isErrorTone()) {
                feedback.showIdle(unsavedHint);
            }
        } else if ((wasDirty && feedback.isErrorTone())
                || (feedback.isIdleTone() && Objects.equals(feedback.statusText(), unsavedHint))) {
            feedback.showIdle(idleHintText);
        }
    }

    boolean isDirty() {
        return dirty;
    }

    ActionFeedback feedback() {
        return feedback;
    }

    JButton applyButton() {
        return applyButton;
    }

    JButton okButton() {
        return okButton;
    }

    JButton cancelButton() {
        return cancelButton;
    }

    static void stylePrimaryConfirmButton(final JDialog target, final JButton button) {
        button.putClientProperty(BUTTON_TYPE_PROPERTY, BUTTON_TYPE_DEFAULT);
        if (target.getRootPane() != null) {
            target.getRootPane().setDefaultButton(button);
        }
        final Color defaultBg = UIManager.getColor(DEFAULT_BUTTON_BG_KEY);
        final Color defaultFg = UIManager.getColor(DEFAULT_BUTTON_FG_KEY);
        if (defaultBg != null) {
            button.setBackground(defaultBg);
            button.setForeground(defaultFg != null ? defaultFg : ShellThemeTokens.primaryActionForeground());
        } else {
            final boolean dark = ShellThemeTokens.isDark(button);
            button.setBackground(ShellThemeTokens.primaryActionBackground(dark));
            button.setForeground(ShellThemeTokens.primaryActionForeground(dark));
        }
    }
}
