package dev.turboism.plugin.scenepalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.table.SceneTableService;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link LoopPhaseOffsetDialog} localization, anti-reentrancy, keyframe count refresh,
 * multi-selection cascade ordering, filtering, Escape key close, cross-scene rebinding, and
 * {@link ScenePaletteEnhancerPlugin} lifecycle disposal.
 */
final class LoopPhaseOffsetDialogTest {

    private static final List<String> ALL_LOCALES = List.of("en", "zh_Hans", "zh_Hant", "ja", "ko");

    @Test
    void dialogPreviewsCascadeAppliesDisablesApplyAndRefreshesKeyframeCounts() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display (xvfb-run)");

        final String envLocale = System.getenv("TURBOISM_CAPTURE_DIALOG_LOCALE");
        final String captureLocale = System.getProperty(
                "turboism.captureDialogLocale", envLocale != null && !envLocale.isBlank() ? envLocale : "en");
        final Properties bundle = loadBundle(captureLocale);

        final AtomicInteger planCalls = new AtomicInteger();
        final AtomicInteger applyCalls = new AtomicInteger();
        final AtomicInteger keyCount = new AtomicInteger(3);
        final AnimationScene scene = fakeScene("scene-1", "IdleLoop_60f", planCalls, applyCalls, keyCount, List.of());

        final AtomicReference<LoopPhaseOffsetDialog> dialogRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final LoopPhaseOffsetDialog dialog =
                    new LoopPhaseOffsetDialog(null, scene, key -> bundle.getProperty(key, key), () -> {});
            dialog.setParameters(
                    0, 60, 8, 4, AnimationLoopUnclosedPolicy.FAIL, AnimationCurveTools.LoopAnchor.MATCH_START);
            assertFalse(dialog.isApplyEnabled());
            assertTrue(dialog.visibleAttributeLabels().get(0).contains("3"));

            final AnimationCyclicPhaseOffsetPlan plan = dialog.previewNow();
            assertNotNull(plan);
            assertTrue(plan.isValid());
            assertTrue(dialog.isApplyEnabled());
            assertEquals(1, planCalls.get());
            assertEquals(0, applyCalls.get());
            assertTrue(dialog.previewText().contains("ModelTrack1 / ParamHairFront"));
            assertTrue(dialog.previewText().contains("ModelTrack1 / ParamHairSide"));
            assertTrue(dialog.previewText().contains("ModelTrack1 / ParamSkirt"));
            assertTrue(dialog.previewText().contains("+8"));
            assertTrue(dialog.previewText().contains("+12"));
            assertTrue(dialog.previewText().contains("+16"));
            assertNoRawEngineeringTerms(dialog.previewText());

