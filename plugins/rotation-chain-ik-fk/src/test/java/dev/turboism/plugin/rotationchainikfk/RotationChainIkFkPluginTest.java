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
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPosePanelView;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.ActionScope;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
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
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin(Runnable::run);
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
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin(Runnable::run);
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
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin(Runnable::run);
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
                RotationChainPosePanelView.ACTION_STORAGE_BACKEND,
                RotationChainPosePanelView.ACTION_BOOKMARK_LOAD,
                RotationChainPosePanelView.ACTION_BOOKMARK_DELETE);
        final java.util.Set<String> expectedGlobal = java.util.Set.of(
                RotationChainPosePanelView.ACTION_FK_PREVIEW,
                RotationChainPosePanelView.ACTION_FK_APPLY,
                RotationChainPosePanelView.ACTION_FK_RESET,
                RotationChainPosePanelView.ACTION_BOOKMARK_SAVE);

        assertEquals(18, env.actions.size());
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

    @Test
    void i18nBundlesAndRenderedPanelContainNoInternalTermsOrRawIssueCodes() throws IOException {
        final Path i18nDir = Path.of("src/main/resources/META-INF/turboism/i18n");
        final List<String> bundleNames = List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties");
        Set<String> expectedKeys = null;
        for (final String bundleName : bundleNames) {
            final Path bundlePath = i18nDir.resolve(bundleName);
            assertTrue(Files.isRegularFile(bundlePath), "Missing i18n bundle: " + bundlePath);
            final String raw = Files.readString(bundlePath, StandardCharsets.UTF_8);
            assertFalse(raw.contains("PR #1668"), bundleName + " must not contain PR #1668");
            assertFalse(raw.contains("StorageRoot.DATA"), bundleName + " must not contain StorageRoot.DATA");
            for (final IssueCode code : IssueCode.values()) {
                assertFalse(raw.contains(code.name()), bundleName + " must not contain IssueCode " + code.name());
            }
            final Properties props = new Properties();
            try (InputStreamReader reader =
                    new InputStreamReader(Files.newInputStream(bundlePath), StandardCharsets.UTF_8)) {
                props.load(reader);
            }
            final Set<String> keys = props.stringPropertyNames();
            if (expectedKeys == null) {
                expectedKeys = keys;
            } else {
                assertEquals(expectedKeys, keys, "Key parity mismatch in " + bundleName);
            }
        }

        // Render panel with all 13 IssueCodes and verify no raw enum names or internal terms appear.
        final List<ValidationIssue> allIssues = new ArrayList<>();
        for (final IssueCode code : IssueCode.values()) {
            allIssues.add(new ValidationIssue(
                    code,
                    Optional.of(new DeformerId("node_a")),
                    Optional.of(new DeformerId("node_parent")),
                    "raw detail " + code.name()));
        }
        final DiscoveredChainState diagnosticChain = new DiscoveredChainState(
                DiscoveredChainState.Mode.NONE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                new ChainValidationResult(false, List.of(), allIssues),
                new ChainValidationResult(true, List.of(), List.of()),
                List.of());
        final PanelView view = RotationChainPosePanelView.build(
                PluginLocalization.unavailable(),
                diagnosticChain,
                RotationChainPreferences.defaults().withBookmark(new ChainBookmark("Arm", List.of("a", "b"))),
                Map.of(),
                Optional.empty(),
                false);
        final List<String> allRenderedStrings = collectAllStrings(view);
        assertFalse(allRenderedStrings.isEmpty());
        for (final String text : allRenderedStrings) {
            assertFalse(text.contains("PR #1668"), "Rendered panel leaked PR #1668: " + text);
            assertFalse(text.contains("StorageRoot.DATA"), "Rendered panel leaked StorageRoot.DATA: " + text);
            for (final IssueCode code : IssueCode.values()) {
                assertFalse(text.contains(code.name()), "Rendered panel leaked IssueCode " + code.name() + ": " + text);
            }
        }
    }

    @Test
    void bookmarkSaveLoadMissingDeformerFallbackAndDeleteWorkEndToEnd() {
        final RigHarness rig = new RigHarness("model-bookmarks-1");
        final FakeRotation armRoot = rig.addRotation("arm_root", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation armMid = rig.addRotation("arm_mid", "arm_root", 0f, 80f, 0f, 1f, false);
        final FakeRotation legRoot = rig.addRotation("leg_root", null, 0f, 0f, 0f, 1f, false);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        // Select arm chain and save bookmark.
        env.selectionQuery.selected = List.of(armMid.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        env.invokeAction(RotationChainPosePanelView.ACTION_BOOKMARK_SAVE, null);

        assertEquals(1, plugin.currentPreferences().bookmarks().size());
        final String bookmarkName =
                plugin.currentPreferences().bookmarks().get(0).name();

        // Verify panel renders Load and Delete buttons for the bookmark.
        final PanelView panelWithBookmark = plugin.currentPanelView();
        final PanelView.Button loadBtn =
                findButton(panelWithBookmark, RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_LOAD + bookmarkName);
        final PanelView.Button deleteBtn =
                findButton(panelWithBookmark, RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_DELETE + bookmarkName);
        assertTrue(loadBtn != null && loadBtn.enabled(), "Bookmark Load button must be rendered and enabled");
        assertTrue(deleteBtn != null && deleteBtn.enabled(), "Bookmark Delete button must be rendered and enabled");

        // Switch selection to unrelated leg deformer, then load the arm bookmark.
        env.selectionQuery.selected = List.of(legRoot.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        assertEquals(1, plugin.currentChainState().fkNodes().size());

        env.invokeAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_LOAD,
                UiActionEvent.text(
                        RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_LOAD + bookmarkName, bookmarkName));
        assertEquals(
                DiscoveredChainState.Mode.ACTIVE_CHAIN,
                plugin.currentChainState().mode());
        assertEquals(
                List.of(armRoot.id, armMid.id),
                plugin.currentChainState().fkNodes().stream()
                        .map(DiscoveredChainState.ChainNodeSnapshot::deformerId)
                        .toList());

        // Remove saved deformers from model and attempt to load -> friendly warning status.
        rig.nodes.remove(armRoot.id);
        rig.nodes.remove(armMid.id);
        final int statusCountBefore = env.statuses.size();
        env.invokeAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_LOAD,
                UiActionEvent.text(
                        RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_LOAD + bookmarkName, bookmarkName));
        assertTrue(env.statuses.size() > statusCountBefore, "Missing deformers must emit a status warning");
        assertEquals("WARNING", env.statuses.get(env.statuses.size() - 1).severity());

        // Delete the bookmark and verify it is removed from preferences and persisted store.
        env.invokeAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_DELETE,
                UiActionEvent.text(
                        RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_DELETE + bookmarkName, bookmarkName));
        assertTrue(plugin.currentPreferences().bookmarks().isEmpty());
        assertTrue(
                plugin.preferenceStore().load("model-bookmarks-1").bookmarks().isEmpty());
        plugin.disable();
    }

    @Test
    void emptyChainDisablesActionsAndLockedNodesAreDisabledInUiAndRejectedInHandlers() {
        final RigHarness rig = new RigHarness("model-disabled-1");
        final FakeRotation unlockedRoot = rig.addRotation("unlocked_root", null, 15f, 0f, 0f, 1f, false);
        final FakeRotation lockedChild = rig.addRotation("locked_child", "unlocked_root", 20f, 60f, 0f, 1f, true);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        // Empty selection: Preview FK, Apply FK, Reset Chain, and Bookmark Save must be disabled.
        final PanelView emptyView = plugin.currentPanelView();
        assertFalse(findButton(emptyView, "fk.preview").enabled(), "Preview FK must be disabled on empty chain");
        assertFalse(findButton(emptyView, "fk.apply").enabled(), "Apply FK must be disabled on empty chain");
        assertFalse(findButton(emptyView, "fk.reset").enabled(), "Reset Chain must be disabled on empty chain");
        assertFalse(
                findButton(emptyView, "persistence.bookmark.save").enabled(),
                "Save Bookmark must be disabled on empty chain");

        // Select chain containing unlocked_root (editable) and locked_child (locked).
        env.selectionQuery.selected = List.of(lockedChild.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        final PanelView activeView = plugin.currentPanelView();
        assertTrue(findButton(activeView, "fk.preview").enabled());
        assertTrue(findButton(activeView, "fk.apply").enabled());
        assertTrue(findButton(activeView, "fk.reset").enabled());
        assertTrue(findButton(activeView, "persistence.bookmark.save").enabled());

        // Locked node controls must be disabled; unlocked node controls must be enabled.
        final String lockedInputId = RotationChainPosePanelView.SOURCE_PREFIX_FK_ANGLE + lockedChild.id.value();
        final String unlockedInputId = RotationChainPosePanelView.SOURCE_PREFIX_FK_ANGLE + unlockedRoot.id.value();
        assertFalse(findTextInput(activeView, lockedInputId).enabled(), "Locked node angle input must be disabled");
        assertFalse(
                findButton(activeView, RotationChainPosePanelView.SOURCE_PREFIX_FK_MINUS + lockedChild.id.value())
                        .enabled(),
                "Locked node -5 button must be disabled");
        assertFalse(
                findButton(activeView, RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + lockedChild.id.value())
                        .enabled(),
                "Locked node +5 button must be disabled");
        assertTrue(findTextInput(activeView, unlockedInputId).enabled(), "Unlocked node angle input must be enabled");
        assertTrue(findButton(activeView, RotationChainPosePanelView.SOURCE_PREFIX_FK_MINUS + unlockedRoot.id.value())
                .enabled());
        assertTrue(findButton(activeView, RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + unlockedRoot.id.value())
                .enabled());

        // Directly dispatching angle & nudge actions for the locked node must not mutate stagedFkAngles.
        final String beforeLockedAngle =
                findTextInput(activeView, lockedInputId).value();
        env.invokeAction(RotationChainPosePanelView.ACTION_FK_NODE_ANGLE, UiActionEvent.text(lockedInputId, "99.0"));
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                UiActionEvent.text(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + lockedChild.id.value(), "+5"));
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_MINUS,
                UiActionEvent.text(RotationChainPosePanelView.SOURCE_PREFIX_FK_MINUS + lockedChild.id.value(), "-5"));
        assertEquals(
                beforeLockedAngle,
                findTextInput(plugin.currentPanelView(), lockedInputId).value(),
                "Locked node staged angle must remain unchanged when events are dispatched directly");

        // Dispatching angle & nudge actions for the unlocked node still works.
        env.invokeAction(RotationChainPosePanelView.ACTION_FK_NODE_ANGLE, UiActionEvent.text(unlockedInputId, "45.0"));
        assertEquals(
                "45.00",
                findTextInput(plugin.currentPanelView(), unlockedInputId).value());
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                UiActionEvent.text(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + unlockedRoot.id.value(), "+5"));
        assertEquals(
                "50.00",
                findTextInput(plugin.currentPanelView(), unlockedInputId).value());
        plugin.disable();
    }

    @Test
    void rebuildPanelReplacesInPlaceBeforeClosingPreviousRegistration() {
        final RigHarness rig = new RigHarness("model-refresh-1");
        final FakeRotation root = rig.addRotation("root", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation child = rig.addRotation("child", "root", 0f, 60f, 0f, 1f, false);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        env.selectionQuery.selected = List.of(child.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                UiActionEvent.text(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + root.id.value(), "+5"));
        env.invokeAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                UiActionEvent.text(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS + root.id.value(), "+5"));

        // Every rebuild after the initial contribute must contribute the replacement BEFORE closing the old handle.
        final List<String> events = env.panelLifecycleEvents;
        assertTrue(events.size() >= 7, "Expected multiple contribute/close pairs, got: " + events);
        assertEquals("contribute:" + RotationChainIkFkPlugin.PANEL_ID, events.get(0));
        for (int i = 1; i + 1 < events.size(); i += 2) {
            assertEquals(
                    "contribute:" + RotationChainIkFkPlugin.PANEL_ID,
                    events.get(i),
                    "Replacement panel must be contributed before closing previous handle at index " + i + ": "
                            + events);
            assertEquals(
                    "close:" + RotationChainIkFkPlugin.PANEL_ID,
                    events.get(i + 1),
                    "Previous handle must be closed after contributing replacement at index " + (i + 1) + ": "
                            + events);
        }
        plugin.disable();
    }

    @Test
    void coalescesConsecutiveParameterValueEventsIntoSingleScopedRefreshAndGuardsEdgeCases() {
        final RigHarness rig = new RigHarness("model-coalesce-1");
        final FakeRotation root = rig.addRotation("root", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation mid = rig.addRotation("mid", "root", 0f, 80f, 0f, 1f, false);
        rig.addRotation("tip", "mid", 0f, 60f, 0f, 1f, false);
        final var param = rig.addParameter("ParamAngleX", 0f);

        final List<Runnable> queue = new ArrayList<>();
        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin(queue::add);
        plugin.init(env.context);
        plugin.enable();

        // Selection opens a ReadScope during chain discovery.
        rig.openReadScopeCalls.set(0);
        env.selectionQuery.selected = List.of(mid.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        assertEquals(1, rig.openReadScopeCalls.get(), "refreshChainAndViews must open a ReadScope");
        assertEquals(0, rig.activeReadScopes.get(), "ReadScope must be closed after refreshChainAndViews");

        // Fire 5 rapid ParameterValueEvent.After events: must coalesce into a single queued runnable.
        rig.openReadScopeCalls.set(0);
        rig.deformersAllCalls.set(0);
        rig.deformerFindCalls.set(0);
        rig.rotationDeformerFindCalls.set(0);
        rig.rotationFindInsideReadScopeCalls.set(0);
        final int panelsBefore = env.panels.size();
        for (int i = 1; i <= 5; i++) {
            root.form = new RotationDeformerForm(i * 5f, 0f, 0f, 1f, false, false);
            plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, i * 5f));
        }
        assertEquals(1, queue.size(), "Consecutive parameter events must coalesce into a single queued task");
        assertEquals(0, rig.rotationDeformerFindCalls.get(), "Refresh must defer until UI dispatcher runs");
        assertEquals(panelsBefore, env.panels.size());

        // Drain the single coalesced task -> executes once inside openReadScope with 0 deformers().find() calls.
        queue.remove(0).run();
        assertEquals(1, rig.openReadScopeCalls.get(), "Coalesced refresh must open a single ReadScope");
        assertEquals(0, rig.activeReadScopes.get(), "ReadScope must be closed after coalesced refresh");
        assertEquals(0, rig.deformersAllCalls.get());
        assertEquals(0, rig.deformerFindCalls.get(), "IkOverlaySceneBuilder must reuse snapshot worldPivot");
        assertEquals(3, rig.rotationDeformerFindCalls.get());
        assertEquals(
                3,
                rig.rotationFindInsideReadScopeCalls.get(),
                "All rotationDeformers().find() lookups must run inside openReadScope()");
        assertEquals(panelsBefore + 1, env.panels.size());
        assertEquals(25f, plugin.currentChainState().fkNodes().get(0).localAngleDeg(), 0.05f);

        // Edge case 1: drag starts while a parameter refresh is queued -> queued task exits safely.
        root.form = new RotationDeformerForm(40f, 0f, 0f, 1f, false, false);
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 40f));
        assertEquals(1, queue.size());
        final Point2 handlePos =
                plugin.currentOverlayScene().ikHandle().orElseThrow().canvasPosition();
        assertEquals(
                OutcomeKind.DRAG_STARTED,
                plugin.handleCanvasPointerPress(handlePos).kind());
        rig.rotationDeformerFindCalls.set(0);
        queue.remove(0).run();
        assertEquals(0, rig.rotationDeformerFindCalls.get(), "Queued refresh must skip while dragging");
        plugin.handleCanvasDragCancel();

        // Edge case 2: document close resets pending flag -> queued task exits safely.
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 45f));
        assertEquals(1, queue.size());
        env.hasActiveModel = false;
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.CLOSE,
                true,
                Optional.of("model-coalesce-1"),
                Optional.empty()));
        rig.rotationDeformerFindCalls.set(0);
        queue.remove(0).run();
        assertEquals(0, rig.rotationDeformerFindCalls.get(), "Queued refresh must skip after document close");

        // Edge case 3: disable() resets pending flag -> queued task exits safely.
        env.hasActiveModel = true;
        env.selectionQuery.selected = List.of(mid.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        plugin.onParameterValue(new ParameterValueEvent.After(param.proxy, 50f));
        assertEquals(1, queue.size());
        plugin.disable();
        rig.rotationDeformerFindCalls.set(0);
        queue.remove(0).run();
        assertEquals(0, rig.rotationDeformerFindCalls.get(), "Queued refresh must skip after disable()");
    }

    @Test
    void ikOverlaySceneBuilderReusesSnapshotWorldPivotAndFallsBackForExternalEffector() {
        // Native chain: all joints and effector (tip) are in fkNodes -> zero model.deformers().find() calls.
        final RigHarness nativeRig = new RigHarness("model-pivot-native");
        nativeRig.addRotation("root", null, 15f, 10f, 20f, 1f, false);
        final FakeRotation mid = nativeRig.addRotation("mid", "root", 25f, 80f, 0f, 1f, false);
        nativeRig.addRotation("tip", "mid", 0f, 60f, 0f, 1f, false);

        final DiscoveredChainState nativeState = RotationChainDiscovery.discover(
                nativeRig.model, nativeRig.poseService, List.of(mid.id), WriteTargetKind.CURRENT_POSE);
        nativeRig.deformerFindCalls.set(0);
        final IkOverlayScene nativeScene = IkOverlaySceneBuilder.build(nativeRig.model, nativeState);
        assertEquals(0, nativeRig.deformerFindCalls.get(), "In-chain joints and effector must reuse worldPivot()");
        assertEquals(2, nativeScene.joints().size());
        assertEquals(
                nativeState.fkNodes().get(0).worldPivot(),
                nativeScene.joints().get(0).canvasPosition());
        assertEquals(
                nativeState.fkNodes().get(1).worldPivot(),
                nativeScene.joints().get(1).canvasPosition());
        assertEquals(
                nativeState.fkNodes().get(2).worldPivot(),
                nativeScene.ikHandle().orElseThrow().canvasPosition());

        // External warp effector not in fkNodes -> joints still reuse worldPivot(), effector falls back once.
        final RigHarness externalRig = new RigHarness("model-pivot-warp");
        externalRig.addRotation("upper", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation lower = externalRig.addRotation("lower", "upper", 0f, 100f, 0f, 1f, false);
        externalRig.addWarp("hand_warp", "lower", false, p -> new Point2(p.x() + 55f, p.y() + 15f));

        final DiscoveredChainState externalState = RotationChainDiscovery.discover(
                externalRig.model, externalRig.poseService, List.of(lower.id), WriteTargetKind.CURRENT_POSE);
        externalRig.deformerFindCalls.set(0);
        final IkOverlayScene externalScene = IkOverlaySceneBuilder.build(externalRig.model, externalState);
        assertEquals(
                1,
                externalRig.deformerFindCalls.get(),
                "Only external effector absent from fkNodes should fall back to deformers().find()");
        assertEquals(
                new Point2(155f, 15f), externalScene.ikHandle().orElseThrow().canvasPosition());
    }

    @Test
    void pointerMoveHotPathSkipsParameterScanWhenIdleCachesDuringDragAndCoalescesPanelRebuilds() {
        final RigHarness rig = new RigHarness("model-drag-hotpath");
        final FakeRotation upper = rig.addRotation("upper", null, 10f, 0f, 0f, 1f, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false);
        rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false);
        rig.addParameter("ParamAngleX", 0f);
        rig.addParameter("ParamAngleY", 5f);
        upper.configureOrdinaryKeyform("ParamAngleX", 0f, "form-upper", false);
        lower.configureOrdinaryKeyform("ParamAngleX", 0f, "form-lower", false);

        final List<Runnable> queue = new ArrayList<>();
        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin(queue::add);
        plugin.init(env.context);
        plugin.enable();

        env.selectionQuery.selected = List.of(lower.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        // 1. Idle (non-dragging) pointer move must return IGNORED with zero parameter scans.
        rig.parametersAllCalls.set(0);
        assertEquals(
                OutcomeKind.IGNORED,
                plugin.handleCanvasPointerMove(new Point2(10f, 20f)).kind());
        assertEquals(0, rig.parametersAllCalls.get(), "Non-dragging pointer move must not scan parameters");

        // 2. Dragging in CURRENT_POSE mode must perform zero parameter scans across press, moves, and release.
        final Point2 handlePos =
                plugin.currentOverlayScene().ikHandle().orElseThrow().canvasPosition();
        assertEquals(
                OutcomeKind.DRAG_STARTED,
                plugin.handleCanvasPointerPress(handlePos).kind());
        assertEquals(0, rig.parametersAllCalls.get(), "CURRENT_POSE drag must not scan parameters");
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(130f, 70f)).kind());
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(120f, 60f)).kind());
        assertEquals(0, rig.parametersAllCalls.get(), "CURRENT_POSE drag moves must not scan parameters");
        // Drag preview panel rebuilds must be coalesced into 1 queued task while overlay scene updates immediately.
        assertEquals(1, queue.size(), "Multiple drag preview moves must coalesce rebuildPanel() into 1 task");
        assertEquals(
                Optional.of(new Point2(120f, 60f)),
                plugin.currentOverlayScene().activeDragTargetCanvas(),
                "Overlay scene must update immediately during drag");
        final int panelUpdatesBeforeFlush = env.panelUpdateCount.get();
        queue.remove(0).run();
        assertEquals(panelUpdatesBeforeFlush + 1, env.panelUpdateCount.get());
        plugin.handleCanvasDragCancel();

        // 3. Dragging in ORDINARY_KEYFORM mode scans parameters once on DRAG_STARTED and reuses across moves.
        env.invokeAction(
                RotationChainPosePanelView.ACTION_WRITE_TARGET,
                UiActionEvent.selection("write.target", WriteTargetKind.ORDINARY_KEYFORM.name()));
        rig.parametersAllCalls.set(0);
        final Point2 handlePos2 =
                plugin.currentOverlayScene().ikHandle().orElseThrow().canvasPosition();
        assertEquals(
                OutcomeKind.DRAG_STARTED,
                plugin.handleCanvasPointerPress(handlePos2).kind());
        assertEquals(1, rig.parametersAllCalls.get(), "ORDINARY_KEYFORM drag must capture parameters once on start");
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(135f, 65f)).kind());
        assertEquals(
                OutcomeKind.PREVIEWED,
                plugin.handleCanvasPointerMove(new Point2(125f, 55f)).kind());
        assertEquals(1, rig.parametersAllCalls.get(), "ORDINARY_KEYFORM drag moves must reuse cached coordinates");
        assertEquals(1, queue.size(), "Drag preview panel rebuilds must coalesce in ORDINARY_KEYFORM mode too");
        queue.clear();
        plugin.handleCanvasDragCancel();
        plugin.disable();
    }

    private static List<String> collectAllStrings(final PanelView view) {
        final List<String> out = new ArrayList<>();
        walk(view, node -> {
            if (node instanceof PanelView.Text text) {
                out.add(text.value());
            } else if (node instanceof PanelView.Button button) {
                out.add(button.label());
            } else if (node instanceof PanelView.TextInput input) {
                out.add(input.label());
                out.add(input.value());
            } else if (node instanceof PanelView.Select select) {
                out.add(select.label());
                for (final PanelView.Option opt : select.options()) {
                    out.add(opt.label());
                }
            } else if (node instanceof PanelView.Toggle toggle) {
                out.add(toggle.label());
            } else if (node instanceof PanelView.CollapsibleSection section) {
                out.add(section.title());
            }
        });
        return out;
    }

    private static PanelView.Button findButton(final PanelView root, final String id) {
        final List<PanelView.Button> found = new ArrayList<>();
        walk(root, node -> {
            if (node instanceof PanelView.Button button && button.id().equals(id)) {
                found.add(button);
            }
        });
        return found.isEmpty() ? null : found.get(0);
    }

    private static PanelView.TextInput findTextInput(final PanelView root, final String id) {
        final List<PanelView.TextInput> found = new ArrayList<>();
        walk(root, node -> {
            if (node instanceof PanelView.TextInput input && input.id().equals(id)) {
                found.add(input);
            }
        });
        return found.isEmpty() ? null : found.get(0);
    }

    private static void walk(final PanelView node, final java.util.function.Consumer<PanelView> visitor) {
        if (node == null) {
            return;
        }
        visitor.accept(node);
        if (node instanceof PanelView.Column col) {
            col.children().forEach(c -> walk(c, visitor));
        } else if (node instanceof PanelView.Row row) {
            row.children().forEach(c -> walk(c, visitor));
        } else if (node instanceof PanelView.CollapsibleSection section) {
            section.children().forEach(c -> walk(c, visitor));
        } else if (node instanceof PanelView.Scroll scroll) {
            walk(scroll.child(), visitor);
        } else if (node instanceof PanelView.Centered centered) {
            walk(centered.child(), visitor);
        } else if (node instanceof PanelView.Padded padded) {
            walk(padded.child(), visitor);
        } else if (node instanceof PanelView.SpaceBetween between) {
            walk(between.left(), visitor);
            walk(between.right(), visitor);
        } else if (node instanceof PanelView.LeftRow leftRow) {
            walk(leftRow.left(), visitor);
            walk(leftRow.right(), visitor);
        }
    }
}
