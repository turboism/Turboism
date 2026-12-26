package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Objects;

/**
 * Reads and edits Cubism Animator parameter bookmarks — the reusable parameter sets an artist
 * pins onto a model track of an animation scene — across reviewed Cubism Editor versions
 * ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>A bookmark belongs to one {@code LIVE2D_MODEL} or {@code MOC3} track: it carries a title, an
 * ordered parameter list, and the track/canvas/view/window coordinates its label is drawn at. The
 * scene keeps one ordered list of <em>carrier</em> tracks plus the per-track label order, which
 * this service exposes as {@link ParameterBookmarkSceneSnapshot} and edits through the same native
 * {@code ACEditMode} undo envelope the Animator uses, so every call is one undoable step.</p>
 *
 * <p>Every write runs on the Cubism Editor host thread and commits as a single native undo step.
 * All operations fail closed with {@link IllegalStateException} when no animation scene is active,
 * and with {@link IllegalArgumentException} when the addressed track GUID, label index, or target
 * track cannot carry parameter bookmarks.</p>
 */
@CubismEditor(from = "5.0.00")
public interface AnimationParameterBookmarkService {

    /**
     * Reads the bookmark state of the active animation scene.
     *
     * @return immutable scene snapshot
     * @throws IllegalStateException when no animation scene is active
     */
    ParameterBookmarkSceneSnapshot scene();

    /**
     * Reads the bookmark state of one named animation scene.
     *
     * @param sceneName scene name of the target animation scene
     * @return immutable scene snapshot
     * @throws IllegalArgumentException when no scene carries that name
     */
    ParameterBookmarkSceneSnapshot scene(String sceneName);

    /**
     * Reads every animation scene that belongs to the active project.
     *
     * @return immutable scene snapshots in project order
     */
    List<ParameterBookmarkSceneSnapshot> scenes();

    /**
     * Creates one bookmark on a carrier track in a single native undo step.
     *
     * @param request bookmark creation request
     * @return the created bookmark as projected after the commit
     */
    ParameterBookmarkSnapshot createLabel(ParameterBookmarkCreateRequest request);

    /**
     * Renames one bookmark in a single native undo step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that owns the bookmark
     * @param labelIndex position of the bookmark inside the track's label order
     * @param title replacement title
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot renameLabel(String sceneName, String trackGuid, int labelIndex, String title);

    /**
     * Replaces the parameter list of one bookmark in a single native undo step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that owns the bookmark
     * @param labelIndex position of the bookmark inside the track's label order
     * @param paramIds replacement parameter list
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot updateLabelParameters(
            String sceneName, String trackGuid, int labelIndex, List<ParameterId> paramIds);

    /**
     * Replaces the label coordinates of one bookmark in a single native undo step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that owns the bookmark
     * @param labelIndex position of the bookmark inside the track's label order
     * @param position replacement label coordinates
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot updateLabelPosition(
            String sceneName, String trackGuid, int labelIndex, ParameterBookmarkPosition position);

    /**
     * Deletes one bookmark in a single native undo step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that owns the bookmark
     * @param labelIndex position of the bookmark inside the track's label order
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot deleteLabel(String sceneName, String trackGuid, int labelIndex);

    /**
     * Reorders one bookmark inside its track's label order in a single native undo step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that owns the bookmark
     * @param fromIndex current position of the bookmark
     * @param toIndex destination position of the bookmark
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot moveLabel(String sceneName, String trackGuid, int fromIndex, int toIndex);

    /**
     * Reorders one carrier track inside the scene's carrier track order in a single native undo
     * step.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the carrier track to move
     * @param toIndex destination position inside the carrier track order
     * @return refreshed scene snapshot
     */
    ParameterBookmarkSceneSnapshot moveCarrierTrack(String sceneName, String trackGuid, int toIndex);

    /**
     * Copies bookmarks from one carrier track onto one or more carrier tracks without opening the
     * Cubism label copy dialog.
     *
     * @param request copy request
     * @return per-target copy summary
     */
    ParameterBookmarkCopyResult copyLabels(ParameterBookmarkCopyRequest request);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static AnimationParameterBookmarkService unavailable() {
        return UnavailableAnimationParameterBookmarkService.INSTANCE;
    }

    /**
     * Label coordinates of one parameter bookmark.
     *
     * <p>Cubism stores the same label in four coordinate spaces; all four round-trip through this
     * record so a caller can move a label between view modes without losing the others.</p>
     *
     * @param trackPosition position on the owning track
     * @param canvasPosition position on the scene canvas
     * @param viewPosition position as a percentage of the view rectangle
     * @param windowX last dragged window X offset
     * @param windowY last dragged window Y offset
     */
    record ParameterBookmarkPosition(
            Point2 trackPosition, Point2 canvasPosition, Point2 viewPosition, int windowX, int windowY) {

        /**
         * Validates and defaults the coordinate spaces.
         *
         * @param trackPosition position on the owning track
         * @param canvasPosition position on the scene canvas
         * @param viewPosition position as a percentage of the view rectangle
         * @param windowX last dragged window X offset
         * @param windowY last dragged window Y offset
         */
        public ParameterBookmarkPosition {
            trackPosition = trackPosition == null ? new Point2(0F, 0F) : trackPosition;
            canvasPosition = canvasPosition == null ? new Point2(0F, 0F) : canvasPosition;
            viewPosition = viewPosition == null ? new Point2(0F, 0F) : viewPosition;
        }
    }

