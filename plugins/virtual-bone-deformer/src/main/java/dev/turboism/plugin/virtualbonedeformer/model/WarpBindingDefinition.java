package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.List;
import java.util.Objects;

/**
 * Binds a {@link VirtualBoneRig} to a native Cubism {@code WarpDeformer} so bone deformations
 * drive and bake onto the warp grid control points.
 *
 * @param warpDeformerId native Cubism WarpDeformer ID (e.g. {@code D_WARP_01})
 * @param warpDeformerGuid native Cubism WarpDeformer GUID for Parts tree linking
 * @param skinningMethod skinning solver ({@link SkinningMethod#LBS} or {@link SkinningMethod#DQS})
 * @param maxRotationStepDeg maximum bone rotation delta (degrees) allowed between adjacent baked
 *     keyforms before intermediate keyform sampling is inserted
 * @param controlPointWeights explicit per-control-point weights; when empty, automatic geodesic/capsule
 *     weights are generated from rest-pose bones
 * @param autoWeightRadius influence radius used for automatic weight generation (positive)
 * @param autoWeightFalloff distance falloff exponent used for automatic weight generation (positive)
 */
public record WarpBindingDefinition(
        String warpDeformerId,
        String warpDeformerGuid,
        SkinningMethod skinningMethod,
        double maxRotationStepDeg,
        List<ControlPointWeights> controlPointWeights,
        double autoWeightRadius,
        double autoWeightFalloff) {

    /** Default maximum rotation delta per keyform interval to prevent linear-interpolation shrinkage. */
    public static final double DEFAULT_MAX_ROTATION_STEP_DEG = 20.0;

    /** Default influence radius for automatic capsule-distance skinning weights. */
    public static final double DEFAULT_AUTO_WEIGHT_RADIUS = 120.0;

    /** Default distance falloff exponent for automatic capsule-distance skinning weights. */
    public static final double DEFAULT_AUTO_WEIGHT_FALLOFF = 2.0;

    /**
     * Validates binding identifiers and positive numeric settings.
     *
     * @param warpDeformerId native WarpDeformer ID
     * @param warpDeformerGuid native WarpDeformer GUID
     * @param skinningMethod LBS or DQS
     * @param maxRotationStepDeg positive max rotation step in degrees
     * @param controlPointWeights optional explicit control point weights
     * @param autoWeightRadius positive auto-weight radius
     * @param autoWeightFalloff positive auto-weight falloff exponent
     */
    public WarpBindingDefinition {
        if (warpDeformerId == null || warpDeformerId.isBlank()) {
            throw new IllegalArgumentException("warpDeformerId must not be null or blank");
        }
        warpDeformerGuid = warpDeformerGuid == null ? "" : warpDeformerGuid.trim();
        skinningMethod = Objects.requireNonNull(skinningMethod, "skinningMethod");
        if (!Double.isFinite(maxRotationStepDeg) || maxRotationStepDeg <= 0.0) {
            throw new IllegalArgumentException(
                    "maxRotationStepDeg must be finite and positive, got " + maxRotationStepDeg);
        }
        controlPointWeights = List.copyOf(Objects.requireNonNull(controlPointWeights, "controlPointWeights"));
        if (!Double.isFinite(autoWeightRadius) || autoWeightRadius <= 0.0) {
            throw new IllegalArgumentException("autoWeightRadius must be finite and positive, got " + autoWeightRadius);
        }
        if (!Double.isFinite(autoWeightFalloff) || autoWeightFalloff <= 0.0) {
            throw new IllegalArgumentException(
                    "autoWeightFalloff must be finite and positive, got " + autoWeightFalloff);
        }
    }

    /**
     * Creates a default DQS WarpDeformer binding with automatic weights and 20-degree intermediate
     * keyform sampling.
     *
     * @param warpDeformerId native WarpDeformer ID
     * @param warpDeformerGuid native WarpDeformer GUID
     * @return default warp binding
     */
    public static WarpBindingDefinition defaults(final String warpDeformerId, final String warpDeformerGuid) {
        return new WarpBindingDefinition(
                warpDeformerId,
                warpDeformerGuid,
                SkinningMethod.DQS,
                DEFAULT_MAX_ROTATION_STEP_DEG,
                List.of(),
                DEFAULT_AUTO_WEIGHT_RADIUS,
                DEFAULT_AUTO_WEIGHT_FALLOFF);
    }
}
