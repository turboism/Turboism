package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of one virtual bone inside a {@link VirtualBoneRig}.
 *
 * @param boneId stable unique identifier within the rig
 * @param name human-readable bone name displayed in the Parts tree and canvas overlay
 * @param parentBoneId optional parent bone identifier; empty for root bones
 * @param length bone visual and IK segment length in canvas units (non-negative)
 * @param restTransform local bind/rest transform relative to parent
 * @param poseTransform additive local pose delta applied on top of {@code restTransform}
 * @param inheritMode Spine 2D transform inheritance mode
 * @param visible whether the bone overlay and Parts tree visibility toggle are shown
 * @param locked whether interactive manipulation is locked
 * @param linkedTargetGuids native Cubism object GUIDs associated with this bone in the Parts tree
 */
public record BoneDefinition(
        String boneId,
        String name,
        Optional<String> parentBoneId,
        double length,
        BoneTransform restTransform,
        BoneTransform poseTransform,
        BoneInheritMode inheritMode,
        boolean visible,
        boolean locked,
        List<String> linkedTargetGuids) {

    /**
     * Validates bone identifiers, finite non-negative length, and defensive copies.
     *
     * @param boneId stable bone identifier
     * @param name bone display name
     * @param parentBoneId optional parent bone ID
     * @param length non-negative bone length
     * @param restTransform local rest transform
     * @param poseTransform local additive pose delta
     * @param inheritMode transform inheritance mode
     * @param visible visibility flag
     * @param locked lock flag
     * @param linkedTargetGuids associated native Cubism GUIDs
     */
    public BoneDefinition {
        if (boneId == null || boneId.isBlank()) {
            throw new IllegalArgumentException("boneId must not be null or blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
        parentBoneId = Objects.requireNonNull(parentBoneId, "parentBoneId");
        if (parentBoneId.isPresent() && parentBoneId.get().isBlank()) {
            throw new IllegalArgumentException("parentBoneId must not be blank when present");
        }
        if (!Double.isFinite(length) || length < 0.0) {
            throw new IllegalArgumentException("length must be finite and non-negative, got " + length);
        }
        restTransform = Objects.requireNonNull(restTransform, "restTransform");
        poseTransform = Objects.requireNonNull(poseTransform, "poseTransform");
        inheritMode = Objects.requireNonNull(inheritMode, "inheritMode");
        linkedTargetGuids = List.copyOf(Objects.requireNonNull(linkedTargetGuids, "linkedTargetGuids"));
    }

    /**
     * Returns a copy with an updated pose delta.
     *
     * @param newPose new additive pose delta
     * @return updated bone definition
     */
    public BoneDefinition withPoseTransform(final BoneTransform newPose) {
        return new BoneDefinition(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                newPose,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids);
    }

    /**
     * Returns a copy with updated visibility.
     *
     * @param newVisible new visibility state
     * @return updated bone definition
     */
    public BoneDefinition withVisible(final boolean newVisible) {
        return new BoneDefinition(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                newVisible,
                locked,
                linkedTargetGuids);
    }

    /**
     * Returns a copy with updated lock state.
     *
     * @param newLocked new lock state
     * @return updated bone definition
     */
    public BoneDefinition withLocked(final boolean newLocked) {
        return new BoneDefinition(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                newLocked,
                linkedTargetGuids);
    }

    /**
     * Returns a copy with updated name.
     *
     * @param newName new bone display name
     * @return updated bone definition
     */
    public BoneDefinition withName(final String newName) {
        return new BoneDefinition(
                boneId,
                newName,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids);
    }

    /**
     * Returns a copy with updated linked native Cubism target GUIDs.
     *
     * @param newTargets linked target GUID list
     * @return updated bone definition
     */
    public BoneDefinition withLinkedTargetGuids(final List<String> newTargets) {
        return new BoneDefinition(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                newTargets);
    }
}
