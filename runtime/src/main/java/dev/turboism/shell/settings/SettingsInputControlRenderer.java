package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsControl;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.UIManager;

/** Renders declarative text, password, file-path, action, and note settings controls. */
public final class SettingsInputControlRenderer {

    private static final String DISABLED_LABEL_FOREGROUND_KEY = "Label.disabledForeground";
    private static final String CLEAR_BUTTON_SUFFIX = ".clear";
    private static final String ACTION_RESULT_SUFFIX = ".result";
    private static final String ACTION_RESULT_PANEL_SUFFIX = ".result-panel";
    private static final int ACTION_RESULT_GAP = 6;
    private static final int ACTION_RESULT_PADDING_V = 6;
    private static final int ACTION_RESULT_PADDING_H = 10;
    private static final int ACTION_RESULT_WRAP_WIDTH_PX = 340;
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final int FILE_PATH_GAP = 6;
    private static final float PROMINENT_NOTE_FONT_DELTA = 0.0f;
    private static final float STANDARD_NOTE_FONT_DELTA = 2.0f;

    /** Save outcome produced by a rendered settings input control. */
    public enum SaveStatus {
        /** Validation rejected the proposed value. */
        REJECTED,
        /** The control matched its last saved value. */
        UNCHANGED,
        /** The control persisted a new value. */
        SAVED
    }

    /**
     * Captures the save, focus, dirty-tracking, and reset callbacks for a rendered settings input control.
     *
     * @param saver persists edits and returns the save outcome
     * @param focusTarget primary focusable Swing component for validation error focus
     * @param isDirty supplies {@code true} when the control differs from its last saved value
     * @param hasDefault whether the control declares a default value
     * @param isDefault supplies {@code true} when the control currently matches its default value
     * @param resetAction resets the control UI to its default value
     */
    public record RenderedControl(
            Supplier<SaveStatus> saver,
            JComponent focusTarget,
            BooleanSupplier isDirty,
            boolean hasDefault,
            BooleanSupplier isDefault,
            BooleanSupplier resetAction) {

        /**
         * Returns a no-op rendered control descriptor for read-only or action controls.
         *
         * @return unchanged rendered control descriptor
         */
        public static RenderedControl unchanged() {
            return new RenderedControl(() -> SaveStatus.UNCHANGED, null, () -> false, false, () -> true, () -> false);
        }
    }

    /** Host callbacks supplied by {@code SettingsControlRenderer} for shell-package integration. */
    public interface Host {
        /**
         * Adds a form row to {@code panel} at {@code row}.
         *
         * @param panel target form panel
         * @param row zero-based row index
         * @param label leading caption component
         * @param input main input component
         * @param trailingAction optional trailing reset button, or {@code null}
         */
        void addFormRow(JPanel panel, int row, JComponent label, Component input, JComponent trailingAction);

        /**
         * Displays a validation rejection dialog to the user.
         *
         * @param owner parent dialog
         * @param decision rejected change decision
         */
        void showRejectedChange(JDialog owner, SettingsChangeDecision decision);

        /**
         * Runs an asynchronous settings action and delivers the inline result to {@code inlineResultConsumer}.
         *
         * @param owner parent dialog
         * @param label action display label
         * @param action settings action to start
         * @param inlineResultConsumer inline result callback
         */
        void runSettingsAction(
                JDialog owner,
                String label,
                SettingsAction action,
                Consumer<SettingsActionResult> inlineResultConsumer);

        /**
         * Resolves the border color for an inline action result banner.
         *
         * @param component banner component used for theme detection
         * @param succeeded whether the action succeeded
         * @return border color matching the current theme and outcome
         */
        Color actionResultBorderColor(JComponent component, boolean succeeded);

        /**
         * Escapes plain text for safe inclusion inside Swing HTML labels.
         *
         * @param raw plain text
         * @return HTML-escaped text
         */
        String escapeHtml(String raw);

        /**
         * Applies any framework-registered tooltip for {@code controlId} to {@code components}.
         *
         * @param controlId control identifier
         * @param components components receiving the tooltip
         */
        void applyControlTooltip(String controlId, JComponent... components);

        /**
         * Returns whether a localized tooltip exists for {@code controlId}.
         *
         * @param controlId control identifier
         * @return {@code true} if a localized tooltip is registered
         */
        boolean hasControlTooltip(String controlId);

