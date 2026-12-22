package dev.turboism.plugin.uitheme.service;

import dev.turboism.plugin.uitheme.domain.BuiltinThemeCatalog;
import dev.turboism.plugin.uitheme.domain.ThemeBase;
import dev.turboism.plugin.uitheme.domain.ThemePackageData;
import dev.turboism.plugin.uitheme.domain.ThemePackageMetadata;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.ChoiceDialogAction;
import dev.turboism.sdk.ui.ChoiceDialogDetailRow;
import dev.turboism.sdk.ui.ChoiceDialogOption;
import dev.turboism.sdk.ui.ChoiceDialogRequest;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Unified theme selection window and package workflow. */
public final class ThemeManagerService {

    private static final String DIALOG_ID = "ui-theme.manager";
    private static final String PACKAGES_DIALOG_ID = "ui-theme.manager.packages";
    private static final int MAX_DIALOG_TITLE_LENGTH = 256;

    private final UiHostCapabilityService uiHost;
    private final BuiltinThemeAppearanceService builtins;
    private final ThemePackageRepository repository;
    private final ThemePackageTransferService transfer;
    private final ThemeSelectionService selection;
    private final ThemeSelectionConfig selectionConfig;
    private final PluginLogger logger;
    private final PluginLocalization localization;
    private final ThemeEditorService editor;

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
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.builtins = Objects.requireNonNull(builtins, "builtins");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.transfer = Objects.requireNonNull(transfer, "transfer");
        this.selection = Objects.requireNonNull(selection, "selection");
        this.selectionConfig = Objects.requireNonNull(selectionConfig, "selectionConfig");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.editor = Objects.requireNonNull(editor, "editor");
    }

    private static final String ACTION_IMPORT = "import";
    private static final String ACTION_EXPORT = "export";
    private static final String ACTION_DELETE = "delete";
    private static final String ACTION_MANAGE_PACKAGES = "manage-packages";
    private static final String ACTION_OPEN_DIR = "open-dir";
    private static final String ACTION_NEW_THEME = "new-theme";
    private static final String ACTION_EDIT_THEME = "edit-theme";
    private static final String ACTION_NATIVE = "native";

    private final java.util.concurrent.atomic.AtomicBoolean dialogOpen =
            new java.util.concurrent.atomic.AtomicBoolean();
    private volatile java.util.List<ThemePackageData> cachedThemes = java.util.List.of();

    /** Rebuilds the theme list off the action path; called on enable and after package changes. */
    public void refreshCache() {
        cachedThemes = themes();
    }

    /** Opens the non-blocking theme manager window. The window owns all theme workflows. */
    public void open() {
        if (!dialogOpen.compareAndSet(false, true)) {
            return;
        }
        final List<ThemePackageData> themes = compatibleThemes(cachedThemes);
        final List<ChoiceDialogOption> options = options(themes);
        final Optional<String> selected = selectionConfig
                .selectedThemeId()
                .filter(id -> options.stream().anyMatch(option -> option.id().equals(id)))
                .or(() -> Optional.of(ThemeSelectionConfig.NATIVE_ID));
        uiHost.openChoiceDialog(
                new ChoiceDialogRequest(
                        DIALOG_ID,
                        localization.text("theme.manager.title"),
                        localization.text("theme.notice"),
                        options,
                        selected,
                        localization.text("theme.button.apply"),
                        localization.text("theme.button.close"),
                        List.of(
                                new ChoiceDialogAction(ACTION_NEW_THEME, localization.text("theme.button.newTheme")),
                                new ChoiceDialogAction(ACTION_EDIT_THEME, localization.text("theme.button.editTheme")),
                                new ChoiceDialogAction(ACTION_OPEN_DIR, localization.text("theme.button.openDir")),
                                new ChoiceDialogAction(
                                        ACTION_MANAGE_PACKAGES, localization.text("theme.button.managePackages"))),
                        Optional.of(this::refreshOptions),
                        localization.text("theme.button.reload")),
                this::handleResult);
    }

    /** Filters the cached themes to those compatible with the active Cubism color mode. */
    private List<ThemePackageData> compatibleThemes(final List<ThemePackageData> themes) {
        final dev.turboism.sdk.ui.UiHostColorMode mode = uiHost.currentColorMode();
        return themes.stream()
                .filter(theme -> compatible(theme.metadata().base(), mode))
                .toList();
    }

    private static boolean compatible(final ThemeBase base, final dev.turboism.sdk.ui.UiHostColorMode mode) {
        return switch (base) {
            case ANY -> true;
            case LIGHT -> mode == dev.turboism.sdk.ui.UiHostColorMode.LIGHT;
            case DARK -> mode == dev.turboism.sdk.ui.UiHostColorMode.DARK;
        };
    }

    private List<ChoiceDialogOption> options(List<ThemePackageData> themes) {
        final List<ChoiceDialogOption> options = new ArrayList<>();
        options.add(nativeOption());
        options.addAll(themes.stream().map(this::option).toList());
        return List.copyOf(options);
    }

    /** Rebuilds options in-place for the window reload button. */
    private List<ChoiceDialogOption> refreshOptions() {
        refreshCache();
        return options(compatibleThemes(cachedThemes));
    }

    private void handleResult(final String optionId, final String actionId) {
        dialogOpen.set(false);
        if (optionId == null && actionId == null) {
            return;
        }
        if (ACTION_MANAGE_PACKAGES.equals(actionId)) {
            openPackageDialog(optionId);
            return;
        }
        final Runnable work;
        if (actionId == null || actionId.isBlank()) {
            work = () -> applyOption(optionId);
        } else if (ACTION_IMPORT.equals(actionId)) {
            work = this::importPackage;
        } else if (ACTION_EXPORT.equals(actionId)) {
            work = () -> exportSelected(optionId);
        } else if (ACTION_DELETE.equals(actionId)) {
            work = () -> deleteSelected(optionId);
        } else if (ACTION_OPEN_DIR.equals(actionId)) {
            work = this::openThemeDirectory;
        } else if (ACTION_NEW_THEME.equals(actionId)) {
            work = editor::openNew;
        } else if (ACTION_EDIT_THEME.equals(actionId)) {
            work = ThemeSelectionConfig.NATIVE_ID.equals(optionId)
                    ? () -> editor.openNative(selectionConfig.nativeColors(), this::saveNative)
                    : () -> find(optionId).ifPresent(editor::openEdit);
        } else {
            return;
        }
        runBackground(work);
    }

    private void openPackageDialog(final String selectedOptionId) {
        final String targetLabel = selectedThemeLabel(selectedOptionId);
        final List<ChoiceDialogOption> packageOptions = List.of(
                new ChoiceDialogOption(
                        ACTION_IMPORT,
                        localization.text("theme.button.import"),
                        localization.text("theme.packages.import.detail"),
                        true),
                new ChoiceDialogOption(
                        ACTION_EXPORT,
                        localization.text("theme.button.export"),
                        localization.text("theme.packages.export.detail"),
                        true),
                new ChoiceDialogOption(
                        ACTION_DELETE,
                        localization.text("theme.button.delete"),
                        localization.text("theme.packages.delete.detail"),
                        true));
        uiHost.openChoiceDialog(
                new ChoiceDialogRequest(
                        PACKAGES_DIALOG_ID,
                        boundedTitle(localization.format("theme.packages.title", targetLabel)),
                        localization.format("theme.packages.notice", targetLabel),
                        packageOptions,
                        Optional.of(ACTION_IMPORT),
                        localization.text("theme.packages.accept"),
                        localization.text("theme.button.back")),
                (choiceId, actionId) -> handlePackageDialogResult(selectedOptionId, choiceId, actionId));
    }

    private void handlePackageDialogResult(
            final String selectedOptionId, final String choiceId, final String actionId) {
        if (choiceId == null && actionId == null) {
            open();
            return;
        }
        final String chosenAction = actionId == null || actionId.isBlank() ? choiceId : actionId;
        if (ACTION_IMPORT.equals(chosenAction)) {
            runBackground(this::importPackage);
        } else if (ACTION_EXPORT.equals(chosenAction)) {
            runBackground(() -> exportSelected(selectedOptionId));
        } else if (ACTION_DELETE.equals(chosenAction)) {
            runBackground(() -> deleteSelected(selectedOptionId));
        }
    }

    private void runBackground(final Runnable work) {
        final Thread thread = new Thread(work, "ui-theme-manager-op");
        thread.setDaemon(true);
        thread.start();
    }

    private String selectedThemeLabel(final String optionId) {
        if (optionId == null || ThemeSelectionConfig.NATIVE_ID.equals(optionId)) {
            return localization.text("theme.native.label");
        }
        return find(optionId).map(theme -> theme.metadata().name()).orElse(optionId);
    }

    private static String boundedTitle(final String title) {
        if (title.length() <= MAX_DIALOG_TITLE_LENGTH) {
            return title;
        }
        return title.substring(0, MAX_DIALOG_TITLE_LENGTH - 3) + "...";
    }

    /**
     * Imports a theme archive the user picks and saves it as a new user package.
     *
     * <p>Never overwrites: the save is attempted with replace disabled, so an id that already exists is
     * reported as a conflict and the stored package is left alone. Cancellation and every failure are
     * reported as status notifications rather than thrown. The in-memory theme cache is refreshed after
     * the attempt.
     */
    public void importPackage() {
        final ThemePackageTransferService.ImportResult imported = transfer.importPackage();
        switch (imported.outcome()) {
            case CANCELED ->
                notify("ui-theme.package.import.canceled", "INFO", localization.text("theme.package.importCanceled"));
            case INVALID ->
                notify(
                        "ui-theme.package.import.invalid",
                        "WARNING",
                        localization.format(
                                "theme.package.importInvalid",
                                imported.diagnosticId()
                                        .orElse(imported.outcome().name())));
            case UNAVAILABLE ->
                notify(
                        "ui-theme.package.import.unavailable",
                        "WARNING",
                        localization.format(
                                "theme.package.importFailed",
                                imported.diagnosticId()
                                        .orElse(imported.outcome().name())));
            case FAILED ->
                notify(
                        "ui-theme.package.import.failed",
                        "WARNING",
                        localization.format(
                                "theme.package.importFailed",
                                imported.diagnosticId()
                                        .orElse(imported.outcome().name())));
            case IMPORTED -> {
                final ThemePackageData theme = imported.theme().orElseThrow();
                final ThemePackageRepository.SaveResult saved = repository.save(theme, false);
                refreshCache();
                switch (saved.outcome()) {
                    case SAVED ->
                        notify(
                                "ui-theme.package.import.saved",
                                "INFO",
                                localization.format(
                                        "theme.package.imported",
                                        theme.metadata().name()));
                    case CONFLICT ->
                        notify(
                                "ui-theme.package.import.conflict",
                                "WARNING",
                                localization.text("theme.package.importConflict"));
                    case FAILED ->
                        notify(
                                "ui-theme.package.import.failed",
                                "WARNING",
                                localization.format(
                                        "theme.package.importFailed",
                                        saved.diagnosticId()
                                                .orElse(saved.outcome().name())));
                }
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
        final String notificationId =
                "ui-theme.package.export." + exported.outcome().name().toLowerCase(Locale.ROOT);
        switch (exported.outcome()) {
            case EXPORTED ->
                notify(
                        notificationId,
                        "INFO",
                        localization.format(
                                "theme.package.exported", theme.metadata().name()));
            case CANCELED -> notify(notificationId, "INFO", localization.text("theme.package.exportCanceled"));
            case UNAVAILABLE, FAILED ->
                notify(
                        notificationId,
                        "WARNING",
                        localization.format(
                                "theme.package.exportFailed",
                                exported.diagnosticId()
                                        .orElse(exported.outcome().name())));
        }
    }

    /**
     * Deletes one user theme package, first restoring the native appearance when the package being
     * deleted is the one currently applied.
     *
     * <p>Reviewed built-in themes are refused: they ship with the plugin and cannot be deleted. Having
     * nothing selected is a warning notification, not a failure.
     *
     * @param windowOptionId the theme id chosen in the manager window; when {@code null} the persisted
     *     selection is used instead
     */
    public void deleteSelected(final String windowOptionId) {
        final Optional<String> selected =
                Optional.ofNullable(windowOptionId).or(() -> selectionConfig.selectedThemeId());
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
        final String displayName = selectedThemeLabel(id);
        final boolean confirmed = uiHost.confirmDialog(new DialogRequest(
                "ui-theme.package.delete.confirm",
                localization.text("theme.package.deleteConfirm.title"),
                localization.format("theme.package.deleteConfirm.body", displayName)));
        if (!confirmed) {
            notify("ui-theme.package.delete.canceled", "INFO", localization.text("theme.package.deleteCanceled"));
            return;
        }
        final ThemeSelectionService.SelectionResult result;
        try {
            result = selection.delete(id, themeId -> {
                final ThemePackageRepository.DeleteResult deleted = repository.delete(themeId);
                if (deleted.outcome() != ThemePackageRepository.DeleteOutcome.DELETED
                        && deleted.outcome() != ThemePackageRepository.DeleteOutcome.NOT_FOUND) {
                    throw new IllegalStateException("theme package delete failed: "
                            + deleted.diagnosticId().orElse(deleted.outcome().name()));
                }
                refreshCache();
            });
        } catch (RuntimeException failure) {
            logger.warn("Theme package delete failed for " + id + ": " + failure.getMessage());
            notify("ui-theme.package.delete.failed", "WARNING", localization.text("theme.package.deleteFailed"));
            return;
        }
        if (result.outcome() == ThemeSelectionService.SelectionOutcome.DELETED) {
            notify("ui-theme.package.delete.deleted", "INFO", localization.format("theme.package.deleted", id));
            return;
        }
        notify(
                "ui-theme.package.delete." + result.outcome().name().toLowerCase(Locale.ROOT),
                "WARNING",
                localization.text("theme.package.deleteFailed"));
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
            if (!selectionConfig.nativeColors().isEmpty()) restoreNative();
        });
    }

    private List<ThemePackageData> themes() {
        final ArrayList<ThemePackageData> themes = new ArrayList<>();
        BuiltinThemeCatalog.visibleEntries().stream()
                .map(entry -> builtins.load(entry.id()))
                .forEach(themes::add);
        themes.addAll(repository.list());
        return themes.stream()
                .collect(java.util.stream.Collectors.toMap(
                        theme -> theme.metadata().id(),
                        theme -> theme,
                        (first, ignored) -> first,
                        java.util.LinkedHashMap::new))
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
    /** Applies the chosen option; the native option restores the host appearance. */
    private void applyOption(final String optionId) {
        if (ThemeSelectionConfig.NATIVE_ID.equals(optionId)) {
            restoreNative();
            return;
        }
        find(optionId).ifPresent(this::apply);
    }

    private void saveNative(Map<String, String> colors) {
        try {
            selectionConfig.saveNativeColors(colors);
            restoreNative();
        } catch (RuntimeException failure) {
            logger.warn("Native deformer save failed: " + failure);
            notify("ui-theme.editor.save-failed", "WARNING", localization.text("theme.gen.saveFailed"));
        }
    }

    private void restoreNative() {
        final ThemeSelectionService.SelectionResult result = selection.restoreNative(selectionConfig.nativeColors());
        notify(
                "ui-theme.selection." + result.outcome().name().toLowerCase(Locale.ROOT),
                result.outcome() == ThemeSelectionService.SelectionOutcome.RESTORED_NATIVE ? "INFO" : "WARNING",
                result.outcome() == ThemeSelectionService.SelectionOutcome.RESTORED_NATIVE
                        ? localization.text("theme.selection.native")
                        : localization.format(
                                "theme.selection.failed",
                                result.diagnosticId().orElse(result.outcome().name())));
    }

    private void apply(final ThemePackageData theme) {
        final ThemeSelectionService.SelectionResult result = selection.select(theme);
        notify(
                "ui-theme.selection." + result.outcome().name().toLowerCase(Locale.ROOT),
                result.outcome() == ThemeSelectionService.SelectionOutcome.SELECTED ? "INFO" : "WARNING",
                result.outcome() == ThemeSelectionService.SelectionOutcome.SELECTED
                        ? localization.format(
                                "theme.selection.applied", theme.metadata().name())
                        : localization.format(
                                "theme.selection.failed",
                                result.diagnosticId().orElse(result.outcome().name())));
    }

    /** Opens the plugin theme storage directory in the host file manager. */
    private void openThemeDirectory() {
        uiHost.openDirectory(
                new dev.turboism.sdk.storage.StoragePath(dev.turboism.sdk.storage.StorageRoot.DATA, "themes"));
    }

    private ChoiceDialogOption nativeOption() {
        return new ChoiceDialogOption(
                ThemeSelectionConfig.NATIVE_ID,
                localization.text("theme.native.label"),
                "",
                true,
                List.of(new ChoiceDialogDetailRow(
                        localization.text("theme.detail.description"),
                        localization.text("theme.native.description"),
                        "")));
    }

    private ChoiceDialogOption option(final ThemePackageData theme) {
        final ThemePackageMetadata metadata = theme.metadata();
        final List<ChoiceDialogDetailRow> rows = new ArrayList<>();
        rows.add(new ChoiceDialogDetailRow(localization.text("theme.detail.name"), metadata.name(), ""));
        rows.add(new ChoiceDialogDetailRow(localization.text("theme.detail.id"), metadata.id(), ""));
        rows.add(new ChoiceDialogDetailRow(
                localization.text("theme.detail.version"),
                metadata.version() == null || metadata.version().isBlank() ? "-" : metadata.version(),
                ""));
        rows.add(new ChoiceDialogDetailRow(localization.text("theme.detail.base"), base(metadata.base()), ""));
        rows.add(new ChoiceDialogDetailRow(
                localization.text("theme.detail.description"),
                metadata.description() == null || metadata.description().isBlank() ? "-" : metadata.description(),
                ""));
        rows.add(new ChoiceDialogDetailRow(
                localization.text("theme.detail.author"),
                metadata.author() == null || metadata.author().isBlank() ? "-" : metadata.author(),
                ""));
        rows.add(new ChoiceDialogDetailRow(
                localization.text("theme.detail.url"),
                metadata.url() == null || metadata.url().isBlank() ? "-" : metadata.url(),
                metadata.url() == null ? "" : metadata.url()));
        return new ChoiceDialogOption(metadata.id(), metadata.name(), "", true, rows);
    }

    private String base(final ThemeBase base) {
        return switch (base) {
            case LIGHT -> localization.text("theme.base.light");
            case DARK -> localization.text("theme.base.dark");
            case ANY -> localization.text("theme.base.any");
        };
    }

    private void notify(final String id, final String level, final String message) {
        uiHost.notifyStatus(new StatusNotification(id, level, message));
    }
}
