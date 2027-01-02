package dev.turboism.shell;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginUpdateGate;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.update.StructuredChangelogClient;
import dev.turboism.update.UpdatePreferencesStore;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.AbstractTableModel;

/** Modeless UI. Mutable view state is EDT-owned; disk/network/leases belong to the serial worker. */
final class FrameworkUpdatesWindow implements AutoCloseable {
    enum PlanState {
        IDLE,
        PLANNING,
        PLANNED,
        PLAN_FAILED
    }

    enum BatchState {
        IDLE,
        DOWNLOADING,
        PREPARED,
        COMMITTING,
        DOWNLOAD_FAILED,
        CANCELLED
    }

    private static final String LIST_TABLE_CARD = "table";
    private static final String LIST_PLACEHOLDER_CARD = "placeholder";
    private static final int VERSION_ROW_GAP = 8;
    private static final double PROGRESS_WEIGHT = 1.0;
    private static final String WINDOW_TITLE = "updates.install.title";
    private static final String TITLE_GAP = " ";
    private static final String PHASE_KEY_PREFIX = "updates.install.state.";
    private static final String IDLE_PHASE = "idle";
    private static final String VERSION_ARROW = "→";
    private static final String INSTALL_ACTION = "updates.install.start";
    private static final String RETRY_ACTION = "updates.install.retry";
    private static final String PREPARING_DOWNLOAD = "updates.install.progress.preparing";
    private static final String READY_FRAMEWORK_KEY = "updates.install.ready.framework";
    private static final String STAGED_COUNT_KEY = "updates.plugins.staged_count";
    private static final String ONLY_STAGED_COUNT_KEY = "updates.plugins.only_staged_count";

    @FunctionalInterface
    interface FrameworkNotesLoader {
        Optional<String> load(String fromVersion, String toVersion, Locale locale);
    }

    private record FrameworkNotesKey(String fromVersion, String toVersion, String language) {}

    private final PluginLocalization i18n;
    private final CoreUpdateService discovery;
    private final CoreFrameworkUpdates updates;
    private final CorePluginManagement plugins;
    private final CoordinatedPluginUpdateService coordinatedService;
    private final Function<String, List<PluginUpdateRow>> planner;
    private final Function<PluginUpdateRow, String> notesLoader;
    private final FrameworkNotesLoader frameworkNotesLoader;
    private final Predicate<String> linkOpener;
    private final BiConsumer<String, String> messageDialog;
    private final Runnable openPluginManagement;
    private final ExecutorService notesWorker =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-update-notes"));
    private final Map<PluginUpdateRow, CompletableFuture<String>> notesCache = new HashMap<>();
    private final Map<FrameworkNotesKey, CompletableFuture<Optional<String>>> frameworkNotesCache = new HashMap<>();
    private final ExecutorService worker =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-framework-updates-window"));
    private final List<Registration> subscriptions = new ArrayList<>();
    private final JLabel version = new JLabel();
    private final JLabel elapsed = new JLabel();
    private final JEditorPane releaseNotes = new JEditorPane();
    private final JTextArea detail = new JTextArea();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JComboBox<ChannelOption> channelSelector;
    private final JComboBox<VersionChoice> versionSelector;
    private final JPanel versionRow = new JPanel(new GridBagLayout());
    private final JButton cancel;
    private final JButton install;
    private final JButton check;
    private final JButton openPluginManagementButton;
    private final PluginSelectionTableModel pluginTableModel;
    private final JTable pluginTable;
    private final JPanel pluginPanel = new JPanel(new BorderLayout(4, 4));
    private final JPanel listRegion = new JPanel(new CardLayout());
    private final JLabel emptyList = new JLabel("", JLabel.CENTER);
    private final JLabel notesTitle = new JLabel();
    private final JLabel notesComponentName = new JLabel("", JLabel.TRAILING);
    private final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
    private JFrame window;
    private boolean subscribed;
    private boolean closed;
    private boolean updatingChannelSelector;
    private boolean updatingVersionSelector;
    private String selectedVersion = "";
    private PlanState planState = PlanState.IDLE;
    private BatchState batchState = BatchState.IDLE;
    private long planGeneration;
    private String plannedVersion = "";
    private String plannedChannel = "";
    private String persistentDetailMessage = "";
    private boolean pendingReviewBlocked;
    private DownloadJob activeJob;
    private final LongSupplier nanoTime;
    private long downloadStartedNanos;
    private long elapsedNanos;
    private boolean timing;
    private String displayedNotes;
    private boolean plannedFrameworkAvailable;
    private boolean pluginQueued;
    private String shownListCard = LIST_TABLE_CARD;
    private long notesGeneration;
    private volatile long lastCatalogVersion;
    private PluginCatalogClient.DownloadProgress completedPluginProgress;
    private volatile Runnable stateObserverForTest;

