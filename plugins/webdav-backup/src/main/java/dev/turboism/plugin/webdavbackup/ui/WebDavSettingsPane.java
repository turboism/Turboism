package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Package-private Connection & Sync Settings left-column form for {@link WebDavBackupWindow}. */
final class WebDavSettingsPane {

    private final PluginLocalization localization;
    private final WebDavBackupWindow.HostActions actions;
    private final BooleanSupplier disposedSupplier;
    private final Consumer<Runnable> edtRunner;
    private final Supplier<WebDavBackupWindow.ThemePalette> paletteSupplier;
    private final AtomicLong loadGeneration;

    private final List<JPanel> surfacePanels = new ArrayList<>();
    private final List<JLabel> primaryLabels = new ArrayList<>();
    private final List<JLabel> mutedLabels = new ArrayList<>();
    private final List<JSeparator> dividers = new ArrayList<>();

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
    private final JButton cancelTestButton = new JButton();
    private final Component cancelTestGap = Box.createHorizontalStrut(8);
    private final JProgressBar testSpinner = new JProgressBar();
    private final JLabel statusIcon = new JLabel();
    private final JTextArea statusBannerText = new JTextArea();
    private final JPanel statusBanner = WebDavBackupTheme.createBannerPanel(statusIcon, statusBannerText);
    private final JButton saveSettingsButton = new JButton();
    private final JPanel rootPanel;

    private WebDavBackupTheme.BannerKind activeBannerKind = WebDavBackupTheme.BannerKind.NONE;
    private String loadedPassword = "";
    private boolean hasStoredPassword;
    private boolean passwordModified;
    private boolean passwordCleared;
    private boolean updatingForm;
    private boolean saveInFlight;
    private boolean testInFlight;
    private long testGeneration;
    private Registration activeTestRegistration;
    private WebDavConfig lastLoadedConfig;

    WebDavSettingsPane(
            final PluginLocalization localization,
            final WebDavBackupWindow.HostActions actions,
            final BooleanSupplier disposedSupplier,
            final Consumer<Runnable> edtRunner,
            final Supplier<WebDavBackupWindow.ThemePalette> paletteSupplier,
            final AtomicLong loadGeneration) {
        this.localization = localization;
        this.actions = actions;
        this.disposedSupplier = disposedSupplier;
        this.edtRunner = edtRunner;
        this.paletteSupplier = paletteSupplier;
        this.loadGeneration = loadGeneration;

        final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
        configureControls(palette);
        this.rootPanel = buildPanel(palette);
    }

    JPanel panel() {
        return rootPanel;
    }

    String statusBannerTextForTests() {
        return statusBanner.isVisible() ? statusBannerText.getText() : "";
    }

    boolean isSaveInFlight() {
        return saveInFlight;
    }

    boolean isDirty() {
        if (lastLoadedConfig == null) {
            return false;
        }
        if (enableSyncCheck.isSelected() != lastLoadedConfig.enabled()) {
            return true;
        }
        if (!Objects.equals(strippedText(serverUrlField), lastLoadedConfig.url().toString())) {
            return true;
        }
        final String loadedUsername = lastLoadedConfig.username() == null ? "" : lastLoadedConfig.username();
        if (!Objects.equals(strippedText(usernameField), loadedUsername)) {
            return true;
        }
        if (!remotePathMatches(strippedText(remotePathField), lastLoadedConfig.remotePath())) {
            return true;
        }
        if (verifyTlsCheck.isSelected() != lastLoadedConfig.verifyTls()) {
            return true;
        }
        final WebDavConfig.RemoteTrigger selectedTrigger =
                triggerCombo.getSelectedItem() instanceof WebDavConfig.RemoteTrigger t
                        ? t
                        : WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
        if (selectedTrigger != lastLoadedConfig.remoteTrigger()) {
            return true;
        }
        if (!Objects.equals(strippedText(timeoutField), Integer.toString(lastLoadedConfig.timeoutSeconds()))) {
            return true;
        }
        if (passwordCleared && hasStoredPassword) {
            return true;
        }
        if (passwordModified) {
            final char[] chars = passwordField.getPassword();
            try {
                if (chars.length > 0) {
                    return true;
                }
            } finally {
                Arrays.fill(chars, '\0');
            }
        }
        return false;
    }

