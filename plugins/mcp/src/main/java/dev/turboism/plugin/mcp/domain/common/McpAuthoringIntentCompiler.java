package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Pure read-only compiler that lowers high-level declarative {@code axis} and {@code physics}
 * authoring intents into schema-validated {@link McpTransactionDomain} step sequences.
 */
final class McpAuthoringIntentCompiler {

    private static final float FLOAT_EPSILON = 1e-4F;
    private static final int MAX_KEYFORM_OPS_PER_STEP = 256;
    private static final float DEFAULT_MIN = -1.0F;
    private static final float DEFAULT_VALUE = 0.0F;
    private static final float DEFAULT_MAX = 1.0F;

    private static final Set<String> MIRROR_SUPPORTED_KINDS = Set.of("art_mesh", "warp_deformer", "art_path");
    private static final List<String> FORWARDED_EDIT_FIELDS = List.of(
            "fromDefault",
            "transform",
            "positions",
            "positionOverrides",
            "positionDeltas",
            "controlPoints",
            "controlPointOverrides",
            "controlPointDeltas",
            "form",
            "drawOrder",
            "opacity",
            "intensity",
            "multiplyColor",
            "screenColor");

    private McpAuthoringIntentCompiler() {}

    record CompiledIntent(
            String intent,
            String label,
            String summary,
            McpExpectedState.Snapshot capturedState,
            List<Map<String, Object>> steps,
            List<McpTransactionDomain.StepPlan> parsedSteps,
            List<Map<String, Object>> diagnostics) {}

    static final class CompileException extends RuntimeException {
        private final String code;
        private final String diagnosticId;
        private final List<Map<String, Object>> diagnostics;

        CompileException(final String code, final String message) {
            this(code, message, null, List.of());
        }

        CompileException(final String code, final String message, final String diagnosticId) {
            this(code, message, diagnosticId, List.of());
        }

        CompileException(
                final String code,
                final String message,
                final String diagnosticId,
                final List<Map<String, Object>> diagnostics) {
            super(message);
            this.code = Objects.requireNonNull(code, "code");
            this.diagnosticId = diagnosticId;
            this.diagnostics = List.copyOf(diagnostics);
        }

        String code() {
            return code;
        }

        String diagnosticId() {
            return diagnosticId;
        }

        List<Map<String, Object>> diagnostics() {
            return diagnostics;
        }
    }

    static CompiledIntent compile(
            final CubismFacade cubism,
            final McpTransactionDomain.ToolSource tools,
            final Map<String, Object> rawArguments,
            final boolean allowGeometrySafety) {
        final Map<String, Object> args = stringKeyedMap(rawArguments, "arguments");
        final String intent = requiredString(args, "intent", 32);
        if (!"axis".equals(intent) && !"physics".equals(intent)) {
            throw new CompileException("INVALID_ARGUMENT", "intent must be 'axis' or 'physics'");
        }
        final String customLabel = optionalString(args, "label", AuthoringTransactionOptions.MAX_LABEL_LENGTH);
        final McpExpectedState.Snapshot capturedState = args.containsKey("expectedState")
                ? verifyExpectedState(cubism, args.get("expectedState"))
                : captureState(cubism);
        if (!cubism.model().isAvailable()) {
            throw new CompileException("NO_ACTIVE_MODEL", "No active Cubism model");
        }
        final CubismModel model = cubism.model().active();

        final List<Map<String, Object>> diagnostics = new ArrayList<>();
        final List<Map<String, Object>> rawSteps = new ArrayList<>();
        final String label;
        final String summary;

        if ("axis".equals(intent)) {
            validateAllowedKeys(
                    args,
                    allowGeometrySafety
                            ? Set.of(
                                    "intent",
                                    "label",
                                    "expectedState",
                                    "parameter",
                                    "shapes",
                                    "mirror",
                                    "axisX",
                                    "geometrySafety")
                            : Set.of("intent", "label", "expectedState", "parameter", "shapes", "mirror", "axisX"),
                    "axis intent");
            final AxisBuildResult built = compileAxis(model, capturedState, args, rawSteps, diagnostics);
            label = customLabel != null ? customLabel : "Author axis " + built.parameterId();
            summary = built.summary();
        } else {
            validateAllowedKeys(
                    args,
                    allowGeometrySafety
                            ? Set.of(
                                    "intent",
                                    "label",
                                    "expectedState",
                                    "groups",
                                    "gravityX",
                                    "gravityY",
                                    "windX",
                                    "windY",
                                    "settingFps",
                                    "autoBoostOutput",
                                    "geometrySafety")
                            : Set.of(
                                    "intent",
                                    "label",
                                    "expectedState",
                                    "groups",
                                    "gravityX",
                                    "gravityY",
                                    "windX",
                                    "windY",
                                    "settingFps",
                                    "autoBoostOutput"),
                    "physics intent");
            final PhysicsBuildResult built = compilePhysics(model, args, rawSteps, diagnostics);
            label = customLabel != null ? customLabel : "Author physics";
            summary = built.summary();
        }

        final List<McpTransactionDomain.StepPlan> parsedSteps = validateCompiledSteps(tools, rawSteps);
        return new CompiledIntent(
                intent, label, summary, capturedState, List.copyOf(rawSteps), parsedSteps, List.copyOf(diagnostics));
    }

