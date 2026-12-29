package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompilationPlan;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.export.SdkIsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.VirtualBoneExportOrchestrator;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpKeyformPositions;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class VirtualBoneDeformerProductionWiringTest {

    @Test
    void bakeRigToWarpDeformersReadsRealControlPointsAndWritesKeyformsInsideSingleTransaction() {
        final String modelGuid = "model-bake-real";
        final List<Point2> realRestPoints = List.of(
                new Point2(10.0f, 20.0f), new Point2(60.0f, 20.0f), new Point2(10.0f, 70.0f), new Point2(60.0f, 70.0f));
        final FakeWarpDeformer fakeWarp = new FakeWarpDeformer("D_WARP_REAL", "ParamAngleZ", realRestPoints);
        final ProductionHostHarness harness = new ProductionHostHarness(modelGuid, List.of(fakeWarp.asProxy()));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final VirtualBoneRig rig = sampleRigWithParameter(modelGuid, "D_WARP_REAL", "ParamAngleZ");
        final List<WarpDeformerBaker.WarpBakePlan> plans = plugin.bakeRigToWarpDeformers(rig);

        assertEquals(1, harness.executeCount.get(), "Baking must run inside a single undoable transaction");
        assertEquals(1, plans.size());
        assertEquals("ParamAngleZ", plans.get(0).parameterId());
        assertEquals(1, fakeWarp.ordinaryWriteCalls.get(), "Must write baked keyforms back to WarpDeformer");
        assertEquals(3, fakeWarp.lastWrittenEdits.size());

        // Verify the non-zero parameter keyform actually deformed the real control points (not a 0..100 dummy grid).
        final List<Point2> restWritten = fakeWarp.lastWrittenEdits.get(1).controlPoints();
        final List<Point2> rotatedWritten = fakeWarp.lastWrittenEdits.get(2).controlPoints();
        assertEquals(realRestPoints.get(0).x(), restWritten.get(0).x(), 1e-2f);
        assertEquals(realRestPoints.get(0).y(), restWritten.get(0).y(), 1e-2f);
        assertNotEquals(restWritten.get(1).y(), rotatedWritten.get(1).y(), 1e-2f);

        assertFalse(harness.notifications.isEmpty());
        final StatusNotification lastStatus = harness.notifications.get(harness.notifications.size() - 1);
        assertEquals("INFO", lastStatus.severity());
        assertTrue(lastStatus.message().contains("status.baked"));

        plugin.disable();
    }

    @Test
    void bakeRigToWarpDeformersReportsHonestWarningsWhenModelBindingsOrTransactionUnavailable() {
        final String modelGuid = "model-bake-fail";
        final VirtualBoneRig rigWithBinding = sampleRigWithParameter(modelGuid, "D_WARP_MISSING", "ParamAngleZ");
        final VirtualBoneRig rigWithoutBindings = new VirtualBoneRig(
                "rig-empty",
                modelGuid,
                "Empty",
                Optional.empty(),
                List.of(new BoneDefinition(
                        "b0",
                        "Root",
                        Optional.empty(),
                        50.0,
                        BoneTransform.IDENTITY,
                        BoneTransform.IDENTITY,
                        BoneInheritMode.NORMAL,
                        true,
                        false,
                        List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        // 1) No bindings -> WARNING, empty plans, never status.baked.
        final ProductionHostHarness h1 = new ProductionHostHarness(modelGuid, List.of());
        final VirtualBoneDeformerPlugin p1 = new VirtualBoneDeformerPlugin();
        p1.init(h1.context);
        p1.enable();
        assertTrue(p1.bakeRigToWarpDeformers(rigWithoutBindings).isEmpty());
        assertEquals("WARNING", h1.lastNotification().severity());
        assertTrue(h1.lastNotification().message().contains("status.bake_no_bindings"));
        p1.disable();

        // 2) No active model -> WARNING, empty plans.
        final ProductionHostHarness h2 = new ProductionHostHarness(null, List.of());
        final VirtualBoneDeformerPlugin p2 = new VirtualBoneDeformerPlugin();
        p2.init(h2.context);
        p2.enable();
        assertTrue(p2.bakeRigToWarpDeformers(rigWithBinding).isEmpty());
        assertEquals("WARNING", h2.lastNotification().severity());
        assertTrue(h2.lastNotification().message().contains("status.bake_no_active_model"));
        p2.disable();

        // 3) Bound WarpDeformer missing from active model -> WARNING, empty plans.
        final ProductionHostHarness h3 = new ProductionHostHarness(modelGuid, List.of());
        final VirtualBoneDeformerPlugin p3 = new VirtualBoneDeformerPlugin();
        p3.init(h3.context);
        p3.enable();
        assertTrue(p3.bakeRigToWarpDeformers(rigWithBinding).isEmpty());
        assertEquals("WARNING", h3.lastNotification().severity());
        assertTrue(h3.lastNotification().message().contains("status.bake_failed"));
        p3.disable();

        // 4) AuthoringTransactionService unavailable -> WARNING, empty plans.
        final FakeWarpDeformer fakeWarp = new FakeWarpDeformer(
                "D_WARP_MISSING",
                "ParamAngleZ",
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(0f, 10f), new Point2(10f, 10f)));
        final ProductionHostHarness h4 = new ProductionHostHarness(modelGuid, List.of(fakeWarp.asProxy()));
        h4.transactionsAvailable = false;
        final VirtualBoneDeformerPlugin p4 = new VirtualBoneDeformerPlugin();
        p4.init(h4.context);
        p4.enable();
        assertTrue(p4.bakeRigToWarpDeformers(rigWithBinding).isEmpty());
        assertEquals("WARNING", h4.lastNotification().severity());
        assertTrue(h4.lastNotification().message().contains("status.bake_failed"));
        p4.disable();
    }

    @Test
    void compileRigToNativeObjectsCreatesRotationHierarchyAppliesSkinningAndReplacesPhysicsInSingleTransaction() {
        final String modelGuid = "model-compile-real";
        final ProductionHostHarness harness = new ProductionHostHarness(modelGuid, List.of());
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final VirtualBoneRig rig = sampleTwoBoneRigWithPhysics(modelGuid);
        final NativeRigCompilationPlan plan = plugin.compileRigToNativeObjects(rig, List.of("ArtMesh_Hair"));

        assertTrue(plugin.lastCompilationSucceeded());
        assertEquals(1, harness.executeCount.get(), "Compilation must run inside a single undoable transaction");
        assertEquals(2, plan.rotationDeformers().size());
        assertEquals(2, harness.createdRotations.size());
        assertEquals(plan.rotationDeformers().get(0).deformerId(), harness.createdRotations.get(0).assignedId);
        assertEquals(plan.rotationDeformers().get(1).deformerId(), harness.createdRotations.get(1).assignedId);
        assertEquals(
                plan.rotationDeformers().get(0).deformerId(),
                harness.createdRotations.get(1).parentId,
                "Child RotationDeformer must be reparented under parent RotationDeformer");
        assertEquals(1, harness.createdRotations.get(0).addedRotationParams.size());
        assertEquals(1, harness.createdRotations.get(1).addedRotationParams.size());
        assertEquals(1, harness.appliedSkinningRequests.size());
        assertEquals("ArtMesh_Hair", harness.appliedSkinningRequests.get(0).artMeshId());
        assertEquals(1, harness.replacedPhysicsDocuments.size());
        assertEquals("INFO", harness.lastNotification().severity());
        assertTrue(harness.lastNotification().message().contains("status.compiled"));

        plugin.disable();
    }

    @Test
    void compileRigToNativeObjectsPreservesExistingUserPhysicsGroupsAndGlobalSettings() {
        final String modelGuid = "model-compile-merge-physics";
        final ProductionHostHarness harness = new ProductionHostHarness(modelGuid, List.of());
        final PhysicsSettingsSource existingUserGroup = fakePhysicsSource(
                "UserPhysics_Skirt",
                "Skirt Sway",
                true,
                List.of(new PhysicsSettings.InputBinding(
                        new ParameterId("ParamBodyAngleX"), "X", 100.0f, false, 1.0f, 1.0f, 1.0f)),
                List.of(new PhysicsSettings.OutputBinding(
                        new ParameterId("ParamSkirtSway"), 1, "Angle", 100.0f, false, 1.0f, 0.0f, 0.0f)),
                List.of(
                        new PhysicsSettings.PendulumVertex(0.0f, 0.0f, 1.0f, 1.0f, 1.0f, 1.0f),
                        new PhysicsSettings.PendulumVertex(0.0f, 10.0f, 0.8f, 0.9f, 1.5f, 10.0f)));
        final PhysicsSettingsSource staleGeneratedGroup =
                fakePhysicsSource("VBonePhysics_phys_1", "Stale HairPhys", false, List.of(), List.of(), List.of());
        harness.existingPhysicsSettings = new PhysicsSettings() {
            @Override
            public float gravityX() {
                return 0.1f;
            }

            @Override
            public float gravityY() {
                return -1.0f;
            }

            @Override
            public float windX() {
                return 0.35f;
            }

            @Override
            public float windY() {
                return 0.05f;
            }

            @Override
            public Integer settingFps() {
                return 120;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return List.of(existingUserGroup, staleGeneratedGroup);
            }
        };

        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final VirtualBoneRig rig = sampleTwoBoneRigWithPhysics(modelGuid);
        plugin.compileRigToNativeObjects(rig, List.of());

        assertTrue(plugin.lastCompilationSucceeded());
        assertEquals(1, harness.replacedPhysicsDocuments.size());
        final PhysicsSettings.DocumentSpec merged = harness.replacedPhysicsDocuments.get(0);
        assertEquals(0.1f, merged.gravityX(), 1e-5f);
        assertEquals(-1.0f, merged.gravityY(), 1e-5f);
        assertEquals(0.35f, merged.windX(), 1e-5f);
        assertEquals(0.05f, merged.windY(), 1e-5f);
        assertEquals(120, merged.settingFps());
        assertEquals(2, merged.groups().size(), "Existing user group must be preserved and VBone group upserted");
        assertEquals("UserPhysics_Skirt", merged.groups().get(0).id());
        assertEquals("Skirt Sway", merged.groups().get(0).name());
        assertEquals(1, merged.groups().get(0).inputs().size());
        assertEquals(1, merged.groups().get(0).outputs().size());
        assertEquals(2, merged.groups().get(0).vertices().size());
        assertEquals("VBonePhysics_phys_1", merged.groups().get(1).id());
        assertTrue(merged.groups().get(1).enabled(), "Generated VBonePhysics group must replace stale copy");

        plugin.disable();
    }

    @Test
    void compileRigToNativeObjectsFailsClosedWhenRequiredServicesUnavailable() {
        final String modelGuid = "model-compile-fail";
        final VirtualBoneRig rig = sampleTwoBoneRigWithPhysics(modelGuid);

        // 1) SkinningService unavailable when targetArtMeshIds requested -> fail closed.
        final ProductionHostHarness h1 = new ProductionHostHarness(modelGuid, List.of());
        h1.skinningAvailable = false;
        final VirtualBoneDeformerPlugin p1 = new VirtualBoneDeformerPlugin();
        p1.init(h1.context);
        p1.enable();
        p1.compileRigToNativeObjects(rig, List.of("ArtMesh_Hair"));
        assertFalse(p1.lastCompilationSucceeded());
        assertEquals(0, h1.createdRotations.size());
        assertEquals("WARNING", h1.lastNotification().severity());
        assertTrue(h1.lastNotification().message().contains("status.compile_failed"));
        p1.disable();

        // 2) replacePhysicsSettings unsupported -> transaction rolls back, never notifies status.compiled.
        final ProductionHostHarness h2 = new ProductionHostHarness(modelGuid, List.of());
        h2.physicsWriteSupported = false;
        final VirtualBoneDeformerPlugin p2 = new VirtualBoneDeformerPlugin();
        p2.init(h2.context);
        p2.enable();
        p2.compileRigToNativeObjects(rig, List.of("ArtMesh_Hair"));
        assertFalse(p2.lastCompilationSucceeded());
        assertEquals("WARNING", h2.lastNotification().severity());
        assertTrue(h2.lastNotification().message().contains("status.compile_failed"));
        p2.disable();

        // 3) No active model -> fail closed.
        final ProductionHostHarness h3 = new ProductionHostHarness(null, List.of());
        final VirtualBoneDeformerPlugin p3 = new VirtualBoneDeformerPlugin();
        p3.init(h3.context);
        p3.enable();
        p3.compileRigToNativeObjects(rig, List.of());
        assertFalse(p3.lastCompilationSucceeded());
        assertEquals("WARNING", h3.lastNotification().severity());
        assertTrue(h3.lastNotification().message().contains("status.compile_failed"));
        p3.disable();
    }

    @Test
    void productionExportDoesNotCancelNativeMocOrMotionExportWhenFileDeliveryUnavailable() {
        final String modelGuid = "model-prod-export";
        final List<Point2> restPoints = List.of(
                new Point2(5.0f, 5.0f), new Point2(55.0f, 5.0f), new Point2(5.0f, 55.0f), new Point2(55.0f, 55.0f));
        final FakeWarpDeformer fakeWarp = new FakeWarpDeformer("D_WARP_EXP", "ParamAngleZ", restPoints);
        final ProductionHostHarness harness = new ProductionHostHarness(modelGuid, List.of(fakeWarp.asProxy()));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable(); // Production wiring — NO setExportHostOperations(...) call!

        plugin.upsertRig(sampleRigWithParameter(modelGuid, "D_WARP_EXP", "ParamAngleZ"));

        // 1) Native .moc3 export must NOT be vetoed/cancelled when output bytes cannot be written to disk.
        final ExportLifecycleEvent.Descriptor mocDescriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-prod-exp"),
                Optional.of(modelGuid),
                Optional.of("character.moc3"),
                Optional.empty());
        final ExportLifecycleEvent.BeforeVeto mocVeto = new ExportLifecycleEvent.BeforeVeto(mocDescriptor);
        plugin.onExportLifecycle(mocVeto);

        assertFalse(mocVeto.isCancelled(), "Must never cancel native .moc3 export when file delivery is unavailable");
        assertEquals(0, harness.exportMocCount.get(), "Must not invoke in-memory exportMoc only to discard bytes");
        assertTrue(plugin.lastExportReport().isPresent());
        assertFalse(plugin.lastExportReport().get().handled());
        assertTrue(plugin.lastExportReport().get().sourceIntact());
        assertEquals(restPoints, fakeWarp.currentPoints);
        assertEquals("WARNING", harness.lastNotification().severity());
        assertTrue(harness.lastNotification().message().contains("status.export_passthrough_bake_required"));

        // 2) Native .motion3 export must also pass through without being blocked.
        final ExportLifecycleEvent.Descriptor motionDescriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.MOTION,
                ExportLifecycleEvent.Origin.SDK_FILE_COMMAND,
                Optional.of("doc-prod-exp"),
                Optional.of(modelGuid),
                Optional.of("idle.motion3.json"),
                Optional.empty());
        final ExportLifecycleEvent.BeforeVeto motionVeto = new ExportLifecycleEvent.BeforeVeto(motionDescriptor);
        plugin.onExportLifecycle(motionVeto);

        assertFalse(motionVeto.isCancelled(), "Must never block native .motion3 export");
        assertEquals("WARNING", harness.lastNotification().severity());
        assertTrue(harness.lastNotification().message().contains("status.export_passthrough_bake_required"));

        plugin.disable();
    }

    @Test
    void sdkIsolatedExportHostOperationsExecutesDryRunAndFailsClosedWhenIsolationUnavailable() {
        final String modelGuid = "model-prod-export-dryrun";
        final List<Point2> restPoints =
                List.of(new Point2(5f, 5f), new Point2(55f, 5f), new Point2(5f, 55f), new Point2(55f, 55f));
        final FakeWarpDeformer fakeWarp = new FakeWarpDeformer("D_WARP_EXP", "ParamAngleZ", restPoints);
        final ProductionHostHarness harness = new ProductionHostHarness(modelGuid, List.of(fakeWarp.asProxy()));
        final SdkIsolatedExportHostOperations hostOps =
                new SdkIsolatedExportHostOperations(harness.context, NoopPluginLogger.INSTANCE);
        final VirtualBoneExportOrchestrator orchestrator = new VirtualBoneExportOrchestrator(hostOps);
        final VirtualBoneRig rig = sampleRigWithParameter(modelGuid, "D_WARP_EXP", "ParamAngleZ");

        final ExportLifecycleEvent.Descriptor mocDesc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-dryrun"),
                Optional.of(modelGuid),
                Optional.of("character.moc3"),
                Optional.empty());

        assertFalse(hostOps.canDeliverNativeExport(mocDesc));
        assertFalse(orchestrator.canDeliverNativeExport(mocDesc));

        // 1) Programmatic dry-run export executes cleanly, populates lastMocExport, and leaves live points untouched.
        final VirtualBoneExportOrchestrator.ExportBakeReport okReport =
                orchestrator.executeIsolatedExport(mocDesc, modelGuid, List.of(rig));
        assertTrue(okReport.handled());
        assertTrue(okReport.succeeded());
        assertTrue(okReport.sourceIntact());
        assertTrue(okReport.copyDisposed());
        assertTrue(okReport.bakedKeyformCount() >= 3);
        assertEquals(1, harness.dryRunCount.get());
        assertEquals(1, harness.exportMocCount.get());
        assertTrue(hostOps.lastMocExport().isPresent());
        assertEquals(restPoints, fakeWarp.currentPoints, "Dry-run rollback must leave live control points untouched");

        // 2) History unavailable -> fails closed without wedging exportWindow.
        harness.historyAvailable = false;
        final VirtualBoneExportOrchestrator.ExportBakeReport historyFail =
                orchestrator.executeIsolatedExport(mocDesc, modelGuid, List.of(rig));
        assertTrue(historyFail.handled());
        assertFalse(historyFail.succeeded());
        assertFalse(orchestrator.isInExportWindow());

        // 3) Dry-run unavailable -> fails closed cleanly on subsequent call.
        harness.historyAvailable = true;
        harness.dryRunAvailable = false;
        final VirtualBoneExportOrchestrator.ExportBakeReport dryRunFail =
                orchestrator.executeIsolatedExport(mocDesc, modelGuid, List.of(rig));
        assertTrue(dryRunFail.handled());
        assertFalse(dryRunFail.succeeded());
        assertFalse(orchestrator.isInExportWindow());
    }

    private static VirtualBoneRig sampleRigWithParameter(
            final String modelGuid, final String warpDeformerId, final String paramId) {
        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "Root",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(warpDeformerId));
        final ParameterBoneMapping mapping = new ParameterBoneMapping(
                paramId, "b_root", ParameterBoneChannel.ROTATION, -30.0, 0.0, 30.0, -45.0, 0.0, 45.0);
        return new VirtualBoneRig(
                "rig-1",
                modelGuid,
                "TestRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults(warpDeformerId, warpDeformerId)),
                List.of(mapping),
                true);
    }

    private static VirtualBoneRig sampleTwoBoneRigWithPhysics(final String modelGuid) {
        final BoneDefinition parent = new BoneDefinition(
                "b_parent",
                "HairRoot",
                Optional.empty(),
                60.0,
                new BoneTransform(10.0, 20.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition child = new BoneDefinition(
                "b_child",
                "HairTip",
                Optional.of("b_parent"),
                50.0,
                new BoneTransform(60.0, 0.0, 15.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final SkeletalPhysicsConfig physics = SkeletalPhysicsConfig.defaults("phys-1", "HairPhys", "b_child");
        return new VirtualBoneRig(
                "rig-hair",
                modelGuid,
                "HairRig",
                Optional.empty(),
                List.of(parent, child),
                List.of(),
                List.of(),
                List.of(physics),
                List.of(),
                List.of(),
                true);
    }

    private static final class FakeWarpDeformer {
        final String id;
        final String paramId;
        final List<Point2> restPoints;
        List<Point2> currentPoints;
        final AtomicInteger ordinaryWriteCalls = new AtomicInteger();
        List<WarpKeyformPositions> lastWrittenEdits = List.of();

        FakeWarpDeformer(final String id, final String paramId, final List<Point2> restPoints) {
            this.id = id;
            this.paramId = paramId;
            this.restPoints = List.copyOf(restPoints);
            this.currentPoints = List.copyOf(restPoints);
        }

        WarpAuthoringSnapshot snapshot() {
            final WarpAuthoringSnapshot.Axis axis = new WarpAuthoringSnapshot.Axis(
                    "guid-" + paramId, new ParameterId(paramId), -30.0f, 0.0f, 30.0f, List.of(-30.0f, 0.0f, 30.0f));
            final List<WarpAuthoringSnapshot.Cell> cells = List.of(
                    new WarpAuthoringSnapshot.Cell(
                            "form-min", List.of(new WarpAuthoringSnapshot.Coordinate("guid-" + paramId, -30.0f))),
                    new WarpAuthoringSnapshot.Cell(
                            "form-def", List.of(new WarpAuthoringSnapshot.Coordinate("guid-" + paramId, 0.0f))),
                    new WarpAuthoringSnapshot.Cell(
                            "form-max", List.of(new WarpAuthoringSnapshot.Coordinate("guid-" + paramId, 30.0f))));
            final List<WarpAuthoringSnapshot.Form> forms = List.of(
                    new WarpAuthoringSnapshot.Form("form-min", currentPoints),
                    new WarpAuthoringSnapshot.Form("form-def", currentPoints),
                    new WarpAuthoringSnapshot.Form("form-max", currentPoints));
            return new WarpAuthoringSnapshot(new DeformerId(id), "src-" + id, 1, 1, false, List.of(axis), cells, forms);
        }

        WarpDeformer asProxy() {
            return (WarpDeformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(),
                    new Class<?>[] {WarpDeformer.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new DeformerId(id);
                        case "name" -> id;
                        case "evaluationSnapshot" ->
                            new WarpEvaluationSnapshot(
                                    new DeformerId(id),
                                    "src-" + id,
                                    1,
                                    1,
                                    false,
                                    currentPoints,
                                    currentPoints,
                                    Optional.of("form-def"),
                                    true,
                                    true,
                                    false,
                                    false);
                        case "authoringSnapshot" -> snapshot();
                        case "setOrdinaryKeyformPositions", "setOrdinaryKeyformCanvasPositions" -> {
                            ordinaryWriteCalls.incrementAndGet();
                            @SuppressWarnings("unchecked")
                            final List<WarpKeyformPositions> edits = (List<WarpKeyformPositions>) args[1];
                            lastWrittenEdits = List.copyOf(edits);
                            if (!edits.isEmpty()) {
                                currentPoints = List.copyOf(edits.get(0).controlPoints());
                            }
                            yield null;
                        }
                        case "setCurrentKeyformCanvasPositions" -> {
                            @SuppressWarnings("unchecked")
                            final List<Point2> pts = (List<Point2>) args[1];
                            currentPoints = List.copyOf(pts);
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "FakeWarpDeformer[" + id + "]";
                        default -> null;
                    });
        }
    }

    private static final class RecordedRotation {
        final String name;
        String assignedId;
        float baseAngle;
        RotationDeformerForm form;
        String parentId;
        final List<String> addedRotationParams = new ArrayList<>();

        RecordedRotation(final String name) {
            this.name = name;
        }
    }

    private static final class ProductionHostHarness {
        final List<StatusNotification> notifications = new ArrayList<>();
        final List<RecordedRotation> createdRotations = new ArrayList<>();
        final List<SkinningService.ApplyRequest> appliedSkinningRequests = new ArrayList<>();
        final List<PhysicsSettings.DocumentSpec> replacedPhysicsDocuments = new ArrayList<>();
        final AtomicInteger executeCount = new AtomicInteger();
        final AtomicInteger dryRunCount = new AtomicInteger();
        final AtomicInteger exportMocCount = new AtomicInteger();

        boolean transactionsAvailable = true;
        boolean dryRunAvailable = true;
        boolean skinningAvailable = true;
        boolean physicsWriteSupported = true;
        boolean historyAvailable = true;
        PhysicsSettings existingPhysicsSettings;

        final PluginContext context;

        ProductionHostHarness(final String activeModelGuid, final List<Deformer> deformersList) {
            final DisposableScope scope = new DisposableScope();
            final InMemoryPluginStorage storage = new InMemoryPluginStorage();
            final Map<Object, RecordedRotation> proxyToRotation = new LinkedHashMap<>();

            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(),
                    new Class<?>[] {Deformers.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" -> deformersList;
                        case "createRotation" -> {
                            final RecordedRotation rec = new RecordedRotation((String) args[0]);
                            createdRotations.add(rec);
                            final RotationDeformer rotProxy = (RotationDeformer) Proxy.newProxyInstance(
                                    RotationDeformer.class.getClassLoader(),
                                    new Class<?>[] {RotationDeformer.class},
                                    (rp, rm, ra) -> switch (rm.getName()) {
                                        case "id" -> new DeformerId(rec.assignedId == null ? rec.name : rec.assignedId);
                                        case "setId" -> {
                                            rec.assignedId = ((DeformerId) ra[0]).value();
                                            yield null;
                                        }
                                        case "setBaseAngle" -> {
                                            rec.baseAngle = (Float) ra[0];
                                            yield null;
                                        }
                                        case "replaceForm" -> {
                                            rec.form = (RotationDeformerForm) ra[0];
                                            yield null;
                                        }
                                        case "setParent" -> {
                                            if (ra[0] instanceof Deformer parentDef) {
                                                rec.parentId = parentDef.id().value();
                                            }
                                            yield null;
                                        }
                                        case "addRotationParameter" -> {
                                            final ParameterId pid = (ParameterId) ra[1];
                                            rec.addedRotationParams.add(pid.value());
                                            yield pid;
                                        }
                                        case "hashCode" -> System.identityHashCode(rp);
                                        case "equals" -> rp == ra[0];
                                        case "toString" -> "FakeRotationDeformer[" + rec.name + "]";
                                        default -> null;
                                    });
                            proxyToRotation.put(rotProxy, rec);
                            yield rotProxy;
                        }
                        default -> null;
                    });

            final CubismModel model = activeModelGuid == null
                    ? null
                    : (CubismModel) Proxy.newProxyInstance(
                            CubismModel.class.getClassLoader(),
                            new Class<?>[] {CubismModel.class},
                            (proxy, method, args) -> switch (method.getName()) {
                                case "id" -> new ModelId(activeModelGuid);
                                case "deformers" -> deformers;
                                case "physicsSettings" -> existingPhysicsSettings;
                                case "replacePhysicsSettings" -> {
                                    if (!physicsWriteSupported) {
                                        throw new UnsupportedOperationException("Physics write unavailable");
                                    }
                                    replacedPhysicsDocuments.add((PhysicsSettings.DocumentSpec) args[0]);
                                    yield null;
                                }
                                case "exportMoc" -> {
                                    exportMocCount.incrementAndGet();
                                    final byte[] mocBytes = new byte[64];
                                    mocBytes[0] = 'M';
                                    mocBytes[1] = 'O';
                                    mocBytes[2] = 'C';
                                    mocBytes[3] = '3';
                                    yield new CubismMocExport(mocBytes, List.of(), (CubismMocExportSettings) args[0]);
                                }
                                default -> null;
                            });

            final CubismHistory history = new CubismHistory() {
                @Override
                public HistorySnapshot snapshot() {
                    if (!historyAvailable) {
                        return HistorySnapshot.unavailable();
                    }
                    return new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1L, 1L, 0, List.of(), false, false);
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    return new HistoryMoveResult(HistoryMoveResult.Outcome.NO_CHANGE, snapshot(), Optional.empty());
                }
            };

            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    if (!transactionsAvailable) {
                        return AuthoringTransactionResult.unavailable("test.tx.unavailable");
                    }
                    executeCount.incrementAndGet();
                    final HistorySnapshot before = history.snapshot();
                    try {
                        final T value = work.run();
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-" + executeCount.get(),
                                options.label(),
                                before,
                                before,
                                Optional.of("entry-" + executeCount.get()));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (final Exception failure) {
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-rb-" + executeCount.get(), options.label(), before, before, Optional.empty());
                        return AuthoringTransactionResult.rolledBack(receipt, "test.tx.rolled-back");
                    }
                }

                @Override
                public <T> AuthoringTransactionResult<T> executeDryRun(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    if (!transactionsAvailable || !dryRunAvailable) {
                        return AuthoringTransactionResult.unavailable("test.tx.dry-run-unavailable");
                    }
                    dryRunCount.incrementAndGet();
                    final HistorySnapshot before = history.snapshot();
                    // Snapshot fake warp points so we simulate true native rollback!
                    final Map<WarpDeformer, List<Point2>> savedPoints = new LinkedHashMap<>();
                    for (final Deformer d : deformersList) {
                        if (d instanceof WarpDeformer w) {
                            savedPoints.put(
                                    w, List.copyOf(w.evaluationSnapshot().canvasControlPoints()));
                        }
                    }
                    try {
                        final T value = work.run();
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "dry-" + dryRunCount.get(), options.label(), before, before, Optional.empty());
                        return AuthoringTransactionResult.noChange(value, receipt);
                    } catch (final Exception failure) {
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "dry-rb-" + dryRunCount.get(), options.label(), before, before, Optional.empty());
                        return AuthoringTransactionResult.rolledBack(receipt, "test.tx.dry-run-failed");
                    } finally {
                        // Unconditionally roll back every mutation just like Cubism's native dry-run scope.
                        for (final Map.Entry<WarpDeformer, List<Point2>> entry : savedPoints.entrySet()) {
                            entry.getKey()
                                    .setCurrentKeyformCanvasPositions(
                                            entry.getKey().evaluationSnapshot(), entry.getValue());
                        }
                    }
                }
            };

            final SkinningService skinningService = new SkinningService() {
                @Override
                public Inspection inspect() {
                    return new Inspection(skinningAvailable, List.of("ArtMesh_Hair"), List.of(), List.of());
                }

                @Override
                public List<String> apply(final String artMeshId, final List<String> rotationDeformerIds) {
                    if (!skinningAvailable) {
                        throw new UnsupportedOperationException("Skinning unavailable");
                    }
                    appliedSkinningRequests.add(new ApplyRequest(artMeshId, rotationDeformerIds));
                    return List.of("Glue_" + artMeshId);
                }

                @Override
                public List<String> apply(final ApplyRequest request) {
                    if (!skinningAvailable) {
                        throw new UnsupportedOperationException("Skinning unavailable");
                    }
                    appliedSkinningRequests.add(request);
                    return List.of("Glue_" + request.artMeshId());
                }
            };

            final CubismModelAccess modelAccess = () -> {
                if (model == null) {
                    throw new IllegalStateException("No active model");
                }
                return model;
            };

            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "model" -> modelAccess;
                        case "history" -> history;
                        case "authoringTransactions" ->
                            transactionsAvailable ? txService : AuthoringTransactionService.unavailable();
                        case "skinning" -> skinningAvailable ? skinningService : SkinningService.unavailable();
                        default -> Optional.empty();
                    });

            final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                    UiHostCapabilityService.class.getClassLoader(),
                    new Class<?>[] {UiHostCapabilityService.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> true;
                        case "notifyStatus" -> {
                            notifications.add((StatusNotification) args[0]);
                            yield (Registration) () -> {};
                        }
                        default -> null;
                    });

            final ActionRegistry actions = (id, action) -> () -> {};

            this.context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "logger" -> NoopPluginLogger.INSTANCE;
                        case "localization" ->
                            (PluginLocalization) Proxy.newProxyInstance(
                                    PluginLocalization.class.getClassLoader(),
                                    new Class<?>[] {PluginLocalization.class},
                                    (p, m, a) -> switch (m.getName()) {
                                        case "locale" -> Locale.ROOT;
                                        case "contains" -> true;
                                        default -> a != null && a.length > 0 ? String.valueOf(a[0]) : "";
                                    });
                        case "storage" -> storage;
                        case "uiScheduler" -> FakeDirectUiScheduler.direct();
                        case "disposableScope" -> scope;
                        case "actions" -> actions;
                        case "cubism" -> cubism;
                        case "services" ->
                            PluginServices.builder()
                                    .install(UiHostCapabilityService.class, uiHost)
                                    .build();
                        default -> null;
                    });
        }

        StatusNotification lastNotification() {
            return notifications.get(notifications.size() - 1);
        }
    }

    private static PhysicsSettingsSource fakePhysicsSource(
            final String id,
            final String name,
            final boolean enabled,
            final List<PhysicsSettings.InputBinding> inputs,
            final List<PhysicsSettings.OutputBinding> outputs,
            final List<PhysicsSettings.PendulumVertex> vertices) {
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean enabled() {
                return enabled;
            }

            @Override
            public float totalAngle() {
                return 0.0f;
            }

            @Override
            public int inputCount() {
                return inputs.size();
            }

            @Override
            public int outputCount() {
                return outputs.size();
            }

            @Override
            public int vertexCount() {
                return vertices.size();
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return inputs;
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return outputs;
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return vertices;
            }
        };
    }
}
