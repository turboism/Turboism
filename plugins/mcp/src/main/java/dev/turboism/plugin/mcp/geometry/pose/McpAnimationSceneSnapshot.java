package dev.turboism.plugin.mcp.geometry.pose;

import dev.turboism.plugin.mcp.geometry.eval.McpAnimationFrameMath;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationFormAnimation;
import dev.turboism.sdk.cubism.model.AnimationFormKeyframe;
import dev.turboism.sdk.cubism.model.AnimationFormObjectTrack;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationParamCtrlGroupsEffect;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AnimationTrackMotionSyncState;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Supplier;

/**
 * Immutable UI-thread snapshot of an {@link AnimationDocument} and its scenes, tracks, keyframes,
 * Bezier handles, nested scene settings, Form Animation tracks, and timeline effect metadata.
 *
 * <p>Once captured on the UI thread, no live host references are retained; all downstream curve
 * evaluation, nested scene traversal, track filtering, and write tracing execute safely off the UI
 * thread.</p>
 */
public final class McpAnimationSceneSnapshot {

    private McpAnimationSceneSnapshot() {}

    /**
     * Immutable snapshot of an animation document centered on a target scene, retaining all scenes
     * in the document indexed by GUID so nested {@link AnimationTrackKind#SCENE} tracks can be
     * resolved offline.
     *
     * @param animationName display name of the animation document
     * @param targetSceneGuid GUID of the requested or active scene
     * @param scenesByGuid immutable map from scene GUID to {@link SceneSnapshot}
     */
    public record DocumentSnapshot(
            String animationName, String targetSceneGuid, Map<String, SceneSnapshot> scenesByGuid) {

        /**
         * Validates and defensively copies the document snapshot fields.
         *
         * @param animationName display name of the animation document
         * @param targetSceneGuid GUID of the target scene
         * @param scenesByGuid map of scenes keyed by GUID
         */
        public DocumentSnapshot {
            Objects.requireNonNull(animationName, "animationName");
            Objects.requireNonNull(targetSceneGuid, "targetSceneGuid");
            scenesByGuid = Map.copyOf(Objects.requireNonNull(scenesByGuid, "scenesByGuid"));
        }

        /**
         * Returns the target scene snapshot.
         *
         * @return the target {@link SceneSnapshot}
         */
        public SceneSnapshot targetScene() {
            final SceneSnapshot scene = scenesByGuid.get(targetSceneGuid);
            if (scene == null) {
                throw new NoSuchElementException("Target animation scene not found in snapshot: " + targetSceneGuid);
            }
            return scene;
        }
    }

    /**
     * Immutable snapshot of one animation scene.
     *
     * @param guid scene GUID
     * @param name scene display name
     * @param startFrame first frame of the scene
     * @param durationFrames duration of the scene in frames
     * @param framesPerSecond scene frame rate
     * @param width scene output width in pixels
     * @param height scene output height in pixels
     * @param loopMotion whether scene playback loops
     * @param workspaceStartFrame work-area start frame
     * @param workspaceEndFrame work-area end frame
     * @param playheadFrame captured live playhead frame (nullable when unavailable)
     * @param tracks root-level tracks in evaluation order
     */
    public record SceneSnapshot(
            String guid,
            String name,
            int startFrame,
            int durationFrames,
            double framesPerSecond,
            int width,
            int height,
            boolean loopMotion,
            int workspaceStartFrame,
            int workspaceEndFrame,
            Integer playheadFrame,
            List<TrackSnapshot> tracks) {

        /**
         * Validates and defensively copies the scene snapshot fields.
         *
         * @param guid scene GUID
         * @param name scene display name
         * @param startFrame first frame of the scene
         * @param durationFrames duration in frames
         * @param framesPerSecond frames per second
         * @param width output width in pixels
         * @param height output height in pixels
         * @param loopMotion whether scene playback loops
         * @param workspaceStartFrame work-area start frame
         * @param workspaceEndFrame work-area end frame
         * @param playheadFrame captured playhead frame or {@code null}
         * @param tracks root-level tracks
         */
        public SceneSnapshot {
            Objects.requireNonNull(guid, "guid");
            Objects.requireNonNull(name, "name");
            tracks = List.copyOf(Objects.requireNonNull(tracks, "tracks"));
        }
    }