    private record AxisBuildResult(String parameterId, String summary) {}

    private static AxisBuildResult compileAxis(
            final CubismModel model,
            final McpExpectedState.Snapshot capturedState,
            final Map<String, Object> args,
            final List<Map<String, Object>> steps,
            final List<Map<String, Object>> diagnostics) {
        final Map<String, Object> paramSpec = stringKeyedMap(args.get("parameter"), "parameter");
        validateAllowedKeys(
                paramSpec,
                Set.of(
                        "id",
                        "name",
                        "min",
                        "default",
                        "max",
                        "type",
                        "repeat",
                        "groupId",
                        "decimalPlaces",
                        "description"),
                "parameter");
        final String paramId = requiredString(paramSpec, "id", McpAuthoringIntentSchemas.MAX_ID_LENGTH);
        final Map<String, Parameter> paramsById = loadParameters(model);
        final Parameter existingParam = paramsById.get(paramId);

        final float min;
        final float def;
        final float max;
        final boolean creatingParam;

        if (existingParam != null) {
            creatingParam = false;
            min = existingParam.getMinimumValue();
            def = existingParam.getDefaultValue();
            max = existingParam.getMaximumValue();
            validateExistingParamRange(paramId, paramSpec, min, def, max);
            diagnostics.add(diagnostic("info", "PARAMETER_REUSED", "Reusing existing parameter '" + paramId + "'"));
        } else {
            creatingParam = true;
            min = optionalFloat(paramSpec, "min", DEFAULT_MIN);
            def = optionalFloat(paramSpec, "default", DEFAULT_VALUE);
            max = optionalFloat(paramSpec, "max", DEFAULT_MAX);
            if (!(min < max) || def < min - FLOAT_EPSILON || def > max + FLOAT_EPSILON) {
                throw new CompileException(
                        "INVALID_ARGUMENT",
                        "Parameter '" + paramId + "' range must satisfy min < max and min <= default <= max");
            }
            steps.add(buildCreateParameterStep(capturedState, paramId, paramSpec, min, def, max));
        }

        final Object rawShapes = args.get("shapes");
        if (!(rawShapes instanceof List<?> shapeList)
                || shapeList.isEmpty()
                || shapeList.size() > McpAuthoringIntentSchemas.MAX_SHAPES) {
            throw new CompileException(
                    "INVALID_ARGUMENT",
                    "shapes must be a non-empty list of at most " + McpAuthoringIntentSchemas.MAX_SHAPES + " items");
        }
        final boolean topLevelMirror = optionalBoolean(args, "mirror", false);
        final Double topLevelAxisX = optionalDouble(args, "axisX");

        final List<Map<String, Object>> manageOperations = new ArrayList<>();
        final Map<String, List<Float>> knownPointsByTarget = new LinkedHashMap<>();
        int seededTargetCount = 0;
        int deformationCount = 0;
        int mirroredCount = 0;

        for (final Object rawShape : shapeList) {
            final Map<String, Object> shape = stringKeyedMap(rawShape, "shape");
            final String objectKind = requiredString(shape, "objectKind", 32);
            if (!McpAuthoringIntentSchemas.OBJECT_KINDS.contains(objectKind)) {
                throw new CompileException("INVALID_ARGUMENT", "Unsupported objectKind: " + objectKind);
            }
            final String objectId = requiredString(shape, "objectId", 4096);
            final float value = requiredFloat(shape, "value");
            if (value < min - FLOAT_EPSILON || value > max + FLOAT_EPSILON) {
                throw new CompileException(
                        "VALUE_OUT_OF_RANGE",
                        "Shape value " + value + " for " + objectKind + " '" + objectId + "' is outside parameter '"
                                + paramId + "' range [" + min + ", " + max + "]");
            }
            if (Math.abs(value - def) <= FLOAT_EPSILON) {
                throw new CompileException(
                        "DEFAULT_VALUE_NOT_ALLOWED",
                        "Shape value " + value + " for " + objectKind + " '" + objectId + "' equals parameter '"
                                + paramId + "' default value (" + def + ")");
            }

            final boolean mirror =
                    shape.containsKey("mirror") ? optionalBoolean(shape, "mirror", false) : topLevelMirror;
            final Double axisX = shape.containsKey("axisX") ? optionalDouble(shape, "axisX") : topLevelAxisX;
            final float mirroredValue = 2.0F * def - value;
            if (mirror) {
                if (!MIRROR_SUPPORTED_KINDS.contains(objectKind)) {
                    throw new CompileException(
                            "MIRROR_UNSUPPORTED_KIND",
                            "mirror=true is only supported for art_mesh, warp_deformer, and art_path (got " + objectKind
                                    + ")");
                }
                if (mirroredValue < min - FLOAT_EPSILON || mirroredValue > max + FLOAT_EPSILON) {
                    throw new CompileException(
                            "MIRROR_VALUE_OUT_OF_RANGE",
                            "Mirrored value " + mirroredValue + " (2 * " + def + " - " + value
                                    + ") is outside parameter '" + paramId + "' range [" + min + ", " + max + "]");
                }
            }

            final List<ParameterBinding> existingBindings = existingBindings(model, objectKind, objectId);
            final Map<String, Object> coordinates =
                    buildFullCoordinates(existingBindings, paramsById, shape.get("coordinates"), paramId, value);

            final String targetKey = objectKind + ":" + objectId;
            final List<Float> knownPoints = knownPointsByTarget.computeIfAbsent(targetKey, ignored -> {
                final List<Float> existing = new ArrayList<>();
                if (!creatingParam) {
                    final ParameterId targetParamId = new ParameterId(paramId);
                    for (final ParameterBinding binding : existingBindings) {
                        if (binding.parameterId().equals(targetParamId)) {
                            for (final ParameterBindingPoint point : binding.points()) {
                                existing.add(point.value());
                            }
                        }
                    }
                }
                return existing;
            });

            final List<Float> pointsToSeed = new ArrayList<>();
            if (!containsApprox(knownPoints, def)) {
                pointsToSeed.add(def);
                knownPoints.add(def);
            }
            if (!containsApprox(knownPoints, value)) {
                pointsToSeed.add(value);
                knownPoints.add(value);
            }
            if (mirror && !containsApprox(knownPoints, mirroredValue)) {
                pointsToSeed.add(mirroredValue);
                knownPoints.add(mirroredValue);
            }
            if (!pointsToSeed.isEmpty()) {
                seededTargetCount++;
                final LinkedHashMap<String, Object> seedOp = new LinkedHashMap<>();
                seedOp.put("action", "create_points");
                seedOp.put("objectKind", objectKind);
                seedOp.put("objectId", objectId);
                seedOp.put("parameterId", paramId);
                seedOp.put("values", List.copyOf(pointsToSeed));
                manageOperations.add(Collections.unmodifiableMap(seedOp));
            }

            final String adjustAction = adjustActionFor(objectKind);
            final LinkedHashMap<String, Object> adjustOp = new LinkedHashMap<>();
            adjustOp.put("action", adjustAction);
            adjustOp.put("objectKind", objectKind);
            adjustOp.put("objectId", objectId);
            adjustOp.put("coordinates", coordinates);
            boolean hasEditField = false;
            for (final String field : FORWARDED_EDIT_FIELDS) {
                if (shape.containsKey(field) && shape.get(field) != null) {
                    adjustOp.put(field, McpTransactionSchemas.deepCopy(shape.get(field)));
                    if (!"fromDefault".equals(field)) {
                        hasEditField = true;
                    }
                }
            }
            if (!hasEditField) {
                throw new CompileException(
                        "INVALID_ARGUMENT",
                        "Shape for " + objectKind + " '" + objectId
                                + "' must specify at least one deformation or property edit field");
            }
            manageOperations.add(Collections.unmodifiableMap(adjustOp));
            deformationCount++;

            if (mirror) {
                final LinkedHashMap<String, Object> mirrorCoords = new LinkedHashMap<>(coordinates);
                mirrorCoords.put(paramId, mirroredValue);
                final LinkedHashMap<String, Object> mirrorFrom = new LinkedHashMap<>();
                mirrorFrom.put("coordinates", coordinates);
                if (axisX != null) {
                    mirrorFrom.put("axisX", axisX);
                }
                final LinkedHashMap<String, Object> mirrorOp = new LinkedHashMap<>();
                mirrorOp.put("action", adjustAction);
                mirrorOp.put("objectKind", objectKind);
                mirrorOp.put("objectId", objectId);
                mirrorOp.put("coordinates", Collections.unmodifiableMap(mirrorCoords));
                mirrorOp.put("mirrorXFrom", Collections.unmodifiableMap(mirrorFrom));
                manageOperations.add(Collections.unmodifiableMap(mirrorOp));
                mirroredCount++;
            }
        }

        final int totalBatches = (manageOperations.size() + MAX_KEYFORM_OPS_PER_STEP - 1) / MAX_KEYFORM_OPS_PER_STEP;
        for (int batch = 0; batch < totalBatches; batch++) {
            final int start = batch * MAX_KEYFORM_OPS_PER_STEP;
            final int end = Math.min(start + MAX_KEYFORM_OPS_PER_STEP, manageOperations.size());
            final String stepId = totalBatches == 1 ? "apply_keyforms" : "apply_keyforms_" + (batch + 1);
            final LinkedHashMap<String, Object> stepArgs = new LinkedHashMap<>();
            stepArgs.put("operations", List.copyOf(manageOperations.subList(start, end)));
            steps.add(step(stepId, McpDomainConstants.KEYFORM_MANAGE_TOOL, Collections.unmodifiableMap(stepArgs)));
        }

        final String summary = (creatingParam ? "Create parameter '" : "Reuse parameter '")
                + paramId
                + "' ["
                + min
                + ", "
                + def
                + ", "
                + max
                + "], seed "
                + seededTargetCount
                + " keyform point set(s), apply "
                + deformationCount
                + " deformation(s)"
                + (mirroredCount > 0 ? " and " + mirroredCount + " mirrored keyform(s)" : "")
                + " across "
                + steps.size()
                + " transaction step(s).";
        return new AxisBuildResult(paramId, summary);
    }

