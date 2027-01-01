package dev.turboism.plugin.mcp.geometry.pose;

import static dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator.*;

import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Precompiled keyform grid and snapshot compiler for {@link McpSoftwarePoseEvaluator}. */
public final class McpPoseSnapshotCompiler {

    private McpPoseSnapshotCompiler() {}

    record CompiledPart(
            PartNode node,
            McpSoftwareInterpolation.CompiledKeyformGrid<PartAuthoringSnapshot.Form> grid,
            Map<String, PartAuthoringSnapshot.Form> formByGuid) {}

    record CompiledDeformer(
            DeformerNode node,
            McpSoftwareInterpolation.CompiledKeyformGrid<WarpAuthoringSnapshot.Form> warpGrid,
            McpSoftwareInterpolation.CompiledKeyformGrid<RotationAuthoringSnapshot.Form> rotationGrid) {}

    record CompiledDrawable(
            DrawableNode node,
            McpSoftwareInterpolation.CompiledKeyformGrid<ArtMeshAuthoringSnapshot.Form> grid,
            Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid) {}

    record CompiledArtPath(
            ArtPathNode node,
            McpSoftwareInterpolation.CompiledKeyformGrid<ArtPathAuthoringSnapshot.Form> grid,
            Map<String, ArtPathAuthoringSnapshot.Form> formByGuid) {}

    record CompiledGlue(GlueNode node, McpSoftwareInterpolation.CompiledKeyformGrid<GlueAuthoringSnapshot.Form> grid) {}

    record CompiledAlias(
            AliasNode node,
            McpSoftwareInterpolation.CompiledKeyformGrid<AliasAuthoringSnapshot.Form> grid,
            Map<String, AliasAuthoringSnapshot.Form> formByGuid) {}

