package dev.turboism.kernel;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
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
final class PluginLifecycleEvents {

    private final RuntimeEventBroker eventBroker;
    private final KernelLog log;

    PluginLifecycleEvents(final RuntimeEventBroker eventBroker, final KernelLog log) {
        this.eventBroker = Objects.requireNonNull(eventBroker, "eventBroker");
        this.log = Objects.requireNonNull(log, "log");
    }

    /** Announces synchronously that the named phase is starting for one generation. */
    void phaseStarted(final String pluginId, final long generation, final PluginLifecycleEvent.Phase phase) {
        publishSyncQuietly(new PluginLifecycleEvent.Before(pluginId, generation, phase), phase);
    }

    /** Announces that the named phase reached its success point for one generation. */
    void phaseReached(final String pluginId, final long generation, final PluginLifecycleEvent.Phase phase) {
        publishQuietly(new PluginLifecycleEvent.On(pluginId, generation, phase), phase);
    }

    void loaded(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /** Load reached a terminal failure verdict (including a lane rejection). */
    void loadFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.FAILED);
    }

    /** Load exceeded its deadline; the fenced generation may still be retained. */
    void loadTimedOut(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.TIMED_OUT);
    }

    /** Published only once the generation's cleanup genuinely completed. */
    void unloaded(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /** Published when a generation is unloaded due to an unexpected worker crash or required-dependency crash. */
    void unloadedCrashed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.CRASHED);
    }

    /** Close reached a terminal failure verdict. */
    void unloadFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.FAILED);
    }

    /** Close exceeded its deadline; cleanup continues under retention. */
    void unloadTimedOut(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.UNLOAD, PluginLifecycleEvent.Outcome.TIMED_OUT);
    }

    /** Entrypoint enable callbacks completed. */
    void enabled(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.ENABLE, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /** Entrypoint enable callbacks failed. */
    void enableFailed(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.ENABLE, PluginLifecycleEvent.Outcome.FAILED);
    }

    /** Entrypoint disable callbacks completed. */
    void disabled(final String pluginId, final long generation) {
        publish(pluginId, generation, PluginLifecycleEvent.Phase.DISABLE, PluginLifecycleEvent.Outcome.SUCCEEDED);
    }

    /** Entrypoint disable callbacks failed for at least one entrypoint. */
    void disableFailed(final String pluginId, final long generation) {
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
