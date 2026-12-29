package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Fixed anchor endpoint used when affinely scaling a timeline selection via
 * {@link AnimationCurveTools#planSelectionRetime(AnimationSelectionRetimePlanRequest)} or
 * {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)}.
 */
@CubismEditor
public enum AnimationRetimeAnchor {
    /** Keeps the earliest selected frame fixed and scales later frames relative to it. */
    EARLIEST,
    /** Keeps the latest selected frame fixed and scales earlier frames relative to it. */
    LATEST
}
