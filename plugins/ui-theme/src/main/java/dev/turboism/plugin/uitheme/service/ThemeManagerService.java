package dev.turboism.plugin.uitheme.service;

import dev.turboism.plugin.uitheme.domain.BuiltinThemeCatalog;
import dev.turboism.plugin.uitheme.domain.ThemeBase;
import dev.turboism.plugin.uitheme.domain.ThemePackageData;
import dev.turboism.plugin.uitheme.domain.ThemePackageMetadata;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.ThemeItem;
import dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.ThemeKind;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Unified theme selection window and package workflow. */
public final class ThemeManagerService {

    private final UiHostCapabilityService uiHost;
    private final BuiltinThemeAppearanceService builtins;
    private final ThemePackageRepository repository;
    private final ThemePackageTransferService transfer;
    private final ThemeSelectionService selection;
    private final ThemeSelectionConfig selectionConfig;
    private final PluginLogger logger;
    private final PluginLocalization localization;
    private final ThemeEditorService editor;
    private final ThemeManagerDialog.DialogFactory dialogFactory;

    private final AtomicBoolean dialogOpen = new AtomicBoolean();
    private volatile ThemeManagerDialog activeDialog;
    private volatile List<ThemePackageData> cachedThemes = List.of();

    public ThemeManagerService(
            final UiHostCapabilityService uiHost,
            final BuiltinThemeAppearanceService builtins,
            final ThemePackageRepository repository,
            final ThemePackageTransferService transfer,
            final ThemeSelectionService selection,
            final ThemeSelectionConfig selectionConfig,
            final PluginLogger logger,
            final PluginLocalization localization,
            final ThemeEditorService editor) {
        this(
                uiHost,
                builtins,
                repository,
                transfer,
                selection,
                selectionConfig,
                logger,
                localization,
                editor,
                TurboismWindowFactory::dialog);
    }

    ThemeManagerService(
            final UiHostCapabilityService uiHost,
            final BuiltinThemeAppearanceService builtins,
            final ThemePackageRepository repository,
            final ThemePackageTransferService transfer,
            final ThemeSelectionService selection,
            final ThemeSelectionConfig selectionConfig,
            final PluginLogger logger,
            final PluginLocalization localization,
            final ThemeEditorService editor,
            final ThemeManagerDialog.DialogFactory dialogFactory) {
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.builtins = Objects.requireNonNull(builtins, "builtins");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.transfer = Objects.requireNonNull(transfer, "transfer");
        this.selection = Objects.requireNonNull(selection, "selection");
        this.selectionConfig = Objects.requireNonNull(selectionConfig, "selectionConfig");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.editor = Objects.requireNonNull(editor, "editor");
        this.dialogFactory = Objects.requireNonNull(dialogFactory, "dialogFactory");
    }

    /** Rebuilds the theme list off the action path; called on enable and after package changes. */
    public void refreshCache() {
        cachedThemes = themes();
        refreshOpenDialog(null);
    }

    /** Opens the non-blocking theme manager window. The window owns all theme workflows. */
    public void open() {
        if (!dialogOpen.compareAndSet(false, true)) {
            final ThemeManagerDialog existing = activeDialog;
            if (existing != null) {
                final List<ThemeItem> items = items(compatibleThemes(cachedThemes));
                ThemeManagerDialog.runOnEdt(() -> {
                    existing.updateItems(items, null);
                    existing.showDialog();
                });
            }
            return;
        }
        final List<ThemeItem> items = items(compatibleThemes(cachedThemes));
        final String selected = selectionConfig
                .selectedThemeId()
                .filter(id -> items.stream().anyMatch(item -> item.id().equals(id)))
                .orElse(ThemeSelectionConfig.NATIVE_ID);
        final UiHostColorMode colorMode = uiHost.currentColorMode();
        ThemeManagerDialog.runOnEdt(() -> {
            final Optional<ThemeManagerDialog> created = ThemeManagerDialog.create(
                    dialogFactory, activeOwner(), localization, colorMode, createDialogActions());
            if (created.isEmpty()) {
                dialogOpen.set(false);
                return;
            }
            final ThemeManagerDialog dialog = created.orElseThrow();
            activeDialog = dialog;
            dialog.updateItems(items, selected);
            dialog.showDialog();
        });
    }

