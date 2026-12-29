package dev.turboism.shell;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsDecisionAction;
import dev.turboism.sdk.ui.settings.SettingsLink;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/** Renders declarative settings controls, validation rejections, and long-running settings actions. */
final class SettingsControlRenderer implements PluginSettingsWindow.ControlRenderer {

    static final String RESET_BUTTON_SUFFIX = ".reset";
    static final String RESET_CONTROL_LABEL_KEY = "settings.reset-control";
    static final String RESET_CONTROL_TOOLTIP_KEY = "settings.reset-control.tooltip";
    static final String RESET_CONTROL_MENU_KEY = "settings.reset-control.menu";

    private static final String DISABLED_LABEL_FOREGROUND_KEY = "Label.disabledForeground";
    private static final String CLEAR_BUTTON_SUFFIX = ".clear";
    private static final String BUTTON_TYPE_PROPERTY = "JButton.buttonType";
    private static final String BUTTON_TYPE_BORDERLESS = "borderless";
    private static final int RESET_BUTTON_MARGIN_V = 1;
    private static final int RESET_BUTTON_MARGIN_H = 6;
    private static final String ACTION_RESULT_SUFFIX = ".result";
    private static final String ACTION_RESULT_PANEL_SUFFIX = ".result-panel";
    private static final int ACTION_RESULT_GAP = 6;
    private static final int ACTION_RESULT_PADDING_V = 6;
    private static final int ACTION_RESULT_PADDING_H = 10;
    private static final int ACTION_RESULT_WRAP_WIDTH_PX = 340;
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final String GRAALVM_PATH_PLACEHOLDER_KEY = "settings.cubism-jvm.graalvm-path-placeholder";
    private static final String AUTOMATIC_UPDATES_TOOLTIP_KEY = "settings.updates.automatic.tooltip";
    private static final String PLUGIN_UPDATES_TOOLTIP_KEY = "settings.plugins.automatic-updates.tooltip";
    private static final String REFERENCE_LINK_SUFFIX = ".reference";
    private static final String HTML_PREFIX = "<html>";
    private static final String HTML_UNDERLINE_PREFIX = "<html><u>";
    private static final String HTML_UNDERLINE_SUFFIX = "</u></html>";
    private static final String PROMINENT_RESTART_NOTE_ID = "performance-restart-note";
    private static final String PROMINENT_RECOMMENDATION_NOTE_ID = "performance-recommendation";
    private static final String TURBOISM_TITLE_KEY = "common.turboism";
    private static final String CANCEL_LABEL_KEY = "common.cancel";
    private static final String RETRY_LABEL_KEY = "common.retry";
    private static final String ACTION_START_FAILED_KEY = "settings.action.start-failed";
    private static final String ACTION_CANCELLING_KEY = "settings.action.cancelling";
    private static final String ACTION_FAILED_KEY = "settings.action.failed";
    private static final String RECOMMENDATION_TOOLTIP_KEY = "settings.performance.recommendation.tooltip";
    private static final String GRAALVM_CANCELLED_TITLE_KEY = "settings.cubism-jvm.graalvm-install-cancelled-title";
    private static final String GRAALVM_UNSUPPORTED_MESSAGE_KEY = "settings.cubism-jvm.graalvm-install-unsupported";
    private static final int REFERENCE_LINK_VERTICAL_PADDING = 2;
    private static final int REFERENCE_LINK_HORIZONTAL_PADDING = 4;
    private static final int TOOLTIP_WRAP_THRESHOLD = 40;
    private static final int TOOLTIP_WIDTH_PX = 360;
    private static final int FILE_PATH_GAP = 6;
    private static final float PROMINENT_NOTE_FONT_DELTA = 0.0f;
    private static final float STANDARD_NOTE_FONT_DELTA = 2.0f;
    private static final int PROGRESS_MAX = 1000;
    private static final long PROGRESS_MAX_LONG = 1000L;
    private static final int FIRST_OPTION_INDEX = 0;
    private static final int SECOND_OPTION_INDEX = 1;

    private static volatile Consumer<URI> testSettingsLinkObserver;
    private static volatile FailureRetryPrompter testFailureRetryPrompter;
    private static volatile RejectedChangeDisplayer testRejectedChangeDisplayer;

    /** Result of saving a single rendered settings control. */
    enum ControlSaveStatus {
        REJECTED,
        UNCHANGED,
        SAVED
    }

    @FunctionalInterface
    interface ControlSaver {
        ControlSaveStatus save();

        default JComponent focusTarget() {
            return null;
        }

        default boolean isDirty() {
            return false;
        }

        default boolean hasDefault() {
            return false;
        }

        default boolean isDefault() {
            return true;
        }

        default boolean resetToDefault() {
            return false;
        }

        static ControlSaver withFocus(final Supplier<ControlSaveStatus> saver, final JComponent focusTarget) {
            return withFocus(saver, focusTarget, () -> false);
        }

        static ControlSaver withFocus(
                final Supplier<ControlSaveStatus> saver,
                final JComponent focusTarget,
                final BooleanSupplier dirtySupplier) {
            return withFocus(saver, focusTarget, dirtySupplier, false, () -> true, () -> false);
        }

