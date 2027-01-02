package dev.turboism.shell.settings;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsAction;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsDecisionAction;
import dev.turboism.sdk.ui.settings.SettingsLink;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;

/** Renders declarative settings controls, validation rejections, and long-running settings actions. */
final class SettingsControlRenderer implements PluginSettingsWindow.ControlRenderer {

    static final String RESET_BUTTON_SUFFIX = SettingsResetControls.RESET_BUTTON_SUFFIX;
    static final String RESET_CONTROL_LABEL_KEY = SettingsResetControls.RESET_CONTROL_LABEL_KEY;
    static final String RESET_CONTROL_TOOLTIP_KEY = SettingsResetControls.RESET_CONTROL_TOOLTIP_KEY;
    static final String RESET_CONTROL_MENU_KEY = SettingsResetControls.RESET_CONTROL_MENU_KEY;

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
    private static final String RECOMMENDATION_TOOLTIP_KEY = "settings.performance.recommendation.tooltip";
    private static final int REFERENCE_LINK_VERTICAL_PADDING = 2;
    private static final int REFERENCE_LINK_HORIZONTAL_PADDING = 4;
    private static final int TOOLTIP_WRAP_THRESHOLD = 40;
    private static final int TOOLTIP_WIDTH_PX = 360;
    private static final int FILE_PATH_GAP = 6;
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

    private final PluginLocalization i18n;
    private final Supplier<JDialog> fallbackOwner;
    private final SettingsActionExecutor actionExecutor;

    SettingsControlRenderer(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final Supplier<JDialog> fallbackOwner,
            final Consumer<JDialog> onSettingsActionSucceeded) {
        Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.fallbackOwner = Objects.requireNonNull(fallbackOwner, "fallbackOwner");
        Objects.requireNonNull(onSettingsActionSucceeded, "onSettingsActionSucceeded");
        this.actionExecutor = new SettingsActionExecutor(i18n, new SettingsActionExecutor.Host() {
            @Override
            public boolean isWindowClosed() {
                return windowHost.isClosed();
            }

            @Override
            public void onEdt(final Runnable task) {
                CoreDialogs.onEdt(task);
            }

            @Override
            public void showMessage(final JDialog owner, final String title, final String message) {
                CoreDialogs.message(owner, title, message);
            }

            @Override
            public void showError(final JDialog owner, final String title, final String message) {
                CoreDialogs.error(owner, title, message);
            }

            @Override
            public boolean promptFailureRetry(final JDialog owner, final String title, final String message) {
                return SettingsControlRenderer.this.promptFailureRetry(owner, title, message);
            }

            @Override
            public void onActionSucceeded(final JDialog owner) {
                onSettingsActionSucceeded.accept(owner);
            }
        });
        windowHost.onCloseEdt(actionExecutor::cancelActive);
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
            return adaptRenderedControl(SettingsInputControlRenderer.renderTextControl(
                    owner,
                    panel,
                    row,
                    text,
                    notifyDirty,
                    i18n,
                    inputControlHost(),
                    CubismJvmSettingsContribution.PATH_CONTRIBUTION_ID,
                    GRAALVM_PATH_PLACEHOLDER_KEY));
        }
        if (control instanceof SettingsControl.Password password) {
            return adaptRenderedControl(SettingsInputControlRenderer.renderPasswordControl(
                    owner, panel, row, password, notifyDirty, i18n, inputControlHost()));
        }
        if (control instanceof SettingsControl.FilePath path) {
            return adaptRenderedControl(SettingsInputControlRenderer.renderFilePathControl(
                    panel, row, path, notifyDirty, i18n, inputControlHost()));
        }
        if (control instanceof SettingsControl.Action action) {
            return adaptRenderedControl(
                    SettingsInputControlRenderer.renderActionControl(owner, panel, row, action, inputControlHost()));
        }
        if (control instanceof SettingsControl.Note note) {
            return adaptRenderedControl(
                    SettingsInputControlRenderer.renderNoteControl(panel, row, note, inputControlHost()));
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

    private SettingsInputControlRenderer.Host inputControlHost() {
        return new SettingsInputControlRenderer.Host() {
            @Override
            public void addFormRow(
                    final JPanel panel,
                    final int row,
                    final JComponent label,
                    final Component input,
                    final JComponent trailingAction) {
                if (trailingAction != null) {
                    ShellWindowHost.addFormRow(panel, row, label, input, trailingAction);
                } else {
                    ShellWindowHost.addFormRow(panel, row, label, input);
                }
            }

            @Override
            public void showRejectedChange(final JDialog owner, final SettingsChangeDecision decision) {
                SettingsControlRenderer.this.showRejectedChange(owner, decision);
            }

            @Override
            public void runSettingsAction(
                    final JDialog owner,
                    final String label,
                    final SettingsAction action,
                    final Consumer<SettingsActionResult> inlineResultConsumer) {
                SettingsControlRenderer.this.runSettingsAction(owner, label, action, inlineResultConsumer);
            }

            @Override
            public Color actionResultBorderColor(final JComponent component, final boolean succeeded) {
                final boolean dark = ShellThemeTokens.isDark(component);
                return succeeded ? ShellThemeTokens.borderColor(dark) : ShellThemeTokens.destructiveBorder(dark);
            }

            @Override
            public String escapeHtml(final String raw) {
                return ShellHtml.escape(raw);
            }

            @Override
            public void applyControlTooltip(final String controlId, final JComponent... components) {
                SettingsControlRenderer.this.applyControlTooltip(controlId, components);
            }

            @Override
            public boolean hasControlTooltip(final String controlId) {
                return CubismJvmSettingsContribution.tooltipKey(controlId)
                        .filter(i18n::contains)
                        .isPresent();
            }

            @Override
            public boolean isProminentNote(final String noteId) {
                return PROMINENT_RESTART_NOTE_ID.equals(noteId) || PROMINENT_RECOMMENDATION_NOTE_ID.equals(noteId);
            }
        };
    }

    private static ControlSaver adaptRenderedControl(final SettingsInputControlRenderer.RenderedControl rendered) {
        return ControlSaver.withFocus(
                () -> switch (rendered.saver().get()) {
                    case REJECTED -> ControlSaveStatus.REJECTED;
                    case UNCHANGED -> ControlSaveStatus.UNCHANGED;
                    case SAVED -> ControlSaveStatus.SAVED;
                },
                rendered.focusTarget(),
                rendered.isDirty(),
                rendered.hasDefault(),
                rendered.isDefault(),
                rendered.resetAction());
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
        final Runnable syncReset =
                () -> SettingsResetControls.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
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
            final JButton resetButton =
                    SettingsResetControls.createInlineResetButton(i18n, choice.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            SettingsResetControls.installResetContextMenu(i18n, isDefault, resetAction, choiceLabel, combo);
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
        final Runnable syncReset =
                () -> SettingsResetControls.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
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
            final JButton resetButton =
                    SettingsResetControls.createInlineResetButton(i18n, toggle.id(), isDefault, resetAction);
            resetButtonRef[0] = resetButton;
            SettingsResetControls.installResetContextMenu(i18n, isDefault, resetAction, checkbox);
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
        actionExecutor.run(owner, action.label(), action.action(), null);
    }

    private void runSettingsAction(
            final JDialog owner,
            final String label,
            final SettingsAction action,
            final Consumer<SettingsActionResult> inlineResultConsumer) {
        actionExecutor.run(owner, label, action, inlineResultConsumer);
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
}
