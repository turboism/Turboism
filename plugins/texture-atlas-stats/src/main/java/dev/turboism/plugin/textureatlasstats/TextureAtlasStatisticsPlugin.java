package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImageRelation;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Contributes a compact summary strip with a launch button into the native texture-atlas editor
 * window and opens a standalone statistics window for page occupancy and texel density diagnostics.
 *
 * <p>Asynchronous {@link TextureAtlasLifecycleEvent.After} observations drive a single-flight
 * coalescing refresh loop without periodic polling. Footer refreshes read only lightweight counts
 * and occupancy; full texel density analysis runs lazily when the standalone window is open and is
 * cached by model identity, texture-relations signature, and atlas scale map.</p>
 */
public final class TextureAtlasStatisticsPlugin implements TurboismPlugin {

    static final String OPEN_WINDOW_ACTION_ID = "texture-atlas-stats.open-window";
    static final String OPEN_WINDOW_BUTTON_ID = "texture-atlas-stats.open-window.button";

    private static final int PANEL_ORDER = 0;
    private static final int BAR_PADDING_VERTICAL = 3;
    private static final int BAR_PADDING_HORIZONTAL = 6;
    private static final double PERCENT_SCALE = 100.0;
    private static final String ONE_DECIMAL_FORMAT = "%.1f";
    private static final String NO_LINE = "";
    private static final long FNV1A_64_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV1A_64_PRIME = 0x100000001b3L;

    private static final String BAR_SUMMARY_KEY = "texture-atlas-stats.bar.summary";
    private static final String BAR_SUMMARY_OCCUPANCY_KEY = "texture-atlas-stats.bar.summary.occupancy";
    private static final String UNAVAILABLE_KEY = "texture-atlas-stats.unavailable";
    private static final String OPEN_WINDOW_BUTTON_KEY = "texture-atlas-stats.button.open-window";
    private static final String WINDOW_TITLE_KEY = "texture-atlas-stats.window.title";

    @FunctionalInterface
    interface DensityAnalyzer {
        TexelDensitySummary analyze(CubismModel model, List<TextureAtlasEditorPage> pages);
    }

    private final DensityAnalyzer densityAnalyzer;
    private final AtomicBoolean refreshRunning = new AtomicBoolean();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final AtomicBoolean forceFooterPending = new AtomicBoolean();
    private final AtomicInteger cacheEpoch = new AtomicInteger();

    private PluginContext context;
    private UiScheduler uiScheduler;
    private CubismFacade cubism;
    private TextureAtlasEditorSession session;
    private PluginLocalization localization;
    private HostViewPanelHandle panel;
    private Registration openWindowActionRegistration;
    private volatile PanelView publishedView;
    private volatile TextureAtlasStatisticsSnapshot latestSnapshot;
    private volatile TextureAtlasStatisticsWindow statisticsWindow;
    private volatile CachedDensity cachedDensity;
    private volatile boolean enabled;

    /** Creates the plugin backed by {@link TexelDensityAnalyzer}. */
    public TextureAtlasStatisticsPlugin() {
        this(TexelDensityAnalyzer::analyze);
    }

    TextureAtlasStatisticsPlugin(final DensityAnalyzer densityAnalyzer) {
        this.densityAnalyzer = Objects.requireNonNull(densityAnalyzer, "densityAnalyzer");
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.uiScheduler = context.uiScheduler();
    }

    @Override
    public void enable() {
        requireContext();
        if (enabled) return;
        enabled = true;
        refreshPending.set(false);
        forceFooterPending.set(false);
        invalidateDensityCache();
        try {
            final HostViewPanel hostViewPanel =
                    context.services().find(HostViewPanel.class).orElseGet(HostViewPanel::unavailable);
            cubism = context.cubism();
            session = cubism.textureAtlasEditorSession();
            localization = context.localization();
            openWindowActionRegistration = registerOpenWindowAction(context, localization);
            final Optional<TextureAtlasStatisticsSnapshot> initial =
                    TextureAtlasStatisticsSnapshot.readFooterSummary(session);
            latestSnapshot = initial.orElse(null);
            publishedView = initial.map(snapshot -> buildBarView(snapshot, localization))
                    .orElseGet(() -> PanelView.text(NO_LINE));
            panel = hostViewPanel.attach(HostViewAnchors.TEXTURE_ATLAS_EDITOR, publishedView, PANEL_ORDER);
        } catch (RuntimeException failure) {
            disable();
            context.logger().warn("Texture Atlas Statistics panel unavailable: " + failure);
        }
    }

