/**
 * Animation timeline, scene/track/attribute projections, animation resource management,
 * and animation parameter bookmark services for the Cubism Editor adapter.
 *
 * <p>Internal to {@code :runtime}. Only explicit entry points ({@link EditorAnimationTimelineAccess},
 * {@link EditorAnimationModelReplacementService}, {@link NativeAnimationParameterBookmarkService})
 * are {@code public}; projection implementations and value records stay package-private.</p>
 */
package dev.turboism.adapter.cubism.editor.timeline;
