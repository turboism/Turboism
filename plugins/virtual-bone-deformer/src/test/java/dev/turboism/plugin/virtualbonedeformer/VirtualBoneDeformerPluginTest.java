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
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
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
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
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
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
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
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
    void inspectorPhysicsActionsPersistValidValuesAndRejectOutOfRangeInputsWithWarning() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-inspector-physics";
        final TestHarness harness =
                new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.ENGLISH));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        // Both Parts and Deformer tree context menus register NODE_ACTION_EDIT and NODE_ACTION_BIND_TARGET.
        assertTrue(harness.registeredType.get().actions().stream()
                .anyMatch(a -> VirtualBoneDeformerPlugin.NODE_ACTION_EDIT.equals(a.id())));
        assertTrue(harness.registeredType.get().actions().stream()
                .anyMatch(a -> VirtualBoneDeformerPlugin.NODE_ACTION_BIND_TARGET.equals(a.id())));
        assertTrue(harness.registeredDeformerType.get().actions().stream()
                .anyMatch(a -> VirtualBoneDeformerPlugin.NODE_ACTION_EDIT.equals(a.id())));
        assertTrue(harness.registeredDeformerType.get().actions().stream()
                .anyMatch(a -> VirtualBoneDeformerPlugin.NODE_ACTION_BIND_TARGET.equals(a.id())));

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
        // Setting inertia on a bone without an existing physics config creates one and persists all 5 fields.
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
                Optional.of(UiActionEvent.text("vbone.inspector.damping", "0.65")));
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
        assertEquals(0.65, cfg.damping(), 1e-6);
        assertEquals(-14.2, cfg.gravity(), 1e-6);
        assertEquals(3.25, cfg.wind(), 1e-6);
        assertEquals(
                "4DOF", harness.upsertedObjects.get(modelGuid + "|" + nodeId).statusBadge());

        // Invalid / out-of-range inputs must NOT throw, must NOT overwrite previous values, and must emit WARNING.
        harness.notifications.clear();
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_DAMPING,
                Optional.of(UiActionEvent.text("vbone.inspector.damping", "1.5")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_INERTIA,
                Optional.of(UiActionEvent.text("vbone.inspector.inertia", "-1.0")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_STRENGTH,
                Optional.of(UiActionEvent.text("vbone.inspector.strength", "-10.0")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_WIND,
                Optional.of(UiActionEvent.text("vbone.inspector.wind", "NaN")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_PHYSICS_GRAVITY,
                Optional.of(UiActionEvent.text("vbone.inspector.gravity", "not-a-number")));

        final SkeletalPhysicsConfig unchanged =
                plugin.rigsForModel(modelGuid).get(0).physicsConfigs().get(0);
        assertEquals(0.75, unchanged.inertia(), 1e-6, "Negative inertia must not overwrite existing value");
        assertEquals(180.5, unchanged.strength(), 1e-6, "Negative strength must not overwrite existing value");
        assertEquals(0.65, unchanged.damping(), 1e-6, "Damping > 1.0 must not overwrite existing value");
        assertEquals(-14.2, unchanged.gravity(), 1e-6, "Unparseable gravity must not overwrite existing value");
        assertEquals(3.25, unchanged.wind(), 1e-6, "Non-finite wind must not overwrite existing value");
        assertEquals(5, harness.notifications.size(), "Each rejected physics input must emit a warning");
        assertTrue(harness.notifications.stream().allMatch(n -> "WARNING".equals(n.severity())));
        assertTrue(harness.notifications.stream().noneMatch(n -> n.message().contains("{0}")));

        // Verify persisted sidecar JSON reflects the valid Inspector physics edits.
        final String persistedJson = storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                .toCompletableFuture()
                .join()
                .value()
                .orElseThrow();
        final List<VirtualBoneRig> reloaded = VirtualBoneRigStore.parse(persistedJson);
        assertEquals(1, reloaded.get(0).physicsConfigs().size());
        assertEquals(-14.2, reloaded.get(0).physicsConfigs().get(0).gravity(), 1e-6);
        assertEquals(0.65, reloaded.get(0).physicsConfigs().get(0).damping(), 1e-6);

        plugin.disable();
    }

    @Test
    void treeEditActionSelectsBoneRefreshesHandlesAndWarnsWhenLocked() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-edit-action";
        final TestHarness harness = new TestHarness(
                storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.SIMPLIFIED_CHINESE));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition unlocked = new BoneDefinition(
                "b_open",
                "HairRoot",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition locked = new BoneDefinition(
                "b_locked",
                "HairLocked",
                Optional.of("b_open"),
                60.0,
                new BoneTransform(80.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                true,
                List.of());
        plugin.upsertRig(new VirtualBoneRig(
                "rig-edit",
                modelGuid,
                "HairRig",
                Optional.empty(),
                List.of(unlocked, locked),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true));

        final String openNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-edit", "b_open");
        final String lockedNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-edit", "b_locked");
        final PartsTreeCustomObject openPartsNode = harness.upsertedObjects.get(modelGuid + "|" + openNodeId);
        final DeformerTreeCustomObject lockedDeformerNode =
                harness.upsertedDeformerObjects.get(modelGuid + "|" + lockedNodeId);

        harness.registeredType.get().handler().onAction(openPartsNode, VirtualBoneDeformerPlugin.NODE_ACTION_EDIT);
        final BoneOverlayScene sceneAfterOpen =
                plugin.overlaySceneForModel(modelGuid).orElseThrow();
        assertTrue(sceneAfterOpen.bones().stream()
                .filter(b -> "b_open".equals(b.boneId()))
                .findFirst()
                .orElseThrow()
                .selected());
        assertFalse(sceneAfterOpen.handles().isEmpty());
        final StatusNotification readyNotice = harness.lastNotification();
        assertEquals("INFO", readyNotice.severity());
        assertTrue(readyNotice.message().contains("HairRoot"));
        assertFalse(readyNotice.message().contains("{0}"));

        harness.registeredDeformerType
                .get()
                .handler()
                .onAction(lockedDeformerNode, VirtualBoneDeformerPlugin.NODE_ACTION_EDIT);
        final StatusNotification lockedNotice = harness.lastNotification();
        assertEquals("WARNING", lockedNotice.severity());
        assertTrue(lockedNotice.message().contains("HairLocked"));
        assertFalse(lockedNotice.message().contains("{0}"));

        plugin.disable();
    }

    @Test
    void treeBindTargetActionBindsNativeTargetsFiltersBoneDeformersAndPreservesSkinningMethod() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-bind-target";
        final List<Deformer> projectDeformers = List.of(
                fakeDeformer(WarpDeformer.class, "D_WARP_HAIR", "HairWarp", Optional.empty(), Optional.empty()),
                fakeDeformer(RotationDeformer.class, "D_ROT_HEAD", "HeadRot", Optional.empty(), Optional.empty()),
                fakeDeformer(
                        WarpDeformer.class,
                        "turboism_bone_deformer_rig_bind_b0",
                        "BackingBone",
                        Optional.empty(),
                        Optional.empty()));
        final List<Drawable> projectDrawables = List.of(fakeDrawable("ArtMesh_Hair_Front", "HairFront"));
        final TestHarness harness = new TestHarness(
                storage, modelGuid, projectDeformers, projectDrawables, bundleLocalization(Locale.SIMPLIFIED_CHINESE));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b0",
                "HairRoot",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final WarpBindingDefinition existingLbsBinding = new WarpBindingDefinition(
                "D_WARP_EXISTING",
                "D_WARP_EXISTING",
                SkinningMethod.LBS,
                WarpBindingDefinition.DEFAULT_MAX_ROTATION_STEP_DEG,
                List.of(),
                WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_RADIUS,
                WarpBindingDefinition.DEFAULT_AUTO_WEIGHT_FALLOFF);
        plugin.upsertRig(new VirtualBoneRig(
                "rig-bind",
                modelGuid,
                "HairRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(existingLbsBinding),
                List.of(),
                true));

        final String nodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-bind", "b0");
        final PartsTreeCustomObject partsNode = harness.upsertedObjects.get(modelGuid + "|" + nodeId);

        // 1) No native target selected -> WARNING guidance notification and no mutation.
        harness.registeredType.get().handler().onAction(partsNode, VirtualBoneDeformerPlugin.NODE_ACTION_BIND_TARGET);
        assertEquals("WARNING", harness.lastNotification().severity());
        assertEquals(1, plugin.rigsForModel(modelGuid).get(0).warpBindings().size());

        // 2) Only virtual bone backing deformer selected -> still rejected with WARNING.
        plugin.onSelectionChanged(new SelectionChangedEvent(
                SelectionSummary.empty(),
                new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        List.of(new DeformerId("turboism_bone_deformer_rig_bind_b0")),
                        List.of())));
        harness.registeredType.get().handler().onAction(partsNode, VirtualBoneDeformerPlugin.NODE_ACTION_BIND_TARGET);
        assertEquals("WARNING", harness.lastNotification().severity());

        // 3) Native WarpDeformer + RotationDeformer + backing bone deformer + ArtMesh selected.
        plugin.onSelectionChanged(new SelectionChangedEvent(
                SelectionSummary.empty(),
                new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(new ArtMeshId("ArtMesh_Hair_Front"), new ArtMeshId("ArtMesh_Hair_Front")),
                        List.of(
                                new DeformerId("D_WARP_HAIR"),
                                new DeformerId("D_WARP_HAIR"),
                                new DeformerId("D_ROT_HEAD"),
                                new DeformerId("turboism_bone_deformer_rig_bind_b0")),
                        List.of())));
        final DeformerTreeCustomObject deformerNode = harness.upsertedDeformerObjects.get(modelGuid + "|" + nodeId);
        harness.registeredDeformerType
                .get()
                .handler()
                .onAction(deformerNode, VirtualBoneDeformerPlugin.NODE_ACTION_BIND_TARGET);

        final VirtualBoneRig updatedRig = plugin.rigsForModel(modelGuid).get(0);
        assertEquals(2, updatedRig.warpBindings().size(), "Only native WarpDeformer added without duplicates");
        final WarpBindingDefinition addedWarp = updatedRig.warpBindings().stream()
                .filter(wb -> "D_WARP_HAIR".equals(wb.warpDeformerId()))
                .findFirst()
                .orElseThrow();
        assertEquals(SkinningMethod.LBS, addedWarp.skinningMethod(), "Existing SkinningMethod must be preserved");
        assertEquals(
                List.of("ArtMesh_Hair_Front"),
                updatedRig.findBone("b0").orElseThrow().linkedTargetGuids(),
                "Native ArtMesh must be deduplicated into bone linkedTargetGuids");
        assertEquals("INFO", harness.lastNotification().severity());
        assertTrue(harness.lastNotification().message().contains("HairRoot"));
        assertTrue(harness.lastNotification().message().contains("2"));

        plugin.disable();
    }

    @Test
    void compileActionsResolveBoundAndSelectedArtMeshIdsAndSubmitNonEmptySkinningRequests() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-compile-actions";
        final List<Drawable> drawables = List.of(
                fakeDrawable("ArtMesh_Bound_Linked", "LinkedMesh"),
                fakeDrawable("ArtMesh_Bound_Child", "ChildMesh"),
                fakeDrawable("ArtMesh_Selected", "SelectedMesh"));
        final TestHarness harness = new TestHarness(
                storage, modelGuid, List.of(), drawables, bundleLocalization(Locale.SIMPLIFIED_CHINESE));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "HairRoot",
                Optional.empty(),
                60.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of("ArtMesh_Bound_Linked", "turboism_bone_deformer_ignore_me"),
                Optional.empty(),
                List.of("ArtMesh_Bound_Child"));
        final BoneDefinition tip = new BoneDefinition(
                "b_tip",
                "HairTip",
                Optional.of("b_root"),
                50.0,
                new BoneTransform(60.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        plugin.upsertRig(new VirtualBoneRig(
                "rig-compile",
                modelGuid,
                "HairRig",
                Optional.empty(),
                List.of(root, tip),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true));

        plugin.onSelectionChanged(new SelectionChangedEvent(
                SelectionSummary.empty(),
                new SelectionSummary(
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty(),
                        List.of(),
                        List.of(new ArtMeshId("ArtMesh_Selected"), new ArtMeshId("ArtMesh_Bound_Linked")),
                        List.of(),
                        List.of())));

        final String nodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-compile", "b_root");
        final PartsTreeCustomObject partsNode = harness.upsertedObjects.get(modelGuid + "|" + nodeId);

        // 1) Tree context menu NODE_ACTION_COMPILE_NATIVE submits deduplicated ArtMesh skinning requests.
        harness.registeredType
                .get()
                .handler()
                .onAction(partsNode, VirtualBoneDeformerPlugin.NODE_ACTION_COMPILE_NATIVE);
        assertTrue(
                plugin.lastCompilationSucceeded(), () -> "Compilation failed; notifications=" + harness.notifications);
        assertEquals(
                List.of("ArtMesh_Bound_Linked", "ArtMesh_Bound_Child", "ArtMesh_Selected"),
                harness.appliedSkinningRequests.stream()
                        .map(SkinningService.ApplyRequest::artMeshId)
                        .toList());

        // 2) Inspector ACTION_COMPILE also resolves target ArtMesh IDs and submits skinning requests.
        harness.appliedSkinningRequests.clear();
        harness.registeredType
                .get()
                .handler()
                .onInspectorAction(partsNode, VirtualBoneInspectorView.ACTION_COMPILE, Optional.empty());
        assertTrue(plugin.lastCompilationSucceeded());
        assertEquals(3, harness.appliedSkinningRequests.size());

        // 3) Single-bone rig skips Glue Skinning with explicit localized feedback.
        plugin.upsertRig(new VirtualBoneRig(
                "rig-short",
                modelGuid,
                "ShortRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true));
        harness.appliedSkinningRequests.clear();
        final String shortNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-short", "b_root");
        final PartsTreeCustomObject shortNode = harness.upsertedObjects.get(modelGuid + "|" + shortNodeId);
        harness.registeredType
                .get()
                .handler()
                .onAction(shortNode, VirtualBoneDeformerPlugin.NODE_ACTION_COMPILE_NATIVE);
        assertTrue(plugin.lastCompilationSucceeded());
        assertTrue(harness.appliedSkinningRequests.isEmpty());
        assertTrue(harness.lastNotification().message().contains("胶水蒙皮"));

        plugin.disable();
    }

    @Test
    void createAndDeleteStatusNotificationsSubstituteNamesWithoutPlaceholderLeakage() {
        for (final Locale locale : List.of(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH)) {
            final InMemoryPluginStorage storage = new InMemoryPluginStorage();
            final String modelGuid = "model-status-" + locale.toLanguageTag();
            final TestHarness harness =
                    new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(locale));
            final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
            plugin.init(harness.context);
            plugin.enable();

            harness.registeredActions
                    .get(VirtualBoneDeformerPlugin.ACTION_CREATE_RIG)
                    .handler()
                    .accept(null);
            final StatusNotification createdNotice = harness.lastNotification();
            assertEquals("INFO", createdNotice.severity());
            assertFalse(createdNotice.message().contains("{0}"), "status.created must not leak {0}");
            assertTrue(createdNotice.message().contains("VirtualBoneRig"));

            final PartsTreeCustomObject createdNode =
                    harness.upsertedObjects.values().iterator().next();
            harness.registeredType.get().handler().onDeleteRequested(createdNode);
            final StatusNotification deletedNotice = harness.lastNotification();
            assertEquals("INFO", deletedNotice.severity());
            assertFalse(deletedNotice.message().contains("{0}"), "status.deleted must not leak {0}");
            assertTrue(deletedNotice.message().contains("RootBone"));

            plugin.disable();
        }
    }

    @Test
    void inspectorViewAndAllI18nCatalogsRenderLocalizedTextWithoutHardcodedEnglish() throws IOException {
        // 1) Verify baseline-keys.txt and all 6 language bundles have identical keys and matching placeholders.
        final List<String> baselineKeys;
        try (InputStream in = getClass().getResourceAsStream("/META-INF/turboism/i18n/baseline-keys.txt")) {
            assertNotNull(in, "Missing baseline-keys.txt");
            baselineKeys = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
        final Set<String> expectedKeySet = new LinkedHashSet<>(baselineKeys);
        assertEquals(baselineKeys.size(), expectedKeySet.size(), "baseline-keys.txt must not have duplicates");

        final List<String> bundleNames = List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties");
        final Properties defaultProps = loadBundleProperties("messages.properties");
        final Pattern placeholderPattern = Pattern.compile("\\{\\d+\\}");
        for (final String bundleName : bundleNames) {
            final Properties props = loadBundleProperties(bundleName);
            assertEquals(
                    expectedKeySet, props.stringPropertyNames(), bundleName + " keys must match baseline-keys.txt");
            for (final String key : expectedKeySet) {
                assertFalse(props.getProperty(key).isBlank(), bundleName + " has blank value for " + key);
                assertEquals(
                        extractPlaceholders(defaultProps.getProperty(key), placeholderPattern),
                        extractPlaceholders(props.getProperty(key), placeholderPattern),
                        bundleName + " placeholder mismatch for " + key);
            }
        }

        // 2) Verify VirtualBoneInspectorView.build(...) in Simplified Chinese and English has zero hardcoded English.
        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "HairBase",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik_1",
                "HairIK",
                0,
                "b_root",
                Optional.empty(),
                Optional.empty(),
                80.0,
                0.0,
                1,
                0.75,
                0.0,
                false,
                false,
                false,
                true);
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc_1",
                "HairFollow",
                0,
                "b_root",
                List.of("b_root"),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);
        final VirtualBoneRig rigWithConstraints = new VirtualBoneRig(
                "rig-i18n",
                "model-i18n",
                "HairRig",
                Optional.empty(),
                List.of(root),
                List.of(ik),
                List.of(tc),
                List.of(),
                List.of(),
                List.of(),
                true);
        final VirtualBoneRig rigWithoutConstraints =
                rigWithConstraints.withIkConstraints(List.of()).withTransformConstraints(List.of());

        final PluginLocalization zh = bundleLocalization(Locale.SIMPLIFIED_CHINESE);
        final List<String> zhStringsWithConstraints =
                collectRenderedStrings(VirtualBoneInspectorView.build(rigWithConstraints, root, zh));
        final List<String> zhStringsWithoutConstraints =
                collectRenderedStrings(VirtualBoneInspectorView.build(rigWithoutConstraints, root, zh));

        assertTrue(zhStringsWithConstraints.contains("DQS（双四元数）"));
        assertTrue(zhStringsWithConstraints.contains("LBS（线性混合）"));
        assertTrue(zhStringsWithConstraints.stream().anyMatch(s -> s.contains("根节点")));
        assertTrue(zhStringsWithConstraints.contains("IK 约束：HairIK（混合=0.75）"));
        assertTrue(zhStringsWithConstraints.contains("变换约束：HairFollow"));
        assertTrue(zhStringsWithoutConstraints.contains("无"));

        final List<String> forbiddenHardcoded = List.of(
                "DQS (Dual Quaternion)", "LBS (Linear Blend)", "Root", "IK: HairIK", "Transform: HairFollow", "None");
        for (final String forbidden : forbiddenHardcoded) {
            assertFalse(
                    zhStringsWithConstraints.stream().anyMatch(s -> s.equals(forbidden) || s.contains(forbidden)),
                    "Simplified Chinese Inspector leaked hardcoded English: " + forbidden);
            assertFalse(
                    zhStringsWithoutConstraints.stream().anyMatch(s -> s.equals(forbidden) || s.contains(forbidden)),
                    "Simplified Chinese Inspector (empty constraints) leaked hardcoded English: " + forbidden);
        }

        final PluginLocalization en = bundleLocalization(Locale.ENGLISH);
        final List<String> enStringsWithConstraints =
                collectRenderedStrings(VirtualBoneInspectorView.build(rigWithConstraints, root, en));
        final List<String> enStringsWithoutConstraints =
                collectRenderedStrings(VirtualBoneInspectorView.build(rigWithoutConstraints, root, en));
        assertTrue(enStringsWithConstraints.contains("DQS (Dual Quaternion)"));
        assertTrue(enStringsWithConstraints.contains("LBS (Linear Blend)"));
        assertTrue(enStringsWithConstraints.stream().anyMatch(s -> s.contains("Root")));
        assertTrue(enStringsWithConstraints.contains("IK: HairIK (mix=0.75)"));
        assertTrue(enStringsWithConstraints.contains("Transform: HairFollow"));
        assertTrue(enStringsWithoutConstraints.contains("None"));
    }

    @Test
    void inspectorConstraintToggleAndRemoveUpdatesRigSolverAndView() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-constraints-lifecycle";
        final TestHarness harness =
                new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.ENGLISH));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition upper = new BoneDefinition(
                "upper",
                "UpperArm",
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
                "LowerArm",
                Optional.of("upper"),
                100.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik_arm",
                "ArmIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                0.0,
                140.0,
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc_arm",
                "ArmFollow",
                0,
                "upper",
                List.of("lower"),
                0.0,
                0.0,
                45.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);
        plugin.upsertRig(new VirtualBoneRig(
                "rig-c",
                modelGuid,
                "ArmRig",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ik),
                List.of(tc),
                List.of(),
                List.of(),
                List.of(),
                true));

        final String lowerNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-c", "lower");
        final PartsTreeCustomObject lowerNode = harness.upsertedObjects.get(modelGuid + "|" + lowerNodeId);
        final var handler = harness.registeredType.get().handler();

        // Inspector shows toggles and remove buttons for both IK and Transform constraints.
        final PanelView initialView = handler.buildInspectorView(lowerNode).orElseThrow();
        final List<PanelView.Toggle> initialToggles = collectNodes(initialView, PanelView.Toggle.class);
        final List<PanelView.Button> initialButtons = collectNodes(initialView, PanelView.Button.class);
        assertTrue(initialToggles.stream()
                .anyMatch(t -> (VirtualBoneInspectorView.ACTION_TOGGLE_IK_PREFIX + "ik_arm").equals(t.actionId())
                        && t.selected()));
        assertTrue(initialButtons.stream()
                .anyMatch(b -> (VirtualBoneInspectorView.ACTION_REMOVE_IK_PREFIX + "ik_arm").equals(b.actionId())));
        assertTrue(initialToggles.stream()
                .anyMatch(t -> (VirtualBoneInspectorView.ACTION_TOGGLE_TRANSFORM_PREFIX + "tc_arm").equals(t.actionId())
                        && t.selected()));
        assertTrue(initialButtons.stream()
                .anyMatch(b ->
                        (VirtualBoneInspectorView.ACTION_REMOVE_TRANSFORM_PREFIX + "tc_arm").equals(b.actionId())));

        final BoneOverlayScene sceneEnabled =
                plugin.overlaySceneForModel(modelGuid).orElseThrow();
        final float upperTipYWithIk = sceneEnabled.bones().stream()
                .filter(b -> "upper".equals(b.boneId()))
                .findFirst()
                .orElseThrow()
                .tip()
                .y();
        assertTrue(Math.abs(upperTipYWithIk) > 1.0f, "Active IK should bend upper arm off the X axis");

        // Toggle IK off -> solver skips IK, badge drops IK, Inspector toggle reflects false.
        handler.onInspectorAction(
                lowerNode,
                VirtualBoneInspectorView.ACTION_TOGGLE_IK_PREFIX + "ik_arm",
                Optional.of(UiActionEvent.toggle("vbone.inspector.ik.enabled.ik_arm", false)));
        assertFalse(plugin.rigsForModel(modelGuid).get(0).ikConstraints().get(0).enabled());
        assertEquals(
                "FK", harness.upsertedObjects.get(modelGuid + "|" + lowerNodeId).statusBadge());
        final BoneOverlayScene sceneIkDisabled =
                plugin.overlaySceneForModel(modelGuid).orElseThrow();
        final float upperTipYWithoutIk = sceneIkDisabled.bones().stream()
                .filter(b -> "upper".equals(b.boneId()))
                .findFirst()
                .orElseThrow()
                .tip()
                .y();
        assertEquals(0.0f, upperTipYWithoutIk, 1e-2f, "Disabled IK must not bend upper arm");

        // Toggle Transform constraint off -> model reflects disabled.
        handler.onInspectorAction(
                lowerNode,
                VirtualBoneInspectorView.ACTION_TOGGLE_TRANSFORM_PREFIX + "tc_arm",
                Optional.of(UiActionEvent.toggle("vbone.inspector.transform.enabled.tc_arm", false)));
        assertFalse(plugin.rigsForModel(modelGuid)
                .get(0)
                .transformConstraints()
                .get(0)
                .enabled());

        // Remove both IK and Transform constraints -> rig lists become empty and Inspector shows None.
        handler.onInspectorAction(
                lowerNode, VirtualBoneInspectorView.ACTION_REMOVE_IK_PREFIX + "ik_arm", Optional.empty());
        handler.onInspectorAction(
                lowerNode, VirtualBoneInspectorView.ACTION_REMOVE_TRANSFORM_PREFIX + "tc_arm", Optional.empty());
        final VirtualBoneRig afterRemoval = plugin.rigsForModel(modelGuid).get(0);
        assertTrue(afterRemoval.ikConstraints().isEmpty());
        assertTrue(afterRemoval.transformConstraints().isEmpty());
        assertTrue(
                plugin.overlaySceneForModel(modelGuid).orElseThrow().ikTargets().isEmpty());
        final PanelView viewAfterRemoval = handler.buildInspectorView(lowerNode).orElseThrow();
        assertTrue(collectRenderedStrings(viewAfterRemoval).contains("None"));

        plugin.disable();
    }

    @Test
    void inspectorPhysicsEnableToggleRemoveAndDuplicateTreeNotice() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-physics-lifecycle";
        final TestHarness harness =
                new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.ENGLISH));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b_hair",
                "HairStrand",
                Optional.empty(),
                70.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        plugin.upsertRig(new VirtualBoneRig(
                "rig-p",
                modelGuid,
                "HairRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true));

        final String nodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-p", "b_hair");
        final PartsTreeCustomObject node = harness.upsertedObjects.get(modelGuid + "|" + nodeId);
        final var handler = harness.registeredType.get().handler();

        // Unconfigured physics: Inspector shows Enable button and disables all 5 physics text inputs.
        final PanelView unconfiguredView = handler.buildInspectorView(node).orElseThrow();
        assertTrue(collectNodes(unconfiguredView, PanelView.Button.class).stream()
                .anyMatch(b -> VirtualBoneInspectorView.ACTION_ENABLE_PHYSICS.equals(b.actionId()) && b.enabled()));
        final List<PanelView.TextInput> unconfiguredPhysicsInputs =
                collectNodes(unconfiguredView, PanelView.TextInput.class).stream()
                        .filter(i -> i.actionId().startsWith("vbone.inspector.set-physics-"))
                        .toList();
        assertEquals(5, unconfiguredPhysicsInputs.size());
        assertTrue(unconfiguredPhysicsInputs.stream().noneMatch(PanelView.TextInput::enabled));

        // Enable physics from Inspector -> physics config added, inputs enabled, toggle & remove shown.
        handler.onInspectorAction(node, VirtualBoneInspectorView.ACTION_ENABLE_PHYSICS, Optional.empty());
        assertEquals(1, plugin.rigsForModel(modelGuid).get(0).physicsConfigs().size());
        assertTrue(plugin.rigsForModel(modelGuid).get(0).physicsConfigs().get(0).enabled());

        final PanelView configuredView = handler.buildInspectorView(node).orElseThrow();
        assertTrue(collectNodes(configuredView, PanelView.Toggle.class).stream()
                .anyMatch(t ->
                        VirtualBoneInspectorView.ACTION_TOGGLE_PHYSICS_ENABLED.equals(t.actionId()) && t.selected()));
        assertTrue(collectNodes(configuredView, PanelView.Button.class).stream()
                .anyMatch(b -> VirtualBoneInspectorView.ACTION_REMOVE_PHYSICS.equals(b.actionId())));
        assertTrue(collectNodes(configuredView, PanelView.TextInput.class).stream()
                .filter(i -> i.actionId().startsWith("vbone.inspector.set-physics-"))
                .allMatch(PanelView.TextInput::enabled));

        // Duplicate tree menu NODE_ACTION_CONFIGURE_PHYSICS emits INFO status notice instead of silent no-op.
        harness.notifications.clear();
        handler.onAction(node, VirtualBoneDeformerPlugin.NODE_ACTION_CONFIGURE_PHYSICS);
        assertEquals(1, harness.notifications.size());
        assertEquals("INFO", harness.lastNotification().severity());
        assertTrue(harness.lastNotification().message().contains("HairStrand"));
        assertFalse(harness.lastNotification().message().contains("{0}"));

        // Toggle physics off -> config remains but disabled, badge drops 4DOF.
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_TOGGLE_PHYSICS_ENABLED,
                Optional.of(UiActionEvent.toggle("vbone.inspector.physics.enabled", false)));
        assertFalse(
                plugin.rigsForModel(modelGuid).get(0).physicsConfigs().get(0).enabled());
        assertEquals("FK", harness.upsertedObjects.get(modelGuid + "|" + nodeId).statusBadge());

        // Remove physics -> physicsConfigs becomes empty and Inspector returns to unconfigured state.
        handler.onInspectorAction(node, VirtualBoneInspectorView.ACTION_REMOVE_PHYSICS, Optional.empty());
        assertTrue(plugin.rigsForModel(modelGuid).get(0).physicsConfigs().isEmpty());
        final PanelView afterRemoveView = handler.buildInspectorView(node).orElseThrow();
        assertTrue(collectNodes(afterRemoveView, PanelView.Button.class).stream()
                .anyMatch(b -> VirtualBoneInspectorView.ACTION_ENABLE_PHYSICS.equals(b.actionId())));

        plugin.disable();
    }

    @Test
    void inspectorUnifiedValidationWarnsAndRefreshesWithoutMutatingRig() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-validation";
        final TestHarness harness =
                new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.ENGLISH));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b_val",
                "Spine",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                new BoneTransform(10.0, 20.0, 30.0, 1.2, 0.8, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final VirtualBoneRig initialRig = new VirtualBoneRig(
                "rig-val",
                modelGuid,
                "ValRig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        plugin.upsertRig(initialRig);

        final String nodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-val", "b_val");
        final PartsTreeCustomObject node = harness.upsertedObjects.get(modelGuid + "|" + nodeId);
        final var handler = harness.registeredType.get().handler();

        // Direct action outcome checks verify ValidationWarning is returned for every non-physics field.
        assertTrue(VirtualBoneInspectorActions.apply(
                        initialRig,
                        root,
                        VirtualBoneInspectorView.ACTION_RENAME,
                        Optional.of(UiActionEvent.text("vbone.inspector.name", "   ")))
                .warning()
                .isPresent());
        assertTrue(VirtualBoneInspectorActions.apply(
                        initialRig,
                        root,
                        VirtualBoneInspectorView.ACTION_SET_LENGTH,
                        Optional.of(UiActionEvent.text("vbone.inspector.length", "-5.0")))
                .warning()
                .isPresent());

        harness.notifications.clear();
        final int upsertsBefore = harness.partsTreeUpsertCount.get();

        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_RENAME,
                Optional.of(UiActionEvent.text("vbone.inspector.name", "   ")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_X,
                Optional.of(UiActionEvent.text("vbone.inspector.x", "abc")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_Y,
                Optional.of(UiActionEvent.text("vbone.inspector.y", "NaN")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_ROTATION,
                Optional.of(UiActionEvent.text("vbone.inspector.rotation", "Infinity")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_SCALE_X,
                Optional.of(UiActionEvent.text("vbone.inspector.scaleX", "nope")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_SCALE_Y,
                Optional.of(UiActionEvent.text("vbone.inspector.scaleY", "-Infinity")));
        handler.onInspectorAction(
                node,
                VirtualBoneInspectorView.ACTION_SET_LENGTH,
                Optional.of(UiActionEvent.text("vbone.inspector.length", "-12.5")));

        // Rig must remain completely unchanged.
        assertEquals(initialRig, plugin.rigsForModel(modelGuid).get(0));
        // All 7 rejected inputs must emit WARNING notifications with resolved field names and trigger tree refresh.
        assertEquals(7, harness.notifications.size());
        assertTrue(harness.notifications.stream().allMatch(n -> "WARNING".equals(n.severity())));
        assertTrue(harness.notifications.stream().noneMatch(n -> n.message().contains("{0}")));
        assertTrue(
                harness.partsTreeUpsertCount.get() >= upsertsBefore + 7,
                "Each validation warning must trigger tree/Inspector refresh to revert dirty input");

        plugin.disable();
    }

    @Test
    void destructiveDeleteAndClearNativeChildrenRequireConfirmationAndFailClosed() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final String modelGuid = "model-confirm-guards";
        final TestHarness harness =
                new TestHarness(storage, modelGuid, List.of(), List.of(), bundleLocalization(Locale.ENGLISH));
        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(harness.context);
        plugin.enable();

        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "RootBone",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(),
                Optional.empty(),
                List.of("guid-mesh-1", "guid-mesh-2"));
        final BoneDefinition child = new BoneDefinition(
                "b_child",
                "ChildBone",
                Optional.of("b_root"),
                50.0,
                new BoneTransform(80.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        plugin.upsertRig(new VirtualBoneRig(
                "rig-guard",
                modelGuid,
                "GuardRig",
                Optional.empty(),
                List.of(root, child),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true));

        final String rootNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-guard", "b_root");
        final String childNodeId = VirtualBoneDeformerPlugin.encodeNodeId("rig-guard", "b_child");
        final DeformerTreeCustomObject rootNode = harness.upsertedDeformerObjects.get(modelGuid + "|" + rootNodeId);
        final DeformerTreeCustomObject childNode = harness.upsertedDeformerObjects.get(modelGuid + "|" + childNodeId);
        final var handler = harness.registeredDeformerType.get().handler();

        final String initialSidecar = storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                .toCompletableFuture()
                .join()
                .value()
                .orElseThrow();

        // 1) Cancelling confirmation prevents clearNativeChildren (both tree menu and Inspector) and deleteBoneNode.
        harness.confirmDialogHandler = req -> false;
        handler.onAction(rootNode, VirtualBoneDeformerPlugin.NODE_ACTION_CLEAR_NATIVE_CHILDREN);
        handler.onInspectorAction(rootNode, VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN, Optional.empty());
        handler.onAction(childNode, VirtualBoneDeformerPlugin.NODE_ACTION_DELETE);

        assertEquals(3, harness.confirmedDialogs.size());
        assertEquals(2, plugin.rigsForModel(modelGuid).get(0).bones().size());
        assertEquals(
                List.of("guid-mesh-1", "guid-mesh-2"),
                plugin.rigsForModel(modelGuid)
                        .get(0)
                        .findBone("b_root")
                        .orElseThrow()
                        .childNativeObjectGuids());
        assertEquals(
                initialSidecar,
                storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .orElseThrow(),
                "Cancelled destructive actions must not modify sidecar JSON");

        // 2) Unavailable dialog service fails closed and emits ERROR notification.
        harness.notifications.clear();
        harness.confirmDialogHandler = req -> {
            throw new UnsupportedOperationException("dialog service unavailable");
        };
        handler.onAction(childNode, VirtualBoneDeformerPlugin.NODE_ACTION_DELETE);
        assertEquals(2, plugin.rigsForModel(modelGuid).get(0).bones().size());
        assertEquals("ERROR", harness.lastNotification().severity());

        // 3) Confirming clearNativeChildren and deleteBoneNode executes cleanly, including last-bone dialog.
        harness.confirmedDialogs.clear();
        harness.confirmDialogHandler = req -> true;
        handler.onInspectorAction(rootNode, VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN, Optional.empty());
        assertTrue(plugin.rigsForModel(modelGuid)
                .get(0)
                .findBone("b_root")
                .orElseThrow()
                .childNativeObjectGuids()
                .isEmpty());

        handler.onAction(childNode, VirtualBoneDeformerPlugin.NODE_ACTION_DELETE);
        assertEquals(1, plugin.rigsForModel(modelGuid).get(0).bones().size());
        assertEquals(
                "virtual-bone-deformer.confirm.delete-bone",
                harness.confirmedDialogs
                        .get(harness.confirmedDialogs.size() - 1)
                        .id());

        // Cancel deleting last bone -> rig stays intact in memory and sidecar.
        final String singleBoneSidecar = storage.readUtf8(
                        VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                .toCompletableFuture()
                .join()
                .value()
                .orElseThrow();
        harness.confirmDialogHandler = req -> false;
        handler.onAction(rootNode, VirtualBoneDeformerPlugin.NODE_ACTION_DELETE);
        assertEquals(1, plugin.rigsForModel(modelGuid).size());
        assertEquals(
                "virtual-bone-deformer.confirm.delete-last-bone",
                harness.confirmedDialogs
                        .get(harness.confirmedDialogs.size() - 1)
                        .id());
        assertTrue(harness.confirmedDialogs
                .get(harness.confirmedDialogs.size() - 1)
                .body()
                .contains("GuardRig"));
        assertEquals(
                singleBoneSidecar,
                storage.readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), 1024 * 1024)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .orElseThrow());

        // Confirm deleting last bone -> entire rig is removed.
        harness.confirmDialogHandler = req -> true;
        handler.onAction(rootNode, VirtualBoneDeformerPlugin.NODE_ACTION_DELETE);
        assertTrue(plugin.rigsForModel(modelGuid).isEmpty());

        plugin.disable();
    }

    @Test
    void inspectorActionsDisableNoOpButtonsAndHideBackingDeformerId() {
        final PluginLocalization en = bundleLocalization(Locale.ENGLISH);
        final BoneDefinition rootWithoutChildren = new BoneDefinition(
                "b_root",
                "RootBone",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(),
                Optional.empty(),
                List.of(),
                Optional.of("turboism_bone_deformer_secret_id"));
        final BoneDefinition childWithNativeChildren = new BoneDefinition(
                "b_child",
                "ChildBone",
                Optional.of("b_root"),
                50.0,
                new BoneTransform(80.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(),
                Optional.empty(),
                List.of("guid-mesh-1"),
                Optional.of("turboism_bone_deformer_child_secret"));
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-ui",
                "model-ui",
                "UiRig",
                Optional.empty(),
                List.of(rootWithoutChildren, childWithNativeChildren),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final PanelView rootView = VirtualBoneInspectorView.build(rig, rootWithoutChildren, en);
        final List<String> rootStrings = collectRenderedStrings(rootView);
        assertTrue(
                rootStrings.stream().noneMatch(s -> s.contains("turboism_bone_deformer_secret_id")),
                "Inspector must not expose internal backingDeformerId");
        assertTrue(
                rootStrings.stream().noneMatch(s -> s.contains("Backing Deformer ID")),
                "Inspector must not render Backing Deformer ID label");

        final List<PanelView.Button> rootButtons = collectNodes(rootView, PanelView.Button.class);
        assertFalse(
                rootButtons.stream()
                        .filter(b -> VirtualBoneInspectorView.ACTION_DETACH_PARENT.equals(b.actionId()))
                        .findFirst()
                        .orElseThrow()
                        .enabled(),
                "Root bone Detach from Parent button must be disabled");
        assertFalse(
                rootButtons.stream()
                        .filter(b -> VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN.equals(b.actionId()))
                        .findFirst()
                        .orElseThrow()
                        .enabled(),
                "Childless bone Clear Attached Native Children button must be disabled");

        final PanelView childView = VirtualBoneInspectorView.build(rig, childWithNativeChildren, en);
        final List<PanelView.Button> childButtons = collectNodes(childView, PanelView.Button.class);
        assertTrue(
                childButtons.stream()
                        .filter(b -> VirtualBoneInspectorView.ACTION_DETACH_PARENT.equals(b.actionId()))
                        .findFirst()
                        .orElseThrow()
                        .enabled(),
                "Child bone Detach from Parent button must be enabled");
        assertTrue(
                childButtons.stream()
                        .filter(b -> VirtualBoneInspectorView.ACTION_CLEAR_NATIVE_CHILDREN.equals(b.actionId()))
                        .findFirst()
                        .orElseThrow()
                        .enabled(),
                "Bone with native children Clear Attached Native Children button must be enabled");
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

    private static Drawable fakeDrawable(final String id, final String name) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "name" -> name;
                    default -> null;
                });
    }

    private static Properties loadBundleProperties(final String filename) throws IOException {
        final Properties props = new Properties();
        try (InputStream in =
                VirtualBoneDeformerPluginTest.class.getResourceAsStream("/META-INF/turboism/i18n/" + filename)) {
            assertNotNull(in, "Missing i18n bundle: " + filename);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static Set<String> extractPlaceholders(final String template, final Pattern pattern) {
        final Set<String> found = new LinkedHashSet<>();
        final Matcher matcher = pattern.matcher(template);
        while (matcher.find()) {
            found.add(matcher.group());
        }
        return found;
    }

    private static PluginLocalization bundleLocalization(final Locale locale) {
        final String fileName =
                Locale.SIMPLIFIED_CHINESE.equals(locale) ? "messages_zh_Hans.properties" : "messages_en.properties";
        final Properties props;
        try {
            props = loadBundleProperties(fileName);
        } catch (final IOException failure) {
            throw new IllegalStateException("Failed to load i18n bundle " + fileName, failure);
        }
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return locale;
            }

            @Override
            public String text(final String key) {
                final String value = props.getProperty(key);
                if (value == null) {
                    throw new IllegalArgumentException("Missing i18n key: " + key);
                }
                return value;
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return props.containsKey(key);
            }
        };
    }

    private static List<String> collectRenderedStrings(final PanelView view) {
        final List<String> out = new ArrayList<>();
        collectRenderedStrings(view, out);
        return out;
    }

    private static void collectRenderedStrings(final PanelView view, final List<String> out) {
        if (view instanceof PanelView.Column column) {
            for (final PanelView child : column.children()) {
                collectRenderedStrings(child, out);
            }
        } else if (view instanceof PanelView.Row row) {
            for (final PanelView child : row.children()) {
                collectRenderedStrings(child, out);
            }
        } else if (view instanceof PanelView.CollapsibleSection section) {
            out.add(section.title());
            for (final PanelView child : section.children()) {
                collectRenderedStrings(child, out);
            }
        } else if (view instanceof PanelView.Text text) {
            out.add(text.value());
        } else if (view instanceof PanelView.TextInput input) {
            out.add(input.label());
            out.add(input.value());
        } else if (view instanceof PanelView.Toggle toggle) {
            out.add(toggle.label());
        } else if (view instanceof PanelView.Button button) {
            out.add(button.label());
        } else if (view instanceof PanelView.Select select) {
            out.add(select.label());
            for (final PanelView.Option option : select.options()) {
                out.add(option.label());
            }
        }
    }

    private static <T extends PanelView> List<T> collectNodes(final PanelView view, final Class<T> type) {
        final List<T> out = new ArrayList<>();
        collectNodes(view, type, out);
        return out;
    }

    private static <T extends PanelView> void collectNodes(
            final PanelView view, final Class<T> type, final List<T> out) {
        if (type.isInstance(view)) {
            out.add(type.cast(view));
        }
        if (view instanceof PanelView.Column column) {
            for (final PanelView child : column.children()) {
                collectNodes(child, type, out);
            }
        } else if (view instanceof PanelView.Row row) {
            for (final PanelView child : row.children()) {
                collectNodes(child, type, out);
            }
        } else if (view instanceof PanelView.CollapsibleSection section) {
            for (final PanelView child : section.children()) {
                collectNodes(child, type, out);
            }
        }
    }

    private static final class TestHarness {
        final Map<String, PartsTreeCustomObject> upsertedObjects = new LinkedHashMap<>();
        final Map<String, DeformerTreeCustomObject> upsertedDeformerObjects = new LinkedHashMap<>();
        final AtomicInteger partsTreeUpsertCount = new AtomicInteger();
        final Map<String, ActionRegistry.Action> registeredActions = new LinkedHashMap<>();
        final List<String> createdWarpIds = new ArrayList<>();
        final List<OverlayContribution> overlays = new ArrayList<>();
        final List<StatusNotification> notifications = new ArrayList<>();
        final List<DialogRequest> confirmedDialogs = new ArrayList<>();
        Function<DialogRequest, Boolean> confirmDialogHandler = req -> true;
        final List<SkinningService.ApplyRequest> appliedSkinningRequests = new ArrayList<>();
        final AtomicReference<PartsTreeCustomObjectType> registeredType = new AtomicReference<>();
        final AtomicReference<DeformerTreeCustomObjectType> registeredDeformerType = new AtomicReference<>();
        final PluginContext context;

        TestHarness(final PluginStorage storage, final String activeModelGuid) {
            this(storage, activeModelGuid, List.of(), List.of(), null);
        }

        TestHarness(final PluginStorage storage, final String activeModelGuid, final List<Deformer> projectDeformers) {
            this(storage, activeModelGuid, projectDeformers, List.of(), null);
        }

        TestHarness(
                final PluginStorage storage,
                final String activeModelGuid,
                final List<Deformer> projectDeformers,
                final List<Drawable> projectDrawables,
                final PluginLocalization localizationOverride) {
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
                        case "createRotation" ->
                            (RotationDeformer) Proxy.newProxyInstance(
                                    RotationDeformer.class.getClassLoader(),
                                    new Class<?>[] {RotationDeformer.class},
                                    (rp, rm, ra) -> switch (rm.getName()) {
                                        case "id" -> new DeformerId((String) args[0]);
                                        case "addRotationParameter" -> (ParameterId) ra[1];
                                        case "hashCode" -> System.identityHashCode(rp);
                                        case "equals" -> rp == ra[0];
                                        case "toString" -> "FakeRotationDeformer[" + args[0] + "]";
                                        default -> null;
                                    });
                        default -> null;
                    });
            final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(),
                    new Class<?>[] {Drawables.class},
                    (proxy, method, args) -> "all".equals(method.getName()) ? projectDrawables : null);
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ModelId(activeModelGuid);
                        case "deformers" -> deformers;
                        case "drawables" -> drawables;
                        default -> null;
                    });
            final CubismModelAccess modelAccess = () -> model;
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    try {
                        final T value = work.run();
                        final HistorySnapshot snap = HistorySnapshot.unavailable();
                        return AuthoringTransactionResult.committed(
                                value,
                                new AuthoringTransactionReceipt(
                                        "tx-1", options.label(), snap, snap, Optional.of("hist-1")));
                    } catch (final Exception failure) {
                        final HistorySnapshot snap = HistorySnapshot.unavailable();
                        return AuthoringTransactionResult.rolledBack(
                                new AuthoringTransactionReceipt("tx-rb", options.label(), snap, snap, Optional.empty()),
                                failure.getMessage());
                    }
                }
            };
            final SkinningService skinningService = new SkinningService() {
                @Override
                public Inspection inspect() {
                    return new Inspection(true, List.of(), List.of(), List.of());
                }

                @Override
                public List<String> apply(final String artMeshId, final List<String> rotationDeformerIds) {
                    appliedSkinningRequests.add(new ApplyRequest(artMeshId, rotationDeformerIds));
                    return List.of("Glue_" + artMeshId);
                }

                @Override
                public List<String> apply(final ApplyRequest request) {
                    appliedSkinningRequests.add(request);
                    return List.of("Glue_" + request.artMeshId());
                }
            };
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "model" -> modelAccess;
                        case "authoringTransactions" -> txService;
                        case "skinning" -> skinningService;
                        default -> Optional.empty();
                    });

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
                            partsTreeUpsertCount.incrementAndGet();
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
                        case "notifyStatus" -> {
                            notifications.add((StatusNotification) args[0]);
                            yield (Registration) () -> {};
                        }
                        case "confirmDialog" -> {
                            final DialogRequest req = (DialogRequest) args[0];
                            confirmedDialogs.add(req);
                            yield confirmDialogHandler.apply(req);
                        }
                        default -> null;
                    });

            final ContextMenuRegistry contextMenus = contribution -> () -> {};
            final ActionRegistry actions = (id, action) -> {
                registeredActions.put(id, action);
                return () -> registeredActions.remove(id);
            };
            final PluginLocalization localization = localizationOverride != null
                    ? localizationOverride
                    : (PluginLocalization) Proxy.newProxyInstance(
                            PluginLocalization.class.getClassLoader(),
                            new Class<?>[] {PluginLocalization.class},
                            (p, m, a) -> switch (m.getName()) {
                                case "locale" -> Locale.ROOT;
                                case "contains" -> true;
                                default -> a != null && a.length > 0 ? String.valueOf(a[0]) : "";
                            });

            this.context = (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "logger" -> NoopPluginLogger.INSTANCE;
                        case "localization" -> localization;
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

        StatusNotification lastNotification() {
            return notifications.get(notifications.size() - 1);
        }
    }
}
