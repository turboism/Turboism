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
public final class McpMeshRigDomain {
    /** Constant or field for plan. */
    public static final String PLAN = "turboism.rig.mesh.plan";

    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@link McpMeshRigDomain} instance.
     *
     * @param snapshots snapshots
     * @param execution execution
     * @param context context
     */
    public McpMeshRigDomain(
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
                McpMeshRigSchemas.definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "landmark_mesh_plan",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Read-only landmark displacement field planning on a complete one to three axis stored ArtMesh grid; no anatomical or visual acceptance."))),
                execution,
                this::plan)));
    }

    private Map<String, Object> plan(Map<String, Object> args) {
        try {
            var required = Set.of("documentId", "modelId", "objectId", "snapshotId", "operationId", "axes", "policy");
            var allowed = new HashSet<>(required);
            allowed.add("cornerCorrections");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException();
            for (String field : List.of("documentId", "modelId", "objectId", "snapshotId", "operationId"))
                McpDomainSupport.text(args.get(field), 4096);
            if (!"REPLACE_POSITIONS_FROM_DEFAULT".equals(args.get("policy"))) throw new IllegalArgumentException();
            var initial = context.get();
            if (!args.get("documentId").equals(initial.binding().get("documentId"))
                    || !args.get("modelId").equals(initial.binding().get("modelId")))
                throw new McpDomainSupport.Stale();
            var snapshot = snapshots.get(
                    McpDomainSupport.text(args.get("snapshotId"), 4096), McpRequestRegistry.currentSessionId());
            if (!"art_mesh".equals(snapshot.kind())
                    || !(snapshot.nativeSnapshot() instanceof ArtMeshAuthoringSnapshot mesh))
                throw new UnsupportedOperationException();
            if (!snapshot.binding().equals(initial.binding())
                    || !snapshot.objectId().equals(args.get("objectId"))
                    || !mesh.artMeshId().value().equals(snapshot.objectId())
                    || !mesh.sourceGuid().equals(snapshot.sourceGuid())) throw new McpDomainSupport.Stale();
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            var corrections = McpRigSupport.corners(args.getOrDefault("cornerCorrections", List.of()), "vertexIndex");
            var edits = McpMeshRigPlan.edits(mesh, McpRigSupport.axes(args.get("axes"), "vertexIndex"), corrections);
            var request = McpRigSupport.writeRequest(args, "art_mesh", snapshot, edits);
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
                            "REPLACES_EXISTING_TARGET_POSITIONS",
                            "PAIR_TRIPLE_CORRECTIONS_REQUIRE_EXPLICIT_LANDMARKS",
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
                                    "ArtMesh plan rejected; rediscover identity, supported scope and snapshots. No write performed")));
        }
    }
}
