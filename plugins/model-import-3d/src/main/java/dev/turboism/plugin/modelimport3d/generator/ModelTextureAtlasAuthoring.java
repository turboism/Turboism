package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.LocalizedIllegalStateException;
import dev.turboism.plugin.modelimport3d.planner.ModelTextureAtlasPlanner;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.ModelImagePlacement;
import java.util.*;

/**
 * Authoring coordinator for append-only texture atlas creation, layout application,
 * and mesh UV binding verification within an ambient authoring transaction.
 */
public final class ModelTextureAtlasAuthoring {

    private ModelTextureAtlasAuthoring() {}

    /** Result for 3D model import. */
    public record Result(List<TextureAtlasId> createdAtlasIds, AtlasPageAppendPlan appliedPlan) {
        /**
         * Creates a new {@code Result} instance.
         *
         * @param createdAtlasIds the created atlas ids
         * @param appliedPlan the applied plan
         */
        public Result {
            createdAtlasIds = List.copyOf(createdAtlasIds);
        }
    }

    /**
     * Returns or handles apply.
     *
     * @param model the model
     * @param meshIds the mesh ids
     * @param bindingsBySourceId the bindings by source id
     * @param meshImageBindings the mesh image bindings
     * @param plan the plan
     * @return the apply result
     */
    public static Result apply(
            CubismModel model,
            List<ArtMeshId> meshIds,
            Map<String, ModelImageBinding> bindingsBySourceId,
            Map<ArtMeshId, ModelImageBinding> meshImageBindings,
            ModelTextureAtlasPlanner.PlannedAtlas plan) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(meshIds, "meshIds");
        Objects.requireNonNull(bindingsBySourceId, "bindingsBySourceId");
        Objects.requireNonNull(meshImageBindings, "meshImageBindings");
        Objects.requireNonNull(plan, "plan");

        var textures = model.textures();
        if (!textures.supportsAppendTextureAtlasPages()) {
            throw new LocalizedIllegalStateException(
                    "error.texture-atlas-unavailable",
                    "Texture atlas feature is unavailable in the current environment.");
        }

        // Remap placements using textureId -> ModelImageBinding -> ModelImagePlacement
        var placements = new ArrayList<ModelImagePlacement>();
        for (var p : plan.placements()) {
            var binding = bindingsBySourceId.get(p.textureId());
            if (binding == null) {
                throw new IllegalStateException("Placement references unmapped source texture: " + p.textureId());
            }
            placements.add(new ModelImagePlacement(
                    binding.modelImageId(), p.pageIndex(), p.x(), p.y(), p.width(), p.height()));
        }

        var appendPlan = new AtlasPageAppendPlan(
                plan.pageWidth(), plan.pageHeight(), plan.pageCount(), plan.pageNames(), placements);

        List<TextureAtlasId> createdIds;
        try {
            createdIds = textures.appendTextureAtlasPages(appendPlan);
        } catch (Exception failure) {
            throw new LocalizedIllegalStateException(
                    "error.atlas-layout-failed",
                    failure,
                    "Failed to apply texture atlas layout. Please check the file or try again.");
        }

        if (createdIds == null || createdIds.size() != plan.pageCount()) {
            throw new IllegalStateException("Created atlas count (" + (createdIds == null ? 0 : createdIds.size())
                    + ") does not match planned page count (" + plan.pageCount() + ")");
        }

        var imageToExpectedPageId = new HashMap<ModelImageId, TextureAtlasId>();
        for (var p : appendPlan.placements()) {
            imageToExpectedPageId.put(p.modelImageId(), createdIds.get(p.pageIndex()));
        }

        // Fail-closed verification: every mesh must resolve to its expected atlas page
        final var observedInputs = textures.textureInputs(meshIds);
        for (var meshId : meshIds) {
            var observed = observedInputs.get(meshId);
            var input = (observed == null ? Optional.<ArtMeshTextureInput>empty() : observed)
                    .orElseThrow(
                            () -> new IllegalStateException("Mesh lacks texture input after atlas append: " + meshId));
            if (input.kind() != ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION) {
                throw new IllegalStateException(
                        "Mesh " + meshId + " was not bound to TEXTURE_ATLAS_REGION, was: " + input.kind());
            }
            var binding = meshImageBindings.get(meshId);
            if (binding == null) {
                throw new IllegalStateException("Mesh lacks model image binding for page verification: " + meshId);
            }
            var expectedAtlasId = imageToExpectedPageId.get(binding.modelImageId());
            if (expectedAtlasId == null) {
                throw new IllegalStateException("Model image lacks atlas page placement: " + binding.modelImageId());
            }
            if (!input.textureAtlasId().equals(Optional.of(expectedAtlasId))) {
                throw new IllegalStateException("Mesh " + meshId + " bound to wrong atlas page: expected "
                        + expectedAtlasId + " but was " + input.textureAtlasId());
            }
        }

        return new Result(createdIds, appendPlan);
    }
}
