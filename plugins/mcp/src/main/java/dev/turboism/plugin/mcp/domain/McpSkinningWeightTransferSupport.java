package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyRowPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyWeightRowException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GlueCleanupSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GlueTransferSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferResult;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Schema definitions, argument parsers, and execution handlers for skinning weight transfer and cleanup MCP tools. */
final class McpSkinningWeightTransferSupport {

    private static final String OK = "ok";
    private static final String AVAILABILITY = "availability";
    private static final String AVAILABLE = "AVAILABLE";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String OUTCOME = "outcome";
    private static final String CODE = "code";
    private static final String MESSAGE = "message";
    private static final String STATE = "state";
    private static final String POST_STATE = "postState";
    private static final String EXPECTED_STATE = "expectedState";
    private static final String SOURCE_ART_MESH_ID = "sourceArtMeshId";
    private static final String TARGET_ART_MESH_ID = "targetArtMeshId";
    private static final String ART_MESH_ID = "artMeshId";
    private static final String MODE = "mode";
    private static final String GEOMETRY_SPACE = "geometrySpace";
    private static final String TOLERANCE = "tolerance";
    private static final String MIRROR_AXIS = "mirrorAxis";
    private static final String GLUE_MAPPING = "glueMapping";
    private static final String TARGET_GLUE_IDS = "targetGlueIds";
    private static final String VERTEX_INDICES = "vertexIndices";
    private static final String CLEANUP = "cleanup";
    private static final String MAX_INFLUENCES = "maxInfluences";
    private static final String CUTOFF = "cutoff";
    private static final String RESTRICT_TO_GLUE_IDS = "restrictToGlueIds";
    private static final String EMPTY_ROW_POLICY = "emptyRowPolicy";
    private static final String DRY_RUN = "dryRun";
    private static final String APPLIED = "applied";
    private static final String TOTAL_TARGET_VERTICES = "totalTargetVertices";
    private static final String MATCHED_VERTICES = "matchedVertices";
    private static final String UNMATCHED_VERTICES = "unmatchedVertices";
    private static final String UNMATCHED_VERTEX_INDICES = "unmatchedVertexIndices";
    private static final String UNMATCHED_INDICES_TRUNCATED = "unmatchedIndicesTruncated";
    private static final String GLUE_IDS = "glueIds";
    private static final String UPDATED_GLUE_IDS = "updatedGlueIds";
    private static final String CREATED_GLUE_IDS = "createdGlueIds";
    private static final String GLUE_SUMMARIES = "glueSummaries";
    private static final String TOTAL_CHANGED_BINDINGS = "totalChangedBindings";
    private static final String TOTAL_VERTICES_INSPECTED = "totalVerticesInspected";
    private static final String MODIFIED_VERTICES = "modifiedVertices";
    private static final String FALLBACK_VERTICES = "fallbackVertices";
    private static final String TOTAL_REMOVED_BINDINGS = "totalRemovedBindings";
    private static final String TOTAL_RENORMALIZED_BINDINGS = "totalRenormalizedBindings";
    private static final String OFFENDING_VERTEX_INDICES = "offendingVertexIndices";

    private static final String CODE_OK = "OK";
    private static final String CODE_INVALID = "INVALID_ARGUMENT";
    private static final String CODE_REJECTED_STALE = "REJECTED_STALE";
    private static final String CODE_BUDGET_EXCEEDED = "BUDGET_EXCEEDED";
    private static final String CODE_EMPTY_WEIGHT_ROW = "EMPTY_WEIGHT_ROW";
    private static final String CODE_NOT_FOUND = "NOT_FOUND";
    private static final String CODE_DENIED = "PERMISSION_DENIED";
    private static final String CODE_UNKNOWN = "OUTCOME_UNKNOWN";

    private McpSkinningWeightTransferSupport() {}

