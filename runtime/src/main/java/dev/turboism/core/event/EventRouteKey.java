package dev.turboism.core.event;

import java.util.Objects;

/** Logical public event route identified by declaring provider ID and exported event ID. */
record EventRouteKey(String providerId, String eventId) {

    EventRouteKey {
        providerId = Objects.requireNonNull(providerId, "providerId");
        eventId = Objects.requireNonNull(eventId, "eventId");
    }

    @Override
    public String toString() {
        return providerId + ":" + eventId;
    }
}