    record ChannelOption(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    record VersionChoice(String version, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** Worker-owned resources, published to EDT only after preparation completes. Never reused by another batch. */
    private static final class DownloadJob {
        final String version;
        final boolean framework;
        final boolean plugins;
        final PluginCatalogClient.DownloadControl control = new PluginCatalogClient.DownloadControl();
        List<PreparedPluginJar> prepared = List.of();
        PluginUpdateGate.Lease lease;
        volatile PluginCatalogClient.DownloadProgress pluginProgress;

        DownloadJob(final String version, final boolean framework, final boolean plugins) {
            this.version = version;
            this.framework = framework;
            this.plugins = plugins;
        }
    }

    FrameworkUpdatesWindow(final PluginLocalization i18n, final CoreUpdateService discovery) {
        this(i18n, discovery, null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n, final CoreUpdateService discovery, final CorePluginManagement plugins) {
        this(i18n, discovery, plugins, (Runnable) null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final Runnable openPluginManagement) {
        this(i18n, discovery, plugins, null, null, System::nanoTime, null, null, null, null, openPluginManagement);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator) {
        this(i18n, discovery, plugins, coordinator, null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner) {
        this(i18n, discovery, plugins, coordinator, customPlanner, System::nanoTime);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner,
            final LongSupplier nanoTime) {
        this(i18n, discovery, plugins, coordinator, customPlanner, nanoTime, null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner,
            final LongSupplier nanoTime,
            final Function<PluginUpdateRow, String> customNotesLoader) {
        this(i18n, discovery, plugins, coordinator, customPlanner, nanoTime, customNotesLoader, null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner,
            final LongSupplier nanoTime,
            final Function<PluginUpdateRow, String> customNotesLoader,
            final FrameworkNotesLoader customFrameworkNotesLoader) {
        this(
                i18n,
                discovery,
                plugins,
                coordinator,
                customPlanner,
                nanoTime,
                customNotesLoader,
                customFrameworkNotesLoader,
                null,
                null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner,
            final LongSupplier nanoTime,
            final Function<PluginUpdateRow, String> customNotesLoader,
            final FrameworkNotesLoader customFrameworkNotesLoader,
            final Predicate<String> customLinkOpener,
            final BiConsumer<String, String> customMessageDialog) {
        this(
                i18n,
                discovery,
                plugins,
                coordinator,
                customPlanner,
                nanoTime,
                customNotesLoader,
                customFrameworkNotesLoader,
                customLinkOpener,
                customMessageDialog,
                null);
    }

    FrameworkUpdatesWindow(
            final PluginLocalization i18n,
            final CoreUpdateService discovery,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinator,
            final Function<String, List<PluginUpdateRow>> customPlanner,
            final LongSupplier nanoTime,
            final Function<PluginUpdateRow, String> customNotesLoader,
            final FrameworkNotesLoader customFrameworkNotesLoader,
            final Predicate<String> customLinkOpener,
            final BiConsumer<String, String> customMessageDialog,
            final Runnable openPluginManagement) {
        this.i18n = i18n;
        this.nanoTime = nanoTime;
        this.discovery = discovery;
        this.updates = discovery.frameworkUpdates();
        this.plugins = plugins;
        this.openPluginManagement = openPluginManagement;
        this.frameworkNotesLoader = customFrameworkNotesLoader != null
                ? customFrameworkNotesLoader
                : new StructuredChangelogClient()::fetchRange;
        this.linkOpener = customLinkOpener != null ? customLinkOpener : ShellWindowHost::openHttpLink;
        this.messageDialog = customMessageDialog != null
                ? customMessageDialog
                : (title, message) -> CoreDialogs.message(window, title, message);
        pluginTableModel = new PluginSelectionTableModel();
        pluginTable = new JTable(pluginTableModel);
        notesLoader = customNotesLoader != null
                ? customNotesLoader
                : row -> loadPlannedPluginNotes(new PluginCatalogClient(), resolveCatalogVersion(), row, i18n.locale());
        if (coordinator != null) {
            coordinatedService = coordinator;
        } else if (plugins instanceof RuntimePluginManagementService runtime) {
            coordinatedService = new CoordinatedPluginUpdateService(
                    runtime.homeDirectory(),
                    new PluginCatalogClient(),
                    runtime.pendingOperations(),
                    () -> UpdatePreferencesStore.toFrameworkChannel(discovery.updateChannel()),
                    runtime.cubismVersionSupplier(),
                    FrameworkBuildInfo.current().apiVersion());
        } else {
            coordinatedService = null;
        }
        planner = customPlanner != null
                ? customPlanner
                : target -> {
                    if (plugins instanceof RuntimePluginManagementService runtime && coordinatedService != null) {
                        final var catalog = runtime.marketService()
                                .loadCatalog(true)
                                .toCompletableFuture()
                                .join();
                        lastCatalogVersion = catalog.catalogVersion();
                        return coordinatedService.planCoordinatedUpdates(
                                catalog, runtime.plugins(), Optional.of(FrameworkBuildInfo.parseApiVersion(target)));
                    }
                    if (coordinatedService != null) throw new IllegalStateException("Plugin catalog unavailable");
                    return List.of();
                };
        channelSelector = new JComboBox<>(new ChannelOption[] {
            new ChannelOption(CoreUpdateService.CHANNEL_STABLE, text("updates.channel.stable")),
            new ChannelOption(CoreUpdateService.CHANNEL_BETA, text("updates.channel.beta")),
            new ChannelOption(CoreUpdateService.CHANNEL_NIGHTLY, text("updates.channel.nightly"))
        });
        channelSelector.addActionListener(e -> onChannelSelected());
        versionSelector = new JComboBox<>();
        versionSelector.addActionListener(e -> onVersionSelected());
        cancel = new JButton(text("updates.install.cancel"));
        install = new JButton(text(INSTALL_ACTION));
        check = new JButton(text("updates.check"));
        openPluginManagementButton = new JButton(text("updates.plugins.open-management"));
        openPluginManagementButton.setName("updates.plugins.open-management");
        openPluginManagementButton.setVisible(false);
        openPluginManagementButton.addActionListener(e -> {
            if (openPluginManagement != null) {
                openPluginManagement.run();
            }
        });
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setRows(3);
        releaseNotes.setContentType("text/html");
        releaseNotes.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        releaseNotes.setEditable(false);
        releaseNotes.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 6, 4, 6));
        releaseNotes.addPropertyChangeListener("UI", event -> {
            if (displayedNotes != null) CoreDialogs.onEdt(this::renderNotes);
        });
        releaseNotes.addHyperlinkListener(event -> {
            if (closed || event.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
            final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
            if (target != null && !target.isBlank()) {
                openExternal(target);
            }
        });
        progress.setStringPainted(true);
        progress.setLayout(new BorderLayout());
        elapsed.setHorizontalAlignment(JLabel.TRAILING);
        elapsed.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 0, 6));
        progress.add(elapsed, BorderLayout.LINE_END);
        pluginTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pluginTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) renderNotes();
        });
        pluginTable.getColumnModel().getColumn(0).setMaxWidth(60);
        final var checkboxRenderer = pluginTable.getDefaultRenderer(Boolean.class);
        pluginTable.getColumnModel().getColumn(0).setCellRenderer((table, value, selected, focused, row, column) -> {
            final var checkbox =
                    checkboxRenderer.getTableCellRendererComponent(table, value, selected, focused, row, column);
            checkbox.setEnabled(pluginTableModel.isCellEditable(row, column));
            return checkbox;
        });
        pluginTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        pluginTable.setRowHeight(
                Math.max(pluginTable.getRowHeight(), pluginTable.getFont().getSize() + 12));
        final JScrollPane tableScroll = new JScrollPane(pluginTable);
        tableScroll.setPreferredSize(new Dimension(540, 340));
        // The card layout keeps a placeholder in the middle of the list area; a bottom strip
        // read as a footer note instead of the state of the list itself.
        final JPanel placeholder = new JPanel(new GridBagLayout());
        placeholder.add(emptyList, new GridBagConstraints());
        listRegion.add(tableScroll, LIST_TABLE_CARD);
        listRegion.add(placeholder, LIST_PLACEHOLDER_CARD);
        pluginPanel.add(new JLabel(text("updates.plugins.header")), BorderLayout.NORTH);
        pluginPanel.add(listRegion, BorderLayout.CENTER);
        pluginPanel.setMinimumSize(new Dimension(240, 96));
        final JPanel notesPanel = new JPanel(new BorderLayout(4, 4));
        final JPanel notesHeading = new JPanel(new BorderLayout(8, 0));
        notesHeading.add(notesTitle, BorderLayout.LINE_START);
        notesHeading.add(notesComponentName, BorderLayout.LINE_END);
        notesPanel.add(notesHeading, BorderLayout.NORTH);
        notesPanel.add(new JScrollPane(releaseNotes), BorderLayout.CENTER);
        notesPanel.setMinimumSize(new Dimension(200, 96));
        split.setLeftComponent(pluginPanel);
        split.setRightComponent(notesPanel);
        split.setResizeWeight(0.55);
        split.setDividerLocation(550);
        split.setBorder(null);
        check.addActionListener(e -> {
            if (batchState == BatchState.COMMITTING) return;
            invalidateBatch();
            ++planGeneration;
            planState = PlanState.IDLE;
            plannedChannel = discovery.updateChannel();
            notesCache.clear();
            frameworkNotesCache.clear();
            persistentDetailMessage = "";
            pendingReviewBlocked = false;
            discovery.checkManual().whenComplete((result, failure) -> CoreDialogs.onEdt(this::render));
            render();
        });
        cancel.addActionListener(e -> cancelCoordinatedDownload());
        install.addActionListener(e -> startCoordinatedInstall());
        render();
    }

    private void onChannelSelected() {
        if (updatingChannelSelector || closed) return;
        final ChannelOption selected = (ChannelOption) channelSelector.getSelectedItem();
        if (selected == null) return;
        final String currentChannel = discovery.updateChannel();
        if (selected.id().equals(currentChannel)) return;
        if (batchState == BatchState.DOWNLOADING
                || batchState == BatchState.COMMITTING
                || pluginQueued
                || updates.snapshot().phase() == CoreFrameworkUpdates.Phase.APPLY_PENDING) {
            syncChannelSelector(currentChannel);
            return;
        }
        invalidateBatch();
        final CoreUpdateService.PreferenceSaveResult saved = discovery.saveUpdateChannel(selected.id());
        if (!saved.saved()) {
            syncChannelSelector(discovery.updateChannel());
            persistentDetailMessage = saved.message();
            render();
            return;
        }
        ++planGeneration;
        planState = PlanState.IDLE;
        plannedChannel = selected.id();
        selectedVersion = "";
        notesCache.clear();
        frameworkNotesCache.clear();
        persistentDetailMessage = "";
        discovery.checkManual().whenComplete((result, failure) -> CoreDialogs.onEdt(this::render));
        render();
    }

    private void onVersionSelected() {
        if (updatingVersionSelector || closed) return;
        final Object selected = versionSelector.getSelectedItem();
        if (!(selected instanceof VersionChoice choice) || choice.version().equals(selectedVersion)) return;
        if (batchState == BatchState.COMMITTING
                || pluginQueued
                || updates.snapshot().phase() == CoreFrameworkUpdates.Phase.APPLY_PENDING) {
            syncVersionSelector(discovery.installableVersions());
            return;
        }
        invalidateBatch();
        selectedVersion = choice.version();
        ++planGeneration;
        planState = PlanState.IDLE;
        plannedVersion = "";
        plannedChannel = "";
        notesCache.clear();
        frameworkNotesCache.clear();
        persistentDetailMessage = "";
        updates.reset();
        render();
    }

    /** Rebuilds the version choices without discarding an explicit selection that is still offered. */
    private void syncVersionSelector(final List<CoreUpdateService.VersionOption> options) {
        updatingVersionSelector = true;
        try {
            boolean changed = options.size() != versionSelector.getItemCount();
            if (!changed) {
                for (int i = 0; i < options.size(); i++) {
                    if (!options.get(i)
                            .version()
                            .equals(versionSelector.getItemAt(i).version())) {
                        changed = true;
                        break;
                    }
                }
            }
            if (changed) {
                versionSelector.removeAllItems();
                for (int i = 0; i < options.size(); i++) {
                    final String versionText = options.get(i).version();
                    final String label = i == 0 && options.size() > 1
                            ? versionText + " (" + text("updates.version.latest") + ")"
                            : versionText;
                    versionSelector.addItem(new VersionChoice(versionText, label));
                }
            }
            final String desired = options.stream()
                    .map(CoreUpdateService.VersionOption::version)
                    .filter(selectedVersion::equals)
                    .findFirst()
                    .orElseGet(() -> options.isEmpty() ? "" : options.get(0).version());
            selectedVersion = desired;
            for (int i = 0; i < options.size(); i++) {
                if (options.get(i).version().equals(desired)) {
                    versionSelector.setSelectedIndex(i);
                    break;
                }
            }
        } finally {
            updatingVersionSelector = false;
        }
    }

    private void syncChannelSelector(final String channelId) {
        updatingChannelSelector = true;
        try {
            for (int i = 0; i < channelSelector.getItemCount(); i++) {
                if (channelSelector.getItemAt(i).id().equals(channelId)) {
                    channelSelector.setSelectedIndex(i);
                    return;
                }
            }
        } finally {
            updatingChannelSelector = false;
        }
    }

    void show() {
        if (closed) return;
        if (!subscribed) {
            subscribed = true;
            subscriptions.add(discovery.subscribe(s -> CoreDialogs.onEdt(this::render)));
            subscriptions.add(updates.subscribe(s -> CoreDialogs.onEdt(this::render)));
        }
        if (window == null) {
            window = CoreDialogs.createFrame(text(WINDOW_TITLE), 1040, 640);
            if (window != null) {
                final JPanel content = new JPanel(new BorderLayout(8, 8));
                content.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 12, 12, 12));
                final JPanel headerRow = new JPanel(new GridBagLayout());
                final var channelLabelConstraints = new GridBagConstraints();
                channelLabelConstraints.anchor = GridBagConstraints.LINE_START;
                channelLabelConstraints.insets = new java.awt.Insets(0, 0, 0, 8);
                headerRow.add(new JLabel(text("updates.channel.label")), channelLabelConstraints);
                final var channelSelectorConstraints = new GridBagConstraints();
                channelSelectorConstraints.anchor = GridBagConstraints.LINE_START;
                headerRow.add(channelSelector, channelSelectorConstraints);
                final var progressConstraints = new GridBagConstraints();
                progressConstraints.weightx = PROGRESS_WEIGHT;
                progressConstraints.fill = GridBagConstraints.HORIZONTAL;
                progressConstraints.insets.left = VERSION_ROW_GAP;
                final JPanel progressSlot = new JPanel(new BorderLayout());
                progressSlot.add(progress, BorderLayout.CENTER);
                headerRow.add(progressSlot, progressConstraints);
                final var versionRowConstraints = new GridBagConstraints();
                versionRowConstraints.anchor = GridBagConstraints.LINE_END;
                versionRowConstraints.insets.left = VERSION_ROW_GAP;
                headerRow.add(versionRow, versionRowConstraints);
                final var currentVersionConstraints = new GridBagConstraints();
                currentVersionConstraints.anchor = GridBagConstraints.LINE_START;
                currentVersionConstraints.insets = new java.awt.Insets(0, 0, 0, VERSION_ROW_GAP);
                versionRow.add(version, currentVersionConstraints);
                final var versionArrowConstraints = new GridBagConstraints();
                versionArrowConstraints.anchor = GridBagConstraints.CENTER;
                versionArrowConstraints.insets = new java.awt.Insets(0, 0, 0, VERSION_ROW_GAP);
                versionRow.add(new JLabel(VERSION_ARROW, JLabel.CENTER), versionArrowConstraints);
                final var versionSelectorConstraints = new GridBagConstraints();
                versionSelectorConstraints.anchor = GridBagConstraints.LINE_END;
                versionRow.add(versionSelector, versionSelectorConstraints);
                content.add(headerRow, BorderLayout.NORTH);
                final JPanel center = new JPanel(new BorderLayout(8, 8));
                center.add(split, BorderLayout.CENTER);
                final JPanel detailBar = new JPanel(new BorderLayout(8, 0));
                detailBar.add(new JScrollPane(detail), BorderLayout.CENTER);
                final JPanel detailAction = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
                detailAction.add(openPluginManagementButton);
                detailBar.add(detailAction, BorderLayout.EAST);
                center.add(detailBar, BorderLayout.SOUTH);
                content.add(center, BorderLayout.CENTER);
                final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
                for (JButton button : List.of(check, cancel, install)) buttons.add(button);
                content.add(buttons, BorderLayout.SOUTH);
                window.setContentPane(content);
                // Interior panels shrink before the window does, so the footer buttons stay reachable
                // on displays whose usable height is smaller than the content's preferred height.
                final java.awt.Rectangle usable = CoreDialogs.usableBounds(window);
                window.setMinimumSize(new Dimension(Math.min(900, usable.width), Math.min(420, usable.height)));
            }
        }
        render();
        if (window != null) CoreDialogs.show(window);
    }

