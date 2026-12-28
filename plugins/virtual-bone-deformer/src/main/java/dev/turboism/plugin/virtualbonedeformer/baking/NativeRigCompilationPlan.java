package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable compilation plan mapping a {@code VirtualBoneRig} to native Cubism Editor objects:
 * parent-first {@code RotationDeformer} chains, Glue Skinning requests, and native
 * {@link PhysicsSettings.DocumentSpec} pendulum groups.
 *
 * @param rigId source virtual bone rig ID
 * @param rotationDeformers parent-first native RotationDeformer specifications
 * @param skinningRequests native Glue Skinning requests for bound ArtMeshes
 * @param physicsDocument optional native PhysicsSettings document spec synthesized from 4-DOF configs
 */
public record NativeRigCompilationPlan(
        String rigId,
        List<RotationDeformerSpec> rotationDeformers,
        List<SkinningService.ApplyRequest> skinningRequests,
        Optional<PhysicsSettings.DocumentSpec> physicsDocument) {

    /**
     * Specification for one native {@code RotationDeformer} compiled from a virtual bone.
     *
     * @param boneId source virtual bone ID
     * @param deformerId generated native RotationDeformer ID
     * @param name display name
     * @param parentDeformerId optional parent RotationDeformer ID
     * @param originX world rest origin X
     * @param originY world rest origin Y
     * @param baseAngleDeg world rest base angle in degrees
     * @param length bone length used as deformer visual radius
     * @param rotationParameterId generated Cubism rotation parameter ID
     * @param maxRotationAngleDeg symmetric parameter rotation range in degrees
     */
    public record RotationDeformerSpec(
            String boneId,
            String deformerId,
            String name,
            Optional<String> parentDeformerId,
            float originX,
            float originY,
            float baseAngleDeg,
            float length,
            String rotationParameterId,
            float maxRotationAngleDeg) {

        /**
         * Validates required identifiers.
         *
         * @param boneId source bone ID
         * @param deformerId target deformer ID
         * @param name display name
         * @param parentDeformerId optional parent deformer ID
         * @param originX origin X
         * @param originY origin Y
         * @param baseAngleDeg base angle in degrees
         * @param length segment length
         * @param rotationParameterId parameter ID
         * @param maxRotationAngleDeg max angle range
         */
        public RotationDeformerSpec {
            if (boneId == null || boneId.isBlank()) {
                throw new IllegalArgumentException("boneId must not be null or blank");
            }
            if (deformerId == null || deformerId.isBlank()) {
                throw new IllegalArgumentException("deformerId must not be null or blank");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
            parentDeformerId = Objects.requireNonNull(parentDeformerId, "parentDeformerId");
            if (rotationParameterId == null || rotationParameterId.isBlank()) {
                throw new IllegalArgumentException("rotationParameterId must not be null or blank");
            }
        }
    }

    /**
     * Validates and copies plan collections.
     *
     * @param rigId source rig ID
     * @param rotationDeformers rotation deformer specs
     * @param skinningRequests glue skinning requests
     * @param physicsDocument optional native physics settings spec
     */
    public NativeRigCompilationPlan {
        if (rigId == null || rigId.isBlank()) {
            throw new IllegalArgumentException("rigId must not be null or blank");
        }
        rotationDeformers = List.copyOf(Objects.requireNonNull(rotationDeformers, "rotationDeformers"));
        skinningRequests = List.copyOf(Objects.requireNonNull(skinningRequests, "skinningRequests"));
        physicsDocument = Objects.requireNonNull(physicsDocument, "physicsDocument");
    }
}
