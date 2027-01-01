package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/**
 * Plugin-owned modeless Swing dialog for configuring WebDAV backup settings
 * (with masked password and Clear button), testing connectivity inline with a
 * loading indicator, and inspecting or retrying recent sync activity.
 */
public final class WebDavBackupWindow {

    /**
     * Result of an inline connection probe.
     *
     * @param success whether success is enabled
     * @param message the message
     */
    public record ProbeResult(boolean success, String message) {
        /**
         * Creates a new {@code ProbeResult} instance.
         *
         * @param success whether success is enabled
         * @param message the message
         */
        public ProbeResult {
            message = message == null ? "" : message;
        }
    }

    /**
     * Result of listing remote backup snapshots from a WebDAV collection.
     *
     * @param success whether the listing succeeded
     * @param entries remote backup entries sorted newest first
     * @param message localized diagnostic message when unsuccessful
     */
    public record RemoteListResult(boolean success, List<RemoteBackupEntry> entries, String message) {
        /**
         * Validates and normalizes the listing result components.
         *
         * @param success whether the listing succeeded
         * @param entries remote backup entries sorted newest first
         * @param message localized diagnostic message when unsuccessful
         */
        public RemoteListResult {
            entries = entries == null ? List.of() : List.copyOf(entries);
            message = message == null ? "" : message;
        }
    }

    /**
     * Result of downloading one remote backup snapshot as a safe local copy.
     *
     * @param success whether the restore succeeded
     * @param savedFileName final local filename written to disk when successful
     * @param savedDirectory local directory path where the copy was written when successful
     * @param message localized status or error message
     */
    public record RestoreResult(boolean success, String savedFileName, String savedDirectory, String message) {
        /**
         * Validates and normalizes the restore result components.
         *
         * @param success whether the restore succeeded
         * @param savedFileName final local filename written to disk when successful
         * @param savedDirectory local directory path where the copy was written when successful
         * @param message localized status or error message
         */
        public RestoreResult {
            savedFileName = savedFileName == null ? "" : savedFileName;
            savedDirectory = savedDirectory == null ? "" : savedDirectory;
            message = message == null ? "" : message;
        }

        /**
         * Backwards-compatible constructor without an explicit saved directory path.
         *
         * @param success whether the restore succeeded
         * @param savedFileName final local filename written to disk when successful
         * @param message localized status or error message
         */
        public RestoreResult(final boolean success, final String savedFileName, final String message) {
            this(success, savedFileName, "", message);
        }
    }

    /**
     * Result of opening the local restored-backups directory in the host file manager.
     *
     * @param success whether the directory was opened
     * @param directoryPath resolved local restored-backups directory path when known
     * @param message localized status or fallback guidance message
     */
    public record OpenDirectoryResult(boolean success, String directoryPath, String message) {
        /**
         * Validates and normalizes the open-directory result components.
         *
         * @param success whether the directory was opened
         * @param directoryPath resolved local restored-backups directory path when known
         * @param message localized status or fallback guidance message
         */
        public OpenDirectoryResult {
            directoryPath = directoryPath == null ? "" : directoryPath;
            message = message == null ? "" : message;
        }
    }

    /** Host operations invoked by {@link WebDavBackupWindow}. */
    public interface HostActions {
        /**
         * Loads the current persisted WebDAV configuration asynchronously.
         *
         * @param onLoaded the on loaded
         */
        void loadConfig(Consumer<WebDavConfig> onLoaded);

        /**
         * Persists updated WebDAV configuration values asynchronously and delivers whether saving succeeded.
         *
         * @param enabled whether enabled is enabled
         * @param url the url
         * @param username the username
         * @param passwordUpdate the password update
         * @param newPassword the new password
         * @param remotePath the remote path
         * @param verifyTls whether verify tls is enabled
         * @param remoteTrigger the remote trigger
         * @param timeoutSeconds the timeout seconds
         * @param onResult the on result
         */
        void saveConfig(
                boolean enabled,
                String url,
                String username,
                WebDavConfigWriter.PasswordUpdate passwordUpdate,
                String newPassword,
                String remotePath,
                boolean verifyTls,
                WebDavConfig.RemoteTrigger remoteTrigger,
                int timeoutSeconds,
                Consumer<Boolean> onResult);

