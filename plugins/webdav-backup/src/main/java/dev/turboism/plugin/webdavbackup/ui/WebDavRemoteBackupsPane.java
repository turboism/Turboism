package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Package-private Remote Backups tab component and workflow controller for {@link WebDavBackupWindow}. */
final class WebDavRemoteBackupsPane {

    private static final DateTimeFormatter REMOTE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private static final String REMOTE_CARD_LIST = "list";
    private static final String REMOTE_CARD_EMPTY = "empty";

    private final PluginLocalization localization;
    private final WebDavBackupWindow.HostActions actions;
    private final BooleanSupplier disposedSupplier;
    private final Consumer<Runnable> edtRunner;
    private final Function<Consumer<String>, WebDavConfig> candidateConfigProvider;
    private final Supplier<WebDavBackupWindow.ThemePalette> paletteSupplier;

    private final List<JPanel> surfacePanels = new ArrayList<>();
    private final List<JLabel> primaryLabels = new ArrayList<>();
    private final List<JLabel> mutedLabels = new ArrayList<>();
    private final List<JSeparator> dividers = new ArrayList<>();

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
    private final JPanel remoteStatusBanner =
            WebDavBackupTheme.createBannerPanel(remoteStatusIcon, remoteStatusBannerText);
    private final JButton restoreCopyButton = new JButton();
    private final JButton openRestoredFolderButton = new JButton();
    private final JScrollPane remoteBackupsScrollPane;
    private final JPanel rootPanel;

    private WebDavBackupTheme.BannerKind activeRemoteBannerKind = WebDavBackupTheme.BannerKind.NONE;
    private List<RemoteBackupEntry> allRemoteBackups = List.of();
    private boolean remoteBackupsLoaded;
    private boolean remoteAutoLoadAttempted;
    private boolean remoteRefreshInFlight;
    private boolean restoreInFlight;

    WebDavRemoteBackupsPane(
            final PluginLocalization localization,
            final WebDavBackupWindow.HostActions actions,
            final BooleanSupplier disposedSupplier,
            final Consumer<Runnable> edtRunner,
            final Function<Consumer<String>, WebDavConfig> candidateConfigProvider,
            final Supplier<WebDavBackupWindow.ThemePalette> paletteSupplier) {
        this.localization = localization;
        this.actions = actions;
        this.disposedSupplier = disposedSupplier;
        this.edtRunner = edtRunner;
        this.candidateConfigProvider = candidateConfigProvider;
        this.paletteSupplier = paletteSupplier;

        final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
        configureControls(palette);

        this.remoteBackupsScrollPane = new JScrollPane(
                remoteBackupsList,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        this.remoteBackupsScrollPane.setBorder(BorderFactory.createEmptyBorder());
        this.remoteBackupsScrollPane.getViewport().setBackground(palette.rightBackground());
        this.remoteBackupsScrollPane.setBackground(palette.rightBackground());

        this.rootPanel = buildPanel(palette);
    }

    JPanel panel() {
        return rootPanel;
    }

    String statusBannerTextForTests() {
        return remoteStatusBanner.isVisible() ? remoteStatusBannerText.getText() : "";
    }

    void applyTheme(final WebDavBackupWindow.ThemePalette palette) {
        for (JPanel panel : surfacePanels) {
            panel.setBackground(palette.rightBackground());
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
        remoteCountLabel.setForeground(palette.textMuted());
        WebDavBackupTheme.styleSecondaryButton(refreshRemoteButton, palette);
        WebDavBackupTheme.styleTextField(remoteFilterField, palette);
        remoteBackupsList.setBackground(palette.rightBackground());
        remoteBackupsList.setForeground(palette.textPrimary());
        remoteBackupsList.setSelectionBackground(palette.secondaryButtonBackground());
        remoteBackupsList.setSelectionForeground(palette.textPrimary());
        remoteEmptyLabel.setForeground(palette.textMuted());
        remoteContentPanel.setBackground(palette.rightBackground());
        remoteBackupsScrollPane.setBackground(palette.rightBackground());
        remoteBackupsScrollPane.getViewport().setBackground(palette.rightBackground());
        remoteStatusBannerText.setForeground(palette.textPrimary());
        WebDavBackupTheme.stylePrimaryButton(restoreCopyButton, palette);
        restoreCopyButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        WebDavBackupTheme.styleSecondaryButton(openRestoredFolderButton, palette);
        openRestoredFolderButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(5, 10, 5, 10)));

        if (activeRemoteBannerKind != WebDavBackupTheme.BannerKind.NONE) {
            WebDavBackupTheme.applyBannerStyle(
                    remoteStatusBanner, remoteStatusIcon, remoteStatusBannerText, activeRemoteBannerKind, palette);
        }
    }

