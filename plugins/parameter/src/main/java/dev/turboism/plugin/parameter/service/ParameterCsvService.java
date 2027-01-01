package dev.turboism.plugin.parameter.service;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorCsvEncoding;
import dev.turboism.sdk.cubism.command.EditorCsvParameterExportOptions;
import dev.turboism.sdk.cubism.command.EditorCsvParameterImportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.FormDialogField;
import dev.turboism.sdk.ui.FormDialogRequest;
import dev.turboism.sdk.ui.FormFieldKind;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * SDK-only parameter CSV import/export service.
 *
 * <p>Provides two clearly separated workflows:</p>
 * <ul>
 *   <li><strong>Native 11-column parameter definition CSV workflow</strong>
 *       ({@link #exportNativeCsv()} / {@link #importNativeCsv()}): uses
 *       {@link UserFileAccessService}, {@link EditorCommandService}, and
 *       {@link UiHostCapabilityService} dialogs to write real 11-column Cubism parameter/group
 *       CSVs (with optional {@code emptyGuid} template mode) and safely import them (with
 *       preflight binding-impact confirmation and single-Undo-group {@code replaceExisting}).</li>
 *   <li><strong>Legacy 2-column {@code id,value} parameter value workflow</strong>
 *       ({@link #exportValueCsv()} / {@link #importValueCsv()}): retained for callers and tests
 *       using the legacy in-memory / {@link CsvContentProvider} contract.</li>
 * </ul>
 */
public final class ParameterCsvService {

    /** Export action id. */
    public static final String EXPORT_ACTION_ID = "parameter.csv.export";
    /** Import action id. */
    public static final String IMPORT_ACTION_ID = "parameter.csv.import";
    /** Export completed. */
    public static final String EXPORT_COMPLETED = "parameter.csv.export.completed";
    /** Export cancelled. */
    public static final String EXPORT_CANCELLED = "parameter.csv.export.cancelled";
    /** Export unavailable. */
    public static final String EXPORT_UNAVAILABLE = "parameter.csv.export.unavailable";
    /** Export failed. */
    public static final String EXPORT_FAILED = "parameter.csv.export.failed";
    /** Import completed. */
    public static final String IMPORT_COMPLETED = "parameter.csv.import.completed";
    /** Import cancelled. */
    public static final String IMPORT_CANCELLED = "parameter.csv.import.cancelled";
    /** Import unavailable. */
    public static final String IMPORT_UNAVAILABLE = "parameter.csv.import.unavailable";
    /** Import failed. */
    public static final String IMPORT_FAILED = "parameter.csv.import.failed";

    static final String EXPORT_OPTIONS_DIALOG_ID = "parameter.csv.export.options";
    static final String IMPORT_OPTIONS_DIALOG_ID = "parameter.csv.import.options";
    static final String IMPORT_CONFIRM_DIALOG_ID = "parameter.csv.import.confirm";
    static final String FIELD_ENCODING = "encoding";
    static final String FIELD_EXPORT_MODE = "exportMode";
    static final String FIELD_IMPORT_MODE = "importMode";

    static final int MAX_CSV_CHARACTERS = 1_000_000;
    static final int MAX_CSV_ROWS = 10_000;
    private static final List<String> CSV_EXTENSIONS = List.of("csv");
    private static final Duration PREFLIGHT_UI_TIMEOUT = Duration.ofSeconds(15);

    private final CubismFacade cubism;
    private final UiHostCapabilityService uiHost;
    private final UiScheduler uiScheduler;
    private final CsvContentProvider csvContentProvider;
    private final UserFileAccessService userFiles;
    private final EditorCommandService editorCommands;
    private final PluginLocalization localization;
    private final Supplier<Optional<String>> cubismVersionSupplier;
    private final boolean nativeWorkflowDefault;
    private final PluginLogger logger;

    private String lastExportCsv = "";

    /**
     * Creates a new {@code ParameterCsvService} instance in legacy 2-column value mode.
     *
     * @param cubism the cubism facade
     * @param pluginContext the plugin context
     * @param uiHost the ui host
     */
    public ParameterCsvService(
            final CubismFacade cubism, final PluginContext pluginContext, final UiHostCapabilityService uiHost) {
        this(cubism, pluginContext, uiHost, CsvContentProvider.unavailable());
    }

    /**
     * Creates a new {@code ParameterCsvService} instance in legacy 2-column value mode with an
     * explicit content provider.
     *
     * @param cubism the cubism facade
     * @param pluginContext the plugin context
     * @param uiHost the ui host
     * @param csvContentProvider the csv content provider
     */
    public ParameterCsvService(
            final CubismFacade cubism,
            final PluginContext pluginContext,
            final UiHostCapabilityService uiHost,
            final CsvContentProvider csvContentProvider) {
        this(
                cubism,
                pluginContext,
                uiHost,
                csvContentProvider,
                UserFileAccessService.unavailable(),
                EditorCommandService.unavailable(),
                fallbackLocalization(pluginContext),
                () -> resolveCubismVersion(cubism),
                false);
    }

    /**
     * Creates a new {@code ParameterCsvService} instance wired for the native 11-column parameter
     * CSV export and import workflow.
     *
     * @param cubism the cubism facade
     * @param pluginContext the plugin context
     * @param uiHost the ui host
     * @param userFiles mediated user file access service
     * @param editorCommands typed editor command service
     * @param localization plugin localization catalog
     */
    public ParameterCsvService(
            final CubismFacade cubism,
            final PluginContext pluginContext,
            final UiHostCapabilityService uiHost,
            final UserFileAccessService userFiles,
            final EditorCommandService editorCommands,
            final PluginLocalization localization) {
        this(
                cubism,
                pluginContext,
                uiHost,
                CsvContentProvider.unavailable(),
                userFiles,
                editorCommands,
                localization,
                () -> resolveCubismVersion(cubism),
                true);
    }

    ParameterCsvService(
            final CubismFacade cubism,
            final PluginContext pluginContext,
            final UiHostCapabilityService uiHost,
            final UserFileAccessService userFiles,
            final EditorCommandService editorCommands,
            final PluginLocalization localization,
            final Supplier<Optional<String>> cubismVersionSupplier) {
        this(
                cubism,
                pluginContext,
                uiHost,
                CsvContentProvider.unavailable(),
                userFiles,
                editorCommands,
                localization,
                cubismVersionSupplier,
                true);
    }

    private ParameterCsvService(
            final CubismFacade cubism,
            final PluginContext pluginContext,
            final UiHostCapabilityService uiHost,
            final CsvContentProvider csvContentProvider,
            final UserFileAccessService userFiles,
            final EditorCommandService editorCommands,
            final PluginLocalization localization,
            final Supplier<Optional<String>> cubismVersionSupplier,
            final boolean nativeWorkflowDefault) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        Objects.requireNonNull(pluginContext, "pluginContext");
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.uiScheduler = pluginContext.uiScheduler();
        this.csvContentProvider = Objects.requireNonNull(csvContentProvider, "csvContentProvider");
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
        this.localization = Objects.requireNonNull(localization, "localization");
        this.cubismVersionSupplier = Objects.requireNonNull(cubismVersionSupplier, "cubismVersionSupplier");
        this.nativeWorkflowDefault = nativeWorkflowDefault;
        this.logger = Objects.requireNonNull(pluginContext.logger(), "pluginContext.logger()");
    }

    /**
     * @return the CSV text produced by the most recent {@link #exportValueCsv()} call, or the empty
     *         string when legacy value export has never run or found no parameters to export
     */
    public String lastExportCsv() {
        return lastExportCsv;
    }

    /**
     * Runs the configured CSV export workflow: native 11-column parameter CSV export when wired
     * with native file/command services, or legacy 2-column in-memory value export otherwise.
     */
    public void exportCsv() {
        if (nativeWorkflowDefault) {
            exportNativeCsv();
        } else {
            exportValueCsv();
        }
    }

    /**
     * Runs the configured CSV import workflow: native 11-column parameter CSV import with preflight
     * confirmation when wired with native file/command services, or legacy 2-column value import
     * otherwise.
     */
    public void importCsv() {
        if (nativeWorkflowDefault) {
            importNativeCsv();
        } else {
            importValueCsv();
        }
    }

    /**
     * Exports the active model's native 11-column parameter and parameter-group CSV to a
     * user-chosen file through {@link UserFileAccessService} and
     * {@link EditorFileCommand#CSV_EXPORT_MODEL_IDS_PARAMETER}.
     */
    public void exportNativeCsv() {
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            uiHost.notifyStatus(
                    new StatusNotification(EXPORT_UNAVAILABLE, "WARNING", text("parameter.csv.export.no-model")));
            return;
        }
        if (!userFiles.isAvailable() || !editorCommands.isAvailable()) {
            uiHost.notifyStatus(
                    new StatusNotification(EXPORT_UNAVAILABLE, "WARNING", text("parameter.csv.export.unavailable")));
            return;
        }

        final List<EditorCsvEncoding> supportedEncodings = supportedEncodings();
        final List<String> encodingChoices =
                supportedEncodings.stream().map(EditorCsvEncoding::charsetName).toList();
        final String standardLabel = text("parameter.csv.export.mode.standard");
        final String templateLabel = text("parameter.csv.export.mode.template");

        final FormDialogRequest optionsRequest = new FormDialogRequest(
                EXPORT_OPTIONS_DIALOG_ID,
                text("parameter.csv.export.options.title"),
                List.of(
                        new FormDialogField(
                                FIELD_ENCODING,
                                text("parameter.csv.encoding.label"),
                                EditorCsvEncoding.UTF_8.charsetName(),
                                FormFieldKind.SELECT,
                                encodingChoices),
                        new FormDialogField(
                                FIELD_EXPORT_MODE,
                                text("parameter.csv.export.mode.label"),
                                standardLabel,
                                FormFieldKind.SELECT,
                                List.of(standardLabel, templateLabel))),
                text("parameter.csv.export.accept"),
                text("parameter.csv.dialog.cancel"));

        try {
            uiHost.openFormDialog(optionsRequest, (accepted, actionId, values) -> {
                if (!accepted) {
                    uiHost.notifyStatus(new StatusNotification(
                            EXPORT_CANCELLED, "WARNING", text("parameter.csv.export.cancelled")));
                    return;
                }
                final EditorCsvEncoding encoding =
                        resolveChosenEncoding(values == null ? null : values.get(FIELD_ENCODING), supportedEncodings);
                final boolean emptyGuid = templateLabel.equals(values == null ? null : values.get(FIELD_EXPORT_MODE));
                requestExportFileAndExecute(encoding, emptyGuid);
            });
        } catch (RuntimeException dialogFailure) {
            logger.warn("Parameter CSV export options dialog failed: " + safeMessage(dialogFailure));
            uiHost.notifyStatus(
                    new StatusNotification(EXPORT_UNAVAILABLE, "WARNING", text("parameter.csv.export.unavailable")));
        }
    }

    private void requestExportFileAndExecute(final EditorCsvEncoding encoding, final boolean emptyGuid) {
        final UserFileRequest request = new UserFileRequest(
                "parameter.csv.export.file",
                text("parameter.csv.export.chooser.title"),
                CSV_EXTENSIONS,
                UserFileMode.WRITE,
                UserFileLifetime.ONE_OPERATION);

        userFiles.request(request).whenComplete((result, error) -> {
            if (error != null) {
                logger.warn("Parameter CSV export file request failed: " + safeMessage(error));
                uiHost.notifyStatus(new StatusNotification(
                        EXPORT_FAILED, "WARNING", format("parameter.csv.export.failed", safeMessage(error))));
                return;
            }
            if (result == null || result.status() == UserFileRequestStatus.CANCELED) {
                uiHost.notifyStatus(
                        new StatusNotification(EXPORT_CANCELLED, "WARNING", text("parameter.csv.export.cancelled")));
                return;
            }
            if (result.status() != UserFileRequestStatus.GRANTED
                    || result.handle().isEmpty()) {
                final String detail = result.error()
                        .map(err -> err.code().name())
                        .orElse(result.status().name());
                uiHost.notifyStatus(new StatusNotification(
                        EXPORT_UNAVAILABLE, "WARNING", format("parameter.csv.export.failed", detail)));
                return;
            }

            final UserFileHandle handle = result.handle().orElseThrow();
            try (handle) {
                final CubismModel activeModel = activeModelOrNull();
                if (activeModel == null) {
                    uiHost.notifyStatus(new StatusNotification(
                            EXPORT_UNAVAILABLE, "WARNING", text("parameter.csv.export.no-model")));
                    return;
                }
                final int parameterCount = activeModel.parameters().all().size();
                final int groupCount = NativeParameterCsvPreflight.countNonRootParameterGroups(activeModel);
                final EditorCsvParameterExportOptions options =
                        new EditorCsvParameterExportOptions(encoding, emptyGuid);
                final EditorCommandResult cmdResult = editorCommands.execute(new EditorFileCommandRequest(
                        EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER,
                        handle,
                        EditorOverwritePolicy.REPLACE_EXISTING,
                        Optional.of(options)));
                if (cmdResult.executed()) {
                    final String messageKey =
                            emptyGuid ? "parameter.csv.export.completed.template" : "parameter.csv.export.completed";
                    uiHost.notifyStatus(new StatusNotification(
                            EXPORT_COMPLETED, "INFO", format(messageKey, parameterCount, groupCount)));
                } else {
                    uiHost.notifyStatus(new StatusNotification(
                            EXPORT_FAILED,
                            "WARNING",
                            format(
                                    "parameter.csv.export.failed",
                                    cmdResult.status().name())));
                }
            } catch (RuntimeException failure) {
                logger.warn("Parameter CSV export command failed: " + safeMessage(failure));
                uiHost.notifyStatus(new StatusNotification(
                        EXPORT_FAILED, "WARNING", format("parameter.csv.export.failed", safeMessage(failure))));
            }
        });
    }

    /**
     * Imports a native 11-column parameter and parameter-group CSV from a user-chosen file through
     * {@link UserFileAccessService} and {@link EditorFileCommand#CSV_IMPORT_MODEL_IDS_PARAMETER}.
     *
     * <p>Reads bounded preview bytes from the session-scoped read handle, computes a preflight
     * conflict and binding-impact summary against the active model, requests user confirmation,
     * and reuses the same active handle for the native single-Undo-group import.</p>
     */
    public void importNativeCsv() {
        final CubismModel model = activeModelOrNull();
        if (model == null) {
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_UNAVAILABLE, "WARNING", text("parameter.csv.import.no-model")));
            return;
        }
        if (!userFiles.isAvailable() || !editorCommands.isAvailable()) {
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_UNAVAILABLE, "WARNING", text("parameter.csv.import.unavailable")));
            return;
        }

        final UserFileRequest request = new UserFileRequest(
                "parameter.csv.import.file",
                text("parameter.csv.import.chooser.title"),
                CSV_EXTENSIONS,
                UserFileMode.READ,
                UserFileLifetime.UNTIL_DISABLE);

        userFiles.request(request).whenComplete((result, error) -> {
            if (error != null) {
                logger.warn("Parameter CSV import file request failed: " + safeMessage(error));
                uiHost.notifyStatus(new StatusNotification(
                        IMPORT_FAILED, "WARNING", format("parameter.csv.import.failed", safeMessage(error))));
                return;
            }
            if (result == null || result.status() == UserFileRequestStatus.CANCELED) {
                uiHost.notifyStatus(
                        new StatusNotification(IMPORT_CANCELLED, "WARNING", text("parameter.csv.import.cancelled")));
                return;
            }
            if (result.status() != UserFileRequestStatus.GRANTED
                    || result.handle().isEmpty()) {
                final String detail = result.error()
                        .map(err -> err.code().name())
                        .orElse(result.status().name());
                uiHost.notifyStatus(new StatusNotification(
                        IMPORT_UNAVAILABLE, "WARNING", format("parameter.csv.import.failed", detail)));
                return;
            }

            final UserFileHandle handle = result.handle().orElseThrow();
            openImportOptionsDialog(handle);
        });
    }

    private void openImportOptionsDialog(final UserFileHandle handle) {
        final List<EditorCsvEncoding> supportedEncodings = supportedEncodings();
        final List<String> encodingChoices =
                supportedEncodings.stream().map(EditorCsvEncoding::charsetName).toList();
        final String incrementalLabel = text("parameter.csv.import.mode.incremental");
        final String replaceLabel = text("parameter.csv.import.mode.replace");

        final FormDialogRequest optionsRequest = new FormDialogRequest(
                IMPORT_OPTIONS_DIALOG_ID,
                text("parameter.csv.import.options.title"),
                List.of(
                        new FormDialogField(
                                FIELD_ENCODING,
                                text("parameter.csv.encoding.label"),
                                EditorCsvEncoding.UTF_8.charsetName(),
                                FormFieldKind.SELECT,
                                encodingChoices),
                        new FormDialogField(
                                FIELD_IMPORT_MODE,
                                text("parameter.csv.import.mode.label"),
                                incrementalLabel,
                                FormFieldKind.SELECT,
                                List.of(incrementalLabel, replaceLabel))),
                text("parameter.csv.import.accept"),
                text("parameter.csv.dialog.cancel"));

        try {
            uiHost.openFormDialog(optionsRequest, (accepted, actionId, values) -> {
                if (!accepted) {
                    closeQuietly(handle);
                    uiHost.notifyStatus(new StatusNotification(
                            IMPORT_CANCELLED, "WARNING", text("parameter.csv.import.cancelled")));
                    return;
                }
                final EditorCsvEncoding encoding =
                        resolveChosenEncoding(values == null ? null : values.get(FIELD_ENCODING), supportedEncodings);
                final boolean replaceExisting =
                        replaceLabel.equals(values == null ? null : values.get(FIELD_IMPORT_MODE));
                readPreviewAndConfirmImport(handle, encoding, replaceExisting);
            });
        } catch (RuntimeException dialogFailure) {
            closeQuietly(handle);
            logger.warn("Parameter CSV import options dialog failed: " + safeMessage(dialogFailure));
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_UNAVAILABLE, "WARNING", text("parameter.csv.import.unavailable")));
        }
    }

    private void readPreviewAndConfirmImport(
            final UserFileHandle handle, final EditorCsvEncoding encoding, final boolean replaceExisting) {
        userFiles
                .readBytes(handle, NativeParameterCsvPreflight.MAX_PREVIEW_BYTES)
                .whenComplete((readResult, error) -> {
                    if (error != null) {
                        closeQuietly(handle);
                        logger.warn("Parameter CSV preview read failed: " + safeMessage(error));
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED, "WARNING", format("parameter.csv.import.failed", safeMessage(error))));
                        return;
                    }
                    if (readResult == null
                            || readResult.error().isPresent()
                            || readResult.value().isEmpty()) {
                        closeQuietly(handle);
                        final String detail = readResult == null
                                ? "unreadable file"
                                : readResult
                                        .error()
                                        .map(err -> err.code().name())
                                        .orElse("empty file");
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED, "WARNING", format("parameter.csv.import.failed", detail)));
                        return;
                    }
                    if (readResult.truncated()) {
                        closeQuietly(handle);
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED,
                                "WARNING",
                                format(
                                        "parameter.csv.import.failed",
                                        "CSV exceeds maximum preview size of "
                                                + NativeParameterCsvPreflight.MAX_PREVIEW_BYTES + " bytes")));
                        return;
                    }

                    final NativeParameterCsvPreflight.ParseResult parsed =
                            NativeParameterCsvPreflight.parse(readResult.value().orElseThrow(), encoding.charset());
                    if (!parsed.errors().isEmpty()) {
                        closeQuietly(handle);
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED,
                                "WARNING",
                                format(
                                        "parameter.csv.import.failed",
                                        parsed.errors().get(0))));
                        return;
                    }
                    if (parsed.isEmpty()) {
                        closeQuietly(handle);
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_UNAVAILABLE,
                                "WARNING",
                                format("parameter.csv.import.failed", "no parameter rows")));
                        return;
                    }

                    final NativeParameterCsvPreflight.ImportImpactSummary summary;
                    try {
                        summary = analyzePreflightOnUiThread(parsed, replaceExisting);
                    } catch (RuntimeException preflightFailure) {
                        closeQuietly(handle);
                        logger.warn("Parameter CSV preflight analysis failed: " + safeMessage(preflightFailure));
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED,
                                "WARNING",
                                format("parameter.csv.import.failed", safeMessage(preflightFailure))));
                        return;
                    }
                    if (summary == null) {
                        closeQuietly(handle);
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_UNAVAILABLE, "WARNING", text("parameter.csv.import.no-model")));
                        return;
                    }
                    final String confirmBody = buildImportConfirmationBody(summary, replaceExisting);
                    final boolean confirmed;
                    try {
                        confirmed = uiHost.confirmDialog(new DialogRequest(
                                IMPORT_CONFIRM_DIALOG_ID, text("parameter.csv.import.confirm.title"), confirmBody));
                    } catch (RuntimeException confirmFailure) {
                        closeQuietly(handle);
                        logger.warn("Parameter CSV import confirmation dialog failed: " + safeMessage(confirmFailure));
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED,
                                "WARNING",
                                format("parameter.csv.import.failed", safeMessage(confirmFailure))));
                        return;
                    }

                    if (!confirmed) {
                        closeQuietly(handle);
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_CANCELLED, "WARNING", text("parameter.csv.import.cancelled")));
                        return;
                    }

                    try (handle) {
                        final EditorCsvParameterImportOptions options =
                                new EditorCsvParameterImportOptions(encoding, replaceExisting);
                        final EditorCommandResult cmdResult = editorCommands.execute(new EditorFileCommandRequest(
                                EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER,
                                handle,
                                EditorOverwritePolicy.REJECT_EXISTING,
                                Optional.of(options)));
                        if (cmdResult.executed()) {
                            uiHost.notifyStatus(new StatusNotification(
                                    IMPORT_COMPLETED,
                                    "INFO",
                                    format(
                                            "parameter.csv.import.completed",
                                            summary.incomingParameterCount(),
                                            summary.incomingGroupCount())));
                        } else {
                            uiHost.notifyStatus(new StatusNotification(
                                    IMPORT_FAILED,
                                    "WARNING",
                                    format(
                                            "parameter.csv.import.failed",
                                            cmdResult.status().name())));
                        }
                    } catch (RuntimeException failure) {
                        logger.warn("Parameter CSV import command failed: " + safeMessage(failure));
                        uiHost.notifyStatus(new StatusNotification(
                                IMPORT_FAILED, "WARNING", format("parameter.csv.import.failed", safeMessage(failure))));
                    }
                });
    }

    private NativeParameterCsvPreflight.ImportImpactSummary analyzePreflightOnUiThread(
            final NativeParameterCsvPreflight.ParseResult parsed, final boolean replaceExisting) {
        final Supplier<NativeParameterCsvPreflight.ImportImpactSummary> work = () -> {
            final CubismModel activeModel = activeModelOrNull();
            if (activeModel == null) {
                return null;
            }
            return NativeParameterCsvPreflight.analyze(activeModel, parsed, replaceExisting);
        };
        return uiScheduler != null ? uiScheduler.callOnUiThread(work, PREFLIGHT_UI_TIMEOUT) : work.get();
    }

    private String buildImportConfirmationBody(
            final NativeParameterCsvPreflight.ImportImpactSummary summary, final boolean replaceExisting) {
        if (replaceExisting) {
            return format(
                    "parameter.csv.import.confirm.body.replace",
                    summary.removedParameterCount(),
                    summary.removedNonRootGroupCount(),
                    summary.incomingParameterCount(),
                    summary.incomingGroupCount(),
                    summary.affectedBindingCount(),
                    summary.affectedBoundParameterCount(),
                    summary.conflictCount());
        }
        return format(
                "parameter.csv.import.confirm.body.incremental",
                summary.incomingParameterCount(),
                summary.incomingGroupCount(),
                summary.existingParameterCount(),
                summary.addedParameterCount(),
                summary.updatedParameterCount(),
                summary.conflictCount(),
                summary.affectedBindingCount(),
                summary.affectedBoundParameterCount());
    }

    List<EditorCsvEncoding> supportedEncodings() {
        final Optional<String> version = cubismVersionSupplier.get();
        if (version.isPresent() && EditorCsvEncoding.SHIFT_JIS.supports(version.get())) {
            return List.of(EditorCsvEncoding.UTF_8, EditorCsvEncoding.SHIFT_JIS);
        }
        return List.of(EditorCsvEncoding.UTF_8);
    }

    private static EditorCsvEncoding resolveChosenEncoding(
            final String rawSelection, final List<EditorCsvEncoding> supported) {
        if (rawSelection != null) {
            final String trimmed = rawSelection.trim();
            for (final EditorCsvEncoding candidate : supported) {
                if (candidate.charsetName().equalsIgnoreCase(trimmed)
                        || candidate.name().equalsIgnoreCase(trimmed)) {
                    return candidate;
                }
            }
        }
        return EditorCsvEncoding.UTF_8;
    }

    private CubismModel activeModelOrNull() {
        try {
            return cubism.model().active();
        } catch (IllegalStateException | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    private void closeQuietly(final UserFileHandle handle) {
        if (handle == null) {
            return;
        }
        try {
            handle.close();
        } catch (RuntimeException closeFailure) {
            logger.warn("Failed to close parameter CSV file handle: " + safeMessage(closeFailure));
        }
    }

    static Optional<String> resolveCubismVersion(final CubismFacade cubism) {
        try {
            final DeformBrushService deformBrush = cubism.deformBrush();
            if (deformBrush != null && deformBrush.isAvailable()) {
                final DeformBrushCapabilities caps = deformBrush.capabilities();
                if (caps != null
                        && caps.cubismVersion() != null
                        && !caps.cubismVersion().isBlank()) {
                    return Optional.of(caps.cubismVersion().trim());
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to Core runtime version fallback.
        }
        try {
            final CoreRuntimeInfo core = cubism.coreRuntime();
            if (core != null && core.isAvailable()) {
                final CoreVersion version = core.version();
                if (version != null) {
                    return Optional.of(String.format(
                            Locale.ROOT, "%d.%d.%02d", version.major(), version.minor(), version.patch()));
                }
            }
        } catch (RuntimeException ignored) {
            // Fail closed to unknown version (UTF-8 only).
        }
        return Optional.empty();
    }

    /**
     * Legacy 2-column {@code id,value} export: renders the active model's parameter values to CSV
     * and keeps the text in {@link #lastExportCsv()}.
     *
     * <p>Writes no file; retained for backward compatibility with existing 2-column value tests
     * and callers.</p>
     */
    public void exportValueCsv() {
        final List<Parameter> parameters;
        try {
            parameters = cubism.model().active().parameters().all();
        } catch (IllegalStateException | UnsupportedOperationException unavailable) {
            lastExportCsv = "";
            uiHost.notifyStatus(new StatusNotification(
                    EXPORT_UNAVAILABLE, "WARNING", "No parameters are available for CSV export."));
            return;
        }
        if (parameters.isEmpty()) {
            lastExportCsv = "";
            uiHost.notifyStatus(new StatusNotification(
                    EXPORT_UNAVAILABLE, "WARNING", "No parameters are available for CSV export."));
            return;
        }
        lastExportCsv = toModelCsv(parameters);
        uiHost.notifyStatus(new StatusNotification(
                EXPORT_COMPLETED, "INFO", "Exported " + parameters.size() + " parameter(s) to CSV."));
    }

    /**
     * Legacy 2-column {@code id,value} import: asks the host for a CSV file via
     * {@link UiHostCapabilityService#requestFile} and applies its numeric rows through
     * {@link CsvContentProvider}.
     */
    public void importValueCsv() {
        final Optional<String> chosen = uiHost.requestFile(
                new FileChooserRequest("parameter.csv.import.file", "Import parameter CSV", List.of("csv")));
        if (chosen.isEmpty()) {
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_CANCELLED, "WARNING", "Parameter CSV import was cancelled."));
            return;
        }
        final Optional<String> content = csvContentProvider.read(chosen.orElseThrow());
        if (content.isEmpty() || content.orElseThrow().isBlank()) {
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_UNAVAILABLE, "WARNING", "Parameter CSV content is unavailable."));
            return;
        }
        applyCsv(content.orElseThrow());
    }

    void applyCsv(final String csvText) {
        final ParseResult parsed = parseCsvStrict(csvText);
        if (!parsed.errors().isEmpty()) {
            uiHost.notifyStatus(new StatusNotification(
                    IMPORT_FAILED,
                    "WARNING",
                    "Parameter CSV import failed: " + parsed.errors().get(0)));
            return;
        }
        if (parsed.rows().isEmpty()) {
            uiHost.notifyStatus(
                    new StatusNotification(IMPORT_UNAVAILABLE, "WARNING", "Parameter CSV content is unavailable."));
            return;
        }

        final CubismModel model;
        try {
            model = cubism.model().active();
        } catch (IllegalStateException | UnsupportedOperationException unavailable) {
            uiHost.notifyStatus(new StatusNotification(
                    IMPORT_UNAVAILABLE, "WARNING", "Active model is unavailable for parameter CSV import."));
            return;
        }

        final List<ResolvedWrite> writes = new ArrayList<>();
        try {
            for (final CsvRow row : parsed.rows()) {
                final Parameter parameter = model.parameters().find(new ParameterId(row.id()));
                if (row.value() < parameter.getMinimumValue() || row.value() > parameter.getMaximumValue()) {
                    throw new IllegalArgumentException("parameter " + row.id() + " is outside ["
                            + parameter.getMinimumValue() + "," + parameter.getMaximumValue() + "]");
                }
                writes.add(new ResolvedWrite(parameter, row.value()));
            }
        } catch (RuntimeException validationFailure) {
            uiHost.notifyStatus(new StatusNotification(
                    IMPORT_FAILED, "WARNING", "Parameter CSV import failed: " + safeMessage(validationFailure)));
            return;
        }

        try {
            // One ambient transaction coalesces the per-write native palette
            // refresh into a single structure rebuild and makes the import
            // atomic (all rows or rolled back).
            final AuthoringTransactionResult<Void> transactionResult = cubism.authoringTransactions()
                    .execute(AuthoringTransactionOptions.of("Parameter CSV import"), () -> {
                        writeAll(writes);
                        return null;
                    });
            if (transactionResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE
                    || transactionResult.outcome() == AuthoringTransactionOutcome.REJECTED_SCOPE) {
                // No backend or already inside an ambient transaction — sequential
                // writes still join the ambient scope and coalesce the same way.
                writeAll(writes);
            } else if (!transactionResult.successful()) {
                logger.warn("Parameter CSV import transaction did not commit: " + transactionResult.outcome());
                uiHost.notifyStatus(new StatusNotification(
                        IMPORT_FAILED, "WARNING", "Parameter CSV import failed. The transaction did not commit."));
                return;
            }
            uiHost.notifyStatus(new StatusNotification(
                    IMPORT_COMPLETED, "INFO", "Imported " + parsed.rows().size() + " parameter value(s) from CSV."));
        } catch (RuntimeException failure) {
            logger.warn(
                    "Parameter CSV import failed safely: " + failure.getClass().getSimpleName());
            uiHost.notifyStatus(new StatusNotification(
                    IMPORT_FAILED, "WARNING", "Parameter CSV import failed. Some values may require Undo in Cubism."));
        }
    }

    private static void writeAll(final List<ResolvedWrite> writes) {
        for (final ResolvedWrite write : writes) {
            write.parameter().setValue(write.value());
        }
    }

    private String text(final String key) {
        return localization.text(key);
    }

    private String format(final String key, final Object... arguments) {
        return localization.format(key, arguments);
    }

    private static PluginLocalization fallbackLocalization(final PluginContext context) {
        final PluginLocalization service = context.localization();
        if (service != null && service.isAvailable()) {
            return service;
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return false;
            }
        };
    }

    private static String safeMessage(final Throwable failure) {
        if (failure == null) {
            return "unknown error";
        }
        final Throwable root = failure.getCause() != null && failure instanceof java.util.concurrent.CompletionException
                ? failure.getCause()
                : failure;
        final String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }

    private static String toModelCsv(final List<Parameter> parameters) {
        final StringBuilder builder = new StringBuilder("id,value\n");
        for (final Parameter parameter : parameters) {
            final String id = parameter.id().value();
            final float value = parameter.getValue();
            appendCsvRow(builder, id, value);
        }
        return builder.toString();
    }

    private static void appendCsvRow(final StringBuilder builder, final String id, final double value) {
        if (id.contains(",") || id.contains("\"") || id.contains("\n")) {
            throw new IllegalArgumentException("parameter id must not contain comma, quote, or newline: " + id);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("parameter value must be finite: " + id);
        }
        builder.append(id).append(',').append(value).append('\n');
    }

    static ParseResult parseCsvStrict(final String csvText) {
        Objects.requireNonNull(csvText, "csvText");
        final List<CsvRow> rows = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        if (csvText.length() > MAX_CSV_CHARACTERS) {
            return new ParseResult(
                    List.of(), List.of("CSV exceeds maximum size of " + MAX_CSV_CHARACTERS + " characters"));
        }

        final Map<String, Integer> firstLineById = new LinkedHashMap<>();
        int lineNo = 0;
        final java.util.Iterator<String> lines = csvText.lines().iterator();
        while (lines.hasNext()) {
            lineNo++;
            final String line = lines.next().trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final int comma = line.indexOf(',');
            if (comma <= 0 || comma == line.length() - 1 || comma != line.lastIndexOf(',')) {
                errors.add("line " + lineNo + ": expected exactly id,value");
                continue;
            }
            final String id = line.substring(0, comma).trim();
            final String valueText = line.substring(comma + 1).trim();
            if (id.contains("\"") || id.isEmpty()) {
                errors.add("line " + lineNo + ": invalid parameter id");
                continue;
            }
            if ("id".equalsIgnoreCase(id) && "value".equalsIgnoreCase(valueText)) {
                continue;
            }
            if (firstLineById.containsKey(id)) {
                errors.add("line " + lineNo + ": duplicate parameter id from line " + firstLineById.get(id));
                continue;
            }
            if (rows.size() >= MAX_CSV_ROWS) {
                errors.add("CSV exceeds maximum row count of " + MAX_CSV_ROWS);
                break;
            }
            try {
                final float value = Float.parseFloat(valueText);
                if (!Float.isFinite(value)) {
                    errors.add("line " + lineNo + ": numeric value must be finite");
                    continue;
                }
                rows.add(new CsvRow(id, value));
                firstLineById.put(id, lineNo);
            } catch (NumberFormatException ex) {
                errors.add("line " + lineNo + ": invalid numeric value");
            }
        }
        return new ParseResult(List.copyOf(rows), List.copyOf(errors));
    }

    /**
     * Supplies the text of the CSV file the user picked to
     * {@link ParameterCsvService#importCsv()}.
     *
     * <p>A seam that keeps file access outside this service: callers wire in whichever granted
     * read path is appropriate, while the default provider reports the content as
     * unavailable.</p>
     */
    @FunctionalInterface
    public interface CsvContentProvider {
        /**
         * @param relativePath the file the user chose in the import chooser
         * @return the file's CSV text, or empty when it cannot be read
         */
        Optional<String> read(String relativePath);

        /**
         * @return a provider whose reads always come back empty, so import reports the content
         *     as unavailable instead of touching the filesystem
         */
        static CsvContentProvider unavailable() {
            return ignored -> Optional.empty();
        }
    }

    record CsvRow(String id, float value) {}

    private record ResolvedWrite(Parameter parameter, float value) {}

    record ParseResult(List<CsvRow> rows, List<String> errors) {}
}
