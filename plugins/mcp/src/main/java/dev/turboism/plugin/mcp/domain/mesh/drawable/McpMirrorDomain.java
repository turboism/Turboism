package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlocker;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Stateless MCP mirror domain exposing whole-object Warp Deformer mirroring, one-shot Object Mirror
 * Relation inspection/duplication/sync, and ArtMesh mirror mode controls.
 *
 * <p>Long-lived callback and registration APIs ({@code activateRelation}, {@code updateRelation},
 * {@code participate}) are intentionally excluded to keep MCP invocations strictly stateless.</p>
 */
public final class McpMirrorDomain {
    /** Constant or field for warp. */
    public static final String WARP = "turboism.authoring.mirror.warp";
    /** Constant or field for inspect. */
    public static final String INSPECT = "turboism.authoring.mirror.inspect";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.authoring.mirror.apply";
    /** Constant or field for art mesh read. */
    public static final String ART_MESH_READ = "turboism.authoring.mirror.art_mesh.read";
    /** Constant or field for art mesh control. */
    public static final String ART_MESH_CONTROL = "turboism.authoring.mirror.art_mesh.control";

    /** Constant or field for op warp mirror. */
    public static final String OP_WARP_MIRROR = "warp_mirror";
    /** Constant or field for op resolve target. */
    public static final String OP_RESOLVE_TARGET = "resolve_target";
    /** Constant or field for op list model parameters. */
    public static final String OP_LIST_MODEL_PARAMETERS = "list_model_parameters";
    /** Constant or field for op inspect bound parameters. */
    public static final String OP_INSPECT_BOUND_PARAMETERS = "inspect_bound_parameters";
    /** Constant or field for op validate topology. */
    public static final String OP_VALIDATE_TOPOLOGY = "validate_topology";
    /** Constant or field for op duplicate mirrored. */
    public static final String OP_DUPLICATE_MIRRORED = "duplicate_mirrored";
    /** Constant or field for op sync now. */
    public static final String OP_SYNC_NOW = "sync_now";
    /** Constant or field for op set enabled. */
    public static final String OP_SET_ENABLED = "set_enabled";
    /** Constant or field for op reset axis. */
    public static final String OP_RESET_AXIS = "reset_axis";

    private static final int ID_LIMIT = 4096;

