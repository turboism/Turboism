package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.*;

final class McpDocumentFileSchemas {
    static Map<String, Object> state() {
        var fields = new LinkedHashMap<String, Object>();
        for (String key : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding"))
            fields.put(key, text(4096));
        for (String key : List.of("historyGeneration", "historyRevision"))
            fields.put(key, Map.of("type", "integer", "minimum", 0));
        return object(fields);
    }

    static Map<String, Object> definition(String name) {
        boolean saveAs = name.equals(McpDocumentFileDomain.SAVE_AS);
        boolean saveInPlace = name.equals(McpDocumentFileDomain.SAVE);
        boolean importPsd = name.equals(McpDocumentFileDomain.IMPORT_PSD);
        boolean open = name.equals(McpDocumentFileDomain.OPEN) || importPsd;
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        if (saveAs) {
            input.put("grantId", text(128));
            input.put("expectedState", state());
            input.put("overwritePolicy", Map.of("enum", List.of("REJECT_EXISTING", "REPLACE_EXISTING")));
        }
        if (saveInPlace) {
            input.put("expectedState", state());
        }
        if (open) {
            input.put("grantId", text(128));
            input.put("documentSnapshotId", text(128));
        }
        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("type", "boolean"));
        output.put("operationId", text(128));
        output.put(
                "outcome", Map.of("enum", List.of("QUEUED", "RUNNING", "EXECUTED", "NOT_APPLIED", "OUTCOME_UNKNOWN")));
        output.put("code", text(128));
        output.put("nativeStatus", Map.of("type", List.of("string", "null")));
        output.put("afterState", Map.of("oneOf", List.of(state(), Map.of("type", "null"))));
        for (String key : List.of("persistenceVerified", "reopenVerified", "retrySafe"))
            output.put(key, Map.of("const", false));
        return Map.of(
                "name",
                name,
                "title",
                saveAs
                        ? "Save model to authorized destination"
                        : saveInPlace
                                ? "Save active model in place"
                                : importPsd
                                        ? "Import authorized PSD into a new model"
                                        : open ? "Open authorized CMO3 or PSD" : "Read document file operation result",
                "description",
                importPsd
                        ? "Import an authorized PSD file directly into a new Cubism modeling document without blocking modal dialogs. Requires a same-session one-use READ grant with allowedExtensions=[psd] and a current documents.read snapshot. Automatically selects the recommended preview reduction ratio for large PSDs, creates Parts, ArtMeshes, default meshes, clipping masks, and standard parameters, and opens the new model document. Rediscover documents and spatial summary after EXECUTED."
                        : open
                                ? "Dispatch typed OPEN for CMO3 or PSD on reviewed Cubism releases. Requires a same-session one-use READ grant with allowedExtensions=[cmo3] or [psd], plus a current documents.read snapshot; works with an empty document inventory. Rechecks declared document metadata and active authoring binding before grant consumption and immediately before dispatch. SDK requires model read/write and file read permission; canonical regular-file use-point checks apply. Does not close existing documents, save, or bypass chooser approval. EXECUTED only means native open returned: it can focus an existing tab, import a PSD into a new model, or trigger async/UI work. afterState is best-effort active authoring readback, never proof that the authorized file loaded or freshly deserialized. Rediscover documents and geometry; no readiness/persistence/reopen claim. Uncertain native errors/timeouts require file_result, never replay. Results retained once per operation/session, no raw paths/handles."
                                : saveInPlace
                                        ? "Invokes native SAVE on the expected active model document in place without requiring a file chooser grant. expectedState is the six-field stored-authoring state, verified before dispatch. Use documents.save_as for unsaved documents or new destinations. EXTERNAL_SIDE_EFFECT, no Undo, no authoring transaction. Exact operationId replay returns retained outcome without another save; after timeout query documents.file_result."
                                        : saveAs
                                                ? "Invokes typed native SAVE_AS on the expected active model document using a same-session WRITE grant restricted to allowedExtensions=[cmo3], consumed once at host admission and released after completion. expectedState is the six-field stored-authoring state, not a geometry snapshot or persistence proof. Validates document/model/history before consumption and immediately before native dispatch. Supports REJECT_EXISTING or explicit REPLACE_EXISTING when replacing an authorized target. SDK/runtime file authorization and use-point guards remain authoritative. EXTERNAL_SIDE_EFFECT, no Undo, no authoring transaction. Exact operationId replay returns retained outcome without another save; up to 128 shared file operation identities/process without eviction. After timeout query documents.file_result, never blindly retry. EXECUTED means native command reported success (possibly a no-op), not verified bytes, hashes, source preservation or reopen consistency. FAILED/exception after dispatch is OUTCOME_UNKNOWN. No paths or native handles."
                                                : "Read same-session process-local file operation without waiting for UI. QUEUED/RUNNING/EXECUTED/NOT_APPLIED/OUTCOME_UNKNOWN are distinct. Missing result does not prove no filesystem effects. Native command completion does not prove persistence/reopen; recovery across sessions/restarts is not provided.",
                "inputSchema",
                object(input),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(object(output), object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        !saveAs && !saveInPlace && !open,
                        "destructiveHint",
                        saveAs || saveInPlace || open,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
