package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.json.Json;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Exposes non-interactive native Skinning without leaking host objects to plugins. */
final class McpSkinningDomain {
    static final String INSPECT = "turboism.authoring.skinning.inspect";
    static final String APPLY = "turboism.authoring.skinning.apply";
    private static final String NAME = "name";
    private static final String TITLE = "title";
    private static final String DESCRIPTION = "description";
    private static final String INPUT = "inputSchema";
    private static final String OUTPUT = "outputSchema";
    private static final String OK = "ok";
    private static final String AVAILABILITY = "availability";
    private static final String AVAILABLE = "AVAILABLE";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String CODE = "code";
    private static final String MESSAGE = "message";
    private static final String MESH_ID = "artMeshId";
    private static final String CHAIN = "rotationDeformerIds";
    private static final String WEIGHT_ALGORITHM = "weightAlgorithm";
    private static final String POWER = "power";
    private static final String MESH_IDS = "artMeshIds";
    private static final String CHAINS = "rotationChains";
    private static final String GLUE_IDS = "glueIds";
    private static final String CREATED = "createdGlueIds";
    private static final String CONTENT = "content";
    private static final String TYPE = "type";
    private static final String ARRAY = "array";
    private static final String ITEMS = "items";
    private static final String MIN_ITEMS = "minItems";
    private static final String TEXT = "text";
    private static final String STRUCTURED = "structuredContent";
    private static final String IS_ERROR = "isError";
    private static final String SUCCESS = "OK";
    private static final String INVALID = "INVALID_ARGUMENT";
    private static final String UNKNOWN = "OUTCOME_UNKNOWN";
    private static final String DENIED = "PERMISSION_DENIED";
    private static final String INSPECT_TITLE = "Inspect native Skinning";
    private static final String APPLY_TITLE = "Apply native Skinning";
    private static final String INSPECT_DESCRIPTION =
            "Lists ArtMesh identities, parent-first connected rotation-chain candidates, and existing Glue identities. "
                    + "Glue identities do not prove Skinning provenance. Requires an active modeling document.";
    private static final String APPLY_DESCRIPTION =
            "Applies native Glue Skinning in one standalone Undo group without dialogs. "
                    + "Supply an existing ArtMesh and at least two connected RotationDeformers in parent-first order. "
                    + "Uses existing mesh geometry and native default weights. "
                    + "Auto mesh generation, parameter prefixes, and subdivision options are unsupported. "
                    + "Rejects active edits. Inspect and render the result before accepting visual quality.";
    private static final String UNAVAILABLE_MESSAGE = "The active host has no available native Skinning provider";
    private static final String INVALID_MESSAGE =
            "Supply a nonblank ArtMesh identity and unique nonblank rotation identities";
    private static final String DENIED_MESSAGE = "The plugin lacks permission for native Skinning";
    private static final String FAILURE_MESSAGE =
            "Native Skinning failed; inspect the model and Undo history before retrying";
    private static final int MIN_CHAIN = 2;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    McpSkinningDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
    }

    McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        definition(false),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        execution,
                        arguments -> inspect()),
                McpRegisteredTool.typed(
                        definition(true),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        execution,
                        this::apply)));
    }

    private Map<String, Object> inspect() {
        try {
            final SkinningService.Inspection inspection = cubism.skinning().inspect();
            return envelope(properties(
                    entry(OK, inspection.available()),
                    entry(AVAILABILITY, inspection.available() ? AVAILABLE : UNAVAILABLE),
                    entry(CODE, inspection.available() ? SUCCESS : UNAVAILABLE),
                    entry(MESSAGE, inspection.available() ? INSPECT_TITLE : UNAVAILABLE_MESSAGE),
                    entry(MESH_IDS, inspection.artMeshIds()),
                    entry(CHAINS, inspection.rotationChains()),
                    entry(GLUE_IDS, inspection.glueIds()),
                    entry(CREATED, List.of())));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> arguments) {
        final Object mesh = arguments.get(MESH_ID);
        final Object rawChain = arguments.get(CHAIN);
        if (!(mesh instanceof String identity)
                || identity.isBlank()
                || !(rawChain instanceof List<?> chain)
                || chain.size() < MIN_CHAIN
                || chain.stream().anyMatch(v -> !(v instanceof String s) || s.isBlank())
                || chain.stream().distinct().count() != chain.size()) {
            return failure(INVALID, INVALID_MESSAGE);
        }
        final SkinningService.SkinningOptions options = parseOptions(arguments);
        if (options == null) {
            return failure(INVALID, INVALID_MESSAGE);
        }
        try {
            final List<String> chainIds = chain.stream().map(String.class::cast).toList();
            final List<String> created =
                    cubism.skinning().apply(new SkinningService.ApplyRequest(identity, chainIds, options));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, APPLY_TITLE),
                    entry(MESH_IDS, List.of(identity)),
                    entry(CHAINS, List.of(chain)),
                    entry(GLUE_IDS, created),
                    entry(CREATED, created)));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, INVALID_MESSAGE);
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, FAILURE_MESSAGE);
        }
    }

    private static SkinningService.SkinningOptions parseOptions(final Map<String, Object> arguments) {
        final Object rawAlgorithm = arguments.get(WEIGHT_ALGORITHM);
        final Object rawPower = arguments.get(POWER);
        if (rawAlgorithm == null && rawPower == null) {
            return SkinningService.SkinningOptions.defaults();
        }
        final SkinningService.WeightAlgorithm algorithm;
        if (rawAlgorithm == null) {
            algorithm = SkinningService.WeightAlgorithm.SIMPLE_CURVE;
        } else if (rawAlgorithm instanceof String text) {
            try {
                algorithm = SkinningService.WeightAlgorithm.valueOf(text.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        } else {
            return null;
        }
        final float power;
        if (rawPower == null) {
            power = 0.0f;
        } else if (rawPower instanceof Number number) {
            power = number.floatValue();
            if (!Float.isFinite(power)) {
                return null;
            }
        } else {
            return null;
        }
        return new SkinningService.SkinningOptions(algorithm, power);
    }

    private static Map<String, Object> definition(final boolean write) {
        final Map<String, Object> input = write
                ? object(
                        properties(
                                entry(MESH_ID, id()),
                                entry(CHAIN, Map.of(TYPE, ARRAY, ITEMS, id(), MIN_ITEMS, MIN_CHAIN)),
                                entry(WEIGHT_ALGORITHM, enumSchema(List.of("SIMPLE_CURVE", "DISTANCE"))),
                                entry(POWER, numberSchema())),
                        List.of(MESH_ID, CHAIN))
                : object(Map.of());
        return properties(
                entry(NAME, write ? APPLY : INSPECT),
                entry(TITLE, write ? APPLY_TITLE : INSPECT_TITLE),
                entry(DESCRIPTION, write ? APPLY_DESCRIPTION : INSPECT_DESCRIPTION),
                entry(INPUT, input),
                entry(
                        OUTPUT,
                        object(properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(MESH_IDS, array(stringSchema())),
                                entry(CHAINS, array(array(stringSchema()))),
                                entry(GLUE_IDS, array(stringSchema())),
                                entry(CREATED, array(stringSchema()))))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                !write,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                !write,
                                "openWorldHint",
                                false)));
    }

    private static Map<String, Object> failure(final String code, final String message) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE),
                entry(CODE, code),
                entry(MESSAGE, message),
                entry(MESH_IDS, List.of()),
                entry(CHAINS, List.of()),
                entry(GLUE_IDS, List.of()),
                entry(CREATED, List.of())));
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                CONTENT,
                List.of(Map.of(TYPE, TEXT, TEXT, Json.stringify(output))),
                STRUCTURED,
                output,
                IS_ERROR,
                !Boolean.TRUE.equals(output.get(OK)));
    }
}