        static ControlSaver withFocus(
                final Supplier<ControlSaveStatus> saver,
                final JComponent focusTarget,
                final BooleanSupplier dirtySupplier,
                final boolean hasDefault,
                final BooleanSupplier defaultSupplier,
                final BooleanSupplier resetAction) {
            Objects.requireNonNull(saver, "saver");
            Objects.requireNonNull(dirtySupplier, "dirtySupplier");
            Objects.requireNonNull(defaultSupplier, "defaultSupplier");
            Objects.requireNonNull(resetAction, "resetAction");
            return new ControlSaver() {
                @Override
                public ControlSaveStatus save() {
                    return saver.get();
                }

                @Override
                public JComponent focusTarget() {
                    return focusTarget;
                }

                @Override
                public boolean isDirty() {
                    return dirtySupplier.getAsBoolean();
                }

                @Override
                public boolean hasDefault() {
                    return hasDefault;
                }

                @Override
                public boolean isDefault() {
                    return !hasDefault || defaultSupplier.getAsBoolean();
                }

                @Override
                public boolean resetToDefault() {
                    return hasDefault && resetAction.getAsBoolean();
                }
            };
        }
    }

    @FunctionalInterface
    interface FailureRetryPrompter {
        boolean promptRetry(JDialog owner, String title, String message, String retryLabel, String cancelLabel);
    }

    @FunctionalInterface
    interface RejectedChangeDisplayer {
        void show(JDialog owner, SettingsChangeDecision decision);
    }

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final Supplier<JDialog> fallbackOwner;
    private final Consumer<JDialog> onSettingsActionSucceeded;
    private ActiveSettingsAction activeSettingsAction;

