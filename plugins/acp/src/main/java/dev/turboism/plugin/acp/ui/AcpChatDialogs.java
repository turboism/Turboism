package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpPermissionFormatter;
import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.NativeCustomModelDiscovery;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.dialog.AcpGuideWindow;
import dev.turboism.plugin.acp.ui.dialog.AcpQuestionDialog;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

final class AcpChatDialogs {

    private static final long DIALOG_WAIT_MINUTES = 5L;
    private static final int CUSTOM_MODEL_BODY_TOP_PAD = 16;
    private static final int CUSTOM_MODEL_BODY_SIDE_PAD = 18;
    private static final int CUSTOM_MODEL_BODY_BOTTOM_PAD = 10;
    private static final int CUSTOM_MODEL_PROMPT_GAP = 8;
    private static final int CUSTOM_MODEL_ERROR_GAP = 6;
    private static final int CUSTOM_MODEL_BUTTON_GAP = 8;
    private static final int CUSTOM_MODEL_BUTTON_TOP_PAD = 10;
    private static final int CUSTOM_MODEL_BUTTON_BOTTOM_PAD = 6;
    private static final int CUSTOM_MODEL_BUTTON_SIDE_PAD = 10;
    private static final String ERROR_PLACEHOLDER = " ";
    private static final String DIALOG_CANCEL_NAME = CUSTOM_MODEL_DIALOG_NAME + ".cancel";
    private static final String DIALOG_CONFIRM_NAME = CUSTOM_MODEL_DIALOG_NAME + ".confirm";
    final AcpChatWindow window;
    private final List<JDialog> activeDialogs = new ArrayList<>();
    private AcpGuideWindow guideWindow;
    private Window guideOwner;

