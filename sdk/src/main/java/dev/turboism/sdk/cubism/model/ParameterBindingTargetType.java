package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Supported Editor authoring target families for parameter bindings. */
@CubismEditor
public enum ParameterBindingTargetType {
    ART_MESH,
    ART_PATH,
    WARP_DEFORMER,
    ROTATION_DEFORMER
}