    void render() {
        if (closed) return;
        final var offered = discovery.snapshot();
        final var state = updates.snapshot();
        final String activeChannel = discovery.updateChannel();
        syncChannelSelector(activeChannel);
        final boolean committing = batchState == BatchState.COMMITTING;
        final boolean queued = pluginQueued || state.phase() == CoreFrameworkUpdates.Phase.APPLY_PENDING;
        final boolean busy = batchState == BatchState.DOWNLOADING;
        final boolean updateOffered = offered.status() == CoreUpdateService.Status.UPDATE_AVAILABLE
                && state.phase() != CoreFrameworkUpdates.Phase.UNAVAILABLE;
        final boolean checking = offered.status() == CoreUpdateService.Status.CHECKING;
        final List<CoreUpdateService.VersionOption> updateVersions =
                updateOffered ? discovery.installableVersions() : List.of();
        if (!checking) syncVersionSelector(updateVersions);
        final boolean frameworkAvailable = !checking && !updateVersions.isEmpty();
        version.setText(offered.localVersion());
        version.setToolTipText(offered.localVersion());
        versionRow.setVisible(frameworkAvailable);
        versionSelector.setEnabled(!busy && !committing && !queued && discovery.available());
        pluginTableModel.setFrameworkVersion(frameworkAvailable ? selectedVersion : "");
        final String target = frameworkAvailable ? selectedVersion : currentApiVersion();
        if (!committing
                && !queued
                && offered.status() != CoreUpdateService.Status.CHECKING
                && (frameworkAvailable || coordinatedService != null)) {
            if (!target.equals(plannedVersion)
                    || frameworkAvailable != plannedFrameworkAvailable
                    || !activeChannel.equals(plannedChannel)
                    || planState == PlanState.IDLE) {
                plannedFrameworkAvailable = frameworkAvailable;
                plannedChannel = activeChannel;
                startPlanning(target);
            }
        }
        final boolean planned = planState == PlanState.PLANNED;
        channelSelector.setEnabled(!busy && !committing && !queued && discovery.available());
        final String phaseName = queued
                ? "apply_pending"
                : committing
                        ? "committing"
                        : planState == PlanState.PLAN_FAILED || batchState == BatchState.DOWNLOAD_FAILED
                                ? "failed"
                                : batchState == BatchState.CANCELLED
                                        ? "cancelled"
                                        : busy
                                                ? "downloading"
                                                : batchState == BatchState.PREPARED
                                                        ? "staged"
                                                        : !frameworkAvailable && coordinatedService != null
                                                                ? IDLE_PHASE
                                                                : state.phase()
                                                                        .name()
                                                                        .toLowerCase(java.util.Locale.ROOT);
        if (window != null) {
            final String title = text(WINDOW_TITLE);
            final String caption =
                    IDLE_PHASE.equals(phaseName) ? title : title + TITLE_GAP + text(PHASE_KEY_PREFIX + phaseName);
            if (!caption.equals(window.getTitle())) window.setTitle(caption);
        }
        final boolean frameworkProgress =
                activeJob == null ? pluginTableModel.frameworkSelected() : activeJob.framework;
        final long frameworkTotal = frameworkProgress ? state.downloadTotalBytes() : 0;
        final long frameworkReceived = frameworkProgress ? state.downloadedBytes() : 0;
        final var pluginProgress = activeJob == null ? completedPluginProgress : activeJob.pluginProgress;
        final long pluginTotal = pluginProgress == null ? 0 : pluginProgress.totalBytes();
        final long pluginReceived = pluginProgress == null ? 0 : pluginProgress.receivedBytes();
        final long totalBytes = frameworkTotal + pluginTotal;
        final long receivedBytes = frameworkReceived + pluginReceived;
        final boolean frameworkPlanPending = frameworkProgress
                && frameworkTotal == 0
                && state.phase() != CoreFrameworkUpdates.Phase.STAGED
                && state.phase() != CoreFrameworkUpdates.Phase.APPLY_PENDING;
        final boolean pluginPlanPending = activeJob != null && activeJob.plugins && pluginProgress == null;
        final boolean planPending = activeJob != null && (frameworkPlanPending || pluginPlanPending);
        progress.setVisible(busy);
        progress.setIndeterminate(busy && planPending);
        final int percent;
        if (!planPending && totalBytes > 0) {
            percent = (int) Math.min(100, 100.0 * receivedBytes / totalBytes);
        } else if (!busy
                && !planPending
                && (state.phase() == CoreFrameworkUpdates.Phase.STAGED
                        || state.phase() == CoreFrameworkUpdates.Phase.APPLY_PENDING
                        || batchState == BatchState.PREPARED
                        || pluginQueued)) {
            percent = 100;
        } else {
            percent = 0;
        }
        progress.setValue(percent);
        progress.setString(
                planPending
                        ? busy ? text(PREPARING_DOWNLOAD) : ""
                        : megabytes(receivedBytes) + " / " + megabytes(totalBytes) + " MB");
        renderElapsed();
        renderNotes();
        renderListPlaceholder(
                planState == PlanState.PLANNING
                        ? text("updates.plugins.planning")
                        : pluginTableModel.getRowCount() == 0 && planState == PlanState.PLANNED
                                ? text("updates.list.empty")
                                : "");
        final boolean selectedFramework = pluginTableModel.frameworkSelected();
        final int selected = pluginTableModel.selectedCount();
        install.setText(text(batchState == BatchState.DOWNLOAD_FAILED ? RETRY_ACTION : INSTALL_ACTION));
        install.setEnabled(planned && !busy && !committing && !queued && (selectedFramework || selected > 0));
        cancel.setEnabled(busy);
        check.setEnabled(!busy
                && !committing
                && !queued
                && planState != PlanState.PLANNING
                && offered.status() != CoreUpdateService.Status.CHECKING);
        final boolean frameworkUnavailable = state.phase() == CoreFrameworkUpdates.Phase.UNAVAILABLE
                && (coordinatedService == null
                        || offered.status() == CoreUpdateService.Status.UPDATE_AVAILABLE
                        || !state.detail().isBlank());
        final String formattedStateDetail =
                state.detail().isBlank() ? "" : UpdateFailureFormatter.formatMessage(i18n, state.detail());
        detail.setText(
                !persistentDetailMessage.isBlank()
                        ? persistentDetailMessage
                        : text(frameworkUnavailable ? "updates.install.unsupported" : "updates.install.no-shutdown")
                                + (formattedStateDetail.isBlank() ? "" : "\n" + formattedStateDetail));
        final boolean showOpenPluginManagement = pendingReviewBlocked && openPluginManagement != null;
        openPluginManagementButton.setVisible(showOpenPluginManagement);
        openPluginManagementButton.setEnabled(showOpenPluginManagement);
        notifyStateObserver();
    }

