package dev.turboism.plugin.textureatlasstats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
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
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class TextureAtlasStatisticsPluginTest {

    private static final Duration REFRESH_INTERVAL = Duration.ofSeconds(1);
    private static final String RAW_PATTERN_MARKER = "{0}";
    private static final String FIRST_LINE = "texture-atlas-stats.line[849,37]";
    private static final String CHANGED_LINE = "texture-atlas-stats.line[850,37]";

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
        assertEquals(FIRST_LINE, ui.attached.text, "enable publishes the counts, never the raw pattern");

        ui.attached.visible = true;
        session.whole = 850;
        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED));
        assertEquals(CHANGED_LINE, ui.attached.text, "a shown panel receives the live counts");

        plugin.disable();
        assertEquals(0, ui.liveCount);
        assertNull(scheduler.pending());

        plugin.enable();
        assertEquals(2, ui.attachCount);
        assertEquals(1, ui.liveCount);
        assertEquals(CHANGED_LINE, ui.attached.text, "a reopened panel starts from live counts");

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

        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR));

        assertEquals(
                "",
                ui.attached.text,
                "the atlas-open event arrives before the runtime binds the host view, so it reads no counts");
        assertFalse(ui.attached.text.contains(RAW_PATTERN_MARKER));

        session.readable = true;
        ui.attached.visible = true;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));

        assertEquals(FIRST_LINE, ui.attached.text, "the bind lifecycle event publishes the counts of the opened atlas");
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

        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED));

        assertEquals(0, session.reads.get(), "a panel the user cannot see must not read the host session");
        assertEquals(0, panel.dispatches.get(), "a hidden panel must not receive UI dispatches");
        assertEquals(FIRST_LINE, panel.text);

        panel.visible = true;
        session.whole = 850;
        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED));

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
        assertEquals(CHANGED_LINE, panel.text);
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

        assertEquals(FIRST_LINE, panel.text, "a hidden panel keeps the last shown line");
        assertEquals(2, session.reads.get(), "hidden refreshes perform no host read");

        panel.visible = true;
        plugin.onTextureAtlasLifecycle(new TextureAtlasLifecycleEvent.After(
                TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty()));

        assertTrue(panel.text.endsWith("[900,37]"), "showing the panel again resumes the live counts");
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

        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT));

        assertEquals(2, session.reads.get(), "one lifecycle event reads both summaries once");
        assertEquals(1, panel.dispatches.get(), "the changed line is dispatched once");
        assertEquals(CHANGED_LINE, panel.text);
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

        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT));

        assertEquals(readsAfterDisable, session.reads.get());
    }

    @Test
    void rendersOccupancyTexelDensitySummaryAndCollapsibleOutliersSortedByDeviation() {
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
        final TextureAtlasStatisticsPlugin plugin = new TextureAtlasStatisticsPlugin();
        plugin.init(new ShellPluginContext(session, ui, scheduler, model));
        plugin.enable();

        assertNull(scheduler.pending(), "enable must never schedule polling");
        assertNotNull(ui.attached.lastView);
        assertTrue(ui.attached.lastView instanceof PanelView.Column, "rich view must be a Column");
        final PanelView.Column column = (PanelView.Column) ui.attached.lastView;
        assertEquals(3, column.children().size(), "column has header row, density summary, and outlier section");

        assertTrue(column.children().get(0) instanceof PanelView.Row);
        final PanelView.Row headerRow = (PanelView.Row) column.children().get(0);
        assertEquals(2, headerRow.children().size());
        assertEquals(FIRST_LINE, ((PanelView.Text) headerRow.children().get(0)).value());
        assertTrue(
                ((PanelView.Text) headerRow.children().get(1)).value().startsWith("texture-atlas-stats.occupancy["),
                "header row includes occupancy percentage");

        final String densityText = ((PanelView.Text) column.children().get(1)).value();
        assertTrue(
                densityText.startsWith("texture-atlas-stats.density.summary["),
                "second row shows texel density summary: " + densityText);
        // Under = 0.25, Balanced = 1.00, Over = 4.00 -> under=1, over=1
        assertTrue(densityText.endsWith(",1,1]"), "expected under=1, over=1 in " + densityText);

        assertTrue(column.children().get(2) instanceof PanelView.CollapsibleSection);
        final PanelView.CollapsibleSection section =
                (PanelView.CollapsibleSection) column.children().get(2);
        assertEquals("texture-atlas-stats.outliers.title[2]", section.title());
        assertFalse(section.expandedByDefault());
        assertEquals(1, section.children().size());
        assertTrue(section.children().get(0) instanceof PanelView.Scroll);
        final PanelView.Scroll scroll = (PanelView.Scroll) section.children().get(0);
        final PanelView.Column outlierColumn = (PanelView.Column) scroll.child();
        assertEquals(2, outlierColumn.children().size());

        // Deduplication: identical refresh does not re-dispatch
        ui.attached.dispatches.set(0);
        ui.attached.visible = true;
        plugin.onTextureAtlasLifecycle(
                new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED));
        assertEquals(0, ui.attached.dispatches.get(), "unchanged rich view must not re-dispatch");

        plugin.disable();
    }

    @Test
    void pluginSourceContainsNoTimerOrPollingPrimitives() throws Exception {
        final Path source =
                Path.of("src/main/java/dev/turboism/plugin/textureatlasstats/TextureAtlasStatisticsPlugin.java");
        final String text = Files.readString(source);
        assertFalse(text.contains("javax.swing.Timer"), "plugin must not use Swing Timer");
        assertFalse(text.contains("java.util.Timer"), "plugin must not use java.util.Timer");
        assertFalse(text.contains("ScheduledExecutorService"), "plugin must not use ScheduledExecutorService");
        assertFalse(text.contains("scheduleWithFixedDelay"), "plugin must not use scheduleWithFixedDelay");
    }

    private static CubismModel stubDensityModel() {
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
                    case "all" -> all;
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
                    case "id" -> new ModelId("model");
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

    private static final class CountingSession implements TextureAtlasEditorSession {
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean readable = true;
        volatile int whole = 849;
        volatile List<TextureAtlasEditorPage> pages = List.of();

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
            return pages.isEmpty() ? -1 : 0;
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

    /** The plugin contributes one text line; the fake renders it at the same granularity. */
    private static String lineOf(final PanelView content) {
        assertTrue(content instanceof PanelView.Text, "the statistics panel contributes one text line");
        return ((PanelView.Text) content).value();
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
        private final CubismModel activeCubismModel;

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks) {
            this(session, hostViewPanels, tasks, null);
        }

        private ShellPluginContext(
                final TextureAtlasEditorSession session,
                final HostViewPanel hostViewPanels,
                final PluginTaskScheduler tasks,
                final CubismModel activeCubismModel) {
            super(FakePluginContext.builder()
                    .service(HostViewPanel.class, hostViewPanels)
                    .tasks(tasks));
            this.session = session;
            this.activeCubismModel = activeCubismModel;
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
                    return () -> activeCubismModel;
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
