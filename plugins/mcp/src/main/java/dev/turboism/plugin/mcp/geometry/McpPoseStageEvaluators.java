package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator.*;

import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Staged node evaluators (Part, Drawable, Deformer, Glue, ArtPath, Alias) for {@link McpSoftwarePoseEvaluator}. */
final class McpPoseStageEvaluators {

    private static final int MAX_DEFORMER_DEPTH = 128;

    private McpPoseStageEvaluators() {}

    static DrawableFormOverride lookupFormOverride(
            final Map<String, DrawableFormOverride> formOverrides, final DrawableNode drawable) {
        if (formOverrides.isEmpty()) {
            return null;
        }
        if (drawable.guid() != null && !drawable.guid().isBlank()) {
            final DrawableFormOverride byGuid = formOverrides.get(drawable.guid());
            if (byGuid != null) {
                return byGuid;
            }
        }
        return formOverrides.get(drawable.id());
    }

    // ---- Part evaluation ----

    record EvaluatedPart(
            String id,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertClippingMask) {}

    static EvaluatedPart evaluatePart(
            final McpPoseSnapshotCompiler.CompiledPart compiledPart,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final PartNode node = compiledPart.node();
        final PartAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedPart(
                    node.id(),
                    node.parentPartId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    node.maskIds(),
                    node.invertClippingMask());
        }

        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        final var grid = compiledPart.grid();
        if (grid == null) {
            final PartAuthoringSnapshot.Form f = snap.forms().get(0);
            opacity = f.opacity();
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.WeightedForm<PartAuthoringSnapshot.Form>> weighted =
                    McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
            if (!weighted.isEmpty()) {
                double accOp = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final PartAuthoringSnapshot.Form f = wf.form();
                    accOp += w * f.opacity();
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
                opacity = accOp;
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply Part BlendShape morph keys.
        if (!snap.morphKeys().isEmpty()) {
            final Map<String, PartAuthoringSnapshot.Form> formByGuid = compiledPart.formByGuid();
            final List<McpSoftwareInterpolation.MorphEntry<PartAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (PartAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final PartAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
                opacity += c.weight() * (c.form().opacity() - baseOp);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        c.weight(),
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        c.weight(),
                        scrDelta);
            }
            multiply = McpPoseHierarchyVisuals.applyColorDelta(multiply, mulDelta, 1.0F);
            screen = McpPoseHierarchyVisuals.applyColorDelta(screen, scrDelta, 0.0F);
        }

        return new EvaluatedPart(
                node.id(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                node.maskIds(),
                node.invertClippingMask());
    }

    // ---- Drawable evaluation ----

    record EvaluatedDrawable(float[] positions, int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    record EvaluatedDrawableStage(DrawableNode node, EvaluatedDrawable eval, float[] modelPositions) {}

    static EvaluatedDrawable evaluateDrawable(
            final McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final DrawableNode node = compiledDrawable.node();
        final ArtMeshAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedDrawable(
                    node.baselinePositions().clone(),
                    node.drawOrder(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor());
        }

        float[] positions;
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        final var grid = compiledDrawable.grid();
        if (grid == null) {
            final ArtMeshAuthoringSnapshot.Form form = snap.forms().get(0);
            positions = McpPoseSnapshotCapture.pointsToFloats(form.positions());
            drawOrder = form.drawOrder();
            opacity = form.opacity().map(McpPoseStageEvaluators::clamp01).orElse(node.opacity());
            multiply = form.multiplyColor().orElse(multiply);
            screen = form.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.WeightedForm<ArtMeshAuthoringSnapshot.Form>> weighted =
                    McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
            if (weighted.isEmpty()) {
                positions = node.baselinePositions().clone();
            } else {
                final boolean hasEllipse = grid.hasEllipse();
                final float[] ellipsePts = hasEllipse
                        ? McpSoftwareInterpolation.interpolateCompiledPointGrid(
                                grid, ArtMeshAuthoringSnapshot.Form::positions, params)
                        : null;
                final int vertCount = weighted.get(0).form().positions().size();
                final double[] accPts = ellipsePts == null ? new double[vertCount * 2] : null;
                double accDrawOrder = 0.0;
                double accOpacity = 0.0, opacityWeight = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final ArtMeshAuthoringSnapshot.Form f = wf.form();
                    if (accPts != null) {
                        final List<Point2> pts = f.positions();
                        for (int i = 0; i < vertCount; i++) {
                            final Point2 p = pts.get(i);
                            accPts[i * 2] += w * p.x();
                            accPts[i * 2 + 1] += w * p.y();
                        }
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
                if (ellipsePts != null) {
                    positions = ellipsePts;
                } else {
                    positions = new float[accPts.length];
                    for (int i = 0; i < accPts.length; i++) {
                        positions[i] = (float) accPts[i];
                    }
                }
                drawOrder = (int) Math.round(accDrawOrder);
                if (Math.abs(opacityWeight) > 1.0e-9) {
                    opacity = accOpacity / opacityWeight;
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply ArtMesh BlendShape morph keys additively.
        if (!snap.morphKeys().isEmpty()) {
            final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid = compiledDrawable.formByGuid();
            final List<McpSoftwareInterpolation.MorphEntry<ArtMeshAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (ArtMeshAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final ArtMeshAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double w = c.weight();
                final List<Point2> formPts = c.form().positions();
                final List<Point2> basePts = c.baseForm() != null ? c.baseForm().positions() : null;
                final int vCount = Math.min(positions.length / 2, formPts.size());
                for (int v = 0; v < vCount; v++) {
                    final Point2 fp = formPts.get(v);
                    final float bx = (basePts != null && v < basePts.size())
                            ? basePts.get(v).x()
                            : 0.0F;
                    final float by = (basePts != null && v < basePts.size())
                            ? basePts.get(v).y()
                            : 0.0F;
                    positions[v * 2] += (float) (w * (fp.x() - bx));
                    positions[v * 2 + 1] += (float) (w * (fp.y() - by));
                }
                if (c.form().opacity().isPresent()) {
                    final double baseOp = c.baseForm() != null
                            ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                            : 0.0;
                    opacity += w * (c.form().opacity().get() - baseOp);
                }
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        w,
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        w,
                        scrDelta);
            }
            multiply = McpPoseHierarchyVisuals.applyColorDelta(multiply, mulDelta, 1.0F);
            screen = McpPoseHierarchyVisuals.applyColorDelta(screen, scrDelta, 0.0F);
        }

        return new EvaluatedDrawable(positions, drawOrder, clamp01((float) opacity), multiply, screen);
    }

    static float[] evaluateDrawablePositions(
            final McpPoseSnapshotCompiler.CompiledDrawable compiledDrawable,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final DrawableNode node = compiledDrawable.node();
        final ArtMeshAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return node.baselinePositions() == null
                    ? new float[0]
                    : node.baselinePositions().clone();
        }

        final float[] positions;
        final var grid = compiledDrawable.grid();
        if (grid == null) {
            final ArtMeshAuthoringSnapshot.Form form = snap.forms().get(0);
            positions = McpPoseSnapshotCapture.pointsToFloats(form.positions());
        } else {
            final List<McpSoftwareInterpolation.WeightedForm<ArtMeshAuthoringSnapshot.Form>> weighted =
                    McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
            if (weighted.isEmpty()) {
                positions = node.baselinePositions() == null
                        ? new float[0]
                        : node.baselinePositions().clone();
            } else if (grid.hasEllipse()) {
                positions = McpSoftwareInterpolation.interpolateCompiledPointGrid(
                        grid, ArtMeshAuthoringSnapshot.Form::positions, params);
            } else {
                final int vertCount = weighted.get(0).form().positions().size();
                final double[] accPts = new double[vertCount * 2];
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final List<Point2> pts = wf.form().positions();
                    for (int i = 0; i < vertCount; i++) {
                        final Point2 p = pts.get(i);
                        accPts[i * 2] += w * p.x();
                        accPts[i * 2 + 1] += w * p.y();
                    }
                }
                positions = new float[accPts.length];
                for (int i = 0; i < accPts.length; i++) {
                    positions[i] = (float) accPts[i];
                }
            }
        }

        // Apply ArtMesh BlendShape morph keys additively.
        if (!snap.morphKeys().isEmpty()) {
            final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid = compiledDrawable.formByGuid();
            final List<McpSoftwareInterpolation.MorphEntry<ArtMeshAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (ArtMeshAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final ArtMeshAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            for (var c : contribs) {
                final double w = c.weight();
                final List<Point2> formPts = c.form().positions();
                final List<Point2> basePts = c.baseForm() != null ? c.baseForm().positions() : null;
                final int vCount = Math.min(positions.length / 2, formPts.size());
                for (int v = 0; v < vCount; v++) {
                    final Point2 fp = formPts.get(v);
                    final float bx = (basePts != null && v < basePts.size())
                            ? basePts.get(v).x()
                            : 0.0F;
                    final float by = (basePts != null && v < basePts.size())
                            ? basePts.get(v).y()
                            : 0.0F;
                    positions[v * 2] += (float) (w * (fp.x() - bx));
                    positions[v * 2 + 1] += (float) (w * (fp.y() - by));
                }
            }
        }

        return positions;
    }

    // ---- Deformer evaluation ----

    record EvaluatedDeformer(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            int warpRows,
            int warpColumns,
            float[] warpControlPoints,
            RotationDeformerForm rotationForm) {}

    static EvaluatedDeformer evaluateDeformer(
            final McpPoseSnapshotCompiler.CompiledDeformer compiledDeformer,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final DeformerNode node = compiledDeformer.node();
        if (node.warpSnapshot() != null || node.warpMorphSnapshot() != null) {
            return evaluateWarpDeformer(
                    node, node.warpSnapshot(), compiledDeformer.warpGrid(), node.warpMorphSnapshot(), snapshot, params);
        }
        if (node.rotationSnapshot() != null || node.rotationMorphSnapshot() != null) {
            return evaluateRotationDeformer(
                    node,
                    node.rotationSnapshot(),
                    compiledDeformer.rotationGrid(),
                    node.rotationMorphSnapshot(),
                    snapshot,
                    params);
        }
        return new EvaluatedDeformer(
                node.id(),
                node.name(),
                node.parentDeformerId(),
                node.parentPartId(),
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
            final McpSoftwareInterpolation.CompiledKeyformGrid<WarpAuthoringSnapshot.Form> grid,
            final WarpMorphSnapshot morphSnap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        int rows = snap != null ? snap.rows() : 0;
        int cols = snap != null ? snap.columns() : 0;
        float[] controlPoints = null;
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap != null && !snap.forms().isEmpty()) {
            if (grid == null) {
                final WarpAuthoringSnapshot.Form f = snap.forms().get(0);
                controlPoints = McpPoseSnapshotCapture.pointsToFloats(f.controlPoints());
                opacity = f.opacity().map(McpPoseStageEvaluators::clamp01).orElse(node.opacity());
                multiply = f.multiplyColor().orElse(multiply);
                screen = f.screenColor().orElse(screen);
            } else {
                final List<McpSoftwareInterpolation.WeightedForm<WarpAuthoringSnapshot.Form>> weighted =
                        McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
                if (weighted.isEmpty()) {
                    controlPoints = McpPoseSnapshotCapture.pointsToFloats(
                            snap.forms().get(0).controlPoints());
                } else {
                    final boolean hasEllipse = grid.hasEllipse();
                    final float[] ellipsePts = hasEllipse
                            ? McpSoftwareInterpolation.interpolateCompiledPointGrid(
                                    grid, WarpAuthoringSnapshot.Form::controlPoints, params)
                            : null;
                    final int count = weighted.get(0).form().controlPoints().size();
                    final double[] accPts = ellipsePts == null ? new double[count * 2] : null;
                    double accOpacity = 0.0, opacityWeight = 0.0;
                    double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                    double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                    for (var wf : weighted) {
                        final double w = wf.weight();
                        final WarpAuthoringSnapshot.Form f = wf.form();
                        if (accPts != null) {
                            final List<Point2> pts = f.controlPoints();
                            for (int i = 0; i < count; i++) {
                                final Point2 p = pts.get(i);
                                accPts[i * 2] += w * p.x();
                                accPts[i * 2 + 1] += w * p.y();
                            }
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
                    if (ellipsePts != null) {
                        controlPoints = ellipsePts;
                    } else {
                        controlPoints = new float[accPts.length];
                        for (int i = 0; i < accPts.length; i++) {
                            controlPoints[i] = (float) accPts[i];
                        }
                    }
                    if (Math.abs(opacityWeight) > 1.0e-9) {
                        opacity = accOpacity / opacityWeight;
                    }
                    if (Math.abs(mulW) > 1.0e-9) {
                        multiply = new Color(
                                clamp01((float) (mulR / mulW)),
                                clamp01((float) (mulG / mulW)),
                                clamp01((float) (mulB / mulW)),
                                1.0F);
                    }
                    if (Math.abs(scrW) > 1.0e-9) {
                        screen = new Color(
                                clamp01((float) (scrR / scrW)),
                                clamp01((float) (scrG / scrW)),
                                clamp01((float) (scrB / scrW)),
                                1.0F);
                    }
                }
            }
        }

        // Apply WarpDeformer BlendShape morph keys additively.
        if (morphSnap != null && !morphSnap.keys().isEmpty()) {
            if (controlPoints == null) {
                controlPoints =
                        McpPoseSnapshotCapture.pointsToFloats(morphSnap.base().controlPoints());
                opacity = morphSnap.base().opacity();
            }
            if ((rows <= 0 || cols <= 0) && controlPoints != null && controlPoints.length >= 8) {
                final int pointCount = controlPoints.length / 2;
                final int side = (int) Math.round(Math.sqrt(pointCount));
                if (side >= 2 && side * side == pointCount) {
                    rows = side - 1;
                    cols = side - 1;
                }
            }
            final List<McpSoftwareInterpolation.MorphEntry<WarpMorphSnapshot.Form>> entries =
                    new ArrayList<>(morphSnap.keys().size());
            for (WarpMorphSnapshot.Key k : morphSnap.keys()) {
                entries.add(new McpSoftwareInterpolation.MorphEntry<>(
                        k.parameterGuid(), Optional.of(k.keyValue()), k.form()));
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, morphSnap.base(), snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            for (var c : contribs) {
                final double w = c.weight();
                final List<Point2> formPts = c.form().controlPoints();
                final List<Point2> basePts = c.baseForm().controlPoints();
                final int count = Math.min(controlPoints.length / 2, Math.min(formPts.size(), basePts.size()));
                for (int i = 0; i < count; i++) {
                    controlPoints[i * 2] +=
                            (float) (w * (formPts.get(i).x() - basePts.get(i).x()));
                    controlPoints[i * 2 + 1] +=
                            (float) (w * (formPts.get(i).y() - basePts.get(i).y()));
                }
                opacity += w * (c.form().opacity() - c.baseForm().opacity());
            }
        }

        return new EvaluatedDeformer(
                node.id(),
                node.name(),
                node.parentDeformerId(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                rows,
                cols,
                controlPoints,
                null);
    }

    private static EvaluatedDeformer evaluateRotationDeformer(
            final DeformerNode node,
            final RotationAuthoringSnapshot snap,
            final McpSoftwareInterpolation.CompiledKeyformGrid<RotationAuthoringSnapshot.Form> grid,
            final RotationMorphSnapshot morphSnap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        RotationDeformerForm baseForm = node.staticRotationForm();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap != null && !snap.forms().isEmpty()) {
            if (grid == null) {
                final RotationAuthoringSnapshot.Form f = snap.forms().get(0);
                baseForm = f.value();
                opacity = f.opacity().map(McpPoseStageEvaluators::clamp01).orElse(node.opacity());
                multiply = f.multiplyColor().orElse(multiply);
                screen = f.screenColor().orElse(screen);
            } else {
                final List<McpSoftwareInterpolation.WeightedForm<RotationAuthoringSnapshot.Form>> weighted =
                        McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
                if (weighted.isEmpty()) {
                    baseForm = snap.forms().get(0).value();
                } else {
                    double angle = 0.0, originX = 0.0, originY = 0.0, scale = 0.0;
                    double accOpacity = 0.0, opacityWeight = 0.0;
                    double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                    double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                    double dominantWeight = -1.0;
                    boolean reflectedX = false, reflectedY = false;
                    for (var wf : weighted) {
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
                    baseForm = new RotationDeformerForm(
                            (float) angle,
                            (float) originX,
                            (float) originY,
                            (float) Math.max(1.0e-5, scale),
                            reflectedX,
                            reflectedY);
                    if (Math.abs(opacityWeight) > 1.0e-9) {
                        opacity = accOpacity / opacityWeight;
                    }
                    if (Math.abs(mulW) > 1.0e-9) {
                        multiply = new Color(
                                clamp01((float) (mulR / mulW)),
                                clamp01((float) (mulG / mulW)),
                                clamp01((float) (mulB / mulW)),
                                1.0F);
                    }
                    if (Math.abs(scrW) > 1.0e-9) {
                        screen = new Color(
                                clamp01((float) (scrR / scrW)),
                                clamp01((float) (scrG / scrW)),
                                clamp01((float) (scrB / scrW)),
                                1.0F);
                    }
                }
            }
        }

        // Apply RotationDeformer BlendShape morph keys additively.
        if (morphSnap != null && !morphSnap.keys().isEmpty()) {
            if (baseForm == null) {
                baseForm = morphSnap.base().form();
                opacity = morphSnap.base().opacity();
            }
            double angle = baseForm.angle();
            double originX = baseForm.originX();
            double originY = baseForm.originY();
            double scale = baseForm.scale();
            final List<McpSoftwareInterpolation.MorphEntry<RotationMorphSnapshot.Form>> entries =
                    new ArrayList<>(morphSnap.keys().size());
            for (RotationMorphSnapshot.Key k : morphSnap.keys()) {
                entries.add(new McpSoftwareInterpolation.MorphEntry<>(
                        k.parameterGuid(), Optional.of(k.keyValue()), k.form()));
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, morphSnap.base(), snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            for (var c : contribs) {
                final double w = c.weight();
                final RotationDeformerForm ff = c.form().form();
                final RotationDeformerForm bf = c.baseForm().form();
                angle += w * (ff.angle() - bf.angle());
                originX += w * (ff.originX() - bf.originX());
                originY += w * (ff.originY() - bf.originY());
                scale += w * (ff.scale() - bf.scale());
                opacity += w * (c.form().opacity() - c.baseForm().opacity());
            }
            baseForm = new RotationDeformerForm(
                    (float) angle,
                    (float) originX,
                    (float) originY,
                    (float) Math.max(1.0e-5, scale),
                    baseForm.reflectedX(),
                    baseForm.reflectedY());
        }

        return new EvaluatedDeformer(
                node.id(),
                node.name(),
                node.parentDeformerId(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                0,
                0,
                null,
                baseForm);
    }

    // ---- Glue seam vertex blending ----

    static void applyGlues(
            final List<McpPoseSnapshotCompiler.CompiledGlue> glues,
            final Map<String, float[]> modelPositionsByDrawableId,
            final Map<String, Float> params) {
        for (McpPoseSnapshotCompiler.CompiledGlue compiledGlue : glues) {
            final GlueNode glue = compiledGlue.node();
            if (glue.vertexBindings().isEmpty()) {
                continue;
            }
            final float[] posA = modelPositionsByDrawableId.get(glue.drawableAId());
            final float[] posB = modelPositionsByDrawableId.get(glue.drawableBId());
            if (posA == null || posB == null) {
                continue;
            }
            final float intensity = evaluateGlueIntensity(compiledGlue, params);
            if (intensity <= 0.0F) {
                continue;
            }
            final int countA = posA.length / 2;
            final int countB = posB.length / 2;
            for (GlueVertexBinding b : glue.vertexBindings()) {
                final int ia = b.vertexIndexA();
                final int ib = b.vertexIndexB();
                if (ia < 0 || ib < 0 || ia >= countA || ib >= countB) {
                    continue;
                }
                final double ax = posA[ia * 2];
                final double ay = posA[ia * 2 + 1];
                final double bx = posB[ib * 2];
                final double by = posB[ib * 2 + 1];
                final double wSum = (double) b.weightA() + (double) b.weightB();
                final double wa = wSum > 1.0e-6 ? b.weightA() / wSum : 0.5;
                final double wb = wSum > 1.0e-6 ? b.weightB() / wSum : 0.5;
                final double targetX = wa * ax + wb * bx;
                final double targetY = wa * ay + wb * by;
                posA[ia * 2] = (float) (ax + intensity * (targetX - ax));
                posA[ia * 2 + 1] = (float) (ay + intensity * (targetY - ay));
                posB[ib * 2] = (float) (bx + intensity * (targetX - bx));
                posB[ib * 2 + 1] = (float) (by + intensity * (targetY - by));
            }
        }
    }

    private static float evaluateGlueIntensity(
            final McpPoseSnapshotCompiler.CompiledGlue compiledGlue, final Map<String, Float> params) {
        final GlueNode glue = compiledGlue.node();
        final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return glue.baselineIntensity();
        }
        final var grid = compiledGlue.grid();
        if (grid == null) {
            return clamp01(snap.forms().get(0).intensity());
        }
        final var weighted = McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
        if (weighted.isEmpty()) {
            return glue.baselineIntensity();
        }
        double acc = 0.0;
        for (var wf : weighted) {
            acc += wf.weight() * wf.form().intensity();
        }
        return clamp01((float) acc);
    }

    // ---- ArtPath evaluation ----

    record EvaluatedArtPath(
            List<ArtPathPoint> points, int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    static EvaluatedArtPath evaluateArtPath(
            final McpPoseSnapshotCompiler.CompiledArtPath compiledPath,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final ArtPathNode node = compiledPath.node();
        final ArtPathAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedArtPath(
                    node.baselinePoints(), node.drawOrder(), node.opacity(), node.multiplyColor(), node.screenColor());
        }

        List<ArtPathPoint> basePoints;
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        final var grid = compiledPath.grid();
        if (grid == null) {
            final ArtPathAuthoringSnapshot.Form f = snap.forms().get(0);
            basePoints = f.controlPoints();
            drawOrder = f.drawOrder();
            opacity = f.opacity().map(McpPoseStageEvaluators::clamp01).orElse(node.opacity());
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final var weighted = McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
            if (weighted.isEmpty()) {
                basePoints = node.baselinePoints();
            } else {
                final float[] ellipseCoords = grid.hasEllipse()
                        ? McpSoftwareInterpolation.interpolateCompiledPointGrid(
                                grid,
                                f -> f.controlPoints().stream()
                                        .map(ArtPathPoint::position)
                                        .toList(),
                                params)
                        : null;
                final ArtPathAuthoringSnapshot.Form templateForm =
                        weighted.get(0).form();
                final int ptCount = templateForm.controlPoints().size();
                final double[] xs = ellipseCoords == null ? new double[ptCount] : null;
                final double[] ys = ellipseCoords == null ? new double[ptCount] : null;
                final double[] widths = new double[ptCount];
                final double[] ptOpacities = new double[ptCount];
                final double[] ptR = new double[ptCount];
                final double[] ptG = new double[ptCount];
                final double[] ptB = new double[ptCount];
                final double[] ptA = new double[ptCount];
                double accDrawOrder = 0.0;
                double accOpacity = 0.0, opacityWeight = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final ArtPathAuthoringSnapshot.Form f = wf.form();
                    accDrawOrder += w * f.drawOrder();
                    final int n = Math.min(ptCount, f.controlPoints().size());
                    for (int i = 0; i < n; i++) {
                        final ArtPathPoint p = f.controlPoints().get(i);
                        if (xs != null) {
                            xs[i] += w * p.position().x();
                            ys[i] += w * p.position().y();
                        }
                        widths[i] += w * p.width();
                        ptOpacities[i] += w * p.opacity();
                        ptR[i] += w * p.color().red();
                        ptG[i] += w * p.color().green();
                        ptB[i] += w * p.color().blue();
                        ptA[i] += w * p.color().alpha();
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
                final List<ArtPathPoint> pts = new ArrayList<>(ptCount);
                for (int i = 0; i < ptCount; i++) {
                    final ArtPathPoint tpl = templateForm.controlPoints().get(i);
                    final Point2 pos = ellipseCoords != null
                            ? new Point2(ellipseCoords[i * 2], ellipseCoords[i * 2 + 1])
                            : new Point2((float) xs[i], (float) ys[i]);
                    pts.add(new ArtPathPoint(
                            tpl.pointId(),
                            pos,
                            Math.max(0.0F, (float) widths[i]),
                            clamp01((float) ptOpacities[i]),
                            new Color(
                                    clamp01((float) ptR[i]),
                                    clamp01((float) ptG[i]),
                                    clamp01((float) ptB[i]),
                                    clamp01((float) ptA[i])),
                            tpl.corner()));
                }
                basePoints = pts;
                drawOrder = (int) Math.round(accDrawOrder);
                if (Math.abs(opacityWeight) > 1.0e-9) {
                    opacity = accOpacity / opacityWeight;
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply ArtPath BlendShape morph keys.
        if (!snap.morphKeys().isEmpty() && !basePoints.isEmpty()) {
            final Map<String, ArtPathAuthoringSnapshot.Form> formByGuid = compiledPath.formByGuid();
            final List<McpSoftwareInterpolation.MorphEntry<ArtPathAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (ArtPathAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final ArtPathAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            if (!contribs.isEmpty()) {
                final int n = basePoints.size();
                final double[] xs = new double[n];
                final double[] ys = new double[n];
                final double[] ws = new double[n];
                final double[] ops = new double[n];
                for (int i = 0; i < n; i++) {
                    final ArtPathPoint p = basePoints.get(i);
                    xs[i] = p.position().x();
                    ys[i] = p.position().y();
                    ws[i] = p.width();
                    ops[i] = p.opacity();
                }
                final double[] mulDelta = new double[3];
                final double[] scrDelta = new double[3];
                for (var c : contribs) {
                    final double w = c.weight();
                    final List<ArtPathPoint> fp = c.form().controlPoints();
                    final List<ArtPathPoint> bp =
                            c.baseForm() != null ? c.baseForm().controlPoints() : null;
                    final int count = Math.min(n, fp.size());
                    for (int i = 0; i < count; i++) {
                        final ArtPathPoint fpt = fp.get(i);
                        final ArtPathPoint bpt = (bp != null && i < bp.size()) ? bp.get(i) : null;
                        xs[i] += w
                                * (fpt.position().x()
                                        - (bpt != null ? bpt.position().x() : 0.0));
                        ys[i] += w
                                * (fpt.position().y()
                                        - (bpt != null ? bpt.position().y() : 0.0));
                        ws[i] += w * (fpt.width() - (bpt != null ? bpt.width() : 0.0));
                        ops[i] += w * (fpt.opacity() - (bpt != null ? bpt.opacity() : 0.0));
                    }
                    if (c.form().opacity().isPresent()) {
                        final double baseOp = c.baseForm() != null
                                ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                                : 0.0;
                        opacity += w * (c.form().opacity().get() - baseOp);
                    }
                    McpSoftwareInterpolation.accumulateColorDelta(
                            c.form().multiplyColor(),
                            c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                            w,
                            mulDelta);
                    McpSoftwareInterpolation.accumulateColorDelta(
                            c.form().screenColor(),
                            c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                            w,
                            scrDelta);
                }
                final List<ArtPathPoint> morphed = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    final ArtPathPoint orig = basePoints.get(i);
                    morphed.add(new ArtPathPoint(
                            orig.pointId(),
                            new Point2((float) xs[i], (float) ys[i]),
                            Math.max(0.0F, (float) ws[i]),
                            clamp01((float) ops[i]),
                            orig.color(),
                            orig.corner()));
                }
                basePoints = morphed;
                multiply = McpPoseHierarchyVisuals.applyColorDelta(multiply, mulDelta, 1.0F);
                screen = McpPoseHierarchyVisuals.applyColorDelta(screen, scrDelta, 0.0F);
            }
        }

        return new EvaluatedArtPath(basePoints, drawOrder, clamp01((float) opacity), multiply, screen);
    }

    static List<ArtPathPoint> transformArtPathPoints(
            final List<ArtPathPoint> points,
            final String parentDeformerId,
            final Map<String, EvaluatedDeformer> deformers) {
        if (parentDeformerId == null || points.isEmpty()) {
            return points;
        }
        final float[] raw = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            raw[i * 2] = points.get(i).position().x();
            raw[i * 2 + 1] = points.get(i).position().y();
        }
        final float[] transformed = McpPoseHierarchyVisuals.applyDeformerChain(raw, parentDeformerId, deformers);
        final List<ArtPathPoint> out = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            final ArtPathPoint p = points.get(i);
            out.add(new ArtPathPoint(
                    p.pointId(),
                    new Point2(transformed[i * 2], transformed[i * 2 + 1]),
                    p.width(),
                    p.opacity(),
                    p.color(),
                    p.corner()));
        }
        return out;
    }

    // ---- Model Alias evaluation ----

    static void evaluateAliases(
            final List<McpPoseSnapshotCompiler.CompiledAlias> compiledAliases,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params,
            final Map<String, EvaluatedPart> evaluatedParts,
            final List<McpMeshRasterizer.RenderMesh> meshes,
            final List<McpMeshRasterizer.RenderArtPath> artPaths,
            final Map<String, McpMeshRasterizer.RenderMesh> meshById,
            final Map<String, McpMeshRasterizer.RenderArtPath> artPathById,
            final Map<String, DrawableNode> drawableNodeById,
            final Map<String, ArtPathNode> artPathNodeById) {
        final Map<String, AliasNode> aliasById = new HashMap<>(compiledAliases.size());
        for (McpPoseSnapshotCompiler.CompiledAlias ca : compiledAliases) {
            aliasById.put(ca.node().id(), ca.node());
        }

        for (McpPoseSnapshotCompiler.CompiledAlias compiledAlias : compiledAliases) {
            final AliasNode alias = compiledAlias.node();
            if (alias.circulated() || alias.referenceObject() == null || !alias.visibleInHierarchy()) {
                continue;
            }
            // Follow alias-to-alias chains safely without cycles.
            ModelObjectReference resolved = alias.referenceObject();
            final Set<String> visitedAliases = new HashSet<>();
            visitedAliases.add(alias.id());
            while (resolved != null && resolved.kind() == ModelObjectKind.ALIAS) {
                if (!visitedAliases.add(resolved.id())) {
                    resolved = null;
                    break;
                }
                final AliasNode next = aliasById.get(resolved.id());
                if (next == null || next.circulated()) {
                    resolved = null;
                    break;
                }
                resolved = next.referenceObject();
            }
            if (resolved == null) {
                continue;
            }

            final EvaluatedAlias eval = evaluateAliasVisual(compiledAlias, snapshot, params);
            final McpPoseHierarchyVisuals.HierarchyVisual aliasVisual =
                    McpPoseHierarchyVisuals.combinePartHierarchyVisual(
                            alias.visibleInHierarchy(),
                            eval.opacity(),
                            eval.multiplyColor(),
                            eval.screenColor(),
                            alias.maskIds(),
                            alias.invertedMask(),
                            alias.parentPartId(),
                            evaluatedParts);
            if (!aliasVisual.visible() || aliasVisual.opacity() <= 0.0F) {
                continue;
            }

            if (resolved.kind() == ModelObjectKind.ART_MESH) {
                final McpMeshRasterizer.RenderMesh target = meshById.get(resolved.id());
                if (target != null) {
                    meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                }
            } else if (resolved.kind() == ModelObjectKind.ART_PATH) {
                final McpMeshRasterizer.RenderArtPath target = artPathById.get(resolved.id());
                if (target != null) {
                    artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                }
            } else if (resolved.kind() == ModelObjectKind.PART) {
                final String targetPartId = resolved.id();
                for (Map.Entry<String, DrawableNode> entry : drawableNodeById.entrySet()) {
                    if (isUnderPart(entry.getValue().parentPartId(), targetPartId, snapshot.partsById())) {
                        final McpMeshRasterizer.RenderMesh target = meshById.get(entry.getKey());
                        if (target != null) {
                            meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
                for (Map.Entry<String, ArtPathNode> entry : artPathNodeById.entrySet()) {
                    if (isUnderPart(entry.getValue().parentPartId(), targetPartId, snapshot.partsById())) {
                        final McpMeshRasterizer.RenderArtPath target = artPathById.get(entry.getKey());
                        if (target != null) {
                            artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
            } else if (resolved.kind() == ModelObjectKind.WARP_DEFORMER
                    || resolved.kind() == ModelObjectKind.ROTATION_DEFORMER) {
                final String targetDefId = resolved.id();
                for (Map.Entry<String, DrawableNode> entry : drawableNodeById.entrySet()) {
                    if (isUnderDeformer(entry.getValue().parentDeformerId(), targetDefId, snapshot.deformersById())) {
                        final McpMeshRasterizer.RenderMesh target = meshById.get(entry.getKey());
                        if (target != null) {
                            meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
                for (Map.Entry<String, ArtPathNode> entry : artPathNodeById.entrySet()) {
                    if (isUnderDeformer(entry.getValue().parentDeformerId(), targetDefId, snapshot.deformersById())) {
                        final McpMeshRasterizer.RenderArtPath target = artPathById.get(entry.getKey());
                        if (target != null) {
                            artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
            }
        }
    }

    record EvaluatedAlias(int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    private static EvaluatedAlias evaluateAliasVisual(
            final McpPoseSnapshotCompiler.CompiledAlias compiledAlias,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        final AliasNode node = compiledAlias.node();
        final AliasAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedAlias(node.drawOrder(), node.opacity(), node.multiplyColor(), node.screenColor());
        }
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        final var grid = compiledAlias.grid();
        if (grid == null) {
            final AliasAuthoringSnapshot.Form f = snap.forms().get(0);
            opacity = f.opacity();
            drawOrder = f.drawOrder().orElse(drawOrder);
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final var weighted = McpSoftwareInterpolation.interpolateCompiledGridWeights(grid, params);
            if (!weighted.isEmpty()) {
                double accOp = 0.0;
                double accDraw = 0.0, drawW = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final AliasAuthoringSnapshot.Form f = wf.form();
                    accOp += w * f.opacity();
                    if (f.drawOrder().isPresent()) {
                        accDraw += w * f.drawOrder().get();
                        drawW += w;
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
                opacity = accOp;
                if (Math.abs(drawW) > 1.0e-9) {
                    drawOrder = (int) Math.round(accDraw / drawW);
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        if (!snap.morphKeys().isEmpty()) {
            final Map<String, AliasAuthoringSnapshot.Form> formByGuid = compiledAlias.formByGuid();
            final List<McpSoftwareInterpolation.MorphEntry<AliasAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (AliasAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final AliasAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
                opacity += c.weight() * (c.form().opacity() - baseOp);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        c.weight(),
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        c.weight(),
                        scrDelta);
            }
            multiply = McpPoseHierarchyVisuals.applyColorDelta(multiply, mulDelta, 1.0F);
            screen = McpPoseHierarchyVisuals.applyColorDelta(screen, scrDelta, 0.0F);
        }
        return new EvaluatedAlias(drawOrder, clamp01((float) opacity), multiply, screen);
    }

    private static McpMeshRasterizer.RenderMesh cloneAliasedMesh(
            final AliasNode alias,
            final int aliasDrawOrder,
            final McpPoseHierarchyVisuals.HierarchyVisual aliasVisual,
            final McpMeshRasterizer.RenderMesh target) {
        final List<String> combinedMasks =
                McpPoseHierarchyVisuals.mergeMaskIds(target.maskIds(), aliasVisual.maskIds());
        final boolean inverted = !aliasVisual.maskIds().isEmpty() ? aliasVisual.invertedMask() : target.invertedMask();
        return new McpMeshRasterizer.RenderMesh(
                alias.id() + "::" + target.id(),
                alias.name(),
                target.parentDeformerId(),
                aliasDrawOrder,
                100_000 + alias.stableOrder() * 1000 + target.stableOrder(),
                clamp01(target.opacity() * aliasVisual.opacity()),
                target.visibleInHierarchy() && aliasVisual.visible(),
                target.positions(),
                target.uvs(),
                target.indices(),
                target.pixels(),
                alias.blendMode() != null ? alias.blendMode() : target.blendMode(),
                McpPoseHierarchyVisuals.combineMultiply(target.multiplyColor(), aliasVisual.multiplyColor()),
                McpPoseHierarchyVisuals.combineScreen(target.screenColor(), aliasVisual.screenColor()),
                combinedMasks,
                inverted);
    }

    private static McpMeshRasterizer.RenderArtPath cloneAliasedArtPath(
            final AliasNode alias,
            final int aliasDrawOrder,
            final McpPoseHierarchyVisuals.HierarchyVisual aliasVisual,
            final McpMeshRasterizer.RenderArtPath target) {
        final List<String> combinedMasks =
                McpPoseHierarchyVisuals.mergeMaskIds(target.maskIds(), aliasVisual.maskIds());
        final boolean inverted = !aliasVisual.maskIds().isEmpty() ? aliasVisual.invertedMask() : target.invertedMask();
        return new McpMeshRasterizer.RenderArtPath(
                alias.id() + "::" + target.id(),
                alias.name(),
                target.parentDeformerId(),
                aliasDrawOrder,
                100_000 + alias.stableOrder() * 1000 + target.stableOrder(),
                clamp01(target.opacity() * aliasVisual.opacity()),
                target.visibleInHierarchy() && aliasVisual.visible(),
                target.closed(),
                target.curveType(),
                target.points(),
                alias.blendMode() != null ? alias.blendMode() : target.blendMode(),
                McpPoseHierarchyVisuals.combineMultiply(target.multiplyColor(), aliasVisual.multiplyColor()),
                McpPoseHierarchyVisuals.combineScreen(target.screenColor(), aliasVisual.screenColor()),
                combinedMasks,
                inverted);
    }

    private static boolean isUnderPart(
            final String startPartId, final String ancestorPartId, final Map<String, PartNode> partsById) {
        String current = startPartId;
        int depth = 0;
        while (current != null && depth < MAX_DEFORMER_DEPTH) {
            if (current.equals(ancestorPartId)) {
                return true;
            }
            final PartNode p = partsById.get(current);
            current = p != null ? p.parentPartId() : null;
            depth++;
        }
        return false;
    }

    private static boolean isUnderDeformer(
            final String startDefId, final String ancestorDefId, final Map<String, DeformerNode> deformersById) {
        String current = startDefId;
        int depth = 0;
        while (current != null && depth < MAX_DEFORMER_DEPTH) {
            if (current.equals(ancestorDefId)) {
                return true;
            }
            final DeformerNode d = deformersById.get(current);
            current = d != null ? d.parentDeformerId() : null;
            depth++;
        }
        return false;
    }

    static float clamp01(final float value) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
