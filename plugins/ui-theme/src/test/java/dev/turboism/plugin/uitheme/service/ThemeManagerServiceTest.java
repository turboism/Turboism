package dev.turboism.plugin.uitheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StorageMutationResult;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.StatusNotification;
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
import dev.turboism.test.config.InMemoryConfigRegistry;
import dev.turboism.test.plugin.RecordingPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.RecordingUiHost;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

class ThemeManagerServiceTest {

    private static final PluginLocalization ENGLISH = loadEnglishLocalization();

    @Test
    void headlessNullDialogFactoryDegradesCleanlyWithoutThrowing() throws Exception {
        final Harness harness = new Harness((owner, title, modal) -> null);
        harness.service.refreshCache();

        harness.service.open();
        javax.swing.SwingUtilities.invokeAndWait(() -> {});

        assertFalse(harness.service.isDialogOpen());
        assertEquals(null, harness.service.activeDialog());
    }

    @Test
    void importPackageReportsEveryTransferAndSaveOutcomeAccurately() {
        final ThemePackageData custom = sampleTheme("user.midnight", "Midnight Studio");
        final byte[] archiveBytes = ThemePackageArchive.encode(custom);

        // CANCELED
        final Harness canceled = new Harness((owner, title, modal) -> null);
        canceled.userFiles.requestResult =
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty());
        canceled.service.importPackage();
        assertLastNotification(canceled.uiHost, "ui-theme.package.import.canceled", "INFO", "Theme import canceled");

