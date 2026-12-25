package dev.turboism.sdk.cubism.owmotion;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Exposes native Cubism Original Workflow ({@code OWViewer}) motion, motion-group, fade-override,
 * audio-binding, event-inspection, and live preview playback controls across reviewed Cubism
 * Editor versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>All operations fail closed with {@link IllegalStateException} when {@code OWViewer} is
 * closed or no OW project is loaded.</p>
 */
@CubismEditor(from = "5.0.00")
public interface OwMotionService {

    /**
     * Lists all motion groups and their ordered motion identifiers in the active OW project.
     *
     * @return immutable list of motion group snapshots
     */
    List<MotionGroupSnapshot> listGroups();

    /**
     * Lists all motions loaded in the active OW project.
     *
     * @return immutable list of motion snapshots
     */
    List<MotionSnapshot> listMotions();

    /**
     * Lists all motions belonging to a specific motion group (empty string for ungrouped).
     *
     * @param groupName motion group name (empty string for ungrouped motions)
     * @return immutable list of motion snapshots in the requested group
     */
    List<MotionSnapshot> listMotions(String groupName);

    /**
     * Reads a single motion by identifier (relative file path, file name, or motion name).
     *
     * @param motionId motion identifier
     * @return immutable motion snapshot
     */
    MotionSnapshot motion(String motionId);

    /**
     * Imports a {@code .motion3.json} file into the active OW project and optionally assigns it to
     * a motion group.
     *
     * @param groupName target motion group name (nullable or blank to leave ungrouped)
     * @param sourceFile path to the {@code .motion3.json} file
     * @return snapshot of the imported motion
     */
    MotionSnapshot importMotion(String groupName, Path sourceFile);

    /**
     * Imports a {@code .motion3.json} file into the active OW project using a capability-scoped
     * {@link UserFileHandle}.
     *
     * @param groupName target motion group name (nullable or blank to leave ungrouped)
     * @param sourceFile read-mode user file handle for the {@code .motion3.json} file
     * @return snapshot of the imported motion
     */
    default MotionSnapshot importMotion(final String groupName, final UserFileHandle sourceFile) {
        throw new IllegalStateException(
                "Original Workflow Motion service is unavailable (no active OWViewer session): importMotion");
    }

    /**
     * Assigns an existing motion to a target motion group (empty string to ungroup).
     *
     * @param motionId motion identifier
     * @param targetGroupName target group name (empty string for ungrouped)
     * @return updated motion snapshot
     */
    MotionSnapshot assignGroup(String motionId, String targetGroupName);

    /**
     * Updates loop, loop fade-in, and fade-in/fade-out duration override settings for a motion.
     *
     * @param request motion settings update request
     * @return updated motion snapshot
     */
    MotionSnapshot updateMotionSettings(MotionSettingsUpdateRequest request);

    /**
     * Binds a companion audio file (e.g. {@code .wav}) to a motion.
     *
     * @param motionId motion identifier
     * @param audioFile path to the companion audio file
     * @return updated motion snapshot
     */
    MotionSnapshot bindAudio(String motionId, Path audioFile);

    /**
     * Binds a companion audio file to a motion using a capability-scoped {@link UserFileHandle}.
     *
     * @param motionId motion identifier
     * @param audioFile read-mode user file handle for the companion audio file
     * @return updated motion snapshot
     */
    default MotionSnapshot bindAudio(final String motionId, final UserFileHandle audioFile) {
        throw new IllegalStateException(
                "Original Workflow Motion service is unavailable (no active OWViewer session): bindAudio");
    }

    /**
     * Removes any companion audio binding from a motion.
     *
     * @param motionId motion identifier
     * @return updated motion snapshot
     */
    MotionSnapshot clearAudio(String motionId);

    /**
     * Removes a motion from the active Original Workflow project.
     *
     * @param motionId motion identifier
     * @return remaining motion snapshots
     */
    List<MotionSnapshot> deleteMotion(String motionId);

    /**
     * Starts live preview playback of the specified motion in {@code OWViewer} and returns the
     * playback state together with motion UserData events and live {@code OWEventMessage} entries.
     *
     * @param motionId motion identifier
     * @return live preview playback state
     */
    MotionPreviewState previewPlay(String motionId);

    /**
     * Stops live preview motion playback in {@code OWViewer}.
     *
     * @return updated preview playback state
     */
    MotionPreviewState previewStop();

