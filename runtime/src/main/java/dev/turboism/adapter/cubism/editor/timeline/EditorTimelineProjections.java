package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import java.util.Optional;

/**
 * Facade entry helpers for animation timeline projections.
 *
 * <p>The concrete projection types live in {@link ProjectedScene}, {@link ProjectedTrack},
 * {@link ProjectedFormAnimation}, {@link ProjectedAttribute}, and {@link TimelineProjectionValues}.</p>
 */
final class EditorTimelineProjections {

    private EditorTimelineProjections() {}

    static TimelineProjectionValues.HandleData handleData(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        return TimelineProjectionValues.handleData(core, controlPoint);
    }

    static Optional<AnimationBezierHandle> bezierHandle(
            final EditorTimelineAccessCore core, final Object controlPoint) {
        return TimelineProjectionValues.bezierHandle(core, controlPoint);
    }
}
