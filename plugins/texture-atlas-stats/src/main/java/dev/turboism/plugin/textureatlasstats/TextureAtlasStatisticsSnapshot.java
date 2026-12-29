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
 * Immutable snapshot of texture-atlas counts, page occupancy, and texel density metrics.
 *
 * @param available whether reading the active session succeeded
 * @param totalModelImages total model images across the texture atlas
 * @param currentPageModelImages model images placed on the selected page
 * @param pages immutable list of atlas pages reported by the editor session
 * @param activePage currently selected atlas page, when present
 * @param densitySummary evaluated texel density summary, or {@code null} when unavailable
 */
record TextureAtlasStatisticsSnapshot(
        boolean available,
        int totalModelImages,
        int currentPageModelImages,
        List<TextureAtlasEditorPage> pages,
        Optional<TextureAtlasEditorPage> activePage,
        TexelDensitySummary densitySummary) {

    TextureAtlasStatisticsSnapshot {
        pages = List.copyOf(Objects.requireNonNull(pages, "pages"));
        activePage = Objects.requireNonNull(activePage, "activePage");
    }

    /** Returns a marker snapshot indicating that statistics could not be read. */
    static TextureAtlasStatisticsSnapshot unavailable() {
        return new TextureAtlasStatisticsSnapshot(false, 0, 0, List.of(), Optional.empty(), null);
    }

    /**
     * Reads only lightweight counts and page occupancy for the editor footer bar without running
     * full texel density analysis.
     */
    static Optional<TextureAtlasStatisticsSnapshot> readFooterSummary(final TextureAtlasEditorSession activeSession) {
        return readInternal(null, activeSession, false);
    }

    /**
     * Reads current texture-atlas counts, pages, and full per-ArtMesh texel density metrics.
     *
     * <p>Returns empty when neither whole-atlas nor selected-texture summaries are bound yet.</p>
     */
    static Optional<TextureAtlasStatisticsSnapshot> read(
            final CubismFacade activeCubism, final TextureAtlasEditorSession activeSession) {
        return readInternal(activeCubism, activeSession, true);
    }

    private static Optional<TextureAtlasStatisticsSnapshot> readInternal(
            final CubismFacade activeCubism,
            final TextureAtlasEditorSession activeSession,
            final boolean includeTexelDensity) {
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
            return Optional.of(new TextureAtlasStatisticsSnapshot(
                    true, totalCount, currentCount, pages, activePage, densitySummary));
        } catch (RuntimeException failure) {
            return Optional.of(unavailable());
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
