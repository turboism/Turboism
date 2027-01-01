package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requireObject;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredFiniteDouble;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredFiniteFloat;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpExtensionToolSupport;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism Auto Sway ({@code AutoYure}) inspection and standalone native-Undo authoring on
 * Cubism Editor 5.1.00 through 5.3.05.
 */
public final class McpAutoYureDomain {

    /** Constant or field for read. */
    public static final String READ = "turboism.auto_yure.read";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.auto_yure.apply";

    /** Constant or field for op apply binding. */
    public static final String OP_APPLY_BINDING = "apply_binding";
    /** Constant or field for op remove binding. */
    public static final String OP_REMOVE_BINDING = "remove_binding";

    private static final List<String> OPERATIONS = List.of(OP_APPLY_BINDING, OP_REMOVE_BINDING);
    private static final List<String> ROOT_DIRECTIONS = List.of("TOP", "RIGHT", "BOTTOM", "LEFT");

    private static final int MAX_ID_LENGTH = 256;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS =
            Set.of("expectedState", "operation", "deformerId", "parameterId", "config");
    private static final Set<String> CONFIG_KEYS = Set.of("left", "right", "syncLeftRight", "rootDirection", "isFlip");
    private static final Set<String> DEFORM_CONFIG_KEYS =
            Set.of("scalePercentX", "scalePercentY", "expandScale", "decayLevel");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpAutoYureDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpAutoYureDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.auto-yure.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "list",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads Auto Sway bindings for the active model with a fresh state token."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.auto-yure.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_APPLY_BINDING,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Applies or updates one Auto Sway binding on a warp deformer and "
                                                        + "3-key parameter, joining active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REMOVE_BINDING,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Removes one Auto Sway binding from a warp deformer, joining "
                                                        + "active authoring transactions."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        return McpExtensionToolSupport.read(
                args,
                READ_KEYS,
                "auto_yure.read",
                contextSupplier,
                (model, output) -> McpExtensionToolSupport.putBindings(
                        output, projectBindings(model.autoYure().bindings())),
                McpAutoYureDomain::error);
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final var header =
                    McpExtensionToolSupport.parseApplyHeader(args, APPLY_KEYS, "auto_yure.apply", OPERATIONS);
            final String operation = header.operation();
            final DeformerId deformerId = new DeformerId(requiredText(args, "deformerId"));
            final ParameterId parameterId = new ParameterId(requiredText(args, "parameterId"));
            final AutoYureConfig.Spec configSpec;
            if (OP_APPLY_BINDING.equals(operation)) {
                if (!args.containsKey("config") || args.get("config") == null) {
                    throw new IllegalArgumentException("config is required for apply_binding");
                }
                configSpec = parseConfig(args.get("config"));
            } else {
                if (args.containsKey("config") && args.get("config") != null) {
                    throw new IllegalArgumentException("config must not be supplied for remove_binding");
                }
                configSpec = null;
            }

            return McpExtensionToolSupport.executeStrictApply(
                    contextSupplier,
                    header.expectedState(),
                    "auto_yure.read",
                    operation,
                    linked(entry("deformerId", deformerId.value()), entry("parameterId", parameterId.value())),
                    model -> {
                        if (OP_APPLY_BINDING.equals(operation)) {
                            model.autoYure()
                                    .applyBinding(new AutoYure.BindingSpec(deformerId, parameterId, configSpec));
                        } else {
                            model.autoYure().removeBinding(deformerId, parameterId);
                        }
                    },
                    (model, output) -> McpExtensionToolSupport.putBindings(
                            output, projectBindings(model.autoYure().bindings())));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static List<Map<String, Object>> projectBindings(final List<AutoYureBinding> bindings) {
        final List<Map<String, Object>> rows = new ArrayList<>(bindings.size());
        for (final AutoYureBinding binding : bindings) {
            final AutoYureConfig config = binding.config();
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("deformerId", binding.deformerId().value());
            row.put("parameterId", binding.parameterId().value());
            row.put("config", projectConfig(config));
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static Map<String, Object> projectConfig(final AutoYureConfig config) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("left", projectDeformConfig(config.left()));
        map.put("right", projectDeformConfig(config.right()));
        map.put("syncLeftRight", config.syncLeftRight());
        map.put("rootDirection", config.rootDirection().name());
        map.put("isFlip", config.isFlip());
        return Collections.unmodifiableMap(map);
    }

    private static Map<String, Object> projectDeformConfig(final YureDeformConfig config) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("scalePercentX", config.scalePercentX());
        map.put("scalePercentY", config.scalePercentY());
        map.put("expandScale", config.expandScale());
        map.put("decayLevel", config.decayLevel());
        return Collections.unmodifiableMap(map);
    }

