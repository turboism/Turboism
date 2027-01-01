package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Tier 1 lifecycle event family emitted around Cubism animation timeline mutations covering
 * animation documents, scenes, non-bake track edits, attributes, and form-animation curves.
 *
 * <p>Four phases are delivered for each guarded animation timeline write:
 * <ul>
 *   <li>{@link BeforeVeto} — synchronous intercept on the calling thread before opening a native
 *       {@code ACEditMode} or {@code GroupUndo} transaction. Requires
 *       {@code turboism.cubism.animation-timeline.intercept}.</li>
 *   <li>{@link Before} — synchronous read-only observation immediately before the mutation runs.
 *       Requires {@code turboism.cubism.model.observe}.</li>
 *   <li>{@link On} — asynchronous observation after the host transaction commits.
 *       Requires {@code turboism.cubism.model.observe}.</li>
 *   <li>{@link After} — asynchronous completion observation carrying {@code succeeded}.
 *       Requires {@code turboism.cubism.model.observe}.</li>
 * </ul>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AnimationTimelineLifecycleEvent extends TurboismEvent
        permits AnimationTimelineLifecycleEvent.BeforeVeto,
                AnimationTimelineLifecycleEvent.Before,
                AnimationTimelineLifecycleEvent.On,
                AnimationTimelineLifecycleEvent.After {

    /**
     * Granularity of the animation timeline mutation target.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    enum Scope {
        /** Animation document-level scene management or document settings mutation. */
        DOCUMENT,
        /** Animation scene-level settings, playback, guide, or track-list mutation. */
        SCENE,
        /** Animation track-level non-bake property, timing, effect, or temporary MotionSync mutation. */
        TRACK,
        /** Animation attribute-level flag, keyframe, curve, handle, or fade mutation. */
        ATTRIBUTE,
        /** Form-animation curve activation, keyframe, or interpolation mutation. */
        FORM_ANIMATION
    }

    /**
     * Logical animation timeline write operation being performed.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    enum Operation {
        /** Creating a new animation scene in the document. */
        CREATE_SCENE,
        /** Duplicating an existing animation scene in the document. */
        DUPLICATE_SCENE,
        /** Reordering an animation scene in the document. */
        REORDER_SCENE,
        /** Deleting an animation scene from the document. */
        DELETE_SCENE,
        /** Updating the animation document target Cubism version. */
        SET_TARGET_VERSION,
        /** Toggling legacy smooth-curve compatibility mode on the animation document. */
        SET_SMOOTH_CURVE_LEGACY_MODE,
        /** Renaming an animation scene. */
        SET_SCENE_NAME,
        /** Updating an animation scene's tag. */
        SET_SCENE_TAG,
        /** Updating an animation scene's frame duration. */
        SET_SCENE_DURATION,
        /** Updating an animation scene's frames-per-second rate. */
        SET_SCENE_FPS,
        /** Updating an animation scene's canvas frame width and height. */
        SET_SCENE_FRAME_SIZE,
        /** Updating an animation scene's background color. */
        SET_SCENE_BACKGROUND_COLOR,
        /** Updating an animation scene's work area frame range. */
        SET_SCENE_WORK_AREA,
        /** Toggling whether an animation scene's work area is enabled. */
        SET_SCENE_WORK_AREA_ENABLED,
        /** Seeking an animation scene's current playback frame. */
        SET_SCENE_PLAYBACK_FRAME,
        /** Starting playback on an animation scene. */
        PLAY_SCENE,
        /** Stopping playback on an animation scene. */
        STOP_SCENE,
        /** Toggling playback looping on an animation scene. */
        SET_SCENE_LOOP,
        /** Toggling loop motion edit assist on an animation scene. */
        SET_SCENE_LOOP_MOTION_EDIT_ASSIST,
        /** Toggling duration lock on an animation scene. */
        SET_SCENE_DURATION_LOCKED,
        /** Updating an animation scene's playback speed multiplier. */
        SET_SCENE_PLAYBACK_SPEED,
        /** Updating an animation scene's audio volume. */
        SET_SCENE_VOLUME,
        /** Toggling mute state on an animation scene. */
        SET_SCENE_MUTE,
        /** Updating an animation scene's fade-in duration in milliseconds. */
        SET_SCENE_FADE_IN_MILLIS,
        /** Updating an animation scene's fade-out duration in milliseconds. */
        SET_SCENE_FADE_OUT_MILLIS,
        /** Updating both fade-in and fade-out durations on an animation scene. */
        SET_SCENE_FADE_MILLIS,
        /** Updating an animation scene's default keyframe curve type. */
        SET_SCENE_KEY_CURVE_TYPE,
        /** Updating an animation scene's timeline unit display type. */
        SET_SCENE_TIMELINE_UNIT_TYPE,
        /** Updating an animation scene's timeline zoom scale. */
        SET_SCENE_TIMELINE_SCALE,
        /** Setting guide frames on an animation scene. */
        SET_SCENE_GUIDE_FRAMES,
        /** Clearing all guide frames on an animation scene. */
        CLEAR_SCENE_GUIDE_FRAMES,
        /** Reordering a track within an animation scene. */
        REORDER_TRACK,
        /** Creating a group track in an animation scene. */
        CREATE_GROUP_TRACK,
        /** Deleting a track from an animation scene. */
        DELETE_TRACK,
        /** Duplicating a track within an animation scene. */
        DUPLICATE_TRACK,
        /** Creating a camera track in an animation scene. */
        CREATE_CAMERA_TRACK,
        /** Creating a text track in an animation scene. */
        CREATE_TEXT_TRACK,
        /** Creating a comment track in an animation scene. */
        CREATE_COMMENT_TRACK,
        /** Creating a particle track in an animation scene. */
        CREATE_PARTICLE_TRACK,
        /** Creating a scene reference track in an animation scene. */
        CREATE_SCENE_TRACK,
        /** Creating an image track in an animation scene. */
        CREATE_IMAGE_TRACK,
        /** Creating a video track in an animation scene. */
        CREATE_VIDEO_TRACK,
        /** Creating a sound track in an animation scene. */
        CREATE_SOUND_TRACK,
        /** Updating the track folder/parent hierarchy in an animation scene. */
        SET_SCENE_TRACK_HIERARCHY,
        /** Updating model track bindings in an animation scene. */
        SET_SCENE_MODEL_TRACK_BINDINGS,
        /** Applying a batch keyframe operation across attributes in a scene. */
        APPLY_SCENE_KEYFRAME_BATCH,
        /** Renaming an animation track. */
        SET_TRACK_NAME,
        /** Toggling visibility of an animation track. */
        SET_TRACK_VISIBLE,
        /** Toggling lock state of an animation track. */
        SET_TRACK_LOCKED,
        /** Toggling mute state of an animation track. */
        SET_TRACK_MUTE,
        /** Toggling solo state of an animation track. */
        SET_TRACK_SOLO,
        /** Toggling shy state of an animation track. */
        SET_TRACK_SHY,
        /** Toggling expanded state of an animation track. */
        SET_TRACK_EXPANDED,
        /** Updating the start frame of an animation track. */
        SET_TRACK_START_FRAME,
        /** Updating the duration in frames of an animation track. */
        SET_TRACK_DURATION,
        /** Shifting an animation track by a frame delta. */
        SHIFT_TRACK,
        /** Shifting an animation track's start frame by a frame delta. */
        SHIFT_TRACK_START_FRAME,
        /** Updating the offset frame of an animation track. */
        SET_TRACK_OFFSET_FRAME,
        /** Updating the time-remap speed of an animation track. */
        SET_TRACK_TIME_REMAP_SPEED,
        /** Updating the color label of an animation track. */
        SET_TRACK_COLOR_LABEL,
        /** Updating the text content of a text track. */
        SET_TRACK_TEXT_CONTENT,
        /** Updating the comment content of a comment track. */
        SET_TRACK_COMMENT_CONTENT,
        /** Updating the user data map on an animation track. */
        SET_TRACK_USER_DATA,
        /** Toggling collapsed state of a group track. */
        SET_TRACK_GROUP_COLLAPSED,
        /** Updating EyeBlink effect settings on a model track. */
        SET_TRACK_EYE_BLINK_EFFECT,
        /** Updating LipSync effect settings on a model track. */
        SET_TRACK_LIP_SYNC_EFFECT,
        /** Updating FormEdit effect settings on a model track. */
        SET_TRACK_FORM_EDIT_EFFECT,
        /** Toggling whether a scene track references the target scene's work area. */
        SET_TRACK_WORK_AREA_REFERENCED,
        /** Toggling time remapping on a scene track. */
        SET_TRACK_TIME_REMAPPED,
        /** Writing parameter keyframes in batch onto a track. */
        SET_TRACK_PARAMETER_KEYFRAMES,
        /** Loading temporary MotionSync settings onto a track. */
        LOAD_TRACK_TEMPORARY_MOTION_SYNC,
        /** Resetting a temporary MotionSync target setting on a track. */
        RESET_TRACK_TEMPORARY_MOTION_SYNC,
        /** Clearing all temporary MotionSync settings on a track. */
        CLEAR_TRACK_TEMPORARY_MOTION_SYNC,
        /** Committing precomputed MotionSync keyframes onto a track. */
        COMMIT_TRACK_MOTION_SYNC_BAKE,
        /** Toggling active state of an animation attribute. */
        SET_ATTRIBUTE_ACTIVE,
        /** Toggling editable state of an animation attribute. */
        SET_ATTRIBUTE_EDITABLE,
        /** Toggling freeze mode of an animation attribute. */
        SET_ATTRIBUTE_FREEZE_MODE,
        /** Toggling shy mode of an animation attribute. */
        SET_ATTRIBUTE_SHY_MODE,
        /** Updating adaptation type of an animation attribute. */
        SET_ATTRIBUTE_ADAPT_TYPE,
        /** Updating repeat type of an animation attribute. */
        SET_ATTRIBUTE_REPEAT_TYPE,
        /** Toggling read-only flag of an animation attribute. */
        SET_ATTRIBUTE_READ_ONLY,
        /** Setting a single keyframe on an animation attribute. */
        SET_KEYFRAME,
        /** Setting multiple keyframes on an animation attribute. */
        SET_KEYFRAMES,
        /** Removing a keyframe from an animation attribute. */
        REMOVE_KEYFRAME,
        /** Clearing keyframes on an animation attribute. */
        CLEAR_KEYFRAMES,
        /** Updating the curve type at a keyframe on an animation attribute. */
        SET_CURVE_TYPE,
        /** Updating Bezier handles at a keyframe on an animation attribute. */
        SET_BEZIER_HANDLES,
        /** Toggling force-fix smooth handle at a keyframe on an animation attribute. */
        SET_FORCE_FIX_SMOOTH_HANDLE,
        /** Toggling point corner mode at a keyframe on a point attribute. */
        SET_POINT_CORNER,
        /** Shifting keyframes in a frame range on an animation attribute. */
        SHIFT_KEYFRAMES,
        /** Scaling keyframes in a frame range on an animation attribute. */
        SCALE_KEYFRAMES,
        /** Reversing keyframes in a frame range on an animation attribute. */
        REVERSE_KEYFRAMES,
        /** Pasting keyframes onto an animation attribute. */
        PASTE_KEYFRAMES,
        /** Applying a keyframe batch operation on an animation attribute. */
        APPLY_KEYFRAME_BATCH,
        /** Baking evaluated parameter values into keyframes on an animation attribute. */
        BAKE_EVALUATED_KEYFRAMES,
        /** Updating fade-in duration in milliseconds on an animation attribute. */
        SET_ATTRIBUTE_FADE_IN_MILLIS,
        /** Updating fade-out duration in milliseconds on an animation attribute. */
        SET_ATTRIBUTE_FADE_OUT_MILLIS,
        /** Updating both fade-in and fade-out durations on an animation attribute. */
        SET_ATTRIBUTE_FADE_MILLIS,
        /** Toggling active state of a form-animation curve. */
        SET_FORM_ANIMATION_ACTIVE,
        /** Setting a keyframe on a form-animation curve. */
        SET_FORM_ANIMATION_KEYFRAME,
        /** Removing a keyframe from a form-animation curve. */
        REMOVE_FORM_ANIMATION_KEYFRAME,
        /** Clearing all keyframes from a form-animation curve. */
        CLEAR_FORM_ANIMATION_KEYFRAMES,
        /** Updating interpolation mode at a keyframe on a form-animation curve. */
        SET_FORM_ANIMATION_INTERPOLATION
    }

    /**
     * Logical operation being performed.
     *
     * @return non-null timeline operation
     */
    Operation operation();

    /**
     * Granularity of the mutation target.
     *
     * @return non-null mutation scope
     */
    Scope scope();

    /**
     * Primary subject GUID (document identity, scene GUID, track GUID, or attribute GUID).
     *
     * @return non-blank subject identifier
     */
    String subjectGuid();

    /**
     * Enclosing scene GUID, if applicable.
     *
     * @return optional scene GUID
     */
    Optional<String> sceneGuid();

    /**
     * Enclosing track GUID, if applicable.
     *
     * @return optional track GUID
     */
    Optional<String> trackGuid();

    /**
     * Target attribute ID, if applicable.
     *
     * @return optional attribute ID
     */
    Optional<String> attributeId();

    /**
     * Optional start frame of the operation's frame range or target frame.
     *
     * @return optional start frame
     */
    OptionalInt startFrame();

    /**
     * Optional end frame of the operation's frame range.
     *
     * @return optional end frame
     */
    OptionalInt endFrame();

    /**
     * Synchronous intercept phase delivered before the host {@code ACEditMode}/{@code GroupUndo}
     * transaction opens. Subscribers with {@code turboism.cubism.animation-timeline.intercept} may
     * cancel the mutation via {@link #cancel(String)}.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AnimationTimelineLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Scope scope;
        private final String subjectGuid;
        private final Optional<String> sceneGuid;
        private final Optional<String> trackGuid;
        private final Optional<String> attributeId;
        private final OptionalInt startFrame;
        private final OptionalInt endFrame;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation logical timeline operation
         * @param scope target granularity
         * @param subjectGuid primary subject identifier
         * @param sceneGuid optional enclosing scene GUID
         * @param trackGuid optional enclosing track GUID
         * @param attributeId optional target attribute ID
         * @param startFrame optional start frame
         * @param endFrame optional end frame
         */
        public BeforeVeto(
                final Operation operation,
                final Scope scope,
                final String subjectGuid,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> attributeId,
                final OptionalInt startFrame,
                final OptionalInt endFrame) {
            this(operation, scope, subjectGuid, sceneGuid, trackGuid, attributeId, startFrame, endFrame, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Scope scope,
                final String subjectGuid,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> attributeId,
                final OptionalInt startFrame,
                final OptionalInt endFrame,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.scope = Objects.requireNonNull(scope, "scope");
            this.subjectGuid = requireNonBlank(subjectGuid, "subjectGuid");
            this.sceneGuid = Objects.requireNonNull(sceneGuid, "sceneGuid");
            this.trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
            this.attributeId = Objects.requireNonNull(attributeId, "attributeId");
            this.startFrame = Objects.requireNonNull(startFrame, "startFrame");
            this.endFrame = Objects.requireNonNull(endFrame, "endFrame");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous animation timeline veto.
         *
         * @param operation logical timeline operation
         * @param scope target granularity
         * @param subjectGuid primary subject identifier
         * @param sceneGuid optional enclosing scene GUID
         * @param trackGuid optional enclosing track GUID
         * @param attributeId optional target attribute ID
         * @param startFrame optional start frame
         * @param endFrame optional end frame
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final Scope scope,
                final String subjectGuid,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> attributeId,
                final OptionalInt startFrame,
                final OptionalInt endFrame) {
            return new Callback(operation, scope, subjectGuid, sceneGuid, trackGuid, attributeId, startFrame, endFrame);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Scope scope() {
            return scope;
        }

        @Override
        public String subjectGuid() {
            return subjectGuid;
        }

        @Override
        public Optional<String> sceneGuid() {
            return sceneGuid;
        }

        @Override
        public Optional<String> trackGuid() {
            return trackGuid;
        }

        @Override
        public Optional<String> attributeId() {
            return attributeId;
        }

        @Override
        public OptionalInt startFrame() {
            return startFrame;
        }

        @Override
        public OptionalInt endFrame() {
            return endFrame;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Operation operation,
                    final Scope targetScope,
                    final String subjectGuid,
                    final Optional<String> sceneGuid,
                    final Optional<String> trackGuid,
                    final Optional<String> attributeId,
                    final OptionalInt startFrame,
                    final OptionalInt endFrame) {
                event = new BeforeVeto(
                        operation,
                        targetScope,
                        subjectGuid,
                        sceneGuid,
                        trackGuid,
                        attributeId,
                        startFrame,
                        endFrame,
                        scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException(
                            "Animation-timeline before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * Synchronous read-only observation emitted immediately before an allowed animation timeline
     * mutation runs.
     *
     * @param operation logical timeline operation
     * @param scope target granularity
     * @param subjectGuid primary subject identifier
     * @param sceneGuid optional enclosing scene GUID
     * @param trackGuid optional enclosing track GUID
     * @param attributeId optional target attribute ID
     * @param startFrame optional start frame
     * @param endFrame optional end frame
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            Scope scope,
            String subjectGuid,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> attributeId,
            OptionalInt startFrame,
            OptionalInt endFrame)
            implements AnimationTimelineLifecycleEvent {

        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation logical timeline operation
         * @param scope target granularity
         * @param subjectGuid primary subject identifier
         * @param sceneGuid optional enclosing scene GUID
         * @param trackGuid optional enclosing track GUID
         * @param attributeId optional target attribute ID
         * @param startFrame optional start frame
         * @param endFrame optional end frame
         */
        public Before {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(scope, "scope");
            requireNonBlank(subjectGuid, "subjectGuid");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(attributeId, "attributeId");
            Objects.requireNonNull(startFrame, "startFrame");
            Objects.requireNonNull(endFrame, "endFrame");
        }
    }

    /**
     * Asynchronous observation emitted after an animation timeline mutation commits.
     *
     * @param operation logical timeline operation
     * @param scope target granularity
     * @param subjectGuid primary subject identifier
     * @param sceneGuid optional enclosing scene GUID
     * @param trackGuid optional enclosing track GUID
     * @param attributeId optional target attribute ID
     * @param startFrame optional start frame
     * @param endFrame optional end frame
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            Scope scope,
            String subjectGuid,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> attributeId,
            OptionalInt startFrame,
            OptionalInt endFrame)
            implements AnimationTimelineLifecycleEvent {

        /**
         * Creates a new {@code On} instance.
         *
         * @param operation logical timeline operation
         * @param scope target granularity
         * @param subjectGuid primary subject identifier
         * @param sceneGuid optional enclosing scene GUID
         * @param trackGuid optional enclosing track GUID
         * @param attributeId optional target attribute ID
         * @param startFrame optional start frame
         * @param endFrame optional end frame
         */
        public On {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(scope, "scope");
            requireNonBlank(subjectGuid, "subjectGuid");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(attributeId, "attributeId");
            Objects.requireNonNull(startFrame, "startFrame");
            Objects.requireNonNull(endFrame, "endFrame");
        }
    }

    /**
     * Asynchronous completion observation emitted after an allowed animation timeline mutation
     * finishes, whether it succeeded or failed.
     *
     * @param operation logical timeline operation
     * @param scope target granularity
     * @param subjectGuid primary subject identifier
     * @param sceneGuid optional enclosing scene GUID
     * @param trackGuid optional enclosing track GUID
     * @param attributeId optional target attribute ID
     * @param startFrame optional start frame
     * @param endFrame optional end frame
     * @param succeeded {@code true} if the mutation committed without error
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            Scope scope,
            String subjectGuid,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> attributeId,
            OptionalInt startFrame,
            OptionalInt endFrame,
            boolean succeeded)
            implements AnimationTimelineLifecycleEvent {

        /**
         * Creates a new {@code After} instance.
         *
         * @param operation logical timeline operation
         * @param scope target granularity
         * @param subjectGuid primary subject identifier
         * @param sceneGuid optional enclosing scene GUID
         * @param trackGuid optional enclosing track GUID
         * @param attributeId optional target attribute ID
         * @param startFrame optional start frame
         * @param endFrame optional end frame
         * @param succeeded {@code true} if the mutation committed without error
         */
        public After {
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(scope, "scope");
            requireNonBlank(subjectGuid, "subjectGuid");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(attributeId, "attributeId");
            Objects.requireNonNull(startFrame, "startFrame");
            Objects.requireNonNull(endFrame, "endFrame");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