    private record PhysicsBuildResult(String summary) {}

    private static PhysicsBuildResult compilePhysics(
            final CubismModel model,
            final Map<String, Object> args,
            final List<Map<String, Object>> steps,
            final List<Map<String, Object>> diagnostics) {
        final Object rawGroups = args.get("groups");
        if (!(rawGroups instanceof List<?> groupList)
                || groupList.isEmpty()
                || groupList.size() > McpAuthoringIntentSchemas.MAX_PHYSICS_GROUPS) {
            throw new CompileException(
                    "INVALID_ARGUMENT",
                    "groups must be a non-empty list of at most " + McpAuthoringIntentSchemas.MAX_PHYSICS_GROUPS
                            + " physics groups");
        }
        final Set<String> modelParamIds = loadParameters(model).keySet();
        final List<String> groupIds = new ArrayList<>(groupList.size());
        final Set<String> seenGroupIds = new LinkedHashSet<>();

        for (final Object rawGroup : groupList) {
            final Map<String, Object> group = stringKeyedMap(rawGroup, "physics group");
            final String groupId = requiredString(group, "id", McpAuthoringIntentSchemas.MAX_ID_LENGTH);
            if (!seenGroupIds.add(groupId)) {
                throw new CompileException("INVALID_ARGUMENT", "Duplicate physics group id: " + groupId);
            }
            groupIds.add(groupId);
            validatePhysicsBindingParams(group.get("inputs"), "input", groupId, modelParamIds);
            validatePhysicsBindingParams(group.get("outputs"), "output", groupId, modelParamIds);
        }

        final LinkedHashMap<String, Object> applyArgs = new LinkedHashMap<>();
        applyArgs.put("mode", "upsert");
        applyArgs.put("groups", McpTransactionSchemas.deepCopy(groupList));
        copyIfPresent(args, applyArgs, "gravityX");
        copyIfPresent(args, applyArgs, "gravityY");
        copyIfPresent(args, applyArgs, "windX");
        copyIfPresent(args, applyArgs, "windY");
        if (args.containsKey("settingFps")) {
            applyArgs.put("settingFps", args.get("settingFps"));
        }
        final boolean autoBoost = optionalBoolean(args, "autoBoostOutput", false);
        if (args.containsKey("autoBoostOutput")) {
            applyArgs.put("autoBoostOutput", autoBoost);
        }
        steps.add(step("apply_physics", McpDomainConstants.PHYSICS_APPLY_TOOL, Collections.unmodifiableMap(applyArgs)));

        if (autoBoost) {
            diagnostics.add(diagnostic(
                    "info",
                    "PHYSICS_AUTO_BOOST_ENABLED",
                    "Output scale calibration (autoBoostOutput) will run for upserted physics groups"));
        }
        final String summary = "Upsert "
                + groupIds.size()
                + " physics group(s) ("
                + String.join(", ", groupIds)
                + ")"
                + (autoBoost ? " with autoBoostOutput calibration." : ".");
        return new PhysicsBuildResult(summary);
    }