    /**
     * Lists UserData events embedded in the specified motion.
     *
     * @param motionId motion identifier
     * @return immutable list of motion events
     */
    List<MotionEventSnapshot> listEvents(String motionId);

    /**
     * Lists active {@code OWEventMessage} entries currently displayed on the preview hint board.
     *
     * @return immutable list of event messages
     */
    List<EventMessageSnapshot> recentEventMessages();

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static OwMotionService unavailable() {
        return UnavailableOwMotionService.INSTANCE;
    }

    /**
     * Immutable snapshot of a motion group in {@code OWViewer}.
     *
     * @param name group name (empty string for ungrouped)
     * @param motionIds ordered identifiers of motions in this group
     */
    record MotionGroupSnapshot(String name, List<String> motionIds) {

        /**
         * Validates and copies the motion IDs list.
         *
         * @param name group name
         * @param motionIds motion IDs in the group
         */
        public MotionGroupSnapshot {
            name = name == null ? "" : name;
            motionIds = motionIds == null ? List.of() : List.copyOf(motionIds);
        }
    }

    /**
     * Immutable snapshot of one embedded UserData event inside a motion.
     *
     * @param timeMs event timestamp in milliseconds
     * @param value event string payload
     */
    record MotionEventSnapshot(int timeMs, String value) {

        /**
         * Validates non-null event payload.
         *
         * @param timeMs event timestamp in milliseconds
         * @param value event payload
         */
        public MotionEventSnapshot {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Immutable snapshot of one {@code OWEventMessage} displayed on the OWViewer preview canvas.
     *
     * @param text rendered event text
     * @param addedTimeMs timestamp when the message was added
     */
    record EventMessageSnapshot(String text, long addedTimeMs) {

        /**
         * Validates non-null message text.
         *
         * @param text rendered text
         * @param addedTimeMs added timestamp
         */
        public EventMessageSnapshot {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Immutable snapshot of one motion loaded in {@code OWViewer}.
     *
     * @param id stable motion identifier (relative path or file name)
     * @param name display name of the motion
     * @param groupName assigned motion group name (empty string when ungrouped)
     * @param filePath backing {@code .motion3.json} file path
     * @param durationSeconds motion duration in seconds
     * @param loop whether looping is enabled
     * @param fadeInAvailableInLoop whether fade-in is enabled on loop iterations
     * @param fadeInMs original/effective fade-in time in milliseconds (nullable)
     * @param fadeOutMs original/effective fade-out time in milliseconds (nullable)
     * @param fadeInOverrideMs explicit fade-in override in milliseconds (nullable when unset)
     * @param fadeOutOverrideMs explicit fade-out override in milliseconds (nullable when unset)
     * @param soundFilePath bound audio file path (empty string when unbound)
     * @param events embedded motion UserData events
     */
    record MotionSnapshot(
            String id,
            String name,
            String groupName,
            String filePath,
            float durationSeconds,
            boolean loop,
            boolean fadeInAvailableInLoop,
            Integer fadeInMs,
            Integer fadeOutMs,
            Integer fadeInOverrideMs,
            Integer fadeOutOverrideMs,
            String soundFilePath,
            List<MotionEventSnapshot> events) {

        /**
         * Validates and normalizes motion snapshot fields.
         *
         * @param id motion identifier
         * @param name display name
         * @param groupName group name
         * @param filePath file path
         * @param durationSeconds duration in seconds
         * @param loop loop flag
         * @param fadeInAvailableInLoop loop fade-in flag
         * @param fadeInMs fade-in ms
         * @param fadeOutMs fade-out ms
         * @param fadeInOverrideMs fade-in override ms
         * @param fadeOutOverrideMs fade-out override ms
         * @param soundFilePath bound audio file path
         * @param events embedded events
         */
        public MotionSnapshot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            groupName = groupName == null ? "" : groupName;
            filePath = filePath == null ? "" : filePath;
            soundFilePath = soundFilePath == null ? "" : soundFilePath;
            events = events == null ? List.of() : List.copyOf(events);
        }
    }

    /**
     * Request to update playback and fade override settings on a motion.
     *
     * @param motionId target motion identifier
     * @param loop optional loop toggle (null to leave unchanged)
     * @param fadeInAvailableInLoop optional loop fade-in toggle (null to leave unchanged)
     * @param fadeInOverrideMs optional fade-in override in milliseconds (null to leave unchanged)
     * @param clearFadeInOverride when {@code true}, clears any fade-in override
     * @param fadeOutOverrideMs optional fade-out override in milliseconds (null to leave unchanged)
     * @param clearFadeOutOverride when {@code true}, clears any fade-out override
     */
    record MotionSettingsUpdateRequest(
            String motionId,
            Boolean loop,
            Boolean fadeInAvailableInLoop,
            Integer fadeInOverrideMs,
            boolean clearFadeInOverride,
            Integer fadeOutOverrideMs,
            boolean clearFadeOutOverride) {

        /**
         * Validates request fields.
         *
         * @param motionId target motion identifier
         * @param loop optional loop toggle
         * @param fadeInAvailableInLoop optional loop fade-in toggle
         * @param fadeInOverrideMs optional fade-in override ms
         * @param clearFadeInOverride clear fade-in override flag
         * @param fadeOutOverrideMs optional fade-out override ms
         * @param clearFadeOutOverride clear fade-out override flag
         */
        public MotionSettingsUpdateRequest {
            Objects.requireNonNull(motionId, "motionId");
            if (fadeInOverrideMs != null && fadeInOverrideMs < 0) {
                throw new IllegalArgumentException("fadeInOverrideMs must be non-negative.");
            }
            if (fadeOutOverrideMs != null && fadeOutOverrideMs < 0) {
                throw new IllegalArgumentException("fadeOutOverrideMs must be non-negative.");
            }
        }
    }

    /**
     * Immutable snapshot of live motion preview state and events.
     *
     * @param playing whether a motion is actively playing
     * @param activeMotionId identifier of the active motion, or empty string if stopped
     * @param motionEvents embedded UserData events of the active motion
     * @param eventMessages live {@code OWEventMessage} entries on the preview canvas
     */
    record MotionPreviewState(
            boolean playing,
            String activeMotionId,
            List<MotionEventSnapshot> motionEvents,
            List<EventMessageSnapshot> eventMessages) {

        /**
         * Validates and copies event lists.
         *
         * @param playing playing flag
         * @param activeMotionId active motion identifier
         * @param motionEvents motion events
         * @param eventMessages preview event messages
         */
        public MotionPreviewState {
            activeMotionId = activeMotionId == null ? "" : activeMotionId;
            motionEvents = motionEvents == null ? List.of() : List.copyOf(motionEvents);
            eventMessages = eventMessages == null ? List.of() : List.copyOf(eventMessages);
        }
    }
}

enum UnavailableOwMotionService implements OwMotionService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Original Workflow Motion service is unavailable (no active OWViewer session): " + operation);
    }

