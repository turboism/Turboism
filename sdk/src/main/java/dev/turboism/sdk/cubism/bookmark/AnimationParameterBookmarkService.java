package dev.turboism.sdk.cubism.bookmark;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Exposes native Cubism Animator parameter bookmark inspection, track-level CRUD, carrier track
 * and label ordering, and headless cross-track copy operations across reviewed Cubism Editor
 * versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>All write operations execute on the Cubism host UI thread inside the scene's native
 * {@code ACEditMode} / {@code GroupUndo} transaction envelope and trigger event-driven host view
 * refresh upon commit or Undo/Redo. Non-model tracks (such as {@code GROUP}, {@code AUDIO},
 * {@code IMAGE}, or {@code SCENE}) do not support parameter bookmarks and fail closed.</p>
 */
@CubismEditor(from = "5.0.00")
public interface AnimationParameterBookmarkService {

    /**
     * Lists parameter bookmark snapshots for all scenes in the active animation document.
     *
     * @return immutable list of scene bookmark snapshots
     */
    List<SceneBookmarksSnapshot> listScenes();

    /**
     * Inspects parameter bookmarks for a scene in the active animation document.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank to inspect the active scene
     * @return immutable snapshot of the scene's carrier track order, per-track labels, and global
     *     ordered label list
     */
    SceneBookmarksSnapshot inspectScene(String sceneGuid);

    /**
     * Inspects parameter bookmarks owned by a single carrier track in a scene.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid target carrier track GUID (must be a Live2D model or MOC3 track)
     * @return immutable snapshot of the track's bookmark labels
     */
    TrackBookmarksSnapshot inspectTrack(String sceneGuid, String trackGuid);

    /**
     * Creates a new parameter bookmark label on a model or MOC3 carrier track and registers it in
     * the scene's carrier track set inside one native Undo step.
     *
     * @param request creation parameters
     * @return immutable snapshot of the created bookmark label
     */
    BookmarkLabelSnapshot createLabel(CreateBookmarkLabelRequest request);

    /**
     * Updates an existing parameter bookmark label's title, parameter ID list, and/or display
     * positions inside one native Undo step.
     *
     * @param request update parameters
     * @return immutable snapshot of the updated bookmark label
     */
    BookmarkLabelSnapshot updateLabel(UpdateBookmarkLabelRequest request);

    /**
     * Deletes a parameter bookmark label from its owner track and the scene's carrier track set
     * inside one native Undo step.
     *
     * @param request deletion parameters
     * @return updated scene bookmark snapshot
     */
    SceneBookmarksSnapshot deleteLabel(DeleteBookmarkLabelRequest request);

    /**
     * Registers a model or MOC3 track in the scene's parameter bookmark carrier track order inside
     * one native Undo step.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid target carrier track GUID
     * @param insertIndex optional 0-based insertion index, or {@code null} to append
     * @return updated scene bookmark snapshot
     */
    SceneBookmarksSnapshot addCarrierTrack(String sceneGuid, String trackGuid, Integer insertIndex);

    /**
     * Removes a carrier track and clears its parameter bookmark labels from the scene inside one
     * native Undo step.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid target carrier track GUID
     * @return updated scene bookmark snapshot
     */
    SceneBookmarksSnapshot removeCarrierTrack(String sceneGuid, String trackGuid);

    /**
     * Reorders a carrier track relative to another carrier track in the scene inside one native
     * Undo step.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid carrier track GUID to move
     * @param beforeTrackGuid carrier track GUID before which to insert, or {@code null} to move to
     *     the end
     * @return updated scene bookmark snapshot
     */
    SceneBookmarksSnapshot reorderCarrierTrack(String sceneGuid, String trackGuid, String beforeTrackGuid);

    /**
     * Reorders a parameter bookmark label within its owner track inside one native Undo step.
     *
     * @param request label reorder parameters
     * @return updated track bookmark snapshot
     */
    TrackBookmarksSnapshot reorderLabel(ReorderBookmarkLabelRequest request);

    /**
     * Headlessly copies parameter bookmark labels from a source model/MOC3 track to one or more
     * target model/MOC3 tracks in the same scene inside one native Undo step.
     *
     * @param request headless copy parameters, conflict policy, and missing-parameter policy
     * @return structured copy diagnostics and updated scene snapshot
     */
    CopyBookmarkLabelsResult copyLabels(CopyBookmarkLabelsRequest request);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static AnimationParameterBookmarkService unavailable() {
        return UnavailableAnimationParameterBookmarkService.INSTANCE;
    }

