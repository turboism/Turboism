package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Schemas for clipping mask reads, direct batched writes (including clearing), and PSD mask import. */
final class McpMaskSchemas {
    private static final int MAX_TARGETS = 64;
    private static final List<String> KINDS = List.of(McpMaskDomain.KIND_ART_MESH, McpMaskDomain.KIND_PART);

    private McpMaskSchemas() {}

    static Map<String, Object> definition(final String name) {
        if (McpMaskDomain.IMPORT_PSD.equals(name)) {
            return importPsdDefinition();
        }
        if (McpMaskDomain.READ.equals(name)) {
            return readDefinition();
        }
        return writeDefinition();
    }

    private static Map<String, Object> readDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry(McpMaskDomain.KIND, enumSchema(KINDS)),
                        entry(McpMaskDomain.INCLUDE_DEPENDENCIES, booleanSchema()),
                        entry("objectIds", nonEmptyBoundedArray(id(), McpMaskDomain.MAX_OBJECTS))),
                List.of("objectIds"));
        final Map<String, Object> maskObject = object(
                properties(
                        entry("objectId", stringSchema()),
                        entry("sourceGuid", stringSchema()),
                        entry("parentPartId", nullableString()),
                        entry("parentDeformerId", nullableString()),
                        entry("maskIds", array(stringSchema())),
                        entry("inverted", booleanSchema())),
                List.of("objectId", "sourceGuid", "parentPartId", "parentDeformerId", "maskIds", "inverted"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry("state", authoringState()),
                        entry("objects", array(maskObject))),
                List.of("ok"));
        return linked(
                entry("name", McpMaskDomain.READ),
                entry("title", "Read ArtMesh or Part clipping masks"),
                entry(
                        "description",
                        "Read up to 64 ArtMeshes (default kind:'art_mesh') or Parts (kind:'part' on Cubism 5.3+). "
                                + "For ArtMeshes, includes transitive mask sources by default (up to 256 total objects); "
                                + "use includeDependencies:false to return only requested objects with their direct maskIds and inverted flags."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> writeDefinition() {
        final Map<String, Object> replacement = object(
                properties(
                        entry(McpMaskDomain.KIND, enumSchema(KINDS)),
                        entry("objectId", id()),
                        entry("maskIds", boundedArray(id(), McpMaskDomain.MAX_OBJECTS)),
                        entry("inverted", booleanSchema())),
                List.of("objectId", "maskIds"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
                        entry(McpMaskDomain.KIND, enumSchema(KINDS)),
                        entry("replacements", nonEmptyBoundedArray(replacement, MAX_TARGETS))),
                List.of("replacements"));
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("message", stringSchema()),
                                entry("appliedCount", nonNegativeInteger()),
                                entry("transactionOutcome", stringSchema()),
                                entry("state", Map.of("type", "object", "additionalProperties", true)))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpMaskDomain.WRITE),
                entry("title", "Batch write or clear ArtMesh or Part clipping masks"),
                entry(
                        "description",
                        "Replaces or clears (pass maskIds=[]) clipping masks and optional inverted flags on up to 64 ArtMeshes (default kind:'art_mesh') or Parts (kind:'part' on Cubism 5.3+) in one Undo transaction. Rejects self-clipping and newly introduced mask cycles."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> importPsdDefinition() {
        final var binding = object(properties(
                entry(McpMaskDomain.PSD_ID, stringSchema()),
                entry(McpMaskDomain.LAYER_ID, stringSchema()),
                entry(McpMaskDomain.LAYER_NAME, stringSchema()),
                entry(McpMaskDomain.MESH_ID, stringSchema()),
                entry(McpMaskDomain.CLIPPED, booleanSchema())));
        final Map<String, Object> input = object(
                McpListQuery.inputs(properties(
                        entry(McpMaskDomain.DOCUMENT, id()),
                        entry(McpMaskDomain.MODEL, id()),
                        entry(McpMaskDomain.OFFSET, nonNegativeInteger()),
                        entry(McpMaskDomain.POLICY, enumSchema(List.of("SKIP_EXISTING", "OVERWRITE_EXISTING"))),
                        entry(McpMaskDomain.PSD_IDS, nonEmptyBoundedArray(id(), McpMaskDomain.MAX_OBJECTS)),
                        entry(
                                McpMaskDomain.GRANTS,
                                nonEmptyBoundedArray(id(), dev.turboism.plugin.psd.PsdSources.MAX_FILES)),
                        entry(McpMaskDomain.DRY_RUN, booleanSchema()))),
                List.of());
        final Map<String, Object> assignmentPreview = object(
                properties(entry("targetId", stringSchema()), entry("maskIds", array(stringSchema()))),
                List.of("targetId", "maskIds"));
        final Map<String, Object> output = object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema()),
                        entry(McpMaskDomain.DRY_RUN, booleanSchema()),
                        entry(McpMaskDomain.LAYERS, boundedArray(binding, McpMaskDomain.MAX_IMPORT_PREVIEW_ROWS)),
                        entry(McpMaskDomain.NEXT, nonNegativeInteger()),
                        entry(McpListQuery.META, McpListQuery.metadataSchema()),
                        entry(McpListQuery.SNAPSHOT_STATE, nullable(McpExpectedState.schema())),
                        entry(
                                McpListQuery.SNAPSHOT_STATE_AVAILABILITY,
                                enumSchema(List.of("AVAILABLE", "UNAVAILABLE"))),
                        entry(McpMaskDomain.POLICY, stringSchema()),
                        entry("psdDocumentCount", nonNegativeInteger()),
                        entry(
                                McpMaskDomain.SOURCES,
                                Map.of(
                                        "type",
                                        "array",
                                        "items",
                                        object(
                                                properties(
                                                        entry(McpMaskDomain.SOURCE_ID, id()),
                                                        entry(McpMaskDomain.SOURCE_NAME, stringSchema())),
                                                List.of(McpMaskDomain.SOURCE_ID, McpMaskDomain.SOURCE_NAME)))),
                        entry("appliedCount", nonNegativeInteger()),
                        entry("plannedCount", nonNegativeInteger()),
                        entry("conflictCount", nonNegativeInteger()),
                        entry("skippedCount", nonNegativeInteger()),
                        entry("assignmentsPreview", array(assignmentPreview))),
                List.of("ok"));
        return linked(
                entry("name", McpMaskDomain.IMPORT_PSD),
                entry("title", "Import PSD clipping masks in one batch"),
                entry(
                        "description",
                        "Omit both lists for all model PSDs. Select psdDocumentIds, grantIds (one PSD READ grant per external file), or both. "
                                + "Every invocation consumes grants, including dryRun. Preview lists availablePsdDocuments. "
                                + "Use dryRun:true to preview PSD masks and layerBindings. Pass nextLayerOffset as layerOffset only during preview. "
                                + "For preview without layerOffset, " + McpListQuery.HELP
                                + " Queries limit layerBindings and assignmentsPreview only. Counts and writes cover the entire PSD selection. "
                                + "Apply with dryRun:false and SKIP_EXISTING to preserve manual masks in one Undo batch. "
                                + "Review shadows and highlights separately with turboism.authoring.properties.read and .write."),
                entry("inputSchema", input),
                entry("outputSchema", output),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }
}
