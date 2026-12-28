package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.model.*;
import java.util.*;
import java.util.function.Supplier;

/** Read-only rig building block; submitting a preview never authorizes or performs a write. */
public final class McpWarpRigDomain {
    /** Constant or field for plan. */
    public static final String PLAN = "turboism.rig.warp.plan";

    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@link McpWarpRigDomain} instance.
     *
     * @param snapshots snapshots
     * @param execution execution
     * @param context context
     */
    public McpWarpRigDomain(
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
                McpWarpRigSchemas.definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "landmark_warp_plan",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Read-only landmark displacement field planning on a complete one to three axis stored Warp grid; no anatomical or visual acceptance."),
                                McpVersionSupport.OperationSupport.available(
                                        "head_volume_warp_plan",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Explicit image-defined ellipsoidal depth field and camera projection on stored default controls; no anatomy inference, surface evaluation or visual acceptance."))),
                execution,
                this::plan)));
    }

    private Map<String, Object> plan(Map<String, Object> args) {
        try {
            var required = Set.of("documentId", "modelId", "objectId", "snapshotId", "operationId", "axes", "policy");
            var allowed = new HashSet<>(required);
            boolean volume = McpWarpHeadVolumePlan.POLICY.equals(args.get("policy"));
            if (volume) {
                required = new HashSet<>(required);
                required.add("headVolume");
                allowed.add("headVolume");
            } else allowed.add("cornerCorrections");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException();
            for (String field : List.of("documentId", "modelId", "objectId", "snapshotId", "operationId"))
                McpDomainSupport.text(args.get(field), 4096);
            if (!volume && !"REPLACE_CONTROLS_FROM_DEFAULT".equals(args.get("policy")))
                throw new IllegalArgumentException();
            var initial = context.get();
            if (!args.get("documentId").equals(initial.binding().get("documentId"))
                    || !args.get("modelId").equals(initial.binding().get("modelId")))
                throw new McpDomainSupport.Stale();
            var snapshot = snapshots.get(
                    McpDomainSupport.text(args.get("snapshotId"), 4096), McpRequestRegistry.currentSessionId());
            if (!"warp_deformer".equals(snapshot.kind())
                    || !(snapshot.nativeSnapshot() instanceof WarpAuthoringSnapshot warp))
                throw new UnsupportedOperationException();
            if (!snapshot.binding().equals(initial.binding())
                    || !snapshot.objectId().equals(args.get("objectId"))
                    || !warp.deformerId().value().equals(snapshot.objectId())
                    || !warp.sourceGuid().equals(snapshot.sourceGuid())) throw new McpDomainSupport.Stale();
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            var corrections =
                    McpRigSupport.corners(args.getOrDefault("cornerCorrections", List.of()), "controlPointIndex");
            var edits = volume
                    ? McpWarpHeadVolumePlan.edits(warp, volumeAxes(args.get("axes")), profile(args.get("headVolume")))
                    : McpWarpRigPlan.edits(
                            warp, McpRigSupport.axes(args.get("axes"), "controlPointIndex"), corrections);
            var request = McpRigSupport.writeRequest(args, "warp_deformer", snapshot, edits);
            var output = Map.<String, Object>of(
                    "ok",
                    true,
                    "applied",
                    false,
                    "policy",
                    args.get("policy"),
                    "cornerCorrectionCount",
                    corrections.size(),
                    "writeTool",
                    McpKeyformWriteDomain.WRITE,
                    "writeRequest",
                    request,
                    "limitations",
                    List.of(
                            "NATIVE_STORED_COORDINATES_ONLY",
                            "REPLACES_EXISTING_TARGET_CONTROLS",
                            volume
                                    ? "EXPLICIT_DEPTH_PROFILE_NOT_3D_RECONSTRUCTION"
                                    : "PAIR_TRIPLE_CORRECTIONS_REQUIRE_EXPLICIT_LANDMARKS",
                            "STORED_KEY_PLAN_NOT_EVALUATED_INTERPOLATION",
                            "NO_ANATOMICAL_INFERENCE_OR_VISUAL_ACCEPTANCE",
                            "WRITE_REQUIRES_FRESH_CAS_AND_SEPARATE_AUTHORIZATION"));
            if (McpDomainSupport.bytes(output) > 240 * 1024) throw new McpDomainSupport.Budget();
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            return envelope(output);
        } catch (RuntimeException failure) {
            String code = McpDomainSupport.errorCode(failure, "READ_FAILED");
            return envelope(
                    Map.of(
                            "ok",
                            false,
                            "error",
                            Map.of(
                                    "code",
                                    code,
                                    "message",
                                    "Warp plan rejected; rediscover identity, supported scope and snapshots. No write performed")));
        }
    }

    private static McpWarpHeadVolumePlan.Profile profile(Object raw) {
        if (!(raw instanceof Map<?, ?> values)
                || !values.keySet()
                        .equals(Set.of("centerX", "centerY", "radiusX", "radiusY", "depth", "cameraDistance")))
            throw new IllegalArgumentException();
        return new McpWarpHeadVolumePlan.Profile(
                McpDomainSupport.number(values.get("centerX")),
                McpDomainSupport.number(values.get("centerY")),
                McpDomainSupport.number(values.get("radiusX")),
                McpDomainSupport.number(values.get("radiusY")),
                McpDomainSupport.number(values.get("depth")),
                McpDomainSupport.number(values.get("cameraDistance")));
    }

    private static List<McpWarpHeadVolumePlan.Axis> volumeAxes(Object raw) {
        if (!(raw instanceof List<?> values) || values.isEmpty() || values.size() > 3)
            throw new IllegalArgumentException();
        var result = new ArrayList<McpWarpHeadVolumePlan.Axis>();
        for (var value : values) {
            if (!(value instanceof Map<?, ?> axis)
                    || !axis.keySet().equals(Set.of("parameterGuid", "component", "degreesPerParameterUnit")))
                throw new IllegalArgumentException();
            result.add(new McpWarpHeadVolumePlan.Axis(
                    McpDomainSupport.text(axis.get("parameterGuid"), 4096),
                    McpWarpHeadVolumePlan.Component.valueOf(McpDomainSupport.text(axis.get("component"), 4096)),
                    McpDomainSupport.number(axis.get("degreesPerParameterUnit"))));
        }
        return List.copyOf(result);
    }
}
