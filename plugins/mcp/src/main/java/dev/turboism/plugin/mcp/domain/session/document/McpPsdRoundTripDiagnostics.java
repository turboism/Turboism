package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.constant;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.psd.PsdLayerRelationDiff;
import dev.turboism.plugin.psd.UvAlphaCoverageEvaluator;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Package-private collaborator for post-replace PSD layer diffing, bounded UV alpha coverage
 * diagnostics, and shared MCP output schemas in {@link McpPsdRoundTripDomain}.
 */
public final class McpPsdRoundTripDiagnostics {

    record AppliedDiagnostics(Map<String, Object> layerDiff, Map<String, Object> meshCoverageSummary) {
        static final AppliedDiagnostics EMPTY = new AppliedDiagnostics(null, null);
    }

    private McpPsdRoundTripDiagnostics() {}

    static Optional<TextureRelationsSnapshot> safeRelations(final ModelTextures textures) {
        try {
            final TextureRelationsSnapshot snapshot = textures.relations();
            return snapshot != null && snapshot.isAvailable() ? Optional.of(snapshot) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    static AppliedDiagnostics computeApplied(
            final McpExecutionBridge execution,
            final CubismFacade cubism,
            final Optional<TextureRelationsSnapshot> beforeRelations,
            final PsdReplaceResult result,
            final String fallbackRawImageId) {
        final RawImageId beforeRaw = result.before() != null ? result.before() : new RawImageId(fallbackRawImageId);
        final RawImageId afterRaw = result.after().orElse(beforeRaw);
        final Optional<TextureRelationsSnapshot> afterRelations = resolveAfterRelations(execution, cubism, result);
        final PsdLayerRelationDiff.Result diff =
                PsdLayerRelationDiff.diff(beforeRelations, afterRelations, beforeRaw, afterRaw);
        final Map<String, Object> layerDiff = (diff.beforeAvailable() || diff.afterAvailable()) ? diff.toMap() : null;
        final Map<String, Object> coverageSummary = diff.affectedArtMeshIds().isEmpty()
                ? null
                : analyzeAffectedMeshesCoverage(execution, cubism, diff.affectedArtMeshIds());
        return new AppliedDiagnostics(layerDiff, coverageSummary);
    }

    private static Optional<TextureRelationsSnapshot> resolveAfterRelations(
            final McpExecutionBridge execution, final CubismFacade cubism, final PsdReplaceResult result) {
        final Optional<TextureRelationsSnapshot> direct =
                result.relations().filter(TextureRelationsSnapshot::isAvailable);
        if (direct.isPresent()) {
            return direct;
        }
        try {
            return execution.ui(() -> safeRelations(cubism.model().active().textures()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static Map<String, Object> analyzeAffectedMeshesCoverage(
            final McpExecutionBridge execution, final CubismFacade cubism, final List<ArtMeshId> affectedArtMeshIds) {
        try {
            final UvAlphaCoverageEvaluator.BatchReport report = execution.ui(
                    () -> UvAlphaCoverageEvaluator.analyzeBatch(cubism.model().active(), affectedArtMeshIds));
            return report.toMap();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static Map<String, Object> failureOutputSchema() {
        return object(
                linked(
                        entry("ok", constant(false)),
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("ok", "code", "message"));
    }

    static Map<String, Object> revisionSummarySchema(final Map<String, Object> idSchema) {
        return object(
                linked(
                        entry("revisionId", idSchema),
                        entry("sequence", linked(entry("type", "integer"), entry("minimum", 1)))),
                List.of("revisionId", "sequence"));
    }

    static Map<String, Object> layerDiffSchema(final Map<String, Object> idSchema) {
        final Map<String, Object> layerSummary = object(
                linked(
                        entry("rawLayerId", idSchema),
                        entry("psdLayerId", linked(entry("type", List.of("string", "null")))),
                        entry("name", linked(entry("type", "string"))),
                        entry("entryKind", enumSchema(List.of("PIXEL", "GROUP")))),
                List.of("rawLayerId", "psdLayerId", "name", "entryKind"));
        return object(
                linked(
                        entry("beforeAvailable", linked(entry("type", "boolean"))),
                        entry("afterAvailable", linked(entry("type", "boolean"))),
                        entry("addedLayers", array(layerSummary)),
                        entry("removedLayers", array(layerSummary)),
                        entry("retainedLayers", array(layerSummary)),
                        entry("addedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("removedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("retainedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("affectedModelImageIds", array(idSchema)),
                        entry("affectedArtMeshIds", array(idSchema))),
                List.of(
                        "beforeAvailable",
                        "afterAvailable",
                        "addedLayers",
                        "removedLayers",
                        "retainedLayers",
                        "addedCount",
                        "removedCount",
                        "retainedCount",
                        "affectedModelImageIds",
                        "affectedArtMeshIds"));
    }

    static Map<String, Object> meshCoverageSummarySchema(final Map<String, Object> idSchema) {
        final Map<String, Object> meshItem = object(
                linked(
                        entry("artMeshId", idSchema),
                        entry("status", enumSchema(List.of("ANALYZED", "TEXTURE_UNAVAILABLE", "BUDGET_EXCEEDED"))),
                        entry("coverageScope", enumSchema(List.of("MODEL_IMAGE_FULL", "ATLAS_UV_BOUNDS"))),
                        entry("sampledPixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("coveredPixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("opaquePixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredOpaquePixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("uncoveredExceeded", linked(entry("type", "boolean"))),
                        entry("pixelCellsTested", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of(
                        "artMeshId",
                        "status",
                        "coverageScope",
                        "sampledPixels",
                        "coveredPixels",
                        "opaquePixels",
                        "uncoveredOpaquePixels",
                        "uncoveredOpaqueFraction",
                        "uncoveredExceeded",
                        "pixelCellsTested"));
        return object(
                linked(
                        entry("status", enumSchema(List.of("ANALYZED", "TEXTURE_UNAVAILABLE", "BUDGET_EXCEEDED"))),
                        entry("alphaThreshold", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("maximumUncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("totalMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("analyzedMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("budgetExceededMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("textureUnavailableMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredAlertCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("maxUncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("totalPixelCellsTested", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("pixelTestBudget", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("meshes", array(meshItem))),
                List.of(
                        "status",
                        "alphaThreshold",
                        "maximumUncoveredOpaqueFraction",
                        "totalMeshes",
                        "analyzedMeshes",
                        "budgetExceededMeshes",
                        "textureUnavailableMeshes",
                        "uncoveredAlertCount",
                        "maxUncoveredOpaqueFraction",
                        "totalPixelCellsTested",
                        "pixelTestBudget",
                        "meshes"));
    }

    static Map<String, Object> releaseDefinition(final String toolName, final Map<String, Object> idSchema) {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("release")),
                        entry("handleId", idSchema),
                        entry("released", constant(true))),
                List.of("ok", "operation", "handleId", "released"));
        return linked(
                entry("name", toolName),
                entry("title", "Release PSD edit handle"),
                entry(
                        "description",
                        "Revokes a session-owned PSD edit handle and invokes PsdEditFile#stop() to release native "
                                + "watchers and backing resources."),
                entry("inputSchema", object(linked(entry("handleId", idSchema)), List.of("handleId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }
}
