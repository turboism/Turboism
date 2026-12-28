package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringProjection;
import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpHead3dLibrary;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.McpGeometryTransforms;
import dev.turboism.plugin.mcp.geometry.McpHead3dMesh;
import dev.turboism.plugin.mcp.geometry.McpHead3dProjector;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/** Bounded ordinary stored-form transaction; results survive a lost response in this server session. */
public final class McpKeyformWriteDomain {
    /** Cross-package constant or field for write. */
    public static final String WRITE = "turboism.authoring.keyforms.write";

    static final String PREVIEW = "turboism.authoring.keyforms.preview";
    static final String RESULT = "turboism.authoring.keyforms.result";
    /** Cross-package constant or field for manage. */
    public static final String MANAGE = McpDomainConstants.KEYFORM_MANAGE_TOOL;

    static final int MAX_OPERATIONS = 256;
    static final int MAX_MANAGE_OPERATIONS = 256;
    static final int MAX_TARGETS = 32;
    private static final float COORD_EPSILON = 1e-4F;
    private static final double DEFAULT_VOLUME_RADIUS_MARGIN = 1.25;
    private static final double DEFAULT_VOLUME_DEPTH_RATIO = 0.55;
    private static final double DEFAULT_CAMERA_DISTANCE_RATIO = 4.5;
    private static final double MIN_RADIUS = 1e-4;
    private static final double HALF = 0.5;
    private static final double MIN_ANCHOR_BOTTOM = 0.0;
    private static final double MAX_ANCHOR_BOTTOM = 1.0;
    private static final double MIN_STRENGTH = 0.0;
    private static final double MAX_STRENGTH = 2.0;
    private static final double DEFAULT_STRENGTH = 1.0;
    private static final double AFFINE_DET_EPSILON = 1e-6;
    private static final double ANGLE_ZERO_EPSILON = 1e-6;
    private static final double ROTATION_DELTA_EPSILON = 1e-4;
    private static final int MAX_ANCESTOR_DEPTH = 64;
    private static final int MIN_WARP_GRID_DIVISIONS = 1;
    private static final int MAX_WARP_GRID_DIVISIONS = 64;
    private static final String PARAM_ANGLE_X = "ParamAngleX";
    private static final String PARAM_ANGLE_Y = "ParamAngleY";
    private static final String PARAM_ANGLE_Z = "ParamAngleZ";
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpAuthoringSnapshotStore snapshots;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final McpHead3dLibrary head3d;
    private final Map<OperationKey, Operation> operations = new HashMap<>();

