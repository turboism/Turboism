package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Compiles a {@link VirtualBoneRig} into a {@link NativeRigCompilationPlan} targeting native
 * Cubism {@code RotationDeformer} chains, Glue Skinning ({@link SkinningService}), and
 * {@link PhysicsSettings}.
 */
public final class NativeRigCompiler {

    private static final float DEFAULT_MAX_ROTATION_DEG = 45.0f;
    private static final int DEFAULT_PHYSICS_FPS = 60;

    private NativeRigCompiler() {}

    /**
     * Synthesizes a complete native Cubism compilation plan for {@code rig} and the specified
     * target ArtMesh IDs.
     *
     * @param rig source virtual bone rig
     * @param targetArtMeshIds ArtMesh IDs to bind with native Glue Skinning
     * @return immutable compilation plan
     */
    public static NativeRigCompilationPlan compile(final VirtualBoneRig rig, final List<String> targetArtMeshIds) {
        Objects.requireNonNull(rig, "rig");
        final List<String> meshIds = targetArtMeshIds == null ? List.of() : targetArtMeshIds;

        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final List<BoneDefinition> ordered = restPose.orderedBones();

        final Map<String, String> boneToDeformerId = new LinkedHashMap<>();
        final Map<String, String> boneToParamId = new LinkedHashMap<>();
        final List<NativeRigCompilationPlan.RotationDeformerSpec> deformerSpecs = new ArrayList<>(ordered.size());

        for (final BoneDefinition bone : ordered) {
            final String sanitized = sanitizeId(bone.boneId());
            final String deformerId = BoneDeformerIdentity.forBone(bone.boneId());
            final String paramId = "ParamVBoneRot_" + sanitized;
            boneToDeformerId.put(bone.boneId(), deformerId);
            boneToParamId.put(bone.boneId(), paramId);

            final Optional<String> parentDeformerId = bone.parentBoneId().map(boneToDeformerId::get);
            final WorldTransform rest = restPose.restWorld(bone.boneId());
            deformerSpecs.add(new NativeRigCompilationPlan.RotationDeformerSpec(
                    bone.boneId(),
                    deformerId,
                    bone.name(),
                    parentDeformerId,
                    (float) rest.worldX(),
                    (float) rest.worldY(),
                    (float) rest.worldRotationXDeg(),
                    (float) Math.max(1.0, bone.length()),
                    paramId,
                    DEFAULT_MAX_ROTATION_DEG));
        }

        final List<String> chainIds = deformerSpecs.stream()
                .map(NativeRigCompilationPlan.RotationDeformerSpec::deformerId)
                .toList();
        final List<SkinningService.ApplyRequest> skinningRequests = new ArrayList<>();
        if (chainIds.size() >= 2) {
            for (final String meshId : meshIds) {
                if (meshId != null && !meshId.isBlank()) {
                    skinningRequests.add(new SkinningService.ApplyRequest(
                            meshId, chainIds, SkinningService.SkinningOptions.defaults()));
                }
            }
        }

        final Optional<PhysicsSettings.DocumentSpec> physicsSpec = buildPhysicsDocument(rig, boneToParamId, restPose);

        return new NativeRigCompilationPlan(rig.rigId(), deformerSpecs, skinningRequests, physicsSpec);
    }

