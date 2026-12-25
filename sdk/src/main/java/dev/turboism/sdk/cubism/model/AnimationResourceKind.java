package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Classification of an animation document's linked resource entry in {@code CResourceManager}.
 */
@CubismEditor
public enum AnimationResourceKind {
    /** Linked Live2D Cubism model document ({@code .cmo3}). */
    MODEL,
    /** Linked embedded Live2D Cubism runtime model ({@code .moc3} / {@code .model3.json}). */
    MOC3,
    /** Linked audio/sound file. */
    SOUND,
    /** Linked still image file. */
    IMAGE,
    /** Linked guide-image sequence directory. */
    GUIDE_IMAGES,
    /** Linked QT clone resource. */
    QT_CLONE,
    /** Unclassified or host-specific resource entry. */
    OTHER
}
