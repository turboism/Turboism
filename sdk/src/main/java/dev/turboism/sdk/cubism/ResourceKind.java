package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;

/** Non-document assets referenced by model or animation project content. */
@CubismEditor
public enum ResourceKind {
    /** PSD option. */
    PSD,
    /** Image option. */
    IMAGE,
    /** Audio option. */
    AUDIO,
    /** Other option. */
    OTHER
}
