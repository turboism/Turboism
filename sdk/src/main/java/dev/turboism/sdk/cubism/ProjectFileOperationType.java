package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;

/** File-content lifecycle operation exposed by the Cubism editor. */
@CubismEditor
public enum ProjectFileOperationType {
    /** Create option. */
    CREATE,
    /** Open option. */
    OPEN,
    /** Save option. */
    SAVE,
    /** Close option. */
    CLOSE
}