    /**
     * Creates a new {@code McpKeyformWriteDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param snapshots the snapshots
     * @param context the context
     */
    public McpKeyformWriteDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpAuthoringSnapshotStore snapshots,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this(cubism, execution, snapshots, context, McpHead3dLibrary.presetsOnly());
    }

    /**
     * Creates a new {@code McpKeyformWriteDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param snapshots the snapshots
     * @param context the context
     * @param head3d the head3d
     */
    public McpKeyformWriteDomain(
            CubismFacade cubism,
            McpExecutionBridge execution,
            McpAuthoringSnapshotStore snapshots,
            Supplier<McpStoredAuthoringDomain.Context> context,
            McpHead3dLibrary head3d) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.snapshots = Objects.requireNonNull(snapshots);
        this.context = Objects.requireNonNull(context);
        this.head3d = Objects.requireNonNull(head3d);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpKeyformWriteSchemas.manageDefinition(),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.write",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "manage_keyforms_batch",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        true,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Batch create, adjust, transform, mirror, project, or delete keyforms in one Undo transaction or joined outer transaction."))),
                execution,
                this::manage)));
    }

    private Map<String, Object> preview(Map<String, Object> args) {
        try {
            requireWriteArgs(args);
            String id = identity(args.get("operationId"), 128), session = McpRequestRegistry.currentSessionId();
            requireUnusedOperation(session, id);
            var prepared = prepare(args, session);
            var targets = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < prepared.targets().size(); i++) {
                var target = prepared.targets().get(i);
                var row = new LinkedHashMap<>(prepared.summaries().get(i));
                row.put("snapshotId", target.snapshot().snapshotId());
                row.putAll(McpKeyformPreview.summary(target.plan()));
                targets.add(Collections.unmodifiableMap(row));
            }
            var output = Map.<String, Object>of(
                    "ok",
                    true,
                    "applied",
                    false,
                    "operationId",
                    id,
                    "requestHash",
                    McpDigests.canonicalJsonSha256Hex(args),
                    "state",
                    prepared.context().binding(),
                    "requestedForms",
                    prepared.forms(),
                    "budgetedPoints",
                    prepared.points(),
                    "targets",
                    List.copyOf(targets),
                    "writeAdmission",
                    "NOT_CHECKED",
                    "reservedByPreview",
                    false);
            if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > 240 * 1024)
                throw new IllegalArgumentException("Preview budget");
            verify(prepared.context(), prepared.targets(), false, !prepared.allowHistoryAdvance());
            requireUnusedOperation(session, id);
            return envelope(output);
        } catch (RuntimeException failure) {
            return envelope(Map.of(
                    "ok",
                    false,
                    "error",
                    failure instanceof AlreadyAdmitted ? "OPERATION_ID_ALREADY_ADMITTED" : classify(failure)));
        }
    }

    private void requireUnusedOperation(String session, String id) {
        synchronized (operations) {
            if (operations.containsKey(new OperationKey(session, id))) throw new AlreadyAdmitted();
        }
    }

    private Prepared prepare(Map<String, Object> args, String session) {
        var current = context.get();
        identity(current.binding().get("historyDocumentBinding"), 4096);
        identity(current.binding().get("historyManagerBinding"), 4096);
        if (!identity(args.get("documentId"), 4096).equals(current.binding().get("documentId"))
                || !identity(args.get("modelId"), 4096).equals(current.binding().get("modelId")))
            throw new McpDomainSupport.Stale();
        if (!(args.get("targets") instanceof List<?> rawTargets)
                || rawTargets.isEmpty()
                || rawTargets.size() > MAX_TARGETS) throw new IllegalArgumentException("Target budget");
        if (Json.stringify(args).getBytes(StandardCharsets.UTF_8).length > 768 * 1024)
            throw new IllegalArgumentException("Request byte budget");
        var plans = new ArrayList<Target>();
        var seen = new HashSet<String>();
        int edits = 0, points = 0;
        final boolean allowHistoryAdvance = Boolean.TRUE.equals(args.get("allowHistoryAdvance"));
        for (Object value : rawTargets) {
            var target = fields(value, "kind", "objectId", "snapshotId", "edits");
            String kind = identity(target.get("kind"), 32), objectId = identity(target.get("objectId"), 4096);
            // Warp and Rotation share the deformer ID namespace.
            String namespace =
                    switch (kind) {
                        case "art_mesh" -> "mesh:";
                        case "glue" -> "glue:";
                        case "part" -> "part:";
                        case "alias" -> "alias:";
                        default -> "deformer:";
                    };
            if (!seen.add(namespace + objectId)) throw new IllegalArgumentException("Duplicate object target");
            var snapshot = snapshots.get(identity(target.get("snapshotId"), 128), session);
            boolean bindingValid = allowHistoryAdvance
                    ? McpDomainSupport.sameScope(snapshot.binding(), current.binding())
                    : snapshot.binding().equals(current.binding());
            if (!snapshot.kind().equals(kind) || !snapshot.objectId().equals(objectId) || !bindingValid)
                throw new McpDomainSupport.Stale();
            identity(snapshot.sourceGuid(), 4096);
            var plan = McpKeyformWritePlan.prepare(snapshot.nativeSnapshot(), target.get("edits"));
            if (plan instanceof McpKeyformWritePlan.Mesh m) {
                edits += Math.max(
                        m.values().size(),
                        Math.max(m.edits().size(), m.drawOrders().size()));
                points += m.edits().stream().mapToInt(e -> e.positions().size()).sum();
            } else if (plan instanceof McpKeyformWritePlan.Warp w) {
                edits += Math.max(w.values().size(), w.edits().size());
                points += w.edits().stream()
                        .mapToInt(e -> e.controlPoints().size())
                        .sum();
            } else if (plan instanceof McpKeyformWritePlan.Rotation r)
                edits += Math.max(r.values().size(), r.edits().size());
            else if (plan instanceof McpKeyformWritePlan.Glue g)
                edits += g.values().size();
            else if (plan instanceof McpKeyformWritePlan.Part p)
                edits += p.values().size();
            else if (plan instanceof McpKeyformWritePlan.Alias a)
                edits += a.values().size();
            if (edits > McpKeyformWritePlan.MAX_EDITS || points > McpKeyformWritePlan.MAX_POINTS)
                throw new IllegalArgumentException("Aggregate write budget");
            plans.add(new Target(snapshot, plan));
        }
        verify(current, plans, false, !allowHistoryAdvance);
        var plannedSummaries = summaries(plans, false);
        if (Json.stringify(plannedSummaries).getBytes(StandardCharsets.UTF_8).length > 96 * 1024)
            throw new IllegalArgumentException("Result summary byte budget");
        return new Prepared(current, List.copyOf(plans), plannedSummaries, edits, points, allowHistoryAdvance);
    }

    /**
     * Releases every retained operation of a closed or expired session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        synchronized (operations) {
            operations.keySet().removeIf(key -> key.session().equals(session));
        }
    }

    private void verify(McpStoredAuthoringDomain.Context initial, List<Target> plans, boolean after, boolean history) {
        var now = context.get();
        if (history
                ? !initial.binding().equals(now.binding())
                : !McpDomainSupport.sameScope(initial.binding(), now.binding())) throw new McpDomainSupport.Stale();
        for (var target : plans) {
            var snapshot = target.snapshot();
            Object actual;
            Optional<String> parentPart, parentDeformer;
            if (target.plan() instanceof McpKeyformWritePlan.Mesh m) {
                var object = now.model().drawables().find(m.before().artMeshId());
                actual = object.authoringSnapshot();
                parentPart = object.parentPartId().map(v -> v.value());
                parentDeformer = object.parentDeformerId().map(v -> v.value());
            } else if (target.plan() instanceof McpKeyformWritePlan.Glue g) {
                var object = now.model().glues().find(g.before().glueId());
                actual = object.authoringSnapshot();
                parentPart = Optional.empty();
                parentDeformer = Optional.empty();
            } else if (target.plan() instanceof McpKeyformWritePlan.Part p) {
                var object = now.model().parts().find(p.before().partId());
                actual = object.authoringSnapshot();
                parentPart = object.parentId().map(PartId::value);
                parentDeformer = Optional.empty();
            } else if (target.plan() instanceof McpKeyformWritePlan.Alias a) {
                var object = now.model().aliases().find(a.before().aliasId());
                actual = object.authoringSnapshot();
                parentPart = object.parentPartId().map(PartId::value);
                parentDeformer = Optional.empty();
            } else {
                var object = now.model().deformers().find(new DeformerId(snapshot.objectId()));
                if (target.plan() instanceof McpKeyformWritePlan.Warp && object instanceof WarpDeformer warp)
                    actual = warp.authoringSnapshot();
                else if (target.plan() instanceof McpKeyformWritePlan.Rotation
                        && object instanceof RotationDeformer rotation) actual = rotation.authoringSnapshot();
                else throw new McpDomainSupport.Stale();
                parentPart = object.parentPartId().map(v -> v.value());
                parentDeformer = object.parentDeformerId().map(v -> v.value());
            }
            if (!Objects.equals(after ? target.plan().after() : target.plan().before(), actual))
                throw new McpDomainSupport.Stale();
            McpStoredSnapshotVerification.verifyParentSpace(
                    snapshot, parentPart.orElse(null), parentDeformer.orElse(null));
        }
        var end = context.get();
        if (!now.binding().equals(end.binding())) throw new McpDomainSupport.Stale();
        if (history
                ? !initial.binding().equals(end.binding())
                : !McpDomainSupport.sameScope(initial.binding(), end.binding())) throw new McpDomainSupport.Stale();
    }

    private static void apply(CubismModel model, McpKeyformWritePlan.Plan plan) {
        if (plan.before().equals(plan.after())) return;
        if (plan instanceof McpKeyformWritePlan.Mesh m) {
            var mesh = model.drawables().find(m.before().artMeshId());
            if (!m.values().isEmpty()) mesh.setOrdinaryKeyformValues(m.before(), m.values());
            else if (m.edits().isEmpty()) mesh.setOrdinaryKeyformDrawOrders(m.before(), m.drawOrders());
            else if (m.drawOrders().isEmpty()) mesh.setOrdinaryKeyformPositions(m.before(), m.edits());
            else mesh.setOrdinaryKeyforms(m.before(), m.edits(), m.drawOrders());
        } else if (plan instanceof McpKeyformWritePlan.Warp w) {
            var warp = (WarpDeformer) model.deformers().find(w.before().deformerId());
            if (!w.values().isEmpty()) warp.setOrdinaryKeyformValues(w.before(), w.values());
            else warp.setOrdinaryKeyformPositions(w.before(), w.edits());
        } else if (plan instanceof McpKeyformWritePlan.Rotation r) {
            var rotation = (RotationDeformer) model.deformers().find(r.before().deformerId());
            if (!r.values().isEmpty()) rotation.setOrdinaryKeyformValues(r.before(), r.values());
            else rotation.setOrdinaryKeyformForms(r.before(), r.edits());
        } else if (plan instanceof McpKeyformWritePlan.Glue g) {
            var glue = model.glues().find(g.before().glueId());
            glue.setOrdinaryKeyformValues(g.before(), g.values());
        } else if (plan instanceof McpKeyformWritePlan.Part p) {
            var part = model.parts().find(p.before().partId());
            part.setOrdinaryKeyformValues(p.before(), p.values());
        } else if (plan instanceof McpKeyformWritePlan.Alias a) {
            var alias = model.aliases().find(a.before().aliasId());
            alias.setOrdinaryKeyformValues(a.before(), a.values());
        }
    }

    private static List<Map<String, Object>> summaries(List<Target> targets, boolean verified) {
        return targets.stream()
                .map(t -> Map.<String, Object>of(
                        "kind",
                        t.snapshot().kind(),
                        "objectId",
                        t.snapshot().objectId(),
                        "sourceGuid",
                        t.snapshot().sourceGuid(),
                        "beforeHash",
                        snapshotHash(t.plan().before()),
                        "expectedAfterHash",
                        snapshotHash(t.plan().after()),
                        "readbackVerified",
                        verified))
                .toList();
    }

    private static String snapshotHash(Object value) {
        if (value instanceof ArtMeshAuthoringSnapshot m)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "art_mesh",
                    "objectId",
                    m.artMeshId().value(),
                    "sourceGuid",
                    m.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.mesh(m)));
        if (value instanceof WarpAuthoringSnapshot w)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "warp_deformer",
                    "objectId",
                    w.deformerId().value(),
                    "sourceGuid",
                    w.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.warp(w)));
        if (value instanceof RotationAuthoringSnapshot r)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "rotation_deformer",
                    "objectId",
                    r.deformerId().value(),
                    "sourceGuid",
                    r.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.rotation(r)));
        if (value instanceof ArtPathAuthoringSnapshot p)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "art_path",
                    "objectId",
                    p.artPathId().value(),
                    "sourceGuid",
                    p.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.artPath(p)));
        if (value instanceof GlueAuthoringSnapshot g)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "glue",
                    "objectId",
                    g.glueId().value(),
                    "sourceGuid",
                    g.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.glue(g)));
        if (value instanceof PartAuthoringSnapshot p)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "part",
                    "objectId",
                    p.partId().value(),
                    "sourceGuid",
                    p.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.part(p)));
        if (value instanceof AliasAuthoringSnapshot a)
            return McpDigests.canonicalJsonSha256Hex(Map.of(
                    "kind",
                    "alias",
                    "objectId",
                    a.aliasId().value(),
                    "sourceGuid",
                    a.sourceGuid(),
                    "rows",
                    McpAuthoringProjection.alias(a)));
        throw new IllegalArgumentException("Unsupported snapshot");
    }

    private static Map<String, Object> receipt(AuthoringTransactionReceipt value) {
        var result = new LinkedHashMap<String, Object>();
        result.put("transactionId", value.transactionId());
        result.put("label", value.label());
        result.put("historyEntryId", value.historyEntryId().orElse(null));
        result.put("historyBefore", history(value.historyBefore()));
        result.put("historyAfter", history(value.historyAfter()));
        return Collections.unmodifiableMap(result);
    }

    private static Map<String, Object> history(HistorySnapshot value) {
        return Map.of(
                "availability",
                value.availability().name(),
                "generation",
                value.generation(),
                "revision",
                value.revision(),
                "position",
                value.position(),
                "documentBindingId",
                value.documentBindingId(),
                "managerBindingId",
                value.managerBindingId());
    }

    private static Map<String, Object> output(
            String id,
            String outcome,
            String code,
            String message,
            String transactionOutcome,
            Map<String, Object> receipt,
            List<Map<String, Object>> targets) {
        var result = new LinkedHashMap<String, Object>();
        result.put(
                "ok",
                Set.of("APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING").contains(outcome));
        result.put("operationId", id);
        result.put("outcome", outcome);
        result.put("code", code);
        result.put("message", message);
        result.put("diagnosticId", null);
        result.put("transactionOutcome", transactionOutcome);
        result.put("receipt", receipt);
        result.put("targets", targets);
        return Collections.unmodifiableMap(result);
    }

    private static String classify(RuntimeException e) {
        return McpDomainSupport.errorCode(e, "PREFLIGHT_FAILED");
    }

    private static Map<String, Object> fields(Object raw, String... fields) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(fields)))
            throw new IllegalArgumentException("Closed request required");
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    private static String identity(Object raw, int max) {
        if (!(raw instanceof String value)
                || value.isBlank()
                || value.length() > max
                || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid identity");
        return value;
    }

    private Map<String, Object> manage(final Map<String, Object> args) {
        try {
            if (!(args.get("operations") instanceof List<?> rawOps)
                    || rawOps.isEmpty()
                    || rawOps.size() > MAX_MANAGE_OPERATIONS) {
                throw new IllegalArgumentException("operations must contain 1.." + MAX_MANAGE_OPERATIONS + " items");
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
            final var current = context.get();
            final CubismModel model = current.model();
            final var transactions = cubism.authoringTransactions();
            final int[] applied = new int[1];
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = McpTransactionDomain.executeOrJoin(
                    transactions, AuthoringTransactionOptions.of("MCP Manage Keyforms"), () -> {
                        try {
                            int index = 0;
                            while (index < ops.size()) {
                                final Map<String, Object> first = ops.get(index);
                                final String action = identity(first.get("action"), 32);
                                final String objectKind = identity(first.get("objectKind"), 32);
                                final String objectId = identity(first.get("objectId"), 4096);
                                if (isBatchableAdjust(action)) {
                                    int end = index + 1;
                                    while (end < ops.size()) {
                                        final Map<String, Object> next = ops.get(end);
                                        if (!action.equals(next.get("action"))
                                                || !objectKind.equals(next.get("objectKind"))
                                                || !objectId.equals(next.get("objectId"))) {
                                            break;
                                        }
                                        end++;
                                    }
                                    final List<Map<String, Object>> run = ops.subList(index, end);
                                    switch (action) {
                                        case "adjust_warp" -> executeWarpAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_mesh" -> executeMeshAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_art_path" ->
                                            executeArtPathAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_rotation" ->
                                            executeRotationAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_glue" -> executeGlueAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_part" -> executePartAdjustBatch(model, objectKind, objectId, run);
                                        case "adjust_alias" ->
                                            executeAliasAdjustBatch(model, objectKind, objectId, run);
                                        default ->
                                            throw new IllegalArgumentException("Unsupported manage action: " + action);
                                    }
                                    applied[0] += run.size();
                                    index = end;
                                } else {
                                    executeManageOperation(model, first);
                                    applied[0]++;
                                    index++;
                                }
                            }
                            return Boolean.TRUE;
                        } catch (RuntimeException failure) {
                            innerFailure[0] = failure;
                            throw failure;
                        }
                    });
            if (!tx.successful()) {
                final String code = innerFailure[0] != null
                        ? classify(innerFailure[0])
                        : tx.outcome().name();
                final String message = innerFailure[0] != null && innerFailure[0].getMessage() != null
                        ? innerFailure[0].getMessage()
                        : "Keyform manage transaction failed: " + tx.outcome().name();
                return envelope(Map.of("ok", false, "error", code, "message", message));
            }
            return envelope(Map.of("ok", true, "appliedCount", applied[0]));
        } catch (RuntimeException failure) {
            final String message =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return envelope(Map.of("ok", false, "error", classify(failure), "message", message));
        }
    }

    private static boolean isBatchableAdjust(final String action) {
        return "adjust_warp".equals(action)
                || "adjust_mesh".equals(action)
                || "adjust_art_path".equals(action)
                || "adjust_rotation".equals(action)
                || "adjust_glue".equals(action)
                || "adjust_part".equals(action)
                || "adjust_alias".equals(action);
    }

    /** Executes consecutive Warp adjustments on one deformer in a single SDK batch write. */
    private static void executeWarpAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_warp requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        final Map<String, List<Point2>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.controlPoints()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = formPoints.get(defaultGuid);
        final Map<String, WarpKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyScalar = false;

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveWarpCoordinates(snap, op.get("coordinates"));
            final WarpAuthoringSnapshot.Cell cell = findWarpCell(snap, coordMap);
            final List<Point2> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("Warp form not found: " + cell.formGuid());
            }
            final Optional<List<Point2>> nextPoints =
                    computeOptionalWarpPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPoints.isEmpty() && nextOpacity.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_warp requires controlPoints, transform, mirrorXFrom, controlPointOverrides, controlPointDeltas, opacity, multiplyColor, or screenColor");
            }
            nextPoints.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                anyScalar = true;
            }
            final WarpKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new WarpKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new WarpKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints.isPresent() ? nextPoints : prev.controlPoints(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            if (anyScalar) {
                warp.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
            } else {
                final List<WarpKeyformPositions> posBatch = valuesByGuid.values().stream()
                        .map(v -> new WarpKeyformPositions(
                                v.coordinates(), v.formGuid(), v.controlPoints().orElseThrow()))
                        .toList();
                warp.setOrdinaryKeyformPositions(snap, posBatch);
            }
        }
    }

    private static Optional<List<Point2>> computeOptionalWarpPoints(
            final WarpAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<Point2> defaultPoints,
            final List<Point2> currentPoints,
            final Map<String, List<Point2>> formPoints) {
        if (op.containsKey("controlPoints")) {
            final List<Point2> next = parsePointList(op.get("controlPoints"));
            if (next.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong control point count");
            }
            return Optional.of(next);
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveWarpCoordinates(snap, rawMirror.get("coordinates"));
            final WarpAuthoringSnapshot.Cell srcCell = findWarpCell(snap, srcCoords);
            final List<Point2> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source Warp form not found: " + srcCell.formGuid());
            }
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPoints != null ? defaultPoints : srcPoints);
            return Optional.of(McpGeometryTransforms.mirrorWarpX(srcPoints, snap.rows(), snap.columns(), axisX));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        List<Point2> working = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        if (op.containsKey("controlPointOverrides") || op.containsKey("controlPointDeltas")) {
            final List<Point2> base = modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : currentPoints;
            working = McpKeyformWritePlan.applyPartialPoints(
                    base, op.get("controlPointOverrides"), op.get("controlPointDeltas"));
            modified = true;
        }
        return modified ? Optional.of(working) : Optional.empty();
    }

    /** Executes consecutive ArtMesh adjustments on one drawable in a single SDK batch write. */
    private static void executeMeshAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"art_mesh".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_mesh requires objectKind=art_mesh");
        }
        final Drawable drawable = model.drawables().find(new ArtMeshId(objectId));
        final ArtMeshAuthoringSnapshot snap = drawable.authoringSnapshot();
        final Map<String, List<Point2>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.positions()));
        final String defaultGuid = defaultMeshFormGuid(snap);
        final List<Point2> defaultPoints = formPoints.get(defaultGuid);

        final Map<String, ArtMeshKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyValueOnly = false;
        Optional<Integer> defaultDrawOrder = Optional.empty();
        Optional<Float> defaultOpacity = Optional.empty();
        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveMeshCoordinates(snap, op.get("coordinates"));
            final ArtMeshAuthoringSnapshot.Cell cell = findMeshCell(snap, coordMap);
            final List<Point2> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("ArtMesh form not found: " + cell.formGuid());
            }
            Optional<List<Point2>> nextPos =
                    computeOptionalMeshPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Integer> nextOrder = op.containsKey("drawOrder")
                    ? Optional.of(((Number) op.get("drawOrder")).intValue())
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPos.isEmpty()
                    && nextOrder.isEmpty()
                    && nextOpacity.isEmpty()
                    && nextMultiply.isEmpty()
                    && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_mesh requires positions/deltas/overrides/transform/mirrorXFrom, drawOrder, opacity, multiplyColor, or screenColor");
            }
            if (cell.formGuid().equals(defaultGuid)) {
                if (nextPos.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                    throw new UnsupportedOperationException(
                            "Default keyform positions and colors cannot be edited via adjust_mesh; edit non-default keyforms");
                }
                if (nextOrder.isPresent()) defaultDrawOrder = nextOrder;
                if (nextOpacity.isPresent()) defaultOpacity = nextOpacity;
                continue;
            }
            nextPos.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) anyValueOnly = true;
            final ArtMeshKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtMeshKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPos,
                                nextOrder,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtMeshKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPos.isPresent() ? nextPos : prev.positions(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            final List<ArtMeshKeyformValues> allValues = List.copyOf(valuesByGuid.values());
            if (anyValueOnly) {
                drawable.setOrdinaryKeyformValues(snap, allValues);
            } else {
                final List<ArtMeshKeyformPositions> posBatch = new ArrayList<>();
                final List<ArtMeshKeyformDrawOrder> orderBatch = new ArrayList<>();
                for (ArtMeshKeyformValues v : allValues) {
                    v.positions()
                            .ifPresent(
                                    p -> posBatch.add(new ArtMeshKeyformPositions(v.coordinates(), v.formGuid(), p)));
                    v.drawOrder()
                            .ifPresent(
                                    o -> orderBatch.add(new ArtMeshKeyformDrawOrder(v.coordinates(), v.formGuid(), o)));
                }
                if (!posBatch.isEmpty() && !orderBatch.isEmpty()) {
                    drawable.setOrdinaryKeyforms(snap, posBatch, orderBatch);
                } else if (!posBatch.isEmpty()) {
                    drawable.setOrdinaryKeyformPositions(snap, posBatch);
                } else if (!orderBatch.isEmpty()) {
                    drawable.setOrdinaryKeyformDrawOrders(snap, orderBatch);
                }
            }
        }
        if (defaultDrawOrder.isPresent() || defaultOpacity.isPresent()) {
            applyDefaultMeshScalarProperties(model, drawable, snap, defaultDrawOrder, defaultOpacity);
        }
    }

    /** Applies opacity and draw-order writes to the default keyform while bound parameters rest at default. */
    private static void applyDefaultMeshScalarProperties(
            final CubismModel model,
            final Drawable drawable,
            final ArtMeshAuthoringSnapshot snap,
            final Optional<Integer> drawOrder,
            final Optional<Float> opacity) {
        final Map<Parameter, Float> displaced = new LinkedHashMap<>();
        for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
            final Parameter param = model.parameters().find(axis.parameterId());
            final float current = param.getValue();
            if (Math.abs(current - axis.defaultValue()) > COORD_EPSILON) {
                displaced.put(param, current);
                param.setValue(axis.defaultValue());
            }
        }
        try {
            opacity.ifPresent(drawable::setOpacity);
            drawOrder.ifPresent(drawable::setDrawOrder);
        } finally {
            for (Map.Entry<Parameter, Float> entry : displaced.entrySet()) {
                entry.getKey().setValue(entry.getValue());
            }
        }
    }

    private static Optional<List<Point2>> computeOptionalMeshPoints(
            final ArtMeshAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<Point2> defaultPoints,
            final List<Point2> currentPoints,
            final Map<String, List<Point2>> formPoints) {
        if (op.containsKey("positions")) {
            final List<Point2> pts = parsePointList(op.get("positions"));
            if (pts.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong vertex count");
            }
            return Optional.of(pts);
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveMeshCoordinates(snap, rawMirror.get("coordinates"));
            final ArtMeshAuthoringSnapshot.Cell srcCell = findMeshCell(snap, srcCoords);
            final List<Point2> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source ArtMesh form not found: " + srcCell.formGuid());
            }
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPoints != null ? defaultPoints : srcPoints);
            return Optional.of(McpGeometryTransforms.mirrorPointsX(srcPoints, axisX));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        List<Point2> working = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        if (op.containsKey("positionOverrides") || op.containsKey("positionDeltas")) {
            final List<Point2> base = modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : currentPoints;
            working =
                    McpKeyformWritePlan.applyPartialPoints(base, op.get("positionOverrides"), op.get("positionDeltas"));
            modified = true;
        }
        return modified ? Optional.of(working) : Optional.empty();
    }

    /** Executes consecutive ArtPath adjustments on one ArtPath in a single SDK batch write. */
    private static void executeArtPathAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"art_path".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_art_path requires objectKind=art_path");
        }
        final ArtPath artPath = model.artPaths().find(new ArtPathId(objectId));
        final ArtPathAuthoringSnapshot snap = artPath.authoringSnapshot();
        final Map<String, List<ArtPathPoint>> formPoints = new LinkedHashMap<>();
        snap.forms().forEach(f -> formPoints.put(f.formGuid(), f.controlPoints()));
        final String defaultGuid = defaultArtPathFormGuid(snap);
        final List<ArtPathPoint> defaultPoints = formPoints.get(defaultGuid);

        final Map<String, ArtPathKeyformValues> valuesByGuid = new LinkedHashMap<>();
        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveArtPathCoordinates(snap, op.get("coordinates"));
            final ArtPathAuthoringSnapshot.Cell cell = findArtPathCell(snap, coordMap);
            final List<ArtPathPoint> currentPoints = formPoints.get(cell.formGuid());
            if (currentPoints == null) {
                throw new NoSuchElementException("ArtPath form not found: " + cell.formGuid());
            }
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default ArtPath keyform cannot be edited via adjust_art_path; edit non-default keyforms");
            }
            final Optional<List<ArtPathPoint>> nextPoints =
                    computeOptionalArtPathPoints(snap, op, defaultPoints, currentPoints, formPoints);
            final Optional<Integer> nextOrder = op.containsKey("drawOrder")
                    ? Optional.of(((Number) op.get("drawOrder")).intValue())
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextPoints.isEmpty()
                    && nextOrder.isEmpty()
                    && nextOpacity.isEmpty()
                    && nextMultiply.isEmpty()
                    && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_art_path requires controlPoints/deltas/overrides/transform/mirrorXFrom, drawOrder, opacity, multiplyColor, or screenColor");
            }
            nextPoints.ifPresent(points -> formPoints.put(cell.formGuid(), points));
            final ArtPathKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtPathKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints,
                                nextOrder,
                                nextOpacity,
                                nextMultiply,
                                nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new ArtPathKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextPoints.isPresent() ? nextPoints : prev.controlPoints(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            artPath.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    private static Optional<List<ArtPathPoint>> computeOptionalArtPathPoints(
            final ArtPathAuthoringSnapshot snap,
            final Map<String, Object> op,
            final List<ArtPathPoint> defaultPoints,
            final List<ArtPathPoint> currentPoints,
            final Map<String, List<ArtPathPoint>> formPoints) {
        if (op.containsKey("controlPoints")) {
            return Optional.of(parseArtPathPointList(op.get("controlPoints"), currentPoints));
        }
        if (op.get("mirrorXFrom") instanceof Map<?, ?> rawMirror) {
            final Map<String, Float> srcCoords = resolveArtPathCoordinates(snap, rawMirror.get("coordinates"));
            final ArtPathAuthoringSnapshot.Cell srcCell = findArtPathCell(snap, srcCoords);
            final List<ArtPathPoint> srcPoints = formPoints.get(srcCell.formGuid());
            if (srcPoints == null) {
                throw new NoSuchElementException("Mirror source ArtPath form not found: " + srcCell.formGuid());
            }
            if (srcPoints.size() != currentPoints.size()) {
                throw new IllegalArgumentException("Wrong control point count");
            }
            final List<Point2> defaultPos =
                    defaultPoints != null ? extractPositions(defaultPoints) : extractPositions(srcPoints);
            final double axisX = rawMirror.get("axisX") instanceof Number n
                    ? n.doubleValue()
                    : McpGeometryTransforms.centerX(defaultPos);
            final List<Point2> mirrored = McpGeometryTransforms.mirrorPointsX(extractPositions(srcPoints), axisX);
            final var out = new ArrayList<ArtPathPoint>(currentPoints.size());
            for (int i = 0; i < currentPoints.size(); i++) {
                final ArtPathPoint src = srcPoints.get(i);
                final ArtPathPoint cur = currentPoints.get(i);
                out.add(new ArtPathPoint(
                        cur.pointId(), mirrored.get(i), src.width(), src.opacity(), src.color(), src.corner()));
            }
            return Optional.of(List.copyOf(out));
        }
        final boolean fromDefault = !Boolean.FALSE.equals(op.get("fromDefault"));
        final List<ArtPathPoint> basePoints = fromDefault && defaultPoints != null ? defaultPoints : currentPoints;
        List<Point2> working = extractPositions(basePoints);
        boolean modified = false;
        if (op.get("transform") instanceof Map<?, ?> rawTransform) {
            // Validated MCP transform JSON object always has String keys.
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) rawTransform;
            working = McpGeometryTransforms.apply(working, transform);
            modified = true;
        }
        final Object overrides =
                op.containsKey("controlPointOverrides") ? op.get("controlPointOverrides") : op.get("positionOverrides");
        final Object deltas =
                op.containsKey("controlPointDeltas") ? op.get("controlPointDeltas") : op.get("positionDeltas");
        if (overrides != null || deltas != null) {
            final List<Point2> base =
                    modified || Boolean.TRUE.equals(op.get("fromDefault")) ? working : extractPositions(currentPoints);
            working = McpKeyformWritePlan.applyPartialPoints(base, overrides, deltas);
            modified = true;
        }
        if (!modified) {
            return Optional.empty();
        }
        return Optional.of(replacePositions(basePoints, currentPoints, working));
    }

    private static List<Point2> extractPositions(final List<ArtPathPoint> points) {
        return points.stream().map(ArtPathPoint::position).toList();
    }

    private static List<ArtPathPoint> replacePositions(
            final List<ArtPathPoint> attributeSource, final List<ArtPathPoint> idSource, final List<Point2> positions) {
        if (attributeSource.size() != positions.size() || idSource.size() != positions.size()) {
            throw new IllegalArgumentException("Wrong control point count");
        }
        final var out = new ArrayList<ArtPathPoint>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            final ArtPathPoint attr = attributeSource.get(i);
            out.add(new ArtPathPoint(
                    idSource.get(i).pointId(),
                    positions.get(i),
                    attr.width(),
                    attr.opacity(),
                    attr.color(),
                    attr.corner()));
        }
        return List.copyOf(out);
    }

    private static List<ArtPathPoint> parseArtPathPointList(final Object raw, final List<ArtPathPoint> currentPoints) {
        if (!(raw instanceof List<?> list) || list.size() != currentPoints.size()) {
            throw new IllegalArgumentException("Wrong control point count");
        }
        final var out = new ArrayList<ArtPathPoint>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (!(item instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("Invalid ArtPath control point");
            }
            final ArtPathPoint existing = currentPoints.get(i);
            final Optional<String> pointId =
                    m.get("pointId") instanceof String s && !s.isBlank() ? Optional.of(s.trim()) : existing.pointId();
            final Point2 pos = new Point2(finiteFloat(m.get("x")), finiteFloat(m.get("y")));
            final float width = m.containsKey("width") ? finiteFloat(m.get("width")) : existing.width();
            final float opacity = m.containsKey("opacity") ? finiteFloat(m.get("opacity")) : existing.opacity();
            final Color color = m.containsKey("color") ? parseColor(m.get("color")) : existing.color();
            final boolean corner = m.containsKey("corner") ? parseBoolean(m.get("corner")) : existing.corner();
            out.add(new ArtPathPoint(pointId, pos, width, opacity, color, corner));
        }
        return List.copyOf(out);
    }

    private static Color parseColor(final Object raw) {
        if (!(raw instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("Invalid color");
        }
        return new Color(
                finiteFloat(m.get("r")), finiteFloat(m.get("g")), finiteFloat(m.get("b")), finiteFloat(m.get("a")));
    }

    private static boolean parseBoolean(final Object raw) {
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException("Expected boolean");
        }
        return b;
    }

    /** Executes consecutive Rotation adjustments on one deformer in a single SDK batch write. */
    private static void executeRotationAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"rotation_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_rotation requires objectKind=rotation_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof RotationDeformer rotation)) {
            throw new IllegalArgumentException("Deformer is not a RotationDeformer: " + objectId);
        }
        final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
        final Map<String, RotationDeformerForm> currentByGuid = new LinkedHashMap<>();
        snap.forms().forEach(f -> currentByGuid.put(f.formGuid(), f.value()));
        final Map<String, RotationKeyformValues> valuesByGuid = new LinkedHashMap<>();
        boolean anyScalar = false;

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveRotationCoordinates(snap, op.get("coordinates"));
            final RotationAuthoringSnapshot.Cell cell = findRotationCell(snap, coordMap);
            final RotationDeformerForm existingForm = currentByGuid.get(cell.formGuid());
            if (existingForm == null) {
                throw new NoSuchElementException("Rotation form not found: " + cell.formGuid());
            }
            final Optional<RotationDeformerForm> nextForm = op.containsKey("form")
                    ? Optional.of(McpKeyformWritePlan.applyPartialRotationForm(existingForm, op.get("form")))
                    : Optional.empty();
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextForm.isEmpty() && nextOpacity.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_rotation requires form, opacity, multiplyColor, or screenColor");
            }
            nextForm.ifPresent(updated -> currentByGuid.put(cell.formGuid(), updated));
            if (nextOpacity.isPresent() || nextMultiply.isPresent() || nextScreen.isPresent()) {
                anyScalar = true;
            }
            final RotationKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new RotationKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextForm, nextOpacity, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new RotationKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextForm.isPresent() ? nextForm : prev.value(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            if (anyScalar) {
                rotation.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
            } else {
                final List<RotationKeyformForm> formBatch = valuesByGuid.values().stream()
                        .map(v -> new RotationKeyformForm(
                                v.coordinates(), v.formGuid(), v.value().orElseThrow()))
                        .toList();
                rotation.setOrdinaryKeyformForms(snap, formBatch);
            }
        }
    }

    /** Executes consecutive Glue adjustments on one Glue in a single SDK batch write. */
    private static void executeGlueAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"glue".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_glue requires objectKind=glue");
        }
        final Glue glue = model.glues().find(new GlueId(objectId));
        final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
        final String defaultGuid = defaultGlueFormGuid(snap);
        final Map<String, GlueKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveGlueCoordinates(snap, op.get("coordinates"));
            final GlueAuthoringSnapshot.Cell cell = findGlueCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Glue keyform cannot be edited via adjust_glue; edit non-default keyforms");
            }
            if (!op.containsKey("intensity")) {
                throw new IllegalArgumentException("adjust_glue requires intensity");
            }
            final float nextIntensity = finiteFloat(op.get("intensity"));
            valuesByGuid.put(
                    cell.formGuid(),
                    new GlueKeyformValues(cell.coordinates(), cell.formGuid(), Optional.of(nextIntensity)));
        }
        if (!valuesByGuid.isEmpty()) {
            glue.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    private static String defaultGlueFormGuid(final GlueAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final GlueAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    private static Map<String, Float> resolveGlueCoordinates(final GlueAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final GlueAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static GlueAuthoringSnapshot.Cell findGlueCell(
            final GlueAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final GlueAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Glue keyform at coordinates: " + coords);
    }

    /** Executes consecutive Part adjustments on one Part in a single SDK batch write. */
    private static void executePartAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"part".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_part requires objectKind=part");
        }
        final Part part = model.parts().find(new PartId(objectId));
        final PartAuthoringSnapshot snap = part.authoringSnapshot();
        final String defaultGuid = defaultPartFormGuid(snap);
        final Map<String, PartKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolvePartCoordinates(snap, op.get("coordinates"));
            final PartAuthoringSnapshot.Cell cell = findPartCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Part keyform cannot be edited via adjust_part; edit non-default keyforms");
            }
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Integer> nextOrder =
                    op.containsKey("drawOrder") ? Optional.of(parseDrawOrder(op.get("drawOrder"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextOpacity.isEmpty() && nextOrder.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_part requires opacity, drawOrder, multiplyColor, or screenColor");
            }
            final PartKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new PartKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextOpacity, nextOrder, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new PartKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            part.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    private static String defaultPartFormGuid(final PartAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final PartAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final PartAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    private static Map<String, Float> resolvePartCoordinates(final PartAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final PartAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static PartAuthoringSnapshot.Cell findPartCell(
            final PartAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final PartAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final PartAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Part keyform at coordinates: " + coords);
    }

    /** Executes consecutive Alias adjustments on one Model Alias in a single SDK batch write. */
    private static void executeAliasAdjustBatch(
            final CubismModel model,
            final String objectKind,
            final String objectId,
            final List<Map<String, Object>> run) {
        if (!"alias".equals(objectKind)) {
            throw new IllegalArgumentException("adjust_alias requires objectKind=alias");
        }
        final Alias alias = model.aliases().find(new AliasId(objectId));
        final AliasAuthoringSnapshot snap = alias.authoringSnapshot();
        final String defaultGuid = defaultAliasFormGuid(snap);
        final Map<String, AliasKeyformValues> valuesByGuid = new LinkedHashMap<>();

        for (final Map<String, Object> op : run) {
            final Map<String, Float> coordMap = resolveAliasCoordinates(snap, op.get("coordinates"));
            final AliasAuthoringSnapshot.Cell cell = findAliasCell(snap, coordMap);
            if (cell.formGuid().equals(defaultGuid)) {
                throw new UnsupportedOperationException(
                        "Default Alias keyform cannot be edited via adjust_alias; edit non-default keyforms");
            }
            final Optional<Float> nextOpacity =
                    op.containsKey("opacity") ? Optional.of(finiteFloat(op.get("opacity"))) : Optional.empty();
            final Optional<Integer> nextOrder =
                    op.containsKey("drawOrder") ? Optional.of(parseDrawOrder(op.get("drawOrder"))) : Optional.empty();
            final Optional<Color> nextMultiply = op.containsKey("multiplyColor")
                    ? Optional.of(parseColor(op.get("multiplyColor")))
                    : Optional.empty();
            final Optional<Color> nextScreen =
                    op.containsKey("screenColor") ? Optional.of(parseColor(op.get("screenColor"))) : Optional.empty();
            if (nextOpacity.isEmpty() && nextOrder.isEmpty() && nextMultiply.isEmpty() && nextScreen.isEmpty()) {
                throw new IllegalArgumentException(
                        "adjust_alias requires opacity, drawOrder, multiplyColor, or screenColor");
            }
            final AliasKeyformValues prev = valuesByGuid.get(cell.formGuid());
            if (prev == null) {
                valuesByGuid.put(
                        cell.formGuid(),
                        new AliasKeyformValues(
                                cell.coordinates(), cell.formGuid(), nextOpacity, nextOrder, nextMultiply, nextScreen));
            } else {
                valuesByGuid.put(
                        cell.formGuid(),
                        new AliasKeyformValues(
                                cell.coordinates(),
                                cell.formGuid(),
                                nextOpacity.isPresent() ? nextOpacity : prev.opacity(),
                                nextOrder.isPresent() ? nextOrder : prev.drawOrder(),
                                nextMultiply.isPresent() ? nextMultiply : prev.multiplyColor(),
                                nextScreen.isPresent() ? nextScreen : prev.screenColor()));
            }
        }
        if (!valuesByGuid.isEmpty()) {
            alias.setOrdinaryKeyformValues(snap, List.copyOf(valuesByGuid.values()));
        }
    }

    private static String defaultAliasFormGuid(final AliasAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (final AliasAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != defaults.size()) continue;
            boolean match = true;
            for (final AliasAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float def = defaults.get(c.parameterGuid());
                if (def == null || Math.abs(c.value() - def) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell.formGuid();
        }
        return null;
    }

    private static Map<String, Float> resolveAliasCoordinates(final AliasAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (final AliasAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterId().value(), axis.parameterGuid());
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static AliasAuthoringSnapshot.Cell findAliasCell(
            final AliasAuthoringSnapshot snap, final Map<String, Float> coords) {
        for (final AliasAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().size() != coords.size()) continue;
            boolean match = true;
            for (final AliasAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                final Float target = coords.get(c.parameterGuid());
                if (target == null || Math.abs(c.value() - target) > COORD_EPSILON) {
                    match = false;
                    break;
                }
            }
            if (match) return cell;
        }
        throw new NoSuchElementException("No Alias keyform at coordinates: " + coords);
    }

    private static int parseDrawOrder(final Object raw) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("drawOrder must be an integer");
        }
        try {
            final int value = new java.math.BigDecimal(number.toString()).intValueExact();
            if (value < 0 || value > 1000) {
                throw new IllegalArgumentException("drawOrder outside 0..1000");
            }
            return value;
        } catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException("drawOrder must be an integer", failure);
        }
    }

    private void executeManageOperation(final CubismModel model, final Map<String, Object> op) {
        final String action = identity(op.get("action"), 32);
        final String objectKind = identity(op.get("objectKind"), 32);
        final String objectId = identity(op.get("objectId"), 4096);
        switch (action) {
            case "create_points" -> {
                final ParameterId paramId = new ParameterId(identity(op.get("parameterId"), 4096));
                final ParameterBindingTarget target = bindingTarget(objectKind, objectId);
                final List<Float> values = floatList(op.get("values"));
                final ParameterBindingOperations ops = model.parameterBindings(paramId);
                final List<ParameterBindingPoint> existing =
                        existingBindingPoints(model, objectKind, objectId, paramId);
                if (existing.isEmpty()) {
                    ops.bindValues(target, values);
                } else {
                    for (final float v : values) {
                        ops.createPoint(target, new ParameterBindingPoint(new ParameterBindingPointId("pt-" + v), v));
                    }
                }
            }
            case "move_point" -> {
                final ParameterId paramId = new ParameterId(identity(op.get("parameterId"), 4096));
                final ParameterBindingPointId pointId = new ParameterBindingPointId(identity(op.get("pointId"), 4096));
                final float value = finiteFloat(op.get("value"));
                model.parameterBindings(paramId).movePoint(bindingTarget(objectKind, objectId), pointId, value);
            }
            case "delete_points" -> {
                final ParameterId paramId = new ParameterId(identity(op.get("parameterId"), 4096));
                final ParameterBindingTarget target = bindingTarget(objectKind, objectId);
                final ParameterBindingOperations ops = model.parameterBindings(paramId);
                if (Boolean.TRUE.equals(op.get("unbind"))) {
                    ops.unbind(target);
                } else {
                    if (!(op.get("pointIds") instanceof List<?> rawIds) || rawIds.isEmpty()) {
                        throw new IllegalArgumentException("delete_points requires pointIds or unbind=true");
                    }
                    for (final Object rawId : rawIds) {
                        ops.deletePoint(target, new ParameterBindingPointId(identity(rawId, 4096)));
                    }
                }
            }
            case "subdivide_warp" -> executeSubdivideWarp(model, objectKind, objectId, op);
            case "project_head_volume" -> executeProjectHeadVolume(model, objectKind, objectId, op);
            case "project_head_3d" -> executeProjectHead3d(model, objectKind, objectId, op);
            default -> throw new IllegalArgumentException("Unsupported manage action: " + action);
        }
    }

    /**
     * Losslessly resamples a WarpDeformer to a target grid density while preserving all stored
     * ordinary keyforms, BlendShape morph targets, and child WARP_NORMALIZED coordinates.
     * @param model model
     * @param objectKind object kind
     * @param objectId object id
     * @param op op
     */
    public static void executeSubdivideWarp(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("subdivide_warp requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final int targetRows = requiredGridDimension(op.get("rows"), "rows");
        final int targetCols = requiredGridDimension(op.get("columns"), "columns");
        final Map<ParameterId, SavedParam> displaced = new LinkedHashMap<>();
        try {
            Parameters params = null;
            try {
                params = model.parameters();
            } catch (RuntimeException ignored) {
                // Allow minimal test fixtures without parameter collections.
            }
            if (params != null) {
                for (Parameter p : params.all()) {
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        displaced.put(p.id(), new SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            if (!displaced.isEmpty()) {
                model.update();
            }
            final WarpGrid currentGrid = warp.grid();
            final boolean targetQuad = op.get("quadTransform") instanceof Boolean b ? b : currentGrid.quadTransform();
            if (currentGrid.rows() == targetRows
                    && currentGrid.columns() == targetCols
                    && currentGrid.quadTransform() == targetQuad) {
                return;
            }
            final List<Point2> resampled = resampleWarpPoints(
                    currentGrid.controlPoints(), currentGrid.rows(), currentGrid.columns(), targetRows, targetCols);
            warp.replaceGrid(new WarpGrid(targetRows, targetCols, targetQuad, resampled));
        } finally {
            if (!displaced.isEmpty()) {
                for (SavedParam saved : displaced.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    private static int requiredGridDimension(final Object raw, final String field) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException("subdivide_warp requires integer " + field);
        }
        final double d = n.doubleValue();
        final int value = (int) Math.rint(d);
        if (!Double.isFinite(d)
                || Math.abs(d - value) > ANGLE_ZERO_EPSILON
                || value < MIN_WARP_GRID_DIVISIONS
                || value > MAX_WARP_GRID_DIVISIONS) {
            throw new IllegalArgumentException(field + " must be an integer in [" + MIN_WARP_GRID_DIVISIONS + ", "
                    + MAX_WARP_GRID_DIVISIONS + "]");
        }
        return value;
    }

    private static List<Point2> resampleWarpPoints(
            final List<Point2> oldPoints, final int oldRows, final int oldCols, final int newRows, final int newCols) {
        final List<Point2> out = new ArrayList<>((newRows + 1) * (newCols + 1));
        for (int r = 0; r <= newRows; r++) {
            final double v = (double) r / newRows;
            for (int c = 0; c <= newCols; c++) {
                final double u = (double) c / newCols;
                final double[] p = evaluateWarpBilinear(oldPoints, oldRows, oldCols, u, v);
                out.add(new Point2((float) p[0], (float) p[1]));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Projects all non-default head-axis keyforms of one Warp or Rotation deformer using an aligned
     * 3D anime head reference mesh and anatomical depth layer.
     */
    private void executeProjectHead3d(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        final String layer = McpHead3dProjector.validateLayer(op.get("layer") instanceof String s ? s : null);
        final double strength = op.containsKey("strength") && op.get("strength") != null
                ? finiteDouble(op.get("strength"))
                : DEFAULT_STRENGTH;
        if (strength < MIN_STRENGTH || strength > MAX_STRENGTH) {
            throw new IllegalArgumentException("strength must be in [" + MIN_STRENGTH + ", " + MAX_STRENGTH + "]");
        }
        switch (objectKind) {
            case "warp_deformer" -> executeProjectHead3dWarp(model, objectId, op, layer, strength);
            case "rotation_deformer" -> executeProjectHead3dRotation(model, objectId, op, strength);
            default ->
                throw new IllegalArgumentException(
                        "project_head_3d requires objectKind=warp_deformer or rotation_deformer");
        }
    }

    private void executeProjectHead3dWarp(
            final CubismModel model,
            final String objectId,
            final Map<String, Object> op,
            final String layer,
            final double strength) {
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        final Map<?, ?> rawHeadRef = op.get("headReference") instanceof Map<?, ?> m ? m : null;
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid =
                resolveHead3dWarpAxes(snap, op.get("axes"), rawHeadRef);
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();

        if (strength == 0.0) {
            final Map<String, WarpKeyformPositions> resetEdits = new LinkedHashMap<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                if (extractWarpPoseAngles(cell, axisByGuid, defaults) == null) continue;
                resetEdits.put(
                        cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), defaultPoints));
            }
            if (!resetEdits.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, List.copyOf(resetEdits.values()));
            }
            return;
        }

        if (rawHeadRef == null) {
            throw new IllegalArgumentException("project_head_3d requires headReference when strength > 0");
        }
        final McpHead3dMesh mesh = head3d.resolve(McpRequestRegistry.currentSessionId(), rawHeadRef);
        final McpHead3dProjector.Landmarks landmarks = McpHead3dProjector.Landmarks.parse(rawHeadRef.get("landmarks"));
        final McpHead3dProjector projector = new McpHead3dProjector(mesh, landmarks);

        final Set<ParameterId> axisParamIds = new LinkedHashSet<>();
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            if (axisByGuid.containsKey(axis.parameterGuid())) {
                axisParamIds.add(axis.parameterId());
            }
        }
        final AncestorKinematics ancestors = discoverActiveAncestors(model, warp, axisParamIds);
        if (ancestors.hasActiveAncestorWarp()) {
            executeProjectHead3dWarpWithAncestors(
                    model,
                    warp,
                    snap,
                    axisByGuid,
                    defaults,
                    defaultGuid,
                    defaultPoints,
                    projector,
                    landmarks,
                    layer,
                    strength,
                    ancestors.activeAncestorRotations());
            return;
        }

        final CanvasToStoredMapping mapping = evaluateCanvasToStoredMapping(model, warp, defaultPoints);
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final List<Point2> projectedCanvas = projector.projectCanvasPoints(
                    mapping.canvasRest(), layer, angles[0], angles[1], angles[2], strength);
            final List<Point2> nextPoints = mapping.applyCanvasTargets(defaultPoints, projectedCanvas);
            editsByGuid.put(cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    private record SavedParam(Parameter parameter, float originalValue) {}

    /**
     * Probes live ancestor WarpDeformer displacements at each pose cell and writes only the residual
     * delta so nested deformer trees never double- or triple-transform facial features.
     */
    private static void executeProjectHead3dWarpWithAncestors(
            final CubismModel model,
            final WarpDeformer warp,
            final WarpAuthoringSnapshot initialSnap,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults,
            final String defaultGuid,
            final List<Point2> defaultPoints,
            final McpHead3dProjector projector,
            final McpHead3dProjector.Landmarks landmarks,
            final String layer,
            final double strength,
            final List<RotationDeformer> activeAncestorRotations) {
        final Map<ParameterId, SavedParam> originalParams = new LinkedHashMap<>();
        final Map<String, Parameter> paramByGuid = new LinkedHashMap<>();
        try {
            final Parameters params = model.parameters();
            final Map<ParameterId, Parameter> byId = new LinkedHashMap<>();
            if (params != null) {
                for (Parameter p : params.all()) {
                    byId.put(p.id(), p);
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        originalParams.put(p.id(), new SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            for (WarpAuthoringSnapshot.Axis axis : initialSnap.axes()) {
                final Parameter p = byId.get(axis.parameterId());
                if (p != null) {
                    paramByGuid.put(axis.parameterGuid(), p);
                    originalParams.putIfAbsent(p.id(), new SavedParam(p, p.getValue()));
                }
            }
            if (!originalParams.isEmpty()) {
                model.update();
            }

            final WarpEvaluationSnapshot restEval = warp.evaluationSnapshot();
            final List<Point2> canvasRest = restEval.canvasControlPoints();
            if (canvasRest.size() != defaultPoints.size()) {
                applyDirectWarpProjection(
                        warp,
                        initialSnap,
                        axisByGuid,
                        defaults,
                        defaultGuid,
                        defaultPoints,
                        CanvasToStoredMapping.identity(defaultPoints),
                        projector,
                        layer,
                        strength);
                return;
            }

            final List<RotationRestState> rotationStates = new ArrayList<>(activeAncestorRotations.size());
            for (RotationDeformer rot : activeAncestorRotations) {
                rotationStates.add(captureRotationRestState(model, rot, landmarks));
            }

            // Clear this child's non-default cells temporarily so evaluationSnapshot measures pure ancestor motion.
            WarpAuthoringSnapshot snap = initialSnap;
            final Map<String, List<Point2>> currentForms = new HashMap<>();
            for (WarpAuthoringSnapshot.Form f : snap.forms()) {
                currentForms.put(f.formGuid(), f.controlPoints());
            }
            final List<WarpKeyformPositions> zeroEdits = new ArrayList<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                if (extractWarpPoseAngles(cell, axisByGuid, defaults) == null) continue;
                if (!defaultPoints.equals(currentForms.get(cell.formGuid()))) {
                    zeroEdits.add(new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), defaultPoints));
                }
            }
            if (!zeroEdits.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, zeroEdits);
                snap = warp.authoringSnapshot();
            }

            final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
            for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                if (cell.formGuid().equals(defaultGuid)) continue;
                final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
                if (angles == null) continue;

                for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                    final Parameter p = paramByGuid.get(coord.parameterGuid());
                    if (p != null) {
                        p.setValue(coord.value());
                    }
                }
                model.update();

                final List<Point2> parentCanvas = warp.evaluationSnapshot().canvasControlPoints();
                List<Point2> targetCanvas =
                        projector.projectCanvasPoints(canvasRest, layer, angles[0], angles[1], angles[2], strength);
                // Preserve ancestor RotationDeformer cross-axis corner tilt so child layers tilt with the head.
                for (RotationRestState rotState : rotationStates) {
                    targetCanvas = applyRigidRotationDelta(
                            targetCanvas, rotState, rotState.rotation().form());
                }
                final List<Point2> nextPoints = parentCanvas.size() == defaultPoints.size()
                        ? mapCanvasTargetsWithGridJacobian(
                                parentCanvas, defaultPoints, targetCanvas, snap.rows(), snap.columns())
                        : CanvasToStoredMapping.fit(canvasRest, defaultPoints)
                                .applyCanvasTargets(defaultPoints, targetCanvas);
                editsByGuid.put(
                        cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
            }
            if (!editsByGuid.isEmpty()) {
                warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
            }
        } catch (RuntimeException evaluationUnavailable) {
            if (evaluationUnavailable instanceof IllegalArgumentException
                    || evaluationUnavailable instanceof NoSuchElementException) {
                throw evaluationUnavailable;
            }
            applyDirectWarpProjection(
                    warp,
                    initialSnap,
                    axisByGuid,
                    defaults,
                    defaultGuid,
                    defaultPoints,
                    CanvasToStoredMapping.identity(defaultPoints),
                    projector,
                    layer,
                    strength);
        } finally {
            if (!originalParams.isEmpty()) {
                for (SavedParam saved : originalParams.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    private static void applyDirectWarpProjection(
            final WarpDeformer warp,
            final WarpAuthoringSnapshot snap,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults,
            final String defaultGuid,
            final List<Point2> defaultPoints,
            final CanvasToStoredMapping mapping,
            final McpHead3dProjector projector,
            final String layer,
            final double strength) {
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractWarpPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final List<Point2> projectedCanvas = projector.projectCanvasPoints(
                    mapping.canvasRest(), layer, angles[0], angles[1], angles[2], strength);
            final List<Point2> nextPoints = mapping.applyCanvasTargets(defaultPoints, projectedCanvas);
            editsByGuid.put(cell.formGuid(), new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), nextPoints));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    private record AncestorKinematics(boolean hasActiveAncestorWarp, List<RotationDeformer> activeAncestorRotations) {}

    private record RotationRestState(
            RotationDeformer rotation,
            RotationDeformerForm restForm,
            double pivotX,
            double pivotY,
            double parentScale,
            double parentAngleDeg) {}

    private static AncestorKinematics discoverActiveAncestors(
            final CubismModel model, final WarpDeformer warp, final Set<ParameterId> axisParamIds) {
        boolean hasActiveWarp = false;
        final List<RotationDeformer> activeRotations = new ArrayList<>();
        final Set<DeformerId> visited = new HashSet<>();
        Deformer cursor = warp;
        for (int depth = 0; depth < MAX_ANCESTOR_DEPTH; depth++) {
            final Optional<DeformerId> parentIdOpt;
            try {
                parentIdOpt = cursor.parentDeformerId();
            } catch (RuntimeException unavailable) {
                break;
            }
            if (parentIdOpt.isEmpty() || !visited.add(parentIdOpt.get())) {
                break;
            }
            final Deformer parent;
            try {
                parent = model.deformers().find(parentIdOpt.get());
            } catch (RuntimeException missing) {
                break;
            }
            boolean sharesAxis = false;
            try {
                for (ParameterId pid : parent.parameterIds()) {
                    if (axisParamIds.contains(pid)) {
                        sharesAxis = true;
                        break;
                    }
                }
            } catch (RuntimeException unavailable) {
                sharesAxis = false;
            }
            if (sharesAxis) {
                if (parent instanceof WarpDeformer) {
                    hasActiveWarp = true;
                } else if (parent instanceof RotationDeformer rot) {
                    activeRotations.add(rot);
                }
            }
            cursor = parent;
        }
        return new AncestorKinematics(hasActiveWarp, List.copyOf(activeRotations));
    }

    /** Resolves an ancestor RotationDeformer's rest canvas pivot by walking top-down from its owning Warp or root. */
    private static RotationRestState captureRotationRestState(
            final CubismModel model, final RotationDeformer target, final McpHead3dProjector.Landmarks landmarks) {
        final RotationDeformerForm restForm = target.form();
        final List<RotationDeformer> chain = new ArrayList<>();
        chain.add(target);
        WarpDeformer owningWarp = null;
        final Set<DeformerId> visited = new HashSet<>();
        Deformer cursor = target;
        for (int depth = 0; depth < MAX_ANCESTOR_DEPTH; depth++) {
            final Optional<DeformerId> parentIdOpt;
            try {
                parentIdOpt = cursor.parentDeformerId();
            } catch (RuntimeException unavailable) {
                break;
            }
            if (parentIdOpt.isEmpty() || !visited.add(parentIdOpt.get())) {
                break;
            }
            final Deformer parent = model.deformers().find(parentIdOpt.get());
            if (parent instanceof RotationDeformer parentRot) {
                chain.add(parentRot);
                cursor = parentRot;
            } else if (parent instanceof WarpDeformer parentWarp) {
                owningWarp = parentWarp;
                break;
            } else {
                break;
            }
        }
        Collections.reverse(chain);

        double pivotX = landmarks.centerX();
        double pivotY = landmarks.neckBaseY();
        double parentScale = 1.0;
        double parentAngleDeg = 0.0;
        try {
            final RotationDeformer top = chain.get(0);
            final RotationDeformerForm topForm = top.form();
            if (owningWarp != null) {
                final WarpEvaluationSnapshot warpEval = owningWarp.evaluationSnapshot();
                final double[] p = evaluateWarpBilinear(
                        warpEval.canvasControlPoints(),
                        warpEval.rows(),
                        warpEval.columns(),
                        topForm.originX(),
                        topForm.originY());
                pivotX = p[0];
                pivotY = p[1];
            } else {
                pivotX = topForm.originX();
                pivotY = topForm.originY();
            }
            double accAngleDeg = top.baseAngle() + topForm.angle();
            double accScale = topForm.scale();
            for (int i = 1; i < chain.size(); i++) {
                final RotationDeformer cur = chain.get(i);
                final RotationDeformerForm curForm = cur.form();
                parentScale = accScale;
                parentAngleDeg = accAngleDeg;
                final double rad = Math.toRadians(accAngleDeg);
                final double ox = curForm.originX() * accScale;
                final double oy = curForm.originY() * accScale;
                pivotX += ox * Math.cos(rad) - oy * Math.sin(rad);
                pivotY += ox * Math.sin(rad) + oy * Math.cos(rad);
                accAngleDeg += cur.baseAngle() + curForm.angle();
                accScale *= curForm.scale();
            }
        } catch (RuntimeException fallbackToLandmarks) {
            pivotX = landmarks.centerX();
            pivotY = landmarks.neckBaseY();
            parentScale = 1.0;
            parentAngleDeg = 0.0;
        }
        return new RotationRestState(target, restForm, pivotX, pivotY, parentScale, parentAngleDeg);
    }

    private static List<Point2> applyRigidRotationDelta(
            final List<Point2> points, final RotationRestState rest, final RotationDeformerForm pose) {
        final double dAngleDeg = pose.angle() - rest.restForm().angle();
        final double rawDox = (pose.originX() - rest.restForm().originX()) * rest.parentScale();
        final double rawDoy = (pose.originY() - rest.restForm().originY()) * rest.parentScale();
        if (Math.abs(dAngleDeg) <= ROTATION_DELTA_EPSILON
                && Math.abs(rawDox) <= ROTATION_DELTA_EPSILON
                && Math.abs(rawDoy) <= ROTATION_DELTA_EPSILON) {
            return points;
        }
        final double parentRad = Math.toRadians(rest.parentAngleDeg());
        final double dOx = rawDox * Math.cos(parentRad) - rawDoy * Math.sin(parentRad);
        final double dOy = rawDox * Math.sin(parentRad) + rawDoy * Math.cos(parentRad);
        final double rad = Math.toRadians(dAngleDeg);
        final double cosA = Math.cos(rad);
        final double sinA = Math.sin(rad);
        final List<Point2> out = new ArrayList<>(points.size());
        for (Point2 p : points) {
            final double dx = p.x() - rest.pivotX();
            final double dy = p.y() - rest.pivotY();
            final float nx = (float) (rest.pivotX() + dx * cosA - dy * sinA + dOx);
            final float ny = (float) (rest.pivotY() + dx * sinA + dy * cosA + dOy);
            out.add(new Point2(nx, ny));
        }
        return List.copyOf(out);
    }

    private static double[] evaluateWarpBilinear(
            final List<Point2> grid, final int rows, final int cols, final double u, final double v) {
        final double cu = Math.max(0.0, Math.min(1.0, u)) * cols;
        final double cv = Math.max(0.0, Math.min(1.0, v)) * rows;
        final int c0 = Math.min(cols - 1, Math.max(0, (int) Math.floor(cu)));
        final int r0 = Math.min(rows - 1, Math.max(0, (int) Math.floor(cv)));
        final double tu = cu - c0;
        final double tv = cv - r0;
        final int cols1 = cols + 1;
        final Point2 p00 = grid.get(r0 * cols1 + c0);
        final Point2 p10 = grid.get(r0 * cols1 + c0 + 1);
        final Point2 p01 = grid.get((r0 + 1) * cols1 + c0);
        final Point2 p11 = grid.get((r0 + 1) * cols1 + c0 + 1);
        final double x0 = p00.x() * (1.0 - tu) + p10.x() * tu;
        final double y0 = p00.y() * (1.0 - tu) + p10.y() * tu;
        final double x1 = p01.x() * (1.0 - tu) + p11.x() * tu;
        final double y1 = p01.y() * (1.0 - tu) + p11.y() * tu;
        return new double[] {x0 * (1.0 - tv) + x1 * tv, y0 * (1.0 - tv) + y1 * tv};
    }

    /**
     * Maps per-point canvas residuals into stored coordinates using local finite-difference inverse
     * Jacobians on the warped parent grid, falling back to a global affine inverse where degenerate.
     */
    private static List<Point2> mapCanvasTargetsWithGridJacobian(
            final List<Point2> parentCanvas,
            final List<Point2> storedRest,
            final List<Point2> canvasTargets,
            final int rows,
            final int cols) {
        final CanvasToStoredMapping globalFallback = CanvasToStoredMapping.fit(parentCanvas, storedRest);
        final int cols1 = cols + 1;
        final int expected = (rows + 1) * cols1;
        if (parentCanvas.size() != expected || storedRest.size() != expected || canvasTargets.size() != expected) {
            return globalFallback.applyCanvasTargets(storedRest, canvasTargets);
        }
        final List<Point2> out = new ArrayList<>(expected);
        for (int r = 0; r <= rows; r++) {
            final int rPrev = Math.max(0, r - 1);
            final int rNext = Math.min(rows, r + 1);
            for (int c = 0; c <= cols; c++) {
                final int cPrev = Math.max(0, c - 1);
                final int cNext = Math.min(cols, c + 1);
                final int idx = r * cols1 + c;
                final double dcx =
                        canvasTargets.get(idx).x() - parentCanvas.get(idx).x();
                final double dcy =
                        canvasTargets.get(idx).y() - parentCanvas.get(idx).y();

                final int iL = r * cols1 + cPrev;
                final int iR = r * cols1 + cNext;
                final int iT = rPrev * cols1 + c;
                final int iB = rNext * cols1 + c;

                final double dpxU =
                        parentCanvas.get(iR).x() - parentCanvas.get(iL).x();
                final double dpyU =
                        parentCanvas.get(iR).y() - parentCanvas.get(iL).y();
                final double dpxV =
                        parentCanvas.get(iB).x() - parentCanvas.get(iT).x();
                final double dpyV =
                        parentCanvas.get(iB).y() - parentCanvas.get(iT).y();
                final double det = dpxU * dpyV - dpxV * dpyU;

                final double a, b, cCoeff, d;
                if (Double.isFinite(det) && Math.abs(det) >= AFFINE_DET_EPSILON) {
                    final double dsxU =
                            storedRest.get(iR).x() - storedRest.get(iL).x();
                    final double dsyU =
                            storedRest.get(iR).y() - storedRest.get(iL).y();
                    final double dsxV =
                            storedRest.get(iB).x() - storedRest.get(iT).x();
                    final double dsyV =
                            storedRest.get(iB).y() - storedRest.get(iT).y();
                    a = (dsxU * dpyV - dsxV * dpyU) / det;
                    b = (-dsxU * dpxV + dsxV * dpxU) / det;
                    cCoeff = (dsyU * dpyV - dsyV * dpyU) / det;
                    d = (-dsyU * dpxV + dsyV * dpxU) / det;
                } else {
                    a = globalFallback.a();
                    b = globalFallback.b();
                    cCoeff = globalFallback.c();
                    d = globalFallback.d();
                }
                final float sx = (float) (storedRest.get(idx).x() + a * dcx + b * dcy);
                final float sy = (float) (storedRest.get(idx).y() + cCoeff * dcx + d * dcy);
                out.add(new Point2(sx, sy));
            }
        }
        return List.copyOf(out);
    }

    private void executeProjectHead3dRotation(
            final CubismModel model, final String objectId, final Map<String, Object> op, final double strength) {
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof RotationDeformer rotation)) {
            throw new IllegalArgumentException("Deformer is not a RotationDeformer: " + objectId);
        }
        final RotationAuthoringSnapshot snap = rotation.authoringSnapshot();
        final Map<?, ?> rawHeadRef = op.get("headReference") instanceof Map<?, ?> m ? m : null;
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid =
                resolveHead3dRotationAxes(snap, op.get("axes"), rawHeadRef);
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultRotationFormGuid(snap);
        final RotationDeformerForm defaultForm = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Rotation form not found"))
                .value();

        final Map<String, RotationKeyformForm> editsByGuid = new LinkedHashMap<>();
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            final double[] angles = extractRotationPoseAngles(cell, axisByGuid, defaults);
            if (angles == null) continue;
            final RotationDeformerForm updated;
            if (strength == 0.0) {
                updated = defaultForm;
            } else {
                final float deltaAngle =
                        McpHead3dProjector.rotationAngleForPose(angles[0], angles[1], angles[2], strength);
                updated = new RotationDeformerForm(
                        defaultForm.angle() + deltaAngle,
                        defaultForm.originX(),
                        defaultForm.originY(),
                        defaultForm.scale(),
                        defaultForm.reflectedX(),
                        defaultForm.reflectedY());
            }
            editsByGuid.put(cell.formGuid(), new RotationKeyformForm(cell.coordinates(), cell.formGuid(), updated));
        }
        if (!editsByGuid.isEmpty()) {
            rotation.setOrdinaryKeyformForms(snap, List.copyOf(editsByGuid.values()));
        }
    }

    private static Map<String, McpWarpHeadVolumePlan.Axis> resolveHead3dWarpAxes(
            final WarpAuthoringSnapshot snap, final Object rawAxesObj, final Map<?, ?> rawHeadRef) {
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        if (rawAxesObj instanceof List<?> rawAxes && !rawAxes.isEmpty()) {
            for (Object item : rawAxes) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
                final String guid = resolveWarpAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
                final McpWarpHeadVolumePlan.Component comp =
                        McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
                final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
                if (axisByGuid.putIfAbsent(guid, new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit)) != null) {
                    throw new IllegalArgumentException("Duplicate axis in project_head_3d: " + guid);
                }
            }
            return axisByGuid;
        }
        final double yawDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_YAW_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "yawDeg", McpHead3dProjector.DEFAULT_YAW_DEG);
        final double pitchDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_PITCH_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "pitchDeg", McpHead3dProjector.DEFAULT_PITCH_DEG);
        final double rollDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_ROLL_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "rollDeg", McpHead3dProjector.DEFAULT_ROLL_DEG);
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            final String id = axis.parameterId().value();
            final double span = Math.max(
                    1.0,
                    Math.max(
                            Math.abs(axis.maximum() - axis.defaultValue()),
                            Math.abs(axis.defaultValue() - axis.minimum())));
            if (PARAM_ANGLE_X.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.YAW, yawDeg / span));
            } else if (PARAM_ANGLE_Y.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.PITCH, pitchDeg / span));
            } else if (PARAM_ANGLE_Z.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.ROLL, rollDeg / span));
            }
        }
        if (axisByGuid.isEmpty()) {
            throw new IllegalArgumentException(
                    "project_head_3d requires axes or bound ParamAngleX/ParamAngleY/ParamAngleZ on target deformer");
        }
        return axisByGuid;
    }

    private static Map<String, McpWarpHeadVolumePlan.Axis> resolveHead3dRotationAxes(
            final RotationAuthoringSnapshot snap, final Object rawAxesObj, final Map<?, ?> rawHeadRef) {
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        if (rawAxesObj instanceof List<?> rawAxes && !rawAxes.isEmpty()) {
            for (Object item : rawAxes) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
                final String guid = resolveRotationAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
                final McpWarpHeadVolumePlan.Component comp =
                        McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
                final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
                if (axisByGuid.putIfAbsent(guid, new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit)) != null) {
                    throw new IllegalArgumentException("Duplicate axis in project_head_3d: " + guid);
                }
            }
            return axisByGuid;
        }
        final double yawDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_YAW_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "yawDeg", McpHead3dProjector.DEFAULT_YAW_DEG);
        final double pitchDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_PITCH_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "pitchDeg", McpHead3dProjector.DEFAULT_PITCH_DEG);
        final double rollDeg = rawHeadRef == null
                ? McpHead3dProjector.DEFAULT_ROLL_DEG
                : McpToolArgParsers.optionalDouble(rawHeadRef, "rollDeg", McpHead3dProjector.DEFAULT_ROLL_DEG);
        for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            final String id = axis.parameterId().value();
            final double span = Math.max(
                    1.0,
                    Math.max(
                            Math.abs(axis.maximum() - axis.defaultValue()),
                            Math.abs(axis.defaultValue() - axis.minimum())));
            if (PARAM_ANGLE_X.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.YAW, yawDeg / span));
            } else if (PARAM_ANGLE_Y.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.PITCH, pitchDeg / span));
            } else if (PARAM_ANGLE_Z.equals(id)) {
                axisByGuid.put(
                        axis.parameterGuid(),
                        new McpWarpHeadVolumePlan.Axis(
                                axis.parameterGuid(), McpWarpHeadVolumePlan.Component.ROLL, rollDeg / span));
            }
        }
        if (axisByGuid.isEmpty()) {
            throw new IllegalArgumentException(
                    "project_head_3d requires axes or bound ParamAngleX/ParamAngleY/ParamAngleZ on RotationDeformer");
        }
        return axisByGuid;
    }

    private static double[] extractWarpPoseAngles(
            final WarpAuthoringSnapshot.Cell cell,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults) {
        double yaw = 0.0;
        double pitch = 0.0;
        double roll = 0.0;
        for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
            final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
            if (mapped == null) {
                if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                    return null;
                }
                continue;
            }
            final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
            switch (mapped.component()) {
                case YAW -> yaw = degrees;
                case PITCH -> pitch = degrees;
                case ROLL -> roll = degrees;
            }
        }
        if (Math.abs(yaw) < 1e-6 && Math.abs(pitch) < 1e-6 && Math.abs(roll) < 1e-6) {
            return null;
        }
        return new double[] {yaw, pitch, roll};
    }

    private static double[] extractRotationPoseAngles(
            final RotationAuthoringSnapshot.Cell cell,
            final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid,
            final Map<String, Float> defaults) {
        double yaw = 0.0;
        double pitch = 0.0;
        double roll = 0.0;
        for (RotationAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
            final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
            if (mapped == null) {
                if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                    return null;
                }
                continue;
            }
            final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
            switch (mapped.component()) {
                case YAW -> yaw = degrees;
                case PITCH -> pitch = degrees;
                case ROLL -> roll = degrees;
            }
        }
        if (Math.abs(yaw) < ANGLE_ZERO_EPSILON
                && Math.abs(pitch) < ANGLE_ZERO_EPSILON
                && Math.abs(roll) < ANGLE_ZERO_EPSILON) {
            return null;
        }
        return new double[] {yaw, pitch, roll};
    }

    /**
     * Reads evaluated canvas control points at rest pose and fits the 2x2 inverse Jacobian from
     * canvas deltas into stored deformer coordinates (handles WARP_NORMALIZED and rotated parents).
     */
    private static CanvasToStoredMapping evaluateCanvasToStoredMapping(
            final CubismModel model, final WarpDeformer warp, final List<Point2> defaultPoints) {
        final Map<ParameterId, SavedParam> displaced = new LinkedHashMap<>();
        try {
            Parameters params = null;
            try {
                params = model.parameters();
            } catch (RuntimeException ignored) {
                // Allow minimal test fixtures without parameter collections.
            }
            if (params != null) {
                for (Parameter p : params.all()) {
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        displaced.put(p.id(), new SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            if (!displaced.isEmpty()) {
                model.update();
            }
            final WarpEvaluationSnapshot eval = warp.evaluationSnapshot();
            final List<Point2> canvasRest = eval.canvasControlPoints();
            if (canvasRest.size() != defaultPoints.size()) {
                return CanvasToStoredMapping.identity(defaultPoints);
            }
            return CanvasToStoredMapping.fit(canvasRest, defaultPoints);
        } catch (RuntimeException unavailable) {
            return CanvasToStoredMapping.identity(defaultPoints);
        } finally {
            if (!displaced.isEmpty()) {
                for (SavedParam saved : displaced.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    private record CanvasToStoredMapping(List<Point2> canvasRest, double a, double b, double c, double d) {
        static CanvasToStoredMapping identity(final List<Point2> rest) {
            return new CanvasToStoredMapping(rest, 1.0, 0.0, 0.0, 1.0);
        }

        static CanvasToStoredMapping fit(final List<Point2> canvasRest, final List<Point2> storedRest) {
            final int n = canvasRest.size();
            double meanCx = 0.0, meanCy = 0.0, meanSx = 0.0, meanSy = 0.0;
            for (int i = 0; i < n; i++) {
                meanCx += canvasRest.get(i).x();
                meanCy += canvasRest.get(i).y();
                meanSx += storedRest.get(i).x();
                meanSy += storedRest.get(i).y();
            }
            meanCx /= n;
            meanCy /= n;
            meanSx /= n;
            meanSy /= n;

            double sxx = 0.0, sxy = 0.0, syy = 0.0;
            double sxCx = 0.0, sxCy = 0.0, syCx = 0.0, syCy = 0.0;
            for (int i = 0; i < n; i++) {
                final double dcx = canvasRest.get(i).x() - meanCx;
                final double dcy = canvasRest.get(i).y() - meanCy;
                final double dsx = storedRest.get(i).x() - meanSx;
                final double dsy = storedRest.get(i).y() - meanSy;
                sxx += dcx * dcx;
                sxy += dcx * dcy;
                syy += dcy * dcy;
                sxCx += dsx * dcx;
                sxCy += dsx * dcy;
                syCx += dsy * dcx;
                syCy += dsy * dcy;
            }
            final double det = sxx * syy - sxy * sxy;
            if (!Double.isFinite(det) || Math.abs(det) < AFFINE_DET_EPSILON) {
                return identity(canvasRest);
            }
            final double a = (syy * sxCx - sxy * sxCy) / det;
            final double b = (-sxy * sxCx + sxx * sxCy) / det;
            final double c = (syy * syCx - sxy * syCy) / det;
            final double d = (-sxy * syCx + sxx * syCy) / det;
            if (!Double.isFinite(a) || !Double.isFinite(b) || !Double.isFinite(c) || !Double.isFinite(d)) {
                return identity(canvasRest);
            }
            return new CanvasToStoredMapping(canvasRest, a, b, c, d);
        }

        List<Point2> applyCanvasTargets(final List<Point2> storedRest, final List<Point2> canvasTargets) {
            final int n = storedRest.size();
            final List<Point2> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final double dcx = canvasTargets.get(i).x() - canvasRest.get(i).x();
                final double dcy = canvasTargets.get(i).y() - canvasRest.get(i).y();
                final float sx = (float) (storedRest.get(i).x() + a * dcx + b * dcy);
                final float sy = (float) (storedRest.get(i).y() + c * dcx + d * dcy);
                out.add(new Point2(sx, sy));
            }
            return List.copyOf(out);
        }
    }

    private static String resolveRotationAxisGuid(
            final RotationAuthoringSnapshot snap, final Object rawGuid, final Object rawId) {
        if (rawGuid instanceof String g && !g.isBlank()) return g;
        if (rawId instanceof String id && !id.isBlank()) {
            return snap.axes().stream()
                    .filter(a -> a.parameterId().value().equals(id))
                    .findFirst()
                    .map(RotationAuthoringSnapshot.Axis::parameterGuid)
                    .orElseThrow(() -> new NoSuchElementException("Parameter not bound on RotationDeformer: " + id));
        }
        throw new IllegalArgumentException("Axis requires parameterId or parameterGuid");
    }

    private static String defaultRotationFormGuid(final RotationAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Math.abs(c.value() - defaults.get(c.parameterGuid())) <= COORD_EPSILON)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    private static double finiteDouble(final Object raw) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Expected finite number");
        final double v = n.doubleValue();
        if (!Double.isFinite(v)) throw new IllegalArgumentException("Expected finite number");
        return v;
    }

    /** Projects all non-default Warp keyforms using a 3D ellipsoidal volume model in one batch write. */
    private static void executeProjectHeadVolume(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("project_head_volume requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        if (!(op.get("axes") instanceof List<?> rawAxes) || rawAxes.isEmpty()) {
            throw new IllegalArgumentException("project_head_volume requires non-empty axes");
        }
        final List<McpWarpHeadVolumePlan.Axis> axes = new ArrayList<>(rawAxes.size());
        for (Object item : rawAxes) {
            if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
            final String guid = resolveWarpAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
            final McpWarpHeadVolumePlan.Component comp =
                    McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
            final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
            axes.add(new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit));
        }
        final McpWarpHeadVolumePlan.Profile profile = resolveVolumeProfile(snap, op.get("profile"));
        final double anchorBottom = resolveAnchorBottom(op.get("profile"));
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        for (McpWarpHeadVolumePlan.Axis axis : axes) {
            if (axisByGuid.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("Duplicate axis in project_head_volume: " + axis.parameterGuid());
            }
        }
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.y() < minY) minY = p.y();
            if (p.y() > maxY) maxY = p.y();
        }
        final double spanY = Math.max(MIN_RADIUS, maxY - minY);
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            double yaw = 0.0;
            double pitch = 0.0;
            double roll = 0.0;
            boolean nonDefaultUnlisted = false;
            for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
                final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
                if (mapped == null) {
                    if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                        nonDefaultUnlisted = true;
                        break;
                    }
                    continue;
                }
                final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
                final double maxDeg = mapped.component() == McpWarpHeadVolumePlan.Component.ROLL ? 180.0 : 85.0;
                if (!Double.isFinite(degrees) || Math.abs(degrees) > maxDeg) {
                    throw new IllegalArgumentException("Projected angle out of bounds: " + degrees);
                }
                switch (mapped.component()) {
                    case YAW -> yaw = degrees;
                    case PITCH -> pitch = degrees;
                    case ROLL -> roll = degrees;
                }
            }
            if (nonDefaultUnlisted || (yaw == 0.0 && pitch == 0.0 && roll == 0.0)) continue;
            final List<Point2> projected = new ArrayList<>(defaultPoints.size());
            for (Point2 p : defaultPoints) {
                final Point2 raw = McpWarpHeadVolumePlan.project(p.x(), p.y(), profile, yaw, pitch, roll);
                if (anchorBottom > 0.0) {
                    final double v01 = Math.max(0.0, Math.min(1.0, (p.y() - minY) / spanY));
                    final double weight = 1.0 - anchorBottom * v01 * v01;
                    projected.add(new Point2((float) (p.x() + (raw.x() - p.x()) * weight), (float)
                            (p.y() + (raw.y() - p.y()) * weight)));
                } else {
                    projected.add(raw);
                }
            }
            editsByGuid.put(
                    cell.formGuid(),
                    new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), List.copyOf(projected)));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    private static McpWarpHeadVolumePlan.Profile resolveVolumeProfile(
            final WarpAuthoringSnapshot snap, final Object rawProfile) {
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.x() < minX) minX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() > maxY) maxY = p.y();
        }
        final double defCx = (minX + maxX) * HALF;
        final double defCy = (minY + maxY) * HALF;
        final double halfW = Math.max(MIN_RADIUS, (maxX - minX) * HALF);
        final double halfH = Math.max(MIN_RADIUS, (maxY - minY) * HALF);
        // Expand auto-fit radii beyond grid edges so outer columns avoid the r=1 vertical slope cliff.
        final double defRx = halfW * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defRy = halfH * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defDepth = halfW * DEFAULT_VOLUME_DEPTH_RATIO;
        final double defCam = Math.max(defRx, defRy) * DEFAULT_CAMERA_DISTANCE_RATIO;

        if (!(rawProfile instanceof Map<?, ?> m)) {
            return new McpWarpHeadVolumePlan.Profile(defCx, defCy, defRx, defRy, defDepth, defCam);
        }
        final double cx = McpToolArgParsers.optionalDouble(m, "centerX", defCx);
        final double cy = McpToolArgParsers.optionalDouble(m, "centerY", defCy);
        final double rx = McpToolArgParsers.optionalDouble(m, "radiusX", defRx);
        final double ry = McpToolArgParsers.optionalDouble(m, "radiusY", defRy);
        final double depth = McpToolArgParsers.optionalDouble(
                m, "depth", (rx / DEFAULT_VOLUME_RADIUS_MARGIN) * DEFAULT_VOLUME_DEPTH_RATIO);
        final double cam =
                McpToolArgParsers.optionalDouble(m, "cameraDistance", Math.max(rx, ry) * DEFAULT_CAMERA_DISTANCE_RATIO);
        return new McpWarpHeadVolumePlan.Profile(cx, cy, rx, ry, depth, cam);
    }

    private static double resolveAnchorBottom(final Object rawProfile) {
        if (!(rawProfile instanceof Map<?, ?> m)) {
            return MIN_ANCHOR_BOTTOM;
        }
        final double val = McpToolArgParsers.optionalDouble(m, "anchorBottom", MIN_ANCHOR_BOTTOM);
        if (val < MIN_ANCHOR_BOTTOM || val > MAX_ANCHOR_BOTTOM) {
            throw new IllegalArgumentException(
                    "profile.anchorBottom must be in [" + MIN_ANCHOR_BOTTOM + ", " + MAX_ANCHOR_BOTTOM + "]");
        }
        return val;
    }

    private static String resolveWarpAxisGuid(
            final WarpAuthoringSnapshot snap, final Object rawGuid, final Object rawId) {
        if (rawGuid instanceof String g && !g.isBlank()) return g;
        if (rawId instanceof String id && !id.isBlank()) {
            return snap.axes().stream()
                    .filter(a -> a.parameterId().value().equals(id))
                    .findFirst()
                    .map(WarpAuthoringSnapshot.Axis::parameterGuid)
                    .orElseThrow(() -> new NoSuchElementException("Parameter not bound on WarpDeformer: " + id));
        }
        throw new IllegalArgumentException("Axis requires parameterId or parameterGuid");
    }

    private static String defaultWarpFormGuid(final WarpAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Math.abs(c.value() - defaults.get(c.parameterGuid())) <= COORD_EPSILON)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    private static String defaultMeshFormGuid(final ArtMeshAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Math.abs(c.value() - defaults.get(c.parameterGuid())) <= COORD_EPSILON)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    private static String defaultArtPathFormGuid(final ArtPathAuthoringSnapshot snap) {
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        for (ArtPathAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.coordinates().stream()
                    .allMatch(c -> Math.abs(c.value() - defaults.get(c.parameterGuid())) <= COORD_EPSILON)) {
                return cell.formGuid();
            }
        }
        return snap.forms().isEmpty() ? null : snap.forms().get(0).formGuid();
    }

    /** Resolves list or map coordinates (by parameterId or parameterGuid), defaulting omitted axes. */
    private static Map<String, Float> resolveWarpCoordinates(final WarpAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static Map<String, Float> resolveMeshCoordinates(final ArtMeshAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static Map<String, Float> resolveArtPathCoordinates(final ArtPathAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (ArtPathAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static Map<String, Float> resolveRotationCoordinates(
            final RotationAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    private static Map<String, Float> resolveCoordinates(
            final Object raw, final Map<String, String> idToGuid, final Map<String, Float> defaults) {
        final Map<String, Float> resolved = new LinkedHashMap<>(defaults);
        if (raw instanceof Map<?, ?> map) {
            if (map.isEmpty()) throw new IllegalArgumentException("coordinates must be non-empty");
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                final String key = identity(entry.getKey(), 4096);
                final String guid = idToGuid.get(key);
                if (guid == null) {
                    throw new NoSuchElementException("Parameter is not bound on object: " + key);
                }
                resolved.put(guid, finiteFloat(entry.getValue()));
            }
            return resolved;
        }
        if (raw instanceof List<?> list && !list.isEmpty()) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Invalid coordinate");
                final Object rawGuid = m.get("parameterGuid");
                final Object rawId = m.get("parameterId");
                final String key = rawGuid instanceof String g && !g.isBlank() ? g : identity(rawId, 4096);
                final String guid = idToGuid.get(key);
                if (guid == null) {
                    throw new NoSuchElementException("Parameter is not bound on object: " + key);
                }
                resolved.put(guid, finiteFloat(m.get("value")));
            }
            return resolved;
        }
        throw new IllegalArgumentException("coordinates must be a non-empty list or {parameterId: value} map");
    }

    private static ParameterBindingTarget bindingTarget(final String kind, final String id) {
        return switch (kind) {
            case "art_mesh" -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case "art_path" -> ParameterBindingTarget.artPath(new ArtPathId(id));
            case "warp_deformer" -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case "rotation_deformer" -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            case "part" -> ParameterBindingTarget.part(new PartId(id));
            case "alias" -> ParameterBindingTarget.alias(new AliasId(id));
            case "glue" -> ParameterBindingTarget.glue(new GlueId(id));
            default -> throw new IllegalArgumentException("Unsupported objectKind: " + kind);
        };
    }

    private static List<ParameterBindingPoint> existingBindingPoints(
            final CubismModel model, final String kind, final String id, final ParameterId paramId) {
        final List<ParameterBinding> bindings =
                switch (kind) {
                    case "art_mesh" -> model.drawables().find(new ArtMeshId(id)).getParameterBindings();
                    case "art_path" -> model.artPaths().find(new ArtPathId(id)).getParameterBindings();
                    case "part" -> model.parts().find(new PartId(id)).getParameterBindings();
                    case "alias" -> model.aliases().find(new AliasId(id)).getParameterBindings();
                    case "glue" -> model.glues().find(new GlueId(id)).getParameterBindings();
                    default -> model.deformers().find(new DeformerId(id)).getParameterBindings();
                };
        for (final ParameterBinding b : bindings) {
            if (b.parameterId().equals(paramId)) {
                return b.points();
            }
        }
        return List.of();
    }

    private static List<Float> floatList(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("Expected non-empty number list");
        }
        final var out = new ArrayList<Float>(list.size());
        for (final Object item : list) {
            out.add(finiteFloat(item));
        }
        return out;
    }

    private static float finiteFloat(final Object raw) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Expected finite number");
        final float v = n.floatValue();
        if (!Float.isFinite(v)) throw new IllegalArgumentException("Expected finite number");
        return v;
    }

    private static List<Point2> parsePointList(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("Expected non-empty point list");
        }
        final var out = new ArrayList<Point2>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Invalid point");
            out.add(new Point2(finiteFloat(m.get("x")), finiteFloat(m.get("y"))));
        }
        return out;
    }

    private static WarpAuthoringSnapshot.Cell findWarpCell(
            final WarpAuthoringSnapshot snap, final Map<String, Float> coords) {
        return snap.cells().stream()
                .filter(c -> matchesCoords(
                        c.coordinates().stream()
                                .collect(java.util.stream.Collectors.toMap(
                                        WarpAuthoringSnapshot.Coordinate::parameterGuid,
                                        WarpAuthoringSnapshot.Coordinate::value)),
                        coords))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Matching Warp keyform cell not found"));
    }

    private static ArtMeshAuthoringSnapshot.Cell findMeshCell(
            final ArtMeshAuthoringSnapshot snap, final Map<String, Float> coords) {
        return snap.cells().stream()
                .filter(c -> matchesCoords(
                        c.coordinates().stream()
                                .collect(java.util.stream.Collectors.toMap(
                                        ArtMeshAuthoringSnapshot.Coordinate::parameterGuid,
                                        ArtMeshAuthoringSnapshot.Coordinate::value)),
                        coords))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Matching ArtMesh keyform cell not found"));
    }

    private static ArtPathAuthoringSnapshot.Cell findArtPathCell(
            final ArtPathAuthoringSnapshot snap, final Map<String, Float> coords) {
        return snap.cells().stream()
                .filter(c -> matchesCoords(
                        c.coordinates().stream()
                                .collect(java.util.stream.Collectors.toMap(
                                        ArtPathAuthoringSnapshot.Coordinate::parameterGuid,
                                        ArtPathAuthoringSnapshot.Coordinate::value)),
                        coords))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Matching ArtPath keyform cell not found"));
    }

    private static RotationAuthoringSnapshot.Cell findRotationCell(
            final RotationAuthoringSnapshot snap, final Map<String, Float> coords) {
        return snap.cells().stream()
                .filter(c -> matchesCoords(
                        c.coordinates().stream()
                                .collect(java.util.stream.Collectors.toMap(
                                        RotationAuthoringSnapshot.Coordinate::parameterGuid,
                                        RotationAuthoringSnapshot.Coordinate::value)),
                        coords))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Matching Rotation keyform cell not found"));
    }

    private static boolean matchesCoords(final Map<String, Float> cell, final Map<String, Float> target) {
        if (cell.size() != target.size()) return false;
        for (final var entry : target.entrySet()) {
            final Float actual = cell.get(entry.getKey());
            if (actual == null || Math.abs(actual - entry.getValue()) > COORD_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static void requireWriteArgs(final Map<String, Object> args) {
        final var allowed = Set.of("documentId", "modelId", "operationId", "targets", "allowHistoryAdvance");
        final var required = Set.of("documentId", "modelId", "operationId", "targets");
        if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet())) {
            throw new IllegalArgumentException("Closed request required");
        }
        if (args.containsKey("allowHistoryAdvance") && !(args.get("allowHistoryAdvance") instanceof Boolean)) {
            throw new IllegalArgumentException("allowHistoryAdvance must be a boolean");
        }
    }

    private record Prepared(
            McpStoredAuthoringDomain.Context context,
            List<Target> targets,
            List<Map<String, Object>> summaries,
            int forms,
            int points,
            boolean allowHistoryAdvance) {}

    private static final class AlreadyAdmitted extends IllegalStateException {}

    private record Target(McpAuthoringSnapshotStore.Entry snapshot, McpKeyformWritePlan.Plan plan) {}

    private record OperationKey(String session, String id) {}

    private record Operation(String fingerprint, Map<String, Object> output) {}
}
