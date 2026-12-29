package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneWeight;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Solves bone skinning displacements onto {@code WarpDeformer} grid control points via Linear
 * Blend Skinning (LBS) or 2D Dual Quaternion Skinning (DQS), with automatic capsule-distance
 * weight generation when explicit per-point weights are not provided.
 */
public final class WarpGridSkinningSolver {

    private static final int MAX_AUTO_INFLUENCES = 4;
    private static final double EPSILON = 1e-9;

    private WarpGridSkinningSolver() {}

    /**
     * Generates smooth normalized skinning weights for every control point using inverse capsule
     * distance to each bone segment in rest pose.
     *
     * @param restControlPoints WarpDeformer control points in rest-pose canvas space
     * @param pose evaluated pose state providing rest-pose bone world transforms
     * @param influenceRadius maximum influence radius (positive)
     * @param falloffExponent distance falloff exponent (positive)
     * @return normalized per-control-point weight bindings
     */
    public static List<ControlPointWeights> generateAutoWeights(
            final List<Point2> restControlPoints,
            final RigPoseState pose,
            final double influenceRadius,
            final double falloffExponent) {
        Objects.requireNonNull(restControlPoints, "restControlPoints");
        Objects.requireNonNull(pose, "pose");
        final List<BoneDefinition> bones = pose.orderedBones();
        if (bones.isEmpty() || restControlPoints.isEmpty()) {
            return List.of();
        }

        final List<ControlPointWeights> result = new ArrayList<>(restControlPoints.size());
        for (int i = 0; i < restControlPoints.size(); i++) {
            final Point2 pt = restControlPoints.get(i);
            final List<BoneWeight> candidates = new ArrayList<>(bones.size());
            BoneDefinition nearestBone = bones.get(0);
            double nearestDist = Double.POSITIVE_INFINITY;

            for (final BoneDefinition bone : bones) {
                final WorldTransform rest = pose.restWorld(bone.boneId());
                final double ax = rest.worldX();
                final double ay = rest.worldY();
                final double bx = rest.applyX(bone.length(), 0.0);
                final double by = rest.applyY(bone.length(), 0.0);
                final double dist = pointToSegmentDistance(pt.x(), pt.y(), ax, ay, bx, by);
                if (dist < nearestDist) {
                    nearestDist = dist;
                    nearestBone = bone;
                }
                if (dist <= influenceRadius) {
                    final double normalized = dist / influenceRadius;
                    final double w = Math.pow(Math.max(EPSILON, 1.0 - normalized), falloffExponent) / (dist + 1.0);
                    candidates.add(new BoneWeight(bone.boneId(), w));
                }
            }

            if (candidates.isEmpty()) {
                candidates.add(new BoneWeight(nearestBone.boneId(), 1.0));
            } else {
                candidates.sort(Comparator.comparingDouble(BoneWeight::weight).reversed());
                if (candidates.size() > MAX_AUTO_INFLUENCES) {
                    candidates.subList(MAX_AUTO_INFLUENCES, candidates.size()).clear();
                }
            }
            result.add(new ControlPointWeights(i, candidates).normalized());
        }
        return List.copyOf(result);
    }

    /**
     * Resolves explicit weights from {@code binding} or falls back to automatic capsule-distance
     * weights when explicit weights are empty.
     *
     * @param restControlPoints rest-pose WarpDeformer control points
     * @param pose evaluated pose state
     * @param binding warp binding configuration
     * @return resolved normalized weights indexed by control point
     */
    public static Map<Integer, ControlPointWeights> resolveWeights(
            final List<Point2> restControlPoints, final RigPoseState pose, final WarpBindingDefinition binding) {
        final List<ControlPointWeights> list = binding.controlPointWeights().isEmpty()
                ? generateAutoWeights(restControlPoints, pose, binding.autoWeightRadius(), binding.autoWeightFalloff())
                : binding.controlPointWeights();
        final Map<Integer, ControlPointWeights> map = new HashMap<>(list.size());
        for (final ControlPointWeights cpw : list) {
            map.put(cpw.controlPointIndex(), cpw.normalized());
        }
        return map;
    }

