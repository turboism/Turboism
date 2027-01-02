package dev.turboism.kernel;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.failure.RuntimeFailure;
import dev.turboism.failure.RuntimeFailureSnapshot;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.kernel.report.KernelReportDocuments;
import dev.turboism.kernel.report.KernelReportType;
import dev.turboism.kernel.report.KernelReportValidator;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.sdk.permission.PermissionIds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Converts neutral runtime evidence into the four closed preview report documents. */
public final class KernelReportSnapshotFactory {

    private static final Set<String> VERIFIED_PROJECT_CAPABILITIES =
            Set.of("cubism.project.read", "cubism.workspace.read");
    private static final String UNMAPPED_CAPABILITY_OPERATION = "unmapped.capability";
    private static final Map<String, List<CapabilityBinding>> CAPABILITY_BINDINGS = Map.ofEntries(
            bindings(
                    "cubism.project.read",
                    binding("cubismRead.activeProject", PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                    binding("cubism.activeProject", PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                    binding("cubismRead.activeProjectContent", PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
                    binding("cubism.activeProjectContent", PermissionIds.TURBOISM_CUBISM_PROJECT_READ)),
            binding("cubism.workspace.read", "cubismRead.workspace", PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
            binding("cubism.mesh.read", "cubismRead.meshes", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.deformer.read", "cubismRead.deformers", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.psd.read", "cubismRead.psdDocuments", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.clipmask.read", "cubismRead.clipMasks", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.texture-atlas.read", "cubismRead.textureAtlases", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.render.status.read", "cubismRead.renderStatus", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding("cubism.theme.status.read", "cubismRead.themeStatus", PermissionIds.TURBOISM_CUBISM_PROJECT_READ),
            bindings(
                    "cubism.selection.read",
                    binding("cubismRead.selection", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("selectionQuery.currentSelection", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("selectionQuery.selectedIds", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("selectionQuery.onSelectionChanged", PermissionIds.TURBOISM_CUBISM_MODEL_READ)),
            binding("cubism.parameter.read", "cubismRead.parameters", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            bindings(
                    "cubism.parameter.write",
                    binding("transaction.open", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    binding("transaction.enqueue", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                    binding("transaction.commit", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)),
            bindings(
                    "cubism.model-tree.read",
                    binding("cubismRead.activeDocument", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubismRead.activeModel", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubismRead.activeAnimation", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubismRead.activeImageDocument", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubismRead.activeProjectContent", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubism.activeDocument", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubism.activeModel", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubism.activeAnimation", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubism.activeImageDocument", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubism.activeProjectContent", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("cubismRead.modelObjects", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("modelHierarchyQuery.currentHierarchy", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("modelHierarchyQuery.childrenOf", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("modelHierarchyQuery.findNode", PermissionIds.TURBOISM_CUBISM_MODEL_READ)),
            binding("ui.context-source.read", "ui.context-source.read", PermissionIds.TURBOISM_UI_CONTEXT_SOURCE_READ),
            binding("ui.overlay.contribute", "ui.overlay.contribute", PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
            binding("ui.viewport.read", "ui.viewport.read", PermissionIds.TURBOISM_UI_VIEWPORT_READ),
            binding("cubism.recent-file.read", "recentFile.list", PermissionIds.TURBOISM_CUBISM_RECENT_FILE_READ),
            binding("cubism.screenshot.capture", "screenshot.capture", PermissionIds.TURBOISM_UI_VIEWPORT_READ),
            binding("cubism.preview.capture", "preview.capture", PermissionIds.TURBOISM_UI_VIEWPORT_READ),
            bindings(
                    "ui.recent-preview.contribute",
                    binding("recentPreview.contribute", PermissionIds.TURBOISM_UI_RECENT_PREVIEW_CONTRIBUTE),
                    binding("recentPreviewCache.delete", PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE),
                    binding("recentPreviewCache.replay", PermissionIds.TURBOISM_UI_RECENT_PREVIEW_MANAGE)),
            binding("ui.dialog.contribute", "ui.dialog.contribute", PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE),
            binding("ui.embedded-panel.contribute", "ui.panel.contribute", PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            binding(
                    "ui.host-view-panel.contribute",
                    "ui.host-view-panel.contribute",
                    PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            binding(
                    "ui.file-chooser.request",
                    "ui.file-chooser.request",
                    PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST),
            binding("ui.status.notify", "ui.status.notify", PermissionIds.TURBOISM_UI_STATUS_NOTIFY),
            binding("ui.canvas.hint", "ui.canvas.hint", PermissionIds.TURBOISM_UI_CANVAS_HINT),
            binding(
                    "ui.palette-toolbar.contribute",
                    "ui.palette-toolbar.contribute",
                    PermissionIds.TURBOISM_UI_TOOLBAR_PALETTE_CONTRIBUTE),
            binding(
                    "ui.main-toolbar.contribute",
                    "ui.main-toolbar.contribute",
                    PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            binding(
                    "cubism.mesh.mirror-axis-angle",
                    "cubism.mesh.mirror-axis-angle",
                    PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
            bindings(
                    "cubism.mesh.point-and-edge-layout",
                    binding("mesh.geometric-layout.activate", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    binding("mesh.geometric-layout.commit-points-edges", PermissionIds.TURBOISM_CUBISM_MODEL_WRITE)),
            binding("cubism.export.protected", "protectedExport.orchestrate", PermissionIds.TURBOISM_CUBISM_MODEL_READ),
            binding(
                    "ui.view-context-menu.contribute",
                    "ui.view-context-menu.contribute",
                    PermissionIds.TURBOISM_UI_TOOLBAR_MAIN_CONTRIBUTE),
            binding(
                    "ui.mesh-edit.mirror-axis-angle",
                    "ui.mesh-edit.mirror-axis-angle.contribute",
                    PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE),
            binding("ui.dialog.automate", "ui.dialog.automate.act", PermissionIds.TURBOISM_UI_DIALOG_AUTOMATE));
    private static final Set<String> KNOWN_UNMAPPED_CAPABILITIES = Set.of(
            "cubism.model-tree.write",
            "cubism.mesh.write",
            "cubism.deformer.write",
            "cubism.mirror.writeback",
            "cubism.artmesh.mirror",
            "cubism.deformer.alt-axis-mirror",
            "cubism.psd.binding.write",
            "cubism.clipmask.write",
            "cubism.canvas.write",
            "cubism.bounding-box.action.write",
            "event.project.lifecycle",
            "event.selection.changed",
            "event.texture-atlas.reinit",
            "event.render.status.changed",
            "plugin.localization",
            "plugin.task.schedule",
            "plugin.storage",
            "plugin.config.typed",
            "plugin.user-file",
            "runtime.host-read.async",
            "cubism.selection.write",
            "cubism.geometry.drawable.read",
            "cubism.geometry.read",
            "cubism.parameter-binding.read",
            "cubism.psd.layer-relationship.read",
            "cubism.psd.binding-candidate.read",
            "cubism.psd.layer-bounds.read",
            "cubism.transaction.real-write-undo",
            "cubism.recent-preview.manage",
            "ui.file-chooser.history-policy",
            "ui.host-settings.open",
            "ui.theme.apply",
            "cubism.theme.restore",
            "cubism.render.modify",
            "cubism.render.restore");

    static {
        final Set<String> overlappingPolicies = new java.util.HashSet<>(CAPABILITY_BINDINGS.keySet());
        overlappingPolicies.retainAll(KNOWN_UNMAPPED_CAPABILITIES);
        if (!overlappingPolicies.isEmpty()) {
            throw new IllegalStateException(
                    "Mapped and known-unmapped preview capability policies overlap: " + overlappingPolicies);
        }
    }

    static Set<String> canonicalCapabilityIds() {
        final Set<String> capabilities = new java.util.HashSet<>(CAPABILITY_BINDINGS.keySet());
        capabilities.addAll(KNOWN_UNMAPPED_CAPABILITIES);
        return Set.copyOf(capabilities);
    }

    private KernelReportSnapshotFactory() {}

    /**
     * Builds the four report documents with no runtime failures recorded, treating {@code stopped}
     * as also meaning shutdown was attempted.
     *
     * <p>Convenience overload of
     * {@link #create(String, Instant, Path, HostSession.State, Path, Path,
     * LocalPluginRuntime.LoadReport, List, RuntimeFailureSnapshot, boolean, boolean)}; see that
     * method for the full contract.
     *
     * @param runtimeId identifier of the runtime session, stamped into every envelope
     * @param createdAt the envelope timestamp
     * @param home root the artifact paths are relativized against, so no absolute path is reported
     * @param hostState the observed host session state
     * @param hostArtifact the host artifact that was inspected, reported relative to {@code home}
     * @param verificationRecord the mapping verification record, reported relative to {@code home}
     * @param loadReport the plugin load outcome; must not be {@code null}
     * @param summaries the loaded plugins; copied defensively
     * @param stopped whether the runtime had been stopped when the snapshot was taken
     * @return an unmodifiable map holding one document per report type
     * @throws NullPointerException if {@code loadReport} or {@code summaries} is {@code null}
     */
    public static Map<KernelReportType, ObjectNode> create(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final HostSession.State hostState,
            final Path hostArtifact,
            final Path verificationRecord,
            final LocalPluginRuntime.LoadReport loadReport,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final boolean stopped) {
        return create(
                runtimeId,
                createdAt,
                home,
                hostState,
                hostArtifact,
                verificationRecord,
                loadReport,
                summaries,
                RuntimeFailureSnapshot.empty(),
                stopped);
    }

    /**
     * Builds the four report documents from an explicit failure snapshot, treating {@code stopped}
     * as also meaning shutdown was attempted.
     *
     * <p>Convenience overload of
     * {@link #create(String, Instant, Path, HostSession.State, Path, Path,
     * LocalPluginRuntime.LoadReport, List, RuntimeFailureSnapshot, boolean, boolean)}; see that
     * method for the full contract.
     *
     * @param runtimeId identifier of the runtime session, stamped into every envelope
     * @param createdAt the envelope timestamp
     * @param home root the artifact paths are relativized against
     * @param hostState the observed host session state
     * @param hostArtifact the host artifact that was inspected, reported relative to {@code home}
     * @param verificationRecord the mapping verification record, reported relative to {@code home}
     * @param loadReport the plugin load outcome; must not be {@code null}
     * @param summaries the loaded plugins; copied defensively
     * @param failureSnapshot task, storage, and config failures observed during the run
     * @param stopped whether the runtime had been stopped when the snapshot was taken
     * @return an unmodifiable map holding one document per report type
     * @throws NullPointerException if {@code loadReport}, {@code summaries}, or
     *     {@code failureSnapshot} is {@code null}
     */
    public static Map<KernelReportType, ObjectNode> create(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final HostSession.State hostState,
            final Path hostArtifact,
            final Path verificationRecord,
            final LocalPluginRuntime.LoadReport loadReport,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final RuntimeFailureSnapshot failureSnapshot,
            final boolean stopped) {
        return create(
                runtimeId,
                createdAt,
                home,
                hostState,
                hostArtifact,
                verificationRecord,
                loadReport,
                summaries,
                failureSnapshot,
                stopped,
                stopped);
    }

    /**
     * Builds all four preview report documents from neutral runtime evidence.
     *
     * <p>This is the full form the other overloads delegate to. The summaries list is copied
     * defensively, and every filesystem path that reaches a document is first made relative to
     * {@code home} — reports never carry an absolute path. The documents are returned in memory
     * only; nothing is written, sanitized, or validated here.
     *
     * @param runtimeId identifier of the runtime session, stamped into every envelope
     * @param createdAt the envelope timestamp
     * @param home root the artifact paths are relativized against
     * @param hostState the observed host session state
     * @param hostArtifact the host artifact that was inspected, reported relative to {@code home}
     * @param verificationRecord the mapping verification record, reported relative to {@code home}
     * @param loadReport the plugin load outcome; must not be {@code null}
     * @param summaries the loaded plugins; must not be {@code null}, copied defensively
     * @param failureSnapshot task, storage, and config failures observed during the run; must not
     *     be {@code null}
     * @param stopped whether the runtime had been stopped when the snapshot was taken
     * @param shutdownAttempted whether plugin shutdown was actually attempted, which the caller
     *     may distinguish from {@code stopped}
     * @return an unmodifiable map holding one document per report type
     * @throws NullPointerException if {@code loadReport}, {@code summaries}, or
     *     {@code failureSnapshot} is {@code null}
     */
    public static Map<KernelReportType, ObjectNode> create(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final HostSession.State hostState,
            final Path hostArtifact,
            final Path verificationRecord,
            final LocalPluginRuntime.LoadReport loadReport,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final RuntimeFailureSnapshot failureSnapshot,
            final boolean stopped,
            final boolean shutdownAttempted) {
        return create(
                runtimeId,
                createdAt,
                home,
                hostState,
                hostArtifact,
                verificationRecord,
                loadReport,
                summaries,
                failureSnapshot,
                stopped,
                shutdownAttempted,
                null);
    }

    static Map<KernelReportType, ObjectNode> create(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final HostSession.State hostState,
            final Path hostArtifact,
            final Path verificationRecord,
            final LocalPluginRuntime.LoadReport loadReport,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final RuntimeFailureSnapshot failureSnapshot,
            final boolean stopped,
            final boolean shutdownAttempted,
            final CompatibilityResolution hostResolution) {
        Objects.requireNonNull(loadReport, "loadReport");
        final RuntimeFailureSnapshot neutralFailures = Objects.requireNonNull(failureSnapshot, "failureSnapshot");
        final List<LocalPluginRuntime.LoadedPluginSummary> neutralSummaries =
                List.copyOf(Objects.requireNonNull(summaries, "summaries"));
        final EnumMap<KernelReportType, ObjectNode> reports = new EnumMap<>(KernelReportType.class);
        reports.put(
                KernelReportType.PREVIEW_RUNTIME,
                previewRuntime(
                        runtimeId,
                        createdAt,
                        hostState,
                        hostArtifact,
                        verificationRecord,
                        neutralSummaries,
                        neutralFailures,
                        stopped,
                        shutdownAttempted,
                        hostResolution));
        reports.put(KernelReportType.PLUGIN_LOAD, pluginLoad(runtimeId, createdAt, home, loadReport, neutralSummaries));
        reports.put(
                KernelReportType.CAPABILITY,
                capability(runtimeId, createdAt, home, hostState, verificationRecord, neutralSummaries, stopped));
        reports.put(KernelReportType.I18N, i18n(runtimeId, createdAt, neutralSummaries));
        return Map.copyOf(reports);
    }

    private static ObjectNode previewRuntime(
            final String runtimeId,
            final Instant createdAt,
            final HostSession.State hostState,
            final Path hostArtifact,
            final Path verificationRecord,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final RuntimeFailureSnapshot failures,
            final boolean stopped,
            final boolean shutdownAttempted,
            final CompatibilityResolution hostResolution) {
        final ObjectNode report =
                KernelReportDocuments.emptyReport(KernelReportType.PREVIEW_RUNTIME, runtimeId, createdAt);
        final ObjectNode payload = (ObjectNode) report.get("payload");
        final ObjectNode host = (ObjectNode) payload.get("host");
        final boolean compatible = hostState == HostSession.State.ACTIVE
                && hostResolution != null
                && hostResolution.mode() == CompatibilityResolution.Mode.COMPATIBLE;
        host.put(
                "version",
                compatible ? hostResolution.declaredVersion() : verifiedHostVersion(hostState, verificationRecord));
        host.put(
                "identityState",
                switch (hostState) {
                    case ACTIVE -> compatible ? CompatibilityResolution.Mode.COMPATIBLE.name() : "MATCHED";
                    case FAILED -> "MISMATCHED";
                    case SAFE_MODE -> "UNKNOWN";
                    case CLOSED -> "NOT_APPLICABLE";
                });
        fileDigest(hostArtifact).ifPresent(digest -> {
            host.put("artifactSha256", digest.sha256());
            host.put("artifactSizeBytes", digest.size());
        });
        payload.put(
                "adapterState",
                switch (hostState) {
                    case ACTIVE -> stopped ? "SHUTDOWN" : "READY";
                    case FAILED -> "FAILED";
                    case SAFE_MODE -> "UNAVAILABLE";
                    case CLOSED -> "SHUTDOWN";
                });
        payload.put(
                "runtimeState", stopped ? "STOPPED" : hostState == HostSession.State.FAILED ? "DEGRADED" : "RUNNING");
        writeFailures((ArrayNode) payload.get("taskFailures"), failures.taskFailures());
        writeFailures((ArrayNode) payload.get("storageFailures"), failures.storageFailures());
        writeFailures((ArrayNode) payload.get("configFailures"), failures.configFailures());
        writeFailures((ArrayNode) payload.get("eventFailures"), failures.eventFailures());

        final long attempted = shutdownAttempted ? summaries.size() : 0;
        final long succeeded = shutdownAttempted
                ? summaries.stream()
                        .filter(summary -> summary.unloadState().equals("SUCCEEDED"))
                        .count()
                : 0;
        final long failed = shutdownAttempted ? attempted - succeeded : 0;
        payload.set("shutdownCounts", KernelReportDocuments.shutdownCounts(attempted, succeeded, failed, 0));
        final ObjectNode cleanup = KernelReportDocuments.emptyCleanupCounts();
        if (stopped) {
            cleanup.put(
                    "taskHandlesCanceled",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().taskHandlesCanceled())
                            .sum());
            cleanup.put(
                    "taskCompletionsSettled",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().taskCompletionsSettled())
                            .sum());
            cleanup.put(
                    "pluginContinuationsDrained",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().pluginContinuationsDrained())
                            .sum());
            cleanup.put(
                    "userFileHandlesRevoked",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().userFileHandlesRevoked())
                            .sum());
            cleanup.put(
                    "configSchemasUnregistered",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().configSchemasUnregistered())
                            .sum());
            cleanup.put(
                    "temporaryFilesDeleted",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().temporaryFilesDeleted())
                            .sum());
            cleanup.put(
                    "scopesClosed",
                    summaries.stream()
                            .filter(summary -> summary.scopeCleanupState().equals("SUCCEEDED"))
                            .count());
            cleanup.put(
                    "classloadersClosed",
                    summaries.stream()
                            .filter(summary -> summary.classloaderCleanupState().equals("SUCCEEDED"))
                            .count());
            cleanup.put(
                    "failures",
                    summaries.stream()
                            .mapToLong(summary -> summary.cleanupEvidence().failures()
                                    + (summary.scopeCleanupState().equals("FAILED") ? 1 : 0)
                                    + (summary.classloaderCleanupState().equals("FAILED") ? 1 : 0))
                            .sum());
        }
        payload.set("cleanupCounts", cleanup);
        return report;
    }

    private static ObjectNode pluginLoad(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final LocalPluginRuntime.LoadReport loadReport,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries) {
        final ObjectNode report = KernelReportDocuments.emptyReport(KernelReportType.PLUGIN_LOAD, runtimeId, createdAt);
        final ArrayNode plugins = (ArrayNode) report.path("payload").path("plugins");
        for (LocalPluginRuntime.LoadedPluginSummary summary : summaries.stream()
                .sorted(Comparator.comparing(LocalPluginRuntime.LoadedPluginSummary::id))
                .toList()) {
            final ObjectNode entry = KernelReportDocuments.pluginLoadEntry(
                    summary.id(),
                    relativeArtifact(home, summary.jar()),
                    fileDigest(summary.jar()).map(FileDigest::sha256).orElse(null),
                    "DISCOVERED",
                    "RESOLVED",
                    lifecycle(summary.state().name()),
                    false);
            entry.put("disableState", summary.disableState());
            entry.put("shutdownState", summary.shutdownState());
            entry.put("unloadState", summary.unloadState());
            entry.put("scopeCleanupState", summary.scopeCleanupState());
            entry.put("classloaderCleanupState", summary.classloaderCleanupState());
            final ArrayNode failures = (ArrayNode) entry.get("failures");
            for (LocalPluginRuntime.PluginSummaryFailure failure : summary.failures()) {
                failures.add(KernelReportDocuments.failure(
                        failure.code(),
                        "ERROR",
                        failure.phase(),
                        summary.id(),
                        null,
                        null,
                        failure.message(),
                        null,
                        1));
            }
            plugins.add(entry);
        }
        for (LocalPluginRuntime.PluginFailure failure : loadReport.failures().stream()
                .sorted(Comparator.comparing(LocalPluginRuntime.PluginFailure::pluginId)
                        .thenComparing(LocalPluginRuntime.PluginFailure::code))
                .toList()) {
            plugins.add(failedPluginEntry(home, failure));
        }
        return report;
    }

    private static ObjectNode failedPluginEntry(final Path home, final LocalPluginRuntime.PluginFailure failure) {
        final boolean dependency = failure.code().contains("DEPENDENCY");
        final boolean badNeighbor = failure.code().equals("DUPLICATE_PLUGIN_ID");
        final boolean rejectedAtDiscovery = failure.code().equals("PLUGIN_RESERVED_ID");
        final boolean invalidDescriptor = failure.code().contains("DESCRIPTOR")
                || failure.code().contains("JAR_READ")
                || failure.code().equals("TURBOISM_API_INCOMPATIBLE");
        final String lifecycle =
                dependency ? "DEPENDENCY_FAILED" : invalidDescriptor ? "INVALID_DESCRIPTOR" : lifecycle(failure.code());
        final String relative = Files.isRegularFile(failure.jar()) ? relativeArtifact(home, failure.jar()) : null;
        final ObjectNode entry = KernelReportDocuments.pluginLoadEntry(
                sanitizePluginId(failure.pluginId()),
                relative,
                relative == null
                        ? null
                        : fileDigest(failure.jar()).map(FileDigest::sha256).orElse(null),
                rejectedAtDiscovery
                        ? "NOT_DISCOVERED"
                        : badNeighbor ? "BAD_NEIGHBOR" : invalidDescriptor ? "INVALID_DESCRIPTOR" : "DISCOVERED",
                rejectedAtDiscovery || invalidDescriptor ? "NOT_EVALUATED" : dependency ? "FAILED" : "RESOLVED",
                lifecycle,
                badNeighbor);
        entry.put("disableState", "NOT_REQUIRED");
        entry.put("shutdownState", "NOT_REQUIRED");
        entry.put("unloadState", "NOT_REQUIRED");
        entry.put("scopeCleanupState", "NOT_REQUIRED");
        entry.put("classloaderCleanupState", "NOT_REQUIRED");
        ((ArrayNode) entry.get("failures"))
                .add(KernelReportDocuments.failure(
                        stableCode(failure.code()),
                        "ERROR",
                        rejectedAtDiscovery ? "discovery" : dependency ? "dependency" : "load",
                        sanitizePluginId(failure.pluginId()),
                        null,
                        null,
                        stableFailureMessage(failure.code()),
                        relative,
                        1));
        return entry;
    }

    private static ObjectNode capability(
            final String runtimeId,
            final Instant createdAt,
            final Path home,
            final HostSession.State hostState,
            final Path verificationRecord,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries,
            final boolean stopped) {
        final ObjectNode report = KernelReportDocuments.emptyReport(KernelReportType.CAPABILITY, runtimeId, createdAt);
        final ArrayNode entries = (ArrayNode) report.path("payload").path("capabilities");
        final String recordPath = relativeArtifact(home, verificationRecord);
        final boolean recordPresent = fileDigest(verificationRecord).isPresent();
        for (LocalPluginRuntime.LoadedPluginSummary summary : summaries.stream()
                .sorted(Comparator.comparing(LocalPluginRuntime.LoadedPluginSummary::id))
                .toList()) {
            for (String capabilityId : summary.capabilities().stream().sorted().toList()) {
                final List<CapabilityBinding> bindings = CAPABILITY_BINDINGS.get(capabilityId);
                final boolean mapped = bindings != null;
                final boolean knownUnmapped = KNOWN_UNMAPPED_CAPABILITIES.contains(capabilityId);
                final boolean verifiedProject = VERIFIED_PROJECT_CAPABILITIES.contains(capabilityId);
                final boolean runtimeAvailable = verifiedProject
                        && hostState == HostSession.State.ACTIVE
                        && !stopped
                        && summary.state().name().equals("ENABLED");
                final String availability =
                        verifiedProject ? runtimeAvailable ? "AVAILABLE" : "UNAVAILABLE" : "UNKNOWN";
                if (mapped) {
                    for (CapabilityBinding binding : bindings) {
                        final String permissionId = permissionFor(summary.permissionIds(), binding);
                        final ObjectNode entry = KernelReportDocuments.capabilityEntry(
                                summary.id(),
                                capabilityId,
                                binding.operationId(),
                                permissionId,
                                availability,
                                permissionId == null ? "NOT_DECLARED" : "GRANTED",
                                "NONE");
                        addCapabilityEvidence(
                                (ArrayNode) entry.get("evidence"),
                                verifiedProject,
                                runtimeAvailable,
                                availability,
                                recordPath,
                                recordPresent);
                        entries.add(entry);
                    }
                } else if (knownUnmapped) {
                    entries.add(unmappedCapabilityEntry(summary.id(), capabilityId));
                } else {
                    entries.add(unknownCapabilityFallbackEntry(summary.id(), capabilityId));
                }
            }
        }
        return report;
    }

    private static ObjectNode unmappedCapabilityEntry(final String pluginId, final String capabilityId) {
        return capabilityFallbackEntry(pluginId, capabilityId);
    }

    private static ObjectNode unknownCapabilityFallbackEntry(final String pluginId, final String capabilityId) {
        return capabilityFallbackEntry(pluginId, capabilityId);
    }

    private static ObjectNode capabilityFallbackEntry(final String pluginId, final String capabilityId) {
        final ObjectNode entry = KernelReportDocuments.capabilityEntry(
                pluginId, capabilityId, UNMAPPED_CAPABILITY_OPERATION, null, "UNKNOWN", "UNKNOWN", "NONE");
        addCapabilityEvidence((ArrayNode) entry.get("evidence"), false, false, "UNKNOWN", null, false);
        return entry;
    }

    private static ObjectNode i18n(
            final String runtimeId,
            final Instant createdAt,
            final List<LocalPluginRuntime.LoadedPluginSummary> summaries) {
        final ObjectNode report = KernelReportDocuments.emptyReport(KernelReportType.I18N, runtimeId, createdAt);
        final ArrayNode plugins = (ArrayNode) report.path("payload").path("plugins");
        for (LocalPluginRuntime.LoadedPluginSummary summary : summaries.stream()
                .sorted(Comparator.comparing(LocalPluginRuntime.LoadedPluginSummary::id))
                .toList()) {
            final RuntimePluginLocalization.ReportSnapshot snapshot = summary.localization();
            final ObjectNode entry = KernelReportDocuments.i18nPluginEntry(
                    snapshot.pluginId(),
                    snapshot.localeSource(),
                    snapshot.requestedLocale(),
                    snapshot.normalizedLocale(),
                    snapshot.fallbackChain());
            final ArrayNode catalogs = (ArrayNode) entry.get("catalogs");
            for (RuntimePluginLocalization.CatalogSnapshot catalog : snapshot.catalogs()) {
                catalogs.add(KernelReportDocuments.catalogEntry(catalog.locale(), catalog.state(), catalog.keyCount()));
            }
            final ArrayNode missing = (ArrayNode) entry.get("missingKeys");
            for (RuntimePluginLocalization.MissingKeySnapshot value : snapshot.missingKeys()) {
                final ObjectNode item = KernelReportDocuments.json().createObjectNode();
                item.put("key", value.key());
                item.put("locale", value.locale());
                item.put("marker", value.marker());
                item.put("count", value.count());
                missing.add(item);
            }
            final ArrayNode malformed = (ArrayNode) entry.get("malformedPatterns");
            for (RuntimePluginLocalization.MalformedPatternSnapshot value : snapshot.malformedPatterns()) {
                final ObjectNode item = KernelReportDocuments.json().createObjectNode();
                item.put("key", value.key());
                item.put("locale", value.locale());
                item.put("code", value.code());
                item.put("marker", value.marker());
                item.put("count", value.count());
                malformed.add(item);
            }
            final ObjectNode suppression = (ObjectNode) entry.get("suppression");
            suppression.put("missingWarningsEmitted", snapshot.missingWarningsEmitted());
            suppression.put("missingWarningsSuppressed", snapshot.missingWarningsSuppressed());
            suppression.put("malformedWarningsEmitted", snapshot.malformedWarningsEmitted());
            suppression.put("malformedWarningsSuppressed", snapshot.malformedWarningsSuppressed());
            plugins.add(entry);
        }
        return report;
    }

    /**
     * Records why a capability is or is not available. The evidence names the backing record by a
     * relative path only; a digest of that record is not part of the report, because the record is
     * local provenance and no consumer verifies it.
     */
    private static void addCapabilityEvidence(
            final ArrayNode evidence,
            final boolean verifiedProject,
            final boolean runtimeAvailable,
            final String availability,
            final String recordPath,
            final boolean recordPresent) {
        if (verifiedProject && recordPath != null && recordPresent) {
            evidence.add(KernelReportDocuments.evidence(
                    "STATIC_VERIFIED",
                    availability,
                    runtimeAvailable
                            ? "Exact Cubism 5.3.02 static record applies to the connected runtime session."
                            : "Exact Cubism 5.3.02 static record exists; runtime availability was not established.",
                    recordPath));
            return;
        }
        evidence.add(KernelReportDocuments.evidence(
                "DECLARED",
                "UNKNOWN",
                "Capability is declared by the plugin descriptor; support is not elevated.",
                null));
    }

    private static void writeFailures(final ArrayNode target, final List<RuntimeFailure> failures) {
        for (RuntimeFailure failure : failures) {
            target.add(KernelReportDocuments.failure(
                    failure.code(),
                    failure.severity(),
                    failure.phase(),
                    failure.pluginId(),
                    failure.operationId(),
                    failure.permissionId(),
                    failure.message(),
                    failure.relativePath(),
                    failure.count()));
        }
    }

    private static String permissionFor(final List<String> permissionIds, final CapabilityBinding binding) {
        return permissionIds.contains(binding.permissionId()) ? binding.permissionId() : null;
    }

    private static Map.Entry<String, List<CapabilityBinding>> binding(
            final String capabilityId, final String operationId, final String permissionId) {
        return bindings(capabilityId, binding(operationId, permissionId));
    }

    private static Map.Entry<String, List<CapabilityBinding>> bindings(
            final String capabilityId, final CapabilityBinding... bindings) {
        return Map.entry(capabilityId, List.of(bindings));
    }

    private static CapabilityBinding binding(final String operationId, final String permissionId) {
        return new CapabilityBinding(operationId, permissionId);
    }

    private static String lifecycle(final String value) {
        return switch (value) {
            case "DEPENDENCY_LOAD_FAILED", "DEPENDENCY_FAILED" -> "DEPENDENCY_FAILED";
            case "PERMISSION_DENIED" -> "PERMISSION_DENIED";
            case "CLASSLOADER_FAILED" -> "CLASSLOADER_FAILED";
            case "ENABLE_FAILED" -> "ENABLE_FAILED";
            case "DISABLE_FAILED" -> "DISABLE_FAILED";
            case "SHUTDOWN_FAILED" -> "SHUTDOWN_FAILED";
            case "DISCOVERED",
                    "RESOLVED",
                    "CLASSLOADER_CREATED",
                    "CONSTRUCTED",
                    "LOADED",
                    "ENABLED",
                    "DISABLED",
                    "SHUTDOWN",
                    "UNLOADED",
                    "LOAD_FAILED" -> value;
            default -> "LOAD_FAILED";
        };
    }

    private static String relativeArtifact(final Path home, final Path candidate) {
        if (home == null || candidate == null) {
            return null;
        }
        final Path normalizedHome = home.toAbsolutePath().normalize();
        final Path normalized = candidate.toAbsolutePath().normalize();
        if (!normalized.startsWith(normalizedHome)) {
            return null;
        }
        final String relative = normalizedHome.relativize(normalized).toString().replace('\\', '/');
        return KernelReportValidator.isRelativePath(relative) ? relative : null;
    }

    private static String sanitizePluginId(final String value) {
        if (value == null || value.isBlank()) {
            return "unknown-plugin";
        }
        final String sanitized = value.replaceAll("[^A-Za-z0-9._<>-]", "_");
        return sanitized.isBlank() ? "unknown-plugin" : sanitized;
    }

    private static String stableCode(final String value) {
        if (value == null || !value.matches("[A-Z0-9_]{1,128}")) {
            return "PLUGIN_LOAD_FAILED";
        }
        return value;
    }

    private static String stableFailureMessage(final String code) {
        return switch (stableCode(code)) {
            case "PLUGIN_DESCRIPTOR_MISSING" -> "Plugin descriptor is missing.";
            case "DUPLICATE_PLUGIN_ID" -> "Plugin ID is duplicated by another artifact.";
            case "PLUGIN_RESERVED_ID" -> "External plugin declared a Runtime-reserved identity.";
            case "DEPENDENCY_FAILED", "DEPENDENCY_LOAD_FAILED" ->
                "Required plugin dependency could not be resolved or loaded.";
            case "TURBOISM_API_INCOMPATIBLE" -> "Plugin API range is incompatible.";
            default -> "Plugin loading failed safely.";
        };
    }

    /**
     * Exact product version from the passed verification record, which production startup has
     * already verified against the host artifact. Only an ACTIVE host with a readable record
     * carrying a reviewed version is reported; anything else (missing, unreadable, absent field,
     * unsupported value) fails closed to UNKNOWN without guessing.
     */
    private static String verifiedHostVersion(final HostSession.State hostState, final Path verificationRecord) {
        if (hostState != HostSession.State.ACTIVE || verificationRecord == null) {
            return "UNKNOWN";
        }
        final String value;
        try {
            final com.fasterxml.jackson.databind.JsonNode record =
                    KernelReportDocuments.json().readTree(verificationRecord.toFile());
            final com.fasterxml.jackson.databind.JsonNode version = record.path("cubismVersion");
            if (!version.isTextual() || version.textValue().isBlank()) {
                return "UNKNOWN";
            }
            value = version.textValue();
        } catch (RuntimeException | IOException failure) {
            return "UNKNOWN";
        }
        if (!ReviewedHostArtifacts.reviewedCubismVersions().contains(value)) {
            return "UNKNOWN";
        }
        return value;
    }

    private static java.util.Optional<FileDigest> fileDigest(final Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return java.util.Optional.empty();
        }
        try {
            final HostArtifactDigest digest = HostArtifactDigestCache.cached(path);
            return java.util.Optional.of(new FileDigest(digest.sha256(), digest.size()));
        } catch (IOException exception) {
            return java.util.Optional.empty();
        }
    }

    private record CapabilityBinding(String operationId, String permissionId) {}

    private record FileDigest(String sha256, long size) {}
}
