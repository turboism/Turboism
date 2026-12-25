package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * Detached read-only software pose evaluator for MCP multi-pose inspection tools.
 *
 * <p>Captures a single immutable model snapshot on the UI thread without mutating live Cubism
 * parameters, opening authoring transactions, or touching Undo history. All keyform interpolation,
 * deformer hierarchy transforms, and mesh rasterization execute off the UI thread on the detached
 * snapshot.</p>
 */
final class McpSoftwarePoseEvaluator {

    static final String RENDERER_ID = "software.pose_evaluator";
    private static final double DEFAULT_CANVAS_SIZE = 1000.0;
    private static final int MAX_DIAGNOSTICS = 32;
    private static final int MAX_DEFORMER_DEPTH = 128;
    private static final float KEY_EPSILON = 1.0e-6F;

    private McpSoftwarePoseEvaluator() {}

    /** Fixed model-space viewport bounds shared across every pose in a scan. */
    record ViewportBounds(double minX, double minY, double width, double height) {}

    /** Immutable parameter metadata captured on the UI thread. */
    record ParameterSpec(
            int ordinal,
            String id,
            String guid,
            float minimum,
            float maximum,
            float defaultValue,
            float baselineValue,
            boolean repeat,
            List<ParameterBinding> bindings,
            boolean bindingsKnown,
            float[] keyValues) {}

    /** Immutable deformer node captured on the UI thread. */
    record DeformerNode(
            String id,
            String parentDeformerId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            WarpAuthoringSnapshot warpSnapshot,
            RotationAuthoringSnapshot rotationSnapshot,
            float staticBaseAngle,
            RotationDeformerForm staticRotationForm) {}

    /** Immutable drawable node captured on the UI thread. */
    record DrawableNode(
            String id,
            String name,
            String parentDeformerId,
            int stableOrder,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            TexturePixels pixels,
            float[] uvs,
            int[] indices,
            float[] baselinePositions,
            ArtMeshAuthoringSnapshot authoringSnapshot) {}

