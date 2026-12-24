package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Classification of one animation timeline track.
 *
 * <p>{@link #OTHER} covers host track families this SDK does not yet classify;
 * those tracks still expose identity, flags, timing, and attributes.</p>
 */
@CubismEditor
public enum AnimationTrackKind {
    /** Group option. */
    GROUP,
    /** Live2d model option. */
    LIVE2D_MODEL,
    /** Scene option. */
    SCENE,
    /** Image option. */
    IMAGE,
    /** Guide image option. */
    GUIDE_IMAGE,
    /** Text option. */
    TEXT,
    /** MOC 3 option. */
    MOC3,
    /** Sound option. */
    SOUND,
    /** Other option. */
    OTHER
}
