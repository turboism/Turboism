package dev.turboism.plugin.mcp.domain.session.modeling;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.booleanSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;
import static dev.turboism.plugin.mcp.support.McpSchemas.stringSchema;

import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotSlotState;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * MCP tool and resource domain for Cubism modeling-view 4-slot temporary snapshots (5.0.00–5.3.05).
 *
 * <p>Exposes {@value #READ_TOOL}, {@value #WRITE_TOOL}, and the on-demand read-only resource
 * {@value #TEMP_SNAPSHOT_RESOURCE}. All live reads and mutations execute synchronously on the Swing
 * EDT via {@link McpExecutionAffinity#UI_THREAD}.</p>
 */
public final class McpModelingTempSnapshotDomain {

    /** Tool name for reading active modeling-view temporary snapshot state. */
    public static final String READ_TOOL = "turboism.modeling.temp_snapshot.read";
    /** Tool name for saving, showing, or hiding a modeling-view temporary snapshot slot. */
    public static final String WRITE_TOOL = "turboism.modeling.temp_snapshot.write";
    /** Read-only resource URI exposing active modeling-view temporary snapshot state. */
    public static final String TEMP_SNAPSHOT_RESOURCE = "turboism://active/modeling/temp_snapshot";
    /** Provider capability ID for modeling-view temporary snapshots. */
    public static final String PROVIDER_CAPABILITY_ID = "cubism.modeling.temp_snapshot";

    private static final String JSON_MIME_TYPE = "application/json";
    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpModelingTempSnapshotDomain} instance.
     *
     * @param cubism Cubism facade
     * @param execution MCP execution bridge
     */
    public McpModelingTempSnapshotDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Returns the MCP tool catalog for modeling-view temporary snapshots.
     *
     * @return tool catalog containing read and write tools
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readToolDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        readVersionSupport(),
                        execution,
                        args -> toolEnvelope(dispatchRead())),
                McpRegisteredTool.typed(
                        writeToolDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        writeVersionSupport(),
                        execution,
                        args -> toolEnvelope(dispatchWrite(args)))));
    }

    /**
     * Returns the MCP resource catalog exposing {@value #TEMP_SNAPSHOT_RESOURCE}.
     *
     * @return resource catalog
     */
    public McpResourceCatalog resources() {
        final List<Map<String, Object>> definitions = List.of(immutableMap(
                entry("uri", TEMP_SNAPSHOT_RESOURCE),
                entry("name", "Active modeling-view temporary snapshots"),
                entry(
                        "description",
                        "On-demand read-only snapshot of the active Cubism modeling view's 4 temporary snapshot "
                                + "slots (0..3), including occupancy, visibility, and pending save status."),
                entry("mimeType", JSON_MIME_TYPE)));
        return new McpResourceCatalog(definitions, List.of(), uri -> {
            if (!TEMP_SNAPSHOT_RESOURCE.equals(uri)) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            final Map<String, Object> payload = execution.ui(this::readResourcePayload);
            return List.of(immutableMap(
                    entry("uri", TEMP_SNAPSHOT_RESOURCE),
                    entry("mimeType", JSON_MIME_TYPE),
                    entry("text", Json.stringify(payload))));
        });
    }

    private Map<String, Object> readResourcePayload() {
        final CubismModel activeModel = resolveActiveModelOrNull();
        if (activeModel == null) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", false);
            out.put("reason", "No active Cubism model document.");
            out.put("state", stateMap(ModelingTempSnapshotState.empty(false)));
            return Collections.unmodifiableMap(out);
        }
        try {
            final ModelingTempSnapshotService service = activeModel.modelingTempSnapshots();
            final ModelingTempSnapshotState state = service.state();
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", state.available());
            out.put("state", stateMap(state));
            if (!state.available()) {
                out.put(
                        "reason",
                        state.modelingViewActive()
                                ? "Modeling temporary snapshots are unavailable for the active view."
                                : "Active Cubism view is not a modeling view.");
            }
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", false);
            out.put("reason", safeMessage(failure));
            out.put("state", stateMap(ModelingTempSnapshotState.empty(false)));
            return Collections.unmodifiableMap(out);
        }
    }

    private Map<String, Object> dispatchRead() {
        try {
            final CubismModel activeModel = resolveActiveModelOrNull();
            if (activeModel == null) {
                return errorMap("NO_ACTIVE_MODEL", "No active Cubism model document.");
            }
            final ModelingTempSnapshotService service = activeModel.modelingTempSnapshots();
            final ModelingTempSnapshotState state = service.state();
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("available", state.available());
            out.put("state", stateMap(state));
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            return errorMap(failure.getClass().getSimpleName(), safeMessage(failure));
        }
    }

    private Map<String, Object> dispatchWrite(final Map<String, Object> args) {
        try {
            final String action = parseAction(args);
            final int slotIndex = parseSlotIndex(args);
            final CubismModel activeModel = resolveActiveModelOrNull();
            if (activeModel == null) {
                return errorMap("NO_ACTIVE_MODEL", "No active Cubism model document.");
            }
            final ModelingTempSnapshotService service = activeModel.modelingTempSnapshots();
            final ModelingTempSnapshotOperationResult result =
                    switch (action) {
                        case "save" -> service.save(slotIndex);
                        case "show" -> service.setVisible(slotIndex, true);
                        case "hide" -> service.setVisible(slotIndex, false);
                        default ->
                            throw new IllegalArgumentException(
                                    "Unsupported action '" + action + "'. Expected one of: save, show, hide.");
                    };
            return operationResultMap(result);
        } catch (RuntimeException failure) {
            return errorMap(failure.getClass().getSimpleName(), safeMessage(failure));
        }
    }

    private CubismModel resolveActiveModelOrNull() {
        if (!cubism.model().isAvailable()) {
            return null;
        }
        try {
            return cubism.model().active();
        } catch (IllegalStateException noActiveModel) {
            return null;
        }
    }

    private static String parseAction(final Map<String, Object> args) {
        if (args == null || !(args.get("action") instanceof String raw) || raw.isBlank()) {
            throw new IllegalArgumentException("action is required and must be one of: save, show, hide.");
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        if (!"save".equals(normalized) && !"show".equals(normalized) && !"hide".equals(normalized)) {
            throw new IllegalArgumentException("Unsupported action '" + raw + "'. Expected one of: save, show, hide.");
        }
        return normalized;
    }

    private static int parseSlotIndex(final Map<String, Object> args) {
        if (args == null || !args.containsKey("slotIndex") || args.get("slotIndex") == null) {
            throw new IllegalArgumentException("slotIndex is required and must be an integer between 0 and 3.");
        }
        final Object raw = args.get("slotIndex");
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("slotIndex must be an integer between 0 and 3.");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("slotIndex must be an integer between 0 and 3.");
        }
        return (int) d;
    }

    private static Map<String, Object> operationResultMap(final ModelingTempSnapshotOperationResult result) {
        final ModelingTempSnapshotOperationStatus status = result.status();
        final Map<String, Object> out = new LinkedHashMap<>();
        final boolean ok = result.succeeded();
        out.put("ok", ok);
        out.put("available", result.state().available());
        out.put("status", status.name());
        out.put("slotIndex", result.slotIndex());
        out.put("detail", result.detail());
        out.put("state", stateMap(result.state()));
        if (!ok) {
            out.put("error", status.name());
            out.put("message", result.detail());
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> errorMap(final String error, final String message) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("available", false);
        out.put("error", error);
        out.put("message", message);
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> stateMap(final ModelingTempSnapshotState state) {
        final List<Map<String, Object>> slots = new ArrayList<>(state.slots().size());
        for (ModelingTempSnapshotSlotState slot : state.slots()) {
            final Map<String, Object> slotMap = new LinkedHashMap<>();
            slotMap.put("slotIndex", slot.slotIndex());
            slotMap.put("saved", slot.saved());
            slotMap.put("visible", slot.visible());
            slotMap.put("savePending", slot.savePending());
            slots.add(Collections.unmodifiableMap(slotMap));
        }
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", state.available());
        map.put("modelingViewActive", state.modelingViewActive());
        map.put("slotCount", ModelingTempSnapshotService.SLOT_COUNT);
        map.put("visibleSlotIndex", state.visibleSlotIndex());
        map.put("pendingSaveSlotIndex", state.pendingSaveSlotIndex());
        map.put("slots", Collections.unmodifiableList(slots));
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> toolEnvelope(final Map<String, Object> structured) {
        final boolean isError = !Boolean.TRUE.equals(structured.get("ok"));
        return immutableMap(
                entry(
                        "content",
                        List.of(immutableMap(entry("type", "text"), entry("text", Json.stringify(structured))))),
                entry("structuredContent", structured),
                entry("isError", isError));
    }

    private static Map<String, Object> readToolDefinition() {
        return immutableMap(
                entry("name", READ_TOOL),
                entry("title", "Read Modeling-View Temporary Snapshots"),
                entry(
                        "description",
                        "Reads the active Cubism modeling view's temporary snapshot availability and all 4 slot "
                                + "states (0..3: saved, visible, savePending) on demand."),
                entry("inputSchema", object(properties(), List.of())),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true),
                                entry("openWorldHint", false))));
    }

    private static Map<String, Object> writeToolDefinition() {
        return immutableMap(
                entry("name", WRITE_TOOL),
                entry("title", "Control Modeling-View Temporary Snapshots"),
                entry(
                        "description",
                        "Saves the current modeling canvas deformation into a temporary snapshot slot (0..3), or "
                                + "deterministically shows or hides a slot's overlay without accidental toggle flips."),
                entry("inputSchema", writeInputSchema()),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true),
                                entry("openWorldHint", false))));
    }

    private static Map<String, Object> writeInputSchema() {
        return object(
                properties(
                        entry(
                                "action",
                                immutableMap(entry("type", "string"), entry("enum", List.of("save", "show", "hide")))),
                        entry(
                                "slotIndex",
                                immutableMap(
                                        entry("type", "integer"),
                                        entry("minimum", 0),
                                        entry("maximum", ModelingTempSnapshotService.SLOT_COUNT - 1)))),
                List.of("action", "slotIndex"));
    }

    private static Map<String, Object> outputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("available", booleanSchema()),
                        entry("status", stringSchema()),
                        entry("slotIndex", immutableMap(entry("type", "integer"))),
                        entry("detail", stringSchema()),
                        entry("state", stateSchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok", "available"));
    }

    private static Map<String, Object> stateSchema() {
        return object(
                properties(
                        entry("available", booleanSchema()),
                        entry("modelingViewActive", booleanSchema()),
                        entry("slotCount", immutableMap(entry("type", "integer"))),
                        entry("visibleSlotIndex", immutableMap(entry("type", "integer"))),
                        entry("pendingSaveSlotIndex", immutableMap(entry("type", "integer"))),
                        entry("slots", array(slotSchema()))),
                List.of(
                        "available",
                        "modelingViewActive",
                        "slotCount",
                        "visibleSlotIndex",
                        "pendingSaveSlotIndex",
                        "slots"));
    }

    private static Map<String, Object> slotSchema() {
        return object(
                properties(
                        entry("slotIndex", immutableMap(entry("type", "integer"))),
                        entry("saved", booleanSchema()),
                        entry("visible", booleanSchema()),
                        entry("savePending", booleanSchema())),
                List.of("slotIndex", "saved", "visible", "savePending"));
    }

    private static McpVersionSupport readVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "read_temp_snapshot",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Read active modeling-view 4-slot temporary snapshot availability and slot states (Cubism 5.0.00+).")));
    }

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "control_temp_snapshot",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Save, deterministically show, or deterministically hide a modeling-view temporary snapshot slot (Cubism 5.0.00+).")));
    }
}
