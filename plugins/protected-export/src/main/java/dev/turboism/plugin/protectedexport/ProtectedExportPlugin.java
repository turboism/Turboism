package dev.turboism.plugin.protectedexport;

import dev.turboism.plugin.protectedexport.service.ProtectedExportPlanner;
import dev.turboism.plugin.protectedexport.service.ProtectedExportSettings;
import dev.turboism.plugin.protectedexport.service.ProtectedExportWatermarkInspector;
import dev.turboism.plugin.protectedexport.ui.ExportPreflightWindow;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.export.ExportSettingsDecision;
import dev.turboism.sdk.cubism.export.ProtectedExportContribution;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightIssue;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskOutcomeStatus;
import dev.turboism.sdk.task.TaskRejectionReason;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Registers the default-off protected-export option, the deterministic planner, the hardening
 * settings schema, and the read-only forensic watermark inspector action.
 *
 * <p>The export option stays a narrow SDK-only seam: an unchecked export is a native passthrough,
 * while a checked export hands control to the runtime orchestrator. Hardening toggles and
 * forensic watermark configuration are persisted through typed plugin config and read live by
 * the runtime orchestrator on each export session.</p>
 */
public final class ProtectedExportPlugin implements TurboismPlugin {

    static final String OPTION_ID = "protected-export";
    static final String OPTION_LABEL_KEY = "protected-export.option";
    static final String UNAVAILABLE_KEY = "protected-export.unavailable";
    static final String INSPECT_WATERMARK_ACTION_ID = "protected-export.inspect-watermark";
    static final String EXPORT_PREFLIGHT_ACTION_ID = "protected-export.preflight";

    private static final int MAX_INSPECT_BYTES = 128 * 1024 * 1024;
    private static final double PERCENT_SCALE = 100.0;
    private static final int PREFLIGHT_MENU_ORDER = 155;
    private static final int INSPECT_MENU_ORDER = 160;
    private static final String TURBOISM_MENU_PREFIX = "Turboism/";
    private static final String INSPECT_REQUEST_ID = "protected-export.inspect-watermark.file";
    private static final String INSPECT_DIALOG_ID = "protected-export.inspect-watermark.result";
    private static final String INSPECT_TASK_ID_PREFIX = "protected-export.inspect-watermark.";
    private static final String PREFLIGHT_TASK_ID_PREFIX = "protected-export.preflight.";
    private static final Duration UI_TEARDOWN_TIMEOUT = Duration.ofSeconds(3);
    private static final List<String> INSPECT_EXTENSIONS = List.of("moc3", "png", "zip");
    private static final String CHANNEL_MOC3 = "moc3";
    private static final StoragePath LEDGER_STORAGE_PATH =
            new StoragePath(StorageRoot.DATA, ProtectedExportWatermarkInspector.LEDGER_FILE_NAME);

    private final AtomicLong inspectTaskSequence = new AtomicLong();
    private final AtomicLong preflightTaskSequence = new AtomicLong();
    private final AtomicLong preflightGeneration = new AtomicLong();
    private volatile PluginContext context;
    private volatile Registration registration;
    private volatile Registration settingsRegistration;
    private volatile Registration inspectActionRegistration;
    private volatile Registration inspectMenuRegistration;
    private volatile Registration preflightActionRegistration;
    private volatile Registration preflightMenuRegistration;
    private volatile ExportPreflightWindow preflightWindow;
    private volatile TaskHandle activePreflightTask;
    private volatile ProtectedExportSettings settings;
    private volatile boolean enabled;
    private volatile Object registrationToken;

    @Override
    public synchronized void init(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        if (registration != null || enabled) {
            disable();
        }
        this.context = context;
        this.registrationToken = null;
        this.settings = null;
        this.enabled = false;
    }

    @Override
    public synchronized void enable() {
        final PluginContext activeContext = requireContext();
        if (registration != null || enabled) {
            return;
        }
        final Object callbackToken = new Object();
        try {
            final Registration candidate = Objects.requireNonNull(
                    activeContext
                            .services()
                            .require(ExportSettingsContributionService.class)
                            .contributeProtectedExport(new ProtectedExportContribution(
                                    OPTION_ID,
                                    OPTION_LABEL_KEY,
                                    (selected, documentId, modelId) ->
                                            decide(callbackToken, selected, documentId, modelId),
                                    new ProtectedExportPlanner())),
                    "export settings registration");
            registrationToken = callbackToken;
            registration = candidate;
            enabled = true;
            registerHardeningSettings(activeContext);
            registerInspectAction(activeContext, callbackToken);
            registerPreflightAction(activeContext, callbackToken);
        } catch (RuntimeException unavailable) {
            registrationToken = null;
            registration = null;
            enabled = false;
            warnSafely(
                    activeContext,
                    "Protected export option registration is unavailable; protected export remains unavailable.");
        }
    }