    /**
     * Deforms {@code restControlPoints} according to {@code pose} using either LBS or DQS.
     *
     * @param restControlPoints rest-pose control points in canvas space
     * @param pose evaluated rig pose state
     * @param weightsByPoint normalized skinning weights keyed by control point index
     * @param method {@link SkinningMethod#LBS} or {@link SkinningMethod#DQS}
     * @return deformed canvas-space control points in matching index order
     */
    public static List<Point2> deform(
            final List<Point2> restControlPoints,
            final RigPoseState pose,
            final Map<Integer, ControlPointWeights> weightsByPoint,
            final SkinningMethod method) {
        Objects.requireNonNull(restControlPoints, "restControlPoints");
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(weightsByPoint, "weightsByPoint");
        Objects.requireNonNull(method, "method");

        final List<BoneDefinition> bones = pose.orderedBones();
        final Map<String, WorldTransform> skinMatrices;
        final Map<String, DqsBoneData> dqsBones;
        if (method == SkinningMethod.LBS) {
            skinMatrices = new HashMap<>(bones.size() * 2);
            dqsBones = Map.of();
            for (final BoneDefinition bone : bones) {
                skinMatrices.put(bone.boneId(), pose.skinningMatrix(bone.boneId()));
            }
        } else {
            skinMatrices = Map.of();
            dqsBones = new HashMap<>(bones.size() * 2);
            for (final BoneDefinition bone : bones) {
                final String boneId = bone.boneId();
                final WorldTransform skin = pose.skinningMatrix(boneId);
                final DualQuaternion2D dq = DualQuaternion2D.fromSkinningMatrix(skin);
                final WorldTransform restWorld = pose.restWorld(boneId);
                final WorldTransform poseWorld = pose.worldPose(boneId);
                final double sxRatio = safeScaleRatio(poseWorld.worldScaleX(), restWorld.worldScaleX());
                final double syRatio = safeScaleRatio(poseWorld.worldScaleY(), restWorld.worldScaleY());
                final boolean hasNonUnitScale = Math.abs(sxRatio - 1.0) > 1e-5 || Math.abs(syRatio - 1.0) > 1e-5;
                if (hasNonUnitScale) {
                    final WorldTransform invRest = restWorld.inverse();
                    final WorldTransform scaledInv = new WorldTransform(
                            invRest.a() * sxRatio,
                            invRest.b() * sxRatio,
                            invRest.worldX() * sxRatio,
                            invRest.c() * syRatio,
                            invRest.d() * syRatio,
                            invRest.worldY() * syRatio);
                    final WorldTransform st = restWorld.multiply(scaledInv);
                    dqsBones.put(
                            boneId,
                            new DqsBoneData(
                                    dq.rw(),
                                    dq.rz(),
                                    dq.dx(),
                                    dq.dy(),
                                    true,
                                    st.a(),
                                    st.b(),
                                    st.worldX(),
                                    st.c(),
                                    st.d(),
                                    st.worldY()));
                } else {
                    dqsBones.put(
                            boneId,
                            new DqsBoneData(dq.rw(), dq.rz(), dq.dx(), dq.dy(), false, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0));
                }
            }
        }

        final int pointCount = restControlPoints.size();
        final Point2[] out = new Point2[pointCount];
        for (int i = 0; i < pointCount; i++) {
            final Point2 restPt = restControlPoints.get(i);
            final ControlPointWeights cpw = weightsByPoint.get(i);
            if (cpw == null || cpw.weights().isEmpty()) {
                out[i] = restPt;
                continue;
            }
            if (method == SkinningMethod.LBS) {
                out[i] = deformLbs(restPt, cpw.weights(), skinMatrices);
            } else {
                out[i] = deformDqs(restPt, cpw.weights(), dqsBones);
            }
        }
        return List.of(out);
    }

    private record DqsBoneData(
            double rw,
            double rz,
            double dx,
            double dy,
            boolean hasNonUnitScale,
            double sa,
            double sb,
            double stx,
            double sc,
            double sd,
            double sty) {}

