package dev.turboism.ui.panel;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runtime chart-value registry. The performance sampling service publishes the
 * rolling series values for its canonical chart ids here; embedded-panel
 * {@code PanelView.Chart} rendering resolves live values by chart id. Series
 * values are immutable snapshots, so publishing is safe from any thread.
 */
public final class ChartDataRegistry {

    private static final ConcurrentHashMap<String, ChartData> DATA = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<Runnable>> LISTENERS =
            new ConcurrentHashMap<>();

    private ChartDataRegistry() {}

    /**
     * Subscribes to publish and unpublish updates for a chart id.
     *
     * @param chartId canonical chart id to observe
     * @param listener callback invoked whenever data for {@code chartId} changes
     * @return registration that removes the listener when closed
     * @throws NullPointerException if either argument is {@code null}
     */
    public static Registration subscribe(final String chartId, final Runnable listener) {
        final String id = Objects.requireNonNull(chartId, "chartId");
        final Runnable callback = Objects.requireNonNull(listener, "listener");
        final CopyOnWriteArrayList<Runnable> list =
                LISTENERS.computeIfAbsent(id, ignored -> new CopyOnWriteArrayList<>());
        list.add(callback);
        return () -> {
            final CopyOnWriteArrayList<Runnable> current = LISTENERS.get(id);
            if (current != null) {
                current.remove(callback);
                if (current.isEmpty()) {
                    LISTENERS.remove(id, current);
                }
            }
        };
    }

    private static void notifyListeners(final String chartId) {
        final CopyOnWriteArrayList<Runnable> listeners = LISTENERS.get(chartId);
        if (listeners == null) {
            return;
        }
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    /**
     * Replaces the values currently published for a chart id. Callable from any thread; the
     * snapshot is immutable, so a renderer reading concurrently sees either the old or the new
     * series, never a partial one.
     *
     * @param chartId canonical chart id a {@code PanelView.Chart} node refers to
     * @param data the new immutable snapshot for that id
     * @throws NullPointerException if either argument is {@code null}
     */
    public static void publish(final String chartId, final ChartData data) {
        final String id = Objects.requireNonNull(chartId, "chartId");
        DATA.put(id, Objects.requireNonNull(data, "data"));
        notifyListeners(id);
    }

    /**
     * Drops any snapshot published for a chart id, so subsequent lookups report the chart as
     * having no live data. No-op when nothing was published.
     *
     * @param chartId the chart id to clear
     */
    public static void unpublish(final String chartId) {
        if (DATA.remove(chartId) != null) {
            notifyListeners(chartId);
        }
    }

    /**
     * @param chartId the chart id a panel node refers to
     * @return the snapshot most recently published for that id, or empty when the producing
     *     service is not running or has unpublished it
     */
    public static Optional<ChartData> find(final String chartId) {
        return Optional.ofNullable(DATA.get(chartId));
    }

    /** One series of rolling values in display units. */
    public record ChartSeriesData(String name, List<Double> values) {
        public ChartSeriesData {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    /** Immutable snapshot of all series published for one chart id. */
    public record ChartData(List<ChartSeriesData> series) {
        public ChartData {
            series = List.copyOf(Objects.requireNonNull(series, "series"));
        }
    }
}