    /**
     * Shows a placeholder only while the list has nothing to browse; progress renders reuse the
     * current card so that they never revalidate the list area.
     */
    private void renderListPlaceholder(final String message) {
        final boolean placeholderVisible = !message.isEmpty() && pluginTableModel.getRowCount() == 0;
        emptyList.setText(placeholderVisible ? message : "");
        final String card = placeholderVisible ? LIST_PLACEHOLDER_CARD : LIST_TABLE_CARD;
        if (card.equals(shownListCard)) return;
        shownListCard = card;
        ((CardLayout) listRegion.getLayout()).show(listRegion, card);
    }

    private void startPlanning(final String target) {
        invalidateBatch();
        plannedVersion = target;
        planState = PlanState.PLANNING;
        persistentDetailMessage = text("updates.plugins.planning");
        pendingReviewBlocked = false;
        pluginTableModel.setRows(List.of());
        final long generation = ++planGeneration;
        worker.execute(() -> {
            try {
                final List<PluginUpdateRow> rows = List.copyOf(planner.apply(target));
                CoreDialogs.onEdt(() -> {
                    if (closed || generation != planGeneration) return;
                    planState = PlanState.PLANNED;
                    persistentDetailMessage = "";
                    pendingReviewBlocked = false;
                    pluginTableModel.setRows(rows);
                    render();
                });
            } catch (Exception failure) {
                final String reason = UpdateFailureFormatter.format(i18n, failure);
                final boolean blockedByPending = UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
                CoreDialogs.onEdt(() -> {
                    if (closed || generation != planGeneration) return;
                    planState = PlanState.PLAN_FAILED;
                    pendingReviewBlocked = blockedByPending;
                    persistentDetailMessage = text("updates.plugins.plan_failed", reason);
                    render(); // Failed generation stays failed until explicit Check or a different target.
                });
            }
        });
    }