    private static void validatePhysicsBindingParams(
            final Object rawBindings, final String direction, final String groupId, final Set<String> modelParamIds) {
        if (rawBindings == null) {
            return;
        }
        if (!(rawBindings instanceof List<?> list)) {
            throw new CompileException(
                    "INVALID_ARGUMENT", "Physics group '" + groupId + "' " + direction + "s must be a list");
        }
        for (final Object rawBinding : list) {
            final Map<String, Object> binding = stringKeyedMap(rawBinding, direction + " binding");
            final String paramId = requiredString(binding, "parameterId", McpAuthoringIntentSchemas.MAX_ID_LENGTH);
            if (!modelParamIds.contains(paramId)) {
                throw new CompileException(
                        "UNKNOWN_PARAMETER",
                        "Physics group '" + groupId + "' references unknown " + direction + " parameter '" + paramId
                                + "'");
            }
        }
    }

    private static Map<String, Object> buildCreateParameterStep(
            final McpExpectedState.Snapshot capturedState,
            final String paramId,
            final Map<String, Object> paramSpec,
            final float min,
            final float def,
            final float max) {
        final LinkedHashMap<String, Object> definition = new LinkedHashMap<>();
        definition.put("id", paramId);
        definition.put(
                "name",
                optionalString(paramSpec, "name", McpAuthoringIntentSchemas.MAX_ID_LENGTH) != null
                        ? optionalString(paramSpec, "name", McpAuthoringIntentSchemas.MAX_ID_LENGTH)
                        : paramId);
        definition.put("minimumValue", min);
        definition.put("defaultValue", def);
        definition.put("maximumValue", max);
        definition.put("type", paramSpec.containsKey("type") ? paramSpec.get("type") : "normal");
        definition.put("repeat", optionalBoolean(paramSpec, "repeat", false));
        if (paramSpec.containsKey("decimalPlaces") && paramSpec.get("decimalPlaces") != null) {
            definition.put("decimalPlaces", paramSpec.get("decimalPlaces"));
        }
        if (paramSpec.containsKey("description") && paramSpec.get("description") != null) {
            definition.put("description", paramSpec.get("description"));
        }
        final LinkedHashMap<String, Object> createArgs = new LinkedHashMap<>();
        createArgs.put("operation", "create");
        createArgs.put("expectedState", capturedState.toMap());
        createArgs.put("definition", Collections.unmodifiableMap(definition));
        final String groupId = optionalString(paramSpec, "groupId", McpAuthoringIntentSchemas.MAX_ID_LENGTH);
        if (groupId != null) {
            createArgs.put("groupId", groupId);
        }
        return step(
                "create_parameter", McpDomainConstants.PARAMETERS_WRITE_TOOL, Collections.unmodifiableMap(createArgs));
    }

