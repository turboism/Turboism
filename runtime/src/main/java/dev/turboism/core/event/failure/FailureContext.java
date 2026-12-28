package dev.turboism.core.event.failure;

import dev.turboism.internal.Requirements;

/**
 * Privacy-safe scalar context supplied to exception-advice handlers.
 *
 * @param pluginId the plugin id
 * @param operationId the operation id
 * @param eventType the event type
 * @param exceptionType the exception type
 */
public record FailureContext(String pluginId, String operationId, String eventType, String exceptionType) {
    /**
     * Creates a new {@code FailureContext} instance.
     *
     * @param pluginId the plugin id
     * @param operationId the operation id
     * @param eventType the event type
     * @param exceptionType the exception type
     */
    public FailureContext {
        pluginId = Requirements.text(pluginId, "pluginId");
        operationId = Requirements.text(operationId, "operationId");
        eventType = Requirements.text(eventType, "eventType");
        exceptionType = Requirements.text(exceptionType, "exceptionType");
    }
}
