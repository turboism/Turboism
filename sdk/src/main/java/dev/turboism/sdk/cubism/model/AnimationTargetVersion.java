package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Target export environment configured on a Cubism animation document or animation scene.
 *
 * <p>Maps directly to Cubism Editor's {@code CETargetVersion.Animation} enum.</p>
 */
@CubismEditor
public enum AnimationTargetVersion {

    /** No specific animation target environment has been selected. */
    UNSELECTED,

    /** Targets video / movie export workflows. */
    FOR_MOVIE,

    /** Targets the Live2D Cubism SDK for Unity runtime. */
    FOR_UNITY_SDK,

    /** Targets general Live2D Cubism SDK runtimes. */
    FOR_SDK,

    /** Targets the Live2D Cubism AE Plugin for Adobe After Effects. */
    FOR_AE_PLUGIN
}
