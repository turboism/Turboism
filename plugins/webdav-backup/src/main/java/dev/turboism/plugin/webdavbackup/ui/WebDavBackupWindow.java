package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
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
import javax.swing.JTextArea;
import javax.swing.JTextField;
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

    /** Result of an inline connection probe. */
    public record ProbeResult(boolean success, String message) {
        public ProbeResult {
            message = message == null ? "" : message;
        }
    }

    /** Host operations invoked by {@link WebDavBackupWindow}. */
    public interface HostActions {
        /** Loads the current persisted WebDAV configuration asynchronously. */
        void loadConfig(Consumer<WebDavConfig> onLoaded);

        /** Persists updated WebDAV configuration values asynchronously and delivers whether saving succeeded. */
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

        /** Tests connectivity against the given candidate configuration and delivers the result asynchronously. */
        void testConnection(WebDavConfig candidate, Consumer<ProbeResult> onResult);

        /** Retries uploading the failed sync event identified by {@code eventId}. */
        void retryEvent(long eventId);

        /** Retries all currently failed sync events. */
        void retryAllFailed();
    }

    private static final DateTimeFormatter EVENT_TIME =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    // Dark Cubism Editor palette aligned with the approved design mockup.
    private static final Color BG_LEFT = new Color(0x20, 0x20, 0x20);
    private static final Color BG_RIGHT = new Color(0x1B, 0x1B, 0x1C);
    private static final Color BG_INPUT = new Color(0x1B, 0x1B, 0x1C);
    private static final Color BG_BUTTON = new Color(0x35, 0x35, 0x35);
    private static final Color BG_PRIMARY = new Color(0x45, 0x90, 0xFD);
    private static final Color FG_PRIMARY_BTN = new Color(0x00, 0x1B, 0x3E);
    private static final Color FG_TEXT = new Color(0xE5, 0xE2, 0xE1);
    private static final Color FG_MUTED = new Color(0xC1, 0xC6, 0xD5);
    private static final Color BORDER_COLOR = new Color(0x41, 0x47, 0x53);
    private static final Color BANNER_ERROR_BG = new Color(0x3A, 0x1B, 0x1E);
    private static final Color BANNER_ERROR_BORDER = new Color(0x8B, 0x3A, 0x3E);
    private static final Color FG_ERROR = new Color(0xFF, 0xB4, 0xAB);
    private static final Color BANNER_SUCCESS_BG = new Color(0x1A, 0x33, 0x24);
    private static final Color BANNER_SUCCESS_BORDER = new Color(0x2E, 0x6F, 0x40);
    private static final Color FG_SUCCESS = new Color(0xA7, 0xF3, 0xD0);
    private static final Color BANNER_INFO_BG = new Color(0x1F, 0x2A, 0x38);
    private static final Color BANNER_INFO_BORDER = new Color(0x45, 0x90, 0xFD);

    private final PluginLocalization localization;
    private final WebDavSyncHistory history;
    private final HostActions actions;
    private final UiScheduler uiScheduler;
    private final JDialog dialog;
    private final Registration historyRegistration;
    private final AtomicBoolean disposed = new AtomicBoolean();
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
    private final JPanel statusBanner = new JPanel(new BorderLayout(8, 0));
    private final JLabel statusIcon = new JLabel();
    private final JTextArea statusBannerText = new JTextArea();
    private final JButton saveSettingsButton = new JButton();

    // Activity controls
    private final JLabel eventCountLabel = new JLabel();
    private final JButton retryFailedButton = new JButton();
    private final JPanel activityListPanel = new JPanel();

    // Password editing state (stored password is kept only in memory for untouched probes)
    private String loadedPassword = "";
    private boolean hasStoredPassword;
    private boolean passwordModified;
    private boolean passwordCleared;
    private boolean updatingForm;
    private boolean saveInFlight;
    private WebDavConfig lastLoadedConfig;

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
        this.historyRegistration = history.addListener(this::scheduleHistoryRefresh);
        refreshActivityList();
    }

    /** Brings the dialog to the foreground and refreshes its state. */
    public void showAndFront() {
        if (disposed.get()) {
            return;
        }
        reloadFromHost();
        refreshActivityList();
        dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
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

    /** Package-private/test accessor for the underlying Swing dialog. */
    public JDialog dialogForTests() {
        return dialog;
    }

    /** Exposes banner visibility/text for verification in tests. */
    public String statusBannerTextForTests() {
        return statusBanner.isVisible() ? statusBannerText.getText() : "";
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
    }

    private void configureComponents() {
        dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        dialog.setMinimumSize(new Dimension(860, 480));
        dialog.setPreferredSize(new Dimension(920, 520));
        dialog.setResizable(true);

        enableSyncCheck.setName("webdav.enableSync");
        enableSyncCheck.setText(localization.text("settings.enabled", "Enable sync"));
        styleCheckBox(enableSyncCheck);
        enableSyncCheck.addItemListener(ignored -> onUserFormEdit());

        serverUrlField.setName("webdav.serverUrl");
        styleTextField(serverUrlField);
        attachFormEditListener(serverUrlField);

        usernameField.setName("webdav.username");
        styleTextField(usernameField);
        attachFormEditListener(usernameField);

        passwordField.setName("webdav.password");
        passwordField.setEchoChar('\u2022');
        styleTextField(passwordField);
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
        styleSecondaryButton(clearPasswordButton);
        clearPasswordButton.addActionListener(ignored -> onClearPassword());

        passwordHintLabel.setName("webdav.passwordHint");
        passwordHintLabel.setForeground(FG_MUTED);
        passwordHintLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        updatePasswordHint();

        remotePathField.setName("webdav.remotePath");
        styleTextField(remotePathField);
        attachFormEditListener(remotePathField);

        verifyTlsCheck.setName("webdav.verifyTls");
        verifyTlsCheck.setText(localization.text("settings.verify-tls", "Verify TLS certificate"));
        styleCheckBox(verifyTlsCheck);
        verifyTlsCheck.addItemListener(ignored -> onUserFormEdit());

        triggerCombo.setName("webdav.remoteTrigger");
        triggerCombo.setBackground(BG_INPUT);
        triggerCombo.setForeground(FG_TEXT);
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
                setBackground(isSelected ? BG_BUTTON : BG_INPUT);
                setForeground(FG_TEXT);
                return this;
            }
        });

        timeoutField.setName("webdav.timeoutSeconds");
        timeoutField.setHorizontalAlignment(SwingConstants.RIGHT);
        timeoutField.setColumns(5);
        styleTextField(timeoutField);
        attachFormEditListener(timeoutField);

        testConnectionButton.setName("webdav.testConnection");
        testConnectionButton.setText(localization.text("window.button.test-connection", "Test connection"));
        styleSecondaryButton(testConnectionButton);
        testConnectionButton.addActionListener(ignored -> onTestConnection());

        testSpinner.setName("webdav.testSpinner");
        testSpinner.setIndeterminate(true);
        testSpinner.setPreferredSize(new Dimension(96, 14));
        testSpinner.setMaximumSize(new Dimension(96, 14));
        testSpinner.setVisible(false);

        statusBanner.setName("webdav.statusBanner");
        statusBanner.setOpaque(true);
        statusBanner.setVisible(false);

        statusIcon.setVerticalAlignment(SwingConstants.TOP);
        statusIcon.setFont(statusIcon.getFont().deriveFont(Font.BOLD, 13f));

        statusBannerText.setEditable(false);
        statusBannerText.setFocusable(false);
        statusBannerText.setLineWrap(true);
        statusBannerText.setWrapStyleWord(true);
        statusBannerText.setRows(2);
        statusBannerText.setOpaque(false);
        statusBannerText.setForeground(FG_TEXT);
        statusBannerText.setBorder(BorderFactory.createEmptyBorder());
        statusBannerText.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));

        statusBanner.add(statusIcon, BorderLayout.WEST);
        statusBanner.add(statusBannerText, BorderLayout.CENTER);
        statusBanner.setPreferredSize(new Dimension(480, 54));
        statusBanner.setMaximumSize(new Dimension(Integer.MAX_VALUE, 60));

        saveSettingsButton.setName("webdav.saveSettings");
        saveSettingsButton.setText(localization.text("window.button.save-settings", "Save Settings"));
        stylePrimaryButton(saveSettingsButton);
        saveSettingsButton.addActionListener(ignored -> onSaveSettings());

        eventCountLabel.setForeground(FG_MUTED);
        eventCountLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        retryFailedButton.setName("webdav.retryFailed");
        retryFailedButton.setText(localization.text("window.button.retry-failed", "Retry Failed"));
        styleSecondaryButton(retryFailedButton);
        retryFailedButton.addActionListener(ignored -> actions.retryAllFailed());

        activityListPanel.setName("webdav.activityList");
        activityListPanel.setLayout(new BoxLayout(activityListPanel, BoxLayout.Y_AXIS));
        activityListPanel.setBackground(BG_RIGHT);
        activityListPanel.setOpaque(true);
    }

    private void buildLayout() {
        final JPanel root = new JPanel(new GridBagLayout());
        root.setBackground(BG_LEFT);

        final JPanel leftColumn = buildLeftColumn();
        final JPanel divider = new JPanel();
        divider.setBackground(BORDER_COLOR);
        divider.setPreferredSize(new Dimension(1, 1));
        divider.setMinimumSize(new Dimension(1, 1));
        final JPanel rightColumn = buildRightColumn();

        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.BOTH;
        gbc.weighty = 1.0;

        gbc.gridx = 0;
        gbc.weightx = 0.58;
        root.add(leftColumn, gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.0;
        root.add(divider, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.42;
        root.add(rightColumn, gbc);

        dialog.setContentPane(root);
        dialog.pack();
        dialog.setLocationByPlatform(true);
    }

    private JPanel buildLeftColumn() {
        final JPanel left = new JPanel(new BorderLayout(0, 12));
        left.setBackground(BG_LEFT);
        left.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        final JPanel topContent = new JPanel();
        topContent.setLayout(new BoxLayout(topContent, BoxLayout.Y_AXIS));
        topContent.setBackground(BG_LEFT);

        // Header
        final JLabel sectionTitle =
                new JLabel(localization.text("window.section.settings", "Connection & Sync Settings"));
        sectionTitle.setForeground(FG_TEXT);
        sectionTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        sectionTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(sectionTitle);
        topContent.add(Box.createVerticalStrut(6));
        topContent.add(horizontalDivider());
        topContent.add(Box.createVerticalStrut(10));

        // Enable sync checkbox
        enableSyncCheck.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(enableSyncCheck);
        topContent.add(Box.createVerticalStrut(10));

        // Form Grid
        final JPanel form = new JPanel(new GridBagLayout());
        form.setBackground(BG_LEFT);
        form.setAlignmentX(Component.LEFT_ALIGNMENT);

        int row = 0;
        addFormRow(form, row++, localization.text("settings.url", "Server URL"), serverUrlField);
        addFormRow(form, row++, localization.text("settings.username", "Username"), usernameField);

        final JPanel passwordRow = new JPanel(new BorderLayout(6, 0));
        passwordRow.setBackground(BG_LEFT);
        passwordRow.add(passwordField, BorderLayout.CENTER);
        passwordRow.add(clearPasswordButton, BorderLayout.EAST);
        addFormRow(form, row++, localization.text("settings.password", "Password"), passwordRow);
        addFormRow(form, row++, "", passwordHintLabel);

        addFormRow(form, row++, localization.text("settings.remote-path", "Remote path"), remotePathField);
        addFormRow(form, row++, "", verifyTlsCheck);

        final JPanel triggerAndTimeout = new JPanel(new GridBagLayout());
        triggerAndTimeout.setBackground(BG_LEFT);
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
        timeoutLabel.setForeground(FG_MUTED);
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
        testRow.setBackground(BG_LEFT);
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
        footer.setBackground(BG_LEFT);
        footer.add(horizontalDivider(), BorderLayout.NORTH);
        final JPanel saveRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        saveRow.setBackground(BG_LEFT);
        saveRow.add(saveSettingsButton);
        footer.add(saveRow, BorderLayout.CENTER);

        left.add(topContent, BorderLayout.NORTH);
        left.add(footer, BorderLayout.SOUTH);
        return left;
    }

    private JPanel buildRightColumn() {
        final JPanel right = new JPanel(new BorderLayout(0, 8));
        right.setBackground(BG_RIGHT);
        right.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        // Header
        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBackground(BG_RIGHT);

        final JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        titleBox.setBackground(BG_RIGHT);

        final JLabel activityTitle = new JLabel(localization.text("window.section.activity", "Recent Sync Activity"));
        activityTitle.setForeground(FG_TEXT);
        activityTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        titleBox.add(activityTitle);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(eventCountLabel);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(retryFailedButton, BorderLayout.EAST);

        final JPanel headerWrapper = new JPanel(new BorderLayout(0, 8));
        headerWrapper.setBackground(BG_RIGHT);
        headerWrapper.add(header, BorderLayout.CENTER);
        headerWrapper.add(horizontalDivider(), BorderLayout.SOUTH);

        final JScrollPane scrollPane = new JScrollPane(
                activityListPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPane.getViewport().setBackground(BG_RIGHT);
        scrollPane.setBackground(BG_RIGHT);

        right.add(headerWrapper, BorderLayout.NORTH);
        right.add(scrollPane, BorderLayout.CENTER);
        return right;
    }

    private void addFormRow(final JPanel form, final int row, final String labelText, final JComponent field) {
        final GridBagConstraints labelGbc = new GridBagConstraints();
        labelGbc.gridx = 0;
        labelGbc.gridy = row;
        labelGbc.weightx = 0.0;
        labelGbc.anchor = GridBagConstraints.WEST;
        labelGbc.insets = new Insets(4, 0, 4, 12);
        final JLabel label = new JLabel(labelText);
        label.setForeground(FG_MUTED);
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
        final ValidatedForm validated = validateForm();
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
        final ValidatedForm validated = validateForm();
        if (validated == null) {
            return;
        }
        final String effectivePassword = resolveEffectivePassword();
        final int retryMax =
                lastLoadedConfig != null ? lastLoadedConfig.retryMax() : WebDavConfigSchema.DEFAULT_RETRY_MAX;
        final long retryDelay = lastLoadedConfig != null
                ? lastLoadedConfig.retryBaseDelayMs()
                : WebDavConfigSchema.DEFAULT_RETRY_BASE_DELAY_MS;
        final WebDavConfig candidate = new WebDavConfig(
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

        testConnectionButton.setEnabled(false);
        testSpinner.setVisible(true);
        showInfoBanner(localization.text("window.status.testing", "Testing connection..."));

        actions.testConnection(
                candidate,
                result -> runOnEdt(() -> {
                    if (disposed.get()) {
                        return;
                    }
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

    private ValidatedForm validateForm() {
        final String url =
                serverUrlField.getText() == null ? "" : serverUrlField.getText().strip();
        if (!WebDavConfigWriter.isSupportedUrl(url)) {
            showErrorBanner(
                    localization.text("settings.invalid.url", "Enter an HTTP(S) URL without embedded credentials"));
            return null;
        }
        final String remotePath = remotePathField.getText() == null
                ? ""
                : remotePathField.getText().strip();
        if (!WebDavConfigWriter.isSupportedRemotePath(remotePath)) {
            showErrorBanner(localization.text(
                    "settings.invalid.remote-path", "Keep every remote path segment inside the collection root"));
            return null;
        }
        final Integer timeout = WebDavConfigWriter.parseBoundedIntOrNull(timeoutField.getText(), 1, 300);
        if (timeout == null) {
            showErrorBanner(
                    localization.text("settings.invalid.timeout", "Enter a whole number of seconds between 1 and 300"));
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
        if (events.isEmpty()) {
            final JLabel empty =
                    new JLabel(localization.text("window.activity.empty", "No sync activity recorded yet."));
            empty.setForeground(FG_MUTED);
            empty.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            empty.setBorder(BorderFactory.createEmptyBorder(16, 4, 16, 4));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            activityListPanel.add(empty);
        } else {
            for (int i = 0; i < events.size(); i++) {
                if (i > 0) {
                    activityListPanel.add(horizontalDivider());
                }
                activityListPanel.add(buildEventRow(events.get(i)));
            }
        }
        activityListPanel.add(Box.createVerticalGlue());
        activityListPanel.revalidate();
        activityListPanel.repaint();
    }

    private JPanel buildEventRow(final WebDavSyncEvent event) {
        final JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBackground(BG_RIGHT);
        card.setBorder(BorderFactory.createEmptyBorder(10, 2, 10, 2));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JPanel topLine = new JPanel(new BorderLayout(8, 0));
        topLine.setBackground(BG_RIGHT);

        final JLabel nameLabel = new JLabel(event.fileName());
        nameLabel.setForeground(FG_TEXT);
        nameLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));

        final JLabel timeLabel = new JLabel(EVENT_TIME.format(event.timestamp()));
        timeLabel.setForeground(FG_MUTED);
        timeLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));

        topLine.add(nameLabel, BorderLayout.CENTER);
        topLine.add(timeLabel, BorderLayout.EAST);
        card.add(topLine, BorderLayout.NORTH);

        if (event.status() == WebDavSyncEvent.Status.SUCCESS) {
            final String detailText = event.sizeBytes() > 0
                    ? localization.format("window.activity.uploaded-size", formatSize(event.sizeBytes()))
                    : localization.text("window.activity.uploaded", "Uploaded");
            final JLabel okLabel = new JLabel(detailText);
            okLabel.setForeground(FG_MUTED);
            okLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            card.add(okLabel, BorderLayout.CENTER);
        } else {
            final JPanel bottomLine = new JPanel(new BorderLayout(8, 0));
            bottomLine.setBackground(BG_RIGHT);

            final JTextArea errorText = new JTextArea(event.detail());
            errorText.setEditable(false);
            errorText.setFocusable(false);
            errorText.setLineWrap(true);
            errorText.setWrapStyleWord(true);
            errorText.setOpaque(false);
            errorText.setForeground(FG_ERROR);
            errorText.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            errorText.setBorder(BorderFactory.createEmptyBorder());
            errorText.setSize(new Dimension(210, Short.MAX_VALUE));
            final Dimension wrappedSize = errorText.getPreferredSize();
            errorText.setPreferredSize(new Dimension(210, wrappedSize.height));
            bottomLine.add(errorText, BorderLayout.CENTER);

            if (event.retryable()) {
                final JButton retryButton = new JButton(localization.text("window.button.retry", "Retry"));
                retryButton.setName("webdav.retry." + event.id());
                styleSecondaryButton(retryButton);
                retryButton.addActionListener(ignored -> actions.retryEvent(event.id()));
                final JPanel btnWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
                btnWrap.setBackground(BG_RIGHT);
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
        statusBanner.setBackground(BANNER_ERROR_BG);
        statusBanner.setBorder(bannerBorder(BANNER_ERROR_BORDER));
        statusIcon.setText("!");
        statusIcon.setForeground(FG_ERROR);
        statusBannerText.setForeground(FG_TEXT);
        statusBannerText.setText(message);
        statusBanner.setVisible(true);
        statusBanner.revalidate();
        statusBanner.repaint();
    }

    private void showSuccessBanner(final String message) {
        statusBanner.setBackground(BANNER_SUCCESS_BG);
        statusBanner.setBorder(bannerBorder(BANNER_SUCCESS_BORDER));
        statusIcon.setText("\u2713");
        statusIcon.setForeground(FG_SUCCESS);
        statusBannerText.setForeground(FG_SUCCESS);
        statusBannerText.setText(message);
        statusBanner.setVisible(true);
        statusBanner.revalidate();
        statusBanner.repaint();
    }

    private void showInfoBanner(final String message) {
        statusBanner.setBackground(BANNER_INFO_BG);
        statusBanner.setBorder(bannerBorder(BANNER_INFO_BORDER));
        statusIcon.setText("\u2026");
        statusIcon.setForeground(BG_PRIMARY);
        statusBannerText.setForeground(FG_TEXT);
        statusBannerText.setText(message);
        statusBanner.setVisible(true);
        statusBanner.revalidate();
        statusBanner.repaint();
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

    private static JSeparator horizontalDivider() {
        final JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
        separator.setForeground(BORDER_COLOR);
        separator.setBackground(BORDER_COLOR);
        separator.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        return separator;
    }

    private static void styleTextField(final JTextField field) {
        field.setBackground(BG_INPUT);
        field.setForeground(FG_TEXT);
        field.setCaretColor(FG_TEXT);
        field.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        field.setPreferredSize(new Dimension(240, 28));
    }

    private static void styleCheckBox(final JCheckBox box) {
        box.setBackground(BG_LEFT);
        box.setForeground(FG_TEXT);
        box.setOpaque(false);
        box.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    }

    private static void styleSecondaryButton(final JButton button) {
        button.setBackground(BG_BUTTON);
        button.setForeground(FG_TEXT);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        button.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_COLOR, 1), BorderFactory.createEmptyBorder(4, 12, 4, 12)));
    }

    private static void stylePrimaryButton(final JButton button) {
        button.setBackground(BG_PRIMARY);
        button.setForeground(FG_PRIMARY_BTN);
        button.setFocusPainted(false);
        button.setOpaque(true);
        button.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        button.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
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
