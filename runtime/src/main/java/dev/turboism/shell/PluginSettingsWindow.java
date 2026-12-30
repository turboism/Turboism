package dev.turboism.shell;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.shell.SettingsFooterPanel.ResetPageState;
import dev.turboism.shell.settings.SettingsSearchSupport;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Dedicated window providing a unified space for all plugin-contributed settings,
 * listing contributing plugins on the left and their settings pages on the right.
 */
final class PluginSettingsWindow {

    @FunctionalInterface
    interface ControlRenderer {
        BooleanSupplier render(JDialog owner, JPanel panel, int row, SettingsControl control);

        default SettingsControlRenderer.ControlSaver renderWithFocus(
                final JDialog owner, final JPanel panel, final int row, final SettingsControl control) {
            final BooleanSupplier saver = render(owner, panel, row, control);
            return () -> saver.getAsBoolean()
                    ? SettingsControlRenderer.ControlSaveStatus.SAVED
                    : SettingsControlRenderer.ControlSaveStatus.REJECTED;
        }

        default SettingsControlRenderer.ControlSaver renderWithFocus(
                final JDialog owner,
                final JPanel panel,
                final int row,
                final SettingsControl control,
                final Runnable onDirtyStateChanged) {
            return renderWithFocus(owner, panel, row, control);
        }

        default boolean tracksDirtyState() {
            return false;
        }
    }

    @FunctionalInterface
    private interface FailureFocus {
        void focus(String pluginId, int tabIndex, JComponent focusTarget);
    }

    static final String SINGLE_PLUGIN_DIALOG_NAME = "turboism.plugin-settings.single-plugin";
    static final String SEARCH_FIELD_NAME = "plugin-settings.search";
    static final String SEARCH_HIGHLIGHT_PROPERTY = SettingsSearchSupport.HIGHLIGHT_PROPERTY;

    private static final String SECTION_ID_PREFIX = "section.";
    private static final String SECTION_ID_INFIX = ".section.";
    private static final String TITLE_SEPARATOR = " — ";
    private static final String SIDEBAR_CARD_LIST = "list";
    private static final String SIDEBAR_CARD_EMPTY = "empty";
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final int MODAL_DIALOG_WIDTH = 760;
    private static final int MODAL_DIALOG_HEIGHT = 620;
    private static final int LAYOUT_GAP = 8;
    private static final int SCROLL_BORDER_PADDING = 4;

    private final PluginLocalization i18n;
    private final SettingsContributionStore settingsStore;
    private final CorePluginManagement plugins;
    private final ControlRenderer controlRenderer;
    private final Executor metadataExecutor;
    private final Runnable openInstalledPlugins;
    private final Runnable openPluginMarket;
    private final ConcurrentHashMap<String, String> cachedPluginNames = new ConcurrentHashMap<>();
    private JDialog dialog;
    private Consumer<String> activePluginSelector;
    private long listRefreshRequest;

    PluginSettingsWindow(
            final PluginLocalization i18n,
            final SettingsContributionStore settingsStore,
            final CorePluginManagement plugins,
            final ControlRenderer controlRenderer) {
        this(i18n, settingsStore, plugins, controlRenderer, null, null, null);
    }

    PluginSettingsWindow(
            final PluginLocalization i18n,
            final SettingsContributionStore settingsStore,
            final CorePluginManagement plugins,
            final ControlRenderer controlRenderer,
            final Executor metadataExecutor) {
        this(i18n, settingsStore, plugins, controlRenderer, metadataExecutor, null, null);
    }

