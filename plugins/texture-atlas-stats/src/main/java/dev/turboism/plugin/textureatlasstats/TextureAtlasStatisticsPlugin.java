package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Contributes model-image counts, active page occupancy, and per-ArtMesh texel density diagnostics
 * into the native texture-atlas editor window through the framework host-view and session
 * capabilities.
 *
 * <p>{@link TextureAtlasLifecycleEvent} observations of host-view binding, atlas open, page
 * selection, layout, and data-model changes keep the panel current without any periodic poller.
 * An unreadable session keeps the panel blank until the first count, and a visible panel
 * dispatches only when the rendered {@link PanelView} changes.</p>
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

    private PluginContext context;
    private UiScheduler uiScheduler;
    private CubismFacade cubism;
    private TextureAtlasEditorSession session;
    private PluginLocalization localization;
    private HostViewPanelHandle panel;
    private volatile PanelView publishedView;
    private volatile boolean enabled;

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
     * Refreshes the panel after a texture-atlas lifecycle change.
     *
     * <p>The subscription exists on the entrypoint so the runtime can register it from the
     * generated subscriber catalog; a closed plugin ignores the callback.</p>
     *
     * @param event texture-atlas lifecycle event
     */
    @SubscribeEvent
    public void onTextureAtlasLifecycle(final TextureAtlasLifecycleEvent event) {
        refresh();
    }

    @Override
    public void disable() {
        enabled = false;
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
     * Re-reads the counts, page occupancy, and texel density metrics and publishes the view when
     * the panel is on screen.
     *
     * <p>The panel handle owns the visibility flag, so an off-screen panel costs nothing beyond
     * this local check: no host session read, no UI-thread hop. Package-private so the tests can
     * drive one refresh deterministically.</p>
     */
    void refresh() {
        final HostViewPanelHandle target = panel;
        final CubismFacade activeCubism = cubism;
        final TextureAtlasEditorSession activeSession = session;
        final PluginLocalization i18n = localization;
        if (!enabled || target == null || activeCubism == null || activeSession == null || i18n == null) return;
        if (!target.isVisible()) return;
        readView(activeCubism, activeSession, i18n).ifPresent(view -> publish(target, view));
    }

    /**
     * Reads session summaries, page occupancy, and optional texel density metrics, returning the
     * rendered {@link PanelView}.
     *
     * <p>A session without a bound host view reports both summaries empty. That is not yet a
     * counter, so the caller keeps its last view instead of rendering a zero pair.</p>
     */
    private static Optional<PanelView> readView(
            final CubismFacade activeCubism,
            final TextureAtlasEditorSession activeSession,
            final PluginLocalization i18n) {
        try {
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
            final TexelDensitySummary densitySummary = analyzeTexelDensity(activeCubism, pages);

            if (activePage.isEmpty() && (densitySummary == null || densitySummary.evaluatedCount() == 0)) {
                return Optional.of(PanelView.text(countsLine));
            }
            return Optional.of(buildRichView(countsLine, activePage, densitySummary, i18n));
        } catch (RuntimeException failure) {
            return Optional.of(PanelView.text(i18n.text(UNAVAILABLE_KEY)));
        }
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

    private static TexelDensitySummary analyzeTexelDensity(
            final CubismFacade activeCubism, final List<TextureAtlasEditorPage> pages) {
        try {
            final CubismModel model = activeCubism.model().active();
            if (model == null) {
                return null;
            }
            return TexelDensityAnalyzer.analyze(model, pages);
        } catch (RuntimeException unavailable) {
            return null;
        }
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
}
