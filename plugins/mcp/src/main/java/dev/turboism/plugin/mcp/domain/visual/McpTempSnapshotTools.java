package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * MCP tool domain for reading and controlling native Cubism Editor modeling-view temporary
 * snapshots ({@link ModelingTempSnapshotService}) across slots {@code 0..3}.
 */
public final class McpTempSnapshotTools {

    /** Tool name for reading modeling-view temporary snapshot slot state. */
    public static final String TOOL_GET = "turboism.temp_snapshot.get";

    /** Tool name for saving, showing, toggling, or hiding modeling-view temporary snapshots. */
    public static final String TOOL_CONTROL = "turboism.temp_snapshot.control";

    private static final List<String> VERSIONS_5_0_PLUS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private static final List<String> ACTIONS = List.of("SAVE", "SHOW", "TOGGLE", "HIDE");

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpTempSnapshotTools} instance.
     *
     * @param cubism the Cubism facade
     * @param execution the MCP execution bridge
     */
    public McpTempSnapshotTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the MCP tool catalog for modeling-view temporary snapshot operations.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_GET,
                                "Read modeling-view temporary snapshot state",
                                "Reads the current state of the 4 native Cubism Editor modeling-view temporary "
                                        + "snapshot slots (0..3), including which slots are saved, which slot is "
                                        + "currently visible, and whether a save capture is pending. Fails closed "
                                        + "outside modeling views.",
                                getInputSchema(),
                                getOutputSchema(),
                                true,
                                true),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.temp-snapshot.modeling-view", VERSIONS_5_0_PLUS),
                        execution,
                        this::getTempSnapshotState),
                McpRegisteredTool.typed(
                        toolDefinition(
                                TOOL_CONTROL,
                                "Control modeling-view temporary snapshots",
                                "Saves, shows, toggles, or hides native Cubism Editor modeling-view temporary "
                                        + "snapshots across slots 0..3. Requires slotIndex (0..3) for SAVE, SHOW, "
                                        + "and TOGGLE actions; ignores slotIndex for HIDE. Fails closed outside "
                                        + "modeling views.",
                                controlInputSchema(),
                                controlOutputSchema(),
                                false,
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact("cubism.temp-snapshot.modeling-view", VERSIONS_5_0_PLUS),
                        execution,
                        this::controlTempSnapshot)));
    }

    private ModelingTempSnapshotService service() {
        return cubism.tempSnapshots();
    }

    private Map<String, Object> getTempSnapshotState(final Map<String, Object> args) {
        final ModelingTempSnapshotService svc = service();
        final TempSnapshotState state = svc.state();
        return envelope(stateMap(svc.isAvailable(), state));
    }

    private Map<String, Object> controlTempSnapshot(final Map<String, Object> args) {
        final String actionRaw = McpToolArgParsers.requiredTrimmedText(args, "action", 32);
        final String action = actionRaw.toUpperCase(Locale.ROOT);
        if (!ACTIONS.contains(action)) {
            throw new IllegalArgumentException("Invalid action '" + actionRaw + "'; expected one of " + ACTIONS);
        }
        final ModelingTempSnapshotService svc = service();
        final TempSnapshotOperationResult result;
        if ("HIDE".equals(action)) {
            result = svc.hide();
        } else {
            final int slotIndex = McpToolArgParsers.requiredInt(args, "slotIndex");
            result = switch (action) {
                case "SAVE" -> svc.save(slotIndex);
                case "SHOW" -> svc.show(slotIndex);
                case "TOGGLE" -> svc.toggle(slotIndex);
                default -> throw new IllegalArgumentException("Unsupported action: " + action);
            };
        }
        final TempSnapshotOperationStatus status = result.status();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", result.succeeded());
        body.put("message", result.detail());
        body.put("action", action);
        body.put("status", status.name());
        body.put("succeeded", result.succeeded());
        body.put("slotIndex", result.slotIndex());
        body.put("detail", result.detail());
        body.put("state", stateMap(svc.isAvailable(), result.state()));
        return envelope(body);
    }

    private static Map<String, Object> stateMap(final boolean serviceAvailable, final TempSnapshotState state) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("serviceAvailable", serviceAvailable);
        map.put("available", state.available());
        map.put("modelingViewActive", state.modelingViewActive());
        map.put("slotCount", ModelingTempSnapshotService.SLOT_COUNT);
        map.put("visibleSlotIndex", state.visibleSlotIndex());
        map.put("pendingSaveSlotIndex", state.pendingSaveSlotIndex());
        map.put(
                "slots",
                state.slots().stream().map(McpTempSnapshotTools::slotMap).toList());
        return map;
    }

    private static Map<String, Object> slotMap(final TempSnapshotSlotState slot) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("slotIndex", slot.slotIndex());
        map.put("saved", slot.saved());
        map.put("visible", slot.visible());
        map.put("savePending", slot.savePending());
        return map;
    }

    private static Map<String, Object> getInputSchema() {
        return object(Map.of(), List.of());
    }

    private static Map<String, Object> slotSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("slotIndex", integerSchema("Zero-based temporary snapshot slot index (0..3).", 0, 3));
        props.put("saved", booleanSchema());
        props.put("visible", booleanSchema());
        props.put("savePending", booleanSchema());
        return object(props, List.of("slotIndex", "saved", "visible", "savePending"));
    }

    private static Map<String, Object> getOutputSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("serviceAvailable", booleanSchema());
        props.put("available", booleanSchema());
        props.put("modelingViewActive", booleanSchema());
        props.put("slotCount", integerSchema("Number of native temporary snapshot slots (4).", 4, 4));
        props.put("visibleSlotIndex", integerSchema("Currently visible slot index (0..3), or -1 if none.", -1, 3));
        props.put(
                "pendingSaveSlotIndex",
                integerSchema("Slot index with a pending save capture (0..3), or -1 if none.", -1, 3));
        props.put("slots", array(slotSchema(), 0, 4));
        return object(
                props,
                List.of(
                        "serviceAvailable",
                        "available",
                        "modelingViewActive",
                        "slotCount",
                        "visibleSlotIndex",
                        "pendingSaveSlotIndex",
                        "slots"));
    }

    private static Map<String, Object> controlInputSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("action", enumSchema("Temporary snapshot action to perform: SAVE, SHOW, TOGGLE, or HIDE.", ACTIONS));
        props.put(
                "slotIndex", integerSchema("Zero-based slot index (0..3). Required for SAVE, SHOW, and TOGGLE.", 0, 3));
        return object(props, List.of("action"));
    }

    private static Map<String, Object> controlOutputSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("ok", booleanSchema());
        props.put("message", stringSchema());
        props.put("action", enumSchema("Action requested.", ACTIONS));
        props.put("status", stringSchema());
        props.put("succeeded", booleanSchema());
        props.put("slotIndex", integerSchema("Target slot index (0..3), or -1 if not slot-specific.", -1, 3));
        props.put("detail", stringSchema());
        props.put("state", getOutputSchema());
        return object(props, List.of("ok", "message", "action", "status", "succeeded", "slotIndex", "detail", "state"));
    }

    private static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema,
            final boolean readOnly,
            final boolean idempotent) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                readOnly,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                idempotent,
                                "openWorldHint",
                                false)));
    }
}
