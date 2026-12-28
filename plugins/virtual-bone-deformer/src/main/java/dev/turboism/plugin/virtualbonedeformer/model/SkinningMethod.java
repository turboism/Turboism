package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Skinning algorithm used to deform {@code WarpDeformer} grid control points from virtual bones.
 */
public enum SkinningMethod {
    /** Linear Blend Skinning (weighted affine matrix blend). */
    LBS,
    /** 2D Dual Quaternion Skinning (volume-preserving rigid rotation blend with scale support). */
    DQS
}