        /**
         * Tests connectivity against the given candidate configuration and delivers the result asynchronously.
         *
         * @param candidate the candidate
         * @param onResult the on result
         */
        void testConnection(WebDavConfig candidate, Consumer<ProbeResult> onResult);

        /**
         * Tests connectivity against the given candidate configuration asynchronously and returns a
         * {@link Registration} handle that cancels the in-flight probe when closed.
         *
         * @param candidate the candidate configuration
         * @param onResult callback receiving the probe result
         * @return cancellation handle for the in-flight probe
         */
        default Registration testConnectionCancelable(
                final WebDavConfig candidate, final Consumer<ProbeResult> onResult) {
            testConnection(candidate, onResult);
            return () -> {};
        }

        /**
         * Retries uploading the failed sync event identified by {@code eventId}.
         *
         * @param eventId the event id
         */
        void retryEvent(long eventId);

        /** Retries all currently failed sync events. */
        void retryAllFailed();

        /**
         * Lists remote backup snapshots from {@code candidate} asynchronously.
         *
         * @param candidate candidate WebDAV configuration to query
         * @param onResult callback receiving the listing outcome
         */
        default void listRemoteBackups(final WebDavConfig candidate, final Consumer<RemoteListResult> onResult) {
            Objects.requireNonNull(onResult, "onResult");
            onResult.accept(new RemoteListResult(false, List.of(), "Remote backup listing is unavailable."));
        }

        /**
         * Downloads {@code entry} from {@code candidate} as a non-destructive local copy asynchronously.
         *
         * @param candidate candidate WebDAV configuration to download from
         * @param entry selected remote backup entry
         * @param onResult callback receiving the restore outcome
         */
        default void restoreRemoteBackup(
                final WebDavConfig candidate, final RemoteBackupEntry entry, final Consumer<RestoreResult> onResult) {
            Objects.requireNonNull(onResult, "onResult");
            onResult.accept(new RestoreResult(false, "", "Remote backup restore is unavailable."));
        }

        /**
         * Opens the local directory containing restored backup copies in the host file manager.
         *
         * @return result indicating whether the directory was opened and any fallback path guidance
         */
        default OpenDirectoryResult openRestoredDirectory() {
            return new OpenDirectoryResult(false, "", "");
        }
    }

    /** Resolved semantic palette for {@link WebDavBackupWindow}. */
    record ThemePalette(
            Color leftBackground,
            Color rightBackground,
            Color inputBackground,
            Color secondaryButtonBackground,
            Color secondaryButtonForeground,
            Color primaryButtonBackground,
            Color primaryButtonForeground,
            Color textPrimary,
            Color textMuted,
            Color border,
            Color errorForeground,
            TurboismThemeTokens.BannerColors infoBanner,
            TurboismThemeTokens.BannerColors successBanner,
            TurboismThemeTokens.BannerColors errorBanner) {}

    /** User decision returned from the unsaved-changes close confirmation dialog. */
    enum UnsavedDecision {
        SAVE_AND_CLOSE,
        DISCARD,
        KEEP_EDITING
    }

    /** Package-private test seam for intercepting unsaved-changes close confirmation dialogs. */
    @FunctionalInterface
    interface UnsavedPrompter {
        UnsavedDecision prompt(
                JDialog owner,
                String title,
                String message,
                String saveAndCloseLabel,
                String discardLabel,
                String keepEditingLabel);
    }

    static final String ESCAPE_ACTION_KEY = "turboism.webdav.close-guard.escape";
    private static final int OPTION_SAVE_AND_CLOSE = 0;
    private static final int OPTION_DISCARD = 1;

