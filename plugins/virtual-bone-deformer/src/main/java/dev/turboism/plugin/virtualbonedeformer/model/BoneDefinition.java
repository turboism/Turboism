package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of one virtual bone inside a {@link VirtualBoneRig}.
 *
 * @param boneId stable unique identifier within the rig
 * @param name human-readable bone name displayed in the Parts/Deformer trees and canvas overlay
 * @param parentBoneId optional parent bone identifier; empty for root bones or bones parented to a native deformer
 * @param length bone visual and IK segment length in canvas units (non-negative)
 * @param restTransform local bind/rest transform relative to parent
 * @param poseTransform additive local pose delta applied on top of {@code restTransform}
 * @param inheritMode Spine 2D transform inheritance mode
 * @param visible whether the bone overlay and tree visibility toggle are shown
 * @param locked whether interactive manipulation is locked
 * @param linkedTargetGuids native Cubism object GUIDs associated with this bone in the Parts tree
 * @param parentNativeDeformerGuid optional native Cubism deformer GUID acting as this bone's parent in the Deformer tree
 * @param childNativeObjectGuids native Cubism deformer/ArtMesh/ArtPath GUIDs nested beneath this bone in the Deformer tree
 * @param backingDeformerId optional native Cubism backing deformer ID (typically prefixed with
 *     {@link BoneDeformerIdentity#DEFORMER_ID_PREFIX}) linking this bone to a project deformer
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
        List<String> linkedTargetGuids,
        Optional<String> parentNativeDeformerGuid,
        List<String> childNativeObjectGuids,
        Optional<String> backingDeformerId) {

    /**
     * Backward-compatible 10-argument constructor defaulting Deformer tree native parent/child
     * links and backing deformer ID to empty.
     *
     * @param boneId stable unique identifier within the rig
     * @param name human-readable bone name displayed in the Parts/Deformer trees and canvas overlay
     * @param parentBoneId optional parent bone identifier
     * @param length bone visual and IK segment length in canvas units (non-negative)
     * @param restTransform local bind/rest transform relative to parent
     * @param poseTransform additive local pose delta applied on top of {@code restTransform}
     * @param inheritMode Spine 2D transform inheritance mode
     * @param visible whether the bone overlay and tree visibility toggle are shown
     * @param locked whether interactive manipulation is locked
     * @param linkedTargetGuids native Cubism object GUIDs associated with this bone in the Parts tree
     */
    public BoneDefinition(
            final String boneId,
            final String name,
            final Optional<String> parentBoneId,
            final double length,
            final BoneTransform restTransform,
            final BoneTransform poseTransform,
            final BoneInheritMode inheritMode,
            final boolean visible,
            final boolean locked,
            final List<String> linkedTargetGuids) {
        this(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids,
                Optional.empty(),
                List.of(),
                Optional.empty());
    }

    /**
     * Backward-compatible 12-argument constructor defaulting {@code backingDeformerId} to empty.
     *
     * @param boneId stable unique identifier within the rig
     * @param name human-readable bone name displayed in the Parts/Deformer trees and canvas overlay
     * @param parentBoneId optional parent bone identifier
     * @param length bone visual and IK segment length in canvas units (non-negative)
     * @param restTransform local bind/rest transform relative to parent
     * @param poseTransform additive local pose delta applied on top of {@code restTransform}
     * @param inheritMode Spine 2D transform inheritance mode
     * @param visible whether the bone overlay and tree visibility toggle are shown
     * @param locked whether interactive manipulation is locked
     * @param linkedTargetGuids native Cubism object GUIDs associated with this bone in the Parts tree
     * @param parentNativeDeformerGuid optional native Cubism deformer GUID acting as parent in the Deformer tree
     * @param childNativeObjectGuids native Cubism deformer/ArtMesh/ArtPath GUIDs nested beneath this bone
     */
    public BoneDefinition(
            final String boneId,
            final String name,
            final Optional<String> parentBoneId,
            final double length,
            final BoneTransform restTransform,
            final BoneTransform poseTransform,
            final BoneInheritMode inheritMode,
            final boolean visible,
            final boolean locked,
            final List<String> linkedTargetGuids,
            final Optional<String> parentNativeDeformerGuid,
            final List<String> childNativeObjectGuids) {
        this(
                boneId,
                name,
                parentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                Optional.empty());
    }

    /**
     * Validates bone identifiers, finite non-negative length, and defensive copies.
     *
     * @param boneId stable unique identifier within the rig
     * @param name human-readable bone name displayed in the Parts/Deformer trees and canvas overlay
     * @param parentBoneId optional parent bone identifier
     * @param length bone visual and IK segment length in canvas units (non-negative)
     * @param restTransform local bind/rest transform relative to parent
     * @param poseTransform additive local pose delta applied on top of {@code restTransform}
     * @param inheritMode Spine 2D transform inheritance mode
     * @param visible whether the bone overlay and tree visibility toggle are shown
     * @param locked whether interactive manipulation is locked
     * @param linkedTargetGuids native Cubism object GUIDs associated with this bone in the Parts tree
     * @param parentNativeDeformerGuid optional native Cubism deformer GUID acting as parent in the Deformer tree
     * @param childNativeObjectGuids native Cubism deformer/ArtMesh/ArtPath GUIDs nested beneath this bone
     * @param backingDeformerId optional native Cubism backing deformer ID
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
        parentNativeDeformerGuid = Objects.requireNonNull(parentNativeDeformerGuid, "parentNativeDeformerGuid");
        if (parentNativeDeformerGuid.isPresent()
                && parentNativeDeformerGuid.get().isBlank()) {
            throw new IllegalArgumentException("parentNativeDeformerGuid must not be blank when present");
        }
        childNativeObjectGuids = List.copyOf(Objects.requireNonNull(childNativeObjectGuids, "childNativeObjectGuids"));
        backingDeformerId = Objects.requireNonNull(backingDeformerId, "backingDeformerId");
        if (backingDeformerId.isPresent() && backingDeformerId.get().isBlank()) {
            throw new IllegalArgumentException("backingDeformerId must not be blank when present");
        }
    }

    /**
     * Returns a copy with an updated pose delta.
     *
     * @param newPose replacement pose transform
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated visibility.
     *
     * @param newVisible replacement visibility flag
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated lock state.
     *
     * @param newLocked replacement lock flag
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated name.
     *
     * @param newName replacement bone name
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated length.
     *
     * @param newLength replacement bone length
     * @return updated bone definition
     */
    public BoneDefinition withLength(final double newLength) {
        return new BoneDefinition(
                boneId,
                name,
                parentBoneId,
                newLength,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated linked native Cubism target GUIDs.
     *
     * @param newTargets replacement linked target GUID list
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
                newTargets,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated parent bone identifier.
     *
     * @param newParentBoneId replacement optional parent bone identifier
     * @return updated bone definition
     */
    public BoneDefinition withParentBoneId(final Optional<String> newParentBoneId) {
        return new BoneDefinition(
                boneId,
                name,
                newParentBoneId,
                length,
                restTransform,
                poseTransform,
                inheritMode,
                visible,
                locked,
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated native deformer parent GUID.
     *
     * @param newParentNativeDeformerGuid replacement optional native deformer parent GUID
     * @return updated bone definition
     */
    public BoneDefinition withParentNativeDeformerGuid(final Optional<String> newParentNativeDeformerGuid) {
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
                linkedTargetGuids,
                newParentNativeDeformerGuid,
                childNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with updated nested native child object GUIDs.
     *
     * @param newChildNativeObjectGuids replacement list of nested native child object GUIDs
     * @return updated bone definition
     */
    public BoneDefinition withChildNativeObjectGuids(final List<String> newChildNativeObjectGuids) {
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                newChildNativeObjectGuids,
                backingDeformerId);
    }

    /**
     * Returns a copy with an updated backing deformer ID (typically prefixed with
     * {@link BoneDeformerIdentity#DEFORMER_ID_PREFIX}).
     *
     * @param newBackingDeformerId replacement optional backing deformer ID
     * @return updated bone definition
     */
    public BoneDefinition withBackingDeformerId(final Optional<String> newBackingDeformerId) {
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
                linkedTargetGuids,
                parentNativeDeformerGuid,
                childNativeObjectGuids,
                newBackingDeformerId);
    }
}
