package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.PluginTestEnvironment;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPosePanelView;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import java.io.IOException;
import java.io.InputStreamReader;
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
