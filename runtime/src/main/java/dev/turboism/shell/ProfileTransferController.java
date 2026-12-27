package dev.turboism.shell;

import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeybindingStore;
import dev.turboism.keybinding.RuntimeKeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Coordinates profile export, validation, conflict preview modal display, and atomic import
 * from the Settings Maintenance tab and the onboarding {@link GuideWindow}.
 */
final class ProfileTransferController {

    static final String EXPORT_PROFILE_LABEL_KEY = "settings.export-profile";
    static final String IMPORT_PROFILE_LABEL_KEY = "settings.import-profile";
    static final String PREVIEW_TITLE_KEY = "settings.profile.preview.title";
    static final String PREVIEW_APPLY_KEY = "settings.profile.preview.apply";
    static final String PREVIEW_CANCEL_KEY = "settings.profile.preview.cancel";
    static final String PREVIEW_OPEN_MARKET_KEY = "settings.profile.preview.open-market";
    static final String PREVIEW_RESTART_NOTICE_KEY = "settings.profile.preview.restart-required";

    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String HOME_UNAVAILABLE_KEY = "settings.profile.home-unavailable";
    private static final String EXPORT_DIALOG_TITLE_KEY = "settings.profile.export.dialog-title";
    private static final String IMPORT_DIALOG_TITLE_KEY = "settings.profile.import.dialog-title";
    private static final String FILTER_ZIP_KEY = "settings.profile.filter.zip";
    private static final String FILTER_JSON_KEY = "settings.profile.filter.json";
    private static final String FILTER_BOTH_KEY = "settings.profile.filter.both";
    private static final String EXPORT_SUCCESS_KEY = "settings.profile.export.success";
    private static final String EXPORT_FAILED_KEY = "settings.profile.export.failed";
    private static final String IMPORT_SUCCESS_KEY = "settings.profile.import.success";
    private static final String IMPORT_SUCCESS_RESTART_KEY = "settings.profile.import.success-restart";
    private static final String IMPORT_FAILED_KEY = "settings.profile.import.failed";
    private static final String PREVIEW_NO_CHANGES_KEY = "settings.profile.preview.no-changes";
    private static final String PREVIEW_SECTION_SETTINGS_KEY = "settings.profile.preview.section.settings";
    private static final String PREVIEW_SECTION_KEYBINDINGS_KEY = "settings.profile.preview.section.keybindings";
    private static final String PREVIEW_SECTION_PLUGINS_KEY = "settings.profile.preview.section.plugins";
    private static final String PREVIEW_SECTION_PLUGIN_FILES_KEY = "settings.profile.preview.section.plugin-files";
    private static final String PREVIEW_SECTION_SKIPPED_PLUGIN_ITEMS_KEY =
            "settings.profile.preview.section.skipped-plugin-items";
    private static final String PREVIEW_SECTION_MISSING_KEY = "settings.profile.preview.section.missing-plugins";
    private static final String PREVIEW_SKIPPED_REASON_UNDECLARED_KEY =
            "settings.profile.preview.skipped.reason.undeclared";
    private static final String PREVIEW_SKIPPED_REASON_NON_PORTABLE_KEY =
            "settings.profile.preview.skipped.reason.non-portable";
    private static final String PREVIEW_SKIPPED_REASON_SENSITIVE_KEY =
            "settings.profile.preview.skipped.reason.sensitive";
    private static final String PREVIEW_SKIPPED_REASON_MALFORMED_KEY =
            "settings.profile.preview.skipped.reason.malformed";
    private static final String PREVIEW_STATE_ENABLED_KEY = "settings.profile.preview.state.enabled";
    private static final String PREVIEW_STATE_DISABLED_KEY = "settings.profile.preview.state.disabled";
    private static final String PREVIEW_UNSET_KEY = "settings.profile.preview.value.unset";
    private static final String PREVIEW_REDACTED_KEY = "settings.profile.preview.value.redacted";
    private static final String PREVIEW_FILE_ADD_KEY = "settings.profile.preview.file.add";
    private static final String PREVIEW_FILE_UPDATE_KEY = "settings.profile.preview.file.update";
    private static final int MAX_PREVIEW_TEXT_LENGTH = 120;
    private static final String DEFAULT_EXPORT_FILENAME = "turboism-profile.zip";
    private static final int PREVIEW_WIDTH = 640;
    private static final int PREVIEW_HEIGHT = 480;
    private static final String KEYBINDING_SCOPE_NATIVE_KEY = "keybindings.scope.native";
    private static final String KEYBINDING_DISABLED_KEY = "keybindings.disabled";
    private static final String BOUND_VALUE_PREFIX = "BOUND:";
    private static final String DISABLED_VALUE = "DISABLED";
    private static final Map<String, String> SETTING_KEY_LABELS = Map.ofEntries(
            Map.entry(RuntimeConfigKeys.LOG_LEVEL, "settings.log-level"),
            Map.entry(RuntimeConfigKeys.MAX_LOG_STORAGE_MIB, "settings.max-log-storage-mib"),
            Map.entry(RuntimeConfigKeys.LOCALE, "settings.locale"),
            Map.entry(RuntimeConfigKeys.USE_TEXT_ICON, "settings.use-text-icon"),
            Map.entry(RuntimeConfigKeys.SAFE_MODE, "settings.safe-mode"),
            Map.entry(RuntimeConfigKeys.REDUCE_AUTO_BACKUP, "settings.cubism-jvm.disable-auto-backup"),
            Map.entry(
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH + "." + RuntimeConfigKeys.SKIP_UPDATE_CHECK,
                    "settings.skip-update"),
            Map.entry(
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH + "." + RuntimeConfigKeys.SKIP_SPLASH, "settings.skip-splash"),
            Map.entry(
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH + "." + RuntimeConfigKeys.SKIP_INFORMATION,
                    "settings.skip-information"),
            Map.entry(
                    RuntimeConfigKeys.HOOKS_STARTUP_PATH + "." + RuntimeConfigKeys.SEPARATE_EXPORT_SAVE_DIRECTORY,
                    "settings.separate-export-save-directory"),
            Map.entry(RuntimeConfigKeys.LAUNCHER_CUBISM_JVM_PATH, "settings.cubism-jvm"),
            Map.entry(RuntimeConfigKeys.LAUNCHER_GC_PATH, "settings.cubism-jvm.gc"),
            Map.entry(RuntimeConfigKeys.LAUNCHER_ZGC_PATH, "settings.cubism-jvm.gc.zgc"),
            Map.entry(RuntimeConfigKeys.LAUNCHER_MEMORY_PROFILE_PATH, "settings.cubism-jvm.memory-profile"));