    private static void validateExistingParamRange(
            final String paramId,
            final Map<String, Object> paramSpec,
            final float existingMin,
            final float existingDef,
            final float existingMax) {
        if (paramSpec.containsKey("min") && paramSpec.get("min") != null) {
            final float requestedMin = requiredFloat(paramSpec, "min");
            if (Math.abs(requestedMin - existingMin) > FLOAT_EPSILON) {
                throw rangeConflict(paramId, "min", requestedMin, existingMin);
            }
        }
        if (paramSpec.containsKey("default") && paramSpec.get("default") != null) {
            final float requestedDef = requiredFloat(paramSpec, "default");
            if (Math.abs(requestedDef - existingDef) > FLOAT_EPSILON) {
                throw rangeConflict(paramId, "default", requestedDef, existingDef);
            }
        }
        if (paramSpec.containsKey("max") && paramSpec.get("max") != null) {
            final float requestedMax = requiredFloat(paramSpec, "max");
            if (Math.abs(requestedMax - existingMax) > FLOAT_EPSILON) {
                throw rangeConflict(paramId, "max", requestedMax, existingMax);
            }
        }
    }

    private static CompileException rangeConflict(
            final String paramId, final String field, final float requested, final float existing) {
        return new CompileException(
                "PARAMETER_RANGE_CONFLICT",
                "Parameter '" + paramId + "' already exists with " + field + "=" + existing
                        + " (requested " + requested
                        + "). Update the parameter definition first via turboism.parameters.update_definition.");
    }

