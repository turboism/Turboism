package dev.turboism.shell;

import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Owns the framework settings dialog and keybindings window. */
final class SettingsWindows {

    static final String NEW_USER_GUIDE_LABEL_KEY = "settings.new-user-guide";
    static final String SEARCH_FIELD_NAME = "settings.search";
    static final String SEARCH_COUNT_LABEL_NAME = "settings.search.count";
    static final String SEARCH_PREV_BUTTON_NAME = "settings.search.prev";
    static final String SEARCH_NEXT_BUTTON_NAME = "settings.search.next";
    static final String SEARCH_CLEAR_BUTTON_NAME = "settings.search.clear";

    private static final int SETTINGS_DIALOG_WIDTH = 780;
    private static final int SETTINGS_DIALOG_HEIGHT = 560;
    private static final int SEARCH_BAR_GAP = 6;
    private static final int SEARCH_BAR_PADDING_TOP = 8;
    private static final int SEARCH_BAR_PADDING_HORIZONTAL = 12;
    private static final int SEARCH_BAR_PADDING_BOTTOM = 4;
    private static final int SEARCH_NAV_MARGIN_V = 2;
    private static final int SEARCH_NAV_MARGIN_H = 6;
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final String SEARCH_ESCAPE_ACTION_KEY = "turboism.settings.search.escape";
    private static final String SEARCH_NEXT_ACTION_KEY = "turboism.settings.search.next";
    private static final String SEARCH_PREV_ACTION_KEY = "turboism.settings.search.prev";
    private static final String SETTINGS_SEARCH_PLACEHOLDER_KEY = "settings.search.placeholder";
    private static final String SETTINGS_SEARCH_TOOLTIP_KEY = "settings.search.tooltip";
    private static final String SETTINGS_SEARCH_COUNT_KEY = "settings.search.count";
    private static final String SETTINGS_SEARCH_NO_MATCHES_KEY = "settings.search.no-matches";
    private static final String SETTINGS_SEARCH_PREV_KEY = "settings.search.prev";
    private static final String SETTINGS_SEARCH_NEXT_KEY = "settings.search.next";
    private static final String SETTINGS_SEARCH_CLEAR_KEY = "settings.search.clear";
    private static final boolean DEFAULT_SAFE_MODE = false;
    private static final String DEFAULT_LOG_LEVEL = "INFO";
    private static final boolean DEFAULT_SKIP_STARTUP_UPDATE_CHECK = true;
    private static final boolean DEFAULT_SKIP_STARTUP_SPLASH = true;
    private static final boolean DEFAULT_SKIP_STARTUP_INFORMATION = true;
    private static final boolean DEFAULT_SEPARATE_EXPORT_SAVE_DIRECTORY = false;
    private static final boolean DEFAULT_USE_TEXT_ICON = false;
    private static final int LOG_STORAGE_STEP_MIB = 10;
    private static final int MAINTENANCE_FLOW_GAP = 12;
    private static final int RUNTIME_TAB_INDEX = 100;
    private static final int PERFORMANCE_TAB_INDEX = 200;
    private static final int STARTUP_TAB_INDEX = 300;
    private static final int MAINTENANCE_TAB_INDEX = 400;
    private static final int STARTUP_CHANNEL_ROW = 0;
    private static final int ROW_LOG_LEVEL = 0;
    private static final int ROW_MAX_LOG_STORAGE = 1;
    private static final int ROW_LOCALE = 2;
    private static final int ROW_SAFE_MODE = 3;
    private static final int ROW_USE_TEXT_ICON = 4;
    private static final int ROW_SEPARATE_EXPORT_DIR = 5;
    private static final int ROW_WRITE_CONFIG_TO_PROJECT_FILE = 6;
    private static final int ROW_USE_STANDALONE_FORMAT = 7;

    private static final String RUNTIME_TAB_ID = "runtime";
    private static final String PERFORMANCE_TAB_ID = "performance";
    private static final String STARTUP_TAB_ID = "startup";
    private static final String MAINTENANCE_TAB_ID = "maintenance";
    private static final String PERFORMANCE_SECTION_PREFIX = "performance.section.";
    private static final String LEGACY_SECTION_NOTE_ID =
            PERFORMANCE_SECTION_PREFIX + OptimizationCatalog.SECTION_LEGACY;
    private static final String TOOLTIP_SUFFIX = ".tooltip";
    private static final String SKIP_UPDATE_KEY = "settings.skip-update";
    private static final String SKIP_SPLASH_KEY = "settings.skip-splash";
    private static final String SKIP_INFORMATION_KEY = "settings.skip-information";
    private static final String WINDOW_SETTINGS_TITLE_KEY = "window.settings.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String SETTINGS_SAVED_KEY = "settings.saved";
    private static final String SETTINGS_SAVED_IMMEDIATE_KEY = "settings.saved.immediate";
    private static final String SETTINGS_SAVE_FAILED_KEY = "settings.save-failed";
    private static final String SETTINGS_VALIDATION_FAILED_KEY = "plugin-settings.validation-failed";
    private static final String SETTINGS_SAFE_MODE_KEY = "settings.safe-mode";
    private static final String SETTINGS_LOG_LEVEL_KEY = "settings.log-level";
    private static final String SETTINGS_MAX_LOG_STORAGE_KEY = "settings.max-log-storage-mib";
    private static final String SETTINGS_LOCALE_KEY = "settings.locale";
    private static final String SETTINGS_LOCALE_AUTO_KEY = "settings.locale.auto";
    private static final String SETTINGS_LOCALE_RESTART_KEY = "settings.locale.restart-required";
    private static final String SETTINGS_SEPARATE_EXPORT_KEY = "settings.separate-export-save-directory";
    private static final String SETTINGS_USE_TEXT_ICON_KEY = "settings.use-text-icon";
    private static final String SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY = "settings.write-config-to-project-file";
    private static final String SETTINGS_USE_STANDALONE_FORMAT_KEY = "settings.use-standalone-format";
    private static final String SETTINGS_TAB_RUNTIME_KEY = "settings.tab.runtime";
    private static final String SETTINGS_TAB_PERFORMANCE_KEY = "settings.tab.performance";
    private static final String SETTINGS_TAB_STARTUP_KEY = "settings.tab.startup";
    private static final String SETTINGS_TAB_MAINTENANCE_KEY = "settings.tab.maintenance";
    private static final String SETTINGS_CLEAN_EMPTY_DOCKS_KEY = "settings.clean-empty-docks";
    static final String OPEN_HOME_LABEL_KEY = "settings.open-home";
    static final String EXPORT_PROFILE_LABEL_KEY = ProfileTransferController.EXPORT_PROFILE_LABEL_KEY;
    static final String IMPORT_PROFILE_LABEL_KEY = ProfileTransferController.IMPORT_PROFILE_LABEL_KEY;
    private static final String PROFILE_TRANSFER_THREAD_NAME = "turboism-profile-transfer";
    private static final String SETTINGS_OPEN_HOME_FAILED_KEY = "settings.open-home-failed";
    private static final String[] LOG_LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    private static volatile MessageDisplayer testMessageDisplayer;

    /** Outcome of committing the settings dialog. */
    enum SaveOutcome {
        REJECTED,
        UNCHANGED,
        SAVED_IMMEDIATE,
        SAVED_RESTART_REQUIRED
    }

    @FunctionalInterface
    interface MessageDisplayer {
        void show(JDialog owner, String title, String message);
    }