    private static Point2 deformLbs(
            final Point2 restPt, final List<BoneWeight> weights, final Map<String, WorldTransform> skinMatrices) {
        double x = 0.0;
        double y = 0.0;
        double totalW = 0.0;
        for (int i = 0, n = weights.size(); i < n; i++) {
            final BoneWeight bw = weights.get(i);
            final WorldTransform m = skinMatrices.get(bw.boneId());
            if (m == null || bw.weight() <= 0.0) {
                continue;
            }
            x += bw.weight() * m.applyX(restPt.x(), restPt.y());
            y += bw.weight() * m.applyY(restPt.x(), restPt.y());
            totalW += bw.weight();
        }
        if (totalW <= EPSILON) {
            return restPt;
        }
        return new Point2((float) (x / totalW), (float) (y / totalW));
    }

    private static Point2 deformDqs(
            final Point2 restPt, final List<BoneWeight> weights, final Map<String, DqsBoneData> dqsBones) {
        boolean hasRef = false;
        double refRw = 0.0;
        double refRz = 0.0;
        double rw = 0.0;
        double rz = 0.0;
        double dx = 0.0;
        double dy = 0.0;

        // Pre-apply any non-unit bone scale in rest local space before rigid DQS blending so
        // longitudinal stretch/scale from IK or 4-DOF physics is preserved cleanly.
        double scaledX = 0.0;
        double scaledY = 0.0;
        double totalW = 0.0;
        final double restX = restPt.x();
        final double restY = restPt.y();

        for (int i = 0, n = weights.size(); i < n; i++) {
            final BoneWeight bw = weights.get(i);
            final double weight = bw.weight();
            if (weight <= 0.0) {
                continue;
            }
            final DqsBoneData boneData = dqsBones.get(bw.boneId());
            if (boneData == null) {
                continue;
            }
            double w = weight;
            totalW += w;

            // Reuse precomputed rest-frame scale affine transform when bone scale changed.
            if (boneData.hasNonUnitScale()) {
                scaledX += w * (boneData.sa() * restX + boneData.sb() * restY + boneData.stx());
                scaledY += w * (boneData.sc() * restX + boneData.sd() * restY + boneData.sty());
            } else {
                scaledX += w * restX;
                scaledY += w * restY;
            }

            final double drw = boneData.rw();
            final double drz = boneData.rz();
            if (!hasRef) {
                hasRef = true;
                refRw = drw;
                refRz = drz;
            } else if (refRw * drw + refRz * drz < 0.0) {
                // Shortest-arc hemisphere alignment prevents antipodal cancellation.
                w = -w;
            }
            rw += w * drw;
            rz += w * drz;
            dx += w * boneData.dx();
            dy += w * boneData.dy();
        }

        if (totalW <= EPSILON) {
            return restPt;
        }
        final double px = scaledX / totalW;
        final double py = scaledY / totalW;
        final double normSq = rw * rw + rz * rz;
        if (normSq < 1e-24) {
            return new Point2((float) px, (float) py);
        }
        final double invNorm = 1.0 / Math.sqrt(normSq);
        final double urw = rw * invNorm;
        final double urz = rz * invNorm;
        final double udx = dx * invNorm;
        final double udy = dy * invNorm;
        final double cos = urw * urw - urz * urz;
        final double sin = 2.0 * urw * urz;
        final double tx = 2.0 * (udx * urw - udy * urz);
        final double ty = 2.0 * (udx * urz + udy * urw);
        return new Point2((float) (cos * px - sin * py + tx), (float) (sin * px + cos * py + ty));
    }

    private static double safeScaleRatio(final double poseScale, final double restScale) {
        if (Math.abs(restScale) < 1e-6) {
            return 1.0;
        }
        return poseScale / restScale;
    }

    static double pointToSegmentDistance(
            final double px, final double py, final double ax, final double ay, final double bx, final double by) {
        final double abx = bx - ax;
        final double aby = by - ay;
        final double lenSq = abx * abx + aby * aby;
        if (lenSq <= EPSILON) {
            return Math.hypot(px - ax, py - ay);
        }
        final double t = Math.max(0.0, Math.min(1.0, ((px - ax) * abx + (py - ay) * aby) / lenSq));
        final double projX = ax + t * abx;
        final double projY = ay + t * aby;
        return Math.hypot(px - projX, py - projY);
    }
}
