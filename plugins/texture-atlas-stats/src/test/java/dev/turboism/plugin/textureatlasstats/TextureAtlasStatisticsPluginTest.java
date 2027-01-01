package dev.turboism.plugin.textureatlasstats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import dev.turboism.sdk.cubism.model.ModelSelectionService;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemTransform;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberHandler;
import dev.turboism.sdk.event.EventSubscriberRegistrar;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskProgress;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.task.TaskSubmissionStatus;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class TextureAtlasStatisticsPluginTest {

    private static final Duration REFRESH_INTERVAL = Duration.ofSeconds(1);
    private static final String RAW_PATTERN_MARKER = "{0}";
    private static final String FIRST_LINE = "texture-atlas-stats.bar.summary[849,37]";
    private static final String CHANGED_LINE = "texture-atlas-stats.bar.summary[850,37]";

    @Test
    void enableAttachesOneLinePanelFedByTheEditorSession() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();

        assertNotNull(ui.attached);
        assertEquals(1, ui.attachCount);
        assertEquals(1, ui.liveCount);
        assertNull(scheduler.pending(), "enable must not schedule a fixed-delay polling task");
        assertEquals(
                HostViewAnchors.TEXTURE_ATLAS_EDITOR,
                ui.anchor,
                "the panel attaches to the native texture-atlas editor anchor");
        assertEquals(
                FIRST_LINE, summaryTextOf(ui.attached.lastView), "enable publishes the counts, never the raw pattern");
        final PanelView.Button openButton = buttonOf(ui.attached.lastView);
        assertEquals(TextureAtlasStatisticsPlugin.OPEN_WINDOW_BUTTON_ID, openButton.id());
        assertEquals(TextureAtlasStatisticsPlugin.OPEN_WINDOW_ACTION_ID, openButton.actionId());

        ui.attached.visible = true;
        session.whole = 850;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertEquals(CHANGED_LINE, summaryTextOf(ui.attached.lastView), "a shown panel receives the live counts");

        plugin.disable();
        assertEquals(0, ui.liveCount);
        assertNull(scheduler.pending());

        plugin.enable();
        assertEquals(2, ui.attachCount);
        assertEquals(1, ui.liveCount);
        assertEquals(CHANGED_LINE, summaryTextOf(ui.attached.lastView), "a reopened panel starts from live counts");

        plugin.shutdown();
        assertEquals(0, ui.liveCount);
    }

    @Test
    void atlasOpenedBeforeThePanelIsOnScreenIsCountedOnceTheHostViewBinds() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        session.readable = false;
        plugin.enable();

        assertEquals("", ui.attached.text, "an unreadable session renders nothing rather than the raw pattern");
        assertFalse(ui.attached.text.contains(RAW_PATTERN_MARKER));

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));

        assertEquals(
                "",
                ui.attached.text,
                "the atlas-open event arrives before the runtime binds the host view, so it reads no counts");
        assertFalse(ui.attached.text.contains(RAW_PATTERN_MARKER));

        session.readable = true;
        ui.attached.visible = true;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));

        assertEquals(
                FIRST_LINE,
                summaryTextOf(ui.attached.lastView),
                "the bind lifecycle event publishes the counts of the opened atlas");
        plugin.disable();
    }

    @Test
    void hiddenPanelIsNeverReadAndClosedPanelStopsRefreshing() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        final FakePanelHandle panel = ui.attached;
        session.reads.set(0);
        panel.dispatches.set(0);

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));

        assertEquals(0, session.reads.get(), "a panel the user cannot see must not read the host session");
        assertEquals(0, panel.dispatches.get(), "a hidden panel must not receive UI dispatches");
        assertEquals(FIRST_LINE, summaryTextOf(panel.lastView));

        panel.visible = true;
        session.whole = 850;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));

        assertEquals(
                2, session.reads.get(), "one lifecycle event reads the whole-atlas and selected-texture summaries");
        assertEquals(1, panel.dispatches.get());

        plugin.disable();
        final int readsAfterDisable = session.reads.get();
        panel.visible = true;
        plugin.refresh();

        assertEquals(
                readsAfterDisable,
                session.reads.get(),
                "a closed plugin stops refreshing even if a host label survives");
        assertEquals(1, panel.dispatches.get());
    }

    @Test
    void unchangedCountsAreNotDispatchedTwice() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        final FakePanelHandle panel = ui.attached;
        panel.dispatches.set(0);
        panel.visible = true;
        session.reads.set(0);

        plugin.refresh();
        plugin.refresh();

        assertEquals(4, session.reads.get(), "both refreshes still read the host while the panel is visible");
        assertEquals(0, panel.dispatches.get(), "an unchanged line must not re-dispatch to the UI thread");

        session.whole = 850;
        plugin.refresh();

        assertEquals(1, panel.dispatches.get(), "a changed count dispatches once more");
        assertEquals(CHANGED_LINE, summaryTextOf(panel.lastView));
        plugin.disable();
    }

    @Test
    void hiddenEventsKeepTheLastShownLine() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        final FakePanelHandle panel = ui.attached;
        session.reads.set(0);

        panel.visible = true;
        plugin.refresh();
        panel.visible = false;
        session.whole = 900;
        plugin.refresh();

        assertEquals(FIRST_LINE, summaryTextOf(panel.lastView), "a hidden panel keeps the last shown line");
        assertEquals(2, session.reads.get(), "hidden refreshes perform no host read");

        panel.visible = true;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));

        assertTrue(
                summaryTextOf(panel.lastView).endsWith("[900,37]"), "showing the panel again resumes the live counts");
        plugin.disable();
    }

    @Test
    void atlasLifecycleEventsRefreshThePanelWithoutAPluginThread() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        final FakePanelHandle panel = ui.attached;
        panel.dispatches.set(0);
        panel.visible = true;
        session.reads.set(0);
        session.whole = 850;

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, true, Optional.empty()));

        assertEquals(2, session.reads.get(), "one lifecycle event reads both summaries once");
        assertEquals(1, panel.dispatches.get(), "the changed line is dispatched once");
        assertEquals(CHANGED_LINE, summaryTextOf(panel.lastView));
        plugin.disable();
    }

    @Test
    void enableDoesNotScheduleFixedDelayPolling() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();

        assertNull(scheduler.pending(), "enable must not schedule any fixed-delay polling task");

        plugin.disable();
    }

    @Test
    void disabledPluginIgnoresAtlasLifecycleEvents() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        plugin.disable();
        final int readsAfterDisable = session.reads.get();

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, true, Optional.empty()));

        assertEquals(readsAfterDisable, session.reads.get());
    }

    @Test
    void rendersCompactFooterBarWithLaunchButtonAndCapturesFullSnapshotForStandaloneWindow() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        session.pages = List.of(new TextureAtlasEditorPage(
                0,
                "Page 0",
                1024,
                1024,
                true,
                List.of(
                        new TextureAtlasEditorItem(
                                "img-under", "Low Detail", 0, 100, 100, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 100.0, 100.0),
                        new TextureAtlasEditorItem(
                                "img-bal", "Balanced", 0, 100, 100, 120.0, 0.0, 0.0, 1.0, 120.0, 0.0, 100.0, 100.0),
                        new TextureAtlasEditorItem(
                                "img-over",
                                "High Detail",
                                0,
                                100,
                                100,
                                240.0,
                                0.0,
                                0.0,
                                2.0,
                                240.0,
                                0.0,
                                200.0,
                                200.0))));
        final CubismModel model = stubDensityModel();
        final ManualScheduler scheduler = new ManualScheduler();
        final ShellPluginContext ctx = new ShellPluginContext(session, ui, scheduler, model);
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(ctx);
        plugin.enable();

        assertNull(scheduler.pending(), "enable must never schedule polling");
        assertTrue(
                ctx.actionRegistry()
                        .find(TextureAtlasStatisticsPlugin.OPEN_WINDOW_ACTION_ID)
                        .isPresent(),
                "enable registers the standalone statistics window action");
        assertNotNull(ui.attached.lastView);
        assertTrue(ui.attached.lastView instanceof PanelView.Padded, "footer strip must be a single padded bar");
        final String summaryText = summaryTextOf(ui.attached.lastView);
        assertTrue(
                summaryText.startsWith("texture-atlas-stats.bar.summary.occupancy.vram[849,37,"),
                "footer summary includes model image counts, occupancy, and RGBA VRAM: " + summaryText);
        assertTrue(summaryText.endsWith(",4.00]"), "footer summary includes 4.00 MB VRAM: " + summaryText);
        final PanelView.Button openButton = buttonOf(ui.attached.lastView);
        assertEquals(TextureAtlasStatisticsPlugin.OPEN_WINDOW_ACTION_ID, openButton.actionId());

        final TextureAtlasStatisticsSnapshot snapshot =
                TextureAtlasStatisticsSnapshot.read(ctx.cubism(), session).orElseThrow();
        assertTrue(snapshot.available());
        assertEquals(849, snapshot.totalModelImages());
        assertEquals(37, snapshot.currentPageModelImages());
        assertEquals(1, snapshot.pages().size());
        assertTrue(snapshot.activePage().isPresent());
        assertNotNull(snapshot.densitySummary());
        assertEquals(3, snapshot.densitySummary().evaluatedCount());
        assertEquals(1, snapshot.densitySummary().underSampledCount());
        assertEquals(1, snapshot.densitySummary().overSampledCount());
        assertEquals(2, snapshot.densitySummary().outliers().size());

        // Deduplication: identical refresh does not re-dispatch
        ui.attached.dispatches.set(0);
        ui.attached.visible = true;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertEquals(0, ui.attached.dispatches.get(), "unchanged compact bar must not re-dispatch");

        plugin.disable();
        assertTrue(
                ctx.actionRegistry()
                        .find(TextureAtlasStatisticsPlugin.OPEN_WINDOW_ACTION_ID)
                        .isEmpty(),
                "disable unregisters the standalone statistics window action");
    }

    @Test
    void subscriberCatalogRegistersOnlyAfterEventAndNeverBlocksBeforeDispatch() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler));
        plugin.enable();
        ui.attached.visible = true;
        session.reads.set(0);

        final List<Class<?>> registeredTypes = new ArrayList<>();
        final List<EventSubscriberHandler<?>> handlers = new ArrayList<>();
        final TextureAtlasStatisticsPlugin__TurboismSubscriberCatalog catalog =
                new TextureAtlasStatisticsPlugin__TurboismSubscriberCatalog();
        catalog.register(plugin, new EventSubscriberRegistrar() {
            @Override
            public <T extends EventBus.TurboismEvent> void register(
                    final Class<T> eventType,
                    final EventPriority priority,
                    final int methodOrdinal,
                    final String canonicalSignature,
                    final EventSubscriberHandler<T> handler) {
                registeredTypes.add(eventType);
                handlers.add(handler);
            }
        });

        assertEquals(
                List.of(PluginConfigChangedEvent.After.class, TextureAtlasLifecycleEvent.After.class),
                registeredTypes.stream()
                        .sorted(java.util.Comparator.comparing(Class::getName))
                        .toList(),
                "plugin must register exclusively for async After events (lifecycle + config)");
        assertEquals(2, handlers.size());

        for (final Class<?> subscribedType : registeredTypes) {
            assertFalse(
                    subscribedType.isAssignableFrom(TextureAtlasLifecycleEvent.Before.class),
                    "Before (SYNCHRONOUS_OBSERVATION on EDT) must not match the subscription");
            assertFalse(
                    subscribedType.isAssignableFrom(TextureAtlasLifecycleEvent.BeforeVeto.class),
                    "BeforeVeto (SYNCHRONOUS_INTERCEPT on EDT) must not match the subscription");
            assertFalse(
                    subscribedType.isAssignableFrom(TextureAtlasLifecycleEvent.On.class),
                    "On must not match the After-only subscription");
            assertFalse(
                    subscribedType.isAssignableFrom(PluginConfigChangedEvent.Before.class),
                    "PluginConfigChangedEvent.Before must not match the After-only subscription");
        }
        assertTrue(registeredTypes.contains(TextureAtlasLifecycleEvent.After.class));
        assertTrue(registeredTypes.contains(PluginConfigChangedEvent.After.class));

        // Simulate a failed After event: must be ignored without reading the session.
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, false, Optional.empty()));
        assertEquals(0, session.reads.get(), "failed After events must not trigger refresh");

        // Simulate a successful After event: triggers refresh.
        session.whole = 850;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));
        assertEquals(2, session.reads.get(), "successful After event must refresh once");
        assertEquals(CHANGED_LINE, summaryTextOf(ui.attached.lastView));

        plugin.disable();
    }

    @Test
    void coalescesConcurrentOpenEditorAndDataModelChangedAfterEventsIntoSingleTrailingRefresh() throws Exception {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountDownLatch firstReadEntered = new CountDownLatch(1);
        final CountDownLatch releaseFirstRead = new CountDownLatch(1);
        final AtomicBoolean blockNextSummaryRead = new AtomicBoolean(false);
        final CountingSession session = new CountingSession() {
            @Override
            public Optional<TextureAtlasSummary> summary() {
                if (blockNextSummaryRead.compareAndSet(true, false)) {
                    firstReadEntered.countDown();
                    try {
                        assertTrue(releaseFirstRead.await(5, TimeUnit.SECONDS), "timed out waiting to release summary");
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                }
                return super.summary();
            }
        };
        session.pages = List.of(
                new TextureAtlasEditorPage(
                        0,
                        "Page 0",
                        1024,
                        1024,
                        true,
                        List.of(new TextureAtlasEditorItem(
                                "img-bal", "Balanced", 0, 100, 100, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 100.0, 100.0))),
                new TextureAtlasEditorPage(
                        1,
                        "Page 1",
                        1024,
                        1024,
                        false,
                        List.of(new TextureAtlasEditorItem(
                                "img-over", "High Detail", 1, 200, 200, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 400.0, 400.0))));
        final CubismModel model = stubDensityModel();
        final ManualScheduler scheduler = new ManualScheduler();
        final AtomicInteger analyzeCalls = new AtomicInteger();

        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin((m, pages) -> {
            analyzeCalls.incrementAndGet();
            return TexelDensityAnalyzer.analyze(m, pages);
        });
        plugin.init(new ShellPluginContext(session, ui, scheduler, model));
        plugin.enable();
        ui.attached.visible = true;
        session.reads.set(0);
        blockNextSummaryRead.set(true);

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final Future<?> inFlight =
                    executor.submit(() -> plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                            TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty())));
            assertTrue(firstReadEntered.await(5, TimeUnit.SECONDS), "first refresh did not start");

            // While OPEN_EDITOR refresh is in flight, fire multiple DATA_MODEL_CHANGED After events
            // with updated session state. They must return immediately and coalesce into one trailing pass.
            session.whole = 850;
            plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                    TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
            session.whole = 900;
            session.selectedPageIndex = 1;
            plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                    TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
            plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                    TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));

            releaseFirstRead.countDown();
            inFlight.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        // Exactly 2 refresh passes ran (1 in-flight OPEN_EDITOR + 1 coalesced trailing pass),
        // reading summary + selectedTexture twice each = 4 reads total.
        assertEquals(4, session.reads.get(), "burst of 3 DATA_MODEL_CHANGED events must coalesce into 1 trailing pass");
        assertEquals(0, analyzeCalls.get(), "footer-only refreshes must not run full texel density analysis");
        // Page 1 has one 200x200 item at scale 2.0 -> 160000 / 1048576 = 15.3%, 2x 1024x1024 pages = 8.00 MB
        assertEquals(
                "texture-atlas-stats.bar.summary.occupancy.vram[900,37,15.3,8.00]",
                summaryTextOf(ui.attached.lastView),
                "final view must reflect the latest session state, selected page occupancy, and total VRAM");

        plugin.disable();
    }

    @Test
    void switchingSelectedPageReusesCachedTexelDensityWhileUpdatingOccupancy() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        session.pages = List.of(
                new TextureAtlasEditorPage(
                        0,
                        "Page 0",
                        1024,
                        1024,
                        true,
                        List.of(new TextureAtlasEditorItem(
                                "img-under", "Low Detail", 0, 100, 100, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 100.0, 100.0))),
                new TextureAtlasEditorPage(
                        1,
                        "Page 1",
                        1024,
                        1024,
                        false,
                        List.of(
                                new TextureAtlasEditorItem(
                                        "img-bal", "Balanced", 1, 200, 200, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 200.0, 200.0),
                                new TextureAtlasEditorItem(
                                        "img-over",
                                        "High Detail",
                                        1,
                                        200,
                                        200,
                                        220.0,
                                        0.0,
                                        0.0,
                                        2.0,
                                        220.0,
                                        0.0,
                                        400.0,
                                        400.0))));
        final AtomicInteger drawableScans = new AtomicInteger();
        final CubismModel model = stubDensityModel("model-a", drawableScans);
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler, model));
        plugin.enable();
        ui.attached.visible = true;

        assertEquals(0, drawableScans.get(), "initial footer enable must not scan drawables eagerly");
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(1, drawableScans.get(), "opening detailed stats analyzes texel density once");
        assertTrue(plugin.hasCachedDensity());

        // Switch to page 1, back to page 0, and to page 1 again via DATA_MODEL_CHANGED After events.
        session.selectedPageIndex = 1;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        final String page1Summary = summaryTextOf(ui.attached.lastView);

        session.selectedPageIndex = 0;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        final String page0Summary = summaryTextOf(ui.attached.lastView);

        session.selectedPageIndex = 1;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        final String page1SummaryAgain = summaryTextOf(ui.attached.lastView);

        assertEquals(
                1,
                drawableScans.get(),
                "pure selectedPageIndex switches must reuse cached texel density without re-scanning drawables");
        assertEquals("texture-atlas-stats.bar.summary.occupancy.vram[849,37,1.0,8.00]", page0Summary);
        assertEquals("texture-atlas-stats.bar.summary.occupancy.vram[849,37,19.1,8.00]", page1Summary);
        assertEquals(page1Summary, page1SummaryAgain);

        plugin.disable();
    }

    @Test
    void invalidatesDensityCacheOnScaleChangeModelSwitchMutatingEventsAndDisableShutdown() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        session.pages = List.of(new TextureAtlasEditorPage(
                0,
                "Page 0",
                1024,
                1024,
                true,
                List.of(new TextureAtlasEditorItem(
                        "img-over", "High Detail", 0, 100, 100, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 100.0, 100.0))));
        final AtomicInteger drawableScans = new AtomicInteger();
        final AtomicReference<CubismModel> activeModel =
                new AtomicReference<>(stubDensityModel("model-a", drawableScans));
        final ManualScheduler scheduler = new ManualScheduler();
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler, activeModel::get));
        plugin.enable();
        ui.attached.visible = true;

        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(1, drawableScans.get());
        assertTrue(plugin.hasCachedDensity());

        // 1. Scale change in DATA_MODEL_CHANGED misses cache and recomputes.
        session.pages = List.of(new TextureAtlasEditorPage(
                0,
                "Page 0",
                1024,
                1024,
                true,
                List.of(new TextureAtlasEditorItem(
                        "img-over", "High Detail", 0, 100, 100, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 200.0, 200.0))));
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(2, drawableScans.get(), "scale change must invalidate cached density");

        // 2. Active model switch misses cache and recomputes.
        activeModel.set(stubDensityModel("model-b", drawableScans));
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty()));
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(3, drawableScans.get(), "active model switch must recompute density");

        // 3. Mutating After events (AUTO_LAYOUT, RESIZE_TEXTURE_ATLAS, REBIND_TEXTURE_ATLAS_REGION) invalidate cache.
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, true, Optional.empty()));
        assertFalse(plugin.hasCachedDensity(), "AUTO_LAYOUT After must invalidate cache");
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(4, drawableScans.get(), "AUTO_LAYOUT After must recompute on next detailed read");

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.RESIZE_TEXTURE_ATLAS, true, Optional.empty()));
        assertFalse(plugin.hasCachedDensity(), "RESIZE_TEXTURE_ATLAS After must invalidate cache");
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(5, drawableScans.get(), "RESIZE_TEXTURE_ATLAS After must recompute on next detailed read");

        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.REBIND_TEXTURE_ATLAS_REGION, true, Optional.empty()));
        assertFalse(plugin.hasCachedDensity(), "REBIND_TEXTURE_ATLAS_REGION After must invalidate cache");
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(6, drawableScans.get(), "REBIND_TEXTURE_ATLAS_REGION After must recompute on next detailed read");

        // 4. disable() clears cached density immediately.
        assertTrue(plugin.hasCachedDensity());
        plugin.disable();
        assertFalse(plugin.hasCachedDensity(), "disable() must immediately clear cached density");

        // 5. Re-enable + detailed read populates cache, and shutdown() clears it immediately.
        plugin.enable();
        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertTrue(plugin.hasCachedDensity());
        plugin.shutdown();
        assertFalse(plugin.hasCachedDensity(), "shutdown() must immediately clear cached density");
    }

    @Test
    void pluginSourceContainsNoTimerOrPollingPrimitives() throws Exception {
        final Path sourceDir = Path.of("src/main/java/dev/turboism/plugin/textureatlasstats");
        try (var stream = Files.list(sourceDir)) {
            for (final Path source :
                    stream.filter(p -> p.toString().endsWith(".java")).toList()) {
                final String text = Files.readString(source);
                assertFalse(text.contains("javax.swing.Timer"), source + " must not use Swing Timer");
                assertFalse(text.contains("java.util.Timer"), source + " must not use java.util.Timer");
                assertFalse(
                        text.contains("ScheduledExecutorService"), source + " must not use ScheduledExecutorService");
                assertFalse(text.contains("scheduleWithFixedDelay"), source + " must not use scheduleWithFixedDelay");
                assertFalse(text.contains("Thread.sleep"), source + " must not use Thread.sleep debounce");
            }
        }
    }

    @Test
    void evaluatesVramBudgetStatusesAndPersistsThresholdsViaPluginConfigStore() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        session.pages = List.of(
                new TextureAtlasEditorPage(0, "Page 0", 2048, 2048, true, List.of()),
                new TextureAtlasEditorPage(1, "Page 1", 2048, 2048, false, List.of())); // 32.0 MB total
        final ManualScheduler scheduler = new ManualScheduler();
        final InMemoryConfigRegistry configRegistry = new InMemoryConfigRegistry();
        final ShellPluginContext ctx = new ShellPluginContext(session, ui, scheduler, () -> null, configRegistry, null);
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(ctx);
        plugin.enable();
        ui.attached.visible = true;

        final TextureAtlasStatisticsSnapshot initial =
                plugin.readDetailedSnapshot().orElseThrow();
        assertEquals(32.0, initial.totalVramMegabytes(), 1e-6);
        assertEquals(List.of(16.0, 16.0), initial.pageVramMegabytes());
        assertEquals(2, initial.pageCount());
        assertEquals(
                TextureAtlasBudgetConfig.BudgetStatus.OK,
                initial.budgetEvaluation().status());
        assertTrue(summaryTextOf(ui.attached.lastView).startsWith("texture-atlas-stats.bar.summary.occupancy.vram["));

        // Lower max VRAM below 32 MB -> EXCEEDED, persisted, and footer bar switches to over-budget key.
        final AtlasWindowActions actions = plugin.createWindowActions();
        actions.updateBudget(new TextureAtlasBudgetConfig(16.0, 4, 85.0));
        assertEquals("16.00", configRegistry.get(TextureAtlasBudgetConfig.CONFIG_PATH, "MAX_VRAM_MB"));
        assertTrue(
                summaryTextOf(ui.attached.lastView).startsWith("texture-atlas-stats.bar.summary.occupancy.vram.over["),
                "exceeded budget must display over-budget footer marker: " + summaryTextOf(ui.attached.lastView));

        // Reset to defaults -> back to OK and persisted.
        actions.resetBudget();
        assertEquals(TextureAtlasBudgetConfig.DEFAULTS, plugin.currentBudgetConfig());
        assertEquals("64.00", configRegistry.get(TextureAtlasBudgetConfig.CONFIG_PATH, "MAX_VRAM_MB"));
        assertTrue(summaryTextOf(ui.attached.lastView).startsWith("texture-atlas-stats.bar.summary.occupancy.vram["));

        // External config write + PluginConfigChangedEvent.After reloads budget and re-evaluates.
        configRegistry.writeString(TextureAtlasBudgetConfig.CONFIG_PATH, "MAX_PAGES", "1");
        plugin.onPluginConfigChanged(new PluginConfigChangedEvent.After(
                "dev.turboism.plugin.texture-atlas-stats",
                TextureAtlasBudgetConfig.CONFIG_PATH,
                Optional.of("MAX_PAGES"),
                true));
        assertEquals(1, plugin.currentBudgetConfig().maxPages());
        assertTrue(
                summaryTextOf(ui.attached.lastView).startsWith("texture-atlas-stats.bar.summary.occupancy.vram.over["),
                "page count exceeding maxPages must mark over budget");

        plugin.disable();
    }

    @Test
    void windowActionsDelegateSelectPageFocusMeshAndScaleWithClamping() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final CountingSession session = new CountingSession();
        session.pages = List.of(
                new TextureAtlasEditorPage(0, "Page 0", 1024, 1024, true, List.of()),
                new TextureAtlasEditorPage(1, "Page 1", 1024, 1024, false, List.of()));
        final RecordingModelSelectionService selection = new RecordingModelSelectionService();
        final ShellPluginContext ctx = new ShellPluginContext(
                session, ui, new ManualScheduler(), () -> null, new InMemoryConfigRegistry(), selection);
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(ctx);
        plugin.enable();

        final AtlasWindowActions actions = plugin.createWindowActions();
        assertTrue(actions.isSessionAvailable());
        assertTrue(actions.isModelFocusAvailable());

        assertTrue(actions.selectPage(1));
        assertEquals(1, session.lastSelectedPage);

        assertTrue(actions.focusArtMesh("m-over"));
        assertEquals(new ModelObjectReference(ModelObjectKind.ART_MESH, "m-over"), selection.lastTarget);
        assertTrue(selection.lastFocusViewport);

        // Normal scale update preserves null x, y, rotationDegrees, targetPageIndex.
        final AtlasWindowActions.ScaleActionResult halfResult = actions.scaleModelImage("img-over", 0.5);
        assertTrue(halfResult.applied());
        assertFalse(halfResult.clamped());
        assertEquals(0.5, halfResult.appliedScale(), 1e-9);
        assertEquals(1, session.lastTransforms.size());
        final TextureAtlasItemTransform t = session.lastTransforms.get(0);
        assertEquals("img-over", t.textureId());
        assertNull(t.targetPageIndex());
        assertNull(t.x());
        assertNull(t.y());
        assertNull(t.rotationDegrees());
        assertEquals(0.5, t.scale(), 1e-9);

        // Out-of-range scale is clamped to safe bounds [0.1, 4.0].
        final AtlasWindowActions.ScaleActionResult highResult = actions.scaleModelImage("img-over", 12.0);
        assertTrue(highResult.applied());
        assertTrue(highResult.clamped());
        assertEquals(AtlasWindowActions.MAX_SAFE_SCALE, highResult.appliedScale(), 1e-9);

        final AtlasWindowActions.ScaleActionResult lowResult = actions.scaleModelImage("img-over", 0.01);
        assertTrue(lowResult.applied());
        assertTrue(lowResult.clamped());
        assertEquals(AtlasWindowActions.MIN_SAFE_SCALE, lowResult.appliedScale(), 1e-9);

        // Invalid scale fails closed without invoking session.
        final AtlasWindowActions.ScaleActionResult invalidResult = actions.scaleModelImage("img-over", Double.NaN);
        assertFalse(invalidResult.applied());
        assertTrue(invalidResult.invalidInput());

        plugin.disable();
    }

    @Test
    void scaleModelImageInvalidatesDensityCacheRefreshesFooterAndSkipsRefreshOnFailure() {
        final RecordingHostViewPanels ui = new RecordingHostViewPanels();
        final AtomicBoolean failWithZero = new AtomicBoolean(false);
        final AtomicBoolean failWithException = new AtomicBoolean(false);
        final CountingSession session = new CountingSession() {
            @Override
            public int transformItems(final List<TextureAtlasItemTransform> transforms) {
                if (failWithException.get()) {
                    throw new IllegalStateException("native transform error");
                }
                if (failWithZero.get()) {
                    return 0;
                }
                lastTransforms = List.copyOf(transforms);
                final TextureAtlasItemTransform t = transforms.get(0);
                final double nextScale = t.scale();
                final double nextDim = 100.0 * nextScale;
                pages = List.of(new TextureAtlasEditorPage(
                        0,
                        "Page 0",
                        1024,
                        1024,
                        true,
                        List.of(
                                new TextureAtlasEditorItem(
                                        "img-under",
                                        "Low Detail",
                                        0,
                                        100,
                                        100,
                                        0.0,
                                        0.0,
                                        0.0,
                                        1.0,
                                        0.0,
                                        0.0,
                                        100.0,
                                        100.0),
                                new TextureAtlasEditorItem(
                                        "img-bal",
                                        "Balanced",
                                        0,
                                        100,
                                        100,
                                        120.0,
                                        0.0,
                                        0.0,
                                        1.0,
                                        120.0,
                                        0.0,
                                        100.0,
                                        100.0),
                                new TextureAtlasEditorItem(
                                        "img-over",
                                        "High Detail",
                                        0,
                                        100,
                                        100,
                                        240.0,
                                        0.0,
                                        0.0,
                                        nextScale,
                                        240.0,
                                        0.0,
                                        nextDim,
                                        nextDim))));
                return 1;
            }
        };
        session.pages = List.of(new TextureAtlasEditorPage(
                0,
                "Page 0",
                1024,
                1024,
                true,
                List.of(
                        new TextureAtlasEditorItem(
                                "img-under", "Low Detail", 0, 100, 100, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 100.0, 100.0),
                        new TextureAtlasEditorItem(
                                "img-bal", "Balanced", 0, 100, 100, 120.0, 0.0, 0.0, 1.0, 120.0, 0.0, 100.0, 100.0),
                        new TextureAtlasEditorItem(
                                "img-over",
                                "High Detail",
                                0,
                                100,
                                100,
                                240.0,
                                0.0,
                                0.0,
                                2.0,
                                240.0,
                                0.0,
                                200.0,
                                200.0))));

        final AtomicInteger drawableScans = new AtomicInteger();
        final CubismModel model = stubDensityModel("model-scale", drawableScans);
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, new ManualScheduler(), model));
        plugin.enable();
        ui.attached.visible = true;

        assertTrue(plugin.readDetailedSnapshot().isPresent());
        assertEquals(1, drawableScans.get());
        final String beforeBar = summaryTextOf(ui.attached.lastView);
        ui.attached.dispatches.set(0);

        final AtlasWindowActions actions = plugin.createWindowActions();
        final AtlasWindowActions.ScaleActionResult applied = actions.scaleModelImage("img-over", 1.0);
        assertTrue(applied.applied());
        assertEquals(2, drawableScans.get(), "successful scaleModelImage must invalidate density cache and recompute");
        assertEquals(1, ui.attached.dispatches.get(), "successful scaleModelImage must refresh visible footer bar");
        final String afterBar = summaryTextOf(ui.attached.lastView);
        assertFalse(beforeBar.equals(afterBar), "footer bar occupancy must reflect the updated scale");
        final TextureAtlasStatisticsSnapshot refreshed =
                plugin.readDetailedSnapshot().orElseThrow();
        final double updatedScale = refreshed.densitySummary().entries().stream()
                .filter(e -> "img-over".equals(e.modelImageId()))
                .findFirst()
                .orElseThrow()
                .atlasScale();
        assertEquals(1.0, updatedScale, 1e-6);

        // When transformItems returns 0, no refresh or cache invalidation occurs.
        failWithZero.set(true);
        ui.attached.dispatches.set(0);
        final AtlasWindowActions.ScaleActionResult zeroResult = actions.scaleModelImage("img-over", 0.5);
        assertFalse(zeroResult.applied());
        assertEquals(2, drawableScans.get(), "transformItems returning 0 must not trigger refresh");
        assertEquals(0, ui.attached.dispatches.get());

        // When transformItems throws RuntimeException, no refresh occurs.
        failWithZero.set(false);
        failWithException.set(true);
        final AtlasWindowActions.ScaleActionResult errorResult = actions.scaleModelImage("img-over", 0.5);
        assertFalse(errorResult.applied());
        assertEquals(2, drawableScans.get(), "transformItems throwing must not trigger refresh");
        assertEquals(0, ui.attached.dispatches.get());

        plugin.disable();
    }

    @Test
    void budgetEvaluationComputesIndependentVramStatus() {
        final TextureAtlasEditorPage highOccSmallPage = new TextureAtlasEditorPage(
                0,
                "Page 0",
                1024,
                1024,
                true,
                List.of(new TextureAtlasEditorItem(
                        "img-big", "Big", 0, 960, 960, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 960.0, 960.0)));
        final TextureAtlasEditorPage secondSmallPage =
                new TextureAtlasEditorPage(1, "Page 1", 1024, 1024, false, List.of());

        // Page count exceeded (2 > 1) while VRAM (8 MB) is well below 64 MB -> overall EXCEEDED, vramStatus OK.
        final TextureAtlasBudgetConfig.BudgetEvaluation pageExceeded =
                new TextureAtlasBudgetConfig(64.0, 1, 95.0).evaluate(List.of(highOccSmallPage, secondSmallPage));
        assertTrue(pageExceeded.pageCountExceeded());
        assertFalse(pageExceeded.vramExceeded());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.EXCEEDED, pageExceeded.status());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.OK, pageExceeded.vramStatus());

        // Single-page occupancy warning (87.9% >= 85%) while VRAM (4 MB) is well below 64 MB -> overall WARNING,
        // vramStatus OK.
        final TextureAtlasBudgetConfig.BudgetEvaluation occWarning =
                new TextureAtlasBudgetConfig(64.0, 4, 85.0).evaluate(List.of(highOccSmallPage));
        assertTrue(occWarning.pageOccupancyWarning());
        assertFalse(occWarning.vramExceeded());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.WARNING, occWarning.status());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.OK, occWarning.vramStatus());

        // Both near VRAM limit (4 MB / 4.5 MB >= 85%) and occupancy warning -> both WARNING.
        final TextureAtlasBudgetConfig.BudgetEvaluation vramNearAndOcc =
                new TextureAtlasBudgetConfig(4.5, 4, 85.0).evaluate(List.of(highOccSmallPage));
        assertTrue(vramNearAndOcc.pageOccupancyWarning());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.WARNING, vramNearAndOcc.vramStatus());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.WARNING, vramNearAndOcc.status());

        // VRAM exceeded -> vramStatus EXCEEDED.
        final TextureAtlasBudgetConfig.BudgetEvaluation vramOver =
                new TextureAtlasBudgetConfig(2.0, 4, 85.0).evaluate(List.of(highOccSmallPage));
        assertTrue(vramOver.vramExceeded());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.EXCEEDED, vramOver.vramStatus());
        assertEquals(TextureAtlasBudgetConfig.BudgetStatus.EXCEEDED, vramOver.status());
    }

    @Test
    void i18nBundlesAndBaselineKeysHaveIdenticalKeySets() throws Exception {
        final Path i18nDir = Path.of("src/main/resources/META-INF/turboism/i18n");
        final java.util.Set<String> baseline = Files.readAllLines(i18nDir.resolve("baseline-keys.txt")).stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        for (final String file : List.of(
                "messages.properties",
                "messages_en.properties",
                "messages_ja.properties",
                "messages_ko.properties",
                "messages_zh_Hans.properties",
                "messages_zh_Hant.properties")) {
            final java.util.Properties props = new java.util.Properties();
            try (var reader = Files.newBufferedReader(i18nDir.resolve(file), java.nio.charset.StandardCharsets.UTF_8)) {
                props.load(reader);
            }
            final java.util.Set<String> keys = new java.util.TreeSet<>(props.stringPropertyNames());
            assertEquals(baseline, keys, "Key set mismatch in " + file);
        }
    }

    private static CubismModel stubDensityModel() {
        return stubDensityModel("model", null);
    }

    private static CubismModel stubDensityModel(final String modelId, final AtomicInteger drawableScans) {
        final Drawable under =
                stubDrawable("m-under", "Low Detail", new float[] {0, 0, 100, 0, 100, 100, 0, 100}, new float[] {
                    0, 0, 0.25f, 0, 0.25f, 0.25f, 0, 0.25f
                });
        final Drawable balanced =
                stubDrawable("m-bal", "Balanced", new float[] {0, 0, 100, 0, 100, 100, 0, 100}, new float[] {
                    0, 0, 1.0f, 0, 1.0f, 1.0f, 0, 1.0f
                });
        final Drawable over =
                stubDrawable("m-over", "High Detail", new float[] {0, 0, 50, 0, 50, 50, 0, 50}, new float[] {
                    0, 0, 1.0f, 0, 1.0f, 1.0f, 0, 1.0f
                });
        final List<Drawable> all = List.of(under, balanced, over);
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (p, m, a) -> switch (m.getName()) {
                    case "all" -> {
                        if (drawableScans != null) {
                            drawableScans.incrementAndGet();
                        }
                        yield all;
                    }
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        final ModelImageGroup group = (ModelImageGroup) Proxy.newProxyInstance(
                ModelImageGroup.class.getClassLoader(),
                new Class<?>[] {ModelImageGroup.class},
                (p, m, a) -> switch (m.getName()) {
                    case "modelImages" ->
                        List.of(
                                stubModelImage("img-under", 100, 100),
                                stubModelImage("img-bal", 100, 100),
                                stubModelImage("img-over", 100, 100));
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        final ModelTextures textures = (ModelTextures) Proxy.newProxyInstance(
                ModelTextures.class.getClassLoader(),
                new Class<?>[] {ModelTextures.class},
                (p, m, a) -> switch (m.getName()) {
                    case "modelImageGroups" -> List.of(group);
                    case "textureAtlases" -> List.of();
                    case "relations" ->
                        new dev.turboism.sdk.cubism.model.TextureRelationsSnapshot(
                                dev.turboism.sdk.cubism.model.TextureRelationsSnapshot.Availability.AVAILABLE,
                                "model",
                                1L,
                                1L,
                                List.of(),
                                List.of(),
                                List.of(),
                                List.of(
                                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs(
                                                new ArtMeshId("m-under"),
                                                List.of(dev.turboism.sdk.cubism.model.TextureInputBinding.modelImage(
                                                        new ModelImageId("img-under"),
                                                        dev.turboism.sdk.cubism.model.TextureInputBinding
                                                                .ResolutionState.RESOLVED)),
                                                OptionalInt.of(0)),
                                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs(
                                                new ArtMeshId("m-bal"),
                                                List.of(dev.turboism.sdk.cubism.model.TextureInputBinding.modelImage(
                                                        new ModelImageId("img-bal"),
                                                        dev.turboism.sdk.cubism.model.TextureInputBinding
                                                                .ResolutionState.RESOLVED)),
                                                OptionalInt.of(0)),
                                        new dev.turboism.sdk.cubism.model.ArtMeshTextureInputs(
                                                new ArtMeshId("m-over"),
                                                List.of(dev.turboism.sdk.cubism.model.TextureInputBinding.modelImage(
                                                        new ModelImageId("img-over"),
                                                        dev.turboism.sdk.cubism.model.TextureInputBinding
                                                                .ResolutionState.RESOLVED)),
                                                OptionalInt.of(0))));
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id" -> new ModelId(modelId);
                    case "drawables" -> drawables;
                    case "textures" -> textures;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static ModelImageEntry stubModelImage(final String id, final int width, final int height) {
        return (ModelImageEntry) Proxy.newProxyInstance(
                ModelImageEntry.class.getClassLoader(),
                new Class<?>[] {ModelImageEntry.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id" -> new ModelImageId(id);
                    case "name" -> id;
                    case "width" -> width;
                    case "height" -> height;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static Drawable stubDrawable(
            final String id, final String name, final float[] positions, final float[] uvs) {
        final int[] indices = {0, 1, 2, 0, 2, 3};
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (p, m, a) -> switch (m.getName()) {
                    case "id" -> new ArtMeshId(id);
                    case "name" -> name;
                    case "vertexPositions" -> floatSeq(positions);
                    case "vertexUvs" -> floatSeq(uvs);
                    case "indices" -> intSeq(indices);
                    case "textureIndex" -> -1;
                    case "blendMode" -> BlendMode.NORMAL;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
    }

    private static FloatSequence floatSeq(final float[] values) {
        return new FloatSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public float get(final int index) {
                return values[index];
            }
        };
    }

    private static IntSequence intSeq(final int[] values) {
        return new IntSequence() {
            @Override
            public int size() {
                return values.length;
            }

            @Override
            public int get(final int index) {
                return values[index];
            }
        };
    }

    private static class CountingSession implements TextureAtlasEditorSession {
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean readable = true;
        volatile int whole = 849;
        volatile List<TextureAtlasEditorPage> pages = List.of();
        volatile int selectedPageIndex = 0;
        volatile int lastSelectedPage = -1;
        volatile List<TextureAtlasItemTransform> lastTransforms = List.of();

        @Override
        public Optional<TextureAtlasSummary> summary() {
            reads.incrementAndGet();
            return readable ? Optional.of(new TextureAtlasSummary(whole, 6, List.of())) : Optional.empty();
        }

        @Override
        public Optional<TextureAtlasSummary> selectedTexture() {
            reads.incrementAndGet();
            return readable ? Optional.of(new TextureAtlasSummary(37, 1, List.of())) : Optional.empty();
        }

        @Override
        public List<TextureAtlasEditorPage> pages() {
            return pages;
        }

        @Override
        public int selectedPageIndex() {
            return pages.isEmpty() ? -1 : selectedPageIndex;
        }

        @Override
        public boolean selectPage(final int pageIndex) {
            if (pageIndex < 0 || pageIndex >= pages.size()) {
                return false;
            }
            selectedPageIndex = pageIndex;
            lastSelectedPage = pageIndex;
            return true;
        }

        @Override
        public int transformItems(final List<TextureAtlasItemTransform> transforms) {
            lastTransforms = List.copyOf(transforms);
            return transforms.size();
        }
    }

    private static final class RecordingModelSelectionService implements ModelSelectionService {
        volatile ModelObjectReference lastTarget;
        volatile boolean lastFocusViewport;

        @Override
        public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
            lastTarget = target;
            lastFocusViewport = focusViewport;
            return focusViewport ? ModelSelectionResult.selectedAndFocused() : ModelSelectionResult.selected();
        }

        @Override
        public ModelSelectionResult selectParameter(final ParameterId parameterId) {
            return ModelSelectionResult.unavailable("unused");
        }
    }

    private static final class InMemoryConfigRegistry implements PluginConfigRegistry {
        private final java.util.Map<String, java.util.Map<String, String>> docs =
                new java.util.concurrent.ConcurrentHashMap<>();

        String get(final String path, final String key) {
            return docs.getOrDefault(path, java.util.Map.of()).get(key);
        }

        @Override
        public dev.turboism.sdk.plugin.Registration readScope(final String documentPath) {
            return () -> {};
        }

        @Override
        public dev.turboism.sdk.plugin.Registration writeScope(final String documentPath) {
            return () -> {};
        }

        @Override
        public Optional<String> readString(final String documentPath, final String key) {
            return Optional.ofNullable(
                    docs.getOrDefault(documentPath, java.util.Map.of()).get(key));
        }

        @Override
        public void writeString(final String documentPath, final String key, final String value) {
            docs.computeIfAbsent(documentPath, ignored -> new java.util.concurrent.ConcurrentHashMap<>())
                    .put(key, value);
        }
    }

    private static final class FakePanelHandle implements HostViewPanelHandle {
        final AtomicInteger dispatches = new AtomicInteger();
        volatile boolean visible;
        volatile String text;
        volatile PanelView lastView;
        volatile boolean closed;

        @Override
        public void setContent(final PanelView content) {
            if (closed) return;
            dispatches.incrementAndGet();
            lastView = content;
            if (content instanceof PanelView.Text t) {
                text = t.value();
            }
        }

        @Override
        public boolean isVisible() {
            return visible && !closed;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static final class RecordingHostViewPanels implements HostViewPanel {
        FakePanelHandle attached;
        int attachCount;
        int liveCount;
        String anchor;

        @Override
        public HostViewPanelHandle attach(final String anchor, final PanelView content, final int order) {
            attachCount++;
            liveCount++;
            this.anchor = anchor;
            attached = new FakePanelHandle();
            attached.lastView = content;
            if (content instanceof PanelView.Text t) {
                attached.text = t.value();
            }
            final FakePanelHandle panel = attached;
            return new HostViewPanelHandle() {
                @Override
                public void setContent(final PanelView next) {
                    panel.setContent(next);
                }

                @Override
                public boolean isVisible() {
                    return panel.isVisible();
                }

                @Override
                public void close() {
                    if (panel.closed) return;
                    panel.close();
                    liveCount--;
                }
            };
        }
    }

    /** Scheduler fake that records the repeating refresh and runs it only when asked. */
    private static final class ManualScheduler implements PluginTaskScheduler {
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile FixedDelayTaskRequest pending;

        FixedDelayTaskRequest pending() {
            return pending;
        }

        boolean isClosed() {
            return closed.get();
        }

        void tick() {
            final FixedDelayTaskRequest request = pending;
            if (request == null) {
                throw new AssertionError("no scheduled refresh");
            }
            try {
                request.action().run(null);
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        }

        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            throw new UnsupportedOperationException("one-shot tasks are not used by this test");
        }

        @Override
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            pending = request;
            closed.set(false);
            return new TaskSubmission(TaskSubmissionStatus.ACCEPTED, new Handle(request.id()), Optional.empty());
        }

        private final class Handle implements TaskHandle {
            private final TaskId id;
            private final CompletableFuture<TaskOutcome> completion = new CompletableFuture<>();

            private Handle(final TaskId id) {
                this.id = id;
            }

            @Override
            public TaskId id() {
                return id;
            }

            @Override
            public TaskProgress progress() {
                return new TaskProgress(0, Optional.empty());
            }

            @Override
            public boolean cancel() {
                return closed.compareAndSet(false, true);
            }

            @Override
            public CompletionStage<TaskOutcome> completion() {
                return completion;
            }

            @Override
            public void close() {
                cancel();
            }
        }
    }

    private static String summaryTextOf(final PanelView content) {
        if (content instanceof PanelView.Padded padded && padded.child() instanceof PanelView.SpaceBetween bar) {
            assertTrue(bar.left() instanceof PanelView.Text, "footer bar left child must be summary text");
            return ((PanelView.Text) bar.left()).value();
        }
        assertTrue(content instanceof PanelView.Text, "expected text or compact footer bar, got: " + content);
        return ((PanelView.Text) content).value();
    }

    private static PanelView.Button buttonOf(final PanelView content) {
        assertTrue(content instanceof PanelView.Padded, "footer bar must be wrapped in Padded");
        final PanelView child = ((PanelView.Padded) content).child();
        assertTrue(child instanceof PanelView.SpaceBetween, "footer bar must use SpaceBetween");
        final PanelView right = ((PanelView.SpaceBetween) child).right();
        assertTrue(right instanceof PanelView.Button, "footer bar right child must be a launch button");
        return (PanelView.Button) right;
    }

    /** Serves the raw catalog pattern for {@code text} and counted values for {@code format}. */
    private static PluginLocalization countedLocalization() {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ROOT;
            }

            @Override
            public String text(final String key) {
                return key + " {0},{1}";
            }

            @Override
            public String format(final String key, final Object... arguments) {
                final StringBuilder formatted = new StringBuilder(key).append('[');
                for (int index = 0; index < arguments.length; index++) {
                    if (index > 0) formatted.append(',');
                    formatted.append(arguments[index]);
                }
                return formatted.append(']').toString();
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }

    private static final class ShellPluginContext extends FakePluginContext {
        private final TextureAtlasEditorSession session;
        private final java.util.function.Supplier<CubismModel> activeCubismModel;
        private final PluginConfigRegistry configRegistry;

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks) {
            this(session, hostViewPanels, tasks, () -> null, PluginConfigRegistry.unavailable(), null);
        }

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks,
                final CubismModel activeCubismModel) {
            this(session, hostViewPanels, tasks, () -> activeCubismModel, PluginConfigRegistry.unavailable(), null);
        }

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks,
                final java.util.function.Supplier<CubismModel> activeCubismModel) {
            this(session, hostViewPanels, tasks, activeCubismModel, PluginConfigRegistry.unavailable(), null);
        }

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks,
                final java.util.function.Supplier<CubismModel> activeCubismModel,
                final PluginConfigRegistry configRegistry,
                final ModelSelectionService modelSelectionService) {
            super(buildFakeContext(hostViewPanels, tasks, modelSelectionService));
            this.session = session;
            this.activeCubismModel = activeCubismModel;
            this.configRegistry = configRegistry;
        }

        private static FakePluginContext.Builder buildFakeContext(
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks,
                final ModelSelectionService modelSelectionService) {
            final FakePluginContext.Builder builder = FakePluginContext.builder()
                    .service(HostViewPanel.class, hostViewPanels)
                    .tasks(tasks);
            if (modelSelectionService != null) {
                builder.service(ModelSelectionService.class, modelSelectionService);
            }
            return builder;
        }

        @Override
        public PluginConfigRegistry config() {
            return configRegistry;
        }

        @Override
        public CubismFacade cubism() {
            return new CubismFacade() {
                @Override
                public CubismRuntimeSnapshot runtime() {
                    throw unused();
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
                    return activeCubismModel::get;
                }

                @Override
                public boolean isHostPresent() {
                    return false;
                }

                @Override
                public TextureAtlasLayoutService textureAtlasLayouts() {
                    throw unused();
                }

                @Override
                public TextureAtlasEditorSession textureAtlasEditorSession() {
                    return session;
                }
            };
        }

        @Override
        public PluginLocalization localization() {
            return countedLocalization();
        }

        private static UnsupportedOperationException unused() {
            return new UnsupportedOperationException("not used by this test");
        }
    }
}
