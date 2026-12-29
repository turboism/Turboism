package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.PluginTestEnvironment;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPosePanelView;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

        // Disable is idempotent.
        plugin.disable();
        plugin.disable();
        assertTrue(env.overlays.isEmpty());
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
