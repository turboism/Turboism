package dev.turboism.plugin.mcp.geometry.eval;

import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.MorphDelta;
import dev.turboism.plugin.mcp.geometry.eval.McpCompiledGridEvaluator.WeightedEntry;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pure form-blending and additive BlendShape morph helpers for ArtMesh drawables, ArtPaths, and
 * Model Aliases during software pose evaluation.
 */
public final class McpPoseFormBlender {

    private McpPoseFormBlender() {}

    /**
     * Blended Part visual attributes prior to hierarchy propagation.
     *
     * @param opacity blended opacity
     * @param multiplyColor blended multiply color
     * @param screenColor blended screen color
     */
    public record BlendedPart(double opacity, Color multiplyColor, Color screenColor) {}

    /**
     * Blends weighted Part forms into opacity and tint colors.
     *
     * @param weighted weighted Part forms
     * @param fallbackMultiply fallback multiply color when no form specifies one
     * @param fallbackScreen fallback screen color when no form specifies one
     * @return blended Part attributes
     */
    public static BlendedPart blendPartForms(
            final List<? extends WeightedEntry<PartAuthoringSnapshot.Form>> weighted,
            final Color fallbackMultiply,
            final Color fallbackScreen) {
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
        final Color multiply = Math.abs(mulW) > 1.0e-9
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : fallbackMultiply;
        final Color screen = Math.abs(scrW) > 1.0e-9
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : fallbackScreen;
        return new BlendedPart(accOp, multiply, screen);
    }

    /**
     * Applies Part BlendShape morph contributions additively.
     *
     * @param initialOpacity starting opacity
     * @param initialMultiply starting multiply color
     * @param initialScreen starting screen color
     * @param contribs additive morph contributions
     * @return morphed Part attributes
     */
    public static BlendedPart applyPartMorphs(
            final double initialOpacity,
            final Color initialMultiply,
            final Color initialScreen,
            final List<? extends MorphDelta<PartAuthoringSnapshot.Form>> contribs) {
        double opacity = initialOpacity;
        final double[] mulDelta = new double[3];
        final double[] scrDelta = new double[3];
        for (var c : contribs) {
            final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
            opacity += c.weight() * (c.form().opacity() - baseOp);
            accumulateColorDelta(
                    c.form().multiplyColor(),
                    c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                    c.weight(),
                    mulDelta);
            accumulateColorDelta(
                    c.form().screenColor(),
                    c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                    c.weight(),
                    scrDelta);
        }
        return new BlendedPart(
                opacity,
                applyColorDelta(initialMultiply, mulDelta, 1.0F),
                applyColorDelta(initialScreen, scrDelta, 0.0F));
    }

    /**
     * Blended ArtMesh drawable form attributes prior to hierarchy propagation.
     *
     * @param positions interleaved {@code [x0, y0, ...]} vertex positions
     * @param drawOrder blended draw order
     * @param opacity blended opacity
     * @param multiplyColor blended multiply color
     * @param screenColor blended screen color
     */
    public record BlendedDrawable(
            float[] positions, int drawOrder, double opacity, Color multiplyColor, Color screenColor) {}

    /**
     * Blended ArtPath form attributes prior to deformer transformation.
     *
     * @param points blended control points
     * @param drawOrder blended draw order
     * @param opacity blended opacity
     * @param multiplyColor blended multiply color
     * @param screenColor blended screen color
     */
    public record BlendedArtPath(
            List<ArtPathPoint> points, int drawOrder, double opacity, Color multiplyColor, Color screenColor) {}

    /**
     * Blended Alias visual attributes prior to hierarchy propagation.
     *
     * @param drawOrder blended draw order
     * @param opacity blended opacity
     * @param multiplyColor blended multiply color
     * @param screenColor blended screen color
     */
    public record BlendedAlias(int drawOrder, double opacity, Color multiplyColor, Color screenColor) {}

