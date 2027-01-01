package dev.turboism.plugin.mcp.geometry.pose;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Resolves the incremental affected target meshes and bounded parameter coordinates for
 * {@link McpPreCommitGeometryGate} from keyform write plans, manage operations, transaction/draft
 * step invocations, and baseline-vs-candidate snapshot diffs.
 */
public final class McpGeometryScopeResolver {

    /**
     * Captured invocation of one transaction or draft step for scope resolution.
     *
     * @param tool MCP tool name
     * @param effect operation effect
     * @param arguments resolved tool arguments
     */
    public record StepInvocation(String tool, McpOperationEffect effect, Map<String, Object> arguments) {
        /**
         * Creates a validated step invocation record.
         *
         * @param tool MCP tool name
         * @param effect operation effect
         * @param arguments resolved tool arguments
         */
        public StepInvocation {
            tool = Objects.requireNonNull(tool, "tool");
            effect = Objects.requireNonNull(effect, "effect");
            arguments = arguments == null ? Map.of() : arguments;
        }
    }

    /**
     * Resolved target meshes, sampled parameter coordinates, and coverage metadata.
     *
     * @param targetArtMeshIds bounded ordered list of target ArtMesh IDs to evaluate
     * @param totalAffectedTargets total affected ArtMesh count before target cap
     * @param allModelTargets total ArtMesh count in the candidate model
     * @param coordinates bounded ordered list of parameter coordinate poses to evaluate
     * @param totalCoordinates total Cartesian coordinate count before sampling cap
     * @param fullScan whether the gate scanned all model meshes rather than a narrowed subset
     * @param samplingLimited whether target or coordinate caps triggered bounded sampling
     * @param warnings warnings emitted during scope resolution (e.g. {@code GEOMETRY_SAMPLING_LIMIT})
     */
    record ResolvedScope(
            List<String> targetArtMeshIds,
            int totalAffectedTargets,
            int allModelTargets,
            List<Map<String, Float>> coordinates,
            int totalCoordinates,
            boolean fullScan,
            boolean samplingLimited,
            List<McpPreCommitGeometryGate.Warning> warnings) {}

    private static final Set<String> STRUCTURAL_ARGUMENT_KEYS =
            Set.of("parentDeformerId", "newParentDeformerId", "targetParentDeformerId", "parentId", "parentPartId");

    private static final Set<String> NON_STRUCTURAL_KEYFORM_ACTIONS =
            Set.of("create_points", "delete_points", "move_point");

    private static final List<String> STRUCTURAL_TOKENS = List.of(
            "create",
            "delete",
            "remove",
            "reparent",
            "parent",
            "hierarchy",
            "duplicate",
            "clone",
            "import",
            "split",
            "merge",
            "reflect",
            "skinning",
            "mirror",
            "auto_face",
            "auto_yure",
            "psd");

    private McpGeometryScopeResolver() {}

    /**
     * Extracts incremental scope from {@code turboism.authoring.keyforms.manage} operations.
     *
     * @param operations manage operation maps
     * @return extracted scope
     */
    public static McpPreCommitGeometryGate.Scope fromManageOperations(final List<Map<String, Object>> operations) {
        final Set<String> artMeshes = new LinkedHashSet<>();
        final Set<String> deformers = new LinkedHashSet<>();
        final Set<String> glues = new LinkedHashSet<>();
        final List<Map<String, Float>> explicitCoords = new ArrayList<>();
        final Set<String> touchedParams = new LinkedHashSet<>();
        if (operations != null) {
            for (Map<String, Object> op : operations) {
                if (op == null) {
                    continue;
                }
                final String kind = stringOrNull(op.get("objectKind"));
                final String id = stringOrNull(op.get("objectId"));
                addTypedTarget(kind, id, artMeshes, deformers, glues);
                collectCoordinates(op.get("coordinates"), explicitCoords, touchedParams);
                final String paramId = stringOrNull(op.get("parameterId"));
                if (paramId != null) {
                    touchedParams.add(paramId);
                }
                collectAxes(op.get("axes"), touchedParams);
            }
        }
        return new McpPreCommitGeometryGate.Scope(artMeshes, deformers, glues, explicitCoords, touchedParams, false);
    }

