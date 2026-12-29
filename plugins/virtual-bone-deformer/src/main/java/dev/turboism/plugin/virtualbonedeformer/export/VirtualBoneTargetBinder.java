package dev.turboism.plugin.virtualbonedeformer.export;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pure collaborator responsible for binding currently selected native WarpDeformers and ArtMeshes
 * to a virtual bone rig and resolving target ArtMesh IDs for native Glue Skinning compilation.
 */
public final class VirtualBoneTargetBinder {

    private VirtualBoneTargetBinder() {}

    /**
     * Outcome of binding selected native objects to a bone.
     *
     * @param updatedRig rig with deduplicated warp bindings and updated bone linked targets
     * @param boundCount number of selected native targets (WarpDeformers + ArtMeshes) processed
     */
    public record BindResult(VirtualBoneRig updatedRig, int boundCount) {}

    /**
     * Binds selected native WarpDeformers (into {@link VirtualBoneRig#warpBindings()}, preserving
     * existing {@link SkinningMethod}) and selected native ArtMeshes (into
     * {@link BoneDefinition#linkedTargetGuids()}) while filtering out virtual-bone backing
     * deformers and non-WarpDeformer deformers.
     *
     * @param rig owning virtual bone rig
     * @param bone target bone receiving linked ArtMesh bindings
     * @param selection latest cached selection summary for the model (may be {@code null})
     * @param activeModel active Cubism model when available for deformer type validation
     * @return updated rig and bound target count, or empty when no valid native target is selected
     */
    public static Optional<BindResult> bindSelectedTargets(
            final VirtualBoneRig rig,
            final BoneDefinition bone,
            final SelectionSummary selection,
            final Optional<CubismModel> activeModel) {
        final SelectionSummary effectiveSelection = selection != null ? selection : SelectionSummary.empty();
        final Map<String, Deformer> modelDeformersById = indexModelDeformers(activeModel, rig.modelGuid());
        final Set<String> selectedWarpIds = new LinkedHashSet<>();
        for (final DeformerId deformerId : effectiveSelection.selectedDeformerIds()) {
            if (deformerId == null
                    || deformerId.value() == null
                    || deformerId.value().isBlank()) {
                continue;
            }
            final String id = deformerId.value();
            if (BoneDeformerIdentity.isBoneDeformerId(id)) {
                continue;
            }
            if (!modelDeformersById.isEmpty()) {
                final Deformer existing = modelDeformersById.get(id);
                if (existing != null && !(existing instanceof WarpDeformer)) {
                    continue;
                }
            }
            selectedWarpIds.add(id);
        }

        final Set<String> selectedArtMeshIds = new LinkedHashSet<>();
        for (final ArtMeshId artMeshId : effectiveSelection.selectedArtMeshIds()) {
            if (artMeshId != null
                    && artMeshId.value() != null
                    && !artMeshId.value().isBlank()) {
                selectedArtMeshIds.add(artMeshId.value());
            }
        }

        if (selectedWarpIds.isEmpty() && selectedArtMeshIds.isEmpty()) {
            return Optional.empty();
        }

        final SkinningMethod preferredMethod = rig.warpBindings().stream()
                .map(WarpBindingDefinition::skinningMethod)
                .findFirst()
                .orElse(SkinningMethod.DQS);
        final List<WarpBindingDefinition> updatedWarpBindings = new ArrayList<>(rig.warpBindings());
        final Set<String> existingWarpIds = new LinkedHashSet<>();
        for (final WarpBindingDefinition binding : rig.warpBindings()) {
            existingWarpIds.add(binding.warpDeformerId());
            if (!binding.warpDeformerGuid().isBlank()) {
                existingWarpIds.add(binding.warpDeformerGuid());
            }
        }
        for (final String warpId : selectedWarpIds) {
            if (existingWarpIds.add(warpId)) {
                updatedWarpBindings.add(new WarpBindingDefinition(
                        warpId,
                        warpId,
                        preferredMethod,
                        WarpBindingDefinition.DEFAULT_MAX_ROTATION_STEP_DEG,
                        List.of(),
                        WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_RADIUS,
                        WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_FALLOFF));
            }
        }

        final Set<String> updatedLinkedTargets = new LinkedHashSet<>(bone.linkedTargetGuids());
        updatedLinkedTargets.addAll(selectedArtMeshIds);
        final List<BoneDefinition> updatedBones = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition b : rig.bones()) {
            updatedBones.add(
                    b.boneId().equals(bone.boneId()) ? b.withLinkedTargetGuids(List.copyOf(updatedLinkedTargets)) : b);
        }

