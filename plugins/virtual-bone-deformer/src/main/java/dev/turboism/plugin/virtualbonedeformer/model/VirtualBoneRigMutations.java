package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure, stateless rig mutation helpers for hierarchy checks, child bone creation, constraint
 * authoring, and native child attachment on {@link VirtualBoneRig}.
 */
public final class VirtualBoneRigMutations {

    private VirtualBoneRigMutations() {}

    /**
     * Returns whether {@code candidateBoneId} is a strict descendant of {@code ancestorBoneId} in
     * {@code rig}.
     *
     * @param rig rig to inspect
     * @param ancestorBoneId candidate ancestor bone ID
     * @param candidateBoneId candidate descendant bone ID
     * @return {@code true} if {@code candidateBoneId} descends from {@code ancestorBoneId} or a
     *     parent cycle is detected
     */
    public static boolean isDescendantBone(
            final VirtualBoneRig rig, final String ancestorBoneId, final String candidateBoneId) {
        String cursor = candidateBoneId;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            final Optional<BoneDefinition> found = rig.findBone(cursor);
            if (found.isEmpty()) {
                return false;
            }
            final Optional<String> parent = found.get().parentBoneId();
            if (parent.isEmpty()) {
                return false;
            }
            if (ancestorBoneId.equals(parent.get())) {
                return true;
            }
            cursor = parent.get();
        }
        return true;
    }

    /**
     * Returns whether {@code startBone} or any of its ancestor bones in {@code rig} references
     * {@code nativeGuid} as its parent native deformer.
     *
     * @param rig rig to inspect
     * @param startBone starting bone
     * @param nativeGuid native deformer GUID
     * @return {@code true} if an ancestor bone references {@code nativeGuid}
     */
    public static boolean hasAncestorNativeParent(
            final VirtualBoneRig rig, final BoneDefinition startBone, final String nativeGuid) {
        BoneDefinition cursor = startBone;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            if (cursor.parentNativeDeformerGuid().filter(nativeGuid::equals).isPresent()) {
                return true;
            }
            final Optional<String> parentBoneId = cursor.parentBoneId();
            if (parentBoneId.isEmpty()) {
                return false;
            }
            cursor = rig.findBone(parentBoneId.get()).orElse(null);
        }
        return false;
    }

    /**
     * Returns an updated rig with {@code nativeObjectGuid} removed from every bone's child native
     * object list, or {@link Optional#empty()} if no bone referenced it.
     *
     * @param rig rig to inspect
     * @param nativeObjectGuid native object GUID to detach
     * @return updated rig if changed, otherwise empty
     */
    public static Optional<VirtualBoneRig> detachNativeChild(final VirtualBoneRig rig, final String nativeObjectGuid) {
        boolean changed = false;
        final List<BoneDefinition> updatedBones = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition bone : rig.bones()) {
            if (bone.childNativeObjectGuids().contains(nativeObjectGuid)) {
                changed = true;
                updatedBones.add(bone.withChildNativeObjectGuids(bone.childNativeObjectGuids().stream()
                        .filter(g -> !g.equals(nativeObjectGuid))
                        .toList()));
            } else {
                updatedBones.add(bone);
            }
        }
        return changed ? Optional.of(rig.withBones(updatedBones)) : Optional.empty();
    }

    /**
     * Returns an updated rig with {@code nativeObjectGuid} attached to {@code targetBoneId} and
     * detached from any other bone in {@code rig}.
     *
     * @param rig rig to update
     * @param targetBoneId bone receiving {@code nativeObjectGuid}
     * @param nativeObjectGuid native object GUID to attach
     * @return updated rig
     */
    public static VirtualBoneRig attachNativeChild(
            final VirtualBoneRig rig, final String targetBoneId, final String nativeObjectGuid) {
        final List<BoneDefinition> updatedBones = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition bone : rig.bones()) {
            if (bone.boneId().equals(targetBoneId)) {
                if (bone.childNativeObjectGuids().contains(nativeObjectGuid)) {
                    updatedBones.add(bone);
                } else {
                    final List<String> nextChildren = new ArrayList<>(bone.childNativeObjectGuids());
                    nextChildren.add(nativeObjectGuid);
                    updatedBones.add(bone.withChildNativeObjectGuids(nextChildren));
                }
            } else if (bone.childNativeObjectGuids().contains(nativeObjectGuid)) {
                updatedBones.add(bone.withChildNativeObjectGuids(bone.childNativeObjectGuids().stream()
                        .filter(g -> !g.equals(nativeObjectGuid))
                        .toList()));
            } else {
                updatedBones.add(bone);
            }
        }
        return rig.withBones(updatedBones);
    }

    /**
     * Appends a newly generated child bone under {@code parent} and returns the updated rig.
     *
     * @param rig rig to update
     * @param parent parent bone
     * @return updated rig containing the new child bone
     */
    public static VirtualBoneRig withNewChildBone(final VirtualBoneRig rig, final BoneDefinition parent) {
        final String childId = "bone_" + UUID.randomUUID().toString().substring(0, 6);
        final String backingDeformerId = BoneDeformerIdentity.forRigBone(rig.rigId(), childId);
        final BoneDefinition child = new BoneDefinition(
                childId,
                parent.name() + "_Child",
                Optional.of(parent.boneId()),
                Math.max(20.0, parent.length() * 0.8),
                new BoneTransform(parent.length(), 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final List<BoneDefinition> bones = new ArrayList<>(rig.bones());
        bones.add(child);
        return rig.withBones(bones);
    }

    /**
     * Appends a new IK constraint targeting {@code bone} and returns the updated rig.
     *
     * @param rig rig to update
     * @param bone target bone
     * @return updated rig containing the new IK constraint
     */
    public static VirtualBoneRig withNewIkConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String parentBoneId = bone.parentBoneId().orElse(bone.boneId());
        final Optional<String> childBoneId =
                bone.parentBoneId().isPresent() ? Optional.of(bone.boneId()) : Optional.empty();
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " IK",
                rig.ikConstraints().size(),
                parentBoneId,
                childBoneId,
                Optional.empty(),
                bone.restTransform().x() + bone.length(),
                bone.restTransform().y(),
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final List<IkConstraintDefinition> list = new ArrayList<>(rig.ikConstraints());
        list.add(ik);
        return rig.withIkConstraints(list);
    }

    /**
     * Appends a new transform constraint targeting {@code bone} and returns the updated rig.
     *
     * @param rig rig to update
     * @param bone constrained bone
     * @return updated rig containing the new transform constraint
     */
    public static VirtualBoneRig withNewTransformConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String targetBoneId = bone.parentBoneId().orElse(bone.boneId());
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " Transform",
                rig.transformConstraints().size(),
                targetBoneId,
                List.of(bone.boneId()),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);
        final List<TransformConstraintDefinition> list = new ArrayList<>(rig.transformConstraints());
        list.add(tc);
        return rig.withTransformConstraints(list);
    }

    /**
     * Enables default 4-DOF physics on {@code bone} if not already configured.
     *
     * @param rig rig to update
     * @param bone bone to enable physics on
     * @return updated rig if physics was added, or empty if already enabled
     */
    public static Optional<VirtualBoneRig> withEnabledPhysics(final VirtualBoneRig rig, final BoneDefinition bone) {
        final boolean alreadyExists =
                rig.physicsConfigs().stream().anyMatch(p -> p.boneId().equals(bone.boneId()));
        if (alreadyExists) {
            return Optional.empty();
        }
        final List<SkeletalPhysicsConfig> list = new ArrayList<>(rig.physicsConfigs());
        list.add(SkeletalPhysicsConfig.defaults(
                "phys_" + UUID.randomUUID().toString().substring(0, 6), bone.name() + " 4-DOF", bone.boneId()));
        return Optional.of(rig.withPhysicsConfigs(list));
    }
}