    /**
     * Extracts incremental scope from executed transaction or draft step invocations.
     *
     * @param steps resolved step invocations
     * @return extracted scope
     */
    public static McpPreCommitGeometryGate.Scope fromStepInvocations(final List<StepInvocation> steps) {
        final Set<String> artMeshes = new LinkedHashSet<>();
        final Set<String> deformers = new LinkedHashSet<>();
        final Set<String> glues = new LinkedHashSet<>();
        final List<Map<String, Float>> explicitCoords = new ArrayList<>();
        final Set<String> touchedParams = new LinkedHashSet<>();
        boolean anyWriteStep = false;
        if (steps != null) {
            for (StepInvocation step : steps) {
                if (step == null || step.effect() != McpOperationEffect.UNDOABLE_WRITE) {
                    continue;
                }
                anyWriteStep = true;
                extractFromArgumentMap(step.arguments(), artMeshes, deformers, glues, explicitCoords, touchedParams);
            }
        }
        if (!anyWriteStep) {
            return McpPreCommitGeometryGate.Scope.empty();
        }
        return new McpPreCommitGeometryGate.Scope(artMeshes, deformers, glues, explicitCoords, touchedParams, false);
    }

    /**
     * Statically pre-analyzes planned transaction or draft steps before execution to determine
     * whether a closed incremental geometry scope can be used for scoped snapshot capture.
     *
     * <p>Returns a closed {@link McpPreCommitGeometryGate.Scope} only when at least one
     * {@link McpOperationEffect#UNDOABLE_WRITE} step is present and every write step has statically
     * resolvable explicit geometry targets without {@code $ref} dynamic references or structural
     * object/hierarchy mutations. Otherwise returns {@link McpPreCommitGeometryGate.Scope#empty()}
     * so callers fall back to a full-model snapshot.</p>
     *
     * @param plannedSteps planned step invocations before execution
     * @return closed static scope, or {@link McpPreCommitGeometryGate.Scope#empty()} for full-model fallback
     */
    public static McpPreCommitGeometryGate.Scope fromPlannedSteps(final List<StepInvocation> plannedSteps) {
        if (plannedSteps == null || plannedSteps.isEmpty()) {
            return McpPreCommitGeometryGate.Scope.empty();
        }
        final Set<String> artMeshes = new LinkedHashSet<>();
        final Set<String> deformers = new LinkedHashSet<>();
        final Set<String> glues = new LinkedHashSet<>();
        final List<Map<String, Float>> explicitCoords = new ArrayList<>();
        final Set<String> touchedParams = new LinkedHashSet<>();
        boolean anyWriteStep = false;
        for (StepInvocation step : plannedSteps) {
            if (step == null || step.effect() != McpOperationEffect.UNDOABLE_WRITE) {
                continue;
            }
            anyWriteStep = true;
            if (isStructuralToolName(step.tool())
                    || containsDynamicReference(step.arguments())
                    || containsStructuralMutation(step.arguments())) {
                return McpPreCommitGeometryGate.Scope.empty();
            }
            final Set<String> stepMeshes = new LinkedHashSet<>();
            final Set<String> stepDeformers = new LinkedHashSet<>();
            final Set<String> stepGlues = new LinkedHashSet<>();
            extractFromArgumentMap(
                    step.arguments(), stepMeshes, stepDeformers, stepGlues, explicitCoords, touchedParams);
            if (stepMeshes.isEmpty() && stepDeformers.isEmpty() && stepGlues.isEmpty()) {
                return McpPreCommitGeometryGate.Scope.empty();
            }
            artMeshes.addAll(stepMeshes);
            deformers.addAll(stepDeformers);
            glues.addAll(stepGlues);
        }
        if (!anyWriteStep) {
            return McpPreCommitGeometryGate.Scope.empty();
        }
        return new McpPreCommitGeometryGate.Scope(artMeshes, deformers, glues, explicitCoords, touchedParams, false);
    }

