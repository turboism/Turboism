package dev.turboism.plugin.mcp.domain.keyform;

import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.geometry.pose.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private pre-commit geometry gate helpers for {@link McpKeyformWriteDomain}.
 */
final class McpKeyformGeometryGateSupport {

    private McpKeyformGeometryGateSupport() {}

    static McpPreCommitGeometryGate.SafetyReport applyWithGeometryGate(
            final CubismModel model,
            final List<McpKeyformWritePlan.Plan> plans,
            final McpPreCommitGeometryGate gate,
            final McpPreCommitGeometryGate.Policy policy) {
        final McpPreCommitGeometryGate.Scope scope = fromWritePlans(plans);
        final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline =
                McpPreCommitGeometryGate.captureBaseline(model, scope);
        for (final McpKeyformWritePlan.Plan plan : plans) {
            McpKeyformWriteDomain.apply(model, plan);
        }
        final McpPreCommitGeometryGate.SafetyReport report = gate.evaluate(baseline, model, scope, policy);
        McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
        return report;
    }

    static List<Map<String, Object>> parseManageOperations(final Map<String, Object> args, final int maxOperations) {
        if (!(args.get("operations") instanceof List<?> rawOps) || rawOps.isEmpty() || rawOps.size() > maxOperations) {
            throw new IllegalArgumentException("operations must contain 1.." + maxOperations + " items");
        }
        final List<Map<String, Object>> ops = new ArrayList<>(rawOps.size());
        for (final Object item : rawOps) {
            if (!(item instanceof Map<?, ?> raw)) {
                throw new IllegalArgumentException("Each operation must be an object");
            }
            // Validated MCP keyform operation JSON objects always have String keys.
            @SuppressWarnings("unchecked")
            final var op = (Map<String, Object>) raw;
            ops.add(op);
        }
        return ops;
    }

    static void executeBatchRun(
            final CubismModel model,
            final String action,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        switch (action) {
            case "adjust_warp" ->
                McpKeyformAdjustBatchExecutor.executeWarpAdjustBatch(model, objectKind, objectId, run);
            case "adjust_mesh" ->
                McpKeyformAdjustBatchExecutor.executeMeshAdjustBatch(model, objectKind, objectId, run);
            case "adjust_art_path" ->
                McpKeyformAdjustBatchExecutor.executeArtPathAdjustBatch(model, objectKind, objectId, run);
            case "adjust_rotation" ->
                McpKeyformAdjustBatchExecutor.executeRotationAdjustBatch(model, objectKind, objectId, run);
            case "adjust_glue" ->
                McpKeyformAdjustBatchExecutor.executeGlueAdjustBatch(model, objectKind, objectId, run);
            case "adjust_part" ->
                McpKeyformAdjustBatchExecutor.executePartAdjustBatch(model, objectKind, objectId, run);
            case "adjust_alias" ->
                McpKeyformAdjustBatchExecutor.executeAliasAdjustBatch(model, objectKind, objectId, run);
            default -> throw new IllegalArgumentException("Unsupported manage action: " + action);
        }
    }