    @Override
    public List<MotionGroupSnapshot> listGroups() {
        throw unavailableError("listGroups");
    }

    @Override
    public List<MotionSnapshot> listMotions() {
        throw unavailableError("listMotions");
    }

    @Override
    public List<MotionSnapshot> listMotions(final String groupName) {
        throw unavailableError("listMotions");
    }

    @Override
    public MotionSnapshot motion(final String motionId) {
        throw unavailableError("motion");
    }

    @Override
    public MotionSnapshot importMotion(final String groupName, final Path sourceFile) {
        throw unavailableError("importMotion");
    }

    @Override
    public MotionSnapshot importMotion(final String groupName, final UserFileHandle sourceFile) {
        throw unavailableError("importMotion");
    }

    @Override
    public MotionSnapshot assignGroup(final String motionId, final String targetGroupName) {
        throw unavailableError("assignGroup");
    }

    @Override
    public MotionSnapshot updateMotionSettings(final MotionSettingsUpdateRequest request) {
        throw unavailableError("updateMotionSettings");
    }

    @Override
    public MotionSnapshot bindAudio(final String motionId, final Path audioFile) {
        throw unavailableError("bindAudio");
    }

    @Override
    public MotionSnapshot bindAudio(final String motionId, final UserFileHandle audioFile) {
        throw unavailableError("bindAudio");
    }

    @Override
    public MotionSnapshot clearAudio(final String motionId) {
        throw unavailableError("clearAudio");
    }

    @Override
    public List<MotionSnapshot> deleteMotion(final String motionId) {
        throw unavailableError("deleteMotion");
    }

    @Override
    public MotionPreviewState previewPlay(final String motionId) {
        throw unavailableError("previewPlay");
    }

    @Override
    public MotionPreviewState previewStop() {
        throw unavailableError("previewStop");
    }

    @Override
    public List<MotionEventSnapshot> listEvents(final String motionId) {
        throw unavailableError("listEvents");
    }

    @Override
    public List<EventMessageSnapshot> recentEventMessages() {
        throw unavailableError("recentEventMessages");
    }
}