    private static Map<String, Object> buildFullCoordinates(
            final List<ParameterBinding> existingBindings,
            final Map<String, Parameter> paramsById,
            final Object rawExplicitCoords,
            final String targetParamId,
            final float targetValue) {
        final LinkedHashMap<String, Object> coords = new LinkedHashMap<>();
        for (final ParameterBinding binding : existingBindings) {
            final String boundId = binding.parameterId().value();
            final Parameter boundParam = paramsById.get(boundId);
            if (boundParam != null) {
                coords.put(boundId, boundParam.getDefaultValue());
            }
        }
        if (rawExplicitCoords != null) {
            final Map<String, Object> explicit = stringKeyedMap(rawExplicitCoords, "coordinates");
            for (final Map.Entry<String, Object> entry : explicit.entrySet()) {
                coords.put(entry.getKey(), finiteFloat(entry.getValue(), "coordinates." + entry.getKey()));
            }
        }
        coords.put(targetParamId, targetValue);
        return Collections.unmodifiableMap(coords);
    }

    private static List<ParameterBinding> existingBindings(
            final CubismModel model, final String objectKind, final String objectId) {
        try {
            return switch (objectKind) {
                case "art_mesh" ->
                    model.drawables().find(new ArtMeshId(objectId)).getParameterBindings();
                case "art_path" ->
                    model.artPaths().find(new ArtPathId(objectId)).getParameterBindings();
                case "part" -> model.parts().find(new PartId(objectId)).getParameterBindings();
                case "alias" -> model.aliases().find(new AliasId(objectId)).getParameterBindings();
                case "glue" -> model.glues().find(new GlueId(objectId)).getParameterBindings();
                case "warp_deformer" -> {
                    final Deformer d = model.deformers().find(new DeformerId(objectId));
                    if (!(d instanceof WarpDeformer)) {
                        throw new CompileException(
                                "INVALID_ARGUMENT", "Deformer '" + objectId + "' is not a warp_deformer");
                    }
                    yield d.getParameterBindings();
                }
                case "rotation_deformer" -> {
                    final Deformer d = model.deformers().find(new DeformerId(objectId));
                    if (!(d instanceof RotationDeformer)) {
                        throw new CompileException(
                                "INVALID_ARGUMENT", "Deformer '" + objectId + "' is not a rotation_deformer");
                    }
                    yield d.getParameterBindings();
                }
                default -> throw new CompileException("INVALID_ARGUMENT", "Unsupported objectKind: " + objectKind);
            };
        } catch (NoSuchElementException missing) {
            throw new CompileException("NOT_FOUND", "Target " + objectKind + " not found: " + objectId);
        }
    }

    private static String adjustActionFor(final String objectKind) {
        return switch (objectKind) {
            case "art_mesh" -> "adjust_mesh";
            case "warp_deformer" -> "adjust_warp";
            case "rotation_deformer" -> "adjust_rotation";
            case "art_path" -> "adjust_art_path";
            case "part" -> "adjust_part";
            case "alias" -> "adjust_alias";
            case "glue" -> "adjust_glue";
            default -> throw new CompileException("INVALID_ARGUMENT", "Unsupported objectKind: " + objectKind);
        };
    }

