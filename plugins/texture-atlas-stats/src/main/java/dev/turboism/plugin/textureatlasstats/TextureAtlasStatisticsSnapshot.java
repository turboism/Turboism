package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorSession;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasSummary;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of texture-atlas counts, page occupancy, RGBA VRAM usage, budget evaluation,
 * and texel density metrics.
 *
 * @param available whether reading the active session succeeded
 * @param totalModelImages total model images across the texture atlas
 * @param currentPageModelImages model images placed on the selected page
 * @param pages immutable list of atlas pages reported by the editor session
 * @param activePage currently selected atlas page, when present
 * @param densitySummary evaluated texel density summary, or {@code null} when unavailable
 * @param totalVramMegabytes sum of estimated RGBA VRAM across all pages in MB
 * @param pageVramMegabytes immutable per-page estimated RGBA VRAM in MB, aligned with {@code pages}
 * @param pageCount number of texture atlas pages
 * @param budgetConfig active budget configuration used for evaluation
 * @param budgetEvaluation result of comparing atlas metrics against {@code budgetConfig}
 */
record TextureAtlasStatisticsSnapshot(
        boolean available,
        int totalModelImages,
        int currentPageModelImages,
        List<TextureAtlasEditorPage> pages,
        Optional<TextureAtlasEditorPage> activePage,
        TexelDensitySummary densitySummary,
        double totalVramMegabytes,
        List<Double> pageVramMegabytes,
        int pageCount,
        TextureAtlasBudgetConfig budgetConfig,
        TextureAtlasBudgetConfig.BudgetEvaluation budgetEvaluation) {

    TextureAtlasStatisticsSnapshot {
        pages = List.copyOf(Objects.requireNonNull(pages, "pages"));
        activePage = Objects.requireNonNull(activePage, "activePage");
        pageVramMegabytes = List.copyOf(Objects.requireNonNull(pageVramMegabytes, "pageVramMegabytes"));
        budgetConfig = Objects.requireNonNull(budgetConfig, "budgetConfig");
        budgetEvaluation = Objects.requireNonNull(budgetEvaluation, "budgetEvaluation");
    }

    /** Creates an available or unavailable snapshot and evaluates RGBA VRAM and budget metrics. */
    static TextureAtlasStatisticsSnapshot of(
            final boolean available,
            final int totalModelImages,
            final int currentPageModelImages,
            final List<TextureAtlasEditorPage> pages,
            final Optional<TextureAtlasEditorPage> activePage,
            final TexelDensitySummary densitySummary,
            final TextureAtlasBudgetConfig budgetConfig) {
        final TextureAtlasBudgetConfig config = budgetConfig == null ? TextureAtlasBudgetConfig.DEFAULTS : budgetConfig;
        if (!available) {
            return unavailable(config);
        }
        final List<TextureAtlasEditorPage> safePages = pages == null ? List.of() : List.copyOf(pages);
        final List<Double> perPageVram = safePages.stream()
                .map(TextureAtlasEditorPage::estimatedRgbaVramMegabytes)
                .toList();
        final TextureAtlasBudgetConfig.BudgetEvaluation evaluation = config.evaluate(safePages);
        return new TextureAtlasStatisticsSnapshot(
                true,
                totalModelImages,
                currentPageModelImages,
                safePages,
                activePage == null ? Optional.empty() : activePage,
                densitySummary,
                evaluation.totalVramMegabytes(),
                perPageVram,
                safePages.size(),
                config,
                evaluation);
    }

    /** Returns a copy of this snapshot re-evaluated against a new budget configuration. */
    TextureAtlasStatisticsSnapshot withBudget(final TextureAtlasBudgetConfig nextBudget) {
        final TextureAtlasBudgetConfig config = nextBudget == null ? TextureAtlasBudgetConfig.DEFAULTS : nextBudget;
        if (!available) {
            return unavailable(config);
        }
        final TextureAtlasBudgetConfig.BudgetEvaluation evaluation = config.evaluate(pages);
        return new TextureAtlasStatisticsSnapshot(
                true,
                totalModelImages,
                currentPageModelImages,
                pages,
                activePage,
                densitySummary,
                evaluation.totalVramMegabytes(),
                pageVramMegabytes,
                pageCount,
                config,
                evaluation);
    }

    /** Returns a marker snapshot indicating that statistics could not be read. */
    static TextureAtlasStatisticsSnapshot unavailable() {
        return unavailable(TextureAtlasBudgetConfig.DEFAULTS);
    }

    /** Returns a marker snapshot indicating that statistics could not be read, retaining budget settings. */
    static TextureAtlasStatisticsSnapshot unavailable(final TextureAtlasBudgetConfig budgetConfig) {
        final TextureAtlasBudgetConfig config = budgetConfig == null ? TextureAtlasBudgetConfig.DEFAULTS : budgetConfig;
        return new TextureAtlasStatisticsSnapshot(
                false,
                0,
                0,
                List.of(),
                Optional.empty(),
                null,
                0.0,
                List.of(),
                0,
                config,
                TextureAtlasBudgetConfig.BudgetEvaluation.unavailable());
    }

    /**
     * Reads only lightweight counts and page occupancy for the editor footer bar without running
     * full texel density analysis.
     */
    static Optional<TextureAtlasStatisticsSnapshot> readFooterSummary(final TextureAtlasEditorSession activeSession) {
        return readFooterSummary(activeSession, TextureAtlasBudgetConfig.DEFAULTS);
    }

    /**
     * Reads lightweight counts, page occupancy, RGBA VRAM, and budget evaluation for the footer bar.
     */
    static Optional<TextureAtlasStatisticsSnapshot> readFooterSummary(
            final TextureAtlasEditorSession activeSession, final TextureAtlasBudgetConfig budgetConfig) {
        return readInternal(null, activeSession, false, budgetConfig);
    }

    /**
     * Reads current texture-atlas counts, pages, and full per-ArtMesh texel density metrics.
     *
     * <p>Returns empty when neither whole-atlas nor selected-texture summaries are bound yet.</p>
     */
    static Optional<TextureAtlasStatisticsSnapshot> read(
            final CubismFacade activeCubism, final TextureAtlasEditorSession activeSession) {
        return read(activeCubism, activeSession, TextureAtlasBudgetConfig.DEFAULTS);
    }

    /**
     * Reads current texture-atlas counts, pages, RGBA VRAM, budget evaluation, and full per-ArtMesh
     * texel density metrics.
     */
    static Optional<TextureAtlasStatisticsSnapshot> read(
            final CubismFacade activeCubism,
            final TextureAtlasEditorSession activeSession,
            final TextureAtlasBudgetConfig budgetConfig) {
        return readInternal(activeCubism, activeSession, true, budgetConfig);
    }

    private static Optional<TextureAtlasStatisticsSnapshot> readInternal(
            final CubismFacade activeCubism,
            final TextureAtlasEditorSession activeSession,
            final boolean includeTexelDensity,
            final TextureAtlasBudgetConfig budgetConfig) {
        final TextureAtlasBudgetConfig config = budgetConfig == null ? TextureAtlasBudgetConfig.DEFAULTS : budgetConfig;
        try {
            final Optional<TextureAtlasSummary> whole = activeSession.summary();
            final Optional<TextureAtlasSummary> selected = activeSession.selectedTexture();
            if (whole.isEmpty() && selected.isEmpty()) {
                return Optional.empty();
            }
            final int totalCount = whole.map(TextureAtlasSummary::imageCount).orElse(0);
            final int currentCount =
                    selected.map(TextureAtlasSummary::imageCount).orElse(0);
            final List<TextureAtlasEditorPage> pages = safePages(activeSession);
            final Optional<TextureAtlasEditorPage> activePage = resolveActivePage(activeSession, pages);
            final TexelDensitySummary densitySummary =
                    includeTexelDensity && activeCubism != null ? analyzeTexelDensity(activeCubism, pages) : null;
            return Optional.of(of(true, totalCount, currentCount, pages, activePage, densitySummary, config));
        } catch (RuntimeException failure) {
            return Optional.of(unavailable(config));
        }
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
}