    private final PluginLocalization localization;
    private final WebDavSyncHistory history;
    private final HostActions actions;
    private final UiScheduler uiScheduler;
    private final JDialog dialog;
    private final Registration historyRegistration;
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final AtomicBoolean closingPromptOpen = new AtomicBoolean();
    private final AtomicLong loadGeneration = new AtomicLong();
    private final WebDavSettingsPane settingsPane;
    private final WebDavActivityPane activityPane;
    private final WebDavRemoteBackupsPane remoteBackupsPane;
    private volatile UnsavedPrompter unsavedPrompter;
    private JPanel rootPanel;
    private JPanel rightColumnPanel;
    private JPanel verticalDivider;
    private JTabbedPane rightTabs;
    private ThemePalette activePalette = paletteFor(TurboismThemeTokens.currentColorMode());

    /**
     * Creates a new {@code WebDavBackupWindow} instance.
     *
     * @param localization the localization
     * @param history the history
     * @param actions the actions
     * @param uiScheduler the ui scheduler
     */
    public WebDavBackupWindow(
            final PluginLocalization localization,
            final WebDavSyncHistory history,
            final HostActions actions,
            final UiScheduler uiScheduler) {
        this.localization = Objects.requireNonNull(localization, "localization");
        this.history = Objects.requireNonNull(history, "history");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler");
        this.dialog = TurboismWindowFactory.dialog(null, localization.text("window.title", "WebDAV Backup"), false);
        if (this.dialog == null) {
            throw new IllegalStateException("Swing is unavailable in a headless JVM");
        }
        this.dialog.setName("turboism-webdav.backup-window");
        this.dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        this.dialog.setMinimumSize(new Dimension(860, 480));
        this.dialog.setPreferredSize(new Dimension(920, 520));
        this.dialog.setResizable(true);

        this.settingsPane = new WebDavSettingsPane(
                localization, actions, disposed::get, this::runOnEdt, () -> activePalette, loadGeneration);
        this.activityPane = new WebDavActivityPane(localization, actions, activePalette);
        this.remoteBackupsPane = new WebDavRemoteBackupsPane(
                localization,
                actions,
                disposed::get,
                this::runOnEdt,
                settingsPane::buildCandidateConfig,
                () -> activePalette);

        buildLayout();
        installCloseGuard();
        applyTheme();
        this.historyRegistration = history.addListener(this::scheduleHistoryRefresh);
        refreshActivityList();
    }

    /** Brings the dialog to the foreground and refreshes its state without overwriting unsaved edits. */
    public void showAndFront() {
        if (disposed.get()) {
            return;
        }
        applyTheme();
        refreshActivityList();
        if (dialog.isVisible()) {
            dialog.toFront();
            dialog.requestFocus();
            return;
        }
        if (!settingsPane.isDirty()) {
            reloadFromHost();
        }
        dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
    }

    /** Resolves the semantic color palette for an explicit host color mode. */
    static ThemePalette paletteFor(final UiHostColorMode mode) {
        return new ThemePalette(
                TurboismThemeTokens.surfaceBackground(mode),
                TurboismThemeTokens.surfaceSubtleBackground(mode),
                TurboismThemeTokens.inputBackground(mode),
                TurboismThemeTokens.secondaryActionBackground(mode),
                TurboismThemeTokens.secondaryActionForeground(mode),
                TurboismThemeTokens.primaryActionBackground(mode),
                TurboismThemeTokens.primaryActionForeground(mode),
                TurboismThemeTokens.textPrimary(mode),
                TurboismThemeTokens.textMuted(mode),
                TurboismThemeTokens.borderColor(mode),
                TurboismThemeTokens.errorForeground(mode),
                TurboismThemeTokens.infoBanner(mode),
                TurboismThemeTokens.successBanner(mode),
                TurboismThemeTokens.errorBanner(mode));
    }

    /** Refreshes all window colors from the active {@link javax.swing.UIManager} theme. */
    void applyTheme() {
        applyTheme(TurboismThemeTokens.currentColorMode());
    }

