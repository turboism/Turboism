package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTargetType;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.*;
import java.util.function.Supplier;

/** Batched extended parameter interpolation observation and authoring in one Undo transaction. */
final class McpParameterInterpolationDomain {
    static final String READ = "turboism.authoring.interpolation.read";
    static final String APPLY = "turboism.authoring.interpolation.apply";

    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_FILTER_PARAMETERS = 128;
    private static final int MAX_APPLY_OPERATIONS = 128;
    private static final int MAX_AXES_PER_OPERATION = 32;
    private static final int MAX_INSERT_POINTS = 64;
    private static final int ID_LIMIT = 4096;
    private static final float DEFAULT_ANGLE_SCALE = 1.0F;
    private static final String ART_MESH = "art_mesh";
    private static final String ART_PATH = "art_path";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String LABEL = "MCP author parameter interpolation";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpParameterInterpolationDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpParameterInterpolationSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.art-mesh.parameter-interpolation.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "parameter_interpolation_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads native extended interpolation settings and diagnostics on bound ordinary and BlendShape parameters across ArtMeshes, ArtPaths, WarpDeformers, and RotationDeformers."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpParameterInterpolationSchemas.applyDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.art-mesh.parameter-interpolation.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "parameter_interpolation_operations",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batch writes or removes single-axis and multi-axis extended interpolation settings (LINEAR, ELLIPSE, SNS_CURVE) on ordinary and BlendShape parameters across ArtMeshes, ArtPaths, WarpDeformers, and RotationDeformers in one Undo transaction."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            final List<ParameterBindingTarget> targets = resolveReadTargets(args);
            final Optional<Set<String>> parameterFilter = resolveParameterFilter(args);
            final List<Parameter> matchingParams = current.model().parameters().all().stream()
                    .filter(p ->
                            parameterFilter.isEmpty() || parameterFilter.get().contains(p.id().value()))
                    .toList();
            final List<Map<String, Object>> objects = new ArrayList<>(targets.size());
            for (ParameterBindingTarget target : targets) {
                objects.add(observeObject(current.model(), target, matchingParams));
            }
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("state", current.binding());
            McpDomainSupport.addReadTargets(result, args, objects);
            return envelope(result);
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            scope(args);
            if (!(args.get("operations") instanceof List<?> rawOps)
                    || rawOps.isEmpty()
                    || rawOps.size() > MAX_APPLY_OPERATIONS) {
                throw new IllegalArgumentException("operations must contain 1.." + MAX_APPLY_OPERATIONS + " items");
            }
            final List<ParsedOperation> ops = new ArrayList<>(rawOps.size());
            for (Object item : rawOps) {
                if (!(item instanceof Map<?, ?> raw)) {
                    throw new IllegalArgumentException("Each operation must be an object");
                }
                ops.add(parseOperation(raw));
            }
            final int[] appliedCount = new int[1];
            final int[] currentIndex = new int[] {-1};
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = cubism.authoringTransactions().execute(AuthoringTransactionOptions.of(LABEL), () -> {
                try {
                    final CubismModel model = scope(args).model();
                    for (int idx = 0; idx < ops.size(); idx++) {
                        currentIndex[0] = idx;
                        applyOne(model, ops.get(idx));
                        appliedCount[0]++;
                    }
                    return Boolean.TRUE;
                } catch (RuntimeException ex) {
                    innerFailure[0] = ex;
                    throw ex;
                }
            });
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("ok", tx.successful());
            result.put("appliedCount", appliedCount[0]);
            result.put("transactionOutcome", tx.outcome().name());
            result.put("state", context.get().binding());
            if (!tx.successful()) {
                result.put("error", tx.outcome().name());
                final String detail = innerFailure[0] != null
                        ? "op[" + currentIndex[0] + "] "
                                + innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                        : tx.outcome().name();
                result.put(
                        "message",
                        "Parameter interpolation transaction did not commit ("
                                + tx.outcome().name() + "): " + detail);
            }
            return envelope(result);
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private static void applyOne(final CubismModel model, final ParsedOperation op) {
        final LinkedHashMap<ParameterId, ParameterInterpolation> ordinaryAxes = new LinkedHashMap<>();
        final List<AxisMutation> blendMutations = new ArrayList<>();
        for (AxisMutation axis : op.axes()) {
            final Parameter parameter = model.parameters().find(axis.parameterId());
            if (parameter.type() == ParameterType.BLEND_SHAPE) {
                blendMutations.add(axis);
            } else {
                final ParameterInterpolation settings = axis.remove()
                        ? new ParameterInterpolation(ParameterInterpolation.Method.LINEAR, 0, DEFAULT_ANGLE_SCALE)
                        : axis.settings();
                ordinaryAxes.put(axis.parameterId(), settings);
            }
        }
        if (!ordinaryAxes.isEmpty()) {
            if (op.batchMode() || ordinaryAxes.size() > 1) {
                model.parameterBindingBatch().setInterpolations(op.target(), Map.copyOf(ordinaryAxes));
            } else {
                final var single = ordinaryAxes.entrySet().iterator().next();
                model.parameterBindings(single.getKey()).setInterpolation(op.target(), single.getValue());
            }
        }
        for (AxisMutation blendAxis : blendMutations) {
            final BlendShapeOperations blend =
                    model.parameterBindings(blendAxis.parameterId()).blendShapes(op.target());
            if (blendAxis.remove()) {
                blend.removeInterpolation();
            } else {
                blend.setInterpolation(blendAxis.settings());
            }
        }
    }