    /** Tri-state user decision returned by the modal import conflict preview dialog. */
    enum PreviewDecision {
        APPLY,
        CANCEL,
        OPEN_PLUGIN_MARKET
    }

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final KeybindingService keybindings;
    private final Optional<Path> homeDirectory;
    private final Runnable openPluginMarket;
    private final BiConsumer<Window, Boolean> onImportApplied;
    private final Executor transferExecutor;
    private final BooleanSupplier isClosed;
    private final Consumer<Boolean> onBusyChanged;
    private final DialogHost dialogHost;
    private final AtomicBoolean transferInProgress = new AtomicBoolean();

    /** Dialog presentation seam for modal alerts and import preview confirmation on the EDT. */
    interface DialogHost {
        void showMessage(Window owner, String title, String message);

        void showError(Window owner, String title, String message);

        PreviewDecision confirmImportPreview(Window owner, ProfileBundle.ImportPreview preview);
    }

    ProfileTransferController(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Optional<Path> homeDirectory,
            final Runnable openPluginMarket,
            final Consumer<Window> onImportApplied,
            final Executor transferExecutor,
            final BooleanSupplier isClosed,
            final Consumer<Boolean> onBusyChanged) {
        this(
                i18n,
                plugins,
                keybindings,
                homeDirectory,
                openPluginMarket,
                adaptImportCallback(onImportApplied),
                transferExecutor,
                isClosed,
                onBusyChanged,
                null);
    }

    ProfileTransferController(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Optional<Path> homeDirectory,
            final Runnable openPluginMarket,
            final BiConsumer<Window, Boolean> onImportApplied,
            final Executor transferExecutor,
            final BooleanSupplier isClosed,
            final Consumer<Boolean> onBusyChanged) {
        this(
                i18n,
                plugins,
                keybindings,
                homeDirectory,
                openPluginMarket,
                onImportApplied,
                transferExecutor,
                isClosed,
                onBusyChanged,
                null);
    }

    ProfileTransferController(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Optional<Path> homeDirectory,
            final Runnable openPluginMarket,
            final Consumer<Window> onImportApplied,
            final Executor transferExecutor,
            final BooleanSupplier isClosed,
            final Consumer<Boolean> onBusyChanged,
            final DialogHost dialogHost) {
        this(
                i18n,
                plugins,
                keybindings,
                homeDirectory,
                openPluginMarket,
                adaptImportCallback(onImportApplied),
                transferExecutor,
                isClosed,
                onBusyChanged,
                dialogHost);
    }

