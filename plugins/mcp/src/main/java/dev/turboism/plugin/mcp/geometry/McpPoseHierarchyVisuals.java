package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator.*;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Deformer chain application and hierarchy visibility/color/mask propagation for {@link McpSoftwarePoseEvaluator}. */
final class McpPoseHierarchyVisuals {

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
}
