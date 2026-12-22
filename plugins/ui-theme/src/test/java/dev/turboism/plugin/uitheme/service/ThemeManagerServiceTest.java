package dev.turboism.plugin.uitheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.uitheme.domain.ThemeBase;
import dev.turboism.plugin.uitheme.domain.ThemeIcons;
import dev.turboism.plugin.uitheme.domain.ThemePackageArchive;
import dev.turboism.plugin.uitheme.domain.ThemePackageData;
import dev.turboism.plugin.uitheme.domain.ThemePackageMetadata;
import dev.turboism.sdk.appearance.AppearanceApplyResult;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceRequest;
import dev.turboism.sdk.appearance.AppearanceRestoreResult;
import dev.turboism.sdk.appearance.AppearanceService;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StorageMutationResult;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.ChoiceDialogAction;
import dev.turboism.sdk.ui.ChoiceDialogOption;
import dev.turboism.sdk.ui.ChoiceDialogRequest;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileError;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestResult;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import dev.turboism.sdk.ui.UserFileWriteResult;
import dev.turboism.test.concurrent.Await;
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.plugin.RecordingPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.RecordingUiHost;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

final class ThemeManagerServiceTest {

    @Test
    void importPackage_reportsInfoOnSavedAndWarningOnConflictAndSaveFailed() {
        final ThemePackageData aurora = theme("user.aurora", "Aurora");
        final byte[] archive = ThemePackageArchive.encode(aurora);

        // SAVED
        final Harness savedHarness = new Harness();
        savedHarness.userFiles.grantRead(archive);
        savedHarness.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.saved", "INFO", "Theme package imported: Aurora")),
                savedHarness.uiHost.notifications());

