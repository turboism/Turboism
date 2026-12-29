package dev.turboism.plugin.textureatlasstats;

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
import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Contributes model-image counts, active page occupancy, and per-ArtMesh texel density diagnostics
 * into the native texture-atlas editor window through the framework host-view and session
 * capabilities.
 *
 * <p>Asynchronous {@link TextureAtlasLifecycleEvent.After} observations drive an event-driven
 * single-flight coalescing refresh loop without any periodic poller or timer debounce, and cache
 * {@link TexelDensitySummary} by active model identity, texture-relations signature, and atlas page
 * scale map so pure page switches update occupancy without re-scanning ArtMesh geometry. An
 * unreadable session keeps the panel blank until the first count, and a visible panel dispatches
 * only when the rendered {@link PanelView} changes.</p>
 */
public final class TextureAtlasStatisticsPlugin implements TurboismPlugin {

    private static final int PANEL_ORDER = 0;
    private static final String LINE_KEY = "texture-atlas-stats.line";
    private static final String UNAVAILABLE_KEY = "texture-atlas-stats.unavailable";
    private static final String OCCUPANCY_KEY = "texture-atlas-stats.occupancy";
    private static final String DENSITY_SUMMARY_KEY = "texture-atlas-stats.density.summary";
    private static final String DENSITY_BALANCED_KEY = "texture-atlas-stats.density.balanced";
    private static final String OUTLIERS_TITLE_KEY = "texture-atlas-stats.outliers.title";
    private static final String OUTLIERS_ROW_KEY = "texture-atlas-stats.outliers.row";
    private static final String STATUS_UNDER_KEY = "texture-atlas-stats.status.under";
    private static final String STATUS_BALANCED_KEY = "texture-atlas-stats.status.balanced";
    private static final String STATUS_OVER_KEY = "texture-atlas-stats.status.over";
    private static final String NO_LINE = "";
    private static final long FNV1A_64_OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long FNV1A_64_PRIME = 0x100000001b3L;

    @FunctionalInterface
    interface DensityAnalyzer {
        TexelDensitySummary analyze(CubismModel model, List<TextureAtlasEditorPage> pages);
    }

    private final DensityAnalyzer densityAnalyzer;
    private final AtomicBoolean refreshRunning = new AtomicBoolean();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final AtomicInteger cacheEpoch = new AtomicInteger();

    private PluginContext context;
    private UiScheduler uiScheduler;
    private CubismFacade cubism;
    private TextureAtlasEditorSession session;
    private PluginLocalization localization;
    private HostViewPanelHandle panel;
    private volatile PanelView publishedView;
    private volatile CachedDensity cachedDensity;
    private volatile boolean enabled;

    /** Creates a new plugin instance backed by {@link TexelDensityAnalyzer#analyze(CubismModel, List)}. */
    public TextureAtlasStatisticsPlugin() {
        this(TexelDensityAnalyzer::analyze);
    }

