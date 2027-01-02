package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.UIManager;

/**
 * Shared footer bar for settings dialogs combining an inline {@link ActionFeedback} status strip,
 * an optional left-aligned reset-page-to-defaults button, and right-aligned Apply, styled primary
 * OK, and Cancel buttons.
 */
final class SettingsFooterPanel extends JPanel {

    static final String RESET_PAGE_BUTTON_NAME = "settings.reset-page";
    static final String RESET_PAGE_LABEL_KEY = "settings.reset-page";
    static final String RESET_PAGE_TOOLTIP_KEY = "settings.reset-page.tooltip";
    static final String RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY = "settings.reset-page.tooltip.already-default";
    static final String RESET_PAGE_TOOLTIP_NO_DEFAULTS_KEY = "settings.reset-page.tooltip.no-defaults";
    static final String RESET_PAGE_TITLE_KEY = "settings.reset-page.title";
    static final String RESET_PAGE_CONFIRM_KEY = "settings.reset-page.confirm";
    static final String RESET_PAGE_DONE_KEY = "settings.reset-page.done";

    private static final int FEEDBACK_GAP = 4;
    private static final String DEFAULT_BUTTON_BG_KEY = "Button.default.background";
    private static final String DEFAULT_BUTTON_FG_KEY = "Button.default.foreground";
    private static final String BUTTON_TYPE_PROPERTY = "JButton.buttonType";
    private static final String BUTTON_TYPE_DEFAULT = "default";
    private static final int CONFIRM_OPTION_RESET = 0;

    private static volatile ResetConfirmPrompter testResetConfirmPrompter;

    /** Page-level reset availability state driving button enablement and tooltip feedback. */
    enum ResetPageState {
        /** At least one setting on the active page differs from its declared default. */
        RESETTABLE,
        /** All settings with declared defaults on the active page already match their defaults. */
        ALREADY_DEFAULT,
        /** No settings on the active page declare a default value. */
        NO_DEFAULTS
    }

    /** Configuration for the optional page-level reset-to-defaults button. */
    record ResetPageConfig(Supplier<String> scopeName, Supplier<ResetPageState> resetState, Runnable onReset) {
        ResetPageConfig {
            Objects.requireNonNull(scopeName, "scopeName");
            Objects.requireNonNull(resetState, "resetState");
            Objects.requireNonNull(onReset, "onReset");
        }
    }

    /** Test seam for intercepting the page-level reset confirmation modal. */
    @FunctionalInterface
    interface ResetConfirmPrompter {
        boolean confirm(JDialog owner, String title, String message, String resetLabel, String cancelLabel);
    }

    /** Registers a test prompter to intercept page-level reset confirmation dialogs. */
    static void setTestResetConfirmPrompter(final ResetConfirmPrompter prompter) {
        testResetConfirmPrompter = Objects.requireNonNull(prompter, "prompter");
    }

    /** Clears the test prompter for page-level reset confirmation dialogs. */
    static void clearTestResetConfirmPrompter() {
        testResetConfirmPrompter = null;
    }

