package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Snapshot of a timeline Form Animation edit effect ({@code CMvEffect_FormEdit}) attached to a
 * {@link AnimationTrackKind#LIVE2D_MODEL} track.
 *
 * @param applyEditResult whether Form Animation edits are applied to the rendered model
 * @param localFormAnimation whether Form Animation edits operate in local coordinate mode rather than global mode
 * @param flattenView whether the timeline flattens Form Animation rows in the view
 */
@CubismEditor
public record AnimationFormEditEffect(boolean applyEditResult, boolean localFormAnimation, boolean flattenView) {}