    static Map<String, Object> previewDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(SOURCE_ART_MESH_ID, id()),
                        entry(TARGET_ART_MESH_ID, id()),
                        entry(MODE, enumSchema(List.of("INTERPOLATE", "NEAREST", "TOPOLOGY"))),
                        entry(GEOMETRY_SPACE, enumSchema(List.of("SOURCE", "CURRENT_KEYFORM"))),
                        entry(TOLERANCE, numberSchema()),
                        entry(MIRROR_AXIS, numberSchema()),
                        entry(GLUE_MAPPING, Map.of("type", "object", "additionalProperties", id())),
                        entry(TARGET_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(CLEANUP, cleanupOptionsSchema())),
                List.of(SOURCE_ART_MESH_ID, TARGET_ART_MESH_ID, MODE));
        return properties(
                entry("name", McpSkinningDomain.TRANSFER_WEIGHTS_PREVIEW),
                entry("title", "Preview cross-ArtMesh skinning weight transfer"),
                entry(
                        "description",
                        "Read-only preview of cross-ArtMesh Glue weight transfer using INTERPOLATE (2D barycentric), "
                                + "NEAREST (with tolerance), or TOPOLOGY sampling with optional mirrorAxis, "
                                + "glueMapping, vertexIndices, and post-transfer cleanup. Produces zero model writes "
                                + "and returns bounded coverage statistics and state token for apply."),
                entry("inputSchema", input),
                entry("outputSchema", transferOutputSchema(false)),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                true,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                true,
                                "openWorldHint",
                                false)));
    }

    static Map<String, Object> applyDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(SOURCE_ART_MESH_ID, id()),
                        entry(TARGET_ART_MESH_ID, id()),
                        entry(MODE, enumSchema(List.of("INTERPOLATE", "NEAREST", "TOPOLOGY"))),
                        entry(GEOMETRY_SPACE, enumSchema(List.of("SOURCE", "CURRENT_KEYFORM"))),
                        entry(TOLERANCE, numberSchema()),
                        entry(MIRROR_AXIS, numberSchema()),
                        entry(GLUE_MAPPING, Map.of("type", "object", "additionalProperties", id())),
                        entry(TARGET_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(CLEANUP, cleanupOptionsSchema()),
                        entry(EXPECTED_STATE, McpExpectedState.schema())),
                List.of(SOURCE_ART_MESH_ID, TARGET_ART_MESH_ID, MODE, EXPECTED_STATE));
        return properties(
                entry("name", McpSkinningDomain.TRANSFER_WEIGHTS_APPLY),
                entry("title", "Apply cross-ArtMesh skinning weight transfer"),
                entry(
                        "description",
                        "Transfers Glue skinning weights from a source ArtMesh to a target ArtMesh inside a single "
                                + "native Undo group. Requires expectedState for compare-and-swap safety. Supports "
                                + "INTERPOLATE, NEAREST, and TOPOLOGY modes, mirrorAxis, glueMapping, vertexIndices, "
                                + "and optional post-transfer cleanup."),
                entry("inputSchema", input),
                entry("outputSchema", transferOutputSchema(true)),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                false,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                false,
                                "openWorldHint",
                                false)));
    }

    static Map<String, Object> cleanupDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(ART_MESH_ID, id()),
                        entry(MAX_INFLUENCES, Map.of("type", "integer", "minimum", 1)),
                        entry(CUTOFF, Map.of("type", "number", "minimum", 0.0, "maximum", 1.0)),
                        entry(RESTRICT_TO_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(EMPTY_ROW_POLICY, enumSchema(List.of("KEEP_DOMINANT", "REJECT"))),
                        entry(DRY_RUN, booleanSchema()),
                        entry(EXPECTED_STATE, McpExpectedState.schema())),
                List.of(ART_MESH_ID, MAX_INFLUENCES, CUTOFF));
        return properties(
                entry("name", McpSkinningDomain.CLEANUP_WEIGHTS),
                entry("title", "Clean up ArtMesh skinning weights"),
                entry(
                        "description",
                        "Prunes and deterministically renormalizes Glue weights on an ArtMesh by maxInfluences and "
                                + "cutoff threshold, with optional restrictToGlueIds, vertexIndices, emptyRowPolicy "
                                + "(KEEP_DOMINANT or REJECT), and dryRun preview mode. Writes require expectedState "
                                + "and execute in one native Undo group."),
                entry("inputSchema", input),
                entry("outputSchema", cleanupOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                false,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                false,
                                "openWorldHint",
                                false)));
    }

    static Map<String, Object> previewTransfer(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightTransferRequest request;
        try {
            request = parseTransferRequest(arguments);
        } catch (IllegalArgumentException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism));
        }
        try {
            final WeightTransferPreview preview =
                    cubism.skinningWeightTransfer().previewWeightTransfer(request);
            return envelope(transferSuccessPayload(
                    false,
                    "PREVIEWED",
                    "Previewed skinning weight transfer",
                    captureState(cubism),
                    preview,
                    List.of(),
                    List.of(),
                    false));
        } catch (BudgetExceededException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_BUDGET_EXCEEDED, safeMsg(failure), captureState(cubism));
        } catch (EmptyWeightRowException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_EMPTY_WEIGHT_ROW, safeMsg(failure), captureState(cubism));
        } catch (NoSuchElementException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_NOT_FOUND, safeMsg(failure), captureState(cubism));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_DENIED, safeMsg(failure), captureState(cubism));
        } catch (UnsupportedOperationException failure) {
            return transferFailure(false, UNAVAILABLE, UNAVAILABLE, safeMsg(failure), captureState(cubism));
        } catch (IllegalArgumentException failure) {
            return transferFailure(false, "NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism));
        } catch (RuntimeException failure) {
            return transferFailure(false, CODE_UNKNOWN, CODE_UNKNOWN, safeMsg(failure), captureState(cubism));
        }
    }

    static Map<String, Object> applyTransfer(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightTransferRequest request;
        try {
            request = parseTransferRequest(arguments);
        } catch (IllegalArgumentException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism));
        }
        try {
            McpExpectedState.verify(cubism, arguments.get(EXPECTED_STATE));
        } catch (McpExpectedState.ValidationException failure) {
            if ("STALE_STATE".equals(failure.code())) {
                return transferFailure(
                        true, CODE_REJECTED_STALE, CODE_REJECTED_STALE, safeMsg(failure), captureState(cubism));
            }
            final String outcome = CODE_INVALID.equals(failure.code()) ? "NOT_APPLIED" : UNAVAILABLE;
            return transferFailure(true, outcome, failure.code(), safeMsg(failure), captureState(cubism));
        }
        try {
            final SkinningWeightTransferService service = McpTransactionDomain.isInTransaction()
                    ? SkinningWeightTransferService.forModel(cubism.model().active())
                    : cubism.skinningWeightTransfer();
            final WeightTransferResult applied = service.applyWeightTransfer(request);
            return envelope(transferSuccessPayload(
                    true,
                    applied.applied() ? "APPLIED" : "NO_CHANGE",
                    applied.applied() ? "Applied skinning weight transfer" : "No weight changes required",
                    captureState(cubism),
                    applied.summary(),
                    applied.updatedGlueIds(),
                    applied.createdGlueIds(),
                    applied.applied()));
        } catch (BudgetExceededException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_BUDGET_EXCEEDED, safeMsg(failure), captureState(cubism));
        } catch (EmptyWeightRowException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_EMPTY_WEIGHT_ROW, safeMsg(failure), captureState(cubism));
        } catch (NoSuchElementException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_NOT_FOUND, safeMsg(failure), captureState(cubism));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_DENIED, safeMsg(failure), captureState(cubism));
        } catch (UnsupportedOperationException failure) {
            return transferFailure(true, UNAVAILABLE, UNAVAILABLE, safeMsg(failure), captureState(cubism));
        } catch (IllegalArgumentException failure) {
            return transferFailure(true, "NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism));
        } catch (RuntimeException failure) {
            return transferFailure(true, CODE_UNKNOWN, CODE_UNKNOWN, safeMsg(failure), captureState(cubism));
        }
    }

    static Map<String, Object> cleanupWeights(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightCleanupRequest request;
        try {
            request = parseCleanupRequest(arguments);
        } catch (IllegalArgumentException failure) {
            return cleanupFailure("NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism), List.of());
        }
        if (!request.dryRun() || arguments.containsKey(EXPECTED_STATE)) {
            try {
                McpExpectedState.verify(cubism, arguments.get(EXPECTED_STATE));
            } catch (McpExpectedState.ValidationException failure) {
                if ("STALE_STATE".equals(failure.code())) {
                    return cleanupFailure(
                            CODE_REJECTED_STALE,
                            CODE_REJECTED_STALE,
                            safeMsg(failure),
                            captureState(cubism),
                            List.of());
                }
                final String outcome = CODE_INVALID.equals(failure.code()) ? "NOT_APPLIED" : UNAVAILABLE;
                return cleanupFailure(outcome, failure.code(), safeMsg(failure), captureState(cubism), List.of());
            }
        }
        try {
            final SkinningWeightTransferService service = (!request.dryRun() && McpTransactionDomain.isInTransaction())
                    ? SkinningWeightTransferService.forModel(cubism.model().active())
                    : cubism.skinningWeightTransfer();
            final WeightCleanupResult result = service.cleanupWeights(request);
            final String outcome = result.dryRun() ? "PREVIEWED" : (result.applied() ? "APPLIED" : "NO_CHANGE");
            final String message = result.dryRun()
                    ? "Previewed skinning weight cleanup"
                    : (result.applied() ? "Cleaned skinning weights" : "No weight cleanup changes required");
            return envelope(cleanupSuccessPayload(outcome, message, captureState(cubism), result));
        } catch (BudgetExceededException failure) {
            return cleanupFailure(
                    "NOT_APPLIED", CODE_BUDGET_EXCEEDED, safeMsg(failure), captureState(cubism), List.of());
        } catch (EmptyWeightRowException failure) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_EMPTY_WEIGHT_ROW,
                    safeMsg(failure),
                    captureState(cubism),
                    failure.offendingVertexIndices());
        } catch (NoSuchElementException failure) {
            return cleanupFailure("NOT_APPLIED", CODE_NOT_FOUND, safeMsg(failure), captureState(cubism), List.of());
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return cleanupFailure("NOT_APPLIED", CODE_DENIED, safeMsg(failure), captureState(cubism), List.of());
        } catch (UnsupportedOperationException failure) {
            return cleanupFailure(UNAVAILABLE, UNAVAILABLE, safeMsg(failure), captureState(cubism), List.of());
        } catch (IllegalArgumentException failure) {
            return cleanupFailure("NOT_APPLIED", CODE_INVALID, safeMsg(failure), captureState(cubism), List.of());
        } catch (RuntimeException failure) {
            return cleanupFailure(CODE_UNKNOWN, CODE_UNKNOWN, safeMsg(failure), captureState(cubism), List.of());
        }
    }

    private static WeightTransferRequest parseTransferRequest(final Map<String, Object> arguments) {
        if (arguments == null) {
            throw new IllegalArgumentException("arguments must not be null");
        }
        final String sourceId = requireNonBlankString(arguments, SOURCE_ART_MESH_ID);
        final String targetId = requireNonBlankString(arguments, TARGET_ART_MESH_ID);
        final TransferMode mode = parseEnum(arguments.get(MODE), TransferMode.class, MODE, true);
        final GeometrySpace space = arguments.containsKey(GEOMETRY_SPACE) && arguments.get(GEOMETRY_SPACE) != null
                ? parseEnum(arguments.get(GEOMETRY_SPACE), GeometrySpace.class, GEOMETRY_SPACE, true)
                : GeometrySpace.SOURCE;
        final Optional<Float> tolerance = parseOptionalFloat(arguments.get(TOLERANCE), TOLERANCE);
        final Optional<Float> mirrorAxis = parseOptionalFloat(arguments.get(MIRROR_AXIS), MIRROR_AXIS);
        final Map<String, String> glueMapping = parseOptionalStringMap(arguments.get(GLUE_MAPPING), GLUE_MAPPING);
        final List<String> targetGlueIds = parseOptionalStringList(arguments.get(TARGET_GLUE_IDS), TARGET_GLUE_IDS);
        final List<Integer> vertexIndices = parseOptionalIntList(arguments.get(VERTEX_INDICES), VERTEX_INDICES);
        final Optional<WeightCleanupOptions> cleanup = parseOptionalCleanup(arguments.get(CLEANUP));
        return new WeightTransferRequest(
                sourceId,
                targetId,
                mode,
                space,
                tolerance,
                mirrorAxis,
                glueMapping,
                targetGlueIds,
                vertexIndices,
                cleanup);
    }

    private static WeightCleanupRequest parseCleanupRequest(final Map<String, Object> arguments) {
        if (arguments == null) {
            throw new IllegalArgumentException("arguments must not be null");
        }
        final String artMeshId = requireNonBlankString(arguments, ART_MESH_ID);
        final WeightCleanupOptions options = parseCleanupOptionsMap(arguments);
        final boolean dryRun = parseOptionalBoolean(arguments.get(DRY_RUN), DRY_RUN, false);
        return new WeightCleanupRequest(artMeshId, options, dryRun);
    }

    private static Optional<WeightCleanupOptions> parseOptionalCleanup(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("cleanup must be an object");
        }
        final Map<String, Object> checked = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("cleanup contains non-string key");
            }
            checked.put(key, entry.getValue());
        }
        return Optional.of(parseCleanupOptionsMap(checked));
    }

    private static WeightCleanupOptions parseCleanupOptionsMap(final Map<String, Object> map) {
        final int maxInfluences = requireWholeInt(map.get(MAX_INFLUENCES), MAX_INFLUENCES);
        final float cutoff = requireFiniteFloat(map.get(CUTOFF), CUTOFF);
        final List<String> restrict = parseOptionalStringList(map.get(RESTRICT_TO_GLUE_IDS), RESTRICT_TO_GLUE_IDS);
        final List<Integer> vertices = parseOptionalIntList(map.get(VERTEX_INDICES), VERTEX_INDICES);
        final EmptyRowPolicy policy = map.containsKey(EMPTY_ROW_POLICY) && map.get(EMPTY_ROW_POLICY) != null
                ? parseEnum(map.get(EMPTY_ROW_POLICY), EmptyRowPolicy.class, EMPTY_ROW_POLICY, true)
                : EmptyRowPolicy.KEEP_DOMINANT;
        return new WeightCleanupOptions(maxInfluences, cutoff, restrict, vertices, policy);
    }

    private static Map<String, Object> transferSuccessPayload(
            final boolean isWrite,
            final String outcome,
            final String message,
            final Map<String, Object> stateMap,
            final WeightTransferPreview preview,
            final List<String> updatedGlueIds,
            final List<String> createdGlueIds,
            final boolean applied) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put(OK, true);
        out.put(AVAILABILITY, AVAILABLE);
        out.put(OUTCOME, outcome);
        out.put(CODE, CODE_OK);
        out.put(MESSAGE, message);
        out.put(isWrite ? POST_STATE : STATE, stateMap);
        out.put(SOURCE_ART_MESH_ID, preview.sourceArtMeshId());
        out.put(TARGET_ART_MESH_ID, preview.targetArtMeshId());
        out.put(MODE, preview.mode().name());
        out.put(GEOMETRY_SPACE, preview.geometrySpace().name());
        out.put(TOTAL_TARGET_VERTICES, preview.totalTargetVertices());
        out.put(MATCHED_VERTICES, preview.matchedVertices());
        out.put(UNMATCHED_VERTICES, preview.unmatchedVertices());
        out.put(UNMATCHED_VERTEX_INDICES, preview.unmatchedVertexIndices());
        out.put(UNMATCHED_INDICES_TRUNCATED, preview.unmatchedIndicesTruncated());
        out.put(GLUE_IDS, preview.affectedGlueIds());
        if (isWrite) {
            out.put(APPLIED, applied);
            out.put(UPDATED_GLUE_IDS, updatedGlueIds);
            out.put(CREATED_GLUE_IDS, createdGlueIds);
        }
        out.put(GLUE_SUMMARIES, projectTransferSummaries(preview.glueSummaries()));
        out.put(TOTAL_CHANGED_BINDINGS, preview.totalChangedBindings());
        return out;
    }

    private static Map<String, Object> transferFailure(
            final boolean isWrite,
            final String outcome,
            final String code,
            final String message,
            final Map<String, Object> stateMap) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put(OK, false);
        out.put(AVAILABILITY, UNAVAILABLE.equals(code) ? UNAVAILABLE : AVAILABLE);
        out.put(OUTCOME, outcome);
        out.put(CODE, code);
        out.put(MESSAGE, message);
        out.put(isWrite ? POST_STATE : STATE, stateMap);
        out.put(SOURCE_ART_MESH_ID, "");
        out.put(TARGET_ART_MESH_ID, "");
        out.put(MODE, "");
        out.put(GEOMETRY_SPACE, "");
        out.put(TOTAL_TARGET_VERTICES, 0);
        out.put(MATCHED_VERTICES, 0);
        out.put(UNMATCHED_VERTICES, 0);
        out.put(UNMATCHED_VERTEX_INDICES, List.of());
        out.put(UNMATCHED_INDICES_TRUNCATED, false);
        out.put(GLUE_IDS, List.of());
        if (isWrite) {
            out.put(APPLIED, false);
            out.put(UPDATED_GLUE_IDS, List.of());
            out.put(CREATED_GLUE_IDS, List.of());
        }
        out.put(GLUE_SUMMARIES, List.of());
        out.put(TOTAL_CHANGED_BINDINGS, 0);
        return envelope(out);
    }

    private static Map<String, Object> cleanupSuccessPayload(
            final String outcome,
            final String message,
            final Map<String, Object> stateMap,
            final WeightCleanupResult result) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put(OK, true);
        out.put(AVAILABILITY, AVAILABLE);
        out.put(OUTCOME, outcome);
        out.put(CODE, CODE_OK);
        out.put(MESSAGE, message);
        out.put(POST_STATE, stateMap);
        out.put(ART_MESH_ID, result.artMeshId());
        out.put(DRY_RUN, result.dryRun());
        out.put(APPLIED, result.applied());
        out.put(TOTAL_VERTICES_INSPECTED, result.totalVerticesInspected());
        out.put(MODIFIED_VERTICES, result.modifiedVertices());
        out.put(FALLBACK_VERTICES, result.fallbackVertices());
        out.put(GLUE_IDS, result.affectedGlueIds());
        out.put(GLUE_SUMMARIES, projectCleanupSummaries(result.glueSummaries()));
        out.put(TOTAL_REMOVED_BINDINGS, result.totalRemovedBindings());
        out.put(TOTAL_RENORMALIZED_BINDINGS, result.totalRenormalizedBindings());
        out.put(OFFENDING_VERTEX_INDICES, List.of());
        return out;
    }

    private static Map<String, Object> cleanupFailure(
            final String outcome,
            final String code,
            final String message,
            final Map<String, Object> stateMap,
            final List<Integer> offendingVertices) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put(OK, false);
        out.put(AVAILABILITY, UNAVAILABLE.equals(code) ? UNAVAILABLE : AVAILABLE);
        out.put(OUTCOME, outcome);
        out.put(CODE, code);
        out.put(MESSAGE, message);
        out.put(POST_STATE, stateMap);
        out.put(ART_MESH_ID, "");
        out.put(DRY_RUN, false);
        out.put(APPLIED, false);
        out.put(TOTAL_VERTICES_INSPECTED, 0);
        out.put(MODIFIED_VERTICES, 0);
        out.put(FALLBACK_VERTICES, 0);
        out.put(GLUE_IDS, List.of());
        out.put(GLUE_SUMMARIES, List.of());
        out.put(TOTAL_REMOVED_BINDINGS, 0);
        out.put(TOTAL_RENORMALIZED_BINDINGS, 0);
        out.put(OFFENDING_VERTEX_INDICES, offendingVertices);
        return envelope(out);
    }

    private static List<Map<String, Object>> projectTransferSummaries(final List<GlueTransferSummary> summaries) {
        final ArrayList<Map<String, Object>> projected = new ArrayList<>(summaries.size());
        for (GlueTransferSummary s : summaries) {
            projected.add(properties(
                    entry("sourceGlueId", s.sourceGlueId()),
                    entry("targetGlueId", s.targetGlueId()),
                    entry("createNew", s.createNew()),
                    entry("bindingCountBefore", s.bindingCountBefore()),
                    entry("bindingCountAfter", s.bindingCountAfter()),
                    entry("changedBindings", s.changedBindings())));
        }
        return List.copyOf(projected);
    }

    private static List<Map<String, Object>> projectCleanupSummaries(final List<GlueCleanupSummary> summaries) {
        final ArrayList<Map<String, Object>> projected = new ArrayList<>(summaries.size());
        for (GlueCleanupSummary s : summaries) {
            projected.add(properties(
                    entry("glueId", s.glueId()),
                    entry("bindingCountBefore", s.bindingCountBefore()),
                    entry("bindingCountAfter", s.bindingCountAfter()),
                    entry("removedBindings", s.removedBindings()),
                    entry("renormalizedBindings", s.renormalizedBindings())));
        }
        return List.copyOf(projected);
    }

    private static Map<String, Object> cleanupOptionsSchema() {
        return object(
                properties(
                        entry(MAX_INFLUENCES, Map.of("type", "integer", "minimum", 1)),
                        entry(CUTOFF, Map.of("type", "number", "minimum", 0.0, "maximum", 1.0)),
                        entry(RESTRICT_TO_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(EMPTY_ROW_POLICY, enumSchema(List.of("KEEP_DOMINANT", "REJECT")))),
                List.of(MAX_INFLUENCES, CUTOFF));
    }

    private static Map<String, Object> transferOutputSchema(final boolean isWrite) {
        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put(OK, booleanSchema());
        props.put(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE)));
        props.put(OUTCOME, stringSchema());
        props.put(CODE, stringSchema());
        props.put(MESSAGE, stringSchema());
        props.put(isWrite ? POST_STATE : STATE, McpExpectedState.schema());
        props.put(SOURCE_ART_MESH_ID, stringSchema());
        props.put(TARGET_ART_MESH_ID, stringSchema());
        props.put(MODE, stringSchema());
        props.put(GEOMETRY_SPACE, stringSchema());
        props.put(TOTAL_TARGET_VERTICES, Map.of("type", "integer"));
        props.put(MATCHED_VERTICES, Map.of("type", "integer"));
        props.put(UNMATCHED_VERTICES, Map.of("type", "integer"));
        props.put(UNMATCHED_VERTEX_INDICES, array(Map.of("type", "integer")));
        props.put(UNMATCHED_INDICES_TRUNCATED, booleanSchema());
        props.put(GLUE_IDS, array(stringSchema()));
        if (isWrite) {
            props.put(APPLIED, booleanSchema());
            props.put(UPDATED_GLUE_IDS, array(stringSchema()));
            props.put(CREATED_GLUE_IDS, array(stringSchema()));
        }
        props.put(
                GLUE_SUMMARIES,
                array(object(properties(
                        entry("sourceGlueId", stringSchema()),
                        entry("targetGlueId", stringSchema()),
                        entry("createNew", booleanSchema()),
                        entry("bindingCountBefore", Map.of("type", "integer")),
                        entry("bindingCountAfter", Map.of("type", "integer")),
                        entry("changedBindings", Map.of("type", "integer"))))));
        props.put(TOTAL_CHANGED_BINDINGS, Map.of("type", "integer"));
        return object(props);
    }

    private static Map<String, Object> cleanupOutputSchema() {
        final LinkedHashMap<String, Object> props = new LinkedHashMap<>();
        props.put(OK, booleanSchema());
        props.put(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE)));
        props.put(OUTCOME, stringSchema());
        props.put(CODE, stringSchema());
        props.put(MESSAGE, stringSchema());
        props.put(POST_STATE, McpExpectedState.schema());
        props.put(ART_MESH_ID, stringSchema());
        props.put(DRY_RUN, booleanSchema());
        props.put(APPLIED, booleanSchema());
        props.put(TOTAL_VERTICES_INSPECTED, Map.of("type", "integer"));
        props.put(MODIFIED_VERTICES, Map.of("type", "integer"));
        props.put(FALLBACK_VERTICES, Map.of("type", "integer"));
        props.put(GLUE_IDS, array(stringSchema()));
        props.put(
                GLUE_SUMMARIES,
                array(object(properties(
                        entry("glueId", stringSchema()),
                        entry("bindingCountBefore", Map.of("type", "integer")),
                        entry("bindingCountAfter", Map.of("type", "integer")),
                        entry("removedBindings", Map.of("type", "integer")),
                        entry("renormalizedBindings", Map.of("type", "integer"))))));
        props.put(TOTAL_REMOVED_BINDINGS, Map.of("type", "integer"));
        props.put(TOTAL_RENORMALIZED_BINDINGS, Map.of("type", "integer"));
        props.put(OFFENDING_VERTEX_INDICES, array(Map.of("type", "integer")));
        return object(props);
    }

    private static Map<String, Object> captureState(final CubismFacade cubism) {
        final McpExpectedState.Snapshot snapshot = McpExpectedState.captureOptional(cubism);
        return snapshot == null ? Map.of() : snapshot.toMap();
    }

    private static String requireNonBlankString(final Map<String, Object> map, final String field) {
        final Object raw = map.get(field);
        if (!(raw instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        return s;
    }

    private static <E extends Enum<E>> E parseEnum(
            final Object raw, final Class<E> enumType, final String field, final boolean required) {
        if (raw == null) {
            if (required) {
                throw new IllegalArgumentException(field + " is required");
            }
            return null;
        }
        if (!(raw instanceof String s) || s.isBlank()) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        try {
            return Enum.valueOf(enumType, s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Unsupported " + field + ": " + s);
        }
    }

    private static Optional<Float> parseOptionalFloat(final Object raw, final String field) {
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.of(requireFiniteFloat(raw, field));
    }

    private static float requireFiniteFloat(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(field + " must be finite");
        }
        return value;
    }

    private static int requireWholeInt(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return number.intValue();
    }

    private static boolean parseOptionalBoolean(final Object raw, final String field, final boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(field + " must be a boolean");
    }

    private static Map<String, String> parseOptionalStringMap(final Object raw, final String field) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object mapping strings to strings");
        }
        final LinkedHashMap<String, String> result = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String k)
                    || k.isBlank()
                    || !(entry.getValue() instanceof String v)
                    || v.isBlank()) {
                throw new IllegalArgumentException(field + " must contain only non-blank string entries");
            }
            result.put(k, v);
        }
        return result;
    }

    private static List<String> parseOptionalStringList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of strings");
        }
        final ArrayList<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String s) || s.isBlank()) {
                throw new IllegalArgumentException(field + " must contain only non-blank strings");
            }
            result.add(s);
        }
        return result;
    }

    private static List<Integer> parseOptionalIntList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of non-negative integers");
        }
        final ArrayList<Integer> result = new ArrayList<>(list.size());
        for (Object item : list) {
            final int v = requireWholeInt(item, field + " element");
            if (v < 0) {
                throw new IllegalArgumentException(field + " must contain only non-negative integers");
            }
            result.add(v);
        }
        return result;
    }

    private static String safeMsg(final Throwable failure) {
        final String msg = failure.getMessage();
        return (msg == null || msg.isBlank()) ? failure.getClass().getSimpleName() : msg;
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(output))),
                "structuredContent",
                output,
                "isError",
                !Boolean.TRUE.equals(output.get(OK)));
    }
}
