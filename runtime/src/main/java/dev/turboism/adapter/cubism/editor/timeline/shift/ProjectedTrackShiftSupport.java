package dev.turboism.adapter.cubism.editor.timeline.shift;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * Native whole-track shift dispatch for projected animation tracks, delegating to the host's
 * JSON-externalized timeline track-shift helper inside a single {@code ACEditMode} /
 * {@code GroupUndo} transaction.
 */
public final class ProjectedTrackShiftSupport {

    private static final String SHIFT_LABEL = "Turboism: Shift Animation Track";
    private static final String SET_START_LABEL = "Turboism: Set Track Start Frame";

    /** Invokes the host's native whole-track shift helper method. */
    @FunctionalInterface
    public interface ShiftInvoker {
        /**
         * Shifts {@code trackSource} by {@code deltaFrames} using {@code utilsInstance}.
         *
         * @param utilsInstance host timeline track-shift singleton
         * @param trackSource host {@code ICMvTrack_Source}
         * @param deltaFrames relative frame offset
         * @param includeChildren whether group child tracks are shifted recursively
         */
        void shift(Object utilsInstance, Object trackSource, int deltaFrames, boolean includeChildren);
    }

    /** Executes a multi-undo host write transaction on the EDT with post-write verification. */
    @FunctionalInterface
    public interface MultiUndoWriter {
        /**
         * Runs {@code mutation} inside a single {@code GroupUndo} transaction with the supplied
         * undo entry factories and verifies the resulting host state.
         *
         * @param sceneDocument host scene document
         * @param label undo transaction label
         * @param undoFactories ordered native undo entry factories
         * @param mutation host mutation runnable
         * @param verifyApplied post-mutation state verification predicate
         */
        void write(
                Object sceneDocument,
                String label,
                List<Supplier<Object>> undoFactories,
                Runnable mutation,
                BooleanSupplier verifyApplied);
    }

    /**
     * Host-bridge seam supplied by {@code ProjectedTrack} so track-shift orchestration remains
     * decoupled from package-private members of the parent timeline package.
     *
     * @param requireWriteAuthorization ensures timeline writes are authorized
     * @param requireCurrent ensures the owning timeline snapshot is still current
     * @param trackSource host {@code ICMvTrack_Source}
     * @param trackGuid track GUID for diagnostic messages
     * @param sceneDocument resolves the owning host scene document
     * @param shiftUtilsInstance reads the host timeline track-shift helper singleton
     * @param shiftTrack invokes the host whole-track shift helper
     * @param trackHandler reads {@code ICMvTrack_Source.getHandler()}
     * @param createSequenceUndo creates a {@code TrackHandler} sequence undo entry
     * @param createBasicDataUndo creates a {@code TrackHandler} basic-data undo entry
     * @param isModelTrack tests whether a track is a {@code CMvTrack_Live2DModel_Source}
     * @param modelFormAnimationSet reads {@code getFormAnimationSet()} on a model track
     * @param prepareFormAnimationUndo prepares {@code FormAnimationSet} undo for all frames
     * @param isGroupTrack tests whether a track is a {@code CMvTrack_Group_Source}
     * @param groupLinkValidChildren reads {@code getLinkValidChildTracks()} on a group track
     * @param isTrackEditable reads editability of a track
     * @param trackParent reads the parent track of a track
     * @param trackStart reads the current start frame of a track
     * @param writeWithUndos executes the mutation inside a single native {@code GroupUndo}
     */
    public record ShiftContext(
            Runnable requireWriteAuthorization,
            Runnable requireCurrent,
            Object trackSource,
            String trackGuid,
            Supplier<Object> sceneDocument,
            Supplier<Object> shiftUtilsInstance,
            ShiftInvoker shiftTrack,
            Function<Object, Object> trackHandler,
            BiFunction<Object, String, Object> createSequenceUndo,
            BiFunction<Object, String, Object> createBasicDataUndo,
            Predicate<Object> isModelTrack,
            Function<Object, Object> modelFormAnimationSet,
            Function<Object, Object> prepareFormAnimationUndo,
            Predicate<Object> isGroupTrack,
            Function<Object, List<?>> groupLinkValidChildren,
            Predicate<Object> isTrackEditable,
            Function<Object, Object> trackParent,
            ToIntFunction<Object> trackStart,
            MultiUndoWriter writeWithUndos) {}

    private ProjectedTrackShiftSupport() {}

    /**
     * Shifts the track by {@code deltaFrames} on the host EDT inside a single native undo step.
     *
     * @param ctx host-bridge shift context
     * @param deltaFrames relative frame offset
     * @param includeChildren whether group child tracks are shifted recursively
     */
    public static void shiftBy(final ShiftContext ctx, final int deltaFrames, final boolean includeChildren) {
        EditorHostThread.dispatch("Cubism animation track shift", () -> {
            ctx.requireWriteAuthorization().run();
            ctx.requireCurrent().run();
            if (deltaFrames == 0) {
                return null;
            }
            executeShiftOnEdt(ctx, deltaFrames, includeChildren, SHIFT_LABEL);
            return null;
        });
    }

