package dev.turboism.config;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes the {@link PluginConfigChangedEvent} phases of one plugin's configuration writes.
 *
 * <p>The pre-write phase runs synchronously on the writing thread so a subscriber can veto the
 * write before any byte reaches storage. A registry composed without a broker publishes nothing
 * and reports no veto, which keeps unit-level registries usable.</p>
 */
final class PluginConfigChangePublisher {

    private final RuntimeEventBroker eventBroker;
    private final String pluginId;

    PluginConfigChangePublisher(final RuntimeEventBroker eventBroker, final String pluginId) {
        this.eventBroker = eventBroker;
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
    }

    /**
     * Runs the synchronous pre-write phase.
     *
     * @return the retained veto reason, or empty when the write may proceed
     */
    Optional<String> before(final String documentPath, final Optional<String> key) {
        if (eventBroker == null) {
            return Optional.empty();
        }
        return eventBroker.publishRuntimeCancellableScoped(PluginConfigChangedEvent.Before.class, () -> {
            final PluginConfigChangedEvent.Before.Callback callback =
                    PluginConfigChangedEvent.Before.openCallback(pluginId, documentPath, key);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public PluginConfigChangedEvent.Before event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /** Publishes the committed phase of one write. */
    void committed(final String documentPath, final Optional<String> key) {
        publish(PluginConfigChangedEvent.On.class, new PluginConfigChangedEvent.On(pluginId, documentPath, key));
    }

    /** Publishes the settled phase of one write. */
    void settled(final String documentPath, final Optional<String> key, final boolean succeeded) {
        publish(
                PluginConfigChangedEvent.After.class,
                new PluginConfigChangedEvent.After(pluginId, documentPath, key, succeeded));
    }

    private void publish(
            final Class<? extends PluginConfigChangedEvent> eventType, final PluginConfigChangedEvent event) {
        if (eventBroker == null) {
            return;
        }
        try {
            eventBroker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            // Observation publication never changes whether the configuration was stored.
        }
    }
}
