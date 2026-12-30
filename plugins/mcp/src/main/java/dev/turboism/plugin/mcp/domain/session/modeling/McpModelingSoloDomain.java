package dev.turboism.plugin.mcp.domain.session.modeling;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.booleanSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.boundedArray;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;
import static dev.turboism.plugin.mcp.support.McpSchemas.nonNegativeInteger;
import static dev.turboism.plugin.mcp.support.McpSchemas.numberSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;
import static dev.turboism.plugin.mcp.support.McpSchemas.stringSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.text;

import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * MCP tool and resource domain for Cubism modeling-view solo mode (5.0.00–5.3.05) and 5.3.00+
 * solo opacity/color display controls.
 *
 * <p>Exposes {@value #READ_TOOL}, {@value #WRITE_TOOL}, and the read-only resource
 * {@value #SOLO_RESOURCE}. All live reads and mutations execute on the Swing EDT via
 * {@link McpExecutionAffinity#UI_THREAD}. Mutations update transient modeling-view state and
 * native temporary solo locks without modifying the model file or Undo history stack.</p>
 */
public final class McpModelingSoloDomain {

    /** Tool name for reading active modeling-view solo state. */
    public static final String READ_TOOL = "turboism.modeling.solo.read";
    /** Tool name for updating active modeling-view solo state. */
    public static final String WRITE_TOOL = "turboism.modeling.solo.write";
    /** Read-only resource URI exposing active modeling-view solo state. */
    public static final String SOLO_RESOURCE = "turboism://active/modeling/solo";
    /** Provider capability ID for modeling-view solo mode. */
    public static final String PROVIDER_CAPABILITY_ID = "cubism.modeling.solo";

    private static final String JSON_MIME_TYPE = "application/json";
    private static final int MAX_TARGET_OBJECT_IDS = 4096;
    private static final int MAX_OBJECT_ID_LENGTH = 256;
    private static final List<String> CORE_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    private static final List<String> DISPLAY_CONTROL_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.3.00").stream().sorted().toList();

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpModelingSoloDomain} instance.
     *
     * @param cubism Cubism facade
     * @param execution MCP execution bridge
     */
    public McpModelingSoloDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Returns the MCP tool catalog for modeling-view solo mode.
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
     * Returns the MCP resource catalog exposing {@value #SOLO_RESOURCE}.
     *
     * @return resource catalog
     */
    public McpResourceCatalog resources() {
        final List<Map<String, Object>> definitions = List.of(immutableMap(
                entry("uri", SOLO_RESOURCE),
                entry("name", "Active modeling-view solo state"),
                entry(
                        "description",
                        "Live Cubism modeling-view solo state, target object IDs, mask color, temporary lock summary, "
                                + "and Cubism 5.3.00+ display-control flags. Updated push-style via "
                                + "ModelingSoloStateChangedEvent."),
                entry("mimeType", JSON_MIME_TYPE)));
        return new McpResourceCatalog(definitions, List.of(), uri -> {
            if (!SOLO_RESOURCE.equals(uri)) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            final Map<String, Object> payload = execution.ui(this::readSoloResourcePayload);
            return List.of(immutableMap(
                    entry("uri", SOLO_RESOURCE),
                    entry("mimeType", JSON_MIME_TYPE),
                    entry("text", Json.stringify(payload))));
        });
    }

    private Map<String, Object> readSoloResourcePayload() {
        final CubismModel activeModel = resolveActiveModelOrNull();
        if (activeModel == null) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", false);
            out.put("reason", "No active Cubism model document.");
            return Collections.unmodifiableMap(out);
        }
        final ModelingSoloService service = activeModel.modelingSolo();
        if (!service.isAvailable()) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", false);
            out.put("reason", "Modeling solo mode is unavailable for the active view.");
            return Collections.unmodifiableMap(out);
        }
        try {
            final ModelingSoloState state = service.state();
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", true);
            out.put("state", stateMap(state));
            out.put("temporaryLockSummary", temporaryLockSummary(state));
            return Collections.unmodifiableMap(out);
        } catch (RuntimeException failure) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("available", false);
            out.put("reason", safeMessage(failure));
            return Collections.unmodifiableMap(out);
        }
    }

    private Map<String, Object> dispatchRead() {
        try {
            final CubismModel activeModel = resolveActiveModelOrNull();
            if (activeModel == null) {
                return errorMap("NO_ACTIVE_MODEL", "No active Cubism model document.");
            }
            final ModelingSoloService service = activeModel.modelingSolo();
            if (!service.isAvailable()) {
                return errorMap("UNAVAILABLE", "Modeling solo mode is unavailable for the active view.");
            }
            final ModelingSoloState state = service.state();
            return successMap(state);
        } catch (RuntimeException failure) {
            return errorMap(failure.getClass().getSimpleName(), safeMessage(failure));
        }
    }

    private Map<String, Object> dispatchWrite(final Map<String, Object> args) {
        try {
            final ModelingSoloUpdateRequest request = parseUpdateRequest(args);
            if (!request.hasChanges()) {
                return errorMap("INVALID_ARGUMENT", "At least one solo field must be provided.");
            }
            final CubismModel activeModel = resolveActiveModelOrNull();
            if (activeModel == null) {
                return errorMap("NO_ACTIVE_MODEL", "No active Cubism model document.");
            }
            final ModelingSoloService service = activeModel.modelingSolo();
            if (!service.isAvailable()) {
                return errorMap("UNAVAILABLE", "Modeling solo mode is unavailable for the active view.");
            }
            final ModelingSoloState state = service.update(request);
            return successMap(state);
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

    private static ModelingSoloUpdateRequest parseUpdateRequest(final Map<String, Object> args) {
        final Boolean active = McpToolArgParsers.optionalNullableBoolean(args, "active");
        final Optional<List<String>> targetObjectIds = parseTargetObjectIds(args);
        final Optional<Color> maskColorRgba = parseMaskColorRgba(args);
        final Boolean applyOpacity = McpToolArgParsers.optionalNullableBoolean(args, "applyOpacity");
        final Boolean applyColor = McpToolArgParsers.optionalNullableBoolean(args, "applyColor");
        return new ModelingSoloUpdateRequest(
                Optional.ofNullable(active),
                targetObjectIds,
                maskColorRgba,
                Optional.ofNullable(applyOpacity),
                Optional.ofNullable(applyColor));
    }

    private static Optional<List<String>> parseTargetObjectIds(final Map<String, Object> args) {
        if (args == null || !args.containsKey("targetObjectIds") || args.get("targetObjectIds") == null) {
            return Optional.empty();
        }
        final Object raw = args.get("targetObjectIds");
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("targetObjectIds must be an array of strings");
        }
        if (list.size() > MAX_TARGET_OBJECT_IDS) {
            throw new IllegalArgumentException("targetObjectIds exceeds maximum length " + MAX_TARGET_OBJECT_IDS);
        }
        final List<String> ids = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Object entry = list.get(i);
            if (!(entry instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("targetObjectIds[" + i + "] must be a non-blank string");
            }
            if (text.length() > MAX_OBJECT_ID_LENGTH) {
                throw new IllegalArgumentException(
                        "targetObjectIds[" + i + "] exceeds maximum length " + MAX_OBJECT_ID_LENGTH);
            }
            ids.add(text);
        }
        return Optional.of(List.copyOf(ids));
    }

    private static Optional<Color> parseMaskColorRgba(final Map<String, Object> args) {
        if (args == null || !args.containsKey("maskColorRgba") || args.get("maskColorRgba") == null) {
            return Optional.empty();
        }
        final Object raw = args.get("maskColorRgba");
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("maskColorRgba must be an object with red, green, blue, alpha");
        }
        final float red = parseColorChannel(map, "red");
        final float green = parseColorChannel(map, "green");
        final float blue = parseColorChannel(map, "blue");
        final float alpha = parseColorChannel(map, "alpha");
        return Optional.of(new Color(red, green, blue, alpha));
    }

    private static float parseColorChannel(final Map<?, ?> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("maskColorRgba." + key + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException("maskColorRgba." + key + " must be between 0.0 and 1.0");
        }
        return (float) value;
    }

    private static Map<String, Object> successMap(final ModelingSoloState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("available", true);
        out.put("state", stateMap(state));
        out.put("temporaryLockSummary", temporaryLockSummary(state));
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

    private static Map<String, Object> stateMap(final ModelingSoloState state) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("active", state.active());
        map.put("targetObjectIds", state.targetObjectIds());
        map.put("maskColorRgba", colorMap(state.maskColorRgba()));
        map.put("supportsDisplayControls", state.supportsDisplayControls());
        if (state.supportsDisplayControls()) {
            map.put("applyOpacity", state.applyOpacity().orElseThrow());
            map.put("applyColor", state.applyColor().orElseThrow());
        }
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> colorMap(final Color color) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("red", color.red());
        map.put("green", color.green());
        map.put("blue", color.blue());
        map.put("alpha", color.alpha());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> temporaryLockSummary(final ModelingSoloState state) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("temporaryLocksActive", state.active());
        map.put("targetObjectCount", state.targetObjectIds().size());
        map.put("nonTargetObjectsLocked", state.active());
        map.put("persistedToModel", false);
        map.put("recordedInUndoHistory", false);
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
                entry("title", "Read Modeling-View Solo State"),
                entry(
                        "description",
                        "Reads the active Cubism modeling view's solo state, target object IDs, mask color, "
                                + "temporary lock summary, and Cubism 5.3.00+ solo opacity/color display controls."),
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
                entry("title", "Update Modeling-View Solo State"),
                entry(
                        "description",
                        "Updates the active Cubism modeling view's solo mode, target object IDs, mask color, and "
                                + "(on Cubism 5.3.00+) solo opacity/color display controls in a single EDT pass, "
                                + "synchronizing native temporary solo locks without modifying the model file or Undo history."),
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
                        entry("active", booleanSchema()),
                        entry("targetObjectIds", boundedArray(text(MAX_OBJECT_ID_LENGTH), MAX_TARGET_OBJECT_IDS)),
                        entry("maskColorRgba", colorSchema()),
                        entry("applyOpacity", booleanSchema()),
                        entry("applyColor", booleanSchema())),
                List.of());
    }

    private static Map<String, Object> outputSchema() {
        return object(
                properties(
                        entry("ok", booleanSchema()),
                        entry("available", booleanSchema()),
                        entry("state", stateSchema()),
                        entry("temporaryLockSummary", temporaryLockSummarySchema()),
                        entry("error", stringSchema()),
                        entry("message", stringSchema())),
                List.of("ok", "available"));
    }

    private static Map<String, Object> stateSchema() {
        return object(
                properties(
                        entry("active", booleanSchema()),
                        entry("targetObjectIds", array(stringSchema())),
                        entry("maskColorRgba", colorSchema()),
                        entry("supportsDisplayControls", booleanSchema()),
                        entry("applyOpacity", booleanSchema()),
                        entry("applyColor", booleanSchema())),
                List.of("active", "targetObjectIds", "maskColorRgba", "supportsDisplayControls"));
    }

    private static Map<String, Object> colorSchema() {
        return object(properties(
                entry("red", numberSchema()),
                entry("green", numberSchema()),
                entry("blue", numberSchema()),
                entry("alpha", numberSchema())));
    }

    private static Map<String, Object> temporaryLockSummarySchema() {
        return object(properties(
                entry("temporaryLocksActive", booleanSchema()),
                entry("targetObjectCount", nonNegativeInteger()),
                entry("nonTargetObjectsLocked", booleanSchema()),
                entry("persistedToModel", booleanSchema()),
                entry("recordedInUndoHistory", booleanSchema())));
    }

    private static McpVersionSupport readVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                CORE_SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "read_solo",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                CORE_SUPPORTED_VERSIONS,
                                "Read active modeling-view solo state, target object IDs, and mask color (Cubism 5.0.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "read_display_controls",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                DISPLAY_CONTROL_SUPPORTED_VERSIONS,
                                "Read solo applyOpacity and applyColor display-control flags (Cubism 5.3.00+).")));
    }

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                CORE_SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "update_solo",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                CORE_SUPPORTED_VERSIONS,
                                "Update modeling-view solo active flag, target object IDs, and mask color, synchronizing temporary locks (Cubism 5.0.00+)."),
                        McpVersionSupport.OperationSupport.available(
                                "update_display_controls",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                DISPLAY_CONTROL_SUPPORTED_VERSIONS,
                                "Update solo applyOpacity and applyColor display-control flags (Cubism 5.3.00+).")));
    }
}
