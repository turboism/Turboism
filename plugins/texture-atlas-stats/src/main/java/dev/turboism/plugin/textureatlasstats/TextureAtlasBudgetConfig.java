package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.plugin.DisposableScope;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * User-configurable VRAM, page-count, and single-page occupancy budget thresholds for texture-atlas
 * inspection.
 *
 * @param maxVramMegabytes maximum allowed total RGBA VRAM across all atlas pages in MB
 * @param maxPages maximum allowed number of atlas pages
 * @param pageOccupancyWarnPercent single-page occupancy percentage at or above which a warning is raised
 */
record TextureAtlasBudgetConfig(double maxVramMegabytes, int maxPages, double pageOccupancyWarnPercent) {

    static final String CONFIG_PATH = "texture-atlas-budget.properties";

    static final double DEFAULT_MAX_VRAM_MB = 64.0;
    static final int DEFAULT_MAX_PAGES = 4;
    static final double DEFAULT_PAGE_OCCUPANCY_WARN_PERCENT = 85.0;

    static final double MIN_VRAM_MB = 1.0;
    static final double MAX_VRAM_MB = 4096.0;
    static final int MIN_PAGES = 1;
    static final int MAX_PAGES = 64;
    static final double MIN_OCCUPANCY_WARN_PERCENT = 10.0;
    static final double MAX_OCCUPANCY_WARN_PERCENT = 100.0;

    private static final double PERCENT_SCALE = 100.0;
    private static final double NEAR_VRAM_LIMIT_RATIO = 0.85;

    static final TextureAtlasBudgetConfig DEFAULTS =
            new TextureAtlasBudgetConfig(DEFAULT_MAX_VRAM_MB, DEFAULT_MAX_PAGES, DEFAULT_PAGE_OCCUPANCY_WARN_PERCENT);

    TextureAtlasBudgetConfig {
        maxVramMegabytes = clampDouble(maxVramMegabytes, MIN_VRAM_MB, MAX_VRAM_MB, DEFAULT_MAX_VRAM_MB);
        maxPages = clampInt(maxPages, MIN_PAGES, MAX_PAGES);
        pageOccupancyWarnPercent = clampDouble(
                pageOccupancyWarnPercent,
                MIN_OCCUPANCY_WARN_PERCENT,
                MAX_OCCUPANCY_WARN_PERCENT,
                DEFAULT_PAGE_OCCUPANCY_WARN_PERCENT);
    }

    /** Budget compliance severity derived from comparing atlas metrics against configured thresholds. */
    enum BudgetStatus {
        OK,
        WARNING,
        EXCEEDED
    }

    /**
     * Immutable result of evaluating a set of texture atlas pages against a {@link TextureAtlasBudgetConfig}.
     *
     * @param totalVramMegabytes sum of uncompressed RGBA VRAM across all pages in MB
     * @param pageCount total number of pages evaluated
     * @param maxPageOccupancyPercent highest single-page occupancy percentage among evaluated pages
     * @param vramExceeded whether total VRAM exceeds {@code maxVramMegabytes}
     * @param pageCountExceeded whether page count exceeds {@code maxPages}
     * @param pageOccupancyWarning whether any page occupancy meets or exceeds {@code pageOccupancyWarnPercent}
     * @param vramStatus independent VRAM budget status ({@link BudgetStatus#OK}, {@link BudgetStatus#WARNING}, or {@link BudgetStatus#EXCEEDED})
     * @param status overall budget status ({@link BudgetStatus#OK}, {@link BudgetStatus#WARNING}, or {@link BudgetStatus#EXCEEDED})
     */
    record BudgetEvaluation(
            double totalVramMegabytes,
            int pageCount,
            double maxPageOccupancyPercent,
            boolean vramExceeded,
            boolean pageCountExceeded,
            boolean pageOccupancyWarning,
            BudgetStatus vramStatus,
            BudgetStatus status) {

        BudgetEvaluation {
            vramStatus = Objects.requireNonNull(vramStatus, "vramStatus");
            status = Objects.requireNonNull(status, "status");
        }

        static BudgetEvaluation unavailable() {
            return new BudgetEvaluation(0.0, 0, 0.0, false, false, false, BudgetStatus.OK, BudgetStatus.OK);
        }
    }

