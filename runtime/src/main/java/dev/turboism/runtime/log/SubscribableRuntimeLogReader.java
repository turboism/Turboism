package dev.turboism.runtime.log;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeLogReader;

/**
 * Runtime-internal extension of {@link RuntimeLogReader} that pushes update notifications to
 * subscribers whenever a new log entry is appended, eliminating UI polling timers.
 */
public interface SubscribableRuntimeLogReader extends RuntimeLogReader {

    /**
     * Registers a listener invoked whenever new log lines are recorded.
     *
     * @param listener callback invoked on log updates
     * @return registration that unsubscribes the listener when closed
     */
    Registration subscribe(Runnable listener);
}
