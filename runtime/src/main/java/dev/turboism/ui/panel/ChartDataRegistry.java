package dev.turboism.ui.panel;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime chart-value registry. The performance sampling service publishes the
 * rolling series values for its canonical chart ids here; embedded-panel
 * {@code PanelView.Chart} rendering resolves live values by chart id. Series
 * values are immutable snapshots, so publishing is safe from any thread.
 */
public final class ChartDataRegistry {

    private static final RuntimeEventBroker FALLBACK_BROKER = RuntimeEventBroker.synchronousOnly();
    private static final Object LISTENER_LOCK = new Object();
    private static final ConcurrentHashMap<String, ChartData> DATA = new ConcurrentHashMap<>();
    private static final List<ChartListenerBinding> LISTENERS = new ArrayList<>();
    private static volatile RuntimeEventBroker eventBroker = FALLBACK_BROKER;

    private ChartDataRegistry() {}

    /**
     * Attaches the live {@link RuntimeEventBroker} for chart-data update fanout.
     *
     * @param broker live runtime event broker
     * @return registration restoring the synchronous fallback broker when closed
     */
    public static Registration attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (LISTENER_LOCK) {
            eventBroker = broker;
            for (final ChartListenerBinding binding : LISTENERS) {
                binding.rebindLocked(broker);
            }
        }
        return () -> {
            synchronized (LISTENER_LOCK) {
                if (eventBroker == broker) {
                    eventBroker = FALLBACK_BROKER;
                    for (final ChartListenerBinding binding : LISTENERS) {
                        binding.rebindLocked(FALLBACK_BROKER);
                    }
                }
            }
        };
    }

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
        final ChartListenerBinding binding = new ChartListenerBinding(id, callback);
        synchronized (LISTENER_LOCK) {
            binding.rebindLocked(eventBroker);
            LISTENERS.add(binding);
        }
        return () -> {
            synchronized (LISTENER_LOCK) {
                if (LISTENERS.remove(binding)) {
                    binding.closeLocked();
                }
            }
        };
    }

    private static void notifyListeners(final String chartId) {
        eventBroker.publishRuntimeSync(new ChartDataUpdatedEvent(chartId));
    }

    private record ChartDataUpdatedEvent(String chartId) implements dev.turboism.sdk.event.EventBus.TurboismEvent {}

    private static final class ChartListenerBinding {
        private static final String OWNER_ID = "turboism.runtime.chart-data-registry";
        private final String chartId;
        private final Runnable callback;
        private Registration registration;

        private ChartListenerBinding(final String chartId, final Runnable callback) {
            this.chartId = chartId;
            this.callback = callback;
        }

        void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            registration = broker.subscribeInternal(
                    broker.pluginOwner(OWNER_ID),
                    ChartDataUpdatedEvent.class,
                    dev.turboism.sdk.event.EventPriority.NORMAL,
                    event -> {
                        if (event.chartId().equals(chartId)) {
                            callback.run();
                        }
                    });
        }

        void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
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

    /**
     * One series of rolling values in display units.
     *
     * @param name the name
     * @param values the values
     */
    public record ChartSeriesData(String name, List<Double> values) {
        /**
         * Creates a new {@code ChartSeriesData} instance.
         *
         * @param name the name
         * @param values the values
         */
        public ChartSeriesData {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
            values = List.copyOf(Objects.requireNonNull(values, "values"));
        }
    }

    /**
     * Immutable snapshot of all series published for one chart id.
     *
     * @param series the series
     */
    public record ChartData(List<ChartSeriesData> series) {
        /**
         * Creates a new {@code ChartData} instance.
         *
         * @param series the series
         */
        public ChartData {
            series = List.copyOf(Objects.requireNonNull(series, "series"));
        }
    }
}