    private ThemeManagerDialog.Actions createDialogActions() {
        return new ThemeManagerDialog.Actions() {
            @Override
            public void onApply(final String themeId) {
                runAsync(() -> applyOption(themeId));
            }

            @Override
            public void onNewTheme() {
                runAsync(editor::openNew);
            }

            @Override
            public void onEditTheme(final String themeId) {
                runAsync(() -> editOption(themeId));
            }

            @Override
            public void onImportPackage() {
                runAsync(ThemeManagerService.this::importPackage);
            }

            @Override
            public void onExportTheme(final String themeId) {
                runAsync(() -> exportSelected(themeId));
            }

            @Override
            public void onDeleteTheme(final String themeId) {
                runAsync(() -> deleteSelected(themeId));
            }

            @Override
            public void onOpenDirectory() {
                runAsync(ThemeManagerService.this::openThemeDirectory);
            }

            @Override
            public void onReload() {
                runAsync(ThemeManagerService.this::refreshCache);
            }

            @Override
            public void onClose() {
                activeDialog = null;
                dialogOpen.set(false);
            }
        };
    }

    private void runAsync(final Runnable work) {
        final Thread thread = new Thread(work, "ui-theme-manager-op");
        thread.setDaemon(true);
        thread.start();
    }

    private static Window activeOwner() {
        for (Window window : Window.getWindows()) {
            if (window.isActive()) {
                return window;
            }
        }
        return null;
    }

    /** Filters the cached themes to those compatible with the active Cubism color mode. */
    private List<ThemePackageData> compatibleThemes(final List<ThemePackageData> themes) {
        final UiHostColorMode mode = uiHost.currentColorMode();
        return themes.stream()
                .filter(theme -> compatible(theme.metadata().base(), mode))
                .toList();
    }

    private static boolean compatible(final ThemeBase base, final UiHostColorMode mode) {
        return switch (base) {
            case ANY -> true;
            case LIGHT -> mode == UiHostColorMode.LIGHT;
            case DARK -> mode == UiHostColorMode.DARK;
        };
    }

    List<ThemeItem> items(final List<ThemePackageData> themes) {
        final List<ThemeItem> result = new ArrayList<>();
        result.add(nativeItem());
        final List<ThemeItem> builtinItems = new ArrayList<>();
        final List<ThemeItem> customItems = new ArrayList<>();
        for (ThemePackageData theme : themes) {
            final ThemeItem item = toThemeItem(theme);
            if (item.kind() == ThemeKind.BUILTIN) {
                builtinItems.add(item);
            } else {
                customItems.add(item);
            }
        }
        result.addAll(builtinItems);
        result.addAll(customItems);
        return List.copyOf(result);
    }

    private void refreshOpenDialog(final String preferredSelectionId) {
        final ThemeManagerDialog dialog = activeDialog;
        if (dialog == null) {
            return;
        }
        final List<ThemeItem> items = items(compatibleThemes(cachedThemes));
        ThemeManagerDialog.runOnEdt(() -> dialog.updateItems(items, preferredSelectionId));
    }