    /**
     * Precompiles static parameter-axis key ordering, parameter ID resolution, keyform cell lookup
     * tables, and active drawable/art-path filtering once for a {@link ModelPoseSnapshot}.
     * @param snapshot the snapshot
     * @return the result
     */
    public static CompiledPoseSnapshot compile(final ModelPoseSnapshot snapshot) {
        final Map<String, ParameterSpec> paramsById = snapshot.parametersById();
        final Map<String, String> guidToId = snapshot.parameterGuidToId();
        final List<ParameterSpec> parameters = List.copyOf(paramsById.values());

        final List<CompiledPart> compiledParts =
                new ArrayList<>(snapshot.partsById().size());
        for (PartNode part : snapshot.partsById().values()) {
            McpSoftwareInterpolation.CompiledKeyformGrid<PartAuthoringSnapshot.Form> grid = null;
            Map<String, PartAuthoringSnapshot.Form> formByGuid = Map.of();
            final PartAuthoringSnapshot snap = part.authoringSnapshot();
            if (snap != null && !snap.forms().isEmpty()) {
                formByGuid = indexPartForms(snap);
                if (!snap.axes().isEmpty() && !snap.cells().isEmpty()) {
                    grid = compilePartGrid(snap, part.axisInterpolations(), formByGuid, paramsById, guidToId);
                }
            }
            compiledParts.add(new CompiledPart(part, grid, formByGuid));
        }

        final List<CompiledDeformer> compiledDeformers =
                new ArrayList<>(snapshot.deformersById().size());
        for (DeformerNode node : snapshot.deformersById().values()) {
            compiledDeformers.add(compileDeformer(node, paramsById, guidToId));
        }

        final List<CompiledDrawable> activeDrawables =
                new ArrayList<>(snapshot.drawables().size());
        for (DrawableNode drawable : snapshot.drawables()) {
            if (!isActiveDrawable(snapshot, drawable)) {
                continue;
            }
            activeDrawables.add(compileDrawable(drawable, paramsById, guidToId));
        }

        final List<CompiledArtPath> activeArtPaths =
                new ArrayList<>(snapshot.artPaths().size());
        for (ArtPathNode path : snapshot.artPaths()) {
            final boolean hasCapturedPoints =
                    path.baselinePoints() != null && !path.baselinePoints().isEmpty();
            if (!path.visibleInHierarchy() && !hasCapturedPoints) {
                continue;
            }
            McpSoftwareInterpolation.CompiledKeyformGrid<ArtPathAuthoringSnapshot.Form> grid = null;
            Map<String, ArtPathAuthoringSnapshot.Form> formByGuid = Map.of();
            final ArtPathAuthoringSnapshot snap = path.authoringSnapshot();
            if (snap != null && !snap.forms().isEmpty()) {
                formByGuid = indexArtPathForms(snap);
                if (!snap.axes().isEmpty() && !snap.cells().isEmpty()) {
                    grid = compileArtPathGrid(snap, path.axisInterpolations(), formByGuid, paramsById, guidToId);
                }
            }
            activeArtPaths.add(new CompiledArtPath(path, grid, formByGuid));
        }

        final List<CompiledGlue> compiledGlues =
                new ArrayList<>(snapshot.glues().size());
        for (GlueNode glue : snapshot.glues()) {
            compiledGlues.add(compileGlue(glue, paramsById, guidToId));
        }

        final List<CompiledAlias> compiledAliases =
                new ArrayList<>(snapshot.aliases().size());
        for (AliasNode alias : snapshot.aliases()) {
            McpSoftwareInterpolation.CompiledKeyformGrid<AliasAuthoringSnapshot.Form> grid = null;
            Map<String, AliasAuthoringSnapshot.Form> formByGuid = Map.of();
            final AliasAuthoringSnapshot snap = alias.authoringSnapshot();
            if (snap != null && !snap.forms().isEmpty()) {
                formByGuid = indexAliasForms(snap);
                if (!snap.axes().isEmpty() && !snap.cells().isEmpty()) {
                    grid = compileAliasGrid(snap, alias.axisInterpolations(), formByGuid, paramsById, guidToId);
                }
            }
            compiledAliases.add(new CompiledAlias(alias, grid, formByGuid));
        }

        return new CompiledPoseSnapshot(
                snapshot,
                parameters,
                List.copyOf(compiledParts),
                List.copyOf(compiledDeformers),
                List.copyOf(activeDrawables),
                List.copyOf(activeArtPaths),
                List.copyOf(compiledGlues),
                List.copyOf(compiledAliases));
    }

