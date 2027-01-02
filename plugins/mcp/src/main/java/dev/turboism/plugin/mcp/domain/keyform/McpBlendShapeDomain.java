package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.support.McpWriteResults.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringBatchSupport;
import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryTransforms;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.*;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.model.BlendShapeOperations.*;
import java.util.*;
import java.util.function.Supplier;

/** Batched BlendShape observation and authoring (geometry, transforms, opacity, weight limits) in one Undo transaction. */
public final class McpBlendShapeDomain {
    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.authoring.blend_shapes.read";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = McpDomainConstants.BLEND_SHAPE_APPLY_TOOL;

    /** Constant or field for max parameters. */
    public static final int MAX_PARAMETERS = 512;

    private static final int MAX_READ_TARGETS = 32;
    private static final int MAX_APPLY_OPERATIONS = 128;
    private static final int ID_LIMIT = 4096;
    private static final float ZERO = 0.0F;
    private static final float KEY_EPSILON = 1e-4F;
    private static final float MAX_OPACITY = 1.0F;
    private static final String LABEL = "MCP author blend shapes";
    private static final String MODE_DELTA = "DELTA";
    private static final String MODE_TARGET = "TARGET";
    private static final String ACTION_UPSERT = "upsert";
    private static final String ACTION_DELETE_KEY = "delete_key";
    private static final String ACTION_UNBIND = "unbind";
    private static final String ACTION_MOVE_KEY = "move_key";
    private static final String ACTION_BAKE_EXTENDED_INTERPOLATION = "bake_extended_interpolation";
    private static final String ACTION_CAPTURE_EDIT_BASE_PARAMETERS = "capture_edit_base_parameters";
    private static final String ACTION_CLEAR_EDIT_BASE_PARAMETERS = "clear_edit_base_parameters";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpBlendShapeDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param context the context
     */
    public McpBlendShapeDomain(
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
        final List<String> versions53 =
                ReviewedVersions.since("5.3.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpBlendShapeSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads bound BlendShape targets (ArtMesh, ArtPath, WarpDeformer, RotationDeformer, Glue, Part drawOrder), attributes, edit-base parameter snapshots, and base geometry."),
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_part_extended_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions53,
                                                "Reads Part BlendShape opacity, multiplyColor, and screenColor on Cubism Editor 5.3.00+."),
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_alias_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions53,
                                                "Reads Alias BlendShape targets and attributes on Cubism Editor 5.3.00+."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        McpBlendShapeSchemas.applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_operations",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Batch binds and writes BlendShape geometry, transforms, opacity, drawOrder, Glue intensity, colors, edit-base parameter snapshots, and weight limits in one Undo transaction or joined outer transaction."),
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_part_extended_operations",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions53,
                                                "Writes Part BlendShape opacity, multiplyColor, and screenColor on Cubism Editor 5.3.00+."),
                                        McpVersionSupport.OperationSupport.available(
                                                "blend_shape_alias_operations",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions53,
                                                "Binds and writes Alias BlendShape targets and attributes on Cubism Editor 5.3.00+."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final var current = McpAuthoringBatchSupport.requireAuthoringScope(context, args);
            final boolean includeUnbound = Boolean.TRUE.equals(args.get("includeUnbound"));
            final boolean includeGeometry = !Boolean.FALSE.equals(args.get("includeGeometry"));
            final List<ParameterBindingTarget> targets = McpDomainSupport.resolveReadTargets(args, MAX_READ_TARGETS);
            final List<Map<String, Object>> objects;
            try (CubismModel.ReadScope ignored = openReadScope(current.model())) {
                final List<Parameter> blendParams = current.model().parameters().all().stream()
                        .filter(p -> p.type() == ParameterType.BLEND_SHAPE)
                        .toList();
                objects = new ArrayList<>(targets.size());
                for (ParameterBindingTarget target : targets) {
                    objects.add(observeObject(current.model(), target, blendParams, includeUnbound, includeGeometry));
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
            final List<Map<String, Object>> ops = McpDomainSupport.requireBatchOperations(args, MAX_APPLY_OPERATIONS);
            final Map<String, List<Float>> plannedKeysByPair = collectPlannedKeys(ops);
            return McpAuthoringBatchSupport.executeBatchAuthoringTransaction(
                    cubism,
                    context,
                    args,
                    LABEL,
                    "BlendShape transaction did not commit",
                    ops,
                    (model, op) -> applyOne(model, op, plannedKeysByPair));
        } catch (RuntimeException failure) {
            return McpDomainSupport.preflightFailureEnvelope(failure);
        }
    }

    private static Map<String, List<Float>> collectPlannedKeys(final List<Map<String, Object>> ops) {
        final Map<String, List<Float>> map = new LinkedHashMap<>();
        for (Map<String, Object> op : ops) {
            if (!ACTION_UPSERT.equals(actionOf(op))) {
                continue;
            }
            final ParameterBindingTarget target = McpDomainSupport.targetOf(op);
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

    private static String actionOf(final Map<String, Object> op) {
        if (!op.containsKey("action")) {
            return ACTION_UPSERT;
        }
        final String action = McpDomainSupport.text(op.get("action"), 32);
        return switch (action) {
            case ACTION_UPSERT,
                    ACTION_DELETE_KEY,
                    ACTION_UNBIND,
                    ACTION_MOVE_KEY,
                    ACTION_BAKE_EXTENDED_INTERPOLATION,
                    ACTION_CAPTURE_EDIT_BASE_PARAMETERS,
                    ACTION_CLEAR_EDIT_BASE_PARAMETERS -> action;
            default -> throw new IllegalArgumentException("Unsupported BlendShape action: " + action);
        };
    }

    private static String pairKey(final ParameterBindingTarget target, final String paramId) {
        return target.type().name() + ":" + target.id() + ":" + paramId;
    }

    private static void applyOne(
            final CubismModel model, final Map<String, Object> op, final Map<String, List<Float>> plannedKeysByPair) {
        final ParameterBindingTarget target = McpDomainSupport.targetOf(op);
        final ParameterId paramId = new ParameterId(McpDomainSupport.text(op.get("parameterId"), ID_LIMIT));
        final Parameter parameter = model.parameters().find(paramId);
        if (parameter.type() != ParameterType.BLEND_SHAPE) {
            throw new IllegalArgumentException("Parameter is not a BLEND_SHAPE parameter: " + paramId.value());
        }
        final BlendShapeOperations blend = model.parameterBindings(paramId).blendShapes(target);
        final String action = actionOf(op);
        if (ACTION_DELETE_KEY.equals(action)) {
            if (!op.containsKey("key")) {
                throw new IllegalArgumentException("delete_key requires key");
            }
            blend.deleteKey(McpBlendShapeValues.number(op.get("key")));
            return;
        }
        if (ACTION_UNBIND.equals(action)) {
            blend.unbind();
            return;
        }
        if (ACTION_MOVE_KEY.equals(action)) {
            if (!op.containsKey("fromKey") || !op.containsKey("toKey")) {
                throw new IllegalArgumentException("move_key requires fromKey and toKey");
            }
            blend.moveKey(McpBlendShapeValues.number(op.get("fromKey")), McpBlendShapeValues.number(op.get("toKey")));
            return;
        }
        if (ACTION_BAKE_EXTENDED_INTERPOLATION.equals(action)) {
            blend.bakeExtendedInterpolation();
            return;
        }
        if (ACTION_CAPTURE_EDIT_BASE_PARAMETERS.equals(action)) {
            if (!op.containsKey("key")) {
                throw new IllegalArgumentException("capture_edit_base_parameters requires key");
            }
            blend.captureEditBaseParameters(McpBlendShapeValues.number(op.get("key")));
            return;
        }
        if (ACTION_CLEAR_EDIT_BASE_PARAMETERS.equals(action)) {
            if (!op.containsKey("key")) {
                throw new IllegalArgumentException("clear_edit_base_parameters requires key");
            }
            blend.clearEditBaseParameters(McpBlendShapeValues.number(op.get("key")));
            return;
        }

        final Metadata metadata = blend.metadata();
        final String paramGuid = parameter.guid();

        final boolean hasExplicitKeys = op.containsKey("keys");
        final boolean hasKey = op.containsKey("key");
        final float targetKey = hasKey ? McpBlendShapeValues.number(op.get("key")) : ZERO;
        final List<Float> existingKeys = metadata.keys().stream()
                .filter(k -> k.parameterGuid().equals(paramGuid))
                .map(KeyMetadata::value)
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
            }
        }

        if (hasKey && Math.abs(targetKey - ZERO) > KEY_EPSILON) {
            if (hasGeometryMutation(op)) {
                final Snapshot snapshot = blend.snapshot();
                final Optional<Geometry> nextGeometry = resolveGeometry(op, snapshot, paramGuid, targetKey);
                if (nextGeometry.isPresent()) {
                    blend.write(targetKey, nextGeometry.get());
                }
            }
            if (op.containsKey("opacity")) {
                final float opacity = McpBlendShapeValues.number(op.get("opacity"));
                if (opacity < ZERO || opacity > MAX_OPACITY) {
                    throw new IllegalArgumentException("opacity must be within [0, 1]");
                }
                blend.writeOpacity(targetKey, opacity);
            }
            if (op.containsKey("drawOrder")) {
                blend.writeDrawOrder(targetKey, McpBlendShapeValues.drawOrder(op.get("drawOrder")));
            }
            if (op.containsKey("intensity")) {
                final float intensity = McpBlendShapeValues.number(op.get("intensity"));
                if (intensity < ZERO || intensity > MAX_OPACITY) {
                    throw new IllegalArgumentException("intensity must be within [0, 1]");
                }
                blend.writeGlueIntensity(targetKey, intensity);
            }
            if (op.containsKey("multiplyColor")) {
                blend.writeMultiplyColor(targetKey, McpBlendShapeValues.color(op.get("multiplyColor")));
            }
            if (op.containsKey("screenColor")) {
                blend.writeScreenColor(targetKey, McpBlendShapeValues.color(op.get("screenColor")));
            }
            if (op.containsKey("editBaseParameters")) {
                blend.writeEditBaseParameters(
                        targetKey, McpBlendShapeValues.editBaseParameters(op.get("editBaseParameters")));
            }
        }
        if (op.containsKey("weightLimits")) {
            blend.setWeightLimits(McpBlendShapeValues.limits(op.get("weightLimits")));
        }
    }

    private static boolean hasGeometryMutation(final Map<String, Object> op) {
        return op.containsKey("geometry")
                || op.get("transform") instanceof Map<?, ?>
                || op.containsKey("pointOverrides")
                || op.containsKey("pointDeltas");
    }

    private static boolean isAttributeOnlyTarget(final ParameterBindingTarget target) {
        return switch (target.type()) {
            case GLUE, PART, ALIAS -> true;
            case ART_MESH, ART_PATH, WARP_DEFORMER, ROTATION_DEFORMER -> false;
        };
    }

    private static CubismModel.ReadScope openReadScope(final CubismModel model) {
        try {
            final CubismModel.ReadScope scope = model.openReadScope();
            return scope != null ? scope : CubismModel.ReadScope.NOOP;
        } catch (UnsupportedOperationException unavailable) {
            return CubismModel.ReadScope.NOOP;
        }
    }

    private static Optional<Geometry> resolveGeometry(
            final Map<String, Object> op, final Snapshot snapshot, final String paramGuid, final float targetKey) {
        final Geometry baseGeom = snapshot.base().geometry();
        final boolean hasGeometry = op.containsKey("geometry");
        final boolean hasTransform = op.get("transform") instanceof Map<?, ?>;
        final boolean hasPartial = op.containsKey("pointOverrides") || op.containsKey("pointDeltas");
        if (!hasGeometry && !hasTransform && !hasPartial) {
            return Optional.empty();
        }
        if (baseGeom.isAttributeOnly()) {
            throw new UnsupportedOperationException(
                    "Geometry, transform, and point edits are not supported on attribute-only BlendShape targets");
        }
        if (hasGeometry) {
            final String mode =
                    op.containsKey("valueMode") ? McpDomainSupport.text(op.get("valueMode"), 16) : MODE_DELTA;
            if (!MODE_DELTA.equals(mode) && !MODE_TARGET.equals(mode)) {
                throw new IllegalArgumentException("valueMode must be DELTA or TARGET");
            }
            return Optional.of(McpBlendShapeValues.geometry(op.get("geometry"), baseGeom, MODE_DELTA.equals(mode)));
        }
        if (baseGeom.rotation() != null) {
            throw new IllegalArgumentException(
                    "transform/pointDeltas require art_mesh, art_path, or warp_deformer target");
        }
        List<Point2> working = baseGeom.positions();
        if (hasTransform) {
            // Schema-validated MCP transform argument is always a Map<String, Object>.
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
            return Map.of(
                    "kind", McpDomainSupport.kindName(target.type()), "objectId", target.id(), "parameters", List.of());
        }
        // Read metadata or full snapshot from the first BlendShape parameter once to obtain base form, all bound keys,
        // and attributes.
        final BlendShapeOperations firstOps =
                model.parameterBindings(blendParams.get(0).id()).blendShapes(target);
        final String sourceGuid;
        final String baseGuid;
        final Form baseForm;
        final List<KeyMetadata> allKeys;
        final Map<String, Form> formsByGuid;
        if (includeGeometry) {
            final Snapshot shared = firstOps.snapshot();
            sourceGuid = shared.sourceGuid();
            baseGuid = shared.base().formGuid();
            baseForm = shared.base();
            final List<KeyMetadata> keyMeta = new ArrayList<>(shared.keys().size());
            final Map<String, Form> forms = new HashMap<>(shared.keys().size());
            for (Key key : shared.keys()) {
                keyMeta.add(new KeyMetadata(
                        key.parameterGuid(), key.value(), key.form().formGuid()));
                forms.putIfAbsent(key.form().formGuid(), key.form());
            }
            allKeys = keyMeta;
            formsByGuid = forms;
        } else {
            final Metadata meta = firstOps.metadata();
            sourceGuid = meta.sourceGuid();
            baseGuid = meta.baseFormGuid();
            baseForm = null;
            allKeys = meta.keys();
            formsByGuid = Map.of();
        }
        final Map<String, Float> opacities = safeOpacities(firstOps);
        final Map<String, Integer> drawOrders = safeDrawOrders(firstOps);
        final Map<String, Float> intensities = safeGlueIntensities(firstOps);
        final Map<String, Color> multiplyColors = safeMultiplyColors(firstOps);
        final Map<String, Color> screenColors = safeScreenColors(firstOps);
        final boolean attributeOnly = isAttributeOnlyTarget(target)
                || (baseForm != null && baseForm.geometry().isAttributeOnly());
        final Map<String, List<KeyMetadata>> keysByParamGuid = new LinkedHashMap<>();
        for (KeyMetadata key : allKeys) {
            keysByParamGuid
                    .computeIfAbsent(key.parameterGuid(), ignored -> new ArrayList<>())
                    .add(key);
        }

        final LinkedHashMap<String, Object> baseMap = new LinkedHashMap<>();
        baseMap.put("formGuid", baseGuid);
        if (opacities.containsKey(baseGuid)) {
            baseMap.put("opacity", opacities.get(baseGuid));
        } else if (!attributeOnly) {
            baseMap.put("opacity", MAX_OPACITY);
        }
        if (drawOrders.containsKey(baseGuid)) {
            baseMap.put("drawOrder", drawOrders.get(baseGuid));
        }
        if (intensities.containsKey(baseGuid)) {
            baseMap.put("intensity", intensities.get(baseGuid));
        }
        if (multiplyColors.containsKey(baseGuid)) {
            baseMap.put("multiplyColor", McpBlendShapeValues.color(multiplyColors.get(baseGuid)));
        }
        if (screenColors.containsKey(baseGuid)) {
            baseMap.put("screenColor", McpBlendShapeValues.color(screenColors.get(baseGuid)));
        }
        if (includeGeometry && !attributeOnly && baseForm != null) {
            baseMap.put("geometry", McpBlendShapeValues.form(baseForm).get("geometry"));
        }

        final List<Map<String, Object>> rows = new ArrayList<>();
        boolean anyExtendedEnabled = false;
        boolean anyExtendedIllegal = false;
        for (Parameter param : blendParams) {
            final List<KeyMetadata> boundKeys = keysByParamGuid.getOrDefault(param.guid(), List.of());
            if (!includeUnbound && boundKeys.isEmpty()) {
                continue;
            }
            final BlendShapeOperations paramOps =
                    model.parameterBindings(param.id()).blendShapes(target);
            final List<WeightLimit> limits = boundKeys.isEmpty() ? List.of() : paramOps.weightLimits();
            final Optional<ParameterInterpolationDiagnostics> diag = safeInterpolationDiagnostics(paramOps);
            if (diag.isPresent()) {
                if (diag.get().enabled()) {
                    anyExtendedEnabled = true;
                }
                if (diag.get().containsIllegal() || diag.get().illegal()) {
                    anyExtendedIllegal = true;
                }
            }
            final List<Map<String, Object>> keyRows = new ArrayList<>(boundKeys.size());
            for (KeyMetadata k : boundKeys) {
                final String formGuid = k.formGuid();
                final LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
                entry.put("key", k.value());
                entry.put("formGuid", formGuid);
                if (opacities.containsKey(formGuid)) {
                    entry.put("opacity", opacities.get(formGuid));
                } else if (!attributeOnly) {
                    entry.put("opacity", MAX_OPACITY);
                }
                if (drawOrders.containsKey(formGuid)) {
                    entry.put("drawOrder", drawOrders.get(formGuid));
                }
                if (intensities.containsKey(formGuid)) {
                    entry.put("intensity", intensities.get(formGuid));
                }
                if (multiplyColors.containsKey(formGuid)) {
                    entry.put("multiplyColor", McpBlendShapeValues.color(multiplyColors.get(formGuid)));
                }
                if (screenColors.containsKey(formGuid)) {
                    entry.put("screenColor", McpBlendShapeValues.color(screenColors.get(formGuid)));
                }
                if (includeGeometry) {
                    final Form keyForm = formsByGuid.get(formGuid);
                    if (keyForm != null && !keyForm.geometry().isAttributeOnly()) {
                        entry.put("geometry", McpBlendShapeValues.form(keyForm).get("geometry"));
                    }
                }
                final Map<ParameterId, Float> editBase = safeEditBaseParameters(paramOps, k.value());
                if (!editBase.isEmpty()) {
                    entry.put("editBaseParameters", McpBlendShapeValues.editBaseParameters(editBase));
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
            if (diag.isPresent()) {
                row.put("extendedInterpolationEnabled", diag.get().enabled());
                row.put(
                        "extendedInterpolationMethod",
                        diag.get().settings().method().name());
                row.put("extendedInterpolationIllegal", diag.get().illegal());
            }
            rows.add(row);
        }
        final LinkedHashMap<String, Object> objectRow = new LinkedHashMap<>();
        objectRow.put("kind", McpDomainSupport.kindName(target.type()));
        objectRow.put("objectId", target.id());
        objectRow.put("sourceGuid", sourceGuid);
        objectRow.put("extendedInterpolationEnabled", anyExtendedEnabled);
        objectRow.put("extendedInterpolationContainsIllegal", anyExtendedIllegal);
        objectRow.put("base", baseMap);
        objectRow.put("parameters", List.copyOf(rows));
        return objectRow;
    }

    private static Optional<ParameterInterpolationDiagnostics> safeInterpolationDiagnostics(
            final BlendShapeOperations ops) {
        try {
            return Optional.of(ops.interpolationDiagnostics());
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Map<String, Float> safeOpacities(final BlendShapeOperations ops) {
        try {
            return ops.formOpacities();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Map<String, Integer> safeDrawOrders(final BlendShapeOperations ops) {
        try {
            return ops.formDrawOrders();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Map<String, Color> safeMultiplyColors(final BlendShapeOperations ops) {
        try {
            return ops.formMultiplyColors();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Map<String, Float> safeGlueIntensities(final BlendShapeOperations ops) {
        try {
            return ops.formGlueIntensities();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Map<ParameterId, Float> safeEditBaseParameters(final BlendShapeOperations ops, final float key) {
        try {
            return ops.editBaseParameters(key);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private static Map<String, Color> safeScreenColors(final BlendShapeOperations ops) {
        try {
            return ops.formScreenColors();
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public void dropSession(final String session) {
        // Stateless batch domain holds no per-session buffers.
    }
}
