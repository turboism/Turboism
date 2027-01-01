package dev.turboism.plugin.skinningweighttools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.skinningweighttools.ui.SkinningWeightWorkbenchDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.fake.FakeDrawable;
import dev.turboism.test.fake.FakeModel;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link SkinningWeightToolsPlugin} static zero-polling guarantees, 5-locale i18n
 * completeness, lifecycle/generation fencing, {@link UiScheduler#runUiTeardown} disposal,
 * {@link CanvasOverlaySurface} cleanup, event-driven stale invalidation, and quick cleanup
 * actions.
 */
final class SkinningWeightToolsPluginLifecycleTest {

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
    void lifecycleGuardsStaleOpenCallsTeardownAndCleansUpOverlay() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires Xvfb display");

        final QueuedUiScheduler scheduler = new QueuedUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final RecordingOverlaySurface overlay = new RecordingOverlaySurface(true);
        final RecordingWeightService weightService = new RecordingWeightService();
        final PluginContext ctx = newContext(scheduler, actions, menus, weightService, SelectionSummary.empty());

        final SkinningWeightToolsPlugin plugin = new SkinningWeightToolsPlugin();
        plugin.init(ctx);
        plugin.enable();
        plugin.overlayCoordinatorForTest().attachSurfaceForTest(overlay);

        assertEquals(6, actions.registered.size(), "All 6 actions should be registered");
        assertEquals(6, menus.contributions.size(), "All 6 menu items should be contributed");

        // Trigger open -> queued on UI scheduler
        actions.trigger(SkinningWeightToolsPlugin.OPEN_WORKBENCH_ACTION_ID);
        assertEquals(1, scheduler.queued.size());

        // Disable BEFORE queued open executes -> stale generation must reject open
        plugin.disable();
        assertEquals(1, overlay.clearCalls.get(), "Overlay scene must be cleared on disable");
        assertEquals(1, overlay.closeCalls.get(), "Overlay surface must be closed on disable");
        assertEquals(6, actions.closedCount.get(), "All action registrations must be closed");
        assertEquals(6, menus.closedCount.get(), "All menu registrations must be closed");

        scheduler.flushOnEdt();
        assertNull(plugin.activeDialogForTest(), "Stale queued open must not create a dialog after disable");

        // Re-enable, open dialog, verify events mark stale & clear overlay, then disable invokes runUiTeardown
        plugin.enable();
        final RecordingOverlaySurface overlay2 = new RecordingOverlaySurface(true);
        plugin.overlayCoordinatorForTest().attachSurfaceForTest(overlay2);

        actions.trigger(SkinningWeightToolsPlugin.OPEN_TRANSFER_ACTION_ID);
        scheduler.flushOnEdt();
        final SkinningWeightWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog, "Dialog should be open");
        assertTrue(dialog.isDisplayable());
        assertFalse(dialog.isModelStale());

        // Fire all 4 lifecycle events -> each clears overlay and marks dialog stale
        plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());
        assertTrue(overlay2.clearCalls.get() >= 1);

        SwingUtilities.invokeAndWait(dialog::refreshFromActiveModel);
        assertFalse(dialog.isModelStale());

        plugin.onProjectDocumentAfter(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("doc-1"),
                Optional.of(DocumentKind.MODEL)));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        SwingUtilities.invokeAndWait(dialog::refreshFromActiveModel);
        plugin.onModelObjectAfter(new ModelObjectLifecycleEvent.After(
                ModelObjectLifecycleEvent.Operation.CREATE,
                ModelObjectKind.GLUE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true,
                Optional.empty()));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        SwingUtilities.invokeAndWait(dialog::refreshFromActiveModel);
        final ArtMeshGeometry geom = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(0, 1, 2));
        plugin.onDrawableGeometryAfter(new DrawableGeometryEvent.After(drawableWithGeometry("MeshA", geom), geom));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        // Disable disposes captured dialog via UiScheduler.runUiTeardown and closes overlay
        plugin.disable();
        assertEquals(1, scheduler.teardownCalls.get(), "disable() must dispose dialog via UiScheduler.runUiTeardown");
        assertNull(plugin.activeDialogForTest());
        assertFalse(dialog.isDisplayable());
        assertEquals(1, overlay2.closeCalls.get());

        // Repeated disable and shutdown must be safe and idempotent
        plugin.disable();
        plugin.shutdown();
        plugin.shutdown();
        assertEquals(1, scheduler.teardownCalls.get(), "Duplicate disable/shutdown must not double-dispose");
    }

    @Test
    void quickCleanupExecutesDirectlyWhenArtMeshSelectedAndIsSafeInHeadless() {
        final UiScheduler scheduler = new FakeDirectUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final RecordingWeightService weightService = new RecordingWeightService();
        final SelectionSummary selection = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(new ArtMeshId("MeshSrc")),
                List.of(),
                List.of());
        final PluginContext ctx = newContext(scheduler, actions, menus, weightService, selection);

        final SkinningWeightToolsPlugin plugin = new SkinningWeightToolsPlugin();
        plugin.init(ctx);
        plugin.enable();

        // Trigger quick prune < 0.01 (in headless, skips modal notice; under Xvfb, test with headless check or direct)
        if (GraphicsEnvironment.isHeadless()) {
            actions.trigger(SkinningWeightToolsPlugin.QUICK_PRUNE_001_ACTION_ID);
            assertNotNull(weightService.lastCleanupRequest.get());
            assertEquals("MeshSrc", weightService.lastCleanupRequest.get().artMeshId());
            assertEquals(0.01F, weightService.lastCleanupRequest.get().cutoff());
            assertFalse(weightService.lastCleanupRequest.get().dryRun());
        }

        plugin.shutdown();
    }

    @Test
    void reopeningNonStaleWorkbenchForSameModelSkipsSnapshotCaptureAndRebindsOnStaleOrSwitch() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires Xvfb display");

        final QueuedUiScheduler scheduler = new QueuedUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final RecordingWeightService weightService = new RecordingWeightService();
        final AtomicInteger drawablesAllCalls = new AtomicInteger();
        final AtomicInteger openReadScopeCalls = new AtomicInteger();

        final FakeModel model1 = countingModel("model-1", "Hero 1", drawablesAllCalls, openReadScopeCalls);
        final FakeModel model2 = countingModel("model-2", "Hero 2", drawablesAllCalls, openReadScopeCalls);
        final AtomicReference<CubismModel> activeModelRef = new AtomicReference<>(model1);

        final PluginContext ctx = newContextWithModelSupplier(
                scheduler, actions, menus, weightService, SelectionSummary.empty(), activeModelRef::get);

        final SkinningWeightToolsPlugin plugin = new SkinningWeightToolsPlugin();
        plugin.init(ctx);
        plugin.enable();

        try {
            // 1. Initial open captures snapshot once
            actions.trigger(SkinningWeightToolsPlugin.OPEN_TRANSFER_ACTION_ID);
            scheduler.flushOnEdt();
            final SkinningWeightWorkbenchDialog dialog = plugin.activeDialogForTest();
            assertNotNull(dialog);
            assertEquals("model-1", dialog.boundModelId());
            assertEquals(SkinningWeightWorkbenchDialog.TAB_WEIGHT_TRANSFER, dialog.selectedTabIndex());
            assertEquals(1, drawablesAllCalls.get(), "Initial open must capture snapshot once");
            assertEquals(1, openReadScopeCalls.get(), "Initial open must use openReadScope()");

            // 2. Re-open while open, non-stale, and same model ID -> 0 full snapshot captures, switches tab
            actions.trigger(SkinningWeightToolsPlugin.OPEN_CLEANUP_ACTION_ID);
            scheduler.flushOnEdt();
            assertEquals(1, drawablesAllCalls.get(), "Non-stale same-model reopen must skip snapshot capture");
            assertEquals(1, openReadScopeCalls.get(), "Non-stale same-model reopen must not open ReadScope");
            assertEquals(SkinningWeightWorkbenchDialog.TAB_WEIGHT_CLEANUP, dialog.selectedTabIndex());

            // 3. Mark stale via lifecycle event -> next open re-captures and rebinds
            plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
            scheduler.flushOnEdt();
            assertTrue(dialog.isModelStale());

            actions.trigger(SkinningWeightToolsPlugin.OPEN_TRANSFER_ACTION_ID);
            scheduler.flushOnEdt();
            assertFalse(dialog.isModelStale());
            assertEquals(2, drawablesAllCalls.get(), "Stale dialog must re-capture snapshot on reopen");
            assertEquals(SkinningWeightWorkbenchDialog.TAB_WEIGHT_TRANSFER, dialog.selectedTabIndex());

            // 4. Switch active model without stale event -> lightweight ID check detects change and rebinds
            activeModelRef.set(model2);
            actions.trigger(SkinningWeightToolsPlugin.OPEN_WORKBENCH_ACTION_ID);
            scheduler.flushOnEdt();
            assertEquals("model-2", dialog.boundModelId());
            assertEquals(3, drawablesAllCalls.get(), "Model ID change must trigger snapshot rebind");
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void selfMutationFenceSuppressesWorkbenchCommitEventsWhileExternalEventsStillMarkStale() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires Xvfb display");

        final QueuedUiScheduler scheduler = new QueuedUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final AtomicReference<SkinningWeightToolsPlugin> pluginRef = new AtomicReference<>();
        final AtomicBoolean failNextTransfer = new AtomicBoolean(false);
        final ArtMeshGeometry geom = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)),
                List.of(0, 1, 2));

        final Runnable fireHostMutationEvents = () -> {
            final SkinningWeightToolsPlugin p = pluginRef.get();
            p.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.TRANSACTION, true, 1, 0));
            p.onModelObjectAfter(new ModelObjectLifecycleEvent.After(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    ModelObjectKind.GLUE,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true,
                    Optional.empty()));
            p.onDrawableGeometryAfter(new DrawableGeometryEvent.After(drawableWithGeometry("MeshDst", geom), geom));
        };

        final SkinningWeightTransferService eventEmittingService = new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                return new WeightTransferPreview(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        3,
                        0,
                        List.of(),
                        false,
                        List.of("G1"),
                        0,
                        3,
                        3);
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                fireHostMutationEvents.run();
                if (failNextTransfer.getAndSet(false)) {
                    throw new IllegalStateException("simulated apply failure");
                }
                return new WeightTransferApplyResult(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        true,
                        3,
                        0,
                        List.of(),
                        false,
                        List.of("G1"),
                        List.of("G_New"),
                        3,
                        3);
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                if (!request.dryRun()) {
                    fireHostMutationEvents.run();
                }
                return new WeightCleanupResult(
                        request.artMeshId(), request.dryRun(), true, 3, 2, 1, 0, List.of("G1"), 5, 4);
            }
        };

        final PluginContext ctx = newContext(scheduler, actions, menus, eventEmittingService, SelectionSummary.empty());
        final SkinningWeightToolsPlugin plugin = new SkinningWeightToolsPlugin();
        pluginRef.set(plugin);
        plugin.init(ctx);
        plugin.enable();

        try {
            actions.trigger(SkinningWeightToolsPlugin.OPEN_TRANSFER_ACTION_ID);
            scheduler.flushOnEdt();
            final SkinningWeightWorkbenchDialog dialog = plugin.activeDialogForTest();
            assertNotNull(dialog);
            assertFalse(dialog.isModelStale());

            // 1. Workbench transfer commit fires synchronous host events -> fence prevents stale badge
            SwingUtilities.invokeAndWait(() -> {
                assertNotNull(dialog.transferPanel().applyTransferNow());
                assertEquals("transfer.status.applyDone", dialog.transferPanel().statusTextForTest());
            });
            scheduler.flushOnEdt();
            assertFalse(dialog.isModelStale(), "Self-triggered transfer commit must not mark dialog stale");

            // 2. Workbench cleanup commit fires synchronous host events -> fence prevents stale badge
            SwingUtilities.invokeAndWait(() -> {
                assertNotNull(dialog.cleanupPanel().executeCleanup(false));
                assertEquals("cleanup.status.applyDone", dialog.cleanupPanel().statusTextForTest());
            });
            scheduler.flushOnEdt();
            assertFalse(dialog.isModelStale(), "Self-triggered cleanup commit must not mark dialog stale");

            // 3. Exception during commit still resets selfMutationDepth in finally
            failNextTransfer.set(true);
            SwingUtilities.invokeAndWait(() -> assertNull(dialog.transferPanel().applyTransferNow()));
            scheduler.flushOnEdt();
            assertFalse(dialog.isModelStale());

            // External event after failed commit must still mark dialog stale
            plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
            scheduler.flushOnEdt();
            assertTrue(dialog.isModelStale(), "External event must mark dialog stale after fence exits on error");

            // 4. Stale callback queued before a newer refresh is ignored by snapshotEpoch check
            SwingUtilities.invokeAndWait(dialog::refreshFromActiveModel);
            assertFalse(dialog.isModelStale());
            plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.REDO, true, 1, 0));
            SwingUtilities.invokeAndWait(dialog::refreshFromActiveModel);
            scheduler.flushOnEdt();
            assertFalse(dialog.isModelStale(), "Queued stale task from older snapshotEpoch must be ignored");

            // 5. External event matching current snapshotEpoch marks dialog stale
            plugin.onDrawableGeometryAfter(
                    new DrawableGeometryEvent.After(drawableWithGeometry("MeshDst", geom), geom));
            scheduler.flushOnEdt();
            assertTrue(dialog.isModelStale(), "External event at current epoch must mark dialog stale");
        } finally {
            plugin.shutdown();
        }
    }

    private static FakeModel countingModel(
            final String modelId,
            final String modelName,
            final AtomicInteger drawablesAllCalls,
            final AtomicInteger openReadScopeCalls) {
        final FakeModel model = new FakeModel() {
            @Override
            public ModelId id() {
                return new ModelId(modelId);
            }

            @Override
            public String name() {
                return modelName;
            }

            @Override
            public ReadScope openReadScope() {
                openReadScopeCalls.incrementAndGet();
                return ReadScope.NOOP;
            }

            @Override
            public Drawables drawables() {
                return new Drawables() {
                    @Override
                    public List<Drawable> all() {
                        drawablesAllCalls.incrementAndGet();
                        return List.copyOf(drawables);
                    }

                    @Override
                    public Drawable find(final ArtMeshId id) {
                        for (final Drawable d : drawables) {
                            if (d.id().equals(id)) {
                                return d;
                            }
                        }
                        throw new java.util.NoSuchElementException(id.value());
                    }
                };
            }
        };
        model.drawables.add(new FakeDrawable("MeshSrc", "Source Mesh"));
        model.drawables.add(new FakeDrawable("MeshDst", "Target Mesh"));
        return model;
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        try (InputStream in =
                SkinningWeightToolsPluginLifecycleTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing bundle: " + path);
            final Properties props = new Properties();
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return props;
        }
    }

    private static final class QueuedUiScheduler implements UiScheduler {
        final List<Runnable> queued = new ArrayList<>();
        final AtomicInteger teardownCalls = new AtomicInteger();

        @Override
        public Registration runOnUiThread(final Runnable task) {
            queued.add(task);
            return () -> queued.remove(task);
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable task, final Duration delay) {
            queued.add(task);
            return () -> queued.remove(task);
        }

        @Override
        public boolean runUiTeardown(final Runnable cleanup, final Duration timeout) {
            teardownCalls.incrementAndGet();
            try {
                if (SwingUtilities.isEventDispatchThread()) {
                    cleanup.run();
                } else {
                    SwingUtilities.invokeAndWait(cleanup);
                }
                return true;
            } catch (final Exception ex) {
                throw new RuntimeException(ex);
            }
        }

        void flushOnEdt() throws Exception {
            final List<Runnable> batch = List.copyOf(queued);
            queued.clear();
            SwingUtilities.invokeAndWait(() -> {
                for (final Runnable task : batch) {
                    task.run();
                }
            });
        }
    }

    private static final class RecordingActionRegistry implements ActionRegistry {
        final Map<String, Action> registered = new LinkedHashMap<>();
        final AtomicInteger closedCount = new AtomicInteger();

        @Override
        public Registration register(final String id, final Action action) {
            registered.put(id, action);
            return () -> {
                registered.remove(id);
                closedCount.incrementAndGet();
            };
        }

        void trigger(final String id) {
            final Action action = registered.get(id);
            assertNotNull(action, "Action not registered: " + id);
            action.handler().accept(null);
        }
    }

    private static final class RecordingMenuRegistry implements MenuRegistry {
        final List<MenuContribution> contributions = new ArrayList<>();
        final AtomicInteger closedCount = new AtomicInteger();

        @Override
        public Registration contribute(final MenuContribution contribution) {
            contributions.add(contribution);
            return closedCount::incrementAndGet;
        }
    }

    private static final class RecordingOverlaySurface implements CanvasOverlaySurface {
        private final boolean renderReady;
        final AtomicInteger setSceneCalls = new AtomicInteger();
        final AtomicInteger clearCalls = new AtomicInteger();
        final AtomicInteger closeCalls = new AtomicInteger();

        RecordingOverlaySurface(final boolean renderReady) {
            this.renderReady = renderReady;
        }

        @Override
        public OverlayContribution contribution() {
            return new OverlayContribution("test", "modeling-canvas", 1);
        }

        @Override
        public void setScene(final CanvasOverlayScene scene) {
            setSceneCalls.incrementAndGet();
            if (scene.isEmpty()) {
                clearCalls.incrementAndGet();
            }
        }

        @Override
        public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
            return () -> {};
        }

        @Override
        public boolean isRenderReady() {
            return renderReady;
        }

        @Override
        public boolean isPointerDispatchReady() {
            return false;
        }

        @Override
        public void close() {
            closeCalls.incrementAndGet();
        }
    }

    private static final class RecordingWeightService implements SkinningWeightTransferService {
        final AtomicReference<WeightCleanupRequest> lastCleanupRequest = new AtomicReference<>();

        @Override
        public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
            return new WeightTransferPreview(
                    request.sourceArtMeshId(),
                    request.targetArtMeshId(),
                    request.mode(),
                    request.geometrySpace(),
                    3,
                    0,
                    List.of(),
                    false,
                    List.of(),
                    0,
                    0,
                    0);
        }

        @Override
        public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
            return new WeightTransferApplyResult(
                    request.sourceArtMeshId(),
                    request.targetArtMeshId(),
                    request.mode(),
                    request.geometrySpace(),
                    false,
                    3,
                    0,
                    List.of(),
                    false,
                    List.of(),
                    List.of(),
                    0,
                    0);
        }

        @Override
        public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
            lastCleanupRequest.set(request);
            return new WeightCleanupResult(
                    request.artMeshId(), request.dryRun(), true, 4, 2, 3, 0, List.of("G1"), 8, 5);
        }
    }

    private static FakeDrawable drawableWithGeometry(final String id, final ArtMeshGeometry geom) {
        return new FakeDrawable(id) {
            @Override
            public ArtMeshGeometry geometry() {
                return geom;
            }
        };
    }

    private static PluginContext newContext(
            final UiScheduler scheduler,
            final ActionRegistry actions,
            final MenuRegistry menus,
            final SkinningWeightTransferService weightService,
            final SelectionSummary selectionSummary) {
        final SelectionQueryService selectionQuery = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return selectionSummary;
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return List.of();
            }
        };
        final ArtMeshGeometry geom = new ArtMeshGeometry(
                List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(0, 1, 2));
        final FakeModel model = FakeModel.create();
        model.drawables.add(drawableWithGeometry("MeshSrc", geom));
        model.drawables.add(drawableWithGeometry("MeshDst", geom));

        return newContextWithModelSupplier(scheduler, actions, menus, weightService, selectionSummary, () -> model);
    }

    private static PluginContext newContextWithModelSupplier(
            final UiScheduler scheduler,
            final ActionRegistry actions,
            final MenuRegistry menus,
            final SkinningWeightTransferService weightService,
            final SelectionSummary selectionSummary,
            final java.util.function.Supplier<CubismModel> activeModelSupplier) {
        final SelectionQueryService selectionQuery = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return selectionSummary;
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                return List.of();
            }
        };

        final CubismFacade cubism = new CubismFacade() {
            @Override
            public boolean isHostPresent() {
                return true;
            }

            @Override
            public SkinningWeightTransferService skinningWeightTransfer() {
                return weightService;
            }

            @Override
            public CubismRuntimeSnapshot runtime() {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.empty();
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                return Optional.empty();
            }

            @Override
            public Optional<ModelSnapshot> activeModel() {
                return Optional.empty();
            }

            @Override
            public CubismModelAccess model() {
                return new CubismModelAccess() {
                    @Override
                    public boolean isAvailable() {
                        return activeModelSupplier.get() != null;
                    }

                    @Override
                    public CubismModel active() {
                        return activeModelSupplier.get();
                    }
                };
            }

            @Override
            public CubismHistory history() {
                throw new UnsupportedOperationException();
            }

            @Override
            public AuthoringTransactionService authoringTransactions() {
                throw new UnsupportedOperationException();
            }
        };
        return FakePluginContext.builder()
                .uiScheduler(scheduler)
                .actions(actions)
                .menus(menus)
                .cubism(cubism)
                .selectionQuery(selectionQuery)
                .localization(FakePluginContext.passThroughLocalization())
                .build();
    }
}
