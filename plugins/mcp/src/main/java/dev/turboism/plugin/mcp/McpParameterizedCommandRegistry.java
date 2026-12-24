package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCreateSceneFromSoundsRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPngRequest;
import dev.turboism.sdk.cubism.command.EditorExportModelAsPsdRequest;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorGridSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Metadata-driven registry of MCP-safe typed {@link EditorParameterizedRequest} contracts.
 *
 * <p>All MCP tool schemas, resource capability listings ({@code turboism://host/editor-commands}),
 * and argument-to-request dispatching derive from this single registry. File-grant requests
 * (requiring {@code UserFileHandle}) are intentionally excluded from MCP.</p>
 */
final class McpParameterizedCommandRegistry {

    private static final int MAX_ARGUMENT_STRING_LENGTH = 256;

    /**
     * Parameterized request types requiring a {@code UserFileHandle} write grant and therefore
     * intentionally excluded from {@code turboism.editor_commands.execute}.
     */
    static final Set<Class<? extends EditorParameterizedRequest>> EXCLUDED_FILE_GRANT_REQUESTS = Set.of(
            EditorCreateSceneFromSoundsRequest.class,
            EditorExportModelAsPngRequest.class,
            EditorExportModelAsPsdRequest.class);

    @FunctionalInterface
    interface RequestFactory {
        EditorParameterizedRequest create(Map<String, Object> arguments);
    }

    record Contract(
            String kind,
            EditorParameterizedCommand command,
            Class<? extends EditorParameterizedRequest> requestType,
            List<String> fields,
            Map<String, Object> inputSchema,
            RequestFactory factory) {
        Contract {
            kind = Objects.requireNonNull(kind, "kind");
            command = Objects.requireNonNull(command, "command");
            requestType = Objects.requireNonNull(requestType, "requestType");
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
            inputSchema = Objects.requireNonNull(inputSchema, "inputSchema");
            factory = Objects.requireNonNull(factory, "factory");
        }

        Map<String, Object> toResourceEntry() {
            return immutableMap(
                    entry("kind", kind),
                    entry("requestType", requestType.getSimpleName()),
                    entry("commandId", command.id()),
                    entry("fields", fields));
        }
    }

    private static final McpParameterizedCommandRegistry DEFAULT = new McpParameterizedCommandRegistry(List.of(
            new Contract(
                    "canvas_settings",
                    EditorParameterizedCommand.MODEL_SETTING,
                    EditorCanvasSettingsRequest.class,
                    List.of("widthPixels", "heightPixels"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("canvas_settings")),
                                    entry("widthPixels", integerSchema("Canvas width in pixels.", 16, 30_000)),
                                    entry("heightPixels", integerSchema("Canvas height in pixels.", 16, 30_000))),
                            List.of("kind", "widthPixels", "heightPixels")),
                    arguments -> new EditorCanvasSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "widthPixels"),
                            McpHistoryCommandDomain.requiredInteger(arguments, "heightPixels"))),
            new Contract(
                    "external_app_settings",
                    EditorParameterizedCommand.EXTERNAL_APP_SETTING,
                    EditorExternalAppSettingsRequest.class,
                    List.of("port", "allowRemoteConnections"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("external_app_settings")),
                                    entry("port", integerSchema("External-application port.", 1, 65_535)),
                                    entry("allowRemoteConnections", booleanSchema())),
                            List.of("kind", "port", "allowRemoteConnections")),
                    arguments -> new EditorExternalAppSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "port"),
                            McpHistoryCommandDomain.requiredBoolean(arguments, "allowRemoteConnections"))),
            new Contract(
                    "grid_settings",
                    EditorParameterizedCommand.GRID_SETTING,
                    EditorGridSettingsRequest.class,
                    List.of("spacingPixels", "color"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("grid_settings")),
                                    entry("spacingPixels", integerSchema("Grid spacing in pixels.", 1, 30_000)),
                                    entry(
                                            "color",
                                            objectSchema(
                                                    immutableMap(
                                                            entry("red", numberSchema()),
                                                            entry("green", numberSchema()),
                                                            entry("blue", numberSchema()),
                                                            entry("alpha", constantSchema(1))),
                                                    List.of("red", "green", "blue", "alpha")))),
                            List.of("kind", "spacingPixels", "color")),
                    arguments -> new EditorGridSettingsRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "spacingPixels"),
                            color(McpHistoryCommandDomain.requiredObject(arguments, "color")))),
            new Contract(
                    "modeling_statistics",
                    EditorParameterizedCommand.MODELING_STATISTICS,
                    EditorModelingStatisticsRequest.class,
                    List.of("autoUpdate"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("modeling_statistics")),
                                    entry("autoUpdate", booleanSchema())),
                            List.of("kind", "autoUpdate")),
                    arguments -> new EditorModelingStatisticsRequest(
                            McpHistoryCommandDomain.requiredBoolean(arguments, "autoUpdate"))),
            new Contract(
                    "resize_model",
                    EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT,
                    EditorResizeModelRequest.class,
                    List.of("percent"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("resize_model")),
                                    entry("percent", integerSchema("Model scale percentage.", 1, 5_000))),
                            List.of("kind", "percent")),
                    arguments -> new EditorResizeModelRequest(
                            McpHistoryCommandDomain.requiredInteger(arguments, "percent"))),
            new Contract(
                    "modeling_reflection",
                    EditorParameterizedCommand.MODELING_REFLECTION,
                    EditorModelingReflectionRequest.class,
                    List.of("axis"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("modeling_reflection")),
                                    entry(
                                            "axis",
                                            immutableMap(
                                                    entry("type", "string"),
                                                    entry("description", "Reflection axis."),
                                                    entry("enum", List.of("HORIZONTAL", "VERTICAL", "BOTH"))))),
                            List.of("kind", "axis")),
                    arguments -> new EditorModelingReflectionRequest(
                            reflectionAxis(McpHistoryCommandDomain.requiredString(arguments, "axis")))),
            new Contract(
                    "new_animation",
                    EditorParameterizedCommand.NEW_ANIMATION,
                    EditorNewAnimationRequest.class,
                    List.of("name"),
                    objectSchema(
                            immutableMap(
                                    entry("kind", constantSchema("new_animation")),
                                    entry(
                                            "name",
                                            stringSchema(
                                                    "Name of the new animation document.",
                                                    1,
                                                    MAX_ARGUMENT_STRING_LENGTH))),
                            List.of("kind", "name")),
                    arguments ->
                            new EditorNewAnimationRequest(McpHistoryCommandDomain.requiredString(arguments, "name")))));

    private final List<Contract> contracts;
    private final Map<String, Contract> byKind;

    private McpParameterizedCommandRegistry(final List<Contract> contracts) {
        this.contracts = List.copyOf(contracts);
        final LinkedHashMap<String, Contract> map = new LinkedHashMap<>();
        for (Contract contract : this.contracts) {
            if (map.put(contract.kind(), contract) != null) {
                throw new IllegalStateException("Duplicate MCP parameterized command kind: " + contract.kind());
            }
        }
        this.byKind = Collections.unmodifiableMap(map);
    }

    static McpParameterizedCommandRegistry defaultRegistry() {
        return DEFAULT;
    }

    List<Contract> contracts() {
        return contracts;
    }

    List<Map<String, Object>> typedContracts() {
        return contracts.stream().map(Contract::toResourceEntry).toList();
    }

    List<Map<String, Object>> oneOfSchemas() {
        return contracts.stream().map(Contract::inputSchema).toList();
    }

    EditorParameterizedRequest parse(final String kind, final Map<String, Object> arguments) {
        final Contract contract = byKind.get(kind);
        if (contract == null) {
            final String supported = contracts.stream().map(Contract::kind).collect(Collectors.joining(", "));
            throw new McpHistoryCommandDomain.InputException("kind must be direct or one of: " + supported);
        }
        final List<String> allowed = new ArrayList<>(contract.fields().size() + 1);
        allowed.add("kind");
        allowed.addAll(contract.fields());
        McpHistoryCommandDomain.only(arguments, allowed.toArray(String[]::new));
        try {
            return contract.factory().create(arguments);
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException(failure.getMessage());
        }
    }

    private static EditorModelingReflectionRequest.Axis reflectionAxis(final String raw) {
        try {
            return EditorModelingReflectionRequest.Axis.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("axis must be HORIZONTAL, VERTICAL, or BOTH");
        }
    }

    private static Color color(final Map<String, Object> values) {
        McpHistoryCommandDomain.only(values, "red", "green", "blue", "alpha");
        return new Color(
                McpHistoryCommandDomain.requiredFloat(values, "red"),
                McpHistoryCommandDomain.requiredFloat(values, "green"),
                McpHistoryCommandDomain.requiredFloat(values, "blue"),
                McpHistoryCommandDomain.requiredFloat(values, "alpha"));
    }

    static Map<String, Object> objectSchema(final Map<String, Object> properties, final List<String> required) {
        return immutableMap(
                entry("type", "object"),
                entry("properties", properties),
                entry("required", List.copyOf(required)),
                entry("additionalProperties", false));
    }

    static Map<String, Object> constantSchema(final Object value) {
        return immutableMap(entry("const", value));
    }

    static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimum),
                entry("maxLength", maximum));
    }

    private static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return immutableMap(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    private static Map<String, Object> booleanSchema() {
        return immutableMap(entry("type", "boolean"));
    }

    private static Map<String, Object> numberSchema() {
        return immutableMap(entry("type", "number"));
    }
}
