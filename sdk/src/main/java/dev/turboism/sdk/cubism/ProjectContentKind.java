package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;

/** Semantic kind of a file-backed entry owned by the current Cubism project. */
@CubismEditor
public enum ProjectContentKind {
    /** Model option. */
    MODEL,
    /** Animation option. */
    ANIMATION,
    /** Image option. */
    IMAGE,
    /** Game data option. */
    GAME_DATA,
    /** Other option. */
    OTHER
}
