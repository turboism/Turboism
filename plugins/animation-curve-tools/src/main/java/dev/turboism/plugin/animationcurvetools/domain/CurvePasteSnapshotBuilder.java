package dev.turboism.plugin.animationcurvetools.domain;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationIncomingSegment;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationPasteKeyEntry;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Captures keyframes and Bezier curve handle metadata from a source {@link AnimationAttribute}
 * range and constructs {@link AnimationBezierKeyPasteRequest} payloads for same-track or
 * cross-track curve-preserving paste.
 */
public final class CurvePasteSnapshotBuilder {

    private CurvePasteSnapshotBuilder() {}

    /**
     * Immutable captured keyframe clip with preserved outgoing/incoming Bezier segment metadata.
     *
     * @param sourceTrackGuid source track GUID
     * @param sourceTrackName source track display name
     * @param sourceAttributeGuid source attribute GUID
     * @param sourceAttributeName source attribute display name
     * @param sourceParameterId optional bound Live2D parameter ID
     * @param keyframes ordered captured keyframes within the captured range
     */
    public record CapturedCurveClip(
            String sourceTrackGuid,
            String sourceTrackName,
            String sourceAttributeGuid,
            String sourceAttributeName,
            Optional<ParameterId> sourceParameterId,
            List<CapturedKey> keyframes) {

        /**
         * Validates captured clip fields.
         *
         * @param sourceTrackGuid source track GUID
         * @param sourceTrackName source track display name
         * @param sourceAttributeGuid source attribute GUID
         * @param sourceAttributeName source attribute display name
         * @param sourceParameterId optional source parameter ID
         * @param keyframes captured keyframe entries
         */
        public CapturedCurveClip {
            Objects.requireNonNull(sourceTrackGuid, "sourceTrackGuid");
            Objects.requireNonNull(sourceTrackName, "sourceTrackName");
            Objects.requireNonNull(sourceAttributeGuid, "sourceAttributeGuid");
            Objects.requireNonNull(sourceAttributeName, "sourceAttributeName");
            Objects.requireNonNull(sourceParameterId, "sourceParameterId");
            keyframes = List.copyOf(Objects.requireNonNull(keyframes, "keyframes"));
        }

        /**
         * Earliest frame in the captured clip, or {@code 0} when empty.
         *
         * @return minimum captured frame
         */
        public int minFrame() {
            return keyframes.isEmpty() ? 0 : keyframes.get(0).sourceFrame();
        }

        /**
         * Latest frame in the captured clip, or {@code 0} when empty.
         *
         * @return maximum captured frame
         */
        public int maxFrame() {
            return keyframes.isEmpty() ? 0 : keyframes.get(keyframes.size() - 1).sourceFrame();
        }
    }

    /**
     * One captured keyframe with its incoming segment from the preceding captured keyframe.
     *
     * @param sourceFrame frame index in source timeline space
     * @param value optional scalar value
     * @param pointValue optional 2D point value
     * @param incomingSegment optional incoming segment from preceding keyframe
     * @param outgoingCurveType optional outgoing curve type
     * @param outHandle optional outgoing Bezier handle
     * @param forceFixSmoothHandle optional smooth-handle lock flag
     */
    public record CapturedKey(
            int sourceFrame,
            OptionalDouble value,
            Optional<Point2> pointValue,
            Optional<AnimationIncomingSegment> incomingSegment,
            Optional<AnimationCurveType> outgoingCurveType,
            Optional<AnimationBezierHandle> outHandle,
            Optional<Boolean> forceFixSmoothHandle) {

        /**
         * Validates captured key fields.
         *
         * @param sourceFrame source frame index
         * @param value optional scalar value
         * @param pointValue optional 2D point value
         * @param incomingSegment optional incoming segment
         * @param outgoingCurveType optional outgoing curve type
         * @param outHandle optional outgoing handle
         * @param forceFixSmoothHandle optional smooth-handle lock
         */
        public CapturedKey {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(pointValue, "pointValue");
            Objects.requireNonNull(incomingSegment, "incomingSegment");
            Objects.requireNonNull(outgoingCurveType, "outgoingCurveType");
            Objects.requireNonNull(outHandle, "outHandle");
            Objects.requireNonNull(forceFixSmoothHandle, "forceFixSmoothHandle");
        }
    }

