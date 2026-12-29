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
import dev.turboism.plugin.mcp.geometry.McpGeometryScopeResolver;
import dev.turboism.plugin.mcp.geometry.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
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
    static final float COORD_EPSILON = 1e-4F;
    static final double DEFAULT_VOLUME_RADIUS_MARGIN = 1.25;
    static final double DEFAULT_VOLUME_DEPTH_RATIO = 0.55;
    static final double DEFAULT_CAMERA_DISTANCE_RATIO = 4.5;
    static final double MIN_RADIUS = 1e-4;
    static final double HALF = 0.5;
    static final double MIN_ANCHOR_BOTTOM = 0.0;
    static final double MAX_ANCHOR_BOTTOM = 1.0;
    static final double MIN_STRENGTH = 0.0;
    static final double MAX_STRENGTH = 2.0;
    static final double DEFAULT_STRENGTH = 1.0;
    static final double AFFINE_DET_EPSILON = 1e-6;
    static final double ANGLE_ZERO_EPSILON = 1e-6;
    static final double ROTATION_DELTA_EPSILON = 1e-4;
    static final int MAX_ANCESTOR_DEPTH = 64;
    static final int MIN_WARP_GRID_DIVISIONS = 1;
    static final int MAX_WARP_GRID_DIVISIONS = 64;
    static final String PARAM_ANGLE_X = "ParamAngleX";
    static final String PARAM_ANGLE_Y = "ParamAngleY";
    static final String PARAM_ANGLE_Z = "ParamAngleZ";
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpAuthoringSnapshotStore snapshots;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final McpHead3dLibrary head3d;
    private final McpKeyformHead3dProjector head3dProjector;
    private final McpPreCommitGeometryGate geometryGate = new McpPreCommitGeometryGate();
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
        this.head3dProjector = new McpKeyformHead3dProjector(this.head3d);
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

    static void apply(CubismModel model, McpKeyformWritePlan.Plan plan) {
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

    static McpPreCommitGeometryGate.SafetyReport applyWithGeometryGate(
            final CubismModel model,
            final List<McpKeyformWritePlan.Plan> plans,
            final McpPreCommitGeometryGate gate,
            final McpPreCommitGeometryGate.Policy policy) {
        final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline = McpPreCommitGeometryGate.captureBaseline(model);
        for (final McpKeyformWritePlan.Plan plan : plans) {
            apply(model, plan);
        }
        final McpPreCommitGeometryGate.Scope scope = McpGeometryScopeResolver.fromWritePlans(plans);
        final McpPreCommitGeometryGate.SafetyReport report = gate.evaluate(baseline, model, scope, policy);
        McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
        return report;
    }

    static List<Map<String, Object>> summaries(List<Target> targets, boolean verified) {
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

    static String snapshotHash(Object value) {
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

    static Map<String, Object> receipt(AuthoringTransactionReceipt value) {
        var result = new LinkedHashMap<String, Object>();
        result.put("transactionId", value.transactionId());
        result.put("label", value.label());
        result.put("historyEntryId", value.historyEntryId().orElse(null));
        result.put("historyBefore", history(value.historyBefore()));
        result.put("historyAfter", history(value.historyAfter()));
        return Collections.unmodifiableMap(result);
    }

    static Map<String, Object> history(HistorySnapshot value) {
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

    static Map<String, Object> output(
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

    static String classify(RuntimeException e) {
        if (e instanceof McpPreCommitGeometryGate.GeometrySafetyRejectedException) {
            return McpPreCommitGeometryGate.ERROR_CODE;
        }
        return McpDomainSupport.errorCode(e, "PREFLIGHT_FAILED");
    }

    static Map<String, Object> fields(Object raw, String... fields) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(fields)))
            throw new IllegalArgumentException("Closed request required");
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    static String identity(Object raw, int max) {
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
            final McpPreCommitGeometryGate.Policy policy =
                    McpPreCommitGeometryGate.Policy.parse(args.get("geometrySafety"));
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
            final McpPreCommitGeometryGate.SafetyReport[] safetyReportRef =
                    new McpPreCommitGeometryGate.SafetyReport[1];
            final var tx = McpTransactionDomain.executeOrJoin(
                    transactions, AuthoringTransactionOptions.of("MCP Manage Keyforms"), () -> {
                        try {
                            final boolean runLocalGate = !McpTransactionDomain.isOuterGeometryGateActive();
                            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline =
                                    runLocalGate ? McpPreCommitGeometryGate.captureBaseline(model) : null;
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
                                        case "adjust_warp" ->
                                            McpKeyformAdjustBatchExecutor.executeWarpAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_mesh" ->
                                            McpKeyformAdjustBatchExecutor.executeMeshAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_art_path" ->
                                            McpKeyformAdjustBatchExecutor.executeArtPathAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_rotation" ->
                                            McpKeyformAdjustBatchExecutor.executeRotationAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_glue" ->
                                            McpKeyformAdjustBatchExecutor.executeGlueAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_part" ->
                                            McpKeyformAdjustBatchExecutor.executePartAdjustBatch(
                                                    model, objectKind, objectId, run);
                                        case "adjust_alias" ->
                                            McpKeyformAdjustBatchExecutor.executeAliasAdjustBatch(
                                                    model, objectKind, objectId, run);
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
                            if (runLocalGate && baseline != null) {
                                final McpPreCommitGeometryGate.Scope scope =
                                        McpGeometryScopeResolver.fromManageOperations(ops);
                                final McpPreCommitGeometryGate.SafetyReport report =
                                        geometryGate.evaluate(baseline, model, scope, policy);
                                safetyReportRef[0] = report;
                                McpPreCommitGeometryGate.enforceIfNeeded(report, policy);
                            }
                            return Boolean.TRUE;
                        } catch (RuntimeException failure) {
                            innerFailure[0] = failure;
                            throw failure;
                        }
                    });
            if (!tx.successful()) {
                if (innerFailure[0] instanceof McpPreCommitGeometryGate.GeometrySafetyRejectedException rejected) {
                    final Map<String, Object> err = new LinkedHashMap<>();
                    err.put("ok", false);
                    err.put("error", McpPreCommitGeometryGate.ERROR_CODE);
                    err.put("message", rejected.getMessage());
                    err.put("safetyReport", rejected.report().toMap());
                    return envelope(Collections.unmodifiableMap(err));
                }
                final String code = innerFailure[0] != null
                        ? classify(innerFailure[0])
                        : tx.outcome().name();
                final String message = innerFailure[0] != null && innerFailure[0].getMessage() != null
                        ? innerFailure[0].getMessage()
                        : "Keyform manage transaction failed: " + tx.outcome().name();
                return envelope(Map.of("ok", false, "error", code, "message", message));
            }
            final Map<String, Object> okOut = new LinkedHashMap<>();
            okOut.put("ok", true);
            okOut.put("appliedCount", applied[0]);
            if (safetyReportRef[0] != null) {
                final McpPreCommitGeometryGate.SafetyReport report = safetyReportRef[0];
                okOut.put(
                        "safetyReport",
                        policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !report.safe()
                                ? report.toMap()
                                : report.toSummaryMap());
            }
            return envelope(Collections.unmodifiableMap(okOut));
        } catch (RuntimeException failure) {
            final String message =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            return envelope(Map.of("ok", false, "error", classify(failure), "message", message));
        }
    }

    static boolean isBatchableAdjust(final String action) {
        return "adjust_warp".equals(action)
                || "adjust_mesh".equals(action)
                || "adjust_art_path".equals(action)
                || "adjust_rotation".equals(action)
                || "adjust_glue".equals(action)
                || "adjust_part".equals(action)
                || "adjust_alias".equals(action);
    }

    /** Executes consecutive Warp adjustments on one deformer in a single SDK batch write. */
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
            case "project_head_volume" ->
                McpKeyformHead3dProjector.executeProjectHeadVolume(model, objectKind, objectId, op);
            case "project_head_3d" -> head3dProjector.executeProjectHead3d(model, objectKind, objectId, op);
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
        final Map<ParameterId, McpKeyformHead3dProjector.SavedParam> displaced = new LinkedHashMap<>();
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
                        displaced.put(p.id(), new McpKeyformHead3dProjector.SavedParam(p, current));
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
                for (McpKeyformHead3dProjector.SavedParam saved : displaced.values()) {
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

    static int requiredGridDimension(final Object raw, final String field) {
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

    static List<Point2> resampleWarpPoints(
            final List<Point2> oldPoints, final int oldRows, final int oldCols, final int newRows, final int newCols) {
        final List<Point2> out = new ArrayList<>((newRows + 1) * (newCols + 1));
        for (int r = 0; r <= newRows; r++) {
            final double v = (double) r / newRows;
            for (int c = 0; c <= newCols; c++) {
                final double u = (double) c / newCols;
                final double[] p = McpKeyformHead3dProjector.evaluateWarpBilinear(oldPoints, oldRows, oldCols, u, v);
                out.add(new Point2((float) p[0], (float) p[1]));
            }
        }
        return List.copyOf(out);
    }

    /**
     * Projects all non-default head-axis keyforms of one Warp or Rotation deformer using an aligned
     * 3D anime head reference mesh and anatomical depth layer.
     */
    static String resolveWarpAxisGuid(final WarpAuthoringSnapshot snap, final Object rawGuid, final Object rawId) {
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

    static String defaultWarpFormGuid(final WarpAuthoringSnapshot snap) {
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

    static String defaultMeshFormGuid(final ArtMeshAuthoringSnapshot snap) {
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

    static String defaultArtPathFormGuid(final ArtPathAuthoringSnapshot snap) {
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
    static Map<String, Float> resolveWarpCoordinates(final WarpAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static Map<String, Float> resolveMeshCoordinates(final ArtMeshAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static Map<String, Float> resolveArtPathCoordinates(final ArtPathAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (ArtPathAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static Map<String, Float> resolveRotationCoordinates(final RotationAuthoringSnapshot snap, final Object raw) {
        final Map<String, String> idToGuid = new LinkedHashMap<>();
        final Map<String, Float> defaults = new LinkedHashMap<>();
        for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            idToGuid.put(axis.parameterGuid(), axis.parameterGuid());
            idToGuid.putIfAbsent(axis.parameterId().value(), axis.parameterGuid());
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        return resolveCoordinates(raw, idToGuid, defaults);
    }

    static Map<String, Float> resolveCoordinates(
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

    static ParameterBindingTarget bindingTarget(final String kind, final String id) {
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

    static List<ParameterBindingPoint> existingBindingPoints(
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

    static List<Float> floatList(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("Expected non-empty number list");
        }
        final var out = new ArrayList<Float>(list.size());
        for (final Object item : list) {
            out.add(finiteFloat(item));
        }
        return out;
    }

    static float finiteFloat(final Object raw) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException("Expected finite number");
        final float v = n.floatValue();
        if (!Float.isFinite(v)) throw new IllegalArgumentException("Expected finite number");
        return v;
    }

    static List<Point2> parsePointList(final Object raw) {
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

    static WarpAuthoringSnapshot.Cell findWarpCell(final WarpAuthoringSnapshot snap, final Map<String, Float> coords) {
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

    static ArtMeshAuthoringSnapshot.Cell findMeshCell(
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

    static ArtPathAuthoringSnapshot.Cell findArtPathCell(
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

    static RotationAuthoringSnapshot.Cell findRotationCell(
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

    static boolean matchesCoords(final Map<String, Float> cell, final Map<String, Float> target) {
        if (cell.size() != target.size()) return false;
        for (final var entry : target.entrySet()) {
            final Float actual = cell.get(entry.getKey());
            if (actual == null || Math.abs(actual - entry.getValue()) > COORD_EPSILON) {
                return false;
            }
        }
        return true;
    }

    static void requireWriteArgs(final Map<String, Object> args) {
        final var allowed =
                Set.of("documentId", "modelId", "operationId", "targets", "allowHistoryAdvance", "geometrySafety");
        final var required = Set.of("documentId", "modelId", "operationId", "targets");
        if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet())) {
            throw new IllegalArgumentException("Closed request required");
        }
        if (args.containsKey("allowHistoryAdvance") && !(args.get("allowHistoryAdvance") instanceof Boolean)) {
            throw new IllegalArgumentException("allowHistoryAdvance must be a boolean");
        }
        McpPreCommitGeometryGate.Policy.parse(args.get("geometrySafety"));
    }

    record Prepared(
            McpStoredAuthoringDomain.Context context,
            List<Target> targets,
            List<Map<String, Object>> summaries,
            int forms,
            int points,
            boolean allowHistoryAdvance) {}

    static final class AlreadyAdmitted extends IllegalStateException {}

    record Target(McpAuthoringSnapshotStore.Entry snapshot, McpKeyformWritePlan.Plan plan) {}

    record OperationKey(String session, String id) {}

    record Operation(String fingerprint, Map<String, Object> output) {}
}
