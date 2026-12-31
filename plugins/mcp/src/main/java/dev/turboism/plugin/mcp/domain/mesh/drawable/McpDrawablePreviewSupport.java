package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.constant;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpReferenceGraphSupport;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.service.query.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.service.query.ModelObjectReferenceGraph;
import dev.turboism.sdk.cubism.service.query.ModelObjectStateToken;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class McpDrawablePreviewSupport {

    static final String OP_LIST = "list";
    static final String OP_FIND = "find";
    static final String OP_PREVIEW_REMOVE = "preview_remove";

    private McpDrawablePreviewSupport() {}

    static LinkedHashMap<String, Object> previewRemovePayload(
            final CubismModel model,
            final McpExpectedState.Snapshot state,
            final String id,
            final Map<String, Object> arguments) {
        final ModelObjectDeletePolicy policy =
                McpReferenceGraphSupport.parsePolicy(arguments.get("policy"), ModelObjectDeletePolicy.CASCADE);
        final ModelObjectDeletePreviewRequest request = new ModelObjectDeletePreviewRequest(
                new ModelObjectReference(ModelObjectKind.ART_MESH, id),
                policy,
                McpReferenceGraphSupport.parseCategories(arguments.get("categories")),
                McpReferenceGraphSupport.parseCursor(arguments.get("cursor")),
                McpReferenceGraphSupport.parseLimit(arguments.get("limit")));
        final ModelObjectStateToken token = new ModelObjectStateToken(
                state.documentId(), state.modelId(), state.historyGeneration(), state.historyRevision());
        final ModelObjectDeletePreview preview =
                ModelObjectReferenceGraph.fromModel(model).previewDelete(request, Optional.of(token));
        final LinkedHashMap<String, Object> payload =
                linked(entry("ok", true), entry("operation", OP_PREVIEW_REMOVE), entry("state", state.toMap()));
        payload.putAll(McpReferenceGraphSupport.projectDeletePreview(preview));
        return payload;
    }

    static Map<String, Object> readDefinition(
            final Map<String, Object> idSchema,
            final Map<String, Object> drawableSummarySchema,
            final Map<String, Object> failureOutputSchema) {
        final Map<String, Object> listInput =
                object(linked(entry("operation", constant(OP_LIST))), List.of("operation"));
        final Map<String, Object> findInput = object(
                linked(entry("operation", constant(OP_FIND)), entry("id", idSchema)), List.of("operation", "id"));
        final Map<String, Object> previewRemoveInput = object(
                linked(
                        entry("operation", constant(OP_PREVIEW_REMOVE)),
                        entry("id", idSchema),
                        entry("policy", McpReferenceGraphSupport.policySchema()),
                        entry("categories", McpReferenceGraphSupport.categoriesArraySchema()),
                        entry("cursor", McpReferenceGraphSupport.cursorSchema()),
                        entry("limit", McpReferenceGraphSupport.limitSchema())),
                List.of("operation", "id"));
        final Map<String, Object> listOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_LIST)),
                        entry("state", McpExpectedState.schema()),
                        entry("drawables", array(drawableSummarySchema)),
                        entry("count", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of("ok", "operation", "state", "drawables", "count"));
        final Map<String, Object> findOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant(OP_FIND)),
                        entry("state", McpExpectedState.schema()),
                        entry("drawable", drawableSummarySchema)),
                List.of("ok", "operation", "state", "drawable"));
        final Map<String, Object> previewRemoveOk =
                McpReferenceGraphSupport.deletePreviewOutputSchema(OP_PREVIEW_REMOVE);
        return linked(
                entry("name", McpDrawableDomain.READ),
                entry("title", "Read drawables"),
                entry(
                        "description",
                        "Lists all drawables, finds a single drawable by ArtMesh ID, or previews removal impact "
                                + "(preview_remove) on the active model, returning the current state token for "
                                + "compare-and-set writes."),
                entry(
                        "inputSchema",
                        linked(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        linked(
                                                entry(
                                                        "operation",
                                                        enumSchema(List.of(OP_LIST, OP_FIND, OP_PREVIEW_REMOVE))),
                                                entry("id", idSchema),
                                                entry("policy", McpReferenceGraphSupport.policySchema()),
                                                entry("categories", McpReferenceGraphSupport.categoriesArraySchema()),
                                                entry("cursor", McpReferenceGraphSupport.cursorSchema()),
                                                entry("limit", McpReferenceGraphSupport.limitSchema()))),
                                entry("required", List.of("operation")),
                                entry("oneOf", List.of(listInput, findInput, previewRemoveInput)))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(listOk, findOk, previewRemoveOk, failureOutputSchema)))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }
}
