package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

/** Schemas for clipping mask reads, direct batched writes (including clearing), and PSD mask import. */
final class McpMaskSchemas {
    private static final int MAX_TARGETS = 64;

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
                        entry("objectIds", nonEmptyBoundedArray(id(), McpMaskDomain.MAX_OBJECTS))),
                List.of("objectIds"));
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("message", stringSchema()),
                                entry("state", Map.of("type", "object", "additionalProperties", true)),
                                entry("objects", Map.of("type", "array")))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpMaskDomain.READ),
                entry("title", "Read ArtMesh clipping masks"),
                entry(
                        "description",
                        "Reads current clipping-mask IDs and inverted flags for up to 64 ArtMeshes (plus transitive mask targets)."),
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
                        entry("objectId", id()),
                        entry("maskIds", boundedArray(id(), McpMaskDomain.MAX_OBJECTS)),
                        entry("inverted", booleanSchema())),
                List.of("objectId", "maskIds"));
        final Map<String, Object> input = object(
                properties(
                        entry("documentId", id()),
                        entry("modelId", id()),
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
                entry("title", "Batch write or clear ArtMesh clipping masks"),
                entry(
                        "description",
                        "Replaces or clears (pass maskIds=[]) clipping masks and optional inverted flags on up to 64 ArtMeshes in one Undo transaction. Rejects self-clipping and newly introduced mask cycles."),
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
        final Map<String, Object> input = object(
                properties(
                        entry("overwritePolicy", enumSchema(List.of("SKIP_EXISTING", "OVERWRITE_EXISTING"))),
                        entry("dryRun", booleanSchema())),
                List.of());
        final Map<String, Object> output = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        properties(
                                entry("ok", booleanSchema()),
                                entry("error", stringSchema()),
                                entry("dryRun", booleanSchema()),
                                entry("overwritePolicy", stringSchema()),
                                entry("psdDocumentCount", nonNegativeInteger()),
                                entry("appliedCount", nonNegativeInteger()),
                                entry("plannedCount", nonNegativeInteger()),
                                entry("conflictCount", nonNegativeInteger()),
                                entry("skippedCount", nonNegativeInteger()),
                                entry("assignmentsPreview", Map.of("type", "array")))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        return linked(
                entry("name", McpMaskDomain.IMPORT_PSD),
                entry("title", "Import all PSD clipping masks in one batch"),
                entry(
                        "description",
                        "Reads PSD clipping relationships from active model PSD sources and applies all ArtMesh clipping masks in one atomic Undo batch."),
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
}
