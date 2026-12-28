package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent;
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
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.URI;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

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

    private static final DateTimeFormatter EVENT_TIME =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private static final DateTimeFormatter REMOTE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private static final String REMOTE_CARD_LIST = "list";
    private static final String REMOTE_CARD_EMPTY = "empty";

    private enum BannerKind {
        NONE,
        INFO,
        SUCCESS,
        ERROR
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

    private final PluginLocalization localization;
    private final WebDavSyncHistory history;
    private final HostActions actions;
    private final UiScheduler uiScheduler;
    private final JDialog dialog;
    private final Registration historyRegistration;
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final List<JPanel> leftSurfacePanels = new ArrayList<>();
    private final List<JPanel> rightSurfacePanels = new ArrayList<>();
    private final List<JSeparator> horizontalDividers = new ArrayList<>();
    private final List<JLabel> primaryLabels = new ArrayList<>();
    private final List<JLabel> mutedLabels = new ArrayList<>();
    private JPanel verticalDivider;
    private JTabbedPane rightTabs;
    private JPanel remoteBackupsTabPanel;
    private JScrollPane activityScrollPane;
    private JScrollPane remoteBackupsScrollPane;
    private ThemePalette activePalette = paletteFor(TurboismThemeTokens.currentColorMode());
    private BannerKind activeBannerKind = BannerKind.NONE;
    private BannerKind activeRemoteBannerKind = BannerKind.NONE;
    private final AtomicLong loadGeneration = new AtomicLong();

    // Settings controls
    private final JCheckBox enableSyncCheck = new JCheckBox();
    private final JTextField serverUrlField = new JTextField();
    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JLabel passwordHintLabel = new JLabel();
    private final JButton clearPasswordButton = new JButton();
    private final JTextField remotePathField = new JTextField();
    private final JCheckBox verifyTlsCheck = new JCheckBox();
    private final JComboBox<WebDavConfig.RemoteTrigger> triggerCombo =
            new JComboBox<>(WebDavConfig.RemoteTrigger.values());
    private final JTextField timeoutField = new JTextField();
    private final JButton testConnectionButton = new JButton();
    private final JProgressBar testSpinner = new JProgressBar();
    private final JLabel statusIcon = new JLabel();
    private final JTextArea statusBannerText = new JTextArea();
    private final JPanel statusBanner = createBannerPanel(statusIcon, statusBannerText);
    private final JButton saveSettingsButton = new JButton();

    // Activity controls
    private final JLabel eventCountLabel = new JLabel();
    private final JButton retryFailedButton = new JButton();
    private final JPanel activityListPanel = new JPanel();

    // Remote backups controls
    private final JLabel remoteCountLabel = new JLabel();
    private final JButton refreshRemoteButton = new JButton();
    private final JProgressBar remoteSpinner = new JProgressBar();
    private final JTextField remoteFilterField = new JTextField();
    private final DefaultListModel<RemoteBackupEntry> remoteListModel = new DefaultListModel<>();
    private final JList<RemoteBackupEntry> remoteBackupsList = new JList<>(remoteListModel);
    private final JLabel remoteEmptyLabel = new JLabel();
    private final CardLayout remoteContentCards = new CardLayout();
    private final JPanel remoteContentPanel = new JPanel(remoteContentCards);
    private final JLabel remoteStatusIcon = new JLabel();
    private final JTextArea remoteStatusBannerText = new JTextArea();
    private final JPanel remoteStatusBanner = createBannerPanel(remoteStatusIcon, remoteStatusBannerText);
    private final JButton restoreCopyButton = new JButton();
    private final JButton openRestoredFolderButton = new JButton();
    private List<RemoteBackupEntry> allRemoteBackups = List.of();
    private boolean remoteBackupsLoaded;
    private boolean remoteAutoLoadAttempted;
    private boolean remoteRefreshInFlight;
    private boolean restoreInFlight;

    // Password editing state (stored password is kept only in memory for untouched probes)
    private String loadedPassword = "";
    private boolean hasStoredPassword;
    private boolean passwordModified;
    private boolean passwordCleared;
    private boolean updatingForm;
    private boolean saveInFlight;
    private boolean testInFlight;
    private WebDavConfig lastLoadedConfig;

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
        configureComponents();
        buildLayout();
        applyTheme();
        this.historyRegistration = history.addListener(this::scheduleHistoryRefresh);
        refreshActivityList();
    }

    /** Brings the dialog to the foreground and refreshes its state. */
    public void showAndFront() {
        if (disposed.get()) {
            return;
        }
        applyTheme();
        reloadFromHost();
        refreshActivityList();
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

        for (JPanel panel : leftSurfacePanels) {
            panel.setBackground(palette.leftBackground());
        }
        for (JPanel panel : rightSurfacePanels) {
            panel.setBackground(palette.rightBackground());
        }
        if (verticalDivider != null) {
            verticalDivider.setBackground(palette.border());
        }
        for (JSeparator divider : horizontalDividers) {
            divider.setForeground(palette.border());
            divider.setBackground(palette.border());
        }
        for (JLabel label : primaryLabels) {
            label.setForeground(palette.textPrimary());
        }
        for (JLabel label : mutedLabels) {
            label.setForeground(palette.textMuted());
        }

        styleCheckBox(enableSyncCheck, palette);
        styleTextField(serverUrlField, palette);
        styleTextField(usernameField, palette);
        styleTextField(passwordField, palette);
        styleSecondaryButton(clearPasswordButton, palette);
        passwordHintLabel.setForeground(palette.textMuted());
        styleTextField(remotePathField, palette);
        styleCheckBox(verifyTlsCheck, palette);
        triggerCombo.setBackground(palette.inputBackground());
        triggerCombo.setForeground(palette.textPrimary());
        styleTextField(timeoutField, palette);
        styleSecondaryButton(testConnectionButton, palette);
        statusBannerText.setForeground(palette.textPrimary());
        stylePrimaryButton(saveSettingsButton, palette);
        eventCountLabel.setForeground(palette.textMuted());
        styleSecondaryButton(retryFailedButton, palette);
        activityListPanel.setBackground(palette.rightBackground());
        if (activityScrollPane != null) {
            activityScrollPane.setBackground(palette.rightBackground());
            activityScrollPane.getViewport().setBackground(palette.rightBackground());
        }
        if (rightTabs != null) {
            rightTabs.setBackground(palette.rightBackground());
            rightTabs.setForeground(palette.textPrimary());
        }
        remoteCountLabel.setForeground(palette.textMuted());
        styleSecondaryButton(refreshRemoteButton, palette);
        styleTextField(remoteFilterField, palette);
        remoteBackupsList.setBackground(palette.rightBackground());
        remoteBackupsList.setForeground(palette.textPrimary());
        remoteBackupsList.setSelectionBackground(palette.secondaryButtonBackground());
        remoteBackupsList.setSelectionForeground(palette.textPrimary());
        remoteEmptyLabel.setForeground(palette.textMuted());
        remoteContentPanel.setBackground(palette.rightBackground());
        if (remoteBackupsScrollPane != null) {
            remoteBackupsScrollPane.setBackground(palette.rightBackground());
            remoteBackupsScrollPane.getViewport().setBackground(palette.rightBackground());
        }
        remoteStatusBannerText.setForeground(palette.textPrimary());
        stylePrimaryButton(restoreCopyButton, palette);
        restoreCopyButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        styleSecondaryButton(openRestoredFolderButton, palette);
        openRestoredFolderButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(5, 10, 5, 10)));

        if (activeBannerKind != BannerKind.NONE) {
            applyBannerStyle(statusBanner, statusIcon, statusBannerText, activeBannerKind, palette);
        }
        if (activeRemoteBannerKind != BannerKind.NONE) {
            applyBannerStyle(
                    remoteStatusBanner, remoteStatusIcon, remoteStatusBannerText, activeRemoteBannerKind, palette);
        }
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
        historyRegistration.close();
        dialog.setVisible(false);
        dialog.dispose();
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
        return statusBanner.isVisible() ? statusBannerText.getText() : "";
    }

    /**
     * Exposes remote-backups in-place banner visibility/text for verification in tests.
     *
     * @return visible remote banner text, or an empty string when hidden
     */
    public String remoteStatusBannerTextForTests() {
        return remoteStatusBanner.isVisible() ? remoteStatusBannerText.getText() : "";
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
            applyLoadedConfig(config);
        }));
    }

    private void applyLoadedConfig(final WebDavConfig config) {
        lastLoadedConfig = config;
        updatingForm = true;
        try {
            enableSyncCheck.setSelected(config.enabled());
            serverUrlField.setText(config.url().toString());
            usernameField.setText(config.username() == null ? "" : config.username());
            loadedPassword = config.password() == null ? "" : config.password();
            hasStoredPassword = !loadedPassword.isEmpty();
            passwordModified = false;
            passwordCleared = false;
            passwordField.setText("");
            updatePasswordHint();
            remotePathField.setText(config.remotePath());
            verifyTlsCheck.setSelected(config.verifyTls());
            triggerCombo.setSelectedItem(config.remoteTrigger());
            timeoutField.setText(Integer.toString(config.timeoutSeconds()));
        } finally {
            updatingForm = false;
        }
        maybeAutoLoadRemoteBackups();
    }

    private void configureComponents() {
        dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        dialog.setMinimumSize(new Dimension(860, 480));
        dialog.setPreferredSize(new Dimension(920, 520));
        dialog.setResizable(true);

        enableSyncCheck.setName("webdav.enableSync");
        enableSyncCheck.setText(localization.text("settings.enabled", "Enable sync"));
        styleCheckBox(enableSyncCheck, activePalette);
        enableSyncCheck.addItemListener(ignored -> onUserFormEdit());

        serverUrlField.setName("webdav.serverUrl");
        styleTextField(serverUrlField, activePalette);
        attachFormEditListener(serverUrlField);

        usernameField.setName("webdav.username");
        styleTextField(usernameField, activePalette);
        attachFormEditListener(usernameField);

        passwordField.setName("webdav.password");
        passwordField.setEchoChar('\u2022');
        styleTextField(passwordField, activePalette);
        passwordField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                onPasswordEdited();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                onPasswordEdited();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                onPasswordEdited();
            }
        });

        clearPasswordButton.setName("webdav.clearPassword");
        clearPasswordButton.setText(localization.text("window.button.clear", "Clear"));
        styleSecondaryButton(clearPasswordButton, activePalette);
        clearPasswordButton.addActionListener(ignored -> onClearPassword());

        passwordHintLabel.setName("webdav.passwordHint");
        passwordHintLabel.setForeground(activePalette.textMuted());
        passwordHintLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        updatePasswordHint();

        remotePathField.setName("webdav.remotePath");
        styleTextField(remotePathField, activePalette);
        attachFormEditListener(remotePathField);

        verifyTlsCheck.setName("webdav.verifyTls");
        verifyTlsCheck.setText(localization.text("settings.verify-tls", "Verify TLS certificate"));
        styleCheckBox(verifyTlsCheck, activePalette);
        verifyTlsCheck.addItemListener(ignored -> onUserFormEdit());

        triggerCombo.setName("webdav.remoteTrigger");
        triggerCombo.setBackground(activePalette.inputBackground());
        triggerCombo.setForeground(activePalette.textPrimary());
        triggerCombo.addItemListener(ignored -> onUserFormEdit());
        triggerCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof WebDavConfig.RemoteTrigger trigger) {
                    setText(triggerLabel(trigger));
                }
                setBackground(isSelected ? activePalette.secondaryButtonBackground() : activePalette.inputBackground());
                setForeground(activePalette.textPrimary());
                return this;
            }
        });

        timeoutField.setName("webdav.timeoutSeconds");
        timeoutField.setHorizontalAlignment(SwingConstants.RIGHT);
        timeoutField.setColumns(5);
        styleTextField(timeoutField, activePalette);
        attachFormEditListener(timeoutField);

        testConnectionButton.setName("webdav.testConnection");
        testConnectionButton.setText(localization.text("window.button.test-connection", "Test connection"));
        styleSecondaryButton(testConnectionButton, activePalette);
        testConnectionButton.addActionListener(ignored -> onTestConnection());

        testSpinner.setName("webdav.testSpinner");
        testSpinner.setIndeterminate(true);
        testSpinner.setPreferredSize(new Dimension(96, 14));
        testSpinner.setMaximumSize(new Dimension(96, 14));
        testSpinner.setVisible(false);

        configureBannerComponents(statusBanner, "webdav.statusBanner", statusIcon, statusBannerText);
        statusBannerText.setName("webdav.statusBannerText");

        saveSettingsButton.setName("webdav.saveSettings");
        saveSettingsButton.setText(localization.text("window.button.save-settings", "Save Settings"));
        stylePrimaryButton(saveSettingsButton, activePalette);
        saveSettingsButton.addActionListener(ignored -> onSaveSettings());

        eventCountLabel.setForeground(activePalette.textMuted());
        eventCountLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        retryFailedButton.setName("webdav.retryFailed");
        retryFailedButton.setText(localization.text("window.button.retry-failed", "Retry Failed"));
        styleSecondaryButton(retryFailedButton, activePalette);
        retryFailedButton.addActionListener(ignored -> actions.retryAllFailed());

        activityListPanel.setName("webdav.activityList");
        activityListPanel.setLayout(new BoxLayout(activityListPanel, BoxLayout.Y_AXIS));
        activityListPanel.setBackground(activePalette.rightBackground());
        activityListPanel.setOpaque(true);

        remoteCountLabel.setName("webdav.remoteBackups.count");
        remoteCountLabel.setForeground(activePalette.textMuted());
        remoteCountLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        remoteCountLabel.setText(localization.text("window.remote.not-loaded", "Click Refresh to load remote backups"));

        refreshRemoteButton.setName("webdav.remoteBackups.refresh");
        refreshRemoteButton.setText(localization.text("window.button.refresh", "Refresh"));
        styleSecondaryButton(refreshRemoteButton, activePalette);
        refreshRemoteButton.addActionListener(ignored -> onRefreshRemoteBackups());

        remoteSpinner.setName("webdav.remoteBackups.spinner");
        remoteSpinner.setIndeterminate(true);
        remoteSpinner.setPreferredSize(new Dimension(72, 14));
        remoteSpinner.setMaximumSize(new Dimension(72, 14));
        remoteSpinner.setVisible(false);

        remoteFilterField.setName("webdav.remoteBackups.filter");
        remoteFilterField.setToolTipText(localization.text("window.remote.filter-hint", "Filter by filename"));
        styleTextField(remoteFilterField, activePalette);
        remoteFilterField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                applyRemoteFilter();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                applyRemoteFilter();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                applyRemoteFilter();
            }
        });

        remoteBackupsList.setName("webdav.remoteBackups.list");
        remoteBackupsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        remoteBackupsList.setBackground(activePalette.rightBackground());
        remoteBackupsList.setForeground(activePalette.textPrimary());
        remoteBackupsList.setCellRenderer(new RemoteBackupCellRenderer());
        remoteBackupsList.addListSelectionListener(ignored -> updateRestoreButtonState());

        remoteEmptyLabel.setName("webdav.remoteBackups.empty");
        remoteEmptyLabel.setForeground(activePalette.textMuted());
        remoteEmptyLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        remoteEmptyLabel.setBorder(BorderFactory.createEmptyBorder(16, 4, 16, 4));
        remoteEmptyLabel.setVerticalAlignment(SwingConstants.TOP);
        remoteEmptyLabel.setText(localization.text("window.remote.empty-initial", "No remote backups loaded yet."));

        configureBannerComponents(
                remoteStatusBanner, "webdav.remoteBackups.statusBanner", remoteStatusIcon, remoteStatusBannerText);
        remoteStatusBannerText.setName("webdav.remoteBackups.statusBannerText");

        restoreCopyButton.setName("webdav.remoteBackups.restore");
        restoreCopyButton.setText(localization.text("window.button.restore-copy", "Restore as Copy"));
        stylePrimaryButton(restoreCopyButton, activePalette);
        restoreCopyButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        restoreCopyButton.setEnabled(false);
        restoreCopyButton.addActionListener(ignored -> onRestoreSelectedBackup());

        openRestoredFolderButton.setName("webdav.remoteBackups.openRestoredFolder");
        openRestoredFolderButton.setText(
                localization.text("window.button.open-restored-folder", "Open Restored Folder"));
        styleSecondaryButton(openRestoredFolderButton, activePalette);
        openRestoredFolderButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(activePalette.border(), 1),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        openRestoredFolderButton.addActionListener(ignored -> onOpenRestoredDirectory());
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new GridBagLayout());
        registerLeftSurface(root);

        final JPanel leftColumn = buildLeftColumn();
        verticalDivider = new JPanel();
        verticalDivider.setBackground(activePalette.border());
        verticalDivider.setPreferredSize(new Dimension(1, 1));
        verticalDivider.setMinimumSize(new Dimension(1, 1));
        final JPanel rightColumn = buildRightColumn();

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;

        gbc.gridx = 0;
        gbc.weightx = 0.55;
        root.add(leftColumn, gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.0;
        root.add(verticalDivider, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.45;
        root.add(rightColumn, gbc);

        dialog.setContentPane(root);
        dialog.pack();
        dialog.setLocationByPlatform(true);
    }

    private JPanel buildLeftColumn() {
        final JPanel left = new JPanel(new BorderLayout(0, 12));
        registerLeftSurface(left);
        left.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        final JPanel topContent = new JPanel();
        topContent.setLayout(new BoxLayout(topContent, BoxLayout.Y_AXIS));
        registerLeftSurface(topContent);

        // Header
        final JLabel sectionTitle =
                new JLabel(localization.text("window.section.settings", "Connection & Sync Settings"));
        registerPrimaryLabel(sectionTitle);
        sectionTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        sectionTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(sectionTitle);
        topContent.add(Box.createVerticalStrut(6));
        topContent.add(registerHorizontalDivider());
        topContent.add(Box.createVerticalStrut(10));

        // Enable sync checkbox
        enableSyncCheck.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(enableSyncCheck);
        topContent.add(Box.createVerticalStrut(10));

        // Form Grid
        final JPanel form = new JPanel(new GridBagLayout());
        registerLeftSurface(form);
        form.setAlignmentX(Component.LEFT_ALIGNMENT);

        int row = 0;
        addFormRow(form, row++, localization.text("settings.url", "Server URL"), serverUrlField);
        addFormRow(form, row++, localization.text("settings.username", "Username"), usernameField);

        final JPanel passwordRow = new JPanel(new BorderLayout(6, 0));
        registerLeftSurface(passwordRow);
        passwordRow.add(passwordField, BorderLayout.CENTER);
        passwordRow.add(clearPasswordButton, BorderLayout.EAST);
        addFormRow(form, row++, localization.text("settings.password", "Password"), passwordRow);
        addFormRow(form, row++, "", passwordHintLabel);

        addFormRow(form, row++, localization.text("settings.remote-path", "Remote path"), remotePathField);
        addFormRow(form, row++, "", verifyTlsCheck);

        final JPanel triggerAndTimeout = new JPanel(new GridBagLayout());
        registerLeftSurface(triggerAndTimeout);
        final GridBagConstraints tt = new GridBagConstraints();
        tt.gridy = 0;
        tt.fill = GridBagConstraints.HORIZONTAL;
        tt.anchor = GridBagConstraints.WEST;

        tt.gridx = 0;
        tt.weightx = 1.0;
        triggerAndTimeout.add(triggerCombo, tt);

        tt.gridx = 1;
        tt.weightx = 0.0;
        tt.insets = new Insets(0, 10, 0, 6);
        final JLabel timeoutLabel = new JLabel(localization.text("settings.timeout", "Timeout (seconds)"));
        registerMutedLabel(timeoutLabel);
        timeoutLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        triggerAndTimeout.add(timeoutLabel, tt);

        tt.gridx = 2;
        tt.weightx = 0.0;
        tt.insets = new Insets(0, 0, 0, 0);
        timeoutField.setPreferredSize(new Dimension(64, 28));
        triggerAndTimeout.add(timeoutField, tt);

        addFormRow(form, row, localization.text("settings.remote-trigger", "Remote trigger"), triggerAndTimeout);

        topContent.add(form);
        topContent.add(Box.createVerticalStrut(12));

        // Test connection row + inline spinner
        final JPanel testRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        registerLeftSurface(testRow);
        testRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        testRow.add(testConnectionButton);
        testRow.add(Box.createHorizontalStrut(10));
        testRow.add(testSpinner);
        topContent.add(testRow);
        topContent.add(Box.createVerticalStrut(8));

        // Inline status banner
        statusBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(statusBanner);

        // Footer bar with Save Settings button
        final JPanel footer = new JPanel(new BorderLayout(0, 10));
        registerLeftSurface(footer);
        footer.add(registerHorizontalDivider(), BorderLayout.NORTH);
        final JPanel saveRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        registerLeftSurface(saveRow);
        saveRow.add(saveSettingsButton);
        footer.add(saveRow, BorderLayout.CENTER);

        left.add(topContent, BorderLayout.NORTH);
        left.add(footer, BorderLayout.SOUTH);
        return left;
    }

    private JPanel buildRightColumn() {
        final JPanel right = new JPanel(new BorderLayout(0, 0));
        registerRightSurface(right);
        right.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
        right.setMinimumSize(new Dimension(360, 400));
        right.setPreferredSize(new Dimension(400, 520));

        rightTabs = new JTabbedPane(SwingConstants.TOP, JTabbedPane.SCROLL_TAB_LAYOUT);
        rightTabs.setName("webdav.rightTabs");
        rightTabs.setBackground(activePalette.rightBackground());
        rightTabs.setForeground(activePalette.textPrimary());
        rightTabs.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        rightTabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI() {
            @Override
            protected void installDefaults() {
                super.installDefaults();
                tabInsets = new Insets(6, 8, 6, 8);
                selectedTabPadInsets = new Insets(0, 0, 0, 0);
                tabAreaInsets = new Insets(0, 0, 0, 0);
                contentBorderInsets = new Insets(1, 0, 0, 0);
            }

            @Override
            protected void paintTabBackground(
                    final java.awt.Graphics g,
                    final int tabPlacement,
                    final int tabIndex,
                    final int x,
                    final int y,
                    final int w,
                    final int h,
                    final boolean isSelected) {
                g.setColor(isSelected ? activePalette.inputBackground() : activePalette.rightBackground());
                g.fillRect(x, y, w, h);
                if (isSelected) {
                    g.setColor(activePalette.primaryButtonBackground());
                    g.fillRect(x, y + h - 2, w, 2);
                }
            }

            @Override
            protected void paintTabBorder(
                    final java.awt.Graphics g,
                    final int tabPlacement,
                    final int tabIndex,
                    final int x,
                    final int y,
                    final int w,
                    final int h,
                    final boolean isSelected) {
                if (isSelected) {
                    g.setColor(activePalette.border());
                    g.drawLine(x, y, x + w - 1, y);
                    g.drawLine(x, y, x, y + h - 1);
                    g.drawLine(x + w - 1, y, x + w - 1, y + h - 1);
                }
            }

            @Override
            protected void paintContentBorder(
                    final java.awt.Graphics g, final int tabPlacement, final int selectedIndex) {
                final int tabAreaHeight = calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
                g.setColor(activePalette.border());
                g.drawLine(0, tabAreaHeight, tabPane.getWidth() - 1, tabAreaHeight);
            }

            @Override
            protected void paintFocusIndicator(
                    final java.awt.Graphics g,
                    final int tabPlacement,
                    final java.awt.Rectangle[] rects,
                    final int tabIndex,
                    final java.awt.Rectangle iconRect,
                    final java.awt.Rectangle textRect,
                    final boolean isSelected) {
                // Keep tab headers clean without Metal dotted focus box.
            }
        });
        rightTabs.addTab(localization.text("window.section.activity", "Recent Sync Activity"), buildActivityTabPanel());
        remoteBackupsTabPanel = buildRemoteBackupsTabPanel();
        rightTabs.addTab(localization.text("window.section.remote-backups", "Remote Backups"), remoteBackupsTabPanel);
        rightTabs.addChangeListener(ignored -> maybeAutoLoadRemoteBackups());

        right.add(rightTabs, BorderLayout.CENTER);
        return right;
    }

    private JPanel buildActivityTabPanel() {
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        registerRightSurface(panel);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 4, 4, 4));

        // Header
        final JPanel header = new JPanel(new BorderLayout(8, 0));
        registerRightSurface(header);

        final JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        registerRightSurface(titleBox);

        final JLabel activityTitle = new JLabel(localization.text("window.section.activity", "Recent Sync Activity"));
        registerPrimaryLabel(activityTitle);
        activityTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        titleBox.add(activityTitle);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(eventCountLabel);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(retryFailedButton, BorderLayout.EAST);

        final JPanel headerWrapper = new JPanel(new BorderLayout(0, 8));
        registerRightSurface(headerWrapper);
        headerWrapper.add(header, BorderLayout.CENTER);
        headerWrapper.add(registerHorizontalDivider(), BorderLayout.SOUTH);

        activityScrollPane = new JScrollPane(
                activityListPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        activityScrollPane.setBorder(BorderFactory.createEmptyBorder());
        activityScrollPane.getViewport().setBackground(activePalette.rightBackground());
        activityScrollPane.setBackground(activePalette.rightBackground());

        panel.add(headerWrapper, BorderLayout.NORTH);
        panel.add(activityScrollPane, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildRemoteBackupsTabPanel() {
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        registerRightSurface(panel);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 4, 4, 4));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        registerRightSurface(header);

        final JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        registerRightSurface(titleBox);

        final JLabel remoteTitle = new JLabel(localization.text("window.section.remote-backups", "Remote Backups"));
        registerPrimaryLabel(remoteTitle);
        remoteTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        titleBox.add(remoteTitle);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(remoteCountLabel);

        final JPanel refreshControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        registerRightSurface(refreshControls);
        refreshControls.add(remoteSpinner);
        refreshControls.add(refreshRemoteButton);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(refreshControls, BorderLayout.EAST);

        final JPanel filterRow = new JPanel(new BorderLayout(6, 0));
        registerRightSurface(filterRow);
        final JLabel filterLabel = new JLabel(localization.text("window.remote.filter-label", "Filter"));
        registerMutedLabel(filterLabel);
        filterLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        filterRow.add(filterLabel, BorderLayout.WEST);
        filterRow.add(remoteFilterField, BorderLayout.CENTER);

        final JPanel northPanel = new JPanel();
        northPanel.setLayout(new BoxLayout(northPanel, BoxLayout.Y_AXIS));
        registerRightSurface(northPanel);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        filterRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        northPanel.add(header);
        northPanel.add(Box.createVerticalStrut(8));
        northPanel.add(filterRow);
        northPanel.add(Box.createVerticalStrut(8));
        northPanel.add(registerHorizontalDivider());

        remoteBackupsScrollPane = new JScrollPane(
                remoteBackupsList,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        remoteBackupsScrollPane.setBorder(BorderFactory.createEmptyBorder());
        remoteBackupsScrollPane.getViewport().setBackground(activePalette.rightBackground());
        remoteBackupsScrollPane.setBackground(activePalette.rightBackground());

        remoteContentPanel.setBackground(activePalette.rightBackground());
        remoteContentPanel.add(remoteBackupsScrollPane, REMOTE_CARD_LIST);
        remoteContentPanel.add(remoteEmptyLabel, REMOTE_CARD_EMPTY);
        remoteContentCards.show(remoteContentPanel, REMOTE_CARD_EMPTY);

        final JPanel footer = new JPanel(new BorderLayout(0, 8));
        registerRightSurface(footer);
        footer.add(registerHorizontalDivider(), BorderLayout.NORTH);
        footer.add(remoteStatusBanner, BorderLayout.CENTER);
        final JPanel restoreRow = new JPanel();
        restoreRow.setLayout(new BoxLayout(restoreRow, BoxLayout.X_AXIS));
        registerRightSurface(restoreRow);
        restoreCopyButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        openRestoredFolderButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        restoreRow.add(restoreCopyButton);
        restoreRow.add(Box.createHorizontalStrut(8));
        restoreRow.add(openRestoredFolderButton);
        restoreRow.add(Box.createHorizontalGlue());
        footer.add(restoreRow, BorderLayout.SOUTH);

        panel.add(northPanel, BorderLayout.NORTH);
        panel.add(remoteContentPanel, BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private void addFormRow(final JPanel form, final int row, final String labelText, final JComponent field) {
        final GridBagConstraints labelGbc = new GridBagConstraints();
        labelGbc.gridx = 0;
        labelGbc.gridy = row;
        labelGbc.weightx = 0.0;
        labelGbc.anchor = GridBagConstraints.WEST;
        labelGbc.insets = new Insets(4, 0, 4, 12);
        final JLabel label = new JLabel(labelText);
        registerMutedLabel(label);
        label.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        label.setPreferredSize(new Dimension(115, 24));
        form.add(label, labelGbc);

        final GridBagConstraints fieldGbc = new GridBagConstraints();
        fieldGbc.gridx = 1;
        fieldGbc.gridy = row;
        fieldGbc.weightx = 1.0;
        fieldGbc.fill = GridBagConstraints.HORIZONTAL;
        fieldGbc.insets = new Insets(4, 0, 4, 0);
        form.add(field, fieldGbc);
    }

    private void attachFormEditListener(final JTextField field) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                onUserFormEdit();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                onUserFormEdit();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                onUserFormEdit();
            }
        });
    }

    private void onUserFormEdit() {
        if (!updatingForm) {
            loadGeneration.incrementAndGet();
        }
    }

    private void onPasswordEdited() {
        if (updatingForm) {
            return;
        }
        loadGeneration.incrementAndGet();
        passwordModified = true;
        final char[] chars = passwordField.getPassword();
        try {
            passwordCleared = chars.length == 0;
        } finally {
            Arrays.fill(chars, '\0');
        }
    }

    private void onClearPassword() {
        loadGeneration.incrementAndGet();
        updatingForm = true;
        try {
            passwordField.setText("");
            passwordCleared = true;
            passwordModified = true;
            loadedPassword = "";
            hasStoredPassword = false;
            updatePasswordHint();
        } finally {
            updatingForm = false;
        }
    }

    /** Shows a hint when a password is stored so the empty field never reads as "no password". */
    private void updatePasswordHint() {
        passwordHintLabel.setText(
                hasStoredPassword
                        ? localization.text(
                                "window.password.stored-hint",
                                "A password is saved. Leave this field empty to keep it, or type a new password to replace it.")
                        : "");
        passwordHintLabel.setVisible(hasStoredPassword);
    }

    private void onSaveSettings() {
        if (saveInFlight || disposed.get()) {
            return;
        }
        final ValidatedForm validated = validateForm(this::showErrorBanner);
        if (validated == null) {
            return;
        }
        final WebDavConfigWriter.PasswordUpdate passwordUpdate;
        final String newPassword;
        if (passwordCleared) {
            passwordUpdate = WebDavConfigWriter.PasswordUpdate.CLEAR;
            newPassword = "";
        } else if (passwordModified) {
            final char[] chars = passwordField.getPassword();
            try {
                if (chars.length == 0) {
                    passwordUpdate = WebDavConfigWriter.PasswordUpdate.CLEAR;
                    newPassword = "";
                } else {
                    passwordUpdate = WebDavConfigWriter.PasswordUpdate.REPLACE;
                    newPassword = new String(chars);
                }
            } finally {
                Arrays.fill(chars, '\0');
            }
        } else {
            passwordUpdate = WebDavConfigWriter.PasswordUpdate.KEEP;
            newPassword = null;
        }

        saveInFlight = true;
        saveSettingsButton.setEnabled(false);
        loadGeneration.incrementAndGet();

        try {
            actions.saveConfig(
                    validated.enabled,
                    validated.url,
                    validated.username,
                    passwordUpdate,
                    newPassword,
                    validated.remotePath,
                    validated.verifyTls,
                    validated.trigger,
                    validated.timeoutSeconds,
                    saved -> runOnEdt(() -> {
                        if (disposed.get()) {
                            return;
                        }
                        saveInFlight = false;
                        saveSettingsButton.setEnabled(true);
                        if (Boolean.TRUE.equals(saved)) {
                            if (passwordUpdate == WebDavConfigWriter.PasswordUpdate.CLEAR) {
                                loadedPassword = "";
                                hasStoredPassword = false;
                            } else if (passwordUpdate == WebDavConfigWriter.PasswordUpdate.REPLACE) {
                                loadedPassword = newPassword;
                                hasStoredPassword = !newPassword.isEmpty();
                            }
                            passwordModified = false;
                            passwordCleared = false;
                            updatingForm = true;
                            try {
                                passwordField.setText("");
                                updatePasswordHint();
                            } finally {
                                updatingForm = false;
                            }
                            showSuccessBanner(localization.text("window.status.saved", "WebDAV settings saved."));
                        } else {
                            showErrorBanner(localization.text(
                                    "window.status.save-failed", "Could not save WebDAV settings. Please try again."));
                        }
                    }));
        } catch (RuntimeException failure) {
            saveInFlight = false;
            saveSettingsButton.setEnabled(true);
            showErrorBanner(localization.text(
                    "window.status.save-failed", "Could not save WebDAV settings. Please try again."));
        }
    }

    private void onTestConnection() {
        if (testInFlight || disposed.get()) {
            return;
        }
        final WebDavConfig candidate = buildCandidateConfig(this::showErrorBanner);
        if (candidate == null) {
            return;
        }

        testInFlight = true;
        testConnectionButton.setEnabled(false);
        testSpinner.setVisible(true);
        showInfoBanner(localization.text("window.status.testing", "Testing connection..."));

        try {
            actions.testConnection(
                    candidate,
                    result -> runOnEdt(() -> {
                        if (disposed.get()) {
                            return;
                        }
                        testInFlight = false;
                        testConnectionButton.setEnabled(true);
                        testSpinner.setVisible(false);
                        if (result != null && result.success()) {
                            showSuccessBanner(result.message());
                        } else {
                            showErrorBanner(
                                    result == null || result.message().isBlank()
                                            ? localization.text(
                                                    "error.generic",
                                                    "Operation failed. Check your WebDAV settings and try again.")
                                            : result.message());
                        }
                    }));
        } catch (RuntimeException failure) {
            testInFlight = false;
            testConnectionButton.setEnabled(true);
            testSpinner.setVisible(false);
            showErrorBanner(
                    localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again."));
        }
    }

    private void maybeAutoLoadRemoteBackups() {
        if (disposed.get()
                || remoteAutoLoadAttempted
                || remoteBackupsLoaded
                || remoteRefreshInFlight
                || !isRemoteBackupsTabSelected()) {
            return;
        }
        final WebDavConfig candidate = buildCandidateConfig(null);
        if (candidate == null) {
            return;
        }
        startRefreshRemoteBackups(candidate);
    }

    private boolean isRemoteBackupsTabSelected() {
        return rightTabs != null
                && remoteBackupsTabPanel != null
                && rightTabs.getSelectedComponent() == remoteBackupsTabPanel;
    }

    private void onRefreshRemoteBackups() {
        if (remoteRefreshInFlight || disposed.get()) {
            return;
        }
        final WebDavConfig candidate = buildCandidateConfig(this::showRemoteErrorBanner);
        if (candidate == null) {
            return;
        }
        startRefreshRemoteBackups(candidate);
    }

    private void startRefreshRemoteBackups(final WebDavConfig candidate) {
        remoteAutoLoadAttempted = true;
        remoteRefreshInFlight = true;
        refreshRemoteButton.setEnabled(false);
        updateRemoteSpinnerVisibility();
        updateRestoreButtonState();
        showRemoteInfoBanner(localization.text("window.status.loading-remote", "Loading remote backups..."));

        try {
            actions.listRemoteBackups(
                    candidate,
                    result -> runOnEdt(() -> {
                        if (disposed.get()) {
                            return;
                        }
                        remoteRefreshInFlight = false;
                        refreshRemoteButton.setEnabled(true);
                        updateRemoteSpinnerVisibility();
                        if (result != null && result.success()) {
                            final List<RemoteBackupEntry> sorted = new ArrayList<>(result.entries());
                            sorted.sort(RemoteBackupEntry.NEWEST_FIRST);
                            allRemoteBackups = List.copyOf(sorted);
                            remoteBackupsLoaded = true;
                            applyRemoteFilter();
                            showRemoteSuccessBanner(
                                    localization.format("window.status.remote-loaded", allRemoteBackups.size()));
                        } else {
                            showRemoteErrorBanner(
                                    result == null || result.message().isBlank()
                                            ? localization.text(
                                                    "error.generic",
                                                    "Operation failed. Check your WebDAV settings and try again.")
                                            : result.message());
                        }
                        updateRestoreButtonState();
                    }));
        } catch (RuntimeException failure) {
            remoteRefreshInFlight = false;
            refreshRemoteButton.setEnabled(true);
            updateRemoteSpinnerVisibility();
            updateRestoreButtonState();
            showRemoteErrorBanner(
                    localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again."));
        }
    }

    private void onRestoreSelectedBackup() {
        if (restoreInFlight || disposed.get()) {
            return;
        }
        final RemoteBackupEntry selected = remoteBackupsList.getSelectedValue();
        if (selected == null) {
            return;
        }
        final WebDavConfig candidate = buildCandidateConfig(this::showRemoteErrorBanner);
        if (candidate == null) {
            return;
        }
        restoreInFlight = true;
        updateRemoteSpinnerVisibility();
        updateRestoreButtonState();
        showRemoteInfoBanner(localization.format("window.status.restoring", selected.fileName()));

        try {
            actions.restoreRemoteBackup(
                    candidate,
                    selected,
                    result -> runOnEdt(() -> {
                        if (disposed.get()) {
                            return;
                        }
                        restoreInFlight = false;
                        updateRemoteSpinnerVisibility();
                        updateRestoreButtonState();
                        if (result != null && result.success()) {
                            showRemoteSuccessBanner(formatRestoreSuccessMessage(result));
                        } else {
                            showRemoteErrorBanner(
                                    result == null || result.message().isBlank()
                                            ? localization.text(
                                                    "error.generic",
                                                    "Operation failed. Check your WebDAV settings and try again.")
                                            : result.message());
                        }
                    }));
        } catch (RuntimeException failure) {
            restoreInFlight = false;
            updateRemoteSpinnerVisibility();
            updateRestoreButtonState();
            showRemoteErrorBanner(
                    localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again."));
        }
    }

    private void onOpenRestoredDirectory() {
        if (disposed.get()) {
            return;
        }
        try {
            final OpenDirectoryResult result = actions.openRestoredDirectory();
            if (result != null && result.success()) {
                if (!result.message().isBlank()) {
                    showRemoteInfoBanner(result.message());
                }
                return;
            }
            if (result != null && !result.message().isBlank()) {
                showRemoteErrorBanner(result.message());
            } else if (result != null && !result.directoryPath().isBlank()) {
                showRemoteErrorBanner(
                        localization.format("window.status.open-restored-dir-unavailable", result.directoryPath()));
            } else {
                showRemoteErrorBanner(localization.text(
                        "window.status.open-restored-dir-unavailable-generic",
                        "Could not open the restored folder in this environment."));
            }
        } catch (RuntimeException failure) {
            showRemoteErrorBanner(localization.text(
                    "window.status.open-restored-dir-unavailable-generic",
                    "Could not open the restored folder in this environment."));
        }
    }

    private String formatRestoreSuccessMessage(final RestoreResult result) {
        if (!result.message().isBlank()) {
            return result.message();
        }
        if (!result.savedDirectory().isBlank()) {
            return localization.format(
                    "window.status.restored-in-dir", result.savedFileName(), result.savedDirectory());
        }
        return localization.format("window.status.restored", result.savedFileName());
    }

    private void applyRemoteFilter() {
        final String query = remoteFilterField.getText() == null
                ? ""
                : remoteFilterField.getText().strip().toLowerCase(Locale.ROOT);
        final RemoteBackupEntry previouslySelected = remoteBackupsList.getSelectedValue();
        remoteListModel.clear();
        int matchingIndex = -1;
        for (RemoteBackupEntry entry : allRemoteBackups) {
            if (query.isEmpty() || entry.fileName().toLowerCase(Locale.ROOT).contains(query)) {
                if (previouslySelected != null && previouslySelected.fileName().equals(entry.fileName())) {
                    matchingIndex = remoteListModel.size();
                }
                remoteListModel.addElement(entry);
            }
        }
        if (matchingIndex >= 0) {
            remoteBackupsList.setSelectedIndex(matchingIndex);
        }
        if (!remoteBackupsLoaded) {
            remoteCountLabel.setText(
                    localization.text("window.remote.not-loaded", "Click Refresh to load remote backups"));
            remoteEmptyLabel.setText(localization.text("window.remote.empty-initial", "No remote backups loaded yet."));
            remoteContentCards.show(remoteContentPanel, REMOTE_CARD_EMPTY);
        } else if (allRemoteBackups.isEmpty()) {
            remoteCountLabel.setText(localization.text("window.remote.empty-count", "No remote backups"));
            remoteEmptyLabel.setText(
                    localization.text("window.remote.empty", "No backup files found in the remote folder."));
            remoteContentCards.show(remoteContentPanel, REMOTE_CARD_EMPTY);
        } else if (remoteListModel.isEmpty()) {
            remoteCountLabel.setText(localization.format("window.remote.count", allRemoteBackups.size()));
            remoteEmptyLabel.setText(
                    localization.text("window.remote.no-matches", "No remote backups match the filter."));
            remoteContentCards.show(remoteContentPanel, REMOTE_CARD_EMPTY);
        } else {
            remoteCountLabel.setText(localization.format("window.remote.count", remoteListModel.size()));
            remoteContentCards.show(remoteContentPanel, REMOTE_CARD_LIST);
        }
        updateRestoreButtonState();
    }

    private void updateRemoteSpinnerVisibility() {
        remoteSpinner.setVisible(remoteRefreshInFlight || restoreInFlight);
    }

    private void updateRestoreButtonState() {
        restoreCopyButton.setEnabled(
                !restoreInFlight && !remoteRefreshInFlight && remoteBackupsList.getSelectedValue() != null);
    }

    private WebDavConfig buildCandidateConfig(final Consumer<String> validationErrorSink) {
        final ValidatedForm validated = validateForm(validationErrorSink);
        if (validated == null) {
            return null;
        }
        final String effectivePassword = resolveEffectivePassword();
        final int retryMax =
                lastLoadedConfig != null ? lastLoadedConfig.retryMax() : WebDavConfigSchema.DEFAULT_RETRY_MAX;
        final long retryDelay = lastLoadedConfig != null
                ? lastLoadedConfig.retryBaseDelayMs()
                : WebDavConfigSchema.DEFAULT_RETRY_BASE_DELAY_MS;
        return new WebDavConfig(
                validated.enabled,
                URI.create(validated.url),
                validated.username,
                effectivePassword,
                validated.remotePath,
                validated.verifyTls,
                retryMax,
                retryDelay,
                validated.timeoutSeconds,
                validated.trigger);
    }

    private void runOnEdt(final Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            uiScheduler.runOnUiThread(action);
        }
    }

    private String resolveEffectivePassword() {
        if (passwordCleared) {
            return "";
        }
        if (!passwordModified) {
            return loadedPassword;
        }
        final char[] chars = passwordField.getPassword();
        try {
            return new String(chars);
        } finally {
            Arrays.fill(chars, '\0');
        }
    }

    private ValidatedForm validateForm(final Consumer<String> errorSink) {
        final String url =
                serverUrlField.getText() == null ? "" : serverUrlField.getText().strip();
        if (!WebDavConfigWriter.isSupportedUrl(url)) {
            if (errorSink != null) {
                errorSink.accept(
                        localization.text("settings.invalid.url", "Enter an HTTP(S) URL without embedded credentials"));
            }
            return null;
        }
        final String remotePath = remotePathField.getText() == null
                ? ""
                : remotePathField.getText().strip();
        if (!WebDavConfigWriter.isSupportedRemotePath(remotePath)) {
            if (errorSink != null) {
                errorSink.accept(localization.text(
                        "settings.invalid.remote-path", "Keep every remote path segment inside the collection root"));
            }
            return null;
        }
        final Integer timeout = WebDavConfigWriter.parseBoundedIntOrNull(timeoutField.getText(), 1, 300);
        if (timeout == null) {
            if (errorSink != null) {
                errorSink.accept(localization.text(
                        "settings.invalid.timeout", "Enter a whole number of seconds between 1 and 300"));
            }
            return null;
        }
        final String username =
                usernameField.getText() == null ? "" : usernameField.getText().strip();
        final WebDavConfig.RemoteTrigger trigger =
                triggerCombo.getSelectedItem() instanceof WebDavConfig.RemoteTrigger t
                        ? t
                        : WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        return new ValidatedForm(
                enableSyncCheck.isSelected(),
                url,
                username,
                WebDavConfig.normalizePath(remotePath),
                verifyTlsCheck.isSelected(),
                trigger,
                timeout);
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

    /** Re-renders the right-hand Recent Sync Activity list from the history ring buffer. */
    public void refreshActivityList() {
        final List<WebDavSyncEvent> events = history.snapshot();
        final boolean hasFailed =
                events.stream().anyMatch(e -> e.status() == WebDavSyncEvent.Status.FAILED && e.retryable());
        retryFailedButton.setEnabled(hasFailed);
        eventCountLabel.setText(
                events.isEmpty()
                        ? localization.text("window.activity.empty-count", "No recent events")
                        : localization.format("window.activity.count", events.size()));

        activityListPanel.removeAll();
        final ThemePalette palette = activePalette;
        if (events.isEmpty()) {
            final JLabel empty =
                    new JLabel(localization.text("window.activity.empty", "No sync activity recorded yet."));
            empty.setForeground(palette.textMuted());
            empty.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            empty.setBorder(BorderFactory.createEmptyBorder(16, 4, 16, 4));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            activityListPanel.add(empty);
        } else {
            for (int i = 0; i < events.size(); i++) {
                if (i > 0) {
                    activityListPanel.add(horizontalDivider(palette));
                }
                activityListPanel.add(buildEventRow(events.get(i), palette));
            }
        }
        activityListPanel.add(Box.createVerticalGlue());
        activityListPanel.revalidate();
        activityListPanel.repaint();
    }

    private JPanel buildEventRow(final WebDavSyncEvent event, final ThemePalette palette) {
        final JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBackground(palette.rightBackground());
        card.setBorder(BorderFactory.createEmptyBorder(10, 2, 10, 2));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JPanel topLine = new JPanel(new BorderLayout(8, 0));
        topLine.setBackground(palette.rightBackground());

        final JLabel nameLabel = new JLabel(event.fileName());
        nameLabel.setForeground(palette.textPrimary());
        nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        final JLabel timeLabel = new JLabel(EVENT_TIME.format(event.timestamp()));
        timeLabel.setForeground(palette.textMuted());
        timeLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        topLine.add(nameLabel, BorderLayout.CENTER);
        topLine.add(timeLabel, BorderLayout.EAST);
        card.add(topLine, BorderLayout.NORTH);

        if (event.status() == WebDavSyncEvent.Status.SUCCESS) {
            final String detailText = event.sizeBytes() > 0
                    ? localization.format("window.activity.uploaded-size", formatSize(event.sizeBytes()))
                    : localization.text("window.activity.uploaded", "Uploaded");
            final JLabel okLabel = new JLabel(detailText);
            okLabel.setForeground(palette.textMuted());
            okLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            card.add(okLabel, BorderLayout.CENTER);
        } else {
            final JPanel bottomLine = new JPanel(new BorderLayout(8, 0));
            bottomLine.setBackground(palette.rightBackground());

            final JTextArea errorText = new JTextArea(event.detail());
            errorText.setEditable(false);
            errorText.setFocusable(false);
            errorText.setLineWrap(true);
            errorText.setWrapStyleWord(true);
            errorText.setOpaque(false);
            errorText.setForeground(palette.errorForeground());
            errorText.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            errorText.setBorder(BorderFactory.createEmptyBorder());
            errorText.setSize(new Dimension(210, Short.MAX_VALUE));
            final Dimension wrappedSize = errorText.getPreferredSize();
            errorText.setPreferredSize(new Dimension(210, wrappedSize.height));
            bottomLine.add(errorText, BorderLayout.CENTER);

            if (event.retryable()) {
                final JButton retryButton = new JButton(localization.text("window.button.retry", "Retry"));
                retryButton.setName("webdav.retry." + event.id());
                styleSecondaryButton(retryButton, palette);
                retryButton.addActionListener(ignored -> actions.retryEvent(event.id()));
                final JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
                btnWrap.setBackground(palette.rightBackground());
                btnWrap.add(retryButton);
                bottomLine.add(btnWrap, BorderLayout.EAST);
            }
            card.add(bottomLine, BorderLayout.CENTER);
        }

        final int maxHeight = card.getPreferredSize().height + 8;
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, maxHeight));
        return card;
    }

    private void showErrorBanner(final String message) {
        showBanner(BannerKind.ERROR, message);
    }

    private void showSuccessBanner(final String message) {
        showBanner(BannerKind.SUCCESS, message);
    }

    private void showInfoBanner(final String message) {
        showBanner(BannerKind.INFO, message);
    }

    private void showBanner(final BannerKind kind, final String message) {
        activeBannerKind = kind;
        applyBannerStyle(statusBanner, statusIcon, statusBannerText, kind, activePalette);
        updateBannerText(statusBanner, statusBannerText, message);
    }

    private void showRemoteErrorBanner(final String message) {
        showRemoteBanner(BannerKind.ERROR, message);
    }

    private void showRemoteSuccessBanner(final String message) {
        showRemoteBanner(BannerKind.SUCCESS, message);
    }

    private void showRemoteInfoBanner(final String message) {
        showRemoteBanner(BannerKind.INFO, message);
    }

    private void showRemoteBanner(final BannerKind kind, final String message) {
        activeRemoteBannerKind = kind;
        applyBannerStyle(remoteStatusBanner, remoteStatusIcon, remoteStatusBannerText, kind, activePalette);
        updateBannerText(remoteStatusBanner, remoteStatusBannerText, message);
    }

    private static void updateBannerText(final JPanel banner, final JTextArea text, final String message) {
        text.setText(message);
        banner.setVisible(true);
        banner.revalidate();
        banner.repaint();
        if (banner.getParent() != null) {
            banner.getParent().revalidate();
            banner.getParent().repaint();
        }
    }

    private void configureBannerComponents(
            final JPanel banner, final String name, final JLabel icon, final JTextArea text) {
        banner.setName(name);
        banner.setOpaque(true);
        banner.setVisible(false);

        icon.setVerticalAlignment(SwingConstants.TOP);
        icon.setFont(icon.getFont().deriveFont(Font.BOLD, 13f));

        text.setEditable(false);
        text.setFocusable(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setOpaque(false);
        text.setForeground(activePalette.textPrimary());
        text.setBorder(BorderFactory.createEmptyBorder());
        text.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    private static JPanel createBannerPanel(final JLabel icon, final JTextArea text) {
        final JPanel banner = new JPanel(new BorderLayout(8, 0)) {
            @Override
            public Dimension getPreferredSize() {
                final int parentWidth = getParent() != null ? getParent().getWidth() : 0;
                final int width = getWidth() > 0 ? getWidth() : parentWidth;
                if (width > 40) {
                    final Insets insets = getInsets();
                    final int iconWidth = icon.getPreferredSize().width;
                    final int textWidth = Math.max(120, width - insets.left - insets.right - iconWidth - 8);
                    text.setSize(new Dimension(textWidth, Short.MAX_VALUE));
                }
                return super.getPreferredSize();
            }

            @Override
            public Dimension getMaximumSize() {
                final Dimension pref = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, pref.height);
            }
        };
        banner.setOpaque(true);
        banner.setVisible(false);
        banner.add(icon, BorderLayout.WEST);
        banner.add(text, BorderLayout.CENTER);
        return banner;
    }

    private static void applyBannerStyle(
            final JPanel banner,
            final JLabel icon,
            final JTextArea text,
            final BannerKind kind,
            final ThemePalette palette) {
        final TurboismThemeTokens.BannerColors colors;
        final String iconText;
        switch (kind) {
            case ERROR -> {
                colors = palette.errorBanner();
                iconText = "!";
            }
            case SUCCESS -> {
                colors = palette.successBanner();
                iconText = "\u2713";
            }
            case INFO -> {
                colors = palette.infoBanner();
                iconText = "\u2026";
            }
            default -> {
                return;
            }
        }
        banner.setBackground(colors.background());
        banner.setBorder(bannerBorder(colors.border()));
        icon.setText(iconText);
        icon.setForeground(colors.foreground());
        text.setForeground(colors.foreground());
    }

    private void registerLeftSurface(final JPanel panel) {
        panel.setBackground(activePalette.leftBackground());
        leftSurfacePanels.add(panel);
    }

    private void registerRightSurface(final JPanel panel) {
        panel.setBackground(activePalette.rightBackground());
        rightSurfacePanels.add(panel);
    }

    private void registerPrimaryLabel(final JLabel label) {
        label.setForeground(activePalette.textPrimary());
        primaryLabels.add(label);
    }

    private void registerMutedLabel(final JLabel label) {
        label.setForeground(activePalette.textMuted());
        mutedLabels.add(label);
    }

    private JSeparator registerHorizontalDivider() {
        final JSeparator separator = horizontalDivider(activePalette);
        horizontalDividers.add(separator);
        return separator;
    }

    private String triggerLabel(final WebDavConfig.RemoteTrigger trigger) {
        return switch (trigger) {
            case SAVE_TRIGGERED -> localization.text("settings.remote-trigger.save-triggered", "On local save");
            case AUTO_BACKUP_SYNC ->
                localization.text("settings.remote-trigger.auto-backup-sync", "Follow auto-backup");
        };
    }

    private static String formatSize(final long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    private static Border bannerBorder(final Color borderColor) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1), BorderFactory.createEmptyBorder(8, 10, 8, 10));
    }

    private static JSeparator horizontalDivider(final ThemePalette palette) {
        final JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
        separator.setForeground(palette.border());
        separator.setBackground(palette.border());
        separator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return separator;
    }

    private static void styleTextField(final JTextField field, final ThemePalette palette) {
        field.setBackground(palette.inputBackground());
        field.setForeground(palette.textPrimary());
        field.setCaretColor(palette.textPrimary());
        field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        field.setPreferredSize(new Dimension(240, 28));
    }

    private static void styleCheckBox(final JCheckBox box, final ThemePalette palette) {
        box.setBackground(palette.leftBackground());
        box.setForeground(palette.textPrimary());
        box.setOpaque(false);
        box.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    private static void styleSecondaryButton(final JButton button, final ThemePalette palette) {
        button.setBackground(palette.secondaryButtonBackground());
        button.setForeground(palette.secondaryButtonForeground());
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(4, 12, 4, 12)));
    }

    private static void stylePrimaryButton(final JButton button, final ThemePalette palette) {
        button.setBackground(palette.primaryButtonBackground());
        button.setForeground(palette.primaryButtonForeground());
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        button.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
    }

    private final class RemoteBackupCellRenderer extends JPanel
            implements javax.swing.ListCellRenderer<RemoteBackupEntry> {

        private final JLabel nameLabel = new JLabel();
        private final JLabel metaLabel = new JLabel();

        RemoteBackupCellRenderer() {
            super(new BorderLayout(0, 3));
            setOpaque(true);
            setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 6));
            nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
            metaLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            add(nameLabel, BorderLayout.NORTH);
            add(metaLabel, BorderLayout.SOUTH);
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends RemoteBackupEntry> list,
                final RemoteBackupEntry value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final ThemePalette palette = activePalette;
            setBackground(isSelected ? palette.secondaryButtonBackground() : palette.rightBackground());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, palette.border()),
                    BorderFactory.createEmptyBorder(8, 6, 8, 6)));
            nameLabel.setForeground(palette.textPrimary());
            metaLabel.setForeground(palette.textMuted());
            if (value != null) {
                nameLabel.setText(value.fileName());
                final String sizeText = value.sizeBytes() >= 0L ? formatSize(value.sizeBytes()) : "\u2014";
                final String timeText = value.lastModified()
                        .map(REMOTE_TIME::format)
                        .orElseGet(() -> localization.text("window.remote.unknown-time", "Unknown time"));
                metaLabel.setText(sizeText + "  \u00b7  " + timeText);
            } else {
                nameLabel.setText("");
                metaLabel.setText("");
            }
            return this;
        }
    }

    private record ValidatedForm(
            boolean enabled,
            String url,
            String username,
            String remotePath,
            boolean verifyTls,
            WebDavConfig.RemoteTrigger trigger,
            int timeoutSeconds) {}
}
