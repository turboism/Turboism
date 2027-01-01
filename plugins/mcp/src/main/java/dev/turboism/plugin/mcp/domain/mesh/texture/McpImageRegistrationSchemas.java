package dev.turboism.plugin.mcp.domain.mesh.texture;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.geometry.quality.McpUvAlphaCoverage;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import java.util.*;

/** Cross-package type {@code McpImageRegistrationSchemas}. */
public final class McpImageRegistrationSchemas {
    /**
     * Handles definition.
     *
     * @param name the name
     * @return the result
     */
    public static Map<String, Object> definition(String name) {
        boolean replace = name.equals(McpImageRegistrationDomain.REPLACE),
                start = name.equals(McpImageRegistrationDomain.START) || replace,
                cancel = name.equals(McpImageRegistrationDomain.CANCEL);
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        if (start) {
            for (String field : List.of("documentId", "modelId", "objectId")) input.put(field, text(4096));
            input.put("snapshotId", text(128));
            input.put("grantId", text(128));
            input.put("name", text(128));
            input.put("maxPngBytes", integer(1, McpImageRegistrationDomain.MAX_PNG_BYTES));
            input.put("maxPixels", integer(1, McpImageRegistrationDomain.MAX_PIXELS));
            input.put("expectedSha256", Map.of("type", "string", "pattern", "^[0-9a-f]{64}$"));
            if (replace) {
                input.put("syncSourceUvs", Map.of("type", "boolean"));
                input.put("removePreviousInputs", Map.of("type", "boolean"));
                input.put("textureCoverageThresholds", McpUvAlphaCoverage.thresholdsSchema());
            }
        } else if (!cancel) {
            input.put(McpJobAwait.PARAM, McpJobAwait.schemaProperty());
        }
        var required = new ArrayList<>(input.keySet());
        required.remove("expectedSha256");
        required.remove("syncSourceUvs");
        required.remove("removePreviousInputs");
        required.remove("textureCoverageThresholds");
        required.remove(McpJobAwait.PARAM);
        // Bind outputSchema properties map is constructed as Map<String, Object>.
        @SuppressWarnings("unchecked")
        var writeFields = new LinkedHashMap<>(
                (Map<String, Object>) ((Map<?, ?>) McpImageBindingSchemas.definition(McpImageBindingDomain.BIND)
                                .get("outputSchema"))
                        .get("properties"));
        writeFields.put("rawImageId", Map.of("type", List.of("string", "null"), "maxLength", 4096));
        var requiredWriteFields = List.copyOf(writeFields.keySet());
        writeFields.put("textureCoverage", nullable(coverageReportSchema()));
        var file = object(Map.of(
                "sha256",
                Map.of("type", "string", "pattern", "^[0-9a-f]{64}$"),
                "byteLength",
                integer(1, McpImageRegistrationDomain.MAX_PNG_BYTES),
                "width",
                integer(1, 8192),
                "height",
                integer(1, 8192),
                "fileStability",
                Map.of("const", "UNPROVEN")));
        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("type", "boolean"));
        output.put("operationId", text(128));
        output.put(
                "phase",
                Map.of(
                        "enum",
                        List.of(
                                "QUEUED",
                                "PREFLIGHT",
                                "READING",
                                "VALIDATING",
                                "HOST_PENDING",
                                "HOST_RUNNING",
                                "TERMINAL")));
        output.put(
                "outcome",
                Map.of(
                        "enum",
                        List.of(
                                "RUNNING",
                                "CANCELLED",
                                "NOT_APPLIED",
                                "APPLIED",
                                "NO_CHANGE",
                                "ROLLED_BACK",
                                "OUTCOME_UNKNOWN",
                                "APPLIED_WITH_READBACK_WARNING")));
        output.put("code", text(128));
        output.put("startedAt", text(64));
        output.put("completedAt", Map.of("type", List.of("string", "null")));
        output.put("cancelRequested", Map.of("type", "boolean"));
        output.put("hostAdmitted", Map.of("type", "boolean"));
        output.put("hostCancellationConfirmed", Map.of("const", false));
        output.put("fileEvidence", nullable(file));
        output.put("writeResult", nullable(object(writeFields, requiredWriteFields)));
        return Map.of(
                "name",
                name,
                "title",
                replace
                        ? "Register and replace image on a bound ArtMesh"
                        : start
                                ? "Register and bind an authorized PNG"
                                : cancel ? "Request PNG registration cancellation" : "Read PNG registration job result",
                "description",
                replace
                        ? "Asynchronous single-target authorized PNG registration and texture replacement for an already-bound ArtMesh (including targets under parent deformers). Reuses one-use READ png grant, SHA-256 verification, and 16MiB/16M pixel budgets. Preflight rejects unbound, locked, or stale targets before grant consumption. Executes registration and texture-input rebind inside one atomic native Undo transaction, preserving mesh topology, deformer hierarchy, and parameter keyframes, and reports post-commit UV alpha coverage (uncoveredOpaqueFraction)."
                        : "Asynchronous single-target authorized PNG registration and ArtMesh binding. Start requires a real assets.binding.read snapshot, same-session one-use READ grant with exactly png extension filter, explicit name and maxPngBytes (1..16MiB)/maxPixels (1..16777216). Optional expectedSha256 pins the actual read content. No paths/base64, files are never written. Preflight rejects bound/locked/parent-deformed targets, stale history/native geometry/parents/catalog and full budgets before grant consumption; all state is rechecked at native admission after the read, including snapshot TTL. Header dimensions must be positive, <=8192 each and within declared pixel budget. SDK bounded AuthorizedImageContent validates PNG header; native Runtime verifies actual decode/dimensions. One job globally retains the read/worker/host slot until actual completion; max128 operation identities, exact replay does not reread/register. Poll result; explicit cancel only prevents native admission before hostAdmitted. Cancel, request Abort, disconnect or server stop never claim native rollback/cancellation after admission. Pending native file reads are not cancelled and retain their lease until actual completion. Full authoring/input/parent/lock/history/registered metadata CAS and owned SDK transaction; new raw image/group/model image and binding must read back exactly, with prior images/UV/topology/forms unchanged. Runtime permissions/exact-host Undo/hierarchy/extension admission remain authoritative. In-transaction failure rolls back or returns recovery failure OUTCOME_UNKNOWN. writeResult is the historical receipt, with actual rawImageId/textureInput when known; post-commit read failure warns, response loss is unknown, never blind retry. Hashes in writeResult cover source GUID and full before/expected-after binding/raw-image metadata (not geometry/pixels); fileEvidence hash covers the exact immutable authorized bytes, not file stability or saved-model association. Results do not retain or return image bytes. Session close prevents pre-host work and drops result access; missing result does not prove unchanged model. Not transactionEligible. No PSD import, arbitrary rebinding, atlas packing, GPU visibility or real-host acceptance claim.",
                "inputSchema",
                Map.of("type", "object", "properties", input, "required", required, "additionalProperties", false),
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(object(output), object(Map.of("ok", Map.of("const", false), "error", text(128))))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        !start && !cancel,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> coverageReportSchema() {
        var props = new LinkedHashMap<String, Object>();
        Object rawProps = McpUvAlphaCoverage.summarySchema().get("properties");
        if (rawProps instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                if (entry.getKey() instanceof String key) {
                    props.put(key, entry.getValue());
                }
            }
        }
        props.put("uncoveredExceeded", Map.of("type", "boolean"));
        props.put("maximumUncoveredOpaqueFraction", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("recommendation", Map.of("type", List.of("string", "null")));
        return object(props);
    }
}