    /**
     * Imports a theme archive the user picks and saves it as a new user package.
     *
     * <p>Never overwrites: the save is attempted with replace disabled, so an id that already exists is
     * reported as a conflict and the stored package is left alone. Cancellation and every failure are
     * reported as status notifications and inline banner updates rather than thrown. The in-memory theme
     * cache and open dialog are refreshed after the attempt.
     */
    public void importPackage() {
        final ThemePackageTransferService.ImportResult imported = transfer.importPackage();
        switch (imported.outcome()) {
            case CANCELED -> {
                notify("ui-theme.package.import.canceled", "INFO", localization.text("theme.package.importCanceled"));
                return;
            }
            case UNAVAILABLE -> {
                notify(
                        "ui-theme.package.import.unavailable",
                        "WARNING",
                        localization.format(
                                "theme.package.importFailed",
                                diagnosticReason(
                                        imported.diagnosticId(),
                                        imported.outcome().name())));
                return;
            }
            case INVALID -> {
                notify(
                        "ui-theme.package.import.invalid",
                        "WARNING",
                        localization.format(
                                "theme.package.importInvalid",
                                diagnosticReason(
                                        imported.diagnosticId(),
                                        imported.outcome().name())));
                return;
            }
            case FAILED -> {
                notify(
                        "ui-theme.package.import.failed",
                        "WARNING",
                        localization.format(
                                "theme.package.importFailed",
                                diagnosticReason(
                                        imported.diagnosticId(),
                                        imported.outcome().name())));
                return;
            }
            case IMPORTED -> {
                // Proceed to save below.
            }
        }
        final ThemePackageData theme = imported.theme().orElseThrow();
        final ThemePackageRepository.SaveResult saved = repository.save(theme, false);
        cachedThemes = themes();
        switch (saved.outcome()) {
            case SAVED -> {
                refreshOpenDialog(theme.metadata().id());
                notify(
                        "ui-theme.package.import.saved",
                        "INFO",
                        localization.format(
                                "theme.package.imported", theme.metadata().name()));
            }
            case CONFLICT -> {
                refreshOpenDialog(null);
                notify(
                        "ui-theme.package.import.conflict",
                        "WARNING",
                        localization.text("theme.package.importConflict"));
            }
            case FAILED -> {
                refreshOpenDialog(null);
                notify(
                        "ui-theme.package.import.save-failed",
                        "WARNING",
                        localization.format(
                                "theme.package.importFailed",
                                diagnosticReason(
                                        saved.diagnosticId(), saved.outcome().name())));
            }
        }
    }

    /**
     * Exports one theme to a file the user picks.
     *
     * @param windowOptionId the theme id chosen in the manager window; when {@code null} or unknown,
     *     the persisted selection is used instead, and having neither is reported as a warning
     *     notification rather than thrown
     */
    public void exportSelected(final String windowOptionId) {
        final Optional<ThemePackageData> selected = Optional.ofNullable(windowOptionId)
                .filter(id -> !ThemeSelectionConfig.NATIVE_ID.equals(id))
                .flatMap(this::find)
                .or(() -> selectionConfig.selectedThemeId().flatMap(this::find));
        if (selected.isEmpty()) {
            notify(
                    "ui-theme.package.export.no-selection",
                    "WARNING",
                    localization.text("theme.package.exportNoSelection"));
            return;
        }
        final ThemePackageData theme = selected.orElseThrow();
        final ThemePackageTransferService.ExportResult exported = transfer.exportPackage(theme);
        final String id = "ui-theme.package.export." + exported.outcome().name().toLowerCase(Locale.ROOT);
        switch (exported.outcome()) {
            case EXPORTED ->
                notify(
                        id,
                        "INFO",
                        localization.format(
                                "theme.package.exported", theme.metadata().name()));
            case CANCELED -> notify(id, "INFO", localization.text("theme.package.exportCanceled"));
            case UNAVAILABLE, FAILED ->
                notify(
                        id,
                        "WARNING",
                        localization.format(
                                "theme.package.exportFailed",
                                diagnosticReason(
                                        exported.diagnosticId(),
                                        exported.outcome().name())));
        }
    }

