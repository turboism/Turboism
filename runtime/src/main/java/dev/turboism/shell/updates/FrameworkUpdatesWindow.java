package dev.turboism.shell.updates;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import dev.turboism.shell.updates.FrameworkUpdatesDownloadCoordinator.DownloadJob;
import dev.turboism.update.StructuredChangelogClient;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;

/** Modeless UI. Mutable view state is EDT-owned; disk/network/leases belong to the serial worker. */
public final class FrameworkUpdatesWindow implements AutoCloseable {
    /** Shell UI plan state type. */
    public enum PlanState {
        /** No planning operation running. */
        IDLE,
        /** Planning update compatibility in progress. */
        PLANNING,
        /** Planning completed successfully. */
        PLANNED,
        /** Planning failed. */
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
    private static final String WINDOW_TITLE = "updates.install.title";
    private static final String TITLE_GAP = " ";
    private static final String PHASE_KEY_PREFIX = "updates.install.state.";
    private static final String IDLE_PHASE = "idle";
    private static final String INSTALL_ACTION = "updates.install.start";
    private static final String RETRY_ACTION = "updates.install.retry";
    private static final String PREPARING_DOWNLOAD = "updates.install.progress.preparing";

    /** Shell UI framework notes loader type. */
    @FunctionalInterface
    public interface FrameworkNotesLoader {
        /**
         * Loads release notes for the given version range.
         *
         * @param fromVersion the starting version
         * @param toVersion the target version
         * @param locale the target locale
         * @return optional release notes markdown
         */
        Optional<String> load(String fromVersion, String toVersion, Locale locale);
    }

    private final PluginLocalization i18n;
    private final CoreUpdateService discovery;
    private final CoreFrameworkUpdates updates;
    private final CorePluginManagement plugins;
    private final CoordinatedPluginUpdateService coordinatedService;
    private final FrameworkUpdatesDownloadCoordinator downloadCoordinator;
    private final Function<String, List<PluginUpdateRow>> planner;
    private final Predicate<String> linkOpener;
    private final BiConsumer<String, String> messageDialog;
    private final Runnable openPluginManagement;
    private final ExecutorService notesWorker =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-update-notes"));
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
    private final FrameworkUpdatesNotesPresenter notesPresenter;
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
    private boolean plannedFrameworkAvailable;
    private boolean pluginQueued;
    private String shownListCard = LIST_TABLE_CARD;
    private volatile long lastCatalogVersion;
    private PluginCatalogClient.DownloadProgress completedPluginProgress;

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