    /**
     * Refreshes the footer bar and any open statistics window after a settled asynchronous
     * texture-atlas lifecycle event.
     *
     * @param event settled texture-atlas lifecycle event
     */
    @SubscribeEvent
    public void onTextureAtlasLifecycle(final TextureAtlasLifecycleEvent.After event) {
        if (event == null || !event.succeeded() || !enabled) {
            return;
        }
        if (invalidatesDensityCache(event.operation())) {
            invalidateDensityCache();
        }
        if (event.operation() == TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR) {
            forceFooterPending.set(true);
        }
        refresh();
    }

    @Override
    public void disable() {
        enabled = false;
        refreshPending.set(false);
        forceFooterPending.set(false);
        invalidateDensityCache();
        closeStatisticsWindow();
        if (openWindowActionRegistration != null) {
            openWindowActionRegistration.close();
            openWindowActionRegistration = null;
        }
        if (panel != null) {
            panel.close();
            panel = null;
        }
        cubism = null;
        session = null;
        localization = null;
        publishedView = null;
        latestSnapshot = null;
    }

    @Override
    public void shutdown() {
        disable();
        uiScheduler = null;
        context = null;
    }

    /** Requests a single-flight coalesced refresh of the footer bar and any open window. */
    void refresh() {
        if (!enabled) {
            return;
        }
        refreshPending.set(true);
        drainRefreshes();
    }

    /** Reports whether a texel density summary is currently cached. */
    boolean hasCachedDensity() {
        return cachedDensity != null;
    }

    /** Reads a full snapshot using the cached density analyzer for standalone window updates and tests. */
    Optional<TextureAtlasStatisticsSnapshot> readDetailedSnapshot() {
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        if (!enabled || activeCubism == null || activeSession == null) {
            return Optional.empty();
        }
        return readDetailedSnapshot(activeCubism, activeSession);
    }