    private static Optional<PhysicsSettings.DocumentSpec> buildPhysicsDocument(
            final VirtualBoneRig rig, final Map<String, String> boneToParamId, final RigPoseState restPose) {
        final List<SkeletalPhysicsConfig> active = rig.physicsConfigs().stream()
                .filter(SkeletalPhysicsConfig::enabled)
                .toList();
        if (active.isEmpty()) {
            return Optional.empty();
        }
        final List<PhysicsSettings.GroupSpec> groups = new ArrayList<>(active.size());
        float gravityX = 0.0f;
        float gravityY = -1.0f;
        float windX = 0.0f;
        float windY = 0.0f;

        for (final SkeletalPhysicsConfig cfg : active) {
            final BoneDefinition bone = restPose.bone(cfg.boneId());
            if (bone == null) {
                continue;
            }
            windX = (float) cfg.wind();
            gravityY = cfg.gravity() == 0.0 ? -1.0f : (float) Math.signum(cfg.gravity());

            final String outputParam =
                    boneToParamId.getOrDefault(cfg.boneId(), "ParamVBoneRot_" + sanitizeId(cfg.boneId()));
            final String inputParam =
                    bone.parentBoneId().map(boneToParamId::get).orElse("ParamAngleZ");

            final float mobility = (float) Math.max(0.05, Math.min(1.0, cfg.inertia()));
            final float delay = (float) Math.max(0.1, Math.min(1.0, cfg.damping()));
            final float acceleration = (float) Math.max(0.1, Math.min(5.0, cfg.strength() / 60.0));
            final float radius = (float) Math.max(1.0, bone.length());

            final List<PhysicsSettings.PendulumVertex> vertices = List.of(
                    new PhysicsSettings.PendulumVertex(0.0f, 0.0f, 1.0f, 1.0f, 1.0f, 1.0f),
                    new PhysicsSettings.PendulumVertex(0.0f, radius, mobility, delay, acceleration, radius));

            final List<PhysicsSettings.InputBinding> inputs = List.of(new PhysicsSettings.InputBinding(
                    new ParameterId(inputParam), "Angle", 100.0f, false, 1.0f, 0.0f, 0.0f));
            final List<PhysicsSettings.OutputBinding> outputs = List.of(new PhysicsSettings.OutputBinding(
                    new ParameterId(outputParam),
                    1,
                    "Angle",
                    (float) Math.min(100.0, Math.abs(cfg.rotateInfluence()) * 100.0),
                    false,
                    1.0f,
                    0.0f,
                    0.0f));

            groups.add(new PhysicsSettings.GroupSpec(
                    "VBonePhysics_" + sanitizeId(cfg.id()),
                    cfg.name(),
                    true,
                    -10.0f,
                    0.0f,
                    10.0f,
                    -10.0f,
                    0.0f,
                    10.0f,
                    inputs,
                    outputs,
                    vertices));
        }

        if (groups.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(
                new PhysicsSettings.DocumentSpec(gravityX, gravityY, windX, windY, DEFAULT_PHYSICS_FPS, groups));
    }

    /**
     * Merges generated virtual-bone physics groups into an existing model {@link PhysicsSettings}
     * document, upserting generated {@code VBonePhysics_*} groups by ID while preserving all
     * unrelated user physics groups and existing global gravity/wind/FPS settings when present.
     *
     * @param existing existing model physics settings, or {@code null} when unavailable
     * @param generated compiled virtual-bone physics document specification
     * @return merged physics document specification ready for {@code replacePhysicsSettings}
     */
    public static PhysicsSettings.DocumentSpec mergePhysicsSettings(
            final PhysicsSettings existing, final PhysicsSettings.DocumentSpec generated) {
        Objects.requireNonNull(generated, "generated");
        if (existing == null) {
            return generated;
        }
        final float gravityX = Float.isFinite(existing.gravityX()) ? existing.gravityX() : generated.gravityX();
        final float gravityY = Float.isFinite(existing.gravityY()) ? existing.gravityY() : generated.gravityY();
        final float windX = Float.isFinite(existing.windX()) ? existing.windX() : generated.windX();
        final float windY = Float.isFinite(existing.windY()) ? existing.windY() : generated.windY();
        final Integer settingFps = existing.settingFps() != null && existing.settingFps() > 0
                ? existing.settingFps()
                : generated.settingFps();

        final Map<String, PhysicsSettings.GroupSpec> mergedById = new LinkedHashMap<>();
        final List<PhysicsSettingsSource> existingSources = existing.sources();
        if (existingSources != null) {
            for (final PhysicsSettingsSource source : existingSources) {
                if (source == null || source.id() == null || source.id().isBlank()) {
                    continue;
                }
                final String name = source.name() == null || source.name().isBlank() ? source.id() : source.name();
                mergedById.put(
                        source.id(),
                        new PhysicsSettings.GroupSpec(
                                source.id(),
                                name,
                                source.enabled(),
                                source.normalizationPositionMin(),
                                source.normalizationPositionDefault(),
                                source.normalizationPositionMax(),
                                source.normalizationAngleMin(),
                                source.normalizationAngleDefault(),
                                source.normalizationAngleMax(),
                                source.inputs() == null ? List.of() : source.inputs(),
                                source.outputs() == null ? List.of() : source.outputs(),
                                source.vertices() == null ? List.of() : source.vertices()));
            }
        }
        for (final PhysicsSettings.GroupSpec group : generated.groups()) {
            mergedById.put(group.id(), group);
        }
        return new PhysicsSettings.DocumentSpec(
                gravityX, gravityY, windX, windY, settingFps, List.copyOf(mergedById.values()));
    }

    private static String sanitizeId(final String raw) {
        return raw.replaceAll("[^A-Za-z0-9_]", "_");
    }
}