    ProfileTransferController(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Optional<Path> homeDirectory,
            final Runnable openPluginMarket,
            final BiConsumer<Window, Boolean> onImportApplied,
            final Executor transferExecutor,
            final BooleanSupplier isClosed,
            final Consumer<Boolean> onBusyChanged,
            final DialogHost dialogHost) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.keybindings = Objects.requireNonNull(keybindings, "keybindings");
        this.homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        this.openPluginMarket = Objects.requireNonNull(openPluginMarket, "openPluginMarket");
        this.onImportApplied = Objects.requireNonNull(onImportApplied, "onImportApplied");
        this.transferExecutor = Objects.requireNonNull(transferExecutor, "transferExecutor");
        this.isClosed = Objects.requireNonNull(isClosed, "isClosed");
        this.onBusyChanged = Objects.requireNonNull(onBusyChanged, "onBusyChanged");
        this.dialogHost = dialogHost != null ? dialogHost : defaultDialogHost();
    }

    private static BiConsumer<Window, Boolean> adaptImportCallback(final Consumer<Window> callback) {
        Objects.requireNonNull(callback, "onImportApplied");
        return (owner, ignoredRestartRequired) -> callback.accept(owner);
    }

    private DialogHost defaultDialogHost() {
        return new DialogHost() {
            @Override
            public void showMessage(final Window owner, final String title, final String message) {
                CoreDialogs.message(owner, title, message);
            }

            @Override
            public void showError(final Window owner, final String title, final String message) {
                CoreDialogs.error(owner, title, message);
            }

            @Override
            public PreviewDecision confirmImportPreview(final Window owner, final ProfileBundle.ImportPreview preview) {
                return showPreviewDialog(owner, preview);
            }
        };
    }

    /** Reports whether an asynchronous profile export or import is currently in progress. */
    boolean isTransferInProgress() {
        return transferInProgress.get();
    }

    /** Opens a save chooser and exports the portable profile to `.zip` or `.json` off the EDT. */
    void exportProfileInteractive(final Window owner) {
        if (isClosed.getAsBoolean() || transferInProgress.get()) {
            return;
        }
        if (homeDirectory.isEmpty()) {
            dialogHost.showError(resolveDialogOwner(owner), text(COMMON_TURBOISM_KEY), text(HOME_UNAVAILABLE_KEY));
            return;
        }
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(text(EXPORT_DIALOG_TITLE_KEY));
        final FileNameExtensionFilter zipFilter = new FileNameExtensionFilter(text(FILTER_ZIP_KEY), "zip");
        final FileNameExtensionFilter jsonFilter = new FileNameExtensionFilter(text(FILTER_JSON_KEY), "json");
        chooser.addChoosableFileFilter(zipFilter);
        chooser.addChoosableFileFilter(jsonFilter);
        chooser.setFileFilter(zipFilter);
        chooser.setSelectedFile(new File(DEFAULT_EXPORT_FILENAME));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File selected = chooser.getSelectedFile();
        if (selected == null) {
            return;
        }
        final boolean wantsJson = chooser.getFileFilter() == jsonFilter
                || selected.getName().toLowerCase(Locale.ROOT).endsWith(".json");
        final String lowerName = selected.getName().toLowerCase(Locale.ROOT);
        if (wantsJson && !lowerName.endsWith(".json")) {
            selected = new File(selected.getParentFile(), selected.getName() + ".json");
        } else if (!wantsJson && !lowerName.endsWith(".zip")) {
            selected = new File(selected.getParentFile(), selected.getName() + ".zip");
        }
        exportProfileFromPath(owner, selected.toPath(), wantsJson);
    }

    /** Starts an asynchronous profile export to {@code destination} on the background serial lane. */
    boolean exportProfileFromPath(final Window owner, final Path destination, final boolean jsonFormat) {
        Objects.requireNonNull(destination, "destination");
        if (isClosed.getAsBoolean() || !tryBeginTransfer()) {
            return false;
        }
        try {
            transferExecutor.execute(() -> runExportOnWorker(owner, destination, jsonFormat));
            return true;
        } catch (RejectedExecutionException rejected) {
            finishTransfer();
            return false;
        }
    }

    /** Opens a file chooser, validates the bundle off the EDT, shows conflict preview, and commits on confirmation. */
    void importProfileInteractive(final Window owner) {
        if (isClosed.getAsBoolean() || transferInProgress.get()) {
            return;
        }
        if (homeDirectory.isEmpty()) {
            dialogHost.showError(resolveDialogOwner(owner), text(COMMON_TURBOISM_KEY), text(HOME_UNAVAILABLE_KEY));
            return;
        }
        final JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(text(IMPORT_DIALOG_TITLE_KEY));
        final FileNameExtensionFilter bothFilter = new FileNameExtensionFilter(text(FILTER_BOTH_KEY), "zip", "json");
        chooser.addChoosableFileFilter(bothFilter);
        chooser.setFileFilter(bothFilter);
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final File selected = chooser.getSelectedFile();
        if (selected == null) {
            return;
        }
        importProfileFromPath(owner, selected.toPath());
    }

    /**
     * Starts a two-stage asynchronous import for {@code source}: previews off the EDT, prompts for
     * confirmation on the EDT, and applies off the EDT before notifying the UI.
     */
    boolean importProfileFromPath(final Window owner, final Path source) {
        Objects.requireNonNull(source, "source");
        if (isClosed.getAsBoolean() || !tryBeginTransfer()) {
            return false;
        }
        try {
            transferExecutor.execute(() -> runPreviewOnWorker(owner, source));
            return true;
        } catch (RejectedExecutionException rejected) {
            finishTransfer();
            return false;
        }
    }

    private void runExportOnWorker(final Window owner, final Path destination, final boolean jsonFormat) {
        boolean handedOff = false;
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            Exception failure = null;
            try {
                exportProfile(destination, jsonFormat);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final Exception capturedFailure = failure;
            CoreDialogs.onEdt(() -> completeExportOnEdt(owner, destination, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void completeExportOnEdt(final Window owner, final Path destination, final Exception failure) {
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            final Window dialogOwner = resolveDialogOwner(owner);
            if (failure == null) {
                dialogHost.showMessage(
                        dialogOwner,
                        text(COMMON_TURBOISM_KEY),
                        text(EXPORT_SUCCESS_KEY) + "\n" + destination.toAbsolutePath());
            } else {
                dialogHost.showError(
                        dialogOwner, text(COMMON_TURBOISM_KEY), localizedFailureMessage(EXPORT_FAILED_KEY, failure));
            }
        } finally {
            finishTransfer();
        }
    }

    private void runPreviewOnWorker(final Window owner, final Path source) {
        boolean handedOff = false;
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            ProfileBundle.ImportPreview preview = null;
            Exception failure = null;
            try {
                preview = previewImport(source);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final ProfileBundle.ImportPreview capturedPreview = preview;
            final Exception capturedFailure = failure;
            CoreDialogs.onEdt(() -> handlePreviewResultOnEdt(owner, capturedPreview, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void handlePreviewResultOnEdt(
            final Window owner, final ProfileBundle.ImportPreview preview, final Exception failure) {
        boolean handedOffToApply = false;
        boolean openMarketAfterRelease = false;
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            final Window dialogOwner = resolveDialogOwner(owner);
            if (failure != null) {
                dialogHost.showError(
                        dialogOwner, text(COMMON_TURBOISM_KEY), localizedFailureMessage(IMPORT_FAILED_KEY, failure));
                return;
            }
            final PreviewDecision decision = dialogHost.confirmImportPreview(dialogOwner, preview);
            if (isClosed.getAsBoolean()) {
                return;
            }
            if (decision == PreviewDecision.OPEN_PLUGIN_MARKET) {
                openMarketAfterRelease = true;
            } else if (decision == PreviewDecision.APPLY) {
                try {
                    transferExecutor.execute(() -> runApplyOnWorker(owner, preview));
                    handedOffToApply = true;
                } catch (RejectedExecutionException rejected) {
                    // Host closed or executor shut down between preview and apply; finally releases busy state
                    // silently.
                }
            }
        } finally {
            if (!handedOffToApply) {
                finishTransfer();
            }
        }
        if (openMarketAfterRelease && !isClosed.getAsBoolean()) {
            CoreDialogs.onEdt(() -> {
                if (!isClosed.getAsBoolean()) {
                    openPluginMarket.run();
                }
            });
        }
    }

    private void runApplyOnWorker(final Window owner, final ProfileBundle.ImportPreview preview) {
        boolean handedOff = false;
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            Exception failure = null;
            try {
                applyImport(preview);
            } catch (IOException | RuntimeException ex) {
                failure = ex;
            }
            final Exception capturedFailure = failure;
            CoreDialogs.onEdt(() -> completeImportOnEdt(owner, preview, capturedFailure));
            handedOff = true;
        } finally {
            if (!handedOff) {
                finishTransfer();
            }
        }
    }

    private void completeImportOnEdt(
            final Window owner, final ProfileBundle.ImportPreview preview, final Exception failure) {
        try {
            if (isClosed.getAsBoolean()) {
                return;
            }
            if (failure != null) {
                dialogHost.showError(
                        resolveDialogOwner(owner),
                        text(COMMON_TURBOISM_KEY),
                        localizedFailureMessage(IMPORT_FAILED_KEY, failure));
                return;
            }
            onImportApplied.accept(owner, preview.restartRequired());
            dialogHost.showMessage(
                    resolveDialogOwner(owner),
                    text(COMMON_TURBOISM_KEY),
                    text(preview.restartRequired() ? IMPORT_SUCCESS_RESTART_KEY : IMPORT_SUCCESS_KEY));
        } finally {
            finishTransfer();
        }
    }

    private boolean tryBeginTransfer() {
        if (!transferInProgress.compareAndSet(false, true)) {
            return false;
        }
        CoreDialogs.onEdt(() -> {
            if (!isClosed.getAsBoolean()) {
                onBusyChanged.accept(true);
            }
        });
        return true;
    }

    private void finishTransfer() {
        transferInProgress.set(false);
        if (!isClosed.getAsBoolean()) {
            CoreDialogs.onEdt(() -> {
                if (!isClosed.getAsBoolean()) {
                    onBusyChanged.accept(false);
                }
            });
        }
    }

    private static Window resolveDialogOwner(final Window owner) {
        if (owner != null && owner.isDisplayable()) {
            return owner;
        }
        return CoreDialogs.owner();
    }

    /** Exports the current profile directly to {@code destination} (package-private test seam). */
    ProfileBundle exportProfile(final Path destination, final boolean jsonFormat) throws IOException {
        final Path home = requireHome();
        final ProfileBundleService service = new ProfileBundleService(home, ignored -> {});
        final ProfileBundle.KeybindingDelta delta = readCurrentKeybindings(home);
        return jsonFormat ? service.exportToJson(destination, delta) : service.exportToZip(destination, delta);
    }

    /** Validates and computes a conflict preview for {@code source} without writing to disk. */
    ProfileBundle.ImportPreview previewImport(final Path source) throws IOException {
        final Path home = requireHome();
        final ProfileBundleService service = new ProfileBundleService(home, ignored -> {});
        return service.previewImport(source, readCurrentKeybindings(home), plugins.plugins());
    }

    /** Commits a previously computed {@link ProfileBundle.ImportPreview} atomically. */
    void applyImport(final ProfileBundle.ImportPreview preview) throws IOException {
        final Path home = requireHome();
        final ProfileBundleService service = new ProfileBundleService(home, ignored -> {});
        service.applyImport(preview, delta -> writeKeybindings(home, delta));
    }

    /** Builds the conflict preview dialog (package-private for UI verification and screenshot tests). */
    JDialog createPreviewDialog(
            final Window owner, final ProfileBundle.ImportPreview preview, final PreviewDecision[] decision) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, text(PREVIEW_TITLE_KEY), true);
        dialog.setLayout(new BorderLayout(0, 8));
        dialog.setSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        dialog.setMinimumSize(new Dimension(520, 360));
        dialog.setResizable(true);

        final JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        if (preview.restartRequired()) {
            final ShellThemeTokens.BadgeColors restartColors = ShellThemeTokens.hotReloadRestartBadge();
            final JPanel banner = new JPanel(new BorderLayout());
            banner.setBackground(restartColors.background());
            banner.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(restartColors.border()),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)));
            final JLabel notice = new JLabel("<html><body style='width: 500px'>"
                    + escapeHtml(text(PREVIEW_RESTART_NOTICE_KEY))
                    + "</body></html>");
            notice.setForeground(restartColors.foreground());
            notice.setFont(notice.getFont().deriveFont(Font.BOLD));
            banner.add(notice, BorderLayout.CENTER);
            content.add(banner, BorderLayout.NORTH);
        }

        final JTextArea summary = new JTextArea(formatPreviewSummary(preview));
        summary.setEditable(false);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        summary.setCaretPosition(0);
        final JScrollPane scroll = new JScrollPane(summary);
        scroll.setPreferredSize(new Dimension(PREVIEW_WIDTH - 40, PREVIEW_HEIGHT - 160));
        content.add(scroll, BorderLayout.CENTER);

        if (!preview.missingPlugins().isEmpty()) {
            final JPanel missingRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            final JButton marketButton = new JButton(text(PREVIEW_OPEN_MARKET_KEY));
            marketButton.addActionListener(ignored -> {
                decision[0] = PreviewDecision.OPEN_PLUGIN_MARKET;
                dialog.setVisible(false);
            });
            missingRow.add(marketButton);
            content.add(missingRow, BorderLayout.SOUTH);
        }

        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        final JButton cancelButton = new JButton(text(PREVIEW_CANCEL_KEY));
        cancelButton.addActionListener(ignored -> {
            decision[0] = PreviewDecision.CANCEL;
            dialog.setVisible(false);
        });
        final JButton applyButton = new JButton(text(PREVIEW_APPLY_KEY));
        applyButton.setEnabled(preview.hasChanges());
        applyButton.addActionListener(ignored -> {
            decision[0] = PreviewDecision.APPLY;
            dialog.setVisible(false);
        });
        footer.add(cancelButton);
        footer.add(applyButton);

        dialog.add(content, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(preview.hasChanges() ? applyButton : cancelButton);
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    /** Formats a human-readable localized conflict preview summary for the modal text area. */
    String formatPreviewSummary(final ProfileBundle.ImportPreview preview) {
        final StringBuilder out = new StringBuilder();
        if (!preview.hasChanges()
                && preview.missingPlugins().isEmpty()
                && preview.skippedPluginEntries().isEmpty()) {
            out.append(text(PREVIEW_NO_CHANGES_KEY));
            return out.toString();
        }
        if (!preview.settingChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_SETTINGS_KEY) + " ("
                            + preview.settingChanges().size() + ")");
            for (ProfileBundle.SettingDiff diff : preview.settingChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(localizeSettingKey(diff.key())))
                        .append(": ")
                        .append(displayValue(diff.currentValue()))
                        .append(" → ")
                        .append(displayValue(diff.incomingValue()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.keybindingChanges().isEmpty()) {
            final KeybindingLabelResolver keybindingResolver = new KeybindingLabelResolver(preview);
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_KEYBINDINGS_KEY) + " ("
                            + preview.keybindingChanges().size() + ")");
            for (ProfileBundle.KeybindingDiff diff : preview.keybindingChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(keybindingResolver.resolve(diff.key())))
                        .append(": ")
                        .append(displayKeybindingValue(diff.currentValue()))
                        .append(" → ")
                        .append(displayKeybindingValue(diff.incomingValue()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.pluginStateChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_PLUGINS_KEY) + " ("
                            + preview.pluginStateChanges().size() + ")");
            for (ProfileBundle.PluginStateDiff diff : preview.pluginStateChanges()) {
                out.append("  • ")
                        .append(sanitizePreviewText(diff.displayName()))
                        .append(" (")
                        .append(sanitizePreviewText(diff.pluginId()))
                        .append("): ")
                        .append(stateLabel(diff.currentEnabled()))
                        .append(" → ")
                        .append(stateLabel(diff.incomingEnabled()))
                        .append('\n');
            }
            out.append('\n');
        }
        if (!preview.pluginFileChanges().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_PLUGIN_FILES_KEY) + " ("
                            + preview.pluginFileChanges().size() + ")");
            for (ProfileBundle.PluginFileDiff diff : preview.pluginFileChanges()) {
                final String actionLabel = diff.action() == ProfileBundle.PluginFileAction.ADD
                        ? text(PREVIEW_FILE_ADD_KEY)
                        : text(PREVIEW_FILE_UPDATE_KEY);
                out.append("  • [")
                        .append(actionLabel)
                        .append("] ")
                        .append(sanitizePreviewText(diff.relativePath()))
                        .append('\n');
                for (ProfileBundle.PluginFileKeyDiff keyDiff : diff.keyChanges()) {
                    out.append("      - ")
                            .append(sanitizePreviewText(keyDiff.key()))
                            .append(": ")
                            .append(displayPluginKeyValue(keyDiff.key(), keyDiff.currentValue()))
                            .append(" → ")
                            .append(displayPluginKeyValue(keyDiff.key(), keyDiff.incomingValue()))
                            .append('\n');
                }
            }
            out.append('\n');
        }
        if (!preview.skippedPluginEntries().isEmpty()) {
            appendHeading(
                    out,
                    resolveLocalizedOrFallback(
                                    PREVIEW_SECTION_SKIPPED_PLUGIN_ITEMS_KEY, "Skipped Non-Portable / Sensitive Items")
                            + " ("
                            + preview.skippedPluginEntries().size()
                            + ")");
            for (ProfileBundle.SkippedPluginEntry skipped : preview.skippedPluginEntries()) {
                out.append("  • ").append(sanitizePreviewText(skipped.relativePath()));
                if (!skipped.key().isEmpty()) {
                    out.append(" [").append(sanitizePreviewText(skipped.key())).append(']');
                }
                out.append(" (").append(localizeSkippedReason(skipped.reason())).append(")\n");
            }
            out.append('\n');
        }
        if (!preview.missingPlugins().isEmpty()) {
            appendHeading(
                    out,
                    text(PREVIEW_SECTION_MISSING_KEY) + " ("
                            + preview.missingPlugins().size() + ")");
            for (String pluginId : preview.missingPlugins()) {
                out.append("  • ").append(sanitizePreviewText(pluginId)).append('\n');
            }
        }
        return out.toString().trim();
    }

    /** Resolves a portable runtime config key path to a localized user-facing label, or returns {@code rawKey}. */
    String localizeSettingKey(final String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return "";
        }
        final String directI18nKey = SETTING_KEY_LABELS.get(rawKey);
        if (directI18nKey != null) {
            return resolveLocalizedOrFallback(directI18nKey, rawKey);
        }
        final String optimizationKey = rawKey.startsWith(RuntimeConfigKeys.LAUNCHER + ".")
                ? rawKey.substring(RuntimeConfigKeys.LAUNCHER.length() + 1)
                : rawKey;
        final Optional<Optimization> optimization = OptimizationCatalog.byKey(optimizationKey);
        if (optimization.isPresent() && !optimization.orElseThrow().labelKey().isBlank()) {
            return resolveLocalizedOrFallback(optimization.orElseThrow().labelKey(), rawKey);
        }
        return rawKey;
    }

    private PreviewDecision showPreviewDialog(final Window owner, final ProfileBundle.ImportPreview preview) {
        final PreviewDecision[] decision = {PreviewDecision.CANCEL};
        final JDialog dialog = createPreviewDialog(owner, preview, decision);
        dialog.setVisible(true);
        dialog.dispose();
        return decision[0];
    }

    private Path requireHome() {
        return homeDirectory.orElseThrow(() -> new IllegalStateException(text(HOME_UNAVAILABLE_KEY)));
    }

    private ProfileBundle.KeybindingDelta readCurrentKeybindings(final Path home) {
        final KeybindingStore.Snapshot snapshot = keybindings instanceof RuntimeKeybindingService runtime
                ? runtime.exportDeltaSnapshot()
                : keybindingStoreFor(home).load();
        return fromStoreSnapshot(snapshot);
    }

    private void writeKeybindings(final Path home, final ProfileBundle.KeybindingDelta delta) throws IOException {
        final KeybindingStore.Snapshot snapshot = toStoreSnapshot(delta);
        if (keybindings instanceof RuntimeKeybindingService runtime) {
            runtime.importDeltaSnapshot(snapshot);
        } else {
            keybindingStoreFor(home).save(snapshot);
        }
    }

    private static KeybindingStore keybindingStoreFor(final Path home) {
        return new KeybindingStore(home.resolve("state").resolve("runtime").resolve("keybindings.properties"));
    }

    private static ProfileBundle.KeybindingDelta fromStoreSnapshot(final KeybindingStore.Snapshot snapshot) {
        final List<ProfileBundle.CustomNativeEntry> customs =
                new ArrayList<>(snapshot.customs().size());
        for (KeybindingStore.CustomNative custom : snapshot.customs()) {
            customs.add(new ProfileBundle.CustomNativeEntry(
                    custom.id(), custom.label(), custom.nativeStroke(), custom.order()));
        }
        return new ProfileBundle.KeybindingDelta(
                snapshot.pluginStates(), snapshot.nativeStates(), snapshot.nativeKeyOverrides(), customs);
    }

    private static KeybindingStore.Snapshot toStoreSnapshot(final ProfileBundle.KeybindingDelta delta) {
        final List<KeybindingStore.CustomNative> customs =
                new ArrayList<>(delta.customs().size());
        for (ProfileBundle.CustomNativeEntry custom : delta.customs()) {
            customs.add(new KeybindingStore.CustomNative(
                    custom.id(), custom.label(), custom.nativeStroke(), custom.order()));
        }
        return new KeybindingStore.Snapshot(
                delta.pluginStates(), delta.nativeStates(), delta.nativeKeyOverrides(), customs, List.of());
    }

    private String localizedFailureMessage(final String fallbackKey, final Exception failure) {
        if (failure instanceof ProfileBundle.ValidationException validation) {
            final String key = "settings.profile.error."
                    + validation.errorCode().toLowerCase(Locale.ROOT).replace('_', '-');
            final String localized = text(key);
            if (!localized.equals(key)) {
                return localized;
            }
        }
        return text(fallbackKey);
    }

    private String stateLabel(final boolean enabled) {
        return text(enabled ? PREVIEW_STATE_ENABLED_KEY : PREVIEW_STATE_DISABLED_KEY);
    }

    private String displayValue(final String value) {
        return value == null || value.isBlank() ? text(PREVIEW_UNSET_KEY) : sanitizePreviewText(value);
    }

    private String displayPluginKeyValue(final String key, final String value) {
        if (value == null || value.isBlank()) {
            return text(PREVIEW_UNSET_KEY);
        }
        if (ProfileBundleService.isSecretKeyName(key)) {
            return resolveLocalizedOrFallback(PREVIEW_REDACTED_KEY, "[redacted]");
        }
        return sanitizePreviewText(value);
    }

    private String localizeSkippedReason(final String reason) {
        return switch (reason) {
            case ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_UNDECLARED_KEY, "undeclared non-portable file");
            case ProfileBundle.SkippedPluginEntry.REASON_NON_PORTABLE_KEY ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_NON_PORTABLE_KEY, "non-portable setting");
            case ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_SENSITIVE_KEY, "sensitive or high-risk setting");
            case ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE ->
                resolveLocalizedOrFallback(PREVIEW_SKIPPED_REASON_MALFORMED_KEY, "unreadable configuration file");
            default -> sanitizePreviewText(reason);
        };
    }

    private String displayKeybindingValue(final String value) {
        if (value == null || value.isBlank()) {
            return text(PREVIEW_UNSET_KEY);
        }
        if (DISABLED_VALUE.equals(value)) {
            return resolveLocalizedOrFallback(KEYBINDING_DISABLED_KEY, value);
        }
        if (value.startsWith(BOUND_VALUE_PREFIX) && value.length() > BOUND_VALUE_PREFIX.length()) {
            return sanitizePreviewText(value.substring(BOUND_VALUE_PREFIX.length()));
        }
        return sanitizePreviewText(value);
    }

    /** Escapes control characters and bounds text length so hostile or huge values cannot break preview layout. */
    static String sanitizePreviewText(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        final StringBuilder escaped = new StringBuilder(Math.min(raw.length(), MAX_PREVIEW_TEXT_LENGTH + 8));
        for (int i = 0; i < raw.length(); i++) {
            final char ch = raw.charAt(i);
            if (ch == '\r') {
                escaped.append("\\r");
            } else if (ch == '\n') {
                escaped.append("\\n");
            } else if (ch == '\t') {
                escaped.append("\\t");
            } else if (Character.isISOControl(ch)) {
                escaped.append('?');
            } else {
                escaped.append(ch);
            }
            if (escaped.length() > MAX_PREVIEW_TEXT_LENGTH) {
                escaped.setLength(MAX_PREVIEW_TEXT_LENGTH);
                escaped.append('…');
                break;
            }
        }
        return escaped.toString();
    }

    private String resolveLocalizedOrFallback(final String i18nKey, final String fallback) {
        final String localized = text(i18nKey);
        return localized == null || localized.isBlank() || localized.equals(i18nKey) ? fallback : localized;
    }

    private final class KeybindingLabelResolver {
        private final Map<String, KeybindingService.Row> rowsById = new HashMap<>();
        private final Map<String, KeybindingService.Row> pluginRowsByPair = new HashMap<>();
        private final Map<String, String> pluginNamesById = new HashMap<>();
        private final Map<String, String> customLabelsById = new HashMap<>();

        private KeybindingLabelResolver(final ProfileBundle.ImportPreview preview) {
            for (KeybindingService.Row row : keybindings.snapshot()) {
                rowsById.put(row.id(), row);
                if (row.scope() == KeybindingService.Scope.PLUGIN
                        && !row.pluginId().isBlank()
                        && !row.actionId().isBlank()) {
                    pluginRowsByPair.put(row.pluginId() + "/" + row.actionId(), row);
                }
            }
            for (CorePluginManagement.PluginInfo info : plugins.plugins()) {
                if (!info.id().isBlank() && !info.name().isBlank()) {
                    pluginNamesById.put(info.id(), info.name());
                }
            }
            for (ProfileBundle.CustomNativeEntry custom :
                    preview.bundle().keybindings().customs()) {
                if (!custom.id().isBlank() && !custom.label().isBlank()) {
                    customLabelsById.put(custom.id(), custom.label());
                }
            }
        }

        private String resolve(final String rawKey) {
            if (rawKey == null || rawKey.isBlank()) {
                return "";
            }
            if (rawKey.startsWith("plugin:")) {
                final String target = rawKey.substring("plugin:".length());
                final KeybindingService.Row row = pluginRowsByPair.get(target);
                if (row != null && !row.label().isBlank()) {
                    return row.owner().isBlank() ? row.label() : row.owner() + " / " + row.label();
                }
                final int slash = target.indexOf('/');
                if (slash > 0 && slash < target.length() - 1) {
                    final String pluginId = target.substring(0, slash);
                    final String actionId = target.substring(slash + 1);
                    final String pluginName = pluginNamesById.get(pluginId);
                    if (pluginName != null) {
                        return pluginName + " / " + actionId;
                    }
                }
                return rawKey;
            }
            if (rawKey.startsWith("native:") || rawKey.startsWith("nativeKey:")) {
                final String rowId = rawKey.substring(rawKey.indexOf(':') + 1);
                final KeybindingService.Row row = rowsById.get(rowId);
                if (row != null && !row.label().isBlank()) {
                    final String scopeLabel = resolveLocalizedOrFallback(KEYBINDING_SCOPE_NATIVE_KEY, "Native");
                    return scopeLabel + " / " + row.label();
                }
                return rawKey;
            }
            if (rawKey.startsWith("custom:")) {
                final String customId = rawKey.substring("custom:".length());
                final KeybindingService.Row row = rowsById.get(customId);
                final String label =
                        row != null && !row.label().isBlank() ? row.label() : customLabelsById.get(customId);
                if (label != null && !label.isBlank()) {
                    final String scopeLabel = resolveLocalizedOrFallback(KEYBINDING_SCOPE_NATIVE_KEY, "Native");
                    return scopeLabel + " / " + label;
                }
                return rawKey;
            }
            return rawKey;
        }
    }

    private static void appendHeading(final StringBuilder out, final String heading) {
        out.append(heading).append('\n');
    }

    private static String escapeHtml(final String raw) {
        return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private String text(final String key) {
        return i18n.text(key);
    }
}
