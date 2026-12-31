package dev.turboism.plugin.mcp.domain.session.document;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.*;

public final class McpDocumentLifecycleSchemas {
    static Map<String, Object> definition(String name) {
        if (!McpDocumentLifecycleDomain.READ.equals(name)) {
            throw new IllegalArgumentException("Unsupported document lifecycle tool: " + name);
        }
        String description =
                "Read bounded project document/content identity metadata and the active document, including empty/no-document sessions. No paths, resource pixels, native handles, pose or selection changes. Up to128 documents/128 contents/256 content-document associations/192KiB; native facade snapshot allocation precedes checks. Names are user-visible metadata. Captures declared fields twice, plus active model authoring/history binding when available; missing binding remains null. This is not full model geometry CAS, native document GUID proof or a whole-project asset inventory. 16 process snapshots, session-bound,TTL5min. writeAdmission=NOT_CHECKED.";
        return Map.of(
                "name",
                name,
                "title",
                "Read project document identities",
                "description",
                description,
                "inputSchema",
                object(Map.of()),
                "outputSchema",
                success(object(Map.of(
                        "ok",
                        constant(true),
                        "snapshotId",
                        text(128),
                        "state",
                        state(),
                        "stateHash",
                        text(4096),
                        "snapshotTtlSeconds",
                        constant(300),
                        "identityScope",
                        constant("DECLARED_DOCUMENT_METADATA_AND_ACTIVE_AUTHORING_BINDING"),
                        "writeAdmission",
                        constant("NOT_CHECKED")))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> document() {
        return object(Map.of(
                "documentId",
                text(4096),
                "name",
                text(4096),
                "kind",
                Map.of("enum", List.of("MODEL", "ANIMATION_SCENE", "IMAGE", "GAME_DATA", "PHYSICS_SETTINGS", "OTHER")),
                "contentId",
                nullableText(),
                "modelId",
                nullableText()));
    }

    private static Map<String, Object> state() {
        var content = object(Map.of(
                "contentId",
                text(4096),
                "name",
                text(4096),
                "kind",
                Map.of("enum", List.of("MODEL", "ANIMATION", "IMAGE", "GAME_DATA", "OTHER")),
                "documentIds",
                boundedArray(text(4096), 256)));
        var project = object(Map.of(
                "projectId",
                text(4096),
                "name",
                text(4096),
                "documents",
                boundedArray(document(), 128),
                "contents",
                boundedArray(content, 128)));
        return object(Map.of(
                "hostObserved",
                Map.of("type", "boolean"),
                "project",
                nullable(project),
                "activeDocument",
                nullable(document()),
                "authoringState",
                nullable(McpDocumentFileSchemas.state())));
    }

    private static Map<String, Object> success(Map<String, Object> s) {
        return Map.of("oneOf", List.of(s, object(Map.of("ok", constant(false), "error", text(128)))));
    }

    private static Map<String, Object> nullable(Map<String, Object> s) {
        return Map.of("oneOf", List.of(s, Map.of("type", "null")));
    }
}
