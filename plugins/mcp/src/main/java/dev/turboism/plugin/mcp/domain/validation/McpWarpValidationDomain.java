package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.quality.McpWarpQuality;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/** Read-only stored/proposed Warp control-cell diagnostics, not evaluated model acceptance. */
final class McpWarpValidationDomain {
    public static final String VALIDATE = "turboism.validation.warp";
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpWarpValidationDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
    }

    McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpWarpValidationSchemas.definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "stored_warp_quality",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Stored or proposed Warp bilinear control-cell diagnostics, not native evaluated or visual acceptance."))),
                execution,
                this::validate)));
    }

    private Map<String, Object> validate(Map<String, Object> args) {
        try {
            var required = Set.of(
                    "documentId",
                    "modelId",
                    "objectId",
                    "snapshotId",
                    "referenceFormGuid",
                    "formGuids",
                    "minimumAbsJacobianRatio",
                    "maxFindings");
            var allowed = new HashSet<>(required);
            allowed.add("proposedEdits");
            allowed.add("includeContainment");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException();
            boolean includeContainment = false;
            if (args.containsKey("includeContainment")) {
                if (!(args.get("includeContainment") instanceof Boolean flag)) {
                    throw new IllegalArgumentException();
                }
                includeContainment = flag;
            }
            var initial = context.get();
            if (!McpDomainSupport.text(args.get("documentId"), 4096)
                            .equals(initial.binding().get("documentId"))
                    || !McpDomainSupport.text(args.get("modelId"), 4096)
                            .equals(initial.binding().get("modelId"))) throw new McpDomainSupport.Stale();
            String id = McpDomainSupport.text(args.get("objectId"), 4096),
                    sid = McpDomainSupport.text(args.get("snapshotId"), 4096);
            var entry = snapshots.get(sid, McpRequestRegistry.currentSessionId());
            if (!"warp_deformer".equals(entry.kind())
                    || !(entry.nativeSnapshot() instanceof WarpAuthoringSnapshot warp))
                throw new UnsupportedOperationException();
            if (!entry.objectId().equals(id)
                    || !entry.binding().equals(initial.binding())
                    || !warp.deformerId().value().equals(id)
                    || !warp.sourceGuid().equals(entry.sourceGuid())) throw new McpDomainSupport.Stale();
            String reference = McpDomainSupport.text(args.get("referenceFormGuid"), 4096);
            if (!(args.get("formGuids") instanceof List<?> raw) || raw.isEmpty() || raw.size() > 32)
                throw new IllegalArgumentException();
            var selected = raw.stream().map(McpWarpValidationDomain::text).toList();
            double threshold = McpDomainSupport.number(args.get("minimumAbsJacobianRatio"));
            int max = McpDomainSupport.integer(args.get("maxFindings"));
            McpStoredSnapshotVerification.verify(entry, initial, context);
            WarpAuthoringSnapshot analyzed = warp;
            List<?> proposed = List.of();
            if (args.containsKey("proposedEdits")) {
                if (!(args.get("proposedEdits") instanceof List<?> edits) || edits.isEmpty())
                    throw new IllegalArgumentException();
                proposed = edits;
                var plan = (McpKeyformWritePlan.Warp) McpKeyformWritePlan.prepare(warp, proposed);
                // A stable reference must not be silently replaced by the proposal.
                if (plan.edits().stream().anyMatch(e -> e.formGuid().equals(reference)))
                    throw new IllegalArgumentException();
                var requested = new HashSet<>(selected);
                if (plan.edits().stream().anyMatch(e -> !requested.contains(e.formGuid())))
                    throw new IllegalArgumentException();
                analyzed = plan.after();
            }
            var report = McpWarpQuality.analyze(analyzed, reference, selected, threshold, max);
            DeformerContainmentReport containmentReport = null;
            if (includeContainment) {
                var liveDeformer = initial.model().deformers().find(new dev.turboism.sdk.cubism.id.DeformerId(id));
                if (!(liveDeformer instanceof WarpDeformer liveWarp)) {
                    throw new UnsupportedOperationException();
                }
                containmentReport = liveWarp.validateContainment();
            }
            McpStoredSnapshotVerification.verify(entry, initial, context);
            var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("objectId", id);
            output.put("snapshotId", sid);
            output.put("sourceGuid", warp.sourceGuid());
            output.put("state", initial.binding());
            output.put("referenceFormGuid", reference);
            output.put("checkedForms", selected);
            output.put("proposedEditCount", proposed.size());
            output.put("minimumAbsJacobianRatio", threshold);
            output.put(
                    "coordinateSpace",
                    "Native stored row-major controls; bilinear proxy per cell. No native surface, parent, pixel or evaluated-space conversion.");
            output.put(
                    "implementedChecks",
                    includeContainment ? McpWarpQuality.IMPLEMENTED_WITH_CONTAINMENT : McpWarpQuality.IMPLEMENTED);
            output.put("notImplementedChecks", McpWarpQuality.OMITTED);
            boolean hasContainmentFindings = containmentReport != null && !containmentReport.contained();
            output.put(
                    "verdict",
                    report.findingCount() == 0 && !hasContainmentFindings
                            ? "NO_FINDINGS_FOR_IMPLEMENTED_CHECKS"
                            : "FINDINGS");
            output.put("analysisComplete", true);
            output.put("comparisonComplete", report.skippedComparisons() == 0);
            output.put(
                    "findingsTruncated",
                    report.findingCount() > report.findings().size());
            output.put("findings", report.findings());
            if (containmentReport != null) {
                output.put("containment", McpWarpQuality.projectContainmentReport(containmentReport));
            }
            output.put(
                    "statistics",
                    Map.of(
                            "cellsPerForm",
                            report.cellCount(),
                            "checkedFormCount",
                            selected.size(),
                            "cellSamples",
                            (long) report.cellCount() * (selected.size() + 1),
                            "referenceIrregularCells",
                            report.referenceIrregularCells(),
                            "skippedOrientationComparisons",
                            report.skippedComparisons(),
                            "findingCount",
                            report.findingCount(),
                            "retainedFindingCount",
                            report.findings().size()));
            if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > 240 * 1024)
                throw new McpWarpQuality.BudgetExceeded();
            return envelope(output);
        } catch (RuntimeException failure) {
            String code = failure instanceof McpWarpQuality.BudgetExceeded
                    ? "BUDGET_EXCEEDED"
                    : McpDomainSupport.errorCode(failure, "READ_FAILED");
            return envelope(
                    Map.of(
                            "ok",
                            false,
                            "error",
                            Map.of(
                                    "code",
                                    code,
                                    "message",
                                    "Warp diagnostics rejected; no acceptance verdict produced. Rediscover scope and snapshots")));
        }
    }

    private static String text(Object raw) {
        if (!(raw instanceof String value) || value.isBlank() || value.length() > 4096)
            throw new IllegalArgumentException();
        return value;
    }
}