    @Override
    public synchronized void disable() {
        final PluginContext activeContext = context;
        final Registration activeRegistration = registration;
        final Registration activeSettings = settingsRegistration;
        final Registration activeInspect = inspectActionRegistration;
        final Registration activeInspectMenu = inspectMenuRegistration;
        final Registration activePreflight = preflightActionRegistration;
        final Registration activePreflightMenu = preflightMenuRegistration;
        final ExportPreflightWindow activeWindow = preflightWindow;
        final TaskHandle activeTask = activePreflightTask;
        preflightGeneration.incrementAndGet();
        registrationToken = null;
        registration = null;
        settingsRegistration = null;
        inspectActionRegistration = null;
        inspectMenuRegistration = null;
        preflightActionRegistration = null;
        preflightMenuRegistration = null;
        preflightWindow = null;
        activePreflightTask = null;
        settings = null;
        enabled = false;
        if (activeTask != null) {
            try {
                activeTask.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort cancellation during teardown.
            }
        }
        disposePreflightWindow(activeContext, activeWindow);
        closeSafely(activePreflightMenu, "Protected export preflight menu teardown failed safely.");
        closeSafely(activePreflight, "Protected export preflight action teardown failed safely.");
        closeSafely(activeInspectMenu, "Protected export watermark-inspector menu teardown failed safely.");
        closeSafely(activeInspect, "Protected export watermark-inspector action teardown failed safely.");
        closeSafely(activeSettings, "Protected export settings teardown failed safely.");
        closeSafely(activeRegistration, "Protected export option registration teardown failed safely.");
    }

    @Override
    public synchronized void shutdown() {
        try {
            disable();
        } finally {
            registrationToken = null;
            registration = null;
            settingsRegistration = null;
            inspectActionRegistration = null;
            inspectMenuRegistration = null;
            preflightActionRegistration = null;
            preflightMenuRegistration = null;
            preflightWindow = null;
            activePreflightTask = null;
            settings = null;
            enabled = false;
            context = null;
        }
    }

    boolean enabled() {
        return enabled;
    }

    private void registerHardeningSettings(final PluginContext activeContext) {
        try {
            final PluginConfigRegistry config = activeContext.config();
            final PluginLocalization localization = activeContext.localization();
            if (config == null || !config.isAvailable() || localization == null) {
                return;
            }
            final UiHostCapabilityService ui =
                    activeContext.services().find(UiHostCapabilityService.class).orElse(null);
            final ProtectedExportSettings binding = new ProtectedExportSettings(config);
            settingsRegistration = binding.register(localization, ui);
            this.settings = binding;
        } catch (RuntimeException unavailable) {
            warnSafely(activeContext, "Protected export hardening settings UI is unavailable; defaults will apply.");
        }
    }

    private void registerInspectAction(final PluginContext activeContext, final Object callbackToken) {
        try {
            final ActionRegistry actions = activeContext.actions();
            final PluginLocalization localization = activeContext.localization();
            if (actions == null || localization == null) {
                return;
            }
            final String label = localization.text("action.inspect-watermark");
            inspectActionRegistration = actions.register(
                    INSPECT_WATERMARK_ACTION_ID,
                    ActionRegistry.Action.of(
                            INSPECT_WATERMARK_ACTION_ID,
                            label,
                            ignored -> launchWatermarkInspection(activeContext, callbackToken)));
            final MenuRegistry menus = activeContext.menus();
            if (menus != null) {
                inspectMenuRegistration = menus.contribute(MenuRegistry.MenuContribution.of(
                        TURBOISM_MENU_PREFIX + label, INSPECT_WATERMARK_ACTION_ID, INSPECT_MENU_ORDER));
            }
        } catch (RuntimeException unavailable) {
            warnSafely(activeContext, "Protected export watermark-inspector action registration is unavailable.");
        }
    }

    private void registerPreflightAction(final PluginContext activeContext, final Object callbackToken) {
        try {
            final ActionRegistry actions = activeContext.actions();
            final PluginLocalization localization = activeContext.localization();
            if (actions == null || localization == null) {
                return;
            }
            final String label = localization.text("action.export-preflight");
            preflightActionRegistration = actions.register(
                    EXPORT_PREFLIGHT_ACTION_ID,
                    ActionRegistry.Action.of(
                            EXPORT_PREFLIGHT_ACTION_ID,
                            label,
                            ignored -> launchExportPreflight(activeContext, callbackToken)));
            final MenuRegistry menus = activeContext.menus();
            if (menus != null) {
                preflightMenuRegistration = menus.contribute(MenuRegistry.MenuContribution.of(
                        TURBOISM_MENU_PREFIX + label, EXPORT_PREFLIGHT_ACTION_ID, PREFLIGHT_MENU_ORDER));
            }
        } catch (RuntimeException unavailable) {
            warnSafely(activeContext, "Protected export preflight action registration is unavailable.");
        }
    }

    void launchExportPreflight(final PluginContext activeContext, final Object callbackToken) {
        if (!isInspectionActive(callbackToken)) {
            return;
        }
        runOnUiThreadSafely(activeContext, () -> {
            if (!isInspectionActive(callbackToken)) {
                return;
            }
            ExportPreflightWindow window = preflightWindow;
            if (window == null) {
                window = ExportPreflightWindow.createOrNull(
                        activeContext.localization(),
                        options -> runPreflightAsync(activeContext, callbackToken, options),
                        () -> cancelActivePreflight(activeContext, callbackToken),
                        issue -> locatePreflightIssue(activeContext, callbackToken, issue),
                        () -> onPreflightWindowClosed());
                if (window == null) {
                    warnSafely(activeContext, "Export preflight window cannot be created in headless mode.");
                    return;
                }
                preflightWindow = window;
            }
            window.showAndFocus();
            runPreflightAsync(activeContext, callbackToken, window.currentOptions());
        });
    }

