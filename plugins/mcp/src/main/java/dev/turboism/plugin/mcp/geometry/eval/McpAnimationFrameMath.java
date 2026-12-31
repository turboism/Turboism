package dev.turboism.plugin.mcp.geometry.eval;

import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFormPoint;
import dev.turboism.sdk.cubism.model.AnimationFormScope;
import dev.turboism.sdk.cubism.model.AnimationFormState;
import dev.turboism.sdk.cubism.model.AnimationSceneTrackSettings;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Pure frame mapping, fade weighting, form-keyframe interpolation, and track-selection helpers
 * for software animation frame evaluation.
 */
public final class McpAnimationFrameMath {

    /** Contribution reason when a track channel is applied cleanly. */
    public static final String REASON_APPLIED = "applied";
    /** Contribution reason when a track channel is approximated (e.g. linear form fallback). */
    public static final String REASON_APPROXIMATED = "approximated";
    /** Contribution reason when an earlier write on the same channel is overridden. */
    public static final String REASON_OVERRIDDEN = "overridden";
    /** Contribution reason when a track is excluded by selection filters. */
    public static final String REASON_FILTERED_OUT = "filtered_out";
    /** Contribution reason when a track or ancestor is muted. */
    public static final String REASON_MUTED = "muted";
    /** Contribution reason when a track or ancestor is hidden. */
    public static final String REASON_HIDDEN = "hidden";
    /** Contribution reason when the evaluation frame falls outside the track's active range. */
    public static final String REASON_OUT_OF_RANGE = "out_of_range";

    private McpAnimationFrameMath() {}

    /** Read-only view of an animation track used for frame mapping and hierarchy traversal. */
    public interface TrackView {
        /** @return unique track GUID */
        String guid();

        /** @return animation track kind */
        AnimationTrackKind kind();

        /** @return track start frame in the parent timeline */
        int startFrame();

        /** @return track duration in frames */
        int durationFrames();

        /** @return internal frame offset applied to track evaluation */
        int internalOffset();

        /** @return {@code true} if the track loops past its duration */
        boolean repeat();

        /** @return {@code true} if the track's solo switch is enabled */
        boolean soloSwitch();

        /** @return linked nested scene GUID if this is a scene track */
        Optional<String> linkedSceneGuid();

        /** @return nested scene track settings if present */
        Optional<AnimationSceneTrackSettings> sceneTrackSettings();

        /** @return child tracks nested under this track */
        List<? extends TrackView> children();
    }

    /** Read-only view of a Form Animation keyframe. */
    public interface FormKeyframeView {
        /** @return keyframe frame index */
        int frame();

        /** @return form control points at this keyframe */
        List<AnimationFormPoint> points();

        /** @return optional target visual state at this keyframe */
        Optional<AnimationFormState> targetState();
    }

    /** Read-only view of a scalar curve keyframe. */
    public interface ScalarKeyframeView {
        /** @return keyframe frame index */
        int frame();

        /** @return scalar value at this keyframe if present */
        OptionalDouble value();

        /** @return curve interpolation type leaving this keyframe */
        Optional<AnimationCurveType> curveType();

        /** @return incoming Bezier handle if present */
        Optional<AnimationBezierHandle> inHandle();

        /** @return outgoing Bezier handle if present */
        Optional<AnimationBezierHandle> outHandle();
    }

