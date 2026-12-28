package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Spine 2D-compatible Forward Kinematics solver supporting all five {@link BoneInheritMode}
 * transform inheritance modes and Cubism parameter-to-bone channel mappings.
 */
public final class ForwardKinematicsSolver {

    private static final double EPSILON = 1e-12;

    private ForwardKinematicsSolver() {}

    /**
     * Evaluates both rest-pose and active-pose forward kinematics for {@code rig} using the given
     * Cubism parameter values.
     *
     * @param rig virtual bone rig
     * @param parameterValues current Cubism parameter values keyed by parameter ID
     * @return initialized {@link RigPoseState}
     */
    public static RigPoseState solve(final VirtualBoneRig rig, final Map<String, Double> parameterValues) {
        Objects.requireNonNull(rig, "rig");
        final Map<String, Double> params = parameterValues == null ? Map.of() : parameterValues;
        final List<BoneDefinition> ordered = rig.topologicalBones();

        final Map<String, BoneTransform> paramDeltas = accumulateParameterDeltas(rig.parameterMappings(), params);
        final Map<String, WorldTransform> restWorld = new LinkedHashMap<>(ordered.size());
        final Map<String, BoneTransform> activeLocal = new LinkedHashMap<>(ordered.size());
        final Map<String, WorldTransform> poseWorld = new LinkedHashMap<>(ordered.size());

        for (final BoneDefinition bone : ordered) {
            final String id = bone.boneId();
            final WorldTransform parentRest =
                    bone.parentBoneId().map(restWorld::get).orElse(null);
            restWorld.put(id, composeWorld(parentRest, bone.restTransform(), bone.inheritMode()));

            BoneTransform local = bone.restTransform().composePose(bone.poseTransform());
            final BoneTransform paramDelta = paramDeltas.get(id);
            if (paramDelta != null) {
                local = local.plusDelta(paramDelta);
            }
            activeLocal.put(id, local);

            final WorldTransform parentPose =
                    bone.parentBoneId().map(poseWorld::get).orElse(null);
            poseWorld.put(id, composeWorld(parentPose, local, bone.inheritMode()));
        }

        return new RigPoseState(ordered, restWorld, activeLocal, poseWorld);
    }

    /**
     * Composes a child bone's world transform from its optional parent world transform, local
     * transform, and Spine 2D {@link BoneInheritMode}.
     *
     * @param parent parent world transform, or {@code null} for root bones
     * @param local child local transform
     * @param inheritMode transform inheritance mode
     * @return composed child world transform
     */
    public static WorldTransform composeWorld(
            final WorldTransform parent, final BoneTransform local, final BoneInheritMode inheritMode) {
        final WorldTransform localMatrix = WorldTransform.fromLocal(local);
        if (parent == null) {
            return localMatrix;
        }
        final double worldX = parent.a() * local.x() + parent.b() * local.y() + parent.worldX();
        final double worldY = parent.c() * local.x() + parent.d() * local.y() + parent.worldY();

        return switch (inheritMode) {
            case NORMAL ->
                new WorldTransform(
                        parent.a() * localMatrix.a() + parent.b() * localMatrix.c(),
                        parent.a() * localMatrix.b() + parent.b() * localMatrix.d(),
                        worldX,
                        parent.c() * localMatrix.a() + parent.d() * localMatrix.c(),
                        parent.c() * localMatrix.b() + parent.d() * localMatrix.d(),
                        worldY);
            case ONLY_TRANSLATION ->
                new WorldTransform(localMatrix.a(), localMatrix.b(), worldX, localMatrix.c(), localMatrix.d(), worldY);
            case NO_ROTATION_OR_REFLECTION -> {
                final double sx = Math.hypot(parent.a(), parent.c());
                final double sy = Math.hypot(parent.b(), parent.d());
                yield new WorldTransform(
                        sx * localMatrix.a(),
                        sx * localMatrix.b(),
                        worldX,
                        sy * localMatrix.c(),
                        sy * localMatrix.d(),
                        worldY);
            }
            case NO_SCALE, NO_SCALE_OR_REFLECTION -> {
                final double pa = parent.a();
                final double pc = parent.c();
                final double len = Math.hypot(pa, pc);
                final double cos = len > EPSILON ? pa / len : 1.0;
                final double sin = len > EPSILON ? pc / len : 0.0;
                final double reflection =
                        (inheritMode == BoneInheritMode.NO_SCALE && parent.determinant() < 0.0) ? -1.0 : 1.0;
                final double bx = -sin * reflection;
                final double by = cos * reflection;
                yield new WorldTransform(
                        cos * localMatrix.a() + bx * localMatrix.c(),
                        cos * localMatrix.b() + bx * localMatrix.d(),
                        worldX,
                        sin * localMatrix.a() + by * localMatrix.c(),
                        sin * localMatrix.b() + by * localMatrix.d(),
                        worldY);
            }
        };
    }

    private static Map<String, BoneTransform> accumulateParameterDeltas(
            final List<ParameterBoneMapping> mappings, final Map<String, Double> parameterValues) {
        if (mappings.isEmpty() || parameterValues.isEmpty()) {
            return Map.of();
        }
        final Map<String, double[]> accum = new LinkedHashMap<>();
        for (final ParameterBoneMapping mapping : mappings) {
            final Double value = parameterValues.get(mapping.parameterId());
            if (value == null || !Double.isFinite(value)) {
                continue;
            }
            final double delta = mapping.evaluate(value);
            final double[] channels = accum.computeIfAbsent(mapping.boneId(), ignored -> new double[7]);
            channels[mapping.channel().ordinal()] += delta;
        }
        final Map<String, BoneTransform> result = new LinkedHashMap<>(accum.size());
        for (final Map.Entry<String, double[]> entry : accum.entrySet()) {
            final double[] c = entry.getValue();
            result.put(entry.getKey(), new BoneTransform(c[0], c[1], c[2], c[3], c[4], c[5], c[6]));
        }
        return result;
    }
}