    private static boolean isStructuralToolName(final String toolName) {
        if (toolName == null || toolName.isBlank()) {
            return true;
        }
        final String lower = toolName.toLowerCase(Locale.ROOT);
        for (String token : STRUCTURAL_TOKENS) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsDynamicReference(final Object value) {
        if (value instanceof Map<?, ?> map) {
            if (map.size() == 1 && map.containsKey("$ref")) {
                return true;
            }
            for (Object child : map.values()) {
                if (containsDynamicReference(child)) {
                    return true;
                }
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (containsDynamicReference(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsStructuralMutation(final Object value) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    continue;
                }
                if (STRUCTURAL_ARGUMENT_KEYS.contains(key)) {
                    return true;
                }
                if (("action".equals(key) || "operation".equals(key))
                        && entry.getValue() instanceof String actionName
                        && isStructuralActionName(actionName)) {
                    return true;
                }
                if (containsStructuralMutation(entry.getValue())) {
                    return true;
                }
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (containsStructuralMutation(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isStructuralActionName(final String actionName) {
        final String lower = actionName.toLowerCase(Locale.ROOT);
        if (NON_STRUCTURAL_KEYFORM_ACTIONS.contains(lower)) {
            return false;
        }
        for (String token : STRUCTURAL_TOKENS) {
            if (lower.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves affected ArtMesh IDs (expanding Warp/Rotation deformers to descendant deformers and
     * child ArtMeshes, supplemented by baseline-vs-candidate diffs) and computes bounded sampled
     * parameter coordinates.
     *
     * @param baseline pre-mutation model pose snapshot
     * @param candidate post-mutation model pose snapshot
     * @param requested explicit scope from request arguments
     * @param maxTargets maximum ArtMesh targets to evaluate
     * @param maxCoordinates maximum parameter coordinate poses to evaluate
     * @return resolved targets, sampled coordinates, and coverage warnings
     */
    static ResolvedScope resolve(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot candidate,
            final McpPreCommitGeometryGate.Scope requested,
            final int maxTargets,
            final int maxCoordinates) {
        final int totalModelDrawables = McpGeometrySnapshotCapture.totalModelDrawables(candidate);
        final boolean fullScan = requested != null && requested.fullScan();
        if (totalModelDrawables == 0 || candidate.drawables().isEmpty()) {
            return new ResolvedScope(List.of(), 0, totalModelDrawables, List.of(), 0, fullScan, false, List.of());
        }

        final Set<String> knownDrawables =
                new LinkedHashSet<>(candidate.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : candidate.drawables()) {
            knownDrawables.add(node.id());
        }

        final Set<String> directArtMeshes = new LinkedHashSet<>();
        final Set<String> directDeformers = new LinkedHashSet<>();
        final Set<String> directGlues = new LinkedHashSet<>();
        if (requested != null) {
            directArtMeshes.addAll(requested.artMeshIds());
            directDeformers.addAll(requested.deformerIds());
            directGlues.addAll(requested.glueIds());
        }

        // Supplement with actual geometry diff between baseline and candidate so indirect or custom
        // mutating steps are always captured accurately.
        collectSnapshotDiffTargets(baseline, candidate, directArtMeshes, directDeformers, directGlues);

        // Expand glues to their connected drawables.
        if (!directGlues.isEmpty()) {
            for (McpSoftwarePoseEvaluator.GlueNode glue : candidate.glues()) {
                if (directGlues.contains(glue.id())) {
                    directArtMeshes.add(glue.drawableAId());
                    directArtMeshes.add(glue.drawableBId());
                }
            }
        }

        // Expand deformers to all descendant deformers and their child drawables.
        final Set<String> expandedDeformers = expandDescendantDeformers(baseline, candidate, directDeformers);
        final Set<String> resolvedTargets = new LinkedHashSet<>();
        for (String meshId : directArtMeshes) {
            if (knownDrawables.contains(meshId)) {
                resolvedTargets.add(meshId);
            }
        }
        if (!expandedDeformers.isEmpty()) {
            for (McpSoftwarePoseEvaluator.DrawableNode node : candidate.drawables()) {
                if (node.parentDeformerId() != null && expandedDeformers.contains(node.parentDeformerId())) {
                    resolvedTargets.add(node.id());
                }
            }
        }

        if (fullScan) {
            resolvedTargets.addAll(knownDrawables);
        }

        if (resolvedTargets.isEmpty()) {
            return new ResolvedScope(List.of(), 0, totalModelDrawables, List.of(), 0, fullScan, false, List.of());
        }

        final List<McpPreCommitGeometryGate.Warning> warnings = new ArrayList<>();
        boolean samplingLimited = false;
        final List<String> sortedTargets = new ArrayList<>(resolvedTargets);
        Collections.sort(sortedTargets);
        final int totalAffectedTargets = sortedTargets.size();
        final List<String> boundedTargets;
        if (sortedTargets.size() > maxTargets) {
            boundedTargets = List.copyOf(sortedTargets.subList(0, maxTargets));
            samplingLimited = true;
            warnings.add(new McpPreCommitGeometryGate.Warning(
                    McpPreCommitGeometryGate.WARNING_SAMPLING_LIMIT,
                    "Affected target count (" + totalAffectedTargets + ") exceeded per-commit cap (" + maxTargets
                            + "); evaluated first " + maxTargets + " targets deterministically.",
                    Map.of("checkedTargets", maxTargets, "totalTargets", totalAffectedTargets)));
        } else {
            boundedTargets = List.copyOf(sortedTargets);
        }

        final CoordinateSampleResult coordResult = resolveCoordinates(
                candidate,
                boundedTargets,
                requested == null ? List.of() : requested.explicitCoordinates(),
                requested == null ? Set.of() : requested.touchedParameterIds(),
                maxCoordinates);
        if (coordResult.samplingLimited()) {
            samplingLimited = true;
            warnings.add(new McpPreCommitGeometryGate.Warning(
                    McpPreCommitGeometryGate.WARNING_SAMPLING_LIMIT,
                    "Affected parameter coordinate space (" + coordResult.totalCoordinates()
                            + ") exceeded sampling cap (" + maxCoordinates + "); evaluated "
                            + coordResult.coordinates().size() + " distributed samples.",
                    Map.of(
                            "checkedCoordinates",
                            coordResult.coordinates().size(),
                            "totalCoordinates",
                            coordResult.totalCoordinates())));
        }

        final boolean effectiveFull = fullScan || boundedTargets.size() == totalModelDrawables;
        return new ResolvedScope(
                boundedTargets,
                totalAffectedTargets,
                totalModelDrawables,
                coordResult.coordinates(),
                coordResult.totalCoordinates(),
                effectiveFull,
                samplingLimited,
                List.copyOf(warnings));
    }

    private static void collectSnapshotDiffTargets(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot candidate,
            final Set<String> artMeshes,
            final Set<String> deformers,
            final Set<String> glues) {
        final Map<String, McpSoftwarePoseEvaluator.DrawableNode> baseDrawables = new HashMap<>();
        for (McpSoftwarePoseEvaluator.DrawableNode node : baseline.drawables()) {
            baseDrawables.put(node.id(), node);
        }
        for (McpSoftwarePoseEvaluator.DrawableNode cand : candidate.drawables()) {
            final McpSoftwarePoseEvaluator.DrawableNode base = baseDrawables.get(cand.id());
            if (base == null
                    || !Objects.equals(base.parentDeformerId(), cand.parentDeformerId())
                    || !Arrays.equals(base.indices(), cand.indices())
                    || !Arrays.equals(base.baselinePositions(), cand.baselinePositions())
                    || !Objects.equals(base.authoringSnapshot(), cand.authoringSnapshot())) {
                artMeshes.add(cand.id());
            }
        }
        for (Map.Entry<String, McpSoftwarePoseEvaluator.DeformerNode> entry :
                candidate.deformersById().entrySet()) {
            final McpSoftwarePoseEvaluator.DeformerNode base =
                    baseline.deformersById().get(entry.getKey());
            final McpSoftwarePoseEvaluator.DeformerNode cand = entry.getValue();
            if (base == null
                    || !Objects.equals(base.parentDeformerId(), cand.parentDeformerId())
                    || !Objects.equals(base.warpSnapshot(), cand.warpSnapshot())
                    || !Objects.equals(base.warpMorphSnapshot(), cand.warpMorphSnapshot())
                    || !Objects.equals(base.rotationSnapshot(), cand.rotationSnapshot())
                    || !Objects.equals(base.rotationMorphSnapshot(), cand.rotationMorphSnapshot())
                    || !Objects.equals(base.staticRotationForm(), cand.staticRotationForm())
                    || Float.compare(base.staticBaseAngle(), cand.staticBaseAngle()) != 0) {
                deformers.add(entry.getKey());
            }
        }
        final Map<String, McpSoftwarePoseEvaluator.GlueNode> baseGlues = new HashMap<>();
        for (McpSoftwarePoseEvaluator.GlueNode g : baseline.glues()) {
            baseGlues.put(g.id(), g);
        }
        for (McpSoftwarePoseEvaluator.GlueNode cand : candidate.glues()) {
            final McpSoftwarePoseEvaluator.GlueNode base = baseGlues.get(cand.id());
            if (base == null
                    || Float.compare(base.baselineIntensity(), cand.baselineIntensity()) != 0
                    || !Objects.equals(base.authoringSnapshot(), cand.authoringSnapshot())
                    || !Objects.equals(base.vertexBindings(), cand.vertexBindings())) {
                glues.add(cand.id());
            }
        }
    }

    private static Set<String> expandDescendantDeformers(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot baseline,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot candidate,
            final Set<String> roots) {
        if (roots.isEmpty()) {
            return Set.of();
        }
        final Set<String> scope = new LinkedHashSet<>(roots);
        boolean added = true;
        while (added) {
            added = false;
            for (McpSoftwarePoseEvaluator.DeformerNode node :
                    candidate.deformersById().values()) {
                if (node.parentDeformerId() != null
                        && scope.contains(node.parentDeformerId())
                        && scope.add(node.id())) {
                    added = true;
                }
            }
            for (McpSoftwarePoseEvaluator.DeformerNode node :
                    baseline.deformersById().values()) {
                if (node.parentDeformerId() != null
                        && scope.contains(node.parentDeformerId())
                        && scope.add(node.id())) {
                    added = true;
                }
            }
        }
        return scope;
    }

    private record CoordinateSampleResult(
            List<Map<String, Float>> coordinates, int totalCoordinates, boolean samplingLimited) {}

    private static CoordinateSampleResult resolveCoordinates(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot,
            final List<String> targetArtMeshIds,
            final List<Map<String, Float>> explicitCoordinates,
            final Set<String> touchedParameterIds,
            final int maxCoordinates) {
        final Map<String, String> guidToId = snapshot.parameterGuidToId();
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> paramsById = snapshot.parametersById();
        final Map<String, TreeSet<Float>> axisValues = new LinkedHashMap<>();

        final Map<String, McpSoftwarePoseEvaluator.DrawableNode> drawablesById = new HashMap<>();
        for (McpSoftwarePoseEvaluator.DrawableNode d : snapshot.drawables()) {
            drawablesById.put(d.id(), d);
        }

        // Collect bound axes and declared key values from target drawables and their ancestor deformers.
        for (String meshId : targetArtMeshIds) {
            final McpSoftwarePoseEvaluator.DrawableNode drawable = drawablesById.get(meshId);
            if (drawable == null) {
                continue;
            }
            if (drawable.authoringSnapshot() != null) {
                for (ArtMeshAuthoringSnapshot.Axis axis :
                        drawable.authoringSnapshot().axes()) {
                    addAxisValues(axisValues, axis.parameterId().value(), axis.defaultValue(), axis.keys());
                }
            }
            String parentDefId = drawable.parentDeformerId();
            int depth = 0;
            while (parentDefId != null && depth++ < McpSoftwarePoseEvaluator.MAX_DEFORMER_DEPTH) {
                final McpSoftwarePoseEvaluator.DeformerNode def =
                        snapshot.deformersById().get(parentDefId);
                if (def == null) {
                    break;
                }
                if (def.warpSnapshot() != null) {
                    for (WarpAuthoringSnapshot.Axis axis : def.warpSnapshot().axes()) {
                        addAxisValues(axisValues, axis.parameterId().value(), axis.defaultValue(), axis.keys());
                    }
                }
                if (def.rotationSnapshot() != null) {
                    for (RotationAuthoringSnapshot.Axis axis :
                            def.rotationSnapshot().axes()) {
                        addAxisValues(axisValues, axis.parameterId().value(), axis.defaultValue(), axis.keys());
                    }
                }
                parentDefId = def.parentDeformerId();
            }
        }

        // Include touched parameters if present in snapshot.
        for (String rawParam : touchedParameterIds) {
            final String paramId = guidToId.getOrDefault(rawParam, rawParam);
            final McpSoftwarePoseEvaluator.ParameterSpec spec = paramsById.get(paramId);
            if (spec != null) {
                final TreeSet<Float> vals = axisValues.computeIfAbsent(paramId, ignored -> new TreeSet<>());
                vals.add(spec.defaultValue());
                if (spec.keyValues() != null && spec.keyValues().length > 0) {
                    for (float k : spec.keyValues()) {
                        if (Float.isFinite(k)) {
                            vals.add(k);
                        }
                    }
                } else {
                    vals.add(spec.minimum());
                    vals.add(spec.maximum());
                }
            }
        }

        // Build default pose map for the active axes.
        final List<String> axisOrder = new ArrayList<>(axisValues.keySet());
        Collections.sort(axisOrder);
        final Map<String, Float> defaultPose = new LinkedHashMap<>();
        for (String paramId : axisOrder) {
            final McpSoftwarePoseEvaluator.ParameterSpec spec = paramsById.get(paramId);
            final float defVal =
                    spec != null ? spec.defaultValue() : axisValues.get(paramId).first();
            defaultPose.put(paramId, defVal);
        }

        final LinkedHashMap<String, Map<String, Float>> selected = new LinkedHashMap<>();
        // Always include explicit edited coordinates first (canonicalized to parameterId).
        for (Map<String, Float> rawCoord : explicitCoordinates) {
            final Map<String, Float> pose = new LinkedHashMap<>(defaultPose);
            for (Map.Entry<String, Float> e : rawCoord.entrySet()) {
                final String paramId = guidToId.getOrDefault(e.getKey(), e.getKey());
                if (e.getValue() != null && Float.isFinite(e.getValue())) {
                    pose.put(paramId, e.getValue());
                    axisValues
                            .computeIfAbsent(paramId, ignored -> new TreeSet<>())
                            .add(e.getValue());
                }
            }
            addPoseIfRoom(selected, pose, maxCoordinates);
        }

        // Always include the default pose.
        addPoseIfRoom(selected, defaultPose, maxCoordinates);

        if (axisOrder.isEmpty()) {
            return new CoordinateSampleResult(List.copyOf(selected.values()), Math.max(1, selected.size()), false);
        }

        final List<List<Float>> valueLists = new ArrayList<>(axisOrder.size());
        long totalCartesian = 1L;
        for (String paramId : axisOrder) {
            final List<Float> vals = new ArrayList<>(axisValues.get(paramId));
            valueLists.add(vals);
            if (!vals.isEmpty()) {
                totalCartesian = saturatingMultiply(totalCartesian, vals.size());
            }
        }
        final int totalCoordsInt = (int) Math.min(Integer.MAX_VALUE, Math.max(selected.size(), totalCartesian));

        if (totalCartesian <= maxCoordinates) {
            enumerateCartesian(axisOrder, valueLists, 0, new LinkedHashMap<>(), selected, maxCoordinates);
            return new CoordinateSampleResult(List.copyOf(selected.values()), totalCoordsInt, false);
        }

        // Bounded distributed sampling for large Cartesian spaces:
        // 1. Single-axis extremes (min and max of each axis while others stay at default).
        for (int a = 0; a < axisOrder.size() && selected.size() < maxCoordinates; a++) {
            final List<Float> vals = valueLists.get(a);
            if (vals.size() <= 1) {
                continue;
            }
            final Map<String, Float> minPose = new LinkedHashMap<>(defaultPose);
            minPose.put(axisOrder.get(a), vals.get(0));
            addPoseIfRoom(selected, minPose, maxCoordinates);

            final Map<String, Float> maxPose = new LinkedHashMap<>(defaultPose);
            maxPose.put(axisOrder.get(a), vals.get(vals.size() - 1));
            addPoseIfRoom(selected, maxPose, maxCoordinates);
        }

        // 2. All-min and all-max corners.
        if (selected.size() < maxCoordinates) {
            final Map<String, Float> allMin = new LinkedHashMap<>();
            final Map<String, Float> allMax = new LinkedHashMap<>();
            for (int a = 0; a < axisOrder.size(); a++) {
                final List<Float> vals = valueLists.get(a);
                allMin.put(axisOrder.get(a), vals.get(0));
                allMax.put(axisOrder.get(a), vals.get(vals.size() - 1));
            }
            addPoseIfRoom(selected, allMin, maxCoordinates);
            addPoseIfRoom(selected, allMax, maxCoordinates);
        }

        // 3. Evenly strided interior/corner samples across the full Cartesian index space.
        final int remaining = maxCoordinates - selected.size();
        if (remaining > 0 && totalCartesian > 1) {
            for (int s = 0; s < remaining && selected.size() < maxCoordinates; s++) {
                final long linearIndex = (long) Math.floor(((double) (s + 1) / (remaining + 1)) * (totalCartesian - 1));
                final Map<String, Float> pose = decodeCartesianIndex(axisOrder, valueLists, linearIndex);
                addPoseIfRoom(selected, pose, maxCoordinates);
            }
        }

        return new CoordinateSampleResult(List.copyOf(selected.values()), totalCoordsInt, true);
    }

    private static void enumerateCartesian(
            final List<String> axisOrder,
            final List<List<Float>> valueLists,
            final int depth,
            final Map<String, Float> current,
            final LinkedHashMap<String, Map<String, Float>> out,
            final int limit) {
        if (out.size() >= limit) {
            return;
        }
        if (depth == axisOrder.size()) {
            addPoseIfRoom(out, current, limit);
            return;
        }
        final String paramId = axisOrder.get(depth);
        for (float val : valueLists.get(depth)) {
            current.put(paramId, val);
            enumerateCartesian(axisOrder, valueLists, depth + 1, current, out, limit);
            if (out.size() >= limit) {
                return;
            }
        }
    }

    private static Map<String, Float> decodeCartesianIndex(
            final List<String> axisOrder, final List<List<Float>> valueLists, final long index) {
        long rem = index;
        final Map<String, Float> pose = new LinkedHashMap<>(axisOrder.size());
        for (int a = axisOrder.size() - 1; a >= 0; a--) {
            final List<Float> vals = valueLists.get(a);
            final int radix = vals.size();
            final int pick = (int) (rem % radix);
            rem /= radix;
            pose.put(axisOrder.get(a), vals.get(pick));
        }
        final Map<String, Float> ordered = new LinkedHashMap<>(axisOrder.size());
        for (String id : axisOrder) {
            ordered.put(id, pose.get(id));
        }
        return ordered;
    }

    private static void addPoseIfRoom(
            final LinkedHashMap<String, Map<String, Float>> out, final Map<String, Float> pose, final int limit) {
        if (out.size() >= limit) {
            return;
        }
        final Map<String, Float> immutable = Collections.unmodifiableMap(new LinkedHashMap<>(pose));
        final String key = poseKey(immutable);
        out.putIfAbsent(key, immutable);
    }

    private static String poseKey(final Map<String, Float> pose) {
        final StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Float> e : pose.entrySet()) {
            if (sb.length() > 0) {
                sb.append('|');
            }
            final float v = e.getValue() == null ? 0.0F : (e.getValue() == -0.0F ? 0.0F : e.getValue());
            sb.append(e.getKey()).append('=').append(Float.floatToIntBits(v));
        }
        return sb.toString();
    }

    private static long saturatingMultiply(final long a, final long b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        if (a > Long.MAX_VALUE / b) {
            return Long.MAX_VALUE;
        }
        return a * b;
    }

    private static void addAxisValues(
            final Map<String, TreeSet<Float>> axisValues,
            final String paramId,
            final float defaultValue,
            final List<Float> keys) {
        final TreeSet<Float> vals = axisValues.computeIfAbsent(paramId, ignored -> new TreeSet<>());
        if (Float.isFinite(defaultValue)) {
            vals.add(defaultValue);
        }
        if (keys != null) {
            for (Float k : keys) {
                if (k != null && Float.isFinite(k)) {
                    vals.add(k);
                }
            }
        }
    }

    private static void extractFromArgumentMap(
            final Map<String, Object> args,
            final Set<String> artMeshes,
            final Set<String> deformers,
            final Set<String> glues,
            final List<Map<String, Float>> explicitCoords,
            final Set<String> touchedParams) {
        if (args == null || args.isEmpty()) {
            return;
        }
        final String objectKind = firstString(args, "objectKind", "kind");
        final String objectId = firstString(args, "objectId", "id", "targetId");
        addTypedTarget(objectKind, objectId, artMeshes, deformers, glues);

        final String meshId = firstString(args, "artMeshId", "drawableId");
        if (meshId != null) {
            artMeshes.add(meshId);
        }
        final String deformerId = firstString(args, "deformerId", "warpDeformerId", "rotationDeformerId");
        if (deformerId != null) {
            deformers.add(deformerId);
        }
        final String glueId = stringOrNull(args.get("glueId"));
        if (glueId != null) {
            glues.add(glueId);
        }
        final String paramId = stringOrNull(args.get("parameterId"));
        if (paramId != null) {
            touchedParams.add(paramId);
        }
        collectCoordinates(args.get("coordinates"), explicitCoords, touchedParams);
        collectAxes(args.get("axes"), touchedParams);

        if (args.get("operations") instanceof List<?> ops) {
            for (Object item : ops) {
                if (item instanceof Map<?, ?> rawMap) {
                    extractFromArgumentMap(
                            toStringKeyedMap(rawMap), artMeshes, deformers, glues, explicitCoords, touchedParams);
                }
            }
        }
        if (args.get("targets") instanceof List<?> targets) {
            for (Object item : targets) {
                if (item instanceof Map<?, ?> rawMap) {
                    final Map<String, Object> targetMap = toStringKeyedMap(rawMap);
                    extractFromArgumentMap(targetMap, artMeshes, deformers, glues, explicitCoords, touchedParams);
                    if (targetMap.get("edits") instanceof List<?> edits) {
                        for (Object editObj : edits) {
                            if (editObj instanceof Map<?, ?> editMap) {
                                collectCoordinates(editMap.get("coordinates"), explicitCoords, touchedParams);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void addTypedTarget(
            final String kind,
            final String id,
            final Set<String> artMeshes,
            final Set<String> deformers,
            final Set<String> glues) {
        if (id == null || kind == null) {
            return;
        }
        switch (kind) {
            case "art_mesh", "ArtMesh" -> artMeshes.add(id);
            case "warp_deformer", "rotation_deformer", "WarpDeformer", "RotationDeformer", "deformer" ->
                deformers.add(id);
            case "glue", "Glue" -> glues.add(id);
            default -> {
                // Parts, aliases, art paths, parameters do not directly define triangle mesh targets.
            }
        }
    }

    private static void collectCoordinates(
            final Object raw, final List<Map<String, Float>> out, final Set<String> touchedParams) {
        if (raw instanceof Map<?, ?> map && !map.isEmpty()) {
            final Map<String, Float> coord = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof String k
                        && !k.isBlank()
                        && entry.getValue() instanceof Number n
                        && Float.isFinite(n.floatValue())) {
                    coord.put(k, n.floatValue());
                    touchedParams.add(k);
                }
            }
            if (!coord.isEmpty()) {
                out.add(Collections.unmodifiableMap(coord));
            }
        } else if (raw instanceof List<?> list && !list.isEmpty()) {
            final Map<String, Float> coord = new LinkedHashMap<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    final String key = firstString(toStringKeyedMap(m), "parameterId", "parameterGuid");
                    if (key != null && m.get("value") instanceof Number n && Float.isFinite(n.floatValue())) {
                        coord.put(key, n.floatValue());
                        touchedParams.add(key);
                    }
                }
            }
            if (!coord.isEmpty()) {
                out.add(Collections.unmodifiableMap(coord));
            }
        }
    }

    private static void collectAxes(final Object raw, final Set<String> touchedParams) {
        if (!(raw instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                final String key = firstString(toStringKeyedMap(m), "parameterId", "parameterGuid");
                if (key != null) {
                    touchedParams.add(key);
                }
            }
        }
    }

    private static Map<String, Object> toStringKeyedMap(final Map<?, ?> raw) {
        final Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : raw.entrySet()) {
            if (e.getKey() instanceof String k) {
                out.put(k, e.getValue());
            }
        }
        return out;
    }

    private static String firstString(final Map<String, Object> map, final String... keys) {
        for (String key : keys) {
            final String v = stringOrNull(map.get(key));
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static String stringOrNull(final Object raw) {
        return raw instanceof String s && !s.isBlank() ? s : null;
    }
}