    /**
     * Precompiles a pose evaluation index pruned to the minimal dependency subgraph required for
     * {@code targetArtMeshIds}: active target drawables, their own and ancestor-Part clipping
     * masks, undirected transitive closure over non-empty Glue bindings (preserving original
     * snapshot Glue order), ancestor Deformers, and ancestor Parts. ArtPaths and Aliases are
     * omitted. When {@code targetArtMeshIds} is {@code null} or empty, delegates to
     * {@link #compile(ModelPoseSnapshot)}.
     *
     * @param snapshot immutable model pose snapshot
     * @param targetArtMeshIds optional target ArtMesh IDs
     * @return immutable precompiled pose snapshot
     */
    public static CompiledPoseSnapshot compile(final ModelPoseSnapshot snapshot, final Set<String> targetArtMeshIds) {
        if (targetArtMeshIds == null || targetArtMeshIds.isEmpty()) {
            return compile(snapshot);
        }
        final Map<String, ParameterSpec> paramsById = snapshot.parametersById();
        final Map<String, String> guidToId = snapshot.parameterGuidToId();
        final List<ParameterSpec> parameters = List.copyOf(paramsById.values());

        final List<DrawableNode> allDrawables = snapshot.drawables();
        if (allDrawables.isEmpty()) {
            return new CompiledPoseSnapshot(
                    snapshot, parameters, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }

        // 1. Collect active drawables using the exact same eligibility predicate as full compile().
        final Map<String, DrawableNode> activeDrawablesById =
                new HashMap<>(Math.max(16, (int) (allDrawables.size() / 0.75F) + 1));
        for (DrawableNode drawable : allDrawables) {
            if (isActiveDrawable(snapshot, drawable)) {
                activeDrawablesById.put(drawable.id(), drawable);
            }
        }

        // 2. Seed required drawables with active targets and their own + ancestor-Part clipping masks.
        final Map<String, PartNode> partsById = snapshot.partsById();
        final Set<String> requiredDrawableIds =
                new HashSet<>(Math.max(16, (int) (targetArtMeshIds.size() / 0.75F) + 1));
        for (String id : targetArtMeshIds) {
            final DrawableNode target = activeDrawablesById.get(id);
            if (target == null) {
                continue;
            }
            requiredDrawableIds.add(id);
            for (String maskId : target.maskIds()) {
                if (activeDrawablesById.containsKey(maskId)) {
                    requiredDrawableIds.add(maskId);
                }
            }
            String partId = target.parentPartId();
            int depth = 0;
            Set<String> visitedParts = null;
            while (partId != null && depth < MAX_DEFORMER_DEPTH) {
                final PartNode part = partsById.get(partId);
                if (part == null) {
                    break;
                }
                if (visitedParts == null) {
                    visitedParts = new HashSet<>();
                }
                if (!visitedParts.add(partId)) {
                    break;
                }
                for (String maskId : part.maskIds()) {
                    if (activeDrawablesById.containsKey(maskId)) {
                        requiredDrawableIds.add(maskId);
                    }
                }
                partId = part.parentPartId();
                depth++;
            }
        }
        if (requiredDrawableIds.isEmpty()) {
            return new CompiledPoseSnapshot(
                    snapshot, parameters, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }

        // 3. Expand undirected transitive closure across non-empty Glue bindings.
        final List<CompiledGlue> compiledGlues =
                expandAndCompileGlues(snapshot, activeDrawablesById, requiredDrawableIds, paramsById, guidToId);

        // 4. Compile required drawables in snapshot order and collect ancestor deformers and parts.
        final Map<String, DeformerNode> deformersById = snapshot.deformersById();
        final Set<String> requiredDeformerIds = new HashSet<>();
        final Set<String> walkedDeformerParents = new HashSet<>();
        final Set<String> requiredPartIds = new HashSet<>();
        final Set<String> walkedPartParents = new HashSet<>();
        final List<CompiledDrawable> compiledDrawables = new ArrayList<>(requiredDrawableIds.size());
        for (DrawableNode drawable : allDrawables) {
            if (!requiredDrawableIds.contains(drawable.id())) {
                continue;
            }
            compiledDrawables.add(compileDrawable(drawable, paramsById, guidToId));
            final String directDeformer = drawable.parentDeformerId();
            if (directDeformer != null && walkedDeformerParents.add(directDeformer)) {
                collectAncestorDeformers(directDeformer, deformersById, requiredDeformerIds);
            }
            final String directPart = drawable.parentPartId();
            if (directPart != null && walkedPartParents.add(directPart)) {
                collectAncestorParts(directPart, partsById, requiredPartIds);
            }
        }

        // 5. Compile only required ancestor deformers and parts in snapshot order.
        final List<CompiledDeformer> compiledDeformers;
        if (requiredDeformerIds.isEmpty()) {
            compiledDeformers = List.of();
        } else {
            final List<CompiledDeformer> deformerList = new ArrayList<>(requiredDeformerIds.size());
            for (DeformerNode node : deformersById.values()) {
                if (requiredDeformerIds.contains(node.id())) {
                    deformerList.add(compileDeformer(node, paramsById, guidToId));
                }
            }
            compiledDeformers = List.copyOf(deformerList);
        }

        final List<CompiledPart> compiledParts;
        if (requiredPartIds.isEmpty()) {
            compiledParts = List.of();
        } else {
            final List<CompiledPart> partList = new ArrayList<>(requiredPartIds.size());
            for (PartNode part : partsById.values()) {
                if (requiredPartIds.contains(part.id())) {
                    partList.add(compilePart(part, paramsById, guidToId));
                }
            }
            compiledParts = List.copyOf(partList);
        }

        return new CompiledPoseSnapshot(
                snapshot,
                parameters,
                compiledParts,
                compiledDeformers,
                List.copyOf(compiledDrawables),
                List.of(),
                compiledGlues,
                List.of());
    }

    /**
     * Precompiles a geometry-only evaluation index pruned to the minimal dependency subgraph
     * required for {@code targetDrawableIds}: the requested active drawables, their undirected
     * transitive closure over non-empty Glue bindings (preserving original snapshot Glue order),
     * and all ancestor deformers up to {@code MAX_DEFORMER_DEPTH}. Parts, ArtPaths, and Aliases
     * are omitted completely.
     *
     * @param snapshot immutable model pose snapshot
     * @param targetDrawableIds root drawable IDs (e.g. target ArtMeshes union tracked vertex meshes)
     * @return immutable pruned geometry snapshot
     */
    public static CompiledGeometrySnapshot compileGeometry(
            final ModelPoseSnapshot snapshot, final Set<String> targetDrawableIds) {
        final Map<String, ParameterSpec> paramsById = snapshot.parametersById();
        final Map<String, String> guidToId = snapshot.parameterGuidToId();
        final List<ParameterSpec> parameters = List.copyOf(paramsById.values());

        if (targetDrawableIds.isEmpty() || snapshot.drawables().isEmpty()) {
            return new CompiledGeometrySnapshot(snapshot, parameters, List.of(), List.of(), List.of());
        }

        // 1. Collect active drawables using the exact same eligibility predicate as full compile().
        final List<DrawableNode> allDrawables = snapshot.drawables();
        final Map<String, DrawableNode> activeDrawablesById =
                new HashMap<>(Math.max(16, (int) (allDrawables.size() / 0.75f) + 1));
        for (DrawableNode drawable : allDrawables) {
            if (isActiveDrawable(snapshot, drawable)) {
                activeDrawablesById.put(drawable.id(), drawable);
            }
        }

        final Set<String> requiredDrawableIds =
                new HashSet<>(Math.max(16, (int) (targetDrawableIds.size() / 0.75f) + 1));
        for (String id : targetDrawableIds) {
            if (activeDrawablesById.containsKey(id)) {
                requiredDrawableIds.add(id);
            }
        }
        if (requiredDrawableIds.isEmpty()) {
            return new CompiledGeometrySnapshot(snapshot, parameters, List.of(), List.of(), List.of());
        }

        // 2. Compute undirected transitive closure across non-empty Glue bindings whose both
        // endpoints are active drawables, and retain matching Glues in original snapshot order.
        final List<CompiledGlue> compiledGlues =
                expandAndCompileGlues(snapshot, activeDrawablesById, requiredDrawableIds, paramsById, guidToId);

        // 3. Compile required drawables in snapshot order and collect their ancestor deformers.
        final Map<String, DeformerNode> deformersById = snapshot.deformersById();
        final Set<String> requiredDeformerIds = new HashSet<>();
        final Set<String> walkedDirectParents = new HashSet<>();
        final List<CompiledDrawable> compiledDrawables = new ArrayList<>(requiredDrawableIds.size());
        for (DrawableNode drawable : allDrawables) {
            if (!requiredDrawableIds.contains(drawable.id())) {
                continue;
            }
            compiledDrawables.add(compileDrawable(drawable, paramsById, guidToId));
            final String directParent = drawable.parentDeformerId();
            if (directParent != null && walkedDirectParents.add(directParent)) {
                collectAncestorDeformers(directParent, deformersById, requiredDeformerIds);
            }
        }

        // 4. Compile only required ancestor deformers in snapshot order.
        final List<CompiledDeformer> compiledDeformers;
        if (requiredDeformerIds.isEmpty()) {
            compiledDeformers = List.of();
        } else {
            final List<CompiledDeformer> deformerList = new ArrayList<>(requiredDeformerIds.size());
            for (DeformerNode node : deformersById.values()) {
                if (requiredDeformerIds.contains(node.id())) {
                    deformerList.add(compileDeformer(node, paramsById, guidToId));
                }
            }
            compiledDeformers = List.copyOf(deformerList);
        }

        return new CompiledGeometrySnapshot(
                snapshot, parameters, compiledDeformers, List.copyOf(compiledDrawables), compiledGlues);
    }

    private static boolean isActiveDrawable(final ModelPoseSnapshot snapshot, final DrawableNode drawable) {
        final boolean isMaskSource = snapshot.referencedMaskIds().contains(drawable.id());
        final boolean hasCapturedGeometry =
                drawable.baselinePositions() != null && drawable.baselinePositions().length > 0;
        return drawable.visibleInHierarchy() || isMaskSource || hasCapturedGeometry;
    }

    private static boolean isEffectiveGlue(final GlueNode glue, final Map<String, DrawableNode> activeDrawablesById) {
        return glue.vertexBindings() != null
                && !glue.vertexBindings().isEmpty()
                && glue.drawableAId() != null
                && glue.drawableBId() != null
                && activeDrawablesById.containsKey(glue.drawableAId())
                && activeDrawablesById.containsKey(glue.drawableBId());
    }

    private static List<CompiledGlue> expandAndCompileGlues(
            final ModelPoseSnapshot snapshot,
            final Map<String, DrawableNode> activeDrawablesById,
            final Set<String> requiredDrawableIds,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        if (snapshot.glues().isEmpty()) {
            return List.of();
        }
        final Map<String, List<String>> adjacency = new HashMap<>();
        for (GlueNode glue : snapshot.glues()) {
            if (isEffectiveGlue(glue, activeDrawablesById)) {
                adjacency
                        .computeIfAbsent(glue.drawableAId(), k -> new ArrayList<>())
                        .add(glue.drawableBId());
                adjacency
                        .computeIfAbsent(glue.drawableBId(), k -> new ArrayList<>())
                        .add(glue.drawableAId());
            }
        }
        if (adjacency.isEmpty()) {
            return List.of();
        }
        final ArrayDeque<String> queue = new ArrayDeque<>(requiredDrawableIds);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            final List<String> neighbors = adjacency.get(current);
            if (neighbors == null) {
                continue;
            }
            for (String neighbor : neighbors) {
                if (requiredDrawableIds.add(neighbor)) {
                    queue.add(neighbor);
                }
            }
        }
        final List<CompiledGlue> filteredGlues = new ArrayList<>();
        for (GlueNode glue : snapshot.glues()) {
            if (isEffectiveGlue(glue, activeDrawablesById)
                    && requiredDrawableIds.contains(glue.drawableAId())
                    && requiredDrawableIds.contains(glue.drawableBId())) {
                filteredGlues.add(compileGlue(glue, paramsById, guidToId));
            }
        }
        return filteredGlues.isEmpty() ? List.of() : List.copyOf(filteredGlues);
    }

    private static void collectAncestorParts(
            final String directPartId, final Map<String, PartNode> partsById, final Set<String> requiredPartIds) {
        String partId = directPartId;
        int depth = 0;
        Set<String> visitedInChain = null;
        while (partId != null && depth < MAX_DEFORMER_DEPTH) {
            final PartNode part = partsById.get(partId);
            if (part == null) {
                break;
            }
            if (visitedInChain == null) {
                visitedInChain = new HashSet<>();
            }
            if (!visitedInChain.add(partId)) {
                break;
            }
            requiredPartIds.add(partId);
            partId = part.parentPartId();
            depth++;
        }
    }

    private static CompiledPart compilePart(
            final PartNode part, final Map<String, ParameterSpec> paramsById, final Map<String, String> guidToId) {
        McpSoftwareInterpolation.CompiledKeyformGrid<PartAuthoringSnapshot.Form> grid = null;
        Map<String, PartAuthoringSnapshot.Form> formByGuid = Map.of();
        final PartAuthoringSnapshot snap = part.authoringSnapshot();
        if (snap != null && !snap.forms().isEmpty()) {
            formByGuid = indexPartForms(snap);
            if (!snap.axes().isEmpty() && !snap.cells().isEmpty()) {
                grid = compilePartGrid(snap, part.axisInterpolations(), formByGuid, paramsById, guidToId);
            }
        }
        return new CompiledPart(part, grid, formByGuid);
    }

    private static void collectAncestorDeformers(
            final String directParentId,
            final Map<String, DeformerNode> deformersById,
            final Set<String> requiredDeformerIds) {
        String parentId = directParentId;
        int depth = 0;
        Set<String> visitedInChain = null;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            final DeformerNode deformer = deformersById.get(parentId);
            if (deformer == null) {
                break;
            }
            if (visitedInChain == null) {
                visitedInChain = new HashSet<>();
            }
            if (!visitedInChain.add(parentId)) {
                break;
            }
            requiredDeformerIds.add(parentId);
            parentId = deformer.parentDeformerId();
            depth++;
        }
    }

