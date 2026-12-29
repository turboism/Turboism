package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Executes real SDK {@link WarpDeformer} control-point reads and keyform writes against an active
 * {@link CubismModel}.
 *
 * <p>Never fabricates synthetic control-point grids: every read comes from the live
 * {@link WarpDeformer}'s {@link WarpEvaluationSnapshot} or {@link WarpAuthoringSnapshot}, and every
 * write commits baked canvas-space positions back through
 * {@link WarpDeformer#setOrdinaryKeyformCanvasPositions} or
 * {@link WarpDeformer#setCurrentKeyformCanvasPositions}.</p>
 */
public final class SdkWarpDeformerBakeExecutor {

    private static final String CURRENT_POSE_PARAMETER = "__current_pose__";
    private static final double KEY_MATCH_EPSILON = 1e-4;

    /**
     * Outcome summary of baking a single {@link WarpBindingDefinition} onto a {@link WarpDeformer}.
     *
     * @param plans computed per-axis bake plans
     * @param writtenKeyformCount number of stored keyforms written
     * @param skippedDefaultKeyformCount number of default keyforms skipped due to default keyform lock
     * @param defaultKeyformLocked whether Cubism Editor's default keyform lock was enabled
     */
    public record BakeExecutionResult(
            List<WarpDeformerBaker.WarpBakePlan> plans,
            int writtenKeyformCount,
            int skippedDefaultKeyformCount,
            boolean defaultKeyformLocked) {

        /**
         * Creates a validated {@code BakeExecutionResult}.
         *
         * @param plans computed per-axis bake plans
         * @param writtenKeyformCount number of stored keyforms written
         * @param skippedDefaultKeyformCount number of default keyforms skipped due to default lock
         * @param defaultKeyformLocked whether default keyform lock was enabled
         */
        public BakeExecutionResult {
            plans = List.copyOf(Objects.requireNonNull(plans, "plans"));
            if (writtenKeyformCount < 0) {
                throw new IllegalArgumentException("writtenKeyformCount must be non-negative");
            }
            if (skippedDefaultKeyformCount < 0) {
                throw new IllegalArgumentException("skippedDefaultKeyformCount must be non-negative");
            }
        }

        /**
         * Returns {@code true} when every writable cell was skipped because the default keyform is locked.
         *
         * @return {@code true} if no keyforms were written and at least one default keyform was skipped
         */
        public boolean allKeyformsSkippedDueToDefaultLock() {
            return defaultKeyformLocked && writtenKeyformCount == 0 && skippedDefaultKeyformCount > 0;
        }
    }

    /**
     * Aggregated outcome of baking all {@link WarpBindingDefinition} entries for a rig.
     *
     * @param plans executed per-axis bake plans across all resolved deformers
     * @param writtenKeyformCount total stored keyforms written
     * @param skippedDefaultKeyformCount total default keyforms skipped due to default keyform lock
     * @param missingDeformers IDs of bound deformers not found in the active model
     */
    public record RigBakeOutcome(
            List<WarpDeformerBaker.WarpBakePlan> plans,
            int writtenKeyformCount,
            int skippedDefaultKeyformCount,
            List<String> missingDeformers) {

        /**
         * Creates a validated {@code RigBakeOutcome}.
         *
         * @param plans executed per-axis bake plans
         * @param writtenKeyformCount total stored keyforms written
         * @param skippedDefaultKeyformCount total default keyforms skipped due to default lock
         * @param missingDeformers IDs of bound deformers absent from the model
         */
        public RigBakeOutcome {
            plans = List.copyOf(Objects.requireNonNull(plans, "plans"));
            missingDeformers = List.copyOf(Objects.requireNonNull(missingDeformers, "missingDeformers"));
            if (writtenKeyformCount < 0) {
                throw new IllegalArgumentException("writtenKeyformCount must be non-negative");
            }
            if (skippedDefaultKeyformCount < 0) {
                throw new IllegalArgumentException("skippedDefaultKeyformCount must be non-negative");
            }
        }
    }

    private SdkWarpDeformerBakeExecutor() {}

    /**
     * Bakes all {@code bindings} for {@code rig} against {@code model}, throwing if none of the
     * bound {@link WarpDeformer}s exist in {@code model}.
     *
     * @param model active Cubism model
     * @param rig virtual bone rig
     * @param bindings effective warp bindings to bake
     * @param liveParams current live parameter values for baseline evaluation
     * @return aggregated bake outcome including plans, keyform counts, and any missing deformer IDs
     */
    public static RigBakeOutcome bakeBindingsOnModel(
            final CubismModel model,
            final VirtualBoneRig rig,
            final List<WarpBindingDefinition> bindings,
            final Map<String, Double> liveParams) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(bindings, "bindings");
        Objects.requireNonNull(liveParams, "liveParams");
        final List<WarpDeformerBaker.WarpBakePlan> executedPlans = new ArrayList<>();
        final List<String> missingDeformers = new ArrayList<>();
        int writtenCount = 0;
        int skippedCount = 0;
        boolean foundAnyDeformer = false;
        for (final WarpBindingDefinition binding : bindings) {
            final Optional<WarpDeformer> warpOpt = findWarpDeformer(model, binding);
            if (warpOpt.isEmpty()) {
                missingDeformers.add(binding.warpDeformerId());
                continue;
            }
            foundAnyDeformer = true;
            final BakeExecutionResult result =
                    bakeBindingOnWarpDetailed(model, rig, binding, warpOpt.get(), liveParams);
            executedPlans.addAll(result.plans());
            writtenCount += result.writtenKeyformCount();
            skippedCount += result.skippedDefaultKeyformCount();
        }
        if (!foundAnyDeformer) {
            throw new IllegalStateException(
                    "No bound WarpDeformer found in active model: " + String.join(", ", missingDeformers));
        }
        return new RigBakeOutcome(executedPlans, writtenCount, skippedCount, missingDeformers);
    }

    /**
     * Resolves a bound {@link WarpDeformer} from {@code model} by deformer ID or GUID.
     *
     * @param model active Cubism model
     * @param binding warp binding definition
     * @return matching WarpDeformer, or empty if absent from {@code model}
     */
    public static Optional<WarpDeformer> findWarpDeformer(
            final CubismModel model, final WarpBindingDefinition binding) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(binding, "binding");
        return findWarpDeformerById(model, binding.warpDeformerId(), binding.warpDeformerGuid());
    }

    /**
     * Resolves a {@link WarpDeformer} from {@code model} by ID or fallback GUID.
     *
     * @param model active Cubism model
     * @param warpDeformerId primary WarpDeformer ID
     * @param warpDeformerGuid optional fallback GUID
     * @return matching WarpDeformer, or empty if absent from {@code model}
     */
    public static Optional<WarpDeformer> findWarpDeformerById(
            final CubismModel model, final String warpDeformerId, final String warpDeformerGuid) {
        Objects.requireNonNull(model, "model");
        if (warpDeformerId != null && !warpDeformerId.isBlank()) {
            try {
                final var warps = model.warpDeformers();
                if (warps != null) {
                    final WarpDeformer found = warps.find(new DeformerId(warpDeformerId));
                    if (found != null) {
                        return Optional.of(found);
                    }
                }
            } catch (final NoSuchElementException | UnsupportedOperationException ignored) {
                // Fall through to scanning unified deformers().all().
            }
        }
        try {
            final var deformers = model.deformers();
            if (deformers == null) {
                return Optional.empty();
            }
            for (final Deformer deformer : deformers.all()) {
                if (!(deformer instanceof WarpDeformer warp) || deformer.id() == null) {
                    continue;
                }
                final String candidateId = deformer.id().value();
                if ((warpDeformerId != null && warpDeformerId.equals(candidateId))
                        || (warpDeformerGuid != null
                                && !warpDeformerGuid.isBlank()
                                && warpDeformerGuid.equals(candidateId))) {
                    return Optional.of(warp);
                }
            }
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Reads real rest-pose control points from {@code warpDeformer} using its evaluated canvas
     * snapshot or stored authoring snapshot.
     *
     * @param warpDeformer live Cubism WarpDeformer
     * @return immutable list of real control points, or empty when unavailable
     */
    public static List<Point2> readRestControlPoints(final WarpDeformer warpDeformer) {
        Objects.requireNonNull(warpDeformer, "warpDeformer");
        final Optional<WarpEvaluationSnapshot> eval = tryReadEvaluationSnapshot(warpDeformer);
        if (eval.isPresent() && !eval.get().canvasControlPoints().isEmpty()) {
            return eval.get().canvasControlPoints();
        }
        final Optional<WarpAuthoringSnapshot> authoring = tryReadAuthoringSnapshot(warpDeformer);
        if (authoring.isPresent() && !authoring.get().forms().isEmpty()) {
            return authoring.get().forms().get(0).controlPoints();
        }
        return List.of();
    }

    /**
     * Reads real control points and parameter keyforms from {@code warpDeformer}, evaluates
     * {@code rig} across those keyforms, and writes the baked positions back onto
     * {@code warpDeformer}.
     *
     * @param model active Cubism model
     * @param rig virtual bone rig
     * @param binding target WarpDeformer binding
     * @param warpDeformer live Cubism WarpDeformer
     * @param liveParamValues current live parameter values for single-pose fallback
     * @return immutable list of executed bake plans for this deformer
     */
    public static List<WarpDeformerBaker.WarpBakePlan> bakeBindingOnWarp(
            final CubismModel model,
            final VirtualBoneRig rig,
            final WarpBindingDefinition binding,
            final WarpDeformer warpDeformer,
            final Map<String, Double> liveParamValues) {
        return bakeBindingOnWarpDetailed(model, rig, binding, warpDeformer, liveParamValues)
                .plans();
    }

    /**
     * Reads real control points and parameter keyforms from {@code warpDeformer}, evaluates
     * {@code rig} across those keyforms, and writes the baked canvas-space positions back onto
     * {@code warpDeformer}, returning detailed write and default-lock skip counts.
     *
     * @param model active Cubism model
     * @param rig virtual bone rig
     * @param binding target WarpDeformer binding
     * @param warpDeformer live Cubism WarpDeformer
     * @param liveParamValues current live parameter values for single-pose fallback
     * @return immutable bake execution result
     */
    public static BakeExecutionResult bakeBindingOnWarpDetailed(
            final CubismModel model,
            final VirtualBoneRig rig,
            final WarpBindingDefinition binding,
            final WarpDeformer warpDeformer,
            final Map<String, Double> liveParamValues) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(warpDeformer, "warpDeformer");

        final List<Point2> restPoints = readRestControlPoints(warpDeformer);
        if (restPoints.isEmpty()) {
            throw new IllegalStateException(
                    "Unable to read control points from WarpDeformer " + binding.warpDeformerId());
        }

        final Optional<WarpAuthoringSnapshot> authoringOpt = tryReadAuthoringSnapshot(warpDeformer);
        if (authoringOpt.isPresent()
                && !authoringOpt.get().axes().isEmpty()
                && !authoringOpt.get().cells().isEmpty()) {
            return bakeExistingAuthoringGrid(rig, binding, warpDeformer, authoringOpt.get(), restPoints);
        }

        final Set<String> mappedParamIds = new LinkedHashSet<>();
        for (final ParameterBoneMapping mapping : rig.parameterMappings()) {
            mappedParamIds.add(mapping.parameterId());
        }
        if (!mappedParamIds.isEmpty()) {
            // Phase 1: Bind all mapped parameter axes (including rotation-subdivided keys) up front
            // so Cubism constructs the full multi-axis Cartesian keyform grid.
            for (final String paramId : mappedParamIds) {
                final List<Double> baseKeys = baseKeyValuesForParam(rig, paramId);
                final List<Double> plannedSamples = KeyformSamplingPlanner.planSamples(
                        rig, paramId, baseKeys, Map.of(), binding.maxRotationStepDeg());
                tryBindParameterSampleValues(model, warpDeformer, paramId, plannedSamples);
            }

            // Phase 2: Re-read the updated authoring snapshot and bake the full N-dimensional grid
            // in one batch canvas-space transaction.
            final Optional<WarpAuthoringSnapshot> reboundAuthoring = tryReadAuthoringSnapshot(warpDeformer);
            if (reboundAuthoring.isPresent()
                    && !reboundAuthoring.get().axes().isEmpty()
                    && !reboundAuthoring.get().cells().isEmpty()) {
                return bakeExistingAuthoringGrid(rig, binding, warpDeformer, reboundAuthoring.get(), restPoints);
            }

            // Fallback when host does not expose value-based binding / authoring grid.
            final List<WarpDeformerBaker.WarpBakePlan> plans = new ArrayList<>();
            int writtenCount = 0;
            int skippedDefaultCount = 0;
            boolean defaultLocked = tryReadEvaluationSnapshot(warpDeformer)
                    .map(WarpEvaluationSnapshot::defaultKeyformLocked)
                    .orElse(false);
            for (final String paramId : mappedParamIds) {
                final List<Double> baseKeys = baseKeyValuesForParam(rig, paramId);
                final WarpDeformerBaker.WarpBakePlan plan =
                        WarpDeformerBaker.planParameterSweepBake(rig, binding, restPoints, paramId, baseKeys, Map.of());
                final int[] counts = applyWarpBakePlanWithCounts(model, warpDeformer, plan);
                writtenCount += counts[0];
                skippedDefaultCount += counts[1];
                plans.add(plan);
            }
            return new BakeExecutionResult(plans, writtenCount, skippedDefaultCount, defaultLocked);
        }

        // Single-pose bake onto the deformer's active/base keyform.
        final Map<String, Double> params = liveParamValues == null ? Map.of() : liveParamValues;
        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(restPoints, restPose, binding);
        final RigPoseState posed = RigEvaluator.evaluateKinematic(rig, params);
        final List<Point2> deformed =
                WarpGridSkinningSolver.deform(restPoints, posed, weights, binding.skinningMethod());
        writeSinglePose(warpDeformer, authoringOpt, deformed);
        final WarpDeformerBaker.BakedKeyformSample sample =
                new WarpDeformerBaker.BakedKeyformSample(CURRENT_POSE_PARAMETER, 0.0, deformed);
        return new BakeExecutionResult(
                List.of(new WarpDeformerBaker.WarpBakePlan(
                        binding.warpDeformerId(), CURRENT_POSE_PARAMETER, List.of(sample))),
                1,
                0,
                false);
    }

    /**
     * Applies a computed {@link WarpDeformerBaker.WarpBakePlan} onto {@code warpDeformer} using
     * ordinary stored canvas-space keyforms when available, or live parameter sweep + canvas writes
     * otherwise.
     *
     * @param model active Cubism model
     * @param warpDeformer live Cubism WarpDeformer
     * @param plan baked keyform plan to apply
     */
    public static void applyWarpBakePlan(
            final CubismModel model, final WarpDeformer warpDeformer, final WarpDeformerBaker.WarpBakePlan plan) {
        applyWarpBakePlanWithCounts(model, warpDeformer, plan);
    }

    private static int[] applyWarpBakePlanWithCounts(
            final CubismModel model, final WarpDeformer warpDeformer, final WarpDeformerBaker.WarpBakePlan plan) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(warpDeformer, "warpDeformer");
        Objects.requireNonNull(plan, "plan");
        if (plan.samples().isEmpty()) {
            return new int[] {0, 0};
        }

        final String paramId = plan.parameterId();
        if (CURRENT_POSE_PARAMETER.equals(paramId) || "__rest__".equals(paramId)) {
            final Optional<WarpAuthoringSnapshot> authoringOpt = tryReadAuthoringSnapshot(warpDeformer);
            writeSinglePose(warpDeformer, authoringOpt, plan.samples().get(0).controlPoints());
            return new int[] {1, 0};
        }

        Optional<WarpAuthoringSnapshot> authoringOpt = tryReadAuthoringSnapshot(warpDeformer);
        if (authoringOpt.isPresent() && !hasAxisForParameter(authoringOpt.get(), paramId)) {
            tryBindParameterValues(model, warpDeformer, paramId, plan.samples());
            authoringOpt = tryReadAuthoringSnapshot(warpDeformer);
        }

        if (authoringOpt.isPresent()
                && hasAxisForParameter(authoringOpt.get(), paramId)
                && !authoringOpt.get().cells().isEmpty()) {
            final WarpAuthoringSnapshot snapshot = authoringOpt.get();
            final boolean defaultKeyformLocked = tryReadEvaluationSnapshot(warpDeformer)
                    .map(WarpEvaluationSnapshot::defaultKeyformLocked)
                    .orElse(false);
            final Optional<String> defaultFormGuid =
                    defaultKeyformLocked ? findDefaultFormGuid(snapshot) : Optional.empty();
            final String axisGuid = axisGuidForParameter(snapshot, paramId).orElseThrow();
            final List<WarpKeyformPositions> edits = new ArrayList<>();
            final Set<String> seenFormGuids = new LinkedHashSet<>();
            int skippedDefaultCount = 0;
            for (final WarpAuthoringSnapshot.Cell cell : snapshot.cells()) {
                if (!seenFormGuids.add(cell.formGuid())) {
                    continue;
                }
                if (defaultKeyformLocked
                        && defaultFormGuid.isPresent()
                        && defaultFormGuid.get().equals(cell.formGuid())) {
                    skippedDefaultCount++;
                    continue;
                }
                final Optional<Float> coordValue = cell.coordinates().stream()
                        .filter(c -> c.parameterGuid().equals(axisGuid))
                        .map(WarpAuthoringSnapshot.Coordinate::value)
                        .findFirst();
                if (coordValue.isEmpty()) {
                    continue;
                }
                final Optional<WarpDeformerBaker.BakedKeyformSample> matched =
                        matchSample(plan.samples(), coordValue.get());
                if (matched.isPresent()) {
                    edits.add(new WarpKeyformPositions(
                            cell.coordinates(), cell.formGuid(), matched.get().controlPoints()));
                }
            }
            if (!edits.isEmpty()) {
                warpDeformer.setOrdinaryKeyformCanvasPositions(snapshot, edits);
                return new int[] {edits.size(), skippedDefaultCount};
            }
            if (skippedDefaultCount > 0) {
                return new int[] {0, skippedDefaultCount};
            }
        }

        // Fallback: sweep live parameter value and write canvas control points at each keyform,
        // restoring the original parameter value in a finally block.
        final Parameter parameter = findParameter(model, paramId)
                .orElseThrow(() -> new IllegalStateException(
                        "Parameter '" + paramId + "' not found on model for WarpDeformer " + plan.warpDeformerId()));
        final float originalValue = parameter.getValue();
        int writtenCount = 0;
        int skippedDefaultCount = 0;
        try {
            for (final WarpDeformerBaker.BakedKeyformSample sample : plan.samples()) {
                parameter.setValue((float) sample.parameterValue());
                final WarpEvaluationSnapshot eval = warpDeformer.evaluationSnapshot();
                if (eval.defaultKeyformLocked() && eval.currentKeyformIsDefault()) {
                    skippedDefaultCount++;
                    continue;
                }
                warpDeformer.setCurrentKeyformCanvasPositions(eval, sample.controlPoints());
                writtenCount++;
            }
        } finally {
            parameter.setValue(originalValue);
        }
        return new int[] {writtenCount, skippedDefaultCount};
    }

    private static BakeExecutionResult bakeExistingAuthoringGrid(
            final VirtualBoneRig rig,
            final WarpBindingDefinition binding,
            final WarpDeformer warpDeformer,
            final WarpAuthoringSnapshot authoring,
            final List<Point2> restPoints) {
        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(restPoints, restPose, binding);

        final boolean defaultKeyformLocked = tryReadEvaluationSnapshot(warpDeformer)
                .map(WarpEvaluationSnapshot::defaultKeyformLocked)
                .orElse(false);
        final Optional<String> defaultFormGuid =
                defaultKeyformLocked ? findDefaultFormGuid(authoring) : Optional.empty();

        final Map<String, String> guidToParamId = new LinkedHashMap<>();
        for (final WarpAuthoringSnapshot.Axis axis : authoring.axes()) {
            guidToParamId.put(axis.parameterGuid(), axis.parameterId().value());
        }

        final List<WarpKeyformPositions> edits = new ArrayList<>();
        final Set<String> seenFormGuids = new LinkedHashSet<>();
        int skippedDefaultCount = 0;
        for (final WarpAuthoringSnapshot.Cell cell : authoring.cells()) {
            if (!seenFormGuids.add(cell.formGuid())) {
                continue;
            }
            if (defaultKeyformLocked
                    && defaultFormGuid.isPresent()
                    && defaultFormGuid.get().equals(cell.formGuid())) {
                skippedDefaultCount++;
                continue;
            }
            final Map<String, Double> cellParams = new LinkedHashMap<>();
            for (final WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                final String pId = guidToParamId.get(coord.parameterGuid());
                if (pId != null) {
                    cellParams.put(pId, (double) coord.value());
                }
            }
            final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, cellParams);
            final List<Point2> deformed =
                    WarpGridSkinningSolver.deform(restPoints, pose, weights, binding.skinningMethod());
            edits.add(new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), deformed));
        }

        if (!edits.isEmpty()) {
            warpDeformer.setOrdinaryKeyformCanvasPositions(authoring, edits);
        } else if (skippedDefaultCount == 0) {
            throw new IllegalStateException("No writable keyform cells on WarpDeformer " + binding.warpDeformerId());
        }

        final List<WarpDeformerBaker.WarpBakePlan> plans =
                new ArrayList<>(authoring.axes().size());
        for (final WarpAuthoringSnapshot.Axis axis : authoring.axes()) {
            final String axisGuid = axis.parameterGuid();
            final String paramId = axis.parameterId().value();
            final List<WarpDeformerBaker.BakedKeyformSample> samples =
                    summarizeAxisSamplesFromEdits(axisGuid, paramId, axis.keys(), edits);
            plans.add(new WarpDeformerBaker.WarpBakePlan(binding.warpDeformerId(), paramId, samples));
        }
        return new BakeExecutionResult(plans, edits.size(), skippedDefaultCount, defaultKeyformLocked);
    }

    private static List<WarpDeformerBaker.BakedKeyformSample> summarizeAxisSamplesFromEdits(
            final String axisGuid,
            final String paramId,
            final List<Float> axisKeys,
            final List<WarpKeyformPositions> edits) {
        final List<WarpDeformerBaker.BakedKeyformSample> samples = new ArrayList<>();
        if (axisKeys != null && !axisKeys.isEmpty()) {
            for (final Float key : axisKeys) {
                final WarpKeyformPositions bestEdit = findRepresentativeEditForAxisKey(edits, axisGuid, key);
                if (bestEdit != null) {
                    samples.add(new WarpDeformerBaker.BakedKeyformSample(
                            paramId, key.doubleValue(), bestEdit.controlPoints()));
                }
            }
            if (!samples.isEmpty()) {
                return samples;
            }
        }
        // Fallback when axis.keys() is empty: collect distinct coordinate samples along axisGuid from edits.
        final Set<Float> seenValues = new LinkedHashSet<>();
        for (final WarpKeyformPositions edit : edits) {
            for (final WarpAuthoringSnapshot.Coordinate coord : edit.coordinates()) {
                if (axisGuid.equals(coord.parameterGuid()) && seenValues.add(coord.value())) {
                    samples.add(new WarpDeformerBaker.BakedKeyformSample(paramId, coord.value(), edit.controlPoints()));
                    break;
                }
            }
        }
        return samples;
    }

    private static WarpKeyformPositions findRepresentativeEditForAxisKey(
            final List<WarpKeyformPositions> edits, final String axisGuid, final float targetKey) {
        WarpKeyformPositions best = null;
        double bestOtherOffset = Double.POSITIVE_INFINITY;
        double bestKeyDist = Double.POSITIVE_INFINITY;
        for (final WarpKeyformPositions edit : edits) {
            boolean foundAxis = false;
            double keyDist = Double.POSITIVE_INFINITY;
            double otherOffset = 0.0;
            for (final WarpAuthoringSnapshot.Coordinate coord : edit.coordinates()) {
                if (axisGuid.equals(coord.parameterGuid())) {
                    foundAxis = true;
                    keyDist = Math.abs((double) coord.value() - targetKey);
                } else {
                    otherOffset += Math.abs(coord.value());
                }
            }
            if (!foundAxis || keyDist > KEY_MATCH_EPSILON) {
                continue;
            }
            if (otherOffset < bestOtherOffset - KEY_MATCH_EPSILON
                    || (Math.abs(otherOffset - bestOtherOffset) <= KEY_MATCH_EPSILON && keyDist < bestKeyDist)) {
                best = edit;
                bestOtherOffset = otherOffset;
                bestKeyDist = keyDist;
            }
        }
        return best;
    }

    private static void writeSinglePose(
            final WarpDeformer warpDeformer,
            final Optional<WarpAuthoringSnapshot> authoringOpt,
            final List<Point2> deformed) {
        final Optional<WarpEvaluationSnapshot> evalOpt = tryReadEvaluationSnapshot(warpDeformer);
        if (evalOpt.isPresent()) {
            final WarpEvaluationSnapshot eval = evalOpt.get();
            if (eval.defaultKeyformLocked() && eval.currentKeyformIsDefault()) {
                throw new IllegalStateException(
                        "Cannot write single-pose keyform on WarpDeformer "
                                + warpDeformer.id().value()
                                + ": default keyform is locked. Unlock the default keyform or switch to a non-default keyform before baking.");
            }
            try {
                warpDeformer.setCurrentKeyformCanvasPositions(eval, deformed);
                return;
            } catch (final UnsupportedOperationException ignored) {
                // Fall back to stored authoring form write if available.
            }
        }
        if (authoringOpt.isPresent() && !authoringOpt.get().cells().isEmpty()) {
            final WarpAuthoringSnapshot authoring = authoringOpt.get();
            final WarpAuthoringSnapshot.Cell baseCell = authoring.cells().get(0);
            final boolean defaultKeyformLocked =
                    evalOpt.map(WarpEvaluationSnapshot::defaultKeyformLocked).orElse(false);
            if (defaultKeyformLocked
                    && findDefaultFormGuid(authoring)
                            .map(baseCell.formGuid()::equals)
                            .orElse(false)) {
                throw new IllegalStateException(
                        "Cannot write single-pose keyform on WarpDeformer "
                                + warpDeformer.id().value()
                                + ": default keyform is locked. Unlock the default keyform or switch to a non-default keyform before baking.");
            }
            warpDeformer.setOrdinaryKeyformCanvasPositions(
                    authoring,
                    List.of(new WarpKeyformPositions(baseCell.coordinates(), baseCell.formGuid(), deformed)));
            return;
        }
        throw new UnsupportedOperationException("WarpDeformer keyform write is unavailable for "
                + warpDeformer.id().value());
    }

    private static Optional<String> findDefaultFormGuid(final WarpAuthoringSnapshot authoring) {
        if (authoring.cells().isEmpty()) {
            return Optional.empty();
        }
        if (authoring.axes().isEmpty()) {
            return Optional.of(authoring.cells().get(0).formGuid());
        }
        final Map<String, Float> defaultByParamGuid = new LinkedHashMap<>();
        for (final WarpAuthoringSnapshot.Axis axis : authoring.axes()) {
            defaultByParamGuid.put(axis.parameterGuid(), axis.defaultValue());
        }
        for (final WarpAuthoringSnapshot.Cell cell : authoring.cells()) {
            if (cell.coordinates().size() != defaultByParamGuid.size()) {
                continue;
            }
            boolean allDefault = true;
            for (final WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                final Float expectedDefault = defaultByParamGuid.get(coord.parameterGuid());
                if (expectedDefault == null || Math.abs(coord.value() - expectedDefault) > KEY_MATCH_EPSILON) {
                    allDefault = false;
                    break;
                }
            }
            if (allDefault) {
                return Optional.of(cell.formGuid());
            }
        }
        return Optional.empty();
    }

    private static void tryBindParameterValues(
            final CubismModel model,
            final WarpDeformer warpDeformer,
            final String paramId,
            final List<WarpDeformerBaker.BakedKeyformSample> samples) {
        final List<Double> sampleValues = samples.stream()
                .map(WarpDeformerBaker.BakedKeyformSample::parameterValue)
                .toList();
        tryBindParameterSampleValues(model, warpDeformer, paramId, sampleValues);
    }

    private static void tryBindParameterSampleValues(
            final CubismModel model,
            final WarpDeformer warpDeformer,
            final String paramId,
            final List<Double> sampleValues) {
        try {
            final var ops = model.parameterBindings(new ParameterId(paramId));
            if (ops == null) {
                return;
            }
            final List<Float> values =
                    sampleValues.stream().map(Double::floatValue).distinct().toList();
            if (!values.isEmpty()) {
                ops.bindValues(ParameterBindingTarget.warpDeformer(warpDeformer.id()), values);
            }
        } catch (final RuntimeException ignored) {
            // Host may not support value-based binding; caller falls back to live parameter sweep.
        }
    }

    private static Optional<Parameter> findParameter(final CubismModel model, final String paramId) {
        try {
            final var params = model.parameters();
            if (params == null) {
                return Optional.empty();
            }
            return Optional.ofNullable(params.find(new ParameterId(paramId)));
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<WarpEvaluationSnapshot> tryReadEvaluationSnapshot(final WarpDeformer warp) {
        try {
            return Optional.ofNullable(warp.evaluationSnapshot());
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<WarpAuthoringSnapshot> tryReadAuthoringSnapshot(final WarpDeformer warp) {
        try {
            return Optional.ofNullable(warp.authoringSnapshot());
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private static boolean hasAxisForParameter(final WarpAuthoringSnapshot snapshot, final String paramId) {
        return axisGuidForParameter(snapshot, paramId).isPresent();
    }

    private static Optional<String> axisGuidForParameter(final WarpAuthoringSnapshot snapshot, final String paramId) {
        return snapshot.axes().stream()
                .filter(axis -> axis.parameterId().value().equals(paramId))
                .map(WarpAuthoringSnapshot.Axis::parameterGuid)
                .findFirst();
    }

    private static Optional<WarpDeformerBaker.BakedKeyformSample> matchSample(
            final List<WarpDeformerBaker.BakedKeyformSample> samples, final float targetValue) {
        WarpDeformerBaker.BakedKeyformSample best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (final WarpDeformerBaker.BakedKeyformSample sample : samples) {
            final double dist = Math.abs(sample.parameterValue() - targetValue);
            if (dist < bestDist) {
                bestDist = dist;
                best = sample;
            }
        }
        return best != null && bestDist <= KEY_MATCH_EPSILON ? Optional.of(best) : Optional.empty();
    }

    private static List<Double> baseKeyValuesForParam(final VirtualBoneRig rig, final String paramId) {
        double min = Double.POSITIVE_INFINITY;
        double def = 0.0;
        double max = Double.NEGATIVE_INFINITY;
        for (final ParameterBoneMapping mapping : rig.parameterMappings()) {
            if (mapping.parameterId().equals(paramId)) {
                min = Math.min(min, mapping.minParam());
                def = mapping.defaultParam();
                max = Math.max(max, mapping.maxParam());
            }
        }
        if (!Double.isFinite(min) || !Double.isFinite(max)) {
            return List.of(-1.0, 0.0, 1.0);
        }
        if (Math.abs(min - def) < 1e-6 || Math.abs(max - def) < 1e-6) {
            return List.of(min, max);
        }
        return List.of(min, def, max);
    }
}