    /**
     * Creates a new {@link FrameworkUpdatesWindow} instance.
     *
     * @param i18n the i18n
     * @param discovery the discovery
     * @param plugins the plugins
     * @param coordinator the coordinator
     * @param customPlanner the custom planner
     * @param nanoTime the nano time
     * @param customNotesLoader the custom notes loader
     * @param customFrameworkNotesLoader the custom framework notes loader
     * @param customLinkOpener the custom link opener
     * @param customMessageDialog the custom message dialog
     * @param openPluginManagement the open plugin management
     */
    public FrameworkUpdatesWindow(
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
        final FrameworkNotesLoader resolvedFrameworkNotesLoader = customFrameworkNotesLoader != null
                ? customFrameworkNotesLoader
                : new StructuredChangelogClient()::fetchRange;
        this.linkOpener = customLinkOpener != null ? customLinkOpener : ShellWindowHost::openHttpLink;
        this.messageDialog = customMessageDialog != null
                ? customMessageDialog
                : (title, message) -> CoreDialogs.message(window, title, message);
        coordinatedService = FrameworkUpdatesViewBuilder.resolveCoordinatedService(coordinator, plugins, discovery);
        downloadCoordinator = new FrameworkUpdatesDownloadCoordinator(i18n, updates, plugins, coordinatedService);
        pluginTableModel = new PluginSelectionTableModel(
                i18n,
                () -> discovery.snapshot().localVersion(),
                this::isPluginSelectionEditable,
                () -> coordinatedService,
                () -> {
                    invalidateBatch();
                    persistentDetailMessage = text("updates.plugins.selection_changed");
                    render();
                },
                this::renderNotes);
        pluginTable = new JTable(pluginTableModel);
        pluginTableModel.bindTable(pluginTable);
        final Function<PluginUpdateRow, String> resolvedNotesLoader = customNotesLoader != null
                ? customNotesLoader
                : row -> loadPlannedPluginNotes(new PluginCatalogClient(), resolveCatalogVersion(), row, i18n.locale());
        notesPresenter = new FrameworkUpdatesNotesPresenter(
                i18n,
                discovery,
                notesWorker,
                resolvedNotesLoader,
                resolvedFrameworkNotesLoader,
                pluginTable,
                pluginTableModel,
                notesTitle,
                notesComponentName,
                releaseNotes,
                () -> closed,
                () -> selectedVersion);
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
        FrameworkUpdatesViewBuilder.configureWidgets(
                openPluginManagementButton,
                openPluginManagement,
                detail,
                releaseNotes,
                () -> closed,
                notesPresenter::hasDisplayedNotes,
                this::renderNotes,
                this::openExternal,
                progress,
                elapsed);
        FrameworkUpdatesViewBuilder.configurePluginTable(pluginTable, pluginTableModel, this::renderNotes);
        FrameworkUpdatesViewBuilder.configureSplitPane(
                i18n,
                pluginTable,
                pluginPanel,
                listRegion,
                emptyList,
                LIST_TABLE_CARD,
                LIST_PLACEHOLDER_CARD,
                notesTitle,
                notesComponentName,
                releaseNotes,
                split);
        check.addActionListener(e -> {
            if (batchState == BatchState.COMMITTING) return;
            invalidateBatch();
            ++planGeneration;
            planState = PlanState.IDLE;
            plannedChannel = discovery.updateChannel();
            notesPresenter.clearCaches();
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
        notesPresenter.clearCaches();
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
        notesPresenter.clearCaches();
        persistentDetailMessage = "";
        updates.reset();
        render();
    }

    /** Rebuilds the version choices without discarding an explicit selection that is still offered. */
    private void syncVersionSelector(final List<CoreUpdateService.VersionOption> options) {
        updatingVersionSelector = true;
        try {
            selectedVersion =
                    FrameworkUpdatesViewBuilder.syncVersionSelector(i18n, versionSelector, options, selectedVersion);
        } finally {
            updatingVersionSelector = false;
        }
    }

    private void syncChannelSelector(final String channelId) {
        updatingChannelSelector = true;
        try {
            FrameworkUpdatesViewBuilder.syncChannelSelector(channelSelector, channelId);
        } finally {
            updatingChannelSelector = false;
        }
    }

    /** Shows the dialog. */
    public void show() {
        if (closed) return;
        if (!subscribed) {
            subscribed = true;
            subscriptions.add(discovery.subscribe(s -> CoreDialogs.onEdt(this::render)));
            subscriptions.add(updates.subscribe(s -> CoreDialogs.onEdt(this::render)));
        }
        if (window == null) {
            window = CoreDialogs.createFrame(text(WINDOW_TITLE), 1040, 640);
            if (window != null) {
                window.setContentPane(FrameworkUpdatesViewBuilder.buildContentPane(
                        i18n,
                        channelSelector,
                        progress,
                        versionRow,
                        version,
                        versionSelector,
                        split,
                        detail,
                        openPluginManagementButton,
                        check,
                        cancel,
                        install));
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
        final String target =
                frameworkAvailable ? selectedVersion : FrameworkUpdatesDownloadCoordinator.currentApiVersion();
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

    private boolean isPluginSelectionEditable() {
        return planState == PlanState.PLANNED
                && batchState != BatchState.DOWNLOADING
                && batchState != BatchState.COMMITTING
                && !pluginQueued
                && updates.snapshot().phase() != CoreFrameworkUpdates.Phase.APPLY_PENDING;
    }

    private void renderNotes() {
        notesPresenter.renderNotes();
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
        return FrameworkUpdatesNotesPresenter.loadPlannedPluginNotes(client, catalogVersion, row, locale);
    }

    private void openExternal(final String target) {
        if (!linkOpener.test(target)) {
            messageDialog.accept(text("common.turboism"), text("plugins.details.open-failed"));
        }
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
                frameworkSelected ? plannedVersion : FrameworkUpdatesDownloadCoordinator.currentApiVersion(),
                frameworkSelected,
                selected > 0);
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
            final var outcome = downloadCoordinator.runDownload(job, rows, selected, value -> {
                if (!closed && activeJob == job) render();
            });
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
                } else if (outcome.failure() != null) {
                    batchState = BatchState.DOWNLOAD_FAILED;
                    pendingReviewBlocked = outcome.blockedByPending();
                    final String failureKey = outcome.frameworkFailure()
                            ? "updates.framework.download_failed"
                            : "updates.plugins.download_failed";
                    persistentDetailMessage = text(failureKey, outcome.failure());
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
        final String certifiedVersion = frameworkSelected
                ? updates.snapshot().version()
                : FrameworkUpdatesDownloadCoordinator.currentApiVersion();
        final DownloadJob job =
                activeJob != null ? activeJob : new DownloadJob(certifiedVersion, frameworkSelected, false);
        final List<PreparedPluginJar> batch = List.copyOf(job.prepared);
        batchState = BatchState.COMMITTING;
        render();
        final CompletableFuture<Void> future = new CompletableFuture<>();
        worker.execute(() -> {
            final var outcome = downloadCoordinator.runCommit(job, certifiedVersion, batch);
            CoreDialogs.onEdt(() -> {
                pluginQueued = outcome.pluginsOnlyCommitted();
                pendingReviewBlocked = outcome.blockedByPending();
                completedPluginProgress = job.pluginProgress;
                activeJob = null;
                batchState = BatchState.IDLE;
                persistentDetailMessage = outcome.message();
                render();
                future.complete(null);
            });
        });
        return future;
    }

    private void invalidateBatch() {
        stopTiming();
        completedPluginProgress = null;
        if (batchState == BatchState.DOWNLOADING) updates.cancel();
        if (activeJob != null) {
            final DownloadJob old = activeJob;
            activeJob = null;
            old.control.cancel();
            worker.execute(() -> downloadCoordinator.cleanup(old));
        }
        batchState = BatchState.IDLE;
    }

    private String megabytes(final long bytes) {
        return String.format(i18n.locale(), "%.2f", bytes / 1_000_000.0);
    }

    private void renderElapsed() {
        final long nanos = timing ? Math.max(0, nanoTime.getAsLong() - downloadStartedNanos) : elapsedNanos;
        FrameworkUpdatesViewBuilder.renderElapsed(progress, elapsed, nanos);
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

    /**
     * Handles open plugin management button.
     *
     * @return the result
     */
    public JButton openPluginManagementButton() {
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

    /**
     * Handles current detail text.
     *
     * @return the result
     */
    public String currentDetailText() {
        return detail.getText();
    }

    BatchState currentBatchState() {
        return batchState;
    }

    /**
     * Handles current plan state.
     *
     * @return the result
     */
    public PlanState currentPlanState() {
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
}