    /**
     * Shifts the track so its start frame becomes {@code newStartFrame} on the host EDT inside a
     * single native undo step.
     *
     * @param ctx host-bridge shift context
     * @param newStartFrame target start frame
     * @param includeChildren whether group child tracks are shifted recursively
     */
    public static void shiftStartFrame(final ShiftContext ctx, final int newStartFrame, final boolean includeChildren) {
        EditorHostThread.dispatch("Cubism animation track shift", () -> {
            ctx.requireWriteAuthorization().run();
            ctx.requireCurrent().run();
            final int currentStart = ctx.trackStart().applyAsInt(ctx.trackSource());
            final int deltaFrames = newStartFrame - currentStart;
            if (deltaFrames == 0) {
                return null;
            }
            executeShiftOnEdt(ctx, deltaFrames, includeChildren, SET_START_LABEL);
            return null;
        });
    }

    private static void executeShiftOnEdt(
            final ShiftContext ctx, final int deltaFrames, final boolean includeChildren, final String label) {
        if (!isEditableInHierarchy(ctx, ctx.trackSource())) {
            throw new IllegalStateException("Animation track is not editable in hierarchy: " + ctx.trackGuid());
        }

        final Object shiftUtilsInstance = ctx.shiftUtilsInstance().get();
        if (shiftUtilsInstance == null) {
            throw new IllegalStateException("Host timeline track-shift helper singleton is null.");
        }

        final Map<Object, Integer> expectedStarts = new LinkedHashMap<>();
        final List<Supplier<Object>> undoFactories = new ArrayList<>();
        final IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        collectShiftPlan(
                ctx, ctx.trackSource(), deltaFrames, includeChildren, label, visited, expectedStarts, undoFactories);

        if (undoFactories.isEmpty()) {
            throw new IllegalStateException(
                    "No native undo entries were collected for track shift: " + ctx.trackGuid());
        }

        final Object sceneDocument = ctx.sceneDocument().get();
        ctx.writeWithUndos()
                .write(
                        sceneDocument,
                        label,
                        undoFactories,
                        () -> ctx.shiftTrack()
                                .shift(shiftUtilsInstance, ctx.trackSource(), deltaFrames, includeChildren),
                        () -> verifyExpectedStarts(ctx, expectedStarts));
    }

    private static void collectShiftPlan(
            final ShiftContext ctx,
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
        if (isEditableInHierarchy(ctx, currentTrack)) {
            expectedStarts.put(currentTrack, ctx.trackStart().applyAsInt(currentTrack) + deltaFrames);
        }

        final Object handler = ctx.trackHandler().apply(currentTrack);
        if (handler == null) {
            throw new IllegalStateException("Animation track returned null TrackHandler.");
        }
        undoFactories.add(
                () -> requireUndo(ctx.createSequenceUndo().apply(handler, label), "TrackHandler sequence undo"));
        undoFactories.add(
                () -> requireUndo(ctx.createBasicDataUndo().apply(handler, label), "TrackHandler basic data undo"));

        if (ctx.isModelTrack().test(currentTrack)) {
            final Object formAnimationSet = ctx.modelFormAnimationSet().apply(currentTrack);
            if (formAnimationSet != null) {
                undoFactories.add(() -> requireUndo(
                        ctx.prepareFormAnimationUndo().apply(formAnimationSet),
                        "FormAnimationSet prepareUndoForAllFrames"));
            }
        }

        if (includeChildren && ctx.isGroupTrack().test(currentTrack)) {
            for (final Object child : ctx.groupLinkValidChildren().apply(currentTrack)) {
                collectShiftPlan(ctx, child, deltaFrames, true, label, visited, expectedStarts, undoFactories);
            }
        }
    }

    private static boolean isEditableInHierarchy(final ShiftContext ctx, final Object trackSource) {
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        Object cursor = trackSource;
        while (cursor != null && seen.putIfAbsent(cursor, Boolean.TRUE) == null) {
            if (!ctx.isTrackEditable().test(cursor)) {
                return false;
            }
            cursor = ctx.trackParent().apply(cursor);
        }
        return true;
    }

    private static boolean verifyExpectedStarts(final ShiftContext ctx, final Map<Object, Integer> expectedStarts) {
        for (final Map.Entry<Object, Integer> entry : expectedStarts.entrySet()) {
            if (ctx.trackStart().applyAsInt(entry.getKey()) != entry.getValue()) {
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
