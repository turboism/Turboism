package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Coordinate scope of a Form Animation override on an {@link AnimationTrack}. */
@CubismEditor
public enum AnimationFormScope {
    /** Global (canvas-space) Form Animation override. */
    GLOBAL,
    /** Local (parent-deformer-space) Form Animation override. */
    LOCAL
}
