package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.function.Supplier;

/** Native morph targets and weight constraints share one owned Undo transaction per write. */
final class McpBlendShapeDomain {
    private static final int IMPLICIT_BASE_COUNT = 1;

    private static final String DOCUMENT_ID = "documentId";
    private static final String MODEL_ID = "modelId";
    private static final String KIND = "kind";
    private static final String OBJECT_ID = "objectId";
    private static final String EXPECTED_HASH = "expectedHash";
    private static final String OPERATION_ID = "operationId";
    private static final String KEYS = "keys";
    private static final String KEY = "key";
    private static final String GEOMETRY = "geometry";
    private static final String OK = "ok";
    private static final String ERROR = "error";
    private static final String OPERATION_ID_CONFLICT = "OPERATION_ID_CONFLICT";
    private static final String STATE_HASH = "stateHash";
    private static final String OUTCOME = "outcome";
    private static final String OUTCOME_UNKNOWN = "OUTCOME_UNKNOWN";
    private static final String TRANSACTION_OUTCOME = "transactionOutcome";
    private static final String APPLIED = "APPLIED";
    private static final String RECEIPT = "receipt";
    private static final String DIAGNOSTIC_ID = "diagnosticId";
    private static final String PARAMETERS = "parameters";
    private static final String STATE = "state";
    private static final String PARAMETER_GUID = "parameterGuid";
    private static final String MINIMUM = "minimum";
    private static final String MAXIMUM = "maximum";
    private static final String DEFAULT_VALUE = "defaultValue";
    private static final String REPEAT = "repeat";
    private static final String VALUE = "value";
    private static final String SOURCE_GUID = "sourceGuid";
    private static final String BASE = "base";
    private static final String FORM = "form";
    private static final String BINDING = "binding";
    private static final String TARGET_TYPE = "targetType";
    private static final String ART_MESH = "art_mesh";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String NOT_FOUND = "NOT_FOUND";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String PERMISSION_DENIED = "PERMISSION_DENIED";
    private static final String PREFLIGHT_FAILED = "PREFLIGHT_FAILED";

    static final String READ = "turboism.authoring.blend_shapes.read",
            BIND = "turboism.authoring.blend_shapes.bind",
            WRITE = "turboism.authoring.blend_shapes.write";
    static final int MAX_PARAMETERS = 512;
    private static final int MAX_OPERATIONS = 128, ID_LIMIT = 4096;
    private static final float ZERO = 0f;
    private static final String LABEL = "MCP author blend shapes", STALE = "STALE_STATE", INVALID = "INVALID_ARGUMENT";
    private static final String PARAMETER = "parameterId",
            LIMITS = "weightLimits",
            MODE = "valueMode",
            DELTA = "DELTA",
            TARGET = "TARGET";
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final Map<OperationKey, Operation> operations = new java.util.concurrent.ConcurrentHashMap<>();

    McpBlendShapeDomain(
            CubismFacade cubism, McpExecutionBridge execution, Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
    }

    McpToolCatalog tools() {
        var registered = new ArrayList<McpRegisteredTool>();
        for (String name : List.of(READ, BIND, WRITE)) {
            registered.add(McpRegisteredTool.typed(
                    McpBlendShapeSchemas.definition(name),
                    name.equals(READ) ? McpOperationEffect.READ : McpOperationEffect.TRANSACTION_CONTROL,
                    McpExecutionAffinity.UI_THREAD,
                    false,
                    execution,
                    args -> call(name, args)));
        }
        return McpToolCatalog.of(registered);
    }

