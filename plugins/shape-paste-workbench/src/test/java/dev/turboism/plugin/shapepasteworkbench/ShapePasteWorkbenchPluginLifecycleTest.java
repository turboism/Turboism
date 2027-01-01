package dev.turboism.plugin.shapepasteworkbench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.shapepasteworkbench.ui.ShapePasteWorkbenchDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyEntry;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ShapePasteWorkbenchPlugin} zero-polling static guarantees, 5-locale i18n
 * completeness, 21-version {@code cubism-versions.json} declaration, lifecycle/generation
 * fencing, {@link UiScheduler#runUiTeardown} disposal, session release, event-driven stale
 * invalidation, and Command Palette quick actions.
 */
final class ShapePasteWorkbenchPluginLifecycleTest {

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
    void cubismVersionsJsonDeclaresAll21ReviewedVersions() throws IOException {
        final String json;
        try (InputStream in =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/cubism-versions.json")) {
            assertNotNull(in, "cubism-versions.json must be present");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        final List<String> expectedVersions = List.of(
                "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
                "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04",
                "5.3.05");
        for (final String version : expectedVersions) {
            assertTrue(json.contains("\"" + version + "\""), "cubism-versions.json must declare " + version);
        }
    }

    @Test
    void lifecycleGuardsStaleOpenCallsTeardownAndReleasesSession() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing dialog lifecycle test requires Xvfb display");

        final QueuedUiScheduler scheduler = new QueuedUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final RecordingShapeCopyPasteService shapeService = new RecordingShapeCopyPasteService("5.3.05");
        final SelectionSummary selection = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.of(new ModelObjectId("ArtMesh_L")),
                List.of(),
                List.of(new ArtMeshId("ArtMesh_L")),
                List.of(),
                List.of(new ModelObjectId("ArtMesh_L")));
        final PluginContext ctx = newContext(scheduler, actions, menus, shapeService, selection);

        final ShapePasteWorkbenchPlugin plugin = new ShapePasteWorkbenchPlugin();
        plugin.init(ctx);
        plugin.enable();

        assertEquals(4, actions.registered.size(), "All 4 actions should be registered");
        assertEquals(4, menus.contributions.size(), "All 4 menu items should be contributed");

        // Trigger open -> queued on UI scheduler
        actions.trigger(ShapePasteWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID);
        assertEquals(1, scheduler.queued.size());

        // Disable BEFORE queued open executes -> stale generation must reject open
        plugin.disable();
        assertEquals(4, actions.closedCount.get(), "All action registrations must be closed");
        assertEquals(4, menus.closedCount.get(), "All menu registrations must be closed");

        scheduler.flushOnEdt();
        assertNull(plugin.activeDialogForTest(), "Stale queued open must not create a dialog after disable");

        // Re-enable, open dialog, capture session, then verify disable() disposes via runUiTeardown & releases session
        plugin.enable();
        actions.trigger(ShapePasteWorkbenchPlugin.OPEN_WORKBENCH_ACTION_ID);
        scheduler.flushOnEdt();
        final ShapePasteWorkbenchDialog dialog = plugin.activeDialogForTest();
        assertNotNull(dialog, "Dialog should open after re-enable");
        assertTrue(dialog.isDisplayable());

        // Capture a session via quick action
        actions.trigger(ShapePasteWorkbenchPlugin.CAPTURE_SELECTION_ACTION_ID);
        scheduler.flushOnEdt();
        assertTrue(plugin.sessionManagerForTest().activeSession().isPresent());

        // Trigger external events -> dialog becomes stale
        plugin.onHistoryAfter(new HistoryLifecycleEvent.After(HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        plugin.onModelObjectAfter(new ModelObjectLifecycleEvent.After(
                ModelObjectLifecycleEvent.Operation.CREATE,
                ModelObjectKind.ART_MESH,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                true,
                Optional.empty()));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        plugin.onShapeCopyPasteAfter(new ShapeCopyPasteLifecycleEvent.After(
                ShapeCopyPasteLifecycleEvent.Operation.BLEND_PASTE, Optional.empty(), false));
        scheduler.flushOnEdt();
        assertTrue(dialog.isModelStale());

        // Document switch releases active session
        plugin.onProjectDocumentAfter(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("doc-2"),
                Optional.of(DocumentKind.MODEL)));
        assertTrue(plugin.sessionManagerForTest().activeSession().isEmpty());
        assertEquals(1, shapeService.releaseCalls.get());

        // Disable disposes dialog via runUiTeardown
        plugin.disable();
        assertEquals(1, scheduler.teardownCalls.get(), "Dialog must be disposed via cached UiScheduler.runUiTeardown");
        assertNull(plugin.activeDialogForTest());

        plugin.shutdown();
    }

    @Test
    void quickActionsCaptureAndApplyPresetsHeadlessly() {
        final FakeDirectUiScheduler scheduler = new FakeDirectUiScheduler();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final RecordingMenuRegistry menus = new RecordingMenuRegistry();
        final RecordingShapeCopyPasteService shapeService = new RecordingShapeCopyPasteService("5.3.05");
        final SelectionSummary selection = new SelectionSummary(
                Optional.empty(),
                Optional.empty(),
                Optional.of(new ModelObjectId("ArtMesh_L")),
                List.of(),
                List.of(new ArtMeshId("ArtMesh_L")),
                List.of(),
                List.of(new ModelObjectId("ArtMesh_L")));
        final PluginContext ctx = newContext(scheduler, actions, menus, shapeService, selection);

        final ShapePasteWorkbenchPlugin plugin = new ShapePasteWorkbenchPlugin();
        plugin.init(ctx);
        plugin.enable();

        actions.trigger(ShapePasteWorkbenchPlugin.CAPTURE_SELECTION_ACTION_ID);
        assertEquals(1, shapeService.copyCalls.get());
        assertTrue(plugin.sessionManagerForTest().activeSession().isPresent());

        actions.trigger(ShapePasteWorkbenchPlugin.APPLY_LAST_PRESET_ACTION_ID);
        assertEquals(1, shapeService.blendPasteCalls.size());
        assertFalse(shapeService.blendPasteCalls.get(0).mirrorConfig().enabled());

        actions.trigger(ShapePasteWorkbenchPlugin.APPLY_MIRROR_POSITIONS_ACTION_ID);
        assertEquals(2, shapeService.blendPasteCalls.size());
        assertTrue(shapeService.blendPasteCalls.get(1).mirrorConfig().enabled());

        plugin.shutdown();
        assertEquals(1, shapeService.releaseCalls.get(), "Shutdown must release active session");
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        try (InputStream in =
                ShapePasteWorkbenchPluginLifecycleTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing resource " + path);
            final Properties props = new Properties();
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return props;
        }
    }

    private static PluginContext newContext(
            final UiScheduler scheduler,
            final ActionRegistry actions,
            final MenuRegistry menus,
            final ShapeCopyPasteService shapeService,
            final SelectionSummary selection) {
        final FakeModel model = FakeModel.create();
        model.drawables.add(new FakeDrawable("ArtMesh_L", "Eye Left"));
        model.drawables.add(new FakeDrawable("ArtMesh_R", "Eye Right"));

        final SelectionQueryService selectionQuery = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() {
                return selection;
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
            public ShapeCopyPasteService shapeCopyPaste() {
                return shapeService;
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
                        return true;
                    }

                    @Override
                    public CubismModel active() {
                        return model;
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

    private static final class QueuedUiScheduler implements UiScheduler {

        private final List<Runnable> queued = new ArrayList<>();
        private final AtomicInteger teardownCalls = new AtomicInteger();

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

        private void flushOnEdt() throws Exception {
            final List<Runnable> batch = List.copyOf(queued);
            queued.clear();
            if (batch.isEmpty()) {
                return;
            }
            SwingUtilities.invokeAndWait(() -> {
                for (final Runnable task : batch) {
                    task.run();
                }
            });
        }
    }

    private static final class RecordingActionRegistry implements ActionRegistry {

        private final Map<String, Action> registered = new LinkedHashMap<>();
        private final AtomicInteger closedCount = new AtomicInteger();

        @Override
        public Registration register(final String actionId, final Action action) {
            registered.put(actionId, action);
            return () -> {
                registered.remove(actionId);
                closedCount.incrementAndGet();
            };
        }

        private void trigger(final String actionId) {
            final Action action = registered.get(actionId);
            assertNotNull(action, "Action must be registered: " + actionId);
            action.handler().accept(null);
        }
    }

    private static final class RecordingMenuRegistry implements MenuRegistry {

        private final List<MenuContribution> contributions = new ArrayList<>();
        private final AtomicInteger closedCount = new AtomicInteger();

        @Override
        public Registration contribute(final MenuContribution contribution) {
            contributions.add(contribution);
            return closedCount::incrementAndGet;
        }
    }

    private static final class RecordingShapeCopyPasteService implements ShapeCopyPasteService {

        private final String version;
        private final AtomicInteger copyCalls = new AtomicInteger();
        private final AtomicInteger releaseCalls = new AtomicInteger();
        private final List<ShapeBlendPasteRequest> blendPasteCalls = new ArrayList<>();
        private PasteBlendSettingsSnapshot settings;

        private RecordingShapeCopyPasteService(final String version) {
            this.version = version;
            this.settings = new PasteBlendSettingsSnapshot(true, 1.0f, true, version);
        }

        @Override
        public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
            final int id = copyCalls.incrementAndGet();
            final List<ShapeCopyEntry> entries = objectIds.stream()
                    .map(oid -> new ShapeCopyEntry(oid, ShapeObjectKind.ART_MESH, 16, 0))
                    .toList();
            return new ShapeCopySnapshot("session-" + id, entries, version);
        }

        @Override
        public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
            blendPasteCalls.add(request);
            return new ShapeCopyPasteResult(
                    Status.EXECUTED,
                    request.targetObjectIds(),
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    "Paste Shape",
                    "");
        }

        @Override
        public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
            return new ShapeCopyPasteResult(
                    Status.UNSUPPORTED_VERSION, List.of(), request.blendWeight(), request.overwriteKeyform(), "", "");
        }

        @Override
        public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
            return new ShapeCopyPasteResult(Status.UNSUPPORTED_VERSION, List.of(), 1.0f, true, "", "");
        }

        @Override
        public PasteBlendSettingsSnapshot pasteBlendSettings() {
            return settings;
        }

        @Override
        public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                final boolean overwriteKeyform, final float blendWeight) {
            settings = new PasteBlendSettingsSnapshot(overwriteKeyform, blendWeight, true, version);
            return settings;
        }

        @Override
        public boolean releaseSession(final String sessionId) {
            releaseCalls.incrementAndGet();
            return true;
        }
    }
}
