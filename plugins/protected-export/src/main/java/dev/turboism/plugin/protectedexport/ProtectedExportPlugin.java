package dev.turboism.plugin.protectedexport;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.export.ExportSettingsContributionService;
import dev.turboism.sdk.cubism.export.ExportSettingsDecision;
import dev.turboism.sdk.cubism.export.ProtectedExportContribution;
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
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.sdk.ui.UserFileRequestStatus;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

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

    private static final int MAX_INSPECT_BYTES = 128 * 1024 * 1024;
    private static final long LEDGER_READ_TIMEOUT_MILLIS = 1_500L;
    private static final double PERCENT_SCALE = 100.0;
    private static final int INSPECT_MENU_ORDER = 160;
    private static final String TURBOISM_MENU_PREFIX = "Turboism/";
    private static final String INSPECT_REQUEST_ID = "protected-export.inspect-watermark.file";
    private static final String INSPECT_DIALOG_ID = "protected-export.inspect-watermark.result";
    private static final List<String> INSPECT_EXTENSIONS = List.of("moc3", "png", "zip");
    private static final String CHANNEL_MOC3 = "moc3";
    private static final StoragePath LEDGER_STORAGE_PATH =
            new StoragePath(StorageRoot.DATA, ProtectedExportWatermarkInspector.LEDGER_FILE_NAME);

    private volatile PluginContext context;
    private volatile Registration registration;
    private volatile Registration settingsRegistration;
    private volatile Registration inspectActionRegistration;
    private volatile Registration inspectMenuRegistration;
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
            registerInspectAction(activeContext);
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
        final Registration activeRegistration = registration;
        final Registration activeSettings = settingsRegistration;
        final Registration activeInspect = inspectActionRegistration;
        final Registration activeInspectMenu = inspectMenuRegistration;
        registrationToken = null;
        registration = null;
        settingsRegistration = null;
        inspectActionRegistration = null;
        inspectMenuRegistration = null;
        settings = null;
        enabled = false;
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

    private void registerInspectAction(final PluginContext activeContext) {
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
                            INSPECT_WATERMARK_ACTION_ID, label, ignored -> launchWatermarkInspection(activeContext)));
            final MenuRegistry menus = activeContext.menus();
            if (menus != null) {
                inspectMenuRegistration = menus.contribute(MenuRegistry.MenuContribution.of(
                        TURBOISM_MENU_PREFIX + label, INSPECT_WATERMARK_ACTION_ID, INSPECT_MENU_ORDER));
            }
        } catch (RuntimeException unavailable) {
            warnSafely(activeContext, "Protected export watermark-inspector action registration is unavailable.");
        }
    }

    private void launchWatermarkInspection(final PluginContext activeContext) {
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
            if (requestFailure != null
                    || grant == null
                    || grant.status() != UserFileRequestStatus.GRANTED
                    || grant.handle().isEmpty()) {
                return;
            }
            final UserFileHandle handle = grant.handle().orElseThrow();
            userFiles.readBytesBounded(handle, MAX_INSPECT_BYTES).whenComplete((readResult, readFailure) -> {
                if (readFailure != null
                        || readResult == null
                        || readResult.value().isEmpty()) {
                    openResultDialog(ui, title, localization.text("inspect.watermark.read-failed"));
                    return;
                }
                final byte[] data = readResult.value().orElseThrow();
                final ProtectedExportSettings currentSettings = settings;
                final String configuredPayload = currentSettings == null ? "" : currentSettings.readWatermarkPayload();
                final String configuredSecret = currentSettings == null ? "" : currentSettings.readWatermarkSecret();
                final String body;
                if (ProtectedExportWatermarkInspector.isZipArchive(data)) {
                    final ProtectedExportWatermarkInspector.ArchiveInspection archive =
                            ProtectedExportWatermarkInspector.inspectZipArchive(data);
                    final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches = archive.detected()
                            ? readLedgerMatches(
                                    activeContext, archive.primaryMatch().tagHex())
                            : List.of();
                    body = formatArchiveInspectionReport(
                            localization, archive, configuredPayload, configuredSecret, ledgerMatches);
                } else {
                    final ProtectedExportWatermarkInspector.Inspection inspection =
                            ProtectedExportWatermarkInspector.inspectBytes(data);
                    final List<ProtectedExportWatermarkInspector.LedgerMatch> ledgerMatches =
                            inspection.detected() ? readLedgerMatches(activeContext, inspection.tagHex()) : List.of();
                    body = formatInspectionReport(
                            localization, inspection, configuredPayload, configuredSecret, ledgerMatches);
                }
                openResultDialog(ui, title, body);
            });
        });
    }

    private static List<ProtectedExportWatermarkInspector.LedgerMatch> readLedgerMatches(
            final PluginContext activeContext, final String tagHex) {
        final PluginStorage storage = activeContext.storage();
        if (storage == null) {
            return List.of();
        }
        try {
            final StorageReadResult<String> result = storage.readUtf8(
                            LEDGER_STORAGE_PATH, ProtectedExportWatermarkInspector.MAX_LEDGER_BYTES)
                    .toCompletableFuture()
                    .get(LEDGER_READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            if (result == null || result.value().isEmpty()) {
                return List.of();
            }
            return ProtectedExportWatermarkInspector.parseLedgerMatches(
                    result.value().orElseThrow(), tagHex);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception ignored) {
            return List.of();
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
                    .append("channel=")
                    .append(inspection.channel())
                    .append(" reason=")
                    .append(inspection.reason())
                    .append(" bits=")
                    .append(inspection.coveredBits())
                    .append('/')
                    .append(ProtectedExportWatermarkInspector.FRAME_BITS);
            if (CHANNEL_MOC3.equals(inspection.channel())
                    && ProtectedExportWatermarkInspector.REASON_INCOMPLETE_BITS.equals(inspection.reason())) {
                notFound.append('\n').append(localization.text("inspect.watermark.moc3-incomplete-hint"));
            }
            return notFound.toString();
        }
        final String kind = inspection.flags() == ProtectedExportWatermarkInspector.FLAG_RECIPIENT
                ? localization.text("inspect.watermark.kind.recipient")
                : localization.text("inspect.watermark.kind.authorship");
        final StringBuilder report = new StringBuilder();
        report.append(localization.text("inspect.watermark.detected"))
                .append('\n')
                .append("channel=")
                .append(inspection.channel())
                .append('\n')
                .append("kind=")
                .append(kind)
                .append('\n')
                .append("tag=")
                .append(inspection.tagHex())
                .append('\n')
                .append("confidence=")
                .append(String.format(Locale.ROOT, "%.1f%%", inspection.confidence() * PERCENT_SCALE))
                .append(" (votes=")
                .append(inspection.totalVotes())
                .append(')');

        if (ledgerMatches != null && !ledgerMatches.isEmpty()) {
            final ProtectedExportWatermarkInspector.LedgerMatch latest = ledgerMatches.get(ledgerMatches.size() - 1);
            report.append('\n').append(localization.text("inspect.watermark.ledger-matched"));
            appendIfPresent(report, "exportedAt", latest.exportedAt());
            appendIfPresent(report, "model", latest.modelName());
            appendIfPresent(report, "modelGuid", latest.modelGuid());
            appendIfPresent(report, "author", latest.author());
            appendIfPresent(report, "recipient", latest.recipient());
            appendIfPresent(report, "note", latest.note());
            appendIfPresent(report, "payload", latest.resolvedPayload());
            if (ledgerMatches.size() > 1) {
                report.append('\n').append("ledgerMatches=").append(ledgerMatches.size());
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
                report.append('\n').append("reason=").append(archive.failureReason());
            }
            appendArchiveEntries(report, archive.entries());
            return report.toString();
        }
        final StringBuilder report = new StringBuilder();
        report.append(formatInspectionReport(
                localization, archive.primaryMatch(), configuredPayload, configuredSecret, ledgerMatches));
        if (!archive.channelsAgree()) {
            report.append('\n').append(localization.text("inspect.watermark.archive-tag-conflict"));
        }
        appendArchiveEntries(report, archive.entries());
        return report.toString();
    }

    private static void appendArchiveEntries(
            final StringBuilder report, final List<ProtectedExportWatermarkInspector.NamedInspection> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        report.append('\n').append("entries=");
        for (ProtectedExportWatermarkInspector.NamedInspection item : entries) {
            final ProtectedExportWatermarkInspector.Inspection res = item.inspection();
            report.append('\n').append("  ").append(item.entryName()).append(": ");
            if (res.detected()) {
                report.append("tag=")
                        .append(res.tagHex())
                        .append(" (")
                        .append(String.format(Locale.ROOT, "%.1f%%", res.confidence() * PERCENT_SCALE))
                        .append(')');
            } else {
                report.append(res.reason())
                        .append(" (")
                        .append(res.coveredBits())
                        .append('/')
                        .append(ProtectedExportWatermarkInspector.FRAME_BITS)
                        .append(')');
            }
        }
    }

    private static void appendIfPresent(final StringBuilder out, final String key, final String value) {
        if (value != null && !value.isBlank()) {
            out.append('\n').append(key).append('=').append(value);
        }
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
        if (activeModel == null) {
            return null;
        }
        final ModelId activeModelId = activeModel.id();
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
        if (handle == null) {
            return;
        }
        try {
            handle.close();
        } catch (RuntimeException failure) {
            warnSafely(context, warning);
        }
    }

    private static void warnSafely(final PluginContext context, final String message) {
        if (context == null) {
            return;
        }
        try {
            context.logger().warn(message);
        } catch (RuntimeException ignored) {
            // A diagnostic sink must not alter the fixed fail-closed decision.
        }
    }

    private PluginContext requireContext() {
        final PluginContext activeContext = context;
        if (activeContext == null) {
            throw new IllegalStateException("Protected Export must be initialized before enable");
        }
        return activeContext;
    }
}