    /** Applies the semantic palette for the given host color mode to all controls. */
    void applyTheme(final UiHostColorMode mode) {
        final ThemePalette palette = paletteFor(mode);
        activePalette = palette;

        if (rootPanel != null) {
            rootPanel.setBackground(palette.leftBackground());
        }
        if (rightColumnPanel != null) {
            rightColumnPanel.setBackground(palette.rightBackground());
        }
        if (verticalDivider != null) {
            verticalDivider.setBackground(palette.border());
        }
        if (rightTabs != null) {
            rightTabs.setBackground(palette.rightBackground());
            rightTabs.setForeground(palette.textPrimary());
        }
        settingsPane.applyTheme(palette);
        activityPane.applyTheme(palette);
        remoteBackupsPane.applyTheme(palette);

        if (dialog.getContentPane() != null) {
            dialog.getContentPane().repaint();
        }
    }

    /** Closes and releases the dialog and detaches history listeners. Idempotent. */
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        loadGeneration.incrementAndGet();
        settingsPane.cancelConnectionTest(false);
        historyRegistration.close();
        dialog.setVisible(false);
        dialog.dispose();
    }

    /** Package-private test seam for configuring an unsaved-changes close confirmation prompter. */
    void setUnsavedPrompterForTests(final UnsavedPrompter prompter) {
        this.unsavedPrompter = prompter;
    }

    /** Package-private accessor exposing whether the settings form currently has unsaved edits. */
    boolean isDirtyForTests() {
        return settingsPane.isDirty();
    }

    /**
     * Package-private/test accessor for the underlying Swing dialog.
     *
     * @return the dialog for tests
     */
    public JDialog dialogForTests() {
        return dialog;
    }

    /**
     * Exposes banner visibility/text for verification in tests.
     *
     * @return the status banner text for tests
     */
    public String statusBannerTextForTests() {
        return settingsPane.statusBannerTextForTests();
    }

    /**
     * Exposes remote-backups in-place banner visibility/text for verification in tests.
     *
     * @return visible remote banner text, or an empty string when hidden
     */
    public String remoteStatusBannerTextForTests() {
        return remoteBackupsPane.statusBannerTextForTests();
    }

    /** Reloads settings fields from the host configuration asynchronously. */
    public void reloadFromHost() {
        if (disposed.get()) {
            return;
        }
        final long generation = loadGeneration.incrementAndGet();
        actions.loadConfig(config -> runOnEdt(() -> {
            if (disposed.get() || loadGeneration.get() != generation || config == null) {
                return;
            }
            settingsPane.applyLoadedConfig(config);
            remoteBackupsPane.maybeAutoLoad(isRemoteBackupsTabSelected());
        }));
    }

    /** Re-renders the right-hand Recent Sync Activity list from the history ring buffer. */
    public void refreshActivityList() {
        activityPane.refresh(history.snapshot(), activePalette);
    }

    private void buildLayout() {
        rootPanel = new JPanel(new GridBagLayout());
        rootPanel.setBackground(activePalette.leftBackground());

        verticalDivider = new JPanel();
        verticalDivider.setBackground(activePalette.border());
        verticalDivider.setPreferredSize(new Dimension(1, 1));
        verticalDivider.setMinimumSize(new Dimension(1, 1));
        rightColumnPanel = buildRightColumn();

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;

        gbc.gridx = 0;
        gbc.weightx = 0.55;
        rootPanel.add(settingsPane.panel(), gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.0;
        rootPanel.add(verticalDivider, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.45;
        rootPanel.add(rightColumnPanel, gbc);

        dialog.setContentPane(rootPanel);
        dialog.pack();
        dialog.setLocationByPlatform(true);
    }

    private void installCloseGuard() {
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                attemptClose();
            }
        });
        if (dialog.getRootPane() != null) {
            dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
            dialog.getRootPane().getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
                private static final long serialVersionUID = 1L;

                @Override
                public void actionPerformed(final ActionEvent event) {
                    attemptClose();
                }
            });
        }
    }

    private void attemptClose() {
        if (disposed.get() || !dialog.isDisplayable() || settingsPane.isSaveInFlight()) {
            return;
        }
        if (!closingPromptOpen.compareAndSet(false, true)) {
            return;
        }
        try {
            if (!settingsPane.isDirty()) {
                settingsPane.cancelConnectionTest(false);
                dialog.setVisible(false);
                return;
            }
            final UnsavedDecision decision = promptUnsavedChanges();
            switch (decision) {
                case SAVE_AND_CLOSE ->
                    settingsPane.saveSettingsAndThen(() -> {
                        if (!disposed.get()) {
                            settingsPane.cancelConnectionTest(false);
                            dialog.setVisible(false);
                        }
                    });
                case DISCARD -> {
                    settingsPane.cancelConnectionTest(false);
                    settingsPane.discardChanges();
                    dialog.setVisible(false);
                }
                case KEEP_EDITING -> {
                    // Keep the dialog open with unsaved edits intact.
                }
            }
        } finally {
            closingPromptOpen.set(false);
        }
    }

    private UnsavedDecision promptUnsavedChanges() {
        final String title = localization.text("window.unsaved.confirm.title", "Unsaved Changes");
        final String message = localization.text(
                "window.unsaved.confirm.message", "You have unsaved changes. Save them before closing?");
        final String saveAndClose = localization.text("window.unsaved.confirm.save-and-close", "Save and Close");
        final String discard = localization.text("window.unsaved.confirm.discard", "Discard Changes");
        final String keepEditing = localization.text("window.unsaved.confirm.keep-editing", "Keep Editing");
        final UnsavedPrompter prompter = unsavedPrompter;
        if (prompter != null) {
            final UnsavedDecision decision =
                    prompter.prompt(dialog, title, message, saveAndClose, discard, keepEditing);
            return decision != null ? decision : UnsavedDecision.KEEP_EDITING;
        }
        final Object[] options = {saveAndClose, discard, keepEditing};
        final int choice = JOptionPane.showOptionDialog(
                dialog,
                message,
                title,
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                keepEditing);
        return switch (choice) {
            case OPTION_SAVE_AND_CLOSE -> UnsavedDecision.SAVE_AND_CLOSE;
            case OPTION_DISCARD -> UnsavedDecision.DISCARD;
            default -> UnsavedDecision.KEEP_EDITING;
        };
    }

    private JPanel buildRightColumn() {
        final JPanel right = new JPanel(new BorderLayout(0, 0));
        right.setBackground(activePalette.rightBackground());
        right.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
        right.setMinimumSize(new Dimension(360, 400));
        right.setPreferredSize(new Dimension(400, 520));

        rightTabs = new JTabbedPane(SwingConstants.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
        rightTabs.setName("webdav.rightTabs");
        rightTabs.setBackground(activePalette.rightBackground());
        rightTabs.setForeground(activePalette.textPrimary());
        rightTabs.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        rightTabs.setUI(WebDavBackupTheme.createTabbedPaneUi(() -> activePalette));
        rightTabs.addTab(localization.text("window.section.activity", "Recent Sync Activity"), activityPane.panel());
        rightTabs.addTab(
                localization.text("window.section.remote-backups", "Remote Backups"), remoteBackupsPane.panel());
        rightTabs.addChangeListener(ignored -> remoteBackupsPane.maybeAutoLoad(isRemoteBackupsTabSelected()));

        right.add(rightTabs, BorderLayout.CENTER);
        return right;
    }

    private boolean isRemoteBackupsTabSelected() {
        return rightTabs != null && rightTabs.getSelectedComponent() == remoteBackupsPane.panel();
    }

    private void runOnEdt(final Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            uiScheduler.runOnUiThread(action);
        }
    }

    private void scheduleHistoryRefresh() {
        if (disposed.get()) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            refreshActivityList();
        } else {
            uiScheduler.runOnUiThread(() -> {
                if (!disposed.get()) {
                    refreshActivityList();
                }
            });
        }
    }
}