    /** Complete immutable model snapshot used for off-UI-thread pose evaluation. */
    record ModelPoseSnapshot(
            Map<String, Object> state,
            List<Map<String, Object>> initialParameters,
            HistorySnapshot history,
            double canvasWidth,
            double canvasHeight,
            ViewportBounds viewport,
            Map<String, ParameterSpec> parametersById,
            Map<String, String> parameterGuidToId,
            Map<String, DeformerNode> deformersById,
            List<DrawableNode> drawables,
            List<String> diagnostics) {

        /** Computes the pose-specific state binding (same document/history, updated poseHash). */
        Map<String, Object> stateForPose(final Map<String, Float> poseValues) {
            final List<Map<String, Object>> rows = new ArrayList<>(parametersById.size());
            for (ParameterSpec spec : parametersById.values()) {
                final float val = poseValues.getOrDefault(spec.id(), spec.baselineValue());
                rows.add(Map.of("ordinal", spec.ordinal(), "id", spec.id(), "value", val));
            }
            final byte[] encoded = Json.stringify(rows).getBytes(StandardCharsets.UTF_8);
            final Map<String, Object> copy = new LinkedHashMap<>(state);
            copy.put("poseHash", McpDigests.sha256Hex(encoded));
            return Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Captures one immutable model snapshot on the UI thread and verifies that document, model,
     * history, and parameter state did not change during capture.
     */
    static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism, final McpRenderDomain render, final Object expectedState) {
        final McpRenderDomain.Context before = render.context();
        if (expectedState != null) {
            McpRenderDomain.requireExpected(expectedState, before.state());
        }
        final HistorySnapshot historyBefore = cubism.history().snapshot();
        requireHistoryBinding(historyBefore);

        final CubismModel model = before.model();
        final List<Parameter> allParams = model.parameters().all();
        final Map<String, ParameterSpec> paramsById = new LinkedHashMap<>();
        final Map<String, String> guidToId = new HashMap<>();
        for (int i = 0; i < allParams.size(); i++) {
            final Parameter param = allParams.get(i);
            final String id = param.id().value();
            final String guid = safeCall(param::guid, null);
            final float min = param.getMinimumValue();
            final float max = param.getMaximumValue();
            final float def = safeCall(param::getDefaultValue, 0.0F);
            final float val = param.getValue();
            if (!Float.isFinite(min) || !Float.isFinite(max) || !Float.isFinite(val) || min > max) {
                throw new UnsupportedOperationException("Invalid parameter range or value for " + id);
            }
            final boolean repeat =
                    safeCall(param::repeat, Optional.<Boolean>empty()).orElse(false);
            List<ParameterBinding> bindings = List.of();
            boolean bindingsKnown = true;
            try {
                bindings = List.copyOf(param.getParameterBindings());
            } catch (RuntimeException unavailable) {
                bindingsKnown = false;
            }
            final float[] keyValues = safeFloatArray(param::keyValues);
            final ParameterSpec spec = new ParameterSpec(
                    i,
                    id,
                    guid,
                    min,
                    max,
                    Float.isFinite(def) ? def : 0.0F,
                    val,
                    repeat,
                    bindings,
                    bindingsKnown,
                    keyValues);
            if (paramsById.putIfAbsent(id, spec) != null) {
                throw new UnsupportedOperationException("Ambiguous parameter IDs: " + id);
            }
            if (guid != null && !guid.isBlank()) {
                guidToId.putIfAbsent(guid, id);
            }
        }

        final Set<String> diagnostics = new LinkedHashSet<>();

        // Capture deformers.
        final Map<String, DeformerNode> deformersById = new LinkedHashMap<>();
        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final boolean visible = safeCall(deformer::visibleInHierarchy, safeCall(deformer::visible, true));
            final float opacity = clamp01(safeCall(deformer::getOpacity, 1.0F));
            final Color multiply = safeCall(deformer::multiplyColor, null);
            final Color screen = safeCall(deformer::screenColor, null);
            WarpAuthoringSnapshot warpSnap = null;
            RotationAuthoringSnapshot rotSnap = null;
            float staticBaseAngle = 0.0F;
            RotationDeformerForm staticRotForm = null;
            if (deformer instanceof WarpDeformer warp) {
                warpSnap = safeCall(warp::authoringSnapshot, null);
                final var morphSnap = safeCall(warp::morphSnapshot, null);
                if (morphSnap != null && !morphSnap.keys().isEmpty()) {
                    addDiagnostic(diagnostics, "WarpDeformer '" + id + "' has morph keys not evaluated in software");
                }
            } else if (deformer instanceof RotationDeformer rot) {
                rotSnap = safeCall(rot::authoringSnapshot, null);
                staticBaseAngle = safeCall(rot::baseAngle, 0.0F);
                staticRotForm = safeCall(rot::form, null);
                final var morphSnap = safeCall(rot::morphSnapshot, null);
                if (morphSnap != null && !morphSnap.keys().isEmpty()) {
                    addDiagnostic(
                            diagnostics, "RotationDeformer '" + id + "' has morph keys not evaluated in software");
                }
            }
            deformersById.put(
                    id,
                    new DeformerNode(
                            id,
                            parentId,
                            visible,
                            opacity,
                            multiply,
                            screen,
                            warpSnap,
                            rotSnap,
                            staticBaseAngle,
                            staticRotForm));
        }

        // Capture drawables (bounded: skip texturePixels for hidden drawables and deduplicate shared atlases).
        final List<Drawable> allDrawables = model.drawables().all();
        final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
        final List<DrawableNode> drawableNodes = new ArrayList<>(allDrawables.size());
        for (int index = 0; index < allDrawables.size(); index++) {
            final Drawable drawable = allDrawables.get(index);
            final String id = drawable.id().value();
            final String name = safeCall(drawable::name, id);
            final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
            final int drawOrder = safeCall(drawable::drawOrder, 0);
            final float opacity = clamp01(safeCall(drawable::getOpacity, 1.0F));
            final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
            final Color multiply = safeCall(drawable::multiplyColor, null);
            final Color screen = safeCall(drawable::screenColor, null);
            final TexturePixels pixels = visible
                    ? textureBatch
                            .pixelsOf(drawable, () -> safeCall(drawable::texturePixels, Optional.empty()))
                            .orElse(null)
                    : null;
            final float[] uvs = visible ? safeFloatArray(drawable::vertexUvs) : new float[0];
            final int[] indices = visible ? safeIntArray(drawable::indices) : new int[0];
            final float[] baselinePos = visible ? safeFloatArray(drawable::vertexPositions) : new float[0];
            final ArtMeshAuthoringSnapshot artSnap = visible ? safeCall(drawable::authoringSnapshot, null) : null;
            if (artSnap != null && !artSnap.morphKeys().isEmpty()) {
                addDiagnostic(diagnostics, "ArtMesh '" + id + "' has morph keys not evaluated in software");
            }
            final List<ArtMeshId> masks = safeCall(drawable::maskIds, List.of());
            if (!masks.isEmpty()) {
                addDiagnostic(diagnostics, "ArtMesh '" + id + "' uses clipping masks not applied in software");
            }
            drawableNodes.add(new DrawableNode(
                    id,
                    name,
                    parentId,
                    index,
                    drawOrder,
                    opacity,
                    visible,
                    blendMode,
                    multiply,
                    screen,
                    pixels,
                    uvs,
                    indices,
                    baselinePos,
                    artSnap));
        }

        // Capture canvas metrics (optional).
        double canvasW = -1.0;
        double canvasH = -1.0;
        try {
            final Canvas canvas = model.canvas();
            if (canvas != null && canvas.widthPixels() > 0 && canvas.heightPixels() > 0) {
                canvasW = canvas.widthPixels();
                canvasH = canvas.heightPixels();
            }
        } catch (RuntimeException ignored) {
            // Canvas metrics unavailable; derive viewport from mesh bounds below.
        }

        // Verify model identity and history state after snapshot capture.
        final McpRenderDomain.Context after = render.context();
        final HistorySnapshot historyAfter = cubism.history().snapshot();
        requireHistoryBinding(historyAfter);
        if (!before.state().equals(after.state())
                || historyBefore.generation() != historyAfter.generation()
                || historyBefore.revision() != historyAfter.revision()
                || !historyBefore.documentBindingId().equals(historyAfter.documentBindingId())
                || !historyBefore.managerBindingId().equals(historyAfter.managerBindingId())) {
            throw new McpDomainSupport.Stale(
                    "Document, history, or parameter state changed during detached snapshot capture");
        }

        final double effectiveCanvasW = canvasW > 0 ? canvasW : DEFAULT_CANVAS_SIZE;
        final double effectiveCanvasH = canvasH > 0 ? canvasH : DEFAULT_CANVAS_SIZE;
        final ViewportBounds viewport = canvasW > 0 && canvasH > 0
                ? new ViewportBounds(0.0, 0.0, canvasW, canvasH)
                : computeFallbackViewport(drawableNodes, deformersById, paramsById, guidToId);

        return new ModelPoseSnapshot(
                after.state(),
                after.parameters(),
                historyAfter,
                effectiveCanvasW,
                effectiveCanvasH,
                viewport,
                Collections.unmodifiableMap(paramsById),
                Collections.unmodifiableMap(guidToId),
                Collections.unmodifiableMap(deformersById),
                List.copyOf(drawableNodes),
                List.copyOf(diagnostics));
    }

