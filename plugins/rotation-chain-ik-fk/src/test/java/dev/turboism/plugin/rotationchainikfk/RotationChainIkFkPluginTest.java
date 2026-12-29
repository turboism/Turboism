package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.PluginTestEnvironment;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.RotationChainDiscovery;
import dev.turboism.plugin.rotationchainikfk.compat.VirtualBoneCompatPolicy;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.OutcomeKind;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlaySceneBuilder;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPosePanelView;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

final class RotationChainIkFkPluginTest {

    @Test
    void eventDrivenLifecycleHandlesSelectionParameterActionsAndIdempotentDisable() {
        final RigHarness rig = new RigHarness("model-lifecycle-1");
        final FakeRotation root = rig.addRotation("root", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation mid = rig.addRotation("mid", "root", 0f, 80f, 0f, 1f, false);
        rig.addRotation("tip", "mid", 0f, 60f, 0f, 1f, false);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        assertEquals(1, env.overlays.size());
        assertEquals(RotationChainIkFkPlugin.OVERLAY_ID, env.overlays.get(0).id());
        assertFalse(env.panels.isEmpty());

        // Selection event discovers the 3-node FK chain & 2-bone IK chain.
        env.selectionQuery.selected = List.of(mid.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        assertEquals(
                DiscoveredChainState.Mode.ACTIVE_CHAIN,
                plugin.currentChainState().mode());
        assertEquals(3, plugin.currentChainState().fkNodes().size());

        // Panel actions update preferences and persist to StorageRoot.DATA.
        env.invokeAction(RotationChainPosePanelView.ACTION_IK_STRETCH, UiActionEvent.toggle("ik.stretch", true));
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_SPACE,
                UiActionEvent.selection("fk.space", CoordinateSpace.WORLD.name()));
        env.invokeAction(RotationChainPosePanelView.ACTION_BOOKMARK_SAVE, null);

        assertTrue(plugin.currentPreferences().stretch());
        assertEquals(CoordinateSpace.WORLD, plugin.currentPreferences().fkSpace());
        assertEquals(1, plugin.currentPreferences().bookmarks().size());

        // FK pose via plugin entrypoint commits in a single Undo group.
        final PoseSolveResult fk = plugin.poseFkChain(
                List.of(new FkNodeTarget(root.id, CoordinateSpace.LOCAL, 25f)), ExecutionMode.COMMIT);
        assertEquals(Status.APPLIED, fk.status());
        assertEquals(25f, root.form.angle(), 0.05f);
        assertEquals(1, rig.tx.undoStack.size());

        // Parameter change event refreshes resting overlay & snapshots without polling.
        final var param = rig.addParameter("ParamAngleX", 10f);
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 10f));
        assertTrue(plugin.currentOverlayScene().isVisible());