    void runPreflightAsync(
            final PluginContext activeContext,
            final Object callbackToken,
            final RuntimeExportPreflightOptions options) {
        if (!isInspectionActive(callbackToken)) {
            return;
        }
        final PluginTaskScheduler tasks = activeContext.tasks();
        final CubismFacade cubism = activeContext.cubism();
        if (tasks == null || !tasks.isAvailable() || cubism == null) {
            updatePreflightWindow(
                    activeContext,
                    callbackToken,
                    window -> window.setErrorState(textOrFallback(
                            activeContext, "preflight.error.unavailable", "Export preflight is unavailable.")));
            return;
        }
        final long generation = preflightGeneration.incrementAndGet();
        final TaskHandle previous = activePreflightTask;
        activePreflightTask = null;
        if (previous != null) {
            try {
                previous.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort cancellation of superseded preflight run.
            }
        }

        updatePreflightWindow(activeContext, callbackToken, window -> window.setRunningState(true));

        final AtomicReference<RuntimeExportPreflightReport> reportRef = new AtomicReference<>();
        final TaskId taskId = new TaskId(PREFLIGHT_TASK_ID_PREFIX + preflightTaskSequence.incrementAndGet());
        final TaskSubmission submission;
        try {
            submission = tasks.submit(new PluginTaskRequest(
                    taskId, PluginTaskKind.LONG_RUNNING, PluginTaskPriority.NORMAL, token -> {
                        token.checkCanceled();
                        if (!isInspectionActive(callbackToken) || preflightGeneration.get() != generation) {
                            return;
                        }
                        final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                                cubism,
                                options,
                                () -> token.isCancellationRequested()
                                        || !isInspectionActive(callbackToken)
                                        || preflightGeneration.get() != generation);
                        token.checkCanceled();
                        reportRef.set(report);
                    }));
        } catch (RuntimeException failure) {
            warnSafely(activeContext, "Export preflight scheduling failed: " + failure.getMessage());
            updatePreflightWindow(
                    activeContext,
                    callbackToken,
                    window -> window.setErrorState(
                            textOrFallback(activeContext, "preflight.error.failed", "Export preflight failed.")));
            return;
        }
        if (submission == null || !submission.accepted()) {
            final TaskRejectionReason reason =
                    submission == null ? null : submission.rejectionReason().orElse(null);
            if (reason == TaskRejectionReason.PLUGIN_INACTIVE || !isInspectionActive(callbackToken)) {
                return;
            }
            updatePreflightWindow(
                    activeContext,
                    callbackToken,
                    window -> window.setErrorState(textOrFallback(
                            activeContext, "preflight.error.rejected", "Export preflight task was rejected.")));
            return;
        }
        final TaskHandle handle = submission.handle();
        activePreflightTask = handle;
        if (!isInspectionActive(callbackToken) || preflightGeneration.get() != generation) {
            handle.cancel();
            return;
        }
        final CompletionStage<TaskOutcome> completion = handle.completion();
        if (completion == null) {
            updatePreflightWindow(
                    activeContext,
                    callbackToken,
                    window -> window.setErrorState(
                            textOrFallback(activeContext, "preflight.error.failed", "Export preflight failed.")));
            return;
        }
        completion.toCompletableFuture().whenComplete((outcome, failure) -> {
            if (activePreflightTask == handle) {
                activePreflightTask = null;
            }
            if (!isInspectionActive(callbackToken) || preflightGeneration.get() != generation) {
                return;
            }
            if (failure != null) {
                warnSafely(activeContext, "Export preflight failed: " + failure.getMessage());
                updatePreflightWindow(
                        activeContext,
                        callbackToken,
                        window -> window.setErrorState(
                                textOrFallback(activeContext, "preflight.error.failed", "Export preflight failed.")));
                return;
            }
            if (outcome != null && outcome.status() == TaskOutcomeStatus.CANCELED) {
                updatePreflightWindow(activeContext, callbackToken, window -> {
                    window.setRunningState(false);
                    window.setStatusMessage(
                            textOrFallback(activeContext, "preflight.status.canceled", "Preflight canceled."));
                });
                return;
            }
            final RuntimeExportPreflightReport report = reportRef.get();
            if (outcome == null || outcome.status() != TaskOutcomeStatus.SUCCEEDED || report == null) {
                updatePreflightWindow(
                        activeContext,
                        callbackToken,
                        window -> window.setErrorState(
                                textOrFallback(activeContext, "preflight.error.failed", "Export preflight failed.")));
                return;
            }
            updatePreflightWindow(activeContext, callbackToken, window -> window.applyReport(report));
        });
    }

    void cancelActivePreflight(final PluginContext activeContext, final Object callbackToken) {
        preflightGeneration.incrementAndGet();
        final TaskHandle active = activePreflightTask;
        activePreflightTask = null;
        if (active != null) {
            try {
                active.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort cancellation.
            }
        }
        updatePreflightWindow(activeContext, callbackToken, window -> {
            window.setRunningState(false);
            window.setStatusMessage(textOrFallback(activeContext, "preflight.status.canceled", "Preflight canceled."));
        });
    }

    void locatePreflightIssue(
            final PluginContext activeContext, final Object callbackToken, final RuntimeExportPreflightIssue issue) {
        if (!isInspectionActive(callbackToken) || !ExportPreflightWindow.isLocatable(issue)) {
            return;
        }
        try {
            final CubismFacade cubism = activeContext.cubism();
            if (cubism == null) {
                return;
            }
            final CubismModel activeModel = cubism.model().active();
            if (activeModel == null) {
                return;
            }
            activeModel.drawables().select(List.of(new ArtMeshId(issue.objectId())));
            final ExportPreflightWindow window = preflightWindow;
            if (window != null) {
                window.setStatusMessage(textOrFallback(activeContext, "preflight.status.located", "Located in model:")
                        + " " + issue.objectId());
            }
        } catch (RuntimeException unavailable) {
            final ExportPreflightWindow window = preflightWindow;
            if (window != null) {
                window.setStatusMessage(textOrFallback(
                        activeContext, "preflight.status.locate-unavailable", "Unable to locate object in model."));
            }
        }
    }

    private void onPreflightWindowClosed() {
        preflightGeneration.incrementAndGet();
        final TaskHandle active = activePreflightTask;
        activePreflightTask = null;
        preflightWindow = null;
        if (active != null) {
            try {
                active.cancel();
            } catch (RuntimeException ignored) {
                // Best-effort cancellation when window closes.
            }
        }
    }

    private void updatePreflightWindow(
            final PluginContext activeContext,
            final Object callbackToken,
            final java.util.function.Consumer<ExportPreflightWindow> updater) {
        runOnUiThreadSafely(activeContext, () -> {
            if (!isInspectionActive(callbackToken)) {
                return;
            }
            final ExportPreflightWindow window = preflightWindow;
            if (window != null) {
                updater.accept(window);
            }
        });
    }

    private static void runOnUiThreadSafely(final PluginContext activeContext, final Runnable work) {
        final UiScheduler uiScheduler = activeContext == null ? null : activeContext.uiScheduler();
        if (uiScheduler == null) {
            work.run();
            return;
        }
        try {
            uiScheduler.runOnUiThread(work);
        } catch (RuntimeException ignored) {
            // Host UI scheduler teardown or fencing must not surface an unhandled async failure.
        }
    }

    private static void disposePreflightWindow(final PluginContext activeContext, final ExportPreflightWindow window) {
        if (window == null) {
            return;
        }
        final UiScheduler uiScheduler = activeContext == null ? null : activeContext.uiScheduler();
        if (uiScheduler == null) {
            try {
                window.dispose();
            } catch (RuntimeException ignored) {
                // Best-effort disposal.
            }
            return;
        }
        try {
            uiScheduler.runUiTeardown(window::dispose, UI_TEARDOWN_TIMEOUT);
        } catch (RuntimeException ignored) {
            // Host UI scheduler teardown must not block plugin disable.
        }
    }

    private static String textOrFallback(final PluginContext activeContext, final String key, final String fallback) {
        final PluginLocalization loc = activeContext == null ? null : activeContext.localization();
        if (loc == null) {
            return fallback;
        }
        final String resolved = loc.text(key);
        return resolved == null || resolved.isBlank() || resolved.equals(key) ? fallback : resolved;
    }

    ExportPreflightWindow preflightWindowForTest() {
        return preflightWindow;
    }

    private void launchWatermarkInspection(final PluginContext activeContext, final Object callbackToken) {
        if (!isInspectionActive(callbackToken)) {
            return;
        }
        final PluginLocalization localization = activeContext.localization();
        final UserFileAccessService userFiles = activeContext.userFiles();
        final UiHostCapabilityService ui =
                activeContext.services().find(UiHostCapabilityService.class).orElse(null);
        if (localization == null || userFiles == null || !userFiles.isAvailable() || ui == null) {
            return;
        }
        final String title = localization.text("action.inspect-watermark.title");
        final UserFileRequest request = new UserFileRequest(
                INSPECT_REQUEST_ID, title, INSPECT_EXTENSIONS, UserFileMode.READ, UserFileLifetime.ONE_OPERATION);
        userFiles.request(request).whenComplete((grant, requestFailure) -> {
            if (!isInspectionActive(callbackToken)
                    || requestFailure != null
                    || grant == null
                    || grant.status() != UserFileRequestStatus.GRANTED
                    || grant.handle().isEmpty()) {
                return;
            }
            final UserFileHandle handle = grant.handle().orElseThrow();
            userFiles.readBytesBounded(handle, MAX_INSPECT_BYTES).whenComplete((readResult, readFailure) -> {
                if (!isInspectionActive(callbackToken)) {
                    return;
                }
                if (readFailure != null
                        || readResult == null
                        || readResult.value().isEmpty()) {
                    showResultOnUiThread(
                            activeContext,
                            callbackToken,
                            ui,
                            title,
                            localization.text("inspect.watermark.read-failed"));
                    return;
                }
                inspectReadBytesAsync(
                        activeContext,
                        callbackToken,
                        localization,
                        ui,
                        title,
                        readResult.value().orElseThrow());
            });
        });
    }

    private void inspectReadBytesAsync(
            final PluginContext activeContext,
            final Object callbackToken,
            final PluginLocalization localization,
            final UiHostCapabilityService ui,
            final String title,
            final byte[] data) {
        final PluginTaskScheduler tasks = activeContext.tasks();
        if (tasks == null || !tasks.isAvailable()) {
            warnSafely(activeContext, "Protected export watermark inspection task scheduler is unavailable.");
            showResultOnUiThread(
                    activeContext, callbackToken, ui, title, localization.text("inspect.watermark.read-failed"));
            return;
        }
        final AtomicReference<ParsedWatermark> parsedRef = new AtomicReference<>();
        final TaskId taskId = new TaskId(INSPECT_TASK_ID_PREFIX + inspectTaskSequence.incrementAndGet());
        final TaskSubmission submission;
        try {
            submission = tasks.submit(new PluginTaskRequest(
                    taskId, PluginTaskKind.LONG_RUNNING, PluginTaskPriority.NORMAL, token -> {
                        token.checkCanceled();
                        if (!isInspectionActive(callbackToken)) {
                            return;
                        }
                        final ParsedWatermark parsed = ProtectedExportWatermarkInspector.isZipArchive(data)
                                ? new ParsedWatermark(ProtectedExportWatermarkInspector.inspectZipArchive(data), null)
                                : new ParsedWatermark(null, ProtectedExportWatermarkInspector.inspectBytes(data));
                        token.checkCanceled();
                        parsedRef.set(parsed);
                    }));
        } catch (RuntimeException failure) {
            warnSafely(
                    activeContext, "Protected export watermark inspection scheduling failed: " + failure.getMessage());
            showResultOnUiThread(
                    activeContext, callbackToken, ui, title, localization.text("inspect.watermark.read-failed"));
            return;
        }
        if (submission == null || !submission.accepted()) {
            final TaskRejectionReason reason =
                    submission == null ? null : submission.rejectionReason().orElse(null);
            if (reason == TaskRejectionReason.PLUGIN_INACTIVE || !isInspectionActive(callbackToken)) {
                return;
            }
            warnSafely(
                    activeContext,
                    "Protected export watermark inspection task rejected: "
                            + (reason == null ? "UNKNOWN" : reason.name()));
            showResultOnUiThread(
                    activeContext, callbackToken, ui, title, localization.text("inspect.watermark.read-failed"));
            return;
        }
        final TaskHandle handle = submission.handle();
        if (!isInspectionActive(callbackToken)) {
            handle.cancel();
            return;
        }
        final ProtectedExportSettings currentSettings = settings;
        final CompletableFuture<String> payloadFuture = currentSettings == null
                ? CompletableFuture.completedFuture("")
                : currentSettings.readWatermarkPayloadAsync();
        final CompletableFuture<String> secretFuture = currentSettings == null
                ? CompletableFuture.completedFuture("")
                : currentSettings.readWatermarkSecretAsync();
        final CompletionStage<TaskOutcome> taskCompletion = handle.completion();
        if (taskCompletion == null) {
            warnSafely(activeContext, "Protected export watermark inspection task returned no completion stage.");
            showResultOnUiThread(
                    activeContext, callbackToken, ui, title, localization.text("inspect.watermark.read-failed"));
            return;
        }
        taskCompletion
                .toCompletableFuture()
                .thenCompose(outcome -> resolveInspectionReportAsync(
                        activeContext,
                        callbackToken,
                        localization,
                        outcome,
                        parsedRef.get(),
                        payloadFuture,
                        secretFuture))
                .whenComplete((body, failure) -> {
                    if (!isInspectionActive(callbackToken)) {
                        return;
                    }
                    if (failure != null) {
                        warnSafely(
                                activeContext, "Protected export watermark inspection failed: " + failure.getMessage());
                        showResultOnUiThread(
                                activeContext,
                                callbackToken,
                                ui,
                                title,
                                localization.text("inspect.watermark.read-failed"));
                        return;
                    }
                    if (body != null) {
                        showResultOnUiThread(activeContext, callbackToken, ui, title, body);
                    }
                });
    }

    private CompletableFuture<String> resolveInspectionReportAsync(
            final PluginContext activeContext,
            final Object callbackToken,
            final PluginLocalization localization,
            final TaskOutcome outcome,
            final ParsedWatermark parsed,
            final CompletableFuture<String> payloadFuture,
            final CompletableFuture<String> secretFuture) {
        if (!isInspectionActive(callbackToken)) {
            return CompletableFuture.completedFuture(null);
        }
        if (outcome == null || outcome.status() != TaskOutcomeStatus.SUCCEEDED) {
            if (outcome != null && outcome.status() == TaskOutcomeStatus.CANCELED) {
                return CompletableFuture.completedFuture(null);
            }
            warnSafely(
                    activeContext,
                    "Protected export watermark inspection task did not succeed: "
                            + (outcome == null
                                    ? "NULL_OUTCOME"
                                    : outcome.status().name()));
            return CompletableFuture.completedFuture(localization.text("inspect.watermark.read-failed"));
        }
        if (parsed == null) {
            return CompletableFuture.completedFuture(null);
        }
        final CompletableFuture<List<ProtectedExportWatermarkInspector.LedgerMatch>> ledgerFuture = parsed.detected()
                ? readLedgerMatchesAsync(activeContext, parsed.primaryTagHex())
                : CompletableFuture.completedFuture(List.of());
        return CompletableFuture.allOf(payloadFuture, secretFuture, ledgerFuture)
                .thenApply(ignored -> {
                    if (!isInspectionActive(callbackToken)) {
                        return null;
                    }
                    final String configuredPayload = payloadFuture.join();
                    final String configuredSecret = secretFuture.join();
                    final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches = ledgerFuture.join();
                    if (parsed.isArchive()) {
                        return formatArchiveInspectionReport(
                                localization, parsed.archive(), configuredPayload, configuredSecret, ledgerMatches);
                    }
                    return formatInspectionReport(
                            localization, parsed.single(), configuredPayload, configuredSecret, ledgerMatches);
                });
    }

    private static CompletableFuture<List<ProtectedExportWatermarkInspector.LedgerMatch>> readLedgerMatchesAsync(
            final PluginContext activeContext, final String tagHex) {
        final PluginStorage storage = activeContext.storage();
        if (storage == null || !storage.isAvailable()) {
            return CompletableFuture.completedFuture(List.of());
        }
        try {
            final CompletionStage<StorageReadResult<String>> stage =
                    storage.readUtf8(LEDGER_STORAGE_PATH, ProtectedExportWatermarkInspector.MAX_LEDGER_BYTES);
            if (stage == null) {
                return CompletableFuture.completedFuture(List.of());
            }
            return stage.toCompletableFuture().handle((result, failure) -> {
                if (failure != null || result == null || result.value().isEmpty()) {
                    return List.of();
                }
                try {
                    return ProtectedExportWatermarkInspector.parseLedgerMatches(
                            result.value().orElseThrow(), tagHex);
                } catch (RuntimeException ignored) {
                    return List.of();
                }
            });
        } catch (RuntimeException ignored) {
            return CompletableFuture.completedFuture(List.of());
        }
    }

    private boolean isInspectionActive(final Object callbackToken) {
        return enabled && registrationToken == callbackToken;
    }

    private void showResultOnUiThread(
            final PluginContext activeContext,
            final Object callbackToken,
            final UiHostCapabilityService ui,
            final String title,
            final String body) {
        if (!isInspectionActive(callbackToken)) {
            return;
        }
        final Runnable openDialog = () -> {
            if (!isInspectionActive(callbackToken)) {
                return;
            }
            openResultDialog(ui, title, body);
        };
        final UiScheduler uiScheduler = activeContext.uiScheduler();
        if (uiScheduler == null) {
            openDialog.run();
            return;
        }
        try {
            uiScheduler.runOnUiThread(openDialog);
        } catch (RuntimeException ignored) {
            // Host UI scheduler teardown or fencing must not surface an unhandled async failure.
        }
    }

    private record ParsedWatermark(
            ProtectedExportWatermarkInspector.ArchiveInspection archive,
            ProtectedExportWatermarkInspector.Inspection single) {

        boolean isArchive() {
            return archive != null;
        }

        boolean detected() {
            return isArchive() ? archive.detected() : single != null && single.detected();
        }

        String primaryTagHex() {
            if (!detected()) {
                return "";
            }
            return isArchive() ? archive.primaryMatch().tagHex() : single.tagHex();
        }
    }

    static String formatInspectionReport(
            final PluginLocalization localization,
            final ProtectedExportWatermarkInspector.Inspection inspection,
            final String configuredPayload,
            final String configuredSecret) {
        return formatInspectionReport(localization, inspection, configuredPayload, configuredSecret, List.of());
    }

    static String formatInspectionReport(
            final PluginLocalization localization,
            final ProtectedExportWatermarkInspector.Inspection inspection,
            final String configuredPayload,
            final String configuredSecret,
            final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches) {
        if (!inspection.detected()) {
            final StringBuilder notFound = new StringBuilder();
            notFound.append(localization.text("inspect.watermark.not-found"))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.channel",
                            "Channel: {0}",
                            localizedChannel(localization, inspection.channel())))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.reason",
                            "Reason: {0}",
                            localizedReason(localization, inspection.reason())))
                    .append('\n')
                    .append(formatText(
                            localization,
                            "inspect.watermark.field.bits",
                            "Bit coverage: {0}/{1}",
                            inspection.coveredBits(),
                            ProtectedExportWatermarkInspector.FRAME_BITS));
            if (CHANNEL_MOC3.equals(inspection.channel())
                    && ProtectedExportWatermarkInspector.REASON_INCOMPLETE_BITS.equals(inspection.reason())) {
                notFound.append('\n').append(localization.text("inspect.watermark.moc3-incomplete-hint"));
            }
            return notFound.toString();
        }
        final String kind = inspection.flags() == ProtectedExportWatermarkInspector.FLAG_RECIPIENT
                ? localization.text("inspect.watermark.kind.recipient")
                : localization.text("inspect.watermark.kind.authorship");
        final String confidencePercent = String.format(Locale.ROOT, "%.1f%%", inspection.confidence() * PERCENT_SCALE);
        final StringBuilder report = new StringBuilder();
        report.append(localization.text("inspect.watermark.detected"))
                .append('\n')
                .append(formatText(
                        localization,
                        "inspect.watermark.field.channel",
                        "Channel: {0}",
                        localizedChannel(localization, inspection.channel())))
                .append('\n')
                .append(formatText(localization, "inspect.watermark.field.kind", "Watermark type: {0}", kind))
                .append('\n')
                .append(formatText(localization, "inspect.watermark.field.tag", "Tag: {0}", inspection.tagHex()))
                .append('\n')
                .append(formatText(
                        localization,
                        "inspect.watermark.field.confidence",
                        "Confidence: {0} ({1} votes)",
                        confidencePercent,
                        inspection.totalVotes()));

        if (ledgerMatches != null && !ledgerMatches.isEmpty()) {
            final ProtectedExportWatermarkInspector.LedgerMatch latest = ledgerMatches.get(ledgerMatches.size() - 1);
            report.append('\n').append(localization.text("inspect.watermark.ledger-matched"));
            appendLocalizedFieldIfPresent(
                    report,
                    localization,
                    "inspect.watermark.field.exported-at",
                    "Exported at: {0}",
                    latest.exportedAt());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.model", "Model: {0}", latest.modelName());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.model-guid", "Model GUID: {0}", latest.modelGuid());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.author", "Author: {0}", latest.author());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.recipient", "Recipient: {0}", latest.recipient());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.note", "Note: {0}", latest.note());
            appendLocalizedFieldIfPresent(
                    report, localization, "inspect.watermark.field.payload", "Payload: {0}", latest.resolvedPayload());
            if (ledgerMatches.size() > 1) {
                report.append('\n')
                        .append(formatText(
                                localization,
                                "inspect.watermark.field.ledger-matches",
                                "Matching ledger records: {0}",
                                ledgerMatches.size()));
            }
        } else if (configuredPayload != null
                && !configuredPayload.isBlank()
                && !ProtectedExportWatermarkInspector.containsDynamicPlaceholder(configuredPayload)) {
            final boolean matched = inspection.matches(configuredPayload, configuredSecret);
            report.append('\n')
                    .append(
                            matched
                                    ? localization.text("inspect.watermark.payload-match")
                                    : localization.text("inspect.watermark.payload-mismatch"));
        } else {
            report.append('\n').append(localization.text("inspect.watermark.ledger-not-found"));
        }
        return report.toString();
    }

    static String formatArchiveInspectionReport(
            final PluginLocalization localization,
            final ProtectedExportWatermarkInspector.ArchiveInspection archive,
            final String configuredPayload,
            final String configuredSecret,
            final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches) {
        if (!archive.detected()) {
            final StringBuilder report = new StringBuilder();
            report.append(localization.text("inspect.watermark.not-found"));
            if (archive.failureReason() != null) {
                report.append('\n')
                        .append(formatText(
                                localization,
                                "inspect.watermark.field.reason",
                                "Reason: {0}",
                                localizedReason(localization, archive.failureReason())));
            }
            appendArchiveEntries(report, localization, archive.entries());
            return report.toString();
        }
        final StringBuilder report = new StringBuilder();
        report.append(formatInspectionReport(
                localization, archive.primaryMatch(), configuredPayload, configuredSecret, ledgerMatches));
        if (!archive.channelsAgree()) {
            report.append('\n').append(localization.text("inspect.watermark.archive-tag-conflict"));
        }
        appendArchiveEntries(report, localization, archive.entries());
        return report.toString();
    }

    private static void appendArchiveEntries(
            final StringBuilder report,
            final PluginLocalization localization,
            final List<ProtectedExportWatermarkInspector.NamedInspection> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        report.append('\n').append(textOrFallback(localization, "inspect.watermark.field.entries", "Archive entries:"));
        for (ProtectedExportWatermarkInspector.NamedInspection item : entries) {
            final ProtectedExportWatermarkInspector.Inspection res = item.inspection();
            report.append("\n  ");
            if (res.detected()) {
                final String confidencePercent = String.format(Locale.ROOT, "%.1f%%", res.confidence() * PERCENT_SCALE);
                report.append(formatText(
                        localization,
                        "inspect.watermark.entry.detected",
                        "{0}: Tag {1} ({2})",
                        item.entryName(),
                        res.tagHex(),
                        confidencePercent));
            } else {
                report.append(formatText(
                        localization,
                        "inspect.watermark.entry.not-found",
                        "{0}: {1} ({2}/{3})",
                        item.entryName(),
                        localizedReason(localization, res.reason()),
                        res.coveredBits(),
                        ProtectedExportWatermarkInspector.FRAME_BITS));
            }
        }
    }

    private static void appendLocalizedFieldIfPresent(
            final StringBuilder out,
            final PluginLocalization localization,
            final String key,
            final String fallbackPattern,
            final String value) {
        if (value != null && !value.isBlank()) {
            out.append('\n').append(formatText(localization, key, fallbackPattern, value));
        }
    }

    private static String localizedChannel(final PluginLocalization localization, final String channel) {
        if (channel == null || channel.isBlank()) {
            return textOrFallback(localization, "inspect.watermark.channel.unknown", "Unknown");
        }
        return switch (channel.trim().toLowerCase(Locale.ROOT)) {
            case "moc3" -> textOrFallback(localization, "inspect.watermark.channel.moc3", "MOC3 geometry (.moc3)");
            case "png" -> textOrFallback(localization, "inspect.watermark.channel.png", "Texture image (.png)");
            case "unknown" -> textOrFallback(localization, "inspect.watermark.channel.unknown", "Unknown");
            default -> channel;
        };
    }

    private static String localizedReason(final PluginLocalization localization, final String reason) {
        if (reason == null || reason.isBlank()) {
            return "";
        }
        return switch (reason.trim().toLowerCase(Locale.ROOT)) {
            case "empty-or-truncated" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.empty-or-truncated", "File is empty or truncated");
            case "truncated-header" ->
                textOrFallback(localization, "inspect.watermark.reason.truncated-header", "MOC3 header is truncated");
            case "unsupported-version" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.unsupported-version",
                        "Unsupported MOC3 format version");
            case "invalid-offset-table" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.invalid-offset-table",
                        "Invalid MOC3 section offset table");
            case "missing-keyform-section" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.missing-keyform-section",
                        "Missing MOC3 keyform position section");
            case "missing-canvas-or-positions" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.missing-canvas-or-positions",
                        "Missing MOC3 canvas info or vertex positions");
            case "insufficient-geometry" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.insufficient-geometry",
                        "Insufficient mesh geometry for watermark extraction");
            case "invalid-canvas" ->
                textOrFallback(localization, "inspect.watermark.reason.invalid-canvas", "Invalid MOC3 canvas metadata");
            case "unreadable-image" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.unreadable-image", "Unable to decode image file");
            case "not-png-or-moc3" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.not-png-or-moc3",
                        "File is not a supported PNG or MOC3 payload");
            case "incomplete-bit-coverage" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.incomplete-bit-coverage",
                        "Incomplete watermark bit coverage");
            case "magic-mismatch" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.magic-mismatch", "Watermark frame header not found");
            case "crc-mismatch" ->
                textOrFallback(localization, "inspect.watermark.reason.crc-mismatch", "Watermark checksum mismatch");
            case "low-confidence" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.low-confidence", "Watermark signal confidence too low");
            case "not-a-zip-archive" ->
                textOrFallback(
                        localization, "inspect.watermark.reason.not-a-zip-archive", "File is not a valid ZIP archive");
            case "zip-entry-limit" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.zip-entry-limit",
                        "ZIP archive exceeds maximum scanned entry limit");
            case "zip-size-limit" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.zip-size-limit",
                        "ZIP archive exceeds maximum scanned size limit");
            case "unreadable-zip" ->
                textOrFallback(localization, "inspect.watermark.reason.unreadable-zip", "Unable to read ZIP archive");
            case "no-moc3-or-png-entries" ->
                textOrFallback(
                        localization,
                        "inspect.watermark.reason.no-moc3-or-png-entries",
                        "No .moc3 or .png entries found in ZIP archive");
            default -> reason;
        };
    }

    private static String textOrFallback(
            final PluginLocalization localization, final String key, final String fallback) {
        if (localization == null || localization == PluginLocalization.unavailable()) {
            return fallback;
        }
        final String resolved = localization.text(key);
        return resolved == null
                        || resolved.isBlank()
                        || resolved.equals(key)
                        || resolved.equals("??" + key + "??")
                        || resolved.equals("!" + key + "!")
                ? fallback
                : resolved;
    }

    private static String formatText(
            final PluginLocalization localization,
            final String key,
            final String fallbackPattern,
            final Object... args) {
        if (localization != null && localization != PluginLocalization.unavailable()) {
            final String resolved = localization.format(key, args);
            if (resolved != null
                    && !resolved.isBlank()
                    && !resolved.equals(key)
                    && !resolved.equals("??" + key + "??")
                    && !resolved.equals("!" + key + "!")) {
                return resolved;
            }
        }
        return java.text.MessageFormat.format(fallbackPattern, args);
    }

    private static void openResultDialog(final UiHostCapabilityService ui, final String title, final String body) {
        try {
            ui.openDialog(new DialogRequest(INSPECT_DIALOG_ID, title, body));
        } catch (RuntimeException ignored) {
            // Host dialog unavailability must not surface an unhandled async failure.
        }
    }

    private ExportSettingsDecision decide(
            final Object callbackToken, final boolean selected, final String documentId, final ModelId modelId) {
        if (!selected) {
            return ExportSettingsDecision.proceedUnchanged();
        }

        final PluginContext activeContext = context;
        if (!enabled || registration == null || callbackToken != registrationToken || activeContext == null) {
            return unavailable();
        }

        try {
            if (currentModel(activeContext, documentId, modelId) == null) {
                return unavailable();
            }
        } catch (RuntimeException unavailable) {
            warnSafely(
                    activeContext, "Protected export preflight is unavailable; protected export remains unavailable.");
        }

        // The veto is the handoff: the runtime arms its orchestrated session, censuses the
        // staging copy and verifies the plan this plugin's planner returns. Until then this
        // callback never plans, mutates or exports anything.
        return unavailable();
    }

    private static CubismModel currentModel(
            final PluginContext context, final String callbackDocumentId, final ModelId callbackModelId) {
        if (callbackDocumentId == null
                || callbackDocumentId.isBlank()
                || callbackModelId == null
                || callbackModelId.value().isBlank()) {
            return null;
        }

        final CubismFacade cubism = context.cubism();
        if (cubism == null) {
            return null;
        }
        final Optional<DocumentSnapshot> activeDocument = cubism.activeDocument();
        if (activeDocument == null || activeDocument.isEmpty()) {
            return null;
        }
        final DocumentSnapshot document = activeDocument.orElseThrow();
        if (!document.isModelDocument()
                || !callbackDocumentId.equals(document.documentId())
                || document.model().isEmpty()
                || !callbackModelId
                        .value()
                        .equals(document.model().orElseThrow().modelId())) {
            return null;
        }
        final CubismModel activeModel = cubism.model().active();
        final ModelId activeModelId = activeModel == null ? null : activeModel.id();
        if (activeModelId == null
                || !callbackModelId.equals(activeModelId)
                || activeModelId.value().isBlank()) {
            return null;
        }
        return activeModel;
    }

    private static ExportSettingsDecision unavailable() {
        return ExportSettingsDecision.reject(UNAVAILABLE_KEY);
    }

    private void closeSafely(final Registration handle, final String warning) {
        if (handle != null) {
            try {
                handle.close();
            } catch (RuntimeException failure) {
                warnSafely(context, warning);
            }
        }
    }

    private static void warnSafely(final PluginContext context, final String message) {
        if (context != null) {
            try {
                context.logger().warn(message);
            } catch (RuntimeException ignored) {
                // A diagnostic sink must not alter the fixed fail-closed decision.
            }
        }
    }

    private PluginContext requireContext() {
        if (context == null) {
            throw new IllegalStateException("Protected Export must be initialized before enable");
        }
        return context;
    }
}
