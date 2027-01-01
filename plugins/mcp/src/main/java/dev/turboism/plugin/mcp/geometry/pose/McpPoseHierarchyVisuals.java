package dev.turboism.plugin.mcp.geometry.pose;

import static dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator.*;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Deformer chain application and hierarchy visibility/color/mask propagation for {@link McpSoftwarePoseEvaluator}. */
public final class McpPoseHierarchyVisuals {

    private static final int MAX_DEFORMER_DEPTH = 128;

    private McpPoseHierarchyVisuals() {}

    static List<McpRasterInspectTypes.DeformerOverlayNode> buildDeformerOverlayNodes(
            final ModelPoseSnapshot snapshot,
            final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> evaluatedDeformers) {
        if (evaluatedDeformers.isEmpty()) {
            return List.of();
        }
        final Map<String, String> parentById = new HashMap<>(evaluatedDeformers.size());
        for (McpPoseStageEvaluators.EvaluatedDeformer d : evaluatedDeformers.values()) {
            if (d.parentDeformerId() != null) {
                parentById.put(d.id(), d.parentDeformerId());
            }
        }
        final List<McpRasterInspectTypes.DeformerOverlayNode> nodes = new ArrayList<>(evaluatedDeformers.size());
        for (String id : snapshot.deformersById().keySet()) {
            final McpPoseStageEvaluators.EvaluatedDeformer d = evaluatedDeformers.get(id);
            if (d == null) {
                continue;
            }
            final String chainRootId = findDeformerChainRoot(id, parentById);
            if (d.warpControlPoints() != null && d.warpRows() > 0 && d.warpColumns() > 0) {
                final float[] canvasPts = d.parentDeformerId() != null
                        ? applyDeformerChain(d.warpControlPoints(), d.parentDeformerId(), evaluatedDeformers)
                        : d.warpControlPoints().clone();
                nodes.add(new McpRasterInspectTypes.DeformerOverlayNode(
                        d.id(),
                        d.name(),
                        "warp_deformer",
                        d.parentDeformerId(),
                        chainRootId,
                        d.warpRows(),
                        d.warpColumns(),
                        canvasPts,
                        null,
                        null,
                        null,
                        null,
                        false));
            } else if (d.rotationForm() != null) {
                final RotationDeformerForm form = d.rotationForm();
                final float[] origin = d.parentDeformerId() != null
                        ? applyDeformerChain(
                                new float[] {form.originX(), form.originY()}, d.parentDeformerId(), evaluatedDeformers)
                        : new float[] {form.originX(), form.originY()};
                nodes.add(new McpRasterInspectTypes.DeformerOverlayNode(
                        d.id(),
                        d.name(),
                        "rotation_deformer",
                        d.parentDeformerId(),
                        chainRootId,
                        0,
                        0,
                        null,
                        (double) origin[0],
                        (double) origin[1],
                        (double) form.angle(),
                        (double) form.scale(),
                        false));
            }
        }
        return nodes.isEmpty() ? List.of() : List.copyOf(nodes);
    }

    private static String findDeformerChainRoot(final String id, final Map<String, String> parentById) {
        String current = id;
        int guard = 0;
        while (parentById.containsKey(current) && guard++ < MAX_DEFORMER_DEPTH) {
            final String parent = parentById.get(current);
            if (parent == null || parent.equals(current)) {
                break;
            }
            current = parent;
        }
        return current;
    }

    // ---- Deformer hierarchy transforms ----