    PluginSettingsWindow(
            final PluginLocalization i18n,
            final SettingsContributionStore settingsStore,
            final CorePluginManagement plugins,
            final ControlRenderer controlRenderer,
            final Executor metadataExecutor,
            final Runnable openInstalledPlugins,
            final Runnable openPluginMarket) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settingsStore = settingsStore;
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.controlRenderer = Objects.requireNonNull(controlRenderer, "controlRenderer");
        this.metadataExecutor = metadataExecutor;
        this.openInstalledPlugins = openInstalledPlugins;
        this.openPluginMarket = openPluginMarket;
    }

    /** Seeds the thread-safe display-name cache from an off-EDT plugin list read. */
    void cachePluginDisplayNames(final List<CorePluginManagement.PluginInfo> installed) {
        if (installed == null) {
            return;
        }
        for (CorePluginManagement.PluginInfo info : installed) {
            if (info != null
                    && info.id() != null
                    && info.name() != null
                    && !info.name().isBlank()) {
                cachedPluginNames.put(info.id(), info.name());
            }
        }
    }

    void show(final Optional<String> initialPluginId) {
        CoreDialogs.onEdt(() -> {
            if (dialog != null && dialog.isVisible()) {
                if (activePluginSelector != null) {
                    initialPluginId.ifPresent(activePluginSelector);
                    CoreDialogs.show(dialog);
                    return;
                }
                if (settingsStore == null
                        || settingsStore.contributingPluginIds().isEmpty()) {
                    CoreDialogs.show(dialog);
                    return;
                }
            }
            if (dialog != null) {
                dialog.dispose();
                dialog = null;
                activePluginSelector = null;
            }
            dialog = createDialog(initialPluginId);
            CoreDialogs.show(dialog);
        });
    }

    /** Package-private test seam exposing the currently managed unified plugin settings dialog. */
    JDialog currentDialog() {
        return dialog;
    }

    /**
     * Opens a modal single-plugin settings dialog parented to {@code owner}, rendering the same
     * sections, controls, and save bindings as the unified Plugin Settings window.
     */
    boolean showModalForPlugin(final Window owner, final String pluginId) {
        if (pluginId == null || pluginId.isBlank() || settingsStore == null) {
            return false;
        }
        if (settingsStore.snapshotForPlugin(pluginId).isEmpty()) {
            return false;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            return showModalOnEdt(owner, pluginId);
        }
        CoreDialogs.onEdt(() -> showModalOnEdt(owner, pluginId));
        return true;
    }

    private boolean showModalOnEdt(final Window owner, final String pluginId) {
        final JDialog modal = createModalDialogForPlugin(owner, pluginId);
        if (modal == null) {
            return false;
        }
        modal.setLocationRelativeTo(owner != null ? owner : modal.getOwner());
        CoreDialogs.fitIntoUsableArea(modal);
        modal.setVisible(true);
        modal.dispose();
        return true;
    }

    /** Builds a modal single-plugin settings dialog without showing it, allowing offscreen tests. */
    JDialog createModalDialogForPlugin(final Window owner, final String pluginId) {
        if (pluginId == null || pluginId.isBlank() || settingsStore == null) {
            return null;
        }
        final List<SettingsSnapshot.Tab> tabs = settingsStore.snapshotForPlugin(pluginId);
        if (tabs.isEmpty()) {
            return null;
        }
        final String fallbackName = seedPluginDisplayName(pluginId, tabs);
        final String titleSuffix = TITLE_SEPARATOR + i18n.text("plugin-settings.title");
        final String title = fallbackName + titleSuffix;
        final Window effectiveOwner = owner != null ? owner : CoreDialogs.owner();
        final JDialog modal = TurboismWindowFactory.dialog(effectiveOwner, title, true);
        if (modal == null) {
            return null;
        }
        final AtomicBoolean disposed = new AtomicBoolean();
        modal.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                disposed.set(true);
            }
        });
        modal.setName(SINGLE_PLUGIN_DIALOG_NAME);
        modal.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));

        final Runnable[] refreshDirty = {() -> {}};
        final List<SaveBinding> allSaves = new ArrayList<>();
        final Map<String, JTabbedPane> tabbedPanes = new HashMap<>();
        final JPanel pluginPanel =
                renderPluginTabs(modal, pluginId, tabs, allSaves, tabbedPanes, null, () -> refreshDirty[0].run());
        pluginPanel.setBorder(BorderFactory.createEmptyBorder(LAYOUT_GAP, LAYOUT_GAP, 0, LAYOUT_GAP));

        final ActionFeedback feedback = createSettingsFeedback();
        final FailureFocus focusFailure = (failingPluginId, failingTabIndex, focusTarget) -> {
            final JTabbedPane tabbed = tabbedPanes.get(failingPluginId);
            if (tabbed != null && failingTabIndex >= 0 && failingTabIndex < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(failingTabIndex);
            }
            SettingsControlRenderer.focusControl(focusTarget);
        };
        final BooleanSupplier isDirty = () -> anyDirty(allSaves);
        final Runnable dismiss = modal::dispose;
        final SettingsFooterPanel.ResetPageConfig resetPage = new SettingsFooterPanel.ResetPageConfig(
                () -> activeModalScopeName(fallbackName, tabbedPanes.get(pluginId)),
                () -> resetStateForScope(allSaves, pluginId, activeTabIndex(tabbedPanes.get(pluginId))),
                () -> {
                    resetScope(allSaves, pluginId, activeTabIndex(tabbedPanes.get(pluginId)));
                    refreshDirty[0].run();
                });
        final SettingsFooterPanel footer =
                createFooterPanel(modal, allSaves, feedback, focusFailure, isDirty, dismiss, refreshDirty, resetPage);

        modal.add(pluginPanel, BorderLayout.CENTER);
        modal.add(footer, BorderLayout.SOUTH);

        final Rectangle usable = CoreDialogs.usableBounds(effectiveOwner);
        final int fittedWidth = Math.min(MODAL_DIALOG_WIDTH, usable.width);
        final int fittedHeight = Math.min(MODAL_DIALOG_HEIGHT, usable.height);
        modal.setSize(fittedWidth, fittedHeight);
        refreshModalTitleAsync(modal, pluginId, titleSuffix, disposed);
        return modal;
    }

    private String seedPluginDisplayName(final String pluginId, final List<SettingsSnapshot.Tab> tabs) {
        final String cached = cachedPluginNames.get(pluginId);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        final String firstTabTitle =
                tabs != null && !tabs.isEmpty() ? tabs.get(0).title() : null;
        return fallbackPluginDisplayName(pluginId, firstTabTitle);
    }

    private static String fallbackPluginDisplayName(final String pluginId, final String fallbackTitle) {
        return (fallbackTitle != null && !fallbackTitle.isBlank()) ? fallbackTitle : pluginId;
    }

    private void refreshModalTitleAsync(
            final JDialog modal, final String pluginId, final String titleSuffix, final AtomicBoolean disposed) {
        if (metadataExecutor == null) {
            return;
        }
        try {
            metadataExecutor.execute(() -> {
                final String resolved = readPluginDisplayNames().get(pluginId);
                if (resolved == null || resolved.isBlank()) {
                    return;
                }
                CoreDialogs.onEdt(() -> {
                    if (!disposed.get()) {
                        modal.setTitle(resolved + titleSuffix);
                    }
                });
            });
        } catch (RejectedExecutionException rejected) {
            // Window teardown already shut down the executor.
        }
    }

    private Map<String, String> readPluginDisplayNames() {
        final Map<String, String> namesById = new HashMap<>();
        try {
            for (CorePluginManagement.PluginInfo info : plugins.plugins()) {
                if (info.id() != null && info.name() != null && !info.name().isBlank()) {
                    namesById.put(info.id(), info.name());
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to existing labels when plugin metadata is unavailable.
        }
        if (!namesById.isEmpty()) {
            cachedPluginNames.putAll(namesById);
        }
        return namesById;
    }

    private ActionFeedback createSettingsFeedback() {
        final ActionFeedback feedback = new ActionFeedback(i18n);
        feedback.showIdle(i18n.text("plugin-settings.status.hint"));
        return feedback;
    }

    private SettingsFooterPanel createFooterPanel(
            final JDialog target,
            final List<SaveBinding> saves,
            final ActionFeedback feedback,
            final FailureFocus focusFailure,
            final BooleanSupplier isDirty,
            final Runnable dismiss,
            final Runnable[] refreshDirty,
            final SettingsFooterPanel.ResetPageConfig resetPage) {
        final BooleanSupplier saveAction = () -> {
            for (SaveBinding binding : saves) {
                try {
                    if (binding.saver().save() == SettingsControlRenderer.ControlSaveStatus.REJECTED) {
                        focusFailure.focus(
                                binding.pluginId(),
                                binding.tabIndex(),
                                binding.saver().focusTarget());
                        feedback.showError(i18n.text("plugin-settings.validation-failed"), null);
                        refreshDirty[0].run();
                        return false;
                    }
                } catch (RuntimeException failure) {
                    focusFailure.focus(
                            binding.pluginId(),
                            binding.tabIndex(),
                            binding.saver().focusTarget());
                    final String message = failure.getMessage() != null
                                    && !failure.getMessage().isBlank()
                            ? failure.getMessage()
                            : i18n.text("plugin-settings.validation-failed");
                    feedback.showError(message, null);
                    refreshDirty[0].run();
                    return false;
                }
            }
            feedback.showSuccess(i18n.text("plugin-settings.saved"));
            refreshDirty[0].run();
            return true;
        };
        final Runnable guardedClose = SettingsCloseGuard.install(target, i18n, isDirty, saveAction, dismiss);
        final SettingsFooterPanel footer = new SettingsFooterPanel(
                target, i18n, feedback, saveAction, saveAction, dismiss, guardedClose, resetPage);
        if (controlRenderer.tracksDirtyState()) {
            refreshDirty[0] = () -> footer.setDirty(isDirty.getAsBoolean());
            refreshDirty[0].run();
        } else {
            refreshDirty[0] = footer::refreshResetState;
            footer.applyButton().setEnabled(true);
            footer.refreshResetState();
        }
        return footer;
    }

    private static int activeTabIndex(final JTabbedPane tabbed) {
        return tabbed != null ? tabbed.getSelectedIndex() : -1;
    }

    private static String activeModalScopeName(final String pluginName, final JTabbedPane tabbed) {
        if (tabbed != null && tabbed.getSelectedIndex() >= 0 && tabbed.getSelectedIndex() < tabbed.getTabCount()) {
            return pluginName + TITLE_SEPARATOR + tabbed.getTitleAt(tabbed.getSelectedIndex());
        }
        return pluginName;
    }

    private static ResetPageState resetStateForScope(
            final List<SaveBinding> saves, final String pluginId, final int tabIndex) {
        if (pluginId == null || pluginId.isBlank()) {
            return ResetPageState.NO_DEFAULTS;
        }
        boolean hasDefault = false;
        for (SaveBinding binding : saves) {
            if (!matchesResetScope(binding, pluginId, tabIndex)
                    || !binding.saver().hasDefault()) {
                continue;
            }
            hasDefault = true;
            if (!binding.saver().isDefault()) {
                return ResetPageState.RESETTABLE;
            }
        }
        return hasDefault ? ResetPageState.ALREADY_DEFAULT : ResetPageState.NO_DEFAULTS;
    }

    private static void resetScope(final List<SaveBinding> saves, final String pluginId, final int tabIndex) {
        if (pluginId == null || pluginId.isBlank()) {
            return;
        }
        for (SaveBinding binding : saves) {
            if (matchesResetScope(binding, pluginId, tabIndex)
                    && binding.saver().hasDefault()) {
                binding.saver().resetToDefault();
            }
        }
    }

    private static boolean matchesResetScope(final SaveBinding binding, final String pluginId, final int tabIndex) {
        return pluginId.equals(binding.pluginId()) && (tabIndex < 0 || binding.tabIndex() == tabIndex);
    }

    private static boolean anyDirty(final List<SaveBinding> saves) {
        return saves.stream().anyMatch(binding -> binding.saver().isDirty());
    }

    void close() {
        CoreDialogs.onEdt(() -> {
            if (dialog != null) {
                dialog.dispose();
                dialog = null;
                activePluginSelector = null;
            }
        });
    }

    private JDialog createDialog(final Optional<String> initialPluginId) {
        final JDialog win = CoreDialogs.create(i18n.text("plugin-settings.title"), 1000, 600);
        if (win == null) return null;
        win.setLayout(new BorderLayout(8, 8));

        final List<String> contributingIds = settingsStore != null ? settingsStore.contributingPluginIds() : List.of();

        if (contributingIds.isEmpty()) {
            activePluginSelector = null;
            final JPanel emptyPanel = createEmptyPluginsPanel();

            final JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            final JButton closeButton = new JButton(i18n.text("common.close"));
            closeButton.addActionListener(e -> win.setVisible(false));
            buttonPanel.add(closeButton);

            win.add(emptyPanel, BorderLayout.CENTER);
            win.add(buttonPanel, BorderLayout.SOUTH);
            return win;
        }

        final Runnable[] refreshDirty = {() -> {}};
        final CardLayout cardLayout = new CardLayout();
        final JPanel cards = new JPanel(cardLayout);
        final List<SaveBinding> allSaves = new ArrayList<>();
        final Map<String, JTabbedPane> pluginTabbedPanes = new HashMap<>();
        final List<PluginEntry> allEntries = new ArrayList<>();

        for (String id : contributingIds) {
            final List<SettingsSnapshot.Tab> tabs = settingsStore.snapshotForPlugin(id);
            final List<String> tabTitles = tabs.stream()
                    .map(tab -> tab.title() != null ? tab.title() : "")
                    .toList();
            final List<IndexedSetting> indexedSettings = new ArrayList<>();
            final JPanel pluginPanel = renderPluginTabs(
                    win, id, tabs, allSaves, pluginTabbedPanes, indexedSettings, () -> refreshDirty[0].run());
            allEntries.add(
                    new PluginEntry(id, seedPluginDisplayName(id, tabs), tabTitles, List.copyOf(indexedSettings)));
            cards.add(pluginPanel, id);
        }

        final DefaultListModel<PluginEntry> listModel = new DefaultListModel<>();
        for (PluginEntry entry : allEntries) {
            listModel.addElement(entry);
        }

        final JTextField searchField = new JTextField();
        searchField.setName(SEARCH_FIELD_NAME);
        searchField.setToolTipText(i18n.text("plugin-settings.search.tooltip"));
        searchField.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, i18n.text("plugin-settings.search"));

        final SettingsSearchSupport.SearchHighlightState highlightState =
                new SettingsSearchSupport.SearchHighlightState(component -> {
                    final ShellThemeTokens.BadgeColors badge =
                            ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark(component));
                    return new SettingsSearchSupport.HighlightColors(badge.background(), badge.border());
                });
        final AtomicBoolean updatingFilter = new AtomicBoolean();
        final String[] lastAppliedSelection = {null, ""};
        final Runnable[] refreshResetState = {() -> {}};

        final JList<PluginEntry> pluginList = new JList<>(listModel);
        pluginList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pluginList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(
                    JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof PluginEntry entry) {
                    setText(entry.name());
                    setToolTipText(entry.id());
                }
                setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
                return this;
            }
        });

        pluginList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingFilter.get()) {
                final PluginEntry selected = pluginList.getSelectedValue();
                final String query = normalizeQuery(searchField.getText());
                if (selected != null) {
                    cardLayout.show(cards, selected.id());
                    applySearchHighlights(selected, query, pluginTabbedPanes, highlightState);
                    lastAppliedSelection[0] = selected.id();
                    lastAppliedSelection[1] = query;
                } else {
                    highlightState.clear();
                    lastAppliedSelection[0] = null;
                    lastAppliedSelection[1] = query;
                }
                refreshResetState[0].run();
            }
        });

        int initialIndex = 0;
        if (initialPluginId.isPresent()) {
            for (int i = 0; i < listModel.size(); i++) {
                if (listModel.get(i).id().equals(initialPluginId.get())) {
                    initialIndex = i;
                    break;
                }
            }
        }
        pluginList.setSelectedIndex(initialIndex);

        final JScrollPane listScroll = new JScrollPane(pluginList);
        listScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        final CardLayout sidebarCardLayout = new CardLayout();
        final JPanel sidebarListCards = new JPanel(sidebarCardLayout);
        sidebarListCards.add(listScroll, SIDEBAR_CARD_LIST);
        sidebarListCards.add(createEmptyFilterPanel(() -> searchField.setText("")), SIDEBAR_CARD_EMPTY);
        sidebarCardLayout.show(sidebarListCards, SIDEBAR_CARD_LIST);

        final Runnable applySearchFilter = () -> {
            final String query = normalizeQuery(searchField.getText());
            final PluginEntry previouslySelected = pluginList.getSelectedValue();
            final String previousId = previouslySelected != null ? previouslySelected.id() : null;
            updatingFilter.set(true);
            try {
                listModel.clear();
                int restoredIndex = -1;
                for (PluginEntry entry : allEntries) {
                    if (matchesPluginEntry(entry, query)) {
                        if (entry.id().equals(previousId)) {
                            restoredIndex = listModel.size();
                        }
                        listModel.addElement(entry);
                    }
                }
                if (listModel.isEmpty()) {
                    sidebarCardLayout.show(sidebarListCards, SIDEBAR_CARD_EMPTY);
                    highlightState.clear();
                    lastAppliedSelection[0] = null;
                    lastAppliedSelection[1] = query;
                } else {
                    sidebarCardLayout.show(sidebarListCards, SIDEBAR_CARD_LIST);
                    final int targetIndex = restoredIndex >= 0 ? restoredIndex : 0;
                    pluginList.setSelectedIndex(targetIndex);
                    final PluginEntry selected = listModel.get(targetIndex);
                    cardLayout.show(cards, selected.id());
                    final boolean unchanged = Objects.equals(lastAppliedSelection[0], selected.id())
                            && Objects.equals(lastAppliedSelection[1], query);
                    if (!unchanged) {
                        applySearchHighlights(selected, query, pluginTabbedPanes, highlightState);
                        lastAppliedSelection[0] = selected.id();
                        lastAppliedSelection[1] = query;
                    }
                }
            } finally {
                updatingFilter.set(false);
            }
            refreshResetState[0].run();
        };

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                applySearchFilter.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                applySearchFilter.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                applySearchFilter.run();
            }
        });

        final JPanel sidebar = new JPanel(new BorderLayout(0, 6));
        sidebar.add(searchField, BorderLayout.NORTH);
        sidebar.add(sidebarListCards, BorderLayout.CENTER);
        sidebar.setPreferredSize(new Dimension(240, 400));
        sidebar.setMinimumSize(new Dimension(180, 200));

        final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, cards);
        splitPane.setDividerLocation(240);
        splitPane.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));

        final Consumer<String> selectPlugin = targetPluginId -> {
            if (targetPluginId == null || targetPluginId.isBlank()) {
                return;
            }
            int matchIndex = findIndexByPluginId(listModel, targetPluginId);
            if (matchIndex < 0 && !searchField.getText().isEmpty()) {
                searchField.setText("");
                matchIndex = findIndexByPluginId(listModel, targetPluginId);
            }
            if (matchIndex >= 0) {
                pluginList.setSelectedIndex(matchIndex);
                pluginList.ensureIndexIsVisible(matchIndex);
                cardLayout.show(cards, targetPluginId);
            }
        };
        this.activePluginSelector = selectPlugin;

        final ActionFeedback feedback = createSettingsFeedback();
        final FailureFocus focusFailure = (failingPluginId, failingTabIndex, focusTarget) -> {
            selectPlugin.accept(failingPluginId);
            cardLayout.show(cards, failingPluginId);
            final JTabbedPane tabbed = pluginTabbedPanes.get(failingPluginId);
            if (tabbed != null && failingTabIndex >= 0 && failingTabIndex < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(failingTabIndex);
            }
            SettingsControlRenderer.focusControl(focusTarget);
        };
        final BooleanSupplier isDirty = () -> anyDirty(allSaves);
        final Runnable dismiss = () -> {
            win.setVisible(false);
            win.dispose();
            if (dialog == win) {
                dialog = null;
                activePluginSelector = null;
            }
        };
        final SettingsFooterPanel.ResetPageConfig resetPage = new SettingsFooterPanel.ResetPageConfig(
                () -> {
                    final PluginEntry selected = pluginList.getSelectedValue();
                    return selected == null
                            ? ""
                            : activeModalScopeName(selected.name(), pluginTabbedPanes.get(selected.id()));
                },
                () -> {
                    final PluginEntry selected = pluginList.getSelectedValue();
                    return selected == null
                            ? ResetPageState.NO_DEFAULTS
                            : resetStateForScope(
                                    allSaves, selected.id(), activeTabIndex(pluginTabbedPanes.get(selected.id())));
                },
                () -> {
                    final PluginEntry selected = pluginList.getSelectedValue();
                    if (selected != null) {
                        resetScope(allSaves, selected.id(), activeTabIndex(pluginTabbedPanes.get(selected.id())));
                        refreshDirty[0].run();
                    }
                });
        final SettingsFooterPanel footer =
                createFooterPanel(win, allSaves, feedback, focusFailure, isDirty, dismiss, refreshDirty, resetPage);
        refreshResetState[0] = footer::refreshResetState;
        footer.refreshResetState();

        win.add(splitPane, BorderLayout.CENTER);
        win.add(footer, BorderLayout.SOUTH);
        refreshListDisplayNamesAsync(win, allEntries, applySearchFilter);
        return win;
    }

    private JPanel createEmptyPluginsPanel() {
        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        final JLabel title = new JLabel(i18n.text("plugin-settings.no-plugins"), SwingConstants.CENTER);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));

        final JLabel guidance = new JLabel(
                "<html><div style='text-align:center;width:360px;'>"
                        + ShellHtml.escape(i18n.text("plugin-settings.no-plugins.guidance"))
                        + "</div></html>",
                SwingConstants.CENTER);
        guidance.setAlignmentX(Component.CENTER_ALIGNMENT);
        guidance.setForeground(ShellThemeTokens.mutedForeground(ShellThemeTokens.isDark(guidance)));

        stack.add(title);
        stack.add(Box.createVerticalStrut(8));
        stack.add(guidance);

        if (openInstalledPlugins != null || openPluginMarket != null) {
            final JPanel links = new JPanel(new FlowLayout(FlowLayout.CENTER, LAYOUT_GAP, 0));
            links.setOpaque(false);
            links.setAlignmentX(Component.CENTER_ALIGNMENT);
            if (openInstalledPlugins != null) {
                final JButton pluginsBtn = new JButton(i18n.text("plugin-settings.empty.open-plugins"));
                pluginsBtn.setName("plugin-settings.empty.open-plugins");
                pluginsBtn.addActionListener(e -> openInstalledPlugins.run());
                links.add(pluginsBtn);
            }
            if (openPluginMarket != null) {
                final JButton marketBtn = new JButton(i18n.text("plugin-settings.empty.open-market"));
                marketBtn.setName("plugin-settings.empty.open-market");
                marketBtn.addActionListener(e -> openPluginMarket.run());
                links.add(marketBtn);
            }
            stack.add(Box.createVerticalStrut(14));
            stack.add(links);
        }

        final JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.add(stack, new GridBagConstraints());
        return wrapper;
    }

    private JPanel createEmptyFilterPanel(final Runnable onClear) {
        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(16, 12, 16, 12));

        final JLabel label = new JLabel(
                "<html><div style='text-align:center;width:180px;'>"
                        + ShellHtml.escape(i18n.text("plugin-settings.no-matches"))
                        + "</div></html>",
                SwingConstants.CENTER);
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setForeground(ShellThemeTokens.mutedForeground(ShellThemeTokens.isDark(label)));

        final JButton clearButton = new JButton(i18n.text("common.clear-filters"));
        clearButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        clearButton.addActionListener(e -> onClear.run());

        stack.add(label);
        stack.add(Box.createVerticalStrut(10));
        stack.add(clearButton);

        final JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.setBorder(BorderFactory.createLineBorder(ShellThemeTokens.borderColor()));
        wrapper.add(stack, new GridBagConstraints());
        return wrapper;
    }

    private static String normalizeQuery(final String raw) {
        return SettingsSearchSupport.normalizeQuery(raw);
    }

    private static boolean matchesPluginEntry(final PluginEntry entry, final String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return true;
        }
        if (containsIgnoreCase(entry.name(), normalizedQuery)) {
            return true;
        }
        if (containsIgnoreCase(entry.id(), normalizedQuery)) {
            return true;
        }
        for (String tabTitle : entry.tabTitles()) {
            if (containsIgnoreCase(tabTitle, normalizedQuery)) {
                return true;
            }
        }
        for (IndexedSetting setting : entry.settings()) {
            if (setting.matches(normalizedQuery)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIgnoreCase(final String value, final String normalizedQuery) {
        return SettingsSearchSupport.containsIgnoreCase(value, normalizedQuery);
    }

    private static int findFirstMatchingTabIndex(final List<String> tabTitles, final String normalizedQuery) {
        for (int i = 0; i < tabTitles.size(); i++) {
            if (containsIgnoreCase(tabTitles.get(i), normalizedQuery)) {
                return i;
            }
        }
        return -1;
    }

    private static void applySearchHighlights(
            final PluginEntry selected,
            final String normalizedQuery,
            final Map<String, JTabbedPane> pluginTabbedPanes,
            final SettingsSearchSupport.SearchHighlightState highlightState) {
        highlightState.clear();
        if (selected == null || normalizedQuery == null || normalizedQuery.isEmpty()) {
            return;
        }
        final List<IndexedSetting> matches = new ArrayList<>();
        for (IndexedSetting setting : selected.settings()) {
            if (setting.matches(normalizedQuery)) {
                matches.add(setting);
            }
        }
        final JTabbedPane tabbed = pluginTabbedPanes.get(selected.id());
        if (matches.isEmpty()) {
            final int matchingTab = findFirstMatchingTabIndex(selected.tabTitles(), normalizedQuery);
            if (tabbed != null && matchingTab >= 0 && matchingTab < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(matchingTab);
            }
            return;
        }
        final IndexedSetting firstMatch = matches.get(0);
        if (tabbed != null && firstMatch.tabIndex() >= 0 && firstMatch.tabIndex() < tabbed.getTabCount()) {
            tabbed.setSelectedIndex(firstMatch.tabIndex());
        }
        for (IndexedSetting match : matches) {
            if (match.sectionPanel() != null) {
                CollapsibleSection.setExpanded(match.sectionPanel(), true);
            }
            highlightState.highlight(match.components());
        }
        final JComponent scrollTarget = SettingsSearchSupport.firstScrollTarget(firstMatch.components());
        if (scrollTarget != null) {
            SettingsSearchSupport.scrollSettingIntoView(scrollTarget);
        }
    }

    private static int findIndexByPluginId(final DefaultListModel<PluginEntry> model, final String pluginId) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).id().equals(pluginId)) {
                return i;
            }
        }
        return -1;
    }

    private void refreshListDisplayNamesAsync(
            final JDialog target, final List<PluginEntry> allEntries, final Runnable applySearchFilter) {
        if (metadataExecutor == null) {
            return;
        }
        final long request = ++listRefreshRequest;
        try {
            metadataExecutor.execute(() -> {
                final Map<String, String> namesById = readPluginDisplayNames();
                if (namesById.isEmpty()) {
                    return;
                }
                CoreDialogs.onEdt(() -> {
                    if (request != listRefreshRequest || (dialog != null && target != dialog)) {
                        return;
                    }
                    boolean changed = false;
                    for (int i = 0; i < allEntries.size(); i++) {
                        final PluginEntry current = allEntries.get(i);
                        final String resolved = namesById.get(current.id());
                        if (resolved != null && !resolved.isBlank() && !resolved.equals(current.name())) {
                            allEntries.set(
                                    i,
                                    new PluginEntry(current.id(), resolved, current.tabTitles(), current.settings()));
                            changed = true;
                        }
                    }
                    if (changed) {
                        applySearchFilter.run();
                    }
                });
            });
        } catch (RejectedExecutionException rejected) {
            // Window teardown already shut down the executor.
        }
    }

    private JPanel renderPluginTabs(
            final JDialog owner, final List<SettingsSnapshot.Tab> tabs, final List<BooleanSupplier> saves) {
        final List<SaveBinding> bindings = new ArrayList<>();
        final JPanel panel = renderPluginTabs(owner, "", tabs, bindings, new HashMap<>());
        for (SaveBinding binding : bindings) {
            saves.add(() -> binding.saver().save() != SettingsControlRenderer.ControlSaveStatus.REJECTED);
        }
        return panel;
    }

    private JPanel renderPluginTabs(
            final JDialog owner,
            final String pluginId,
            final List<SettingsSnapshot.Tab> tabs,
            final List<SaveBinding> saves,
            final Map<String, JTabbedPane> tabbedPanes) {
        return renderPluginTabs(owner, pluginId, tabs, saves, tabbedPanes, null, null);
    }

    private JPanel renderPluginTabs(
            final JDialog owner,
            final String pluginId,
            final List<SettingsSnapshot.Tab> tabs,
            final List<SaveBinding> saves,
            final Map<String, JTabbedPane> tabbedPanes,
            final List<IndexedSetting> indexedSettings,
            final Runnable onDirtyStateChanged) {
        if (tabs.isEmpty()) {
            final JPanel empty = new JPanel(new BorderLayout());
            empty.add(new JLabel(i18n.text("plugin-settings.no-plugins"), JLabel.CENTER));
            return empty;
        }

        if (tabs.size() == 1) {
            final JScrollPane scroll =
                    renderTabScrollPane(owner, pluginId, 0, tabs.get(0), saves, indexedSettings, onDirtyStateChanged);
            final JPanel container = new JPanel(new BorderLayout());
            container.add(scroll, BorderLayout.CENTER);
            return container;
        }

        final JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        for (int tabIndex = 0; tabIndex < tabs.size(); tabIndex++) {
            final SettingsSnapshot.Tab tab = tabs.get(tabIndex);
            tabbedPane.addTab(
                    tab.title(),
                    renderTabScrollPane(owner, pluginId, tabIndex, tab, saves, indexedSettings, onDirtyStateChanged));
        }
        if (onDirtyStateChanged != null) {
            tabbedPane.addChangeListener(ignored -> onDirtyStateChanged.run());
        }
        if (pluginId != null && !pluginId.isBlank()) {
            tabbedPanes.put(pluginId, tabbedPane);
        }
        final JPanel container = new JPanel(new BorderLayout());
        container.add(tabbedPane, BorderLayout.CENTER);
        return container;
    }

    private JScrollPane renderTabScrollPane(
            final JDialog owner,
            final String pluginId,
            final int tabIndex,
            final SettingsSnapshot.Tab tab,
            final List<SaveBinding> saves,
            final List<IndexedSetting> indexedSettings,
            final Runnable onDirtyStateChanged) {
        final JPanel outer = form();
        JPanel content = outer;
        PendingSection activeSection = null;
        int row = 0;
        for (SettingsSnapshot.Entry entry : tab.contributions()) {
            final SettingsControl control = entry.contribution().control();
            if (control instanceof SettingsControl.Note note && isSectionNote(note.id())) {
                flushSection(outer, activeSection, indexedSettings);
                activeSection =
                        new PendingSection(tabIndex, note.label(), new JPanel(new GridBagLayout()), new ArrayList<>());
                content = activeSection.content();
                row = 0;
            } else {
                final int beforeCount = content.getComponentCount();
                saves.add(new SaveBinding(
                        pluginId,
                        tabIndex,
                        controlRenderer.renderWithFocus(owner, content, row++, control, onDirtyStateChanged)));
                if (indexedSettings != null) {
                    final List<JComponent> rowComponents = captureAddedComponents(content, beforeCount);
                    final List<String> optionLabels = extractOptionLabels(control);
                    if (activeSection != null) {
                        activeSection
                                .items()
                                .add(new PendingIndexedSetting(
                                        control.id(), control.label(), optionLabels, rowComponents));
                    } else {
                        indexedSettings.add(new IndexedSetting(
                                tabIndex, null, null, control.id(), control.label(), optionLabels, rowComponents));
                    }
                }
            }
        }
        flushSection(outer, activeSection, indexedSettings);
        ShellWindowHost.finishForm(outer);
        final JScrollPane scroll = new SettingsPageScrollPane(outer);
        scroll.setBorder(BorderFactory.createEmptyBorder(
                SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING));
        return scroll;
    }

    private void flushSection(
            final JPanel outer, final PendingSection pending, final List<IndexedSetting> indexedSettings) {
        if (pending == null) {
            return;
        }
        final JPanel section = CollapsibleSection.create(pending.title(), pending.content(), true, i18n.locale(), null);
        ShellWindowHost.addFormSection(outer, ShellWindowHost.nextFormRow(outer), section);
        if (indexedSettings != null) {
            if (pending.items().isEmpty()) {
                if (pending.title() != null && !pending.title().isBlank()) {
                    indexedSettings.add(new IndexedSetting(
                            pending.tabIndex(),
                            pending.title(),
                            section,
                            "",
                            pending.title(),
                            List.of(),
                            List.of(section)));
                }
            } else {
                for (PendingIndexedSetting item : pending.items()) {
                    indexedSettings.add(new IndexedSetting(
                            pending.tabIndex(),
                            pending.title(),
                            section,
                            item.controlId(),
                            item.label(),
                            item.optionLabels(),
                            item.components()));
                }
            }
        }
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

    private static boolean isSectionNote(final String id) {
        return id != null && (id.startsWith(SECTION_ID_PREFIX) || id.contains(SECTION_ID_INFIX));
    }

    private static JPanel form() {
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        return panel;
    }

    private static void grid(final JPanel panel, final int row, final JComponent component) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.gridwidth = 2;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(4, 4, 4, 4);
        panel.add(component, gbc);
    }

    private static void grid(final JPanel panel, final int row, final JLabel label, final JComponent component) {
        final GridBagConstraints labelGbc = new GridBagConstraints();
        labelGbc.gridx = 0;
        labelGbc.gridy = row;
        labelGbc.anchor = GridBagConstraints.WEST;
        labelGbc.insets = new Insets(4, 4, 4, 8);
        panel.add(label, labelGbc);

        final GridBagConstraints compGbc = new GridBagConstraints();
        compGbc.gridx = 1;
        compGbc.gridy = row;
        compGbc.anchor = GridBagConstraints.WEST;
        compGbc.fill = GridBagConstraints.HORIZONTAL;
        compGbc.weightx = 1.0;
        compGbc.insets = new Insets(4, 0, 4, 4);
        panel.add(component, compGbc);
    }

    private record PluginEntry(String id, String name, List<String> tabTitles, List<IndexedSetting> settings) {}

    private record IndexedSetting(
            int tabIndex,
            String sectionTitle,
            JPanel sectionPanel,
            String controlId,
            String label,
            List<String> optionLabels,
            List<JComponent> components) {

        boolean matches(final String normalizedQuery) {
            if (containsIgnoreCase(sectionTitle, normalizedQuery)
                    || containsIgnoreCase(controlId, normalizedQuery)
                    || containsIgnoreCase(label, normalizedQuery)) {
                return true;
            }
            for (String optionLabel : optionLabels) {
                if (containsIgnoreCase(optionLabel, normalizedQuery)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record PendingIndexedSetting(
            String controlId, String label, List<String> optionLabels, List<JComponent> components) {}

    private record SaveBinding(String pluginId, int tabIndex, SettingsControlRenderer.ControlSaver saver) {}

    private record PendingSection(int tabIndex, String title, JPanel content, List<PendingIndexedSetting> items) {}
}
