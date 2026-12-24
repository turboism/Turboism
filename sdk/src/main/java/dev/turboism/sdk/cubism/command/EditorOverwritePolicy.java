package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/** Explicit destination collision policy for Editor file writes. */
@CubismEditor
public enum EditorOverwritePolicy {
    /** Reject existing option. */
    REJECT_EXISTING,
    /** Replace existing option. */
    REPLACE_EXISTING
}
