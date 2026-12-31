package dev.turboism.plugin.parametersync.ui;

import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Reusable themed modal confirmation and text-input dialogs for {@link ParameterSyncDialog}.
 *
 * <p>All dialogs are constructed through {@link TurboismWindowFactory#dialog(Window, String, boolean)}
 * and styled using {@link TurboismThemeTokens} so they adapt to both light and dark themes and
 * fail closed in headless environments.</p>
 */
final class ParameterSyncPromptDialogs {

    static final String CONFIRM_DIALOG_NAME = "parameter-sync.confirm-dialog";
    static final String CONFIRM_MESSAGE_NAME = "parameter-sync.confirm-dialog.message";
    static final String CONFIRM_OK_BUTTON_NAME = "parameter-sync.confirm-dialog.confirm";
    static final String CONFIRM_CANCEL_BUTTON_NAME = "parameter-sync.confirm-dialog.cancel";

    static final String INPUT_DIALOG_NAME = "parameter-sync.input-dialog";
    static final String INPUT_FIELD_NAME = "parameter-sync.input-dialog.field";
    static final String INPUT_ERROR_NAME = "parameter-sync.input-dialog.error";
    static final String INPUT_OK_BUTTON_NAME = "parameter-sync.input-dialog.confirm";
    static final String INPUT_CANCEL_BUTTON_NAME = "parameter-sync.input-dialog.cancel";

    private static final String ESCAPE_ACTION_KEY = "parameter-sync.prompt.escape";
    private static final Dimension CONFIRM_MIN_SIZE = new Dimension(380, 150);
    private static final Dimension INPUT_MIN_SIZE = new Dimension(380, 170);

    private ParameterSyncPromptDialogs() {}

    static boolean showConfirmDialog(
            final Window owner,
            final String title,
            final String message,
            final String confirmText,
            final String cancelText,
            final boolean destructive) {
        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final JDialog dialog =
                createConfirmDialog(owner, title, message, confirmText, cancelText, destructive, confirmed);
        if (dialog == null) {
            return false;
        }
        try {
            dialog.setVisible(true);
            return confirmed.get();
        } finally {
            dialog.dispose();
        }
    }

    static JDialog createConfirmDialog(
            final Window owner,
            final String title,
            final String message,
            final String confirmText,
            final String cancelText,
            final boolean destructive,
            final AtomicBoolean confirmed) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) {
            return null;
        }
        dialog.setName(CONFIRM_DIALOG_NAME);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);

        final Color surface = TurboismThemeTokens.surfaceBackground();
        final Color textPrimary = TurboismThemeTokens.textPrimary();

        final JPanel content = new JPanel(new BorderLayout(0, 14));
        content.setOpaque(true);
        content.setBackground(surface);
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));

        final JTextArea messageArea = new JTextArea(message == null ? "" : message);
        messageArea.setName(CONFIRM_MESSAGE_NAME);
        messageArea.setEditable(false);
        messageArea.setFocusable(false);
        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        messageArea.setOpaque(false);
        messageArea.setForeground(textPrimary);
        messageArea.setBorder(BorderFactory.createEmptyBorder());
        messageArea.setColumns(34);
        content.add(messageArea, BorderLayout.CENTER);

        final JButton cancelButton = new JButton(cancelText);
        cancelButton.setName(CONFIRM_CANCEL_BUTTON_NAME);
        styleSecondaryButton(cancelButton);
        cancelButton.addActionListener(e -> dialog.dispose());

        final JButton confirmButton = new JButton(confirmText);
        confirmButton.setName(CONFIRM_OK_BUTTON_NAME);
        if (destructive) {
            styleDestructiveButton(confirmButton);
        } else {
            stylePrimaryButton(confirmButton);
        }
        confirmButton.addActionListener(e -> {
            confirmed.set(true);
            dialog.dispose();
        });

        final JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttonRow.setOpaque(false);
        buttonRow.add(cancelButton);
        buttonRow.add(confirmButton);
        content.add(buttonRow, BorderLayout.SOUTH);

        bindEscapeToDispose(dialog);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(destructive ? cancelButton : confirmButton);
        dialog.pack();
        enforceMinimumSize(dialog, CONFIRM_MIN_SIZE);
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    static Optional<String> showTextInputDialog(
            final Window owner,
            final String title,
            final String prompt,
            final String initialValue,
            final String confirmText,
            final String cancelText,
            final String blankErrorText) {
        final AtomicReference<String> result = new AtomicReference<>();
        final JDialog dialog = createTextInputDialog(
                owner, title, prompt, initialValue, confirmText, cancelText, blankErrorText, result);
        if (dialog == null) {
            return Optional.empty();
        }
        try {
            dialog.setVisible(true);
            return Optional.ofNullable(result.get());
        } finally {
            dialog.dispose();
        }
    }

    static JDialog createTextInputDialog(
            final Window owner,
            final String title,
            final String prompt,
            final String initialValue,
            final String confirmText,
            final String cancelText,
            final String blankErrorText,
            final AtomicReference<String> result) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) {
            return null;
        }
        dialog.setName(INPUT_DIALOG_NAME);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);

        final Color surface = TurboismThemeTokens.surfaceBackground();
        final Color textPrimary = TurboismThemeTokens.textPrimary();

        final JPanel content = new JPanel(new BorderLayout(0, 12));
        content.setOpaque(true);
        content.setBackground(surface);
        content.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));

        final JPanel body = new JPanel();
        body.setOpaque(false);
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

        final JLabel promptLabel = new JLabel(prompt == null ? "" : prompt);
        promptLabel.putClientProperty("html.disable", Boolean.TRUE);
        promptLabel.setForeground(textPrimary);
        promptLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(promptLabel);
        body.add(Box.createVerticalStrut(8));

        final JTextField inputField = new JTextField(initialValue == null ? "" : initialValue, 28);
        inputField.setName(INPUT_FIELD_NAME);
        inputField.setAlignmentX(Component.LEFT_ALIGNMENT);
        inputField.setBackground(TurboismThemeTokens.inputBackground());
        inputField.setForeground(textPrimary);
        inputField.setCaretColor(textPrimary);
        inputField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        inputField.setMaximumSize(new Dimension(Integer.MAX_VALUE, inputField.getPreferredSize().height));
        inputField.selectAll();
        body.add(inputField);
        body.add(Box.createVerticalStrut(8));

        final TurboismThemeTokens.BannerColors errorColors = TurboismThemeTokens.errorBanner();
        final JLabel errorLabel = new JLabel(blankErrorText == null ? "" : blankErrorText);
        errorLabel.setName(INPUT_ERROR_NAME);
        errorLabel.putClientProperty("html.disable", Boolean.TRUE);
        errorLabel.setOpaque(true);
        errorLabel.setBackground(errorColors.background());
        errorLabel.setForeground(errorColors.foreground());
        errorLabel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(errorColors.border()), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        errorLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        errorLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, errorLabel.getPreferredSize().height));
        errorLabel.setVisible(false);
        body.add(errorLabel);
        body.add(Box.createVerticalGlue());

        content.add(body, BorderLayout.CENTER);

        final Runnable submit = () -> {
            final String raw = inputField.getText();
            if (raw == null || raw.isBlank()) {
                errorLabel.setText(blankErrorText == null ? "" : blankErrorText);
                errorLabel.setVisible(true);
                content.revalidate();
                content.repaint();
                dialog.pack();
                enforceMinimumSize(dialog, INPUT_MIN_SIZE);
                inputField.requestFocusInWindow();
                return;
            }
            result.set(raw.strip());
            dialog.dispose();
        };

        inputField.addActionListener(e -> submit.run());
        inputField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                clearInlineError(errorLabel, content);
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                clearInlineError(errorLabel, content);
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                clearInlineError(errorLabel, content);
            }
        });

        final JButton cancelButton = new JButton(cancelText);
        cancelButton.setName(INPUT_CANCEL_BUTTON_NAME);
        styleSecondaryButton(cancelButton);
        cancelButton.addActionListener(e -> dialog.dispose());

        final JButton confirmButton = new JButton(confirmText);
        confirmButton.setName(INPUT_OK_BUTTON_NAME);
        stylePrimaryButton(confirmButton);
        confirmButton.addActionListener(e -> submit.run());

        final JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttonRow.setOpaque(false);
        buttonRow.add(cancelButton);
        buttonRow.add(confirmButton);
        content.add(buttonRow, BorderLayout.SOUTH);

        bindEscapeToDispose(dialog);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(confirmButton);
        dialog.pack();
        enforceMinimumSize(dialog, INPUT_MIN_SIZE);
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    private static void clearInlineError(final JLabel errorLabel, final JPanel content) {
        if (errorLabel.isVisible()) {
            errorLabel.setVisible(false);
            content.revalidate();
            content.repaint();
        }
    }

    private static void bindEscapeToDispose(final JDialog dialog) {
        dialog.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
        dialog.getRootPane().getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent e) {
                dialog.dispose();
            }
        });
    }

    private static void enforceMinimumSize(final JDialog dialog, final Dimension minimum) {
        final Dimension packed = dialog.getSize();
        final Dimension target =
                new Dimension(Math.max(packed.width, minimum.width), Math.max(packed.height, minimum.height));
        dialog.setMinimumSize(minimum);
        dialog.setSize(target);
    }

    private static void stylePrimaryButton(final JButton button) {
        button.setOpaque(true);
        button.setBackground(TurboismThemeTokens.primaryActionBackground());
        button.setForeground(TurboismThemeTokens.primaryActionForeground());
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.primaryActionBackground()),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
    }

    private static void styleSecondaryButton(final JButton button) {
        button.setOpaque(true);
        button.setBackground(TurboismThemeTokens.secondaryActionBackground());
        button.setForeground(TurboismThemeTokens.secondaryActionForeground());
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
    }

    private static void styleDestructiveButton(final JButton button) {
        final TurboismThemeTokens.BannerColors colors = TurboismThemeTokens.errorBanner();
        button.setOpaque(true);
        button.setBackground(colors.background());
        button.setForeground(colors.foreground());
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.destructiveBorder()),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
    }
}