    /**
     * Deletes one user theme package after localized user confirmation, first restoring the native
     * appearance when the package being deleted is the one currently applied.
     *
     * <p>Reviewed built-in themes and the native entry are refused. Declining confirmation cancels
     * without side effects. Having nothing selected is a warning notification, not a failure.
     *
     * @param windowOptionId the theme id chosen in the manager window; when {@code null} the persisted
     *     selection is used instead
     */
    public void deleteSelected(final String windowOptionId) {
        final Optional<String> selected = Optional.ofNullable(windowOptionId)
                .filter(id -> !id.isBlank())
                .or(() -> selectionConfig.selectedThemeId());
        if (selected.isEmpty() || ThemeSelectionConfig.NATIVE_ID.equals(selected.orElseThrow())) {
            notify(
                    "ui-theme.package.delete.no-selection",
                    "WARNING",
                    localization.text("theme.package.deleteNoSelection"));
            return;
        }
        final String id = selected.orElseThrow();
        if (BuiltinThemeCatalog.isReviewedBuiltin(id)) {
            notify("ui-theme.package.delete.builtin", "WARNING", localization.text("theme.package.deleteBuiltin"));
            return;
        }
        final String displayName =
                find(id).map(theme -> theme.metadata().name()).orElse(id);
        final boolean confirmed = uiHost.confirmDialog(new DialogRequest(
                "ui-theme.package.delete.confirm",
                localization.text("theme.package.deleteConfirm.title"),
                localization.format("theme.package.deleteConfirm.message", displayName)));
        if (!confirmed) {
            notify("ui-theme.package.delete.canceled", "INFO", localization.text("theme.package.deleteCanceled"));
            return;
        }
        final AtomicReference<Optional<String>> repoFailureDiagnostic = new AtomicReference<>();
        final ThemeSelectionService.SelectionResult result;
        try {
            result = selection.delete(id, themeId -> {
                final ThemePackageRepository.DeleteResult deleted = repository.delete(themeId);
                if (deleted.outcome() != ThemePackageRepository.DeleteOutcome.DELETED
                        && deleted.outcome() != ThemePackageRepository.DeleteOutcome.NOT_FOUND) {
                    repoFailureDiagnostic.set(deleted.diagnosticId());
                    throw new IllegalStateException("theme package delete failed");
                }
                cachedThemes = themes();
            });
        } catch (IllegalStateException failure) {
            final Optional<String> diagnostic =
                    repoFailureDiagnostic.get() == null ? Optional.empty() : repoFailureDiagnostic.get();
            refreshOpenDialog(null);
            notify(
                    "ui-theme.package.delete.failed",
                    "WARNING",
                    localization.format(
                            "theme.package.deleteFailedDetail",
                            diagnosticReason(diagnostic, ThemePackageRepository.DeleteOutcome.FAILED.name())));
            return;
        }
        if (result.outcome() == ThemeSelectionService.SelectionOutcome.DELETED) {
            refreshOpenDialog(ThemeSelectionConfig.NATIVE_ID);
            notify(
                    "ui-theme.package.delete.deleted",
                    "INFO",
                    localization.format("theme.package.deleted", displayName));
        } else {
            refreshOpenDialog(null);
            notify(
                    "ui-theme.package.delete." + result.outcome().name().toLowerCase(Locale.ROOT),
                    "WARNING",
                    localization.format(
                            "theme.package.deleteFailedDetail",
                            diagnosticReason(
                                    result.diagnosticId(), result.outcome().name())));
        }
    }

    /**
     * Re-applies the theme persisted from the last session, at plugin start.
     *
     * <p>Fails closed: a selection naming a package that no longer exists is cleared and the native
     * appearance restored, and if even that restore fails the method logs and returns without applying
     * anything. Nothing is applied when no selection was persisted.
     */
    public void restorePersistedSelection() {
        final ThemeSelectionService.SelectionResult validity = selection.restoreIfSelectionIsMissing(this::find);
        if (validity.outcome() == ThemeSelectionService.SelectionOutcome.RESTORE_FAILED) {
            logger.warn("Persisted theme validation failed closed");
            return;
        }
        selectionConfig.selectedThemeId().flatMap(this::find).ifPresentOrElse(this::apply, () -> {
            if (!selectionConfig.nativeColors().isEmpty()) {
                restoreNative();
            }
        });
    }

    /** Applies the chosen option; the native option restores the host appearance. */
    public void applyOption(final String optionId) {
        if (ThemeSelectionConfig.NATIVE_ID.equals(optionId)) {
            restoreNative();
            return;
        }
        find(optionId).ifPresent(this::apply);
    }

    /** Opens the theme editor for the chosen option (native deformers or a theme package). */
    public void editOption(final String optionId) {
        if (ThemeSelectionConfig.NATIVE_ID.equals(optionId)) {
            editor.openNative(selectionConfig.nativeColors(), this::saveNative);
            return;
        }
        find(optionId).ifPresent(editor::openEdit);
    }

    /** Returns the currently open Theme Manager dialog, or {@code null} when closed. */
    public ThemeManagerDialog activeDialog() {
        return activeDialog;
    }

    /** Returns {@code true} while a Theme Manager dialog instance is open. */
    public boolean isDialogOpen() {
        return dialogOpen.get();
    }