    static float[] applyDeformerChain(
            final float[] localPositions,
            final String directParentId,
            final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> deformers) {
        float[] current = localPositions;
        float[] scratch = null;
        String parentId = directParentId;
        int depth = 0;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            final McpPoseStageEvaluators.EvaluatedDeformer deformer = deformers.get(parentId);
            if (deformer == null) {
                break;
            }
            final boolean isWarp =
                    deformer.warpControlPoints() != null && deformer.warpRows() > 0 && deformer.warpColumns() > 0;
            final boolean isRotation = !isWarp && deformer.rotationForm() != null;
            if (isWarp || isRotation) {
                if (scratch == null) {
                    scratch = new float[current.length];
                }
                if (isWarp) {
                    applyWarpTransformInto(
                            current,
                            scratch,
                            deformer.warpRows(),
                            deformer.warpColumns(),
                            deformer.warpControlPoints());
                } else {
                    applyRotationTransformInto(current, scratch, deformer.rotationForm());
                }
                final float[] next = scratch;
                scratch = current;
                current = next;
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
        final float[] out = new float[positions.length];
        applyWarpTransformInto(positions, out, rows, columns, controlPoints);
        return out;
    }

    static void applyWarpTransformInto(
            final float[] src, final float[] dst, final int rows, final int columns, final float[] controlPoints) {
        final int stride = columns + 1;
        for (int i = 0; i + 1 < src.length; i += 2) {
            final double u = src[i] * (double) columns;
            final double v = src[i + 1] * (double) rows;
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

            dst[i] = (float) (w00 * controlPoints[idx00]
                    + w10 * controlPoints[idx10]
                    + w01 * controlPoints[idx01]
                    + w11 * controlPoints[idx11]);
            dst[i + 1] = (float) (w00 * controlPoints[idx00 + 1]
                    + w10 * controlPoints[idx10 + 1]
                    + w01 * controlPoints[idx01 + 1]
                    + w11 * controlPoints[idx11 + 1]);
        }
        if ((src.length & 1) != 0) {
            dst[src.length - 1] = 0.0F;
        }
    }

    /**
     * Applies a RotationDeformer's reflection, uniform scale, 2D rotation, and pivot translation
     * from local space to its parent's coordinate space.
     */
    static float[] applyRotationTransform(final float[] positions, final RotationDeformerForm form) {
        final float[] out = new float[positions.length];
        applyRotationTransformInto(positions, out, form);
        return out;
    }

    static void applyRotationTransformInto(final float[] src, final float[] dst, final RotationDeformerForm form) {
        final double rad = Math.toRadians(form.angle());
        final double cos = Math.cos(rad);
        final double sin = Math.sin(rad);
        final double scaleX = form.reflectedX() ? -form.scale() : form.scale();
        final double scaleY = form.reflectedY() ? -form.scale() : form.scale();
        final double ox = form.originX();
        final double oy = form.originY();

        for (int i = 0; i + 1 < src.length; i += 2) {
            final double sx = src[i] * scaleX;
            final double sy = src[i + 1] * scaleY;
            dst[i] = (float) (sx * cos - sy * sin + ox);
            dst[i + 1] = (float) (sx * sin + sy * cos + oy);
        }
        if ((src.length & 1) != 0) {
            dst[src.length - 1] = 0.0F;
        }
    }

    // ---- Hierarchy visual & mask propagation (Deformer + Part) ----

    record HierarchyVisual(
            boolean visible,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask) {}

    static HierarchyVisual combineFullHierarchyVisual(
            final boolean baseVisible,
            final float baseOpacity,
            final Color baseMultiply,
            final Color baseScreen,
            final List<String> baseMaskIds,
            final boolean baseInvertedMask,
            final String directDeformerId,
            final String directPartId,
            final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> deformers,
            final Map<String, McpPoseStageEvaluators.EvaluatedPart> parts) {
        boolean visible = baseVisible;
        float opacity = baseOpacity;
        Color multiply = baseMultiply;
        Color screen = baseScreen;
        String defId = directDeformerId;
        int depth = 0;
        while (defId != null && depth < MAX_DEFORMER_DEPTH) {
            final McpPoseStageEvaluators.EvaluatedDeformer deformer = deformers.get(defId);
            if (deformer == null) {
                break;
            }
            visible = visible && deformer.visibleInHierarchy();
            opacity = McpPoseStageEvaluators.clamp01(opacity * deformer.opacity());
            multiply = combineMultiply(multiply, deformer.multiplyColor());
            screen = combineScreen(screen, deformer.screenColor());
            defId = deformer.parentDeformerId();
            depth++;
        }
        return combinePartHierarchyVisual(
                visible, opacity, multiply, screen, baseMaskIds, baseInvertedMask, directPartId, parts);
    }

    static HierarchyVisual combinePartHierarchyVisual(
            final boolean baseVisible,
            final float baseOpacity,
            final Color baseMultiply,
            final Color baseScreen,
            final List<String> baseMaskIds,
            final boolean baseInvertedMask,
            final String directPartId,
            final Map<String, McpPoseStageEvaluators.EvaluatedPart> parts) {
        boolean visible = baseVisible;
        float opacity = baseOpacity;
        Color multiply = baseMultiply;
        Color screen = baseScreen;
        final LinkedHashSet<String> masks = new LinkedHashSet<>(baseMaskIds);
        boolean inverted = baseInvertedMask;
        String partId = directPartId;
        int depth = 0;
        while (partId != null && depth < MAX_DEFORMER_DEPTH) {
            final McpPoseStageEvaluators.EvaluatedPart part = parts.get(partId);
            if (part == null) {
                break;
            }
            visible = visible && part.visibleInHierarchy();
            opacity = McpPoseStageEvaluators.clamp01(opacity * part.opacity());
            multiply = combineMultiply(multiply, part.multiplyColor());
            screen = combineScreen(screen, part.screenColor());
            if (!part.maskIds().isEmpty()) {
                if (masks.isEmpty()) {
                    inverted = part.invertClippingMask();
                }
                masks.addAll(part.maskIds());
            }
            partId = part.parentPartId();
            depth++;
        }
        return new HierarchyVisual(visible, opacity, multiply, screen, List.copyOf(masks), inverted);
    }

    static List<String> mergeMaskIds(final List<String> first, final List<String> second) {
        if (first.isEmpty()) {
            return second;
        }
        if (second.isEmpty()) {
            return first;
        }
        final LinkedHashSet<String> merged = new LinkedHashSet<>(first);
        merged.addAll(second);
        return List.copyOf(merged);
    }

    static Color applyColorDelta(final Color base, final double[] rgbDelta, final float defaultChannel) {
        if (Math.abs(rgbDelta[0]) <= 1.0e-9 && Math.abs(rgbDelta[1]) <= 1.0e-9 && Math.abs(rgbDelta[2]) <= 1.0e-9) {
            return base;
        }
        final float br = base != null ? base.red() : defaultChannel;
        final float bg = base != null ? base.green() : defaultChannel;
        final float bb = base != null ? base.blue() : defaultChannel;
        return new Color(
                McpPoseStageEvaluators.clamp01((float) (br + rgbDelta[0])),
                McpPoseStageEvaluators.clamp01((float) (bg + rgbDelta[1])),
                McpPoseStageEvaluators.clamp01((float) (bb + rgbDelta[2])),
                1.0F);
    }

    static Color combineMultiply(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                McpPoseStageEvaluators.clamp01(a.red() * b.red()),
                McpPoseStageEvaluators.clamp01(a.green() * b.green()),
                McpPoseStageEvaluators.clamp01(a.blue() * b.blue()),
                1.0F);
    }

