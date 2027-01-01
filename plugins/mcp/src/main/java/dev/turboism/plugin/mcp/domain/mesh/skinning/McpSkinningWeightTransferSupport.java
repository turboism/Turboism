package dev.turboism.plugin.mcp.domain.mesh.skinning;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/** Schema, parsing, and execution helpers for MCP cross-mesh skinning weight transfer and cleanup tools. */
public final class McpSkinningWeightTransferSupport {

    private static final String OK = "ok";
    private static final String AVAILABILITY = "availability";
    private static final String AVAILABLE = "AVAILABLE";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String CODE = "code";
    private static final String OUTCOME = "outcome";
    private static final String MESSAGE = "message";
    private static final String STATE = "state";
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
    private static final String CREATE_MISSING_GLUES = "createMissingGlues";
    private static final String CLEANUP = "cleanup";
    private static final String MAX_INFLUENCES = "maxInfluences";
    private static final String CUTOFF = "cutoff";
    private static final String RESTRICT_TO_GLUE_IDS = "restrictToGlueIds";
    private static final String EMPTY_VERTEX_POLICY = "emptyVertexPolicy";
    private static final String DRY_RUN = "dryRun";
    private static final String MATCHED_VERTICES = "matchedVertices";
    private static final String UNMATCHED_VERTICES = "unmatchedVertices";
    private static final String UNMATCHED_VERTEX_INDICES = "unmatchedVertexIndices";
    private static final String UNMATCHED_VERTEX_INDICES_TRUNCATED = "unmatchedVertexIndicesTruncated";
    private static final String AFFECTED_GLUE_IDS = "affectedGlueIds";
    private static final String PLANNED_NEW_GLUE_COUNT = "plannedNewGlueCount";
    private static final String CREATED_GLUE_IDS = "createdGlueIds";
    private static final String UPDATED_BINDING_COUNT = "updatedBindingCount";
    private static final String CHANGED_WEIGHT_COUNT = "changedWeightCount";
    private static final String CHANGED = "changed";
    private static final String PROCESSED_VERTICES = "processedVertices";
    private static final String MODIFIED_VERTICES = "modifiedVertices";
    private static final String PRUNED_BINDING_COUNT = "prunedBindingCount";
    private static final String FALLBACK_VERTICES = "fallbackVertices";
    private static final String TOTAL_BINDINGS_BEFORE = "totalBindingsBefore";
    private static final String TOTAL_BINDINGS_AFTER = "totalBindingsAfter";

    private static final String CODE_OK = "OK";
    private static final String CODE_INVALID = "INVALID_ARGUMENT";
    private static final String CODE_BUDGET_EXCEEDED = "BUDGET_EXCEEDED";
    private static final String CODE_EMPTY_VERTEX_WEIGHTS = "EMPTY_VERTEX_WEIGHTS";
    private static final String CODE_REJECTED_STALE = "REJECTED_STALE";
    private static final String CODE_NOT_FOUND = "NOT_FOUND";
    private static final String CODE_DENIED = "PERMISSION_DENIED";
    private static final String CODE_UNKNOWN = "OUTCOME_UNKNOWN";

    private McpSkinningWeightTransferSupport() {}

