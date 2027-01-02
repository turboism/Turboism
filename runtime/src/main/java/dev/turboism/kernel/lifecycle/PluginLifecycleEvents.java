package dev.turboism.kernel.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.logging.KernelLogSink;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import java.util.Objects;

/**
 * Narrow publisher of runtime-owned {@link PluginLifecycleEvent} observations.
 *
 * <p>Only verdict points call this: an event reports the outcome the lifecycle
 * actually reached, never an aspiration. Publication is best-effort — a failing
 * broker or a torn-down session must never change a lifecycle verdict, so every
 * emission failure is diagnosed to the log and swallowed.</p>
 *
 * <p>Each verdict is published as an ordered trio: {@code Before} when the phase
 * starts, {@code On} when the phase reaches its success point, and
 * {@code After} once the verdict settles. {@code Before} and {@code On} therefore
 * never appear without their {@code After}.</p>
 */
public final class PluginLifecycleEvents {

    private final RuntimeEventBroker eventBroker;
    private final KernelLogSink log;

    /**
     * Creates a lifecycle event publisher.
     *
     * @param eventBroker runtime event broker
     * @param log kernel log sink
     */
    public PluginLifecycleEvents(final RuntimeEventBroker eventBroker, final KernelLogSink log) {
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Announces synchronously that the named phase is starting for one generation.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     * @param phase lifecycle phase
     */
    public void phaseStarted(final String pluginId, final long generation, final PluginLifecycleEvent.Phase phase) {
        publishSyncQuietly(new PluginLifecycleEvent.Before(pluginId, generation, phase), phase);
    }

    /**
     * Announces that the named phase reached its success point for one generation.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     * @param phase lifecycle phase
     */
    public void phaseReached(final String pluginId, final long generation, final PluginLifecycleEvent.Phase phase) {
        publishQuietly(new PluginLifecycleEvent.On(pluginId, generation, phase), phase);
    }

    /**
     * Publishes a successful load verdict for one generation.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void loaded(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /**
     * Publishes a terminal load failure verdict (including a lane rejection).
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void loadFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.FAILED);
    }

    /**
     * Publishes a load timeout verdict; the fenced generation may still be retained.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void loadTimedOut(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.TIMED_OUT);
    }

    /**
     * Publishes an unload success verdict once the generation's cleanup genuinely completed.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void unloaded(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /**
     * Publishes an unload verdict when a generation is unloaded due to an unexpected worker crash
     * or required-dependency crash.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void unloadedCrashed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.CRASHED);
    }

    /**
     * Publishes a terminal unload failure verdict.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void unloadFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.FAILED);
    }

    /**
     * Publishes an unload timeout verdict; cleanup continues under retention.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void unloadTimedOut(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.TIMED_OUT);
    }

    /**
     * Publishes an enable success verdict once entrypoint enable callbacks completed.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void enabled(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.ENABLE, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /**
     * Publishes an enable failure verdict when entrypoint enable callbacks failed.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void enableFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.ENABLE, PluginLifecycleEvent.Outcome.FAILED);
    }

    /**
     * Publishes a disable success verdict once entrypoint disable callbacks completed.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void disabled(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.DISABLE, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /**
     * Publishes a disable failure verdict when at least one entrypoint disable callback failed.
     *
     * @param pluginId plugin identifier
     * @param generation plugin generation number
     */
    public void disableFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.DISABLE, PluginLifecycleEvent.Outcome.FAILED);
    }

    private void publish(
            final String pluginId,
            final long generation,
            final PluginLifecycleEvent.Phase phase,
            final PluginLifecycleEvent.Outcome outcome) {
        final PluginLifecycleEvent verdict = new PluginLifecycleEvent(pluginId, generation, phase, outcome);
        if (eventBroker.hasExactObserversFor(PluginLifecycleEvent.class)) {
            publishQuietly(verdict, phase);
        }
        publishQuietly(new PluginLifecycleEvent.After(verdict), phase);
    }

    private void publishQuietly(final dev.turboism.sdk.event.TurboismEvent event, final Object detail) {
        try {
            eventBroker.publishRuntime(event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            log.error("plugin-lifecycle", "Plugin lifecycle event publication failed safely: " + detail, failure);
        }
    }

    private void publishSyncQuietly(final dev.turboism.sdk.event.TurboismEvent event, final Object detail) {
        try {
            eventBroker.publishRuntimeSync(event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            log.error("plugin-lifecycle", "Plugin lifecycle event publication failed safely: " + detail, failure);
        }
    }
}