    /**
     * Immutable snapshot of one parameter bookmark.
     *
     * @param index position of the bookmark inside its track's label order
     * @param title bookmark title
     * @param paramIds ordered parameters the bookmark pins
     * @param position label coordinates
     */
    record ParameterBookmarkSnapshot(
            int index, String title, List<ParameterId> paramIds, ParameterBookmarkPosition position) {

        /**
         * Validates and copies the bookmark.
         *
         * @param index position inside the track's label order
         * @param title bookmark title
         * @param paramIds pinned parameters
         * @param position label coordinates
         */
        public ParameterBookmarkSnapshot {
            if (index < 0) {
                throw new IllegalArgumentException("index must be non-negative");
            }
            title = title == null ? "" : title;
            paramIds = paramIds == null ? List.of() : List.copyOf(paramIds);
            position = position == null ? new ParameterBookmarkPosition(null, null, null, 0, 0) : position;
        }
    }

    /**
     * Immutable snapshot of the parameter bookmarks one carrier track holds.
     *
     * @param trackGuid GUID of the model track
     * @param trackName host track name
     * @param labels bookmarks of that track, in label order
     */
    record ParameterBookmarkTrackSnapshot(String trackGuid, String trackName, List<ParameterBookmarkSnapshot> labels) {

        /**
         * Validates and copies the track bookmarks.
         *
         * @param trackGuid GUID of the model track
         * @param trackName host track name
         * @param labels bookmarks in label order
         */
        public ParameterBookmarkTrackSnapshot {
            trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
            trackName = trackName == null ? "" : trackName;
            labels = labels == null ? List.of() : List.copyOf(labels);
        }
    }

    /**
     * Immutable snapshot of every parameter bookmark an animation scene declares.
     *
     * @param sceneName scene name
     * @param sceneGuid host scene GUID
     * @param carrierTrackGuids carrier track order the scene keeps
     * @param tracks bookmarks grouped by carrier track, in carrier order
     */
    record ParameterBookmarkSceneSnapshot(
            String sceneName,
            String sceneGuid,
            List<String> carrierTrackGuids,
            List<ParameterBookmarkTrackSnapshot> tracks) {

        /**
         * Validates and copies the scene snapshot.
         *
         * @param sceneName scene name
         * @param sceneGuid host scene GUID
         * @param carrierTrackGuids carrier track order
         * @param tracks bookmarks grouped by carrier track
         */
        public ParameterBookmarkSceneSnapshot {
            sceneName = sceneName == null ? "" : sceneName;
            sceneGuid = sceneGuid == null ? "" : sceneGuid;
            carrierTrackGuids = carrierTrackGuids == null ? List.of() : List.copyOf(carrierTrackGuids);
            tracks = tracks == null ? List.of() : List.copyOf(tracks);
        }
    }

    /**
     * Request for creating one parameter bookmark.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param trackGuid GUID of the model track that receives the bookmark
     * @param title bookmark title
     * @param paramIds ordered parameters the bookmark pins
     * @param position label coordinates, or {@code null} for the origin
     */
    record ParameterBookmarkCreateRequest(
            String sceneName,
            String trackGuid,
            String title,
            List<ParameterId> paramIds,
            ParameterBookmarkPosition position) {

        /**
         * Validates and copies the request.
         *
         * @param sceneName target scene name
         * @param trackGuid owning model track GUID
         * @param title bookmark title
         * @param paramIds pinned parameters
         * @param position label coordinates
         */
        public ParameterBookmarkCreateRequest {
            sceneName = sceneName == null ? "" : sceneName;
            trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
            title = Objects.requireNonNull(title, "title");
            paramIds = paramIds == null ? List.of() : List.copyOf(paramIds);
            position = position == null ? new ParameterBookmarkPosition(null, null, null, 0, 0) : position;
        }
    }

    /**
     * Conflict policy applied when a copied bookmark collides with one the target track already
     * holds.
     */
    enum ParameterBookmarkConflictPolicy {

        /** Keeps the existing bookmark when the target already pins the same parameter set. */
        SKIP_DUPLICATE_PARAMETERS,

        /** Replaces the parameters of the existing bookmark that carries the same title. */
        OVERWRITE_SAME_TITLE,

        /** Always appends a new bookmark, even when the title or parameter set repeats. */
        APPEND_COPY
    }