    void discardChanges() {
        if (lastLoadedConfig != null) {
            applyLoadedConfig(lastLoadedConfig);
        }
    }

    void applyLoadedConfig(final WebDavConfig config) {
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

    void applyTheme(final WebDavBackupWindow.ThemePalette palette) {
        for (JPanel panel : surfacePanels) {
            panel.setBackground(palette.leftBackground());
        }
        for (JLabel label : primaryLabels) {
            label.setForeground(palette.textPrimary());
        }
        for (JLabel label : mutedLabels) {
            label.setForeground(palette.textMuted());
        }
        for (JSeparator divider : dividers) {
            divider.setForeground(palette.border());
            divider.setBackground(palette.border());
        }
        WebDavBackupTheme.styleCheckBox(enableSyncCheck, palette);
        WebDavBackupTheme.styleTextField(serverUrlField, palette);
        WebDavBackupTheme.styleTextField(usernameField, palette);
        WebDavBackupTheme.styleTextField(passwordField, palette);
        WebDavBackupTheme.styleSecondaryButton(clearPasswordButton, palette);
        passwordHintLabel.setForeground(palette.textMuted());
        WebDavBackupTheme.styleTextField(remotePathField, palette);
        WebDavBackupTheme.styleCheckBox(verifyTlsCheck, palette);
        triggerCombo.setBackground(palette.inputBackground());
        triggerCombo.setForeground(palette.textPrimary());
        WebDavBackupTheme.styleTextField(timeoutField, palette);
        WebDavBackupTheme.styleSecondaryButton(testConnectionButton, palette);
        WebDavBackupTheme.styleSecondaryButton(cancelTestButton, palette);
        statusBannerText.setForeground(palette.textPrimary());
        WebDavBackupTheme.stylePrimaryButton(saveSettingsButton, palette);
        if (activeBannerKind != WebDavBackupTheme.BannerKind.NONE) {
            WebDavBackupTheme.applyBannerStyle(statusBanner, statusIcon, statusBannerText, activeBannerKind, palette);
        }
    }

    WebDavConfig buildCandidateConfig(final Consumer<String> validationErrorSink) {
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

    private void configureControls(final WebDavBackupWindow.ThemePalette palette) {
        enableSyncCheck.setName("webdav.enableSync");
        enableSyncCheck.setText(localization.text("settings.enabled", "Enable sync"));
        WebDavBackupTheme.styleCheckBox(enableSyncCheck, palette);
        enableSyncCheck.addItemListener(ignored -> onUserFormEdit());

        serverUrlField.setName("webdav.serverUrl");
        WebDavBackupTheme.styleTextField(serverUrlField, palette);
        attachFormEditListener(serverUrlField);

        usernameField.setName("webdav.username");
        WebDavBackupTheme.styleTextField(usernameField, palette);
        attachFormEditListener(usernameField);

        passwordField.setName("webdav.password");
        passwordField.setEchoChar('\u2022');
        WebDavBackupTheme.styleTextField(passwordField, palette);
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
        WebDavBackupTheme.styleSecondaryButton(clearPasswordButton, palette);
        clearPasswordButton.addActionListener(ignored -> onClearPassword());

        passwordHintLabel.setName("webdav.passwordHint");
        passwordHintLabel.setForeground(palette.textMuted());
        passwordHintLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        updatePasswordHint();

        remotePathField.setName("webdav.remotePath");
        WebDavBackupTheme.styleTextField(remotePathField, palette);
        attachFormEditListener(remotePathField);

        verifyTlsCheck.setName("webdav.verifyTls");
        verifyTlsCheck.setText(localization.text("settings.verify-tls", "Verify TLS certificate"));
        WebDavBackupTheme.styleCheckBox(verifyTlsCheck, palette);
        verifyTlsCheck.addItemListener(ignored -> onUserFormEdit());

        triggerCombo.setName("webdav.remoteTrigger");
        triggerCombo.setBackground(palette.inputBackground());
        triggerCombo.setForeground(palette.textPrimary());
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
                final WebDavBackupWindow.ThemePalette current = paletteSupplier.get();
                setBackground(isSelected ? current.secondaryButtonBackground() : current.inputBackground());
                setForeground(current.textPrimary());
                return this;
            }
        });