    static Map<String, Object> previewTransfer(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightTransferRequest request;
        try {
            request = parseTransferRequest(arguments);
        } catch (IllegalArgumentException invalid) {
            return previewFailure(CODE_INVALID, invalid.getMessage(), null);
        }
        try {
            final WeightTransferPreview preview =
                    cubism.skinningWeightTransfer().previewWeightTransfer(request);
            final McpExpectedState.Snapshot snapshot = McpExpectedState.captureOptional(cubism);
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, CODE_OK),
                    entry(MESSAGE, "Previewed cross-mesh skinning weight transfer"),
                    entry(SOURCE_ART_MESH_ID, preview.sourceArtMeshId()),
                    entry(TARGET_ART_MESH_ID, preview.targetArtMeshId()),
                    entry(MODE, preview.mode().name()),
                    entry(GEOMETRY_SPACE, preview.geometrySpace().name()),
                    entry(MATCHED_VERTICES, preview.matchedVertices()),
                    entry(UNMATCHED_VERTICES, preview.unmatchedVertices()),
                    entry(UNMATCHED_VERTEX_INDICES, preview.unmatchedVertexIndices()),
                    entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, preview.unmatchedVertexIndicesTruncated()),
                    entry(AFFECTED_GLUE_IDS, preview.affectedGlueIds()),
                    entry(PLANNED_NEW_GLUE_COUNT, preview.plannedNewGlueCount()),
                    entry(UPDATED_BINDING_COUNT, preview.updatedBindingCount()),
                    entry(CHANGED_WEIGHT_COUNT, preview.changedWeightCount()),
                    entry(STATE, snapshot != null ? snapshot.toMap() : null)));
        } catch (BudgetExceededException exceeded) {
            return previewFailure(
                    CODE_BUDGET_EXCEEDED, exceeded.getMessage(), McpExpectedState.captureOptional(cubism));
        } catch (EmptyVertexWeightsException empty) {
            return previewFailure(
                    CODE_EMPTY_VERTEX_WEIGHTS, empty.getMessage(), McpExpectedState.captureOptional(cubism));
        } catch (NoSuchElementException missing) {
            return previewFailure(CODE_NOT_FOUND, safeText(missing), McpExpectedState.captureOptional(cubism));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException denied) {
            return previewFailure(
                    CODE_DENIED,
                    "The plugin lacks permission to inspect skinning weights",
                    McpExpectedState.captureOptional(cubism));
        } catch (UnsupportedOperationException unavailable) {
            return previewFailure(UNAVAILABLE, safeText(unavailable), McpExpectedState.captureOptional(cubism));
        } catch (IllegalArgumentException invalid) {
            return previewFailure(CODE_INVALID, safeText(invalid), McpExpectedState.captureOptional(cubism));
        } catch (RuntimeException failure) {
            return previewFailure(CODE_UNKNOWN, safeText(failure), McpExpectedState.captureOptional(cubism));
        }
    }

    static Map<String, Object> applyTransfer(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightTransferRequest request;
        final McpExpectedState.Snapshot expectedState;
        try {
            expectedState = McpExpectedState.parseRequired(arguments.get(EXPECTED_STATE));
            request = parseTransferRequest(arguments);
        } catch (McpExpectedState.ValidationException invalid) {
            return applyFailure(
                    "NOT_APPLIED", invalid.code(), invalid.getMessage(), McpExpectedState.captureOptional(cubism));
        } catch (IllegalArgumentException invalid) {
            return applyFailure(
                    "NOT_APPLIED", CODE_INVALID, invalid.getMessage(), McpExpectedState.captureOptional(cubism));
        }

        try {
            McpExpectedState.verify(cubism, expectedState, "Re-read state before retrying transfer.");
        } catch (McpExpectedState.ValidationException staleOrUnavailable) {
            final boolean isStale = "STALE_STATE".equals(staleOrUnavailable.code());
            return applyFailure(
                    isStale ? CODE_REJECTED_STALE : "NOT_APPLIED",
                    isStale ? CODE_REJECTED_STALE : staleOrUnavailable.code(),
                    staleOrUnavailable.getMessage(),
                    McpExpectedState.captureOptional(cubism));
        }

        try {
            final CubismModel model = requireActiveModel(cubism);
            final WeightTransferApplyResult applied = SkinningWeightTransferService.forModel(
                            model, joiningTransactions(cubism))
                    .applyWeightTransfer(request);
            final McpExpectedState.Snapshot postState = McpExpectedState.captureOptional(cubism);
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, CODE_OK),
                    entry(OUTCOME, applied.changed() ? "APPLIED" : "NO_CHANGE"),
                    entry(MESSAGE, "Applied cross-mesh skinning weight transfer"),
                    entry(SOURCE_ART_MESH_ID, applied.sourceArtMeshId()),
                    entry(TARGET_ART_MESH_ID, applied.targetArtMeshId()),
                    entry(MODE, applied.mode().name()),
                    entry(GEOMETRY_SPACE, applied.geometrySpace().name()),
                    entry(CHANGED, applied.changed()),
                    entry(MATCHED_VERTICES, applied.matchedVertices()),
                    entry(UNMATCHED_VERTICES, applied.unmatchedVertices()),
                    entry(UNMATCHED_VERTEX_INDICES, applied.unmatchedVertexIndices()),
                    entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, applied.unmatchedVertexIndicesTruncated()),
                    entry(AFFECTED_GLUE_IDS, applied.affectedGlueIds()),
                    entry(CREATED_GLUE_IDS, applied.createdGlueIds()),
                    entry(UPDATED_BINDING_COUNT, applied.updatedBindingCount()),
                    entry(CHANGED_WEIGHT_COUNT, applied.changedWeightCount()),
                    entry(STATE, postState != null ? postState.toMap() : null)));
        } catch (BudgetExceededException exceeded) {
            return applyFailure(
                    "NOT_APPLIED",
                    CODE_BUDGET_EXCEEDED,
                    exceeded.getMessage(),
                    McpExpectedState.captureOptional(cubism));
        } catch (EmptyVertexWeightsException empty) {
            return applyFailure(
                    "NOT_APPLIED",
                    CODE_EMPTY_VERTEX_WEIGHTS,
                    empty.getMessage(),
                    McpExpectedState.captureOptional(cubism));
        } catch (NoSuchElementException missing) {
            return applyFailure(
                    "NOT_APPLIED", CODE_NOT_FOUND, safeText(missing), McpExpectedState.captureOptional(cubism));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException denied) {
            return applyFailure(
                    "NOT_APPLIED",
                    CODE_DENIED,
                    "The plugin lacks permission to modify Glue skinning weights",
                    McpExpectedState.captureOptional(cubism));
        } catch (UnsupportedOperationException unavailable) {
            return applyFailure(
                    UNAVAILABLE, UNAVAILABLE, safeText(unavailable), McpExpectedState.captureOptional(cubism));
        } catch (IllegalArgumentException invalid) {
            return applyFailure(
                    "NOT_APPLIED", CODE_INVALID, safeText(invalid), McpExpectedState.captureOptional(cubism));
        } catch (RuntimeException failure) {
            final String msg = safeText(failure);
            final String outcome = msg.contains("ROLLED_BACK") ? "ROLLED_BACK" : CODE_UNKNOWN;
            return applyFailure(outcome, outcome, msg, McpExpectedState.captureOptional(cubism));
        }
    }

    static Map<String, Object> cleanupWeights(final CubismFacade cubism, final Map<String, Object> arguments) {
        final WeightCleanupRequest request;
        final McpExpectedState.Snapshot expectedState;
        try {
            request = parseCleanupRequest(arguments);
            if (!request.dryRun()) {
                expectedState = McpExpectedState.parseRequired(arguments.get(EXPECTED_STATE));
            } else if (arguments.get(EXPECTED_STATE) != null) {
                expectedState = McpExpectedState.parseRequired(arguments.get(EXPECTED_STATE));
            } else {
                expectedState = null;
            }
        } catch (McpExpectedState.ValidationException invalid) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    invalid.code(),
                    invalid.getMessage(),
                    false,
                    McpExpectedState.captureOptional(cubism));
        } catch (IllegalArgumentException invalid) {
            return cleanupFailure(
                    "NOT_APPLIED", CODE_INVALID, invalid.getMessage(), false, McpExpectedState.captureOptional(cubism));
        }

        if (expectedState != null) {
            try {
                McpExpectedState.verify(cubism, expectedState, "Re-read state before retrying weight cleanup.");
            } catch (McpExpectedState.ValidationException staleOrUnavailable) {
                final boolean isStale = "STALE_STATE".equals(staleOrUnavailable.code());
                return cleanupFailure(
                        isStale ? CODE_REJECTED_STALE : "NOT_APPLIED",
                        isStale ? CODE_REJECTED_STALE : staleOrUnavailable.code(),
                        staleOrUnavailable.getMessage(),
                        request.dryRun(),
                        McpExpectedState.captureOptional(cubism));
            }
        }

        try {
            final CubismModel model = requireActiveModel(cubism);
            final AuthoringTransactionService tx =
                    request.dryRun() ? AuthoringTransactionService.unavailable() : joiningTransactions(cubism);
            final WeightCleanupResult result =
                    SkinningWeightTransferService.forModel(model, tx).cleanupWeights(request);
            final McpExpectedState.Snapshot postState = McpExpectedState.captureOptional(cubism);
            final String outcome = result.dryRun() ? "DRY_RUN" : (result.changed() ? "APPLIED" : "NO_CHANGE");
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, CODE_OK),
                    entry(OUTCOME, outcome),
                    entry(
                            MESSAGE,
                            result.dryRun()
                                    ? "Previewed skinning weight cleanup (dry run)"
                                    : "Cleaned up skinning weights"),
                    entry(ART_MESH_ID, result.artMeshId()),
                    entry(DRY_RUN, result.dryRun()),
                    entry(CHANGED, result.changed()),
                    entry(PROCESSED_VERTICES, result.processedVertices()),
                    entry(MODIFIED_VERTICES, result.modifiedVertices()),
                    entry(PRUNED_BINDING_COUNT, result.prunedBindingCount()),
                    entry(FALLBACK_VERTICES, result.fallbackVertices()),
                    entry(AFFECTED_GLUE_IDS, result.affectedGlueIds()),
                    entry(TOTAL_BINDINGS_BEFORE, result.totalBindingsBefore()),
                    entry(TOTAL_BINDINGS_AFTER, result.totalBindingsAfter()),
                    entry(STATE, postState != null ? postState.toMap() : null)));
        } catch (BudgetExceededException exceeded) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_BUDGET_EXCEEDED,
                    exceeded.getMessage(),
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (EmptyVertexWeightsException empty) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_EMPTY_VERTEX_WEIGHTS,
                    empty.getMessage(),
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (NoSuchElementException missing) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_NOT_FOUND,
                    safeText(missing),
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException denied) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_DENIED,
                    "The plugin lacks permission to clean up Glue skinning weights",
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (UnsupportedOperationException unavailable) {
            return cleanupFailure(
                    UNAVAILABLE,
                    UNAVAILABLE,
                    safeText(unavailable),
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (IllegalArgumentException invalid) {
            return cleanupFailure(
                    "NOT_APPLIED",
                    CODE_INVALID,
                    safeText(invalid),
                    request.dryRun(),
                    McpExpectedState.captureOptional(cubism));
        } catch (RuntimeException failure) {
            final String msg = safeText(failure);
            final String outcome = msg.contains("ROLLED_BACK") ? "ROLLED_BACK" : CODE_UNKNOWN;
            return cleanupFailure(outcome, outcome, msg, request.dryRun(), McpExpectedState.captureOptional(cubism));
        }
    }

    static Map<String, Object> transferPreviewDefinition() {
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
                        entry(CREATE_MISSING_GLUES, booleanSchema()),
                        entry(CLEANUP, cleanupOptionsSchema())),
                List.of(SOURCE_ART_MESH_ID, TARGET_ART_MESH_ID));
        return properties(
                entry("name", McpSkinningDomain.TRANSFER_WEIGHTS_PREVIEW),
                entry("title", "Preview cross-mesh skinning weight transfer"),
                entry(
                        "description",
                        "Computes a read-only preview of transferring Glue skinning weights from a source ArtMesh "
                                + "to a target ArtMesh using INTERPOLATE (2D barycentric), NEAREST (with tolerance), "
                                + "or TOPOLOGY mode, with optional mirrorAxis projection, glueMapping, and post-transfer "
                                + "cleanup. Performs zero model writes and does not touch Undo history."),
                entry("inputSchema", input),
                entry(
                        "outputSchema",
                        object(properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(SOURCE_ART_MESH_ID, stringSchema()),
                                entry(TARGET_ART_MESH_ID, stringSchema()),
                                entry(MODE, stringSchema()),
                                entry(GEOMETRY_SPACE, stringSchema()),
                                entry(MATCHED_VERTICES, integerSchema()),
                                entry(UNMATCHED_VERTICES, integerSchema()),
                                entry(UNMATCHED_VERTEX_INDICES, array(integerSchema())),
                                entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, booleanSchema()),
                                entry(AFFECTED_GLUE_IDS, array(stringSchema())),
                                entry(PLANNED_NEW_GLUE_COUNT, integerSchema()),
                                entry(UPDATED_BINDING_COUNT, integerSchema()),
                                entry(CHANGED_WEIGHT_COUNT, integerSchema()),
                                entry(STATE, nullable(McpExpectedState.schema()))))),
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

    static Map<String, Object> transferApplyDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(EXPECTED_STATE, McpExpectedState.schema()),
                        entry(SOURCE_ART_MESH_ID, id()),
                        entry(TARGET_ART_MESH_ID, id()),
                        entry(MODE, enumSchema(List.of("INTERPOLATE", "NEAREST", "TOPOLOGY"))),
                        entry(GEOMETRY_SPACE, enumSchema(List.of("SOURCE", "CURRENT_KEYFORM"))),
                        entry(TOLERANCE, numberSchema()),
                        entry(MIRROR_AXIS, numberSchema()),
                        entry(GLUE_MAPPING, Map.of("type", "object", "additionalProperties", id())),
                        entry(TARGET_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(CREATE_MISSING_GLUES, booleanSchema()),
                        entry(CLEANUP, cleanupOptionsSchema())),
                List.of(EXPECTED_STATE, SOURCE_ART_MESH_ID, TARGET_ART_MESH_ID));
        return properties(
                entry("name", McpSkinningDomain.TRANSFER_WEIGHTS_APPLY),
                entry("title", "Apply cross-mesh skinning weight transfer"),
                entry(
                        "description",
                        "Transfers Glue skinning weights from a source ArtMesh to a target ArtMesh in a single "
                                + "native Undo group after verifying expectedState. Supports INTERPOLATE, NEAREST, "
                                + "and TOPOLOGY modes, mirrorAxis projection, glueMapping, createMissingGlues, and "
                                + "optional post-transfer cleanup."),
                entry("inputSchema", input),
                entry(
                        "outputSchema",
                        object(properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(OUTCOME, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(SOURCE_ART_MESH_ID, stringSchema()),
                                entry(TARGET_ART_MESH_ID, stringSchema()),
                                entry(MODE, stringSchema()),
                                entry(GEOMETRY_SPACE, stringSchema()),
                                entry(CHANGED, booleanSchema()),
                                entry(MATCHED_VERTICES, integerSchema()),
                                entry(UNMATCHED_VERTICES, integerSchema()),
                                entry(UNMATCHED_VERTEX_INDICES, array(integerSchema())),
                                entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, booleanSchema()),
                                entry(AFFECTED_GLUE_IDS, array(stringSchema())),
                                entry(CREATED_GLUE_IDS, array(stringSchema())),
                                entry(UPDATED_BINDING_COUNT, integerSchema()),
                                entry(CHANGED_WEIGHT_COUNT, integerSchema()),
                                entry(STATE, nullable(McpExpectedState.schema()))))),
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
                        entry(EXPECTED_STATE, McpExpectedState.schema()),
                        entry(ART_MESH_ID, id()),
                        entry(MAX_INFLUENCES, Map.of("type", "integer", "minimum", 1)),
                        entry(CUTOFF, Map.of("type", "number", "minimum", 0.0, "maximum", 1.0)),
                        entry(RESTRICT_TO_GLUE_IDS, array(id())),
                        entry(VERTEX_INDICES, array(Map.of("type", "integer", "minimum", 0))),
                        entry(EMPTY_VERTEX_POLICY, enumSchema(List.of("KEEP_DOMINANT", "REJECT"))),
                        entry(DRY_RUN, booleanSchema())),
                List.of(ART_MESH_ID, MAX_INFLUENCES, CUTOFF));
        return properties(
                entry("name", McpSkinningDomain.CLEANUP_WEIGHTS),
                entry("title", "Cleanup skinning weights"),
                entry(
                        "description",
                        "Prunes low-weight and excess Glue influences on an ArtMesh and deterministically "
                                + "re-normalizes remaining weights. Supports dryRun=true for read-only preview "
                                + "without Undo history changes; when dryRun=false, requires expectedState and "
                                + "commits all Glue updates in one native Undo group."),
                entry("inputSchema", input),
                entry(
                        "outputSchema",
                        object(properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(OUTCOME, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(ART_MESH_ID, stringSchema()),
                                entry(DRY_RUN, booleanSchema()),
                                entry(CHANGED, booleanSchema()),
                                entry(PROCESSED_VERTICES, integerSchema()),
                                entry(MODIFIED_VERTICES, integerSchema()),
                                entry(PRUNED_BINDING_COUNT, integerSchema()),
                                entry(FALLBACK_VERTICES, integerSchema()),
                                entry(AFFECTED_GLUE_IDS, array(stringSchema())),
                                entry(TOTAL_BINDINGS_BEFORE, integerSchema()),
                                entry(TOTAL_BINDINGS_AFTER, integerSchema()),
                                entry(STATE, nullable(McpExpectedState.schema()))))),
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

    private static Map<String, Object> cleanupOptionsSchema() {
        return object(
                properties(
                        entry(MAX_INFLUENCES, Map.of("type", "integer", "minimum", 1)),
                        entry(CUTOFF, Map.of("type", "number", "minimum", 0.0, "maximum", 1.0)),
                        entry(RESTRICT_TO_GLUE_IDS, array(id())),
                        entry(EMPTY_VERTEX_POLICY, enumSchema(List.of("KEEP_DOMINANT", "REJECT")))),
                List.of(MAX_INFLUENCES, CUTOFF));
    }

    private static WeightTransferRequest parseTransferRequest(final Map<String, Object> arguments) {
        final String sourceId = requireNonBlankString(arguments.get(SOURCE_ART_MESH_ID), SOURCE_ART_MESH_ID);
        final String targetId = requireNonBlankString(arguments.get(TARGET_ART_MESH_ID), TARGET_ART_MESH_ID);
        final TransferMode mode = parseTransferMode(arguments.get(MODE));
        final GeometrySpace space = parseGeometrySpace(arguments.get(GEOMETRY_SPACE));
        final float tolerance = parseOptionalFloat(arguments.get(TOLERANCE), TOLERANCE, 0.0F);
        final Optional<Float> mirrorAxis = parseOptionalNullableFloat(arguments.get(MIRROR_AXIS), MIRROR_AXIS);
        final Map<String, String> glueMapping = parseStringMap(arguments.get(GLUE_MAPPING), GLUE_MAPPING);
        final List<String> targetGlueIds = parseStringList(arguments.get(TARGET_GLUE_IDS), TARGET_GLUE_IDS);
        final List<Integer> vertexIndices = parseVertexIndices(arguments.get(VERTEX_INDICES));
        final boolean createMissing =
                parseOptionalBoolean(arguments.get(CREATE_MISSING_GLUES), CREATE_MISSING_GLUES, false);
        final Optional<WeightCleanupOptions> cleanup = parseOptionalCleanupOptions(arguments.get(CLEANUP));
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
                createMissing,
                cleanup);
    }

    private static WeightCleanupRequest parseCleanupRequest(final Map<String, Object> arguments) {
        final String artMeshId = requireNonBlankString(arguments.get(ART_MESH_ID), ART_MESH_ID);
        final int maxInfluences = requirePositiveInt(arguments.get(MAX_INFLUENCES), MAX_INFLUENCES);
        final float cutoff = requireFloatInUnitRange(arguments.get(CUTOFF), CUTOFF);
        final List<String> restrictToGlueIds =
                parseStringList(arguments.get(RESTRICT_TO_GLUE_IDS), RESTRICT_TO_GLUE_IDS);
        final List<Integer> vertexIndices = parseVertexIndices(arguments.get(VERTEX_INDICES));
        final EmptyVertexPolicy policy = parseEmptyVertexPolicy(arguments.get(EMPTY_VERTEX_POLICY));
        final boolean dryRun = parseOptionalBoolean(arguments.get(DRY_RUN), DRY_RUN, false);
        return new WeightCleanupRequest(
                artMeshId, maxInfluences, cutoff, restrictToGlueIds, vertexIndices, policy, dryRun);
    }

    private static Optional<WeightCleanupOptions> parseOptionalCleanupOptions(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("cleanup must be an object");
        }
        final int maxInfluences = requirePositiveInt(map.get(MAX_INFLUENCES), "cleanup.maxInfluences");
        final float cutoff = requireFloatInUnitRange(map.get(CUTOFF), "cleanup.cutoff");
        final List<String> restrict = parseStringList(map.get(RESTRICT_TO_GLUE_IDS), "cleanup.restrictToGlueIds");
        final EmptyVertexPolicy policy = parseEmptyVertexPolicy(map.get(EMPTY_VERTEX_POLICY));
        return Optional.of(new WeightCleanupOptions(maxInfluences, cutoff, restrict, policy));
    }

    private static TransferMode parseTransferMode(final Object raw) {
        if (raw == null) {
            return TransferMode.INTERPOLATE;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("mode must be INTERPOLATE, NEAREST, or TOPOLOGY");
        }
        try {
            return TransferMode.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("mode must be INTERPOLATE, NEAREST, or TOPOLOGY");
        }
    }

    private static GeometrySpace parseGeometrySpace(final Object raw) {
        if (raw == null) {
            return GeometrySpace.SOURCE;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("geometrySpace must be SOURCE or CURRENT_KEYFORM");
        }
        try {
            return GeometrySpace.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("geometrySpace must be SOURCE or CURRENT_KEYFORM");
        }
    }

    private static EmptyVertexPolicy parseEmptyVertexPolicy(final Object raw) {
        if (raw == null) {
            return EmptyVertexPolicy.KEEP_DOMINANT;
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("emptyVertexPolicy must be KEEP_DOMINANT or REJECT");
        }
        try {
            return EmptyVertexPolicy.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("emptyVertexPolicy must be KEEP_DOMINANT or REJECT");
        }
    }

    private static String requireNonBlankString(final Object raw, final String field) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        return text;
    }

    private static int requirePositiveInt(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a positive integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < 1 || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " must be a positive integer");
        }
        return number.intValue();
    }

    private static float requireFloatInUnitRange(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a finite number in [0, 1]");
        }
        final float val = number.floatValue();
        if (!Float.isFinite(val) || val < 0.0F || val > 1.0F) {
            throw new IllegalArgumentException(field + " must be a finite number in [0, 1]");
        }
        return val;
    }

    private static float parseOptionalFloat(final Object raw, final String field, final float defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        final float val = number.floatValue();
        if (!Float.isFinite(val) || val < 0.0F) {
            throw new IllegalArgumentException(field + " must be finite and >= 0");
        }
        return val;
    }

    private static Optional<Float> parseOptionalNullableFloat(final Object raw, final String field) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a finite number");
        }
        final float val = number.floatValue();
        if (!Float.isFinite(val)) {
            throw new IllegalArgumentException(field + " must be finite");
        }
        return Optional.of(val);
    }

    private static boolean parseOptionalBoolean(final Object raw, final String field, final boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
        return b;
    }

    private static Map<String, String> parseStringMap(final Object raw, final String field) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object mapping source Glue IDs to target Glue IDs");
        }
        final LinkedHashMap<String, String> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String k)
                    || k.isBlank()
                    || !(entry.getValue() instanceof String v)
                    || v.isBlank()) {
                throw new IllegalArgumentException(field + " entries must be non-blank strings");
            }
            result.put(k, v);
        }
        return result;
    }

    private static List<String> parseStringList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of strings");
        }
        final ArrayList<String> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String s) || s.isBlank()) {
                throw new IllegalArgumentException(field + " must contain non-blank strings");
            }
            result.add(s);
        }
        return List.copyOf(result);
    }

    private static List<Integer> parseVertexIndices(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("vertexIndices must be an array of non-negative integers");
        }
        final ArrayList<Integer> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Number number)) {
                throw new IllegalArgumentException("vertexIndices must contain non-negative integers");
            }
            final double d = number.doubleValue();
            if (!Double.isFinite(d) || d != Math.rint(d) || d < 0 || d > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("vertexIndices must contain non-negative integers");
            }
            result.add(number.intValue());
        }
        return List.copyOf(result);
    }

    private static CubismModel requireActiveModel(final CubismFacade cubism) {
        if (!cubism.model().isAvailable()) {
            throw new UnsupportedOperationException("No active Cubism model is available");
        }
        return cubism.model().active();
    }

    private static AuthoringTransactionService joiningTransactions(final CubismFacade cubism) {
        final AuthoringTransactionService delegate = Objects.requireNonNull(cubism.authoringTransactions());
        return new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                return McpTransactionDomain.executeOrJoin(delegate, options, work);
            }
        };
    }

    private static Map<String, Object> previewFailure(
            final String code, final String message, final McpExpectedState.Snapshot state) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE.equals(code) ? UNAVAILABLE : AVAILABLE),
                entry(CODE, code),
                entry(MESSAGE, message),
                entry(SOURCE_ART_MESH_ID, ""),
                entry(TARGET_ART_MESH_ID, ""),
                entry(MODE, ""),
                entry(GEOMETRY_SPACE, ""),
                entry(MATCHED_VERTICES, 0),
                entry(UNMATCHED_VERTICES, 0),
                entry(UNMATCHED_VERTEX_INDICES, List.of()),
                entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, false),
                entry(AFFECTED_GLUE_IDS, List.of()),
                entry(PLANNED_NEW_GLUE_COUNT, 0),
                entry(UPDATED_BINDING_COUNT, 0),
                entry(CHANGED_WEIGHT_COUNT, 0),
                entry(STATE, state != null ? state.toMap() : null)));
    }

    private static Map<String, Object> applyFailure(
            final String outcome, final String code, final String message, final McpExpectedState.Snapshot state) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE.equals(code) ? UNAVAILABLE : AVAILABLE),
                entry(CODE, code),
                entry(OUTCOME, outcome),
                entry(MESSAGE, message),
                entry(SOURCE_ART_MESH_ID, ""),
                entry(TARGET_ART_MESH_ID, ""),
                entry(MODE, ""),
                entry(GEOMETRY_SPACE, ""),
                entry(CHANGED, false),
                entry(MATCHED_VERTICES, 0),
                entry(UNMATCHED_VERTICES, 0),
                entry(UNMATCHED_VERTEX_INDICES, List.of()),
                entry(UNMATCHED_VERTEX_INDICES_TRUNCATED, false),
                entry(AFFECTED_GLUE_IDS, List.of()),
                entry(CREATED_GLUE_IDS, List.of()),
                entry(UPDATED_BINDING_COUNT, 0),
                entry(CHANGED_WEIGHT_COUNT, 0),
                entry(STATE, state != null ? state.toMap() : null)));
    }

    private static Map<String, Object> cleanupFailure(
            final String outcome,
            final String code,
            final String message,
            final boolean dryRun,
            final McpExpectedState.Snapshot state) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE.equals(code) ? UNAVAILABLE : AVAILABLE),
                entry(CODE, code),
                entry(OUTCOME, outcome),
                entry(MESSAGE, message),
                entry(ART_MESH_ID, ""),
                entry(DRY_RUN, dryRun),
                entry(CHANGED, false),
                entry(PROCESSED_VERTICES, 0),
                entry(MODIFIED_VERTICES, 0),
                entry(PRUNED_BINDING_COUNT, 0),
                entry(FALLBACK_VERTICES, 0),
                entry(AFFECTED_GLUE_IDS, List.of()),
                entry(TOTAL_BINDINGS_BEFORE, 0),
                entry(TOTAL_BINDINGS_AFTER, 0),
                entry(STATE, state != null ? state.toMap() : null)));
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

    private static String safeText(final Throwable failure) {
        final String msg = failure.getMessage();
        return (msg == null || msg.isBlank()) ? failure.getClass().getSimpleName() : msg;
    }
}