        /**
         * Returns whether {@code noteId} should render with prominent note styling.
         *
         * @param noteId note control identifier
         * @return {@code true} for prominent notes
         */
        boolean isProminentNote(String noteId);
    }

    private SettingsInputControlRenderer() {}

    /**
     * Renders a declarative {@link SettingsControl.Text} control with validation and optional inline reset.
     *
     * @param owner parent settings dialog
     * @param panel target form panel
     * @param row zero-based row index
     * @param text declarative text control
     * @param notifyDirty dirty-state notification callback
     * @param i18n localization bundle
     * @param host shell host callbacks
     * @param graalVmPathContributionId control id receiving the GraalVM path placeholder
     * @param graalVmPathPlaceholderKey localization key for the GraalVM path placeholder
     * @return rendered control handle
     */
    public static RenderedControl renderTextControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Text text,
            final Runnable notifyDirty,
            final PluginLocalization i18n,
            final Host host,
            final String graalVmPathContributionId,
            final String graalVmPathPlaceholderKey) {
        final String initial = Objects.toString(text.binding().read(), "");
        final String[] lastSaved = {initial};
        final JTextField field = new JTextField(initial, text.columns());
        if (graalVmPathContributionId.equals(text.id())) {
            final String placeholder = i18n.text(graalVmPathPlaceholderKey);
            field.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, placeholder);
            field.setToolTipText(placeholder);
        }
        final Optional<String> declaredDefault = text.binding().defaultValue().map(v -> Objects.toString(v, ""));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> !hasDefault || Objects.equals(defaultValue, field.getText());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsResetControls.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || Objects.equals(defaultValue, field.getText())) {
                syncReset.run();
                return false;
            }
            final SettingsChangeDecision decision = text.validator().validate(field.getText(), defaultValue);
            if (!decision.accepted()) {
                host.showRejectedChange(owner, decision);
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        SettingsResetControls.attachDocumentDirtyListener(field.getDocument(), () -> {
            syncReset.run();
            notifyDirty.run();
        });
        final JLabel textLabel = new JLabel(text.label());
        if (hasDefault) {
            final JButton resetButton =
                    SettingsResetControls.createInlineResetButton(i18n, text.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            SettingsResetControls.installResetContextMenu(i18n, isDefault, resetAction, textLabel, field);
            host.addFormRow(panel, row, textLabel, field, resetButton);
        } else {
            host.addFormRow(panel, row, textLabel, field, null);
        }
        return new RenderedControl(
                () -> {
                    final String proposed = field.getText();
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return SaveStatus.UNCHANGED;
                    }
                    final SettingsChangeDecision decision = text.validator().validate(lastSaved[0], proposed);
                    if (!decision.accepted()) {
                        host.showRejectedChange(owner, decision);
                        return SaveStatus.REJECTED;
                    }
                    text.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return SaveStatus.SAVED;
                },
                field,
                () -> !Objects.equals(lastSaved[0], field.getText()),
                hasDefault,
                isDefault,
                resetAction);
    }

    /**
     * Renders a declarative {@link SettingsControl.Password} control with optional clear and inline reset buttons.
     *
     * @param owner parent settings dialog
     * @param panel target form panel
     * @param row zero-based row index
     * @param password declarative password control
     * @param notifyDirty dirty-state notification callback
     * @param i18n localization bundle
     * @param host shell host callbacks
     * @return rendered control handle
     */
    public static RenderedControl renderPasswordControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Password password,
            final Runnable notifyDirty,
            final PluginLocalization i18n,
            final Host host) {
        final String initial = Objects.toString(password.binding().read(), "");
        final String[] lastSaved = {initial};
        final JPasswordField field = new JPasswordField(initial, password.columns());
        field.setName(password.id());
        final Optional<String> declaredDefault =
                password.binding().defaultValue().map(v -> Objects.toString(v, ""));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> {
            if (!hasDefault) {
                return true;
            }
            final char[] raw = field.getPassword();
            try {
                return !SettingsResetControls.passwordDiffers(defaultValue, raw);
            } finally {
                Arrays.fill(raw, '\0');
            }
        };
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsResetControls.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault) {
                return false;
            }
            final char[] raw = field.getPassword();
            final String current;
            try {
                current = new String(raw);
            } finally {
                Arrays.fill(raw, '\0');
            }
            if (Objects.equals(defaultValue, current)) {
                syncReset.run();
                return false;
            }
            final SettingsChangeDecision decision = password.validator().validate(current, defaultValue);
            if (!decision.accepted()) {
                host.showRejectedChange(owner, decision);
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        final JButton resetButton = hasDefault
                ? SettingsResetControls.createInlineResetButton(i18n, password.id(), isDefault, resetAction)
                : null;
        resetButtonRef[0] = resetButton;
        final Component right;
        if (password.clearLabel().isPresent()) {
            final JButton clear = new JButton(password.clearLabel().orElseThrow());
            clear.setName(password.id() + CLEAR_BUTTON_SUFFIX);
            clear.setEnabled(!initial.isEmpty());
            final Runnable syncClearEnabled = () -> {
                clear.setEnabled(field.getDocument().getLength() > 0);
                syncReset.run();
                notifyDirty.run();
            };
            SettingsResetControls.attachDocumentDirtyListener(field.getDocument(), syncClearEnabled);
            clear.addActionListener(ignored -> {
                field.setText("");
                field.requestFocusInWindow();
            });
            final JPanel input = new JPanel(new BorderLayout(FILE_PATH_GAP, 0));
            input.setOpaque(false);
            input.add(field, BorderLayout.CENTER);
            input.add(clear, BorderLayout.EAST);
            right = input;
        } else {
            SettingsResetControls.attachDocumentDirtyListener(field.getDocument(), () -> {
                syncReset.run();
                notifyDirty.run();
            });
            right = field;
        }
        final JLabel passwordLabel = new JLabel(password.label());
        if (hasDefault) {
            SettingsResetControls.installResetContextMenu(i18n, isDefault, resetAction, passwordLabel, field);
        }
        host.addFormRow(panel, row, passwordLabel, right, resetButton);
        return new RenderedControl(
                () -> {
                    final char[] raw = field.getPassword();
                    final String proposed;
                    try {
                        proposed = new String(raw);
                    } finally {
                        Arrays.fill(raw, '\0');
                    }
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return SaveStatus.UNCHANGED;
                    }
                    final SettingsChangeDecision decision = password.validator().validate(lastSaved[0], proposed);
                    if (!decision.accepted()) {
                        host.showRejectedChange(owner, decision);
                        return SaveStatus.REJECTED;
                    }
                    password.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return SaveStatus.SAVED;
                },
                field,
                () -> {
                    final char[] raw = field.getPassword();
                    try {
                        return SettingsResetControls.passwordDiffers(lastSaved[0], raw);
                    } finally {
                        Arrays.fill(raw, '\0');
                    }
                },
                hasDefault,
                isDefault,
                resetAction);
    }

    /**
     * Renders a declarative {@link SettingsControl.FilePath} control with browse and optional inline reset buttons.
     *
     * @param panel target form panel
     * @param row zero-based row index
     * @param path declarative file-path control
     * @param notifyDirty dirty-state notification callback
     * @param i18n localization bundle
     * @param host shell host callbacks
     * @return rendered control handle
     */
    public static RenderedControl renderFilePathControl(
            final JPanel panel,
            final int row,
            final SettingsControl.FilePath path,
            final Runnable notifyDirty,
            final PluginLocalization i18n,
            final Host host) {
        final String initial = Objects.toString(path.binding().read(), "");
        final String[] lastSaved = {initial};
        final JTextField field = new JTextField(initial, path.columns());
        final Optional<String> declaredDefault = path.binding().defaultValue().map(v -> Objects.toString(v, ""));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> !hasDefault || Objects.equals(defaultValue, field.getText());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsResetControls.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || Objects.equals(defaultValue, field.getText())) {
                syncReset.run();
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        SettingsResetControls.attachDocumentDirtyListener(field.getDocument(), () -> {
            syncReset.run();
            notifyDirty.run();
        });
        final JButton browse = new JButton(path.browseLabel());
        browse.addActionListener(ignored -> path.browse().get().ifPresent(field::setText));
        final JPanel input = new JPanel(new BorderLayout(FILE_PATH_GAP, 0));
        input.setOpaque(false);
        input.add(field, BorderLayout.CENTER);
        final JLabel pathLabel = new JLabel(path.label());
        if (hasDefault) {
            final JButton resetButton =
                    SettingsResetControls.createInlineResetButton(i18n, path.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            SettingsResetControls.installResetContextMenu(i18n, isDefault, resetAction, pathLabel, field);
            final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILE_PATH_GAP, 0));
            trailing.setOpaque(false);
            trailing.add(browse);
            trailing.add(resetButton);
            input.add(trailing, BorderLayout.EAST);
        } else {
            input.add(browse, BorderLayout.EAST);
        }
        host.addFormRow(panel, row, pathLabel, input, null);
        return new RenderedControl(
                () -> {
                    final String proposed = field.getText();
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return SaveStatus.UNCHANGED;
                    }
                    path.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return SaveStatus.SAVED;
                },
                field,
                () -> !Objects.equals(lastSaved[0], field.getText()),
                hasDefault,
                isDefault,
                resetAction);
    }

    /**
     * Renders a declarative {@link SettingsControl.Action} button and inline result banner.
     *
     * @param owner parent settings dialog
     * @param panel target form panel
     * @param row zero-based row index
     * @param action declarative action control
     * @param host shell host callbacks
     * @return unchanged rendered control handle
     */
    public static RenderedControl renderActionControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Action action,
            final Host host) {
        final JButton button = new JButton(action.label());
        button.setName(action.id());
        final JLabel resultLabel = new JLabel();
        resultLabel.setName(action.id() + ACTION_RESULT_SUFFIX);
        final JPanel resultPanel = new JPanel(new BorderLayout());
        resultPanel.setName(action.id() + ACTION_RESULT_PANEL_SUFFIX);
        resultPanel.setOpaque(false);
        resultPanel.add(resultLabel, BorderLayout.CENTER);
        resultPanel.setVisible(false);

        final JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttonRow.setOpaque(false);
        buttonRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttonRow.add(button);

        final JPanel container = new JPanel();
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));
        container.setOpaque(false);
        container.add(buttonRow);
        container.add(Box.createVerticalStrut(ACTION_RESULT_GAP));
        resultPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        container.add(resultPanel);

        button.addActionListener(ignored -> host.runSettingsAction(owner, action.label(), action.action(), result -> {
            final Color borderColor = host.actionResultBorderColor(resultPanel, result.succeeded());
            resultPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderColor, 1),
                    BorderFactory.createEmptyBorder(
                            ACTION_RESULT_PADDING_V,
                            ACTION_RESULT_PADDING_H,
                            ACTION_RESULT_PADDING_V,
                            ACTION_RESULT_PADDING_H)));
            resultLabel.setText("<html><div style='width: "
                    + ACTION_RESULT_WRAP_WIDTH_PX
                    + "px;'>"
                    + host.escapeHtml(result.message()).replace("\n", "<br>")
                    + "</div></html>");
            resultPanel.setVisible(true);
            panel.revalidate();
            panel.repaint();
        }));
        host.addFormRow(panel, row, new JLabel(), container, null);
        return RenderedControl.unchanged();
    }

    /**
     * Renders a declarative {@link SettingsControl.Note} caption row.
     *
     * @param panel target form panel
     * @param row zero-based row index
     * @param note declarative note control
     * @param host shell host callbacks
     * @return unchanged rendered control handle
     */
    public static RenderedControl renderNoteControl(
            final JPanel panel, final int row, final SettingsControl.Note note, final Host host) {
        final JLabel caption = new JLabel(note.label());
        final boolean prominent = host.isProminentNote(note.id());
        final float noteSize =
                caption.getFont().getSize2D() - (prominent ? PROMINENT_NOTE_FONT_DELTA : STANDARD_NOTE_FONT_DELTA);
        caption.setFont(caption.getFont().deriveFont(noteSize));
        if (host.hasControlTooltip(note.id())) {
            // Keep the label enabled so Swing delivers hover tooltips while rendering it muted.
            caption.setForeground(UIManager.getColor(DISABLED_LABEL_FOREGROUND_KEY));
        } else {
            caption.setEnabled(false);
        }
        host.applyControlTooltip(note.id(), caption);
        host.addFormRow(panel, row, caption, new JLabel(), null);
        return RenderedControl.unchanged();
    }
}