    /** Registers a test displayer to intercept settings save confirmation and error modals. */
    static void setTestMessageDisplayer(final MessageDisplayer displayer) {
        testMessageDisplayer = Objects.requireNonNull(displayer, "displayer");
    }

    /** Clears the test displayer for settings save modals. */
    static void clearTestMessageDisplayer() {
        testMessageDisplayer = null;
    }

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final RuntimeSettingsService settings;
    private final SettingsContributionSource settingsContributions;
    private final CorePluginManagement plugins;
    private final Runnable openGuide;
    private final Optional<java.nio.file.Path> homeDirectory;
    private final Consumer<Boolean> onProfileImported;
    private final ShellWindowHost.DialogSlot settingsSlot;
    private final KeybindingsWindow keybindingsWindow;
    private final SettingsControlRenderer controlRenderer;
    private final ExecutorService profileTransferExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(PROFILE_TRANSFER_THREAD_NAME));
    private final ProfileTransferController profileTransfer;
    private JButton exportProfileButton;
    private JButton importProfileButton;

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                Optional.empty(),
                () -> ShellWindowHost.openHttpLink(PluginManagementWindows.PLUGIN_MARKET_PAGE));
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                homeDirectory,
                () -> ShellWindowHost.openHttpLink(PluginManagementWindows.PLUGIN_MARKET_PAGE));
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory,
            final Runnable openPluginMarket) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                homeDirectory,
                openPluginMarket,
                ignored -> {});
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory,
            final Runnable openPluginMarket,
            final Consumer<Boolean> onProfileImported) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openGuide = Objects.requireNonNull(openGuide, "openGuide");
        this.homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        this.onProfileImported = Objects.requireNonNull(onProfileImported, "onProfileImported");
        this.settingsSlot = windowHost.dialogSlot();
        this.keybindingsWindow = new KeybindingsWindow(
                i18n, Objects.requireNonNull(keybindings, "keybindings"), profileTransferExecutor);
        windowHost.onCloseEdt(keybindingsWindow::close);
        this.controlRenderer = new SettingsControlRenderer(
                windowHost, i18n, this::liveSettingsDialog, this::reloadSettingsDialogIfOwner);
        windowHost.onCloseSync(profileTransferExecutor::shutdownNow);
        this.profileTransfer = new ProfileTransferController(
                i18n,
                plugins,
                keybindings,
                homeDirectory,
                Objects.requireNonNull(openPluginMarket, "openPluginMarket"),
                this::onProfileImportApplied,
                profileTransferExecutor,
                windowHost::isClosed,
                this::setProfileTransferBusy);
    }

    /** Opens the interactive profile import flow parented to {@code owner}. */
    void importProfileInteractive(final java.awt.Window owner) {
        profileTransfer.importProfileInteractive(owner);
    }

    /** Package-private test seam exposing the profile transfer controller. */
    ProfileTransferController profileTransferController() {
        return profileTransfer;
    }

    /** Exposes the control renderer so plugin settings pages reuse identical control semantics. */
    PluginSettingsWindow.ControlRenderer controlRenderer() {
        return controlRenderer;
    }

    /** Opens or focuses the framework settings dialog on the EDT without discarding unsaved edits. */
    void showSettings() {
        CoreDialogs.onEdt(() -> {
            if (windowHost.isClosed()) {
                return;
            }
            final JDialog current = settingsSlot.current();
            if (current != null && current.isVisible()) {
                CoreDialogs.show(current);
                return;
            }
            settingsSlot.replaceNow(createSettingsDialog());
        });
    }

    /** Package-private test seam exposing the currently managed framework settings dialog. */
    JDialog currentSettingsDialog() {
        return settingsSlot.current();
    }

    /** Opens or focuses the keybindings window. */
    void showKeybindings() {
        keybindingsWindow.show();
    }

    JDialog createSettingsDialog() {
        final JDialog dialog =
                CoreDialogs.create(text(WINDOW_SETTINGS_TITLE_KEY), SETTINGS_DIALOG_WIDTH, SETTINGS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout());

        final Runnable[] refreshDirty = {() -> {}};
        final RenderedSettings rendered = createSettingsContent(dialog, () -> refreshDirty[0].run());
        final JTabbedPane tabs = rendered.tabs();

        final ActionFeedback feedback = new ActionFeedback(i18n);
        feedback.showIdle("");
        final BooleanSupplier applySave = () -> {
            final boolean saved = commitSettings(dialog, rendered, feedback, false);
            refreshDirty[0].run();
            return saved;
        };
        final BooleanSupplier okSave = () -> {
            final boolean saved = commitSettings(dialog, rendered, feedback, true);
            refreshDirty[0].run();
            return saved;
        };
        final Runnable dismiss = () -> {
            settingsSlot.clearIfCurrent(dialog);
            dialog.setVisible(false);
            dialog.dispose();
        };
        final Runnable guardedClose = SettingsCloseGuard.install(dialog, i18n, rendered.isDirty(), okSave, dismiss);
        final SettingsFooterPanel.ResetPageConfig resetPage = new SettingsFooterPanel.ResetPageConfig(
                rendered.activeTabTitle(),
                rendered.canResetActiveTab(),
                () -> {
                    rendered.resetActiveTab().run();
                    refreshDirty[0].run();
                });
        final SettingsFooterPanel footer = new SettingsFooterPanel(
                dialog, i18n, feedback, applySave, okSave, dismiss, guardedClose, resetPage);
        refreshDirty[0] = () -> footer.setDirty(rendered.isDirty().getAsBoolean());
        tabs.addChangeListener(ignored -> footer.refreshResetState());
        refreshDirty[0].run();
        final JPanel searchBar = createSearchBar(tabs, rendered.searchEntries(), guardedClose);
        dialog.add(searchBar, BorderLayout.NORTH);
        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        return dialog;
    }

    private JPanel createSearchBar(
            final JTabbedPane tabs, final List<SearchEntry> entries, final Runnable guardedClose) {
        final JTextField searchField = new JTextField();
        searchField.setName(SEARCH_FIELD_NAME);
        searchField.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, text(SETTINGS_SEARCH_PLACEHOLDER_KEY));
        searchField.setToolTipText(text(SETTINGS_SEARCH_TOOLTIP_KEY));
        searchField.getAccessibleContext().setAccessibleName(text(SETTINGS_SEARCH_PLACEHOLDER_KEY));

        final JLabel countLabel = new JLabel("");
        countLabel.setName(SEARCH_COUNT_LABEL_NAME);
        countLabel.setForeground(ShellThemeTokens.mutedForeground(ShellThemeTokens.isDark(countLabel)));

        final JButton prevButton = createSearchNavButton(SEARCH_PREV_BUTTON_NAME, "↑", text(SETTINGS_SEARCH_PREV_KEY));
        final JButton nextButton = createSearchNavButton(SEARCH_NEXT_BUTTON_NAME, "↓", text(SETTINGS_SEARCH_NEXT_KEY));
        final JButton clearButton =
                createSearchNavButton(SEARCH_CLEAR_BUTTON_NAME, "×", text(SETTINGS_SEARCH_CLEAR_KEY));
        prevButton.setEnabled(false);
        nextButton.setEnabled(false);
        clearButton.setEnabled(false);

        final SettingsSearchSupport.SearchHighlightState highlightState =
                new SettingsSearchSupport.SearchHighlightState();
        final List<SearchEntry> matches = new ArrayList<>();
        final int[] currentIndex = {-1};

        final Consumer<Integer> focusMatch = targetIndex -> {
            if (matches.isEmpty() || targetIndex < 0 || targetIndex >= matches.size()) {
                return;
            }
            currentIndex[0] = targetIndex;
            final SearchEntry active = matches.get(targetIndex);
            if (active.tabIndex() >= 0 && active.tabIndex() < tabs.getTabCount()) {
                tabs.setSelectedIndex(active.tabIndex());
            }
            if (active.sectionPanel() != null) {
                CollapsibleSection.setExpanded(active.sectionPanel(), true);
            }
            final JComponent scrollTarget = SettingsSearchSupport.firstScrollTarget(active.components());
            if (scrollTarget != null) {
                SettingsSearchSupport.scrollSettingIntoView(scrollTarget);
            }
            countLabel.setText(i18n.format(SETTINGS_SEARCH_COUNT_KEY, targetIndex + 1, matches.size()));
        };

        final Runnable updateSearch = () -> {
            highlightState.clear();
            matches.clear();
            currentIndex[0] = -1;
            final String query = SettingsSearchSupport.normalizeQuery(searchField.getText());
            if (query.isEmpty()) {
                countLabel.setText("");
                prevButton.setEnabled(false);
                nextButton.setEnabled(false);
                clearButton.setEnabled(false);
                return;
            }
            clearButton.setEnabled(true);
            for (SearchEntry entry : entries) {
                if (entry.matches(query)) {
                    matches.add(entry);
                }
            }
            if (matches.isEmpty()) {
                countLabel.setText(text(SETTINGS_SEARCH_NO_MATCHES_KEY));
                prevButton.setEnabled(false);
                nextButton.setEnabled(false);
                return;
            }
            for (SearchEntry match : matches) {
                if (match.sectionPanel() != null) {
                    CollapsibleSection.setExpanded(match.sectionPanel(), true);
                }
                highlightState.highlight(match.components());
            }
            final boolean navigable = matches.size() > 1;
            prevButton.setEnabled(navigable);
            nextButton.setEnabled(navigable);
            focusMatch.accept(0);
        };

        final Runnable navigateNext = () -> {
            if (!matches.isEmpty()) {
                focusMatch.accept((currentIndex[0] + 1) % matches.size());
            }
        };
        final Runnable navigatePrev = () -> {
            if (!matches.isEmpty()) {
                focusMatch.accept((currentIndex[0] - 1 + matches.size()) % matches.size());
            }
        };

        prevButton.addActionListener(ignored -> navigatePrev.run());
        nextButton.addActionListener(ignored -> navigateNext.run());
        clearButton.addActionListener(ignored -> {
            searchField.setText("");
            searchField.requestFocusInWindow();
        });

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                updateSearch.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                updateSearch.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                updateSearch.run();
            }
        });

        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), SEARCH_ESCAPE_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_ESCAPE_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!searchField.getText().isEmpty()) {
                    searchField.setText("");
                } else {
                    guardedClose.run();
                }
            }
        });
        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), SEARCH_NEXT_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_NEXT_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                navigateNext.run();
            }
        });
        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), SEARCH_PREV_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_PREV_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                navigatePrev.run();
            }
        });

        final JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, SEARCH_BAR_GAP, 0));
        controls.setOpaque(false);
        controls.add(countLabel);
        controls.add(prevButton);
        controls.add(nextButton);
        controls.add(clearButton);

        final JPanel bar = new JPanel(new BorderLayout(SEARCH_BAR_GAP, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(
                SEARCH_BAR_PADDING_TOP,
                SEARCH_BAR_PADDING_HORIZONTAL,
                SEARCH_BAR_PADDING_BOTTOM,
                SEARCH_BAR_PADDING_HORIZONTAL));
        bar.add(searchField, BorderLayout.CENTER);
        bar.add(controls, BorderLayout.EAST);
        return bar;
    }

    private static JButton createSearchNavButton(final String name, final String symbol, final String tooltip) {
        final JButton button = new JButton(symbol);
        button.setName(name);
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        button.setFocusable(false);
        button.setMargin(new Insets(
                SEARCH_NAV_MARGIN_V, SEARCH_NAV_MARGIN_H, SEARCH_NAV_MARGIN_V, SEARCH_NAV_MARGIN_H));
        return button;
    }

    private boolean commitSettings(
            final JDialog dialog,
            final RenderedSettings rendered,
            final ActionFeedback feedback,
            final boolean closing) {
        try {
            final SaveOutcome outcome = rendered.saveOutcome().get();
            if (outcome == SaveOutcome.REJECTED) {
                feedback.showError(text(SETTINGS_VALIDATION_FAILED_KEY), null);
                return false;
            }
            if (outcome == SaveOutcome.SAVED_IMMEDIATE) {
                feedback.showSuccess(text(SETTINGS_SAVED_IMMEDIATE_KEY));
            } else if (outcome == SaveOutcome.SAVED_RESTART_REQUIRED) {
                feedback.showSuccess(text(SETTINGS_SAVED_KEY));
                if (closing) {
                    showMessage(dialog, text(COMMON_TURBOISM_KEY), text(SETTINGS_SAVED_KEY));
                }
            } else if (!closing) {
                feedback.showIdle("");
            }
            return true;
        } catch (RuntimeException failure) {
            final String message =
                    failure.getMessage() != null && !failure.getMessage().isBlank()
                            ? failure.getMessage()
                            : text(SETTINGS_SAVE_FAILED_KEY);
            feedback.showError(message, null);
            showError(dialog, text(COMMON_TURBOISM_KEY), message);
            return false;
        }
    }

    RenderedSettings createSettingsContent(final JDialog owner) {
        return createSettingsContent(owner, null);
    }

    RenderedSettings createSettingsContent(final JDialog owner, final Runnable onDirtyStateChanged) {
        final Runnable notifyDirty = onDirtyStateChanged != null ? onDirtyStateChanged : () -> {};
        final RuntimeSettings value = settings.read();
        final JCheckBox safeMode = new JCheckBox(text(SETTINGS_SAFE_MODE_KEY), value.safeMode());
        final JComboBox<String> logLevel = new JComboBox<>(LOG_LEVEL_OPTIONS);
        final JComboBox<String> locale = new JComboBox<>(RuntimeSettings.LOCALE_OPTIONS.toArray(String[]::new));
        locale.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object item,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                final String label = item instanceof String code ? localeDisplayLabel(i18n, code) : "";
                return super.getListCellRendererComponent(list, label, index, isSelected, cellHasFocus);
            }
        });
        locale.setSelectedItem(value.locale());
        logLevel.setSelectedItem(value.logLevel());
        final JSpinner maxLogStorage = new JSpinner(new SpinnerNumberModel(
                value.maxLogStorageMiB(),
                RuntimeSettings.MIN_MAX_LOG_STORAGE_MIB,
                RuntimeSettings.MAX_MAX_LOG_STORAGE_MIB,
                LOG_STORAGE_STEP_MIB));
        final JCheckBox skipUpdate = new JCheckBox(text(SKIP_UPDATE_KEY), value.skipStartupUpdateCheck());
        final JCheckBox skipSplash = new JCheckBox(text(SKIP_SPLASH_KEY), value.skipStartupSplash());
        final JCheckBox skipInformation = new JCheckBox(text(SKIP_INFORMATION_KEY), value.skipStartupInformation());
        controlRenderer.setControlTooltip(SKIP_UPDATE_KEY + TOOLTIP_SUFFIX, skipUpdate);
        controlRenderer.setControlTooltip(SKIP_SPLASH_KEY + TOOLTIP_SUFFIX, skipSplash);
        controlRenderer.setControlTooltip(SKIP_INFORMATION_KEY + TOOLTIP_SUFFIX, skipInformation);
        final JCheckBox separateExportSaveDirectory =
                new JCheckBox(text(SETTINGS_SEPARATE_EXPORT_KEY), value.separateExportSaveDirectory());
        final JCheckBox useTextIcon = createUseTextIconCheckBox(value);
        final JCheckBox writeConfigToProjectFile =
                new JCheckBox(text(SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY), value.writeConfigToProjectFile());
        final JCheckBox useStandaloneFormat =
                new JCheckBox(text(SETTINGS_USE_STANDALONE_FORMAT_KEY), value.useStandaloneFormat());

        safeMode.addItemListener(ignored -> notifyDirty.run());
        logLevel.addActionListener(ignored -> notifyDirty.run());
        locale.addActionListener(ignored -> notifyDirty.run());
        maxLogStorage.addChangeListener(ignored -> notifyDirty.run());
        skipUpdate.addItemListener(ignored -> notifyDirty.run());
        skipSplash.addItemListener(ignored -> notifyDirty.run());
        skipInformation.addItemListener(ignored -> notifyDirty.run());
        separateExportSaveDirectory.addItemListener(ignored -> notifyDirty.run());
        useTextIcon.addItemListener(ignored -> notifyDirty.run());
        writeConfigToProjectFile.addItemListener(ignored -> notifyDirty.run());
        useStandaloneFormat.addItemListener(ignored -> notifyDirty.run());

        final JLabel logLevelLabel = new JLabel(text(SETTINGS_LOG_LEVEL_KEY));
        final JLabel maxLogStorageLabel = new JLabel(text(SETTINGS_MAX_LOG_STORAGE_KEY));
        final JLabel localeLabel =
                new JLabel(text(SETTINGS_LOCALE_KEY) + " (" + text(SETTINGS_LOCALE_RESTART_KEY) + ")");
        controlRenderer.setControlTooltip(SETTINGS_LOG_LEVEL_KEY + TOOLTIP_SUFFIX, logLevelLabel, logLevel);
        controlRenderer.setControlTooltip(
                SETTINGS_MAX_LOG_STORAGE_KEY + TOOLTIP_SUFFIX, maxLogStorageLabel, maxLogStorage);
        controlRenderer.setControlTooltip(SETTINGS_LOCALE_KEY + TOOLTIP_SUFFIX, localeLabel, locale);
        controlRenderer.setControlTooltip(SETTINGS_SAFE_MODE_KEY + TOOLTIP_SUFFIX, safeMode);
        controlRenderer.setControlTooltip(SETTINGS_USE_TEXT_ICON_KEY + TOOLTIP_SUFFIX, useTextIcon);
        controlRenderer.setControlTooltip(SETTINGS_SEPARATE_EXPORT_KEY + TOOLTIP_SUFFIX, separateExportSaveDirectory);
        controlRenderer.setControlTooltip(
                SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY + TOOLTIP_SUFFIX, writeConfigToProjectFile);
        controlRenderer.setControlTooltip(SETTINGS_USE_STANDALONE_FORMAT_KEY + TOOLTIP_SUFFIX, useStandaloneFormat);

        final Map<String, BuiltinTab> builtins = new LinkedHashMap<>();
        final List<ResetHandle> runtimeResets = new ArrayList<>();
        final List<PendingSearchEntry> runtimeSearch = new ArrayList<>();
        final JPanel runtime = ShellWindowHost.createFormPanel();
        addBuiltinComboRow(
                runtime,
                ROW_LOG_LEVEL,
                SETTINGS_LOG_LEVEL_KEY,
                logLevelLabel,
                logLevel,
                DEFAULT_LOG_LEVEL,
                List.of(LOG_LEVEL_OPTIONS),
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinSpinnerRow(
                runtime,
                ROW_MAX_LOG_STORAGE,
                SETTINGS_MAX_LOG_STORAGE_KEY,
                maxLogStorageLabel,
                maxLogStorage,
                RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        final List<String> localeOptionLabels = RuntimeSettings.LOCALE_OPTIONS.stream()
                .map(code -> localeDisplayLabel(i18n, code))
                .toList();
        addBuiltinComboRow(
                runtime,
                ROW_LOCALE,
                SETTINGS_LOCALE_KEY,
                localeLabel,
                locale,
                RuntimeSettings.DEFAULT_LOCALE,
                localeOptionLabels,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinCheckBoxRow(
                runtime,
                ROW_SAFE_MODE,
                SETTINGS_SAFE_MODE_KEY,
                safeMode,
                DEFAULT_SAFE_MODE,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinCheckBoxRow(
                runtime,
                ROW_USE_TEXT_ICON,
                SETTINGS_USE_TEXT_ICON_KEY,
                useTextIcon,
                DEFAULT_USE_TEXT_ICON,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinCheckBoxRow(
                runtime,
                ROW_SEPARATE_EXPORT_DIR,
                SETTINGS_SEPARATE_EXPORT_KEY,
                separateExportSaveDirectory,
                DEFAULT_SEPARATE_EXPORT_SAVE_DIRECTORY,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinCheckBoxRow(
                runtime,
                ROW_WRITE_CONFIG_TO_PROJECT_FILE,
                SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY,
                writeConfigToProjectFile,
                RuntimeSettings.DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        addBuiltinCheckBoxRow(
                runtime,
                ROW_USE_STANDALONE_FORMAT,
                SETTINGS_USE_STANDALONE_FORMAT_KEY,
                useStandaloneFormat,
                RuntimeSettings.DEFAULT_USE_STANDALONE_FORMAT,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        builtins.put(
                RUNTIME_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_RUNTIME_KEY), RUNTIME_TAB_INDEX, runtime, runtimeResets, runtimeSearch));

        builtins.put(
                PERFORMANCE_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_PERFORMANCE_KEY), PERFORMANCE_TAB_INDEX, ShellWindowHost.createFormPanel()));

        final List<ResetHandle> startupResets = new ArrayList<>();
        final List<PendingSearchEntry> startupSearch = new ArrayList<>();
        final JPanel startup = ShellWindowHost.createFormPanel();
        int startupRow = STARTUP_CHANNEL_ROW + 1;
        addBuiltinCheckBoxRow(
                startup,
                startupRow++,
                SKIP_UPDATE_KEY,
                skipUpdate,
                DEFAULT_SKIP_STARTUP_UPDATE_CHECK,
                notifyDirty,
                startupResets,
                startupSearch);
        addBuiltinCheckBoxRow(
                startup,
                startupRow++,
                SKIP_SPLASH_KEY,
                skipSplash,
                DEFAULT_SKIP_STARTUP_SPLASH,
                notifyDirty,
                startupResets,
                startupSearch);
        addBuiltinCheckBoxRow(
                startup,
                startupRow,
                SKIP_INFORMATION_KEY,
                skipInformation,
                DEFAULT_SKIP_STARTUP_INFORMATION,
                notifyDirty,
                startupResets,
                startupSearch);
        builtins.put(
                STARTUP_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_STARTUP_KEY), STARTUP_TAB_INDEX, startup, startupResets, startupSearch));

        final List<PendingSearchEntry> maintenanceSearch = new ArrayList<>();
        final JPanel maintenance =
                new JPanel(new FlowLayout(FlowLayout.LEFT, MAINTENANCE_FLOW_GAP, MAINTENANCE_FLOW_GAP));
        final JButton clean = new JButton(text(SETTINGS_CLEAN_EMPTY_DOCKS_KEY));
        controlRenderer.setControlTooltip(SETTINGS_CLEAN_EMPTY_DOCKS_KEY + TOOLTIP_SUFFIX, clean);
        clean.addActionListener(ignored -> CoreDialogs.message(
                owner, text(COMMON_TURBOISM_KEY), settings.cleanEmptyDocks().message()));
        maintenance.add(clean);
        maintenanceSearch.add(
                searchEntryForButton(SETTINGS_CLEAN_EMPTY_DOCKS_KEY, clean));
        final JButton guide = new JButton(text(NEW_USER_GUIDE_LABEL_KEY));
        controlRenderer.setControlTooltip(NEW_USER_GUIDE_LABEL_KEY + TOOLTIP_SUFFIX, guide);
        guide.addActionListener(ignored -> openGuide.run());
        maintenance.add(guide);
        maintenanceSearch.add(searchEntryForButton(NEW_USER_GUIDE_LABEL_KEY, guide));
        final JButton openHome = new JButton(text(OPEN_HOME_LABEL_KEY));
        controlRenderer.setControlTooltip(OPEN_HOME_LABEL_KEY + TOOLTIP_SUFFIX, openHome);
        openHome.addActionListener(ignored -> CoreDialogs.openDirectory(
                owner, text(COMMON_TURBOISM_KEY), homeDirectory.orElse(null), text(SETTINGS_OPEN_HOME_FAILED_KEY)));
        maintenance.add(openHome);
        maintenanceSearch.add(searchEntryForButton(OPEN_HOME_LABEL_KEY, openHome));
        final boolean transferBusy = profileTransfer.isTransferInProgress();
        final JButton exportProfile = new JButton(text(EXPORT_PROFILE_LABEL_KEY));
        exportProfile.setEnabled(!transferBusy);
        controlRenderer.setControlTooltip(EXPORT_PROFILE_LABEL_KEY + TOOLTIP_SUFFIX, exportProfile);
        exportProfile.addActionListener(ignored -> profileTransfer.exportProfileInteractive(owner));
        maintenance.add(exportProfile);
        maintenanceSearch.add(searchEntryForButton(EXPORT_PROFILE_LABEL_KEY, exportProfile));
        final JButton importProfile = new JButton(text(IMPORT_PROFILE_LABEL_KEY));
        importProfile.setEnabled(!transferBusy);
        controlRenderer.setControlTooltip(IMPORT_PROFILE_LABEL_KEY + TOOLTIP_SUFFIX, importProfile);
        importProfile.addActionListener(ignored -> profileTransfer.importProfileInteractive(owner));
        maintenance.add(importProfile);
        maintenanceSearch.add(searchEntryForButton(IMPORT_PROFILE_LABEL_KEY, importProfile));
        this.exportProfileButton = exportProfile;
        this.importProfileButton = importProfile;
        builtins.put(
                MAINTENANCE_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_MAINTENANCE_KEY),
                        MAINTENANCE_TAB_INDEX,
                        maintenance,
                        List.of(),
                        maintenanceSearch));

        final RenderedSettings rendered = renderSettings(owner, builtins, notifyDirty);
        final RuntimeSettings[] lastSaved = {value};
        final Supplier<RuntimeSettings> currentRuntime = () -> settingsFromControls(
                safeMode.isSelected(),
                (String) logLevel.getSelectedItem(),
                ((Number) maxLogStorage.getValue()).intValue(),
                skipUpdate.isSelected(),
                skipSplash.isSelected(),
                skipInformation.isSelected(),
                separateExportSaveDirectory.isSelected(),
                (String) locale.getSelectedItem(),
                useTextIcon.isSelected(),
                writeConfigToProjectFile.isSelected(),
                useStandaloneFormat.isSelected());
        final BooleanSupplier isDirty = () ->
                !currentRuntime.get().equals(lastSaved[0]) || rendered.isDirty().getAsBoolean();
        final Supplier<SaveOutcome> saveOutcome = () -> {
            final SaveOutcome contributed = rendered.saveOutcome().get();
            if (contributed == SaveOutcome.REJECTED) {
                return SaveOutcome.REJECTED;
            }
            final RuntimeSettings next = currentRuntime.get();
            final boolean runtimeChanged = !next.equals(lastSaved[0]);
            boolean restartRequired = contributed == SaveOutcome.SAVED_RESTART_REQUIRED;
            if (runtimeChanged) {
                final boolean runtimeRestart = runtimeRequiresRestart(lastSaved[0], next);
                settings.save(next);
                lastSaved[0] = next;
                restartRequired = restartRequired || runtimeRestart;
            }
            if (!runtimeChanged && contributed == SaveOutcome.UNCHANGED) {
                return SaveOutcome.UNCHANGED;
            }
            return restartRequired ? SaveOutcome.SAVED_RESTART_REQUIRED : SaveOutcome.SAVED_IMMEDIATE;
        };
        return new RenderedSettings(
                rendered.tabs(),
                () -> saveOutcome.get() != SaveOutcome.REJECTED,
                saveOutcome,
                isDirty,
                rendered.canResetActiveTab(),
                rendered.resetActiveTab(),
                rendered.activeTabTitle(),
                rendered.searchEntries());
    }

    private void addBuiltinCheckBoxRow(
            final JPanel panel,
            final int row,
            final String controlId,
            final JCheckBox checkBox,
            final boolean defaultValue,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> checkBox.isSelected() == defaultValue;
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsControlRenderer.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (checkBox.isSelected() == defaultValue) {
                syncReset.run();
                return false;
            }
            checkBox.setSelected(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        checkBox.addItemListener(ignored -> syncReset.run());
        final JButton resetButton = controlRenderer.createInlineResetButton(controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        controlRenderer.installResetContextMenu(isDefault, resetAction, checkBox);
        final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        trailing.setOpaque(false);
        trailing.add(resetButton);
        ShellWindowHost.addFormRow(panel, row, checkBox, trailing);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new PendingSearchEntry(
                null,
                null,
                controlId,
                checkBox.getText(),
                List.of(),
                collectTooltips(checkBox),
                List.of(checkBox)));
    }

    private void addBuiltinComboRow(
            final JPanel panel,
            final int row,
            final String controlId,
            final JLabel label,
            final JComboBox<String> combo,
            final String defaultValue,
            final List<String> optionLabels,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> Objects.equals(defaultValue, combo.getSelectedItem());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsControlRenderer.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (Objects.equals(defaultValue, combo.getSelectedItem())) {
                syncReset.run();
                return false;
            }
            combo.setSelectedItem(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        combo.addActionListener(ignored -> syncReset.run());
        final JButton resetButton = controlRenderer.createInlineResetButton(controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        controlRenderer.installResetContextMenu(isDefault, resetAction, label, combo);
        ShellWindowHost.addFormRow(panel, row, label, combo, resetButton);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new PendingSearchEntry(
                null,
                null,
                controlId,
                label.getText(),
                optionLabels,
                collectTooltips(label, combo),
                List.of(label, combo)));
    }

    private void addBuiltinSpinnerRow(
            final JPanel panel,
            final int row,
            final String controlId,
            final JLabel label,
            final JSpinner spinner,
            final int defaultValue,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> ((Number) spinner.getValue()).intValue() == defaultValue;
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset =
                () -> SettingsControlRenderer.syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (((Number) spinner.getValue()).intValue() == defaultValue) {
                syncReset.run();
                return false;
            }
            spinner.setValue(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        spinner.addChangeListener(ignored -> syncReset.run());
        final JButton resetButton = controlRenderer.createInlineResetButton(controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        controlRenderer.installResetContextMenu(isDefault, resetAction, label, spinner);
        ShellWindowHost.addFormRow(panel, row, label, spinner, resetButton);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new PendingSearchEntry(
                null,
                null,
                controlId,
                label.getText(),
                List.of(),
                collectTooltips(label, spinner),
                List.of(label, spinner)));
    }

    private static PendingSearchEntry searchEntryForButton(final String controlId, final JButton button) {
        return new PendingSearchEntry(
                null,
                null,
                controlId,
                button.getText(),
                List.of(),
                collectTooltips(button),
                List.of(button));
    }

    private static List<String> collectTooltips(final JComponent... components) {
        final List<String> tooltips = new ArrayList<>();
        for (JComponent component : components) {
            if (component == null) {
                continue;
            }
            final String plain = SettingsSearchSupport.stripHtml(component.getToolTipText());
            if (!plain.isEmpty() && !tooltips.contains(plain)) {
                tooltips.add(plain);
            }
        }
        return List.copyOf(tooltips);
    }

    private static List<String> collectTooltips(final List<JComponent> components) {
        final List<String> tooltips = new ArrayList<>();
        for (JComponent component : components) {
            final String plain = SettingsSearchSupport.stripHtml(component.getToolTipText());
            if (!plain.isEmpty() && !tooltips.contains(plain)) {
                tooltips.add(plain);
            }
            for (Component child : component.getComponents()) {
                if (child instanceof JComponent childComponent) {
                    final String childTip = SettingsSearchSupport.stripHtml(childComponent.getToolTipText());
                    if (!childTip.isEmpty() && !tooltips.contains(childTip)) {
                        tooltips.add(childTip);
                    }
                }
            }
        }
        return List.copyOf(tooltips);
    }

    private static List<JComponent> captureAddedComponents(final JPanel content, final int beforeCount) {
        final int afterCount = content.getComponentCount();
        if (afterCount <= beforeCount) {
            return List.of();
        }
        final List<JComponent> captured = new ArrayList<>(afterCount - beforeCount);
        for (int i = beforeCount; i < afterCount; i++) {
            if (content.getComponent(i) instanceof JComponent component) {
                captured.add(component);
            }
        }
        return List.copyOf(captured);
    }

    private static List<String> extractOptionLabels(final SettingsControl control) {
        if (control instanceof SettingsControl.Choice choice) {
            return choice.options().stream().map(SettingsControl.Option::label).toList();
        }
        return List.of();
    }

    JCheckBox createUseTextIconCheckBox(final RuntimeSettings value) {
        return new JCheckBox(text(SETTINGS_USE_TEXT_ICON_KEY), value.useTextIcon());
    }

    static RuntimeSettings settingsFromControls(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale,
            final boolean useTextIcon) {
        return settingsFromControls(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon,
                RuntimeSettings.DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE,
                RuntimeSettings.DEFAULT_USE_STANDALONE_FORMAT);
    }

    static RuntimeSettings settingsFromControls(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale,
            final boolean useTextIcon,
            final boolean writeConfigToProjectFile,
            final boolean useStandaloneFormat) {
        return new RuntimeSettings(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon,
                writeConfigToProjectFile,
                useStandaloneFormat);
    }

    /** Returns the localized Automatic label or native language name for a stored locale option. */
    static String localeDisplayLabel(final PluginLocalization i18n, final String localeCode) {
        if (localeCode == null) {
            return "";
        }
        return switch (localeCode) {
            case RuntimeSettings.DEFAULT_LOCALE -> i18n.text(SETTINGS_LOCALE_AUTO_KEY);
            case "en" -> "English";
            case "ja" -> "日本語";
            case "ko" -> "한국어";
            case "zh-Hans" -> "简体中文";
            case "zh-Hant" -> "繁體中文";
            default -> localeCode;
        };
    }

    /** Returns {@code true} when any restart-requiring field differs between {@code previous} and {@code next}. */
    static boolean runtimeRequiresRestart(final RuntimeSettings previous, final RuntimeSettings next) {
        return previous.safeMode() != next.safeMode()
                || !Objects.equals(previous.locale(), next.locale())
                || previous.useTextIcon() != next.useTextIcon()
                || previous.separateExportSaveDirectory() != next.separateExportSaveDirectory()
                || previous.skipStartupUpdateCheck() != next.skipStartupUpdateCheck()
                || previous.skipStartupSplash() != next.skipStartupSplash()
                || previous.skipStartupInformation() != next.skipStartupInformation();
    }

    static void saveAndClose(final BooleanSupplier save, final Runnable close) {
        if (Objects.requireNonNull(save, "save").getAsBoolean()) {
            Objects.requireNonNull(close, "close").run();
        }
    }

    RenderedSettings renderSettings(final JDialog owner, final Map<String, BuiltinTab> builtins) {
        return renderSettings(owner, builtins, null);
    }

    RenderedSettings renderSettings(
            final JDialog owner, final Map<String, BuiltinTab> builtins, final Runnable onDirtyStateChanged) {
        final Runnable notifyDirty = onDirtyStateChanged != null ? onDirtyStateChanged : () -> {};
        final List<RenderedTab> renderedTabs = new ArrayList<>();
        for (Map.Entry<String, BuiltinTab> entry : builtins.entrySet()) {
            renderedTabs.add(new RenderedTab(
                    entry.getKey(),
                    entry.getValue().title(),
                    entry.getValue().index(),
                    entry.getValue().panel(),
                    new ArrayList<>(entry.getValue().resets()),
                    new ArrayList<>(entry.getValue().searchEntries())));
        }
        final List<ContributedSaver> saves = new ArrayList<>();
        final List<SettingsSnapshot.Tab> tabsToRender = settingsContributions instanceof SettingsContributionStore store
                ? store.snapshotFramework()
                : settingsContributions.snapshot();
        for (SettingsSnapshot.Tab tab : tabsToRender) {
            final RenderedTab rendered = renderedTabs.stream()
                    .filter(candidate -> candidate.id().equals(tab.id()))
                    .findFirst()
                    .orElseGet(() -> {
                        final RenderedTab created = new RenderedTab(
                                tab.id(),
                                tab.title(),
                                tab.index().orElse(Integer.MAX_VALUE),
                                ShellWindowHost.createFormPanel(),
                                new ArrayList<>(),
                                new ArrayList<>());
                        renderedTabs.add(created);
                        return created;
                    });
            final PerformanceToggleCoordinator toggleCoordinator = new PerformanceToggleCoordinator(notifyDirty);
            final JPanel outer = rendered.panel();
            JPanel content = outer;
            PendingSection activeSection = null;
            ContributedSaver cubismJvmSave = null;
            final boolean tabRequiresRestart = PERFORMANCE_TAB_ID.equals(tab.id());
            int row = ShellWindowHost.nextFormRow(outer);
            for (SettingsSnapshot.Entry entry : tab.contributions()) {
                final SettingsControl control = entry.contribution().control();
                if (STARTUP_TAB_ID.equals(tab.id())
                        && CoreUpdateSettingsContribution.CHANNEL_CONTRIBUTION_ID.equals(control.id())) {
                    final int beforeCount = outer.getComponentCount();
                    final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                            owner, outer, STARTUP_CHANNEL_ROW, control, null, null, notifyDirty);
                    saves.add(new ContributedSaver(tab.id(), save, false));
                    rendered.resets().add(ResetHandle.fromSaver(save));
                    final List<JComponent> added = captureAddedComponents(outer, beforeCount);
                    rendered.searchEntries()
                            .add(new PendingSearchEntry(
                                    null,
                                    null,
                                    control.id(),
                                    control.label(),
                                    extractOptionLabels(control),
                                    collectTooltips(added),
                                    added));
                } else if (control instanceof SettingsControl.Note note
                        && note.id().startsWith(PERFORMANCE_SECTION_PREFIX)) {
                    flushSection(outer, activeSection, toggleCoordinator, rendered.searchEntries());
                    activeSection = new PendingSection(
                            note.id(),
                            note.label(),
                            ShellWindowHost.createFormPanel(),
                            new ArrayList<>(),
                            new ArrayList<>());
                    content = activeSection.content();
                    row = 0;
                } else {
                    final int beforeCount = content.getComponentCount();
                    final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                            owner,
                            content,
                            row++,
                            control,
                            toggleCoordinator,
                            activeSection != null ? activeSection.toggles() : null,
                            notifyDirty);
                    final ContributedSaver contributed = new ContributedSaver(tab.id(), save, tabRequiresRestart);
                    if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(control.id())) {
                        cubismJvmSave = contributed;
                    } else {
                        saves.add(contributed);
                    }
                    rendered.resets().add(ResetHandle.fromSaver(save));
                    final List<JComponent> added = captureAddedComponents(content, beforeCount);
                    final PendingSearchEntry searchItem = new PendingSearchEntry(
                            activeSection != null ? activeSection.title() : null,
                            null,
                            control.id(),
                            control.label(),
                            extractOptionLabels(control),
                            collectTooltips(added),
                            added);
                    if (activeSection != null) {
                        activeSection.searchItems().add(searchItem);
                    } else {
                        rendered.searchEntries().add(searchItem);
                    }
                }
            }
            // Persist the JVM choice after the custom GraalVM path so validation reads the updated path.
            if (cubismJvmSave != null) {
                saves.add(cubismJvmSave);
            }
            flushSection(outer, activeSection, toggleCoordinator, rendered.searchEntries());
            toggleCoordinator.syncGroupStates();
        }
        if (plugins instanceof PluginAutoUpdateControl pluginUpdates && pluginUpdates.autoUpdateAvailable()) {
            final boolean alreadyContributed = settingsContributions.snapshot().stream()
                    .flatMap(tab -> tab.contributions().stream())
                    .anyMatch(entry -> CoreUpdateSettingsContribution.PLUGIN_UPDATES_CONTRIBUTION_ID.equals(
                            entry.contribution().id()));
            if (!alreadyContributed) {
                renderedTabs.stream()
                        .filter(candidate -> STARTUP_TAB_ID.equals(candidate.id()))
                        .findFirst()
                        .ifPresent(startupTab -> {
                            final int row = ShellWindowHost.nextFormRow(startupTab.panel());
                            final int beforeCount = startupTab.panel().getComponentCount();
                            final SettingsControl pluginUpdatesControl = CoreUpdateSettingsContribution
                                    .createPluginUpdates(i18n, pluginUpdates)
                                    .control();
                            final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                                    owner, startupTab.panel(), row, pluginUpdatesControl, null, null, notifyDirty);
                            saves.add(new ContributedSaver(STARTUP_TAB_ID, save, false));
                            startupTab.resets().add(ResetHandle.fromSaver(save));
                            final List<JComponent> added = captureAddedComponents(startupTab.panel(), beforeCount);
                            startupTab
                                    .searchEntries()
                                    .add(new PendingSearchEntry(
                                            null,
                                            null,
                                            pluginUpdatesControl.id(),
                                            pluginUpdatesControl.label(),
                                            List.of(),
                                            collectTooltips(added),
                                            added));
                        });
            }
        }
        renderedTabs.sort(Comparator.comparingInt(RenderedTab::index).thenComparing(RenderedTab::id));
        final JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        final Map<String, Integer> tabIndices = new LinkedHashMap<>();
        final List<List<ResetHandle>> resetsByTabIndex = new ArrayList<>();
        final List<SearchEntry> allSearchEntries = new ArrayList<>();
        for (RenderedTab tab : renderedTabs) {
            ShellWindowHost.finishForm(tab.panel());
            tab.panel().getAccessibleContext().setAccessibleName(tab.title());
            final int tabIndex = tabs.getTabCount();
            tabIndices.put(tab.id(), tabIndex);
            resetsByTabIndex.add(List.copyOf(tab.resets()));
            for (PendingSearchEntry pending : tab.searchEntries()) {
                allSearchEntries.add(new SearchEntry(
                        tabIndex,
                        tab.title(),
                        pending.sectionTitle(),
                        pending.sectionPanel(),
                        pending.controlId(),
                        pending.label(),
                        pending.optionLabels(),
                        pending.tooltips(),
                        pending.components()));
            }
            tabs.addTab(tab.title(), new SettingsPageScrollPane(tab.panel()));
        }
        final Supplier<SaveOutcome> saveOutcome = () -> {
            boolean anySaved = false;
            boolean restartRequired = false;
            for (ContributedSaver save : saves) {
                final SettingsControlRenderer.ControlSaveStatus status;
                try {
                    status = save.saver().save();
                } catch (RuntimeException failure) {
                    focusFailingControl(tabs, tabIndices, save);
                    throw failure;
                }
                if (status == SettingsControlRenderer.ControlSaveStatus.REJECTED) {
                    focusFailingControl(tabs, tabIndices, save);
                    return SaveOutcome.REJECTED;
                }
                if (status == SettingsControlRenderer.ControlSaveStatus.SAVED) {
                    anySaved = true;
                    if (save.requiresRestart()) {
                        restartRequired = true;
                    }
                }
            }
            if (!anySaved) {
                return SaveOutcome.UNCHANGED;
            }
            return restartRequired ? SaveOutcome.SAVED_RESTART_REQUIRED : SaveOutcome.SAVED_IMMEDIATE;
        };
        final BooleanSupplier isDirty = () -> {
            for (ContributedSaver save : saves) {
                if (save.saver().isDirty()) {
                    return true;
                }
            }
            return false;
        };
        final BooleanSupplier canResetActiveTab = () -> {
            final int selected = tabs.getSelectedIndex();
            if (selected < 0 || selected >= resetsByTabIndex.size()) {
                return false;
            }
            for (ResetHandle handle : resetsByTabIndex.get(selected)) {
                if (handle.hasDefault() && !handle.isDefault().getAsBoolean()) {
                    return true;
                }
            }
            return false;
        };
        final Runnable resetActiveTab = () -> {
            final int selected = tabs.getSelectedIndex();
            if (selected < 0 || selected >= resetsByTabIndex.size()) {
                return;
            }
            boolean anyReset = false;
            for (ResetHandle handle : resetsByTabIndex.get(selected)) {
                if (handle.hasDefault() && handle.resetAction().getAsBoolean()) {
                    anyReset = true;
                }
            }
            if (anyReset) {
                tabs.repaint();
            }
        };
        final Supplier<String> activeTabTitle = () -> {
            final int selected = tabs.getSelectedIndex();
            return selected >= 0 && selected < tabs.getTabCount() ? tabs.getTitleAt(selected) : "";
        };
        return new RenderedSettings(
                tabs,
                () -> saveOutcome.get() != SaveOutcome.REJECTED,
                saveOutcome,
                isDirty,
                canResetActiveTab,
                resetActiveTab,
                activeTabTitle,
                List.copyOf(allSearchEntries));
    }

    private JDialog liveSettingsDialog() {
        final JDialog current = settingsSlot.current();
        return current != null && current.isDisplayable() ? current : null;
    }

    private void reloadSettingsDialogIfOwner(final JDialog owner) {
        if (owner != null && owner.isDisplayable() && settingsSlot.current() == owner) {
            settingsSlot.replaceNow(createSettingsDialog());
        }
    }

    private void onProfileImportApplied(final java.awt.Window owner, final boolean restartRequired) {
        reloadSettingsDialogAfterImport(owner);
        onProfileImported.accept(restartRequired);
    }

    private void reloadSettingsDialogAfterImport(final java.awt.Window owner) {
        final JDialog current = settingsSlot.current();
        if (current != null && current.isDisplayable() && (owner == null || current == owner || current.isShowing())) {
            settingsSlot.replaceNow(createSettingsDialog());
        }
    }

    private void setProfileTransferBusy(final boolean busy) {
        final boolean enabled = !busy;
        if (exportProfileButton != null) {
            exportProfileButton.setEnabled(enabled);
        }
        if (importProfileButton != null) {
            importProfileButton.setEnabled(enabled);
        }
    }

    private void flushSection(
            final JPanel outer,
            final PendingSection pending,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PendingSearchEntry> tabSearchEntries) {
        if (pending == null) {
            return;
        }
        final String groupToggleTooltip =
                controlRenderer.formatTooltipForKey(OptimizationSettingsContribution.GROUP_TOGGLE_TOOLTIP_KEY);
        final JCheckBox groupCheckBox = toggleCoordinator.createGroupCheckBox(
                pending.noteId(), pending.title(), groupToggleTooltip, pending.toggles());
        final boolean expandedByDefault = !LEGACY_SECTION_NOTE_ID.equals(pending.noteId());
        final JPanel section = CollapsibleSection.create(
                pending.title(), pending.content(), expandedByDefault, i18n.locale(), groupCheckBox);
        controlRenderer.applyControlTooltip(pending.noteId(), section);
        ShellWindowHost.addFormSection(outer, ShellWindowHost.nextFormRow(outer), section);
        final String sectionTip = SettingsSearchSupport.stripHtml(section.getToolTipText());
        if (pending.searchItems().isEmpty()) {
            final List<String> tips = sectionTip.isEmpty() ? List.of() : List.of(sectionTip);
            tabSearchEntries.add(new PendingSearchEntry(
                    pending.title(), section, pending.noteId(), pending.title(), List.of(), tips, List.of(section)));
        } else {
            for (PendingSearchEntry item : pending.searchItems()) {
                final List<String> mergedTips = new ArrayList<>(item.tooltips());
                if (!sectionTip.isEmpty() && !mergedTips.contains(sectionTip)) {
                    mergedTips.add(sectionTip);
                }
                tabSearchEntries.add(new PendingSearchEntry(
                        pending.title(),
                        section,
                        item.controlId(),
                        item.label(),
                        item.optionLabels(),
                        List.copyOf(mergedTips),
                        item.components()));
            }
        }
    }

    private static void focusFailingControl(
            final JTabbedPane tabs, final Map<String, Integer> tabIndices, final ContributedSaver save) {
        final Integer tabIndex = tabIndices.get(save.tabId());
        if (tabIndex != null && tabIndex >= 0 && tabIndex < tabs.getTabCount()) {
            tabs.setSelectedIndex(tabIndex);
        }
        SettingsControlRenderer.focusControl(save.saver().focusTarget());
    }

    private void showMessage(final JDialog owner, final String title, final String message) {
        final MessageDisplayer displayer = testMessageDisplayer;
        if (displayer != null) {
            displayer.show(owner, title, message);
            return;
        }
        CoreDialogs.message(owner, title, message);
    }

    private void showError(final JDialog owner, final String title, final String message) {
        final MessageDisplayer displayer = testMessageDisplayer;
        if (displayer != null) {
            displayer.show(owner, title, message);
            return;
        }
        CoreDialogs.error(owner, title, message);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    record BuiltinTab(
            String title,
            int index,
            JPanel panel,
            List<ResetHandle> resets,
            List<PendingSearchEntry> searchEntries) {
        BuiltinTab(final String title, final int index, final JPanel panel) {
            this(title, index, panel, List.of(), List.of());
        }
    }

    private record RenderedTab(
            String id,
            String title,
            int index,
            JPanel panel,
            List<ResetHandle> resets,
            List<PendingSearchEntry> searchEntries) {}

    private record ContributedSaver(
            String tabId, SettingsControlRenderer.ControlSaver saver, boolean requiresRestart) {}

    record ResetHandle(boolean hasDefault, BooleanSupplier isDefault, BooleanSupplier resetAction) {
        static ResetHandle fromSaver(final SettingsControlRenderer.ControlSaver saver) {
            return new ResetHandle(saver.hasDefault(), saver::isDefault, saver::resetToDefault);
        }
    }

    record PendingSearchEntry(
            String sectionTitle,
            JPanel sectionPanel,
            String controlId,
            String label,
            List<String> optionLabels,
            List<String> tooltips,
            List<JComponent> components) {}

    record SearchEntry(
            int tabIndex,
            String tabTitle,
            String sectionTitle,
            JPanel sectionPanel,
            String controlId,
            String label,
            List<String> optionLabels,
            List<String> tooltips,
            List<JComponent> components) {
        boolean matches(final String normalizedQuery) {
            if (SettingsSearchSupport.containsIgnoreCase(tabTitle, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(sectionTitle, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(controlId, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(label, normalizedQuery)) {
                return true;
            }
            for (String optionLabel : optionLabels) {
                if (SettingsSearchSupport.containsIgnoreCase(optionLabel, normalizedQuery)) {
                    return true;
                }
            }
            for (String tooltip : tooltips) {
                if (SettingsSearchSupport.containsIgnoreCase(tooltip, normalizedQuery)) {
                    return true;
                }
            }
            return false;
        }
    }

    record RenderedSettings(
            JTabbedPane tabs,
            BooleanSupplier save,
            Supplier<SaveOutcome> saveOutcome,
            BooleanSupplier isDirty,
            BooleanSupplier canResetActiveTab,
            Runnable resetActiveTab,
            Supplier<String> activeTabTitle,
            List<SearchEntry> searchEntries) {
        RenderedSettings(final JTabbedPane tabs, final BooleanSupplier save, final Supplier<SaveOutcome> saveOutcome) {
            this(tabs, save, saveOutcome, () -> false);
        }

        RenderedSettings(
                final JTabbedPane tabs,
                final BooleanSupplier save,
                final Supplier<SaveOutcome> saveOutcome,
                final BooleanSupplier isDirty) {
            this(tabs, save, saveOutcome, isDirty, () -> false, () -> {}, () -> "", List.of());
        }
    }

    private record PendingSection(
            String noteId,
            String title,
            JPanel content,
            List<PerformanceToggleCoordinator.ToggleEntry> toggles,
            List<PendingSearchEntry> searchItems) {}
}
