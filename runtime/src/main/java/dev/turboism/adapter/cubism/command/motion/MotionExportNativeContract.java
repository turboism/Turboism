package dev.turboism.adapter.cubism.command.motion;

import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Externalized native parameter-position and enum-index contract for
 * {@code cubism.editor-command.file.motion.export-json}, loaded from
 * {@code dev/turboism/adapter/cubism/command/motion-export-contract.json}.
 */
public final class MotionExportNativeContract {

    private static final String RESOURCE_PATH = "dev/turboism/adapter/cubism/command/motion-export-contract.json";
    private static final String EXPECTED_FORMAT = "turboism.motion-export-contract/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final int FIRST_OPTION_PARAM_INDEX = 2;
    private static final int EXPECTED_OPTION_COUNT = 9;

    private static final MotionExportNativeContract INSTANCE = loadDefault();

    private final List<ParameterBinding> bindings;

    private MotionExportNativeContract(final List<ParameterBinding> bindings) {
        this.bindings = List.copyOf(bindings);
    }

    /**
     * Returns the singleton motion export contract loaded from the bundled JSON resource.
     *
     * @return validated motion export native contract
     */
    public static MotionExportNativeContract instance() {
        return INSTANCE;
    }

    /**
     * Builds the ordered native argument array for {@code cubism.editor-command.file.motion.export-json}.
     *
     * @param sceneDoc native Cubism {@code CSceneDocument} instance
     * @param modelTrack native Cubism {@code IMotion3Exportable} track instance
     * @param options typed SDK motion export options
     * @return ordered native invocation arguments matching the externalized contract
     */
    public Object[] buildInvocationArguments(
            final Object sceneDoc, final Object modelTrack, final EditorMotionExportOptions options) {
        Objects.requireNonNull(options, "options");
        final Object[] args = new Object[FIRST_OPTION_PARAM_INDEX + bindings.size()];
        args[0] = sceneDoc;
        args[1] = modelTrack;
        for (final ParameterBinding binding : bindings) {
            args[binding.methodParamIndex()] = binding.resolveValue(options);
        }
        return args;
    }

    private static MotionExportNativeContract loadDefault() {
        final String rawJson;
        try (InputStream stream =
                MotionExportNativeContract.class.getClassLoader().getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException("Missing motion export contract resource: " + RESOURCE_PATH);
            }
            rawJson = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to read motion export contract resource: " + RESOURCE_PATH, failure);
        }
        return parse(rawJson);
    }

    private static MotionExportNativeContract parse(final String rawJson) {
        final Map<String, ?> root = Json.parseObject(rawJson);
        final Object format = root.get("format");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalStateException("Unexpected motion export contract format: " + format);
        }
        final int schemaVersion = requireInt(root.get("schemaVersion"), "schemaVersion");
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalStateException("Unexpected motion export contract schemaVersion: " + schemaVersion);
        }
        final Object rawParams = root.get("parameters");
        if (!(rawParams instanceof List<?> list) || list.size() != EXPECTED_OPTION_COUNT) {
            throw new IllegalStateException(
                    "Motion export contract must define " + EXPECTED_OPTION_COUNT + " parameters");
        }
        final List<ParameterBinding> parsed = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> entry)) {
                throw new IllegalStateException("Malformed parameter entry in motion export contract");
            }
            final int methodParamIndex = requireInt(entry.get("methodParamIndex"), "methodParamIndex");
            final String option = requireString(entry.get("option"), "option");
            final String kind = requireString(entry.get("kind"), "kind");
            final Map<String, Integer> enumIndices;
            if ("enum".equals(kind)) {
                final Object rawValues = entry.get("values");
                if (!(rawValues instanceof Map<?, ?> valuesMap) || valuesMap.isEmpty()) {
                    throw new IllegalStateException("Missing enum values map for motion export option: " + option);
                }
                final Map<String, Integer> indices = new HashMap<>(valuesMap.size());
                for (final Map.Entry<?, ?> pair : valuesMap.entrySet()) {
                    indices.put(
                            requireString(pair.getKey(), "enum value name"),
                            requireInt(pair.getValue(), "enum native index"));
                }
                validateEnumCompleteness(option, indices);
                enumIndices = Map.copyOf(indices);
            } else if ("boolean".equals(kind)) {
                enumIndices = Map.of();
            } else {
                throw new IllegalStateException("Unsupported parameter kind in motion export contract: " + kind);
            }
            parsed.add(new ParameterBinding(methodParamIndex, option, kind, enumIndices));
        }
        parsed.sort(Comparator.comparingInt(ParameterBinding::methodParamIndex));
        for (int i = 0; i < parsed.size(); i++) {
            final int expectedIndex = FIRST_OPTION_PARAM_INDEX + i;
            if (parsed.get(i).methodParamIndex() != expectedIndex) {
                throw new IllegalStateException("Expected contiguous methodParamIndex " + expectedIndex + ", got "
                        + parsed.get(i).methodParamIndex());
            }
        }
        return new MotionExportNativeContract(parsed);
    }

    private static void validateEnumCompleteness(final String option, final Map<String, Integer> indices) {
        final Enum<?>[] constants =
                switch (option) {
                    case "parameterExportMode" -> EditorMotionExportOptions.ParameterExportMode.values();
                    case "partOpacityExportMode" -> EditorMotionExportOptions.PartOpacityExportMode.values();
                    case "modelOpacityExportMode", "lipSyncExportMode", "eyeBlinkExportMode" ->
                        EditorMotionExportOptions.CurveExportMode.values();
                    default ->
                        throw new IllegalStateException("Unknown enum option in motion export contract: " + option);
                };
        if (indices.size() != constants.length) {
            throw new IllegalStateException("Enum value count mismatch in motion export contract for " + option);
        }
        for (final Enum<?> constant : constants) {
            if (!indices.containsKey(constant.name())) {
                throw new IllegalStateException(
                        "Missing enum mapping in motion export contract for " + option + "." + constant.name());
            }
        }
    }

    private static int requireInt(final Object value, final String field) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Expected integer for " + field + " in motion export contract");
    }

    private static String requireString(final Object value, final String field) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw new IllegalStateException("Expected non-blank string for " + field + " in motion export contract");
    }

    private record ParameterBinding(
            int methodParamIndex, String option, String kind, Map<String, Integer> enumIndices) {

        Object resolveValue(final EditorMotionExportOptions options) {
            return switch (option) {
                case "outputWorkArea" -> options.outputWorkArea();
                case "parameterExportMode" -> mapEnum(options.parameterExportMode());
                case "partOpacityExportMode" -> mapEnum(options.partOpacityExportMode());
                case "modelOpacityExportMode" -> mapEnum(options.modelOpacityExportMode());
                case "lipSyncExportMode" -> mapEnum(options.lipSyncExportMode());
                case "eyeBlinkExportMode" -> mapEnum(options.eyeBlinkExportMode());
                case "exportEvents" -> options.exportEvents();
                case "bakeLipSyncAndEyeBlink" -> options.bakeLipSyncAndEyeBlink();
                case "applyFrameStepping" -> options.applyFrameStepping();
                default -> throw new IllegalStateException("Unknown option in motion export contract: " + option);
            };
        }

        private int mapEnum(final Enum<?> value) {
            final Integer index = enumIndices.get(value.name());
            if (index == null) {
                throw new IllegalStateException("No native index mapped for " + option + "=" + value.name());
            }
            return index;
        }
    }
}