    private void renderNotes() {
        if (closed) return;
        final long generation = ++notesGeneration;
        final int index = pluginTable.getSelectedRow();
        notesTitle.setText(text("updates.install.notes"));
        if (index < 0 || index >= pluginTableModel.getRowCount()) {
            notesComponentName.setText("");
            showNotes(text("updates.install.notes.select"));
            return;
        }
        notesComponentName.setText(String.valueOf(pluginTableModel.getValueAt(index, 1)));
        if (pluginTableModel.isFramework(index)) {
            renderFrameworkNotes(generation);
            return;
        }
        final PluginUpdateRow row = pluginTableModel.pluginAt(index).withSelected(false);
        if (row.status() != CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE
                && row.plannedUpdate().isEmpty()) {
            showNotes(formatCompatibilityNotes(row));
            return;
        }
        final var future = notesCache.computeIfAbsent(
                row, key -> CompletableFuture.supplyAsync(() -> notesLoader.apply(key), notesWorker));
        if (!future.isDone()) showNotes(text("updates.install.notes.loading"));
        future.whenComplete((notes, failure) -> CoreDialogs.onEdt(() -> {
            if (closed || generation != notesGeneration) return;
            showNotes(failure == null ? notes : text("updates.install.notes.failed"));
        }));
    }

    private long resolveCatalogVersion() {
        final long recorded = lastCatalogVersion;
        if (recorded >= 1L) {
            return recorded;
        }
        if (plugins instanceof RuntimePluginManagementService runtime) {
            return runtime.marketService().currentCatalogVersion();
        }
        return 0L;
    }

    static String loadPlannedPluginNotes(
            final PluginCatalogClient client,
            final long catalogVersion,
            final PluginUpdateRow row,
            final Locale locale) {
        if (row.plannedUpdate().isEmpty()) {
            return "";
        }
        final var update = row.plannedUpdate().get();
        java.io.IOException catalogFailure = null;
        if (catalogVersion >= 1L) {
            try {
                final Optional<String> catalogChangelog = client.fetchCatalogChangelog(
                        catalogVersion, update.plugin().id(), update.release().version(), locale);
                if (catalogChangelog.isPresent() && !catalogChangelog.get().isBlank()) {
                    return catalogChangelog.get();
                }
            } catch (java.io.IOException failure) {
                catalogFailure = failure;
            }
        }
        if (update.plugin().isOfficial()) {
            try {
                final String fallback = client.fetchReleaseNotes(update, locale);
                if (!fallback.isBlank()) {
                    return fallback;
                }
            } catch (java.io.IOException fallbackFailure) {
                throw new java.util.concurrent.CompletionException(fallbackFailure);
            }
        }
        if (catalogFailure != null) {
            throw new java.util.concurrent.CompletionException(catalogFailure);
        }
        return "";
    }

    private void openExternal(final String target) {
        if (!linkOpener.test(target)) {
            messageDialog.accept(text("common.turboism"), text("plugins.details.open-failed"));
        }
    }

