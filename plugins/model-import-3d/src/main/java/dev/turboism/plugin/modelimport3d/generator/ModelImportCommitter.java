package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ImportProgress;
import dev.turboism.plugin.modelimport3d.planner.ModelTextureAtlasPlanner;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.stream.Collectors;

/** Executes the transactional assembly of a confirmed 3D model import into a {@link CubismModel}. */
public final class ModelImportCommitter {

    private static final int STANDARD_CANVAS_PIXELS = 1024;

    private ModelImportCommitter() {}

    /**
     * Assembles the prepared import inside an active authoring transaction.
     *
     * @param target the target
     * @param prepared the prepared
     * @param atlasPlan the atlas plan
     * @param requestName the request name
     * @param transactions the transactions
     * @param progress the progress
     * @param logger the logger
     * @param targetGuard the target guard
     */
    public static void assembleInTransaction(
            final CubismModel target,
            final PreparedImport prepared,
            final ModelTextureAtlasPlanner.PlannedAtlas atlasPlan,
            final String requestName,
            final AuthoringTransactionService transactions,
            final ImportProgress progress,
            final PluginLogger logger,
            final Runnable targetGuard) {
        targetGuard.run();
        boolean fitCanvas = target.canvas().widthPixels() != STANDARD_CANVAS_PIXELS
                || target.canvas().heightPixels() != STANDARD_CANVAS_PIXELS;
        var existingDeformers = fitCanvas ? SurfacePlacementAuthoring.deformerIds(target) : Set.<DeformerId>of();
        if (prepared.character() != null) {
            var created = NativeModelImport.assemble(
                    target,
                    prepared.character(),
                    atlasPlan,
                    stage -> {
                        logger.info("Native import stage: " + stage);
                        progress.stage(stage);
                    },
                    transactions::batchStoredSourceWrites,
                    progress::meshCreated);
            if (fitCanvas)
                SurfacePlacementAuthoring.fitCanvas(
                        target,
                        existingDeformers,
                        created.meshIds(),
                        prepared.character().geometry().request().placementName());
            targetGuard.run();
            return;
        }
        var existingParameters =
                target.parameters().all().stream().map(p -> p.id()).collect(Collectors.toSet());
        var meshIds = new ArrayList<ArtMeshId>();
        var bindingsBySourceId = new LinkedHashMap<String, ModelImageBinding>();
        var meshImageBindings = new LinkedHashMap<ArtMeshId, ModelImageBinding>();

        if (prepared.simple() != null) {
            var imported = SurfaceImport.assemble(
                    target,
                    prepared.simple(),
                    stage -> progress.step(stage.ordinal(), SurfaceImport.Stage.values().length));
            for (var patch : imported.geometry().patches()) {
                meshIds.add(patch.meshId());
            }
            var patches = prepared.simple().appearance.patches();
            var materials = prepared.simple().appearance.materials();
            for (int i = 0; i < patches.size(); i++) {
                var mat = patches.get(i).material();
                int materialIndex = materials.indexOf(mat);
                var bound = imported.materials().get(i);
                bindingsBySourceId.putIfAbsent("mat-" + materialIndex, bound.binding());
                meshImageBindings.put(imported.geometry().patches().get(i).meshId(), bound.binding());
            }
        } else if (prepared.vertices() != null) {
            progress.writing();
            var created = SurfaceVertexAuthoring.assemble(target, prepared.vertices());
            meshIds.addAll(created.meshes());
            var images = prepared.vertices().images();
            for (int m = 0; m < created.meshes().size(); m++) {
                int imageIndex = images.meshImages.get(m);
                var binding = created.images().get(m);
                var meshId = created.meshes().get(m);
                bindingsBySourceId.putIfAbsent("vert-img-" + imageIndex, binding);
                meshImageBindings.put(meshId, binding);
            }
        } else {
            var created = SurfaceWarpLayerAuthoring.assemble(
                    target,
                    prepared.layered(),
                    stage -> progress.step(stage.ordinal(), SurfaceWarpAuthoring.Stage.values().length));
            meshIds.addAll(created.meshIds());
            var images = prepared.layered().surface().images;
            for (int m = 0; m < created.meshIds().size(); m++) {
                int imageIndex = images.meshImages.get(m);
                var binding = created.imageBindings().get(m);
                var meshId = created.meshIds().get(m);
                bindingsBySourceId.putIfAbsent("layer-img-" + imageIndex, binding);
                meshImageBindings.put(meshId, binding);
            }
        }

        targetGuard.run();
        if (fitCanvas)
            SurfacePlacementAuthoring.fitCanvas(
                    target,
                    existingDeformers,
                    meshIds,
                    prepared.simple() != null
                            ? prepared.simple().request.placementName()
                            : prepared.vertices() != null
                                    ? prepared.vertices().request().placementName()
                                    : prepared.layered().surface().request.placementName());
        ModelTextureAtlasAuthoring.apply(target, meshIds, bindingsBySourceId, meshImageBindings, atlasPlan);
        var group = target.parameterGroups().addGroup(requestName);
        for (var parameter : target.parameters().all())
            if (!existingParameters.contains(parameter.id()))
                target.parameterGroups().moveParameter(parameter.id(), group.id());
    }
}