    /**
     * Immutable snapshot of one timeline track and its child subtree.
     *
     * @param guid track GUID
     * @param name track display name
     * @param kind track kind
     * @param startFrame track start frame on the parent timeline
     * @param durationFrames track duration in frames
     * @param internalOffset track internal frame offset
     * @param repeat whether track content repeats after {@code durationFrames}
     * @param guide whether the track is marked as a guide track
     * @param visible whether the track visibility switch is enabled
     * @param muted whether the track is muted
     * @param soloSwitch whether the track solo switch is enabled
     * @param soloOrVisible effective host solo-or-visible flag at capture time
     * @param linkedModelGuid optional linked model GUID for {@link AnimationTrackKind#LIVE2D_MODEL}
     * @param linkedSceneGuid optional linked scene GUID for {@link AnimationTrackKind#SCENE}
     * @param sceneTrackSettings optional nested scene track settings
     * @param attributes animated attributes owned by this track
     * @param formAnimation optional Form Animation tracks snapshot
     * @param eyeBlinkEffect optional EyeBlink effect metadata
     * @param lipSyncEffect optional LipSync effect metadata
     * @param paramCtrlGroupsEffect optional Parameter Controller groups effect snapshot
     * @param motionSyncState optional MotionSync effect metadata
     * @param children child tracks in evaluation order
     */
    public record TrackSnapshot(
            String guid,
            String name,
            AnimationTrackKind kind,
            int startFrame,
            int durationFrames,
            int internalOffset,
            boolean repeat,
            boolean guide,
            boolean visible,
            boolean muted,
            boolean soloSwitch,
            boolean soloOrVisible,
            Optional<String> linkedModelGuid,
            Optional<String> linkedSceneGuid,
            Optional<AnimationSceneTrackSettings> sceneTrackSettings,
            List<AttributeSnapshot> attributes,
            Optional<FormAnimationSnapshot> formAnimation,
            Optional<AnimationEyeBlinkEffect> eyeBlinkEffect,
            Optional<AnimationLipSyncEffect> lipSyncEffect,
            Optional<ParamCtrlGroupsSnapshot> paramCtrlGroupsEffect,
            Optional<MotionSyncSnapshot> motionSyncState,
            List<TrackSnapshot> children)
            implements McpAnimationFrameMath.TrackView {

        /**
         * Validates and defensively copies the track snapshot fields.
         *
         * @param guid track GUID
         * @param name track display name
         * @param kind track kind
         * @param startFrame track start frame
         * @param durationFrames track duration in frames
         * @param internalOffset internal frame offset
         * @param repeat whether track repeats
         * @param guide whether track is a guide track
         * @param visible whether track is visible
         * @param muted whether track is muted
         * @param soloSwitch whether track solo switch is enabled
         * @param soloOrVisible effective solo-or-visible flag
         * @param linkedModelGuid optional linked model GUID
         * @param linkedSceneGuid optional linked scene GUID
         * @param sceneTrackSettings optional nested scene track settings
         * @param attributes track attributes
         * @param formAnimation optional Form Animation snapshot
         * @param eyeBlinkEffect optional EyeBlink effect metadata
         * @param lipSyncEffect optional LipSync effect metadata
         * @param paramCtrlGroupsEffect optional Parameter Controller groups snapshot
         * @param motionSyncState optional MotionSync metadata
         * @param children child tracks
         */
        public TrackSnapshot {
            Objects.requireNonNull(guid, "guid");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(linkedModelGuid, "linkedModelGuid");
            Objects.requireNonNull(linkedSceneGuid, "linkedSceneGuid");
            Objects.requireNonNull(sceneTrackSettings, "sceneTrackSettings");
            attributes = List.copyOf(Objects.requireNonNull(attributes, "attributes"));
            Objects.requireNonNull(formAnimation, "formAnimation");
            Objects.requireNonNull(eyeBlinkEffect, "eyeBlinkEffect");
            Objects.requireNonNull(lipSyncEffect, "lipSyncEffect");
            Objects.requireNonNull(paramCtrlGroupsEffect, "paramCtrlGroupsEffect");
            Objects.requireNonNull(motionSyncState, "motionSyncState");
            children = List.copyOf(Objects.requireNonNull(children, "children"));
        }

        /**
         * Backward-compatible constructor defaulting {@code guide} to {@code false}.
         *
         * @param guid track GUID
         * @param name track display name
         * @param kind track kind
         * @param startFrame track start frame
         * @param durationFrames track duration in frames
         * @param internalOffset internal frame offset
         * @param repeat whether track repeats
         * @param visible whether track is visible
         * @param muted whether track is muted
         * @param soloSwitch whether track solo switch is enabled
         * @param soloOrVisible effective solo-or-visible flag
         * @param linkedModelGuid optional linked model GUID
         * @param linkedSceneGuid optional linked scene GUID
         * @param sceneTrackSettings optional nested scene track settings
         * @param attributes track attributes
         * @param formAnimation optional Form Animation snapshot
         * @param eyeBlinkEffect optional EyeBlink effect metadata
         * @param lipSyncEffect optional LipSync effect metadata
         * @param paramCtrlGroupsEffect optional Parameter Controller groups snapshot
         * @param motionSyncState optional MotionSync metadata
         * @param children child tracks
         */
        public TrackSnapshot(
                final String guid,
                final String name,
                final AnimationTrackKind kind,
                final int startFrame,
                final int durationFrames,
                final int internalOffset,
                final boolean repeat,
                final boolean visible,
                final boolean muted,
                final boolean soloSwitch,
                final boolean soloOrVisible,
                final Optional<String> linkedModelGuid,
                final Optional<String> linkedSceneGuid,
                final Optional<AnimationSceneTrackSettings> sceneTrackSettings,
                final List<AttributeSnapshot> attributes,
                final Optional<FormAnimationSnapshot> formAnimation,
                final Optional<AnimationEyeBlinkEffect> eyeBlinkEffect,
                final Optional<AnimationLipSyncEffect> lipSyncEffect,
                final Optional<ParamCtrlGroupsSnapshot> paramCtrlGroupsEffect,
                final Optional<MotionSyncSnapshot> motionSyncState,
                final List<TrackSnapshot> children) {
            this(
                    guid,
                    name,
                    kind,
                    startFrame,
                    durationFrames,
                    internalOffset,
                    repeat,
                    false,
                    visible,
                    muted,
                    soloSwitch,
                    soloOrVisible,
                    linkedModelGuid,
                    linkedSceneGuid,
                    sceneTrackSettings,
                    attributes,
                    formAnimation,
                    eyeBlinkEffect,
                    lipSyncEffect,
                    paramCtrlGroupsEffect,
                    motionSyncState,
                    children);
        }
    }

