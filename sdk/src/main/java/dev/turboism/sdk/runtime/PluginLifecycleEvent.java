package dev.turboism.sdk.runtime;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned observation of one plugin lifecycle verdict.
 *
 * <p>The runtime publishes this event when a plugin load or unload attempt settles.
 * A {@link Phase#LOAD} event reports the construct, init, enable, and commit verdict.
 * A {@link Phase#UNLOAD} event reports the fenced disable, shutdown, and cleanup verdict.
 * The payload carries only the plugin id, admitted generation, phase, and outcome; it
 * never exposes a {@link Throwable}, classloader, scope, or runtime handle.</p>
 *
 * <p>Guarantees for observers:</p>
 * <ul>
 *   <li>The runtime publishes {@link Outcome#SUCCEEDED} for {@link Phase#LOAD} only after
 *       the generation commits and activates. A timed-out load reports
 *       {@link Outcome#TIMED_OUT}, even if its fenced worker later finishes.</li>
 *   <li>The runtime publishes {@link Outcome#SUCCEEDED} for {@link Phase#UNLOAD} only after
 *       cleanup completes. A close that exceeds its deadline reports {@link Outcome#TIMED_OUT};
 *       if retained cleanup finishes later, a separate {@link Outcome#SUCCEEDED} event follows.</li>
 *   <li>{@link #generation()} separates reloads of the same plugin id. A {@link Phase#LOAD}
 *       failure before generation admission reports {@link #NO_ADMITTED_GENERATION}.</li>
 *   <li>The runtime delivers live observations only and does not replay prior verdicts.
 *       Subscription requires the {@code turboism.plugin.lifecycle.observe} permission.</li>
 * </ul>
 *
 * @param pluginId the plugin ID
 * @param generation the generation
 * @param phase the phase
 * @param outcome the outcome
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record PluginLifecycleEvent(String pluginId, long generation, Phase phase, Outcome outcome)
        implements TurboismEvent {

    /**
     * {@link #generation()} value reported when a load failed before the runtime
     * admitted an event-owner generation for the attempt.
     */
    public static final long NO_ADMITTED_GENERATION = -1L;

    /**
     * Creates a new {@code PluginLifecycleEvent} instance.
     *
     * @param pluginId the plugin ID
     * @param generation the generation
     * @param phase the phase
     * @param outcome the outcome
     */
    public PluginLifecycleEvent {
        pluginId = requireId(pluginId);
        if (generation < NO_ADMITTED_GENERATION) {
            throw new IllegalArgumentException("generation must not be negative");
        }
        phase = Objects.requireNonNull(phase, "phase");
        outcome = Objects.requireNonNull(outcome, "outcome");
    }

    /**
     * The lifecycle transition whose verdict this event reports.
     *
     * <p>{@link #LOAD} covers the whole construct/init/enable/commit sequence and
     * {@link #UNLOAD} the whole fenced disable/shutdown/scope/classloader cleanup.
     * {@link #ENABLE} and {@link #DISABLE} report the entrypoint callbacks alone, so an
     * observer can separate "the entrypoint enabled" from "the generation committed".</p>
     */
    public enum Phase {
        /** Plugin construct/init/enable/commit. */
        LOAD,
        /** Plugin entrypoint enable callbacks alone, before the generation commits. */
        ENABLE,
        /** Plugin entrypoint disable callbacks alone, before shutdown and scope close. */
        DISABLE,
        /** Plugin fenced disable/shutdown/scope/classloader cleanup. */
        UNLOAD
    }

    /** The verdict the phase reached. */
    public enum Outcome {
        /** The phase committed; for UNLOAD this includes completed cleanup. */
        SUCCEEDED,
        /** The phase failed with a terminal verdict. */
        FAILED,
        /** The phase exceeded its bounded deadline; the fenced generation may be
         *  retained until its in-flight work actually settles. */
        TIMED_OUT,
        /** The plugin's runtime worker terminated unexpectedly (or a required dependency
         *  crashed) and the runtime unloaded the affected generation. */
        CRASHED
    }

    /**
     * Sealed event family covering the synchronous {@link Before} observation
     * ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}; non-cancellable and must not
     * block the host thread) and the asynchronous {@link On} and {@link After} phase observations
     * ({@link TurboismEvent.DeliveryMode#ASYNC}) for a plugin lifecycle transition.
     */
    public sealed interface Family extends TurboismEvent permits Before, On, After {}

    /**
     * State published when the runtime starts one lifecycle phase.
     *
     * @param pluginId the admitted plugin id, never blank
     * @param admittedGeneration the event-owner generation the phase belongs to
     * @param phase the phase that is starting
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    public record Before(String pluginId, long admittedGeneration, Phase phase) implements Family {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param pluginId the plugin ID
         * @param admittedGeneration the admitted generation
         * @param phase the phase
         */
        public Before {
            pluginId = requireId(pluginId);
            if (admittedGeneration < NO_ADMITTED_GENERATION) {
                throw new IllegalArgumentException("admittedGeneration must not be less than NO_ADMITTED_GENERATION");
            }
            phase = Objects.requireNonNull(phase, "phase");
        }
    }

    /**
     * State published when a lifecycle phase reaches its intermediate success point,
     * such as completed entrypoint callbacks for {@link Phase#ENABLE} and {@link Phase#DISABLE}.
     *
     * @param pluginId the admitted plugin id, never blank
     * @param admittedGeneration the event-owner generation the phase belongs to
     * @param phase the phase that reached its success point
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record On(String pluginId, long admittedGeneration, Phase phase) implements Family {
        /**
         * Creates a new {@code On} instance.
         *
         * @param pluginId the plugin ID
         * @param admittedGeneration the admitted generation
         * @param phase the phase
         */
        public On {
            pluginId = requireId(pluginId);
            if (admittedGeneration < NO_ADMITTED_GENERATION) {
                throw new IllegalArgumentException("admittedGeneration must not be less than NO_ADMITTED_GENERATION");
            }
            phase = Objects.requireNonNull(phase, "phase");
        }
    }

    /**
     * State published after one lifecycle phase settled with {@code verdict}.
     *
     * @param verdict the settled verdict this state reports
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    public record After(PluginLifecycleEvent verdict) implements Family {
        /**
         * Creates a new {@code After} instance.
         *
         * @param verdict the verdict
         */
        public After {
            verdict = Objects.requireNonNull(verdict, "verdict");
        }
    }

    private static String requireId(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        if (pluginId.isBlank()) {
            throw new IllegalArgumentException("pluginId must not be blank");
        }
        return pluginId;
    }
}
