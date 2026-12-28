package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.export.IsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.VirtualBoneExportOrchestrator;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class VirtualBoneExportOrchestratorTest {

    private static VirtualBoneRig sampleRig() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("guid-warp"));
        final ParameterBoneMapping mapping = new ParameterBoneMapping(
                "ParamArm", "root", ParameterBoneChannel.ROTATION, -1.0, 0.0, 1.0, -60.0, 0.0, 60.0);
        final SkeletalPhysicsConfig phys = SkeletalPhysicsConfig.defaults("p1", "Phys", "root");
        final WarpBindingDefinition binding = WarpBindingDefinition.defaults("D_WARP_01", "guid-warp");
        return new VirtualBoneRig(
                "rig1",
                "model-1",
                "Arm",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(phys),
                List.of(binding),
                List.of(mapping),
                true);
    }

    @Test
    void embeddedModelExportBakesOnIsolatedCopyAndLeavesSourceAndUndoIntact() {
        final FakeExportHost host = new FakeExportHost(false);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(host);
        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-1"),
                Optional.of("model-1"),
                Optional.of("model.moc3"),
                Optional.empty());

        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                orchestrator.executeIsolatedExport(desc, "model-1", List.of(sampleRig()));

        assertTrue(report.handled());
        assertTrue(report.succeeded());
        assertTrue(report.sourceIntact());
        assertTrue(report.copyDisposed());
        assertTrue(report.bakedKeyformCount() >= 7);
        assertEquals(1, host.nativeExportsDriven);
        assertEquals(1, host.copiesDisposed);
        assertFalse(orchestrator.isInExportWindow());
    }

    @Test
    void motionExportBakesDeterministicPhysicsFramesOnIsolatedCopy() {
        final FakeExportHost host = new FakeExportHost(false);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(host);
        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.MOTION,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.of("doc-1"),
                Optional.of("model-1"),
                Optional.of("idle.motion3.json"),
                Optional.empty());

        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                orchestrator.executeIsolatedExport(desc, "model-1", List.of(sampleRig()));

        assertTrue(report.handled());
        assertTrue(report.succeeded());
        assertTrue(report.sourceIntact());
        assertTrue(report.copyDisposed());
        assertTrue(report.bakedKeyformCount() >= 30);
        assertEquals(1, host.motionFrameSetsApplied);
    }

    @Test
    void exportFailureStillDisposesIsolatedCopyAndPreservesSourceInvariants() {
        final FakeExportHost host = new FakeExportHost(true);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(host);
        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-1"),
                Optional.of("model-1"),
                Optional.of("model.moc3"),
                Optional.empty());

        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                orchestrator.executeIsolatedExport(desc, "model-1", List.of(sampleRig()));

        assertTrue(report.handled());
        assertFalse(report.succeeded());
        assertTrue(report.sourceIntact());
        assertTrue(report.copyDisposed());
        assertEquals(1, host.copiesDisposed);
        assertFalse(orchestrator.isInExportWindow());
    }

    @Test
    void nonRuntimeExportPassesThroughUntouched() {
        final FakeExportHost host = new FakeExportHost(false);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(host);
        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.MODEL_PNG,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.empty(),
                Optional.of("model-1"),
                Optional.of("preview.png"),
                Optional.empty());

        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                orchestrator.executeIsolatedExport(desc, "model-1", List.of(sampleRig()));

        assertFalse(report.handled());
        assertTrue(report.succeeded());
        assertEquals(0, host.nativeExportsDriven);
    }

    @Test
    void exportRecognizesBackingPrefixedDeformerAndIsolatesUnrelatedRegularDeformers() {
        final BoneDefinition root = new BoneDefinition(
                "spine",
                "Spine",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("turboism_bone_deformer_spine"),
                Optional.empty(),
                List.of(),
                Optional.of("turboism_bone_deformer_spine"));
        final VirtualBoneRig rigWithBackingOnly = new VirtualBoneRig(
                "rig_spine",
                "model-backing",
                "SpineRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        assertTrue(VirtualBoneExportOrchestrator.isManagedBoneDeformer("turboism_bone_deformer_spine"));
        assertFalse(VirtualBoneExportOrchestrator.isManagedBoneDeformer("D_WARP_REGULAR"));

        final FakeExportHost host = new FakeExportHost(false);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(host);
        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-2"),
                Optional.of("model-backing"),
                Optional.of("spine.moc3"),
                Optional.empty());

        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                orchestrator.executeIsolatedExport(desc, "model-backing", List.of(rigWithBackingOnly));
        assertTrue(report.handled());
        assertTrue(report.succeeded());
        assertEquals(1, host.appliedPlans.size());
        assertEquals("turboism_bone_deformer_spine", host.appliedPlans.get(0).warpDeformerId());
    }

    private static final class FakeExportHost implements IsolatedExportHostOperations {
        private final boolean failOnExport;
        int nativeExportsDriven;
        int copiesDisposed;
        int motionFrameSetsApplied;
        final List<WarpDeformerBaker.WarpBakePlan> appliedPlans = new ArrayList<>();

        FakeExportHost(final boolean failOnExport) {
            this.failOnExport = failOnExport;
        }

        @Override
        public SourceInvariants snapshotSourceInvariants(final String modelGuid) {
            return new SourceInvariants(modelGuid, "sha256:source-immutable", 7);
        }

        @Override
        public IsolatedCopyHandle cloneToIsolatedCopy(final String modelGuid) {
            return new IsolatedCopyHandle("copy-1", modelGuid);
        }

        @Override
        public List<Point2> readWarpRestControlPoints(final IsolatedCopyHandle copy, final String warpDeformerId) {
            return List.of(
                    new Point2(0.0f, 0.0f), new Point2(100.0f, 0.0f),
                    new Point2(0.0f, 100.0f), new Point2(100.0f, 100.0f));
        }

        @Override
        public void applyWarpBakePlanToCopy(final IsolatedCopyHandle copy, final WarpDeformerBaker.WarpBakePlan plan) {
            appliedPlans.add(plan);
        }

        @Override
        public void applyMotionFramesToCopy(
                final IsolatedCopyHandle copy,
                final String warpDeformerId,
                final Map<Double, List<Point2>> framesByTimeSeconds) {
            motionFrameSetsApplied++;
        }

        @Override
        public void driveNativeExportOnCopy(
                final IsolatedCopyHandle copy, final ExportLifecycleEvent.Descriptor descriptor) {
            if (failOnExport) {
                throw new IllegalStateException("Simulated export failure");
            }
            nativeExportsDriven++;
        }

        @Override
        public void disposeIsolatedCopy(final IsolatedCopyHandle copy) {
            copiesDisposed++;
        }
    }
}