        // CONFLICT (re-importing same id without replace)
        savedHarness.uiHost.notifications.clear();
        savedHarness.userFiles.grantRead(archive);
        savedHarness.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.conflict",
                        "WARNING",
                        "A theme with the same id already exists; import rejected")),
                savedHarness.uiHost.notifications());

        // SaveOutcome.FAILED
        final Harness failedSaveHarness = new Harness();
        failedSaveHarness.userFiles.grantRead(archive);
        failedSaveHarness.storage.failWritesWith(StorageErrorCode.IO_FAILURE);
        failedSaveHarness.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.failed", "WARNING", "Theme import failed: IO_FAILURE")),
                failedSaveHarness.uiHost.notifications());
    }

    @Test
    void importPackage_reportsAccurateSeverityAndDiagnosticsForEveryNonImportedOutcome() {
        // CANCELED
        final Harness canceled = new Harness();
        canceled.userFiles.cancelRequests();
        canceled.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification("ui-theme.package.import.canceled", "INFO", "Theme import canceled")),
                canceled.uiHost.notifications());

        // INVALID
        final Harness invalid = new Harness();
        invalid.userFiles.grantRead("not-a-zip".getBytes(StandardCharsets.UTF_8));
        invalid.manager.importPackage();
        assertEquals(1, invalid.uiHost.notifications().size());
        final StatusNotification invalidNote = invalid.uiHost.notifications().get(0);
        assertEquals("ui-theme.package.import.invalid", invalidNote.id());
        assertEquals("WARNING", invalidNote.severity());
        assertTrue(invalidNote.message().startsWith("Invalid theme package: "), invalidNote.message());
        assertFalse(invalidNote.message().contains("{0}"));

        // UNAVAILABLE
        final Harness unavailable = new Harness();
        unavailable.userFiles.denyRequests(UserFileErrorCode.PERMISSION_DENIED);
        unavailable.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.unavailable", "WARNING", "Theme import failed: PERMISSION_DENIED")),
                unavailable.uiHost.notifications());

        // FAILED (read error)
        final Harness failedRead = new Harness();
        failedRead.userFiles.failRead(UserFileErrorCode.IO_FAILURE);
        failedRead.manager.importPackage();
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.import.failed", "WARNING", "Theme import failed: IO_FAILURE")),
                failedRead.uiHost.notifications());
    }

    @Test
    void exportSelected_reportsEveryExportOutcomeAndNoSelectionAccurately() {
        final ThemePackageData aurora = theme("user.aurora", "Aurora");

        // No selection
        final Harness noSelection = new Harness();
        noSelection.manager.exportSelected(null);
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.export.no-selection", "WARNING", "Select a theme to export first")),
                noSelection.uiHost.notifications());

        // EXPORTED
        final Harness exported = new Harness();
        exported.repository.save(aurora, false);
        exported.userFiles.grantWriteSuccess();
        exported.manager.exportSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.export.exported", "INFO", "Theme package exported: Aurora")),
                exported.uiHost.notifications());

        // CANCELED
        final Harness canceled = new Harness();
        canceled.repository.save(aurora, false);
        canceled.userFiles.cancelRequests();
        canceled.manager.exportSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification("ui-theme.package.export.canceled", "INFO", "Theme export canceled")),
                canceled.uiHost.notifications());

        // UNAVAILABLE
        final Harness unavailable = new Harness();
        unavailable.repository.save(aurora, false);
        unavailable.userFiles.denyRequests(UserFileErrorCode.PERMISSION_DENIED);
        unavailable.manager.exportSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.export.unavailable", "WARNING", "Theme export failed: PERMISSION_DENIED")),
                unavailable.uiHost.notifications());

        // FAILED
        final Harness failed = new Harness();
        failed.repository.save(aurora, false);
        failed.userFiles.failWrite(UserFileErrorCode.IO_FAILURE);
        failed.manager.exportSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.export.failed", "WARNING", "Theme export failed: IO_FAILURE")),
                failed.uiHost.notifications());
    }

    @Test
    void deleteSelected_guardsNativeAndBuiltinRequiresConfirmationAndHandlesFailures() {
        final ThemePackageData aurora = theme("user.aurora", "Aurora");

        // No selection
        final Harness noSelection = new Harness();
        noSelection.manager.deleteSelected(null);
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.delete.no-selection", "WARNING", "No selected theme can be deleted")),
                noSelection.uiHost.notifications());
        assertTrue(noSelection.uiHost.dialogs().isEmpty());

        // Native selection refused before confirmation
        final Harness nativeSelection = new Harness();
        nativeSelection.manager.deleteSelected(ThemeSelectionConfig.NATIVE_ID);
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.delete.no-selection", "WARNING", "No selected theme can be deleted")),
                nativeSelection.uiHost.notifications());
        assertTrue(nativeSelection.uiHost.dialogs().isEmpty());

        // Built-in theme refused before confirmation
        final Harness builtin = new Harness();
        builtin.manager.deleteSelected(BuiltinThemeAppearanceService.DEFAULT_THEME_ID);
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.delete.builtin", "WARNING", "Built-in themes cannot be deleted")),
                builtin.uiHost.notifications());
        assertTrue(builtin.uiHost.dialogs().isEmpty());

        // Confirmation declined leaves theme untouched and emits INFO canceled
        final Harness declined = new Harness();
        declined.repository.save(aurora, false);
        declined.uiHost.setConfirmResult(false);
        declined.manager.deleteSelected("user.aurora");
        assertEquals(
                List.of(new DialogRequest(
                        "ui-theme.package.delete.confirm",
                        "Delete theme package?",
                        "Delete user theme package \"Aurora\"?")),
                declined.uiHost.dialogs());
        assertEquals(
                List.of(new StatusNotification("ui-theme.package.delete.canceled", "INFO", "Theme delete canceled")),
                declined.uiHost.notifications());
        assertTrue(declined.repository.find("user.aurora").isPresent());

        // Confirmation accepted deletes theme and emits INFO deleted
        final Harness deleted = new Harness();
        deleted.repository.save(aurora, false);
        deleted.uiHost.setConfirmResult(true);
        deleted.manager.deleteSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.delete.deleted", "INFO", "Theme deleted: user.aurora")),
                deleted.uiHost.notifications());
        assertTrue(deleted.repository.find("user.aurora").isEmpty());

        // Storage delete failure is caught and reported as WARNING theme.package.deleteFailed
        final Harness deleteFailed = new Harness();
        deleteFailed.repository.save(aurora, false);
        deleteFailed.uiHost.setConfirmResult(true);
        deleteFailed.storage.failDeletesWith(StorageErrorCode.IO_FAILURE);
        deleteFailed.manager.deleteSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification("ui-theme.package.delete.failed", "WARNING", "Theme delete failed")),
                deleteFailed.uiHost.notifications());

        // Native restore failure during delete of active theme reports WARNING theme.package.deleteFailed
        final Harness restoreFailed = new Harness();
        restoreFailed.repository.save(aurora, false);
        restoreFailed.selectionConfig.saveSelectedThemeId("user.aurora");
        restoreFailed.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.FAILED_RESTORE;
        restoreFailed.uiHost.setConfirmResult(true);
        restoreFailed.manager.deleteSelected("user.aurora");
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.package.delete.restore_failed", "WARNING", "Theme delete failed")),
                restoreFailed.uiHost.notifications());
        assertTrue(restoreFailed.repository.find("user.aurora").isPresent());
    }

    @Test
    void applyAndRestoreNativeFailuresFormatDiagnosticWithoutLiteralPlaceholder() {
        final ThemePackageData aurora = theme("user.aurora", "Aurora");

        // Apply failure with diagnosticId
        final Harness applyWithDiag = new Harness();
        applyWithDiag.repository.save(aurora, false);
        applyWithDiag.manager.refreshCache();
        applyWithDiag.appearance.applyOutcome = AppearanceApplyResult.Outcome.UNAVAILABLE;
        applyWithDiag.appearance.diagnosticId = Optional.of("Incompatible palette revision");
        applyWithDiag.manager.open();
        applyWithDiag.uiHost.lastChoiceListener().onResult("user.aurora", "");
        Await.condition(() -> !applyWithDiag.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.selection.apply_failed",
                        "WARNING",
                        "Theme apply failed: Incompatible palette revision")),
                applyWithDiag.uiHost.notifications());

        // Apply failure without diagnosticId falls back to outcome name
        final Harness applyWithoutDiag = new Harness();
        applyWithoutDiag.repository.save(aurora, false);
        applyWithoutDiag.manager.refreshCache();
        applyWithoutDiag.appearance.applyOutcome = AppearanceApplyResult.Outcome.REJECTED;
        applyWithoutDiag.appearance.diagnosticId = Optional.empty();
        applyWithoutDiag.manager.open();
        applyWithoutDiag.uiHost.lastChoiceListener().onResult("user.aurora", "");
        Await.condition(() -> !applyWithoutDiag.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.selection.apply_failed", "WARNING", "Theme apply failed: APPLY_FAILED")),
                applyWithoutDiag.uiHost.notifications());

        // Restore native failure with diagnosticId
        final Harness restoreWithDiag = new Harness();
        restoreWithDiag.manager.refreshCache();
        restoreWithDiag.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.FAILED_RESTORE;
        restoreWithDiag.appearance.diagnosticId = Optional.of("restore.blocked");
        restoreWithDiag.manager.open();
        restoreWithDiag.uiHost.lastChoiceListener().onResult(ThemeSelectionConfig.NATIVE_ID, "");
        Await.condition(() -> !restoreWithDiag.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.selection.restore_failed", "WARNING", "Theme apply failed: restore.blocked")),
                restoreWithDiag.uiHost.notifications());

        // Restore native failure without diagnosticId falls back to outcome name
        final Harness restoreWithoutDiag = new Harness();
        restoreWithoutDiag.manager.refreshCache();
        restoreWithoutDiag.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.FAILED_RESTORE;
        restoreWithoutDiag.appearance.diagnosticId = Optional.empty();
        restoreWithoutDiag.manager.open();
        restoreWithoutDiag.uiHost.lastChoiceListener().onResult(ThemeSelectionConfig.NATIVE_ID, "");
        Await.condition(() -> !restoreWithoutDiag.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                List.of(new StatusNotification(
                        "ui-theme.selection.restore_failed", "WARNING", "Theme apply failed: RESTORE_FAILED")),
                restoreWithoutDiag.uiHost.notifications());
    }

    @Test
    void openRegistersFourActionsAndManagePackagesRoutesImportExportDeleteAndBack() {
        final ThemePackageData aurora = theme("user.aurora", "Aurora");
        final Harness harness = new Harness();
        harness.uiHost.setColorMode(UiHostColorMode.DARK);
        harness.repository.save(aurora, false);
        harness.manager.refreshCache();

        harness.manager.open();
        final ChoiceDialogRequest primary = harness.uiHost.lastChoiceRequest();
        assertNotNull(primary);
        assertEquals(4, primary.actions().size());
        assertEquals(
                List.of("new-theme", "edit-theme", "open-dir", "manage-packages"),
                primary.actions().stream().map(ChoiceDialogAction::id).toList());
        assertEquals("Manage Packages...", primary.actions().get(3).label());

        // Open Manage Packages sub-dialog for Aurora
        harness.uiHost.lastChoiceListener().onResult("user.aurora", "manage-packages");
        final ChoiceDialogRequest packages = harness.uiHost.lastChoiceRequest();
        assertEquals("ui-theme.manager.packages", packages.id());
        assertEquals("Manage Packages \u2014 Aurora", packages.title());
        assertEquals("Choose a package action for Aurora.", packages.notice());
        assertEquals("Back", packages.cancelLabel());
        assertEquals(
                List.of("import", "export", "delete"),
                packages.options().stream().map(ChoiceDialogOption::id).toList());
        assertEquals(
                List.of("Import Theme Package", "Export Selected Theme", "Delete Selected Theme"),
                packages.options().stream().map(ChoiceDialogOption::label).toList());

        // Clicking Back reopens Theme Manager
        harness.uiHost.lastChoiceListener().onResult(null, null);
        assertEquals("ui-theme.manager", harness.uiHost.lastChoiceRequest().id());

        // Route Export Selected Theme
        harness.userFiles.grantWriteSuccess();
        harness.uiHost.lastChoiceListener().onResult("user.aurora", "manage-packages");
        harness.uiHost.lastChoiceListener().onResult("export", "");
        Await.condition(() -> !harness.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                "ui-theme.package.export.exported",
                harness.uiHost.notifications().get(0).id());

        // Route Delete Selected Theme
        harness.uiHost.notifications.clear();
        harness.uiHost.setConfirmResult(true);
        harness.manager.open();
        harness.uiHost.lastChoiceListener().onResult("user.aurora", "manage-packages");
        harness.uiHost.lastChoiceListener().onResult("delete", "");
        Await.condition(() -> !harness.uiHost.notifications().isEmpty(), Duration.ofSeconds(5));
        assertEquals(
                "ui-theme.package.delete.deleted",
                harness.uiHost.notifications().get(0).id());
        assertTrue(harness.repository.find("user.aurora").isEmpty());
    }

    private static ThemePackageData theme(final String id, final String name) {
        return new ThemePackageData(
                new ThemePackageMetadata(
                        id, name, "", "Turboism", "", "1.0.0", null, ThemeBase.DARK, ThemeIcons.LIGHT, false),
                Map.of(
                        "accent", "#88C0D0",
                        "background", "#2E3440",
                        "surface", "#3B4252",
                        "input.background", "#434C5E",
                        "foreground", "#ECEFF4",
                        "foreground.muted", "#D8DEE9",
                        "selection.background", "#4C566A",
                        "selection.foreground", "#ECEFF4",
                        "border", "#4C566A",
                        "viewport.background", "#242933"),
                Map.of(),
                "",
                "");
    }

    static PluginLocalization bundleLocalization(final String resourceName, final Locale locale) {
        final Properties properties = new Properties();
        final String path = "/META-INF/turboism/i18n/" + resourceName;
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(ThemeManagerServiceTest.class.getResourceAsStream(path), path),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load " + path, exception);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                final String value = properties.getProperty(key);
                if (value == null) {
                    throw new IllegalArgumentException("Missing i18n key: " + key);
                }
                return value;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return properties.containsKey(key);
            }
        };
    }

    private static final class Harness {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FaultyPluginStorage storage = new FaultyPluginStorage();
        final StubUserFiles userFiles = new StubUserFiles();
        final StubAppearanceService appearance = new StubAppearanceService();
        final InMemoryConfigRegistry config = new InMemoryConfigRegistry();
        final ThemeSelectionConfig selectionConfig = new ThemeSelectionConfig(config);
        final ThemePackageRepository repository = new ThemePackageRepository(storage);
        final ThemeSelectionService selection = new ThemeSelectionService(appearance, selectionConfig);
        final PluginLocalization localization = bundleLocalization("messages_en.properties", Locale.ENGLISH);
        final RecordingPluginLogger logger = new RecordingPluginLogger();
        final BuiltinThemeAppearanceService builtins = new BuiltinThemeAppearanceService(
                ThemeManagerServiceTest.class.getClassLoader(), appearance, uiHost, localization);
        final ThemeEditorService editor = new ThemeEditorService(uiHost, repository, selection, localization, logger);
        final ThemeManagerService manager;

        Harness() {
            selectionConfig.initialize().toCompletableFuture().join();
            this.manager = new ThemeManagerService(
                    uiHost,
                    builtins,
                    repository,
                    new ThemePackageTransferService(userFiles),
                    selection,
                    selectionConfig,
                    logger,
                    localization,
                    editor);
        }
    }

    private static final class FaultyPluginStorage extends InMemoryPluginStorage {
        private StorageErrorCode writeError;
        private StorageErrorCode deleteError;

        void failWritesWith(final StorageErrorCode code) {
            this.writeError = code;
        }

        void failDeletesWith(final StorageErrorCode code) {
            this.deleteError = code;
        }

        @Override
        public CompletionStage<StorageWriteResult> writeBytesAtomic(final StoragePath path, final byte[] content) {
            if (writeError != null) {
                return CompletableFuture.completedFuture(
                        new StorageWriteResult(false, Optional.of(new StorageError(writeError, "injected", path))));
            }
            return super.writeBytesAtomic(path, content);
        }

        @Override
        public CompletionStage<StorageMutationResult> delete(final StoragePath path, final boolean recursive) {
            if (deleteError != null) {
                return CompletableFuture.completedFuture(
                        new StorageMutationResult(false, Optional.of(new StorageError(deleteError, "injected", path))));
            }
            return super.delete(path, recursive);
        }
    }

    private static final class StubAppearanceService implements AppearanceService {
        AppearanceApplyResult.Outcome applyOutcome = AppearanceApplyResult.Outcome.APPLIED;
        AppearanceRestoreResult.Outcome restoreOutcome = AppearanceRestoreResult.Outcome.RESTORED;
        Optional<String> diagnosticId = Optional.empty();
        private final AppearanceStatus status = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                Optional.empty(),
                AppearanceBase.NATIVE,
                1,
                Optional.empty());

        @Override
        public CompletionStage<AppearanceStatus> current() {
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public CompletionStage<AppearanceApplyResult> apply(final AppearanceRequest request) {
            return CompletableFuture.completedFuture(new AppearanceApplyResult(applyOutcome, status, diagnosticId));
        }

        @Override
        public CompletionStage<AppearanceRestoreResult> restoreOwnedAppearance() {
            return CompletableFuture.completedFuture(new AppearanceRestoreResult(restoreOutcome, status, diagnosticId));
        }
    }

    private static final class StubUserFiles implements UserFileAccessService {
        private UserFileRequestResult requestResult =
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty());
        private UserFileReadResult<byte[]> readResult = new UserFileReadResult<>(
                Optional.empty(), Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "unset")), false);
        private UserFileWriteResult writeResult = new UserFileWriteResult(true, Optional.empty());

        void cancelRequests() {
            this.requestResult =
                    new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty());
        }

        void denyRequests(final UserFileErrorCode code) {
            this.requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.DENIED, Optional.empty(), Optional.of(new UserFileError(code, "denied")));
        }

        void grantRead(final byte[] bytes) {
            this.requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.GRANTED, Optional.of(new DummyHandle(UserFileMode.READ)), Optional.empty());
            this.readResult = new UserFileReadResult<>(Optional.of(bytes), Optional.empty(), false);
        }

        void failRead(final UserFileErrorCode code) {
            this.requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.GRANTED, Optional.of(new DummyHandle(UserFileMode.READ)), Optional.empty());
            this.readResult =
                    new UserFileReadResult<>(Optional.empty(), Optional.of(new UserFileError(code, "read")), false);
        }

        void grantWriteSuccess() {
            this.requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.GRANTED, Optional.of(new DummyHandle(UserFileMode.WRITE)), Optional.empty());
            this.writeResult = new UserFileWriteResult(true, Optional.empty());
        }

        void failWrite(final UserFileErrorCode code) {
            this.requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.GRANTED, Optional.of(new DummyHandle(UserFileMode.WRITE)), Optional.empty());
            this.writeResult = new UserFileWriteResult(false, Optional.of(new UserFileError(code, "write")));
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            return CompletableFuture.completedFuture(requestResult);
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(readResult);
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(
                final UserFileHandle handle, final byte[] content) {
            return CompletableFuture.completedFuture(writeResult);
        }

        private static final class DummyHandle implements UserFileHandle {
            private final UserFileMode mode;
            private UserFileHandleState state = UserFileHandleState.ACTIVE;

            DummyHandle(final UserFileMode mode) {
                this.mode = mode;
            }

            @Override
            public String id() {
                return "handle-1";
            }

            @Override
            public String displayName() {
                return "theme.zip";
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.ONE_OPERATION;
            }

            @Override
            public UserFileHandleState state() {
                return state;
            }

            @Override
            public void revoke() {
                state = UserFileHandleState.REVOKED;
            }

            @Override
            public void close() {
                state = UserFileHandleState.CLOSED;
            }
        }
    }
}