    private static AutoYureConfig.Spec parseConfig(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "config", CONFIG_KEYS);
        final YureDeformConfig.Spec left = parseDeformConfig(map.get("left"), "config.left");
        final YureDeformConfig.Spec right = parseDeformConfig(map.get("right"), "config.right");
        final boolean syncLeftRight = optionalBoolean(map, "syncLeftRight", true);
        final String directionName = requiredText(map, "rootDirection");
        if (!ROOT_DIRECTIONS.contains(directionName)) {
            throw new IllegalArgumentException(
                    "config.rootDirection must be one of " + String.join(", ", ROOT_DIRECTIONS));
        }
        final boolean isFlip = optionalBoolean(map, "isFlip", false);
        return new AutoYureConfig.Spec(left, right, syncLeftRight, YureRootDirection.valueOf(directionName), isFlip);
    }

    private static YureDeformConfig.Spec parseDeformConfig(final Object raw, final String label) {
        final Map<String, Object> map = requireObject(raw, label, DEFORM_CONFIG_KEYS);
        final float scalePercentX = requiredFiniteFloat(map, "scalePercentX", label);
        final float scalePercentY = requiredFiniteFloat(map, "scalePercentY", label);
        final float expandScale = requiredFiniteFloat(map, "expandScale", label);
        final double decayLevel = requiredFiniteDouble(map, "decayLevel", label);
        return new YureDeformConfig.Spec(scalePercentX, scalePercentY, expandScale, decayLevel);
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        return wave1Error(
                failure,
                "Target deformer or parameter not found",
                "Auto Sway authoring is unavailable on this Cubism Editor version",
                "Invalid Auto Sway request",
                "Auto Sway operation failed");
    }

    private static Map<String, Object> deformSchema() {
        return object(
                linked(
                        entry("scalePercentX", Map.of("type", "number")),
                        entry("scalePercentY", Map.of("type", "number")),
                        entry("expandScale", Map.of("type", "number")),
                        entry("decayLevel", Map.of("type", "number"))),
                List.of("scalePercentX", "scalePercentY", "expandScale", "decayLevel"));
    }

    private static Map<String, Object> configSchema() {
        final Map<String, Object> deform = deformSchema();
        return object(
                linked(
                        entry("left", deform),
                        entry("right", deform),
                        entry("syncLeftRight", Map.of("type", "boolean")),
                        entry("rootDirection", Map.of("type", "string", "enum", ROOT_DIRECTIONS)),
                        entry("isFlip", Map.of("type", "boolean"))),
                List.of("left", "right", "rootDirection"));
    }

    private static Map<String, Object> bindingSchema() {
        return object(
                linked(
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("config", configSchema())),
                List.of("deformerId", "parameterId", "config"));
    }

    private static Map<String, Object> readOutputSchema() {
        return wave1BindingReadOutputSchema(bindingSchema());
    }

    private static Map<String, Object> applyOutputSchema() {
        return wave1BindingApplyOutputSchema(
                OPERATIONS,
                List.of(entry("deformerId", text(MAX_ID_LENGTH)), entry("parameterId", text(MAX_ID_LENGTH))),
                bindingSchema());
    }

    private static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read Auto Sway Bindings",
                "Reads native Auto Sway (AutoYure) warp-deformer bindings on Cubism 5.1.00–5.3.05 and returns "
                        + "a fresh state token for turboism.auto_yure.apply.",
                object(Map.of(), List.of()),
                readOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("deformerId", text(MAX_ID_LENGTH)),
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("config", configSchema())),
                List.of("expectedState", "operation", "deformerId", "parameterId"));

        return writeToolDefinition(
                APPLY,
                "Apply or Remove Auto Sway Binding",
                "Applies or removes a native Auto Sway (AutoYure) binding on a warp deformer and 3-key "
                        + "parameter on Cubism 5.1.00–5.3.05 inside a standalone native Undo envelope. "
                        + "Requires a fresh expectedState token from turboism.auto_yure.read.",
                inputSchema,
                applyOutputSchema());
    }
}