    private static CompiledDeformer compileDeformer(
            final DeformerNode node, final Map<String, ParameterSpec> paramsById, final Map<String, String> guidToId) {
        McpSoftwareInterpolation.CompiledKeyformGrid<WarpAuthoringSnapshot.Form> warpGrid = null;
        McpSoftwareInterpolation.CompiledKeyformGrid<RotationAuthoringSnapshot.Form> rotationGrid = null;
        if (node.warpSnapshot() != null) {
            final WarpAuthoringSnapshot snap = node.warpSnapshot();
            if (!snap.forms().isEmpty()
                    && !snap.axes().isEmpty()
                    && !snap.cells().isEmpty()) {
                warpGrid = compileWarpGrid(snap, node.axisInterpolations(), paramsById, guidToId);
            }
        } else if (node.rotationSnapshot() != null) {
            final RotationAuthoringSnapshot snap = node.rotationSnapshot();
            if (!snap.forms().isEmpty()
                    && !snap.axes().isEmpty()
                    && !snap.cells().isEmpty()) {
                rotationGrid = compileRotationGrid(snap, node.axisInterpolations(), paramsById, guidToId);
            }
        }
        return new CompiledDeformer(node, warpGrid, rotationGrid);
    }

    private static CompiledDrawable compileDrawable(
            final DrawableNode drawable,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        McpSoftwareInterpolation.CompiledKeyformGrid<ArtMeshAuthoringSnapshot.Form> grid = null;
        Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid = Map.of();
        final ArtMeshAuthoringSnapshot snap = drawable.authoringSnapshot();
        if (snap != null && !snap.forms().isEmpty()) {
            if (!snap.morphKeys().isEmpty()
                    || (!snap.axes().isEmpty() && !snap.cells().isEmpty())) {
                formByGuid = indexDrawableForms(snap);
            }
            if (!snap.axes().isEmpty() && !snap.cells().isEmpty()) {
                grid = compileDrawableGrid(snap, drawable.axisInterpolations(), formByGuid, paramsById, guidToId);
            }
        }
        return new CompiledDrawable(drawable, grid, formByGuid);
    }

