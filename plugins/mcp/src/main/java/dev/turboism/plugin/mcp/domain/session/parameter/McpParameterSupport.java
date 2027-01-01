package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.domain.session.parameter.McpParameterDomain.*;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterBindingPointId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingPoint;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Typed MCP parameter and parameter-binding domain backed only by the public Cubism SDK.
 *
 * <p>Exposes {@value #PARAMETERS_WRITE} and {@value #BINDINGS_WRITE} as transaction-eligible
 * {@link McpOperationEffect#UNDOABLE_WRITE} tools on {@link McpExecutionAffinity#UI_THREAD}, and
 * isolates {@code Parameter#updateDefinition} in {@value #PARAMETERS_UPDATE_DEFINITION} with {@code
 * transactionEligible=false} because {@code AuthoringTransactionService} rejects parameter
 * definition updates inside ambient edits.
 */

/** Serialization, argument parsing, and validation helpers backing {@link McpParameterDomain}. */
public final class McpParameterSupport {

    private McpParameterSupport() {}

    static Map<String, Object> writeFailure(
            final String operation, final String outcome, final String code, final String message) {
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", false),
                entry(OP, operation),
                entry("outcome", outcome),
                entry("retryable", false),
                entry("error", linked(entry("code", code), entry("message", message))));
        if ("OUTCOME_UNKNOWN".equals(outcome)) {
            output.put("diagnosticId", UUID.randomUUID().toString());
        }
        return output;
    }

    static void requireConfirmDelete(final Map<String, Object> arguments) {
        if (!Boolean.TRUE.equals(arguments.get(CONFIRM_DELETE))) {
            throw new ConfirmDeleteRequired("Deletion requires explicit confirmDelete=true");
        }
    }

    static List<Map<String, Object>> allTargetBindings(
            final CubismModel model, final List<ParameterBindingTarget> targets) {
        final Map<ParameterId, Integer> parameterOrder = new LinkedHashMap<>();
        int index = 0;
        for (Parameter parameter : model.parameters().all()) {
            if (!parameter.isBlendShape()) {
                parameterOrder.putIfAbsent(parameter.id(), index++);
            }
        }
        final List<ParameterBinding> matched = new ArrayList<>();
        for (ParameterBindingTarget target : new LinkedHashSet<>(targets)) {
            for (ParameterBinding binding : targetBindings(model, target)) {
                if (binding.family() == ParameterBindingFamily.KEYFORM_GRID
                        && parameterOrder.containsKey(binding.parameterId())) {
                    matched.add(binding);
                }
            }
        }
        matched.sort(Comparator.comparingInt(binding -> parameterOrder.get(binding.parameterId())));
        return matched.stream().map(McpParameterSupport::binding).toList();
    }

    static void rejectBlendShapeCrud(final CubismModel model, final ParameterId id) {
        if (model.parameters().find(id).isBlendShape()) {
            throw new InputException(
                    "Individual blend_shape binding CRUD is not supported; use transfer_morph_clamped");
        }
    }

    static Map<String, Object> toolEnvelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final boolean error = !Boolean.TRUE.equals(safe.get("ok"));
        return linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(safe))))),
                entry("structuredContent", safe),
                entry("isError", error));
    }

    static Map<String, Object> parameterWrite(
            final java.util.function.Supplier<Map<String, Object>> write,
            final java.util.function.Function<Map<String, Object>, Map<String, Object>> readback) {
        final Map<String, Object> identity;
        try {
            identity = write.get();
        } catch (java.util.concurrent.CancellationException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new WriteOutcomeUnknownException(failure);
        }
        try {
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>(readback.apply(identity));
            result.put("outcome", WriteOutcome.APPLIED.name());
            result.put("retryable", false);
            return result;
        } catch (RuntimeException failure) {
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>(identity);
            result.put("outcome", WriteOutcome.APPLIED_WITH_READBACK_WARNING.name());
            result.put("retryable", false);
            result.put("readbackWarning", error(failure));
            result.put("diagnosticId", UUID.randomUUID().toString());
            return result;
        }
    }

    static Map<String, Object> bindingWrite(
            final Runnable write,
            final java.util.function.Supplier<Map<String, Object>> readback,
            final Map<String, Object> identity) {
        try {
            write.run();
        } catch (RuntimeException failure) {
            throw new WriteOutcomeUnknownException(failure);
        }
        try {
            return bindingWriteResult(WriteOutcome.APPLIED, readback.get(), null);
        } catch (RuntimeException failure) {
            return bindingWriteResult(WriteOutcome.APPLIED_WITH_READBACK_WARNING, identity, failure);
        }
    }

    static Map<String, Object> bindingWriteResult(
            final WriteOutcome outcome, final Map<String, Object> readback, final RuntimeException readbackFailure) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome.name());
        result.put("retryable", false);
        result.put("canonicalPointIds", readbackFailure == null ? canonicalPointIds(readback) : null);
        result.putAll(readback);
        if (readbackFailure != null) {
            result.put("readbackWarning", error(readbackFailure));
            result.put("diagnosticId", UUID.randomUUID().toString());
        }
        return result;
    }

    static List<String> canonicalPointIds(final Object value) {
        final LinkedHashSet<String> result = new LinkedHashSet<>();
        collectCanonicalPointIds(value, result);
        return List.copyOf(result);
    }

    static void collectCanonicalPointIds(final Object value, final Set<String> result) {
        if (value instanceof Map<?, ?> object) {
            final Object points = object.get("points");
            if (points instanceof List<?> list) {
                for (Object point : list) {
                    if (point instanceof Map<?, ?> pointObject && pointObject.get("id") instanceof String id) {
                        result.add(id);
                    }
                }
            }
            for (Object nested : object.values()) collectCanonicalPointIds(nested, result);
        } else if (value instanceof List<?> list) {
            for (Object nested : list) collectCanonicalPointIds(nested, result);
        }
    }

    static Map<String, Object> error(final RuntimeException failure) {
        return linked(entry("code", errorCode(failure)), entry("message", safeMessage(failure)));
    }

    static String errorCode(final RuntimeException failure) {
        if (failure instanceof InputException || failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof java.util.NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof CubismPermissionException || failure instanceof SecurityException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof McpExecutionBridge.ExecutionFailure
                && safeMessage(failure).toLowerCase(Locale.ROOT).contains("timed out")) {
            return "TIMEOUT";
        }
        return "FAILED";
    }

    // ---- projections --------------------------------------------------------

    static Map<String, Object> parameter(final CubismModel model, final ParameterId id) {
        return parameter(
                model.parameters().find(id), model.parameterDefinitions().find(id));
    }

    static Map<String, Object> parameter(final Parameter value, final ParameterDefinition definition) {
        final LinkedHashMap<String, Object> result = linked(
                entry(ID, value.id().value()),
                entry("name", definition.name()),
                entry("value", value.getValue()),
                entry("minimumValue", value.getMinimumValue()),
                entry("defaultValue", value.getDefaultValue()),
                entry("maximumValue", value.getMaximumValue()),
                entry(TYPE, definition.type().name().toLowerCase(Locale.ROOT)),
                entry(REPEAT, definition.repeat()));
        value.decimalPlaces().ifPresent(places -> result.put("decimalPlaces", places));
        value.snapEpsilon().ifPresent(epsilon -> result.put("snapEpsilon", epsilon));
        value.interpolationEpsilon().ifPresent(epsilon -> result.put("interpolationEpsilon", epsilon));
        value.description().ifPresent(description -> result.put("description", description));
        return result;
    }

    static List<Map<String, Object>> parameters(final CubismModel model, final McpListQuery query) {
        final List<Parameter> values = model.parameters().all();
        final Map<ParameterId, ParameterDefinition> definitions = new LinkedHashMap<>();
        for (ParameterDefinition definition : model.parameterDefinitions().all()) {
            definitions.putIfAbsent(definition.id(), definition);
        }
        final Map<ParameterId, Parameter> firstById = new LinkedHashMap<>();
        final List<Map<String, Object>> result = new ArrayList<>();
        for (Parameter value : values) {
            final ParameterId id = value.id();
            final ParameterDefinition definition = definitions.get(id);
            if (definition == null) {
                throw new java.util.NoSuchElementException("Parameter definition is absent: " + id.value());
            }
            final Parameter first = firstById.computeIfAbsent(id, ignored -> value);
            if (query.accept(id.value(), definition.name())) result.add(parameter(first, definition));
        }
        return List.copyOf(result);
    }

    static List<Map<String, Object>> bindings(final CubismModel model, final ParameterId id) {
        return model.parameters().find(id).getParameterBindings().stream()
                .map(McpParameterSupport::binding)
                .toList();
    }

    static List<ParameterBinding> targetBindings(final CubismModel model, final ParameterBindingTarget target) {
        final List<ParameterBinding> bindings =
                switch (target.type()) {
                    case ART_MESH ->
                        model.drawables().find(new ArtMeshId(target.id())).getParameterBindings();
                    case ART_PATH ->
                        model.artPaths().find(new ArtPathId(target.id())).getParameterBindings();
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        model.deformers().find(new DeformerId(target.id())).getParameterBindings();
                    case PART -> model.parts().find(new PartId(target.id())).getParameterBindings();
                    case ALIAS -> model.aliases().find(new AliasId(target.id())).getParameterBindings();
                    case GLUE ->
                        model.parameters().all().stream()
                                .flatMap(parameter -> parameter.getParameterBindings().stream())
                                .toList();
                };
        return bindings.stream()
                .filter(binding -> binding.target().equals(target))
                .toList();
    }

    static Map<ParameterBindingTarget, List<ParameterBinding>> targetBindingsSnapshot(
            final CubismModel model, final List<ParameterBindingTarget> targets) {
        final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot = new LinkedHashMap<>();
        for (ParameterBindingTarget target : targets) {
            snapshot.computeIfAbsent(target, key -> targetBindings(model, key));
        }
        return snapshot;
    }

    static Map<String, Object> bindingResult(
            final CubismModel model, final ParameterId parameterId, final ParameterBindingTarget target) {
        return bindingResult(parameterId, target, targetBindings(model, target));
    }

    static Map<String, Object> bindingResult(
            final ParameterId parameterId, final ParameterBindingTarget target, final List<ParameterBinding> bindings) {
        final Map<String, Object> binding = bindings.stream()
                .filter(value -> value.parameterId().equals(parameterId)
                        && value.target().equals(target))
                .findFirst()
                .map(McpParameterSupport::binding)
                .orElse(null);
        return linked(
                entry(PARAMETER, parameterId.value()),
                entry("target", target(target)),
                entry("bound", binding != null),
                entry("binding", binding));
    }

    static Map<String, Object> bindingResults(
            final ParameterId parameterId,
            final List<ParameterBindingTarget> targets,
            final Map<ParameterBindingTarget, List<ParameterBinding>> snapshot) {
        return linked(
                entry(PARAMETER, parameterId.value()),
                entry(
                        "bindings",
                        targets.stream()
                                .map(target ->
                                        bindingResult(parameterId, target, snapshot.getOrDefault(target, List.of())))
                                .toList()));
    }

    static Map<String, Object> binding(final ParameterBinding value) {
        return linked(
                entry(PARAMETER, value.parameterId().value()),
                entry("target", target(value.target())),
                entry("family", value.family().name().toLowerCase(Locale.ROOT)),
                entry(
                        "points",
                        value.points().stream().map(McpParameterSupport::point).toList()));
    }

    static Map<String, Object> target(final ParameterBindingTarget value) {
        return linked(entry(TYPE, value.type().name().toLowerCase(Locale.ROOT)), entry(ID, value.id()));
    }

    static Map<String, Object> point(final ParameterBindingPoint value) {
        return linked(entry(ID, value.id().value()), entry("value", value.value()));
    }

    // ---- parsing helpers ----------------------------------------------------

    static String operationName(final Map<String, Object> operation) {
        return requireText(operation.get(OP), OP, 64).toLowerCase(Locale.ROOT);
    }

    static ParameterId parameterId(final Map<String, Object> values) {
        return parameterId(requireText(values.get(PARAMETER), PARAMETER, 256));
    }

    static ParameterId parameterId(final String value) {
        return new ParameterId(requireText(value, PARAMETER, 256));
    }

    static Optional<ParameterGroupId> optionalGroupId(final Map<String, Object> values) {
        if (!values.containsKey(GROUP) || values.get(GROUP) == null) return Optional.empty();
        return Optional.of(new ParameterGroupId(requireText(values.get(GROUP), GROUP, 256)));
    }

    static ParameterBindingPointId pointId(final Map<String, Object> values) {
        return new ParameterBindingPointId(requireText(values.get("pointId"), "pointId", 256));
    }

    static Map<String, Object> normalizeDefinitionFields(final Map<String, Object> raw) {
        final LinkedHashMap<String, Object> fields = new LinkedHashMap<>(raw);
        if (fields.containsKey(PARAMETER)) fields.put(ID, fields.remove(PARAMETER));
        fields.putIfAbsent(TYPE, NORMAL);
        fields.putIfAbsent(REPEAT, false);
        return fields;
    }

    static List<ParameterDefinition> normalizeDefinitions(final Object value) {
        final List<ParameterDefinition> result = new ArrayList<>();
        final Set<String> seen = new LinkedHashSet<>();
        for (Object item : array(value, DEFINITIONS)) {
            final ParameterDefinition def = definition(normalizeDefinitionFields(copyObject(item, DEFINITION)));
            if (!seen.add(def.id().value())) {
                throw new InputException(
                        "Duplicate parameter ID in create_many: " + def.id().value());
            }
            result.add(def);
        }
        return List.copyOf(result);
    }

    static ParameterDefinition definition(final Map<String, Object> values) {
        only(values, ID, "name", "minimumValue", "defaultValue", "maximumValue", TYPE, REPEAT);
        final String type = requireText(values.get(TYPE), "definition.type", 64).toLowerCase(Locale.ROOT);
        final ParameterType parameterType =
                switch (type) {
                    case "normal" -> ParameterType.NORMAL;
                    case "blend_shape" -> ParameterType.BLEND_SHAPE;
                    default -> throw new InputException("definition.type must be normal or blend_shape");
                };
        return new ParameterDefinition(
                parameterId(requireText(values.get(ID), "definition.id", 256)),
                requireText(values.get("name"), "definition.name", 256),
                requiredFloat(values, "minimumValue"),
                requiredFloat(values, "defaultValue"),
                requiredFloat(values, "maximumValue"),
                parameterType,
                requiredBoolean(values, REPEAT));
    }

    static List<ParameterId> parameterIds(final Object value) {
        return array(value, "parameterIds").stream()
                .map(item -> parameterId(requireText(item, "parameterIds[]", 256)))
                .toList();
    }

    static ParameterBindingTarget target(final Map<String, Object> values) {
        only(values, TYPE, ID);
        final String id = requireText(values.get(ID), "target.id", 256);
        return switch (requireText(values.get(TYPE), "target.type", 64).toLowerCase(Locale.ROOT)) {
            case "art_mesh" -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case "art_path" -> ParameterBindingTarget.artPath(new ArtPathId(id));
            case "warp_deformer" -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case "rotation_deformer" -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            case "part" -> ParameterBindingTarget.part(new PartId(id));
            case "alias" -> ParameterBindingTarget.alias(new AliasId(id));
            case "glue" -> ParameterBindingTarget.glue(new GlueId(id));
            default ->
                throw new InputException(
                        "target.type must be art_mesh, art_path, warp_deformer, rotation_deformer, part, alias, or glue");
        };
    }

    static List<ParameterBindingTarget> targets(final Object value) {
        return array(value, "targets").stream()
                .map(item -> target(copyObject(item, "target")))
                .toList();
    }

    static ParameterBindingPoint point(final Map<String, Object> values) {
        only(values, ID, "value");
        final String provisionalId = values.containsKey(ID)
                ? requireText(values.get(ID), "point.id", 256)
                : "provisional:" + UUID.randomUUID();
        return new ParameterBindingPoint(new ParameterBindingPointId(provisionalId), requiredFloat(values, "value"));
    }

    static List<ParameterBindingPoint> points(final Object value) {
        return array(value, "points").stream()
                .map(item -> point(copyObject(item, "point")))
                .toList();
    }

    static ParameterBindingTransferPlan transferPlan(final Map<String, Object> values) {
        return new ParameterBindingTransferPlan(
                new ParameterId(requireText(values.get("sourceParameterId"), "sourceParameterId", 256)),
                new ParameterId(requireText(values.get("targetParameterId"), "targetParameterId", 256)),
                targets(required(values, "targets")),
                optionalBoolean(values, "invertAfterTransfer").orElse(false));
    }

    // ---- version support ----------------------------------------------------

    static McpVersionSupport parameterWriteVersionSupport() {
        return McpVersionSupport.exact(
                PARAMETERS_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                PARAMETER_WRITE_OPERATIONS.stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed undoable parameter write eligible for turboism.transaction.execute."))
                        .toList());
    }

    static McpVersionSupport updateDefinitionVersionSupport() {
        return McpVersionSupport.exact(
                UPDATE_DEFINITION_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(McpVersionSupport.OperationSupport.available(
                        "update_definition",
                        McpOperationEffect.UNDOABLE_WRITE,
                        true,
                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                        SUPPORTED_VERSIONS,
                        "Typed undoable Parameter#updateDefinition write eligible for turboism.transaction.execute.")));
    }

    static McpVersionSupport bindingWriteVersionSupport() {
        return McpVersionSupport.exact(
                BINDINGS_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                BINDING_WRITE_OPERATIONS.stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed undoable parameter-binding write eligible for turboism.transaction.execute."))
                        .toList());
    }

    // ---- tool definitions & exact schemas -----------------------------------

    static Object required(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) throw new InputException(key + " is required");
        return values.get(key);
    }

    static Map<String, Object> requiredObject(final Map<String, Object> values, final String key) {
        return copyObject(required(values, key), key);
    }

    static String requireText(final Object value, final String label, final int maximum) {
        if (!(value instanceof String text)) throw new InputException(label + " must be a string");
        final String normalized = text.strip();
        if (normalized.isEmpty()) throw new InputException(label + " must not be blank");
        if (normalized.length() > maximum)
            throw new InputException(label + " must not exceed " + maximum + " characters");
        return normalized;
    }

    static float requiredFloat(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Number number) || !Float.isFinite(number.floatValue()))
            throw new InputException(key + " must be a finite number");
        return number.floatValue();
    }

    static int requiredInteger(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Number number)) throw new InputException(key + " must be an integer");
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new InputException(key + " must be an integer");
        }
        return (int) d;
    }

    static String requiredAllowEmptyString(final Map<String, Object> values, final String key, final int maximum) {
        final Object value = required(values, key);
        if (!(value instanceof String text)) throw new InputException(key + " must be a string");
        if (text.length() > maximum) throw new InputException(key + " must not exceed " + maximum + " characters");
        return text;
    }

    static ParameterMetadata extractOptionalParameterMetadata(final Map<String, Object> fields) {
        final ParameterMetadata metadata = optionalParameterMetadata(fields);
        fields.remove("decimalPlaces");
        fields.remove("description");
        return metadata;
    }

    static ParameterMetadata optionalParameterMetadata(final Map<String, Object> values) {
        final java.util.OptionalInt decimalPlaces = values.containsKey("decimalPlaces")
                ? java.util.OptionalInt.of(requiredInteger(values, "decimalPlaces"))
                : java.util.OptionalInt.empty();
        final Optional<String> description = values.containsKey("description")
                ? Optional.of(requiredAllowEmptyString(values, "description", 1024))
                : Optional.empty();
        return new ParameterMetadata(decimalPlaces, description);
    }

    static boolean requiredBoolean(final Map<String, Object> values, final String key) {
        final Object value = required(values, key);
        if (!(value instanceof Boolean result)) throw new InputException(key + " must be a boolean");
        return result;
    }

    static Optional<Boolean> optionalBoolean(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(requiredBoolean(values, key));
    }

    static List<Object> array(final Object value, final String label) {
        if (!(value instanceof List<?> list)) throw new InputException(label + " must be an array");
        return new ArrayList<>(list);
    }

    static Map<String, Object> copyObject(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) throw new InputException(label + " must be an object");
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw new InputException(label + " contains a non-string key");
            result.put(key, entry.getValue());
        }
        return result;
    }

    static void only(final Map<String, Object> values, final String... names) {
        final Set<String> allowed = Set.of(names);
        for (String key : values.keySet())
            if (!allowed.contains(key)) throw new InputException("unknown argument: " + key);
    }

    enum WriteOutcome {
        APPLIED,
        APPLIED_WITH_READBACK_WARNING,
        OUTCOME_UNKNOWN
    }

    static final class WriteOutcomeUnknownException extends RuntimeException {
        WriteOutcomeUnknownException(final RuntimeException cause) {
            super(cause);
        }
    }

    static final class ConfirmDeleteRequired extends RuntimeException {
        ConfirmDeleteRequired(final String message) {
            super(message);
        }
    }

    static final class InputException extends RuntimeException {
        InputException(final String message) {
            super(message);
        }
    }
}