    private List<ThemePackageData> themes() {
        final ArrayList<ThemePackageData> themes = new ArrayList<>();
        BuiltinThemeCatalog.visibleEntries().stream()
                .map(entry -> builtins.load(entry.id()))
                .forEach(themes::add);
        themes.addAll(repository.list());
        return themes.stream()
                .collect(Collectors.toMap(
                        theme -> theme.metadata().id(), theme -> theme, (first, ignored) -> first, LinkedHashMap::new))
                .values()
                .stream()
                .sorted(Comparator.comparing(theme -> theme.metadata().name(), String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private Optional<ThemePackageData> find(final String id) {
        // A saved package overrides a built-in with the same id (editing a
        // built-in theme persists the edited copy), so consult the repository
        // first and fall back to the immutable built-in catalog.
        return repository
                .find(id)
                .or(() -> BuiltinThemeCatalog.visibleEntries().stream()
                        .filter(entry -> entry.id().equals(id))
                        .findFirst()
                        .map(entry -> builtins.load(entry.id())));
    }

    private void saveNative(final Map<String, String> colors) {
        try {
            selectionConfig.saveNativeColors(colors);
            restoreNative();
        } catch (RuntimeException failure) {
            logger.warn("Native deformer save failed: " + failure);
            notify("ui-theme.editor.save-failed", "WARNING", localization.text("theme.gen.saveFailed"));
        }
    }

    void restoreNative() {
        final ThemeSelectionService.SelectionResult result = selection.restoreNative(selectionConfig.nativeColors());
        final boolean restored = result.outcome() == ThemeSelectionService.SelectionOutcome.RESTORED_NATIVE;
        notify(
                "ui-theme.selection." + result.outcome().name().toLowerCase(Locale.ROOT),
                restored ? "INFO" : "WARNING",
                restored
                        ? localization.text("theme.selection.native")
                        : localization.format(
                                "theme.selection.failed",
                                diagnosticReason(
                                        result.diagnosticId(), result.outcome().name())));
    }

    void apply(final ThemePackageData theme) {
        final ThemeSelectionService.SelectionResult result = selection.select(theme);
        final boolean selected = result.outcome() == ThemeSelectionService.SelectionOutcome.SELECTED;
        notify(
                "ui-theme.selection." + result.outcome().name().toLowerCase(Locale.ROOT),
                selected ? "INFO" : "WARNING",
                selected
                        ? localization.format(
                                "theme.selection.applied", theme.metadata().name())
                        : localization.format(
                                "theme.selection.failed",
                                diagnosticReason(
                                        result.diagnosticId(), result.outcome().name())));
    }

    /** Opens the plugin theme storage directory in the host file manager. */
    private void openThemeDirectory() {
        uiHost.openDirectory(new StoragePath(StorageRoot.DATA, "themes"));
    }

    private ThemeItem nativeItem() {
        return new ThemeItem(
                ThemeSelectionConfig.NATIVE_ID,
                localization.text("theme.native.label"),
                ThemeKind.NATIVE,
                "-",
                localization.text("theme.base.any"),
                localization.text("theme.native.description"),
                "-",
                "");
    }

    private ThemeItem toThemeItem(final ThemePackageData theme) {
        final ThemePackageMetadata metadata = theme.metadata();
        final ThemeKind kind =
                BuiltinThemeCatalog.isReviewedBuiltin(metadata.id()) ? ThemeKind.BUILTIN : ThemeKind.CUSTOM;
        return new ThemeItem(
                metadata.id(),
                metadata.name(),
                kind,
                metadata.version(),
                base(metadata.base()),
                metadata.description(),
                metadata.author(),
                metadata.url());
    }

    private String base(final ThemeBase base) {
        return switch (base) {
            case LIGHT -> localization.text("theme.base.light");
            case DARK -> localization.text("theme.base.dark");
            case ANY -> localization.text("theme.base.any");
        };
    }

    private static String diagnosticReason(final Optional<String> diagnosticId, final String fallbackCode) {
        return diagnosticId.filter(value -> !value.isBlank()).orElse(fallbackCode);
    }

    private void notify(final String id, final String level, final String message) {
        uiHost.notifyStatus(new StatusNotification(id, level, message));
        final ThemeManagerDialog dialog = activeDialog;
        if (dialog != null) {
            ThemeManagerDialog.runOnEdt(() -> dialog.showStatus(level, message));
        }
    }
}
