package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Raster-free, CPU-only adaptive interval scanner for intermediate-pose mesh quality and
 * tracked-vertex trajectory smoothness.
 *
 * <p>Operates strictly on an immutable {@link McpSoftwarePoseEvaluator.ModelPoseSnapshot}
 * (and optional immutable {@link AnimationTimelineSnapshot}) off the UI thread. Uses a
 * max-severity priority heap to bisect only intervals whose severity meets or exceeds {@code 1.0},
 * checking cooperative cancellation and monotonic wall-clock time budgets before every pose
 * evaluation.</p>
 *
 * <p>Note on rest-pose baselines: mesh strain and edge-stretch ratios in this engine are measured
 * against the model's evaluated default-parameter pose (falling back to stored authoring source
 * positions when unavailable), whereas {@code turboism.render.inspect} strain overlays compare
 * directly against stored authoring rest positions.</p>
 */
public final class McpIntervalScanEngine {

    /** Default number of uniform initial samples along the interval. */
    public static final int DEFAULT_INITIAL_SAMPLES = 9;

    /** Minimum allowed sample budget. */
    public static final int MIN_BUDGET = 2;

    /** Maximum allowed sample budget. */
    public static final int MAX_BUDGET = 1024;

    /** Default total pose evaluation budget. */
    public static final int DEFAULT_BUDGET = 64;

    /** Maximum allowed initial sample count. */
    public static final int MAX_INITIAL_SAMPLES = 256;

    /** Default time budget in milliseconds. */
    public static final long DEFAULT_TIME_BUDGET_MS = 5_000L;

    /** Maximum allowed time budget in milliseconds. */
    public static final long MAX_TIME_BUDGET_MS = 30_000L;

    /** Default number of worst poses returned. */
    public static final int DEFAULT_TOP_K = 5;

    /** Maximum number of worst poses returned. */
    public static final int MAX_TOP_K = 32;

    /** Default maximum worst triangle indices reported per problem mesh. */
    public static final int DEFAULT_MAX_WORST_TRIANGLES_PER_MESH = 8;

    /** Maximum worst triangle indices reported per problem mesh. */
    public static final int MAX_WORST_TRIANGLES_PER_MESH = 32;

    /** Default tracked-vertex midpoint deviation threshold in model coordinates. */
    public static final double DEFAULT_MAX_MIDPOINT_DEVIATION = 5.0;

    /** Default minimum frame step in animation mode. */
    public static final double DEFAULT_ANIMATION_MIN_STEP = 0.25;

    /** Default normalized step in multi-axis parameter path mode. */
    public static final double DEFAULT_NORMALIZED_MIN_STEP = 1.0e-3;

    /** Maximum number of flagged interval summaries retained in the report. */
    public static final int MAX_FLAGGED_INTERVALS = 64;

    private static final double FLIP_SEVERITY_WEIGHT = 10.0;
    private static final double DEGENERATE_SEVERITY_WEIGHT = 5.0;
    private static final double SEVERITY_SUBDIVIDE_THRESHOLD = 1.0;
    private static final double NANOS_PER_MILLI = 1_000_000.0;
    private static final double FULL_ANGLE_DEGREES = 180.0;

    private McpIntervalScanEngine() {}

    /** Deterministic termination reason for an interval scan. */
    public enum StopReason {
        /** All intervals had severity below threshold and the priority heap emptied naturally. */
        CONVERGED,
        /** The pose evaluation sample budget was reached while flagged intervals remained. */
        BUDGET_EXHAUSTED,
        /** Remaining flagged intervals were narrower than {@code minStep}. */
        MIN_STEP_REACHED,
        /** The wall-clock {@code timeBudgetMs} was exceeded before convergence. */
        TIME_BUDGET_EXCEEDED,
        /** Cooperative cancellation was signalled by the caller. */
        CANCELLED
    }

    /**
     * Vertex tracking specification for one ArtMesh.
     *
     * @param objectId ArtMesh identifier
     * @param vertexIndices 0-based vertex indices to track
     */
    public record TrackedVertexSpec(String objectId, List<Integer> vertexIndices) {
        /**
         * Creates a validated tracked-vertex specification.
         *
         * @param objectId ArtMesh identifier
         * @param vertexIndices 0-based vertex indices to track
         */
        public TrackedVertexSpec {
            Objects.requireNonNull(objectId, "objectId");
            if (objectId.isBlank()) {
                throw new IllegalArgumentException("tracked vertex objectId must not be blank");
            }
            vertexIndices = vertexIndices == null ? List.of() : List.copyOf(vertexIndices);
            if (vertexIndices.isEmpty()) {
                throw new IllegalArgumentException("tracked vertexIndices must not be empty");
            }
            for (Integer idx : vertexIndices) {
                if (idx == null || idx < 0) {
                    throw new IllegalArgumentException("tracked vertex index must be non-negative");
                }
            }
        }
    }

