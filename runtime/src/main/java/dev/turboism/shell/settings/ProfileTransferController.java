package dev.turboism.shell.settings;

import dev.turboism.config.ProfileBundle;
import dev.turboism.config.ProfileBundleService;
import dev.turboism.config.RuntimeConfigKeys;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.keybinding.KeybindingStore;
import dev.turboism.keybinding.RuntimeKeybindingService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.CoreDialogs;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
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
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Coordinates profile export, validation, conflict preview modal display, and atomic import
 * from the Settings Maintenance tab.
 */
public final class ProfileTransferController {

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
    private static final String PREVIEW_SKIPPED_REASON_UNDECLARED_KEY =
            "settings.profile.preview.skipped.reason.undeclared";
    private static final String PREVIEW_SKIPPED_REASON_NON_PORTABLE_KEY =
            "settings.profile.preview.skipped.reason.non-portable";
    private static final String PREVIEW_SKIPPED_REASON_SENSITIVE_KEY =
            "settings.profile.preview.skipped.reason.sensitive";
    private static final String PREVIEW_SKIPPED_REASON_MALFORMED_KEY =
            "settings.profile.preview.skipped.reason.malformed";
    private static final String DEFAULT_EXPORT_FILENAME = "turboism-profile.zip";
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
    private final ProfilePreviewPresenter previewPresenter;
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
        this.previewPresenter =
                new ProfilePreviewPresenter(this.i18n, this.plugins, this.keybindings, SETTING_KEY_LABELS);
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
        return previewPresenter.createPreviewDialog(owner, preview, decision);
    }

    /** Formats a human-readable localized conflict preview summary for the modal text area. */
    String formatPreviewSummary(final ProfileBundle.ImportPreview preview) {
        return previewPresenter.formatPreviewSummary(preview);
    }

    /** Resolves a portable runtime config key path to a localized user-facing label, or returns {@code rawKey}. */
    String localizeSettingKey(final String rawKey) {
        return previewPresenter.localizeSettingKey(rawKey);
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

    /** Escapes control characters and bounds text length so hostile or huge values cannot break preview layout. */
    static String sanitizePreviewText(final String raw) {
        return ProfilePreviewPresenter.sanitizePreviewText(raw);
    }

    private String text(final String key) {
        return i18n.text(key);
    }
}
