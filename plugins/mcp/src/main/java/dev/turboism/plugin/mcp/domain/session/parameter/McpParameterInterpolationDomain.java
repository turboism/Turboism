package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringBatchSupport;
import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.ParameterInterpolationDiagnostics;
import dev.turboism.sdk.cubism.model.ParameterType;
import java.util.*;
import java.util.function.Supplier;

/** Batched extended parameter interpolation observation and authoring in one Undo transaction. */
public final class McpParameterInterpolationDomain {
    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.authoring.interpolation.read";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = McpDomainConstants.PARAMETER_INTERPOLATION_APPLY_TOOL;

    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_FILTER_PARAMETERS = 128;
    private static final int MAX_APPLY_OPERATIONS = 128;
    private static final int MAX_AXES_PER_OPERATION = 32;
    private static final int MAX_INSERT_POINTS = 64;
    private static final int ID_LIMIT = 4096;
    private static final float DEFAULT_ANGLE_SCALE = 1.0F;
    private static final String LABEL = "MCP author parameter interpolation";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpParameterInterpolationDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     */
    public McpParameterInterpolationDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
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
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.art-mesh.parameter-interpolation.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "parameter_interpolation_operations",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batch writes or removes single-axis and multi-axis extended interpolation settings (LINEAR, ELLIPSE, SNS_CURVE) on ordinary and BlendShape parameters across ArtMeshes, ArtPaths, WarpDeformers, and RotationDeformers in one Undo transaction or joined outer transaction."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = McpAuthoringBatchSupport.requireAuthoringScope(context, args);
            final List<ParameterBindingTarget> targets = McpDomainSupport.resolveReadTargets(args, MAX_READ_TARGETS);
            final Optional<Set<String>> parameterFilter = resolveParameterFilter(args);
            final List<Map<String, Object>> objects;
            try (CubismModel.ReadScope ignored = openReadScope(current.model())) {
                final List<Parameter> matchingParams = current.model().parameters().all().stream()
                        .filter(p -> parameterFilter.isEmpty()
                                || parameterFilter.get().contains(p.id().value()))
                        .toList();
                objects = new ArrayList<>(targets.size());
                for (ParameterBindingTarget target : targets) {
                    objects.add(observeObject(current.model(), target, matchingParams));
                }
            }
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("state", current.binding());
            McpDomainSupport.addReadTargets(result, args, objects);
            return envelope(result);
        } catch (RuntimeException failure) {
            return McpDomainSupport.preflightFailureEnvelope(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            McpAuthoringBatchSupport.requireAuthoringScope(context, args);
            final List<Map<String, Object>> rawOps =
                    McpDomainSupport.requireBatchOperations(args, MAX_APPLY_OPERATIONS);
            final List<ParsedOperation> ops = rawOps.stream()
                    .map(McpParameterInterpolationDomain::parseOperation)
                    .toList();
            return McpAuthoringBatchSupport.executeBatchAuthoringTransaction(
                    cubism,
                    context,
                    args,
                    LABEL,
                    "Parameter interpolation transaction did not commit",
                    ops,
                    McpParameterInterpolationDomain::applyOne);
        } catch (RuntimeException failure) {
            return McpDomainSupport.preflightFailureEnvelope(failure);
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
                final BlendShapeOperations.Metadata shared = model.parameterBindings(
                                blendParams.get(0).id())
                        .blendShapes(target)
                        .metadata();
                for (BlendShapeOperations.KeyMetadata key : shared.keys()) {
                    blendKeyCountsByGuid.merge(key.parameterGuid(), 1, Integer::sum);
                }
            } catch (RuntimeException ignored) {
                // BlendShape metadata may be unavailable on targets or mocks without morph support.
            }
        }
        final Map<ParameterId, ParameterBinding> ordinaryBindingsByParamId = new LinkedHashMap<>();
        final boolean hasOrdinaryParams = params.stream().anyMatch(p -> p.type() != ParameterType.BLEND_SHAPE);
        if (hasOrdinaryParams) {
            for (ParameterBinding binding : McpParameterSupport.targetBindings(model, target)) {
                ordinaryBindingsByParamId.putIfAbsent(binding.parameterId(), binding);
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
            final ParameterBinding binding = ordinaryBindingsByParamId.get(param.id());
            if (binding == null) continue;
            final ParameterInterpolationDiagnostics diagnostics = readOrdinaryDiagnostics(model, param.id(), target);
            rows.add(toParameterRow(param, binding.points().size(), diagnostics));
        }
        final LinkedHashMap<String, Object> objectRow = new LinkedHashMap<>();
        objectRow.put("kind", McpDomainSupport.kindName(target.type()));
        objectRow.put("objectId", target.id());
        objectRow.put("parameters", List.copyOf(rows));
        return objectRow;
    }

    private static CubismModel.ReadScope openReadScope(final CubismModel model) {
        try {
            final CubismModel.ReadScope scope = model.openReadScope();
            return scope != null ? scope : CubismModel.ReadScope.NOOP;
        } catch (UnsupportedOperationException unavailable) {
            return CubismModel.ReadScope.NOOP;
        }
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
        final ParameterBindingTarget target = McpDomainSupport.targetOf(raw);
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
}