    private static Map<String, Object> observeObject(
            final CubismModel model, final ParameterBindingTarget target, final List<Parameter> params) {
        final List<Parameter> blendParams = params.stream()
                .filter(p -> p.type() == ParameterType.BLEND_SHAPE)
                .toList();
        final Map<String, Integer> blendKeyCountsByGuid = new LinkedHashMap<>();
        if (!blendParams.isEmpty()) {
            try {
                final BlendShapeOperations.Snapshot shared = model.parameterBindings(
                                blendParams.get(0).id())
                        .blendShapes(target)
                        .snapshot();
                for (BlendShapeOperations.Key key : shared.keys()) {
                    blendKeyCountsByGuid.merge(key.parameterGuid(), 1, Integer::sum);
                }
            } catch (RuntimeException ignored) {
                // BlendShape snapshot may be unavailable on targets or mocks without morph support.
            }
        }
        final List<Map<String, Object>> rows = new ArrayList<>();
        for (Parameter param : params) {
            if (param.type() == ParameterType.BLEND_SHAPE) {
                final int nonzeroKeys = blendKeyCountsByGuid.getOrDefault(param.guid(), 0);
                if (nonzeroKeys == 0) {
                    continue;
                }
                final BlendShapeOperations blend =
                        model.parameterBindings(param.id()).blendShapes(target);
                final ParameterInterpolationDiagnostics diagnostics = readBlendShapeDiagnostics(blend);
                rows.add(toParameterRow(param, nonzeroKeys + 1, diagnostics));
                continue;
            }
            final Optional<ParameterBinding> binding = param.getParameterBindings().stream()
                    .filter(candidate -> candidate.target().equals(target))
                    .findFirst();
            if (binding.isEmpty()) continue;
            final ParameterInterpolationDiagnostics diagnostics = readOrdinaryDiagnostics(model, param.id(), target);
            rows.add(toParameterRow(param, binding.get().points().size(), diagnostics));
        }
        final LinkedHashMap<String, Object> objectRow = new LinkedHashMap<>();
        objectRow.put("kind", kindName(target.type()));
        objectRow.put("objectId", target.id());
        objectRow.put("parameters", List.copyOf(rows));
        return objectRow;
    }

    private static Map<String, Object> toParameterRow(
            final Parameter param, final int keyCount, final ParameterInterpolationDiagnostics diagnostics) {
        final ParameterInterpolation interpolation = diagnostics.settings();
        final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
        row.put("parameterId", param.id().value());
        row.put("parameterType", param.type().name());
        row.put("keyCount", keyCount);
        row.put("method", interpolation.method().name());
        row.put("insertPointCount", interpolation.insertPointCount());
        row.put("angleScale", interpolation.angleScale());
        row.put("enabled", diagnostics.enabled());
        row.put("illegal", diagnostics.illegal());
        row.put("containsIllegal", diagnostics.containsIllegal());
        row.put("extendedKeys", diagnostics.extendedKeys());
        return row;
    }