        // Document lifecycle event with no active model resets state cleanly.
        env.hasActiveModel = false;
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                java.util.Optional.of("model-lifecycle-1"),
                java.util.Optional.empty()));
        assertEquals(DiscoveredChainState.Mode.NONE, plugin.currentChainState().mode());
        assertFalse(plugin.currentOverlayScene().isVisible());

        // Disable is idempotent and releases the panel registration cleanly.
        plugin.disable();
        plugin.disable();
        assertTrue(env.overlays.isEmpty());
        assertTrue(env.activePanels.isEmpty());
        assertEquals(1, env.panelCloseCount.get());
    }

    @Test
    void eventSubscriptionsNarrowToConcreteAfterEvents() throws NoSuchMethodException {
        final Method onParam =
                RotationChainIkFkPlugin.class.getMethod("onParameterValue", ParameterValueEvent.After.class);
        assertTrue(onParam.isAnnotationPresent(SubscribeEvent.class));
        assertEquals(ParameterValueEvent.After.class, onParam.getParameterTypes()[0]);

        final Method onDoc = RotationChainIkFkPlugin.class.getMethod(
                "onProjectDocumentLifecycle", ProjectDocumentLifecycleEvent.After.class);
        assertTrue(onDoc.isAnnotationPresent(SubscribeEvent.class));
        assertEquals(ProjectDocumentLifecycleEvent.After.class, onDoc.getParameterTypes()[0]);

        for (final Method method : RotationChainIkFkPlugin.class.getDeclaredMethods()) {
            if (!method.isAnnotationPresent(SubscribeEvent.class)) {
                continue;
            }
            final Class<?> paramType = method.getParameterTypes()[0];
            assertFalse(
                    paramType == ParameterValueEvent.class
                            || paramType == ParameterValueEvent.Before.class
                            || paramType == ParameterValueEvent.On.class,
                    "Plugin must not subscribe to ParameterValueEvent parent, Before, or On: " + method);
            assertFalse(
                    paramType == ProjectDocumentLifecycleEvent.class
                            || paramType == ProjectDocumentLifecycleEvent.Before.class
                            || paramType == ProjectDocumentLifecycleEvent.On.class,
                    "Plugin must not subscribe to ProjectDocumentLifecycleEvent parent, Before, or On: " + method);
        }
    }

    @Test
    void parameterAfterSkipsFullDeformerScanAndMatchesFullDiscoveryOutput() {
        final RigHarness rig = new RigHarness("model-large-rig");
        final FakeRotation root = rig.addRotation("root", null, 10f, 0f, 0f, 1f, false);
        final FakeRotation mid = rig.addRotation("mid", "root", 15f, 80f, 0f, 1f, false);
        rig.addRotation("tip", "mid", 5f, 60f, 0f, 1f, false);
        for (int i = 0; i < 300; i++) {
            rig.addRotation("extra_rot_" + i, null, 0f, i, 0f, 1f, false);
        }
        final var param = rig.addParameter("ParamAngleX", 0f);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        // When no chain is active (Mode.NONE), parameter updates are a complete no-op.
        rig.deformersAllCalls.set(0);
        rig.rotationDeformerFindCalls.set(0);
        final int panelsBeforeNone = env.panels.size();
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 5f));
        assertEquals(0, rig.deformersAllCalls.get());
        assertEquals(0, rig.rotationDeformerFindCalls.get());
        assertEquals(panelsBeforeNone, env.panels.size());

        // When yielded to virtual bone, parameter updates are also a complete no-op.
        final String boneId = VirtualBoneCompatPolicy.BONE_DEFORMER_ID_PREFIX + "arm_01";
        rig.addWarp(boneId, null, false, p -> p);
        env.selectionQuery.selected = List.of(new DeformerId(boneId));
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        rig.deformersAllCalls.set(0);
        rig.rotationDeformerFindCalls.set(0);
        final int panelsBeforeYield = env.panels.size();
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 10f));
        assertEquals(0, rig.deformersAllCalls.get());
        assertEquals(0, rig.rotationDeformerFindCalls.get());
        assertEquals(panelsBeforeYield, env.panels.size());

        // Select the native chain to enter ACTIVE_CHAIN.
        env.selectionQuery.selected = List.of(mid.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        assertEquals(
                DiscoveredChainState.Mode.ACTIVE_CHAIN,
                plugin.currentChainState().mode());

        // Parameter update with unchanged deformer poses skips deformers().all() AND deduplicates PanelView.
        rig.deformersAllCalls.set(0);
        rig.rotationDeformerFindCalls.set(0);
        final int panelsBeforeUnchanged = env.panels.size();
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 12f));
        assertEquals(0, rig.deformersAllCalls.get(), "Parameter update must not scan model.deformers().all()");
        assertEquals(3, rig.rotationDeformerFindCalls.get(), "Only the 3 active chain nodes should be looked up");
        assertEquals(
                panelsBeforeUnchanged,
                env.panels.size(),
                "Unchanged PanelView must skip uiHost.contributeEmbeddedPanel");

        // Mutate chain angles as if a Cubism parameter deformed the chain, then fire ParameterValueEvent.After.
        root.form = new RotationDeformerForm(35f, 0f, 0f, 1f, false, false);
        mid.form = new RotationDeformerForm(-20f, 80f, 0f, 1f, false, false);
        rig.deformersAllCalls.set(0);
        rig.rotationDeformerFindCalls.set(0);
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 25f));

        assertEquals(0, rig.deformersAllCalls.get(), "Parameter update must never call model.deformers().all()");
        assertEquals(3, rig.rotationDeformerFindCalls.get());
        assertEquals(panelsBeforeUnchanged + 1, env.panels.size(), "Changed pose must update panel");
        assertEquals(1, env.panelAddCount.get(), "Panel must only be added once");
        assertEquals(0, env.panelCloseCount.get(), "Panel must never be closed/rebuilt during active refreshes");

        // Verify refreshed chain snapshots and overlay scene match full discover() output identically.
        final DiscoveredChainState fullDiscovered = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(mid.id), WriteTargetKind.CURRENT_POSE);
        final IkOverlayScene fullOverlay = IkOverlaySceneBuilder.build(rig.model, fullDiscovered);
        assertEquals(fullDiscovered.fkNodes(), plugin.currentChainState().fkNodes());
        assertEquals(fullOverlay, plugin.currentOverlayScene());

        // If a chain node disappears externally, refreshPoseSnapshots falls back safely to full discovery.
        rig.nodes.remove(mid.id);
        env.selectionQuery.selected = List.of();
        rig.deformersAllCalls.set(0);
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 30f));
        assertEquals(DiscoveredChainState.Mode.NONE, plugin.currentChainState().mode());

        plugin.disable();
        assertEquals(1, env.panelCloseCount.get());
    }

    @Test
    void dragMoveAndRepeatedUpdatesUseInPlacePanelUpdatesWithoutRebuilding() {
        final RigHarness rig = new RigHarness("model-inplace-panel");
        rig.addRotation("upper", null, 10f, 0f, 0f, 1f, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false);
        rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        assertEquals(1, env.panelAddCount.get());
        assertEquals(0, env.panelCloseCount.get());

        env.selectionQuery.selected = List.of(lower.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        final Point2 handlePos =
                plugin.currentOverlayScene().ikHandle().orElseThrow().canvasPosition();
        assertEquals(
                OutcomeKind.DRAG_STARTED,
                plugin.handleCanvasPointerPress(handlePos).kind());

        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(130f, 70f)).kind());
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(120f, 60f)).kind());
        final int updatesAfterDistinctMoves = env.panelUpdateCount.get();
        // Repeating the exact same pointer target produces an identical PanelView and skips contributeEmbeddedPanel.
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(120f, 60f)).kind());
        assertEquals(updatesAfterDistinctMoves, env.panelUpdateCount.get());

        assertEquals(1, env.panelAddCount.get(), "host.addPanel must only be called once");
        assertTrue(env.panelUpdateCount.get() >= 2, "Subsequent panel updates must use in-place updateContent");
        assertEquals(0, env.panelCloseCount.get(), "closePanels must not be called during active drags");

        // Failed document lifecycle event must be ignored.
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                false,
                Optional.of("model-inplace-panel"),
                Optional.empty()));
        assertEquals(
                DiscoveredChainState.Mode.ACTIVE_CHAIN,
                plugin.currentChainState().mode());

        plugin.disable();
        assertEquals(1, env.panelCloseCount.get());
        assertTrue(env.activePanels.isEmpty());
    }

    @Test
    void uiEventWidgetCallbacksDeclareInternalWidgetScopeWhileGlobalCommandsRemainGlobal() {
        final RigHarness rig = new RigHarness("model-scope-1");
        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        final java.util.Set<String> expectedInternal = java.util.Set.of(
                RotationChainPosePanelView.ACTION_IK_BEND_AUTO,
                RotationChainPosePanelView.ACTION_IK_BEND_DIRECTION,
                RotationChainPosePanelView.ACTION_IK_SOFTNESS,
                RotationChainPosePanelView.ACTION_IK_STRETCH,
                RotationChainPosePanelView.ACTION_IK_COMPRESS,
                RotationChainPosePanelView.ACTION_IK_MIX,
                RotationChainPosePanelView.ACTION_WRITE_TARGET,
                RotationChainPosePanelView.ACTION_FK_SPACE,
                RotationChainPosePanelView.ACTION_FK_NODE_ANGLE,
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_MINUS,
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                RotationChainPosePanelView.ACTION_STORAGE_BACKEND);
        final java.util.Set<String> expectedGlobal = java.util.Set.of(
                RotationChainPosePanelView.ACTION_FK_PREVIEW,
                RotationChainPosePanelView.ACTION_FK_APPLY,
                RotationChainPosePanelView.ACTION_FK_RESET,
                RotationChainPosePanelView.ACTION_BOOKMARK_SAVE);

        assertEquals(16, env.actions.size());
        for (final String id : expectedInternal) {
            final ActionRegistry.Action action = env.actions.get(id);
            assertEquals(ActionScope.INTERNAL_WIDGET, action.scope(), "Expected INTERNAL_WIDGET for " + id);
        }
        for (final String id : expectedGlobal) {
            final ActionRegistry.Action action = env.actions.get(id);
            assertEquals(ActionScope.GLOBAL_COMMAND, action.scope(), "Expected GLOBAL_COMMAND for " + id);
        }
        plugin.disable();
    }

    @Test
    void pluginMainSourcesContainZeroPollingTimersOrSleepLoops() throws IOException {
        final Path mainSrc = Path.of("src/main/java");
        assertTrue(Files.isDirectory(mainSrc), "Expected src/main/java directory");
        try (Stream<Path> walk = Files.walk(mainSrc)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (final Path file : javaFiles) {
                final String content = Files.readString(file);
                assertFalse(content.contains("javax.swing.Timer"), "Forbidden Swing Timer in " + file);
                assertFalse(content.contains("java.util.Timer"), "Forbidden util Timer in " + file);
                assertFalse(
                        content.contains("ScheduledExecutorService"), "Forbidden ScheduledExecutorService in " + file);
                assertFalse(content.contains("Thread.sleep"), "Forbidden Thread.sleep in " + file);
            }
        }
    }
}