        timeoutField.setName("webdav.timeoutSeconds");
        timeoutField.setHorizontalAlignment(SwingConstants.RIGHT);
        timeoutField.setColumns(5);
        WebDavBackupTheme.styleTextField(timeoutField, palette);
        attachFormEditListener(timeoutField);

        testConnectionButton.setName("webdav.testConnection");
        testConnectionButton.setText(localization.text("window.button.test-connection", "Test connection"));
        WebDavBackupTheme.styleSecondaryButton(testConnectionButton, palette);
        testConnectionButton.addActionListener(ignored -> onTestConnection());

        cancelTestButton.setName("webdav.cancelTest");
        cancelTestButton.setText(localization.text("window.button.cancel-test", "Cancel"));
        WebDavBackupTheme.styleSecondaryButton(cancelTestButton, palette);
        cancelTestButton.setVisible(false);
        cancelTestButton.addActionListener(ignored -> cancelConnectionTest(true));
        cancelTestGap.setVisible(false);

        testSpinner.setName("webdav.testSpinner");
        testSpinner.setIndeterminate(true);
        testSpinner.setPreferredSize(new Dimension(96, 14));
        testSpinner.setMaximumSize(new Dimension(96, 14));
        testSpinner.setVisible(false);

        WebDavBackupTheme.configureBannerComponents(
                statusBanner, "webdav.statusBanner", statusIcon, statusBannerText, palette);
        statusBannerText.setName("webdav.statusBannerText");