    /**
     * Captures all keyframes in {@code [startFrame, endFrame]} on {@code attribute}, preserving
     * incoming Bezier handles between consecutive captured keyframes.
     *
     * @param track owning track
     * @param attribute source attribute
     * @param startFrame inclusive start frame
     * @param endFrame inclusive end frame
     * @return immutable captured curve clip
     */
    public static CapturedCurveClip capture(
            final AnimationTrack track, final AnimationAttribute attribute, final int startFrame, final int endFrame) {
        Objects.requireNonNull(track, "track");
        Objects.requireNonNull(attribute, "attribute");
        final List<AnimationKeyframe> sorted = new ArrayList<>();
        for (final AnimationKeyframe kf : attribute.keyframes()) {
            if (kf.frame() >= startFrame && kf.frame() <= endFrame) {
                sorted.add(kf);
            }
        }
        sorted.sort(Comparator.comparingInt(AnimationKeyframe::frame));

        final List<CapturedKey> captured = new ArrayList<>(sorted.size());
        for (int i = 0; i < sorted.size(); i++) {
            final AnimationKeyframe current = sorted.get(i);
            final Optional<AnimationIncomingSegment> incoming;
            if (i > 0) {
                final AnimationKeyframe prev = sorted.get(i - 1);
                final AnimationCurveType prevType = prev.curveType().orElse(AnimationCurveType.LINEAR);
                if (prevType == AnimationCurveType.BEZIER || prevType == AnimationCurveType.SMOOTH) {
                    incoming = Optional.of(new AnimationIncomingSegment(
                            prevType, Optional.empty(), prev.outHandle(), current.inHandle(), false));
                } else {
                    incoming = Optional.of(new AnimationIncomingSegment(
                            prevType, Optional.empty(), Optional.empty(), Optional.empty(), false));
                }
            } else {
                incoming = Optional.empty();
            }
            captured.add(new CapturedKey(
                    current.frame(),
                    current.value(),
                    current.pointValue(),
                    incoming,
                    current.curveType(),
                    current.outHandle(),
                    current.forceFixSmoothHandle()));
        }
        return new CapturedCurveClip(
                track.guid(), track.name(), attribute.guid(), attribute.name(), attribute.parameterId(), captured);
    }

    /**
     * Builds an {@link AnimationBezierKeyPasteRequest} from {@code clip} targeting either an
     * explicit attribute GUID or a {@code (targetTrackGuid, targetParameterId)} pair (enabling
     * auto-create/activate on Live2D model tracks).
     *
     * @param clip captured curve clip
     * @param targetTrackGuid destination track GUID
     * @param targetAttributeGuid optional destination attribute GUID
     * @param targetParameterId optional destination Live2D parameter ID
     * @param offsetFrame signed frame offset
     * @param replaceExistingInRange whether to clear existing keyframes in the pasted frame range
     * @param policy missing-parameter policy
     * @return constructed paste request
     */
    public static AnimationBezierKeyPasteRequest buildRequest(
            final CapturedCurveClip clip,
            final String targetTrackGuid,
            final Optional<String> targetAttributeGuid,
            final Optional<ParameterId> targetParameterId,
            final int offsetFrame,
            final boolean replaceExistingInRange,
            final AnimationPasteMissingParameterPolicy policy) {
        Objects.requireNonNull(clip, "clip");
        Objects.requireNonNull(targetTrackGuid, "targetTrackGuid");
        Objects.requireNonNull(targetAttributeGuid, "targetAttributeGuid");
        Objects.requireNonNull(targetParameterId, "targetParameterId");
        Objects.requireNonNull(policy, "policy");

        final List<AnimationPasteKeyEntry> entries =
                new ArrayList<>(clip.keyframes().size());
        for (final CapturedKey key : clip.keyframes()) {
            entries.add(new AnimationPasteKeyEntry(
                    targetTrackGuid,
                    targetAttributeGuid,
                    targetParameterId,
                    key.sourceFrame(),
                    key.value(),
                    key.pointValue(),
                    key.incomingSegment(),
                    key.outgoingCurveType(),
                    key.outHandle(),
                    key.forceFixSmoothHandle()));
        }
        return new AnimationBezierKeyPasteRequest(entries, offsetFrame, replaceExistingInRange, policy);
    }
}
