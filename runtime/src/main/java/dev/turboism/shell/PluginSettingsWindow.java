package dev.turboism.shell;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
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
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import javax.swing.AbstractAction;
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
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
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
    }

    static final String SINGLE_PLUGIN_DIALOG_NAME = "turboism.plugin-settings.single-plugin";
    static final String SEARCH_FIELD_NAME = "plugin-settings.search";

    private static final String SECTION_ID_PREFIX = "section.";
    private static final String SECTION_ID_INFIX = ".section.";
    private static final String MODAL_CANCEL_ACTION = "plugin-settings.modal.cancel";
    private static final String TITLE_SEPARATOR = " — ";
    private static final String SIDEBAR_CARD_LIST = "list";
    private static final String SIDEBAR_CARD_EMPTY = "empty";
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final int MODAL_DIALOG_WIDTH = 760;
    private static final int MODAL_DIALOG_HEIGHT = 620;
    private static final int LAYOUT_GAP = 8;
    private static final int SCROLL_BORDER_PADDING = 4;
    private static final String DEFAULT_BUTTON_BG_KEY = "Button.default.background";
    private static final String DEFAULT_BUTTON_FG_KEY = "Button.default.foreground";
    private static final String BUTTON_TYPE_PROPERTY = "JButton.buttonType";
    private static final String BUTTON_TYPE_DEFAULT = "default";
    private static final java.awt.Color FALLBACK_PRIMARY_BG = new java.awt.Color(22, 119, 232);

    private final PluginLocalization i18n;
    private final SettingsContributionStore settingsStore;
    private final CorePluginManagement plugins;
    private final ControlRenderer controlRenderer;
    private final Executor metadataExecutor;
    private final Runnable openInstalledPlugins;
    private final Runnable openPluginMarket;
    private final ConcurrentHashMap<String, String> cachedPluginNames = new ConcurrentHashMap<>();
    private JDialog dialog;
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
            if (dialog != null) {
                dialog.dispose();
            }
            dialog = createDialog(initialPluginId);
            CoreDialogs.show(dialog);
        });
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
        modal.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        modal.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));

        final List<SaveBinding> allSaves = new ArrayList<>();
        final Map<String, JTabbedPane> tabbedPanes = new HashMap<>();
        final JPanel pluginPanel = renderPluginTabs(modal, pluginId, tabs, allSaves, tabbedPanes);
        pluginPanel.setBorder(BorderFactory.createEmptyBorder(LAYOUT_GAP, LAYOUT_GAP, 0, LAYOUT_GAP));

        final ActionFeedback feedback = createSettingsFeedback();
        final BiConsumer<String, Integer> focusFailure = (failingPluginId, failingTabIndex) -> {
            final JTabbedPane tabbed = tabbedPanes.get(failingPluginId);
            if (tabbed != null && failingTabIndex >= 0 && failingTabIndex < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(failingTabIndex);
            }
        };
        final JPanel footer = createFooterPanel(modal, allSaves, feedback, focusFailure, true);
        modal.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), MODAL_CANCEL_ACTION);
        modal.getRootPane().getActionMap().put(MODAL_CANCEL_ACTION, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent e) {
                modal.dispose();
            }
        });

        modal.add(pluginPanel, BorderLayout.CENTER);
        modal.add(footer, BorderLayout.SOUTH);

        final Rectangle usable = CoreDialogs.usableBounds();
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

    private JPanel createFooterPanel(
            final JDialog target,
            final List<SaveBinding> saves,
            final ActionFeedback feedback,
            final BiConsumer<String, Integer> focusFailure,
            final boolean disposeOnClose) {
        final JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        final JButton applyButton = new JButton(i18n.text("common.apply"));
        final JButton okButton = new JButton(i18n.text("common.ok"));
        final JButton cancelButton = new JButton(i18n.text("common.cancel"));
        stylePrimaryConfirmButton(target, okButton);

        final BooleanSupplier saveAction = () -> {
            for (SaveBinding binding : saves) {
                try {
                    if (!binding.save().getAsBoolean()) {
                        focusFailure.accept(binding.pluginId(), binding.tabIndex());
                        feedback.showError(i18n.text("plugin-settings.validation-failed"), null);
                        return false;
                    }
                } catch (RuntimeException failure) {
                    focusFailure.accept(binding.pluginId(), binding.tabIndex());
                    final String message = failure.getMessage() != null
                                    && !failure.getMessage().isBlank()
                            ? failure.getMessage()
                            : i18n.text("plugin-settings.validation-failed");
                    feedback.showError(message, null);
                    return false;
                }
            }
            feedback.showSuccess(i18n.text("plugin-settings.saved"));
            return true;
        };
        final Runnable dismiss = () -> {
            if (disposeOnClose) {
                target.dispose();
            } else {
                target.setVisible(false);
            }
        };

        applyButton.addActionListener(e -> {
            final boolean unused = saveAction.getAsBoolean();
        });
        okButton.addActionListener(e -> {
            if (saveAction.getAsBoolean()) {
                dismiss.run();
            }
        });
        cancelButton.addActionListener(e -> dismiss.run());

        buttonPanel.add(applyButton);
        buttonPanel.add(okButton);
        buttonPanel.add(cancelButton);

        final JPanel footer = new JPanel(new BorderLayout(0, 4));
        footer.add(feedback, BorderLayout.NORTH);
        footer.add(buttonPanel, BorderLayout.SOUTH);
        return footer;
    }

    private static void stylePrimaryConfirmButton(final JDialog target, final JButton button) {
        button.putClientProperty(BUTTON_TYPE_PROPERTY, BUTTON_TYPE_DEFAULT);
        if (target.getRootPane() != null) {
            target.getRootPane().setDefaultButton(button);
        }
        final java.awt.Color defaultBg = javax.swing.UIManager.getColor(DEFAULT_BUTTON_BG_KEY);
        final java.awt.Color defaultFg = javax.swing.UIManager.getColor(DEFAULT_BUTTON_FG_KEY);
        if (defaultBg != null) {
            button.setBackground(defaultBg);
            button.setForeground(defaultFg != null ? defaultFg : java.awt.Color.WHITE);
        } else {
            button.setBackground(FALLBACK_PRIMARY_BG);
            button.setForeground(java.awt.Color.WHITE);
        }
    }

    void close() {
        CoreDialogs.onEdt(() -> {
            if (dialog != null) {
                dialog.dispose();
                dialog = null;
            }
        });
    }

    private JDialog createDialog(final Optional<String> initialPluginId) {
        final JDialog win = CoreDialogs.create(i18n.text("plugin-settings.title"), 1000, 600);
        if (win == null) return null;
        win.setLayout(new BorderLayout(8, 8));

        final List<String> contributingIds = settingsStore != null ? settingsStore.contributingPluginIds() : List.of();

        if (contributingIds.isEmpty()) {
            final JPanel emptyPanel = createEmptyPluginsPanel();

            final JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            final JButton closeButton = new JButton(i18n.text("common.close"));
            closeButton.addActionListener(e -> win.setVisible(false));
            buttonPanel.add(closeButton);

            win.add(emptyPanel, BorderLayout.CENTER);
            win.add(buttonPanel, BorderLayout.SOUTH);
            return win;
        }

        final CardLayout cardLayout = new CardLayout();
        final JPanel cards = new JPanel(cardLayout);
        final List<SaveBinding> allSaves = new ArrayList<>();
        final Map<String, JTabbedPane> pluginTabbedPanes = new HashMap<>();
        final List<PluginEntry> allEntries = new ArrayList<>();

        for (String id : contributingIds) {
            final List<SettingsSnapshot.Tab> tabs = settingsStore.snapshotForPlugin(id);
            final List<String> tabTitles = tabs.stream()
                    .map(SettingsSnapshot.Tab::title)
                    .filter(title -> title != null && !title.isBlank())
                    .toList();
            allEntries.add(new PluginEntry(id, seedPluginDisplayName(id, tabs), tabTitles));
            final JPanel pluginPanel = renderPluginTabs(win, id, tabs, allSaves, pluginTabbedPanes);
            cards.add(pluginPanel, id);
        }

        final DefaultListModel<PluginEntry> listModel = new DefaultListModel<>();
        for (PluginEntry entry : allEntries) {
            listModel.addElement(entry);
        }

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
            if (!e.getValueIsAdjusting()) {
                final PluginEntry selected = pluginList.getSelectedValue();
                if (selected != null) {
                    cardLayout.show(cards, selected.id());
                }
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

        final JTextField searchField = new JTextField();
        searchField.setName(SEARCH_FIELD_NAME);
        searchField.setToolTipText(i18n.text("plugin-settings.search.tooltip"));
        searchField.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, i18n.text("plugin-settings.search"));

        final CardLayout sidebarCardLayout = new CardLayout();
        final JPanel sidebarListCards = new JPanel(sidebarCardLayout);
        sidebarListCards.add(listScroll, SIDEBAR_CARD_LIST);
        sidebarListCards.add(createEmptyFilterPanel(() -> searchField.setText("")), SIDEBAR_CARD_EMPTY);
        sidebarCardLayout.show(sidebarListCards, SIDEBAR_CARD_LIST);

        final Runnable applySearchFilter = () -> {
            final String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
            final PluginEntry previouslySelected = pluginList.getSelectedValue();
            final String previousId = previouslySelected != null ? previouslySelected.id() : null;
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
            } else {
                sidebarCardLayout.show(sidebarListCards, SIDEBAR_CARD_LIST);
                final int targetIndex = restoredIndex >= 0 ? restoredIndex : 0;
                pluginList.setSelectedIndex(targetIndex);
                cardLayout.show(cards, listModel.get(targetIndex).id());
            }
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

        final ActionFeedback feedback = createSettingsFeedback();
        final BiConsumer<String, Integer> focusFailure = (failingPluginId, failingTabIndex) -> {
            int matchIndex = findIndexByPluginId(listModel, failingPluginId);
            if (matchIndex < 0 && !searchField.getText().isEmpty()) {
                searchField.setText("");
                matchIndex = findIndexByPluginId(listModel, failingPluginId);
            }
            if (matchIndex >= 0) {
                pluginList.setSelectedIndex(matchIndex);
                pluginList.ensureIndexIsVisible(matchIndex);
            }
            cardLayout.show(cards, failingPluginId);
            final JTabbedPane tabbed = pluginTabbedPanes.get(failingPluginId);
            if (tabbed != null && failingTabIndex >= 0 && failingTabIndex < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(failingTabIndex);
            }
        };
        final JPanel footer = createFooterPanel(win, allSaves, feedback, focusFailure, false);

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

    private static boolean matchesPluginEntry(final PluginEntry entry, final String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return true;
        }
        if (entry.name() != null && entry.name().toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
            return true;
        }
        if (entry.id() != null && entry.id().toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
            return true;
        }
        for (String tabTitle : entry.tabTitles()) {
            if (tabTitle != null && tabTitle.toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
                return true;
            }
        }
        return false;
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
                            allEntries.set(i, new PluginEntry(current.id(), resolved, current.tabTitles()));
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
            saves.add(binding.save());
        }
        return panel;
    }

    private JPanel renderPluginTabs(
            final JDialog owner,
            final String pluginId,
            final List<SettingsSnapshot.Tab> tabs,
            final List<SaveBinding> saves,
            final Map<String, JTabbedPane> tabbedPanes) {
        if (tabs.isEmpty()) {
            final JPanel empty = new JPanel(new BorderLayout());
            empty.add(new JLabel(i18n.text("plugin-settings.no-plugins"), JLabel.CENTER));
            return empty;
        }

        if (tabs.size() == 1) {
            final JScrollPane scroll = renderTabScrollPane(owner, pluginId, 0, tabs.get(0), saves);
            final JPanel container = new JPanel(new BorderLayout());
            container.add(scroll, BorderLayout.CENTER);
            return container;
        }

        final JTabbedPane tabbedPane = new JTabbedPane();
        tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        for (int tabIndex = 0; tabIndex < tabs.size(); tabIndex++) {
            final SettingsSnapshot.Tab tab = tabs.get(tabIndex);
            tabbedPane.addTab(tab.title(), renderTabScrollPane(owner, pluginId, tabIndex, tab, saves));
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
            final List<SaveBinding> saves) {
        final JPanel outer = form();
        JPanel content = outer;
        PendingSection activeSection = null;
        int row = 0;
        for (SettingsSnapshot.Entry entry : tab.contributions()) {
            final SettingsControl control = entry.contribution().control();
            if (control instanceof SettingsControl.Note note && isSectionNote(note.id())) {
                flushSection(outer, activeSection);
                activeSection = new PendingSection(note.label(), new JPanel(new GridBagLayout()));
                content = activeSection.content();
                row = 0;
            } else {
                saves.add(new SaveBinding(pluginId, tabIndex, controlRenderer.render(owner, content, row++, control)));
            }
        }
        flushSection(outer, activeSection);
        ShellWindowHost.finishForm(outer);
        final JScrollPane scroll = new SettingsPageScrollPane(outer);
        scroll.setBorder(BorderFactory.createEmptyBorder(
                SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING, SCROLL_BORDER_PADDING));
        return scroll;
    }

    private void flushSection(final JPanel outer, final PendingSection pending) {
        if (pending == null) {
            return;
        }
        final JPanel section = CollapsibleSection.create(pending.title(), pending.content(), true, i18n.locale(), null);
        ShellWindowHost.addFormSection(outer, ShellWindowHost.nextFormRow(outer), section);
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

    private record PluginEntry(String id, String name, List<String> tabTitles) {}

    private record SaveBinding(String pluginId, int tabIndex, BooleanSupplier save) {}

    private record PendingSection(String title, JPanel content) {}
}