        saveSettingsButton.setName("webdav.saveSettings");
        saveSettingsButton.setText(localization.text("window.button.save-settings", "Save Settings"));
        WebDavBackupTheme.stylePrimaryButton(saveSettingsButton, palette);
        saveSettingsButton.addActionListener(ignored -> onSaveSettings());
    }

    private JPanel buildPanel(final WebDavBackupWindow.ThemePalette palette) {
        final JPanel left = new JPanel(new BorderLayout(0, 12));
        registerSurface(left, palette);
        left.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        final JPanel topContent = new JPanel();
        topContent.setLayout(new BoxLayout(topContent, BoxLayout.Y_AXIS));
        registerSurface(topContent, palette);

        final JLabel sectionTitle =
                new JLabel(localization.text("window.section.settings", "Connection & Sync Settings"));
        sectionTitle.setForeground(palette.textPrimary());
        primaryLabels.add(sectionTitle);
        sectionTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        sectionTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(sectionTitle);
        topContent.add(Box.createVerticalStrut(6));
        topContent.add(registerDivider(palette));
        topContent.add(Box.createVerticalStrut(10));

        enableSyncCheck.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(enableSyncCheck);
        topContent.add(Box.createVerticalStrut(10));

        final JPanel form = new JPanel(new GridBagLayout());
        registerSurface(form, palette);
        form.setAlignmentX(Component.LEFT_ALIGNMENT);

        int row = 0;
        addFormRow(form, row++, localization.text("settings.url", "Server URL"), serverUrlField, palette);
        addFormRow(form, row++, localization.text("settings.username", "Username"), usernameField, palette);

        final JPanel passwordRow = new JPanel(new BorderLayout(6, 0));
        registerSurface(passwordRow, palette);
        passwordRow.add(passwordField, BorderLayout.CENTER);
        passwordRow.add(clearPasswordButton, BorderLayout.EAST);
        addFormRow(form, row++, localization.text("settings.password", "Password"), passwordRow, palette);
        addFormRow(form, row++, "", passwordHintLabel, palette);

        addFormRow(form, row++, localization.text("settings.remote-path", "Remote path"), remotePathField, palette);
        addFormRow(form, row++, "", verifyTlsCheck, palette);

        final JPanel triggerAndTimeout = new JPanel(new GridBagLayout());
        registerSurface(triggerAndTimeout, palette);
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
        timeoutLabel.setForeground(palette.textMuted());
        mutedLabels.add(timeoutLabel);
        timeoutLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        triggerAndTimeout.add(timeoutLabel, tt);

        tt.gridx = 2;
        tt.weightx = 0.0;
        tt.insets = new Insets(0, 0, 0, 0);
        timeoutField.setPreferredSize(new Dimension(64, 28));
        triggerAndTimeout.add(timeoutField, tt);

        addFormRow(
                form, row, localization.text("settings.remote-trigger", "Remote trigger"), triggerAndTimeout, palette);

        topContent.add(form);
        topContent.add(Box.createVerticalStrut(12));

        final JPanel testRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        registerSurface(testRow, palette);
        testRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        testRow.add(testConnectionButton);
        testRow.add(cancelTestGap);
        testRow.add(cancelTestButton);
        testRow.add(Box.createHorizontalStrut(10));
        testRow.add(testSpinner);
        topContent.add(testRow);
        topContent.add(Box.createVerticalStrut(8));

        statusBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
        topContent.add(statusBanner);

        final JPanel footer = new JPanel(new BorderLayout(0, 10));
        registerSurface(footer, palette);
        footer.add(registerDivider(palette), BorderLayout.NORTH);
        final JPanel saveRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        registerSurface(saveRow, palette);
        saveRow.add(saveSettingsButton);
        footer.add(saveRow, BorderLayout.CENTER);

        left.add(topContent, BorderLayout.NORTH);
        left.add(footer, BorderLayout.SOUTH);
        return left;
    }

    private void addFormRow(
            final JPanel form,
            final int row,
            final String labelText,
            final JComponent field,
            final WebDavBackupWindow.ThemePalette palette) {
        final GridBagConstraints labelGbc = new GridBagConstraints();
        labelGbc.gridx = 0;
        labelGbc.gridy = row;
        labelGbc.weightx = 0.0;
        labelGbc.anchor = GridBagConstraints.WEST;
        labelGbc.insets = new Insets(4, 0, 4, 12);
        final JLabel label = new JLabel(labelText);
        label.setForeground(palette.textMuted());
        mutedLabels.add(label);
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
        final char[] chars = passwordField.getPassword();
        try {
            if (chars.length > 0) {
                passwordModified = true;
                passwordCleared = false;
            } else {
                passwordModified = false;
                passwordCleared = false;
            }
        } finally {
            Arrays.fill(chars, '\0');
        }
        updatePasswordHint();
    }

    private void onClearPassword() {
        loadGeneration.incrementAndGet();
        updatingForm = true;
        try {
            passwordField.setText("");
            if (hasStoredPassword) {
                passwordCleared = true;
                passwordModified = true;
            } else {
                passwordCleared = false;
                passwordModified = false;
            }
            updatePasswordHint();
        } finally {
            updatingForm = false;
        }
    }

    private void updatePasswordHint() {
        if (passwordCleared && hasStoredPassword) {
            passwordHintLabel.setText(localization.text(
                    "window.password.pending-clear-hint", "Saved password will be cleared when you save settings."));
            passwordHintLabel.setVisible(true);
        } else if (hasStoredPassword) {
            passwordHintLabel.setText(localization.text(
                    "window.password.stored-hint",
                    "A password is saved. Leave this field empty to keep it, or type a new password to replace it."));
            passwordHintLabel.setVisible(true);
        } else {
            passwordHintLabel.setText("");
            passwordHintLabel.setVisible(false);
        }
    }

    private void onSaveSettings() {
        saveSettingsAndThen(null);
    }

    void saveSettingsAndThen(final Runnable onSaved) {
        if (saveInFlight || disposedSupplier.getAsBoolean()) {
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
                    saved -> edtRunner.accept(() -> {
                        if (disposedSupplier.getAsBoolean()) {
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
                            final int retryMax = lastLoadedConfig != null
                                    ? lastLoadedConfig.retryMax()
                                    : WebDavConfigSchema.DEFAULT_RETRY_MAX;
                            final long retryDelay = lastLoadedConfig != null
                                    ? lastLoadedConfig.retryBaseDelayMs()
                                    : WebDavConfigSchema.DEFAULT_RETRY_BASE_DELAY_MS;
                            lastLoadedConfig = new WebDavConfig(
                                    validated.enabled,
                                    URI.create(validated.url),
                                    validated.username,
                                    loadedPassword,
                                    validated.remotePath,
                                    validated.verifyTls,
                                    retryMax,
                                    retryDelay,
                                    validated.timeoutSeconds,
                                    validated.trigger);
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
                            if (onSaved != null) {
                                onSaved.run();
                            }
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

    void cancelConnectionTest(final boolean showCancelledBanner) {
        if (!testInFlight) {
            return;
        }
        testGeneration++;
        testInFlight = false;
        final Registration handle = activeTestRegistration;
        activeTestRegistration = null;
        testConnectionButton.setEnabled(true);
        cancelTestButton.setVisible(false);
        cancelTestGap.setVisible(false);
        testSpinner.setVisible(false);
        if (showCancelledBanner && !disposedSupplier.getAsBoolean()) {
            showInfoBanner(localization.text("window.status.test-cancelled", "Connection test cancelled."));
        }
        if (handle != null) {
            try {
                handle.close();
            } catch (RuntimeException ignored) {
                // Best-effort cancellation cleanup.
            }
        }
    }

    private void onTestConnection() {
        if (testInFlight || disposedSupplier.getAsBoolean()) {
            return;
        }
        final WebDavConfig candidate = buildCandidateConfig(this::showErrorBanner);
        if (candidate == null) {
            return;
        }

        final long generation = ++testGeneration;
        testInFlight = true;
        testConnectionButton.setEnabled(false);
        cancelTestGap.setVisible(true);
        cancelTestButton.setVisible(true);
        cancelTestButton.setEnabled(true);
        testSpinner.setVisible(true);
        showInfoBanner(localization.text("window.status.testing", "Testing connection..."));

        try {
            final Registration handle = actions.testConnectionCancelable(
                    candidate,
                    result -> edtRunner.accept(() -> {
                        if (disposedSupplier.getAsBoolean() || testGeneration != generation) {
                            return;
                        }
                        testInFlight = false;
                        activeTestRegistration = null;
                        testConnectionButton.setEnabled(true);
                        cancelTestButton.setVisible(false);
                        cancelTestGap.setVisible(false);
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
            if (testInFlight && testGeneration == generation) {
                activeTestRegistration = handle;
            }
        } catch (RuntimeException failure) {
            testGeneration++;
            testInFlight = false;
            activeTestRegistration = null;
            testConnectionButton.setEnabled(true);
            cancelTestButton.setVisible(false);
            cancelTestGap.setVisible(false);
            testSpinner.setVisible(false);
            showErrorBanner(
                    localization.text("error.generic", "Operation failed. Check your WebDAV settings and try again."));
        }
    }

    private static String strippedText(final JTextField field) {
        final String text = field.getText();
        return text == null ? "" : text.strip();
    }

    private static boolean remotePathMatches(final String candidateRaw, final String loadedNormalized) {
        if (Objects.equals(candidateRaw, loadedNormalized)) {
            return true;
        }
        if (WebDavConfigWriter.isSupportedRemotePath(candidateRaw)) {
            return Objects.equals(WebDavConfig.normalizePath(candidateRaw), loadedNormalized);
        }
        return false;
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

    private void showErrorBanner(final String message) {
        showBanner(WebDavBackupTheme.BannerKind.ERROR, message);
    }

    private void showSuccessBanner(final String message) {
        showBanner(WebDavBackupTheme.BannerKind.SUCCESS, message);
    }

    private void showInfoBanner(final String message) {
        showBanner(WebDavBackupTheme.BannerKind.INFO, message);
    }

    private void showBanner(final WebDavBackupTheme.BannerKind kind, final String message) {
        activeBannerKind = kind;
        WebDavBackupTheme.applyBannerStyle(statusBanner, statusIcon, statusBannerText, kind, paletteSupplier.get());
        WebDavBackupTheme.updateBannerText(statusBanner, statusBannerText, message);
    }

    private void registerSurface(final JPanel panel, final WebDavBackupWindow.ThemePalette palette) {
        panel.setBackground(palette.leftBackground());
        surfacePanels.add(panel);
    }

    private JSeparator registerDivider(final WebDavBackupWindow.ThemePalette palette) {
        final JSeparator separator = WebDavBackupTheme.horizontalDivider(palette);
        dividers.add(separator);
        return separator;
    }

    private String triggerLabel(final WebDavConfig.RemoteTrigger trigger) {
        return switch (trigger) {
            case SAVE_TRIGGERED -> localization.text("settings.remote-trigger.save-triggered", "On local save");
            case AUTO_BACKUP_SYNC ->
                localization.text("settings.remote-trigger.auto-backup-sync", "Follow auto-backup");
        };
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