    /**
     * Blends weighted ArtMesh forms into positions, draw order, opacity, and tint colors.
     *
     * @param weighted weighted ArtMesh forms
     * @param ellipsePts precomputed elliptical vertex positions, or {@code null} to blend linearly
     * @param fallbackOpacity fallback opacity when no form specifies one
     * @param fallbackMultiply fallback multiply color when no form specifies one
     * @param fallbackScreen fallback screen color when no form specifies one
     * @return blended ArtMesh drawable attributes
     */
    public static BlendedDrawable blendDrawableForms(
            final List<? extends WeightedEntry<ArtMeshAuthoringSnapshot.Form>> weighted,
            final float[] ellipsePts,
            final double fallbackOpacity,
            final Color fallbackMultiply,
            final Color fallbackScreen) {
        final int vertCount = weighted.get(0).form().positions().size();
        final double[] accPts = ellipsePts == null ? new double[vertCount * 2] : null;
        double accDrawOrder = 0.0;
        double accOpacity = 0.0;
        double opacityWeight = 0.0;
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
        final float[] positions;
        if (ellipsePts != null) {
            positions = ellipsePts;
        } else {
            positions = new float[accPts.length];
            for (int i = 0; i < accPts.length; i++) {
                positions[i] = (float) accPts[i];
            }
        }
        final int drawOrder = (int) Math.round(accDrawOrder);
        final double opacity = Math.abs(opacityWeight) > 1.0e-9 ? accOpacity / opacityWeight : fallbackOpacity;
        final Color multiply = Math.abs(mulW) > 1.0e-9
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : fallbackMultiply;
        final Color screen = Math.abs(scrW) > 1.0e-9
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : fallbackScreen;
        return new BlendedDrawable(positions, drawOrder, opacity, multiply, screen);
    }

    /**
     * Blends only vertex positions from weighted ArtMesh forms.
     *
     * @param weighted weighted ArtMesh forms
     * @return interleaved {@code [x0, y0, ...]} blended vertex positions
     */
    public static float[] blendDrawablePositions(
            final List<? extends WeightedEntry<ArtMeshAuthoringSnapshot.Form>> weighted) {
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
        final float[] positions = new float[accPts.length];
        for (int i = 0; i < accPts.length; i++) {
            positions[i] = (float) accPts[i];
        }
        return positions;
    }

    /**
     * Applies ArtMesh BlendShape morph contributions additively to positions, opacity, and tint colors.
     *
     * @param positions interleaved vertex positions mutated in place
     * @param drawOrder drawable draw order
     * @param initialOpacity starting opacity
     * @param initialMultiply starting multiply color
     * @param initialScreen starting screen color
     * @param contribs additive morph contributions
     * @return morphed ArtMesh drawable attributes
     */
    public static BlendedDrawable applyDrawableMorphs(
            final float[] positions,
            final int drawOrder,
            final double initialOpacity,
            final Color initialMultiply,
            final Color initialScreen,
            final List<? extends MorphDelta<ArtMeshAuthoringSnapshot.Form>> contribs) {
        double opacity = initialOpacity;
        final double[] mulDelta = new double[3];
        final double[] scrDelta = new double[3];
        for (var c : contribs) {
            final double w = c.weight();
            applyDrawablePositionMorph(positions, c);
            if (c.form().opacity().isPresent()) {
                final double baseOp = c.baseForm() != null
                        ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                        : 0.0;
                opacity += w * (c.form().opacity().get() - baseOp);
            }
            accumulateColorDelta(
                    c.form().multiplyColor(),
                    c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                    w,
                    mulDelta);
            accumulateColorDelta(
                    c.form().screenColor(),
                    c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                    w,
                    scrDelta);
        }
        return new BlendedDrawable(
                positions,
                drawOrder,
                opacity,
                applyColorDelta(initialMultiply, mulDelta, 1.0F),
                applyColorDelta(initialScreen, scrDelta, 0.0F));
    }

    /**
     * Applies ArtMesh BlendShape morph contributions to vertex positions only.
     *
     * @param positions interleaved vertex positions mutated in place
     * @param contribs additive morph contributions
     */
    public static void applyDrawablePositionMorphs(
            final float[] positions, final List<? extends MorphDelta<ArtMeshAuthoringSnapshot.Form>> contribs) {
        for (var c : contribs) {
            applyDrawablePositionMorph(positions, c);
        }
    }

    private static void applyDrawablePositionMorph(
            final float[] positions, final MorphDelta<ArtMeshAuthoringSnapshot.Form> c) {
        final double w = c.weight();
        final List<Point2> formPts = c.form().positions();
        final List<Point2> basePts = c.baseForm() != null ? c.baseForm().positions() : null;
        final int vCount = Math.min(positions.length / 2, formPts.size());
        for (int v = 0; v < vCount; v++) {
            final Point2 fp = formPts.get(v);
            final float bx =
                    (basePts != null && v < basePts.size()) ? basePts.get(v).x() : 0.0F;
            final float by =
                    (basePts != null && v < basePts.size()) ? basePts.get(v).y() : 0.0F;
            positions[v * 2] += (float) (w * (fp.x() - bx));
            positions[v * 2 + 1] += (float) (w * (fp.y() - by));
        }
    }