    private final PluginLocalization i18n;
    private final ActionFeedback feedback;
    private final String idleHintText;
    private final JButton resetDefaultsButton;
    private final ResetPageConfig resetPage;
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
        this(target, i18n, feedback, onApply, onOk, onDismiss, onDismiss, null);
    }

    SettingsFooterPanel(
            final JDialog target,
            final PluginLocalization i18n,
            final ActionFeedback feedback,
            final BooleanSupplier onApply,
            final BooleanSupplier onOk,
            final Runnable onDismiss,
            final Runnable onCancel) {
        this(target, i18n, feedback, onApply, onOk, onDismiss, onCancel, null);
    }

    SettingsFooterPanel(
            final JDialog target,
            final PluginLocalization i18n,
            final ActionFeedback feedback,
            final BooleanSupplier onApply,
            final BooleanSupplier onOk,
            final Runnable onDismiss,
            final Runnable onCancel,
            final ResetPageConfig resetPage) {
        super(new BorderLayout(0, FEEDBACK_GAP));
        Objects.requireNonNull(target, "target");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
        Objects.requireNonNull(onApply, "onApply");
        Objects.requireNonNull(onOk, "onOk");
        Objects.requireNonNull(onDismiss, "onDismiss");
        Objects.requireNonNull(onCancel, "onCancel");
        this.resetPage = resetPage;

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

        final JPanel rightButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        rightButtons.add(applyButton);
        rightButtons.add(okButton);
        rightButtons.add(cancelButton);

        final JPanel southRow;
        if (resetPage != null) {
            this.resetDefaultsButton = new JButton(i18n.text(RESET_PAGE_LABEL_KEY));
            this.resetDefaultsButton.setName(RESET_PAGE_BUTTON_NAME);
            this.resetDefaultsButton.addActionListener(ignored -> handleResetPageClick(target));
            refreshResetState();

            final JPanel leftButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
            leftButtons.add(this.resetDefaultsButton);

            southRow = new JPanel(new BorderLayout());
            southRow.add(leftButtons, BorderLayout.WEST);
            southRow.add(rightButtons, BorderLayout.EAST);
        } else {
            this.resetDefaultsButton = null;
            southRow = rightButtons;
        }

        add(this.feedback, BorderLayout.NORTH);
        add(southRow, BorderLayout.SOUTH);
    }

    private void handleResetPageClick(final JDialog target) {
        if (resetPage == null || resolveResetState() != ResetPageState.RESETTABLE) {
            refreshResetState();
            return;
        }
        final String scope = Objects.toString(resetPage.scopeName().get(), "").trim();
        final String title = i18n.text(RESET_PAGE_TITLE_KEY);
        final String message = i18n.format(RESET_PAGE_CONFIRM_KEY, scope);
        final String confirmLabel = i18n.text(RESET_PAGE_LABEL_KEY);
        final String cancelLabel = i18n.text("common.cancel");
        if (!confirmReset(target, title, message, confirmLabel, cancelLabel)) {
            return;
        }
        resetPage.onReset().run();
        refreshResetState();
        if (!feedback.isErrorTone()) {
            feedback.showIdle(i18n.format(RESET_PAGE_DONE_KEY, scope));
        }
    }

    private static boolean confirmReset(
            final JDialog owner,
            final String title,
            final String message,
            final String resetLabel,
            final String cancelLabel) {
        final ResetConfirmPrompter prompter = testResetConfirmPrompter;
        if (prompter != null) {
            return prompter.confirm(owner, title, message, resetLabel, cancelLabel);
        }
        final Object[] options = {resetLabel, cancelLabel};
        final int choice = CoreDialogs.warningOptions(owner, title, message, options, cancelLabel);
        return choice == CONFIRM_OPTION_RESET;
    }

    /** Updates Apply button enablement, inline unsaved-changes hint, and reset-page button state. */
    void setDirty(final boolean dirty) {
        final boolean wasDirty = this.dirty;
        this.dirty = dirty;
        applyButton.setEnabled(dirty);
        refreshResetState();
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

    /** Refreshes the enablement and tooltip of the optional reset-page-to-defaults button. */
    void refreshResetState() {
        if (resetDefaultsButton == null || resetPage == null) {
            return;
        }
        final ResetPageState state = resolveResetState();
        resetDefaultsButton.setEnabled(state == ResetPageState.RESETTABLE);
        final String tooltipKey =
                switch (state) {
                    case RESETTABLE -> RESET_PAGE_TOOLTIP_KEY;
                    case ALREADY_DEFAULT -> RESET_PAGE_TOOLTIP_ALREADY_DEFAULT_KEY;
                    case NO_DEFAULTS -> RESET_PAGE_TOOLTIP_NO_DEFAULTS_KEY;
                };
        resetDefaultsButton.setToolTipText(i18n.text(tooltipKey));
    }

    private ResetPageState resolveResetState() {
        return Objects.requireNonNullElse(resetPage.resetState().get(), ResetPageState.NO_DEFAULTS);
    }

    boolean isDirty() {
        return dirty;
    }

    ActionFeedback feedback() {
        return feedback;
    }

    JButton resetDefaultsButton() {
        return resetDefaultsButton;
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
