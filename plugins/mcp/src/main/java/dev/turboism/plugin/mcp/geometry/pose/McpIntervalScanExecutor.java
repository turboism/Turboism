package dev.turboism.plugin.mcp.geometry.pose;

import static dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.MAX_FLAGGED_INTERVALS;

import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.AnimationCurveKeyframe;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.AnimationParameterCurve;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.AnimationTimelineSnapshot;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.AnimationTimelineSource;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.IntervalSummary;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.ParameterPathSource;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.PoseReport;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.ScanConfig;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.ScanReport;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.ScanSource;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.ScanThresholds;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.StopReason;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.TrackedVertexDeviation;
import dev.turboism.plugin.mcp.geometry.pose.McpIntervalScanEngine.TrackedVertexSpec;
import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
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

/** Internal execution engine and timeline evaluator backing {@link McpIntervalScanEngine}. */
public final class McpIntervalScanExecutor {

    private static final double FLIP_SEVERITY_WEIGHT = 10.0;
    private static final double DEGENERATE_SEVERITY_WEIGHT = 5.0;
    private static final double SEVERITY_SUBDIVIDE_THRESHOLD = 1.0;
    private static final double NANOS_PER_MILLI = 1_000_000.0;
    private static final double FULL_ANGLE_DEGREES = 180.0;

    private McpIntervalScanExecutor() {}

    static Float evaluateCurveAt(final AnimationParameterCurve curve, final double frame) {
        final List<AnimationCurveKeyframe> keyframes = curve.keyframes();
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

    static Double mapTrackRelativeFrame(final AnimationTimelineSnapshot timeline, final double sceneFrame) {
        double rel = sceneFrame - timeline.trackStartFrame();
        if (rel < 0.0) {
            return null;
        }
        final int trackDurationFrames = timeline.trackDurationFrames();
        if (trackDurationFrames > 0) {
            if (rel > trackDurationFrames) {
                if (!timeline.trackRepeat()) {
                    return null;
                }
                rel = rel % trackDurationFrames;
                if (rel < 0.0) {
                    rel += trackDurationFrames;
                }
            } else if (rel == trackDurationFrames && timeline.trackRepeat()) {
                rel = 0.0;
            }
        }
        return rel;
    }

    static Map<String, Float> evaluateTimelinePose(
            final AnimationTimelineSnapshot timeline, final Map<String, Float> fixedParameters, final double frame) {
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
                final float effective =
                        weight >= 1.0 ? raw : (float) (curve.defaultValue() + weight * (raw - curve.defaultValue()));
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

    static ScanReport scan(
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

    static List<Map<String, Object>> toParameterEntries(final Map<String, Float> floats) {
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
