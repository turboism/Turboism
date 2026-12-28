package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * MCP domain exposing 2D Rotation Deformer chain IK/FK pose preview ({@value #SOLVE_PREVIEW})
 * and atomic single-Undo commit ({@value #APPLY_POSE}).
 *
 * <p>Integrates with {@link McpAuthoringSnapshotStore} compare-and-set verification,
 * {@code McpDraftDomain} staged draft preview/publish via {@link McpTransactionDomain},
 * and {@link ReviewedVersions#since(String)} ("5.0.00") version gating.</p>
 */
public final class McpRotationChainDomain {

    /** Tool name for dry-run 2D rotation chain IK/FK pose preview. */
    public static final String SOLVE_PREVIEW = "turboism.rig.rotation_chain.solve_preview";

    /** Tool name for atomic 2D rotation chain IK/FK pose commit. */
    public static final String APPLY_POSE = "turboism.rig.rotation_chain.apply_pose";

    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_CHAIN_LENGTH = 64;

    private static final Set<String> COMMON_FIELDS = Set.of(
            "documentId",
            "modelId",
            "mode",
            "chainDeformerIds",
            "snapshotIds",
            "allowHistoryAdvance",
            "writeTarget",
            "keyformCoordinates",
            "targetCanvas",
            "effectorDeformerId",
            "effectorLocalOffset",
            "bendPositive",
            "softness",
            "stretch",
            "compress",
            "mix",
            "targets");

    private static final Set<String> APPLY_FIELDS = Set.of(
            "documentId",
            "modelId",
            "mode",
            "chainDeformerIds",
            "snapshotIds",
            "allowHistoryAdvance",
            "writeTarget",
            "keyformCoordinates",
            "targetCanvas",
            "effectorDeformerId",
            "effectorLocalOffset",
            "bendPositive",
            "softness",
            "stretch",
            "compress",
            "mix",
            "targets",
            "operationId",
            "transactionLabel");

    private final CubismFacade cubism;
    private final ModelHierarchyQueryService hierarchyQuery;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpRotationChainDomain} instance.
     *
     * @param cubism Cubism editor facade
     * @param hierarchyQuery hierarchy query service (may be {@code null})
     * @param snapshots authoring snapshot store for CAS verification
     * @param execution MCP execution bridge
     * @param contextSupplier supplier for the active authoring context
     */
    public McpRotationChainDomain(
            final CubismFacade cubism,
            final ModelHierarchyQueryService hierarchyQuery,
            final McpAuthoringSnapshotStore snapshots,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.hierarchyQuery = hierarchyQuery == null ? ModelHierarchyQueryService.unavailable() : hierarchyQuery;
        this.snapshots = Objects.requireNonNull(snapshots, "snapshots");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Returns the MCP tool catalog registered by this domain.
     *
     * @return rotation chain IK/FK tool catalog
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpRotationChainSchemas.solvePreviewDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "rotation_chain_solve_preview",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Zero-Undo-pollution dry-run preview of 1-bone/2-bone 2D IK or parent-first FK rotation chain poses."))),
                        execution,
                        this::solvePreview),
                McpRegisteredTool.typed(
                        McpRotationChainSchemas.applyPoseDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.rotation-deformer.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "rotation_chain_apply_pose",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Atomic single-Undo-group commit (or ambient transaction/draft join) of solved 2D IK/FK rotation chain poses."))),
                        execution,
                        this::applyPose)));
    }

    private Map<String, Object> solvePreview(final Map<String, Object> args) {
        return handle(args, false);
    }

    private Map<String, Object> applyPose(final Map<String, Object> args) {
        return handle(args, true);
    }

    private Map<String, Object> handle(final Map<String, Object> rawArgs, final boolean writeMode) {
        try {
            final Map<String, Object> args = rawArgs == null ? Map.of() : rawArgs;
            final Set<String> allowed = writeMode ? APPLY_FIELDS : COMMON_FIELDS;
            if (!allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument field");
            }
            final String documentId = McpDomainSupport.text(args.get("documentId"), MAX_ID_LENGTH);
            final String modelId = McpDomainSupport.text(args.get("modelId"), MAX_ID_LENGTH);
            final String mode = McpDomainSupport.text(args.get("mode"), 16);
            if (!"ik".equals(mode) && !"fk".equals(mode)) {
                throw new IllegalArgumentException("mode must be 'ik' or 'fk'");
            }
            final List<DeformerId> chainIds = parseChainIds(args.get("chainDeformerIds"));
            final boolean allowHistoryAdvance = parseOptionalBoolean(args, "allowHistoryAdvance", false);

            final McpStoredAuthoringDomain.Context current = contextSupplier.get();
            if (!documentId.equals(current.binding().get("documentId"))
                    || !modelId.equals(current.binding().get("modelId"))) {
                throw new McpDomainSupport.Stale("Requested document/model is not active");
            }

            verifyCasSnapshots(args, current, allowHistoryAdvance);

            final RotationChainPoseService.WriteTargetKind writeTarget = parseWriteTarget(args.get("writeTarget"));
            final List<RotationChainPoseService.ParameterCoordinate> keyformCoords =
                    parseKeyformCoordinates(args.get("keyformCoordinates"));
            final String label = writeMode && args.containsKey("transactionLabel")
                    ? McpDomainSupport.text(args.get("transactionLabel"), 256)
                    : ("ik".equals(mode) ? "MCP rotation chain IK pose" : "MCP rotation chain FK pose");

            final RotationChainPoseService.ExecutionMode executionMode = resolveExecutionMode(writeMode);
            final RotationChainPoseService service = resolveService(current);

            final RotationChainPoseService.PoseSolveResult result = "ik".equals(mode)
                    ? service.solveIk(buildIkRequest(args, chainIds, executionMode, writeTarget, keyformCoords, label))
                    : service.solveFk(buildFkRequest(args, chainIds, executionMode, writeTarget, keyformCoords, label));

            if (result.status() == RotationChainPoseService.Status.VALIDATION_FAILED) {
                final String code = result.validation().issues().isEmpty()
                        ? "VALIDATION_FAILED"
                        : result.validation().issues().get(0).code().name();
                final Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("ok", false);
                failure.put("applied", false);
                failure.put("error", Map.of("code", code, "message", result.detail()));
                failure.put("validation", encodeValidation(result.validation()));
                return envelope(failure);
            }

            if (result.status() != RotationChainPoseService.Status.SOLVED_DRY_RUN
                    && result.status() != RotationChainPoseService.Status.APPLIED) {
                return envelope(Map.of(
                        "ok",
                        false,
                        "applied",
                        false,
                        "error",
                        Map.of("code", result.status().name(), "message", result.detail())));
            }

            final boolean effectiveApplied = writeMode && !McpTransactionDomain.isInDryRun() && result.applied();
            return envelope(encodeSuccess(mode, result, effectiveApplied));
        } catch (RuntimeException failure) {
            final String code = McpDomainSupport.errorCode(failure, writeMode ? "WRITE_FAILED" : "READ_FAILED");
            final String message =
                    failure.getMessage() == null || failure.getMessage().isBlank()
                            ? "Rotation chain pose request rejected"
                            : failure.getMessage();
            return envelope(Map.of("ok", false, "applied", false, "error", Map.of("code", code, "message", message)));
        }
    }

    private RotationChainPoseService resolveService(final McpStoredAuthoringDomain.Context current) {
        if (hierarchyQuery.isAvailable()) {
            return RotationChainPoseService.forModel(current.model(), cubism.authoringTransactions(), hierarchyQuery);
        }
        final RotationChainPoseService facadeService = cubism.rotationChainPose();
        if (facadeService != RotationChainPoseService.unavailable()) {
            return facadeService;
        }
        return RotationChainPoseService.forModel(current.model(), cubism.authoringTransactions());
    }

    private static RotationChainPoseService.ExecutionMode resolveExecutionMode(final boolean writeMode) {
        if (!writeMode) {
            return RotationChainPoseService.ExecutionMode.DRY_RUN;
        }
        if (McpTransactionDomain.isInTransaction()) {
            return RotationChainPoseService.ExecutionMode.JOIN_TRANSACTION;
        }
        return RotationChainPoseService.ExecutionMode.COMMIT;
    }

    private void verifyCasSnapshots(
            final Map<String, Object> args,
            final McpStoredAuthoringDomain.Context current,
            final boolean allowHistoryAdvance) {
        final Object rawSnapshots = args.get("snapshotIds");
        if (rawSnapshots == null) {
            return;
        }
        if (!(rawSnapshots instanceof List<?> list)) {
            throw new IllegalArgumentException("snapshotIds must be an array of snapshot IDs");
        }
        final String sessionId = McpRequestRegistry.currentSessionId();
        for (final Object rawId : list) {
            final String snapshotId = McpDomainSupport.text(rawId, 128);
            final McpAuthoringSnapshotStore.Entry entry = snapshots.get(snapshotId, sessionId);
            if (!"rotation_deformer".equals(entry.kind())
                    || !(entry.nativeSnapshot() instanceof RotationAuthoringSnapshot)) {
                throw new McpDomainSupport.Stale("Snapshot is not a rotation_deformer snapshot: " + snapshotId);
            }
            final boolean bindingValid = allowHistoryAdvance
                    ? McpDomainSupport.sameScope(entry.binding(), current.binding())
                    : entry.binding().equals(current.binding());
            if (!bindingValid) {
                throw new McpDomainSupport.Stale("Snapshot history or document binding is stale: " + snapshotId);
            }
            McpStoredSnapshotVerification.verify(entry, current, contextSupplier, allowHistoryAdvance);
        }
    }

    private static RotationChainPoseService.IkPoseRequest buildIkRequest(
            final Map<String, Object> args,
            final List<DeformerId> chainIds,
            final RotationChainPoseService.ExecutionMode executionMode,
            final RotationChainPoseService.WriteTargetKind writeTarget,
            final List<RotationChainPoseService.ParameterCoordinate> keyformCoords,
            final String label) {
        final Point2 targetCanvas = parseRequiredPoint(args.get("targetCanvas"), "targetCanvas");
        final Optional<DeformerId> effectorDeformerId = args.containsKey("effectorDeformerId")
                ? Optional.of(new DeformerId(McpDomainSupport.text(args.get("effectorDeformerId"), MAX_ID_LENGTH)))
                : Optional.empty();
        final Optional<Point2> effectorLocalOffset = args.containsKey("effectorLocalOffset")
                ? Optional.of(parseRequiredPoint(args.get("effectorLocalOffset"), "effectorLocalOffset"))
                : Optional.empty();
        final Optional<Boolean> bendPositive = args.containsKey("bendPositive")
                ? Optional.of(parseBoolean(args.get("bendPositive"), "bendPositive"))
                : Optional.empty();
        final float softness = parseOptionalFloat(args, "softness", 0.0f);
        final boolean stretch = parseOptionalBoolean(args, "stretch", false);
        final boolean compress = parseOptionalBoolean(args, "compress", false);
        final float mix = parseOptionalFloat(args, "mix", 1.0f);
        return new RotationChainPoseService.IkPoseRequest(
                chainIds,
                targetCanvas,
                effectorDeformerId,
                effectorLocalOffset,
                bendPositive,
                softness,
                stretch,
                compress,
                mix,
                executionMode,
                writeTarget,
                keyformCoords,
                label);
    }

    private static RotationChainPoseService.FkPoseRequest buildFkRequest(
            final Map<String, Object> args,
            final List<DeformerId> chainIds,
            final RotationChainPoseService.ExecutionMode executionMode,
            final RotationChainPoseService.WriteTargetKind writeTarget,
            final List<RotationChainPoseService.ParameterCoordinate> keyformCoords,
            final String label) {
        final Object rawTargets = args.get("targets");
        if (!(rawTargets instanceof List<?> list) || list.isEmpty() || list.size() > MAX_CHAIN_LENGTH) {
            throw new IllegalArgumentException("FK mode requires non-empty targets array");
        }
        final List<RotationChainPoseService.FkNodeTarget> targets = new ArrayList<>(list.size());
        for (final Object rawItem : list) {
            if (!(rawItem instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each FK target must be an object");
            }
            final DeformerId id = new DeformerId(McpDomainSupport.text(map.get("deformerId"), MAX_ID_LENGTH));
            final String spaceText = McpDomainSupport.text(map.get("space"), 16);
            final RotationChainPoseService.CoordinateSpace space;
            try {
                space = RotationChainPoseService.CoordinateSpace.valueOf(spaceText);
            } catch (IllegalArgumentException badSpace) {
                throw new IllegalArgumentException("Invalid FK space: " + spaceText);
            }
            final float angle = parseFiniteFloat(map.get("angleDegrees"), "angleDegrees");
            targets.add(new RotationChainPoseService.FkNodeTarget(id, space, angle));
        }
        return new RotationChainPoseService.FkPoseRequest(
                chainIds, targets, executionMode, writeTarget, keyformCoords, label);
    }

    // ---- Encoding -----------------------------------------------------------

    private static Map<String, Object> encodeSuccess(
            final String mode, final RotationChainPoseService.PoseSolveResult result, final boolean applied) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("applied", applied);
        out.put(
                "status",
                applied
                        ? RotationChainPoseService.Status.APPLIED.name()
                        : result.status().name());
        out.put("mode", mode);
        out.put("validation", encodeValidation(result.validation()));
        out.put(
                "nodes",
                result.nodes().stream().map(McpRotationChainDomain::encodeNode).toList());
        out.put(
                "solvedEffectorCanvas",
                result.solvedEffectorCanvas()
                        .map(p -> Map.<String, Object>of("x", p.x(), "y", p.y()))
                        .orElse(null));
        out.put("effectorResidualPx", result.effectorResidualPx());
        out.put("clamped", result.clamped());
        out.put("stretched", result.stretched());
        out.put("compressed", result.compressed());
        out.put("degenerate", result.degenerate());
        out.put("resolvedBendPositive", result.resolvedBendPositive().orElse(null));
        out.put("detail", result.detail());
        return out;
    }

    private static Map<String, Object> encodeValidation(
            final RotationChainPoseService.ChainValidationResult validation) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", validation.valid());
        out.put(
                "orderedChain",
                validation.orderedChain().stream().map(DeformerId::value).toList());
        out.put(
                "issues",
                validation.issues().stream()
                        .map(issue -> {
                            final Map<String, Object> row = new LinkedHashMap<>();
                            row.put("code", issue.code().name());
                            row.put(
                                    "deformerId",
                                    issue.deformerId().map(DeformerId::value).orElse(null));
                            row.put(
                                    "relatedDeformerId",
                                    issue.relatedDeformerId()
                                            .map(DeformerId::value)
                                            .orElse(null));
                            row.put("detail", issue.detail());
                            return row;
                        })
                        .toList());
        return out;
    }

    private static Map<String, Object> encodeNode(final RotationChainPoseService.SolvedNodePose node) {
        final RotationDeformerForm form = node.solvedForm();
        final Map<String, Object> formMap = new LinkedHashMap<>();
        formMap.put("angle", form.angle());
        formMap.put("originX", form.originX());
        formMap.put("originY", form.originY());
        formMap.put("scale", form.scale());
        formMap.put("reflectedX", form.reflectedX());
        formMap.put("reflectedY", form.reflectedY());

        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("deformerId", node.deformerId().value());
        out.put("previousAngleDegrees", node.previousAngleDegrees());
        out.put("solvedAngleDegrees", node.solvedAngleDegrees());
        out.put("previousScale", node.previousScale());
        out.put("solvedScale", node.solvedScale());
        out.put("solvedForm", formMap);
        out.put(
                "worldPivot",
                Map.of("x", node.worldPivot().x(), "y", node.worldPivot().y()));
        out.put("worldAngleDegrees", node.worldAngleDegrees());
        return out;
    }

    // ---- Argument Parsing ---------------------------------------------------

    private static List<DeformerId> parseChainIds(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > MAX_CHAIN_LENGTH) {
            throw new IllegalArgumentException("chainDeformerIds must contain 1.." + MAX_CHAIN_LENGTH + " IDs");
        }
        final List<DeformerId> ids = new ArrayList<>(list.size());
        for (final Object item : list) {
            ids.add(new DeformerId(McpDomainSupport.text(item, MAX_ID_LENGTH)));
        }
        return List.copyOf(ids);
    }

    private static RotationChainPoseService.WriteTargetKind parseWriteTarget(final Object raw) {
        if (raw == null) {
            return RotationChainPoseService.WriteTargetKind.CURRENT_POSE;
        }
        final String text = McpDomainSupport.text(raw, 32);
        try {
            return RotationChainPoseService.WriteTargetKind.valueOf(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("writeTarget must be CURRENT_POSE or ORDINARY_KEYFORM");
        }
    }

    private static List<RotationChainPoseService.ParameterCoordinate> parseKeyformCoordinates(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("keyformCoordinates must be an array");
        }
        final List<RotationChainPoseService.ParameterCoordinate> coords = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each keyformCoordinate must be an object");
            }
            coords.add(new RotationChainPoseService.ParameterCoordinate(
                    McpDomainSupport.text(map.get("parameterGuid"), MAX_ID_LENGTH),
                    parseFiniteFloat(map.get("value"), "value")));
        }
        return List.copyOf(coords);
    }

    private static Point2 parseRequiredPoint(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(label + " must be an object with x and y");
        }
        return new Point2(parseFiniteFloat(map.get("x"), label + ".x"), parseFiniteFloat(map.get("y"), label + ".y"));
    }

    private static float parseOptionalFloat(
            final Map<String, Object> args, final String key, final float defaultValue) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return defaultValue;
        }
        return parseFiniteFloat(args.get(key), key);
    }

    private static float parseFiniteFloat(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(label + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(label + " must be finite");
        }
        return value;
    }

    private static boolean parseOptionalBoolean(
            final Map<String, Object> args, final String key, final boolean defaultValue) {
        if (!args.containsKey(key) || args.get(key) == null) {
            return defaultValue;
        }
        return parseBoolean(args.get(key), key);
    }

    private static boolean parseBoolean(final Object raw, final String label) {
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(label + " must be a boolean");
        }
        return b;
    }
}