    /**
     * Measured nonlinear midpoint deviation for one tracked vertex.
     *
     * @param objectId ArtMesh identifier
     * @param vertexIndex 0-based tracked vertex index
     * @param deviation Euclidean distance between actual and chord-interpolated midpoint position
     * @param actualX evaluated midpoint X coordinate
     * @param actualY evaluated midpoint Y coordinate
     * @param expectedX linearly interpolated chord midpoint X coordinate
     * @param expectedY linearly interpolated chord midpoint Y coordinate
     */
    public record TrackedVertexDeviation(
            String objectId,
            int vertexIndex,
            double deviation,
            double actualX,
            double actualY,
            double expectedX,
            double expectedY) {

        /**
         * Converts this tracked-vertex deviation record to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("objectId", objectId);
            out.put("vertexIndex", vertexIndex);
            out.put("deviation", deviation);
            out.put("actual", Map.of("x", actualX, "y", actualY));
            out.put("expected", Map.of("x", expectedX, "y", expectedY));
            return Map.copyOf(out);
        }
    }

    /**
     * Combined mesh-quality and tracked-vertex thresholds for interval scanning.
     *
     * @param meshQuality evaluated mesh quality thresholds
     * @param maxMidpointDeviation maximum tolerated midpoint linear-interpolation deviation (> 0)
     */
    public record ScanThresholds(McpEvaluatedMeshQuality.Thresholds meshQuality, double maxMidpointDeviation) {

        /**
         * Creates validated scan thresholds.
         *
         * @param meshQuality evaluated mesh quality thresholds
         * @param maxMidpointDeviation maximum tolerated midpoint linear-interpolation deviation (> 0)
         */
        public ScanThresholds {
            Objects.requireNonNull(meshQuality, "meshQuality");
            if (!Double.isFinite(maxMidpointDeviation)
                    || maxMidpointDeviation < 1.0e-6
                    || maxMidpointDeviation > 1.0e6) {
                throw new IllegalArgumentException("maxMidpointDeviation must be finite and in [1e-6, 1e6]");
            }
        }

        /**
         * Returns default scan thresholds.
         *
         * @return default threshold configuration
         */
        public static ScanThresholds defaults() {
            return new ScanThresholds(McpEvaluatedMeshQuality.Thresholds.defaults(), DEFAULT_MAX_MIDPOINT_DEVIATION);
        }

        /**
         * Converts thresholds to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("maxEdgeStretch", meshQuality.maxEdgeStretch());
            out.put("degenerateAreaRatio", meshQuality.degenerateAreaRatio());
            out.put("minAngleDegrees", meshQuality.minAngleDegrees());
            out.put("maxAspectRatio", meshQuality.maxAspectRatio());
            out.put("maxMidpointDeviation", maxMidpointDeviation);
            return Map.copyOf(out);
        }
    }

    /**
     * Immutable offline copy of one scalar animation keyframe.
     *
     * @param frame keyframe index in track-local frames
     * @param value finite scalar value
     * @param curveType outgoing curve type (defaults to LINEAR when null)
     * @param outHandle optional outgoing Bezier handle
     * @param inHandle optional incoming Bezier handle
     */
    public record AnimationCurveKeyframe(
            int frame,
            double value,
            AnimationCurveType curveType,
            AnimationBezierHandle outHandle,
            AnimationBezierHandle inHandle) {
        /**
         * Creates a validated scalar keyframe copy.
         *
         * @param frame keyframe index in scene frames
         * @param value finite scalar value
         * @param curveType outgoing curve type (defaults to LINEAR when null)
         * @param outHandle optional outgoing Bezier handle
         * @param inHandle optional incoming Bezier handle
         */
        public AnimationCurveKeyframe {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("animation keyframe value must be finite");
            }
            curveType = curveType == null ? AnimationCurveType.LINEAR : curveType;
        }
    }

    /**
     * Immutable offline copy of one animated parameter curve with optional fade-in/fade-out durations.
     *
     * @param parameterId Live2D parameter identifier
     * @param keyframes scalar keyframes on this curve sorted by frame ascending
     * @param fadeInMillis non-negative fade-in duration in milliseconds ({@code 0} when disabled)
     * @param fadeOutMillis non-negative fade-out duration in milliseconds ({@code 0} when disabled)
     * @param defaultValue model parameter default value used as the fade blend baseline
     */
    public record AnimationParameterCurve(
            String parameterId,
            List<AnimationCurveKeyframe> keyframes,
            int fadeInMillis,
            int fadeOutMillis,
            float defaultValue) {
        /**
         * Creates an immutable parameter curve sorted by frame ascending.
         *
         * @param parameterId Live2D parameter identifier
         * @param keyframes scalar keyframes on this curve
         * @param fadeInMillis non-negative fade-in duration in milliseconds
         * @param fadeOutMillis non-negative fade-out duration in milliseconds
         * @param defaultValue model parameter default value used as fade baseline
         */
        public AnimationParameterCurve {
            Objects.requireNonNull(parameterId, "parameterId");
            final List<AnimationCurveKeyframe> sorted = new ArrayList<>(Objects.requireNonNull(keyframes, "keyframes"));
            sorted.sort(Comparator.comparingInt(AnimationCurveKeyframe::frame));
            keyframes = List.copyOf(sorted);
            if (fadeInMillis < 0 || fadeOutMillis < 0) {
                throw new IllegalArgumentException("fadeInMillis and fadeOutMillis must be >= 0");
            }
            if (!Float.isFinite(defaultValue)) {
                throw new IllegalArgumentException("defaultValue must be finite");
            }
        }

        /**
         * Convenience constructor for a curve with no fade-in/fade-out and {@code 0.0f} default baseline.
         *
         * @param parameterId Live2D parameter identifier
         * @param keyframes scalar keyframes on this curve
         */
        public AnimationParameterCurve(final String parameterId, final List<AnimationCurveKeyframe> keyframes) {
            this(parameterId, keyframes, 0, 0, 0.0f);
        }

        /**
         * Evaluates this curve at any floating-point frame position using
         * {@link AnimationCurveTools#evaluateScalarSegment}.
         *
         * @param frame target floating-point frame position
         * @return evaluated scalar value, or {@code null} when the curve has no keyframes
         */
        public Float evaluateAt(final double frame) {
            if (keyframes.isEmpty()) {
                return null;
            }
            final AnimationCurveKeyframe first = keyframes.get(0);
            if (keyframes.size() == 1 || frame <= first.frame()) {
                return (float) first.value();
            }
            final AnimationCurveKeyframe last = keyframes.get(keyframes.size() - 1);
            if (frame >= last.frame()) {
                return (float) last.value();
            }
            int lo = 0;
            int hi = keyframes.size() - 1;
            while (lo + 1 < hi) {
                final int mid = (lo + hi) >>> 1;
                if (keyframes.get(mid).frame() <= frame) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            final AnimationCurveKeyframe start = keyframes.get(lo);
            final AnimationCurveKeyframe end = keyframes.get(hi);
            if (frame == start.frame() || start.frame() >= end.frame()) {
                return (float) start.value();
            }
            if (frame == end.frame()) {
                return (float) end.value();
            }
            final double evaluated = AnimationCurveTools.evaluateScalarSegment(
                    start.frame(),
                    start.value(),
                    end.frame(),
                    end.value(),
                    start.curveType(),
                    start.outHandle(),
                    end.inHandle(),
                    frame);
            return (float) evaluated;
        }
    }

    /**
     * Immutable offline snapshot of an animation scene/track's scalar parameter curves and track timing.
     *
     * @param animationName animation document name
     * @param sceneGuid scene GUID
     * @param sceneName scene display name
     * @param trackGuid Live2D model track GUID
     * @param trackName Live2D model track display name
     * @param framesPerSecond timeline FPS
     * @param sceneStartFrame scene start frame
     * @param sceneDurationFrames scene duration in frames
     * @param trackStartFrame track start frame in scene coordinates
     * @param trackDurationFrames track duration in frames ({@code <= 0} means unbounded)
     * @param trackInternalOffset internal frame offset into track content
     * @param trackRepeat whether the track repeats modulo {@code trackDurationFrames}
     * @param curves active scalar parameter curves
     */
    public record AnimationTimelineSnapshot(
            String animationName,
            String sceneGuid,
            String sceneName,
            String trackGuid,
            String trackName,
            double framesPerSecond,
            int sceneStartFrame,
            int sceneDurationFrames,
            int trackStartFrame,
            int trackDurationFrames,
            int trackInternalOffset,
            boolean trackRepeat,
            List<AnimationParameterCurve> curves) {
        /**
         * Creates an immutable animation timeline snapshot.
         *
         * @param animationName animation document name
         * @param sceneGuid scene GUID
         * @param sceneName scene display name
         * @param trackGuid Live2D model track GUID
         * @param trackName Live2D model track display name
         * @param framesPerSecond timeline FPS
         * @param sceneStartFrame scene start frame
         * @param sceneDurationFrames scene duration in frames
         * @param trackStartFrame track start frame in scene coordinates
         * @param trackDurationFrames track duration in frames
         * @param trackInternalOffset internal frame offset into track content
         * @param trackRepeat whether the track repeats after its duration
         * @param curves active scalar parameter curves
         */
        public AnimationTimelineSnapshot {
            curves = curves == null ? List.of() : List.copyOf(curves);
        }

        /**
         * Convenience constructor defaulting track timing to match scene bounds with zero internal offset and no repeat.
         *
         * @param animationName animation document name
         * @param sceneGuid scene GUID
         * @param sceneName scene display name
         * @param trackGuid Live2D model track GUID
         * @param trackName Live2D model track display name
         * @param framesPerSecond timeline FPS
         * @param sceneStartFrame scene start frame
         * @param sceneDurationFrames scene duration in frames
         * @param curves active scalar parameter curves
         */
        public AnimationTimelineSnapshot(
                final String animationName,
                final String sceneGuid,
                final String sceneName,
                final String trackGuid,
                final String trackName,
                final double framesPerSecond,
                final int sceneStartFrame,
                final int sceneDurationFrames,
                final List<AnimationParameterCurve> curves) {
            this(
                    animationName,
                    sceneGuid,
                    sceneName,
                    trackGuid,
                    trackName,
                    framesPerSecond,
                    sceneStartFrame,
                    sceneDurationFrames,
                    sceneStartFrame,
                    sceneDurationFrames,
                    0,
                    false,
                    curves);
        }

        /**
         * Maps a scene frame coordinate into track-relative elapsed frames {@code [0, trackDurationFrames]}
         * according to {@code trackStartFrame}, {@code trackDurationFrames}, and {@code trackRepeat}.
         *
         * @param sceneFrame scene frame coordinate
         * @return track-relative elapsed frame, or {@code null} when {@code sceneFrame} lies outside
         *         the track's active playback span
         */
        public Double mapTrackRelativeFrame(final double sceneFrame) {
            double rel = sceneFrame - trackStartFrame;
            if (rel < 0.0) {
                return null;
            }
            if (trackDurationFrames > 0) {
                if (rel > trackDurationFrames) {
                    if (!trackRepeat) {
                        return null;
                    }
                    rel = rel % trackDurationFrames;
                    if (rel < 0.0) {
                        rel += trackDurationFrames;
                    }
                } else if (rel == trackDurationFrames && trackRepeat) {
                    rel = 0.0;
                }
            }
            return rel;
        }
    }

    /** Sealed scan source defining the 1D coordinate domain and pose mapping. */
    public sealed interface ScanSource permits ParameterPathSource, AnimationTimelineSource {
        /**
         * Returns the scan mode identifier ({@code "parameter_path"} or {@code "animation"}).
         *
         * @return mode string
         */
        String mode();

        /**
         * Returns the start coordinate of the scanned interval.
         *
         * @return start coordinate
         */
        double rangeStart();

        /**
         * Returns the end coordinate of the scanned interval.
         *
         * @return end coordinate
         */
        double rangeEnd();

        /**
         * Evaluates the parameter override map at coordinate {@code u}.
         *
         * @param u coordinate within {@code [rangeStart(), rangeEnd()]}
         * @return immutable map of parameter ID to float value
         */
        Map<String, Float> poseAt(double u);

        /**
         * Returns the frame number at coordinate {@code u}, or {@code null} in parameter-path mode.
         *
         * @param u coordinate
         * @return frame coordinate or {@code null}
         */
        Double frameAt(double u);

        /**
         * Returns JSON-ready metadata describing the scan source.
         *
         * @return metadata map
         */
        Map<String, Object> metadata();
    }

    /**
     * Parameter-path scan source covering 1-axis, 2-axis linked, or multi-axis vectors.
     *
     * @param axes ordered list of moving parameter IDs
     * @param startParameters start values for all moving parameters
     * @param endParameters end values for all moving parameters
     * @param fixedParameters constant parameter overrides applied to every sample
     * @param singleAxisNativeCoord when {@code true} and {@code axes.size() == 1}, coordinate {@code u}
     *        is the parameter value itself rather than normalized {@code [0, 1]}
     */
    public record ParameterPathSource(
            List<String> axes,
            Map<String, Float> startParameters,
            Map<String, Float> endParameters,
            Map<String, Float> fixedParameters,
            boolean singleAxisNativeCoord)
            implements ScanSource {

        /**
         * Creates a validated parameter-path scan source.
         *
         * @param axes ordered list of moving parameter IDs
         * @param startParameters start values for all moving parameters
         * @param endParameters end values for all moving parameters
         * @param fixedParameters constant parameter overrides applied to every sample
         * @param singleAxisNativeCoord when {@code true} and {@code axes.size() == 1}, coordinate {@code u}
         *        is the parameter value itself rather than normalized {@code [0, 1]}
         */
        public ParameterPathSource {
            axes = List.copyOf(Objects.requireNonNull(axes, "axes"));
            startParameters = Collections.unmodifiableMap(
                    new LinkedHashMap<>(Objects.requireNonNull(startParameters, "startParameters")));
            endParameters = Collections.unmodifiableMap(
                    new LinkedHashMap<>(Objects.requireNonNull(endParameters, "endParameters")));
            fixedParameters = fixedParameters == null
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(fixedParameters));
            if (axes.isEmpty()) {
                throw new IllegalArgumentException("parameter_path requires at least one moving parameter");
            }
            boolean anyDiff = false;
            for (String axis : axes) {
                final Float a = startParameters.get(axis);
                final Float b = endParameters.get(axis);
                if (a == null || b == null || !Float.isFinite(a) || !Float.isFinite(b)) {
                    throw new IllegalArgumentException("start and end values must be finite for parameter: " + axis);
                }
                if (Float.compare(a, b) != 0) {
                    anyDiff = true;
                }
            }
            if (!anyDiff) {
                throw new IllegalArgumentException("parameter_path start and end poses must differ");
            }
            if (singleAxisNativeCoord && axes.size() != 1) {
                throw new IllegalArgumentException("singleAxisNativeCoord requires exactly one axis");
            }
        }

        @Override
        public String mode() {
            return "parameter_path";
        }

        @Override
        public double rangeStart() {
            return singleAxisNativeCoord ? startParameters.get(axes.get(0)) : 0.0;
        }

        @Override
        public double rangeEnd() {
            return singleAxisNativeCoord ? endParameters.get(axes.get(0)) : 1.0;
        }

        @Override
        public Map<String, Float> poseAt(final double u) {
            final Map<String, Float> pose = new LinkedHashMap<>(fixedParameters);
            if (singleAxisNativeCoord) {
                pose.put(axes.get(0), (float) u);
            } else {
                for (String axis : axes) {
                    final double a = startParameters.get(axis);
                    final double b = endParameters.get(axis);
                    pose.put(axis, (float) (a + u * (b - a)));
                }
            }
            return Collections.unmodifiableMap(pose);
        }

        @Override
        public Double frameAt(final double u) {
            return null;
        }

        @Override
        public Map<String, Object> metadata() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("axes", axes);
            out.put("coordinateSpace", singleAxisNativeCoord ? "parameter_value" : "normalized_t");
            out.put("startParameters", toParameterEntries(startParameters));
            out.put("endParameters", toParameterEntries(endParameters));
            out.put("fixedParameters", toParameterEntries(fixedParameters));
            return Map.copyOf(out);
        }
    }