    private static ParameterInterpolationDiagnostics readOrdinaryDiagnostics(
            final CubismModel model, final ParameterId paramId, final ParameterBindingTarget target) {
        final var ops = model.parameterBindings(paramId);
        try {
            return ops.interpolationDiagnostics(target);
        } catch (UnsupportedOperationException fallback) {
            final ParameterInterpolation settings = ops.interpolation(target);
            final boolean enabled =
                    settings.method() != ParameterInterpolation.Method.LINEAR && settings.insertPointCount() > 0;
            return new ParameterInterpolationDiagnostics(settings, enabled, false, false, List.of());
        }
    }

    private static ParameterInterpolationDiagnostics readBlendShapeDiagnostics(final BlendShapeOperations blend) {
        try {
            return blend.interpolationDiagnostics();
        } catch (UnsupportedOperationException fallback) {
            final ParameterInterpolation settings = blend.interpolation();
            final boolean enabled =
                    settings.method() != ParameterInterpolation.Method.LINEAR && settings.insertPointCount() > 0;
            return new ParameterInterpolationDiagnostics(settings, enabled, false, false, List.of());
        }
    }

    private record AxisMutation(ParameterId parameterId, boolean remove, ParameterInterpolation settings) {}

    private record ParsedOperation(ParameterBindingTarget target, boolean batchMode, List<AxisMutation> axes) {}

    private static ParsedOperation parseOperation(final Map<?, ?> raw) {
        final ParameterBindingTarget target = targetOf(raw);
        final boolean hasAxes = raw.containsKey("axes");
        final boolean hasSingle =
                raw.containsKey("parameterId") || raw.containsKey("method") || raw.containsKey("remove");
        if (hasAxes && hasSingle) {
            throw new IllegalArgumentException("Specify either (parameterId + method/remove) or axes, not both");
        }
        if (hasAxes) {
            if (!(raw.get("axes") instanceof List<?> rawAxes)
                    || rawAxes.isEmpty()
                    || rawAxes.size() > MAX_AXES_PER_OPERATION) {
                throw new IllegalArgumentException("axes must contain 1.." + MAX_AXES_PER_OPERATION + " entries");
            }
            final List<AxisMutation> axes = new ArrayList<>(rawAxes.size());
            final Set<ParameterId> seen = new HashSet<>();
            for (Object entry : rawAxes) {
                if (!(entry instanceof Map<?, ?> axisMap)) {
                    throw new IllegalArgumentException("Each axis entry must be an object");
                }
                final AxisMutation mutation = parseAxisMutation(axisMap);
                if (!seen.add(mutation.parameterId())) {
                    throw new IllegalArgumentException("Duplicate parameterId in axes: "
                            + mutation.parameterId().value());
                }
                axes.add(mutation);
            }
            return new ParsedOperation(target, true, List.copyOf(axes));
        }
        if (!raw.containsKey("parameterId")) {
            throw new IllegalArgumentException("Specify either (parameterId + method/remove) or axes");
        }
        return new ParsedOperation(target, false, List.of(parseAxisMutation(raw)));
    }

    private static AxisMutation parseAxisMutation(final Map<?, ?> map) {
        final ParameterId paramId = new ParameterId(McpDomainSupport.text(map.get("parameterId"), ID_LIMIT));
        final boolean remove = Boolean.TRUE.equals(map.get("remove"));
        if (remove) {
            if (map.containsKey("method") || map.containsKey("insertPointCount") || map.containsKey("angleScale")) {
                throw new IllegalArgumentException(
                        "remove=true must not be combined with method, insertPointCount, or angleScale");
            }
            return new AxisMutation(paramId, true, null);
        }
        if (!map.containsKey("method")) {
            throw new IllegalArgumentException(
                    "Specify either method or remove=true for parameterId: " + paramId.value());
        }
        return new AxisMutation(paramId, false, parseInterpolation(map));
    }

    private static ParameterInterpolation parseInterpolation(final Map<?, ?> map) {
        final String methodName = McpDomainSupport.text(map.get("method"), ID_LIMIT);
        final ParameterInterpolation.Method method;
        try {
            method = ParameterInterpolation.Method.valueOf(methodName);
        } catch (IllegalArgumentException unknown) {
            throw new IllegalArgumentException("Unsupported interpolation method: " + methodName, unknown);
        }
        final int insertPointCount;
        if (map.containsKey("insertPointCount") && map.get("insertPointCount") != null) {
            insertPointCount = parseInsertPointCount(map.get("insertPointCount"));
        } else {
            insertPointCount = method == ParameterInterpolation.Method.LINEAR ? 0 : 1;
        }
        final float angleScale;
        if (map.containsKey("angleScale") && map.get("angleScale") != null) {
            angleScale = parseAngleScale(map.get("angleScale"));
        } else {
            angleScale = DEFAULT_ANGLE_SCALE;
        }
        return new ParameterInterpolation(method, insertPointCount, angleScale);
    }