    record ManageBaseline(McpPreCommitGeometryGate.Scope scope, McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {}

    static ManageBaseline captureManageBaseline(final CubismModel model, final List<Map<String, Object>> ops) {
        final McpPreCommitGeometryGate.Scope scope = McpGeometryScopeResolver.fromManageOperations(ops);
        return new ManageBaseline(scope, McpPreCommitGeometryGate.captureBaseline(model, scope));
    }

    static McpPreCommitGeometryGate.SafetyReport evaluateManageGate(
            final McpPreCommitGeometryGate gate,
            final ManageBaseline baseline,
            final CubismModel model,
            final McpPreCommitGeometryGate.Policy policy) {
        return evaluateManageGate(gate, baseline.snapshot(), model, baseline.scope(), policy);
    }

    static McpPreCommitGeometryGate.SafetyReport evaluateManageGate(
            final McpPreCommitGeometryGate gate,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final CubismModel model,
            final List<Map<String, Object>> ops,
            final McpPreCommitGeometryGate.Policy policy) {
        return evaluateManageGate(gate, baseline, model, McpGeometryScopeResolver.fromManageOperations(ops), policy);
    }

    static McpPreCommitGeometryGate.SafetyReport evaluateManageGate(
            final McpPreCommitGeometryGate gate,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final CubismModel model,
            final McpPreCommitGeometryGate.Scope scope,
            final McpPreCommitGeometryGate.Policy policy) {
        final McpPreCommitGeometryGate.SafetyReport report = gate.evaluate(baseline, model, scope, policy);
        McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
        return report;
    }

    static Map<String, Object> rejectedPayload(
            final McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected) {
        final Map<String, Object> err = new LinkedHashMap<>();
        err.put("ok", false);
        err.put("error", McpPreCommitGeometryGate.ERROR_CODE);
        err.put("message", rejected.getMessage());
        err.put("safetyReport", rejected.report().toMap());
        return Collections.unmodifiableMap(err);
    }

    static Map<String, Object> successPayload(
            final int appliedCount,
            final McpPreCommitGeometryGate.SafetyReport report,
            final McpPreCommitGeometryGate.Policy policy) {
        final Map<String, Object> okOut = new LinkedHashMap<>();
        okOut.put("ok", true);
        okOut.put("appliedCount", appliedCount);
        if (report != null) {
            okOut.put(
                    "safetyReport",
                    policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !report.safe()
                            ? report.toMap()
                            : report.toSummaryMap());
        }
        return Collections.unmodifiableMap(okOut);
    }

    static McpPreCommitGeometryGate.Scope fromWritePlans(final List<McpKeyformWritePlan.Plan> plans) {
        final Set<String> artMeshes = new LinkedHashSet<>();
        final Set<String> deformers = new LinkedHashSet<>();
        final Set<String> glues = new LinkedHashSet<>();
        final List<Map<String, Float>> explicitCoords = new ArrayList<>();
        final Set<String> touchedParams = new LinkedHashSet<>();
        if (plans != null) {
            for (McpKeyformWritePlan.Plan plan : plans) {
                if (plan instanceof McpKeyformWritePlan.Mesh mesh) {
                    artMeshes.add(mesh.before().artMeshId().value());
                    collectMeshPlanCoords(mesh, explicitCoords, touchedParams);
                } else if (plan instanceof McpKeyformWritePlan.Warp warp) {
                    deformers.add(warp.before().deformerId().value());
                    collectWarpPlanCoords(warp, explicitCoords, touchedParams);
                } else if (plan instanceof McpKeyformWritePlan.Rotation rot) {
                    deformers.add(rot.before().deformerId().value());
                    collectRotationPlanCoords(rot, explicitCoords, touchedParams);
                } else if (plan instanceof McpKeyformWritePlan.Glue glue) {
                    glues.add(glue.before().glueId().value());
                }
            }
        }
        return new McpPreCommitGeometryGate.Scope(artMeshes, deformers, glues, explicitCoords, touchedParams, false);
    }

    private static void collectMeshPlanCoords(
            final McpKeyformWritePlan.Mesh plan, final List<Map<String, Float>> out, final Set<String> touchedParams) {
        final Map<String, ArtMeshAuthoringSnapshot.Cell> cellByForm = new HashMap<>();
        for (ArtMeshAuthoringSnapshot.Cell cell : plan.before().cells()) {
            cellByForm.put(cell.formGuid(), cell);
        }
        final Set<String> editedGuids = new LinkedHashSet<>();
        plan.edits().forEach(e -> editedGuids.add(e.formGuid()));
        plan.values().forEach(v -> editedGuids.add(v.formGuid()));
        for (String formGuid : editedGuids) {
            final ArtMeshAuthoringSnapshot.Cell cell = cellByForm.get(formGuid);
            if (cell == null) {
                continue;
            }
            final Map<String, Float> coord = new LinkedHashMap<>();
            for (ArtMeshAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                coord.put(c.parameterGuid(), c.value());
                touchedParams.add(c.parameterGuid());
            }
            if (!coord.isEmpty()) {
                out.add(Collections.unmodifiableMap(coord));
            }
        }
    }

    private static void collectWarpPlanCoords(
            final McpKeyformWritePlan.Warp plan, final List<Map<String, Float>> out, final Set<String> touchedParams) {
        final Map<String, WarpAuthoringSnapshot.Cell> cellByForm = new HashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : plan.before().cells()) {
            cellByForm.put(cell.formGuid(), cell);
        }
        final Set<String> editedGuids = new LinkedHashSet<>();
        plan.edits().forEach(e -> editedGuids.add(e.formGuid()));
        plan.values().forEach(v -> editedGuids.add(v.formGuid()));
        for (String formGuid : editedGuids) {
            final WarpAuthoringSnapshot.Cell cell = cellByForm.get(formGuid);
            if (cell == null) {
                continue;
            }
            final Map<String, Float> coord = new LinkedHashMap<>();
            for (WarpAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                coord.put(c.parameterGuid(), c.value());
                touchedParams.add(c.parameterGuid());
            }
            if (!coord.isEmpty()) {
                out.add(Collections.unmodifiableMap(coord));
            }
        }
    }

    private static void collectRotationPlanCoords(
            final McpKeyformWritePlan.Rotation plan,
            final List<Map<String, Float>> out,
            final Set<String> touchedParams) {
        final Map<String, RotationAuthoringSnapshot.Cell> cellByForm = new HashMap<>();
        for (RotationAuthoringSnapshot.Cell cell : plan.before().cells()) {
            cellByForm.put(cell.formGuid(), cell);
        }
        final Set<String> editedGuids = new LinkedHashSet<>();
        plan.edits().forEach(e -> editedGuids.add(e.formGuid()));
        plan.values().forEach(v -> editedGuids.add(v.formGuid()));
        for (String formGuid : editedGuids) {
            final RotationAuthoringSnapshot.Cell cell = cellByForm.get(formGuid);
            if (cell == null) {
                continue;
            }
            final Map<String, Float> coord = new LinkedHashMap<>();
            for (RotationAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                coord.put(c.parameterGuid(), c.value());
                touchedParams.add(c.parameterGuid());
            }
            if (!coord.isEmpty()) {
                out.add(Collections.unmodifiableMap(coord));
            }
        }
    }
}