    static Color combineScreen(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                McpPoseStageEvaluators.clamp01(1.0F - (1.0F - a.red()) * (1.0F - b.red())),
                McpPoseStageEvaluators.clamp01(1.0F - (1.0F - a.green()) * (1.0F - b.green())),
                McpPoseStageEvaluators.clamp01(1.0F - (1.0F - a.blue()) * (1.0F - b.blue())),
                1.0F);
    }

    static EvaluatedScene evaluateScene(
            final CompiledPoseSnapshot compiled, final Map<String, Float> poseValues, final PoseOverrides overrides) {
        final PoseOverrides effectiveOverrides = overrides == null ? PoseOverrides.NONE : overrides;
        final Map<String, Float> partOpacityOverrides = effectiveOverrides.partOpacityOverrides();
        final Map<String, DrawableFormOverride> formOverrides = effectiveOverrides.drawableFormOverrides();
        final ModelPoseSnapshot snapshot = compiled.snapshot();
        final Map<String, Float> resolvedParams =
                new HashMap<>(compiled.parameters().size());
        for (ParameterSpec spec : compiled.parameters()) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // 1. Evaluate Parts (ordinary keyframes + BlendShapes + optional animation opacity overrides).
        final Map<String, McpPoseStageEvaluators.EvaluatedPart> evaluatedParts =
                compiled.parts().isEmpty()
                        ? Map.of()
                        : new HashMap<>(compiled.parts().size());
        for (McpPoseSnapshotCompiler.CompiledPart part : compiled.parts()) {
            McpPoseStageEvaluators.EvaluatedPart evalPart =
                    McpPoseStageEvaluators.evaluatePart(part, snapshot, resolvedParams);
            final Float opacityOverride = partOpacityOverrides.get(part.node().id());
            if (opacityOverride != null && Float.isFinite(opacityOverride)) {
                evalPart = new McpPoseStageEvaluators.EvaluatedPart(
                        evalPart.id(),
                        evalPart.parentPartId(),
                        evalPart.visibleInHierarchy(),
                        McpPoseStageEvaluators.clamp01(opacityOverride),
                        evalPart.multiplyColor(),
                        evalPart.screenColor(),
                        evalPart.maskIds(),
                        evalPart.invertClippingMask());
            }
            evaluatedParts.put(part.node().id(), evalPart);
        }

        // 2. Evaluate Deformers (ordinary keyframes + BlendShapes).
        final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> evaluatedDeformers =
                compiled.deformers().isEmpty()
                        ? Map.of()
                        : new HashMap<>(compiled.deformers().size());
        for (McpPoseSnapshotCompiler.CompiledDeformer deformer : compiled.deformers()) {
            evaluatedDeformers.put(
                    deformer.node().id(), McpPoseStageEvaluators.evaluateDeformer(deformer, snapshot, resolvedParams));
        }

        // 3. Evaluate Drawables to model-space positions (with optional Form Animation overrides).
        final boolean hasGlues = !compiled.glues().isEmpty();
        final boolean hasAliases = !compiled.aliases().isEmpty();
        final List<McpPoseStageEvaluators.EvaluatedDrawableStage> drawableStages =
                new ArrayList<>(compiled.activeDrawables().size());
        final Map<String, float[]> modelPositionsByDrawableId =
                hasGlues ? new HashMap<>(compiled.activeDrawables().size()) : Map.of();
        for (McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable : compiled.activeDrawables()) {
            final DrawableNode drawable = compiledDrawable.node();
            McpPoseStageEvaluators.EvaluatedDrawable eval =
                    McpPoseStageEvaluators.evaluateDrawable(compiledDrawable, snapshot, resolvedParams);
            final DrawableFormOverride formOverride =
                    McpPoseStageEvaluators.lookupFormOverride(formOverrides, drawable);
            float[] localPositions = eval.positions();
            if (formOverride != null) {
                if (formOverride.scope() == AnimationFormScope.LOCAL
                        && formOverride.points() != null
                        && formOverride.points().length == localPositions.length) {
                    localPositions = formOverride.points().clone();
                }
                eval = new McpPoseStageEvaluators.EvaluatedDrawable(
                        localPositions,
                        formOverride.drawOrder().orElse(eval.drawOrder()),
                        formOverride
                                .opacity()
                                .map(McpPoseStageEvaluators::clamp01)
                                .orElse(eval.opacity()),
                        formOverride.multiplyColor().orElse(eval.multiplyColor()),
                        formOverride.screenColor().orElse(eval.screenColor()));
            }
            float[] transformed = applyDeformerChain(localPositions, drawable.parentDeformerId(), evaluatedDeformers);
            if (formOverride != null
                    && formOverride.scope() == AnimationFormScope.GLOBAL
                    && formOverride.points() != null
                    && formOverride.points().length == transformed.length) {
                transformed = formOverride.points().clone();
            }
            if (hasGlues) {
                modelPositionsByDrawableId.put(drawable.id(), transformed);
            }
            drawableStages.add(new McpPoseStageEvaluators.EvaluatedDrawableStage(drawable, eval, transformed));
        }

        // 4. Apply Glue seam vertex blending in model space.
        if (hasGlues) {
            McpPoseStageEvaluators.applyGlues(compiled.glues(), modelPositionsByDrawableId, resolvedParams);
        }

        // 5. Finalize RenderMeshes with combined Deformer + Part hierarchy visuals and masks.
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>(drawableStages.size());
        final Map<String, McpMeshRasterizer.RenderMesh> meshById =
                hasAliases ? new HashMap<>(drawableStages.size()) : Map.of();
        final Map<String, DrawableNode> drawableNodeById = hasAliases ? new HashMap<>(drawableStages.size()) : Map.of();
        for (McpPoseStageEvaluators.EvaluatedDrawableStage stage : drawableStages) {
            final DrawableNode drawable = stage.node();
            final McpPoseStageEvaluators.EvaluatedDrawable eval = stage.eval();
            final HierarchyVisual visual = combineFullHierarchyVisual(
                    drawable.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    drawable.maskIds(),
                    drawable.invertedMask(),
                    drawable.parentDeformerId(),
                    drawable.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderMesh rm = new McpMeshRasterizer.RenderMesh(
                    drawable.id(),
                    drawable.name(),
                    drawable.parentDeformerId(),
                    eval.drawOrder(),
                    drawable.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    stage.modelPositions(),
                    drawable.uvs(),
                    drawable.indices(),
                    drawable.pixels(),
                    drawable.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            meshes.add(rm);
            if (hasAliases) {
                meshById.put(rm.id(), rm);
                drawableNodeById.put(drawable.id(), drawable);
            }
        }

        // 6. Evaluate ArtPaths.
        final List<McpMeshRasterizer.RenderArtPath> artPaths =
                new ArrayList<>(compiled.activeArtPaths().size());
        final Map<String, McpMeshRasterizer.RenderArtPath> artPathById =
                hasAliases ? new HashMap<>(compiled.activeArtPaths().size()) : Map.of();
        final Map<String, ArtPathNode> artPathNodeById =
                hasAliases ? new HashMap<>(compiled.activeArtPaths().size()) : Map.of();
        for (McpPoseSnapshotCompiler.CompiledArtPath compiledPath : compiled.activeArtPaths()) {
            final ArtPathNode path = compiledPath.node();
            final McpPoseStageEvaluators.EvaluatedArtPath eval =
                    McpPoseStageEvaluators.evaluateArtPath(compiledPath, snapshot, resolvedParams);
            final List<ArtPathPoint> transformedPts = McpPoseStageEvaluators.transformArtPathPoints(
                    eval.points(), path.parentDeformerId(), evaluatedDeformers);
            final HierarchyVisual visual = combineFullHierarchyVisual(
                    path.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    path.maskIds(),
                    path.invertedMask(),
                    path.parentDeformerId(),
                    path.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderArtPath rap = new McpMeshRasterizer.RenderArtPath(
                    path.id(),
                    path.name(),
                    path.parentDeformerId(),
                    eval.drawOrder(),
                    path.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    path.closed(),
                    path.curveType(),
                    transformedPts,
                    path.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            artPaths.add(rap);
            if (hasAliases) {
                artPathById.put(rap.id(), rap);
                artPathNodeById.put(path.id(), path);
            }
        }

        // 7. Evaluate Model Aliases.
        if (hasAliases) {
            McpPoseStageEvaluators.evaluateAliases(
                    compiled.aliases(),
                    snapshot,
                    resolvedParams,
                    evaluatedParts,
                    meshes,
                    artPaths,
                    meshById,
                    artPathById,
                    drawableNodeById,
                    artPathNodeById);
        }

        meshes.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));
        if (!artPaths.isEmpty()) {
            artPaths.sort(Comparator.comparingInt(McpMeshRasterizer.RenderArtPath::drawOrder)
                    .thenComparingInt(McpMeshRasterizer.RenderArtPath::stableOrder));
        }
        final List<McpRasterInspectTypes.DeformerOverlayNode> deformerOverlayNodes =
                buildDeformerOverlayNodes(snapshot, evaluatedDeformers);
        return new EvaluatedScene(
                List.copyOf(meshes), artPaths.isEmpty() ? List.of() : List.copyOf(artPaths), deformerOverlayNodes);
    }

    static List<EvaluatedGeometryMesh> evaluateGeometry(
            final CompiledGeometrySnapshot compiled, final Map<String, Float> poseValues) {
        Objects.requireNonNull(compiled, "compiled");
        Objects.requireNonNull(poseValues, "poseValues");
        if (compiled.drawables().isEmpty()) {
            return List.of();
        }
        final ModelPoseSnapshot snapshot = compiled.snapshot();
        final Map<String, Float> resolvedParams =
                new HashMap<>(Math.max(16, (int) (compiled.parameters().size() / 0.75f) + 1));
        for (ParameterSpec spec : compiled.parameters()) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // 1. Evaluate required ancestor deformers (ordinary keyframes + BlendShapes).
        final Map<String, McpPoseStageEvaluators.EvaluatedDeformer> evaluatedDeformers =
                compiled.deformers().isEmpty()
                        ? Map.of()
                        : new HashMap<>(Math.max(16, (int) (compiled.deformers().size() / 0.75f) + 1));
        for (McpPoseSnapshotCompiler.CompiledDeformer deformer : compiled.deformers()) {
            evaluatedDeformers.put(
                    deformer.node().id(), McpPoseStageEvaluators.evaluateDeformer(deformer, snapshot, resolvedParams));
        }

        // 2. Evaluate required drawables' local vertex positions and apply ancestor deformer chains.
        final boolean hasGlues = !compiled.glues().isEmpty();
        final List<EvaluatedGeometryMesh> meshes =
                new ArrayList<>(compiled.drawables().size());
        final Map<String, float[]> modelPositionsByDrawableId = hasGlues
                ? new HashMap<>(Math.max(16, (int) (compiled.drawables().size() / 0.75f) + 1))
                : Map.of();
        for (McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable : compiled.drawables()) {
            final DrawableNode drawable = compiledDrawable.node();
            final float[] localPositions =
                    McpPoseStageEvaluators.evaluateDrawablePositions(compiledDrawable, snapshot, resolvedParams);
            final float[] transformed =
                    applyDeformerChain(localPositions, drawable.parentDeformerId(), evaluatedDeformers);
            if (hasGlues) {
                modelPositionsByDrawableId.put(drawable.id(), transformed);
            }
            meshes.add(new EvaluatedGeometryMesh(drawable.id(), drawable.name(), transformed, drawable.indices()));
        }

        // 3. Apply filtered Glue seam vertex blending in original snapshot order.
        if (hasGlues) {
            McpPoseStageEvaluators.applyGlues(compiled.glues(), modelPositionsByDrawableId, resolvedParams);
        }

        return List.copyOf(meshes);
    }

    /**
     * Returns deformer chain nodes keyed by deformer ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of deformer ID to chain node
     */
    public static Map<String, McpRasterPickTypes.ChainNode> deformerChainNodes(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, McpRasterPickTypes.ChainNode> nodes =
                new java.util.HashMap<>(snapshot.deformersById().size());
        for (McpSoftwarePoseEvaluator.DeformerNode node :
                snapshot.deformersById().values()) {
            final String kind = node.warpSnapshot() != null
                    ? "warp_deformer"
                    : (node.rotationSnapshot() != null || node.staticRotationForm() != null)
                            ? "rotation_deformer"
                            : "deformer";
            nodes.put(node.id(), new McpRasterPickTypes.ChainNode(node.id(), node.name(), kind));
        }
        return Map.copyOf(nodes);
    }

    /**
     * Returns deformer parent IDs keyed by deformer ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of deformer ID to parent deformer ID
     */
    public static Map<String, String> deformerParentIds(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, String> parents =
                new java.util.HashMap<>(snapshot.deformersById().size());
        for (McpSoftwarePoseEvaluator.DeformerNode node :
                snapshot.deformersById().values()) {
            if (node.parentDeformerId() != null) {
                parents.put(node.id(), node.parentDeformerId());
            }
        }
        return Map.copyOf(parents);
    }

    /**
     * Returns part chain nodes keyed by part ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of part ID to chain node
     */
    public static Map<String, McpRasterPickTypes.ChainNode> partChainNodes(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, McpRasterPickTypes.ChainNode> nodes =
                new java.util.HashMap<>(snapshot.partsById().size());
        for (McpSoftwarePoseEvaluator.PartNode node : snapshot.partsById().values()) {
            nodes.put(node.id(), new McpRasterPickTypes.ChainNode(node.id(), node.name(), null));
        }
        return Map.copyOf(nodes);
    }

    /**
     * Returns part parent IDs keyed by part ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of part ID to parent part ID
     */
    public static Map<String, String> partParentIds(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, String> parents =
                new java.util.HashMap<>(snapshot.partsById().size());
        for (McpSoftwarePoseEvaluator.PartNode node : snapshot.partsById().values()) {
            if (node.parentPartId() != null) {
                parents.put(node.id(), node.parentPartId());
            }
        }
        return Map.copyOf(parents);
    }

    /**
     * Resolves mixed ArtMesh, Deformer, Part, and Alias target IDs for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @param targetIds requested target IDs (empty or {@code null} means unfiltered)
     * @return resolved set of target ArtMesh IDs, or {@code null} when unfiltered
     */
    public static java.util.Set<String> resolvePickTargetArtMeshIds(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final List<String> targetIds) {
        if (targetIds == null || targetIds.isEmpty()) {
            return null;
        }
        final java.util.Set<String> knownDrawables =
                new java.util.HashSet<>(snapshot.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : snapshot.drawables()) {
            knownDrawables.add(node.id());
        }
        final Map<String, dev.turboism.sdk.cubism.model.ModelObjectReference> rawAliasById =
                new java.util.HashMap<>(snapshot.aliases().size());
        for (McpSoftwarePoseEvaluator.AliasNode alias : snapshot.aliases()) {
            if (alias.referenceObject() != null) {
                rawAliasById.put(alias.id(), alias.referenceObject());
            }
        }
        final List<String> artMeshIds = new java.util.ArrayList<>();
        final List<String> deformerIds = new java.util.ArrayList<>();
        final List<String> partIds = new java.util.ArrayList<>();
        for (String rawId : targetIds) {
            dev.turboism.sdk.cubism.model.ModelObjectReference ref = rawAliasById.get(rawId);
            if (ref != null) {
                final java.util.Set<String> visited = new java.util.LinkedHashSet<>();
                visited.add(rawId);
                while (ref != null && ref.kind() == dev.turboism.sdk.cubism.model.ModelObjectKind.ALIAS) {
                    if (!visited.add(ref.id())) {
                        ref = null;
                        break;
                    }
                    ref = rawAliasById.get(ref.id());
                }
            }
            if (ref != null) {
                switch (ref.kind()) {
                    case ART_MESH -> artMeshIds.add(ref.id());
                    case WARP_DEFORMER, ROTATION_DEFORMER -> deformerIds.add(ref.id());
                    case PART -> partIds.add(ref.id());
                    default -> {
                        // Non-mesh alias target ignored.
                    }
                }
            } else if (knownDrawables.contains(rawId)) {
                artMeshIds.add(rawId);
            } else if (snapshot.deformersById().containsKey(rawId)) {
                deformerIds.add(rawId);
            } else if (snapshot.partsById().containsKey(rawId)) {
                partIds.add(rawId);
            } else {
                throw new java.util.NoSuchElementException("Target ID not found: " + rawId);
            }
        }
        return snapshot.resolveTargetArtMeshIds(artMeshIds, deformerIds, partIds, true, true);
    }
}