    private String statusText(final CoordinatedPluginUpdateService.CompatibilityStatus status) {
        return text("updates.plugins.status." + status.name().toLowerCase(Locale.ROOT));
    }

    private String formatCompatibilityNotes(final PluginUpdateRow row) {
        final String status = statusText(row.status());
        final String explanation = ShellResultLocalizer.formatCoordinatedUpdateNote(i18n, row);
        if (explanation == null || explanation.isBlank()) {
            return "### " + status;
        }
        return "### " + status + "\n\n" + explanation;
    }

    private void renderFrameworkNotes(final long generation) {
        final CoreUpdateService.Snapshot snap = discovery.snapshot();
        final Optional<String> latest = snap.availableVersion();
        final Optional<String> target = selectedVersion.isBlank() ? latest : Optional.of(selectedVersion);
        final String fallback = target.filter(value -> latest.map(value::equals).orElse(false))
                .map(value -> snap.notesFor(i18n.locale()))
                .orElse("");
        final String current = snap.localVersion();
        if (CoreUpdateService.CHANNEL_NIGHTLY.equals(discovery.updateChannel())
                || target.isEmpty()
                || current == null
                || current.isBlank()
                || current.equals(target.orElseThrow())) {
            showNotes(fallback);
            return;
        }
        final Locale locale = i18n.locale();
        final FrameworkNotesKey key = new FrameworkNotesKey(current, target.orElseThrow(), locale.getLanguage());
        final CompletableFuture<Optional<String>> future = frameworkNotesCache.computeIfAbsent(
                key,
                lookup -> CompletableFuture.supplyAsync(
                        () -> frameworkNotesLoader.load(lookup.fromVersion(), lookup.toVersion(), locale),
                        notesWorker));
        if (!future.isDone()) {
            showNotes(text("updates.install.notes.loading"));
        }
        final String unavailable = fallback == null || fallback.isBlank()
                ? text("updates.install.notes.failed")
                : "> " + text("updates.install.notes.fallback") + "\n\n---\n\n" + fallback;
        future.whenComplete((notes, failure) -> CoreDialogs.onEdt(() -> {
            if (closed || generation != notesGeneration) return;
            final String resolved = (failure == null && notes != null)
                    ? notes.filter(text -> !text.isBlank()).orElse(unavailable)
                    : unavailable;
            showNotes(resolved);
        }));
    }

    private void showNotes(final String notes) {
        final String shown = notes == null || notes.isBlank() ? text("updates.install.notes.empty") : notes;
        final String themed = PluginReadmeRenderer.render(
                        shown, releaseNotes.getForeground(), releaseNotes.getBackground())
                .replace(
                        "</style>",
                        "body{margin:0;padding:0;}h1,h2,h3{margin:0 0 4px;}p{margin:0 0 4px;}"
                                + "ul,ol{margin-top:0;margin-bottom:4px;}li{margin:0;}</style>");
        if (themed.equals(displayedNotes)) return;
        displayedNotes = themed;
        releaseNotes.setText(themed);
        releaseNotes.setCaretPosition(0);
        notifyStateObserver();
    }

    private CompletableFuture<Void> startCoordinatedInstall() {
        if (closed || !install.isEnabled()) return CompletableFuture.completedFuture(null);
        if (canCommitPrepared()) return commitCoordinatedInstall();
        return startCoordinatedDownload()
                .thenCompose(result -> result == BatchState.PREPARED
                        ? commitCoordinatedInstall()
                        : CompletableFuture.completedFuture(null));
    }

    private boolean canCommitPrepared() {
        final var state = updates.snapshot();
        final int selected = pluginTableModel.selectedCount();
        final boolean verified = selected == 0
                || (batchState == BatchState.PREPARED
                        && activeJob != null
                        && (!activeJob.framework || activeJob.version.equals(state.version()))
                        && activeJob.prepared.size() == selected);
        return planState == PlanState.PLANNED
                && batchState != BatchState.DOWNLOADING
                && batchState != BatchState.COMMITTING
                && !pluginQueued
                && (pluginTableModel.frameworkSelected()
                        ? state.phase() == CoreFrameworkUpdates.Phase.STAGED && plannedVersion.equals(state.version())
                        : selected > 0 && batchState == BatchState.PREPARED)
                && verified;
    }

    CompletableFuture<BatchState> startCoordinatedDownload() {
        if (closed
                || !install.isEnabled()
                || planState != PlanState.PLANNED
                || batchState == BatchState.COMMITTING
                || batchState == BatchState.DOWNLOADING) return CompletableFuture.completedFuture(batchState);
        invalidateBatch();
        final boolean frameworkSelected = pluginTableModel.frameworkSelected();
        final int selected = pluginTableModel.selectedCount();
        final DownloadJob job = new DownloadJob(
                frameworkSelected ? plannedVersion : currentApiVersion(), frameworkSelected, selected > 0);
        activeJob = job;
        final List<PluginUpdateRow> rows = List.copyOf(pluginTableModel.rows);
        final CompletableFuture<BatchState> future = new CompletableFuture<>();
        batchState = BatchState.DOWNLOADING;
        elapsedNanos = 0;
        downloadStartedNanos = nanoTime.getAsLong();
        timing = true;
        persistentDetailMessage = "";
        pendingReviewBlocked = false;
        render();
        worker.execute(() -> {
            String error = null;
            boolean frameworkFailure = false;
            boolean blockedByPending = false;
            try {
                acquireLease(job);
                if (job.control.isCancelled()) throw new java.util.concurrent.CancellationException();
                final var framework =
                        job.framework ? updates.download(job.version).toCompletableFuture() : null;
                if (coordinatedService != null) {
                    final var result = coordinatedService.downloadAndPrepare(
                            rows, Optional.of(FrameworkBuildInfo.parseApiVersion(job.version)), job.control, value -> {
                                job.pluginProgress = value;
                                CoreDialogs.onEdt(() -> {
                                    if (!closed && activeJob == job) render();
                                });
                            });
                    if (!result.succeeded()) {
                        throw new CoordinatedPluginUpdateService.CoordinatedUpdateException(
                                result.code(), result.message());
                    }
                    job.prepared = List.copyOf(result.prepared());
                    if (job.prepared.size() != selected) throw new IllegalStateException("Incomplete plugin batch");
                }
                final var verified = framework == null ? null : framework.join();
                if (job.control.isCancelled()) throw new java.util.concurrent.CancellationException();
                if (verified != null
                        && (verified.phase() != CoreFrameworkUpdates.Phase.STAGED
                                || !job.version.equals(verified.version()))) {
                    frameworkFailure = true;
                    throw new IllegalStateException(
                            verified.detail().isBlank() ? "Framework download not ready" : verified.detail());
                }
            } catch (Exception failure) {
                error = UpdateFailureFormatter.format(i18n, failure);
                blockedByPending = UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
                if (job.framework) updates.cancel();
                cleanup(job);
            }
            final String failure = error;
            final boolean isFrameworkFailure = frameworkFailure;
            final boolean isBlockedByPending = blockedByPending;
            CoreDialogs.onEdt(() -> {
                if (closed || activeJob != job) {
                    future.complete(BatchState.CANCELLED);
                    return; // Invalidating this job already scheduled its worker cleanup.
                }
                stopTiming();
                if (job.control.isCancelled()) {
                    batchState = BatchState.CANCELLED;
                    pendingReviewBlocked = false;
                    persistentDetailMessage = text("updates.install.state.cancelled");
                } else if (failure != null) {
                    batchState = BatchState.DOWNLOAD_FAILED;
                    pendingReviewBlocked = isBlockedByPending;
                    final String failureKey = isFrameworkFailure
                            ? "updates.framework.download_failed"
                            : "updates.plugins.download_failed";
                    persistentDetailMessage = text(failureKey, failure);
                } else {
                    batchState = BatchState.PREPARED;
                    pendingReviewBlocked = false;
                    persistentDetailMessage = text("updates.plugins.ready");
                }
                render();
                future.complete(batchState);
            });
        });
        return future;
    }

