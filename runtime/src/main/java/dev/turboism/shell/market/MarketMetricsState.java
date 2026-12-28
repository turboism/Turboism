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

    /**
     * Creates a metrics state tracker for the Plugin Market window.
     *
     * @param marketService market service used to load metrics and toggle likes
     * @param runOnEdt EDT dispatcher for applying asynchronous updates
     * @param windowGeneration supplies the current window lifecycle generation
     * @param refreshGeneration supplies the current catalog refresh generation
     * @param refreshSelectedDetail callback that re-renders the active detail pane
     * @param refreshSelectedDetailIfMatches callback that re-renders the detail pane if the given plugin is selected
     */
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

    /**
     * Returns whether the given plugin is currently marked as liked by the user.
     *
     * @param pluginId plugin identifier
     * @return {@code true} if liked
     */
    public boolean isLiked(final String pluginId) {
        return likedPluginIds.contains(pluginId);
    }

    /**
     * Returns whether a like-toggle request is currently in flight for the plugin.
     *
     * @param pluginId plugin identifier
     * @return {@code true} if a like toggle is in progress
     */
    public boolean isTogglingLike(final String pluginId) {
        return togglingLikes.contains(pluginId);
    }

    /**
     * Returns the cached download and like counts for a plugin, or {@link MetricCounts#ZERO} if unknown.
     *
     * @param pluginId plugin identifier
     * @return metric counts for the plugin
     */
    public MetricCounts metricsFor(final String pluginId) {
        return metricsById.getOrDefault(pluginId, MetricCounts.ZERO);
    }

    /**
     * Asynchronously refreshes download and like metrics for the given catalog refresh generation.
     *
     * @param generation refresh generation guard used to discard stale responses
     */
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

    /**
     * Optimistically toggles the like state for a plugin and reconciles with the remote response.
     *
     * @param plugin catalog plugin to like or unlike
     */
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