    /**
     * Animation-timeline scan source evaluated offline via {@link AnimationCurveTools} with track
     * timing ({@code trackStartFrame}, {@code trackDurationFrames}, {@code trackInternalOffset},
     * {@code trackRepeat}) and per-attribute fade-in/fade-out blending.
     *
     * @param timeline immutable animation curve snapshot
     * @param startFrame start frame (inclusive)
     * @param endFrame end frame (inclusive, must be strictly greater than {@code startFrame})
     * @param fixedParameters optional constant parameter overrides
     */
    public record AnimationTimelineSource(
            AnimationTimelineSnapshot timeline, double startFrame, double endFrame, Map<String, Float> fixedParameters)
            implements ScanSource {

        /**
         * Creates a validated animation-timeline scan source.
         *
         * @param timeline immutable animation curve snapshot
         * @param startFrame start frame (inclusive)
         * @param endFrame end frame (inclusive, must be strictly greater than {@code startFrame})
         * @param fixedParameters optional constant parameter overrides
         */
        public AnimationTimelineSource {
            Objects.requireNonNull(timeline, "timeline");
            if (!Double.isFinite(startFrame) || !Double.isFinite(endFrame) || startFrame >= endFrame) {
                throw new IllegalArgumentException("animation scan requires finite startFrame < endFrame");
            }
            fixedParameters = fixedParameters == null
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(fixedParameters));
        }

        @Override
        public String mode() {
            return "animation";
        }

        @Override
        public double rangeStart() {
            return startFrame;
        }

        @Override
        public double rangeEnd() {
            return endFrame;
        }

        @Override
        public Map<String, Float> poseAt(final double frame) {
            final Map<String, Float> pose = new LinkedHashMap<>();
            final Double relFrame = timeline.mapTrackRelativeFrame(frame);
            if (relFrame != null) {
                final double curveFrame = relFrame + timeline.trackInternalOffset();
                final double fps = timeline.framesPerSecond();
                for (AnimationParameterCurve curve : timeline.curves()) {
                    final Float raw = curve.evaluateAt(curveFrame);
                    if (raw == null || !Float.isFinite(raw)) {
                        continue;
                    }
                    final double weight = computeFadeWeight(
                            relFrame, timeline.trackDurationFrames(), curve.fadeInMillis(), curve.fadeOutMillis(), fps);
                    final float effective = weight >= 1.0
                            ? raw
                            : (float) (curve.defaultValue() + weight * (raw - curve.defaultValue()));
                    pose.put(curve.parameterId(), effective);
                }
            }
            pose.putAll(fixedParameters);
            return Collections.unmodifiableMap(pose);
        }

        private static double computeFadeWeight(
                final double relFrame,
                final int trackDurationFrames,
                final int fadeInMillis,
                final int fadeOutMillis,
                final double fps) {
            if (fps <= 0.0 || (fadeInMillis <= 0 && fadeOutMillis <= 0)) {
                return 1.0;
            }
            double w = 1.0;
            if (fadeInMillis > 0) {
                final double fadeInFrames = fadeInMillis * fps / 1000.0;
                if (fadeInFrames > 0.0 && relFrame < fadeInFrames) {
                    w = Math.min(w, Math.max(0.0, relFrame / fadeInFrames));
                }
            }
            if (fadeOutMillis > 0 && trackDurationFrames > 0) {
                final double fadeOutFrames = fadeOutMillis * fps / 1000.0;
                final double remaining = trackDurationFrames - relFrame;
                if (fadeOutFrames > 0.0 && remaining < fadeOutFrames) {
                    w = Math.min(w, Math.max(0.0, remaining / fadeOutFrames));
                }
            }
            return w;
        }

        @Override
        public Double frameAt(final double u) {
            return u;
        }