    /**
     * Immutable snapshot of one animated attribute and its frame-sorted keyframes.
     *
     * @param guid attribute GUID
     * @param id host attribute ID
     * @param name display name
     * @param effectId owning effect identifier
     * @param parameterId optional target model parameter ID
     * @param partId optional target model part ID
     * @param kind value kind
     * @param active whether the attribute is active
     * @param fadeInMillis optional fade-in duration in milliseconds
     * @param fadeOutMillis optional fade-out duration in milliseconds
     * @param keyframes frame-sorted immutable list of keyframes
     */
    public record AttributeSnapshot(
            String guid,
            String id,
            String name,
            String effectId,
            Optional<String> parameterId,
            Optional<String> partId,
            AnimationAttributeKind kind,
            boolean active,
            OptionalInt fadeInMillis,
            OptionalInt fadeOutMillis,
            List<KeyframeSnapshot> keyframes) {

        /**
         * Validates and defensively copies the attribute snapshot fields.
         *
         * @param guid attribute GUID
         * @param id host attribute ID
         * @param name display name
         * @param effectId owning effect ID
         * @param parameterId optional target parameter ID
         * @param partId optional target part ID
         * @param kind value kind
         * @param active whether active
         * @param fadeInMillis optional fade-in millis
         * @param fadeOutMillis optional fade-out millis
         * @param keyframes sorted keyframes
         */
        public AttributeSnapshot {
            Objects.requireNonNull(guid, "guid");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(effectId, "effectId");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(partId, "partId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(fadeInMillis, "fadeInMillis");
            Objects.requireNonNull(fadeOutMillis, "fadeOutMillis");
            keyframes = List.copyOf(Objects.requireNonNull(keyframes, "keyframes"));
        }
    }

    /**
     * Immutable snapshot of one scalar animation keyframe with curve type and Bezier handles.
     *
     * @param frame timeline frame index
     * @param value optional scalar value
     * @param curveType optional outgoing curve type
     * @param inHandle optional incoming Bezier handle
     * @param outHandle optional outgoing Bezier handle
     * @param forceFixSmoothHandle optional Bezier smooth-handle lock flag
     * @param pointCorner optional 2D point spatial corner flag
     */
    public record KeyframeSnapshot(
            int frame,
            OptionalDouble value,
            Optional<AnimationCurveType> curveType,
            Optional<AnimationBezierHandle> inHandle,
            Optional<AnimationBezierHandle> outHandle,
            Optional<Boolean> forceFixSmoothHandle,
            Optional<Boolean> pointCorner)
            implements McpAnimationFrameMath.ScalarKeyframeView {

        /**
         * Validates the keyframe snapshot fields.
         *
         * @param frame timeline frame index
         * @param value optional scalar value
         * @param curveType optional curve type
         * @param inHandle optional incoming Bezier handle
         * @param outHandle optional outgoing Bezier handle
         * @param forceFixSmoothHandle optional Bezier smooth-handle lock flag
         * @param pointCorner optional 2D point spatial corner flag
         */
        public KeyframeSnapshot {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(curveType, "curveType");
            Objects.requireNonNull(inHandle, "inHandle");
            Objects.requireNonNull(outHandle, "outHandle");
            Objects.requireNonNull(forceFixSmoothHandle, "forceFixSmoothHandle");
            Objects.requireNonNull(pointCorner, "pointCorner");
        }

        /**
         * Backward-compatible constructor defaulting {@code pointCorner} to {@link Optional#empty()}.
         *
         * @param frame timeline frame index
         * @param value optional scalar value
         * @param curveType optional curve type
         * @param inHandle optional incoming Bezier handle
         * @param outHandle optional outgoing Bezier handle
         * @param forceFixSmoothHandle optional Bezier smooth-handle lock flag
         */
        public KeyframeSnapshot(
                final int frame,
                final OptionalDouble value,
                final Optional<AnimationCurveType> curveType,
                final Optional<AnimationBezierHandle> inHandle,
                final Optional<AnimationBezierHandle> outHandle,
                final Optional<Boolean> forceFixSmoothHandle) {
            this(frame, value, curveType, inHandle, outHandle, forceFixSmoothHandle, Optional.empty());
        }

        /**
         * Backward-compatible constructor defaulting {@code forceFixSmoothHandle} and {@code pointCorner} to {@link Optional#empty()}.
         *
         * @param frame timeline frame index
         * @param value optional scalar value
         * @param curveType optional curve type
         * @param inHandle optional incoming Bezier handle
         * @param outHandle optional outgoing Bezier handle
         */
        public KeyframeSnapshot(
                final int frame,
                final OptionalDouble value,
                final Optional<AnimationCurveType> curveType,
                final Optional<AnimationBezierHandle> inHandle,
                final Optional<AnimationBezierHandle> outHandle) {
            this(frame, value, curveType, inHandle, outHandle, Optional.empty(), Optional.empty());
        }
    }

    /**
     * Immutable snapshot of Form Animation object tracks on one Live2D model track.
     *
     * @param objectTracks immutable list of Form Animation object tracks
     */
    public record FormAnimationSnapshot(List<FormObjectTrackSnapshot> objectTracks) {

        /**
         * Validates and defensively copies the Form Animation object tracks.
         *
         * @param objectTracks Form Animation object tracks
         */
        public FormAnimationSnapshot {
            objectTracks = List.copyOf(Objects.requireNonNull(objectTracks, "objectTracks"));
        }
    }

    /**
     * Immutable snapshot of one Form Animation object track.
     *
     * @param objectGuid target drawable or deformer GUID
     * @param objectName display name of the target object
     * @param scope coordinate scope ({@link AnimationFormScope#LOCAL} or {@link AnimationFormScope#GLOBAL})
     * @param keyframes frame-sorted Form Animation keyframes
     * @param timeRemappingAttribute optional time remapping curve for this Form Animation track
     */
    public record FormObjectTrackSnapshot(
            String objectGuid,
            String objectName,
            AnimationFormScope scope,
            List<FormKeyframeSnapshot> keyframes,
            Optional<AttributeSnapshot> timeRemappingAttribute) {

        /**
         * Validates and defensively copies the Form Animation object track fields.
         *
         * @param objectGuid target object GUID
         * @param objectName target object display name
         * @param scope coordinate scope
         * @param keyframes frame-sorted keyframes
         * @param timeRemappingAttribute optional time remapping attribute
         */
        public FormObjectTrackSnapshot {
            Objects.requireNonNull(objectGuid, "objectGuid");
            Objects.requireNonNull(objectName, "objectName");
            Objects.requireNonNull(scope, "scope");
            keyframes = List.copyOf(Objects.requireNonNull(keyframes, "keyframes"));
            Objects.requireNonNull(timeRemappingAttribute, "timeRemappingAttribute");
        }
    }

    /**
     * Immutable snapshot of one Form Animation keyframe.
     *
     * @param frame timeline frame index
     * @param points target control-point positions
     * @param targetState optional full channel state snapshot
     */
    public record FormKeyframeSnapshot(
            int frame, List<AnimationFormPoint> points, Optional<AnimationFormState> targetState)
            implements McpAnimationFrameMath.FormKeyframeView {

        /**
         * Validates and defensively copies the Form Animation keyframe fields.
         *
         * @param frame timeline frame index
         * @param points target control-point positions
         * @param targetState optional full channel state
         */
        public FormKeyframeSnapshot {
            points = List.copyOf(Objects.requireNonNull(points, "points"));
            Objects.requireNonNull(targetState, "targetState");
        }
    }

    /**
     * Immutable snapshot of a {@code CMvEffect_ParamCtrlGroups} timeline effect.
     *
     * @param active whether the effect is active
     * @param name effect display name
     * @param groups parameter controller groups
     * @param markerAttributes marker attributes owned by the effect
     */
    public record ParamCtrlGroupsSnapshot(
            boolean active,
            String name,
            List<ParamCtrlGroupSnapshot> groups,
            List<AttributeSnapshot> markerAttributes) {

        /**
         * Validates and defensively copies the Parameter Controller groups snapshot.
         *
         * @param active whether active
         * @param name effect display name
         * @param groups groups list
         * @param markerAttributes marker attributes list
         */
        public ParamCtrlGroupsSnapshot {
            Objects.requireNonNull(name, "name");
            groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
            markerAttributes = List.copyOf(Objects.requireNonNull(markerAttributes, "markerAttributes"));
        }
    }

    /**
     * Immutable snapshot of one Parameter Controller group entry.
     *
     * @param headControllerGuid head controller GUID
     * @param controllerGuids controller GUIDs in the group
     * @param blendAttribute optional blend-weight curve attribute
     */
    public record ParamCtrlGroupSnapshot(
            String headControllerGuid, List<String> controllerGuids, Optional<AttributeSnapshot> blendAttribute) {

        /**
         * Validates and defensively copies the Parameter Controller group snapshot.
         *
         * @param headControllerGuid head controller GUID
         * @param controllerGuids controller GUIDs
         * @param blendAttribute optional blend-weight attribute
         */
        public ParamCtrlGroupSnapshot {
            Objects.requireNonNull(headControllerGuid, "headControllerGuid");
            controllerGuids = List.copyOf(Objects.requireNonNull(controllerGuids, "controllerGuids"));
            Objects.requireNonNull(blendAttribute, "blendAttribute");
        }
    }

    /**
     * Immutable snapshot of a track's MotionSync state metadata.
     *
     * @param accessibleSettingId optional active MotionSync setting ID
     * @param accessibleSettingTemporary whether the active setting is temporary
     * @param hasTemporarySettings whether temporary MotionSync settings exist
     * @param referredSettingIds referenced MotionSync setting IDs
     * @param temporarySettingIds temporary MotionSync setting IDs
     */
    public record MotionSyncSnapshot(
            Optional<String> accessibleSettingId,
            boolean accessibleSettingTemporary,
            boolean hasTemporarySettings,
            List<String> referredSettingIds,
            List<String> temporarySettingIds) {

        /**
         * Validates and defensively copies the MotionSync snapshot.
         *
         * @param accessibleSettingId optional active setting ID
         * @param accessibleSettingTemporary whether active setting is temporary
         * @param hasTemporarySettings whether temporary settings exist
         * @param referredSettingIds referenced setting IDs
         * @param temporarySettingIds temporary setting IDs
         */
        public MotionSyncSnapshot {
            Objects.requireNonNull(accessibleSettingId, "accessibleSettingId");
            referredSettingIds = List.copyOf(Objects.requireNonNull(referredSettingIds, "referredSettingIds"));
            temporarySettingIds = List.copyOf(Objects.requireNonNull(temporarySettingIds, "temporarySettingIds"));
        }
    }

    /**
     * Captures an immutable snapshot of {@code document} centered on {@code sceneGuid} (or the
     * current/first scene when {@code sceneGuid} is {@code null}) in one read-only UI-thread pass.
     *
     * @param document active animation document
     * @param sceneGuid optional scene GUID; defaults to current scene or first scene
     * @param includeFormAnimation whether to capture Form Animation object tracks and keyframes
     * @return immutable {@link DocumentSnapshot}
     */
    public static DocumentSnapshot capture(
            final AnimationDocument document, final String sceneGuid, final boolean includeFormAnimation) {
        Objects.requireNonNull(document, "document");
        final List<AnimationScene> scenes = document.scenes();
        if (scenes.isEmpty()) {
            throw new NoSuchElementException("Animation document has no scenes");
        }
        String resolvedTargetGuid = null;
        if (sceneGuid != null) {
            for (AnimationScene scene : scenes) {
                if (sceneGuid.equals(scene.guid())) {
                    resolvedTargetGuid = scene.guid();
                    break;
                }
            }
            if (resolvedTargetGuid == null) {
                throw new NoSuchElementException("Animation scene not found: " + sceneGuid);
            }
        } else {
            for (AnimationScene scene : scenes) {
                if (safeCall(scene::current, false)) {
                    resolvedTargetGuid = scene.guid();
                    break;
                }
            }
            if (resolvedTargetGuid == null) {
                resolvedTargetGuid = scenes.get(0).guid();
            }
        }
        final Map<String, SceneSnapshot> byGuid = new LinkedHashMap<>(scenes.size());
        for (AnimationScene scene : scenes) {
            final SceneSnapshot snap = captureScene(scene, includeFormAnimation);
            byGuid.put(snap.guid(), snap);
        }
        return new DocumentSnapshot(document.animationName(), resolvedTargetGuid, byGuid);
    }

    private static SceneSnapshot captureScene(final AnimationScene scene, final boolean includeFormAnimation) {
        final Integer playhead = safeCall(scene::playheadFrame, null);
        final List<TrackSnapshot> tracks = new ArrayList<>();
        for (AnimationTrack track : scene.tracks()) {
            tracks.add(captureTrack(track, includeFormAnimation));
        }
        return new SceneSnapshot(
                scene.guid(),
                scene.name(),
                scene.startFrame(),
                scene.durationFrames(),
                scene.framesPerSecond(),
                scene.width(),
                scene.height(),
                scene.loopMotion(),
                scene.workspaceStartFrame(),
                scene.workspaceEndFrame(),
                playhead,
                tracks);
    }

    private static TrackSnapshot captureTrack(final AnimationTrack track, final boolean includeFormAnimation) {
        final boolean soloSwitch = safeCall(track::soloSwitch, false);
        final boolean soloOrVisible = safeCall(track::soloOrVisible, track.visible());
        final boolean guide = safeCall(track::guide, false);
        final int internalOffset = safeCall(track::internalOffset, 0);
        final Optional<AnimationSceneTrackSettings> sceneSettings =
                safeCall(track::sceneTrackSettings, Optional.empty());
        final Optional<AnimationEyeBlinkEffect> eyeBlink = safeCall(track::eyeBlinkEffect, Optional.empty());
        final Optional<AnimationLipSyncEffect> lipSync = safeCall(track::lipSyncEffect, Optional.empty());
        final Optional<ParamCtrlGroupsSnapshot> paramCtrlGroups = safeCall(
                        track::paramCtrlGroupsEffect, Optional.<AnimationParamCtrlGroupsEffect>empty())
                .map(McpAnimationSceneSnapshot::captureParamCtrlGroups);
        final Optional<MotionSyncSnapshot> motionSync = safeCall(
                        track::motionSyncState, Optional.<AnimationTrackMotionSyncState>empty())
                .map(McpAnimationSceneSnapshot::captureMotionSync);
        final Optional<FormAnimationSnapshot> formAnim = includeFormAnimation
                ? safeCall(track::formAnimation, Optional.<AnimationFormAnimation>empty())
                        .map(McpAnimationSceneSnapshot::captureFormAnimation)
                : Optional.empty();
        final List<AttributeSnapshot> attributes = new ArrayList<>();
        for (AnimationAttribute attr : track.attributes()) {
            attributes.add(captureAttribute(attr));
        }
        final List<TrackSnapshot> children = new ArrayList<>();
        for (AnimationTrack child : track.children()) {
            children.add(captureTrack(child, includeFormAnimation));
        }
        return new TrackSnapshot(
                track.guid(),
                track.name(),
                track.kind(),
                track.startFrame(),
                track.durationFrames(),
                internalOffset,
                track.repeat(),
                guide,
                track.visible(),
                track.muted(),
                soloSwitch,
                soloOrVisible,
                track.linkedModelGuid(),
                track.linkedSceneGuid(),
                sceneSettings,
                attributes,
                formAnim,
                eyeBlink,
                lipSync,
                paramCtrlGroups,
                motionSync,
                children);
    }

    private static AttributeSnapshot captureAttribute(final AnimationAttribute attr) {
        final List<KeyframeSnapshot> keyframes = new ArrayList<>();
        for (AnimationKeyframe kf : attr.keyframes()) {
            keyframes.add(new KeyframeSnapshot(
                    kf.frame(),
                    kf.value(),
                    kf.curveType(),
                    kf.inHandle(),
                    kf.outHandle(),
                    safeCall(kf::forceFixSmoothHandle, Optional.empty()),
                    safeCall(kf::pointCorner, Optional.empty())));
        }
        keyframes.sort(Comparator.comparingInt(KeyframeSnapshot::frame));
        return new AttributeSnapshot(
                attr.guid(),
                attr.id(),
                attr.name(),
                attr.effectId(),
                attr.parameterId().map(ParameterId::value),
                attr.partId().map(PartId::value),
                attr.kind(),
                attr.active(),
                safeCall(attr::fadeInMillis, OptionalInt.empty()),
                safeCall(attr::fadeOutMillis, OptionalInt.empty()),
                keyframes);
    }

    private static FormAnimationSnapshot captureFormAnimation(final AnimationFormAnimation formAnimation) {
        final List<FormObjectTrackSnapshot> tracks = new ArrayList<>();
        for (AnimationFormObjectTrack objectTrack : formAnimation.tracks()) {
            final List<FormKeyframeSnapshot> keyframes = new ArrayList<>();
            for (AnimationFormKeyframe kf : objectTrack.keyframes()) {
                keyframes.add(new FormKeyframeSnapshot(kf.frame(), kf.points(), kf.targetState()));
            }
            keyframes.sort(Comparator.comparingInt(FormKeyframeSnapshot::frame));
            final Optional<AttributeSnapshot> timeRemap = safeCall(
                            () -> formAnimation.timeRemappingAttribute(objectTrack.objectGuid(), objectTrack.scope()),
                            Optional.<AnimationAttribute>empty())
                    .map(McpAnimationSceneSnapshot::captureAttribute);
            tracks.add(new FormObjectTrackSnapshot(
                    objectTrack.objectGuid(), objectTrack.objectName(), objectTrack.scope(), keyframes, timeRemap));
        }
        return new FormAnimationSnapshot(tracks);
    }

    private static ParamCtrlGroupsSnapshot captureParamCtrlGroups(final AnimationParamCtrlGroupsEffect effect) {
        final List<ParamCtrlGroupSnapshot> groups = new ArrayList<>();
        for (AnimationParamCtrlGroupsEffect.Group group : effect.groups()) {
            final Optional<AttributeSnapshot> blendAttr = safeCall(
                            group::blendAttribute, Optional.<AnimationAttribute>empty())
                    .map(McpAnimationSceneSnapshot::captureAttribute);
            groups.add(new ParamCtrlGroupSnapshot(group.headControllerGuid(), group.controllerGuids(), blendAttr));
        }
        final List<AttributeSnapshot> markers = new ArrayList<>();
        for (AnimationAttribute attr : effect.markerAttributes()) {
            markers.add(captureAttribute(attr));
        }
        return new ParamCtrlGroupsSnapshot(effect.active(), effect.name(), groups, markers);
    }

    private static MotionSyncSnapshot captureMotionSync(final AnimationTrackMotionSyncState state) {
        return new MotionSyncSnapshot(
                state.accessibleSetting().map(s -> s.id()),
                state.accessibleSettingTemporary(),
                state.hasTemporarySettings(),
                state.referredSettings().stream().map(s -> s.id()).toList(),
                state.temporarySettings().stream().map(s -> s.id()).toList());
    }

    private static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value != null ? value : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }
}