        // UNAVAILABLE
        final Harness unavailable = new Harness((owner, title, modal) -> null);
        unavailable.userFiles.requestResult = new UserFileRequestResult(
                UserFileRequestStatus.UNAVAILABLE,
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "host unavailable")));
        unavailable.service.importPackage();
        assertLastNotification(
                unavailable.uiHost,
                "ui-theme.package.import.unavailable",
                "WARNING",
                "Theme import failed: RUNTIME_UNAVAILABLE");

        // FAILED (read error)
        final Harness readFailed = new Harness((owner, title, modal) -> null);
        readFailed.userFiles.grantHandle();
        readFailed.userFiles.readResult = new UserFileReadResult<>(
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "disk read failed")),
                false);
        readFailed.service.importPackage();
        assertLastNotification(
                readFailed.uiHost, "ui-theme.package.import.failed", "WARNING", "Theme import failed: IO_FAILURE");

        // INVALID (corrupt zip)
        final Harness invalid = new Harness((owner, title, modal) -> null);
        invalid.userFiles.grantHandle();
        invalid.userFiles.readResult = new UserFileReadResult<>(
                Optional.of("not-a-zip".getBytes(StandardCharsets.UTF_8)), Optional.empty(), false);
        invalid.service.importPackage();
        final StatusNotification invalidNote = invalid.uiHost.lastNotification().orElseThrow();
        assertEquals("ui-theme.package.import.invalid", invalidNote.id());
        assertEquals("WARNING", invalidNote.severity());
        assertTrue(invalidNote.message().startsWith("Invalid theme package: "), invalidNote.message());
        assertFalse(invalidNote.message().contains("{0}"));

        // IMPORTED -> SAVED
        final Harness saved = new Harness((owner, title, modal) -> null);
        saved.userFiles.grantHandle();
        saved.userFiles.readResult = new UserFileReadResult<>(Optional.of(archiveBytes), Optional.empty(), false);
        saved.service.importPackage();
        assertLastNotification(
                saved.uiHost, "ui-theme.package.import.saved", "INFO", "Theme package imported: Midnight Studio");

        // IMPORTED -> CONFLICT (importing same id again)
        saved.service.importPackage();
        assertLastNotification(
                saved.uiHost,
                "ui-theme.package.import.conflict",
                "WARNING",
                "A theme with the same id already exists; import rejected");

        // IMPORTED -> SaveOutcome.FAILED
        final FailingWriteStorage failingStorage = new FailingWriteStorage();
        final Harness saveFailed = new Harness((owner, title, modal) -> null, failingStorage);
        saveFailed.userFiles.grantHandle();
        saveFailed.userFiles.readResult = new UserFileReadResult<>(Optional.of(archiveBytes), Optional.empty(), false);
        saveFailed.service.importPackage();
        assertLastNotification(
                saveFailed.uiHost, "ui-theme.package.import.save-failed", "WARNING", "Theme import failed: IO_FAILURE");
    }

    @Test
    void exportSelectedReportsEveryOutcomeAccurately() {
        final ThemePackageData custom = sampleTheme("user.midnight", "Midnight Studio");

        // No selection and native selection
        final Harness noSelection = new Harness((owner, title, modal) -> null);
        noSelection.service.exportSelected(null);
        assertLastNotification(
                noSelection.uiHost,
                "ui-theme.package.export.no-selection",
                "WARNING",
                "Select a theme to export first");
        noSelection.service.exportSelected(ThemeSelectionConfig.NATIVE_ID);
        assertLastNotification(
                noSelection.uiHost,
                "ui-theme.package.export.no-selection",
                "WARNING",
                "Select a theme to export first");

        // EXPORTED
        final Harness exported = new Harness((owner, title, modal) -> null);
        exported.repository.save(custom, true);
        exported.userFiles.grantHandle();
        exported.userFiles.writeResult = new UserFileWriteResult(true, Optional.empty());
        exported.service.exportSelected(custom.metadata().id());
        assertLastNotification(
                exported.uiHost, "ui-theme.package.export.exported", "INFO", "Theme package exported: Midnight Studio");

        // CANCELED
        exported.userFiles.requestResult =
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty());
        exported.service.exportSelected(custom.metadata().id());
        assertLastNotification(exported.uiHost, "ui-theme.package.export.canceled", "INFO", "Theme export canceled");

        // UNAVAILABLE
        exported.userFiles.requestResult = new UserFileRequestResult(
                UserFileRequestStatus.UNAVAILABLE,
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "host unavailable")));
        exported.service.exportSelected(custom.metadata().id());
        assertLastNotification(
                exported.uiHost,
                "ui-theme.package.export.unavailable",
                "WARNING",
                "Theme export failed: RUNTIME_UNAVAILABLE");

        // FAILED
        exported.userFiles.grantHandle();
        exported.userFiles.writeResult = new UserFileWriteResult(
                false, Optional.of(new UserFileError(UserFileErrorCode.IO_FAILURE, "write failed")));
        exported.service.exportSelected(custom.metadata().id());
        assertLastNotification(
                exported.uiHost, "ui-theme.package.export.failed", "WARNING", "Theme export failed: IO_FAILURE");
    }

    @Test
    void deleteSelectedEnforcesGuardsConfirmationAndErrorOutcomes() {
        final ThemePackageData custom = sampleTheme("user.midnight", "Midnight Studio");
        final Harness harness = new Harness((owner, title, modal) -> null);
        harness.repository.save(custom, true);
        harness.service.refreshCache();

        // No selection / Native
        harness.service.deleteSelected(null);
        assertLastNotification(
                harness.uiHost, "ui-theme.package.delete.no-selection", "WARNING", "No selected theme can be deleted");
        harness.service.deleteSelected(ThemeSelectionConfig.NATIVE_ID);
        assertLastNotification(
                harness.uiHost, "ui-theme.package.delete.no-selection", "WARNING", "No selected theme can be deleted");

        // Built-in theme refused
        harness.service.deleteSelected("turboism.nord");
        assertLastNotification(
                harness.uiHost, "ui-theme.package.delete.builtin", "WARNING", "Built-in themes cannot be deleted");

        // Confirmation declined -> canceled, package preserved
        harness.uiHost.setConfirmResult(false);
        harness.service.deleteSelected(custom.metadata().id());
        assertLastNotification(harness.uiHost, "ui-theme.package.delete.canceled", "INFO", "Theme delete canceled");
        assertTrue(harness.repository.find(custom.metadata().id()).isPresent());
        assertEquals(
                "Delete theme package?", harness.uiHost.lastConfirmRequest().title());
        assertTrue(harness.uiHost.lastConfirmRequest().body().contains("Midnight Studio"));

        // Restore failure when deleting currently selected theme
        harness.selectionConfig.saveSelectedThemeId(custom.metadata().id());
        harness.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.UNAVAILABLE;
        harness.appearance.restoreDiagnostic = Optional.of("appearance.restore.denied");
        harness.uiHost.setConfirmResult(true);
        harness.service.deleteSelected(custom.metadata().id());
        assertLastNotification(
                harness.uiHost,
                "ui-theme.package.delete.restore_failed",
                "WARNING",
                "Theme delete failed: appearance.restore.denied");
        assertTrue(harness.repository.find(custom.metadata().id()).isPresent());

        // Confirmation accepted -> DELETED
        harness.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.RESTORED;
        harness.appearance.restoreDiagnostic = Optional.empty();
        harness.service.deleteSelected(custom.metadata().id());
        assertLastNotification(
                harness.uiHost, "ui-theme.package.delete.deleted", "INFO", "Theme deleted: Midnight Studio");
        assertTrue(harness.repository.find(custom.metadata().id()).isEmpty());

        // Repository delete failure
        final FailingDeleteStorage failingDelete = new FailingDeleteStorage();
        final Harness deleteFailHarness = new Harness((owner, title, modal) -> null, failingDelete);
        deleteFailHarness.uiHost.setConfirmResult(true);
        deleteFailHarness.service.deleteSelected("user.locked");
        assertLastNotification(
                deleteFailHarness.uiHost,
                "ui-theme.package.delete.failed",
                "WARNING",
                "Theme delete failed: IO_FAILURE");
    }

    @Test
    void applyAndRestoreNativeFormatDiagnosticReasonWithoutRawPlaceholder() {
        final ThemePackageData custom = sampleTheme("user.midnight", "Midnight Studio");
        final Harness harness = new Harness((owner, title, modal) -> null);

        // Apply failure with diagnostic
        harness.appearance.applyOutcome = AppearanceApplyResult.Outcome.UNAVAILABLE;
        harness.appearance.applyDiagnostic = Optional.of("host.appearance.unavailable");
        harness.service.apply(custom);
        assertLastNotification(
                harness.uiHost,
                "ui-theme.selection.apply_failed",
                "WARNING",
                "Theme apply failed: host.appearance.unavailable");
        assertFalse(harness.uiHost.lastNotification().orElseThrow().message().contains("{0}"));

        // Apply failure without diagnostic falls back to outcome name
        harness.appearance.applyDiagnostic = Optional.empty();
        harness.service.apply(custom);
        assertLastNotification(
                harness.uiHost, "ui-theme.selection.apply_failed", "WARNING", "Theme apply failed: APPLY_FAILED");

        // Restore native failure with diagnostic
        harness.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.UNAVAILABLE;
        harness.appearance.restoreDiagnostic = Optional.of("host.restore.failed");
        harness.service.restoreNative();
        assertLastNotification(
                harness.uiHost,
                "ui-theme.selection.restore_failed",
                "WARNING",
                "Theme apply failed: host.restore.failed");
        assertFalse(harness.uiHost.lastNotification().orElseThrow().message().contains("{0}"));

        // Apply success
        harness.appearance.applyOutcome = AppearanceApplyResult.Outcome.APPLIED;
        harness.service.apply(custom);
        assertLastNotification(
                harness.uiHost,
                "ui-theme.selection.selected",
                "INFO",
                "Theme applied: Midnight Studio. Restart Cubism Editor to ensure the theme is applied correctly.");

        // Restore native success
        harness.appearance.restoreOutcome = AppearanceRestoreResult.Outcome.RESTORED;
        harness.service.restoreNative();
        assertLastNotification(
                harness.uiHost, "ui-theme.selection.restored_native", "INFO", "Restored native appearance");
    }

    private static void assertLastNotification(
            final RecordingUiHost uiHost, final String id, final String level, final String message) {
        final StatusNotification actual = uiHost.lastNotification().orElseThrow();
        assertEquals(id, actual.id());
        assertEquals(level, actual.severity());
        assertEquals(message, actual.message());
        assertFalse(actual.message().contains("{0}"), "Message must not contain raw placeholder: " + actual.message());
    }

    private static ThemePackageData sampleTheme(final String id, final String name) {
        return new ThemePackageData(
                new ThemePackageMetadata(
                        id,
                        name,
                        "High-contrast palette",
                        "Studio User",
                        "",
                        "1.2.0",
                        null,
                        ThemeBase.DARK,
                        ThemeIcons.DARK,
                        false),
                Map.of(
                        "CubismCommon.blue", "#598CFF",
                        "CubismCommon.background", "#121316",
                        "CubismCommon.surface", "#1F1F23",
                        "CubismCommon.foreground", "#E3E2E6"),
                Map.of(),
                null,
                null);
    }

    private static PluginLocalization loadEnglishLocalization() {
        final Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(
                Objects.requireNonNull(ThemeManagerServiceTest.class.getResourceAsStream(
                        "/META-INF/turboism/i18n/messages_en.properties")),
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return properties.getProperty(key, key);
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
        final StubAppearanceService appearance = new StubAppearanceService();
        final StubUserFiles userFiles = new StubUserFiles();
        final ThemePackageRepository repository;
        final ThemeSelectionConfig selectionConfig;
        final ThemeSelectionService selection;
        final ThemeManagerService service;

        Harness(final dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.DialogFactory dialogFactory) {
            this(dialogFactory, new InMemoryPluginStorage());
        }

        Harness(
                final dev.turboism.plugin.uitheme.ui.ThemeManagerDialog.DialogFactory dialogFactory,
                final PluginStorage storage) {
            this.repository = new ThemePackageRepository(storage);
            final InMemoryConfigRegistry configRegistry = new InMemoryConfigRegistry();
            this.selectionConfig = new ThemeSelectionConfig(configRegistry);
            this.selectionConfig.initialize().toCompletableFuture().join();
            this.selection = new ThemeSelectionService(appearance, selectionConfig);
            final BuiltinThemeAppearanceService builtins =
                    new BuiltinThemeAppearanceService(getClass().getClassLoader(), appearance, uiHost, ENGLISH);
            final RecordingPluginLogger logger = new RecordingPluginLogger();
            final ThemeEditorService editor = new ThemeEditorService(uiHost, repository, selection, ENGLISH, logger);
            this.service = new ThemeManagerService(
                    uiHost,
                    builtins,
                    repository,
                    new ThemePackageTransferService(userFiles),
                    selection,
                    selectionConfig,
                    logger,
                    ENGLISH,
                    editor,
                    dialogFactory);
        }
    }

    private static final class StubAppearanceService implements AppearanceService {
        AppearanceApplyResult.Outcome applyOutcome = AppearanceApplyResult.Outcome.APPLIED;
        Optional<String> applyDiagnostic = Optional.empty();
        AppearanceRestoreResult.Outcome restoreOutcome = AppearanceRestoreResult.Outcome.RESTORED;
        Optional<String> restoreDiagnostic = Optional.empty();
        private final AppearanceStatus status = new AppearanceStatus(
                AppearanceStatus.Availability.AVAILABLE,
                AppearanceStatus.Source.NATIVE,
                Optional.empty(),
                AppearanceBase.DARK,
                1,
                Optional.empty());

        @Override
        public CompletionStage<AppearanceStatus> current() {
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public CompletionStage<AppearanceApplyResult> apply(final AppearanceRequest request) {
            return CompletableFuture.completedFuture(new AppearanceApplyResult(applyOutcome, status, applyDiagnostic));
        }

        @Override
        public CompletionStage<AppearanceRestoreResult> restoreOwnedAppearance() {
            return CompletableFuture.completedFuture(
                    new AppearanceRestoreResult(restoreOutcome, status, restoreDiagnostic));
        }
    }

    private static final class StubUserFiles implements UserFileAccessService {
        UserFileRequestResult requestResult =
                new UserFileRequestResult(UserFileRequestStatus.CANCELED, Optional.empty(), Optional.empty());
        UserFileReadResult<byte[]> readResult =
                new UserFileReadResult<>(Optional.of(new byte[0]), Optional.empty(), false);
        UserFileWriteResult writeResult = new UserFileWriteResult(true, Optional.empty());

        void grantHandle() {
            requestResult = new UserFileRequestResult(
                    UserFileRequestStatus.GRANTED,
                    Optional.of(new UserFileHandle() {
                        private UserFileHandleState state = UserFileHandleState.ACTIVE;

                        @Override
                        public String id() {
                            return "stub-handle";
                        }

                        @Override
                        public String displayName() {
                            return "theme.zip";
                        }

                        @Override
                        public UserFileMode mode() {
                            return UserFileMode.READ;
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
                    }),
                    Optional.empty());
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
    }

    private static final class FailingWriteStorage extends InMemoryPluginStorage {
        @Override
        public CompletionStage<StorageWriteResult> writeBytesAtomic(final StoragePath path, final byte[] content) {
            return CompletableFuture.completedFuture(new StorageWriteResult(
                    false, Optional.of(new StorageError(StorageErrorCode.IO_FAILURE, "disk full", path))));
        }
    }

    private static final class FailingDeleteStorage extends InMemoryPluginStorage {
        @Override
        public CompletionStage<StorageMutationResult> delete(final StoragePath path, final boolean recursive) {
            return CompletableFuture.completedFuture(new StorageMutationResult(
                    false, Optional.of(new StorageError(StorageErrorCode.IO_FAILURE, "permission denied", path))));
        }
    }
}