            // Optional screenshot capture when requested via system property or env var
            final String capturePath = System.getProperty(
                    "turboism.captureDialogScreenshot", System.getenv("TURBOISM_CAPTURE_DIALOG_SCREENSHOT"));
            if (capturePath != null && !capturePath.isBlank()) {
                dialog.setVisible(true);
                dialog.validate();
                final int w = dialog.getContentPane().getWidth();
                final int h = dialog.getContentPane().getHeight();
                if (w > 0 && h > 0) {
                    final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                    final Graphics2D g2 = img.createGraphics();
                    try {
                        dialog.getContentPane().paint(g2);
                    } finally {
                        g2.dispose();
                    }
                    try {
                        ImageIO.write(img, "png", new File(capturePath));
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                }
            }

            final AnimationCyclicPhaseOffsetResult result = dialog.applyNow();
            assertNotNull(result);
            assertEquals(1, applyCalls.get());
            // Apply must immediately disable applyButton to prevent accidental double-apply
            assertFalse(dialog.isApplyEnabled(), "applyButton must be disabled immediately after applyNow()");
            // Keyframe counts in attribute list must reflect the updated scene (3 -> 5)
            assertTrue(
                    dialog.visibleAttributeLabels().get(0).contains("5"),
                    "Keyframe count in attribute list should refresh to 5 after apply");
            assertTrue(dialog.previewText().contains("ModelTrack1 / ParamHairFront"));
            assertNoRawEngineeringTerms(dialog.previewText());

            dialog.dispose();
            dialogRef.set(dialog);
        });
        assertNotNull(dialogRef.get());
        assertFalse(dialogRef.get().isDisplayable());
    }

    @Test
    void localizationCoversAllFiveLocalesWithoutRawEnumNamesOrHardcodedEnglish() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");

        final List<AnimationTimelineEditIssue> sampleIssues = List.of(new AnimationTimelineEditIssue(
                AnimationTimelineEditIssue.EditIssueCode.LOOP_NOT_CLOSED,
                Optional.of("track-1"),
                Optional.of("attr-hair-front"),
                OptionalInt.of(0),
                OptionalInt.of(60),
                "start and end values differ"));

        for (final String locale : ALL_LOCALES) {
            final Properties bundle = loadBundle(locale);
            final AtomicInteger planCalls = new AtomicInteger();
            final AtomicInteger applyCalls = new AtomicInteger();
            final AtomicInteger keyCount = new AtomicInteger(3);
            final AnimationScene scene =
                    fakeScene("scene-1", "IdleLoop_60f", planCalls, applyCalls, keyCount, sampleIssues);

            SwingUtilities.invokeAndWait(() -> {
                final LoopPhaseOffsetDialog dialog =
                        new LoopPhaseOffsetDialog(null, scene, key -> bundle.getProperty(key, key), () -> {});

                // Verify unclosedPolicyCombo renderer labels and tooltips
                final JComboBox<AnimationLoopUnclosedPolicy> policyCombo = dialog.unclosedPolicyComboForTest();
                final ListCellRenderer<? super AnimationLoopUnclosedPolicy> policyRenderer = policyCombo.getRenderer();
                final JList<AnimationLoopUnclosedPolicy> policyList = new JList<>();
                for (int i = 0; i < policyCombo.getItemCount(); i++) {
                    final AnimationLoopUnclosedPolicy item = policyCombo.getItemAt(i);
                    final Component comp =
                            policyRenderer.getListCellRendererComponent(policyList, item, i, false, false);
                    final JLabel label = (JLabel) comp;
                    assertNotNull(label.getText());
                    assertFalse(label.getText().isBlank());
                    assertNotNull(label.getToolTipText());
                    assertFalse(label.getToolTipText().isBlank());
                    assertNoRawEngineeringTerms(label.getText());
                }

                // Verify autoCloseAnchorCombo renderer labels and tooltips
                final JComboBox<AnimationCurveTools.LoopAnchor> anchorCombo = dialog.autoCloseAnchorComboForTest();
                final ListCellRenderer<? super AnimationCurveTools.LoopAnchor> anchorRenderer =
                        anchorCombo.getRenderer();
                final JList<AnimationCurveTools.LoopAnchor> anchorList = new JList<>();
                for (int i = 0; i < anchorCombo.getItemCount(); i++) {
                    final AnimationCurveTools.LoopAnchor item = anchorCombo.getItemAt(i);
                    final Component comp =
                            anchorRenderer.getListCellRendererComponent(anchorList, item, i, false, false);
                    final JLabel label = (JLabel) comp;
                    assertNotNull(label.getText());
                    assertFalse(label.getText().isBlank());
                    assertNotNull(label.getToolTipText());
                    assertFalse(label.getToolTipText().isBlank());
                    assertNoRawEngineeringTerms(label.getText());
                }

                // Verify attribute list items have no raw locked/guid text
                for (final String attrLabel : dialog.visibleAttributeLabels()) {
                    assertNoRawEngineeringTerms(attrLabel);
                }

                // Verify preview with issues has no raw enum codes, guids, or hardcoded English
                dialog.previewNow();
                final String preview = dialog.previewText();
                assertTrue(preview.contains("ModelTrack1 / ParamHairFront"), "Missing readable attr name in " + locale);
                assertNoRawEngineeringTerms(preview);
                assertFalse(preview.contains("LOOP_NOT_CLOSED"), "Raw EditIssueCode leaked in " + locale);

                dialog.dispose();
            });
        }
    }

    @Test
    void multiSelectionMovePreservesSelectionAndRelativeOrder() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");

        final Properties bundle = loadBundle("en");
        final AnimationScene scene = fakeScene(
                "scene-1", "IdleLoop_60f", new AtomicInteger(), new AtomicInteger(), new AtomicInteger(3), List.of());

        SwingUtilities.invokeAndWait(() -> {
            final LoopPhaseOffsetDialog dialog =
                    new LoopPhaseOffsetDialog(null, scene, key -> bundle.getProperty(key, key), () -> {});

            // Default selects all 3 attributes; moving up/down at boundary preserves full selection
            assertEquals(List.of("attr-hair-front", "attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());
            dialog.moveSelection(-1);
            assertEquals(List.of("attr-hair-front", "attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());
            dialog.moveSelection(1);
            assertEquals(List.of("attr-hair-front", "attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());

            // Select last two items [1, 2] and move up -> becomes [0, 1] with order [hair-side, skirt, hair-front]
            dialog.setSelectedIndicesForTest(1, 2);
            assertEquals(List.of("attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());
            dialog.moveSelection(-1);
            assertEquals(List.of("attr-hair-side", "attr-skirt", "attr-hair-front"), dialog.visibleAttributeGuids());
            assertEquals(List.of("attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());

            // Move down -> back to [hair-front, hair-side, skirt] with [hair-side, skirt] still selected
            dialog.moveSelection(1);
            assertEquals(List.of("attr-hair-front", "attr-hair-side", "attr-skirt"), dialog.visibleAttributeGuids());
            assertEquals(List.of("attr-hair-side", "attr-skirt"), dialog.selectedAttributeGuids());

            dialog.dispose();
        });
    }

    @Test
    void filterNarrowsVisibleListAndRestoresCascadeOrderAndEscapeDisposesDialog() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires a display");

        final Properties bundle = loadBundle("en");
        final AnimationScene scene = fakeScene(
                "scene-1", "IdleLoop_60f", new AtomicInteger(), new AtomicInteger(), new AtomicInteger(3), List.of());

        final AtomicReference<LoopPhaseOffsetDialog> dialogRef = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final LoopPhaseOffsetDialog dialog =
                    new LoopPhaseOffsetDialog(null, scene, key -> bundle.getProperty(key, key), () -> {});

            // Reorder first: move skirt up so order is [hair-front, skirt, hair-side]
            dialog.setSelectedIndicesForTest(2);
            dialog.moveSelection(-1);
            assertEquals(List.of("attr-hair-front", "attr-skirt", "attr-hair-side"), dialog.visibleAttributeGuids());

            // Filter by "ParamHair" -> only hair-front and hair-side visible
            dialog.setFilterText("ParamHair");
            assertEquals(List.of("attr-hair-front", "attr-hair-side"), dialog.visibleAttributeGuids());

            // Clear filter -> restores full list in exact reordered cascade order
            dialog.setFilterText("");
            assertEquals(List.of("attr-hair-front", "attr-skirt", "attr-hair-side"), dialog.visibleAttributeGuids());

            // Trigger VK_ESCAPE binding on rootPane -> dialog must dispose
            dialog.setVisible(true);
            assertTrue(dialog.isDisplayable());
            final Object actionKey = dialog.getRootPane()
                    .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
            assertNotNull(actionKey, "VK_ESCAPE must be bound on rootPane");
            final Action escapeAction = dialog.getRootPane().getActionMap().get(actionKey);
            assertNotNull(escapeAction, "Escape action must exist in rootPane ActionMap");
            escapeAction.actionPerformed(new ActionEvent(dialog.getRootPane(), ActionEvent.ACTION_PERFORMED, "escape"));
            assertFalse(dialog.isDisplayable(), "VK_ESCAPE must dispose dialog");
            dialogRef.set(dialog);
        });
        assertFalse(dialogRef.get().isDisplayable());
    }

    @Test
    void pluginRebindsOpenDialogWhenActiveSceneChangesAndDisposesViaUiTeardown() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires a display");

        final AnimationScene sceneA = fakeScene(
                "scene-A", "IdleLoop_60f", new AtomicInteger(), new AtomicInteger(), new AtomicInteger(3), List.of());
        final AnimationScene sceneB = fakeScene(
                "scene-B", "WalkCycle_48f", new AtomicInteger(), new AtomicInteger(), new AtomicInteger(4), List.of());
        final AtomicReference<AnimationScene> currentScene = new AtomicReference<>(sceneA);

        final AtomicReference<ActionRegistry.Action> registeredAction = new AtomicReference<>();
        final AtomicInteger actionClosed = new AtomicInteger();
        final AtomicInteger menuClosed = new AtomicInteger();
        final AtomicInteger teardownCalls = new AtomicInteger();

        final ActionRegistry actions = (id, action) -> {
            registeredAction.set(action);
            return actionClosed::incrementAndGet;
        };
        final MenuRegistry menus = contribution -> menuClosed::incrementAndGet;
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                try {
                    if (SwingUtilities.isEventDispatchThread()) {
                        work.run();
                    } else {
                        SwingUtilities.invokeAndWait(work);
                    }
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                return runOnUiThread(work);
            }

            @Override
            public boolean runUiTeardown(final Runnable work, final Duration timeout) {
                teardownCalls.incrementAndGet();
                runOnUiThread(work);
                return true;
            }
        };
        final SceneTableService tableService = new SceneTableService() {
            @Override
            public void setHeader(final String tableId, final String columnId, final String label) {}

            @Override
            public void setItemPosition(final String tableId, final String itemId, final int position) {}

            @Override
            public void setItemOrder(final String tableId, final List<String> itemIds) {}
        };
        final CubismFacade cubism = fakeCubism(currentScene);
        final var services = PluginServices.builder()
                .install(SceneTableService.class, tableService)
                .install(ActionRegistry.class, actions)
                .install(MenuRegistry.class, menus)
                .install(UiScheduler.class, scheduler)
                .install(CubismFacade.class, cubism)
                .build();
        final PluginContext context = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" -> services;
                    case "toString" -> "LifecycleTestContext";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final ScenePaletteEnhancerPlugin plugin = new ScenePaletteEnhancerPlugin();
        plugin.init(context);
        plugin.enable();
        assertNotNull(registeredAction.get(), "Action must be registered on enable");

        // Open dialog on scene A, run preview so Apply is enabled
        registeredAction.get().handler().accept(null);
        final LoopPhaseOffsetDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog, "Dialog should be open");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("scene-A", dialog.boundSceneGuid());
            dialog.previewNow();
            assertTrue(dialog.isApplyEnabled());
        });

        // Switch active scene to scene B and re-trigger action -> dialog rebinds & resets Apply
        currentScene.set(sceneB);
        registeredAction.get().handler().accept(null);
        assertSame(dialog, plugin.activeDialogForTest(), "Existing dialog should be reused and rebound");
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("scene-B", dialog.boundSceneGuid());
            assertFalse(dialog.isApplyEnabled(), "Apply must reset to disabled after scene rebind");
        });

        // Disable plugin -> verifies runUiTeardown disposal
        plugin.disable();
        assertEquals(1, actionClosed.get());
        assertEquals(1, menuClosed.get());
        assertEquals(1, teardownCalls.get());
        assertFalse(dialog.isDisplayable());
        plugin.shutdown();
    }

    private static void assertNoRawEngineeringTerms(final String text) {
        assertFalse(text.contains("FAIL"), "Raw enum FAIL leaked: " + text);
        assertFalse(text.contains("AUTO_CLOSE"), "Raw enum AUTO_CLOSE leaked: " + text);
        assertFalse(text.contains("MATCH_START"), "Raw enum MATCH_START leaked: " + text);
        assertFalse(text.contains("MATCH_END"), "Raw enum MATCH_END leaked: " + text);
        assertFalse(text.contains("AVERAGE"), "Raw enum AVERAGE leaked: " + text);
        assertFalse(text.contains("attr-hair-front"), "Raw attributeGuid leaked: " + text);
        assertFalse(text.contains("attr-hair-side"), "Raw attributeGuid leaked: " + text);
        assertFalse(text.contains("attr-skirt"), "Raw attributeGuid leaked: " + text);
        assertFalse(text.contains("Dry Run"), "Hardcoded 'Dry Run' leaked: " + text);
        assertFalse(text.contains("C0=OK"), "Hardcoded 'C0=OK' leaked: " + text);
        assertFalse(text.contains("Operation failed:"), "Hardcoded 'Operation failed:' leaked: " + text);
        assertFalse(text.contains("locked"), "Hardcoded 'locked' leaked: " + text);
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "/META-INF/turboism/i18n/messages_" + locale + ".properties";
        final Properties bundle = new Properties();
        try (InputStream in = LoopPhaseOffsetDialog.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " must be on classpath");
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                bundle.load(reader);
            }
        }
        return bundle;
    }

    private static AnimationScene fakeScene(
            final String guid,
            final String name,
            final AtomicInteger planCalls,
            final AtomicInteger applyCalls,
            final AtomicInteger keyframeCount,
            final List<AnimationTimelineEditIssue> planIssues) {
        final AnimationAttribute hairFront = fakeAttr("attr-hair-front", "ParamHairFront", true, keyframeCount);
        final AnimationAttribute hairSide = fakeAttr("attr-hair-side", "ParamHairSide", true, keyframeCount);
        final AnimationAttribute skirt = fakeAttr("attr-skirt", "ParamSkirt", false, keyframeCount);
        final AnimationTrack track = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> "track-1";
                    case "name" -> "ModelTrack1";
                    case "attributes" -> List.of(hairFront, hairSide, skirt);
                    case "children" -> List.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final AnimationCurveTools.LoopSeamContinuity c1 = new AnimationCurveTools.LoopSeamContinuity(
                0.0, 0.0, 0.0, OptionalDouble.of(0.5), OptionalDouble.of(0.5), OptionalDouble.of(0.0), true, true);
        return (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "startFrame" -> 0;
                    case "durationFrames" -> 60;
                    case "framesPerSecond" -> 30.0;
                    case "workspaceStartFrame" -> 0;
                    case "workspaceEndFrame" -> 60;
                    case "tracks" -> List.of(track);
                    case "planCyclicPhaseOffset" -> {
                        planCalls.incrementAndGet();
                        final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                        final List<AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan> plans = new ArrayList<>();
                        for (int i = 0; i < req.attributeGuids().size(); i++) {
                            plans.add(new AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan(
                                    "track-1",
                                    req.attributeGuids().get(i),
                                    AnimationAttributeKind.FLOAT,
                                    req.basePhaseOffsetFrames() + i * req.cascadeStepFrames(),
                                    3,
                                    2,
                                    List.of(),
                                    List.of(),
                                    Optional.of(c1),
                                    Optional.of(c1)));
                        }
                        yield new AnimationCyclicPhaseOffsetPlan(
                                req.loopStartFrame(),
                                req.loopEndFrame(),
                                req.basePhaseOffsetFrames(),
                                req.cascadeStepFrames(),
                                plans,
                                planIssues);
                    }
                    case "applyCyclicPhaseOffset" -> {
                        applyCalls.incrementAndGet();
                        keyframeCount.addAndGet(2);
                        final AnimationCyclicPhaseOffsetRequest req = (AnimationCyclicPhaseOffsetRequest) args[0];
                        final List<AnimationCyclicPhaseOffsetResult.AttributeSummary> summaries = new ArrayList<>();
                        for (int i = 0; i < req.attributeGuids().size(); i++) {
                            summaries.add(new AnimationCyclicPhaseOffsetResult.AttributeSummary(
                                    "track-1",
                                    req.attributeGuids().get(i),
                                    req.basePhaseOffsetFrames() + i * req.cascadeStepFrames(),
                                    3,
                                    2,
                                    Optional.of(c1),
                                    Optional.of(c1)));
                        }
                        yield new AnimationCyclicPhaseOffsetResult(
                                req.loopStartFrame(),
                                req.loopEndFrame(),
                                req.basePhaseOffsetFrames(),
                                req.cascadeStepFrames(),
                                summaries.size(),
                                summaries.size() * 3,
                                summaries.size() * 2,
                                summaries);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static AnimationAttribute fakeAttr(
            final String guid, final String name, final boolean editable, final AtomicInteger keyframeCount) {
        return (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "editable" -> editable;
                    case "keyframes" -> {
                        final int count = keyframeCount.get();
                        final List<AnimationKeyframe> keys = new ArrayList<>(count);
                        for (int i = 0; i < count; i++) {
                            keys.add(AnimationKeyframe.scalar(
                                    i * 10, 0.0, AnimationCurveType.BEZIER, Optional.empty(), Optional.empty()));
                        }
                        yield keys;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismFacade fakeCubism(final AtomicReference<AnimationScene> currentScene) {
        final AnimationDocument doc = (AnimationDocument) Proxy.newProxyInstance(
                AnimationDocument.class.getClassLoader(),
                new Class<?>[] {AnimationDocument.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "currentSceneName" -> Optional.of(currentScene.get().name());
                    case "scenes" -> List.of(currentScene.get());
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "animationDocuments" -> List.of(doc);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final CubismModelAccess access = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "active" -> model;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> access;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
