package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.export.IsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayScene;
import dev.turboism.plugin.virtualbonedeformer.storage.VirtualBoneRigStore;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class VirtualBoneDeformerPluginTest {

    @Test
    void lifecycleLoadsExternalSidecarOnlyWhenEnabledAndUnloadsOnCloseAndDisable() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-alpha";
        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "SpineRoot",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("guid-warp-1"));
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-1",
                modelGuid,
                "SpineRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults("D_WARP_01", "guid-warp-1")),
                List.of(),
                true);
        storage.writeUtf8Atomic(
                        VirtualBoneRigStore.storagePathForModel(modelGuid), VirtualBoneRigStore.serialize(List.of(rig)))
                .toCompletableFuture()
                .join();

        final TestHarness harness = new TestHarness(storage, modelGuid);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);

        // Before enable(), nothing is loaded into memory or Parts/Deformer trees.
        assertTrue(plugin.rigsForModel(modelGuid).isEmpty());
        assertTrue(harness.upsertedObjects.isEmpty());
        assertTrue(harness.upsertedDeformerObjects.isEmpty());

        plugin.enable();
        assertEquals(1, plugin.rigsForModel(modelGuid).size());
        assertEquals(1, harness.upsertedObjects.size());
        assertEquals(1, harness.upsertedDeformerObjects.size());
        assertEquals(1, harness.overlays.size());
        assertEquals(
                VirtualBoneDeformerPlugin.OVERLAY_ID, harness.overlays.get(0).id());

        // Verify PartsTreeCustomObject carries linkedTargetGuids and builds Inspector PanelView.
        final PartsTreeCustomObject node =
                harness.upsertedObjects.values().iterator().next();
        assertEquals(List.of("guid-warp-1"), node.linkedTargetGuids());
        assertNotNull(harness.registeredType.get());
        final Optional<PanelView> inspector =
                harness.registeredType.get().handler().buildInspectorView(node);
        assertTrue(inspector.isPresent());

        // Inspector rename action updates bone name and persists sidecar.
        harness.registeredType
                .get()
                .handler()
                .onInspectorAction(
                        node,
                        VirtualBoneInspectorView.ACTION_RENAME,
                        Optional.of(UiActionEvent.text("vbone.inspector.name", "TorsoRoot")));
        assertEquals(
                "TorsoRoot",
                plugin.rigsForModel(modelGuid).get(0).bones().get(0).name());

        // Context-menu action creates child bone and updates overlay scene.
        harness.registeredType.get().handler().onAction(node, VirtualBoneDeformerPlugin.NODE_ACTION_CREATE_CHILD);
        assertEquals(2, plugin.rigsForModel(modelGuid).get(0).bones().size());
        assertTrue(plugin.overlaySceneForModel(modelGuid).isPresent());
        assertEquals(2, plugin.overlaySceneForModel(modelGuid).get().bones().size());
        assertFalse(plugin.overlaySceneForModel(modelGuid)
                .get()
                .toRenderScene()
                .lineLayers()
                .isEmpty());

        // Document CLOSE unloads in-memory rigs and removes synthetic Parts & Deformer tree nodes.
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE, true, Optional.of(modelGuid), Optional.empty()));
        assertTrue(plugin.rigsForModel(modelGuid).isEmpty());
        assertTrue(harness.upsertedObjects.isEmpty());
        assertTrue(harness.upsertedDeformerObjects.isEmpty());

        // Document OPEN reloads from external sidecar.
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN, true, Optional.of(modelGuid), Optional.empty()));
        assertEquals(1, plugin.rigsForModel(modelGuid).size());
        assertEquals(2, harness.upsertedDeformerObjects.size());

        // Disable unloads everything cleanly.
        plugin.disable();
        assertTrue(plugin.rigsForModel(modelGuid).isEmpty());
        assertTrue(harness.upsertedObjects.isEmpty());
        assertTrue(harness.upsertedDeformerObjects.isEmpty());
    }

    @Test
    void deformerTreeSupportsParentAndChildHierarchyReparentingAndSidecarRoundTrip() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-deformer-tree";
        final TestHarness harness = new TestHarness(storage, modelGuid);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition parentBone = new BoneDefinition(
                "b_parent",
                "SpineBone",
                Optional.empty(),
                90.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(),
                Optional.of("guid-native-body"),
                List.of("guid-native-torso-mesh"));
        final BoneDefinition childBone = new BoneDefinition(
                "b_child",
                "NeckBone",
                Optional.of("b_parent"),
                50.0,
                new BoneTransform(90.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(),
                Optional.empty(),
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-dt",
                modelGuid,
                "BodyRig",
                Optional.empty(),
                List.of(parentBone, childBone),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        plugin.upsertRig(rig);

        assertNotNull(harness.registeredDeformerType.get());
        assertEquals(2, harness.upsertedDeformerObjects.size());

        final String parentNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-dt", "b_parent");
        final String childNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-dt", "b_child");
        final DeformerTreeCustomObject parentNode = harness.upsertedDeformerObjects.get(modelGuid + "|" + parentNodeId);
        final DeformerTreeCustomObject childNode = harness.upsertedDeformerObjects.get(modelGuid + "|" + childNodeId);
        assertNotNull(parentNode);
        assertNotNull(childNode);
        assertEquals(Optional.of("guid-native-body"), parentNode.parentNativeDeformerGuid());
        assertEquals(List.of("guid-native-torso-mesh"), parentNode.childNativeObjectGuids());
        assertEquals(Optional.of(parentNodeId), childNode.parentObjectId());

        // Inspector view renders for Deformer tree node.
        assertTrue(harness.registeredDeformerType
                .get()
                .handler()
                .buildInspectorView(parentNode)
                .isPresent());

        // Cycle guard: reparenting parentBone under its own childBone must be rejected.
        harness.registeredDeformerType
                .get()
                .handler()
                .onReparentRequested(parentNode, new DeformerTreeParentTarget.CustomObject(childNodeId));
        assertTrue(plugin.rigsForModel(modelGuid)
                .get(0)
                .findBone("b_parent")
                .orElseThrow()
                .parentBoneId()
                .isEmpty());

        // Cycle guard: attaching parentBone's own native parent as its child must be rejected.
        harness.registeredDeformerType.get().handler().onNativeChildAttachRequested(parentNode, "guid-native-body");
        assertEquals(
                List.of("guid-native-torso-mesh"),
                plugin.rigsForModel(modelGuid)
                        .get(0)
                        .findBone("b_parent")
                        .orElseThrow()
                        .childNativeObjectGuids());

        // Moving a native child from parentBone to childBone transfers ownership cleanly.
        harness.registeredDeformerType
                .get()
                .handler()
                .onNativeChildAttachRequested(childNode, "guid-native-torso-mesh");
        assertTrue(plugin.rigsForModel(modelGuid)
                .get(0)
                .findBone("b_parent")
                .orElseThrow()
                .childNativeObjectGuids()
                .isEmpty());
        assertEquals(
                List.of("guid-native-torso-mesh"),
                plugin.rigsForModel(modelGuid)
                        .get(0)
                        .findBone("b_child")
                        .orElseThrow()
                        .childNativeObjectGuids());

        // Reparent childBone under a native deformer clears parentBoneId and sets parentNativeDeformerGuid.
        harness.registeredDeformerType
                .get()
                .handler()
                .onReparentRequested(childNode, new DeformerTreeParentTarget.NativeObject("guid-native-head"));
        final BoneDefinition reparentedChild =
                plugin.rigsForModel(modelGuid).get(0).findBone("b_child").orElseThrow();
        assertTrue(reparentedChild.parentBoneId().isEmpty());
        assertEquals(Optional.of("guid-native-head"), reparentedChild.parentNativeDeformerGuid());

        // Verify sidecar JSON round-trip preserves parentNativeDeformerGuid and childNativeObjectGuids.
        final String persistedJson = storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                .toCompletableFuture()
                .join()
                .value()
                .orElseThrow();
        final List<VirtualBoneRig> parsedRigs = VirtualBoneRigStore.parse(persistedJson);
        assertEquals(1, parsedRigs.size());
        final BoneDefinition reloadedChild =
                parsedRigs.get(0).findBone("b_child").orElseThrow();
        assertEquals(Optional.of("guid-native-head"), reloadedChild.parentNativeDeformerGuid());
        assertEquals(List.of("guid-native-torso-mesh"), reloadedChild.childNativeObjectGuids());

        // Context actions: detach parent and clear native children.
        final DeformerTreeCustomObject updatedChildNode =
                harness.upsertedDeformerObjects.get(modelGuid + "|" + childNodeId);
        harness.registeredDeformerType
                .get()
                .handler()
                .onAction(updatedChildNode, VirtualBoneDeformerPlugin.NODE_ACTION_DETACH_PARENT);
        harness.registeredDeformerType
                .get()
                .handler()
                .onAction(updatedChildNode, VirtualBoneDeformerPlugin.NODE_ACTION_CLEAR_NATIVE_CHILDREN);
        final BoneDefinition detachedChild =
                plugin.rigsForModel(modelGuid).get(0).findBone("b_child").orElseThrow();
        assertTrue(detachedChild.parentBoneId().isEmpty());
        assertTrue(detachedChild.parentNativeDeformerGuid().isEmpty());
        assertTrue(detachedChild.childNativeObjectGuids().isEmpty());

        plugin.disable();
    }

    @Test
    void interactiveCanvasDragMovesIkTargetAndEvaluatesOverlay() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-ik";
        final TestHarness harness = new TestHarness(storage, modelGuid);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition upper = new BoneDefinition(
                "upper",
                "Upper",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition lower = new BoneDefinition(
                "lower",
                "Lower",
                Optional.of("upper"),
                100.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik1",
                "HandIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                150.0,
                50.0,
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-ik",
                modelGuid,
                "Arm",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ik),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        plugin.upsertRig(rig);

        final boolean dragged = plugin.handleCanvasDrag(modelGuid, 150.0, 50.0, -30.0, 40.0);
        assertTrue(dragged);

        final IkConstraintDefinition updatedIk =
                plugin.rigsForModel(modelGuid).get(0).ikConstraints().get(0);
        assertEquals(120.0, updatedIk.targetX(), 1e-4);
        assertEquals(90.0, updatedIk.targetY(), 1e-4);

        final BoneOverlayScene scene = plugin.overlaySceneForModel(modelGuid).orElseThrow();
        assertEquals(1, scene.ikTargets().size());
        assertEquals(120.0f, scene.ikTargets().get(0).position().x(), 1e-2f);
        assertEquals(90.0f, scene.ikTargets().get(0).position().y(), 1e-2f);

        plugin.disable();
    }

    @Test
    void exportLifecycleBeforeVetoTriggersIsolatedCopyBakeWithoutMutatingSource() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-export";
        final TestHarness harness = new TestHarness(storage, modelGuid);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b0",
                "Root",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("guid-warp"));
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-exp",
                modelGuid,
                "Exp",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults("D_WARP_01", "guid-warp")),
                List.of(),
                true);
        plugin.upsertRig(rig);

        plugin.setExportHostOperations(new IsolatedExportHostOperations() {
            @Override
            public SourceInvariants snapshotSourceInvariants(final String guid) {
                return new SourceInvariants(guid, "sha256:immutable", 3);
            }

            @Override
            public IsolatedCopyHandle cloneToIsolatedCopy(final String guid) {
                return new IsolatedCopyHandle("copy-exp", guid);
            }

            @Override
            public List<Point2> readWarpRestControlPoints(final IsolatedCopyHandle copy, final String warpDeformerId) {
                return List.of(new Point2(0f, 0f), new Point2(100f, 0f), new Point2(0f, 100f), new Point2(100f, 100f));
            }

            @Override
            public void applyWarpBakePlanToCopy(
                    final IsolatedCopyHandle copy, final WarpDeformerBaker.WarpBakePlan plan) {}

            @Override
            public void applyMotionFramesToCopy(
                    final IsolatedCopyHandle copy,
                    final String warpDeformerId,
                    final Map<Double, List<Point2>> framesByTimeSeconds) {}

            @Override
            public void driveNativeExportOnCopy(
                    final IsolatedCopyHandle copy, final ExportLifecycleEvent.Descriptor descriptor) {}

            @Override
            public void disposeIsolatedCopy(final IsolatedCopyHandle copy) {}
        });

        final ExportLifecycleEvent.Descriptor desc = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                ExportLifecycleEvent.Origin.NATIVE_EMBEDDED_DIALOG,
                Optional.of("doc-exp"),
                Optional.of(modelGuid),
                Optional.of("character.moc3"),
                Optional.empty());
        final ExportLifecycleEvent.BeforeVeto veto = new ExportLifecycleEvent.BeforeVeto(desc);
        plugin.onExportLifecycle(veto);

        assertTrue(veto.isCancelled());
        assertTrue(plugin.lastExportReport().isPresent());
        assertTrue(plugin.lastExportReport().get().succeeded());
        assertTrue(plugin.lastExportReport().get().sourceIntact());
        assertTrue(plugin.lastExportReport().get().copyDisposed());

        plugin.disable();
    }

    @Test
    void projectOpenRecognizesPrefixedDeformersIsolatesRegularOnesAndSyncsTreesAndOverlay() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-prefix-recognition";
        final List<Deformer> projectDeformers = List.of(
                fakeDeformer(
                        WarpDeformer.class,
                        "D_WARP_BODY",
                        "BodyWarp",
                        Optional.empty(),
                        Optional.of(new PartId("PartBody"))),
                fakeDeformer(
                        WarpDeformer.class,
                        "turboism_bone_deformer_tail_root",
                        "TailRoot",
                        Optional.of("D_WARP_BODY"),
                        Optional.of(new PartId("PartTail"))),
                fakeDeformer(
                        WarpDeformer.class,
                        "turboism_bone_deformer_tail_tip",
                        "TailTip",
                        Optional.of("turboism_bone_deformer_tail_root"),
                        Optional.of(new PartId("PartTail"))));

        final TestHarness harness = new TestHarness(storage, modelGuid, projectDeformers);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        assertEquals(
                Set.of("turboism_bone_deformer_tail_root", "turboism_bone_deformer_tail_tip"),
                plugin.recognizedProjectBoneDeformerIds(modelGuid));
        assertTrue(VirtualBoneDeformerPlugin.isRecognizedBoneDeformerId("turboism_bone_deformer_tail_root"));
        assertFalse(VirtualBoneDeformerPlugin.isRecognizedBoneDeformerId("D_WARP_BODY"));

        // Recovered rig appears in both Parts tree and Deformer tree with native parent/child hierarchy intact.
        assertEquals(1, plugin.rigsForModel(modelGuid).size());
        assertEquals(2, harness.upsertedObjects.size());
        assertEquals(2, harness.upsertedDeformerObjects.size());

        final VirtualBoneRig recovered = plugin.rigsForModel(modelGuid).get(0);
        final String rootNodeId = VirtualBoneDeformerPlugin.encodeNodeId(recovered.rigId(), "tail_root");
        final String tipNodeId = VirtualBoneDeformerPlugin.encodeNodeId(recovered.rigId(), "tail_tip");
        final DeformerTreeCustomObject rootDeformerNode =
                harness.upsertedDeformerObjects.get(modelGuid + "|" + rootNodeId);
        final DeformerTreeCustomObject tipDeformerNode =
                harness.upsertedDeformerObjects.get(modelGuid + "|" + tipNodeId);
        assertNotNull(rootDeformerNode);
        assertNotNull(tipDeformerNode);
        assertEquals(Optional.of("D_WARP_BODY"), rootDeformerNode.parentNativeDeformerGuid());
        assertEquals(Optional.of(rootNodeId), tipDeformerNode.parentObjectId());
        assertTrue(rootDeformerNode.tooltip().contains("turboism_bone_deformer_tail_root"));

        // Selecting the native turboism_bone_deformer_tail_tip deformer highlights that bone in the canvas overlay.
        final SelectionSummary selection = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                List.of(new DeformerId("turboism_bone_deformer_tail_tip")),
                List.of());
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), selection));
        final BoneOverlayScene scene = plugin.overlaySceneForModel(modelGuid).orElseThrow();
        final BoneOverlayScene.BoneShape tipShape = scene.bones().stream()
                .filter(shape -> shape.boneId().equals("tail_tip"))
                .findFirst()
                .orElseThrow();
        assertTrue(tipShape.selected());
        assertEquals(Optional.of("turboism_bone_deformer_tail_tip"), tipShape.backingDeformerId());

        // Creating a new rig via registered action creates a backing WarpDeformer with turboism_bone_deformer_ prefix.
        assertNotNull(harness.registeredActions.get(VirtualBoneDeformerPlugin.ACTION_CREATE_RIG));
        harness.registeredActions
                .get(VirtualBoneDeformerPlugin.ACTION_CREATE_RIG)
                .handler()
                .accept(null);
        assertEquals(1, harness.createdWarpIds.size());
        assertTrue(BoneDeformerIdentity.isBoneDeformerId(harness.createdWarpIds.get(0)));

        plugin.disable();
    }

    @Test
    void inspectorPhysicsActionsPersistClampedValuesAndContextMenusExcludeDeadActions() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-inspector-physics";
        final TestHarness harness = new TestHarness(storage, modelGuid);
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        // Dead actions edit-bone / bind-target must not be registered in Parts or Deformer tree context menus.
        assertFalse(harness.registeredType.get().actions().stream()
                .anyMatch(a -> "edit-bone".equals(a.id()) || "bind-target".equals(a.id())));
        assertFalse(harness.registeredDeformerType.get().actions().stream()
                .anyMatch(a -> "edit-bone".equals(a.id()) || "bind-target".equals(a.id())));

        final BoneDefinition root = new BoneDefinition(
                "b_phys",
                "Ribbon",
                Optional.empty(),
                70.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-phys",
                modelGuid,
                "RibbonRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        plugin.upsertRig(rig);

        final String nodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-phys", "b_phys");
        final DeformerTreeCustomObject node = harness.upsertedDeformerObjects.get(modelGuid + "|" + nodeId);
        assertNotNull(node);

        final var handler = harness.registeredDeformerType.get().handler();
        // Setting inertia on a bone without an existing physics config creates one and persists it.
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_INERTIA,
                Optional.of(UiActionEvent.text("vbone.inspector.inertia", "0.75")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_STRENGTH,
                Optional.of(UiActionEvent.text("vbone.inspector.strength", "180.5")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_DAMPING,
                Optional.of(UiActionEvent.text("vbone.inspector.damping", "1.4")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_GRAVITY,
                Optional.of(UiActionEvent.text("vbone.inspector.gravity", "-14.2")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_WIND,
                Optional.of(UiActionEvent.text("vbone.inspector.wind", "3.25")));

        final List<SkeletalPhysicsConfig> configs =
                plugin.rigsForModel(modelGuid).get(0).physicsConfigs();
        assertEquals(1, configs.size());
        final SkeletalPhysicsConfig cfg = configs.get(0);
        assertEquals("b_phys", cfg.boneId());
        assertEquals(0.75, cfg.inertia(), 1e-6);
        assertEquals(180.5, cfg.strength(), 1e-6);
        assertEquals(1.0, cfg.damping(), 1e-6, "Damping above 1.0 must clamp to 1.0");
        assertEquals(-14.2, cfg.gravity(), 1e-6);
        assertEquals(3.25, cfg.wind(), 1e-6);

        // Negative inertia/strength/damping clamp to 0.0; non-finite input is ignored.
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_INERTIA,
                Optional.of(UiActionEvent.text("vbone.inspector.inertia", "-5.0")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_DAMPING,
                Optional.of(UiActionEvent.text("vbone.inspector.damping", "-0.2")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_WIND,
                Optional.of(UiActionEvent.text("vbone.inspector.wind", "NaN")));

        final SkeletalPhysicsConfig clamped =
                plugin.rigsForModel(modelGuid).get(0).physicsConfigs().get(0);
        assertEquals(0.0, clamped.inertia(), 1e-6);
        assertEquals(0.0, clamped.damping(), 1e-6);
        assertEquals(3.25, clamped.wind(), 1e-6, "Non-finite NaN edit must be ignored");

        // Verify persisted sidecar JSON reflects the Inspector physics edits.
        final String persistedJson = storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                .toCompletableFuture()
                .join()
                .value()
                .orElseThrow();
        final List<VirtualBoneRig> reloaded = VirtualBoneRigStore.parse(persistedJson);
        assertEquals(1, reloaded.get(0).physicsConfigs().size());
        assertEquals(-14.2, reloaded.get(0).physicsConfigs().get(0).gravity(), 1e-6);

        plugin.disable();
    }

    @Test
    void productionSourcesContainZeroTimersOrPollingLoops() throws IOException {
        final Path mainSrc = Path.of("src/main/java");
        final List<String> forbiddenTokens = List.of(
                "javax.swing.Timer",
                "java.util.Timer",
                "ScheduledExecutorService",
                "scheduleAtFixedRate",
                "scheduleWithFixedDelay",
                "Thread.sleep");
        try (Stream<Path> files = Files.walk(mainSrc)) {
            final List<Path> javaFiles =
                    files.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (final Path file : javaFiles) {
                final String content = Files.readString(file);
                for (final String token : forbiddenTokens) {
                    assertFalse(
                            content.contains(token), "Forbidden polling/timer API '" + token + "' found in " + file);
                }
            }
        }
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

    private static final class TestHarness {
        final Map<String, PartsTreeCustomObject> upsertedObjects = new LinkedHashMap<>();
        final Map<String, DeformerTreeCustomObject> upsertedDeformerObjects = new LinkedHashMap<>();
        final Map<String, ActionRegistry.Action> registeredActions = new LinkedHashMap<>();
        final List<String> createdWarpIds = new ArrayList<>();
        final List<OverlayContribution> overlays = new ArrayList<>();
        final AtomicReference<PartsTreeCustomObjectType> registeredType = new AtomicReference<>();
        final AtomicReference<DeformerTreeCustomObjectType> registeredDeformerType = new AtomicReference<>();
        final PluginContext context;

        TestHarness(final PluginStorage storage, final String activeModelGuid) {
            this(storage, activeModelGuid, List.of());
        }

        TestHarness(final PluginStorage storage, final String activeModelGuid, final List<Deformer> projectDeformers) {
            final DisposableScope scope = new DisposableScope();
            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(),
                    new Class<?>[] {Deformers.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" -> projectDeformers;
                        case "createWarp" ->
                            (WarpDeformer) Proxy.newProxyInstance(
                                    WarpDeformer.class.getClassLoader(),
                                    new Class<?>[] {WarpDeformer.class},
                                    (wp, wm, wa) -> {
                                        if ("setId".equals(wm.getName()) && wa != null && wa.length == 1) {
                                            createdWarpIds.add(((DeformerId) wa[0]).value());
                                        }
                                        return null;
                                    });
                        default -> null;
                    });
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ModelId(activeModelGuid);
                        case "deformers" -> deformers;
                        default -> null;
                    });
            final CubismModelAccess modelAccess = () -> model;
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : Optional.empty());

            final PartsTreeCustomObjectRegistry partsTree = (PartsTreeCustomObjectRegistry) Proxy.newProxyInstance(
                    PartsTreeCustomObjectRegistry.class.getClassLoader(),
                    new Class<?>[] {PartsTreeCustomObjectRegistry.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> true;
                        case "registerType" -> {
                            registeredType.set((PartsTreeCustomObjectType) args[0]);
                            yield (Registration) () -> registeredType.set(null);
                        }
                        case "upsertObject" -> {
                            final PartsTreeCustomObject obj = (PartsTreeCustomObject) args[0];
                            upsertedObjects.put(obj.modelGuid() + "|" + obj.objectId(), obj);
                            yield null;
                        }
                        case "removeObject" -> upsertedObjects.remove(args[0] + "|" + args[1]) != null;
                        default -> null;
                    });

            final DeformerTreeCustomObjectRegistry deformerTree =
                    (DeformerTreeCustomObjectRegistry) Proxy.newProxyInstance(
                            DeformerTreeCustomObjectRegistry.class.getClassLoader(),
                            new Class<?>[] {DeformerTreeCustomObjectRegistry.class},
                            (proxy, method, args) -> switch (method.getName()) {
                                case "isAvailable" -> true;
                                case "registerType" -> {
                                    registeredDeformerType.set((DeformerTreeCustomObjectType) args[0]);
                                    yield (Registration) () -> registeredDeformerType.set(null);
                                }
                                case "upsertObject" -> {
                                    final DeformerTreeCustomObject obj = (DeformerTreeCustomObject) args[0];
                                    upsertedDeformerObjects.put(obj.modelGuid() + "|" + obj.objectId(), obj);
                                    yield null;
                                }
                                case "removeObject" -> upsertedDeformerObjects.remove(args[0] + "|" + args[1]) != null;
                                default -> null;
                            });

            final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                    UiHostCapabilityService.class.getClassLoader(),
                    new Class<?>[] {UiHostCapabilityService.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> true;
                        case "contributeOverlay" -> {
                            final OverlayContribution c = (OverlayContribution) args[0];
                            overlays.add(c);
                            yield (Registration) () -> overlays.remove(c);
                        }
                        case "notifyStatus" -> (Registration) () -> {};
                        default -> null;
                    });

            final ContextMenuRegistry contextMenus = contribution -> () -> {};
            final ActionRegistry actions = (id, action) -> {
                registeredActions.put(id, action);
                return () -> registeredActions.remove(id);
            };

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
                                    .install(PartsTreeCustomObjectRegistry.class, partsTree)
                                    .install(DeformerTreeCustomObjectRegistry.class, deformerTree)
                                    .install(UiHostCapabilityService.class, uiHost)
                                    .install(ContextMenuRegistry.class, contextMenus)
                                    .build();
                        default -> null;
                    });
        }
    }
}
