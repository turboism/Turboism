package dev.turboism.plugin.parameter.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvParameterExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FormDialogField;
import dev.turboism.sdk.ui.FormDialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiScheduler;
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
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.RecordingUiHost;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class NativeParameterCsvWorkflowTest {

    private static final String SAMPLE_11_COL_CSV = """
            GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color
            ,PARAMETER_GROUP,ParamGroupFace,Face,,,,,,Face group,
            ,PARAMETER,ParamAngleX,Angle X,ParamGroupFace,-30,0,30,FALSE,"Horizontal, head turn",#FF0000
            ,PARAMETER,ParamNewEye,Eye Open,ParamGroupFace,0,1,1,FALSE,Eye openness,
            """;

    @Test
    void exportStandardUtf8SendsExpectedCommandAndClosesHandle() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.exportNativeCsv();

        final FormDialogRequest form = uiHost.lastFormRequest();
        assertNotNull(form);
        assertEquals(ParameterCsvService.EXPORT_OPTIONS_DIALOG_ID, form.id());
        final FormDialogField encodingField = field(form, ParameterCsvService.FIELD_ENCODING);
        assertEquals(List.of("UTF-8", "Shift_JIS"), encodingField.options());

        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "UTF-8",
                                ParameterCsvService.FIELD_EXPORT_MODE,
                                "Standard (keep GUIDs)"));

        assertEquals(1, userFiles.requests.size());
        final UserFileRequest fileRequest = userFiles.requests.get(0);
        assertEquals(UserFileMode.WRITE, fileRequest.mode());
        assertEquals(UserFileLifetime.ONE_OPERATION, fileRequest.lifetime());
        assertEquals(List.of("csv"), fileRequest.allowedExtensions());

        assertEquals(1, editorCommands.requests.size());
        final EditorFileCommandRequest cmd = editorCommands.requests.get(0);
        assertEquals(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, cmd.command());
        assertEquals(EditorOverwritePolicy.REPLACE_EXISTING, cmd.overwritePolicy());
        final EditorCsvParameterExportOptions options =
                (EditorCsvParameterExportOptions) cmd.options().orElseThrow();
        assertEquals(EditorCsvEncoding.UTF_8, options.encoding());
        assertFalse(options.emptyGuid());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());

        final StatusNotification note = uiHost.lastNotification().orElseThrow();
        assertEquals(ParameterCsvService.EXPORT_COMPLETED, note.id());
        assertEquals("INFO", note.severity());
        assertEquals("Exported 2 parameter(s) and 1 group(s) to CSV.", note.message());
    }

    @Test
    void exportTemplateShiftJisOn5200SetsEmptyGuidAndShiftJis() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.2.00"), true);

        service.exportNativeCsv();
        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "Shift_JIS",
                                ParameterCsvService.FIELD_EXPORT_MODE,
                                "Reusable Template (clear GUIDs)"));

        final EditorFileCommandRequest cmd = editorCommands.requests.get(0);
        final EditorCsvParameterExportOptions options =
                (EditorCsvParameterExportOptions) cmd.options().orElseThrow();
        assertEquals(EditorCsvEncoding.SHIFT_JIS, options.encoding());
        assertTrue(options.emptyGuid());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());
        assertEquals(
                "Exported template CSV (empty GUIDs) with 2 parameter(s) and 1 group(s).",
                uiHost.lastNotification().orElseThrow().message());
    }

    @Test
    void versionGatingHidesShiftJisBelow5200AndWhenVersionUnknown() {
        for (final Optional<String> version :
                List.of(Optional.of("5.0.00"), Optional.of("5.1.03"), Optional.<String>empty())) {
            final RecordingUiHost uiHost = new RecordingUiHost();
            final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
            final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
            final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, version, true);

            service.exportNativeCsv();
            final FormDialogField encodingField = field(uiHost.lastFormRequest(), ParameterCsvService.FIELD_ENCODING);
            assertEquals(List.of("UTF-8"), encodingField.options(), "version=" + version);

            // Even if a caller injects Shift_JIS into the callback map, it must fall back to UTF-8.
            uiHost.lastFormListener()
                    .onResult(
                            true,
                            "accept",
                            Map.of(
                                    ParameterCsvService.FIELD_ENCODING,
                                    "Shift_JIS",
                                    ParameterCsvService.FIELD_EXPORT_MODE,
                                    "Standard (keep GUIDs)"));

            final EditorCsvParameterExportOptions options = (EditorCsvParameterExportOptions)
                    editorCommands.requests.get(0).options().orElseThrow();
            assertEquals(EditorCsvEncoding.UTF_8, options.encoding(), "version=" + version);
        }
    }

    @Test
    void exportCancelDoesNotRequestFileOrExecuteCommand() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.exportNativeCsv();
        uiHost.lastFormListener().onResult(false, "cancel", Map.of());

        assertTrue(userFiles.requests.isEmpty());
        assertTrue(editorCommands.requests.isEmpty());
        assertEquals(
                ParameterCsvService.EXPORT_CANCELLED,
                uiHost.lastNotification().orElseThrow().id());
    }

    @Test
    void importReplaceExistingReusesSameSessionHandleAfterPreflightConfirmation() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        uiHost.setConfirmResult(true);
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        userFiles.readBytesPayload = SAMPLE_11_COL_CSV.getBytes(StandardCharsets.UTF_8);
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.importNativeCsv();

        assertEquals(1, userFiles.requests.size());
        final UserFileRequest fileRequest = userFiles.requests.get(0);
        assertEquals(UserFileMode.READ, fileRequest.mode());
        assertEquals(UserFileLifetime.UNTIL_DISABLE, fileRequest.lifetime());
        assertEquals(List.of("csv"), fileRequest.allowedExtensions());

        final FormDialogRequest optionsForm = uiHost.lastFormRequest();
        assertNotNull(optionsForm);
        assertEquals(ParameterCsvService.IMPORT_OPTIONS_DIALOG_ID, optionsForm.id());
        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "UTF-8",
                                ParameterCsvService.FIELD_IMPORT_MODE,
                                "Replace Existing Parameters (Single Undo)"));

        // Verify bounded read used the granted handle.
        final FakeHandle grantedHandle = userFiles.handles.get(0);
        assertEquals(NativeParameterCsvPreflight.MAX_PREVIEW_BYTES, userFiles.lastReadMaxBytes);

        // Verify confirmation dialog included exact preflight counts.
        final DialogRequest confirm = uiHost.lastConfirmRequest();
        assertNotNull(confirm);
        assertEquals(ParameterCsvService.IMPORT_CONFIRM_DIALOG_ID, confirm.id());
        assertEquals(
                "Replace existing parameters in one Undo step? This removes 2 parameter(s) and 1 non-root group(s), imports 2 parameter(s) and 1 group(s), and affects 2 binding(s) across 2 parameter(s) (0 conflict(s)).",
                confirm.body());

        // Verify the SAME active handle was passed to EditorCommandService and then closed.
        assertEquals(1, editorCommands.requests.size());
        final EditorFileCommandRequest cmd = editorCommands.requests.get(0);
        assertEquals(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, cmd.command());
        assertSame(grantedHandle, cmd.file());
        assertEquals(UserFileHandleState.ACTIVE, editorCommands.handleStateAtExecution);
        final EditorCsvParameterImportOptions options =
                (EditorCsvParameterImportOptions) cmd.options().orElseThrow();
        assertEquals(EditorCsvEncoding.UTF_8, options.encoding());
        assertTrue(options.replaceExisting());
        assertEquals(1, grantedHandle.closeCount.get());
        assertEquals(
                ParameterCsvService.IMPORT_COMPLETED,
                uiHost.lastNotification().orElseThrow().id());
    }

    @Test
    void importIncrementalModeComputesAddedUpdatedAndBindingImpact() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        uiHost.setConfirmResult(true);
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        userFiles.readBytesPayload = SAMPLE_11_COL_CSV.getBytes(StandardCharsets.UTF_8);
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.importNativeCsv();
        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "UTF-8",
                                ParameterCsvService.FIELD_IMPORT_MODE,
                                "Merge / Update Existing"));

        final DialogRequest confirm = uiHost.lastConfirmRequest();
        assertNotNull(confirm);
        assertEquals(
                "Import 2 parameter(s) and 1 group(s) into the active model (2 existing parameter(s): 1 added, 0 updated, 1 conflict(s))? 1 binding(s) across 1 parameter(s) may be affected.",
                confirm.body());

        final EditorCsvParameterImportOptions options = (EditorCsvParameterImportOptions)
                editorCommands.requests.get(0).options().orElseThrow();
        assertFalse(options.replaceExisting());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());
    }

    @Test
    void importCancelAtConfirmationExecutesNoCommandAndClosesHandle() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        uiHost.setConfirmResult(false);
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        userFiles.readBytesPayload = SAMPLE_11_COL_CSV.getBytes(StandardCharsets.UTF_8);
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.importNativeCsv();
        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "UTF-8",
                                ParameterCsvService.FIELD_IMPORT_MODE,
                                "Replace Existing Parameters (Single Undo)"));

        assertTrue(editorCommands.requests.isEmpty());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());
        assertEquals(
                ParameterCsvService.IMPORT_CANCELLED,
                uiHost.lastNotification().orElseThrow().id());
    }

    @Test
    void importCancelAtOptionsDialogClosesHandleWithoutReading() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.importNativeCsv();
        uiHost.lastFormListener().onResult(false, "cancel", Map.of());

        assertEquals(0, userFiles.readCalls);
        assertTrue(editorCommands.requests.isEmpty());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());
        assertEquals(
                ParameterCsvService.IMPORT_CANCELLED,
                uiHost.lastNotification().orElseThrow().id());
    }

    @Test
    void importRejectsTruncatedOrMalformedCsvAndClosesHandle() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        userFiles.readTruncated = true;
        userFiles.readBytesPayload = SAMPLE_11_COL_CSV.getBytes(StandardCharsets.UTF_8);
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), true);

        service.importNativeCsv();
        uiHost.lastFormListener()
                .onResult(
                        true,
                        "accept",
                        Map.of(
                                ParameterCsvService.FIELD_ENCODING,
                                "UTF-8",
                                ParameterCsvService.FIELD_IMPORT_MODE,
                                "Merge / Update Existing"));

        assertNull(uiHost.lastConfirmRequest());
        assertTrue(editorCommands.requests.isEmpty());
        assertEquals(1, userFiles.handles.get(0).closeCount.get());
        assertEquals(
                ParameterCsvService.IMPORT_FAILED,
                uiHost.lastNotification().orElseThrow().id());
    }

    @Test
    void importShiftJisDecodesJapaneseNamesProperly() {
        final String japaneseCsv = """
                GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color
                ,PARAMETER_GROUP,ParamGroupFace,顔,,,,,,顔グループ,
                ,PARAMETER,ParamAngleX,角度 X,ParamGroupFace,-30,0,30,FALSE,左右回転,
                """;
        final byte[] sjisBytes = japaneseCsv.getBytes(Charset.forName("Shift_JIS"));
        final NativeParameterCsvPreflight.ParseResult parsed =
                NativeParameterCsvPreflight.parse(sjisBytes, EditorCsvEncoding.SHIFT_JIS.charset());
        assertTrue(parsed.errors().isEmpty(), "errors=" + parsed.errors());
        assertEquals(1, parsed.parameters().size());
        assertEquals(1, parsed.groups().size());
        assertEquals("角度 X", parsed.parameters().get(0).name());
        assertEquals("顔", parsed.groups().get(0).name());
    }

    @Test
    void noActiveModelDegradesGracefullyWithoutOpeningDialogs() {
        final RecordingUiHost uiHost = new RecordingUiHost();
        final FakeUserFileAccessService userFiles = new FakeUserFileAccessService();
        final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
        final ParameterCsvService service = newService(uiHost, userFiles, editorCommands, Optional.of("5.3.05"), false);

        service.exportNativeCsv();
        service.importNativeCsv();

        assertNull(uiHost.lastFormRequest());
        assertTrue(userFiles.requests.isEmpty());
        assertTrue(editorCommands.requests.isEmpty());
        assertEquals(2, uiHost.notifications().size());
        assertEquals(
                ParameterCsvService.EXPORT_UNAVAILABLE,
                uiHost.notifications().get(0).id());
        assertEquals(
                ParameterCsvService.IMPORT_UNAVAILABLE,
                uiHost.notifications().get(1).id());
    }

    @Test
    void incrementalPreflightOnlyReadsBindingsForMatchedOrConflictingParametersInsideSingleReadScope() {
        final CountingPreflightModel model = new CountingPreflightModel(100);
        final String csv = """
                GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color
                guid-param-0,PARAMETER,Param0,Angle 0,,-30,0,30,FALSE,,
                ,PARAMETER,Param1,Conflict 1,,-30,0,30,FALSE,,
                ,PARAMETER,ParamBrandNew,Brand New,,-30,0,30,FALSE,,
                """;
        final NativeParameterCsvPreflight.ParseResult parsed = NativeParameterCsvPreflight.parseText(csv);
        assertTrue(parsed.errors().isEmpty(), parsed.errors().toString());

        final NativeParameterCsvPreflight.ImportImpactSummary summary =
                NativeParameterCsvPreflight.analyze(model, parsed, false);

        assertEquals(1, model.openReadScopeCalls.get(), "analyze() must open exactly one ReadScope");
        assertEquals(1, model.closeReadScopeCalls.get(), "analyze() must close its ReadScope");
        assertEquals(
                Map.of("Param0", 1, "Param1", 1),
                model.bindingReadCallsByParamId,
                "incremental preflight must only read bindings for matched or conflicting parameters");
        assertEquals(100, summary.existingParameterCount());
        assertEquals(3, summary.incomingParameterCount());
        assertEquals(1, summary.addedParameterCount());
        assertEquals(1, summary.updatedParameterCount());
        assertEquals(1, summary.conflictCount());
        assertEquals(2, summary.affectedBindingCount());
        assertEquals(2, summary.affectedBoundParameterCount());
    }

    @Test
    void replaceExistingPreflightReadsAllParametersInsideSingleReadScope() {
        final CountingPreflightModel model = new CountingPreflightModel(50);
        final String csv = """
                GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color
                ,PARAMETER,ParamNew,New,,-30,0,30,FALSE,,
                """;
        final NativeParameterCsvPreflight.ParseResult parsed = NativeParameterCsvPreflight.parseText(csv);
        assertTrue(parsed.errors().isEmpty(), parsed.errors().toString());

        final NativeParameterCsvPreflight.ImportImpactSummary summary =
                NativeParameterCsvPreflight.analyze(model, parsed, true);

        assertEquals(1, model.openReadScopeCalls.get(), "replaceExisting must open exactly one ReadScope");
        assertEquals(1, model.closeReadScopeCalls.get(), "replaceExisting must close its ReadScope");
        assertEquals(50, model.bindingReadCallsByParamId.size());
        assertEquals(50, model.readsInsideActiveScope.get(), "every binding read must occur inside the open ReadScope");
        assertEquals(50, summary.existingParameterCount());
        assertEquals(50, summary.removedParameterCount());
        assertEquals(50, summary.affectedBindingCount());
        assertEquals(50, summary.affectedBoundParameterCount());
    }

    @Test
    void asyncReadPreviewDispatchesPreflightToUiThreadWithScopedReads() throws Exception {
        final RecordingUiHost uiHost = new RecordingUiHost();
        uiHost.setConfirmResult(false);
        final CountingPreflightModel model = new CountingPreflightModel(40);
        final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
            final Thread t = new Thread(r, "test-io-thread");
            t.setDaemon(true);
            return t;
        });
        final ExecutorService uiExecutor = Executors.newSingleThreadExecutor(r -> {
            final Thread t = new Thread(r, "test-ui-thread");
            t.setDaemon(true);
            return t;
        });
        try {
            final AtomicReference<Thread> uiThreadRef = new AtomicReference<>();
            uiExecutor.submit(() -> uiThreadRef.set(Thread.currentThread())).get(5, TimeUnit.SECONDS);

            final AtomicInteger uiCallCount = new AtomicInteger();
            final CountDownLatch completedLatch = new CountDownLatch(1);
            final UiScheduler uiScheduler = new UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    uiExecutor.execute(work);
                    return () -> {};
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    uiExecutor.execute(work);
                    return () -> {};
                }

                @Override
                public <T> T callOnUiThread(final Supplier<T> work, final Duration timeout) {
                    uiCallCount.incrementAndGet();
                    try {
                        return uiExecutor.submit(work::get).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex);
                    }
                }
            };

            final CompletableFuture<UserFileReadResult<byte[]>> asyncRead = new CompletableFuture<>();
            final FakeUserFileAccessService userFiles = new FakeUserFileAccessService() {
                @Override
                public CompletionStage<UserFileReadResult<byte[]>> readBytes(
                        final UserFileHandle handle, final int maxBytes) {
                    return asyncRead;
                }
            };
            final FakeEditorCommandService editorCommands = new FakeEditorCommandService();
            final CubismFacade cubism = new TestCubismFacade(true) {
                @Override
                public CubismModelAccess model() {
                    return () -> model;
                }
            };
            final FakePluginContext context =
                    FakePluginContext.builder().uiScheduler(uiScheduler).build();
            final ParameterCsvService service = new ParameterCsvService(
                    cubism,
                    context,
                    uiHost,
                    userFiles,
                    editorCommands,
                    englishLocalization(),
                    () -> Optional.of("5.3.05"));

            service.importNativeCsv();
            uiHost.lastFormListener()
                    .onResult(
                            true,
                            "accept",
                            Map.of(
                                    ParameterCsvService.FIELD_ENCODING,
                                    "UTF-8",
                                    ParameterCsvService.FIELD_IMPORT_MODE,
                                    "Merge / Update Existing"));

            final byte[] payload = """
                    GUID,Types,ID,Name,Group,Min,Default,Max,Repeat,Description,Label color
                    guid-param-0,PARAMETER,Param0,Angle 0,,-30,0,30,FALSE,,
                    ,PARAMETER,ParamBrandNew,Brand New,,-30,0,30,FALSE,,
                    """.getBytes(StandardCharsets.UTF_8);
            ioExecutor.execute(() -> {
                asyncRead.complete(new UserFileReadResult<>(Optional.of(payload), Optional.empty(), false));
                completedLatch.countDown();
            });
            assertTrue(completedLatch.await(5, TimeUnit.SECONDS));

            assertEquals(1, uiCallCount.get(), "async preflight must dispatch to UI thread once");
            assertEquals(1, model.openReadScopeCalls.get());
            assertEquals(1, model.closeReadScopeCalls.get());
            assertSame(uiThreadRef.get(), model.openReadScopeThread.get(), "ReadScope must open on UI thread");
            assertSame(uiThreadRef.get(), model.closeReadScopeThread.get(), "ReadScope must close on UI thread");
            assertEquals(Map.of("Param0", 1), model.bindingReadCallsByParamId);
        } finally {
            ioExecutor.shutdownNow();
            uiExecutor.shutdownNow();
        }
    }

    private static final class CountingPreflightModel implements CubismModel {
        final AtomicInteger openReadScopeCalls = new AtomicInteger();
        final AtomicInteger closeReadScopeCalls = new AtomicInteger();
        final AtomicInteger readsInsideActiveScope = new AtomicInteger();
        final AtomicBoolean scopeOpen = new AtomicBoolean();
        final AtomicReference<Thread> openReadScopeThread = new AtomicReference<>();
        final AtomicReference<Thread> closeReadScopeThread = new AtomicReference<>();
        final Map<String, Integer> bindingReadCallsByParamId = new LinkedHashMap<>();
        private final List<Parameter> params;

        CountingPreflightModel(final int count) {
            final List<Parameter> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                final String id = "Param" + i;
                final String guid = "guid-param-" + i;
                final ParameterId paramId = new ParameterId(id);
                final ParameterBinding binding = new ParameterBinding(
                        ParameterBindingTarget.artMesh(new ArtMeshId("Mesh" + i)),
                        paramId,
                        ParameterBindingFamily.KEYFORM_GRID,
                        List.of());
                list.add(new Parameter() {
                    @Override
                    public ParameterId id() {
                        return paramId;
                    }

                    @Override
                    public String guid() {
                        return guid;
                    }

                    @Override
                    public float getValue() {
                        return 0f;
                    }

                    @Override
                    public float getMinimumValue() {
                        return -30f;
                    }

                    @Override
                    public float getMaximumValue() {
                        return 30f;
                    }

                    @Override
                    public float getDefaultValue() {
                        return 0f;
                    }

                    @Override
                    public void setValue(final float value) {}

                    @Override
                    public List<ParameterBinding> getParameterBindings() {
                        bindingReadCallsByParamId.merge(id, 1, Integer::sum);
                        if (scopeOpen.get()) {
                            readsInsideActiveScope.incrementAndGet();
                        }
                        return List.of(binding);
                    }
                });
            }
            this.params = List.copyOf(list);
        }

        @Override
        public ReadScope openReadScope() {
            openReadScopeCalls.incrementAndGet();
            openReadScopeThread.set(Thread.currentThread());
            scopeOpen.set(true);
            return () -> {
                closeReadScopeCalls.incrementAndGet();
                closeReadScopeThread.set(Thread.currentThread());
                scopeOpen.set(false);
            };
        }

        @Override
        public ModelId id() {
            return new ModelId("counting-model");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return params;
                }

                @Override
                public Parameter find(final ParameterId id) {
                    return params.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElseThrow();
                }
            };
        }

        @Override
        public ParameterGroups parameterGroups() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}
    }

    private static FormDialogField field(final FormDialogRequest request, final String id) {
        return request.fields().stream()
                .filter(candidate -> candidate.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static ParameterCsvService newService(
            final RecordingUiHost uiHost,
            final FakeUserFileAccessService userFiles,
            final FakeEditorCommandService editorCommands,
            final Optional<String> cubismVersion,
            final boolean hasActiveModel) {
        final CubismFacade cubism = new TestCubismFacade(hasActiveModel);
        final FakePluginContext context = FakePluginContext.builder().build();
        return new ParameterCsvService(
                cubism, context, uiHost, userFiles, editorCommands, englishLocalization(), () -> cubismVersion);
    }

    private static PluginLocalization englishLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return switch (key) {
                    case "parameter.csv.dialog.cancel" -> "Cancel";
                    case "parameter.csv.encoding.label" -> "CSV Encoding";
                    case "parameter.csv.export.accept" -> "Choose File & Export";
                    case "parameter.csv.export.cancelled" -> "Parameter CSV export was cancelled.";
                    case "parameter.csv.export.chooser.title" -> "Export Parameters CSV";
                    case "parameter.csv.export.completed" -> "Exported {0} parameter(s) and {1} group(s) to CSV.";
                    case "parameter.csv.export.completed.template" ->
                        "Exported template CSV (empty GUIDs) with {0} parameter(s) and {1} group(s).";
                    case "parameter.csv.export.failed" -> "Parameter CSV export failed: {0}";
                    case "parameter.csv.export.mode.label" -> "Export Mode";
                    case "parameter.csv.export.mode.standard" -> "Standard (keep GUIDs)";
                    case "parameter.csv.export.mode.template" -> "Reusable Template (clear GUIDs)";
                    case "parameter.csv.export.no-model" -> "Open a Cubism model before exporting parameters CSV.";
                    case "parameter.csv.export.options.title" -> "Export Parameters CSV";
                    case "parameter.csv.export.unavailable" -> "Parameter CSV export is unavailable in this session.";
                    case "parameter.csv.import.accept" -> "Review Impact & Continue";
                    case "parameter.csv.import.cancelled" -> "Parameter CSV import was cancelled.";
                    case "parameter.csv.import.chooser.title" -> "Import Parameters CSV";
                    case "parameter.csv.import.completed" -> "Imported {0} parameter(s) and {1} group(s) from CSV.";
                    case "parameter.csv.import.confirm.body.incremental" ->
                        "Import {0} parameter(s) and {1} group(s) into the active model ({2} existing parameter(s): {3} added, {4} updated, {5} conflict(s))? {6} binding(s) across {7} parameter(s) may be affected.";
                    case "parameter.csv.import.confirm.body.replace" ->
                        "Replace existing parameters in one Undo step? This removes {0} parameter(s) and {1} non-root group(s), imports {2} parameter(s) and {3} group(s), and affects {4} binding(s) across {5} parameter(s) ({6} conflict(s)).";
                    case "parameter.csv.import.confirm.title" -> "Confirm Parameter CSV Import";
                    case "parameter.csv.import.failed" -> "Parameter CSV import failed: {0}";
                    case "parameter.csv.import.mode.incremental" -> "Merge / Update Existing";
                    case "parameter.csv.import.mode.label" -> "Import Mode";
                    case "parameter.csv.import.mode.replace" -> "Replace Existing Parameters (Single Undo)";
                    case "parameter.csv.import.no-model" -> "Open a Cubism model before importing parameters CSV.";
                    case "parameter.csv.import.options.title" -> "Import Parameters CSV";
                    case "parameter.csv.import.unavailable" -> "Parameter CSV import is unavailable in this session.";
                    default -> key;
                };
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }

    private static final class FakeHandle implements UserFileHandle {
        private final String id;
        private final UserFileMode mode;
        private final UserFileLifetime lifetime;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicInteger closeCount = new AtomicInteger();

        FakeHandle(final String id, final UserFileMode mode, final UserFileLifetime lifetime) {
            this.id = id;
            this.mode = mode;
            this.lifetime = lifetime;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public String displayName() {
            return "parameters.csv";
        }

        @Override
        public UserFileMode mode() {
            return mode;
        }

        @Override
        public UserFileLifetime lifetime() {
            return lifetime;
        }

        @Override
        public UserFileHandleState state() {
            return closed.get() ? UserFileHandleState.CLOSED : UserFileHandleState.ACTIVE;
        }

        @Override
        public void revoke() {
            closed.set(true);
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                closeCount.incrementAndGet();
            }
        }
    }

    private static class FakeUserFileAccessService implements UserFileAccessService {
        final List<UserFileRequest> requests = new ArrayList<>();
        final List<FakeHandle> handles = new ArrayList<>();
        byte[] readBytesPayload = new byte[0];
        boolean readTruncated;
        int readCalls;
        int lastReadMaxBytes;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public CompletionStage<UserFileRequestResult> request(final UserFileRequest request) {
            requests.add(request);
            final FakeHandle handle = new FakeHandle("handle-" + requests.size(), request.mode(), request.lifetime());
            handles.add(handle);
            return CompletableFuture.completedFuture(
                    new UserFileRequestResult(UserFileRequestStatus.GRANTED, Optional.of(handle), Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileReadResult<String>> readUtf8(final UserFileHandle handle, final int maxBytes) {
            return CompletableFuture.completedFuture(new UserFileReadResult<>(
                    Optional.of(new String(readBytesPayload, StandardCharsets.UTF_8)),
                    Optional.empty(),
                    readTruncated));
        }

        @Override
        public CompletionStage<UserFileReadResult<byte[]>> readBytes(final UserFileHandle handle, final int maxBytes) {
            readCalls++;
            lastReadMaxBytes = maxBytes;
            if (handle.state() != UserFileHandleState.ACTIVE) {
                return CompletableFuture.completedFuture(new UserFileReadResult<>(
                        Optional.empty(),
                        Optional.of(new UserFileError(UserFileErrorCode.GRANT_REVOKED, "closed")),
                        false));
            }
            return CompletableFuture.completedFuture(
                    new UserFileReadResult<>(Optional.of(readBytesPayload), Optional.empty(), readTruncated));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeUtf8Atomic(final UserFileHandle handle, final String content) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
        }

        @Override
        public CompletionStage<UserFileWriteResult> writeBytesAtomic(final UserFileHandle handle, final byte[] bytes) {
            return CompletableFuture.completedFuture(new UserFileWriteResult(true, Optional.empty()));
        }
    }

    private static final class FakeEditorCommandService implements EditorCommandService {
        final List<EditorFileCommandRequest> requests = new ArrayList<>();
        UserFileHandleState handleStateAtExecution;
        EditorCommandResult.Status status = EditorCommandResult.Status.EXECUTED;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Set<EditorCommand> available() {
            return Set.of();
        }

        @Override
        public EditorCommandResult execute(final EditorCommand command) {
            return new EditorCommandResult(status, command.id());
        }

        @Override
        public EditorCommandResult execute(final EditorFileCommandRequest request) {
            requests.add(request);
            handleStateAtExecution = request.file().state();
            return new EditorCommandResult(status, request.commandId());
        }

        @Override
        public EditorCommandResult execute(final EditorParameterizedRequest request) {
            return new EditorCommandResult(status, request.commandId());
        }
    }

    private static class TestCubismFacade implements CubismFacade {
        private final boolean hasActiveModel;

        TestCubismFacade(final boolean hasActiveModel) {
            this.hasActiveModel = hasActiveModel;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            return Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.empty();
        }

        @Override
        public boolean isHostPresent() {
            return hasActiveModel;
        }

        @Override
        public CubismModelAccess model() {
            return () -> {
                if (!hasActiveModel) {
                    throw new IllegalStateException("No active model");
                }
                return new FakeModel();
            };
        }
    }

    private static final class FakeModel implements CubismModel {
        private final Parameter angleX = simpleParameter("ParamAngleX", "ArtMeshFace");
        private final Parameter angleY = simpleParameter("ParamAngleY", "ArtMeshHair");
        private final ParameterGroup rootGroup = new ParameterGroup() {
            @Override
            public ParameterGroupId id() {
                return new ParameterGroupId("Root");
            }

            @Override
            public Optional<String> name() {
                return Optional.of("Root");
            }

            @Override
            public Optional<ParameterGroupId> parentId() {
                return Optional.empty();
            }

            @Override
            public List<ParameterGroupId> childGroupIds() {
                return List.of(new ParameterGroupId("ParamGroupFace"));
            }

            @Override
            public List<ParameterId> parameterIds() {
                return List.of();
            }
        };
        private final ParameterGroup faceGroup = new ParameterGroup() {
            @Override
            public ParameterGroupId id() {
                return new ParameterGroupId("ParamGroupFace");
            }

            @Override
            public Optional<String> name() {
                return Optional.of("Face");
            }

            @Override
            public Optional<ParameterGroupId> parentId() {
                return Optional.of(new ParameterGroupId("Root"));
            }

            @Override
            public List<ParameterGroupId> childGroupIds() {
                return List.of();
            }

            @Override
            public List<ParameterId> parameterIds() {
                return List.of(angleX.id(), angleY.id());
            }
        };

        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return List.of(angleX, angleY);
                }

                @Override
                public Parameter find(final ParameterId id) {
                    if (angleX.id().equals(id)) {
                        return angleX;
                    }
                    if (angleY.id().equals(id)) {
                        return angleY;
                    }
                    throw new NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public ParameterGroups parameterGroups() {
            return new ParameterGroups() {
                @Override
                public List<ParameterGroup> all() {
                    return List.of(rootGroup, faceGroup);
                }

                @Override
                public ParameterGroup root() {
                    return rootGroup;
                }

                @Override
                public ParameterGroup find(final ParameterGroupId id) {
                    if (rootGroup.id().equals(id)) {
                        return rootGroup;
                    }
                    if (faceGroup.id().equals(id)) {
                        return faceGroup;
                    }
                    throw new NoSuchElementException(id.value());
                }
            };
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}

        private static Parameter simpleParameter(final String id, final String boundMeshId) {
            final ParameterId paramId = new ParameterId(id);
            final ParameterBinding binding = new ParameterBinding(
                    ParameterBindingTarget.artMesh(new ArtMeshId(boundMeshId)),
                    paramId,
                    ParameterBindingFamily.KEYFORM_GRID,
                    List.of());
            return new Parameter() {
                @Override
                public ParameterId id() {
                    return paramId;
                }

                @Override
                public float getValue() {
                    return 0.0f;
                }

                @Override
                public float getMinimumValue() {
                    return -30.0f;
                }

                @Override
                public float getMaximumValue() {
                    return 30.0f;
                }

                @Override
                public float getDefaultValue() {
                    return 0.0f;
                }

                @Override
                public void setValue(final float value) {}

                @Override
                public List<ParameterBinding> getParameterBindings() {
                    return List.of(binding);
                }
            };
        }
    }
}
