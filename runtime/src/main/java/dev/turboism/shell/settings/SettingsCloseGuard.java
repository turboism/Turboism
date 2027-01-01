package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.CoreDialogs;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;

/**
 * Shared close and cancel guard for settings dialogs that prompts before discarding unsaved edits.
 */
final class SettingsCloseGuard {

    /** User decision returned from the unsaved-changes confirmation prompt. */
    enum UnsavedDecision {
        SAVE_AND_CLOSE,
        DISCARD,
        KEEP_EDITING
    }

    /** Test seam for intercepting the unsaved-changes confirmation dialog. */
    @FunctionalInterface
    interface UnsavedPrompter {
        UnsavedDecision prompt(
                JDialog owner,
                String title,
                String message,
                String saveAndCloseLabel,
                String discardLabel,
                String keepEditingLabel);
    }

    static final String UNSAVED_HINT_KEY = "settings.unsaved.hint";
    static final String TITLE_KEY = "settings.unsaved.confirm.title";
    static final String MESSAGE_KEY = "settings.unsaved.confirm.message";
    static final String SAVE_AND_CLOSE_KEY = "settings.unsaved.confirm.save-and-close";
    static final String DISCARD_KEY = "settings.unsaved.confirm.discard";
    static final String KEEP_EDITING_KEY = "settings.unsaved.confirm.keep-editing";
    static final String ESCAPE_ACTION_KEY = "turboism.settings.close-guard.escape";

    private static final int OPTION_SAVE_AND_CLOSE = 0;
    private static final int OPTION_DISCARD = 1;

    private static volatile UnsavedPrompter testPrompter;

    private SettingsCloseGuard() {}

    /** Registers a test prompter to intercept unsaved-changes close confirmation dialogs. */
    static void setTestPrompter(final UnsavedPrompter prompter) {
        testPrompter = Objects.requireNonNull(prompter, "prompter");
    }

    /** Clears the test prompter for unsaved-changes close confirmation dialogs. */
    static void clearTestPrompter() {
        testPrompter = null;
    }

    /**
     * Installs {@link WindowConstants#DO_NOTHING_ON_CLOSE}, a {@code windowClosing} listener, and a
     * {@link KeyEvent#VK_ESCAPE} root-pane binding on {@code dialog}.
     *
     * @param dialog settings dialog to protect
     * @param i18n localization provider for confirmation labels
     * @param isDirty supplies {@code true} when any persisted setting differs from its last saved value
     * @param onSaveAndClose commits edits and returns {@code true} only when validation and persistence succeed
     * @param onDismiss hides or disposes {@code dialog} once closing is allowed
     * @return guarded close runnable suitable for wiring to a Cancel button
     */
    static Runnable install(
            final JDialog dialog,
            final PluginLocalization i18n,
            final BooleanSupplier isDirty,
            final BooleanSupplier onSaveAndClose,
            final Runnable onDismiss) {
        Objects.requireNonNull(dialog, "dialog");
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(isDirty, "isDirty");
        Objects.requireNonNull(onSaveAndClose, "onSaveAndClose");
        Objects.requireNonNull(onDismiss, "onDismiss");

        final AtomicBoolean closing = new AtomicBoolean(false);
        final AtomicBoolean dismissed = new AtomicBoolean(false);
        final Runnable dismissOnce = () -> {
            dismissed.set(true);
            onDismiss.run();
        };
        final Runnable guardedClose = () -> {
            if (dismissed.get() || !closing.compareAndSet(false, true)) {
                return;
            }
            try {
                attemptClose(dialog, i18n, isDirty, onSaveAndClose, dismissOnce);
            } finally {
                closing.set(false);
            }
        };
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                guardedClose.run();
            }

            @Override
            public void windowClosed(final WindowEvent event) {
                dismissed.set(true);
            }
        });
        if (dialog.getRootPane() != null) {
            dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
            dialog.getRootPane().getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
                private static final long serialVersionUID = 1L;

                @Override
                public void actionPerformed(final ActionEvent event) {
                    guardedClose.run();
                }
            });
        }
        return guardedClose;
    }

    /**
     * Dismisses {@code dialog} immediately when clean, or prompts to save, discard, or keep editing
     * when unsaved changes exist.
     */
    static void attemptClose(
            final JDialog dialog,
            final PluginLocalization i18n,
            final BooleanSupplier isDirty,
            final BooleanSupplier onSaveAndClose,
            final Runnable onDismiss) {
        if (!dialog.isDisplayable()) {
            return;
        }
        if (!isDirty.getAsBoolean()) {
            onDismiss.run();
            return;
        }
        final UnsavedDecision decision = promptUnsavedChanges(dialog, i18n);
        switch (decision) {
            case SAVE_AND_CLOSE -> {
                if (onSaveAndClose.getAsBoolean()) {
                    onDismiss.run();
                }
            }
            case DISCARD -> onDismiss.run();
            case KEEP_EDITING -> {
                // Keep the dialog open with unsaved edits intact.
            }
        }
    }

    private static UnsavedDecision promptUnsavedChanges(final JDialog owner, final PluginLocalization i18n) {
        final String title = i18n.text(TITLE_KEY);
        final String message = i18n.text(MESSAGE_KEY);
        final String saveAndClose = i18n.text(SAVE_AND_CLOSE_KEY);
        final String discard = i18n.text(DISCARD_KEY);
        final String keepEditing = i18n.text(KEEP_EDITING_KEY);
        final UnsavedPrompter prompter = testPrompter;
        if (prompter != null) {
            final UnsavedDecision decision = prompter.prompt(owner, title, message, saveAndClose, discard, keepEditing);
            return decision != null ? decision : UnsavedDecision.KEEP_EDITING;
        }
        final Object[] options = {saveAndClose, discard, keepEditing};
        final int choice = CoreDialogs.warningOptions(owner, title, message, options, keepEditing);
        return switch (choice) {
            case OPTION_SAVE_AND_CLOSE -> UnsavedDecision.SAVE_AND_CLOSE;
            case OPTION_DISCARD -> UnsavedDecision.DISCARD;
            default -> UnsavedDecision.KEEP_EDITING;
        };
    }
}
