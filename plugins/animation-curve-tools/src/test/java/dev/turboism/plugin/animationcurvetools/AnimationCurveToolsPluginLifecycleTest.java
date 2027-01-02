package dev.turboism.plugin.animationcurvetools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.animationcurvetools.domain.CurveBatchPlanner;
import dev.turboism.plugin.animationcurvetools.domain.FavoriteEasingPresetStore;
import dev.turboism.plugin.animationcurvetools.ui.AnimationCurveWorkbenchDialog;
import dev.turboism.plugin.animationcurvetools.ui.EasingRefinementPanel;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyTarget;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCreateRequest;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkPosition;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationEyeBlinkEffect;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchOperation;
import dev.turboism.sdk.cubism.model.AnimationKeyframeBatchResult;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link AnimationCurveToolsPlugin} Swing window lifecycle under Xvfb, stale generation
 * rejection, event-driven scene synchronization, all 3 workbench tabs (easing/tidy/step, curve
 * paste, multi-track retime), localization coverage, and strict zero-polling static checks.
 */
@SwingUiTest
final class AnimationCurveToolsPluginLifecycleTest {

    private static final List<String> ALL_LOCALES = List.of("en", "zh_Hans", "zh_Hant", "ja", "ko");

    @Test
    void allProductionSourcesContainZeroTimersOrPollingLoops() throws IOException {
        final Path srcRoot = Path.of("src/main/java");
        assertTrue(Files.isDirectory(srcRoot), "src/main/java must exist");
        final List<String> forbidden =
                List.of("javax.swing.Timer", "java.util.Timer", "ScheduledExecutorService", "Thread.sleep");
        try (Stream<Path> walk = Files.walk(srcRoot)) {
            final List<Path> javaFiles =
                    walk.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (final Path file : javaFiles) {
                final String content = Files.readString(file, StandardCharsets.UTF_8);
                for (final String token : forbidden) {
                    assertFalse(
                            content.contains(token), "Forbidden polling/timer token '" + token + "' found in " + file);
                }
            }
        }
    }

    @Test
    void localizationCoversAllFiveLocalesAndBaselineKeys() throws IOException {
        final List<String> baselineKeys;
        try (InputStream in =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/baseline-keys.txt")) {
            assertNotNull(in, "baseline-keys.txt must be present");
            baselineKeys = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .lines()
                    .filter(line -> !line.isBlank())
                    .toList();
        }
        assertFalse(baselineKeys.isEmpty());

        for (final String locale : ALL_LOCALES) {
            final Properties props = loadBundle(locale);
            for (final String key : baselineKeys) {
                final String value = props.getProperty(key);
                assertNotNull(value, "Missing key '" + key + "' in locale " + locale);
                assertFalse(value.isBlank(), "Blank key '" + key + "' in locale " + locale);
            }
        }
    }

    @Test
    void workbenchExercisesAllThreeTabsAndValidationBlocking() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AtomicInteger batchCalls = new AtomicInteger();
        final AtomicInteger pasteCalls = new AtomicInteger();
        final AtomicInteger retimeCalls = new AtomicInteger();
        final AtomicBoolean failNextPlan = new AtomicBoolean(false);
        final AtomicBoolean unsupportedWrites = new AtomicBoolean(false);

        final AnimationScene scene = fakeScene(
                "scene-1", "IdleLoop_60f", batchCalls, pasteCalls, retimeCalls, failNextPlan, unsupportedWrites);

        final String captureDir =
                System.getProperty("turboism.captureWorkbenchDir", System.getenv("TURBOISM_CAPTURE_WORKBENCH_DIR"));

        final AnimationParameterBookmarkService bookmarkService = fakeBookmarkService();

