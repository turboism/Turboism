package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import dev.turboism.sdk.event.TurboismEvent;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Event-driven notification published whenever the Cubism Editor external-application WebSocket
 * service changes connection state or active client sessions.
 *
 * <p>Emitted directly from the host's WebSocket state-change callback without timer polling.</p>
 *
 * @param status immutable status snapshot captured when the callback fired
 * @param activeSessions immutable list of active client sessions captured when the callback fired
 * @param occurredAt timestamp when the notification was observed
 */
@CubismEditor(from = "5.1.00")
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record ExternalAppLinkStateChangedEvent(
        ExternalAppLinkStatus status, List<ExternalAppSessionSummary> activeSessions, Instant occurredAt)
        implements TurboismEvent {

    /**
     * Validates non-null fields and defensively copies {@code activeSessions}.
     *
     * @param status status snapshot
     * @param activeSessions active client sessions
     * @param occurredAt observation timestamp
     */
    public ExternalAppLinkStateChangedEvent {
        status = Objects.requireNonNull(status, "status");
        activeSessions = activeSessions == null ? List.of() : List.copyOf(activeSessions);
        occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
    }
}
