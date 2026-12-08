package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;
import java.util.function.Supplier;

/** Batched BlendShape observation and authoring (geometry, transforms, opacity, weight limits) in one Undo transaction. */
final class McpBlendShapeDomain {
    static final String READ = "turboism.authoring.blend_shapes.read";
    static final String APPLY = "turboism.authoring.blend_shapes.apply";
    static final int MAX_PARAMETERS = 512;

    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_APPLY_OPERATIONS = 128;
    private static final int ID_LIMIT = 4096;
    private static final float ZERO = 0.0F;
    private static final float KEY_EPSILON = 1e-4F;
    private static final float MAX_OPACITY = 1.0F;
    private static final String ART_MESH = "art_mesh";
    private static final String WARP_DEFORMER = "warp_deformer";
    private static final String ROTATION_DEFORMER = "rotation_deformer";
    private static final String LABEL = "MCP author blend shapes";
    private static final String MODE_DELTA = "DELTA";
    private static final String MODE_TARGET = "TARGET";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpBlendShapeDomain(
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
                        McpBlendShapeSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "blend_shape_read",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads bound BlendShape targets, opacities, and base geometry."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpBlendShapeSchemas.applyDefinition(),
                        McpOperationEffect.TRANSACTION_CONTROL,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_operations",
                                                McpOperationEffect.TRANSACTION_CONTROL,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batch binds and writes BlendShape geometry, transforms, opacity, and weight limits in one Undo transaction."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            final boolean includeUnbound = Boolean.TRUE.equals(args.get("includeUnbound"));
            final boolean includeGeometry = !Boolean.FALSE.equals(args.get("includeGeometry"));
            final List<ParameterBindingTarget> targets = resolveReadTargets(args);
            final List<Parameter> blendParams = current.model().parameters().all().stream()
                    .filter(p -> p.type() == ParameterType.BLEND_SHAPE)
                    .toList();
            final List<Map<String, Object>> objects = new ArrayList<>(targets.size());
            for (ParameterBindingTarget target : targets) {
                objects.add(observeObject(current.model(), target, blendParams, includeUnbound, includeGeometry));
            }
            final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("state", current.binding());
            if (objects.size() == 1 && !args.containsKey("targets")) {
                final Map<String, Object> single = objects.get(0);
                result.put("base", single.get("base"));
                result.put("parameters", single.get("parameters"));
            }
            result.put("objects", List.copyOf(objects));
            return envelope(result);
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final var current = scope(args);
            if (!(args.get("operations") instanceof List<?> rawOps)
                    || rawOps.isEmpty()
                    || rawOps.size() > MAX_APPLY_OPERATIONS) {
                throw new IllegalArgumentException("operations must contain 1.." + MAX_APPLY_OPERATIONS + " items");
            }
            final List<Map<String, Object>> ops = new ArrayList<>(rawOps.size());
            for (Object item : rawOps) {
                if (!(item instanceof Map<?, ?> raw)) {
                    throw new IllegalArgumentException("Each operation must be an object");
                }
                @SuppressWarnings("unchecked")
                final Map<String, Object> op = (Map<String, Object>) raw;
                ops.add(op);
            }
            final Map<String, List<Float>> plannedKeysByPair = collectPlannedKeys(ops);
            final int[] appliedCount = new int[1];
            final int[] currentIndex = new int[] {-1};
            final RuntimeException[] innerFailure = new RuntimeException[1];
            final var tx = cubism.authoringTransactions().execute(AuthoringTransactionOptions.of(LABEL), () -> {
                try {
                    final CubismModel model = scope(args).model();
                    for (int idx = 0; idx < ops.size(); idx++) {
                        currentIndex[0] = idx;
                        applyOne(model, ops.get(idx), plannedKeysByPair);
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
                        "BlendShape transaction did not commit (" + tx.outcome().name() + "): " + detail);
            }
            return envelope(result);
        } catch (RuntimeException failure) {
            return failureEnvelope(failure);
        }
    }

    private static Map<String, List<Float>> collectPlannedKeys(final List<Map<String, Object>> ops) {
        final Map<String, List<Float>> map = new LinkedHashMap<>();
        for (Map<String, Object> op : ops) {
            final ParameterBindingTarget target = targetOf(op);
            final String paramId = McpDomainSupport.text(op.get("parameterId"), ID_LIMIT);
            final String pairKey = pairKey(target, paramId);
            final List<Float> keys = map.computeIfAbsent(pairKey, ignored -> new ArrayList<>());
            if (op.containsKey("keys")) {
                for (float k : McpBlendShapeValues.keys(op.get("keys"))) {
                    if (Math.abs(k - ZERO) > KEY_EPSILON
                            && keys.stream().noneMatch(e -> Math.abs(e - k) <= KEY_EPSILON)) {
                        keys.add(k);
                    }
                }
            }
            if (op.containsKey("key")) {
                final float k = McpBlendShapeValues.number(op.get("key"));
                if (Math.abs(k - ZERO) > KEY_EPSILON && keys.stream().noneMatch(e -> Math.abs(e - k) <= KEY_EPSILON)) {
                    keys.add(k);
                }
            }
        }
        return map;
    }

    private static String pairKey(final ParameterBindingTarget target, final String paramId) {
        return target.type().name() + ":" + target.id() + ":" + paramId;
    }

    private static void applyOne(
            final CubismModel model, final Map<String, Object> op, final Map<String, List<Float>> plannedKeysByPair) {
        final ParameterBindingTarget target = targetOf(op);
        final ParameterId paramId = new ParameterId(McpDomainSupport.text(op.get("parameterId"), ID_LIMIT));
        final Parameter parameter = model.parameters().find(paramId);
        if (parameter.type() != ParameterType.BLEND_SHAPE) {
            throw new IllegalArgumentException("Parameter is not a BLEND_SHAPE parameter: " + paramId.value());
        }
        final BlendShapeOperations blend = model.parameterBindings(paramId).blendShapes(target);
        Snapshot snapshot = blend.snapshot();
        final String paramGuid = parameter.guid();

        final boolean hasExplicitKeys = op.containsKey("keys");
        final boolean hasKey = op.containsKey("key");
        final float targetKey = hasKey ? McpBlendShapeValues.number(op.get("key")) : ZERO;
        final List<Float> existingKeys = snapshot.keys().stream()
                .filter(k -> k.parameterGuid().equals(paramGuid))
                .map(Key::value)
                .toList();

        if (hasExplicitKeys) {
            final List<Float> requestedKeys = McpBlendShapeValues.keys(op.get("keys"));
            final List<Float> missing = requestedKeys.stream()
                    .filter(k -> Math.abs(k - ZERO) > KEY_EPSILON)
                    .filter(k -> existingKeys.stream().noneMatch(e -> Math.abs(e - k) <= KEY_EPSILON))
                    .toList();
            if (!missing.isEmpty()) {
                final List<Float> toBind = new ArrayList<>(missing.size() + 1);
                toBind.add(ZERO);
                toBind.addAll(missing);
                blend.bind(toBind);
                snapshot = blend.snapshot();
            }
        } else if (hasKey && Math.abs(targetKey - ZERO) > KEY_EPSILON) {
            final boolean alreadyHasKey = existingKeys.stream().anyMatch(v -> Math.abs(v - targetKey) <= KEY_EPSILON);
            if (!alreadyHasKey) {
                final List<Float> batchKeys =
                        plannedKeysByPair.getOrDefault(pairKey(target, paramId.value()), List.of(targetKey));
                final List<Float> missing = batchKeys.stream()
                        .filter(k -> existingKeys.stream().noneMatch(e -> Math.abs(e - k) <= KEY_EPSILON))
                        .toList();
                final List<Float> toBind = new ArrayList<>(missing.size() + 1);
                toBind.add(ZERO);
                toBind.addAll(missing.isEmpty() ? List.of(targetKey) : missing);
                blend.bind(toBind);
                snapshot = blend.snapshot();
            }
        }

        if (hasKey && Math.abs(targetKey - ZERO) > KEY_EPSILON) {
            final Optional<Geometry> nextGeometry = resolveGeometry(op, snapshot, paramGuid, targetKey);
            if (nextGeometry.isPresent()) {
                blend.write(targetKey, nextGeometry.get());
            }
            if (op.containsKey("opacity")) {
                final float opacity = McpBlendShapeValues.number(op.get("opacity"));
                if (opacity < ZERO || opacity > MAX_OPACITY) {
                    throw new IllegalArgumentException("opacity must be within [0, 1]");
                }
                blend.writeOpacity(targetKey, opacity);
            }
        }
        if (op.containsKey("weightLimits")) {
            blend.setWeightLimits(McpBlendShapeValues.limits(op.get("weightLimits")));
        }
    }

    private static Optional<Geometry> resolveGeometry(
            final Map<String, Object> op, final Snapshot snapshot, final String paramGuid, final float targetKey) {
        final Geometry baseGeom = snapshot.base().geometry();
        if (op.containsKey("geometry")) {
            final String mode =
                    op.containsKey("valueMode") ? McpDomainSupport.text(op.get("valueMode"), 16) : MODE_DELTA;
            if (!MODE_DELTA.equals(mode) && !MODE_TARGET.equals(mode)) {
                throw new IllegalArgumentException("valueMode must be DELTA or TARGET");
            }
            return Optional.of(McpBlendShapeValues.geometry(op.get("geometry"), baseGeom, MODE_DELTA.equals(mode)));
        }
        final boolean hasTransform = op.get("transform") instanceof Map<?, ?>;
        final boolean hasPartial = op.containsKey("pointOverrides") || op.containsKey("pointDeltas");
        if (!hasTransform && !hasPartial) {
            return Optional.empty();
        }
        if (baseGeom.rotation() != null) {
            throw new IllegalArgumentException("transform/pointDeltas require art_mesh or warp_deformer target");
        }
        List<Point2> working = baseGeom.positions();
        if (hasTransform) {
            @SuppressWarnings("unchecked")
            final Map<String, Object> transform = (Map<String, Object>) op.get("transform");
            working = McpGeometryTransforms.apply(working, transform);
        }
        if (hasPartial) {
            working = McpKeyformWritePlan.applyPartialPoints(working, op.get("pointOverrides"), op.get("pointDeltas"));
        }
        return Optional.of(new Geometry(working, null));
    }

    private static Map<String, Object> observeObject(
            final CubismModel model,
            final ParameterBindingTarget target,
            final List<Parameter> blendParams,
            final boolean includeUnbound,
            final boolean includeGeometry) {
        if (blendParams.isEmpty()) {
            return Map.of("kind", kindName(target.type()), "objectId", target.id(), "parameters", List.of());
        }
        // Snapshot the first BlendShape parameter once to obtain base geometry, all bound keys, and opacities.
        final BlendShapeOperations firstOps =
                model.parameterBindings(blendParams.get(0).id()).blendShapes(target);
        final Snapshot shared = firstOps.snapshot();
        final Map<String, Float> opacities = safeOpacities(firstOps);
        final Map<String, List<Key>> keysByParamGuid = new LinkedHashMap<>();
        for (Key key : shared.keys()) {
            keysByParamGuid
                    .computeIfAbsent(key.parameterGuid(), ignored -> new ArrayList<>())
                    .add(key);
        }

        final LinkedHashMap<String, Object> baseMap = new LinkedHashMap<>();
        baseMap.put("formGuid", shared.base().formGuid());
        baseMap.put("opacity", opacities.getOrDefault(shared.base().formGuid(), MAX_OPACITY));
        if (includeGeometry) {
            baseMap.put("geometry", McpBlendShapeValues.form(shared.base()).get("geometry"));
        }

        final List<Map<String, Object>> rows = new ArrayList<>();
        for (Parameter param : blendParams) {
            final List<Key> boundKeys = keysByParamGuid.getOrDefault(param.guid(), List.of());
            if (!includeUnbound && boundKeys.isEmpty()) {
                continue;
            }
            final List<WeightLimit> limits = boundKeys.isEmpty()
                    ? List.of()
                    : model.parameterBindings(param.id())
                            .blendShapes(target)
                            .snapshot()
                            .weightLimits();
            final List<Map<String, Object>> keyRows = new ArrayList<>(boundKeys.size());
            for (Key k : boundKeys) {
                final LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
                entry.put("key", k.value());
                entry.put("formGuid", k.form().formGuid());
                entry.put("opacity", opacities.getOrDefault(k.form().formGuid(), MAX_OPACITY));
                if (includeGeometry) {
                    entry.put("geometry", McpBlendShapeValues.form(k.form()).get("geometry"));
                }
                keyRows.add(entry);
            }
            final LinkedHashMap<String, Object> row = new LinkedHashMap<>();
            row.put("parameterId", param.id().value());
            row.put("parameterGuid", param.guid());
            row.put("minimum", param.getMinimumValue());
            row.put("maximum", param.getMaximumValue());
            row.put("defaultValue", param.getDefaultValue());
            row.put("value", param.getValue());
            row.put("keys", List.copyOf(keyRows));
            row.put("weightLimits", McpBlendShapeValues.limits(limits));
            rows.add(row);
        }
        final LinkedHashMap<String, Object> objectRow = new LinkedHashMap<>();
        objectRow.put("kind", kindName(target.type()));
        objectRow.put("objectId", target.id());
        objectRow.put("sourceGuid", shared.sourceGuid());
        objectRow.put("base", baseMap);
        objectRow.put("parameters", List.copyOf(rows));
        return objectRow;
    }

    private static Map<String, Float> safeOpacities(final BlendShapeOperations ops) {
        try {
            return ops.formOpacities();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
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
            case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId(id));
            case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId(id));
            default -> throw new IllegalArgumentException("Unsupported kind: " + map.get("kind"));
        };
    }

    private static String kindName(final ParameterBindingTargetType type) {
        return switch (type) {
            case ART_MESH -> ART_MESH;
            case WARP_DEFORMER -> WARP_DEFORMER;
            case ROTATION_DEFORMER -> ROTATION_DEFORMER;
            default -> type.name().toLowerCase(Locale.ROOT);
        };
    }

    void dropSession(final String session) {
        // Stateless batch domain holds no per-session buffers.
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
