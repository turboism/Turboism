package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.BoneWeight;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.storage.VirtualBoneRigStore;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class VirtualBoneRigStoreTest {

    @Test
    void storagePathIsSanitizedUnderPluginDataRoot() {
        final StoragePath path = VirtualBoneRigStore.storagePathForModel("model:guid/with spaces@1");
        assertEquals(StorageRoot.DATA, path.root());
        assertTrue(path.relativePath().startsWith("rigs/"));
        assertTrue(path.relativePath().endsWith(".json"));
        assertTrue(!path.relativePath().contains(".."));
    }

    @Test
    void fullRigRoundTripsThroughJsonDeterministically() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                100.0,
                new BoneTransform(10.0, 20.0, 15.0, 1.0, 1.0, 0.0, 0.0),
                new BoneTransform(1.0, 2.0, 5.0, 1.0, 1.0, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("guid-warp-1"),
                Optional.empty(),
                List.of(),
                Optional.of("turboism_bone_deformer_root"));
        final BoneDefinition child = new BoneDefinition(
                "child",
                "Child",
                Optional.of("root"),
                80.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NO_SCALE,
                true,
                true,
                List.of());
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik1",
                "ArmIK",
                0,
                "root",
                Optional.of("child"),
                Optional.empty(),
                150.0,
                40.0,
                -1,
                0.85,
                12.0,
                true,
                true,
                false,
                true);
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc1",
                "CopyRot",
                1,
                "root",
                List.of("child"),
                1.0,
                2.0,
                3.0,
                0.0,
                0.0,
                0.0,
                0.75,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                true,
                false,
                true);
        final SkeletalPhysicsConfig phys = SkeletalPhysicsConfig.defaults("phys1", "Hair4Dof", "child");
        final WarpBindingDefinition warp = new WarpBindingDefinition(
                "D_WARP_01",
                "guid-warp-1",
                SkinningMethod.DQS,
                15.0,
                List.of(new ControlPointWeights(0, List.of(new BoneWeight("root", 0.6), new BoneWeight("child", 0.4)))),
                120.0,
                2.0);
        final ParameterBoneMapping param = new ParameterBoneMapping(
                "ParamAngleX", "root", ParameterBoneChannel.ROTATION, -30.0, 0.0, 30.0, -45.0, 0.0, 45.0);

        final VirtualBoneRig original = new VirtualBoneRig(
                "rig_1",
                "model-guid-123",
                "Character Arm",
                Optional.of(new PartId("PartArm")),
                List.of(root, child),
                List.of(ik),
                List.of(tc),
                List.of(phys),
                List.of(warp),
                List.of(param),
                true);

        final String json = VirtualBoneRigStore.serialize(List.of(original));
        final List<VirtualBoneRig> restored = VirtualBoneRigStore.parse(json);

        assertEquals(1, restored.size());
        assertEquals(original, restored.get(0));
        assertTrue(VirtualBoneRigStore.parse("").isEmpty());
    }
}