    /**
     * Immutable 2D floating-point coordinate used for bookmark track, canvas, and view positions.
     *
     * @param x horizontal coordinate
     * @param y vertical coordinate
     */
    record BookmarkPosition(float x, float y) {

        /**
         * Validates finite floating-point coordinates.
         *
         * @param x horizontal coordinate
         * @param y vertical coordinate
         */
        public BookmarkPosition {
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("BookmarkPosition coordinates must be finite.");
            }
        }
    }

    /**
     * Immutable integer window coordinate used for a bookmark label's last popup window position.
     *
     * @param x horizontal window coordinate in pixels
     * @param y vertical window coordinate in pixels
     */
    record BookmarkWindowPosition(int x, int y) {}

    /**
     * Immutable snapshot of one parameter bookmark label ({@code CustomListKeyObject}).
     *
     * @param index 0-based index within the owner track's label list
     * @param title display title of the bookmark label
     * @param ownerTrackGuid GUID of the owning model or MOC3 track
     * @param parameterIds ordered list of bound parameter identifiers
     * @param trackPosition optional position in track space (nullable when unset)
     * @param canvasPosition optional position in canvas space (nullable when unset)
     * @param viewPosition optional position in view-percent space (nullable when unset)
     * @param lastWindowPosition optional last floating window position (nullable when unset)
     */
    record BookmarkLabelSnapshot(
            int index,
            String title,
            String ownerTrackGuid,
            List<ParameterId> parameterIds,
            BookmarkPosition trackPosition,
            BookmarkPosition canvasPosition,
            BookmarkPosition viewPosition,
            BookmarkWindowPosition lastWindowPosition) {

        /**
         * Validates and copies bookmark label snapshot fields.
         *
         * @param index 0-based index
         * @param title label title
         * @param ownerTrackGuid owner track GUID
         * @param parameterIds bound parameter IDs
         * @param trackPosition track position
         * @param canvasPosition canvas position
         * @param viewPosition view position
         * @param lastWindowPosition last window position
         */
        public BookmarkLabelSnapshot {
            if (index < 0) {
                throw new IllegalArgumentException("index must be >= 0");
            }
            title = title == null ? "" : title;
            Objects.requireNonNull(ownerTrackGuid, "ownerTrackGuid");
            parameterIds = parameterIds == null ? List.of() : List.copyOf(parameterIds);
        }
    }

    /**
     * Immutable snapshot of all parameter bookmark labels on one carrier track.
     *
     * @param trackGuid track GUID
     * @param trackName track display name
     * @param trackKind carrier track kind ({@code LIVE2D_MODEL} or {@code MOC3})
     * @param labels ordered bookmark labels owned by this track
     */
    record TrackBookmarksSnapshot(
            String trackGuid, String trackName, String trackKind, List<BookmarkLabelSnapshot> labels) {

        /**
         * Validates and copies track bookmark snapshot fields.
         *
         * @param trackGuid track GUID
         * @param trackName track name
         * @param trackKind track kind
         * @param labels ordered bookmark labels
         */
        public TrackBookmarksSnapshot {
            Objects.requireNonNull(trackGuid, "trackGuid");
            trackName = trackName == null ? "" : trackName;
            trackKind = trackKind == null ? "" : trackKind;
            labels = labels == null ? List.of() : List.copyOf(labels);
        }
    }

    /**
     * Immutable snapshot of parameter bookmark state for an animation scene.
     *
     * @param sceneGuid scene GUID
     * @param sceneName scene display name
     * @param sortedCarrierTrackGuids ordered carrier track GUIDs from
     *     {@code ParameterBookmarkLabelCarrierTrackSet#getSortedTrack()}
     * @param tracks per-track bookmark snapshots for model/MOC3 tracks in the scene
     * @param allLabels flattened global ordered bookmark labels from
     *     {@code ParameterBookmarkLabelCarrierTrackSet#getAllKeyObjectList()}
     */
    record SceneBookmarksSnapshot(
            String sceneGuid,
            String sceneName,
            List<String> sortedCarrierTrackGuids,
            List<TrackBookmarksSnapshot> tracks,
            List<BookmarkLabelSnapshot> allLabels) {

        /**
         * Validates and copies scene bookmark snapshot fields.
         *
         * @param sceneGuid scene GUID
         * @param sceneName scene name
         * @param sortedCarrierTrackGuids sorted carrier track GUIDs
         * @param tracks per-track snapshots
         * @param allLabels flattened label list
         */
        public SceneBookmarksSnapshot {
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            sceneName = sceneName == null ? "" : sceneName;
            sortedCarrierTrackGuids =
                    sortedCarrierTrackGuids == null ? List.of() : List.copyOf(sortedCarrierTrackGuids);
            tracks = tracks == null ? List.of() : List.copyOf(tracks);
            allLabels = allLabels == null ? List.of() : List.copyOf(allLabels);
        }
    }

    /**
     * Request to create a new parameter bookmark label on a carrier track.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid target carrier track GUID
     * @param title bookmark label title (non-blank)
     * @param parameterIds ordered list of parameter IDs to bind
     * @param trackPosition optional track position
     * @param canvasPosition optional canvas position
     * @param viewPosition optional view position
     * @param lastWindowPosition optional last window position
     */
    record CreateBookmarkLabelRequest(
            String sceneGuid,
            String trackGuid,
            String title,
            List<ParameterId> parameterIds,
            BookmarkPosition trackPosition,
            BookmarkPosition canvasPosition,
            BookmarkPosition viewPosition,
            BookmarkWindowPosition lastWindowPosition) {

        /**
         * Validates creation request fields.
         *
         * @param sceneGuid scene GUID
         * @param trackGuid track GUID
         * @param title label title
         * @param parameterIds parameter IDs
         * @param trackPosition track position
         * @param canvasPosition canvas position
         * @param viewPosition view position
         * @param lastWindowPosition last window position
         */
        public CreateBookmarkLabelRequest {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank.");
            }
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("title must be non-blank.");
            }
            parameterIds = parameterIds == null ? List.of() : List.copyOf(parameterIds);
        }
    }

    /**
     * Request to update an existing parameter bookmark label. Any {@code null} optional field is
     * left unchanged.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid owner carrier track GUID
     * @param labelIndex 0-based index of the bookmark label on the owner track
     * @param title optional new title (when non-null, must be non-blank)
     * @param parameterIds optional replacement parameter ID list ({@code null} leaves unchanged)
     * @param trackPosition optional replacement track position ({@code null} leaves unchanged)
     * @param canvasPosition optional replacement canvas position ({@code null} leaves unchanged)
     * @param viewPosition optional replacement view position ({@code null} leaves unchanged)
     * @param lastWindowPosition optional replacement window position ({@code null} leaves
     *     unchanged)
     */
    record UpdateBookmarkLabelRequest(
            String sceneGuid,
            String trackGuid,
            int labelIndex,
            String title,
            List<ParameterId> parameterIds,
            BookmarkPosition trackPosition,
            BookmarkPosition canvasPosition,
            BookmarkPosition viewPosition,
            BookmarkWindowPosition lastWindowPosition) {

        /**
         * Validates update request fields.
         *
         * @param sceneGuid scene GUID
         * @param trackGuid track GUID
         * @param labelIndex label index
         * @param title optional title
         * @param parameterIds optional parameter IDs
         * @param trackPosition optional track position
         * @param canvasPosition optional canvas position
         * @param viewPosition optional view position
         * @param lastWindowPosition optional window position
         */
        public UpdateBookmarkLabelRequest {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank.");
            }
            if (labelIndex < 0) {
                throw new IllegalArgumentException("labelIndex must be >= 0.");
            }
            if (title != null && title.isBlank()) {
                throw new IllegalArgumentException("title must be non-blank when provided.");
            }
            parameterIds = parameterIds == null ? null : List.copyOf(parameterIds);
        }
    }

    /**
     * Request to delete a parameter bookmark label from a carrier track.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid owner carrier track GUID
     * @param labelIndex 0-based index of the bookmark label on the owner track
     */
    record DeleteBookmarkLabelRequest(String sceneGuid, String trackGuid, int labelIndex) {

        /**
         * Validates delete request fields.
         *
         * @param sceneGuid scene GUID
         * @param trackGuid track GUID
         * @param labelIndex label index
         */
        public DeleteBookmarkLabelRequest {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank.");
            }
            if (labelIndex < 0) {
                throw new IllegalArgumentException("labelIndex must be >= 0.");
            }
        }
    }

    /**
     * Request to reorder a parameter bookmark label within its owner track.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param trackGuid owner carrier track GUID
     * @param labelIndex 0-based index of the label to move
     * @param beforeLabelIndex optional 0-based index of the target label before which to insert, or
     *     {@code null} to move to the end of the track's label list
     */
    record ReorderBookmarkLabelRequest(String sceneGuid, String trackGuid, int labelIndex, Integer beforeLabelIndex) {

        /**
         * Validates reorder request fields.
         *
         * @param sceneGuid scene GUID
         * @param trackGuid track GUID
         * @param labelIndex label index
         * @param beforeLabelIndex optional target index
         */
        public ReorderBookmarkLabelRequest {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank.");
            }
            if (labelIndex < 0) {
                throw new IllegalArgumentException("labelIndex must be >= 0.");
            }
            if (beforeLabelIndex != null && beforeLabelIndex < 0) {
                throw new IllegalArgumentException("beforeLabelIndex must be >= 0 when provided.");
            }
        }
    }

    /** Policy controlling how duplicate labels on a target track are handled during copy. */
    enum CopyConflictPolicy {
        /** Skip copying any label whose parameter set matches an existing label on the target. */
        SKIP_DUPLICATE_PARAMS,
        /** Replace an existing label with the same title on the target track. */
        OVERWRITE_SAME_TITLE,
        /** Always append a cloned label copy even when a matching label already exists. */
        APPEND_DUPLICATE
    }

    /** Policy controlling how parameter IDs absent from a target track's model are handled. */
    enum MissingParameterPolicy {
        /** Remove parameter IDs not present on the target track and report them in diagnostics. */
        FILTER_MISSING,
        /** Fail closed with {@link IllegalArgumentException} when any parameter ID is missing. */
        FAIL_ON_MISSING,
        /** Keep all parameter IDs as-is and still report missing parameter IDs in diagnostics. */
        KEEP_ALL
    }

    /**
     * Request to headlessly copy parameter bookmark labels across carrier tracks in a scene.
     *
     * @param sceneGuid target scene GUID, or {@code null}/blank for the active scene
     * @param sourceTrackGuid source carrier track GUID
     * @param targetTrackGuids one or more destination carrier track GUIDs
     * @param labelIndices optional 0-based label indices to copy (empty/null copies all unless
     *     {@code labelTitles} is specified)
     * @param labelTitles optional label titles to copy (empty/null copies all unless
     *     {@code labelIndices} is specified)
     * @param conflictPolicy duplicate handling policy (defaults to {@link
     *     CopyConflictPolicy#SKIP_DUPLICATE_PARAMS})
     * @param missingParameterPolicy missing-parameter handling policy (defaults to {@link
     *     MissingParameterPolicy#FILTER_MISSING})
     */
    record CopyBookmarkLabelsRequest(
            String sceneGuid,
            String sourceTrackGuid,
            List<String> targetTrackGuids,
            List<Integer> labelIndices,
            List<String> labelTitles,
            CopyConflictPolicy conflictPolicy,
            MissingParameterPolicy missingParameterPolicy) {

        /**
         * Validates and normalizes copy request fields.
         *
         * @param sceneGuid scene GUID
         * @param sourceTrackGuid source track GUID
         * @param targetTrackGuids target track GUIDs
         * @param labelIndices optional label indices
         * @param labelTitles optional label titles
         * @param conflictPolicy conflict policy
         * @param missingParameterPolicy missing parameter policy
         */
        public CopyBookmarkLabelsRequest {
            if (sourceTrackGuid == null || sourceTrackGuid.isBlank()) {
                throw new IllegalArgumentException("sourceTrackGuid must be non-blank.");
            }
            if (targetTrackGuids == null || targetTrackGuids.isEmpty()) {
                throw new IllegalArgumentException("targetTrackGuids must be non-empty.");
            }
            for (final String targetGuid : targetTrackGuids) {
                if (targetGuid == null || targetGuid.isBlank()) {
                    throw new IllegalArgumentException("targetTrackGuids must not contain blank entries.");
                }
            }
            targetTrackGuids = List.copyOf(targetTrackGuids);
            labelIndices = labelIndices == null ? List.of() : List.copyOf(labelIndices);
            for (final Integer index : labelIndices) {
                if (index == null || index < 0) {
                    throw new IllegalArgumentException("labelIndices entries must be >= 0.");
                }
            }
            labelTitles = labelTitles == null ? List.of() : List.copyOf(labelTitles);
            conflictPolicy = conflictPolicy == null ? CopyConflictPolicy.SKIP_DUPLICATE_PARAMS : conflictPolicy;
            missingParameterPolicy =
                    missingParameterPolicy == null ? MissingParameterPolicy.FILTER_MISSING : missingParameterPolicy;
        }
    }

    /**
     * Structured per-target-track diagnostic returned by {@link #copyLabels}.
     *
     * @param targetTrackGuid destination carrier track GUID
     * @param copiedCount number of newly appended labels
     * @param skippedCount number of labels skipped due to conflict or empty filtered parameters
     * @param overwrittenCount number of existing labels overwritten by title match
     * @param missingParameterIds parameter IDs from source labels absent on the target track
     * @param copiedLabels snapshots of labels written to the target track
     */
    record TrackCopyDiagnostic(
            String targetTrackGuid,
            int copiedCount,
            int skippedCount,
            int overwrittenCount,
            List<ParameterId> missingParameterIds,
            List<BookmarkLabelSnapshot> copiedLabels) {

        /**
         * Validates and copies per-target diagnostic fields.
         *
         * @param targetTrackGuid destination track GUID
         * @param copiedCount copied count
         * @param skippedCount skipped count
         * @param overwrittenCount overwritten count
         * @param missingParameterIds missing parameter IDs
         * @param copiedLabels copied label snapshots
         */
        public TrackCopyDiagnostic {
            Objects.requireNonNull(targetTrackGuid, "targetTrackGuid");
            missingParameterIds = missingParameterIds == null ? List.of() : List.copyOf(missingParameterIds);
            copiedLabels = copiedLabels == null ? List.of() : List.copyOf(copiedLabels);
        }
    }

    /**
     * Structured result of a headless cross-track bookmark copy operation.
     *
     * @param sceneGuid scene GUID where the copy ran
     * @param sourceTrackGuid source carrier track GUID
     * @param targetResults per-target copy diagnostics
     * @param updatedScene post-copy scene bookmark snapshot
     */
    record CopyBookmarkLabelsResult(
            String sceneGuid,
            String sourceTrackGuid,
            List<TrackCopyDiagnostic> targetResults,
            SceneBookmarksSnapshot updatedScene) {

        /**
         * Validates and copies result fields.
         *
         * @param sceneGuid scene GUID
         * @param sourceTrackGuid source track GUID
         * @param targetResults per-target diagnostics
         * @param updatedScene updated scene snapshot
         */
        public CopyBookmarkLabelsResult {
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(sourceTrackGuid, "sourceTrackGuid");
            targetResults = targetResults == null ? List.of() : List.copyOf(targetResults);
            Objects.requireNonNull(updatedScene, "updatedScene");
        }
    }
}

