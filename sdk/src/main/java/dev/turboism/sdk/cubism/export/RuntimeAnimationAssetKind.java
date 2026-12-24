package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;

/** Supported Cubism runtime animation asset formats produced by {@link RuntimeAnimationExporter}. */
@CubismEditor
public enum RuntimeAnimationAssetKind {
    /** Live2D Cubism Motion3 keyframe curve asset ({@code .motion3.json}). */
    MOTION3(".motion3.json"),
    /** Live2D Cubism Expression3 parameter blend asset ({@code .exp3.json}). */
    EXP3(".exp3.json"),
    /** Live2D Cubism Pose3 mutually-exclusive part group asset ({@code .pose3.json}). */
    POSE3(".pose3.json"),
    /** Live2D Cubism Motion Fade timing asset ({@code .fade.json}). */
    FADE(".fade.json"),
    /** Live2D Cubism UserData3 metadata asset ({@code .userdata3.json}). */
    USERDATA3(".userdata3.json");

    private final String suffix;

    RuntimeAnimationAssetKind(final String suffix) {
        this.suffix = suffix;
    }

    /**
     * Canonical Cubism runtime filename suffix for this asset kind.
     *
     * @return the suffix
     */
    public String suffix() {
        return suffix;
    }
}
