package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Frame numbering base configured on a Cubism animation scene.
 *
 * <p>Maps directly to Cubism Editor's {@code CFrameIndexType} enum.</p>
 */
@CubismEditor
public enum AnimationFrameIndexType {

    /** Timeline frame indices start at {@code 0}. */
    ZERO_INDEX,

    /** Timeline frame indices start at {@code 1}. */
    ONE_INDEX
}