    SettingsControlRenderer(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final Supplier<JDialog> fallbackOwner,
            final Consumer<JDialog> onSettingsActionSucceeded) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.fallbackOwner = Objects.requireNonNull(fallbackOwner, "fallbackOwner");
        this.onSettingsActionSucceeded = Objects.requireNonNull(onSettingsActionSucceeded, "onSettingsActionSucceeded");
        windowHost.onCloseEdt(this::cancelActiveSettingsAction);
    }

    /** Registers a test observer to intercept settings reference link activations. */
    static void setTestSettingsLinkObserver(final Consumer<URI> observer) {
        testSettingsLinkObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the test observer for settings reference links. */
    static void clearTestSettingsLinkObserver() {
        testSettingsLinkObserver = null;
    }

    /** Registers a test prompter to intercept settings action failure retry dialogs. */
    static void setTestFailureRetryPrompter(final FailureRetryPrompter prompter) {
        testFailureRetryPrompter = Objects.requireNonNull(prompter, "prompter");
    }

    /** Clears the test prompter for settings action failure retry dialogs. */
    static void clearTestFailureRetryPrompter() {
        testFailureRetryPrompter = null;
    }

    /** Registers a test displayer to intercept validation rejection dialogs. */
    static void setTestRejectedChangeDisplayer(final RejectedChangeDisplayer displayer) {
        testRejectedChangeDisplayer = Objects.requireNonNull(displayer, "displayer");
    }

    /** Clears the test displayer for validation rejection dialogs. */
    static void clearTestRejectedChangeDisplayer() {
        testRejectedChangeDisplayer = null;
    }

    /** Scrolls {@code target} into view within its scroll viewport and requests keyboard focus. */
    static void focusControl(final JComponent target) {
        if (target == null) {
            return;
        }
        target.scrollRectToVisible(
                new Rectangle(0, 0, Math.max(1, target.getWidth()), Math.max(1, target.getHeight())));
        target.requestFocusInWindow();
    }

    @Override
    public BooleanSupplier render(
            final JDialog owner, final JPanel panel, final int row, final SettingsControl control) {
        return renderControl(owner, panel, row, control, null, null);
    }

    @Override
    public ControlSaver renderWithFocus(
            final JDialog owner, final JPanel panel, final int row, final SettingsControl control) {
        return renderControlWithStatus(owner, panel, row, control, null, null, null);
    }

    @Override
    public ControlSaver renderWithFocus(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl control,
            final Runnable onDirtyStateChanged) {
        return renderControlWithStatus(owner, panel, row, control, null, null, onDirtyStateChanged);
    }

    @Override
    public boolean tracksDirtyState() {
        return true;
    }

    BooleanSupplier renderControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl control,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles) {
        final ControlSaver saver =
                renderControlWithStatus(owner, panel, row, control, toggleCoordinator, sectionToggles, null);
        return () -> saver.save() != ControlSaveStatus.REJECTED;
    }

    ControlSaver renderControlWithStatus(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl control,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles) {
        return renderControlWithStatus(owner, panel, row, control, toggleCoordinator, sectionToggles, null);
    }

    ControlSaver renderControlWithStatus(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl control,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles,
            final Runnable onDirtyStateChanged) {
        final Runnable notifyDirty = onDirtyStateChanged != null ? onDirtyStateChanged : () -> {};
        if (control instanceof SettingsControl.Choice choice) {
            return renderChoiceControl(owner, panel, row, choice, toggleCoordinator, notifyDirty);
        }
        if (control instanceof SettingsControl.Toggle toggle) {
            return renderToggleControl(owner, panel, row, toggle, toggleCoordinator, sectionToggles, notifyDirty);
        }
        if (control instanceof SettingsControl.Text text) {
            return renderTextControl(owner, panel, row, text, notifyDirty);
        }
        if (control instanceof SettingsControl.Password password) {
            return renderPasswordControl(owner, panel, row, password, notifyDirty);
        }
        if (control instanceof SettingsControl.FilePath path) {
            return renderFilePathControl(panel, row, path, notifyDirty);
        }
        if (control instanceof SettingsControl.Action action) {
            return renderActionControl(owner, panel, row, action);
        }
        if (control instanceof SettingsControl.Note note) {
            return renderNoteControl(panel, row, note);
        }
        throw new IllegalArgumentException(
                "unsupported settings control: " + control.getClass().getName());
    }

    void applyControlTooltip(final String controlId, final JComponent... components) {
        CubismJvmSettingsContribution.tooltipKey(controlId).ifPresent(key -> setControlTooltip(key, components));
    }

    void setControlTooltip(final String key, final JComponent... components) {
        final String tip = formatTooltipForKey(key);
        if (tip == null) {
            return;
        }
        for (JComponent component : components) {
            component.setToolTipText(tip);
        }
    }

    String formatTooltipForKey(final String key) {
        if (!i18n.contains(key)) {
            return null;
        }
        final String raw;
        if (OptimizationSettingsContribution.PRESET_TOOLTIP_KEY.equals(key)) {
            raw = i18n.format(
                    key,
                    OptimizationCatalog.persisted().size(),
                    OptimizationCatalog.defaultEnabled().size());
        } else if (RECOMMENDATION_TOOLTIP_KEY.equals(key)) {
            raw = i18n.format(key, OptimizationCatalog.defaultEnabled().size());
        } else {
            raw = text(key);
        }
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.length() > TOOLTIP_WRAP_THRESHOLD && !raw.startsWith(HTML_PREFIX)
                ? "<html><div style='width: "
                        + TOOLTIP_WIDTH_PX
                        + "px;'>"
                        + raw.replace("&", "&amp;")
                                .replace("<", "&lt;")
                                .replace(">", "&gt;")
                                .replace("\n", "<br>")
                        + "</div></html>"
                : raw;
    }

    JButton createInlineResetButton(
            final String controlId, final BooleanSupplier isDefault, final BooleanSupplier resetAction) {
        final JButton button = new JButton(text(RESET_CONTROL_LABEL_KEY));
        button.setName(controlId + RESET_BUTTON_SUFFIX);
        button.setToolTipText(text(RESET_CONTROL_TOOLTIP_KEY));
        button.setFocusable(false);
        button.setMargin(
                new Insets(RESET_BUTTON_MARGIN_V, RESET_BUTTON_MARGIN_H, RESET_BUTTON_MARGIN_V, RESET_BUTTON_MARGIN_H));
        button.putClientProperty(BUTTON_TYPE_PROPERTY, BUTTON_TYPE_BORDERLESS);
        button.addActionListener(ignored -> {
            if (resetAction.getAsBoolean()) {
                syncResetButtonVisibility(button, isDefault.getAsBoolean());
            }
        });
        button.setVisible(!isDefault.getAsBoolean());
        return button;
    }

    void installResetContextMenu(
            final BooleanSupplier isDefault, final BooleanSupplier resetAction, final JComponent... targets) {
        final JPopupMenu menu = new JPopupMenu();
        final JMenuItem resetItem = new JMenuItem(text(RESET_CONTROL_MENU_KEY));
        resetItem.addActionListener(ignored -> {
            if (resetAction.getAsBoolean()) {
                resetItem.setEnabled(!isDefault.getAsBoolean());
            }
        });
        menu.add(resetItem);
        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {
                resetItem.setEnabled(!isDefault.getAsBoolean());
            }

            @Override
            public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {}

            @Override
            public void popupMenuCanceled(final PopupMenuEvent event) {}
        });
        for (JComponent target : targets) {
            if (target != null) {
                target.setComponentPopupMenu(menu);
            }
        }
    }

    static void syncResetButtonVisibility(final JButton button, final boolean atDefault) {
        if (button == null) {
            return;
        }
        final boolean shouldShow = !atDefault;
        if (button.isVisible() != shouldShow) {
            button.setVisible(shouldShow);
            final Container parent = button.getParent();
            if (parent != null) {
                parent.revalidate();
                parent.repaint();
            }
        }
    }

    private static boolean hasChoiceValue(final SettingsControl.Choice choice, final String value) {
        if (value == null) {
            return false;
        }
        for (SettingsControl.Option option : choice.options()) {
            if (option.value().equals(value)) {
                return true;
            }
        }
        return false;
    }

    private ControlSaver renderChoiceControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Choice choice,
            final PerformanceToggleCoordinator toggleCoordinator,
            final Runnable notifyDirty) {
        final JComboBox<SettingsControl.Option> combo =
                new JComboBox<>(choice.options().toArray(SettingsControl.Option[]::new));
        final String initial = requireChoiceValue(choice, choice.binding().read());
        select(combo, initial);
        final String[] lastSaved = {initial};
        final String[] accepted = {initial};
        final boolean[] changing = {false};
        final boolean isPresetChoice = toggleCoordinator != null
                && OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(choice.id());
        final Optional<String> declaredDefault =
                choice.binding().defaultValue().filter(value -> hasChoiceValue(choice, value));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> !hasDefault || Objects.equals(defaultValue, accepted[0]);
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || Objects.equals(defaultValue, accepted[0])) {
                syncReset.run();
                return false;
            }
            if (!CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(choice.id())) {
                final SettingsChangeDecision decision = choice.validator().validate(accepted[0], defaultValue);
                if (!decision.accepted()) {
                    showRejectedChange(owner, decision);
                    return false;
                }
            }
            accepted[0] = defaultValue;
            changing[0] = true;
            try {
                select(combo, defaultValue);
            } finally {
                changing[0] = false;
            }
            if (isPresetChoice) {
                toggleCoordinator.onPresetSelected(defaultValue);
            } else {
                syncReset.run();
                notifyDirty.run();
            }
            return true;
        };
        if (isPresetChoice) {
            toggleCoordinator.registerPreset(combo, accepted, changing, syncReset);
        }
        combo.addActionListener(ignored -> {
            if (changing[0]) {
                return;
            }
            final SettingsControl.Option selected = (SettingsControl.Option) combo.getSelectedItem();
            if (selected == null) {
                return;
            }
            if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(choice.id())) {
                accepted[0] = selected.value();
                syncReset.run();
                notifyDirty.run();
                return;
            }
            final SettingsChangeDecision decision = choice.validator().validate(accepted[0], selected.value());
            if (decision.accepted()) {
                accepted[0] = selected.value();
                if (isPresetChoice) {
                    toggleCoordinator.onPresetSelected(selected.value());
                } else {
                    syncReset.run();
                    notifyDirty.run();
                }
                return;
            }
            changing[0] = true;
            try {
                select(combo, accepted[0]);
            } finally {
                changing[0] = false;
            }
            showRejectedChange(owner, decision);
        });
        final JLabel choiceLabel = new JLabel(choice.label());
        applyControlTooltip(choice.id(), choiceLabel, combo);
        if (hasDefault) {
            final JButton resetButton = createInlineResetButton(choice.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            installResetContextMenu(isDefault, resetAction, choiceLabel, combo);
            ShellWindowHost.addFormRow(panel, row, choiceLabel, combo, resetButton);
        } else {
            ShellWindowHost.addFormRow(panel, row, choiceLabel, combo);
        }
        return ControlSaver.withFocus(
                () -> {
                    if (OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(choice.id())) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    if (Objects.equals(lastSaved[0], accepted[0])) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(choice.id())) {
                        final SettingsChangeDecision decision =
                                choice.validator().validate(lastSaved[0], accepted[0]);
                        if (!decision.accepted()) {
                            showRejectedChange(owner, decision);
                            return ControlSaveStatus.REJECTED;
                        }
                    }
                    choice.binding().write(accepted[0]);
                    lastSaved[0] = accepted[0];
                    return ControlSaveStatus.SAVED;
                },
                combo,
                () -> !OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(choice.id())
                        && !Objects.equals(lastSaved[0], accepted[0]),
                hasDefault,
                isDefault,
                resetAction);
    }

    private ControlSaver renderTextControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Text text,
            final Runnable notifyDirty) {
        final String initial = Objects.toString(text.binding().read(), "");
        final String[] lastSaved = {initial};
        final JTextField field = new JTextField(initial, text.columns());
        if (CubismJvmSettingsContribution.PATH_CONTRIBUTION_ID.equals(text.id())) {
            final String placeholder = text(GRAALVM_PATH_PLACEHOLDER_KEY);
            field.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, placeholder);
            field.setToolTipText(placeholder);
        }
        final Optional<String> declaredDefault = text.binding().defaultValue().map(v -> Objects.toString(v, ""));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> !hasDefault || Objects.equals(defaultValue, field.getText());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || Objects.equals(defaultValue, field.getText())) {
                syncReset.run();
                return false;
            }
            final SettingsChangeDecision decision = text.validator().validate(field.getText(), defaultValue);
            if (!decision.accepted()) {
                showRejectedChange(owner, decision);
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        attachDocumentDirtyListener(field.getDocument(), () -> {
            syncReset.run();
            notifyDirty.run();
        });
        final JLabel textLabel = new JLabel(text.label());
        if (hasDefault) {
            final JButton resetButton = createInlineResetButton(text.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            installResetContextMenu(isDefault, resetAction, textLabel, field);
            ShellWindowHost.addFormRow(panel, row, textLabel, field, resetButton);
        } else {
            ShellWindowHost.addFormRow(panel, row, textLabel, field);
        }
        return ControlSaver.withFocus(
                () -> {
                    final String proposed = field.getText();
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    final SettingsChangeDecision decision = text.validator().validate(lastSaved[0], proposed);
                    if (!decision.accepted()) {
                        showRejectedChange(owner, decision);
                        return ControlSaveStatus.REJECTED;
                    }
                    text.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return ControlSaveStatus.SAVED;
                },
                field,
                () -> !Objects.equals(lastSaved[0], field.getText()),
                hasDefault,
                isDefault,
                resetAction);
    }

    private ControlSaver renderPasswordControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Password password,
            final Runnable notifyDirty) {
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
                return !passwordDiffers(defaultValue, raw);
            } finally {
                Arrays.fill(raw, '\0');
            }
        };
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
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
                showRejectedChange(owner, decision);
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        final JButton resetButton = hasDefault ? createInlineResetButton(password.id(), isDefault, resetAction) : null;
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
            attachDocumentDirtyListener(field.getDocument(), syncClearEnabled);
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
            attachDocumentDirtyListener(field.getDocument(), () -> {
                syncReset.run();
                notifyDirty.run();
            });
            right = field;
        }
        final JLabel passwordLabel = new JLabel(password.label());
        if (hasDefault) {
            installResetContextMenu(isDefault, resetAction, passwordLabel, field);
        }
        ShellWindowHost.addFormRow(panel, row, passwordLabel, right, resetButton);
        return ControlSaver.withFocus(
                () -> {
                    final char[] raw = field.getPassword();
                    final String proposed;
                    try {
                        proposed = new String(raw);
                    } finally {
                        Arrays.fill(raw, '\0');
                    }
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    final SettingsChangeDecision decision = password.validator().validate(lastSaved[0], proposed);
                    if (!decision.accepted()) {
                        showRejectedChange(owner, decision);
                        return ControlSaveStatus.REJECTED;
                    }
                    password.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return ControlSaveStatus.SAVED;
                },
                field,
                () -> {
                    final char[] raw = field.getPassword();
                    try {
                        return passwordDiffers(lastSaved[0], raw);
                    } finally {
                        Arrays.fill(raw, '\0');
                    }
                },
                hasDefault,
                isDefault,
                resetAction);
    }

    private ControlSaver renderActionControl(
            final JDialog owner, final JPanel panel, final int row, final SettingsControl.Action action) {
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

        button.addActionListener(ignored -> runSettingsAction(owner, action.label(), action.action(), result -> {
            final boolean dark = ShellThemeTokens.isDark(resultPanel);
            final Color borderColor =
                    result.succeeded() ? ShellThemeTokens.borderColor(dark) : ShellThemeTokens.destructiveBorder(dark);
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
                    + ShellHtml.escape(result.message()).replace("\n", "<br>")
                    + "</div></html>");
            resultPanel.setVisible(true);
            panel.revalidate();
            panel.repaint();
        }));
        ShellWindowHost.addFormRow(panel, row, new JLabel(), container);
        return () -> ControlSaveStatus.UNCHANGED;
    }

    private ControlSaver renderFilePathControl(
            final JPanel panel, final int row, final SettingsControl.FilePath path, final Runnable notifyDirty) {
        final String initial = Objects.toString(path.binding().read(), "");
        final String[] lastSaved = {initial};
        final JTextField field = new JTextField(initial, path.columns());
        final Optional<String> declaredDefault = path.binding().defaultValue().map(v -> Objects.toString(v, ""));
        final boolean hasDefault = declaredDefault.isPresent();
        final String defaultValue = declaredDefault.orElse(null);
        final BooleanSupplier isDefault = () -> !hasDefault || Objects.equals(defaultValue, field.getText());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || Objects.equals(defaultValue, field.getText())) {
                syncReset.run();
                return false;
            }
            field.setText(defaultValue);
            return true;
        };
        attachDocumentDirtyListener(field.getDocument(), () -> {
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
            final JButton resetButton = createInlineResetButton(path.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            installResetContextMenu(isDefault, resetAction, pathLabel, field);
            final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILE_PATH_GAP, 0));
            trailing.setOpaque(false);
            trailing.add(browse);
            trailing.add(resetButton);
            input.add(trailing, BorderLayout.EAST);
        } else {
            input.add(browse, BorderLayout.EAST);
        }
        ShellWindowHost.addFormRow(panel, row, pathLabel, input);
        return ControlSaver.withFocus(
                () -> {
                    final String proposed = field.getText();
                    if (Objects.equals(lastSaved[0], proposed)) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    path.binding().write(proposed);
                    lastSaved[0] = proposed;
                    return ControlSaveStatus.SAVED;
                },
                field,
                () -> !Objects.equals(lastSaved[0], field.getText()),
                hasDefault,
                isDefault,
                resetAction);
    }

    private ControlSaver renderNoteControl(final JPanel panel, final int row, final SettingsControl.Note note) {
        final JLabel caption = new JLabel(note.label());
        final boolean prominent =
                PROMINENT_RESTART_NOTE_ID.equals(note.id()) || PROMINENT_RECOMMENDATION_NOTE_ID.equals(note.id());
        final float noteSize =
                caption.getFont().getSize2D() - (prominent ? PROMINENT_NOTE_FONT_DELTA : STANDARD_NOTE_FONT_DELTA);
        caption.setFont(caption.getFont().deriveFont(noteSize));
        final boolean hasTooltip = CubismJvmSettingsContribution.tooltipKey(note.id())
                .filter(i18n::contains)
                .isPresent();
        if (hasTooltip) {
            // Keep the label enabled so Swing delivers hover tooltips while rendering it muted.
            caption.setForeground(UIManager.getColor(DISABLED_LABEL_FOREGROUND_KEY));
        } else {
            caption.setEnabled(false);
        }
        applyControlTooltip(note.id(), caption);
        ShellWindowHost.addFormRow(panel, row, caption, new JLabel());
        return () -> ControlSaveStatus.UNCHANGED;
    }

    private ControlSaver renderToggleControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Toggle toggle,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles,
            final Runnable notifyDirty) {
        final OptimizationSettingsContribution.OptimizationToggleBinding optBinding =
                toggle.binding() instanceof OptimizationSettingsContribution.OptimizationToggleBinding binding
                        ? binding
                        : null;
        final List<Optimization> optimizations;
        final Map<Optimization, Boolean> initialMembers = new LinkedHashMap<>();
        if (optBinding != null) {
            optimizations = optBinding.optimizations();
            for (final Optimization optimization : optimizations) {
                initialMembers.put(optimization, optBinding.readOptimization(optimization));
            }
        } else {
            final Optional<Optimization> singleOpt =
                    toggleCoordinator != null ? OptimizationCatalog.byContributionId(toggle.id()) : Optional.empty();
            if (singleOpt.isPresent()) {
                optimizations = List.of(singleOpt.get());
                initialMembers.put(
                        singleOpt.get(), Boolean.TRUE.equals(toggle.binding().read()));
            } else {
                optimizations = List.of();
            }
        }
        final boolean allInitial = optimizations.isEmpty()
                ? Boolean.TRUE.equals(toggle.binding().read())
                : optimizations.stream().allMatch(opt -> Boolean.TRUE.equals(initialMembers.get(opt)));
        final boolean anyInitial = optimizations.isEmpty()
                ? allInitial
                : optimizations.stream().anyMatch(opt -> Boolean.TRUE.equals(initialMembers.get(opt)));
        final JCheckBox checkbox = optimizations.size() > 1
                ? CollapsibleSection.createTriStateCheckBox(toggle.label(), allInitial)
                : new JCheckBox(toggle.label(), allInitial);
        if (optimizations.size() > 1) {
            CollapsibleSection.updateGroupCheckBoxState(checkbox, allInitial, anyInitial);
        }
        checkbox.setName(toggle.id());
        switch (toggle.id()) {
            case CoreUpdateSettingsContribution.CONTRIBUTION_ID ->
                setControlTooltip(AUTOMATIC_UPDATES_TOOLTIP_KEY, checkbox);
            case CoreUpdateSettingsContribution.PLUGIN_UPDATES_CONTRIBUTION_ID ->
                setControlTooltip(PLUGIN_UPDATES_TOOLTIP_KEY, checkbox);
            default -> applyControlTooltip(toggle.id(), checkbox);
        }
        final boolean[] accepted = {allInitial};
        final boolean[] changing = {false};
        final PerformanceToggleCoordinator.ToggleEntry entry = toggleCoordinator != null
                ? toggleCoordinator.registerToggle(
                        toggle.id(),
                        optimizations,
                        checkbox,
                        toggle,
                        initialMembers,
                        accepted,
                        changing,
                        sectionToggles)
                : null;
        final Optional<Boolean> declaredDefault = toggle.binding().defaultValue();
        final boolean hasDefault = !optimizations.isEmpty() || declaredDefault.isPresent();
        final BooleanSupplier isDefault = () -> {
            if (!hasDefault) {
                return true;
            }
            if (entry != null && !optimizations.isEmpty()) {
                for (final Optimization optimization : optimizations) {
                    final boolean expected = optBinding != null
                            ? optBinding.defaultOptimizationState(optimization)
                            : OptimizationCatalog.isDefaultEnabled(optimization);
                    if (entry.memberState(optimization) != expected) {
                        return false;
                    }
                }
                return true;
            }
            final boolean current = entry != null ? entry.allAccepted() : accepted[0];
            return current == Boolean.TRUE.equals(declaredDefault.orElse(Boolean.FALSE));
        };
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        if (entry != null) {
            entry.setOnStateChanged(syncReset);
        }
        final BooleanSupplier resetAction = () -> {
            if (!hasDefault || isDefault.getAsBoolean()) {
                syncReset.run();
                return false;
            }
            if (entry != null && !optimizations.isEmpty()) {
                final boolean currentAll = entry.allAccepted();
                boolean targetAll = true;
                for (final Optimization optimization : optimizations) {
                    final boolean expected = optBinding != null
                            ? optBinding.defaultOptimizationState(optimization)
                            : OptimizationCatalog.isDefaultEnabled(optimization);
                    if (!expected) {
                        targetAll = false;
                        break;
                    }
                }
                final SettingsChangeDecision decision = toggle.validator().validate(currentAll, targetAll);
                if (!decision.accepted()) {
                    showRejectedChange(owner, decision);
                    return false;
                }
                for (final Optimization optimization : optimizations) {
                    final boolean expected = optBinding != null
                            ? optBinding.defaultOptimizationState(optimization)
                            : OptimizationCatalog.isDefaultEnabled(optimization);
                    entry.setMemberState(optimization, expected);
                }
                entry.syncCheckBox();
                toggleCoordinator.onToggleChanged(true);
                notifyDirty.run();
                return true;
            }
            final boolean target = Boolean.TRUE.equals(declaredDefault.orElseThrow());
            final boolean current = entry != null ? entry.allAccepted() : accepted[0];
            final SettingsChangeDecision decision = toggle.validator().validate(current, target);
            if (!decision.accepted()) {
                showRejectedChange(owner, decision);
                return false;
            }
            if (entry != null) {
                entry.applyUniformState(target);
                toggleCoordinator.onToggleChanged(false);
            } else {
                accepted[0] = target;
                changing[0] = true;
                try {
                    checkbox.setSelected(target);
                } finally {
                    changing[0] = false;
                }
                syncReset.run();
            }
            notifyDirty.run();
            return true;
        };
        checkbox.addActionListener(ignored -> {
            if (changing[0]) {
                return;
            }
            if (entry != null) {
                final boolean currentAll = entry.allAccepted();
                final boolean proposed = optimizations.size() > 1 ? !currentAll : checkbox.isSelected();
                final SettingsChangeDecision decision = toggle.validator().validate(currentAll, proposed);
                if (decision.accepted()) {
                    entry.applyUniformState(proposed);
                    toggleCoordinator.onToggleChanged(!optimizations.isEmpty());
                    notifyDirty.run();
                    return;
                }
                entry.syncCheckBox();
                showRejectedChange(owner, decision);
                return;
            }
            final boolean proposed = checkbox.isSelected();
            final SettingsChangeDecision decision = toggle.validator().validate(accepted[0], proposed);
            if (decision.accepted()) {
                accepted[0] = proposed;
                syncReset.run();
                notifyDirty.run();
                return;
            }
            changing[0] = true;
            try {
                checkbox.setSelected(accepted[0]);
            } finally {
                changing[0] = false;
            }
            showRejectedChange(owner, decision);
        });
        final Optional<Component> referenceButton = OptimizationSettingsContribution.referenceLink(i18n, toggle.id())
                .map(link -> createReferenceLinkButton(toggle.id(), link));
        final Component right;
        if (hasDefault) {
            final JButton resetButton = createInlineResetButton(toggle.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            installResetContextMenu(isDefault, resetAction, checkbox);
            final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILE_PATH_GAP, 0));
            trailing.setOpaque(false);
            referenceButton.ifPresent(trailing::add);
            trailing.add(resetButton);
            right = trailing;
        } else {
            right = referenceButton.orElseGet(JLabel::new);
        }
        ShellWindowHost.addFormRow(panel, row, checkbox, right);
        final boolean[] lastSaved = {allInitial};
        return ControlSaver.withFocus(
                () -> {
                    if (entry != null && optBinding != null) {
                        boolean changed = false;
                        for (final Optimization optimization : optBinding.optimizations()) {
                            final boolean current = entry.memberState(optimization);
                            if (current != Boolean.TRUE.equals(initialMembers.get(optimization))) {
                                changed = true;
                                break;
                            }
                        }
                        if (!changed) {
                            return ControlSaveStatus.UNCHANGED;
                        }
                        for (final Optimization optimization : optBinding.optimizations()) {
                            final boolean current = entry.memberState(optimization);
                            optBinding.writeOptimization(optimization, current);
                            initialMembers.put(optimization, current);
                        }
                        return ControlSaveStatus.SAVED;
                    }
                    final boolean current = entry != null ? entry.allAccepted() : accepted[0];
                    if (current == lastSaved[0]) {
                        return ControlSaveStatus.UNCHANGED;
                    }
                    toggle.binding().write(current);
                    lastSaved[0] = current;
                    return ControlSaveStatus.SAVED;
                },
                checkbox,
                () -> {
                    if (entry != null && optBinding != null) {
                        for (final Optimization optimization : optBinding.optimizations()) {
                            if (entry.memberState(optimization)
                                    != Boolean.TRUE.equals(initialMembers.get(optimization))) {
                                return true;
                            }
                        }
                        return false;
                    }
                    final boolean current = entry != null ? entry.allAccepted() : accepted[0];
                    return current != lastSaved[0];
                },
                hasDefault,
                isDefault,
                resetAction);
    }

    private static void attachDocumentDirtyListener(
            final javax.swing.text.Document document, final Runnable notifyDirty) {
        document.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }
        });
    }

    private static boolean passwordDiffers(final String saved, final char[] raw) {
        if (saved.length() != raw.length) {
            return true;
        }
        for (int i = 0; i < raw.length; i++) {
            if (saved.charAt(i) != raw[i]) {
                return true;
            }
        }
        return false;
    }

    private void showRejectedChange(final JDialog owner, final SettingsChangeDecision decision) {
        final RejectedChangeDisplayer displayer = testRejectedChangeDisplayer;
        if (displayer != null) {
            displayer.show(owner, decision);
            return;
        }
        if (decision.action().isEmpty() && decision.link().isEmpty()) {
            CoreDialogs.warning(owner, decision.title(), decision.message());
            return;
        }
        final List<Object> options = new ArrayList<>();
        decision.action().ifPresent(action -> options.add(action.label()));
        decision.link().ifPresent(link -> options.add(link.label()));
        options.add(text(CANCEL_LABEL_KEY));
        final int choice = CoreDialogs.warningOptions(
                owner, decision.title(), decision.message(), options.toArray(), options.get(FIRST_OPTION_INDEX));
        if (choice < 0) {
            return;
        }
        if (decision.action().isPresent()) {
            if (choice == FIRST_OPTION_INDEX) {
                runSettingsAction(owner, decision.action().orElseThrow());
                return;
            }
            if (choice == SECOND_OPTION_INDEX && decision.link().isPresent()) {
                openSettingsLink(decision.link().orElseThrow());
            }
            return;
        }
        if (choice == FIRST_OPTION_INDEX && decision.link().isPresent()) {
            openSettingsLink(decision.link().orElseThrow());
        }
    }

    void runSettingsAction(final JDialog owner, final SettingsDecisionAction action) {
        runSettingsAction(owner, action.label(), action.action(), null);
    }

    private void runSettingsAction(
            final JDialog owner,
            final String label,
            final SettingsAction action,
            final Consumer<SettingsActionResult> inlineResultConsumer) {
        final ActiveSettingsAction existing = activeSettingsAction;
        if (windowHost.isClosed() || (existing != null && !existing.finished().get())) {
            return;
        }
        final SettingsActionHandle handle;
        try {
            handle = action.start();
        } catch (RuntimeException failure) {
            if (inlineResultConsumer != null) {
                inlineResultConsumer.accept(SettingsActionResult.failed(label, text(ACTION_START_FAILED_KEY)));
            } else if (promptFailureRetry(owner, text(TURBOISM_TITLE_KEY), text(ACTION_START_FAILED_KEY))) {
                runSettingsAction(owner, label, action, null);
            }
            return;
        }
        if (windowHost.isClosed()) {
            handle.cancel();
            return;
        }
        final SettingsActionProgress initial = handle.progress();
        final TurboismProgressDialog progressDialog = new TurboismProgressDialog(label, initial.message());
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        final Registration progressRegistration = handle.onProgress(progress -> CoreDialogs.onEdt(() -> {
            if (finished.get() || cancelRequested.get()) {
                return;
            }
            applyProgress(progressDialog, progress);
        }));
        applyProgress(progressDialog, handle.progress());
        activeSettingsAction = new ActiveSettingsAction(handle, progressDialog, progressRegistration, finished);
        handle.completion()
                .whenComplete((result, failure) -> CoreDialogs.onEdt(() -> finishSettingsAction(
                        owner,
                        label,
                        action,
                        result,
                        failure,
                        finished,
                        cancelRequested,
                        progressRegistration,
                        progressDialog,
                        inlineResultConsumer)));
        if (!finished.get()) {
            progressDialog.show(text(CANCEL_LABEL_KEY), () -> {
                if (handle.cancel()) {
                    cancelRequested.set(true);
                    progressDialog.setMessage(text(ACTION_CANCELLING_KEY));
                    progressDialog.setIndeterminate();
                }
            });
        }
    }

    private static void applyProgress(final TurboismProgressDialog progressDialog, final SettingsActionProgress value) {
        if (value == null) {
            return;
        }
        progressDialog.setMessage(value.message());
        if (value.total() <= 0L) {
            progressDialog.setIndeterminate();
        } else {
            final int scaled =
                    (int) Math.min(PROGRESS_MAX_LONG, (value.completed() * PROGRESS_MAX_LONG) / value.total());
            progressDialog.setProgress(scaled, PROGRESS_MAX);
        }
    }

    private void finishSettingsAction(
            final JDialog owner,
            final String label,
            final SettingsAction action,
            final SettingsActionResult result,
            final Throwable failure,
            final AtomicBoolean finished,
            final AtomicBoolean cancelRequested,
            final Registration progressRegistration,
            final TurboismProgressDialog progressDialog,
            final Consumer<SettingsActionResult> inlineResultConsumer) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        progressRegistration.close();
        progressDialog.close();
        if (activeSettingsAction != null && activeSettingsAction.dialog() == progressDialog) {
            activeSettingsAction = null;
        }
        if (windowHost.isClosed()) {
            return;
        }
        if (failure != null || result == null) {
            if (inlineResultConsumer != null) {
                inlineResultConsumer.accept(SettingsActionResult.failed(label, text(ACTION_FAILED_KEY)));
            } else if (promptFailureRetry(owner, text(TURBOISM_TITLE_KEY), text(ACTION_FAILED_KEY))) {
                runSettingsAction(owner, label, action, null);
            }
            return;
        }
        if (inlineResultConsumer != null) {
            inlineResultConsumer.accept(result);
            if (result.succeeded()) {
                onSettingsActionSucceeded.accept(owner);
            }
            return;
        }
        if (result.succeeded()) {
            CoreDialogs.message(owner, result.title(), result.message());
            onSettingsActionSucceeded.accept(owner);
            return;
        }
        final boolean nonRetryable = cancelRequested.get()
                || result.title().equals(text(GRAALVM_CANCELLED_TITLE_KEY))
                || result.message().equals(text(GRAALVM_UNSUPPORTED_MESSAGE_KEY));
        if (nonRetryable) {
            CoreDialogs.error(owner, result.title(), result.message());
            return;
        }
        if (promptFailureRetry(owner, result.title(), result.message())) {
            runSettingsAction(owner, label, action, null);
        }
    }

    private boolean promptFailureRetry(final JDialog owner, final String title, final String message) {
        final String retryLabel = text(RETRY_LABEL_KEY);
        final String cancelLabel = text(CANCEL_LABEL_KEY);
        final FailureRetryPrompter prompter = testFailureRetryPrompter;
        if (prompter != null) {
            return prompter.promptRetry(owner, title, message, retryLabel, cancelLabel);
        }
        return CoreDialogs.retryPrompt(owner, title, message, retryLabel, cancelLabel);
    }

    private void cancelActiveSettingsAction() {
        final ActiveSettingsAction active = activeSettingsAction;
        activeSettingsAction = null;
        if (active != null) {
            active.finished().set(true);
            active.progressRegistration().close();
            active.handle().cancel();
            active.dialog().close();
        }
    }

    private JButton createReferenceLinkButton(final String toggleId, final SettingsLink link) {
        final String escapedLabel = ShellHtml.escape(link.label());
        final JButton button = new JButton(HTML_UNDERLINE_PREFIX + escapedLabel + HTML_UNDERLINE_SUFFIX);
        button.setName(toggleId + REFERENCE_LINK_SUFFIX);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(true);
        button.setOpaque(false);
        button.setBorder(BorderFactory.createEmptyBorder(
                REFERENCE_LINK_VERTICAL_PADDING,
                REFERENCE_LINK_HORIZONTAL_PADDING,
                REFERENCE_LINK_VERTICAL_PADDING,
                REFERENCE_LINK_HORIZONTAL_PADDING));
        button.setForeground(ShellThemeTokens.linkForeground(ShellThemeTokens.isDark(button)));
        button.setToolTipText(link.uri().toString());
        button.getAccessibleContext().setAccessibleName(link.label());
        button.addActionListener(ignored -> openSettingsLink(link));
        return button;
    }

    private void openSettingsLink(final SettingsLink link) {
        final Consumer<URI> observer = testSettingsLinkObserver;
        if (observer != null) {
            try {
                observer.accept(link.uri());
            } catch (RuntimeException failure) {
                CoreDialogs.error(fallbackOwner.get(), text(TURBOISM_TITLE_KEY), link.openFailureMessage());
            }
            return;
        }
        try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                throw new IOException("desktop browsing is unavailable");
            }
            Desktop.getDesktop().browse(link.uri());
        } catch (IOException | RuntimeException failure) {
            CoreDialogs.error(fallbackOwner.get(), text(TURBOISM_TITLE_KEY), link.openFailureMessage());
        }
    }

    private static String requireChoiceValue(final SettingsControl.Choice choice, final String value) {
        final boolean present =
                choice.options().stream().anyMatch(option -> option.value().equals(value));
        if (!present) {
            throw new IllegalStateException("settings binding returned an unknown choice for " + choice.id());
        }
        return value;
    }

    private static void select(final JComboBox<SettingsControl.Option> combo, final String value) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (combo.getItemAt(index).value().equals(value)) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        throw new IllegalArgumentException("unknown settings choice: " + value);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    private record ActiveSettingsAction(
            SettingsActionHandle handle,
            TurboismProgressDialog dialog,
            Registration progressRegistration,
            AtomicBoolean finished) {}
}