    /**
     * Evaluates all visible drawables at {@code poseValues} off the UI thread and returns
     * draw-order-sorted {@link McpMeshRasterizer.RenderMesh} instances ready for rasterization.
     */
    static List<McpMeshRasterizer.RenderMesh> evaluatePose(
            final ModelPoseSnapshot snapshot, final Map<String, Float> poseValues) {
        final Map<String, Float> resolvedParams =
                new HashMap<>(snapshot.parametersById().size());
        for (ParameterSpec spec : snapshot.parametersById().values()) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // Evaluate all deformers lazily and memoize per pose.
        final Map<String, EvaluatedDeformer> evaluatedDeformers = new HashMap<>();
        for (DeformerNode node : snapshot.deformersById().values()) {
            evaluatedDeformers.put(node.id(), evaluateDeformer(node, snapshot, resolvedParams));
        }

        final List<McpMeshRasterizer.RenderMesh> result =
                new ArrayList<>(snapshot.drawables().size());
        for (DrawableNode drawable : snapshot.drawables()) {
            if (!drawable.visibleInHierarchy()) {
                continue;
            }
            final EvaluatedDrawable eval = evaluateDrawable(drawable, snapshot, resolvedParams);
            final float[] transformed =
                    applyDeformerChain(eval.positions(), drawable.parentDeformerId(), evaluatedDeformers);
            final HierarchyVisual visual = combineHierarchyVisual(
                    drawable.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    drawable.parentDeformerId(),
                    evaluatedDeformers);
            result.add(new McpMeshRasterizer.RenderMesh(
                    drawable.id(),
                    drawable.name(),
                    drawable.parentDeformerId(),
                    eval.drawOrder(),
                    drawable.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    transformed,
                    drawable.uvs(),
                    drawable.indices(),
                    drawable.pixels(),
                    drawable.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor()));
        }
        result.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));
        return List.copyOf(result);
    }

    /** Evaluates and software-rasterizes one pose into the requested viewport and crop. */
    static BufferedImage renderPose(
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> poseValues,
            final int fullWidth,
            final int fullHeight,
            final McpRenderDomain.Crop crop) {
        final List<McpMeshRasterizer.RenderMesh> meshes = evaluatePose(snapshot, poseValues);
        final ViewportBounds vp = snapshot.viewport();
        return McpMeshRasterizer.rasterizeToViewport(
                meshes, fullWidth, fullHeight, crop, vp.minX(), vp.minY(), vp.width(), vp.height());
    }

    // ---- Drawable evaluation ----

    private record EvaluatedDrawable(
            float[] positions, int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    private static EvaluatedDrawable evaluateDrawable(
            final DrawableNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final ArtMeshAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedDrawable(
                    node.baselinePositions().clone(),
                    node.drawOrder(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor());
        }
        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final ArtMeshAuthoringSnapshot.Form form = snap.forms().get(0);
            return new EvaluatedDrawable(
                    pointsToFloats(form.positions()),
                    form.drawOrder(),
                    form.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity()),
                    form.multiplyColor().orElse(node.multiplyColor()),
                    form.screenColor().orElse(node.screenColor()));
        }

        final List<AxisSpec> axisSpecs = new ArrayList<>(snap.axes().size());
        for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
            axisSpecs.add(new AxisSpec(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        }
        final Map<List<Float>, String> cellToForm = new HashMap<>(snap.cells().size());
        for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
            final Map<String, Float> byGuid = new HashMap<>(cell.coordinates().size());
            for (ArtMeshAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                byGuid.put(c.parameterGuid(), normalizeZero(c.value()));
            }
            final List<Float> tuple = new ArrayList<>(axisSpecs.size());
            for (AxisSpec axis : axisSpecs) {
                tuple.add(byGuid.get(axis.guid()));
            }
            cellToForm.put(tuple, cell.formGuid());
        }
        final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (ArtMeshAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        final List<WeightedForm<ArtMeshAuthoringSnapshot.Form>> weighted =
                interpolateGrid(axisSpecs, cellToForm, formByGuid, snapshot, params);
        if (weighted.isEmpty()) {
            return new EvaluatedDrawable(
                    node.baselinePositions().clone(),
                    node.drawOrder(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor());
        }

        final int vertexCount = weighted.get(0).form().positions().size();
        final double[] accPos = new double[vertexCount * 2];
        double accDrawOrder = 0.0;
        double accOpacity = 0.0;
        double opacityWeight = 0.0;
        double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
        double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;

        for (WeightedForm<ArtMeshAuthoringSnapshot.Form> wf : weighted) {
            final double w = wf.weight();
            final ArtMeshAuthoringSnapshot.Form f = wf.form();
            final List<Point2> pts = f.positions();
            for (int v = 0; v < vertexCount; v++) {
                final Point2 p = pts.get(v);
                accPos[v * 2] += w * p.x();
                accPos[v * 2 + 1] += w * p.y();
            }
            accDrawOrder += w * f.drawOrder();
            if (f.opacity().isPresent()) {
                accOpacity += w * f.opacity().get();
                opacityWeight += w;
            }
            if (f.multiplyColor().isPresent()) {
                final Color c = f.multiplyColor().get();
                mulR += w * c.red();
                mulG += w * c.green();
                mulB += w * c.blue();
                mulW += w;
            }
            if (f.screenColor().isPresent()) {
                final Color c = f.screenColor().get();
                scrR += w * c.red();
                scrG += w * c.green();
                scrB += w * c.blue();
                scrW += w;
            }
        }

        final float[] positions = new float[accPos.length];
        for (int i = 0; i < accPos.length; i++) {
            positions[i] = (float) accPos[i];
        }
        final int drawOrder = (int) Math.round(accDrawOrder);
        final float opacity = opacityWeight > 0.0 ? clamp01((float) (accOpacity / opacityWeight)) : node.opacity();
        final Color multiply = mulW > 0.0
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : node.multiplyColor();
        final Color screen = scrW > 0.0
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : node.screenColor();
        return new EvaluatedDrawable(positions, drawOrder, opacity, multiply, screen);
    }

    // ---- Deformer evaluation ----

    private record EvaluatedDeformer(
            String id,
            String parentDeformerId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            int warpRows,
            int warpColumns,
            float[] warpControlPoints,
            RotationDeformerForm rotationForm) {}

    private static EvaluatedDeformer evaluateDeformer(
            final DeformerNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        if (node.warpSnapshot() != null) {
            return evaluateWarpDeformer(node, node.warpSnapshot(), snapshot, params);
        }
        if (node.rotationSnapshot() != null) {
            return evaluateRotationDeformer(node, node.rotationSnapshot(), snapshot, params);
        }
        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.visibleInHierarchy(),
                node.opacity(),
                node.multiplyColor(),
                node.screenColor(),
                0,
                0,
                null,
                node.staticRotationForm());
    }

    private static EvaluatedDeformer evaluateWarpDeformer(
            final DeformerNode node,
            final WarpAuthoringSnapshot snap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        if (snap.forms().isEmpty()) {
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    0,
                    0,
                    null,
                    null);
        }
        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final WarpAuthoringSnapshot.Form f = snap.forms().get(0);
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    f.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity()),
                    f.multiplyColor().orElse(node.multiplyColor()),
                    f.screenColor().orElse(node.screenColor()),
                    snap.rows(),
                    snap.columns(),
                    pointsToFloats(f.controlPoints()),
                    null);
        }

        final List<AxisSpec> axisSpecs = new ArrayList<>(snap.axes().size());
        for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
            axisSpecs.add(new AxisSpec(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        }
        final Map<List<Float>, String> cellToForm = new HashMap<>(snap.cells().size());
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            final Map<String, Float> byGuid = new HashMap<>(cell.coordinates().size());
            for (WarpAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                byGuid.put(c.parameterGuid(), normalizeZero(c.value()));
            }
            final List<Float> tuple = new ArrayList<>(axisSpecs.size());
            for (AxisSpec axis : axisSpecs) {
                tuple.add(byGuid.get(axis.guid()));
            }
            cellToForm.put(tuple, cell.formGuid());
        }
        final Map<String, WarpAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (WarpAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        final List<WeightedForm<WarpAuthoringSnapshot.Form>> weighted =
                interpolateGrid(axisSpecs, cellToForm, formByGuid, snapshot, params);
        if (weighted.isEmpty()) {
            final WarpAuthoringSnapshot.Form f = snap.forms().get(0);
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    snap.rows(),
                    snap.columns(),
                    pointsToFloats(f.controlPoints()),
                    null);
        }

        final int count = weighted.get(0).form().controlPoints().size();
        final double[] accPts = new double[count * 2];
        double accOpacity = 0.0, opacityWeight = 0.0;
        double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
        double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;

        for (WeightedForm<WarpAuthoringSnapshot.Form> wf : weighted) {
            final double w = wf.weight();
            final WarpAuthoringSnapshot.Form f = wf.form();
            final List<Point2> pts = f.controlPoints();
            for (int i = 0; i < count; i++) {
                final Point2 p = pts.get(i);
                accPts[i * 2] += w * p.x();
                accPts[i * 2 + 1] += w * p.y();
            }
            if (f.opacity().isPresent()) {
                accOpacity += w * f.opacity().get();
                opacityWeight += w;
            }
            if (f.multiplyColor().isPresent()) {
                final Color c = f.multiplyColor().get();
                mulR += w * c.red();
                mulG += w * c.green();
                mulB += w * c.blue();
                mulW += w;
            }
            if (f.screenColor().isPresent()) {
                final Color c = f.screenColor().get();
                scrR += w * c.red();
                scrG += w * c.green();
                scrB += w * c.blue();
                scrW += w;
            }
        }

        final float[] controlPoints = new float[accPts.length];
        for (int i = 0; i < accPts.length; i++) {
            controlPoints[i] = (float) accPts[i];
        }
        final float opacity = opacityWeight > 0.0 ? clamp01((float) (accOpacity / opacityWeight)) : node.opacity();
        final Color multiply = mulW > 0.0
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : node.multiplyColor();
        final Color screen = scrW > 0.0
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : node.screenColor();
        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.visibleInHierarchy(),
                opacity,
                multiply,
                screen,
                snap.rows(),
                snap.columns(),
                controlPoints,
                null);
    }

    private static EvaluatedDeformer evaluateRotationDeformer(
            final DeformerNode node,
            final RotationAuthoringSnapshot snap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        if (snap.forms().isEmpty()) {
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    0,
                    0,
                    null,
                    node.staticRotationForm());
        }
        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final RotationAuthoringSnapshot.Form f = snap.forms().get(0);
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    f.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity()),
                    f.multiplyColor().orElse(node.multiplyColor()),
                    f.screenColor().orElse(node.screenColor()),
                    0,
                    0,
                    null,
                    f.value());
        }

        final List<AxisSpec> axisSpecs = new ArrayList<>(snap.axes().size());
        for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            axisSpecs.add(new AxisSpec(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys()));
        }
        final Map<List<Float>, String> cellToForm = new HashMap<>(snap.cells().size());
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            final Map<String, Float> byGuid = new HashMap<>(cell.coordinates().size());
            for (RotationAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                byGuid.put(c.parameterGuid(), normalizeZero(c.value()));
            }
            final List<Float> tuple = new ArrayList<>(axisSpecs.size());
            for (AxisSpec axis : axisSpecs) {
                tuple.add(byGuid.get(axis.guid()));
            }
            cellToForm.put(tuple, cell.formGuid());
        }
        final Map<String, RotationAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (RotationAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        final List<WeightedForm<RotationAuthoringSnapshot.Form>> weighted =
                interpolateGrid(axisSpecs, cellToForm, formByGuid, snapshot, params);
        if (weighted.isEmpty()) {
            final RotationAuthoringSnapshot.Form f = snap.forms().get(0);
            return new EvaluatedDeformer(
                    node.id(),
                    node.parentDeformerId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    0,
                    0,
                    null,
                    f.value());
        }

        double angle = 0.0, originX = 0.0, originY = 0.0, scale = 0.0;
        double accOpacity = 0.0, opacityWeight = 0.0;
        double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
        double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
        double dominantWeight = -1.0;
        boolean reflectedX = false, reflectedY = false;

        for (WeightedForm<RotationAuthoringSnapshot.Form> wf : weighted) {
            final double w = wf.weight();
            final RotationAuthoringSnapshot.Form f = wf.form();
            final RotationDeformerForm val = f.value();
            angle += w * val.angle();
            originX += w * val.originX();
            originY += w * val.originY();
            scale += w * val.scale();
            if (w > dominantWeight) {
                dominantWeight = w;
                reflectedX = val.reflectedX();
                reflectedY = val.reflectedY();
            }
            if (f.opacity().isPresent()) {
                accOpacity += w * f.opacity().get();
                opacityWeight += w;
            }
            if (f.multiplyColor().isPresent()) {
                final Color c = f.multiplyColor().get();
                mulR += w * c.red();
                mulG += w * c.green();
                mulB += w * c.blue();
                mulW += w;
            }
            if (f.screenColor().isPresent()) {
                final Color c = f.screenColor().get();
                scrR += w * c.red();
                scrG += w * c.green();
                scrB += w * c.blue();
                scrW += w;
            }
        }

        final float safeScale = (float) Math.max(1.0e-5, scale);
        final RotationDeformerForm evaluated = new RotationDeformerForm(
                (float) angle, (float) originX, (float) originY, safeScale, reflectedX, reflectedY);
        final float opacity = opacityWeight > 0.0 ? clamp01((float) (accOpacity / opacityWeight)) : node.opacity();
        final Color multiply = mulW > 0.0
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : node.multiplyColor();
        final Color screen = scrW > 0.0
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : node.screenColor();
        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.visibleInHierarchy(),
                opacity,
                multiply,
                screen,
                0,
                0,
                null,
                evaluated);
    }

    // ---- N-dimensional multilinear keyform interpolation ----

    private record AxisSpec(
            String guid, String parameterId, float minimum, float defaultValue, float maximum, List<Float> keys) {}

    private record AxisBracket(float lowKey, float highKey, double t) {}

    private record WeightedForm<F>(F form, double weight) {}

    private static <F> List<WeightedForm<F>> interpolateGrid(
            final List<AxisSpec> axes,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final int dim = axes.size();
        final AxisBracket[] brackets = new AxisBracket[dim];
        for (int d = 0; d < dim; d++) {
            final AxisSpec axis = axes.get(d);
            final float value = resolveParameterValue(axis, snapshot, params);
            brackets[d] = bracketAxis(axis.keys(), value);
        }

        // Enumerate only active corners (1 corner if t==0 or t==1, 2 corners if 0<t<1).
        final List<WeightedForm<F>> raw = new ArrayList<>();
        final Float[] tuple = new Float[dim];
        accumulateCorners(0, 1.0, brackets, tuple, cellToForm, formByGuid, raw);
        if (raw.isEmpty()) {
            return List.of();
        }
        double totalWeight = 0.0;
        for (WeightedForm<F> wf : raw) {
            totalWeight += wf.weight();
        }
        if (totalWeight <= 0.0) {
            return List.of();
        }
        if (Math.abs(totalWeight - 1.0) <= 1.0e-9) {
            return raw;
        }
        final List<WeightedForm<F>> normalized = new ArrayList<>(raw.size());
        for (WeightedForm<F> wf : raw) {
            normalized.add(new WeightedForm<>(wf.form(), wf.weight() / totalWeight));
        }
        return normalized;
    }

    private static <F> void accumulateCorners(
            final int axisIndex,
            final double weight,
            final AxisBracket[] brackets,
            final Float[] tuple,
            final Map<List<Float>, String> cellToForm,
            final Map<String, F> formByGuid,
            final List<WeightedForm<F>> out) {
        if (axisIndex == brackets.length) {
            final String formGuid = cellToForm.get(List.of(tuple));
            if (formGuid != null) {
                final F form = formByGuid.get(formGuid);
                if (form != null) {
                    out.add(new WeightedForm<>(form, weight));
                }
            }
            return;
        }
        final AxisBracket b = brackets[axisIndex];
        if (b.t() <= 0.0 || Float.compare(b.lowKey(), b.highKey()) == 0) {
            tuple[axisIndex] = b.lowKey();
            accumulateCorners(axisIndex + 1, weight, brackets, tuple, cellToForm, formByGuid, out);
        } else if (b.t() >= 1.0) {
            tuple[axisIndex] = b.highKey();
            accumulateCorners(axisIndex + 1, weight, brackets, tuple, cellToForm, formByGuid, out);
        } else {
            tuple[axisIndex] = b.lowKey();
            accumulateCorners(axisIndex + 1, weight * (1.0 - b.t()), brackets, tuple, cellToForm, formByGuid, out);
            tuple[axisIndex] = b.highKey();
            accumulateCorners(axisIndex + 1, weight * b.t(), brackets, tuple, cellToForm, formByGuid, out);
        }
    }

    private static AxisBracket bracketAxis(final List<Float> keys, final float value) {
        if (keys.isEmpty()) {
            return new AxisBracket(0.0F, 0.0F, 0.0);
        }
        final TreeSet<Float> sorted = new TreeSet<>();
        for (Float k : keys) {
            sorted.add(normalizeZero(k));
        }
        final List<Float> ordered = new ArrayList<>(sorted);
        final float first = ordered.get(0);
        final float last = ordered.get(ordered.size() - 1);
        if (ordered.size() == 1 || value <= first + KEY_EPSILON) {
            return new AxisBracket(first, first, 0.0);
        }
        if (value >= last - KEY_EPSILON) {
            return new AxisBracket(last, last, 0.0);
        }
        for (int i = 0; i < ordered.size() - 1; i++) {
            final float lo = ordered.get(i);
            final float hi = ordered.get(i + 1);
            if (value >= lo && value <= hi) {
                final double span = (double) hi - (double) lo;
                if (span <= KEY_EPSILON) {
                    return new AxisBracket(lo, lo, 0.0);
                }
                final double t = Math.max(0.0, Math.min(1.0, ((double) value - (double) lo) / span));
                return new AxisBracket(lo, hi, t);
            }
        }
        return new AxisBracket(last, last, 0.0);
    }

    private static float resolveParameterValue(
            final AxisSpec axis, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final String resolvedId = snapshot.parameterGuidToId().getOrDefault(axis.guid(), axis.parameterId());
        final Float v = params.get(resolvedId);
        final float raw = v != null ? v : axis.defaultValue();
        return Math.max(axis.minimum(), Math.min(axis.maximum(), raw));
    }

    // ---- Deformer hierarchy transforms ----

    private static float[] applyDeformerChain(
            final float[] localPositions, final String directParentId, final Map<String, EvaluatedDeformer> deformers) {
        float[] current = localPositions;
        String parentId = directParentId;
        int depth = 0;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            final EvaluatedDeformer deformer = deformers.get(parentId);
            if (deformer == null) {
                break;
            }
            if (deformer.warpControlPoints() != null && deformer.warpRows() > 0 && deformer.warpColumns() > 0) {
                current = applyWarpTransform(
                        current, deformer.warpRows(), deformer.warpColumns(), deformer.warpControlPoints());
            } else if (deformer.rotationForm() != null) {
                current = applyRotationTransform(current, deformer.rotationForm());
            }
            parentId = deformer.parentDeformerId();
            depth++;
        }
        return current;
    }

    /**
     * Applies a WarpDeformer's bilinear grid transform from local normalized {@code [0,1]x[0,1]}
     * coordinates to its parent's coordinate space, extrapolating smoothly from boundary cells.
     */
    static float[] applyWarpTransform(
            final float[] positions, final int rows, final int columns, final float[] controlPoints) {
        final int stride = columns + 1;
        final float[] out = new float[positions.length];
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final double u = positions[i] * (double) columns;
            final double v = positions[i + 1] * (double) rows;
            final int col = Math.max(0, Math.min(columns - 1, (int) Math.floor(u)));
            final int row = Math.max(0, Math.min(rows - 1, (int) Math.floor(v)));
            final double fu = u - col;
            final double fv = v - row;

            final int idx00 = (row * stride + col) * 2;
            final int idx10 = (row * stride + col + 1) * 2;
            final int idx01 = ((row + 1) * stride + col) * 2;
            final int idx11 = ((row + 1) * stride + col + 1) * 2;

            final double w00 = (1.0 - fu) * (1.0 - fv);
            final double w10 = fu * (1.0 - fv);
            final double w01 = (1.0 - fu) * fv;
            final double w11 = fu * fv;

            out[i] = (float) (w00 * controlPoints[idx00]
                    + w10 * controlPoints[idx10]
                    + w01 * controlPoints[idx01]
                    + w11 * controlPoints[idx11]);
            out[i + 1] = (float) (w00 * controlPoints[idx00 + 1]
                    + w10 * controlPoints[idx10 + 1]
                    + w01 * controlPoints[idx01 + 1]
                    + w11 * controlPoints[idx11 + 1]);
        }
        return out;
    }

    /**
     * Applies a RotationDeformer's reflection, uniform scale, 2D rotation, and pivot translation
     * from local space to its parent's coordinate space.
     */
    static float[] applyRotationTransform(final float[] positions, final RotationDeformerForm form) {
        final double rad = Math.toRadians(form.angle());
        final double cos = Math.cos(rad);
        final double sin = Math.sin(rad);
        final double scaleX = form.reflectedX() ? -form.scale() : form.scale();
        final double scaleY = form.reflectedY() ? -form.scale() : form.scale();
        final double ox = form.originX();
        final double oy = form.originY();

        final float[] out = new float[positions.length];
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final double sx = positions[i] * scaleX;
            final double sy = positions[i + 1] * scaleY;
            out[i] = (float) (sx * cos - sy * sin + ox);
            out[i + 1] = (float) (sx * sin + sy * cos + oy);
        }
        return out;
    }

    private record HierarchyVisual(boolean visible, float opacity, Color multiplyColor, Color screenColor) {}

    private static HierarchyVisual combineHierarchyVisual(
            final boolean baseVisible,
            final float baseOpacity,
            final Color baseMultiply,
            final Color baseScreen,
            final String directParentId,
            final Map<String, EvaluatedDeformer> deformers) {
        boolean visible = baseVisible;
        float opacity = baseOpacity;
        Color multiply = baseMultiply;
        Color screen = baseScreen;
        String parentId = directParentId;
        int depth = 0;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            final EvaluatedDeformer deformer = deformers.get(parentId);
            if (deformer == null) {
                break;
            }
            visible = visible && deformer.visibleInHierarchy();
            opacity = clamp01(opacity * deformer.opacity());
            multiply = combineMultiply(multiply, deformer.multiplyColor());
            screen = combineScreen(screen, deformer.screenColor());
            parentId = deformer.parentDeformerId();
            depth++;
        }
        return new HierarchyVisual(visible, opacity, multiply, screen);
    }

    private static Color combineMultiply(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                clamp01(a.red() * b.red()), clamp01(a.green() * b.green()), clamp01(a.blue() * b.blue()), 1.0F);
    }

    private static Color combineScreen(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                clamp01(1.0F - (1.0F - a.red()) * (1.0F - b.red())),
                clamp01(1.0F - (1.0F - a.green()) * (1.0F - b.green())),
                clamp01(1.0F - (1.0F - a.blue()) * (1.0F - b.blue())),
                1.0F);
    }

    // ---- Helpers ----

    private static ViewportBounds computeFallbackViewport(
            final List<DrawableNode> drawables,
            final Map<String, DeformerNode> deformersById,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final Map<String, Float> baselineParams = new HashMap<>(paramsById.size());
        for (ParameterSpec spec : paramsById.values()) {
            baselineParams.put(spec.id(), spec.baselineValue());
        }
        final ModelPoseSnapshot temp = new ModelPoseSnapshot(
                Map.of(),
                List.of(),
                null,
                DEFAULT_CANVAS_SIZE,
                DEFAULT_CANVAS_SIZE,
                new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE),
                paramsById,
                guidToId,
                deformersById,
                drawables,
                List.of());
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (McpMeshRasterizer.RenderMesh mesh : evaluatePose(temp, baselineParams)) {
            final float[] pos = mesh.positions();
            for (int i = 0; i + 1 < pos.length; i += 2) {
                final double x = pos[i];
                final double y = pos[i + 1];
                if (Double.isFinite(x) && Double.isFinite(y)) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE);
        }
        final double spanW = Math.max(1.0, maxX - minX);
        final double spanH = Math.max(1.0, maxY - minY);
        return new ViewportBounds(minX, minY, spanW, spanH);
    }

    private static void requireHistoryBinding(final HistorySnapshot value) {
        if (value.availability() != HistorySnapshot.Availability.AVAILABLE
                || value.documentBindingId().isBlank()
                || value.managerBindingId().isBlank()) {
            throw new UnsupportedOperationException("No exact history binding");
        }
    }

    private static void addDiagnostic(final Set<String> diagnostics, final String message) {
        if (diagnostics.size() < MAX_DIAGNOSTICS) {
            diagnostics.add(message);
        }
    }

    private static float[] pointsToFloats(final List<Point2> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            final Point2 p = points.get(i);
            out[i * 2] = p.x();
            out[i * 2 + 1] = p.y();
        }
        return out;
    }

    private static float normalizeZero(final float value) {
        return value == 0.0F ? 0.0F : value;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value != null ? value : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }

    private static float[] safeFloatArray(final Supplier<FloatSequence> supplier) {
        try {
            final FloatSequence seq = supplier.get();
            final float[] out = new float[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException unavailable) {
            return new float[0];
        }
    }

    private static int[] safeIntArray(final Supplier<IntSequence> supplier) {
        try {
            final IntSequence seq = supplier.get();
            final int[] out = new int[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException unavailable) {
            return new int[0];
        }
    }
}
