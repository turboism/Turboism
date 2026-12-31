package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Native whole-track shift dispatch for {@link ProjectedTrack}, delegating to the host's
 * JSON-externalized timeline track-shift helper inside a single {@code ACEditMode} /
 * {@code GroupUndo} transaction.
 */
final class ProjectedTrackShiftSupport {

    private static final String SHIFT_LABEL = "Turboism: Shift Animation Track";

    private ProjectedTrackShiftSupport() {}

    static void shiftBy(final ProjectedTrack track, final int deltaFrames, final boolean includeChildren) {
        EditorHostThread.dispatch("Cubism animation track shift", () -> {
            track.core.requireWriteAuthorization();
            track.core.requireCurrent();
            if (deltaFrames == 0) {
                return null;
            }
            executeShiftOnEdt(track, deltaFrames, includeChildren, SHIFT_LABEL);
            return null;
        });
    }

    static void shiftStartFrame(final ProjectedTrack track, final int newStartFrame, final boolean includeChildren) {
        EditorHostThread.dispatch("Cubism animation track shift", () -> {
            track.core.requireWriteAuthorization();
            track.core.requireCurrent();
            final int currentStart = trackStart(track.core, track.trackSource);
            final int deltaFrames = newStartFrame - currentStart;
            if (deltaFrames == 0) {
                return null;
            }
            executeShiftOnEdt(track, deltaFrames, includeChildren, "Turboism: Set Track Start Frame");
            return null;
        });
    }

    private static void executeShiftOnEdt(
            final ProjectedTrack track, final int deltaFrames, final boolean includeChildren, final String label) {
        final EditorTimelineAccessCore core = track.core;
        final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();

        if (!isEditableInHierarchy(core, track.trackSource)) {
            throw new IllegalStateException("Animation track is not editable in hierarchy: " + track.guid);
        }

        final Object shiftUtilsInstance = tc.timelineTrackShiftUtilsInstance().readStatic();
        if (shiftUtilsInstance == null) {
            throw new IllegalStateException("Host timeline track-shift helper singleton is null.");
        }

        final Map<Object, Integer> expectedStarts = new LinkedHashMap<>();
        final List<Supplier<Object>> undoFactories = new ArrayList<>();
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        collectShiftPlan(
                core,
                tc,
                track.trackSource,
                deltaFrames,
                includeChildren,
                label,
                visited,
                expectedStarts,
                undoFactories);

        if (undoFactories.isEmpty()) {
            throw new IllegalStateException("No native undo entries were collected for track shift: " + track.guid);
        }

        final Object sceneDocument = core.sceneDocument(track.fileContent, track.sceneSource);
        core.writeWithUndos(
                sceneDocument,
                label,
                undoFactories,
                () -> tc.timelineTrackShiftUtilsShiftTrack()
                        .invoke(shiftUtilsInstance, track.trackSource, deltaFrames, includeChildren),
                () -> verifyExpectedStarts(core, expectedStarts));
    }

    private static void collectShiftPlan(
            final EditorTimelineAccessCore core,
            final GeneratedTimelineTrackCurveCallSites tc,
            final Object currentTrack,
            final int deltaFrames,
            final boolean includeChildren,
            final String label,
            final IdentityHashMap<Object, Boolean> visited,
            final Map<Object, Integer> expectedStarts,
            final List<Supplier<Object>> undoFactories) {
        if (currentTrack == null || visited.putIfAbsent(currentTrack, Boolean.TRUE) != null) {
            return;
        }
        if (isEditableInHierarchy(core, currentTrack)) {
            expectedStarts.put(currentTrack, trackStart(core, currentTrack) + deltaFrames);
        }

        final Object handler = tc.trackSourceHandler().invoke(currentTrack);
        if (handler == null) {
            throw new IllegalStateException("Animation track returned null TrackHandler.");
        }
        undoFactories.add(() ->
                requireUndo(tc.trackHandlerCreateSequenceUndo().invoke(handler, label), "TrackHandler sequence undo"));
        undoFactories.add(() -> requireUndo(
                tc.trackHandlerCreateBasicDataUndo().invoke(handler, label), "TrackHandler basic data undo"));

        if (tc.trackModelClass().isInstance(currentTrack)) {
            final Object formAnimationSet = tc.trackModelFormAnimationSet().invoke(currentTrack);
            if (formAnimationSet != null) {
                undoFactories.add(() -> requireUndo(
                        tc.formAnimationSetPrepareUndo().invoke(formAnimationSet),
                        "FormAnimationSet prepareUndoForAllFrames"));
            }
        }

        if (includeChildren && tc.trackGroupClass().isInstance(currentTrack)) {
            final List<?> validChildren = core.list(
                    tc.trackGroupLinkValidChildren().invoke(currentTrack),
                    "Editor animation group link-valid child tracks");
            for (final Object child : validChildren) {
                collectShiftPlan(core, tc, child, deltaFrames, true, label, visited, expectedStarts, undoFactories);
            }
        }
    }

    private static boolean isEditableInHierarchy(final EditorTimelineAccessCore core, final Object trackSource) {
        final GeneratedTimelineTrackCurveCallSites tc = core.handles().trackCurve();
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        Object cursor = trackSource;
        while (cursor != null && seen.putIfAbsent(cursor, Boolean.TRUE) == null) {
            if (!core.flag(tc.trackSourceEditable().invoke(cursor), "Editor animation track editability")) {
                return false;
            }
            cursor = tc.trackSourceParent().invoke(cursor);
        }
        return true;
    }

    private static int trackStart(final EditorTimelineAccessCore core, final Object trackSource) {
        return core.intValue(
                core.handles().trackCurve().trackSourceStart().invoke(trackSource),
                "Editor animation track start frame");
    }

    private static boolean verifyExpectedStarts(
            final EditorTimelineAccessCore core, final Map<Object, Integer> expectedStarts) {
        for (final Map.Entry<Object, Integer> entry : expectedStarts.entrySet()) {
            if (trackStart(core, entry.getKey()) != entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    private static Object requireUndo(final Object undo, final String description) {
        if (undo == null) {
            throw new IllegalStateException("Host returned null undo entry for " + description);
        }
        return undo;
    }
}