    /**
     * Blends weighted ArtPath forms into control points, draw order, opacity, and tint colors.
     *
     * @param weighted weighted ArtPath forms
     * @param ellipseCoords precomputed elliptical control point coordinates, or {@code null} to blend linearly
     * @param fallbackOpacity fallback opacity when no form specifies one
     * @param fallbackMultiply fallback multiply color when no form specifies one
     * @param fallbackScreen fallback screen color when no form specifies one
     * @return blended ArtPath attributes
     */
    public static BlendedArtPath blendArtPathForms(
            final List<? extends WeightedEntry<ArtPathAuthoringSnapshot.Form>> weighted,
            final float[] ellipseCoords,
            final double fallbackOpacity,
            final Color fallbackMultiply,
            final Color fallbackScreen) {
        final ArtPathAuthoringSnapshot.Form templateForm = weighted.get(0).form();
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
                    new Color(clamp01((float) ptR[i]), clamp01((float) ptG[i]), clamp01((float) ptB[i]), clamp01((float)
                            ptA[i])),
                    tpl.corner()));
        }
        final int drawOrder = (int) Math.round(accDrawOrder);
        final double opacity = Math.abs(opacityWeight) > 1.0e-9 ? accOpacity / opacityWeight : fallbackOpacity;
        final Color multiply = Math.abs(mulW) > 1.0e-9
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : fallbackMultiply;
        final Color screen = Math.abs(scrW) > 1.0e-9
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : fallbackScreen;
        return new BlendedArtPath(pts, drawOrder, opacity, multiply, screen);
    }

    /**
     * Applies ArtPath BlendShape morph contributions additively.
     *
     * @param basePoints starting ArtPath control points
     * @param drawOrder ArtPath draw order
     * @param initialOpacity starting opacity
     * @param initialMultiply starting multiply color
     * @param initialScreen starting screen color
     * @param contribs additive morph contributions
     * @return morphed ArtPath attributes
     */
    public static BlendedArtPath applyArtPathMorphs(
            final List<ArtPathPoint> basePoints,
            final int drawOrder,
            final double initialOpacity,
            final Color initialMultiply,
            final Color initialScreen,
            final List<? extends MorphDelta<ArtPathAuthoringSnapshot.Form>> contribs) {
        if (contribs.isEmpty()) {
            return new BlendedArtPath(basePoints, drawOrder, initialOpacity, initialMultiply, initialScreen);
        }
        double opacity = initialOpacity;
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
            final List<ArtPathPoint> bp = c.baseForm() != null ? c.baseForm().controlPoints() : null;
            final int count = Math.min(n, fp.size());
            for (int i = 0; i < count; i++) {
                final ArtPathPoint fpt = fp.get(i);
                final ArtPathPoint bpt = (bp != null && i < bp.size()) ? bp.get(i) : null;
                xs[i] += w * (fpt.position().x() - (bpt != null ? bpt.position().x() : 0.0));
                ys[i] += w * (fpt.position().y() - (bpt != null ? bpt.position().y() : 0.0));
                ws[i] += w * (fpt.width() - (bpt != null ? bpt.width() : 0.0));
                ops[i] += w * (fpt.opacity() - (bpt != null ? bpt.opacity() : 0.0));
            }
            if (c.form().opacity().isPresent()) {
                final double baseOp = c.baseForm() != null
                        ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                        : 0.0;
                opacity += w * (c.form().opacity().get() - baseOp);
            }
            accumulateColorDelta(
                    c.form().multiplyColor(),
                    c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                    w,
                    mulDelta);
            accumulateColorDelta(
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
        return new BlendedArtPath(
                morphed,
                drawOrder,
                opacity,
                applyColorDelta(initialMultiply, mulDelta, 1.0F),
                applyColorDelta(initialScreen, scrDelta, 0.0F));
    }

    /**
     * Blends weighted Alias forms into draw order, opacity, and tint colors.
     *
     * @param weighted weighted Alias forms
     * @param fallbackDrawOrder fallback draw order when no form specifies one
     * @param fallbackMultiply fallback multiply color when no form specifies one
     * @param fallbackScreen fallback screen color when no form specifies one
     * @return blended Alias attributes
     */
    public static BlendedAlias blendAliasForms(
            final List<? extends WeightedEntry<AliasAuthoringSnapshot.Form>> weighted,
            final int fallbackDrawOrder,
            final Color fallbackMultiply,
            final Color fallbackScreen) {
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
        final int drawOrder = Math.abs(drawW) > 1.0e-9 ? (int) Math.round(accDraw / drawW) : fallbackDrawOrder;
        final Color multiply = Math.abs(mulW) > 1.0e-9
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : fallbackMultiply;
        final Color screen = Math.abs(scrW) > 1.0e-9
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : fallbackScreen;
        return new BlendedAlias(drawOrder, accOp, multiply, screen);
    }

    /**
     * Applies Alias BlendShape morph contributions additively.
     *
     * @param drawOrder Alias draw order
     * @param initialOpacity starting opacity
     * @param initialMultiply starting multiply color
     * @param initialScreen starting screen color
     * @param contribs additive morph contributions
     * @return morphed Alias attributes
     */
    public static BlendedAlias applyAliasMorphs(
            final int drawOrder,
            final double initialOpacity,
            final Color initialMultiply,
            final Color initialScreen,
            final List<? extends MorphDelta<AliasAuthoringSnapshot.Form>> contribs) {
        double opacity = initialOpacity;
        final double[] mulDelta = new double[3];
        final double[] scrDelta = new double[3];
        for (var c : contribs) {
            final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
            opacity += c.weight() * (c.form().opacity() - baseOp);
            accumulateColorDelta(
                    c.form().multiplyColor(),
                    c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                    c.weight(),
                    mulDelta);
            accumulateColorDelta(
                    c.form().screenColor(),
                    c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                    c.weight(),
                    scrDelta);
        }
        return new BlendedAlias(
                drawOrder,
                opacity,
                applyColorDelta(initialMultiply, mulDelta, 1.0F),
                applyColorDelta(initialScreen, scrDelta, 0.0F));
    }

    /**
     * Blended RotationDeformer form and visual attributes.
     *
     * @param form blended rotation deformer form
     * @param opacity blended opacity
     * @param multiplyColor blended multiply color
     * @param screenColor blended screen color
     */
    public record BlendedRotationDeformer(
            RotationDeformerForm form, double opacity, Color multiplyColor, Color screenColor) {}

    /**
     * Blends weighted RotationDeformer forms into a single form, opacity, and tint colors.
     *
     * @param weighted weighted RotationDeformer forms
     * @param fallbackOpacity fallback opacity when no form specifies one
     * @param fallbackMultiply fallback multiply color when no form specifies one
     * @param fallbackScreen fallback screen color when no form specifies one
     * @return blended RotationDeformer form and visual attributes
     */
    public static BlendedRotationDeformer blendRotationDeformerForms(
            final List<? extends WeightedEntry<RotationAuthoringSnapshot.Form>> weighted,
            final double fallbackOpacity,
            final Color fallbackMultiply,
            final Color fallbackScreen) {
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
        final RotationDeformerForm form = new RotationDeformerForm(
                (float) angle,
                (float) originX,
                (float) originY,
                (float) Math.max(1.0e-5, scale),
                reflectedX,
                reflectedY);
        final double opacity = Math.abs(opacityWeight) > 1.0e-9 ? accOpacity / opacityWeight : fallbackOpacity;
        final Color multiply = Math.abs(mulW) > 1.0e-9
                ? new Color(
                        clamp01((float) (mulR / mulW)),
                        clamp01((float) (mulG / mulW)),
                        clamp01((float) (mulB / mulW)),
                        1.0F)
                : fallbackMultiply;
        final Color screen = Math.abs(scrW) > 1.0e-9
                ? new Color(
                        clamp01((float) (scrR / scrW)),
                        clamp01((float) (scrG / scrW)),
                        clamp01((float) (scrB / scrW)),
                        1.0F)
                : fallbackScreen;
        return new BlendedRotationDeformer(form, opacity, multiply, screen);
    }

    private static void accumulateColorDelta(
            final Optional<Color> formColor,
            final Optional<Color> baseColor,
            final double weight,
            final double[] rgbDelta) {
        if (formColor.isEmpty()) {
            return;
        }
        final Color c = formColor.get();
        final float br = baseColor.map(Color::red).orElse(0.0F);
        final float bg = baseColor.map(Color::green).orElse(0.0F);
        final float bb = baseColor.map(Color::blue).orElse(0.0F);
        rgbDelta[0] += weight * (c.red() - br);
        rgbDelta[1] += weight * (c.green() - bg);
        rgbDelta[2] += weight * (c.blue() - bb);
    }

    private static Color applyColorDelta(final Color base, final double[] rgbDelta, final float defaultChannel) {
        if (rgbDelta[0] == 0.0 && rgbDelta[1] == 0.0 && rgbDelta[2] == 0.0) {
            return base;
        }
        final float r = (base != null ? base.red() : defaultChannel) + (float) rgbDelta[0];
        final float g = (base != null ? base.green() : defaultChannel) + (float) rgbDelta[1];
        final float b = (base != null ? base.blue() : defaultChannel) + (float) rgbDelta[2];
        return new Color(clamp01(r), clamp01(g), clamp01(b), 1.0F);
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }
}