    private static int parseInsertPointCount(final Object raw) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("insertPointCount must be an integer");
        }
        final double d = number.doubleValue();
        if (!Double.isFinite(d) || Math.rint(d) != d) {
            throw new IllegalArgumentException("insertPointCount must be an integer");
        }
        final int count = number.intValue();
        if (count < 0 || count > MAX_INSERT_POINTS) {
            throw new IllegalArgumentException("insertPointCount must be in 0.." + MAX_INSERT_POINTS);
        }
        return count;
    }

    private static float parseAngleScale(final Object raw) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("angleScale must be a finite positive number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value) || value <= 0.0F) {
            throw new IllegalArgumentException("angleScale must be a finite positive number");
        }
        return value;
    }

    private static List<ParameterBindingTarget> resolveReadTargets(final Map<String, Object> args) {
        if (args.get("targets") instanceof List<?> rawList) {
            if (rawList.isEmpty() || rawList.size() > MAX_READ_TARGETS) {
                throw new IllegalArgumentException("targets must contain 1.." + MAX_READ_TARGETS + " entries");
            }
            final List<ParameterBindingTarget> result = new ArrayList<>(rawList.size());
            for (Object item : rawList) {
                if (!(item instanceof Map<?, ?> map)) throw new IllegalArgumentException("target must be an object");
                result.add(targetOf(map));
            }
            return result;
        }
        if (args.containsKey("kind") && args.containsKey("objectId")) {
            return List.of(targetOf(args));
        }
        throw new IllegalArgumentException("Specify either (kind + objectId) or targets");
    }

    private static Optional<Set<String>> resolveParameterFilter(final Map<String, Object> args) {
        if (!args.containsKey("parameterIds") || args.get("parameterIds") == null) {
            return Optional.empty();
        }
        if (!(args.get("parameterIds") instanceof List<?> raw) || raw.isEmpty() || raw.size() > MAX_FILTER_PARAMETERS) {
            throw new IllegalArgumentException("parameterIds must contain 1.." + MAX_FILTER_PARAMETERS + " entries");
        }
        final Set<String> ids = new LinkedHashSet<>(raw.size());
        for (Object item : raw) {
            ids.add(McpDomainSupport.text(item, ID_LIMIT));
        }
        return Optional.of(Set.copyOf(ids));
    }

    private McpStoredAuthoringDomain.Context scope(final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new Stale();
        }
        return current;
    }

    private static ParameterBindingTarget targetOf(final Map<?, ?> map) {
        final String id = McpDomainSupport.text(map.get("objectId"), ID_LIMIT);
        return switch (McpDomainSupport.text(map.get("kind"), ID_LIMIT)) {
            case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId(id));
            case ART_PATH -> ParameterBindingTarget.artPath(new ArtPathId(id));
            case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            default -> throw new IllegalArgumentException("Unsupported kind: " + map.get("kind"));
        };
    }

    private static String kindName(final ParameterBindingTargetType type) {
        return switch (type) {
            case ART_MESH -> ART_MESH;
            case ART_PATH -> ART_PATH;
            case WARP_DEFORMER -> WARP_DEFORMER;
            case ROTATION_DEFORMER -> ROTATION_DEFORMER;
            default -> type.name().toLowerCase(Locale.ROOT);
        };
    }

    private static Map<String, Object> failureEnvelope(final RuntimeException failure) {
        final String code = failure instanceof Stale
                ? "STALE_STATE"
                : failure instanceof NoSuchElementException
                        ? "NOT_FOUND"
                        : failure instanceof UnsupportedOperationException
                                ? "UNAVAILABLE"
                                : failure instanceof IllegalArgumentException
                                        ? "INVALID_ARGUMENT"
                                        : failure instanceof SecurityException
                                                        || failure
                                                                instanceof
                                                                dev.turboism.sdk.permission.CubismPermissionException
                                                ? "PERMISSION_DENIED"
                                                : "PREFLIGHT_FAILED";
        final String message = failure.getMessage() == null ? code : failure.getMessage();
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }

    private static final class Stale extends IllegalStateException {}
}