    /** Opens or focuses the standalone statistics window with the latest detailed snapshot. */
    void openStatisticsWindow() {
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || activeCubism == null || activeSession == null || i18n == null) {
            return;
        }
        final TextureAtlasStatisticsSnapshot snapshot = readDetailedSnapshot(activeCubism, activeSession)
                .orElseGet(
                        () -> latestSnapshot != null ? latestSnapshot : TextureAtlasStatisticsSnapshot.unavailable());
        latestSnapshot = snapshot;
        dispatchToUi(() -> {
            if (!enabled) {
                return;
            }
            TextureAtlasStatisticsWindow window = statisticsWindow;
            if (window == null) {
                window = TextureAtlasStatisticsWindow.create(i18n, this::refreshFromWindow, this::onWindowClosed);
                if (window == null) {
                    return;
                }
                statisticsWindow = window;
            }
            window.update(snapshot);
            window.showAndFocus();
        });
    }

    private void drainRefreshes() {
        while (enabled && refreshPending.get()) {
            if (!refreshRunning.compareAndSet(false, true)) {
                return;
            }
            try {
                while (enabled && refreshPending.getAndSet(false)) {
                    final boolean forceFooter = forceFooterPending.getAndSet(false);
                    runSingleRefresh(forceFooter);
                }
            } finally {
                refreshRunning.set(false);
            }
        }
    }

    private void runSingleRefresh(final boolean forceFooter) {
        final HostViewPanelHandle target = panel;
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || target == null || activeCubism == null || activeSession == null || i18n == null) return;
        final boolean panelVisible = forceFooter || target.isVisible();
        final TextureAtlasStatisticsWindow window = statisticsWindow;
        final boolean windowVisible = window != null && window.isShowing();
        if (!panelVisible && !windowVisible) return;
        final Optional<TextureAtlasStatisticsSnapshot> snapshotOpt = windowVisible
                ? readDetailedSnapshot(activeCubism, activeSession)
                : TextureAtlasStatisticsSnapshot.readFooterSummary(activeSession);
        snapshotOpt.ifPresent(snapshot -> {
            latestSnapshot = snapshot;
            if (panelVisible) {
                publish(target, buildBarView(snapshot, i18n));
            }
            if (windowVisible) {
                dispatchWindowUpdate(window, snapshot);
            }
        });
    }

    private Optional<TextureAtlasStatisticsSnapshot> readDetailedSnapshot(
            final CubismFacade activeCubism, final TextureAtlasEditorSession activeSession) {
        final Optional<TextureAtlasStatisticsSnapshot> base =
                TextureAtlasStatisticsSnapshot.readFooterSummary(activeSession);
        if (base.isEmpty()) {
            return Optional.empty();
        }
        final TextureAtlasStatisticsSnapshot summary = base.get();
        if (!summary.available()) {
            return Optional.of(summary);
        }
        final TexelDensitySummary density = resolveTexelDensity(activeCubism, summary.pages());
        return Optional.of(new TextureAtlasStatisticsSnapshot(
                true,
                summary.totalModelImages(),
                summary.currentPageModelImages(),
                summary.pages(),
                summary.activePage(),
                density));
    }

    private TexelDensitySummary resolveTexelDensity(
            final CubismFacade activeCubism, final List<TextureAtlasEditorPage> pages) {
        try {
            final CubismModel model = activeCubism.model().active();
            if (model == null) {
                invalidateDensityCache();
                return null;
            }
            final int epoch = cacheEpoch.get();
            final DensityCacheKey key = buildDensityCacheKey(model, pages);
            if (key != null) {
                final CachedDensity cached = cachedDensity;
                if (cached != null && cached.key().equals(key)) {
                    return cached.summary();
                }
            }
            final TexelDensitySummary computed = densityAnalyzer.analyze(model, pages);
            if (key != null && computed != null && enabled && cacheEpoch.get() == epoch) {
                cachedDensity = new CachedDensity(key, computed);
            }
            return computed;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void invalidateDensityCache() {
        cacheEpoch.incrementAndGet();
        cachedDensity = null;
    }

    private static boolean invalidatesDensityCache(final TextureAtlasLifecycleEvent.Operation operation) {
        return operation != TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED;
    }

    private static DensityCacheKey buildDensityCacheKey(
            final CubismModel model, final List<TextureAtlasEditorPage> pages) {
        final String modelId = safeModelId(model);
        if (modelId == null) {
            return null;
        }
        final RelationsSignature relationsSignature = computeRelationsSignature(model);
        final Map<String, Double> atlasScales = indexAtlasScales(pages);
        return new DensityCacheKey(modelId, relationsSignature, atlasScales);
    }

    private static String safeModelId(final CubismModel model) {
        try {
            final ModelId id = model.id();
            return id == null ? null : id.value();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static RelationsSignature computeRelationsSignature(final CubismModel model) {
        final ModelTextures textures;
        try {
            textures = model.textures();
        } catch (RuntimeException unavailable) {
            return RelationsSignature.UNAVAILABLE;
        }
        if (textures == null) {
            return RelationsSignature.UNAVAILABLE;
        }
        final TextureRelationsSnapshot relations;
        try {
            relations = textures.relations();
        } catch (RuntimeException unavailable) {
            return RelationsSignature.UNAVAILABLE;
        }
        if (relations == null || !relations.isAvailable()) {
            return RelationsSignature.UNAVAILABLE;
        }
        long hash = FNV1A_64_OFFSET_BASIS;
        hash = mixInt(hash, relations.availability().ordinal());
        hash = mixString(hash, relations.binding());
        hash = mixLong(hash, relations.generation());
        hash = mixLong(hash, relations.revision());

        final List<ModelImageRelation> modelImages = relations.modelImages();
        hash = mixInt(hash, modelImages.size());
        for (final ModelImageRelation rel : modelImages) {
            hash = mixString(hash, rel.id().value());
            final ModelImageEntry entry = rel.modelImage();
            hash = mixInt(hash, entry.width());
            hash = mixInt(hash, entry.height());
            final List<ArtMeshId> users = rel.usingArtMeshIds();
            hash = mixInt(hash, users.size());
            for (final ArtMeshId user : users) {
                hash = mixString(hash, user.value());
            }
        }

        final List<ArtMeshTextureInputs> artMeshInputs = relations.artMeshInputs();
        hash = mixInt(hash, artMeshInputs.size());
        for (final ArtMeshTextureInputs meshInputs : artMeshInputs) {
            hash = mixString(hash, meshInputs.id().value());
            hash = mixInt(
                    hash,
                    meshInputs.currentInputIndex().isPresent()
                            ? meshInputs.currentInputIndex().getAsInt()
                            : -1);
            final List<TextureInputBinding> bindings = meshInputs.inputs();
            hash = mixInt(hash, bindings.size());
            for (final TextureInputBinding binding : bindings) {
                hash = mixInt(hash, binding.kind().ordinal());
                hash = mixInt(hash, binding.resolutionState().ordinal());
                hash = mixString(
                        hash,
                        binding.modelImageId().isPresent()
                                ? binding.modelImageId().get().value()
                                : "");
                hash = mixString(
                        hash,
                        binding.textureAtlasId().isPresent()
                                ? binding.textureAtlasId().get().value()
                                : "");
            }
        }

        try {
            final List<ModelImageGroup> groups = textures.modelImageGroups();
            hash = mixInt(hash, groups.size());
            for (final ModelImageGroup group : groups) {
                final List<ModelImageEntry> entries = group.modelImages();
                hash = mixInt(hash, entries.size());
                for (final ModelImageEntry entry : entries) {
                    hash = mixString(hash, entry.id().value());
                    hash = mixInt(hash, entry.width());
                    hash = mixInt(hash, entry.height());
                }
            }
        } catch (UnsupportedOperationException ignored) {
            // Model image dimensions are already covered by relations.modelImages().
        }

        return new RelationsSignature(
                true,
                relations.binding(),
                relations.generation(),
                relations.revision(),
                modelImages.size(),
                artMeshInputs.size(),
                hash);
    }

    private static Map<String, Double> indexAtlasScales(final List<TextureAtlasEditorPage> atlasPages) {
        if (atlasPages == null || atlasPages.isEmpty()) {
            return Map.of();
        }
        final Map<String, Double> scales = new HashMap<>();
        for (final TextureAtlasEditorPage page : atlasPages) {
            if (page == null) {
                continue;
            }
            for (final TextureAtlasEditorItem item : page.items()) {
                if (item != null && Double.isFinite(item.scale()) && item.scale() > 0.0) {
                    scales.put(item.textureId(), item.scale());
                }
            }
        }
        return Map.copyOf(scales);
    }

    private static long mixInt(final long hash, final int value) {
        long h = hash;
        h = (h ^ (value & 0xffL)) * FNV1A_64_PRIME;
        h = (h ^ ((value >>> 8) & 0xffL)) * FNV1A_64_PRIME;
        h = (h ^ ((value >>> 16) & 0xffL)) * FNV1A_64_PRIME;
        h = (h ^ ((value >>> 24) & 0xffL)) * FNV1A_64_PRIME;
        return h;
    }

    private static long mixLong(final long hash, final long value) {
        return mixInt(mixInt(hash, (int) value), (int) (value >>> 32));
    }

    private static long mixString(final long hash, final String value) {
        final String safe = value == null ? "" : value;
        long h = mixInt(hash, safe.length());
        for (int i = 0; i < safe.length(); i++) {
            final char c = safe.charAt(i);
            h = (h ^ (c & 0xffL)) * FNV1A_64_PRIME;
            h = (h ^ ((c >>> 8) & 0xffL)) * FNV1A_64_PRIME;
        }
        return h;
    }

    private void refreshFromWindow() {
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        final HostViewPanelHandle target = panel;
        if (!enabled || activeCubism == null || activeSession == null || i18n == null) {
            return;
        }
        invalidateDensityCache();
        readDetailedSnapshot(activeCubism, activeSession).ifPresent(snapshot -> {
            latestSnapshot = snapshot;
            if (target != null && target.isVisible()) {
                publish(target, buildBarView(snapshot, i18n));
            }
            final TextureAtlasStatisticsWindow window = statisticsWindow;
            if (window != null) {
                dispatchWindowUpdate(window, snapshot);
            }
        });
    }

    private void onWindowClosed() {
        statisticsWindow = null;
    }

    private void closeStatisticsWindow() {
        final TextureAtlasStatisticsWindow window = statisticsWindow;
        statisticsWindow = null;
        if (window == null) {
            return;
        }
        final UiScheduler ui = uiScheduler;
        if (ui == null) {
            return;
        }
        try {
            ui.runOnUiThread(window::close);
        } catch (IllegalStateException fenced) {
            // The plugin generation is fenced; late window teardown is dropped.
        }
    }

    private Registration registerOpenWindowAction(final PluginContext activeContext, final PluginLocalization i18n) {
        return activeContext
                .actions()
                .register(
                        OPEN_WINDOW_ACTION_ID,
                        ActionRegistry.Action.of(
                                OPEN_WINDOW_ACTION_ID,
                                i18n.text(WINDOW_TITLE_KEY),
                                null,
                                actionContext -> openStatisticsWindow()));
    }

    static PanelView buildBarView(final TextureAtlasStatisticsSnapshot snapshot, final PluginLocalization i18n) {
        if (!snapshot.available()) {
            return PanelView.text(i18n.text(UNAVAILABLE_KEY));
        }
        final String summaryLine = snapshot.activePage()
                .map(page -> i18n.format(
                        BAR_SUMMARY_OCCUPANCY_KEY,
                        snapshot.totalModelImages(),
                        snapshot.currentPageModelImages(),
                        formatOccupancyPercent(page)))
                .orElseGet(() ->
                        i18n.format(BAR_SUMMARY_KEY, snapshot.totalModelImages(), snapshot.currentPageModelImages()));
        final PanelView.Button openButton =
                PanelView.button(OPEN_WINDOW_BUTTON_ID, i18n.text(OPEN_WINDOW_BUTTON_KEY), OPEN_WINDOW_ACTION_ID);
        return PanelView.padded(
                PanelView.spaceBetween(PanelView.text(summaryLine), openButton),
                BAR_PADDING_VERTICAL,
                BAR_PADDING_HORIZONTAL,
                BAR_PADDING_VERTICAL,
                BAR_PADDING_HORIZONTAL);
    }

    private static String formatOccupancyPercent(final TextureAtlasEditorPage page) {
        return String.format(Locale.ROOT, ONE_DECIMAL_FORMAT, page.occupancyRatio() * PERCENT_SCALE);
    }

    private void publish(final HostViewPanelHandle target, final PanelView view) {
        if (view.equals(publishedView)) return;
        publishedView = view;
        dispatchToUi(() -> {
            if (enabled) {
                target.setContent(view);
            }
        });
    }

    private void dispatchWindowUpdate(
            final TextureAtlasStatisticsWindow window, final TextureAtlasStatisticsSnapshot snapshot) {
        dispatchToUi(() -> {
            if (enabled && statisticsWindow == window) {
                window.update(snapshot);
            }
        });
    }

    private void dispatchToUi(final Runnable task) {
        if (!enabled) {
            return;
        }
        final UiScheduler ui = uiScheduler;
        if (ui == null) {
            return;
        }
        try {
            ui.runOnUiThread(task);
        } catch (IllegalStateException fenced) {
            // The plugin generation is fenced; late event callbacks are dropped.
        }
    }

    private void requireContext() {
        if (context == null) {
            throw new IllegalStateException("Texture Atlas Statistics plugin must be initialized before enable.");
        }
    }

    private record RelationsSignature(
            boolean available,
            String binding,
            long generation,
            long revision,
            int modelImageCount,
            int artMeshInputCount,
            long structuralHash) {
        private static final RelationsSignature UNAVAILABLE = new RelationsSignature(false, "", 0L, 0L, 0, 0, 0L);
    }

    private record DensityCacheKey(
            String modelId, RelationsSignature relationsSignature, Map<String, Double> atlasScales) {}

    private record CachedDensity(DensityCacheKey key, TexelDensitySummary summary) {}
}
