package dev.turboism.core.runtime.work;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.internal.Requirements;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owns one {@link PluginExecutorSet} per plugin id, created on first use from a single shared
 * budget configuration.
 *
 * <p>Isolation is per plugin: one plugin exhausting its queue or tripping its breaker cannot
 * affect another's executor. A generation claims its set at lifecycle fencing and releases it at
 * the terminal cleanup tail — releasing is a compare-and-remove against the captured set, so a
 * stale release can never shut down a newer generation's replacement. Backed by a concurrent
 * map, so lookup and creation are safe from any thread.</p>
 */
public final class PluginWorkExecutorRegistry {

    private final PluginWorkExecutorConfiguration configuration;
    private final Consumer<PluginWorkBudgetEvent> diagnosticSink;
    private final Clock clock;
    private final Function<String, ScheduledExecutorService> timeoutSchedulerFactory;
    private final ConcurrentMap<String, PluginExecutorSet> executors = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code PluginWorkExecutorRegistry} instance.
     *
     * @param workerCount the worker count
     * @param queueCapacity the queue capacity
     * @param diagnosticSink the diagnostic sink
     * @param clock the clock
     */
    public PluginWorkExecutorRegistry(
            int workerCount, int queueCapacity, Consumer<PluginWorkBudgetEvent> diagnosticSink, Clock clock) {
        this(500L, workerCount, queueCapacity, diagnosticSink, clock);
    }

    /**
     * Creates a new {@code PluginWorkExecutorRegistry} instance.
     *
     * @param timeoutMillis the timeout millis
     * @param workerCount the worker count
     * @param queueCapacity the queue capacity
     * @param diagnosticSink the diagnostic sink
     * @param clock the clock
     */
    public PluginWorkExecutorRegistry(
            long timeoutMillis,
            int workerCount,
            int queueCapacity,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            Clock clock) {
        this(
                PluginWorkExecutorConfiguration.of(
                        timeoutMillis,
                        Requirements.positive(workerCount, "workerCount"),
                        Requirements.positive(queueCapacity, "queueCapacity"),
                        50.0f),
                diagnosticSink,
                clock);
    }

    /**
     * Creates a registry with explicit work and shutdown budgets.
     *
     * @param configuration the configuration
     * @param diagnosticSink the diagnostic sink
     * @param clock the clock
     */
    public PluginWorkExecutorRegistry(
            PluginWorkExecutorConfiguration configuration,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            Clock clock) {
        this(configuration, diagnosticSink, clock, PluginWorkExecutor::createTimeoutScheduler);
    }

    /**
     * Creates a registry whose task executors each own a timer returned by the factory.
     *
     * @param configuration the configuration
     * @param diagnosticSink the diagnostic sink
     * @param clock the clock
     * @param timeoutSchedulerFactory the timeout scheduler factory
     */
    public PluginWorkExecutorRegistry(
            PluginWorkExecutorConfiguration configuration,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            Clock clock,
            Function<String, ScheduledExecutorService> timeoutSchedulerFactory) {
        this.timeoutSchedulerFactory = Objects.requireNonNull(timeoutSchedulerFactory, "timeoutSchedulerFactory");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @param pluginId the owning plugin, must not be blank
     * @return this plugin's task executor, created on first request and reused afterwards
     * @throws NullPointerException if {@code pluginId} is {@code null}
     * @throws IllegalArgumentException if {@code pluginId} is blank
     */
    public PluginWorkExecutor get(String pluginId) {
        return claim(pluginId).tasks();
    }

    /**
     * Claims this plugin's executor set for one generation, creating it on first use.
     *
     * <p>The returned set is the object a later {@link #release} must name: capturing it at
     * fencing is what makes the terminal release generation-safe.
     *
     * @param pluginId the owning plugin, must not be blank
     * @return the executor set currently mapped for the plugin
     */
    public PluginExecutorSet claim(String pluginId) {
        String id = Requirements.text(pluginId, "pluginId");
        return executors.computeIfAbsent(id, this::createSet);
    }

    /**
     * Releases the executor set a generation captured at fencing. If the registry still maps the
     * plugin to that set it is removed first; either way the captured set is shut down, so the
     * generation's worker, timeout and event threads die with it. When the registry already maps
     * a newer set, only the captured one is closed — a newer generation's executor is never
     * shut down by a stale release.
     *
     * @param pluginId the owning plugin, must not be blank
     * @param expected the set captured by this generation's earlier {@link #claim}
     */
    public void release(String pluginId, PluginExecutorSet expected) {
        String id = Requirements.text(pluginId, "pluginId");
        Objects.requireNonNull(expected, "expected");
        executors.remove(id, expected);
        expected.shutdown();
    }

    /**
     * Aborts the executor set a failed generation captured at fencing, without waiting for
     * running work.
     *
     * <p>A failed generation is already fenced and its event owner closed, so a graceful
     * shutdown has nothing admissible left to drain; waiting for it would only delay the
     * startup path that reported the failure. The capture stays compare-and-remove safe: a
     * newer generation's set is never touched.</p>
     *
     * @param pluginId the owning plugin, must not be blank
     * @param expected the set captured by this generation's earlier {@link #claim}
     */
    public void discard(String pluginId, PluginExecutorSet expected) {
        String id = Requirements.text(pluginId, "pluginId");
        Objects.requireNonNull(expected, "expected");
        executors.remove(id, expected);
        expected.discard();
    }

    /**
     * Returns this plugin's event-delivery lane, creating the executor set and the lane on first
     * use. The lane is lazily constructed inside the set, so plugins that never receive events
     * pay no lane cost.
     *
     * @param pluginId the owning plugin, must not be blank
     * @return the serial event-delivery lane for this plugin
     */
    public PluginEventLane eventLane(String pluginId) {
        return claim(pluginId).events();
    }

    /**
     * Returns this plugin's long-task lane, creating the executor set and the lane on first
     * use. The lane is lazily constructed inside the set, so plugins that never run long work
     * pay no lane cost.
     *
     * @param pluginId the owning plugin, must not be blank
     * @return the bounded, interrupt-free long-task lane for this plugin
     */
    public PluginLongLane longLane(String pluginId) {
        return claim(pluginId).longLane();
    }

    /**
     * Convenience for {@link PluginWorkExecutor#submitCompletion} that creates the plugin's executor if
     * it does not exist yet.
     *
     * @param pluginId the owning plugin, must not be blank
     * @param task the task being run, used to attribute diagnostics
     * @param work the body to run
     * @return the admission decision plus a stage completing with the work's terminal result
     */
    public PluginWorkSubmission submitCompletion(String pluginId, PluginTask task, Runnable work) {
        return get(pluginId).submitCompletion(task, work);
    }

    /**
     * Registers callbacks notified whenever the plugin's completion lane releases a queue slot or
     * closes.
     *
     * @param pluginId the owning plugin, must not be blank
     * @param onSlotReleased callback invoked when a completion-lane queue slot becomes available
     * @param onLaneClosed callback invoked when this executor shuts down or is discarded
     * @return an idempotent unsubscribe callback
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code pluginId} is blank
     */
    public Runnable onCompletionLaneActivity(String pluginId, Runnable onSlotReleased, Runnable onLaneClosed) {
        return claim(pluginId).onCompletionLaneActivity(onSlotReleased, onLaneClosed);
    }

    /**
     * Removes this plugin's executor set and shuts it down; a later {@link #get} creates a fresh
     * one.
     *
     * <p>A no-op when the plugin has no executor.
     *
     * @param pluginId the owning plugin, must not be blank
     * @throws IllegalArgumentException if {@code pluginId} is blank
     */
    public void shutdown(String pluginId) {
        String id = Requirements.text(pluginId, "pluginId");
        PluginExecutorSet set = executors.remove(id);
        if (set != null) {
            set.shutdown();
        }
    }

    /**
     * Removes and shuts down every registered executor set.
     *
     * <p>Each entry is removed with a compare-and-remove, so an executor replaced concurrently is left
     * to its new owner rather than shut down from under it.
     */
    public void shutdownAll() {
        executors.forEach((pluginId, set) -> {
            if (executors.remove(pluginId, set)) {
                set.shutdown();
            }
        });
    }

    private PluginExecutorSet createSet(String pluginId) {
        return new PluginExecutorSet(
                pluginId, configuration, diagnosticSink, clock, timeoutSchedulerFactory.apply(pluginId));
    }
}