    /** Package-private constructor for deterministic unit testing of coalescing and caching. */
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
        invalidateDensityCache();
        try {
            final HostViewPanel hostViewPanel =
                    context.services().find(HostViewPanel.class).orElseGet(HostViewPanel::unavailable);
            cubism = context.cubism();
            session = cubism.textureAtlasEditorSession();
            localization = context.localization();
            publishedView = readView(cubism, session, localization).orElseGet(() -> PanelView.text(NO_LINE));
            panel = hostViewPanel.attach(HostViewAnchors.TEXTURE_ATLAS_EDITOR, publishedView, PANEL_ORDER);
        } catch (RuntimeException failure) {
            disable();
            context.logger().warn("Texture Atlas Statistics panel unavailable: " + failure);
        }
    }

    /**
     * Refreshes the panel after a successful asynchronous texture-atlas lifecycle event.
     *
     * <p>The subscription narrows to {@link TextureAtlasLifecycleEvent.After} so synchronous
     * {@code Before} / {@code BeforeVeto} phases never execute on the host UI thread. Failed
     * operations are ignored, mutating operations invalidate the cached density summary, and
     * concurrent bursts coalesce through the single-flight state machine.</p>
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
        refresh();
    }

    @Override
    public void disable() {
        enabled = false;
        refreshPending.set(false);
        invalidateDensityCache();
        if (panel != null) {
            panel.close();
            panel = null;
        }
        cubism = null;
        session = null;
        localization = null;
        publishedView = null;
    }

    @Override
    public void shutdown() {
        disable();
        uiScheduler = null;
        context = null;
    }

    /**
     * Requests a single-flight coalesced refresh of counts, page occupancy, and cached texel
     * density metrics when the panel is on screen.
     *
     * <p>If another refresh is already in flight, this call only sets {@code refreshPending} and
     * returns immediately; the active runner executes one trailing pass once the current pass
     * completes. Package-private so tests can drive refreshes deterministically.</p>
     */
    void refresh() {
        if (!enabled) {
            return;
        }
        refreshPending.set(true);
        drainRefreshes();
    }

    /** Package-private test hook reporting whether a density summary is currently cached. */
    boolean hasCachedDensity() {
        return cachedDensity != null;
    }

    private void drainRefreshes() {
        while (enabled && refreshPending.get()) {
            if (!refreshRunning.compareAndSet(false, true)) {
                return;
            }
            try {
                while (enabled && refreshPending.getAndSet(false)) {
                    runSingleRefresh();
                }
            } finally {
                refreshRunning.set(false);
            }
        }
    }

    private void runSingleRefresh() {
        final HostViewPanelHandle target = panel;
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || target == null || activeCubism == null || activeSession == null || i18n == null) return;
        if (!target.isVisible()) return;
        readView(activeCubism, activeSession, i18n).ifPresent(view -> publish(target, view));
    }

    /**
     * Reads fast session summaries and active page occupancy, then resolves texel density metrics
     * from cache or analysis, returning the rendered {@link PanelView}.
     *
     * <p>A session without a bound host view reports both summaries empty. That is not yet a
     * counter, so the caller keeps its last view instead of rendering a zero pair.</p>
     */
    private Optional<PanelView> readView(
            final CubismFacade activeCubism,
            final TextureAtlasEditorSession activeSession,
            final PluginLocalization i18n) {
        try {
            final Optional<SessionSnapshot> snapshot = readSessionSnapshot(activeSession, i18n);
            if (snapshot.isEmpty()) {
                return Optional.empty();
            }
            final SessionSnapshot current = snapshot.get();
            final TexelDensitySummary densitySummary = resolveTexelDensity(activeCubism, current.pages());

            if (current.activePage().isEmpty() && (densitySummary == null || densitySummary.evaluatedCount() == 0)) {
                return Optional.of(PanelView.text(current.countsLine()));
            }
            return Optional.of(buildRichView(current.countsLine(), current.activePage(), densitySummary, i18n));
        } catch (RuntimeException failure) {
            return Optional.of(PanelView.text(i18n.text(UNAVAILABLE_KEY)));
        }
    }

    private static Optional<SessionSnapshot> readSessionSnapshot(
            final TextureAtlasEditorSession activeSession, final PluginLocalization i18n) {
        final Optional<TextureAtlasSummary> whole = activeSession.summary();
        final Optional<TextureAtlasSummary> selected = activeSession.selectedTexture();
        if (whole.isEmpty() && selected.isEmpty()) {
            return Optional.empty();
        }
        final String countsLine = i18n.format(
                LINE_KEY,
                whole.map(TextureAtlasSummary::imageCount).orElse(0),
                selected.map(TextureAtlasSummary::imageCount).orElse(0));
        final List<TextureAtlasEditorPage> pages = safePages(activeSession);
        final Optional<TextureAtlasEditorPage> activePage = resolveActivePage(activeSession, pages);
        return Optional.of(new SessionSnapshot(countsLine, pages, activePage));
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

    private static PanelView buildRichView(
            final String countsLine,
            final Optional<TextureAtlasEditorPage> activePage,
            final TexelDensitySummary densitySummary,
            final PluginLocalization i18n) {
        final List<PanelView> headerItems = new ArrayList<>();
        headerItems.add(PanelView.text(countsLine));
        activePage.ifPresent(page -> {
            final double occupancyPct = page.occupancyRatio() * 100.0;
            headerItems.add(PanelView.text(i18n.format(OCCUPANCY_KEY, formatOneDecimal(occupancyPct))));
        });

        final List<PanelView> rows = new ArrayList<>();
        rows.add(new PanelView.Row(headerItems));

        if (densitySummary != null && densitySummary.evaluatedCount() > 0) {
            rows.add(PanelView.text(i18n.format(
                    DENSITY_SUMMARY_KEY,
                    formatTwoDecimals(densitySummary.min()),
                    formatTwoDecimals(densitySummary.median()),
                    formatTwoDecimals(densitySummary.max()),
                    densitySummary.underSampledCount(),
                    densitySummary.overSampledCount())));
            final List<ArtMeshTexelDensity> outliers = densitySummary.outliers();
            if (outliers.isEmpty()) {
                rows.add(PanelView.text(i18n.text(DENSITY_BALANCED_KEY), true));
            } else {
                final List<PanelView> outlierRows = new ArrayList<>(outliers.size());
                for (final ArtMeshTexelDensity entry : outliers) {
                    outlierRows.add(PanelView.text(i18n.format(
                            OUTLIERS_ROW_KEY,
                            statusLabel(entry.status(), i18n),
                            entry.artMeshName(),
                            entry.textureWidth(),
                            entry.textureHeight(),
                            formatTwoDecimals(entry.atlasScale()),
                            formatTwoDecimals(entry.effectiveTexelsPerCanvasUnit()))));
                }
                rows.add(PanelView.collapsibleSection(
                        i18n.format(OUTLIERS_TITLE_KEY, outliers.size()),
                        false,
                        PanelView.scroll(new PanelView.Column(outlierRows))));
            }
        }
        return new PanelView.Column(rows);
    }

    private static List<TextureAtlasEditorPage> safePages(final TextureAtlasEditorSession activeSession) {
        try {
            final List<TextureAtlasEditorPage> pages = activeSession.pages();
            return pages == null ? List.of() : pages;
        } catch (RuntimeException unavailable) {
            return List.of();
        }
    }

    private static Optional<TextureAtlasEditorPage> resolveActivePage(
            final TextureAtlasEditorSession activeSession, final List<TextureAtlasEditorPage> pages) {
        if (pages.isEmpty()) {
            return Optional.empty();
        }
        try {
            final int idx = activeSession.selectedPageIndex();
            if (idx >= 0 && idx < pages.size()) {
                return Optional.of(pages.get(idx));
            }
        } catch (RuntimeException ignored) {
            // Fall through to selected flag or first page.
        }
        for (final TextureAtlasEditorPage page : pages) {
            if (page.selected()) {
                return Optional.of(page);
            }
        }
        return Optional.of(pages.get(0));
    }

    private static String statusLabel(final TexelDensityStatus status, final PluginLocalization i18n) {
        return switch (status) {
            case UNDER_SAMPLED -> i18n.text(STATUS_UNDER_KEY);
            case BALANCED -> i18n.text(STATUS_BALANCED_KEY);
            case OVER_SAMPLED -> i18n.text(STATUS_OVER_KEY);
        };
    }

    private static String formatOneDecimal(final double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String formatTwoDecimals(final double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    /** Dispatches a refresh only when the rendered panel view changed. */
    private void publish(final HostViewPanelHandle target, final PanelView view) {
        if (view.equals(publishedView)) return;
        publishedView = view;
        dispatchContentToUi(target, view);
    }

    private void dispatchContentToUi(final HostViewPanelHandle target, final PanelView content) {
        if (!enabled) {
            return;
        }
        final UiScheduler ui = uiScheduler;
        if (ui == null) {
            return;
        }
        try {
            ui.runOnUiThread(() -> {
                if (enabled) {
                    target.setContent(content);
                }
            });
        } catch (IllegalStateException fenced) {
            // The plugin generation is fenced; late event callbacks are dropped.
        }
    }

    private void requireContext() {
        if (context == null) {
            throw new IllegalStateException("Texture Atlas Statistics plugin must be initialized before enable.");
        }
    }

    private record SessionSnapshot(
            String countsLine, List<TextureAtlasEditorPage> pages, Optional<TextureAtlasEditorPage> activePage) {}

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