    /**
     * Request for copying bookmarks between carrier tracks of one scene.
     *
     * @param sceneName target scene name, or an empty string for the active scene
     * @param sourceTrackGuid GUID of the track the bookmarks are read from
     * @param targetTrackGuids GUIDs of the tracks that receive the bookmarks
     * @param labelIndices source label indices to copy, or an empty list to copy every label
     * @param conflictPolicy conflict policy applied on every target track
     */
    record ParameterBookmarkCopyRequest(
            String sceneName,
            String sourceTrackGuid,
            List<String> targetTrackGuids,
            List<Integer> labelIndices,
            ParameterBookmarkConflictPolicy conflictPolicy) {

        /**
         * Validates and copies the request.
         *
         * @param sceneName target scene name
         * @param sourceTrackGuid source track GUID
         * @param targetTrackGuids target track GUIDs
         * @param labelIndices source label indices
         * @param conflictPolicy conflict policy
         */
        public ParameterBookmarkCopyRequest {
            sceneName = sceneName == null ? "" : sceneName;
            sourceTrackGuid = Objects.requireNonNull(sourceTrackGuid, "sourceTrackGuid");
            targetTrackGuids = targetTrackGuids == null ? List.of() : List.copyOf(targetTrackGuids);
            labelIndices = labelIndices == null ? List.of() : List.copyOf(labelIndices);
            conflictPolicy =
                    conflictPolicy == null ? ParameterBookmarkConflictPolicy.SKIP_DUPLICATE_PARAMETERS : conflictPolicy;
        }
    }

    /**
     * Copy outcome for one target track.
     *
     * @param trackGuid GUID of the target track
     * @param copiedTitles titles of the bookmarks the copy appended
     * @param skippedReasons human-readable reasons for each bookmark the policy skipped
     * @param missingParameters parameters the target track could not resolve
     */
    record ParameterBookmarkCopyTarget(
            String trackGuid,
            List<String> copiedTitles,
            List<String> skippedReasons,
            List<ParameterId> missingParameters) {

        /**
         * Validates and copies the target summary.
         *
         * @param trackGuid target track GUID
         * @param copiedTitles copied bookmark titles
         * @param skippedReasons skip reasons
         * @param missingParameters unresolvable parameters
         */
        public ParameterBookmarkCopyTarget {
            trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
            copiedTitles = copiedTitles == null ? List.of() : List.copyOf(copiedTitles);
            skippedReasons = skippedReasons == null ? List.of() : List.copyOf(skippedReasons);
            missingParameters = missingParameters == null ? List.of() : List.copyOf(missingParameters);
        }
    }

    /**
     * Copy summary for one {@link #copyLabels(ParameterBookmarkCopyRequest)} call.
     *
     * @param copiedCount bookmarks appended across every target track
     * @param skippedCount bookmarks the conflict policy skipped across every target track
     * @param targets per-target outcomes, in request order
     */
    record ParameterBookmarkCopyResult(int copiedCount, int skippedCount, List<ParameterBookmarkCopyTarget> targets) {

        /**
         * Validates and copies the copy summary.
         *
         * @param copiedCount appended bookmarks
         * @param skippedCount skipped bookmarks
         * @param targets per-target outcomes
         */
        public ParameterBookmarkCopyResult {
            targets = targets == null ? List.of() : List.copyOf(targets);
        }
    }
}

enum UnavailableAnimationParameterBookmarkService implements AnimationParameterBookmarkService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Animator parameter bookmark service is unavailable (no verified Cubism host is bound): " + operation);
    }

    @Override
    public ParameterBookmarkSceneSnapshot scene() {
        throw unavailableError("scene");
    }

    @Override
    public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
        throw unavailableError("scene");
    }

    @Override
    public List<ParameterBookmarkSceneSnapshot> scenes() {
        throw unavailableError("scenes");
    }

    @Override
    public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
        throw unavailableError("createLabel");
    }

    @Override
    public ParameterBookmarkSceneSnapshot renameLabel(
            final String sceneName, final String trackGuid, final int labelIndex, final String title) {
        throw unavailableError("renameLabel");
    }

    @Override
    public ParameterBookmarkSceneSnapshot updateLabelParameters(
            final String sceneName, final String trackGuid, final int labelIndex, final List<ParameterId> paramIds) {
        throw unavailableError("updateLabelParameters");
    }

    @Override
    public ParameterBookmarkSceneSnapshot updateLabelPosition(
            final String sceneName,
            final String trackGuid,
            final int labelIndex,
            final ParameterBookmarkPosition position) {
        throw unavailableError("updateLabelPosition");
    }

    @Override
    public ParameterBookmarkSceneSnapshot deleteLabel(
            final String sceneName, final String trackGuid, final int labelIndex) {
        throw unavailableError("deleteLabel");
    }

    @Override
    public ParameterBookmarkSceneSnapshot moveLabel(
            final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
        throw unavailableError("moveLabel");
    }

    @Override
    public ParameterBookmarkSceneSnapshot moveCarrierTrack(
            final String sceneName, final String trackGuid, final int toIndex) {
        throw unavailableError("moveCarrierTrack");
    }

    @Override
    public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
        throw unavailableError("copyLabels");
    }
}