    private final CubismFacade cubism;
    private final ObjectMirrorRelationService objectMirror;
    private final ArtMeshMirrorService artMeshMirror;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpMirrorDomain} instance.
     *
     * @param cubism the cubism
     * @param objectMirror the object mirror
     * @param artMeshMirror the art mesh mirror
     * @param execution the execution
     * @param context the context
     */
    public McpMirrorDomain(
            final CubismFacade cubism,
            final ObjectMirrorRelationService objectMirror,
            final ArtMeshMirrorService artMeshMirror,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.objectMirror = Objects.requireNonNull(objectMirror, "objectMirror");
        this.artMeshMirror = Objects.requireNonNull(artMeshMirror, "artMeshMirror");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpMirrorSchemas.warpDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_WARP_MIRROR,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Mirrors one Warp Deformer keyform in one native Undo entry and joins active authoring transactions."))),
                        execution,
                        this::warp),
                McpRegisteredTool.typed(
                        McpMirrorSchemas.inspectDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                McpVersionMatrix.capability("cubism.editor-model.objects.read"),
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "inspect",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.capability("cubism.editor-model.objects.read"),
                                        "Inspects mirror pair candidates and symmetry state"))),
                        execution,
                        this::inspect),
                McpRegisteredTool.typed(
                        McpMirrorSchemas.applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_DUPLICATE_MIRRORED,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Duplicates one native object into a mirrored counterpart in one native Undo entry and joins active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_SYNC_NOW,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Performs a one-shot mirror synchronization in one native Undo entry and joins active authoring transactions."))),
                        execution,
                        this::apply),
                McpRegisteredTool.typed(
                        McpMirrorSchemas.artMeshReadDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                McpVersionMatrix.capability("cubism.editor-model.objects.read"),
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "art_mesh_mirror_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.capability("cubism.editor-model.objects.read"),
                                        "Reads active ArtMesh mirror editing mode state"))),
                        execution,
                        args -> readArtMeshMirror()),
                McpRegisteredTool.typed(
                        McpMirrorSchemas.artMeshControlDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "art_mesh_mirror_control",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Controls active ArtMesh mirror editing mode"))),
                        execution,
                        this::controlArtMeshMirror)));
    }

    private Map<String, Object> warp(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            final DeformerId deformerId = new DeformerId(McpDomainSupport.text(args.get("deformerId"), ID_LIMIT));
            final WarpMirrorDirection direction =
                    WarpMirrorDirection.valueOf(McpDomainSupport.text(args.get("direction"), 64));
            final boolean preserveDescendants = Boolean.TRUE.equals(args.get("preserveDescendants"));
            final WarpMirrorResult result =
                    cubism.warpMirror().apply(new WarpMirrorRequest(deformerId, direction, preserveDescendants));
            final boolean ok =
                    result.outcome() == WarpMirrorOutcome.APPLIED || result.outcome() == WarpMirrorOutcome.NO_CHANGE;
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", ok);
            out.put("outcome", result.outcome().name());
            out.put("changedPointCount", result.changedPointCount());
            out.put("compensatedDescendantCount", result.compensatedDescendantCount());
            out.put(
                    "blockers",
                    result.blockers().stream()
                            .map(b -> Map.<String, Object>of("code", b.code().name(), "reason", b.reason()))
                            .toList());
            out.put("state", context.get().binding());
            if (!ok) {
                final WarpMirrorBlocker primary =
                        result.blockers().isEmpty() ? null : result.blockers().get(0);
                out.put(
                        "error",
                        primary != null
                                ? primary.code().name()
                                : result.outcome().name());
                out.put(
                        "message",
                        primary != null ? primary.reason() : result.outcome().name());
            }
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> inspect(final Map<String, Object> args) {
        try {
            if (!objectMirror.isAvailable()) {
                return unavailable("Object mirror relation service is unavailable.");
            }
            final var current = scope(args);
            final String modelGuid = String.valueOf(current.binding().get("modelId"));
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operation", operation);
            switch (operation) {
                case OP_RESOLVE_TARGET -> {
                    final MirrorObjectKind kind = parseKind(args.get("kind"));
                    final String idOrGuid = McpDomainSupport.text(args.get("objectIdOrGuid"), ID_LIMIT);
                    final MirrorRelationTarget target = objectMirror.resolveTarget(modelGuid, kind, idOrGuid);
                    out.put("found", target != null);
                    out.put("target", target == null ? null : targetJson(target));
                }
                case OP_LIST_MODEL_PARAMETERS -> {
                    final List<MirrorBoundParameterInfo> params = objectMirror.listModelParameters(modelGuid);
                    out.put(
                            "parameters",
                            params.stream().map(McpMirrorDomain::boundParamJson).toList());
                }
                case OP_INSPECT_BOUND_PARAMETERS -> {
                    final MirrorObjectKind kind = parseKind(args.get("kind"));
                    final String objectGuid = McpDomainSupport.text(args.get("objectGuid"), ID_LIMIT);
                    final List<MirrorBoundParameterInfo> params =
                            objectMirror.inspectBoundParameters(modelGuid, kind, objectGuid);
                    out.put(
                            "parameters",
                            params.stream().map(McpMirrorDomain::boundParamJson).toList());
                }
                case OP_VALIDATE_TOPOLOGY -> {
                    final MirrorRelationTarget left = parseTarget(args.get("left"), "left");
                    final MirrorRelationTarget right = parseTarget(args.get("right"), "right");
                    final MirrorAxisSpec axis = parseAxis(args.get("axis"));
                    final TopologyCheckResult check = objectMirror.validateTopology(modelGuid, left, right, axis);
                    out.put("compatible", check.compatible());
                    out.put("summary", check.summary());
                    out.put("details", check.details());
                    out.put("leftVertexCount", check.leftVertexCount());
                    out.put("rightVertexCount", check.rightVertexCount());
                    out.put("leftEdgeCount", check.leftEdgeCount());
                    out.put("rightEdgeCount", check.rightEdgeCount());
                    out.put("leftTriangleCount", check.leftTriangleCount());
                    out.put("rightTriangleCount", check.rightTriangleCount());
                    out.put("unmatchedVertexCount", check.unmatchedVertexCount());
                    out.put("unmatchedEdgeCount", check.unmatchedEdgeCount());
                    out.put("vertexMapAtoB", check.vertexMapAtoB());
                }
                default -> throw new IllegalArgumentException("Unsupported mirror inspect operation: " + operation);
            }
            out.put("state", current.binding());
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!objectMirror.isAvailable()) {
                return unavailable("Object mirror relation service is unavailable.");
            }
            final var current = scope(args);
            final String modelGuid = String.valueOf(current.binding().get("modelId"));
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
            out.put("operation", operation);
            switch (operation) {
                case OP_DUPLICATE_MIRRORED -> {
                    final MirrorObjectKind kind = parseKind(args.get("kind"));
                    final String sourceGuid = McpDomainSupport.text(args.get("sourceGuid"), ID_LIMIT);
                    final String mirroredName = McpDomainSupport.text(args.get("mirroredName"), ID_LIMIT);
                    final Optional<PartId> targetPartId = parseOptionalPartId(args.get("targetPartId"));
                    final MirrorAxisSpec axis = parseAxis(args.get("axis"));
                    final List<MirrorParameterRule> rules = parseRules(args.get("parameterRules"));
                    final MirrorSyncChannels channels = parseChannels(args.get("channels"));
                    final DuplicateMirroredResult result = objectMirror.duplicateMirrored(new DuplicateMirroredRequest(
                            modelGuid, kind, sourceGuid, mirroredName, targetPartId, axis, rules, channels));
                    out.put("ok", result.succeeded());
                    out.put("message", result.message());
                    out.put("createdGuid", result.createdGuid());
                    out.put("createdId", result.createdId());
                    out.put("createdName", result.createdName());
                    out.put(
                            "resolvedParameterRules",
                            result.resolvedParameterRules().stream()
                                    .map(McpMirrorDomain::ruleJson)
                                    .toList());
                    out.put("vertexMapAtoB", result.vertexMapAtoB());
                    if (!result.succeeded()) {
                        out.put("error", "MIRROR_DUPLICATE_FAILED");
                    }
                }
                case OP_SYNC_NOW -> {
                    final MirrorRelationDefinition relation = parseRelation(modelGuid, args.get("relation"));
                    final MirrorDirection direction =
                            MirrorDirection.valueOf(McpDomainSupport.text(args.get("direction"), 64));
                    final MirrorSyncResult result = objectMirror.syncNow(relation, direction);
                    out.put("ok", result.succeeded());
                    out.put("message", result.message());
                    out.put("syncedKeyforms", result.syncedKeyforms());
                    out.put(
                            "updatedRules",
                            result.updatedRules().stream()
                                    .map(McpMirrorDomain::ruleJson)
                                    .toList());
                    if (!result.succeeded()) {
                        out.put("error", "MIRROR_SYNC_FAILED");
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported mirror apply operation: " + operation);
            }
            out.put("state", context.get().binding());
            return envelope(out);
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> readArtMeshMirror() {
        try {
            if (!artMeshMirror.isAvailable()) {
                return unavailable("ArtMesh mirror service is unavailable.");
            }
            return envelope(Map.of(
                    "ok", true,
                    "enabled", artMeshMirror.isEnabled(),
                    "nativeMirrorActive", artMeshMirror.nativeMirrorActive()));
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private Map<String, Object> controlArtMeshMirror(final Map<String, Object> args) {
        try {
            if (!artMeshMirror.isAvailable()) {
                return unavailable("ArtMesh mirror service is unavailable.");
            }
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            switch (operation) {
                case OP_SET_ENABLED -> {
                    if (!(args.get("enabled") instanceof Boolean enabled)) {
                        throw new IllegalArgumentException("enabled must be a boolean");
                    }
                    artMeshMirror.setEnabled(enabled);
                }
                case OP_RESET_AXIS -> artMeshMirror.resetAxis();
                default -> throw new IllegalArgumentException("Unsupported ArtMesh mirror operation: " + operation);
            }
            return envelope(Map.of(
                    "ok",
                    true,
                    "operation",
                    operation,
                    "enabled",
                    artMeshMirror.isEnabled(),
                    "nativeMirrorActive",
                    artMeshMirror.nativeMirrorActive()));
        } catch (RuntimeException failure) {
            return errorEnvelope(failure);
        }
    }

    private McpStoredAuthoringDomain.Context scope(final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new McpDomainSupport.Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
        return current;
    }

    private static MirrorObjectKind parseKind(final Object raw) {
        return MirrorObjectKind.valueOf(McpDomainSupport.text(raw, 64));
    }

    private static MirrorRelationTarget parseTarget(final Object raw, final String field) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object");
        }
        final MirrorObjectKind kind = parseKind(map.get("kind"));
        final String guid = McpDomainSupport.text(map.get("objectGuid"), ID_LIMIT);
        final String objectId = map.get("objectId") instanceof String s ? s : "";
        final String displayName = map.get("displayName") instanceof String s ? s : objectId;
        return new MirrorRelationTarget(kind, guid, objectId, displayName);
    }

    private static MirrorAxisSpec parseAxis(final Object raw) {
        if (raw == null) {
            return MirrorAxisSpec.canvasVertical();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("axis must be an object");
        }
        final MirrorAxisMode mode = MirrorAxisMode.valueOf(McpDomainSupport.text(map.get("mode"), 64));
        final float pivotX = map.containsKey("pivotX") ? (float) McpDomainSupport.number(map.get("pivotX")) : 0.0f;
        final float pivotY = map.containsKey("pivotY") ? (float) McpDomainSupport.number(map.get("pivotY")) : 0.0f;
        final double defaultAngle = (mode == MirrorAxisMode.CANVAS_Y_ZERO || mode == MirrorAxisMode.OBJECT_MIDPOINT_Y)
                ? MirrorAxisSpec.canvasHorizontal().angleRadians()
                : MirrorAxisSpec.canvasVertical().angleRadians();
        final double angleRadians =
                map.containsKey("angleRadians") ? McpDomainSupport.number(map.get("angleRadians")) : defaultAngle;
        final boolean mirrorPosition =
                !map.containsKey("mirrorPosition") || Boolean.TRUE.equals(map.get("mirrorPosition"));
        return new MirrorAxisSpec(mode, pivotX, pivotY, angleRadians, mirrorPosition);
    }

    private static List<MirrorParameterRule> parseRules(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("parameterRules must be an array");
        }
        final List<MirrorParameterRule> rules = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("parameterRule must be an object");
            }
            final String sourceId = McpDomainSupport.text(map.get("sourceParameterId"), ID_LIMIT);
            final String targetId = map.get("targetParameterId") instanceof String s ? s : "";
            final MirrorParameterMode mode = MirrorParameterMode.valueOf(McpDomainSupport.text(map.get("mode"), 64));
            final boolean invertValues = Boolean.TRUE.equals(map.get("invertValues"));
            final String newName = map.get("newParameterName") instanceof String s ? s : "";
            final float newMin =
                    map.containsKey("newMinValue") ? (float) McpDomainSupport.number(map.get("newMinValue")) : 0.0f;
            final float newDefault = map.containsKey("newDefaultValue")
                    ? (float) McpDomainSupport.number(map.get("newDefaultValue"))
                    : 0.0f;
            final float newMax =
                    map.containsKey("newMaxValue") ? (float) McpDomainSupport.number(map.get("newMaxValue")) : 1.0f;
            final boolean blendShape = Boolean.TRUE.equals(map.get("blendShape"));
            rules.add(new MirrorParameterRule(
                    sourceId, targetId, mode, invertValues, newName, newMin, newDefault, newMax, blendShape));
        }
        return List.copyOf(rules);
    }

    private static MirrorSyncChannels parseChannels(final Object raw) {
        if (raw == null) {
            return MirrorSyncChannels.all();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("channels must be an object");
        }
        return new MirrorSyncChannels(
                !map.containsKey("geometry") || Boolean.TRUE.equals(map.get("geometry")),
                !map.containsKey("opacity") || Boolean.TRUE.equals(map.get("opacity")),
                !map.containsKey("drawOrder") || Boolean.TRUE.equals(map.get("drawOrder")),
                !map.containsKey("blendShapes") || Boolean.TRUE.equals(map.get("blendShapes")));
    }

    private static Optional<PartId> parseOptionalPartId(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String s) || s.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new PartId(McpDomainSupport.text(s, ID_LIMIT)));
    }

    private static MirrorRelationDefinition parseRelation(final String modelGuid, final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("relation must be an object");
        }
        final String relationId = McpDomainSupport.text(map.get("relationId"), ID_LIMIT);
        final String displayName = McpDomainSupport.text(map.get("displayName"), ID_LIMIT);
        final MirrorObjectKind kind = parseKind(map.get("kind"));
        final String leftGuid = McpDomainSupport.text(map.get("leftGuid"), ID_LIMIT);
        final String rightGuid = McpDomainSupport.text(map.get("rightGuid"), ID_LIMIT);
        final String leftId = map.get("leftId") instanceof String s ? s : "";
        final String rightId = map.get("rightId") instanceof String s ? s : "";
        final Optional<PartId> parentPartId = parseOptionalPartId(map.get("parentPartId"));
        final MirrorAxisSpec axis = parseAxis(map.get("axis"));
        final List<Integer> vertexMap = parseVertexMap(map.get("vertexMapAtoB"));
        final List<MirrorParameterRule> rules = parseRules(map.get("parameterRules"));
        final MirrorDefaultParamPolicy policy = map.containsKey("defaultParamPolicy")
                ? MirrorDefaultParamPolicy.valueOf(McpDomainSupport.text(map.get("defaultParamPolicy"), 64))
                : MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME;
        final boolean invertNew = Boolean.TRUE.equals(map.get("defaultInvertNewParams"));
        final MirrorSyncChannels channels = parseChannels(map.get("channels"));
        return new MirrorRelationDefinition(
                relationId,
                modelGuid,
                displayName,
                kind,
                leftGuid,
                rightGuid,
                leftId,
                rightId,
                parentPartId,
                axis,
                vertexMap,
                rules,
                policy,
                invertNew,
                channels,
                false);
    }

    private static List<Integer> parseVertexMap(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("vertexMapAtoB must be an array of integers");
        }
        final List<Integer> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final int index = McpDomainSupport.integer(item);
            if (index < 0) {
                throw new IllegalArgumentException("vertexMapAtoB entries must be non-negative");
            }
            out.add(index);
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> targetJson(final MirrorRelationTarget target) {
        return Map.of(
                "kind", target.kind().name(),
                "objectGuid", target.objectGuid(),
                "objectId", target.objectId(),
                "displayName", target.displayName());
    }

    private static Map<String, Object> boundParamJson(final MirrorBoundParameterInfo info) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("parameterId", info.parameterId());
        out.put("parameterGuid", info.parameterGuid());
        out.put("name", info.name());
        out.put("minValue", (double) info.minValue());
        out.put("defaultValue", (double) info.defaultValue());
        out.put("maxValue", (double) info.maxValue());
        out.put("blendShape", info.blendShape());
        out.put("keyValues", info.keyValues().stream().map(Float::doubleValue).toList());
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> ruleJson(final MirrorParameterRule rule) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("sourceParameterId", rule.sourceParameterId());
        out.put("targetParameterId", rule.targetParameterId());
        out.put("mode", rule.mode().name());
        out.put("invertValues", rule.invertValues());
        out.put("newParameterName", rule.newParameterName());
        out.put("newMinValue", (double) rule.newMinValue());
        out.put("newDefaultValue", (double) rule.newDefaultValue());
        out.put("newMaxValue", (double) rule.newMaxValue());
        out.put("blendShape", rule.blendShape());
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> unavailable(final String message) {
        return envelope(Map.of("ok", false, "error", "UNAVAILABLE", "message", message));
    }

    private static Map<String, Object> errorEnvelope(final RuntimeException failure) {
        final String code = McpDomainSupport.errorCode(failure, "MIRROR_FAILED");
        final String message = failure.getMessage() == null ? code : failure.getMessage();
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }
}