    /**
     * Evaluates a list of scalar keyframes at the given finite frame.
     *
     * @param keyframes ordered scalar keyframes
     * @param frame finite evaluation frame
     * @return evaluated scalar value, or empty if no finite keyframes exist
     */
    public static OptionalDouble evaluateScalarKeyframes(
            final List<? extends ScalarKeyframeView> keyframes, final double frame) {
        if (!Double.isFinite(frame)) {
            throw new IllegalArgumentException("frame must be finite");
        }
        final List<ScalarKeyframeView> scalarKeys = new ArrayList<>();
        for (ScalarKeyframeView kf : keyframes) {
            if (kf.value().isPresent() && Double.isFinite(kf.value().getAsDouble())) {
                scalarKeys.add(kf);
            }
        }
        if (scalarKeys.isEmpty()) {
            return OptionalDouble.empty();
        }
        final ScalarKeyframeView first = scalarKeys.get(0);
        if (frame <= first.frame()) {
            return OptionalDouble.of(first.value().getAsDouble());
        }
        final ScalarKeyframeView last = scalarKeys.get(scalarKeys.size() - 1);
        if (frame >= last.frame()) {
            return OptionalDouble.of(last.value().getAsDouble());
        }
        int lo = 0;
        int hi = scalarKeys.size() - 1;
        while (lo + 1 < hi) {
            final int mid = (lo + hi) >>> 1;
            if (scalarKeys.get(mid).frame() <= frame) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        final ScalarKeyframeView left = scalarKeys.get(lo);
        final ScalarKeyframeView right = scalarKeys.get(hi);
        if (frame == left.frame()) {
            return OptionalDouble.of(left.value().getAsDouble());
        }
        if (frame == right.frame()) {
            return OptionalDouble.of(right.value().getAsDouble());
        }
        final double evaluated = AnimationCurveTools.evaluateScalarSegment(
                left.frame(),
                left.value().getAsDouble(),
                right.frame(),
                right.value().getAsDouble(),
                left.curveType().orElse(AnimationCurveType.LINEAR),
                left.outHandle().orElse(null),
                right.inHandle().orElse(null),
                frame);
        return OptionalDouble.of(evaluated);
    }

    /**
     * Mapped local track frame and whether it falls inside the track's active range.
     *
     * @param localFrame mapped local frame coordinate
     * @param inRange {@code true} if within the track's active range
     */
    public record TrackFrameMapping(double localFrame, boolean inRange) {}

    /**
     * Mapped nested-scene frame and whether it falls inside the nested scene's active window.
     *
     * @param nestedFrame mapped frame in the nested scene
     * @param inRange {@code true} if within the nested scene's active window
     */
    public record NestedFrameMapping(double nestedFrame, boolean inRange) {}

    /**
     * Interpolated form override payload and whether linear fallback interpolation was used.
     *
     * @param scope form animation scope
     * @param points interleaved {@code [x0, y0, ...]} points, or {@code null} if absent
     * @param drawOrder interpolated draw order if present
     * @param opacity interpolated opacity if present
     * @param multiplyColor interpolated multiply tint if present
     * @param screenColor interpolated screen tint if present
     * @param linearlyInterpolated {@code true} if linear interpolation between keyframes was used
     */
    public record InterpolatedFormResult(
            AnimationFormScope scope,
            float[] points,
            Optional<Integer> drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor,
            boolean linearlyInterpolated) {}

    /**
     * Maps a scene frame into a track's local frame coordinates.
     *
     * @param track track metadata view
     * @param sceneFrame evaluation frame in the parent scene
     * @return local frame mapping and active-range status
     */
    public static TrackFrameMapping mapTrackFrame(final TrackView track, final double sceneFrame) {
        if (track.kind() == AnimationTrackKind.GROUP || track.kind() == AnimationTrackKind.SCENE) {
            return new TrackFrameMapping(sceneFrame, true);
        }
        final int start = track.startFrame();
        final int duration = track.durationFrames();
        final int offset = track.internalOffset();
        if (duration <= 0) {
            return new TrackFrameMapping(sceneFrame + offset, true);
        }
        if (sceneFrame < start) {
            return new TrackFrameMapping(sceneFrame + offset, false);
        }
        final double elapsed = sceneFrame - start;
        if (elapsed >= duration) {
            if (!track.repeat()) {
                return new TrackFrameMapping(sceneFrame + offset, false);
            }
            final double wrapped = positiveModulo(elapsed, duration);
            return new TrackFrameMapping(start + wrapped + offset, true);
        }
        return new TrackFrameMapping(sceneFrame + offset, true);
    }

    /**
     * Maps a parent scene frame into a nested scene's frame coordinates.
     *
     * @param track scene track metadata view
     * @param nestedStartFrame nested scene start frame
     * @param nestedDurationFrames nested scene duration in frames
     * @param nestedWorkspaceStartFrame nested workspace start frame
     * @param nestedWorkspaceEndFrame nested workspace end frame
     * @param parentFrame evaluation frame in the parent scene
     * @param timeRemapEvaluator evaluator for time-remap attribute curves
     * @return nested frame mapping and active-window status
     */
    public static NestedFrameMapping mapNestedSceneFrame(
            final TrackView track,
            final int nestedStartFrame,
            final int nestedDurationFrames,
            final int nestedWorkspaceStartFrame,
            final int nestedWorkspaceEndFrame,
            final double parentFrame,
            final Function<String, OptionalDouble> timeRemapEvaluator) {
        final int start = track.startFrame();
        final int duration = track.durationFrames();
        if (duration > 0) {
            if (parentFrame < start) {
                return new NestedFrameMapping(nestedStartFrame, false);
            }
            if (!track.repeat() && parentFrame >= start + duration) {
                return new NestedFrameMapping(nestedStartFrame, false);
            }
        }

        final Optional<AnimationSceneTrackSettings> settingsOpt = track.sceneTrackSettings();
        if (settingsOpt.isPresent()) {
            final AnimationSceneTrackSettings settings = settingsOpt.get();
            if (settings.timeRemapped() && settings.timeRemapAttributeId().isPresent()) {
                final OptionalDouble remapped =
                        timeRemapEvaluator.apply(settings.timeRemapAttributeId().get());
                if (remapped.isPresent()) {
                    double targetFrame = remapped.getAsDouble();
                    if (settings.timeRemapRangeMax() >= settings.timeRemapRangeMin()) {
                        targetFrame = Math.max(
                                settings.timeRemapRangeMin(), Math.min(settings.timeRemapRangeMax(), targetFrame));
                    }
                    if (settings.workAreaReferenced()
                            && (targetFrame < nestedWorkspaceStartFrame || targetFrame > nestedWorkspaceEndFrame)) {
                        return new NestedFrameMapping(targetFrame, false);
                    }
                    return new NestedFrameMapping(targetFrame, true);
                }
            }
            final double windowStart =
                    settings.workAreaReferenced() ? nestedWorkspaceStartFrame : settings.resourceSceneStartFrame();
            final double windowDuration = settings.workAreaReferenced()
                    ? Math.max(0, nestedWorkspaceEndFrame - nestedWorkspaceStartFrame + 1)
                    : settings.resourceSceneDuration();
            double elapsed = (parentFrame - start) + track.internalOffset();
            if (windowDuration > 0) {
                if (track.repeat()) {
                    elapsed = positiveModulo(elapsed, windowDuration);
                } else if (elapsed < 0 || elapsed >= windowDuration) {
                    return new NestedFrameMapping(windowStart + elapsed, false);
                }
            }
            return new NestedFrameMapping(windowStart + elapsed, true);
        }

        final double windowStart = nestedStartFrame;
        final double windowDuration = nestedDurationFrames;
        double elapsed = (parentFrame - start) + track.internalOffset();
        if (windowDuration > 0) {
            if (track.repeat()) {
                elapsed = positiveModulo(elapsed, windowDuration);
            } else if (elapsed < 0 || elapsed >= windowDuration) {
                return new NestedFrameMapping(windowStart + elapsed, false);
            }
        }
        return new NestedFrameMapping(windowStart + elapsed, true);
    }

    /**
     * Computes fade-in and fade-out weight in {@code [0, 1]} for an attribute at {@code localFrame}.
     *
     * @param fps timeline frames per second
     * @param trackStartFrame track start frame
     * @param trackDurationFrames track duration in frames
     * @param fadeInMillis optional fade-in duration in milliseconds
     * @param fadeOutMillis optional fade-out duration in milliseconds
     * @param localFrame local evaluation frame
     * @return clamped fade weight in {@code [0, 1]}
     */
    public static double computeFadeWeight(
            final double fps,
            final int trackStartFrame,
            final int trackDurationFrames,
            final OptionalInt fadeInMillis,
            final OptionalInt fadeOutMillis,
            final double localFrame) {
        if (fps <= 0.0 || !Double.isFinite(fps)) {
            return 1.0;
        }
        double weight = 1.0;
        if (fadeInMillis.isPresent() && fadeInMillis.getAsInt() > 0) {
            final double fadeInFrames = (fadeInMillis.getAsInt() / 1000.0) * fps;
            final double elapsed = localFrame - trackStartFrame;
            if (elapsed <= 0.0) {
                weight = 0.0;
            } else if (elapsed < fadeInFrames) {
                weight = Math.min(weight, elapsed / fadeInFrames);
            }
        }
        if (fadeOutMillis.isPresent() && fadeOutMillis.getAsInt() > 0 && trackDurationFrames > 0) {
            final double fadeOutFrames = (fadeOutMillis.getAsInt() / 1000.0) * fps;
            final double trackEnd = trackStartFrame + trackDurationFrames;
            final double remaining = trackEnd - localFrame;
            if (remaining <= 0.0) {
                weight = 0.0;
            } else if (remaining < fadeOutFrames) {
                weight = Math.min(weight, remaining / fadeOutFrames);
            }
        }
        return Math.max(0.0, Math.min(1.0, weight));
    }

    /**
     * Interpolates a form animation object track at the given frame.
     *
     * @param scope form animation scope
     * @param keys ordered form keyframes
     * @param frame evaluation frame
     * @return interpolated form result, or {@code null} if {@code keys} is empty
     */
    public static InterpolatedFormResult interpolateFormTrack(
            final AnimationFormScope scope, final List<? extends FormKeyframeView> keys, final double frame) {
        if (keys.isEmpty()) {
            return null;
        }
        final FormKeyframeView first = keys.get(0);
        if (frame <= first.frame()) {
            return formResultFromKeyframe(scope, first, false);
        }
        final FormKeyframeView last = keys.get(keys.size() - 1);
        if (frame >= last.frame()) {
            return formResultFromKeyframe(scope, last, false);
        }
        int lo = 0;
        int hi = keys.size() - 1;
        while (lo + 1 < hi) {
            final int mid = (lo + hi) >>> 1;
            if (keys.get(mid).frame() <= frame) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        final FormKeyframeView left = keys.get(lo);
        final FormKeyframeView right = keys.get(hi);
        if (frame == left.frame()) {
            return formResultFromKeyframe(scope, left, false);
        }
        if (frame == right.frame()) {
            return formResultFromKeyframe(scope, right, false);
        }
        final double t = (frame - left.frame()) / ((double) right.frame() - (double) left.frame());
        float[] blendedPoints = null;
        if (!left.points().isEmpty() && left.points().size() == right.points().size()) {
            blendedPoints = new float[left.points().size() * 2];
            for (int i = 0; i < left.points().size(); i++) {
                final AnimationFormPoint a = left.points().get(i);
                final AnimationFormPoint b = right.points().get(i);
                blendedPoints[i * 2] = (float) (a.x() + t * (b.x() - a.x()));
                blendedPoints[i * 2 + 1] = (float) (a.y() + t * (b.y() - a.y()));
            }
        } else if (!left.points().isEmpty()) {
            blendedPoints = toFloatArray(left.points());
        }
        final Optional<AnimationFormState> leftState = left.targetState();
        final Optional<AnimationFormState> rightState = right.targetState();
        final Optional<Integer> drawOrder = interpolateOptionalInt(
                leftState.flatMap(AnimationFormState::drawOrder), rightState.flatMap(AnimationFormState::drawOrder), t);
        final Optional<Float> opacity = interpolateOptionalFloat(
                leftState.flatMap(AnimationFormState::opacity), rightState.flatMap(AnimationFormState::opacity), t);
        final Optional<Color> multiply = interpolateOptionalColor(
                leftState.flatMap(AnimationFormState::multiplyColor),
                rightState.flatMap(AnimationFormState::multiplyColor),
                t);
        final Optional<Color> screen = interpolateOptionalColor(
                leftState.flatMap(AnimationFormState::screenColor),
                rightState.flatMap(AnimationFormState::screenColor),
                t);
        return new InterpolatedFormResult(scope, blendedPoints, drawOrder, opacity, multiply, screen, true);
    }

    /**
     * Marks earlier applied/approximated writes on the same channel as overridden.
     *
     * @param raw ordered channel contribution entries
     * @param reasonExtractor extracts the contribution reason string
     * @param channelKeyExtractor extracts the channel identity key
     * @param withReason produces a copy of an entry with an updated reason
     * @param <C> contribution entry type
     * @return updated list with superseded writes marked as overridden
     */
    public static <C> List<C> finalizeOverrideReasons(
            final List<C> raw,
            final Function<C, String> reasonExtractor,
            final Function<C, String> channelKeyExtractor,
            final BiFunction<C, String, C> withReason) {
        final Map<String, Integer> lastAppliedIndexByChannel = new HashMap<>();
        for (int i = 0; i < raw.size(); i++) {
            final C c = raw.get(i);
            final String reason = reasonExtractor.apply(c);
            if (REASON_APPLIED.equals(reason) || REASON_APPROXIMATED.equals(reason)) {
                lastAppliedIndexByChannel.put(channelKeyExtractor.apply(c), i);
            }
        }
        final List<C> result = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            final C c = raw.get(i);
            final String reason = reasonExtractor.apply(c);
            if (REASON_APPLIED.equals(reason) || REASON_APPROXIMATED.equals(reason)) {
                final Integer winner = lastAppliedIndexByChannel.get(channelKeyExtractor.apply(c));
                if (winner != null && winner != i) {
                    result.add(withReason.apply(c, REASON_OVERRIDDEN));
                    continue;
                }
            }
            result.add(c);
        }
        return result;
    }

    /**
     * Determines the highest-priority skip reason for a track, or {@code null} if active.
     *
     * @param filteredOut {@code true} if excluded by selection filter
     * @param muted {@code true} if muted directly or via an ancestor
     * @param hidden {@code true} if hidden directly or via an ancestor
     * @param inRange {@code true} if the evaluation frame is within the track's active range
     * @return skip reason constant, or {@code null} if the track is active
     */
    public static String determineSkipReason(
            final boolean filteredOut, final boolean muted, final boolean hidden, final boolean inRange) {
        if (filteredOut) {
            return REASON_FILTERED_OUT;
        }
        if (muted) {
            return REASON_MUTED;
        }
        if (hidden) {
            return REASON_HIDDEN;
        }
        if (!inRange) {
            return REASON_OUT_OF_RANGE;
        }
        return null;
    }

    /**
     * Returns whether any track in the hierarchy has {@code soloSwitch} enabled.
     *
     * @param tracks root tracks to inspect
     * @return {@code true} if any track or descendant has solo enabled
     */
    public static boolean hasAnySoloTrack(final List<? extends TrackView> tracks) {
        for (TrackView track : tracks) {
            if (track.soloSwitch() || hasAnySoloTrack(track.children())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether any descendant of {@code track} has {@code soloSwitch} enabled.
     *
     * @param track parent track whose descendants are inspected
     * @return {@code true} if any descendant has solo enabled
     */
    public static boolean subtreeHasSolo(final TrackView track) {
        for (TrackView child : track.children()) {
            if (child.soloSwitch() || subtreeHasSolo(child)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether any descendant or nested scene track matches the filter's allow-list.
     *
     * @param nestedSceneTracksByGuid resolves tracks for a linked nested scene GUID
     * @param matchesOnlyDirect predicate testing a track GUID and path against the allow-list
     * @param track current track being searched
     * @param trackPath hierarchical path to {@code track}
     * @param visitedScenes scene GUIDs already visited to prevent cycles
     * @return {@code true} if any descendant or nested scene track matches
     */
    public static boolean subtreeMatchesOnly(
            final Function<String, List<? extends TrackView>> nestedSceneTracksByGuid,
            final BiPredicate<String, String> matchesOnlyDirect,
            final TrackView track,
            final String trackPath,
            final Set<String> visitedScenes) {
        for (TrackView child : track.children()) {
            final String childPath = trackPath + "/" + child.guid();
            if (matchesOnlyDirect.test(child.guid(), childPath)
                    || subtreeMatchesOnly(
                            nestedSceneTracksByGuid, matchesOnlyDirect, child, childPath, visitedScenes)) {
                return true;
            }
        }
        if (track.kind() == AnimationTrackKind.SCENE && track.linkedSceneGuid().isPresent()) {
            final String linkedGuid = track.linkedSceneGuid().get();
            if (!visitedScenes.contains(linkedGuid)) {
                final List<? extends TrackView> nestedTracks = nestedSceneTracksByGuid.apply(linkedGuid);
                if (nestedTracks != null) {
                    final Set<String> nextVisited = new HashSet<>(visitedScenes);
                    nextVisited.add(linkedGuid);
                    for (TrackView nestedTrack : nestedTracks) {
                        final String nestedPath = trackPath + "/" + nestedTrack.guid();
                        if (matchesOnlyDirect.test(nestedTrack.guid(), nestedPath)
                                || subtreeMatchesOnly(
                                        nestedSceneTracksByGuid,
                                        matchesOnlyDirect,
                                        nestedTrack,
                                        nestedPath,
                                        nextVisited)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * Clamps a float into {@code [0, 1]}, mapping non-finite values to {@code 1.0F}.
     *
     * @param value input float value
     * @return clamped value in {@code [0, 1]}
     */
    public static float clamp01(final float value) {
        if (!Float.isFinite(value)) {
            return 1.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static InterpolatedFormResult formResultFromKeyframe(
            final AnimationFormScope scope, final FormKeyframeView kf, final boolean linearlyInterpolated) {
        final float[] pts = kf.points().isEmpty() ? null : toFloatArray(kf.points());
        final Optional<AnimationFormState> state = kf.targetState();
        return new InterpolatedFormResult(
                scope,
                pts,
                state.flatMap(AnimationFormState::drawOrder),
                state.flatMap(AnimationFormState::opacity),
                state.flatMap(AnimationFormState::multiplyColor),
                state.flatMap(AnimationFormState::screenColor),
                linearlyInterpolated);
    }

    private static float[] toFloatArray(final List<AnimationFormPoint> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            out[i * 2] = (float) points.get(i).x();
            out[i * 2 + 1] = (float) points.get(i).y();
        }
        return out;
    }

    private static Optional<Integer> interpolateOptionalInt(
            final Optional<Integer> a, final Optional<Integer> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            return Optional.of((int) Math.round(a.get() + t * (b.get() - a.get())));
        }
        return a.isPresent() ? a : b;
    }

    private static Optional<Float> interpolateOptionalFloat(
            final Optional<Float> a, final Optional<Float> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            return Optional.of(clamp01((float) (a.get() + t * (b.get() - a.get()))));
        }
        return a.isPresent() ? a : b;
    }

    private static Optional<Color> interpolateOptionalColor(
            final Optional<Color> a, final Optional<Color> b, final double t) {
        if (a.isPresent() && b.isPresent()) {
            final Color ca = a.get();
            final Color cb = b.get();
            return Optional.of(new Color(
                    clamp01((float) (ca.red() + t * (cb.red() - ca.red()))),
                    clamp01((float) (ca.green() + t * (cb.green() - ca.green()))),
                    clamp01((float) (ca.blue() + t * (cb.blue() - ca.blue()))),
                    clamp01((float) (ca.alpha() + t * (cb.alpha() - ca.alpha())))));
        }
        return a.isPresent() ? a : b;
    }

    private static double positiveModulo(final double value, final double modulus) {
        final double rem = value % modulus;
        return rem < 0.0 ? rem + modulus : rem;
    }
}
