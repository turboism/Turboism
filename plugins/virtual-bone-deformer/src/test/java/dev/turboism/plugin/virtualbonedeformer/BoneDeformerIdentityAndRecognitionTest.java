package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.storage.BoneDeformerProjectRecognizer;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class BoneDeformerIdentityAndRecognitionTest {

    @Test
    void deterministicIdGenerationProducesValidPrefixedCubismIdsWithoutDoublePrefix() {
        assertEquals("turboism_bone_deformer_spine_root", BoneDeformerIdentity.createDeformerId("spine_root"));
        assertEquals("turboism_bone_deformer_spine_root", BoneDeformerIdentity.createDeformerId("spine-root"));
        assertEquals("turboism_bone_deformer_spine_root", BoneDeformerIdentity.createDeformerId("  spine / root  "));
        // Idempotent when already prefixed.
        assertEquals(
                "turboism_bone_deformer_spine_root",
                BoneDeformerIdentity.createDeformerId("turboism_bone_deformer_spine_root"));
        assertEquals("turboism_bone_deformer_rig1_boneA", BoneDeformerIdentity.forRigBone("rig1", "boneA"));
        assertEquals(new DeformerId("turboism_bone_deformer_arm_01"), BoneDeformerIdentity.toDeformerId("arm_01"));

        assertThrows(IllegalArgumentException.class, () -> BoneDeformerIdentity.createDeformerId(null));
        assertThrows(IllegalArgumentException.class, () -> BoneDeformerIdentity.createDeformerId("   "));
        assertThrows(IllegalArgumentException.class, () -> BoneDeformerIdentity.createDeformerId("///---"));
        assertThrows(
                IllegalArgumentException.class,
                () -> BoneDeformerIdentity.createDeformerId(BoneDeformerIdentity.DEFORMER_ID_PREFIX));
    }

    @Test
    void prefixRecognitionIsolatesNonMatchingRegularDeformers() {
        assertTrue(BoneDeformerIdentity.isBoneDeformerId("turboism_bone_deformer_root"));
        assertTrue(BoneDeformerIdentity.isBoneDeformerId("turboism_bone_deformer_01"));
        assertEquals(Optional.of("root"), BoneDeformerIdentity.extractSuffix("turboism_bone_deformer_root"));

        // Non-matching regular deformers and malformed variants must be rejected.
        assertFalse(BoneDeformerIdentity.isBoneDeformerId(null));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId(""));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("turboism_bone_deformer_"));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("turboism_bone_deformer_   "));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("TURBOISM_BONE_DEFORMER_root"));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("my_turboism_bone_deformer_root"));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("D_WARP_01"));
        assertFalse(BoneDeformerIdentity.isBoneDeformerId("D_ROT_HEAD"));
        assertTrue(BoneDeformerIdentity.extractSuffix("D_WARP_01").isEmpty());
    }

    @Test
    void projectScannerRecognizesOnlyPrefixedDeformersAndPreservesNativeHierarchy() {
        final Deformer regularBody = fakeDeformer(
                WarpDeformer.class, "D_WARP_BODY", "BodyWarp", Optional.empty(), Optional.of(new PartId("PartBody")));
        final Deformer regularHead = fakeDeformer(
                RotationDeformer.class,
                "D_ROT_HEAD",
                "HeadRot",
                Optional.of("D_WARP_BODY"),
                Optional.of(new PartId("PartHead")));
        final Deformer boneRoot = fakeDeformer(
                WarpDeformer.class,
                "turboism_bone_deformer_hair_root",
                "HairRoot",
                Optional.of("D_ROT_HEAD"),
                Optional.of(new PartId("PartHair")));
        final Deformer boneTip = fakeDeformer(
                WarpDeformer.class,
                "turboism_bone_deformer_hair_tip",
                "HairTip",
                Optional.of("turboism_bone_deformer_hair_root"),
                Optional.of(new PartId("PartHair")));

        final CubismModel model = fakeModel("model-scan", List.of(regularBody, regularHead, boneRoot, boneTip));
        final List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> recognized =
                BoneDeformerProjectRecognizer.scanModel(model);

        assertEquals(2, recognized.size());
        assertEquals("turboism_bone_deformer_hair_root", recognized.get(0).deformerId());
        assertEquals(Optional.of("D_ROT_HEAD"), recognized.get(0).parentDeformerId());
        assertEquals(Optional.of(new PartId("PartHair")), recognized.get(0).parentPartId());
        assertTrue(recognized.get(0).warpDeformer());

        assertEquals("turboism_bone_deformer_hair_tip", recognized.get(1).deformerId());
        assertEquals(
                Optional.of("turboism_bone_deformer_hair_root"),
                recognized.get(1).parentDeformerId());
    }

    @Test
    void reconciliationRebindsSidecarEvenWhenGuidsChangeAndRecoversSidecarlessProjectBoneDeformers() {
        final BoneDefinition existingRoot = new BoneDefinition(
                "hair_root",
                "HairRoot",
                Optional.empty(),
                90.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("stale-old-guid"));
        final VirtualBoneRig sidecarRig = new VirtualBoneRig(
                "rig_hair",
                "model-rec",
                "HairRig",
                Optional.empty(),
                List.of(existingRoot),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults("hair_root", "")),
                List.of(),
                true);

        final List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> projectDeformers = List.of(
                new BoneDeformerProjectRecognizer.RecognizedProjectDeformer(
                        "turboism_bone_deformer_hair_root",
                        "HairRoot",
                        Optional.of("D_ROT_HEAD"),
                        Optional.of(new PartId("PartHair")),
                        true,
                        true,
                        false),
                new BoneDeformerProjectRecognizer.RecognizedProjectDeformer(
                        "turboism_bone_deformer_cape_root",
                        "CapeRoot",
                        Optional.of("D_WARP_BODY"),
                        Optional.of(new PartId("PartCape")),
                        true,
                        true,
                        false),
                new BoneDeformerProjectRecognizer.RecognizedProjectDeformer(
                        "turboism_bone_deformer_cape_tip",
                        "CapeTip",
                        Optional.of("turboism_bone_deformer_cape_root"),
                        Optional.of(new PartId("PartCape")),
                        true,
                        true,
                        false));

        final BoneDeformerProjectRecognizer.ReconciliationResult result =
                BoneDeformerProjectRecognizer.reconcile("model-rec", List.of(sidecarRig), projectDeformers);

        assertEquals(
                Set.of(
                        "turboism_bone_deformer_hair_root",
                        "turboism_bone_deformer_cape_root",
                        "turboism_bone_deformer_cape_tip"),
                result.recognizedDeformerIds());
        assertEquals(Set.of("turboism_bone_deformer_hair_root"), result.matchedDeformerIds());
        assertEquals(
                Set.of("turboism_bone_deformer_cape_root", "turboism_bone_deformer_cape_tip"),
                result.recoveredDeformerIds());
        assertEquals(2, result.rigs().size());

        // Sidecar rig was re-bound to turboism_bone_deformer_hair_root and preserved native parent D_ROT_HEAD.
        final VirtualBoneRig reboundHair = result.rigs().get(0);
        final BoneDefinition reboundBone = reboundHair.findBone("hair_root").orElseThrow();
        assertEquals(Optional.of("turboism_bone_deformer_hair_root"), reboundBone.backingDeformerId());
        assertEquals(Optional.of("D_ROT_HEAD"), reboundBone.parentNativeDeformerGuid());
        assertEquals(
                "turboism_bone_deformer_hair_root",
                reboundHair.warpBindings().get(0).warpDeformerId());

        // Sidecar-less cape deformers were recovered with bone-to-bone AND native parent hierarchy intact.
        final VirtualBoneRig recoveredCape = result.rigs().get(1);
        final BoneDefinition capeRoot = recoveredCape.findBone("cape_root").orElseThrow();
        final BoneDefinition capeTip = recoveredCape.findBone("cape_tip").orElseThrow();
        assertEquals(Optional.of("D_WARP_BODY"), capeRoot.parentNativeDeformerGuid());
        assertEquals(Optional.of("turboism_bone_deformer_cape_root"), capeRoot.backingDeformerId());
        assertEquals(Optional.of("cape_root"), capeTip.parentBoneId());
        assertTrue(capeTip.parentNativeDeformerGuid().isEmpty());
        assertEquals(Optional.of("turboism_bone_deformer_cape_tip"), capeTip.backingDeformerId());
        assertEquals(2, recoveredCape.warpBindings().size());
    }

    private static CubismModel fakeModel(final String modelGuid, final List<Deformer> deformersList) {
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> "all".equals(method.getName()) ? deformersList : null);
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ModelId(modelGuid);
                    case "deformers" -> deformers;
                    default -> null;
                });
    }

    private static Deformer fakeDeformer(
            final Class<? extends Deformer> iface,
            final String id,
            final String name,
            final Optional<String> parentDeformerId,
            final Optional<PartId> parentPartId) {
        return (Deformer) Proxy.newProxyInstance(
                iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "parentDeformerId" -> parentDeformerId.map(DeformerId::new);
                    case "parentPartId" -> parentPartId;
                    case "visible" -> true;
                    case "locked" -> false;
                    default -> null;
                });
    }
}
