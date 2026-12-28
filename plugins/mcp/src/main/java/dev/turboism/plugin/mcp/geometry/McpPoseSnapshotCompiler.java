package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator.*;

import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Precompiled keyform grid and snapshot compiler for {@link McpSoftwarePoseEvaluator}. */
final class McpPoseSnapshotCompiler {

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
            compiledDeformers.add(new CompiledDeformer(node, warpGrid, rotationGrid));
        }

        final List<CompiledDrawable> activeDrawables =
                new ArrayList<>(snapshot.drawables().size());
        for (DrawableNode drawable : snapshot.drawables()) {
            final boolean isMaskSource = snapshot.referencedMaskIds().contains(drawable.id());
            final boolean hasCapturedGeometry =
                    drawable.baselinePositions() != null && drawable.baselinePositions().length > 0;
            if (!drawable.visibleInHierarchy() && !isMaskSource && !hasCapturedGeometry) {
                continue;
            }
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
            activeDrawables.add(new CompiledDrawable(drawable, grid, formByGuid));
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
            McpSoftwareInterpolation.CompiledKeyformGrid<GlueAuthoringSnapshot.Form> grid = null;
            final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
            if (snap != null
                    && !snap.forms().isEmpty()
                    && !snap.axes().isEmpty()
                    && !snap.cells().isEmpty()) {
                grid = compileGlueGrid(snap, glue.axisInterpolations(), paramsById, guidToId);
            }
            compiledGlues.add(new CompiledGlue(glue, grid));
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