    private static CompiledGlue compileGlue(
            final GlueNode glue, final Map<String, ParameterSpec> paramsById, final Map<String, String> guidToId) {
        McpSoftwareInterpolation.CompiledKeyformGrid<GlueAuthoringSnapshot.Form> grid = null;
        final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
        if (snap != null
                && !snap.forms().isEmpty()
                && !snap.axes().isEmpty()
                && !snap.cells().isEmpty()) {
            grid = compileGlueGrid(snap, glue.axisInterpolations(), paramsById, guidToId);
        }
        return new CompiledGlue(glue, grid);
    }

    // ---- Keyform grid compilation helpers ----

    private static Map<String, PartAuthoringSnapshot.Form> indexPartForms(final PartAuthoringSnapshot snap) {
        final Map<String, PartAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (PartAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return formByGuid;
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<PartAuthoringSnapshot.Form> compilePartGrid(
            final PartAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, PartAuthoringSnapshot.Form> formByGuid,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<PartAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final PartAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (PartAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<PartAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final PartAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static Map<String, ArtMeshAuthoringSnapshot.Form> indexDrawableForms(final ArtMeshAuthoringSnapshot snap) {
        final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (ArtMeshAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return formByGuid;
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<ArtMeshAuthoringSnapshot.Form> compileDrawableGrid(
            final ArtMeshAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<ArtMeshAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final ArtMeshAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<ArtMeshAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final ArtMeshAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<WarpAuthoringSnapshot.Form> compileWarpGrid(
            final WarpAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<WarpAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final WarpAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<WarpAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final WarpAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        final Map<String, WarpAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (WarpAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<RotationAuthoringSnapshot.Form> compileRotationGrid(
            final RotationAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<RotationAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final RotationAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<RotationAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final RotationAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        final Map<String, RotationAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (RotationAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static Map<String, ArtPathAuthoringSnapshot.Form> indexArtPathForms(final ArtPathAuthoringSnapshot snap) {
        final Map<String, ArtPathAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (ArtPathAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return formByGuid;
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<ArtPathAuthoringSnapshot.Form> compileArtPathGrid(
            final ArtPathAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, ArtPathAuthoringSnapshot.Form> formByGuid,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<ArtPathAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final ArtPathAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (ArtPathAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<ArtPathAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final ArtPathAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<GlueAuthoringSnapshot.Form> compileGlueGrid(
            final GlueAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<GlueAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final GlueAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<GlueAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final GlueAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        final Map<String, GlueAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (GlueAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }

    private static Map<String, AliasAuthoringSnapshot.Form> indexAliasForms(final AliasAuthoringSnapshot snap) {
        final Map<String, AliasAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (AliasAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        return formByGuid;
    }

    private static McpSoftwareInterpolation.CompiledKeyformGrid<AliasAuthoringSnapshot.Form> compileAliasGrid(
            final AliasAuthoringSnapshot snap,
            final Map<String, ParameterInterpolation> axisInterpolations,
            final Map<String, AliasAuthoringSnapshot.Form> formByGuid,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final List<AliasAuthoringSnapshot.Axis> rawAxes = snap.axes();
        final McpSoftwareInterpolation.CompiledAxis[] axes = new McpSoftwareInterpolation.CompiledAxis[rawAxes.size()];
        for (int i = 0; i < rawAxes.size(); i++) {
            final AliasAuthoringSnapshot.Axis axis = rawAxes.get(i);
            axes[i] = McpSoftwareInterpolation.compileAxis(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    axisInterpolations.get(axis.parameterId().value()),
                    paramsById,
                    guidToId);
        }
        final List<McpSoftwareInterpolation.RawCell> rawCells =
                new ArrayList<>(snap.cells().size());
        for (AliasAuthoringSnapshot.Cell cell : snap.cells()) {
            final List<AliasAuthoringSnapshot.Coordinate> cs = cell.coordinates();
            final String[] guids = new String[cs.size()];
            final float[] vals = new float[cs.size()];
            for (int i = 0; i < cs.size(); i++) {
                final AliasAuthoringSnapshot.Coordinate c = cs.get(i);
                guids[i] = c.parameterGuid();
                vals[i] = c.value();
            }
            rawCells.add(new McpSoftwareInterpolation.RawCell(cell.formGuid(), guids, vals));
        }
        return McpSoftwareInterpolation.CompiledKeyformGrid.build(axes, rawCells, formByGuid);
    }
}
