package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable evaluation workspace and immutable-view container storing rest world transforms, active
 * local transforms, and posed world transforms for every bone in a rig.
 */
public final class RigPoseState {

    private final List<BoneDefinition> orderedBones;
    private final Map<String, BoneDefinition> bonesById;
    private final Map<String, WorldTransform> restWorldByBone;
    private final Map<String, BoneTransform> localPoseByBone;
    private final Map<String, WorldTransform> worldPoseByBone;

    /**
     * Creates a new pose state for the given topologically ordered bones.
     *
     * @param orderedBones parent-first topologically ordered bones
     * @param restWorldByBone precomputed rest-pose world transforms
     * @param localPoseByBone active local transforms
     * @param worldPoseByBone active world transforms
     */
    public RigPoseState(
            final List<BoneDefinition> orderedBones,
            final Map<String, WorldTransform> restWorldByBone,
            final Map<String, BoneTransform> localPoseByBone,
            final Map<String, WorldTransform> worldPoseByBone) {
        this.orderedBones = List.copyOf(Objects.requireNonNull(orderedBones, "orderedBones"));
        this.bonesById = new LinkedHashMap<>(orderedBones.size());
        for (final BoneDefinition bone : this.orderedBones) {
            this.bonesById.put(bone.boneId(), bone);
        }
        this.restWorldByBone = new LinkedHashMap<>(Objects.requireNonNull(restWorldByBone, "restWorldByBone"));
        this.localPoseByBone = new LinkedHashMap<>(Objects.requireNonNull(localPoseByBone, "localPoseByBone"));
        this.worldPoseByBone = new LinkedHashMap<>(Objects.requireNonNull(worldPoseByBone, "worldPoseByBone"));
    }

    /**
     * Returns all bones in parent-first topological order.
     *
     * @return ordered bones
     */
    public List<BoneDefinition> orderedBones() {
        return orderedBones;
    }

    /**
     * Returns the bone definition for {@code boneId}, or {@code null} if absent.
     *
     * @param boneId bone identifier
     * @return bone definition or null
     */
    public BoneDefinition bone(final String boneId) {
        return bonesById.get(boneId);
    }

    /**
     * Returns the rest-pose world transform for {@code boneId}.
     *
     * @param boneId bone identifier
     * @return rest world transform
     */
    public WorldTransform restWorld(final String boneId) {
        return restWorldByBone.get(boneId);
    }

    /**
     * Returns the active local transform for {@code boneId}.
     *
     * @param boneId bone identifier
     * @return local transform
     */
    public BoneTransform localPose(final String boneId) {
        return localPoseByBone.get(boneId);
    }

    /**
     * Returns the active posed world transform for {@code boneId}.
     *
     * @param boneId bone identifier
     * @return posed world transform
     */
    public WorldTransform worldPose(final String boneId) {
        return worldPoseByBone.get(boneId);
    }

    /**
     * Returns an unmodifiable view of all rest world transforms keyed by bone ID.
     *
     * @return rest world transforms
     */
    public Map<String, WorldTransform> restWorldMap() {
        return Collections.unmodifiableMap(restWorldByBone);
    }

    /**
     * Returns an unmodifiable view of all posed world transforms keyed by bone ID.
     *
     * @return posed world transforms
     */
    public Map<String, WorldTransform> worldPoseMap() {
        return Collections.unmodifiableMap(worldPoseByBone);
    }

    /**
     * Updates the local transform of {@code boneId} and recomputes the world transform of
     * {@code boneId} and all of its descendants in topological order.
     *
     * @param boneId modified bone identifier
     * @param newLocal new local transform
     */
    public void setLocalAndPropagate(final String boneId, final BoneTransform newLocal) {
        Objects.requireNonNull(newLocal, "newLocal");
        if (!bonesById.containsKey(boneId)) {
            return;
        }
        localPoseByBone.put(boneId, newLocal);
        recomputeFrom(boneId, false);
    }

    /**
     * Directly sets the world transform of {@code boneId} (for world-space constraints such as
     * Transform or 4-DOF Physics) and recomputes all descendants in topological order.
     *
     * @param boneId modified bone identifier
     * @param newWorld new world transform
     */
    public void setWorldAndPropagate(final String boneId, final WorldTransform newWorld) {
        Objects.requireNonNull(newWorld, "newWorld");
        if (!bonesById.containsKey(boneId)) {
            return;
        }
        worldPoseByBone.put(boneId, newWorld);
        recomputeFrom(boneId, true);
    }

    /**
     * Computes the skinning matrix {@code worldPose * restWorld.inverse()} for {@code boneId}.
     *
     * @param boneId bone identifier
     * @return skinning matrix mapping rest world space to posed world space
     */
    public WorldTransform skinningMatrix(final String boneId) {
        final WorldTransform world = worldPoseByBone.get(boneId);
        final WorldTransform rest = restWorldByBone.get(boneId);
        if (world == null || rest == null) {
            return WorldTransform.IDENTITY;
        }
        return world.skinningMatrixFrom(rest);
    }

    private void recomputeFrom(final String rootBoneId, final boolean skipRoot) {
        boolean reached = false;
        for (final BoneDefinition bone : orderedBones) {
            final String id = bone.boneId();
            if (id.equals(rootBoneId)) {
                reached = true;
                if (skipRoot) {
                    continue;
                }
            }
            if (!reached) {
                continue;
            }
            if (!id.equals(rootBoneId) && !isDescendantOf(bone, rootBoneId)) {
                continue;
            }
            final WorldTransform parentWorld =
                    bone.parentBoneId().map(worldPoseByBone::get).orElse(null);
            final BoneTransform local = localPoseByBone.get(id);
            worldPoseByBone.put(id, ForwardKinematicsSolver.composeWorld(parentWorld, local, bone.inheritMode()));
        }
    }

    private boolean isDescendantOf(final BoneDefinition bone, final String ancestorId) {
        String cursor = bone.parentBoneId().orElse(null);
        while (cursor != null) {
            if (cursor.equals(ancestorId)) {
                return true;
            }
            final BoneDefinition parent = bonesById.get(cursor);
            cursor = parent == null ? null : parent.parentBoneId().orElse(null);
        }
        return false;
    }
}
