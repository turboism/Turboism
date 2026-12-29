package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Adaptation mode recorded on an {@link AnimationAttribute} ({@code ICMvAttr.AdaptType}).
 *
 * <p>Controls how the host applies this attribute's animated values relative to base parameter or
 * property values.</p>
 */
@CubismEditor
public enum AnimationAttributeAdaptType {
    /** Host default / unspecified adaptation mode ({@code ICMvAttr.AdaptType.Undefined}). */
    UNDEFINED,
    /** Absolute value adaptation mode ({@code ICMvAttr.AdaptType.Absolute}). */
    ABSOLUTE,
    /** Relative value adaptation mode ({@code ICMvAttr.AdaptType.Relative}). */
    RELATIVE
}
