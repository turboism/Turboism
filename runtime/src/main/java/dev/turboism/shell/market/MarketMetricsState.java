package dev.turboism.shell.market;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMetricsClient.MetricCounts;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Tracks Plugin Market download/like metrics and optimistic like toggles. */
public final class MarketMetricsState {

    private final PluginMarketService marketService;
    private final Consumer<Runnable> runOnEdt;
    private final LongSupplier windowGeneration;
    private final LongSupplier refreshGeneration;
    private final Runnable refreshSelectedDetail;
    private final Consumer<String> refreshSelectedDetailIfMatches;
    private final Map<String, MetricCounts> metricsById = new HashMap<>();
    private final Set<String> likedPluginIds = new HashSet<>();
    private final Set<String> togglingLikes = new HashSet<>();

    public MarketMetricsState(
            final PluginMarketService marketService,
            final Consumer<Runnable> runOnEdt,
            final LongSupplier windowGeneration,
            final LongSupplier refreshGeneration,
            final Runnable refreshSelectedDetail,
            final Consumer<String> refreshSelectedDetailIfMatches) {
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        this.runOnEdt = Objects.requireNonNull(runOnEdt, "runOnEdt");
        this.windowGeneration = Objects.requireNonNull(windowGeneration, "windowGeneration");
        this.refreshGeneration = Objects.requireNonNull(refreshGeneration, "refreshGeneration");
        this.refreshSelectedDetail = Objects.requireNonNull(refreshSelectedDetail, "refreshSelectedDetail");
        this.refreshSelectedDetailIfMatches =
                Objects.requireNonNull(refreshSelectedDetailIfMatches, "refreshSelectedDetailIfMatches");
    }

    public boolean isLiked(final String pluginId) {
        return likedPluginIds.contains(pluginId);
    }

    public boolean isTogglingLike(final String pluginId) {
        return togglingLikes.contains(pluginId);
    }

    public MetricCounts metricsFor(final String pluginId) {
        return metricsById.getOrDefault(pluginId, MetricCounts.ZERO);
    }

    public void refresh(final long generation) {
        final long window = windowGeneration.getAsLong();
        marketService
                .loadMetrics()
                .whenComplete((loaded, failure) -> runOnEdt.accept(() -> {
                    if (failure != null
                            || window != windowGeneration.getAsLong()
                            || generation != refreshGeneration.getAsLong()
                            || loaded == null) {
                        return;
                    }
                    metricsById.clear();
                    metricsById.putAll(loaded.metrics());
                    likedPluginIds.clear();
                    likedPluginIds.addAll(loaded.likedIds());
                    refreshSelectedDetail.run();
                }));
    }

    public void toggleLike(final CatalogPlugin plugin) {
        if (!togglingLikes.add(plugin.id())) return;
        final boolean wasLiked = likedPluginIds.contains(plugin.id());
        if (wasLiked) {
            likedPluginIds.remove(plugin.id());
        } else {
            likedPluginIds.add(plugin.id());
        }
        final MetricCounts current = metricsById.getOrDefault(plugin.id(), MetricCounts.ZERO);
        metricsById.put(
                plugin.id(),
                new MetricCounts(current.downloads(), Math.max(0L, current.likes() + (wasLiked ? -1L : 1L))));
        refreshSelectedDetailIfMatches.accept(plugin.id());
        final long window = windowGeneration.getAsLong();
        marketService
                .toggleLike(plugin.id())
                .whenComplete((result, failure) -> runOnEdt.accept(() -> {
                    togglingLikes.remove(plugin.id());
                    if (window != windowGeneration.getAsLong()) return;
                    if (failure == null && result != null) {
                        if (result.liked()) likedPluginIds.add(plugin.id());
                        else likedPluginIds.remove(plugin.id());
                        metricsById.put(plugin.id(), new MetricCounts(result.downloads(), result.likes()));
                    } else {
                        if (wasLiked) likedPluginIds.add(plugin.id());
                        else likedPluginIds.remove(plugin.id());
                        metricsById.put(plugin.id(), current);
                    }
                    refreshSelectedDetailIfMatches.accept(plugin.id());
                }));
    }
}