        @Override
        public Map<String, Object> metadata() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("animationName", timeline.animationName());
            out.put("sceneGuid", timeline.sceneGuid());
            out.put("sceneName", timeline.sceneName());
            out.put("trackGuid", timeline.trackGuid());
            out.put("trackName", timeline.trackName());
            out.put("framesPerSecond", timeline.framesPerSecond());
            out.put("startFrame", startFrame);
            out.put("endFrame", endFrame);
            out.put("curveCount", timeline.curves().size());
            out.put("fixedParameters", toParameterEntries(fixedParameters));
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Complete validated scan configuration passed to {@link #scan}.
     *
     * @param source parameter-path or animation-timeline scan source
     * @param targetArtMeshIds optional ArtMesh ID filter
     * @param targetDeformerIds optional Deformer ID filter (expanded to descendants)
     * @param targetPartIds optional Part ID filter (expanded to descendants)
     * @param trackedVertices optional tracked vertex list for midpoint deviation checks
     * @param thresholds quality and deviation thresholds
     * @param initialSamples uniform initial sample count in {@code [2, 256]}
     * @param budget total pose evaluation budget in {@code [2, 1024]}
     * @param minStep minimum interval span before stopping bisection (> 0)
     * @param timeBudgetMs wall-clock budget in milliseconds in {@code [1, 30000]}
     * @param topK maximum worst poses to report in {@code [1, 32]}
     * @param maxWorstTrianglesPerMesh maximum worst triangle indices per problem mesh in {@code [1, 32]}
     */
    public record ScanConfig(
            ScanSource source,
            Set<String> targetArtMeshIds,
            Set<String> targetDeformerIds,
            Set<String> targetPartIds,
            List<TrackedVertexSpec> trackedVertices,
            ScanThresholds thresholds,
            int initialSamples,
            int budget,
            double minStep,
            long timeBudgetMs,
            int topK,
            int maxWorstTrianglesPerMesh) {

        /**
         * Creates a validated scan configuration.
         *
         * @param source parameter-path or animation-timeline scan source
         * @param targetArtMeshIds optional ArtMesh ID filter
         * @param targetDeformerIds optional Deformer ID filter (expanded to descendants)
         * @param targetPartIds optional Part ID filter (expanded to descendants)
         * @param trackedVertices optional tracked vertex list for midpoint deviation checks
         * @param thresholds quality and deviation thresholds
         * @param initialSamples uniform initial sample count in {@code [2, 256]}
         * @param budget total pose evaluation budget in {@code [2, 1024]}
         * @param minStep minimum interval span before stopping bisection (> 0)
         * @param timeBudgetMs wall-clock budget in milliseconds in {@code [1, 30000]}
         * @param topK maximum worst poses to report in {@code [1, 32]}
         * @param maxWorstTrianglesPerMesh maximum worst triangle indices per problem mesh in {@code [1, 32]}
         */
        public ScanConfig {
            Objects.requireNonNull(source, "source");
            targetArtMeshIds = targetArtMeshIds == null ? Set.of() : Set.copyOf(targetArtMeshIds);
            targetDeformerIds = targetDeformerIds == null ? Set.of() : Set.copyOf(targetDeformerIds);
            targetPartIds = targetPartIds == null ? Set.of() : Set.copyOf(targetPartIds);
            trackedVertices = trackedVertices == null ? List.of() : List.copyOf(trackedVertices);
            thresholds = thresholds == null ? ScanThresholds.defaults() : thresholds;
            if (budget < MIN_BUDGET || budget > MAX_BUDGET) {
                throw new IllegalArgumentException("budget must be in [" + MIN_BUDGET + ", " + MAX_BUDGET + "]");
            }
            if (initialSamples < 2 || initialSamples > MAX_INITIAL_SAMPLES) {
                throw new IllegalArgumentException("initialSamples must be in [2, " + MAX_INITIAL_SAMPLES + "]");
            }
            if (!Double.isFinite(minStep) || minStep <= 0.0) {
                throw new IllegalArgumentException("minStep must be positive and finite");
            }
            if (timeBudgetMs < 1 || timeBudgetMs > MAX_TIME_BUDGET_MS) {
                throw new IllegalArgumentException("timeBudgetMs must be in [1, " + MAX_TIME_BUDGET_MS + "]");
            }
            if (topK < 1 || topK > MAX_TOP_K) {
                throw new IllegalArgumentException("topK must be in [1, " + MAX_TOP_K + "]");
            }
            if (maxWorstTrianglesPerMesh < 1 || maxWorstTrianglesPerMesh > MAX_WORST_TRIANGLES_PER_MESH) {
                throw new IllegalArgumentException(
                        "maxWorstTrianglesPerMesh must be in [1, " + MAX_WORST_TRIANGLES_PER_MESH + "]");
            }
        }
    }

    /**
     * Summary of one interval whose severity met or exceeded {@code 1.0}.
     *
     * @param start interval left coordinate
     * @param end interval right coordinate
     * @param severity combined severity score for this interval
     * @param flippedTriangles maximum flipped triangle count at interval endpoints
     * @param degenerateTriangles maximum degenerate triangle count at interval endpoints
     * @param maxEdgeStretch maximum edge stretch ratio at interval endpoints
     * @param midpointDeviation tracked-vertex midpoint deviation observed for this interval
     */
    public record IntervalSummary(
            double start,
            double end,
            double severity,
            int flippedTriangles,
            int degenerateTriangles,
            double maxEdgeStretch,
            double midpointDeviation) {

        /**
         * Converts this interval summary to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("start", start);
            out.put("end", end);
            out.put("severity", severity);
            out.put("flippedTriangles", flippedTriangles);
            out.put("degenerateTriangles", degenerateTriangles);
            out.put("maxEdgeStretch", maxEdgeStretch);
            out.put("midpointDeviation", midpointDeviation);
            return Map.copyOf(out);
        }
    }

    /**
     * Structured diagnostic report for one evaluated worst pose.
     *
     * @param rank 1-based rank among worst poses
     * @param coordinate scan coordinate
     * @param frame animation frame coordinate, or {@code null} in parameter-path mode
     * @param parameters parameter values evaluated at this pose
     * @param severity total severity score
     * @param flippedTriangles total flipped triangles across target meshes
     * @param degenerateTriangles total degenerate triangles across target meshes
     * @param maxEdgeStretch maximum edge stretch across target meshes
     * @param maxStrain maximum normalized strain across target meshes
     * @param minAngleDegrees minimum interior angle across target meshes
     * @param maxAspectRatio maximum finite aspect ratio across target meshes
     * @param midpointDeviation maximum tracked-vertex midpoint deviation at this pose
     * @param worstTrackedVertex worst tracked vertex deviation details, or {@code null}
     * @param problemMeshes list of problem ArtMeshes at this pose
     */
    public record PoseReport(
            int rank,
            double coordinate,
            Double frame,
            Map<String, Float> parameters,
            double severity,
            int flippedTriangles,
            int degenerateTriangles,
            double maxEdgeStretch,
            double maxStrain,
            double minAngleDegrees,
            double maxAspectRatio,
            double midpointDeviation,
            TrackedVertexDeviation worstTrackedVertex,
            List<McpEvaluatedMeshQuality.MeshQualityReport> problemMeshes) {

        /**
         * Creates an immutable pose diagnostic report.
         *
         * @param rank 1-based rank among worst poses
         * @param coordinate scan coordinate
         * @param frame animation frame coordinate, or {@code null} in parameter-path mode
         * @param parameters parameter values evaluated at this pose
         * @param severity total severity score
         * @param flippedTriangles total flipped triangles across target meshes
         * @param degenerateTriangles total degenerate triangles across target meshes
         * @param maxEdgeStretch maximum edge stretch across target meshes
         * @param maxStrain maximum normalized strain across target meshes
         * @param minAngleDegrees minimum interior angle across target meshes
         * @param maxAspectRatio maximum finite aspect ratio across target meshes
         * @param midpointDeviation maximum tracked-vertex midpoint deviation at this pose
         * @param worstTrackedVertex worst tracked vertex deviation details, or {@code null}
         * @param problemMeshes list of problem ArtMeshes at this pose
         */
        public PoseReport {
            parameters = Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
            problemMeshes = problemMeshes == null ? List.of() : List.copyOf(problemMeshes);
        }

        /**
         * Converts this pose report to a JSON-ready map.
         *
         * @return immutable map representation
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("rank", rank);
            out.put("coordinate", coordinate);
            out.put("frame", frame);
            out.put("parameters", toParameterEntries(parameters));
            out.put("severity", severity);
            out.put("flippedTriangles", flippedTriangles);
            out.put("degenerateTriangles", degenerateTriangles);
            out.put("maxEdgeStretch", maxEdgeStretch);
            out.put("maxStrain", maxStrain);
            out.put("minAngleDegrees", minAngleDegrees);
            out.put("maxAspectRatio", maxAspectRatio);
            out.put("midpointDeviation", midpointDeviation);
            out.put("worstTrackedVertex", worstTrackedVertex == null ? null : worstTrackedVertex.toMap());
            out.put(
                    "problemMeshes",
                    problemMeshes.stream()
                            .map(McpEvaluatedMeshQuality.MeshQualityReport::toMap)
                            .toList());
            return Collections.unmodifiableMap(out);
        }
    }

    /**
     * Complete structured output of an adaptive interval scan.
     *
     * @param mode scan mode ({@code "parameter_path"} or {@code "animation"})
     * @param scanSource scan source metadata
     * @param stopReason deterministic termination reason
     * @param evaluatedSamples total poses evaluated
     * @param initialSamples uniform initial samples evaluated
     * @param refinedSamples bisection midpoint samples evaluated
     * @param budget configured sample budget
     * @param minStep configured minimum interval span
     * @param timeBudgetMs configured wall-clock budget in ms
     * @param elapsedMs elapsed wall-clock time in ms
     * @param thresholds effective thresholds
     * @param targetMeshCount number of target ArtMeshes scanned
     * @param trackedVertexCount total number of tracked vertices
     * @param totalFlaggedIntervals total intervals observed with severity >= 1.0
     * @param worstSeverity highest pose severity observed
     * @param maxFlippedTriangles highest flipped triangle count observed
     * @param maxDegenerateTriangles highest degenerate triangle count observed
     * @param maxEdgeStretch highest edge stretch ratio observed
     * @param maxMidpointDeviation highest tracked-vertex midpoint deviation observed
     * @param minAngleDegrees lowest interior angle observed across evaluated poses
     * @param maxAspectRatio highest aspect ratio observed across evaluated poses
     * @param flaggedIntervals bounded top flagged intervals
     * @param worstPoses top-K worst poses sorted by severity descending
     */
    public record ScanReport(
            String mode,
            Map<String, Object> scanSource,
            StopReason stopReason,
            int evaluatedSamples,
            int initialSamples,
            int refinedSamples,
            int budget,
            double minStep,
            long timeBudgetMs,
            long elapsedMs,
            ScanThresholds thresholds,
            int targetMeshCount,
            int trackedVertexCount,
            int totalFlaggedIntervals,
            double worstSeverity,
            int maxFlippedTriangles,
            int maxDegenerateTriangles,
            double maxEdgeStretch,
            double maxMidpointDeviation,
            double minAngleDegrees,
            double maxAspectRatio,
            List<IntervalSummary> flaggedIntervals,
            List<PoseReport> worstPoses) {

        /**
         * Creates an immutable scan report.
         *
         * @param mode scan mode ({@code "parameter_path"} or {@code "animation"})
         * @param scanSource scan source metadata
         * @param stopReason deterministic termination reason
         * @param evaluatedSamples total poses evaluated
         * @param initialSamples uniform initial samples evaluated
         * @param refinedSamples bisection midpoint samples evaluated
         * @param budget configured sample budget
         * @param minStep configured minimum interval span
         * @param timeBudgetMs configured wall-clock budget in ms
         * @param elapsedMs elapsed wall-clock time in ms
         * @param thresholds effective thresholds
         * @param targetMeshCount number of target ArtMeshes scanned
         * @param trackedVertexCount total number of tracked vertices
         * @param totalFlaggedIntervals total intervals observed with severity >= 1.0
         * @param worstSeverity highest pose severity observed
         * @param maxFlippedTriangles highest flipped triangle count observed
         * @param maxDegenerateTriangles highest degenerate triangle count observed
         * @param maxEdgeStretch highest edge stretch ratio observed
         * @param maxMidpointDeviation highest tracked-vertex midpoint deviation observed
         * @param minAngleDegrees lowest interior angle observed across evaluated poses
         * @param maxAspectRatio highest aspect ratio observed across evaluated poses
         * @param flaggedIntervals bounded top flagged intervals
         * @param worstPoses top-K worst poses sorted by severity descending
         */
        public ScanReport {
            scanSource = Collections.unmodifiableMap(new LinkedHashMap<>(scanSource));
            flaggedIntervals = flaggedIntervals == null ? List.of() : List.copyOf(flaggedIntervals);
            worstPoses = worstPoses == null ? List.of() : List.copyOf(worstPoses);
        }
    }

    /**
     * Executes a raster-free adaptive interval scan on an immutable model snapshot.
     *
     * @param snapshot immutable model pose snapshot captured on the UI thread
     * @param config validated scan configuration
     * @param isCancelled cooperative cancellation predicate (checked before every pose evaluation)
     * @param clockNanos monotonic nanosecond clock supplier (e.g. {@link System#nanoTime})
     * @return structured scan report with deterministic {@link StopReason}
     */
    public static ScanReport scan(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final ScanConfig config,
            final BooleanSupplier isCancelled,
            final LongSupplier clockNanos) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(config, "config");
        final BooleanSupplier cancelCheck = isCancelled == null ? () -> false : isCancelled;
        final LongSupplier clock = clockNanos == null ? System::nanoTime : clockNanos;
        final long startNanos = clock.getAsLong();
        final long timeBudgetNanos = config.timeBudgetMs() * 1_000_000L;

        // Validate parameter references against the snapshot.
        validateSourceParameters(snapshot, config.source());

        // Resolve target ArtMesh IDs and tracked vertices.
        final Set<String> targetMeshIds = resolveTargetMeshIds(snapshot, config);
        final int totalTrackedVertices = validateTrackedVertices(snapshot, config.trackedVertices());
        final Set<String> trackedObjectIds =
                config.trackedVertices().isEmpty() ? Set.of() : collectTrackedIds(config.trackedVertices());
        final Set<String> requiredRootMeshIds;
        if (trackedObjectIds.isEmpty()) {
            requiredRootMeshIds = targetMeshIds;
        } else {
            final Set<String> union = new HashSet<>(targetMeshIds.size() + trackedObjectIds.size());
            union.addAll(targetMeshIds);
            union.addAll(trackedObjectIds);
            requiredRootMeshIds = union;
        }

        // Compile pruned geometry-only snapshot once and evaluate default-pose rest positions once.
        final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiled =
                McpSoftwarePoseEvaluator.compileGeometry(snapshot, requiredRootMeshIds);
        final Map<String, float[]> restPositionsById = computeRestPositions(snapshot, compiled, targetMeshIds);

        final int effectiveInitial = config.trackedVertices().isEmpty()
                ? Math.min(config.budget(), config.initialSamples())
                : Math.min(config.budget(), Math.max(3, config.initialSamples()));

        final List<EvaluatedSample> initialGrid = new ArrayList<>(effectiveInitial);
        final List<EvaluatedSample> allSamples = new ArrayList<>(Math.min(config.budget(), effectiveInitial * 2));
        StopReason stopReason = null;

        final double rangeStart = config.source().rangeStart();
        final double rangeEnd = config.source().rangeEnd();

        // 1. Evaluate uniform initial samples.
        for (int i = 0; i < effectiveInitial; i++) {
            if (cancelCheck.getAsBoolean()) {
                stopReason = StopReason.CANCELLED;
                break;
            }
            if (elapsedNanos(clock, startNanos) >= timeBudgetNanos) {
                stopReason = StopReason.TIME_BUDGET_EXCEEDED;
                break;
            }
            final double u = (effectiveInitial == 1)
                    ? rangeStart
                    : (i == effectiveInitial - 1
                            ? rangeEnd
                            : rangeStart + (rangeEnd - rangeStart) * ((double) i / (double) (effectiveInitial - 1)));
            final EvaluatedSample sample =
                    evaluateSample(compiled, restPositionsById, targetMeshIds, trackedObjectIds, config, u);
            initialGrid.add(sample);
            allSamples.add(sample);
        }

        // 2. Compute tracked-vertex linearity deviation on interior points of the initial grid.
        final double[] initialIntervalDeviation = new double[Math.max(0, initialGrid.size() - 1)];
        if (!config.trackedVertices().isEmpty() && initialGrid.size() >= 3) {
            for (int i = 1; i < initialGrid.size() - 1; i++) {
                final EvaluatedSample prev = initialGrid.get(i - 1);
                final EvaluatedSample curr = initialGrid.get(i);
                final EvaluatedSample next = initialGrid.get(i + 1);
                final double span = next.coordinate - prev.coordinate;
                final double alpha = Math.abs(span) > 0.0 ? (curr.coordinate - prev.coordinate) / span : 0.5;
                final TrackedVertexDeviation dev = computeTrackedDeviation(prev, next, curr, alpha);
                if (dev != null) {
                    curr.recordDeviation(dev, config.thresholds().maxMidpointDeviation());
                    if (dev.deviation() > initialIntervalDeviation[i - 1]) {
                        initialIntervalDeviation[i - 1] = dev.deviation();
                    }
                    if (dev.deviation() > initialIntervalDeviation[i]) {
                        initialIntervalDeviation[i] = dev.deviation();
                    }
                }
            }
        }

        // 3. Seed max-severity priority heap with adjacent initial intervals that exceed threshold.
        final PriorityQueue<ScoredInterval> heap =
                new PriorityQueue<>(Comparator.comparingDouble(ScoredInterval::severity)
                        .reversed()
                        .thenComparingDouble(iv -> iv.left.coordinate));
        final List<IntervalSummary> observedFlagged = new ArrayList<>();
        int totalFlaggedIntervals = 0;

        if (stopReason == null) {
            for (int i = 0; i + 1 < initialGrid.size(); i++) {
                final ScoredInterval interval = scoreInterval(
                        initialGrid.get(i), initialGrid.get(i + 1), initialIntervalDeviation[i], config.thresholds());
                if (interval.severity() >= SEVERITY_SUBDIVIDE_THRESHOLD) {
                    heap.add(interval);
                    totalFlaggedIntervals++;
                    observedFlagged.add(interval.toSummary());
                }
            }
        }

        // 4. Max-severity priority-heap adaptive bisection loop.
        int refinedCount = 0;
        boolean minStepSkipped = false;
        while (stopReason == null && !heap.isEmpty()) {
            if (cancelCheck.getAsBoolean()) {
                stopReason = StopReason.CANCELLED;
                break;
            }
            if (elapsedNanos(clock, startNanos) >= timeBudgetNanos) {
                stopReason = StopReason.TIME_BUDGET_EXCEEDED;
                break;
            }
            if (allSamples.size() >= config.budget()) {
                stopReason = StopReason.BUDGET_EXHAUSTED;
                break;
            }
            final ScoredInterval top = heap.poll();
            final double span = Math.abs(top.right.coordinate - top.left.coordinate);
            if (span <= config.minStep()) {
                minStepSkipped = true;
                continue;
            }
            final double midU = 0.5 * (top.left.coordinate + top.right.coordinate);
            final EvaluatedSample mid =
                    evaluateSample(compiled, restPositionsById, targetMeshIds, trackedObjectIds, config, midU);
            allSamples.add(mid);
            refinedCount++;

            double midDeviation = 0.0;
            if (!config.trackedVertices().isEmpty()) {
                final TrackedVertexDeviation dev = computeTrackedDeviation(top.left, top.right, mid, 0.5);
                if (dev != null) {
                    mid.recordDeviation(dev, config.thresholds().maxMidpointDeviation());
                    midDeviation = dev.deviation();
                }
            }

            final ScoredInterval leftChild = scoreInterval(top.left, mid, midDeviation, config.thresholds());
            if (leftChild.severity() >= SEVERITY_SUBDIVIDE_THRESHOLD) {
                heap.add(leftChild);
                totalFlaggedIntervals++;
                observedFlagged.add(leftChild.toSummary());
            }
            final ScoredInterval rightChild = scoreInterval(mid, top.right, midDeviation, config.thresholds());
            if (rightChild.severity() >= SEVERITY_SUBDIVIDE_THRESHOLD) {
                heap.add(rightChild);
                totalFlaggedIntervals++;
                observedFlagged.add(rightChild.toSummary());
            }
        }

        if (stopReason == null) {
            stopReason = minStepSkipped ? StopReason.MIN_STEP_REACHED : StopReason.CONVERGED;
        }

        // 5. Assemble summary, top flagged intervals, and top-K worst poses.
        double worstSeverity = 0.0;
        int maxFlipped = 0;
        int maxDegenerate = 0;
        double maxStretch = 1.0;
        double maxMidpointDeviation = 0.0;
        double minAngle = FULL_ANGLE_DEGREES;
        double maxAspect = 1.0;
        boolean anyEvaluatedTriangle = false;

        for (EvaluatedSample s : allSamples) {
            if (s.totalSeverity > worstSeverity) {
                worstSeverity = s.totalSeverity;
            }
            if (s.flippedTriangles > maxFlipped) {
                maxFlipped = s.flippedTriangles;
            }
            if (s.degenerateTriangles > maxDegenerate) {
                maxDegenerate = s.degenerateTriangles;
            }
            if (s.maxEdgeStretch > maxStretch) {
                maxStretch = s.maxEdgeStretch;
            }
            if (s.midpointDeviation > maxMidpointDeviation) {
                maxMidpointDeviation = s.midpointDeviation;
            }
            if (s.evaluatedTriangles > 0) {
                anyEvaluatedTriangle = true;
                if (s.minAngleDegrees < minAngle) {
                    minAngle = s.minAngleDegrees;
                }
                if (s.maxAspectRatio > maxAspect) {
                    maxAspect = s.maxAspectRatio;
                }
            }
        }
        if (!anyEvaluatedTriangle) {
            minAngle = FULL_ANGLE_DEGREES;
        }

        observedFlagged.sort(Comparator.comparingDouble(IntervalSummary::severity)
                .reversed()
                .thenComparingDouble(IntervalSummary::start));
        final List<IntervalSummary> topIntervals = observedFlagged.size() <= MAX_FLAGGED_INTERVALS
                ? List.copyOf(observedFlagged)
                : List.copyOf(observedFlagged.subList(0, MAX_FLAGGED_INTERVALS));

        final List<EvaluatedSample> rankedSamples = new ArrayList<>(allSamples);
        rankedSamples.sort(Comparator.comparingDouble((EvaluatedSample s) -> s.totalSeverity)
                .reversed()
                .thenComparing(Comparator.comparingDouble((EvaluatedSample s) -> s.maxEdgeStretch)
                        .reversed())
                .thenComparingDouble(s -> s.coordinate));
        final int k = Math.min(config.topK(), rankedSamples.size());
        final List<PoseReport> worstPoses = new ArrayList<>(k);
        for (int i = 0; i < k; i++) {
            final EvaluatedSample s = rankedSamples.get(i);
            worstPoses.add(new PoseReport(
                    i + 1,
                    s.coordinate,
                    config.source().frameAt(s.coordinate),
                    s.parameters,
                    s.totalSeverity,
                    s.flippedTriangles,
                    s.degenerateTriangles,
                    s.maxEdgeStretch,
                    s.maxStrain,
                    s.minAngleDegrees,
                    s.maxAspectRatio,
                    s.midpointDeviation,
                    s.worstTrackedVertex,
                    s.problemMeshes));
        }

        final long elapsedMs = Math.max(0L, Math.round(elapsedNanos(clock, startNanos) / NANOS_PER_MILLI));
        return new ScanReport(
                config.source().mode(),
                config.source().metadata(),
                stopReason,
                allSamples.size(),
                initialGrid.size(),
                refinedCount,
                config.budget(),
                config.minStep(),
                config.timeBudgetMs(),
                elapsedMs,
                config.thresholds(),
                targetMeshIds.size(),
                totalTrackedVertices,
                totalFlaggedIntervals,
                worstSeverity,
                maxFlipped,
                maxDegenerate,
                maxStretch,
                maxMidpointDeviation,
                minAngle,
                maxAspect,
                topIntervals,
                worstPoses);
    }

    private static long elapsedNanos(final LongSupplier clock, final long startNanos) {
        return Math.max(0L, clock.getAsLong() - startNanos);
    }

    private static void validateSourceParameters(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final ScanSource source) {
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> params = snapshot.parametersById();
        if (source instanceof ParameterPathSource path) {
            for (String axis : path.axes()) {
                if (!params.containsKey(axis)) {
                    throw new NoSuchElementException("Unknown parameter: " + axis);
                }
            }
            for (String fixedKey : path.fixedParameters().keySet()) {
                if (!params.containsKey(fixedKey)) {
                    throw new NoSuchElementException("Unknown fixed parameter: " + fixedKey);
                }
            }
        } else if (source instanceof AnimationTimelineSource anim) {
            for (String fixedKey : anim.fixedParameters().keySet()) {
                if (!params.containsKey(fixedKey)) {
                    throw new NoSuchElementException("Unknown fixed parameter: " + fixedKey);
                }
            }
        }
    }

    private static Set<String> resolveTargetMeshIds(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final ScanConfig config) {
        final Set<String> allDrawableIds = new HashSet<>(snapshot.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode drawable : snapshot.drawables()) {
            allDrawableIds.add(drawable.id());
        }
        for (String artMeshId : config.targetArtMeshIds()) {
            if (!allDrawableIds.contains(artMeshId)) {
                throw new NoSuchElementException("Unknown ArtMesh: " + artMeshId);
            }
        }
        for (String deformerId : config.targetDeformerIds()) {
            if (!snapshot.deformersById().containsKey(deformerId)) {
                throw new NoSuchElementException("Unknown Deformer: " + deformerId);
            }
        }
        for (String partId : config.targetPartIds()) {
            if (!snapshot.partsById().containsKey(partId)) {
                throw new NoSuchElementException("Unknown Part: " + partId);
            }
        }

        final boolean hasFilter = !config.targetArtMeshIds().isEmpty()
                || !config.targetDeformerIds().isEmpty()
                || !config.targetPartIds().isEmpty();
        final Set<String> expandedDeformers = expandDeformers(snapshot, config.targetDeformerIds());
        final Set<String> expandedParts = expandParts(snapshot, config.targetPartIds());

        final Set<String> matched = new HashSet<>();
        for (McpSoftwarePoseEvaluator.DrawableNode drawable : snapshot.drawables()) {
            if (!drawable.visibleInHierarchy()) {
                continue;
            }
            if (!hasFilter) {
                matched.add(drawable.id());
                continue;
            }
            if (config.targetArtMeshIds().contains(drawable.id())
                    || (drawable.parentDeformerId() != null && expandedDeformers.contains(drawable.parentDeformerId()))
                    || (drawable.parentPartId() != null && expandedParts.contains(drawable.parentPartId()))) {
                matched.add(drawable.id());
            }
        }
        if (matched.isEmpty()) {
            throw new IllegalArgumentException(
                    hasFilter
                            ? "Target filter resolved to 0 visible ArtMeshes (hidden ArtMeshes are excluded)"
                            : "Model has 0 visible ArtMeshes to scan");
        }
        return Set.copyOf(matched);
    }

    private static Set<String> expandDeformers(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final Set<String> roots) {
        if (roots.isEmpty()) {
            return Set.of();
        }
        final Map<String, List<String>> children = new HashMap<>();
        for (McpSoftwarePoseEvaluator.DeformerNode node :
                snapshot.deformersById().values()) {
            if (node.parentDeformerId() != null) {
                children.computeIfAbsent(node.parentDeformerId(), k -> new ArrayList<>())
                        .add(node.id());
            }
        }
        final Set<String> visited = new HashSet<>(roots);
        final ArrayDeque<String> queue = new ArrayDeque<>(roots);
        while (!queue.isEmpty()) {
            final String cur = queue.poll();
            for (String child : children.getOrDefault(cur, List.of())) {
                if (visited.add(child)) {
                    queue.add(child);
                }
            }
        }
        return visited;
    }

    private static Set<String> expandParts(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final Set<String> roots) {
        if (roots.isEmpty()) {
            return Set.of();
        }
        final Map<String, List<String>> children = new HashMap<>();
        for (McpSoftwarePoseEvaluator.PartNode node : snapshot.partsById().values()) {
            if (node.parentPartId() != null) {
                children.computeIfAbsent(node.parentPartId(), k -> new ArrayList<>())
                        .add(node.id());
            }
        }
        final Set<String> visited = new HashSet<>(roots);
        final ArrayDeque<String> queue = new ArrayDeque<>(roots);
        while (!queue.isEmpty()) {
            final String cur = queue.poll();
            for (String child : children.getOrDefault(cur, List.of())) {
                if (visited.add(child)) {
                    queue.add(child);
                }
            }
        }
        return visited;
    }

    private static int validateTrackedVertices(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final List<TrackedVertexSpec> trackedVertices) {
        if (trackedVertices.isEmpty()) {
            return 0;
        }
        final Map<String, McpSoftwarePoseEvaluator.DrawableNode> byId = new HashMap<>();
        for (McpSoftwarePoseEvaluator.DrawableNode node : snapshot.drawables()) {
            byId.put(node.id(), node);
        }
        int total = 0;
        for (TrackedVertexSpec spec : trackedVertices) {
            final McpSoftwarePoseEvaluator.DrawableNode node = byId.get(spec.objectId());
            if (node == null) {
                throw new NoSuchElementException("Unknown tracked ArtMesh: " + spec.objectId());
            }
            final int vertexCount = vertexCountOf(node);
            for (int index : spec.vertexIndices()) {
                if (index < 0 || index >= vertexCount) {
                    throw new IllegalArgumentException("Tracked vertex index "
                            + index
                            + " out of bounds for ArtMesh "
                            + spec.objectId()
                            + " (vertexCount="
                            + vertexCount
                            + ")");
                }
                total++;
            }
        }
        return total;
    }

    private static int vertexCountOf(final McpSoftwarePoseEvaluator.DrawableNode node) {
        if (node.baselinePositions() != null && node.baselinePositions().length >= 2) {
            return node.baselinePositions().length / 2;
        }
        if (node.authoringSnapshot() != null && node.authoringSnapshot().sourceGeometry() != null) {
            return node.authoringSnapshot().sourceGeometry().positions().size();
        }
        return 0;
    }

    /**
     * Evaluates default-parameter rest positions once per scan. Unlike {@code turboism.render.inspect}
     * (which computes strain against stored authoring source positions), interval scanning uses the
     * evaluated default-parameter pose so resting deformer transforms do not produce baseline false
     * positives, falling back to authoring source or baseline positions when unavailable.
     */
    private static Map<String, float[]> computeRestPositions(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiled,
            final Set<String> targetMeshIds) {
        final Map<String, Float> defaultPose = new LinkedHashMap<>();
        for (McpSoftwarePoseEvaluator.ParameterSpec spec :
                snapshot.parametersById().values()) {
            defaultPose.put(spec.id(), spec.defaultValue());
        }
        final List<McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> defaultMeshes =
                McpSoftwarePoseEvaluator.evaluateGeometry(compiled, defaultPose);
        final Map<String, float[]> restById = new HashMap<>(defaultMeshes.size());
        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh mesh : defaultMeshes) {
            if (targetMeshIds.contains(mesh.id()) && mesh.positions() != null && mesh.positions().length >= 6) {
                restById.put(mesh.id(), mesh.positions());
            }
        }
        for (McpSoftwarePoseEvaluator.DrawableNode node : snapshot.drawables()) {
            if (!targetMeshIds.contains(node.id()) || restById.containsKey(node.id())) {
                continue;
            }
            if (node.authoringSnapshot() != null
                    && node.authoringSnapshot().sourceGeometry() != null
                    && !node.authoringSnapshot().sourceGeometry().positions().isEmpty()) {
                final List<Point2> pts =
                        node.authoringSnapshot().sourceGeometry().positions();
                final float[] arr = new float[pts.size() * 2];
                for (int i = 0; i < pts.size(); i++) {
                    arr[i * 2] = pts.get(i).x();
                    arr[i * 2 + 1] = pts.get(i).y();
                }
                restById.put(node.id(), arr);
            } else if (node.baselinePositions() != null && node.baselinePositions().length >= 6) {
                restById.put(node.id(), node.baselinePositions());
            }
        }
        return restById;
    }

    private static EvaluatedSample evaluateSample(
            final McpSoftwarePoseEvaluator.CompiledGeometrySnapshot compiled,
            final Map<String, float[]> restPositionsById,
            final Set<String> targetMeshIds,
            final Set<String> trackedObjectIds,
            final ScanConfig config,
            final double coordinate) {
        final Map<String, Float> poseValues = config.source().poseAt(coordinate);
        final List<McpSoftwarePoseEvaluator.EvaluatedGeometryMesh> evaluatedMeshes =
                McpSoftwarePoseEvaluator.evaluateGeometry(compiled, poseValues);

        int totalEvaluatedTriangles = 0;
        int totalFlipped = 0;
        int totalDegenerate = 0;
        double maxStretch = 1.0;
        double maxStrain = 0.0;
        double minAngle = FULL_ANGLE_DEGREES;
        double maxAspect = 1.0;
        final List<McpEvaluatedMeshQuality.MeshQualityReport> problemMeshes = new ArrayList<>();

        final Map<String, float[]> trackedMeshPositions =
                trackedObjectIds.isEmpty() ? Map.of() : new HashMap<>(trackedObjectIds.size());

        for (McpSoftwarePoseEvaluator.EvaluatedGeometryMesh mesh : evaluatedMeshes) {
            if (trackedObjectIds.contains(mesh.id()) && mesh.positions() != null) {
                trackedMeshPositions.put(mesh.id(), mesh.positions());
            }
            if (!targetMeshIds.contains(mesh.id())) {
                continue;
            }
            final float[] restPos = restPositionsById.get(mesh.id());
            if (restPos == null) {
                continue;
            }
            final McpEvaluatedMeshQuality.MeshQualityReport report = McpEvaluatedMeshQuality.evaluateMesh(
                    mesh.id(),
                    mesh.name(),
                    mesh.positions(),
                    restPos,
                    mesh.indices(),
                    config.thresholds().meshQuality(),
                    config.maxWorstTrianglesPerMesh(),
                    null);
            totalEvaluatedTriangles += report.evaluatedTriangleCount();
            totalFlipped += report.flippedTriangles();
            totalDegenerate += report.degenerateTriangles();
            if (report.evaluatedTriangleCount() > 0) {
                if (report.maxEdgeStretch() > maxStretch) {
                    maxStretch = report.maxEdgeStretch();
                }
                if (report.maxStrain() > maxStrain) {
                    maxStrain = report.maxStrain();
                }
                if (report.minAngleDegrees() < minAngle) {
                    minAngle = report.minAngleDegrees();
                }
                if (report.maxAspectRatio() > maxAspect) {
                    maxAspect = report.maxAspectRatio();
                }
            }
            if (report.hasProblem(config.thresholds().meshQuality())) {
                problemMeshes.add(report);
            }
        }

        problemMeshes.sort(Comparator.comparingInt(McpEvaluatedMeshQuality.MeshQualityReport::flippedTriangles)
                .reversed()
                .thenComparing(Comparator.comparingInt(McpEvaluatedMeshQuality.MeshQualityReport::degenerateTriangles)
                        .reversed())
                .thenComparing(Comparator.comparingDouble(McpEvaluatedMeshQuality.MeshQualityReport::maxEdgeStretch)
                        .reversed())
                .thenComparing(McpEvaluatedMeshQuality.MeshQualityReport::artMeshId));

        final double stretchThreshold = config.thresholds().meshQuality().maxEdgeStretch();
        final double stretchScore = maxStretch > stretchThreshold ? (maxStretch / stretchThreshold) : 0.0;
        final double minAngleThreshold = config.thresholds().meshQuality().minAngleDegrees();
        final double rawAngleScore =
                totalEvaluatedTriangles > 0 && minAngleThreshold > 0.0 && minAngle < minAngleThreshold
                        ? Math.min(2.0, minAngleThreshold / Math.max(0.1, minAngle))
                        : 0.0;
        final double maxAspectThreshold = config.thresholds().meshQuality().maxAspectRatio();
        final double rawAspectScore = totalEvaluatedTriangles > 0 && maxAspect > maxAspectThreshold
                ? Math.min(2.0, maxAspect / maxAspectThreshold)
                : 0.0;
        final double angleScore = (totalFlipped == 0 && totalDegenerate == 0) ? rawAngleScore : 0.0;
        final double aspectScore = (totalFlipped == 0 && totalDegenerate == 0) ? rawAspectScore : 0.0;
        final double poseSeverity = totalFlipped * FLIP_SEVERITY_WEIGHT
                + totalDegenerate * DEGENERATE_SEVERITY_WEIGHT
                + stretchScore
                + angleScore
                + aspectScore;

        final Map<TrackedKey, float[]> trackedCoords =
                extractTrackedCoords(config.trackedVertices(), trackedMeshPositions);

        return new EvaluatedSample(
                coordinate,
                poseValues,
                totalEvaluatedTriangles,
                totalFlipped,
                totalDegenerate,
                maxStretch,
                maxStrain,
                totalEvaluatedTriangles > 0 ? minAngle : FULL_ANGLE_DEGREES,
                maxAspect,
                poseSeverity,
                List.copyOf(problemMeshes),
                trackedCoords);
    }

    private static Set<String> collectTrackedIds(final List<TrackedVertexSpec> specs) {
        final Set<String> ids = new HashSet<>(specs.size());
        for (TrackedVertexSpec spec : specs) {
            ids.add(spec.objectId());
        }
        return ids;
    }

    private static Map<TrackedKey, float[]> extractTrackedCoords(
            final List<TrackedVertexSpec> specs, final Map<String, float[]> positionsByMeshId) {
        if (specs.isEmpty()) {
            return Map.of();
        }
        final Map<TrackedKey, float[]> out = new LinkedHashMap<>();
        for (TrackedVertexSpec spec : specs) {
            final float[] pos = positionsByMeshId.get(spec.objectId());
            if (pos == null) {
                continue;
            }
            for (int vertexIndex : spec.vertexIndices()) {
                if (vertexIndex * 2 + 1 < pos.length) {
                    out.put(
                            new TrackedKey(spec.objectId(), vertexIndex),
                            new float[] {pos[vertexIndex * 2], pos[vertexIndex * 2 + 1]});
                }
            }
        }
        return out;
    }

    private static TrackedVertexDeviation computeTrackedDeviation(
            final EvaluatedSample left, final EvaluatedSample right, final EvaluatedSample mid, final double alpha) {
        TrackedVertexDeviation worst = null;
        for (Map.Entry<TrackedKey, float[]> entry : mid.trackedCoords.entrySet()) {
            final TrackedKey key = entry.getKey();
            final float[] pLeft = left.trackedCoords.get(key);
            final float[] pRight = right.trackedCoords.get(key);
            if (pLeft == null || pRight == null) {
                continue;
            }
            final float[] pMid = entry.getValue();
            final double expectedX = pLeft[0] + alpha * (pRight[0] - pLeft[0]);
            final double expectedY = pLeft[1] + alpha * (pRight[1] - pLeft[1]);
            final double dev = Math.hypot(pMid[0] - expectedX, pMid[1] - expectedY);
            if (Double.isFinite(dev) && (worst == null || dev > worst.deviation())) {
                worst = new TrackedVertexDeviation(
                        key.objectId(), key.vertexIndex(), dev, pMid[0], pMid[1], expectedX, expectedY);
            }
        }
        return worst;
    }

    private static ScoredInterval scoreInterval(
            final EvaluatedSample left,
            final EvaluatedSample right,
            final double intervalDeviation,
            final ScanThresholds thresholds) {
        final double endpointSeverity = Math.max(left.poseSeverity, right.poseSeverity);
        final double devThreshold = thresholds.maxMidpointDeviation();
        final double deviationScore = intervalDeviation >= devThreshold ? (intervalDeviation / devThreshold) : 0.0;
        final double totalSeverity = endpointSeverity + deviationScore;
        return new ScoredInterval(
                left,
                right,
                totalSeverity,
                Math.max(left.flippedTriangles, right.flippedTriangles),
                Math.max(left.degenerateTriangles, right.degenerateTriangles),
                Math.max(left.maxEdgeStretch, right.maxEdgeStretch),
                intervalDeviation);
    }

    private static List<Map<String, Object>> toParameterEntries(final Map<String, Float> floats) {
        final List<Map<String, Object>> out = new ArrayList<>(floats.size());
        floats.forEach((k, v) -> out.add(Map.of("parameterId", k, "value", v == null ? 0.0 : v.doubleValue())));
        return List.copyOf(out);
    }

    private record TrackedKey(String objectId, int vertexIndex) {}

    private record ScoredInterval(
            EvaluatedSample left,
            EvaluatedSample right,
            double severity,
            int flippedTriangles,
            int degenerateTriangles,
            double maxEdgeStretch,
            double midpointDeviation) {
        IntervalSummary toSummary() {
            return new IntervalSummary(
                    left.coordinate,
                    right.coordinate,
                    severity,
                    flippedTriangles,
                    degenerateTriangles,
                    maxEdgeStretch,
                    midpointDeviation);
        }
    }

    private static final class EvaluatedSample {
        final double coordinate;
        final Map<String, Float> parameters;
        final int evaluatedTriangles;
        final int flippedTriangles;
        final int degenerateTriangles;
        final double maxEdgeStretch;
        final double maxStrain;
        final double minAngleDegrees;
        final double maxAspectRatio;
        final double poseSeverity;
        final List<McpEvaluatedMeshQuality.MeshQualityReport> problemMeshes;
        final Map<TrackedKey, float[]> trackedCoords;
        double midpointDeviation;
        TrackedVertexDeviation worstTrackedVertex;
        double totalSeverity;

        EvaluatedSample(
                final double coordinate,
                final Map<String, Float> parameters,
                final int evaluatedTriangles,
                final int flippedTriangles,
                final int degenerateTriangles,
                final double maxEdgeStretch,
                final double maxStrain,
                final double minAngleDegrees,
                final double maxAspectRatio,
                final double poseSeverity,
                final List<McpEvaluatedMeshQuality.MeshQualityReport> problemMeshes,
                final Map<TrackedKey, float[]> trackedCoords) {
            this.coordinate = coordinate;
            this.parameters = parameters;
            this.evaluatedTriangles = evaluatedTriangles;
            this.flippedTriangles = flippedTriangles;
            this.degenerateTriangles = degenerateTriangles;
            this.maxEdgeStretch = maxEdgeStretch;
            this.maxStrain = maxStrain;
            this.minAngleDegrees = minAngleDegrees;
            this.maxAspectRatio = maxAspectRatio;
            this.poseSeverity = poseSeverity;
            this.problemMeshes = problemMeshes;
            this.trackedCoords = trackedCoords;
            this.totalSeverity = poseSeverity;
        }

        void recordDeviation(final TrackedVertexDeviation dev, final double maxMidpointDeviation) {
            if (dev.deviation() > this.midpointDeviation) {
                this.midpointDeviation = dev.deviation();
                this.worstTrackedVertex = dev;
                final double devScore =
                        dev.deviation() >= maxMidpointDeviation ? (dev.deviation() / maxMidpointDeviation) : 0.0;
                this.totalSeverity = this.poseSeverity + devScore;
            }
        }
    }
}