    private static List<McpTransactionDomain.StepPlan> validateCompiledSteps(
            final McpTransactionDomain.ToolSource tools, final List<Map<String, Object>> rawSteps) {
        try {
            return McpTransactionDomain.parseSteps(tools, rawSteps, List.of());
        } catch (McpTransactionDomain.RequestRejected rejected) {
            final String code =
                    switch (rejected.diagnosticId) {
                        case "mcp.transaction.scope_denied" -> "SCOPE_DENIED";
                        case "mcp.transaction.input_schema_mismatch" -> "SCHEMA_MISMATCH";
                        case "mcp.transaction.tool_unknown" -> "TOOL_UNKNOWN";
                        case "mcp.transaction.tool_not_eligible" -> "TOOL_NOT_ELIGIBLE";
                        default -> "COMPILATION_VALIDATION_FAILED";
                    };
            throw new CompileException(
                    code,
                    "Compiled steps failed transaction preflight validation (" + rejected.diagnosticId + ")",
                    rejected.diagnosticId);
        }
    }

    private static Map<String, Parameter> loadParameters(final CubismModel model) {
        final LinkedHashMap<String, Parameter> map = new LinkedHashMap<>();
        for (final Parameter param : model.parameters().all()) {
            map.put(param.id().value(), param);
        }
        return map;
    }

    private static McpExpectedState.Snapshot verifyExpectedState(final CubismFacade cubism, final Object raw) {
        try {
            return McpExpectedState.verify(cubism, raw);
        } catch (McpExpectedState.ValidationException failure) {
            throw new CompileException(
                    failure.code(),
                    failure.getMessage(),
                    "STALE_STATE".equals(failure.code()) ? "mcp.authoring_intent.stale_state" : null);
        }
    }

    private static McpExpectedState.Snapshot captureState(final CubismFacade cubism) {
        try {
            return McpExpectedState.capture(cubism);
        } catch (McpExpectedState.ValidationException failure) {
            throw new CompileException(failure.code(), failure.getMessage());
        }
    }

    private static Map<String, Object> step(final String id, final String tool, final Map<String, Object> arguments) {
        final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("tool", tool);
        map.put("arguments", arguments);
        return Collections.unmodifiableMap(map);
    }

    static Map<String, Object> diagnostic(final String severity, final String code, final String message) {
        final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("severity", severity);
        map.put("code", code);
        map.put("message", message);
        return Collections.unmodifiableMap(map);
    }

    private static boolean containsApprox(final List<Float> values, final float target) {
        for (final float v : values) {
            if (Math.abs(v - target) <= FLOAT_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static void copyIfPresent(final Map<String, Object> src, final Map<String, Object> dst, final String key) {
        if (src.containsKey(key) && src.get(key) != null) {
            dst.put(key, src.get(key));
        }
    }

    private static void validateAllowedKeys(
            final Map<String, Object> map, final Set<String> allowed, final String context) {
        for (final String key : map.keySet()) {
            if (!allowed.contains(key)) {
                throw new CompileException("INVALID_ARGUMENT", "Unknown field '" + key + "' in " + context);
            }
        }
    }

    private static Map<String, Object> stringKeyedMap(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new CompileException("INVALID_ARGUMENT", label + " must be an object");
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new CompileException("INVALID_ARGUMENT", label + " must have string keys");
            }
            copy.put(key, entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }

    private static String requiredString(final Map<String, Object> map, final String key, final int maxLen) {
        final Object raw = map.get(key);
        if (!(raw instanceof String text) || text.isBlank() || text.length() > maxLen) {
            throw new CompileException(
                    "INVALID_ARGUMENT", key + " must be a non-blank string (max " + maxLen + " chars)");
        }
        return text;
    }

    private static String optionalString(final Map<String, Object> map, final String key, final int maxLen) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        return requiredString(map, key, maxLen);
    }

    private static float requiredFloat(final Map<String, Object> map, final String key) {
        return finiteFloat(map.get(key), key);
    }

    private static float optionalFloat(final Map<String, Object> map, final String key, final float fallback) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        return finiteFloat(map.get(key), key);
    }

    private static Double optionalDouble(final Map<String, Object> map, final String key) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        final Object raw = map.get(key);
        if (!(raw instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new CompileException("INVALID_ARGUMENT", key + " must be a finite number");
        }
        return n.doubleValue();
    }

    private static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        if (!(map.get(key) instanceof Boolean b)) {
            throw new CompileException("INVALID_ARGUMENT", key + " must be a boolean");
        }
        return b;
    }

    private static float finiteFloat(final Object raw, final String key) {
        if (!(raw instanceof Number n)) {
            throw new CompileException("INVALID_ARGUMENT", key + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new CompileException("INVALID_ARGUMENT", key + " must be a finite number");
        }
        return value;
    }
}