    /** Evaluates the given atlas pages against this budget configuration. */
    BudgetEvaluation evaluate(final List<TextureAtlasEditorPage> pages) {
        if (pages == null || pages.isEmpty()) {
            return BudgetEvaluation.unavailable();
        }
        double totalVramMb = 0.0;
        double maxOccupancyPercent = 0.0;
        for (final TextureAtlasEditorPage page : pages) {
            if (page == null) {
                continue;
            }
            totalVramMb += page.estimatedRgbaVramMegabytes();
            final double occupancyPercent = page.occupancyRatio() * PERCENT_SCALE;
            if (Double.isFinite(occupancyPercent) && occupancyPercent > maxOccupancyPercent) {
                maxOccupancyPercent = occupancyPercent;
            }
        }
        final int pageCount = pages.size();
        final boolean vramExceeded = totalVramMb > maxVramMegabytes;
        final boolean pageCountExceeded = pageCount > maxPages;
        final boolean pageOccupancyWarning = maxOccupancyPercent >= pageOccupancyWarnPercent;
        final boolean nearVramLimit = !vramExceeded && totalVramMb >= maxVramMegabytes * NEAR_VRAM_LIMIT_RATIO;

        final BudgetStatus vramStatus;
        if (vramExceeded) {
            vramStatus = BudgetStatus.EXCEEDED;
        } else if (nearVramLimit) {
            vramStatus = BudgetStatus.WARNING;
        } else {
            vramStatus = BudgetStatus.OK;
        }

        final BudgetStatus status;
        if (vramExceeded || pageCountExceeded) {
            status = BudgetStatus.EXCEEDED;
        } else if (pageOccupancyWarning || nearVramLimit) {
            status = BudgetStatus.WARNING;
        } else {
            status = BudgetStatus.OK;
        }
        return new BudgetEvaluation(
                totalVramMb,
                pageCount,
                maxOccupancyPercent,
                vramExceeded,
                pageCountExceeded,
                pageOccupancyWarning,
                vramStatus,
                status);
    }

    private static double clampDouble(final double value, final double min, final double max, final double fallback) {
        if (!Double.isFinite(value)) {
            return fallback;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Stable config keys persisted via {@link PluginConfigStore}. */
    enum Key {
        MAX_VRAM_MB,
        MAX_PAGES,
        PAGE_OCCUPANCY_WARN_PERCENT
    }

    /** Persistent wrapper around {@link PluginConfigStore} for budget thresholds. */
    static final class Store {
        private final PluginConfigRegistry registry;
        private final DisposableScope scope;
        private final Consumer<String> warning;
        private PluginConfigStore<Key> store;

        Store(final PluginConfigRegistry registry, final DisposableScope scope, final Consumer<String> warning) {
            this.registry = Objects.requireNonNull(registry, "registry");
            this.scope = Objects.requireNonNull(scope, "scope");
            this.warning = Objects.requireNonNull(warning, "warning");
            this.store = openStore();
        }

        synchronized TextureAtlasBudgetConfig load() {
            return readFrom(store);
        }

        synchronized TextureAtlasBudgetConfig reload() {
            this.store = openStore();
            return readFrom(store);
        }

        synchronized TextureAtlasBudgetConfig save(final TextureAtlasBudgetConfig config) {
            final TextureAtlasBudgetConfig sanitized = Objects.requireNonNull(config, "config");
            store.put(Key.MAX_VRAM_MB, formatDouble(sanitized.maxVramMegabytes()));
            store.put(Key.MAX_PAGES, Integer.toString(sanitized.maxPages()));
            store.put(Key.PAGE_OCCUPANCY_WARN_PERCENT, formatDouble(sanitized.pageOccupancyWarnPercent()));
            return sanitized;
        }

        synchronized TextureAtlasBudgetConfig resetToDefaults() {
            return save(DEFAULTS);
        }

        private PluginConfigStore<Key> openStore() {
            return new PluginConfigStore<>(
                    Key.class, registry, scope, CONFIG_PATH, PluginConfigStore.WritePolicy.IMMEDIATE, warning);
        }

        private static TextureAtlasBudgetConfig readFrom(final PluginConfigStore<Key> source) {
            final double maxVram = parseDouble(source.get(Key.MAX_VRAM_MB).orElse(null), DEFAULT_MAX_VRAM_MB);
            final int maxPages = parseInt(source.get(Key.MAX_PAGES).orElse(null), DEFAULT_MAX_PAGES);
            final double warnOcc = parseDouble(
                    source.get(Key.PAGE_OCCUPANCY_WARN_PERCENT).orElse(null), DEFAULT_PAGE_OCCUPANCY_WARN_PERCENT);
            return new TextureAtlasBudgetConfig(maxVram, maxPages, warnOcc);
        }

        private static double parseDouble(final String raw, final double fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                final double parsed = Double.parseDouble(raw.strip());
                return Double.isFinite(parsed) ? parsed : fallback;
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }

        private static int parseInt(final String raw, final int fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            try {
                return Integer.parseInt(raw.strip());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }

        private static String formatDouble(final double value) {
            return String.format(Locale.ROOT, "%.2f", value);
        }
    }
}