    void cancelCoordinatedDownload() {
        if (closed || !cancel.isEnabled()) return;
        invalidateBatch();
        updates.cancel();
        batchState = BatchState.CANCELLED;
        persistentDetailMessage = text("updates.install.state.cancelled");
        render();
    }

    CompletableFuture<Void> commitCoordinatedInstall() {
        if (closed || !canCommitPrepared()) return CompletableFuture.completedFuture(null);
        final boolean frameworkSelected = pluginTableModel.frameworkSelected();
        final String certifiedVersion = frameworkSelected ? updates.snapshot().version() : currentApiVersion();
        final DownloadJob job =
                activeJob != null ? activeJob : new DownloadJob(certifiedVersion, frameworkSelected, false);
        final List<PreparedPluginJar> batch = List.copyOf(job.prepared);
        batchState = BatchState.COMMITTING;
        render();
        final CompletableFuture<Void> future = new CompletableFuture<>();
        worker.execute(() -> {
            boolean pluginCommitSucceeded = false;
            boolean frameworkAttempted = false;
            boolean blockedByPending = false;
            String message;
            try {
                acquireLease(job);
                final var current = updates.snapshot();
                if (job.framework
                        && (current.phase() != CoreFrameworkUpdates.Phase.STAGED
                                || !certifiedVersion.equals(current.version())))
                    throw new IllegalStateException("Framework plan changed");
                if (coordinatedService != null) {
                    final var result = coordinatedService.commitStagedBatch(
                            batch,
                            FrameworkBuildInfo.parseApiVersion(certifiedVersion),
                            plugins == null ? List.of() : List.copyOf(plugins.plugins()));
                    if (!result.succeeded()) {
                        throw new CoordinatedPluginUpdateService.CoordinatedUpdateException(
                                result.code(), result.message());
                    }
                }
                pluginCommitSucceeded = !batch.isEmpty();
                if (job.framework) {
                    frameworkAttempted = true;
                    final var queued =
                            updates.installOnExit().toCompletableFuture().join();
                    if (queued.phase() != CoreFrameworkUpdates.Phase.APPLY_PENDING)
                        throw new IllegalStateException(queued.detail());
                }
                if (job.framework) {
                    message = batch.isEmpty() ? text(READY_FRAMEWORK_KEY) : text(STAGED_COUNT_KEY, batch.size());
                } else {
                    message = text(ONLY_STAGED_COUNT_KEY, batch.size());
                }
            } catch (Exception failure) {
                blockedByPending = UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
                final String reason = UpdateFailureFormatter.format(i18n, failure);
                message = pluginCommitSucceeded
                        ? text("updates.plugins.partial_failure", reason)
                        : frameworkAttempted
                                ? text("updates.install.state.failed") + ": " + reason
                                : text("updates.plugins.conflict_pending", reason);
            } finally {
                cleanup(job); // Journalled packages are retained. No global cross-journal transaction is claimed.
            }
            final String resultMessage = message;
            final boolean pluginsOnlyCommitted = pluginCommitSucceeded && !job.framework;
            final boolean isBlockedByPending = blockedByPending;
            CoreDialogs.onEdt(() -> {
                pluginQueued = pluginsOnlyCommitted;
                pendingReviewBlocked = isBlockedByPending;
                completedPluginProgress = job.pluginProgress;
                activeJob = null;
                batchState = BatchState.IDLE;
                persistentDetailMessage = resultMessage;
                render();
                future.complete(null);
            });
        });
        return future;
    }

    private void acquireLease(final DownloadJob job) {
        if (coordinatedService != null && job.lease == null) {
            job.lease = PluginUpdateGate.acquireLease(coordinatedService.home())
                    .orElseThrow(() -> new IllegalStateException("Another plugin update batch owns the installation"));
        }
    }

    /** Only called on the worker; may wait for auto hot-apply, never blocks the EDT. */
    private void cleanup(final DownloadJob job) {
        try {
            if (coordinatedService != null) coordinatedService.discardUncommitted(job.prepared);
        } finally {
            if (job.lease != null) {
                job.lease.close();
                job.lease = null;
            }
        }
    }

    private void invalidateBatch() {
        stopTiming();
        completedPluginProgress = null;
        if (batchState == BatchState.DOWNLOADING) updates.cancel();
        if (activeJob != null) {
            final DownloadJob old = activeJob;
            activeJob = null;
            old.control.cancel();
            worker.execute(() -> cleanup(old));
        }
        batchState = BatchState.IDLE;
    }

    private String megabytes(final long bytes) {
        return String.format(i18n.locale(), "%.2f", bytes / 1_000_000.0);
    }

    private static String currentApiVersion() {
        return FrameworkBuildInfo.current().apiVersion().toString();
    }

    private void renderElapsed() {
        final long nanos = timing ? Math.max(0, nanoTime.getAsLong() - downloadStartedNanos) : elapsedNanos;
        final long seconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(nanos);
        elapsed.setText(String.format(java.util.Locale.ROOT, "%dm%02ds", seconds / 60, seconds % 60));
        elapsed.setFont(progress.getFont());
        final var background = progress.getValue() >= 95 ? progress.getForeground() : progress.getBackground();
        elapsed.setForeground(
                background.getRed() + background.getGreen() + background.getBlue() < 384
                        ? java.awt.Color.WHITE
                        : java.awt.Color.BLACK);
    }

    private void stopTiming() {
        if (timing) elapsedNanos = Math.max(0, nanoTime.getAsLong() - downloadStartedNanos);
        timing = false;
        renderElapsed();
    }