    void maybeAutoLoad(final boolean tabSelected) {
        if (disposedSupplier.getAsBoolean()
                || remoteAutoLoadAttempted
                || remoteBackupsLoaded
                || remoteRefreshInFlight
                || !tabSelected) {
            return;
        }
        final WebDavConfig candidate = candidateConfigProvider.apply(null);
        if (candidate == null) {
            return;
        }
        startRefreshRemoteBackups(candidate);
    }

    private void configureControls(final WebDavBackupWindow.ThemePalette palette) {
        remoteCountLabel.setName("webdav.remoteBackups.count");
        remoteCountLabel.setForeground(palette.textMuted());
        remoteCountLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        remoteCountLabel.setText(localization.text("window.remote.not-loaded", "Click Refresh to load remote backups"));

        refreshRemoteButton.setName("webdav.remoteBackups.refresh");
        refreshRemoteButton.setText(localization.text("window.button.refresh", "Refresh"));
        WebDavBackupTheme.styleSecondaryButton(refreshRemoteButton, palette);
        refreshRemoteButton.addActionListener(ignored -> onRefreshRemoteBackups());

        remoteSpinner.setName("webdav.remoteBackups.spinner");
        remoteSpinner.setIndeterminate(true);
        remoteSpinner.setPreferredSize(new Dimension(72, 14));
        remoteSpinner.setMaximumSize(new Dimension(72, 14));
        remoteSpinner.setVisible(false);

        remoteFilterField.setName("webdav.remoteBackups.filter");
        remoteFilterField.setToolTipText(localization.text("window.remote.filter-hint", "Filter by filename"));
        WebDavBackupTheme.styleTextField(remoteFilterField, palette);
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
        remoteBackupsList.setBackground(palette.rightBackground());
        remoteBackupsList.setForeground(palette.textPrimary());
        remoteBackupsList.setCellRenderer(new RemoteBackupCellRenderer());
        remoteBackupsList.addListSelectionListener(ignored -> updateRestoreButtonState());

        remoteEmptyLabel.setName("webdav.remoteBackups.empty");
        remoteEmptyLabel.setForeground(palette.textMuted());
        remoteEmptyLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        remoteEmptyLabel.setBorder(BorderFactory.createEmptyBorder(16, 4, 16, 4));
        remoteEmptyLabel.setVerticalAlignment(SwingConstants.TOP);
        remoteEmptyLabel.setText(localization.text("window.remote.empty-initial", "No remote backups loaded yet."));

        WebDavBackupTheme.configureBannerComponents(
                remoteStatusBanner,
                "webdav.remoteBackups.statusBanner",
                remoteStatusIcon,
                remoteStatusBannerText,
                palette);
        remoteStatusBannerText.setName("webdav.remoteBackups.statusBannerText");

        restoreCopyButton.setName("webdav.remoteBackups.restore");
        restoreCopyButton.setText(localization.text("window.button.restore-copy", "Restore as Copy"));
        WebDavBackupTheme.stylePrimaryButton(restoreCopyButton, palette);
        restoreCopyButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        restoreCopyButton.setEnabled(false);
        restoreCopyButton.addActionListener(ignored -> onRestoreSelectedBackup());

        openRestoredFolderButton.setName("webdav.remoteBackups.openRestoredFolder");
        openRestoredFolderButton.setText(
                localization.text("window.button.open-restored-folder", "Open Restored Folder"));
        WebDavBackupTheme.styleSecondaryButton(openRestoredFolderButton, palette);
        openRestoredFolderButton.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(palette.border(), 1), BorderFactory.createEmptyBorder(5, 10, 5, 10)));
        openRestoredFolderButton.addActionListener(ignored -> onOpenRestoredDirectory());
    }

    private JPanel buildPanel(final WebDavBackupWindow.ThemePalette palette) {
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        registerSurface(panel, palette);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 4, 4, 4));

        final JPanel header = new JPanel(new BorderLayout(8, 0));
        registerSurface(header, palette);

        final JPanel titleBox = new JPanel();
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        registerSurface(titleBox, palette);

        final JLabel remoteTitle = new JLabel(localization.text("window.section.remote-backups", "Remote Backups"));
        remoteTitle.setForeground(palette.textPrimary());
        primaryLabels.add(remoteTitle);
        remoteTitle.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        titleBox.add(remoteTitle);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(remoteCountLabel);

        final JPanel refreshControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        registerSurface(refreshControls, palette);
        refreshControls.add(remoteSpinner);
        refreshControls.add(refreshRemoteButton);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(refreshControls, BorderLayout.EAST);

        final JPanel filterRow = new JPanel(new BorderLayout(6, 0));
        registerSurface(filterRow, palette);
        final JLabel filterLabel = new JLabel(localization.text("window.remote.filter-label", "Filter"));
        filterLabel.setForeground(palette.textMuted());
        mutedLabels.add(filterLabel);
        filterLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        filterRow.add(filterLabel, BorderLayout.WEST);
        filterRow.add(remoteFilterField, BorderLayout.CENTER);

        final JPanel northPanel = new JPanel();
        northPanel.setLayout(new BoxLayout(northPanel, BoxLayout.Y_AXIS));
        registerSurface(northPanel, palette);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);
        filterRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        northPanel.add(header);
        northPanel.add(Box.createVerticalStrut(8));
        northPanel.add(filterRow);
        northPanel.add(Box.createVerticalStrut(8));
        northPanel.add(registerDivider(palette));

        remoteContentPanel.setBackground(palette.rightBackground());
        remoteContentPanel.add(remoteBackupsScrollPane, REMOTE_CARD_LIST);
        remoteContentPanel.add(remoteEmptyLabel, REMOTE_CARD_EMPTY);
        remoteContentCards.show(remoteContentPanel, REMOTE_CARD_EMPTY);

        final JPanel footer = new JPanel(new BorderLayout(0, 8));
        registerSurface(footer, palette);
        footer.add(registerDivider(palette), BorderLayout.NORTH);
        footer.add(remoteStatusBanner, BorderLayout.CENTER);
        final JPanel restoreRow = new JPanel();
        restoreRow.setLayout(new BoxLayout(restoreRow, BoxLayout.X_AXIS));
        registerSurface(restoreRow, palette);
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

    private void onRefreshRemoteBackups() {
        if (remoteRefreshInFlight || disposedSupplier.getAsBoolean()) {
            return;
        }
        final WebDavConfig candidate = candidateConfigProvider.apply(this::showRemoteErrorBanner);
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
                    result -> edtRunner.accept(() -> {
                        if (disposedSupplier.getAsBoolean()) {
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
        if (restoreInFlight || disposedSupplier.getAsBoolean()) {
            return;
        }
        final RemoteBackupEntry selected = remoteBackupsList.getSelectedValue();
        if (selected == null) {
            return;
        }
        final WebDavConfig candidate = candidateConfigProvider.apply(this::showRemoteErrorBanner);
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
                    result -> edtRunner.accept(() -> {
                        if (disposedSupplier.getAsBoolean()) {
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
        if (disposedSupplier.getAsBoolean()) {
            return;
        }
        try {
            final WebDavBackupWindow.OpenDirectoryResult result = actions.openRestoredDirectory();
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

    private String formatRestoreSuccessMessage(final WebDavBackupWindow.RestoreResult result) {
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

    private void showRemoteErrorBanner(final String message) {
        showRemoteBanner(WebDavBackupTheme.BannerKind.ERROR, message);
    }

    private void showRemoteSuccessBanner(final String message) {
        showRemoteBanner(WebDavBackupTheme.BannerKind.SUCCESS, message);
    }

    private void showRemoteInfoBanner(final String message) {
        showRemoteBanner(WebDavBackupTheme.BannerKind.INFO, message);
    }

    private void showRemoteBanner(final WebDavBackupTheme.BannerKind kind, final String message) {
        activeRemoteBannerKind = kind;
        WebDavBackupTheme.applyBannerStyle(
                remoteStatusBanner, remoteStatusIcon, remoteStatusBannerText, kind, paletteSupplier.get());
        WebDavBackupTheme.updateBannerText(remoteStatusBanner, remoteStatusBannerText, message);
    }

    private void registerSurface(final JPanel panel, final WebDavBackupWindow.ThemePalette palette) {
        panel.setBackground(palette.rightBackground());
        surfacePanels.add(panel);
    }

    private JSeparator registerDivider(final WebDavBackupWindow.ThemePalette palette) {
        final JSeparator separator = WebDavBackupTheme.horizontalDivider(palette);
        dividers.add(separator);
        return separator;
    }

    private final class RemoteBackupCellRenderer extends JPanel implements ListCellRenderer<RemoteBackupEntry> {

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
            final WebDavBackupWindow.ThemePalette palette = paletteSupplier.get();
            setBackground(isSelected ? palette.secondaryButtonBackground() : palette.rightBackground());
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, palette.border()),
                    BorderFactory.createEmptyBorder(8, 6, 8, 6)));
            nameLabel.setForeground(palette.textPrimary());
            metaLabel.setForeground(palette.textMuted());
            if (value != null) {
                nameLabel.setText(value.fileName());
                final String sizeText =
                        value.sizeBytes() >= 0L ? WebDavBackupTheme.formatSize(value.sizeBytes()) : "\u2014";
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
}