enum UnavailableAnimationParameterBookmarkService implements AnimationParameterBookmarkService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Animation Parameter Bookmark service is unavailable (no active Cubism host session): " + operation);
    }

    @Override
    public List<SceneBookmarksSnapshot> listScenes() {
        throw unavailableError("listScenes");
    }

    @Override
    public SceneBookmarksSnapshot inspectScene(final String sceneGuid) {
        throw unavailableError("inspectScene");
    }

    @Override
    public TrackBookmarksSnapshot inspectTrack(final String sceneGuid, final String trackGuid) {
        throw unavailableError("inspectTrack");
    }

    @Override
    public BookmarkLabelSnapshot createLabel(final CreateBookmarkLabelRequest request) {
        throw unavailableError("createLabel");
    }

    @Override
    public BookmarkLabelSnapshot updateLabel(final UpdateBookmarkLabelRequest request) {
        throw unavailableError("updateLabel");
    }

    @Override
    public SceneBookmarksSnapshot deleteLabel(final DeleteBookmarkLabelRequest request) {
        throw unavailableError("deleteLabel");
    }

    @Override
    public SceneBookmarksSnapshot addCarrierTrack(
            final String sceneGuid, final String trackGuid, final Integer insertIndex) {
        throw unavailableError("addCarrierTrack");
    }

    @Override
    public SceneBookmarksSnapshot removeCarrierTrack(final String sceneGuid, final String trackGuid) {
        throw unavailableError("removeCarrierTrack");
    }

    @Override
    public SceneBookmarksSnapshot reorderCarrierTrack(
            final String sceneGuid, final String trackGuid, final String beforeTrackGuid) {
        throw unavailableError("reorderCarrierTrack");
    }

    @Override
    public TrackBookmarksSnapshot reorderLabel(final ReorderBookmarkLabelRequest request) {
        throw unavailableError("reorderLabel");
    }

    @Override
    public CopyBookmarkLabelsResult copyLabels(final CopyBookmarkLabelsRequest request) {
        throw unavailableError("copyLabels");
    }
}