    JProgressBar progressBar() {
        return progress;
    }

    JLabel elapsedLabel() {
        return elapsed;
    }

    JEditorPane releaseNotesPane() {
        return releaseNotes;
    }

    JButton cancelButton() {
        return cancel;
    }

    JButton installButton() {
        return install;
    }

    JButton checkButton() {
        return check;
    }

    JButton openPluginManagementButton() {
        return openPluginManagementButton;
    }

    JComboBox<ChannelOption> channelSelector() {
        return channelSelector;
    }

    JComboBox<VersionChoice> versionSelector() {
        return versionSelector;
    }

    JPanel versionRow() {
        return versionRow;
    }

    JTable pluginTable() {
        return pluginTable;
    }

    JLabel emptyListLabel() {
        return emptyList;
    }

    PluginSelectionTableModel tableModel() {
        return pluginTableModel;
    }

    String currentDetailText() {
        return detail.getText();
    }

    BatchState currentBatchState() {
        return batchState;
    }

    PlanState currentPlanState() {
        return planState;
    }

    CompletableFuture<BatchState> triggerDownload() {
        return startCoordinatedDownload();
    }

    void triggerCancel() {
        cancelCoordinatedDownload();
    }

    CompletableFuture<Void> triggerInstall() {
        return startCoordinatedInstall();
    }

    private String text(final String key, final Object... args) {
        return i18n.format(key, args);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        stopTiming();
        ++planGeneration;
        if (batchState != BatchState.COMMITTING) {
            invalidateBatch();
            updates.cancel();
        }
        subscriptions.forEach(Registration::close);
        subscriptions.clear();
        // Let an already-consented commit and queued cleanup finish; closing this view never cancels a queued install.
        worker.shutdown();
        notesWorker.shutdownNow();
        if (window != null) window.dispose();
    }

    void setStateObserverForTest(final Runnable observer) {
        this.stateObserverForTest = observer;
    }

    boolean awaitWorkerTerminationForTest(final java.time.Duration timeout) throws InterruptedException {
        return worker.awaitTermination(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void notifyStateObserver() {
        final Runnable observer = stateObserverForTest;
        if (observer != null) {
            observer.run();
        }
    }

    final class PluginSelectionTableModel extends AbstractTableModel {
        private final String[] columns = {"select", "name", "current", "target", "status"};
        List<PluginUpdateRow> rows = List.of();
        private List<PluginUpdateRow> visibleRows = List.of();
        private String frameworkVersion = "";

        boolean isFramework(final int index) {
            return !frameworkVersion.isEmpty() && index == 0;
        }

        boolean frameworkSelected() {
            return !frameworkVersion.isEmpty();
        }

        PluginUpdateRow pluginAt(final int index) {
            return visibleRows.get(index - (frameworkVersion.isEmpty() ? 0 : 1));
        }

        private String selectionKey() {
            final int selected = pluginTable.getSelectedRow();
            if (selected < 0 || selected >= getRowCount()) return "";
            return isFramework(selected)
                    ? CorePluginManagement.CORE_PLUGIN_ID
                    : pluginAt(selected).pluginId();
        }

        private void refresh(final String selectedKey) {
            fireTableDataChanged();
            for (int row = 0; row < getRowCount(); row++) {
                final String key = isFramework(row)
                        ? CorePluginManagement.CORE_PLUGIN_ID
                        : pluginAt(row).pluginId();
                if (key.equals(selectedKey)) {
                    pluginTable.setRowSelectionInterval(row, row);
                    return;
                }
            }
            if (getRowCount() > 0) pluginTable.setRowSelectionInterval(0, 0);
            else renderNotes();
        }

        void setFrameworkVersion(final String value) {
            if (Objects.equals(frameworkVersion, value)) return;
            final String selectedKey = selectionKey();
            frameworkVersion = value;
            refresh(selectedKey);
        }

        private static boolean isSelectableUpdate(final PluginUpdateRow row) {
            return row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE
                    && !row.targetVersion().isBlank()
                    && !row.targetVersion().equals(row.installedVersion());
        }

        private static boolean isVisibleRow(final PluginUpdateRow row) {
            return isSelectableUpdate(row)
                    || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.FUTURE_ONLY
                    || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.TARGET_INCOMPATIBLE
                    || row.status() == CoordinatedPluginUpdateService.CompatibilityStatus.NOT_OFFICIAL;
        }

        void setRows(final List<PluginUpdateRow> value) {
            final String selectedKey = selectionKey();
            rows = List.copyOf(value);
            visibleRows = rows.stream()
                    .filter(PluginSelectionTableModel::isVisibleRow)
                    .sorted(Comparator.comparingInt(row -> isSelectableUpdate(row) ? 0 : 1))
                    .toList();
            refresh(selectedKey);
        }

        int selectedCount() {
            return (int) rows.stream().filter(PluginUpdateRow::selected).count();
        }

        @Override
        public int getRowCount() {
            return visibleRows.size() + (frameworkVersion.isEmpty() ? 0 : 1);
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int col) {
            return text("updates.plugins.col." + columns[col]);
        }

        @Override
        public Class<?> getColumnClass(final int col) {
            return col == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(final int row, final int col) {
            return col == 0
                    && row >= 0
                    && row < getRowCount()
                    && !isFramework(row)
                    && planState == PlanState.PLANNED
                    && batchState != BatchState.DOWNLOADING
                    && batchState != BatchState.COMMITTING
                    && !pluginQueued
                    && updates.snapshot().phase() != CoreFrameworkUpdates.Phase.APPLY_PENDING
                    && pluginAt(row).status() == CoordinatedPluginUpdateService.CompatibilityStatus.DUAL_COMPATIBLE;
        }

        @Override
        public Object getValueAt(final int index, final int col) {
            if (isFramework(index)) {
                return switch (col) {
                    case 0 -> true;
                    case 1 -> text("updates.list.framework");
                    case 2 -> discovery.snapshot().localVersion();
                    case 3 -> frameworkVersion;
                    case 4 -> text("updates.list.available");
                    default -> "";
                };
            }
            final var row = pluginAt(index);
            return switch (col) {
                case 0 -> row.selected();
                case 1 -> row.pluginName();
                case 2 -> row.installedVersion();
                case 3 -> row.targetVersion().isEmpty() ? "-" : row.targetVersion();
                case 4 -> statusText(row.status());
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object value, final int index, final int col) {
            if (!isCellEditable(index, col) || !(value instanceof Boolean selected)) return;
            if (coordinatedService == null) return;
            final var updated =
                    coordinatedService.toggleSelection(rows, pluginAt(index).pluginId(), selected);
            if (updated.equals(rows)) return;
            invalidateBatch();
            setRows(updated);
            persistentDetailMessage = text("updates.plugins.selection_changed");
            render();
        }
    }
}