    AcpChatDialogs(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    AcpGuideWindow guideWindowForTesting() {
        return guideWindow;
    }

    void trackActiveDialog(final JDialog dialog) {
        if (dialog != null && !activeDialogs.contains(dialog)) {
            activeDialogs.add(dialog);
        }
    }

    void untrackActiveDialog(final JDialog dialog) {
        activeDialogs.remove(dialog);
    }

    void refreshActiveDialogs(final Consumer<Component> themeApplier) {
        for (JDialog dialog : List.copyOf(activeDialogs)) {
            themeApplier.accept(dialog.getContentPane());
        }
    }

    void repaintActiveDialogs() {
        for (JDialog dialog : List.copyOf(activeDialogs)) {
            dialog.repaint();
        }
    }

    void disposeActiveDialogs() {
        for (JDialog dialog : List.copyOf(activeDialogs)) {
            dialog.dispose();
        }
        activeDialogs.clear();
    }

    void disposeGuideWindow() {
        if (guideWindow != null) {
            guideWindow.dispose();
            guideWindow = null;
            guideOwner = null;
        }
    }

    /** Opens or focuses the ACP onboarding guide relative to the visible ACP frame. */
    void showGuide() {
        final Window anchor = window.agentFrame.isVisible()
                ? window.agentFrame
                : (window.settingsFrame.isVisible() ? window.settingsFrame : window.agentFrame);
        showGuide(anchor);
    }

    /**
     * Handles show guide.
     *
     * @param anchor the anchor
     */
    void showGuide(final Window anchor) {
        if (!window.acceptingEvents.get()) return;
        if (guideWindow != null && guideWindow.isShowing()) {
            guideWindow.focus();
            return;
        }
        if (guideWindow != null && guideOwner != anchor) {
            guideWindow.dispose();
            guideWindow = null;
        }
        if (guideWindow == null) {
            guideOwner = anchor;
            guideWindow = new AcpGuideWindow(anchor, window.localization, window.onGuideDismissed);
        }
        guideWindow.show();
    }

    AcpListener.PermissionDecision requestPermission(final AcpListener.PermissionRequest request) {
        if (!window.acceptingEvents.get() || request.cancellation().isCancelled())
            return AcpListener.PermissionDecision.CANCELLED;
        if (SwingUtilities.isEventDispatchThread()) return permissionDialog(request);
        final AtomicReference<AcpListener.PermissionDecision> decision =
                new AtomicReference<>(AcpListener.PermissionDecision.CANCELLED);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                decision.set(permissionDialog(request));
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                request.cancellation().cancel();
                return AcpListener.PermissionDecision.CANCELLED;
            }
        } catch (InterruptedException interrupted) {
            request.cancellation().cancel();
            Thread.currentThread().interrupt();
            return AcpListener.PermissionDecision.CANCELLED;
        }
        return request.cancellation().isCancelled() ? AcpListener.PermissionDecision.CANCELLED : decision.get();
    }

    AcpQuestion.Response requestQuestion(final AcpQuestion.Request request) {
        if (!window.acceptingEvents.get()
                || request == null
                || request.cancellation().isCancelled()) {
            return AcpQuestion.Response.CANCELLED;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            window.showAgentAndFront();
            window.taskbarAttention.request(window.agentFrame);
            return AcpQuestionDialog.show(window.agentFrame, window.localization, request);
        }
        final AtomicReference<AcpQuestion.Response> response = new AtomicReference<>(AcpQuestion.Response.CANCELLED);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (window.acceptingEvents.get() && !request.cancellation().isCancelled()) {
                    window.showAgentAndFront();
                    window.taskbarAttention.request(window.agentFrame);
                    response.set(AcpQuestionDialog.show(window.agentFrame, window.localization, request));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                request.cancellation().cancel();
                return AcpQuestion.Response.CANCELLED;
            }
        } catch (InterruptedException interrupted) {
            request.cancellation().cancel();
            Thread.currentThread().interrupt();
            return AcpQuestion.Response.CANCELLED;
        }
        return request.cancellation().isCancelled() ? AcpQuestion.Response.CANCELLED : response.get();
    }

    boolean confirmCustomCommand(final String command) {
        if (!window.acceptingEvents.get() || command == null || command.isBlank()) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return confirmCustomCommandDialog(command);
        }
        final AtomicBoolean approved = new AtomicBoolean(false);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (window.acceptingEvents.get()) {
                    approved.set(confirmCustomCommandDialog(command));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                return false;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        return approved.get();
    }

    JFrame resolveCustomCommandDialogOwner() {
        return resolveCustomCommandDialogOwner(
                window.settingsFrame.isVisible(), window.settingsFrame.isActive(), window.agentFrame.isVisible());
    }

    JFrame resolveCustomCommandDialogOwner(
            final boolean settingsVisible, final boolean settingsActive, final boolean agentVisible) {
        return settingsVisible && (settingsActive || !agentVisible) ? window.settingsFrame : window.agentFrame;
    }

    boolean confirmCustomCommandDialog(final String command) {
        final JFrame owner = resolveCustomCommandDialogOwner();
        if (owner == window.settingsFrame) {
            AcpChatLayoutBuilder.showAndFront(window.settingsFrame, null);
        } else {
            window.showAgentAndFront();
        }
        window.taskbarAttention.request(owner);
        final AtomicBoolean approved = new AtomicBoolean(false);
        final JDialog dialog = createCustomCommandDialog(owner, command, approved);
        if (dialog == null) return false;
        trackActiveDialog(dialog);
        try {
            dialog.setVisible(true);
            return approved.get();
        } finally {
            untrackActiveDialog(dialog);
            dialog.dispose();
        }
    }

    JDialog createCustomCommandDialog(final JFrame owner, final String command, final AtomicBoolean approved) {
        final String title = window.localization.text("confirm.custom-command.title");
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) return null;
        dialog.setName("turboism-acp.confirm-custom-command");
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setMinimumSize(new Dimension(CUSTOM_COMMAND_DIALOG_MINIMUM));

        final String displayCommand = sanitizeCustomCommandForDialog(command);
        final JPanel body = new JPanel();
        body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(16, 18, 10, 18));

        final JLabel introLabel = new JLabel(window.localization.text("confirm.custom-command.intro"));
        introLabel.setName("turboism-acp.confirm-custom-command.intro");
        introLabel.putClientProperty("html.disable", true);
        introLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(introLabel);

        body.add(javax.swing.Box.createVerticalStrut(10));

        final JTextArea commandArea = new JTextArea(displayCommand);
        commandArea.setName("turboism-acp.confirm-custom-command.command");
        commandArea.setEditable(false);
        commandArea.setLineWrap(true);
        commandArea.setWrapStyleWord(false);
        commandArea.setFont(new Font(
                Font.MONOSPACED, Font.PLAIN, Math.max(11, commandArea.getFont().getSize() - 1)));
        commandArea.setMargin(new Insets(8, 8, 8, 8));
        commandArea.setCaretPosition(0);

        final JScrollPane commandScroll = new JScrollPane(
                commandArea, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        commandScroll.setName("turboism-acp.confirm-custom-command.scroll");
        commandScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        commandScroll.setBorder(AcpThemeControls.dynamicLineBorder());
        AcpThemeControls.configureScrollPane(commandScroll, true);
        commandScroll.setPreferredSize(new Dimension(CUSTOM_COMMAND_SCROLL_WIDTH, CUSTOM_COMMAND_SCROLL_HEIGHT));
        body.add(commandScroll);

        body.add(javax.swing.Box.createVerticalStrut(10));

        final JLabel questionLabel = new JLabel(window.localization.text("confirm.custom-command.question"));
        questionLabel.setName("turboism-acp.confirm-custom-command.question");
        questionLabel.putClientProperty("html.disable", true);
        questionLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(questionLabel);

        final JButton cancelButton = new JButton(window.localization.text("confirm.custom-command.cancel"));
        cancelButton.setName("turboism-acp.confirm-custom-command.cancel");
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final JButton confirmButton = new JButton(window.localization.text("confirm.custom-command.confirm"));
        confirmButton.setName("turboism-acp.confirm-custom-command.confirm");
        AcpThemeControls.styleButton(confirmButton, AcpThemeControls.ButtonVariant.PRIMARY);
        confirmButton.addActionListener(ignored -> {
            approved.set(true);
            dialog.dispose();
        });

        final JPanel buttons =
                new JPanel(new FlowLayout(FlowLayout.RIGHT, CUSTOM_MODEL_BUTTON_GAP, CUSTOM_MODEL_BUTTON_TOP_PAD));
        buttons.setBorder(BorderFactory.createEmptyBorder(
                0, CUSTOM_MODEL_BUTTON_SIDE_PAD, CUSTOM_MODEL_BUTTON_BOTTOM_PAD, CUSTOM_MODEL_BUTTON_SIDE_PAD));
        buttons.add(cancelButton);
        buttons.add(confirmButton);

        final JPanel content = new JPanel(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (window.themeReady) SwingUtilities.invokeLater(() -> AcpWindowThemeSupport.applyThemeTree(this));
            }
        };
        content.add(body, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        AcpWindowThemeSupport.applyThemeTree(content);

        SwingDialogShortcuts.installEscapeToDispose(dialog);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(cancelButton);
        dialog.pack();
        ensureMinimumSize(dialog, new Dimension(CUSTOM_COMMAND_DIALOG_MINIMUM));
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    String promptCustomModelId() {
        if (!window.acceptingEvents.get()) return null;
        if (SwingUtilities.isEventDispatchThread()) return showCustomModelDialog();
        final AtomicReference<String> selected = new AtomicReference<>();
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (window.acceptingEvents.get()) selected.set(showCustomModelDialog());
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(DIALOG_WAIT_MINUTES, TimeUnit.MINUTES)) return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
        return selected.get();
    }

    String showCustomModelDialog() {
        final AtomicReference<String> selected = new AtomicReference<>();
        final JDialog dialog = createCustomModelDialog(window.agentFrame, selected);
        if (dialog == null) return null;
        try {
            dialog.setVisible(true);
            return selected.get();
        } finally {
            dialog.dispose();
        }
    }

    JDialog createCustomModelDialog(final JFrame owner, final AtomicReference<String> selected) {
        final String title = window.localization.text(CUSTOM_MODEL_TITLE);
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) return null;
        window.taskbarAttention.request(owner);
        dialog.setName(CUSTOM_MODEL_DIALOG_NAME);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setMinimumSize(CUSTOM_MODEL_DIALOG_MINIMUM);

        final JPanel body = new JPanel();
        body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
        body.setBorder(BorderFactory.createEmptyBorder(
                CUSTOM_MODEL_BODY_TOP_PAD,
                CUSTOM_MODEL_BODY_SIDE_PAD,
                CUSTOM_MODEL_BODY_BOTTOM_PAD,
                CUSTOM_MODEL_BODY_SIDE_PAD));

        final JLabel prompt = new JLabel(window.localization.text(CUSTOM_MODEL_PROMPT));
        prompt.setName(CUSTOM_MODEL_PROMPT_NAME);
        prompt.putClientProperty("html.disable", true);
        prompt.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(prompt);
        body.add(javax.swing.Box.createVerticalStrut(CUSTOM_MODEL_PROMPT_GAP));

        final JTextField input = new JTextField(CUSTOM_MODEL_INPUT_COLUMNS);
        input.setName(CUSTOM_MODEL_INPUT_NAME);
        input.setAlignmentX(Component.LEFT_ALIGNMENT);
        AcpThemeControls.styleTextField(input);
        body.add(input);
        body.add(javax.swing.Box.createVerticalStrut(CUSTOM_MODEL_ERROR_GAP));

        final JLabel error = new JLabel(ERROR_PLACEHOLDER);
        error.setName(CUSTOM_MODEL_ERROR_NAME);
        error.putClientProperty("html.disable", true);
        error.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
        error.setForeground(AcpChatTheme.error());
        error.setAlignmentX(Component.LEFT_ALIGNMENT);
        body.add(error);

        final JButton cancelButton = new JButton(window.localization.text(CUSTOM_MODEL_CANCEL));
        cancelButton.setName(DIALOG_CANCEL_NAME);
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final JButton confirmButton = new JButton(window.localization.text(CUSTOM_MODEL_CONFIRM));
        confirmButton.setName(DIALOG_CONFIRM_NAME);
        AcpThemeControls.styleButton(confirmButton, AcpThemeControls.ButtonVariant.PRIMARY);
        final Runnable submit = () -> {
            final String candidate = input.getText().strip();
            if (!NativeCustomModelDiscovery.isValidModelId(candidate)) {
                error.setText(window.localization.text(CUSTOM_MODEL_INVALID));
                input.requestFocusInWindow();
                return;
            }
            selected.set(candidate);
            dialog.dispose();
        };
        confirmButton.addActionListener(ignored -> submit.run());
        input.addActionListener(ignored -> submit.run());

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        buttons.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
        buttons.add(cancelButton);
        buttons.add(confirmButton);

        final JPanel content = new JPanel(new BorderLayout()) {
            @Override
            public void updateUI() {
                super.updateUI();
                if (window.themeReady) SwingUtilities.invokeLater(() -> AcpWindowThemeSupport.applyThemeTree(this));
            }
        };
        content.add(body, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        AcpWindowThemeSupport.applyThemeTree(content);

        SwingDialogShortcuts.installEscapeToDispose(dialog);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(confirmButton);
        dialog.pack();
        ensureMinimumSize(dialog, CUSTOM_MODEL_DIALOG_MINIMUM);
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    static String sanitizeCustomCommandForDialog(final String command) {
        final StringBuilder sanitized = new StringBuilder(command.length());
        for (int i = 0; i < command.length(); i++) {
            final char ch = command.charAt(i);
            if (ch == '\r') {
                sanitized.append("\\r");
            } else if (ch == '\n') {
                sanitized.append("\\n");
            } else if (ch == '\t') {
                sanitized.append("\\t");
            } else if (Character.isISOControl(ch)) {
                sanitized.append(String.format("\\u%04x", (int) ch));
            } else {
                sanitized.append(ch);
            }
        }
        return sanitized.toString();
    }

    void confirmCheckpointRollbackAsync(final TurnCheckpointState checkpoint, final Consumer<Boolean> onResult) {
        if (onResult == null) {
            return;
        }
        if (!window.acceptingEvents.get() || checkpoint == null) {
            onResult.accept(false);
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            onResult.accept(confirmCheckpointRollbackDialog(checkpoint));
            return;
        }
        SwingUtilities.invokeLater(
                () -> onResult.accept(window.acceptingEvents.get() && confirmCheckpointRollbackDialog(checkpoint)));
    }

    boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
        if (!window.acceptingEvents.get() || checkpoint == null) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return confirmCheckpointRollbackDialog(checkpoint);
        }
        final AtomicBoolean approved = new AtomicBoolean(false);
        final CountDownLatch settled = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                if (window.acceptingEvents.get()) {
                    approved.set(confirmCheckpointRollbackDialog(checkpoint));
                }
            } finally {
                settled.countDown();
            }
        });
        try {
            if (!settled.await(5, TimeUnit.MINUTES)) {
                return false;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        return approved.get();
    }

    boolean confirmCheckpointRollbackDialog(final TurnCheckpointState checkpoint) {
        window.showAgentAndFront();
        window.taskbarAttention.request(window.agentFrame);
        final String title = window.localization.text("confirm.checkpoint-rollback.title");
        final String message = window.localization.format(
                "confirm.checkpoint-rollback.message", checkpoint.stepCount(), checkpoint.subsequentSteps());
        final String confirmLabel = window.localization.text("confirm.checkpoint-rollback.confirm");
        final String cancelLabel = window.localization.text("confirm.checkpoint-rollback.cancel");
        final Object[] options = {confirmLabel, cancelLabel};
        final int choice = JOptionPane.showOptionDialog(
                window.agentFrame,
                message,
                title,
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                cancelLabel);
        return choice == 0;
    }

    boolean confirmDiscardQuickCommandChanges() {
        final String title = window.localization.text("quick.unsaved.title");
        final String message = window.localization.text("quick.unsaved.message");
        final String discardLabel = window.localization.text("quick.unsaved.discard");
        final String keepEditingLabel = window.localization.text("quick.unsaved.keep-editing");
        final Object[] options = {discardLabel, keepEditingLabel};
        final int choice = JOptionPane.showOptionDialog(
                window.agentFrame,
                message,
                title,
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                keepEditingLabel);
        return choice == 0;
    }

    void offerAuthMethods() {
        if (window.authMethods.isEmpty()) return;
        if (window.authMethods.size() == 1) {
            window.onAuthenticate.accept(window.authMethods.get(0).id());
            return;
        }
        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        for (AcpAuthMethod method : window.authMethods) {
            menu.addChoice(method.displayName(), false, null, () -> window.onAuthenticate.accept(method.id()));
        }
        AcpThemeControls.showPopup(window.authenticate, menu.finish());
    }

    AcpListener.PermissionDecision permissionDialog(final AcpListener.PermissionRequest request) {
        try {
            return showPermissionDialog(request);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            return AcpListener.PermissionDecision.CANCELLED;
        }
    }

    AcpListener.PermissionDecision showPermissionDialog(final AcpListener.PermissionRequest request) {
        if (!window.acceptingEvents.get() || request.cancellation().isCancelled())
            return AcpListener.PermissionDecision.CANCELLED;
        window.taskbarAttention.request(window.agentFrame);
        window.showAgentAndFront();
        final AtomicReference<AcpListener.PermissionDecision> decision =
                new AtomicReference<>(AcpListener.PermissionDecision.CANCELLED);
        final JDialog dialog =
                TurboismWindowFactory.dialog(window.agentFrame, window.localization.text("permission.title"), true);
        if (dialog == null) return AcpListener.PermissionDecision.CANCELLED;
        trackActiveDialog(dialog);
        final var cancellation = request.cancellation().onCancel(() -> SwingUtilities.invokeLater(dialog::dispose));
        AcpThemeControls.CollapsibleStripPanel detailContainer = null;
        try {
            if (request.cancellation().isCancelled()) return AcpListener.PermissionDecision.CANCELLED;
            dialog.setName("turboism-acp.permission");
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            dialog.setMinimumSize(permissionDialogMinimum());

            final AcpPermissionFormatter.FormattedPermission formatted =
                    AcpPermissionFormatter.format(window.localization, request);
            final JPanel body = new JPanel();
            body.setLayout(new javax.swing.BoxLayout(body, javax.swing.BoxLayout.Y_AXIS));
            body.setBorder(BorderFactory.createEmptyBorder(16, 18, 10, 18));

            final JLabel headline = new JLabel(formatted.headline());
            headline.putClientProperty("html.disable", true);
            headline.setFont(
                    headline.getFont().deriveFont(Font.BOLD, headline.getFont().getSize2D() + 1.5F));
            headline.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(headline);

            if (!formatted.toolBadge().isEmpty()) {
                body.add(javax.swing.Box.createVerticalStrut(4));
                final JLabel badge = new JLabel(formatted.toolBadge());
                badge.putClientProperty("html.disable", true);
                badge.setFont(new Font(
                        Font.MONOSPACED,
                        Font.PLAIN,
                        Math.max(11, badge.getFont().getSize() - 1)));
                badge.setForeground(AcpChatTheme.muted());
                badge.setAlignmentX(Component.LEFT_ALIGNMENT);
                body.add(badge);
            }

            if (!formatted.summaryRows().isEmpty()) {
                body.add(javax.swing.Box.createVerticalStrut(12));
                final JPanel summaryCard = new JPanel(new GridBagLayout());
                summaryCard.setAlignmentX(Component.LEFT_ALIGNMENT);
                summaryCard.setBackground(AcpChatTheme.surface());
                summaryCard.setBorder(BorderFactory.createCompoundBorder(
                        AcpThemeControls.dynamicLineBorder(), BorderFactory.createEmptyBorder(8, 10, 8, 10)));
                int rowIndex = 0;
                for (AcpPermissionFormatter.SummaryRow row : formatted.summaryRows()) {
                    final GridBagConstraints keyGc = new GridBagConstraints();
                    keyGc.gridx = 0;
                    keyGc.gridy = rowIndex;
                    keyGc.anchor = GridBagConstraints.NORTHWEST;
                    keyGc.insets = new Insets(2, 0, 2, 12);
                    final JLabel keyLabel = new JLabel(row.label());
                    keyLabel.putClientProperty("html.disable", true);
                    keyLabel.setForeground(AcpChatTheme.muted());
                    summaryCard.add(keyLabel, keyGc);

                    final GridBagConstraints valGc = new GridBagConstraints();
                    valGc.gridx = 1;
                    valGc.gridy = rowIndex;
                    valGc.weightx = 1;
                    valGc.fill = GridBagConstraints.HORIZONTAL;
                    valGc.anchor = GridBagConstraints.NORTHWEST;
                    valGc.insets = new Insets(2, 0, 2, 0);
                    final JLabel valLabel = new JLabel(row.value());
                    valLabel.putClientProperty("html.disable", true);
                    valLabel.setForeground(AcpChatTheme.foreground());
                    summaryCard.add(valLabel, valGc);
                    rowIndex++;
                }
                body.add(summaryCard);
            }

            if (!formatted.rawDetails().isBlank()) {
                body.add(javax.swing.Box.createVerticalStrut(8));
                final JTextArea details = new JTextArea(formatted.rawDetails());
                details.setEditable(false);
                details.setLineWrap(true);
                details.setWrapStyleWord(false);
                details.setFont(new Font(
                        Font.MONOSPACED,
                        Font.PLAIN,
                        Math.max(11, details.getFont().getSize() - 1)));
                details.setMargin(new Insets(8, 8, 8, 8));
                details.setCaretPosition(0);
                final JScrollPane detailScroll = new JScrollPane(
                        details, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
                detailScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
                detailScroll.setBorder(AcpThemeControls.dynamicLineBorder());
                AcpThemeControls.configureScrollPane(detailScroll, true);
                detailScroll.setPreferredSize(new Dimension(440, PERMISSION_DETAIL_SCROLL_HEIGHT));
                final boolean initiallyVisible = formatted.summaryRows().isEmpty();
                final AcpThemeControls.CollapsibleStripPanel detailsWrap =
                        new AcpThemeControls.CollapsibleStripPanel(new BorderLayout());
                detailsWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
                detailsWrap.add(detailScroll, BorderLayout.CENTER);
                detailsWrap.setExpanded(initiallyVisible, 0, null);
                detailContainer = detailsWrap;

                final JButton toggleDetails = new JButton(window.localization.text(
                        initiallyVisible ? "permission.hide-details" : "permission.show-details"));
                toggleDetails.setAlignmentX(Component.LEFT_ALIGNMENT);
                AcpThemeControls.styleButton(toggleDetails, AcpThemeControls.ButtonVariant.GHOST);
                final boolean[] detailsExpanded = {initiallyVisible};
                toggleDetails.addActionListener(ignored -> {
                    final boolean nextVisible = !detailsExpanded[0];
                    detailsExpanded[0] = nextVisible;
                    toggleDetails.setText(window.localization.text(
                            nextVisible ? "permission.hide-details" : "permission.show-details"));
                    detailsWrap.setExpanded(nextVisible, AcpMotion.DETAILS_EXPAND_MS, () -> {
                        dialog.pack();
                        ensureMinimumSize(dialog, permissionDialogMinimum());
                    });
                });
                body.add(toggleDetails);
                body.add(javax.swing.Box.createVerticalStrut(4));
                body.add(detailsWrap);
            }

            final JButton reject = permissionButton(
                    "turboism-acp.permission.reject",
                    "permission.reject",
                    AcpListener.PermissionDecision.REJECT_ONCE,
                    AcpThemeControls.ButtonVariant.SECONDARY,
                    decision,
                    dialog);
            final JButton allowOnce = permissionButton(
                    "turboism-acp.permission.allow-once",
                    "permission.allow-once",
                    AcpListener.PermissionDecision.ALLOW_ONCE,
                    AcpThemeControls.ButtonVariant.SECONDARY,
                    decision,
                    dialog);
            final JButton allowSession = permissionButton(
                    "turboism-acp.permission.allow-session",
                    "permission.allow-session",
                    AcpListener.PermissionDecision.ALLOW_ALWAYS,
                    AcpThemeControls.ButtonVariant.PRIMARY,
                    decision,
                    dialog);
            if (request.options() != null) {
                final boolean canAllow = request.options().allowOnce() != null
                        || request.options().allowAlways() != null;
                allowOnce.setVisible(request.options().allowOnce() != null);
                allowSession.setVisible(canAllow);
                reject.setVisible(request.options().rejectOnce() != null);
            }
            final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
            buttons.setBorder(BorderFactory.createEmptyBorder(0, 10, 6, 10));
            buttons.add(reject);
            buttons.add(allowOnce);
            buttons.add(allowSession);

            final JPanel content = new JPanel(new BorderLayout()) {
                @Override
                public void updateUI() {
                    super.updateUI();
                    if (window.themeReady) SwingUtilities.invokeLater(() -> AcpWindowThemeSupport.applyThemeTree(this));
                }
            };
            content.add(body, BorderLayout.CENTER);
            content.add(buttons, BorderLayout.SOUTH);
            AcpWindowThemeSupport.applyThemeTree(content);
            if (!formatted.toolBadge().isEmpty()) {
                // Keep secondary muted contrast on the tool identifier after tree theming.
                for (Component child : body.getComponents()) {
                    if (child instanceof JLabel lbl && formatted.toolBadge().equals(lbl.getText())) {
                        lbl.setForeground(AcpChatTheme.muted());
                    }
                }
            }
            SwingDialogShortcuts.installEscapeToDispose(dialog);
            dialog.setContentPane(content);
            dialog.getRootPane().setDefaultButton(reject);
            dialog.pack();
            ensureMinimumSize(dialog, permissionDialogMinimum());
            dialog.setLocationRelativeTo(window.agentFrame);
            dialog.setVisible(true);
            return request.cancellation().isCancelled() ? AcpListener.PermissionDecision.CANCELLED : decision.get();
        } finally {
            if (detailContainer != null) detailContainer.stopAnimations();
            untrackActiveDialog(dialog);
            cancellation.close();
            dialog.dispose();
        }
    }

    JButton permissionButton(
            final String name,
            final String localizationKey,
            final AcpListener.PermissionDecision selected,
            final AcpThemeControls.ButtonVariant variant,
            final AtomicReference<AcpListener.PermissionDecision> decision,
            final JDialog dialog) {
        final JButton button = new JButton(window.localization.text(localizationKey));
        button.setName(name);
        AcpThemeControls.styleButton(button, variant);
        button.addActionListener(ignored -> {
            decision.set(selected);
            dialog.dispose();
        });
        return button;
    }

    static Dimension permissionDialogMinimum() {
        return new Dimension(PERMISSION_DIALOG_MINIMUM);
    }

    static void ensureMinimumSize(final Component component, final Dimension minimum) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(minimum, "minimum");
        component.setSize(
                Math.max(component.getWidth(), minimum.width), Math.max(component.getHeight(), minimum.height));
    }
}
