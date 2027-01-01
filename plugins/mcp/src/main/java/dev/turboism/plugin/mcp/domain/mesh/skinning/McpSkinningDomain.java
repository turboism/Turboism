package dev.turboism.plugin.mcp.domain.mesh.skinning;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Exposes non-interactive native Skinning without leaking host objects to plugins. */
public final class McpSkinningDomain {
    /** Cross-package constant or field for inspect. */
    public static final String INSPECT = "turboism.authoring.skinning.inspect";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = "turboism.authoring.skinning.apply";
    /** Cross-package constant or field for transfer weights preview. */
    public static final String TRANSFER_WEIGHTS_PREVIEW = "turboism.authoring.skinning.transfer_weights.preview";
    /** Cross-package constant or field for transfer weights apply. */
    public static final String TRANSFER_WEIGHTS_APPLY = "turboism.authoring.skinning.transfer_weights.apply";
    /** Cross-package constant or field for cleanup weights. */
    public static final String CLEANUP_WEIGHTS = "turboism.authoring.skinning.cleanup_weights";

    /** Constant or field for apply from deform path. */
    public static final String APPLY_FROM_DEFORM_PATH = "turboism.authoring.skinning.apply_from_deform_path";
    /** Constant or field for apply multi. */
    public static final String APPLY_MULTI = "turboism.authoring.skinning.apply_multi";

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
    private static final String ADDITIONAL_MESH_IDS = "additionalArtMeshIds";
    private static final String CURVE_ID = "curveId";
    private static final String EDIT_LEVEL = "editLevel";
    private static final String CHAIN = "rotationDeformerIds";
    private static final String WEIGHT_ALGORITHM = "weightAlgorithm";
    private static final String POWER = "power";
    private static final String MESH_IDS = "artMeshIds";
    private static final String CHAINS = "rotationChains";
    private static final String GLUE_IDS = "glueIds";
    private static final String CREATED = "createdGlueIds";
    private static final String CREATED_ROTATION_IDS = "createdRotationDeformerIds";
    private static final String CREATED_GLUES_BY_MESH = "createdGlueIdsByArtMesh";
    private static final String ROTATION_CURVE_EXTENSIONS = "rotationCurveExtensions";
    private static final String ROOT_ROTATION_DEFORMER_ID = "rootRotationDeformerId";
    private static final String ELEMENTS = "elements";
    private static final String ROTATION_DEFORMER_ID = "rotationDeformerId";
    private static final String T_ON_CURVE = "tOnCurve";
    private static final String CONTROL_POINT = "controlPoint";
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
    private static final String APPLY_DEFORM_PATH_TITLE = "Apply Deform Path Skinning";
    private static final String APPLY_MULTI_TITLE = "Apply multi-ArtMesh native Skinning";
    private static final String INSPECT_DESCRIPTION =
            "Lists ArtMesh identities, parent-first connected rotation-chain candidates, existing Glue identities, "
                    + "and CCurveForRotationDeformerExtension projections. "
                    + "Glue identities do not prove Skinning provenance. Requires an active modeling document.";
    private static final String APPLY_DESCRIPTION =
            "Applies native Glue Skinning in one standalone Undo group without dialogs. "
                    + "Supply an existing ArtMesh and at least two connected RotationDeformers in parent-first order. "
                    + "Uses existing mesh geometry and native default weights. "
                    + "Auto mesh generation, parameter prefixes, and subdivision options are unsupported. "
                    + "Rejects active edits. Inspect and render the result before accepting visual quality.";
    private static final String APPLY_DEFORM_PATH_DESCRIPTION =
            "Generates a connected RotationDeformer chain from an ArtMesh Deform Path curve, attaches "
                    + "CCurveForRotationDeformerExtension, and applies native Glue Skinning in one Undo group without dialogs. "
                    + "Optionally specify curveId, editLevel (0..5), additionalArtMeshIds, and weight options. "
                    + "Rejects locked meshes, missing/ambiguous curves, or active edits.";
    private static final String APPLY_MULTI_DESCRIPTION =
            "Applies native Glue Skinning to multiple unlocked ArtMeshes sharing one parent-first connected "
                    + "RotationDeformer chain in a single Undo group without dialogs. "
                    + "Pre-validates all ArtMeshes before opening the Undo group and returns per-ArtMesh Glue IDs.";
    private static final String UNAVAILABLE_MESSAGE = "The active host has no available native Skinning provider";
    private static final String INVALID_MESSAGE =
            "Supply a nonblank ArtMesh identity and unique nonblank rotation identities";
    private static final String INVALID_DEFORM_PATH_MESSAGE =
            "Supply a nonblank ArtMesh identity with a valid deform path curve and optional curveId/editLevel";
    private static final String INVALID_MULTI_MESSAGE =
            "Supply at least one unique nonblank ArtMesh identity and at least two unique nonblank rotation identities";
    private static final String DENIED_MESSAGE = "The plugin lacks permission for native Skinning";
    private static final String FAILURE_MESSAGE =
            "Native Skinning failed; inspect the model and Undo history before retrying";
    private static final int MIN_CHAIN = 2;
    private static final int MIN_EDIT_LEVEL = 0;
    private static final int MAX_EDIT_LEVEL = 5;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpSkinningDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpSkinningDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final String readCap = "cubism.editor-model.objects.read";
        final String writeCap = "cubism.editor-model.edit.part-object.edit-glue";
        final List<String> readVersions = McpVersionMatrix.capability(readCap);
        final List<String> writeVersions = McpVersionMatrix.capability(writeCap);
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        definition(false),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                readCap,
                                readVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "inspect",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        readVersions,
                                        "Reads ArtMesh, rotation chain, glue, and deform-path skinning candidates"))),
                        execution,
                        arguments -> inspect()),
                McpRegisteredTool.typed(
                        definition(true),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                writeCap,
                                writeVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "apply",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.EXACT_HOST_VERIFIED,
                                        writeVersions,
                                        "Applies native Glue Skinning in a standalone host Undo group"))),
                        execution,
                        this::apply),
                McpRegisteredTool.typed(
                        deformPathDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                writeCap,
                                writeVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "apply_from_deform_path",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.EXACT_HOST_VERIFIED,
                                        writeVersions,
                                        "Generates rotation chain from Deform Path and applies native Glue Skinning"))),
                        execution,
                        this::applyFromDeformPath),
                McpRegisteredTool.typed(
                        multiDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                writeCap,
                                writeVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "apply_multi",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.EXACT_HOST_VERIFIED,
                                        writeVersions,
                                        "Applies native Glue Skinning to multiple ArtMeshes in one Undo group"))),
                        execution,
                        this::applyMulti),
                McpRegisteredTool.typed(
                        McpSkinningWeightTransferSupport.transferPreviewDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                readCap,
                                readVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "transfer_weights_preview",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        readVersions,
                                        "Computes a read-only cross-mesh Glue skinning weight transfer preview"))),
                        execution,
                        arguments -> McpSkinningWeightTransferSupport.previewTransfer(cubism, arguments)),
                McpRegisteredTool.typed(
                        McpSkinningWeightTransferSupport.transferApplyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                writeCap,
                                writeVersions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "transfer_weights_apply",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        true,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        writeVersions,
                                        "Transfers Glue skinning weights across ArtMeshes in one native Undo group"))),
                        execution,
                        arguments -> McpSkinningWeightTransferSupport.applyTransfer(cubism, arguments)),
                McpRegisteredTool.typed(
                        McpSkinningWeightTransferSupport.cleanupDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                writeCap,
                                writeVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "cleanup_weights",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                writeVersions,
                                                "Prunes and normalizes Glue skinning weights in one native Undo group (or dry run)"))),
                        execution,
                        arguments -> McpSkinningWeightTransferSupport.cleanupWeights(cubism, arguments))));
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
                    entry(CREATED, List.of()),
                    entry(ROTATION_CURVE_EXTENSIONS, projectCurveExtensions(inspection.rotationCurveExtensions()))));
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
                    entry(CREATED, created),
                    entry(ROTATION_CURVE_EXTENSIONS, List.of())));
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

    private Map<String, Object> applyFromDeformPath(final Map<String, Object> arguments) {
        final Object mesh = arguments.get(MESH_ID);
        if (!(mesh instanceof String identity) || identity.isBlank()) {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        }
        final Optional<String> curveId;
        final Object rawCurveId = arguments.get(CURVE_ID);
        if (rawCurveId == null) {
            curveId = Optional.empty();
        } else if (rawCurveId instanceof String text && !text.isBlank()) {
            curveId = Optional.of(text);
        } else {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        }
        final Optional<Integer> editLevel;
        final Object rawEditLevel = arguments.get(EDIT_LEVEL);
        if (rawEditLevel == null) {
            editLevel = Optional.empty();
        } else if (rawEditLevel instanceof Number number && isWholeInteger(number)) {
            final int level = number.intValue();
            if (level < MIN_EDIT_LEVEL || level > MAX_EDIT_LEVEL) {
                return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
            }
            editLevel = Optional.of(level);
        } else {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        }
        final List<String> additionalMeshIds;
        final Object rawAdditional = arguments.get(ADDITIONAL_MESH_IDS);
        if (rawAdditional == null) {
            additionalMeshIds = List.of();
        } else if (rawAdditional instanceof List<?> rawList
                && rawList.stream().allMatch(v -> v instanceof String s && !s.isBlank())
                && rawList.stream().distinct().count() == rawList.size()
                && !rawList.contains(identity)) {
            additionalMeshIds = rawList.stream().map(String.class::cast).toList();
        } else {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        }
        final SkinningService.SkinningOptions options = parseOptions(arguments);
        if (options == null) {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        }
        try {
            final SkinningService.DeformPathSkinningResult applied = cubism.skinning()
                    .applyFromDeformPath(new SkinningService.DeformPathSkinningRequest(
                            identity, curveId, editLevel, additionalMeshIds, options));
            final ArrayList<String> allMeshes = new ArrayList<>(1 + additionalMeshIds.size());
            allMeshes.add(applied.artMeshId());
            allMeshes.addAll(additionalMeshIds);
            final List<Map<String, Object>> curveExtensions = applied.curveExtension()
                            .isPresent()
                    ? projectCurveExtensions(List.of(applied.curveExtension().get()))
                    : List.of();
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, APPLY_DEFORM_PATH_TITLE),
                    entry(MESH_IDS, List.copyOf(allMeshes)),
                    entry(CHAINS, List.of(applied.createdRotationDeformerIds())),
                    entry(CREATED_ROTATION_IDS, applied.createdRotationDeformerIds()),
                    entry(GLUE_IDS, applied.createdGlueIds()),
                    entry(CREATED, applied.createdGlueIds()),
                    entry(ROTATION_CURVE_EXTENSIONS, curveExtensions)));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return deformPathFailure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return deformPathFailure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return deformPathFailure(INVALID, INVALID_DEFORM_PATH_MESSAGE);
        } catch (RuntimeException failure) {
            return deformPathFailure(UNKNOWN, FAILURE_MESSAGE);
        }
    }

    private Map<String, Object> applyMulti(final Map<String, Object> arguments) {
        final Object rawMeshes = arguments.get(MESH_IDS);
        final Object rawChain = arguments.get(CHAIN);
        if (!(rawMeshes instanceof List<?> meshes)
                || meshes.isEmpty()
                || meshes.stream().anyMatch(v -> !(v instanceof String s) || s.isBlank())
                || meshes.stream().distinct().count() != meshes.size()
                || !(rawChain instanceof List<?> chain)
                || chain.size() < MIN_CHAIN
                || chain.stream().anyMatch(v -> !(v instanceof String s) || s.isBlank())
                || chain.stream().distinct().count() != chain.size()) {
            return multiFailure(INVALID, INVALID_MULTI_MESSAGE);
        }
        final SkinningService.SkinningOptions options = parseOptions(arguments);
        if (options == null) {
            return multiFailure(INVALID, INVALID_MULTI_MESSAGE);
        }
        try {
            final List<String> meshIds = meshes.stream().map(String.class::cast).toList();
            final List<String> chainIds = chain.stream().map(String.class::cast).toList();
            final SkinningService.MultiApplyResult result =
                    cubism.skinning().applyMulti(new SkinningService.MultiApplyRequest(meshIds, chainIds, options));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, APPLY_MULTI_TITLE),
                    entry(MESH_IDS, meshIds),
                    entry(CHAINS, List.of(chainIds)),
                    entry(GLUE_IDS, result.allCreatedGlueIds()),
                    entry(CREATED, result.allCreatedGlueIds()),
                    entry(CREATED_GLUES_BY_MESH, result.createdGlueIdsByArtMesh())));
        } catch (dev.turboism.sdk.permission.CubismPermissionException | SecurityException failure) {
            return multiFailure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return multiFailure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return multiFailure(INVALID, INVALID_MULTI_MESSAGE);
        } catch (RuntimeException failure) {
            return multiFailure(UNKNOWN, FAILURE_MESSAGE);
        }
    }

    private static boolean isWholeInteger(final Number number) {
        final double d = number.doubleValue();
        return Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE;
    }

    private static List<Map<String, Object>> projectCurveExtensions(
            final List<SkinningService.RotationCurveExtension> extensions) {
        if (extensions == null || extensions.isEmpty()) {
            return List.of();
        }
        final ArrayList<Map<String, Object>> projected = new ArrayList<>(extensions.size());
        for (final SkinningService.RotationCurveExtension ext : extensions) {
            final ArrayList<Map<String, Object>> elements =
                    new ArrayList<>(ext.elements().size());
            for (final SkinningService.CurveExtensionElement el : ext.elements()) {
                elements.add(properties(
                        entry(ROTATION_DEFORMER_ID, el.rotationDeformerId()),
                        entry(T_ON_CURVE, el.tOnCurve()),
                        entry(CONTROL_POINT, el.controlPoint())));
            }
            projected.add(properties(
                    entry(ROOT_ROTATION_DEFORMER_ID, ext.rootRotationDeformerId()),
                    entry(ELEMENTS, List.copyOf(elements))));
        }
        return List.copyOf(projected);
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

    private static Map<String, Object> curveExtensionSchema() {
        return array(object(properties(
                entry(ROOT_ROTATION_DEFORMER_ID, stringSchema()),
                entry(
                        ELEMENTS,
                        array(object(properties(
                                entry(ROTATION_DEFORMER_ID, stringSchema()),
                                entry(T_ON_CURVE, numberSchema()),
                                entry(CONTROL_POINT, booleanSchema()))))))));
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
                                entry(CREATED, array(stringSchema())),
                                entry(ROTATION_CURVE_EXTENSIONS, curveExtensionSchema())))),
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

    private static Map<String, Object> deformPathDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(MESH_ID, id()),
                        entry(CURVE_ID, id()),
                        entry(
                                EDIT_LEVEL,
                                Map.of(TYPE, "integer", "minimum", MIN_EDIT_LEVEL, "maximum", MAX_EDIT_LEVEL)),
                        entry(ADDITIONAL_MESH_IDS, array(id())),
                        entry(WEIGHT_ALGORITHM, enumSchema(List.of("SIMPLE_CURVE", "DISTANCE"))),
                        entry(POWER, numberSchema())),
                List.of(MESH_ID));
        return properties(
                entry(NAME, APPLY_FROM_DEFORM_PATH),
                entry(TITLE, APPLY_DEFORM_PATH_TITLE),
                entry(DESCRIPTION, APPLY_DEFORM_PATH_DESCRIPTION),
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
                                entry(CREATED_ROTATION_IDS, array(stringSchema())),
                                entry(GLUE_IDS, array(stringSchema())),
                                entry(CREATED, array(stringSchema())),
                                entry(ROTATION_CURVE_EXTENSIONS, curveExtensionSchema())))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                false,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                false,
                                "openWorldHint",
                                false)));
    }

    private static Map<String, Object> multiDefinition() {
        final Map<String, Object> input = object(
                properties(
                        entry(MESH_IDS, Map.of(TYPE, ARRAY, ITEMS, id(), MIN_ITEMS, 1)),
                        entry(CHAIN, Map.of(TYPE, ARRAY, ITEMS, id(), MIN_ITEMS, MIN_CHAIN)),
                        entry(WEIGHT_ALGORITHM, enumSchema(List.of("SIMPLE_CURVE", "DISTANCE"))),
                        entry(POWER, numberSchema())),
                List.of(MESH_IDS, CHAIN));
        return properties(
                entry(NAME, APPLY_MULTI),
                entry(TITLE, APPLY_MULTI_TITLE),
                entry(DESCRIPTION, APPLY_MULTI_DESCRIPTION),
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
                                entry(CREATED, array(stringSchema())),
                                entry(
                                        CREATED_GLUES_BY_MESH,
                                        Map.of(TYPE, "object", "additionalProperties", array(stringSchema())))))),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                false,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                false,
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
                entry(CREATED, List.of()),
                entry(ROTATION_CURVE_EXTENSIONS, List.of())));
    }

    private static Map<String, Object> deformPathFailure(final String code, final String message) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE),
                entry(CODE, code),
                entry(MESSAGE, message),
                entry(MESH_IDS, List.of()),
                entry(CHAINS, List.of()),
                entry(CREATED_ROTATION_IDS, List.of()),
                entry(GLUE_IDS, List.of()),
                entry(CREATED, List.of()),
                entry(ROTATION_CURVE_EXTENSIONS, List.of())));
    }

    private static Map<String, Object> multiFailure(final String code, final String message) {
        return envelope(properties(
                entry(OK, false),
                entry(AVAILABILITY, UNAVAILABLE),
                entry(CODE, code),
                entry(MESSAGE, message),
                entry(MESH_IDS, List.of()),
                entry(CHAINS, List.of()),
                entry(GLUE_IDS, List.of()),
                entry(CREATED, List.of()),
                entry(CREATED_GLUES_BY_MESH, Map.of())));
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