        final VirtualBoneRig updatedRig =
                rig.withWarpBindings(updatedWarpBindings).withBones(updatedBones);
        return Optional.of(new BindResult(updatedRig, selectedWarpIds.size() + selectedArtMeshIds.size()));
    }

    /**
     * Resolves deduplicated target ArtMesh IDs for native Glue Skinning compilation from bone
     * linked targets, native children (validated against the active model's drawables when
     * available), and the latest cached selection summary.
     *
     * @param rig virtual bone rig being compiled
     * @param selection latest cached selection summary for the model (may be {@code null})
     * @param activeModel active Cubism model when available
     * @return deduplicated list of target ArtMesh IDs
     */
    public static List<String> resolveTargetArtMeshIds(
            final VirtualBoneRig rig, final SelectionSummary selection, final Optional<CubismModel> activeModel) {
        final Set<String> knownArtMeshIds = indexModelArtMeshIds(activeModel, rig.modelGuid());
        final Set<String> knownDeformerIds = new LinkedHashSet<>(
                indexModelDeformers(activeModel, rig.modelGuid()).keySet());
        for (final WarpBindingDefinition binding : rig.warpBindings()) {
            knownDeformerIds.add(binding.warpDeformerId());
            if (!binding.warpDeformerGuid().isBlank()) {
                knownDeformerIds.add(binding.warpDeformerGuid());
            }
        }
        for (final BoneDefinition bone : rig.bones()) {
            bone.backingDeformerId().ifPresent(knownDeformerIds::add);
        }

        final Set<String> resolved = new LinkedHashSet<>();
        for (final BoneDefinition bone : rig.bones()) {
            collectCandidateArtMeshIds(bone.linkedTargetGuids(), knownArtMeshIds, knownDeformerIds, resolved);
            collectCandidateArtMeshIds(bone.childNativeObjectGuids(), knownArtMeshIds, knownDeformerIds, resolved);
        }

        if (selection != null) {
            for (final ArtMeshId artMeshId : selection.selectedArtMeshIds()) {
                if (artMeshId != null
                        && artMeshId.value() != null
                        && !artMeshId.value().isBlank()) {
                    resolved.add(artMeshId.value());
                }
            }
        }
        return List.copyOf(resolved);
    }

    private static void collectCandidateArtMeshIds(
            final List<String> candidates,
            final Set<String> knownArtMeshIds,
            final Set<String> knownDeformerIds,
            final Set<String> out) {
        for (final String candidate : candidates) {
            if (candidate == null || candidate.isBlank() || BoneDeformerIdentity.isBoneDeformerId(candidate)) {
                continue;
            }
            if (!knownArtMeshIds.isEmpty()) {
                if (knownArtMeshIds.contains(candidate)) {
                    out.add(candidate);
                }
            } else if (!knownDeformerIds.contains(candidate)) {
                out.add(candidate);
            }
        }
    }

    private static Map<String, Deformer> indexModelDeformers(
            final Optional<CubismModel> activeModel, final String modelGuid) {
        if (activeModel.isEmpty()) {
            return Map.of();
        }
        final CubismModel model = activeModel.get();
        if (model.id() == null || !modelGuid.equals(model.id().value())) {
            return Map.of();
        }
        try {
            final Deformers deformers = model.deformers();
            if (deformers == null || deformers.all() == null) {
                return Map.of();
            }
            final Map<String, Deformer> byId = new LinkedHashMap<>();
            for (final Deformer deformer : deformers.all()) {
                if (deformer != null && deformer.id() != null && deformer.id().value() != null) {
                    byId.put(deformer.id().value(), deformer);
                }
            }
            return byId;
        } catch (final RuntimeException unavailable) {
            return Map.of();
        }
    }

    private static Set<String> indexModelArtMeshIds(final Optional<CubismModel> activeModel, final String modelGuid) {
        if (activeModel.isEmpty()) {
            return Set.of();
        }
        final CubismModel model = activeModel.get();
        if (model.id() == null || !modelGuid.equals(model.id().value())) {
            return Set.of();
        }
        try {
            final Drawables drawables = model.drawables();
            if (drawables == null || drawables.all() == null) {
                return Set.of();
            }
            final Set<String> ids = new LinkedHashSet<>();
            for (final Drawable drawable : drawables.all()) {
                if (drawable != null
                        && drawable.id() != null
                        && drawable.id().value() != null
                        && !drawable.id().value().isBlank()) {
                    ids.add(drawable.id().value());
                }
            }
            return ids;
        } catch (final RuntimeException unavailable) {
            return Set.of();
        }
    }
}