        SwingUtilities.invokeAndWait(() -> {
            final FavoriteEasingPresetStore store = new FavoriteEasingPresetStore(null, null);
            store.toggle(AnimationEasingPreset.CUBIC_IN_OUT);
            store.toggle(AnimationEasingPreset.QUAD_OUT);

            final AnimationCurveWorkbenchDialog dialog = new AnimationCurveWorkbenchDialog(
                    null,
                    scene,
                    key -> bundle.getProperty(key, key),
                    store,
                    () -> Optional.of(scene),
                    () -> Optional.of(bookmarkService),
                    () -> {});
            dialog.setVisible(true);
            dialog.validate();

            // --- Tab 1: Easing Preset, Tidy Handles, Frame Step ---
            final EasingRefinementPanel easing = dialog.easingPanel();
            easing.selectPreset(AnimationEasingPreset.CUBIC_IN_OUT);
            easing.setParameters(0, 60, 2);
            final CurveBatchPlanner.BatchPlan presetPlan = easing.previewNow();
            assertTrue(presetPlan.canCommit());
            assertTrue(easing.isApplyEnabled());

            captureIfRequested(dialog, captureDir, "workbench-easing.png");

            final AnimationKeyframeBatchResult batchResult = easing.applyNow();
            assertNotNull(batchResult);
            assertEquals(1, batchCalls.get());
            assertFalse(easing.isApplyEnabled());

            // Tidy Handles
            easing.selectMode(EasingRefinementPanel.OperationMode.TIDY_HANDLES);
            final CurveBatchPlanner.BatchPlan tidyPlan = easing.previewNow();
            assertTrue(tidyPlan.canCommit());
            assertEquals(2, tidyPlan.outOfRangeHandleCount());
            assertNotNull(easing.applyNow());
            assertEquals(2, batchCalls.get());

            // Frame Step (on 3s)
            easing.selectMode(EasingRefinementPanel.OperationMode.APPLY_FRAME_STEP);
            easing.setParameters(0, 60, 3);
            final CurveBatchPlanner.BatchPlan stepPlan = easing.previewNow();
            assertTrue(stepPlan.canCommit());
            assertEquals(20, stepPlan.estimatedMaterializedKeyframes());
            assertNotNull(easing.applyNow());
            assertEquals(3, batchCalls.get());

            // --- Tab 2: Cross-Track Curve Paste ---
            dialog.selectTab(AnimationCurveWorkbenchDialog.TAB_CURVE_PASTE);
            dialog.validate();
            assertNotNull(dialog.pastePanel().captureClipNow());
            dialog.pastePanel().setPasteOptions(10, true, AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE);

            // Conflict blocks Apply
            failNextPlan.set(true);
            final AnimationBezierKeyPastePlan blockedPaste = dialog.pastePanel().previewNow();
            assertNotNull(blockedPaste);
            assertFalse(blockedPaste.isValid());
            assertFalse(dialog.pastePanel().isApplyEnabled());

            // Valid plan enables Apply
            failNextPlan.set(false);
            final AnimationBezierKeyPastePlan validPaste = dialog.pastePanel().previewNow();
            assertNotNull(validPaste);
            assertTrue(validPaste.isValid());
            assertTrue(dialog.pastePanel().isApplyEnabled());

            captureIfRequested(dialog, captureDir, "workbench-paste.png");

            final AnimationBezierKeyPasteResult pasteResult =
                    dialog.pastePanel().applyNow();
            assertNotNull(pasteResult);
            assertEquals(1, pasteCalls.get());
            assertFalse(dialog.pastePanel().isApplyEnabled());

            // --- Tab 3: Multi-Track Selection Retime ---
            dialog.selectTab(AnimationCurveWorkbenchDialog.TAB_SELECTION_RETIME);
            dialog.validate();
            dialog.retimePanel()
                    .setParameters(0, 60, AnimationRetimeAnchor.EARLIEST, 1.25, AnimationEasingPreset.QUAD_OUT);

            failNextPlan.set(true);
            final AnimationSelectionRetimePlan blockedRetime =
                    dialog.retimePanel().previewNow();
            assertNotNull(blockedRetime);
            assertFalse(blockedRetime.isValid());
            assertFalse(dialog.retimePanel().isApplyEnabled());

            failNextPlan.set(false);
            final AnimationSelectionRetimePlan validRetime =
                    dialog.retimePanel().previewNow();
            assertNotNull(validRetime);
            assertTrue(validRetime.isValid());
            assertTrue(dialog.retimePanel().isApplyEnabled());

            captureIfRequested(dialog, captureDir, "workbench-retime.png");

            final AnimationSelectionRetimeResult retimeResult =
                    dialog.retimePanel().applyNow();
            assertNotNull(retimeResult);
            assertEquals(1, retimeCalls.get());
            assertFalse(dialog.retimePanel().isApplyEnabled());

            // --- Tab 4: Effect Bake ---
            dialog.selectTab(AnimationCurveWorkbenchDialog.TAB_EFFECT_BAKE);
            dialog.validate();
            assertEquals(AnimationCurveWorkbenchDialog.TAB_EFFECT_BAKE, dialog.selectedTabIndex());
            assertTrue(dialog.effectBakePanel().isBakeLipSyncEnabled());
            assertTrue(dialog.effectBakePanel().isBakeEyeBlinkEnabled());
            final AnimationTrack.EffectParameterBakeResult bakeRes =
                    dialog.effectBakePanel().bakeLipSyncNow();
            assertNotNull(bakeRes);
            assertEquals(12, bakeRes.totalKeyframesWritten());
            assertTrue(dialog.effectBakePanel().resultText().contains("ParamMouthOpenY"));
            captureIfRequested(dialog, captureDir, "workbench-effect-bake.png");

            // --- Tab 5: Parameter Bookmarks ---
            dialog.selectTab(AnimationCurveWorkbenchDialog.TAB_PARAMETER_BOOKMARKS);
            dialog.validate();
            assertEquals(AnimationCurveWorkbenchDialog.TAB_PARAMETER_BOOKMARKS, dialog.selectedTabIndex());
            assertTrue(dialog.parameterBookmarkPanel().isWriteEnabled());
            assertNull(dialog.parameterBookmarkPanel().copyBookmarksNow());
            dialog.parameterBookmarkPanel().selectTargetTrackGuids(List.of("scene-1-track-2"));
            final ParameterBookmarkCopyResult copyRes =
                    dialog.parameterBookmarkPanel().copyBookmarksNow();
            assertNotNull(copyRes);
            assertEquals(1, copyRes.copiedCount());
            captureIfRequested(dialog, captureDir, "workbench-bookmarks.png");

            // Graceful degradation on UnsupportedOperationException
            dialog.selectTab(AnimationCurveWorkbenchDialog.TAB_SELECTION_RETIME);
            unsupportedWrites.set(true);
            dialog.retimePanel().previewNow();
            assertNull(dialog.retimePanel().applyNow());
            assertFalse(dialog.retimePanel().isApplyEnabled());
            assertTrue(dialog.retimePanel().previewText().contains("unavailable")
                    || dialog.retimePanel().previewText().contains("contract"));

            dialog.dispose();
        });
    }

    @Test
    void pluginLifecycleRejectsStaleQueuedOpensRebindsSceneAndTearsDownViaCachedScheduler() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing lifecycle test requires Xvfb display");

        final Map<String, ActionRegistry.Action> registeredActions = new LinkedHashMap<>();
        final List<MenuRegistry.MenuContribution> registeredMenus = new ArrayList<>();
        final List<Runnable> queuedUiTasks = new ArrayList<>();
        final AtomicInteger teardownCalls = new AtomicInteger();

        final AtomicReference<AnimationScene> activeSceneRef = new AtomicReference<>(fakeScene(
                "scene-A",
                "SceneA",
                new AtomicInteger(),
                new AtomicInteger(),
                new AtomicInteger(),
                new AtomicBoolean(),
                new AtomicBoolean()));

        final UiScheduler controlledScheduler = new UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable task) {
                queuedUiTasks.add(task);
                return () -> queuedUiTasks.remove(task);
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
                queuedUiTasks.add(task);
                return () -> queuedUiTasks.remove(task);
            }

            @Override
            public boolean runUiTeardown(final Runnable task, final Duration timeout) {
                teardownCalls.incrementAndGet();
                if (SwingUtilities.isEventDispatchThread()) {
                    task.run();
                } else {
                    try {
                        SwingUtilities.invokeAndWait(task);
                    } catch (Exception ex) {
                        throw new RuntimeException(ex);
                    }
                }
                return true;
            }
        };

        final ActionRegistry actionRegistry = (id, action) -> {
            registeredActions.put(id, action);
            return () -> registeredActions.remove(id);
        };
        final MenuRegistry menuRegistry = contribution -> {
            registeredMenus.add(contribution);
            return () -> registeredMenus.remove(contribution);
        };

        final CubismFacade cubismFacade = fakeCubismFacade(activeSceneRef);
        final Properties enBundle = loadBundle("en");
        final PluginContext context =
                fakePluginContext(actionRegistry, menuRegistry, controlledScheduler, cubismFacade, enBundle);

        final AnimationCurveToolsPlugin plugin = new AnimationCurveToolsPlugin();
        plugin.init(context);
        plugin.enable();

        assertEquals(6, registeredActions.size());
        assertEquals(5, registeredMenus.size());
        assertTrue(registeredActions.containsKey(AnimationCurveToolsPlugin.OPEN_EFFECT_BAKE_ACTION_ID));
        assertTrue(registeredActions.containsKey(AnimationCurveToolsPlugin.OPEN_PARAMETER_BOOKMARKS_ACTION_ID));

        // Drain any favorites refresh queued during enable() before testing open queueing.
        queuedUiTasks.clear();

        // 1. Queue open while enabled, then disable BEFORE EDT runs -> stale open MUST be rejected!
        registeredActions
                .get(AnimationCurveToolsPlugin.OPEN_WORKBENCH_ACTION_ID)
                .handler()
                .accept(null);
        assertEquals(1, queuedUiTasks.size());
        final Runnable staleOpen = queuedUiTasks.remove(0);

        plugin.disable();
        assertTrue(registeredActions.isEmpty());
        assertTrue(registeredMenus.isEmpty());

        // Re-enable before stale task executes
        plugin.enable();
        SwingUtilities.invokeAndWait(staleOpen);
        assertNull(plugin.activeDialogForTest(), "Stale queued open from previous generation must not open a dialog");

        // 2. Fresh open on new generation succeeds
        registeredActions
                .get(AnimationCurveToolsPlugin.OPEN_WORKBENCH_ACTION_ID)
                .handler()
                .accept(null);
        final Runnable freshOpen = queuedUiTasks.remove(queuedUiTasks.size() - 1);
        SwingUtilities.invokeAndWait(freshOpen);
        final AnimationCurveWorkbenchDialog firstDialog = plugin.activeDialogForTest();
        assertNotNull(firstDialog);
        assertTrue(firstDialog.isDisplayable());
        assertEquals("scene-A", firstDialog.boundSceneGuid());

        // 3. History event marks scene stale
        plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
        assertFalse(queuedUiTasks.isEmpty());
        final Runnable historySync = queuedUiTasks.remove(queuedUiTasks.size() - 1);
        SwingUtilities.invokeAndWait(historySync);
        assertTrue(firstDialog.isSceneStale());

        // 4. Active scene switch + ProjectDocumentLifecycleEvent.After rebinds existing dialog
        activeSceneRef.set(fakeScene(
                "scene-B",
                "SceneB",
                new AtomicInteger(),
                new AtomicInteger(),
                new AtomicInteger(),
                new AtomicBoolean(),
                new AtomicBoolean()));
        plugin.onProjectDocumentAfter(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, Optional.of("doc-2"), Optional.empty()));
        final Runnable docSync = queuedUiTasks.remove(queuedUiTasks.size() - 1);
        SwingUtilities.invokeAndWait(docSync);
        assertSame(firstDialog, plugin.activeDialogForTest());
        assertEquals("scene-B", firstDialog.boundSceneGuid());
        assertFalse(firstDialog.isSceneStale());

        // 5. AnimationResourceLifecycleEvent.After marks stale
        plugin.onAnimationResourceAfter(new AnimationResourceLifecycleEvent.After(
                AnimationResourceLifecycleEvent.Operation.REPLACE_MODEL,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true));
        final Runnable resourceSync = queuedUiTasks.remove(queuedUiTasks.size() - 1);
        SwingUtilities.invokeAndWait(resourceSync);
        assertTrue(firstDialog.isSceneStale());

        // 5b. Direct actions focus Effect Bake and Parameter Bookmarks tabs
        registeredActions
                .get(AnimationCurveToolsPlugin.OPEN_EFFECT_BAKE_ACTION_ID)
                .handler()
                .accept(null);
        SwingUtilities.invokeAndWait(queuedUiTasks.remove(queuedUiTasks.size() - 1));
        assertSame(firstDialog, plugin.activeDialogForTest());
        assertEquals(AnimationCurveWorkbenchDialog.TAB_EFFECT_BAKE, firstDialog.selectedTabIndex());

        registeredActions
                .get(AnimationCurveToolsPlugin.OPEN_PARAMETER_BOOKMARKS_ACTION_ID)
                .handler()
                .accept(null);
        SwingUtilities.invokeAndWait(queuedUiTasks.remove(queuedUiTasks.size() - 1));
        assertSame(firstDialog, plugin.activeDialogForTest());
        assertEquals(AnimationCurveWorkbenchDialog.TAB_PARAMETER_BOOKMARKS, firstDialog.selectedTabIndex());

        // 5c. AnimationParameterBookmarkLifecycleEvent.After marks stale without polling
        SwingUtilities.invokeAndWait(firstDialog::refreshFromActiveScene);
        assertFalse(firstDialog.isSceneStale());
        plugin.onAnimationParameterBookmarkAfter(new AnimationParameterBookmarkLifecycleEvent.After(
                AnimationParameterBookmarkLifecycleEvent.Operation.COPY_LABELS, Optional.of("scene-B-track-1"), true));
        final Runnable bookmarkSync = queuedUiTasks.remove(queuedUiTasks.size() - 1);
        SwingUtilities.invokeAndWait(bookmarkSync);
        assertTrue(firstDialog.isSceneStale());

        // 6. Disable from worker thread tears down dialog via cached UiScheduler.runUiTeardown
        plugin.disable();
        assertNull(plugin.activeDialogForTest());
        assertFalse(firstDialog.isDisplayable());
        assertEquals(1, teardownCalls.get());

        plugin.shutdown();
    }

    @Test
    void noActiveSceneDialogUsesThemedWindowFactoryAndBindsOwner() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog test requires Xvfb display");

        final Properties enBundle = loadBundle("en");
        final PluginContext context = fakePluginContext(
                (id, action) -> () -> {},
                contribution -> () -> {},
                new UiScheduler() {
                    @Override
                    public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable task) {
                        return () -> {};
                    }

                    @Override
                    public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                            final Runnable task, final Duration delay) {
                        return () -> {};
                    }

                    @Override
                    public boolean runUiTeardown(final Runnable task, final Duration timeout) {
                        return true;
                    }
                },
                fakeCubismFacade(new AtomicReference<>()),
                enBundle);

        final AnimationCurveToolsPlugin plugin = new AnimationCurveToolsPlugin();
        plugin.init(context);

        SwingUtilities.invokeAndWait(() -> {
            final javax.swing.JFrame fakeEditor = new javax.swing.JFrame("Live2D Cubism Editor 5.3");
            fakeEditor.setSize(320, 200);
            fakeEditor.setVisible(true);
            try {
                final javax.swing.JDialog defaultOwnerDialog = plugin.createNoActiveSceneDialog(null);
                assertNotNull(defaultOwnerDialog);
                try {
                    assertTrue(defaultOwnerDialog.isModal());
                    assertSame(fakeEditor, defaultOwnerDialog.getOwner());
                    assertEquals(enBundle.getProperty("workbench.dialog.title"), defaultOwnerDialog.getTitle());
                } finally {
                    defaultOwnerDialog.dispose();
                }

                final javax.swing.JDialog explicitOwnerDialog = plugin.createNoActiveSceneDialog(fakeEditor);
                assertNotNull(explicitOwnerDialog);
                try {
                    assertTrue(explicitOwnerDialog.isModal());
                    assertSame(fakeEditor, explicitOwnerDialog.getOwner());
                } finally {
                    explicitOwnerDialog.dispose();
                }
            } finally {
                fakeEditor.dispose();
            }
        });
        plugin.shutdown();
    }

    private static void captureIfRequested(
            final AnimationCurveWorkbenchDialog dialog, final String captureDir, final String filename) {
        if (captureDir == null || captureDir.isBlank()) {
            return;
        }
        final int w = dialog.getContentPane().getWidth();
        final int h = dialog.getContentPane().getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = img.createGraphics();
        try {
            dialog.getContentPane().paint(g2);
        } finally {
            g2.dispose();
        }
        try {
            final File out = Path.of(captureDir, filename).toFile();
            ImageIO.write(img, "png", out);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        final Properties props = new Properties();
        try (InputStream in =
                AnimationCurveToolsPluginLifecycleTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing bundle: " + path);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static PluginContext fakePluginContext(
            final ActionRegistry actions,
            final MenuRegistry menus,
            final UiScheduler scheduler,
            final CubismFacade cubism,
            final Properties bundle) {
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" ->
                        PluginServices.builder()
                                .install(ActionRegistry.class, actions)
                                .install(MenuRegistry.class, menus)
                                .install(UiScheduler.class, scheduler)
                                .install(CubismFacade.class, cubism)
                                .build();
                    case "localization" ->
                        Proxy.newProxyInstance(
                                dev.turboism.sdk.i18n.PluginLocalization.class.getClassLoader(),
                                new Class<?>[] {dev.turboism.sdk.i18n.PluginLocalization.class},
                                (p2, m2, a2) -> "text".equals(m2.getName())
                                        ? bundle.getProperty((String) a2[0], (String) a2[0])
                                        : null);
                    case "toString" -> "TestPluginContext";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new AssertionError("Unexpected context call: " + method.getName());
                });
    }

    private static CubismFacade fakeCubismFacade(final AtomicReference<AnimationScene> activeSceneRef) {
        final AnimationDocument doc = (AnimationDocument) Proxy.newProxyInstance(
                AnimationDocument.class.getClassLoader(),
                new Class<?>[] {AnimationDocument.class},
                (p, m, a) -> switch (m.getName()) {
                    case "scenes" -> List.of(activeSceneRef.get());
                    case "currentSceneName" -> Optional.of(activeSceneRef.get().name());
                    default -> null;
                });
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> "animationDocuments".equals(m.getName()) ? List.of(doc) : null);
        final CubismModelAccess access = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (p, m, a) -> "active".equals(m.getName()) ? model : null);
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (p, m, a) -> switch (m.getName()) {
                    case "model" -> access;
                    case "animationParameterBookmarks" -> AnimationParameterBookmarkService.unavailable();
                    default -> null;
                });
    }

    private static AnimationParameterBookmarkService fakeBookmarkService() {
        final ParameterBookmarkSnapshot label1 = new ParameterBookmarkSnapshot(
                0,
                "Head & Eyes",
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamEyeLOpen")),
                new ParameterBookmarkPosition(null, null, null, 0, 0));
        final ParameterBookmarkSnapshot label2 = new ParameterBookmarkSnapshot(
                1,
                "Mouth LipSync",
                List.of(new ParameterId("ParamMouthOpenY")),
                new ParameterBookmarkPosition(null, null, null, 0, 0));
        final ParameterBookmarkTrackSnapshot track1 =
                new ParameterBookmarkTrackSnapshot("scene-1-track-1", "HeroModel", List.of(label1, label2));
        final ParameterBookmarkTrackSnapshot track2 =
                new ParameterBookmarkTrackSnapshot("scene-1-track-2", "OutfitVariant", List.of());
        final ParameterBookmarkSceneSnapshot snapshot = new ParameterBookmarkSceneSnapshot(
                "IdleLoop_60f", "scene-1", List.of("scene-1-track-1", "scene-1-track-2"), List.of(track1, track2));
        return new AnimationParameterBookmarkService() {
            @Override
            public ParameterBookmarkSceneSnapshot scene() {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot scene(final String sceneName) {
                return snapshot;
            }

            @Override
            public List<ParameterBookmarkSceneSnapshot> scenes() {
                return List.of(snapshot);
            }

            @Override
            public ParameterBookmarkSnapshot createLabel(final ParameterBookmarkCreateRequest request) {
                return new ParameterBookmarkSnapshot(2, request.title(), request.paramIds(), request.position());
            }

            @Override
            public ParameterBookmarkSceneSnapshot renameLabel(
                    final String sceneName, final String trackGuid, final int labelIndex, final String title) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelParameters(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final List<ParameterId> paramIds) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot updateLabelPosition(
                    final String sceneName,
                    final String trackGuid,
                    final int labelIndex,
                    final ParameterBookmarkPosition position) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot deleteLabel(
                    final String sceneName, final String trackGuid, final int labelIndex) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveLabel(
                    final String sceneName, final String trackGuid, final int fromIndex, final int toIndex) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkSceneSnapshot moveCarrierTrack(
                    final String sceneName, final String trackGuid, final int toIndex) {
                return snapshot;
            }

            @Override
            public ParameterBookmarkCopyResult copyLabels(final ParameterBookmarkCopyRequest request) {
                return new ParameterBookmarkCopyResult(
                        1,
                        1,
                        List.of(new ParameterBookmarkCopyTarget(
                                "scene-1-track-2",
                                List.of("Head & Eyes"),
                                List.of("Mouth LipSync: duplicate parameters"),
                                List.of(new ParameterId("ParamEyeLOpen")))));
            }
        };
    }

    private static AnimationScene fakeScene(
            final String guid,
            final String name,
            final AtomicInteger batchCalls,
            final AtomicInteger pasteCalls,
            final AtomicInteger retimeCalls,
            final AtomicBoolean failNextPlan,
            final AtomicBoolean unsupportedWrites) {
        final AnimationKeyframe k0 = AnimationKeyframe.scalar(
                0,
                0.0,
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.of(new AnimationBezierHandle(35.0f, 0.2, false)));
        final AnimationKeyframe k1 = AnimationKeyframe.scalar(
                30,
                1.0,
                AnimationCurveType.BEZIER,
                Optional.of(new AnimationBezierHandle(-4.0f, 0.8, false)),
                Optional.of(new AnimationBezierHandle(40.0f, 0.9, false)));
        final AnimationKeyframe k2 = AnimationKeyframe.scalar(
                60,
                0.0,
                AnimationCurveType.LINEAR,
                Optional.of(new AnimationBezierHandle(52.0f, 0.1, false)),
                Optional.empty());

        final AnimationAttribute attr1 = (AnimationAttribute) Proxy.newProxyInstance(
                AnimationAttribute.class.getClassLoader(),
                new Class<?>[] {AnimationAttribute.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id", "guid" -> guid + "-attr-1";
                    case "name" -> "ParamAngleX";
                    case "effectId" -> "live2dParam";
                    case "parameterId" -> Optional.of(new ParameterId("ParamAngleX"));
                    case "kind" -> AnimationAttributeKind.FLOAT;
                    case "active", "editable" -> true;
                    case "keyframes" -> List.of(k0, k1, k2);
                    default -> null;
                });

        final AnimationTrack track = (AnimationTrack) Proxy.newProxyInstance(
                AnimationTrack.class.getClassLoader(),
                new Class<?>[] {AnimationTrack.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid + "-track-1";
                    case "name" -> "HeroModel";
                    case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                    case "startFrame" -> 0;
                    case "durationFrames" -> 120;
                    case "keyframeFrames" -> List.of(0, 30, 60);
                    case "visible", "editable" -> true;
                    case "muted", "repeat" -> false;
                    case "children" -> List.of();
                    case "attributes" -> List.of(attr1);
                    case "linkedModelGuid", "linkedSceneGuid" -> Optional.empty();
                    case "userDataEvents" -> Map.of(15, "footstep_left", 45, "footstep_right");
                    case "lipSyncEffect" ->
                        Optional.of(new AnimationLipSyncEffect(
                                true,
                                "VoiceLipSync",
                                List.of(new ParameterId("ParamMouthOpenY")),
                                Optional.empty(),
                                false,
                                false));
                    case "eyeBlinkEffect" ->
                        Optional.of(new AnimationEyeBlinkEffect(
                                true,
                                "AutoBlink",
                                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                                false,
                                false));
                    case "bakeLipSyncToParameters" -> {
                        if (unsupportedWrites.get()) {
                            throw new UnsupportedOperationException("No host bake contract");
                        }
                        yield new AnimationTrack.EffectParameterBakeResult(
                                List.of(new ParameterId("ParamMouthOpenY")),
                                Map.of(new ParameterId("ParamMouthOpenY"), 12),
                                (Boolean) a[0]);
                    }
                    case "bakeEyeBlinkToParameters" -> {
                        if (unsupportedWrites.get()) {
                            throw new UnsupportedOperationException("No host bake contract");
                        }
                        yield new AnimationTrack.EffectParameterBakeResult(
                                List.of(new ParameterId("ParamEyeLOpen"), new ParameterId("ParamEyeROpen")),
                                Map.of(new ParameterId("ParamEyeLOpen"), 8, new ParameterId("ParamEyeROpen"), 8),
                                (Boolean) a[0]);
                    }
                    default -> null;
                });

        return (AnimationScene) Proxy.newProxyInstance(
                AnimationScene.class.getClassLoader(),
                new Class<?>[] {AnimationScene.class},
                (p, m, a) -> switch (m.getName()) {
                    case "guid" -> guid;
                    case "name" -> name;
                    case "tag" -> Optional.empty();
                    case "markers" -> Map.of(0, "LoopStart", 30, "Apex", 60, "LoopEnd");
                    case "startFrame", "workspaceStartFrame" -> 0;
                    case "durationFrames", "workspaceEndFrame" -> 60;
                    case "framesPerSecond" -> 30.0;
                    case "width" -> 1920;
                    case "height" -> 1080;
                    case "loopMotion" -> true;
                    case "tracks" -> List.of(track);
                    case "applyKeyframeBatch" -> {
                        if (unsupportedWrites.get()) {
                            throw new UnsupportedOperationException("No host timeline write contract");
                        }
                        batchCalls.incrementAndGet();
                        @SuppressWarnings("unchecked")
                        final List<AnimationKeyframeBatchOperation> ops = (List<AnimationKeyframeBatchOperation>) a[0];
                        yield new AnimationKeyframeBatchResult(ops.size(), 1, ops.size() * 2);
                    }
                    case "planBezierKeyPaste" -> {
                        final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) a[0];
                        final List<AnimationTimelineEditIssue> issues = failNextPlan.get()
                                ? List.of(new AnimationTimelineEditIssue(
                                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                                        Optional.of(track.guid()),
                                        Optional.of(attr1.guid()),
                                        OptionalInt.of(60),
                                        OptionalInt.of(70),
                                        "Target frame 70 exceeds scene end 60"))
                                : List.of();
                        yield new AnimationBezierKeyPastePlan(
                                req.offsetFrame(),
                                List.of(new AnimationBezierKeyPastePlan.AttributePastePlan(
                                        track.guid(),
                                        Optional.of(attr1.guid()),
                                        attr1.parameterId(),
                                        AnimationAttributeKind.FLOAT,
                                        false,
                                        false,
                                        List.of(),
                                        List.of(k0, k1, k2),
                                        List.of())),
                                List.of(),
                                issues);
                    }
                    case "pasteKeysWithCurves" -> {
                        if (unsupportedWrites.get()) {
                            throw new UnsupportedOperationException("No host paste contract");
                        }
                        pasteCalls.incrementAndGet();
                        final AnimationBezierKeyPasteRequest req = (AnimationBezierKeyPasteRequest) a[0];
                        yield new AnimationBezierKeyPasteResult(
                                req.offsetFrame(), 1, req.entries().size(), 0, 0, List.of());
                    }
                    case "planSelectionRetime" -> {
                        final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) a[0];
                        final List<AnimationTimelineEditIssue> issues = failNextPlan.get()
                                ? List.of(new AnimationTimelineEditIssue(
                                        AnimationTimelineEditIssue.EditIssueCode.OUT_OF_SCENE_BOUNDS,
                                        Optional.of(track.guid()),
                                        Optional.of(attr1.guid()),
                                        OptionalInt.of(60),
                                        OptionalInt.of(75),
                                        "Retimed frame 75 exceeds scene end 60"))
                                : List.of();
                        yield new AnimationSelectionRetimePlan(
                                0,
                                req.scaleFactor(),
                                req.fixedEnd(),
                                List.of(new AnimationSelectionRetimePlan.AttributePlan(
                                        track.guid(),
                                        attr1.guid(),
                                        AnimationAttributeKind.FLOAT,
                                        List.of(0, 30, 60),
                                        List.of(k0, k1, k2),
                                        3)),
                                List.of(new AnimationSelectionRetimePlan.EventMove(30, 38, "Apex")),
                                List.of(new AnimationSelectionRetimePlan.TrackEventMove(
                                        track.guid(), 15, 19, "footstep_left")),
                                issues);
                    }
                    case "retimeSelection" -> {
                        if (unsupportedWrites.get()) {
                            throw new UnsupportedOperationException("No host retime contract");
                        }
                        retimeCalls.incrementAndGet();
                        final AnimationSelectionRetimeRequest req = (AnimationSelectionRetimeRequest) a[0];
                        yield new AnimationSelectionRetimeResult(0, req.scaleFactor(), req.fixedEnd(), 1, 3, 1, 1);
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }
}