    private Map<String, Object> call(String name, Map<String, Object> args) {
        OperationKey key = null;
        boolean reserved = false;
        try {
            boolean read = name.equals(READ), bind = name.equals(BIND);
            var expectedFields = new HashSet<>(Set.of(DOCUMENT_ID, MODEL_ID, KIND, OBJECT_ID));
            if (!read) {
                expectedFields.addAll(Set.of(PARAMETER, EXPECTED_HASH, OPERATION_ID));
                expectedFields.addAll(bind ? Set.of(KEYS) : Set.of(KEY, MODE, GEOMETRY));
            }
            var allowed = new HashSet<>(expectedFields);
            if (!read) allowed.add(LIMITS);
            if (!args.keySet().containsAll(expectedFields) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException(INVALID);
            String fingerprint = digest(args);
            if (!read) {
                key = new OperationKey(
                        McpRequestRegistry.currentSessionId(), McpDomainSupport.text(args.get(OPERATION_ID), ID_LIMIT));
                var previous = operations.get(key);
                if (previous != null)
                    return envelope(
                            previous.hash().equals(fingerprint)
                                    ? previous.result()
                                    : Map.of(OK, false, ERROR, OPERATION_ID_CONFLICT));
            }
            var current = scope(args);
            ParameterBindingTarget target = target(args);
            Map<String, Object> before = observe(current, target);
            if (read) return envelope(before);
            if (!before.get(STATE_HASH).equals(args.get(EXPECTED_HASH))) throw new Stale();
            var parameter = current.model()
                    .parameters()
                    .find(new ParameterId(McpDomainSupport.text(args.get(PARAMETER), ID_LIMIT)));
            if (parameter.type() != ParameterType.BLEND_SHAPE
                    || !Boolean.FALSE.equals(parameter.repeat().orElse(null))
                    || parameter.getDefaultValue() != ZERO
                    || Boolean.TRUE.equals(parameter.combined().orElse(null))
                    || parameter.combinedWith().isPresent()) throw new UnsupportedOperationException();
            var blend = current.model().parameterBindings(parameter.id()).blendShapes(target);
            var snapshot = blend.snapshot();
            var keys = bind ? McpBlendShapeValues.keys(args.get(KEYS)) : List.<Float>of();
            float keyValue = bind ? ZERO : McpBlendShapeValues.number(args.get(KEY));
            Geometry geometry = null;
            if (bind) {
                if (Collections.frequency(keys, ZERO) != IMPLICIT_BASE_COUNT
                        || new HashSet<>(keys).size() != keys.size()
                        || keys.stream()
                                .anyMatch(k -> k < parameter.getMinimumValue() || k > parameter.getMaximumValue())
                        || snapshot.keys().stream()
                                .anyMatch(k -> k.parameterGuid().equals(parameter.guid())))
                    throw new IllegalArgumentException(INVALID);
            } else {
                if (keyValue == ZERO || !Set.of(TARGET, DELTA).contains(args.get(MODE)))
                    throw new IllegalArgumentException(INVALID);
                if (snapshot.keys().stream()
                        .noneMatch(k -> k.parameterGuid().equals(parameter.guid()) && k.value() == keyValue))
                    throw new NoSuchElementException();
                geometry = McpBlendShapeValues.geometry(
                        args.get(GEOMETRY), snapshot.base().geometry(), DELTA.equals(args.get(MODE)));
            }
            var limits = args.containsKey(LIMITS) ? McpBlendShapeValues.limits(args.get(LIMITS)) : null;
            if (operations.size() >= MAX_OPERATIONS) throw new UnsupportedOperationException();
            var pending = Map.<String, Object>of(OK, false, OPERATION_ID, key.id(), OUTCOME, OUTCOME_UNKNOWN);
            operations.put(key, new Operation(fingerprint, pending));
            reserved = true;
            Geometry desired = geometry;
            var tx = cubism.authoringTransactions().execute(AuthoringTransactionOptions.of(LABEL), () -> {
                var live = scope(args);
                if (!before.get(STATE_HASH).equals(observe(live, target).get(STATE_HASH))) throw new Stale();
                if (bind) blend.bind(keys);
                else blend.write(keyValue, desired);
                if (limits != null) blend.setWeightLimits(limits);
                return observe(scope(args), target);
            });
            var result = new LinkedHashMap<String, Object>();
            result.put(OK, tx.successful());
            result.put(OPERATION_ID, key.id());
            result.put(TRANSACTION_OUTCOME, tx.outcome().name());
            result.put(
                    OUTCOME,
                    tx.outcome() == AuthoringTransactionOutcome.COMMITTED
                            ? APPLIED
                            : tx.outcome().name());
            result.put(RECEIPT, tx.receipt().map(McpWriteResults::receipt).orElse(null));
            result.put(DIAGNOSTIC_ID, tx.diagnosticId().orElse(null));
            if (tx.successful()) {
                var after = observe(scope(args), target);
                result.put(STATE_HASH, after.get(STATE_HASH));
                result.put(PARAMETERS, after.get(PARAMETERS));
                result.put(STATE, after.get(STATE));
            }
            operations.put(key, new Operation(fingerprint, Collections.unmodifiableMap(result)));
            return envelope(result);
        } catch (RuntimeException failure) {
            var result = Map.<String, Object>of(OK, false, ERROR, reserved ? OUTCOME_UNKNOWN : code(failure));
            if (reserved) operations.put(key, new Operation(operations.get(key).hash(), result));
            return envelope(result);
        }
    }

    private Map<String, Object> observe(McpStoredAuthoringDomain.Context current, ParameterBindingTarget target) {
        var parameters = current.model().parameters().all();
        if (parameters.size() > MAX_PARAMETERS) throw new UnsupportedOperationException();
        var rows = new ArrayList<Map<String, Object>>();
        var ids = new HashSet<String>();
        var guids = new HashSet<String>();
        for (Parameter p : parameters) {
            if (!ids.add(p.id().value()) || !guids.add(p.guid())) throw new UnsupportedOperationException();
            if (p.type() != ParameterType.BLEND_SHAPE) continue;
            Snapshot snapshot = current.model()
                    .parameterBindings(p.id())
                    .blendShapes(target)
                    .snapshot();
            var row = new LinkedHashMap<String, Object>();
            row.put(PARAMETER, p.id().value());
            row.put(PARAMETER_GUID, p.guid());
            row.put(MINIMUM, p.getMinimumValue());
            row.put(MAXIMUM, p.getMaximumValue());
            row.put(DEFAULT_VALUE, p.getDefaultValue());
            row.put(REPEAT, p.repeat().orElse(null));
            row.put(VALUE, p.getValue());
            row.put(SOURCE_GUID, snapshot.sourceGuid());
            row.put(BASE, McpBlendShapeValues.form(snapshot.base()));
            row.put(
                    KEYS,
                    snapshot.keys().stream()
                            .filter(k -> k.parameterGuid().equals(p.guid()))
                            .map(k -> Map.of(KEY, k.value(), FORM, McpBlendShapeValues.form(k.form())))
                            .toList());
            row.put(LIMITS, McpBlendShapeValues.limits(snapshot.weightLimits()));
            rows.add(row);
        }
        if (!current.binding().equals(context.get().binding())) throw new Stale();
        Map<String, Object> state = Map.of(
                BINDING,
                current.binding(),
                OBJECT_ID,
                target.id(),
                TARGET_TYPE,
                target.type().name(),
                PARAMETERS,
                rows);
        return Map.of(OK, true, STATE, current.binding(), PARAMETERS, rows, STATE_HASH, digest(state));
    }

    private McpStoredAuthoringDomain.Context scope(Map<String, Object> args) {
        var current = context.get();
        if (!McpDomainSupport.text(args.get(DOCUMENT_ID), ID_LIMIT)
                        .equals(current.binding().get(DOCUMENT_ID))
                || !McpDomainSupport.text(args.get(MODEL_ID), ID_LIMIT)
                        .equals(current.binding().get(MODEL_ID))) throw new Stale();
        return current;
    }

    private static ParameterBindingTarget target(Map<String, Object> args) {
        String id = McpDomainSupport.text(args.get(OBJECT_ID), ID_LIMIT);
        return switch (McpDomainSupport.text(args.get(KIND), ID_LIMIT)) {
            case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            default -> throw new IllegalArgumentException(INVALID);
        };
    }

    void dropSession(String session) {
        operations.keySet().removeIf(key -> key.session().equals(session));
    }

    private static String code(RuntimeException failure) {
        if (failure instanceof Stale) return STALE;
        if (failure instanceof NoSuchElementException) return NOT_FOUND;
        if (failure instanceof UnsupportedOperationException) return UNAVAILABLE;
        if (failure instanceof IllegalArgumentException) return INVALID;
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return PERMISSION_DENIED;
        return PREFLIGHT_FAILED;
    }

    private record OperationKey(String session, String id) {}

    private record Operation(String hash, Map<String, Object> result) {}

    private static final class Stale extends IllegalStateException {}
}
