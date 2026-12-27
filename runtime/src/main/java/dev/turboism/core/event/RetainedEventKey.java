package dev.turboism.core.event;

import java.util.Objects;

/**
 * Composite retention key identifying one retained runtime observation slot by concrete event class
 * and per-instance key.
 *
 * <p>Single-slot retained events use {@link #singleSlot(Class)}, which shares a single sentinel
 * instance key so each concrete event class keeps only its latest publication. Multi-instance
 * retained events (such as concurrent host tables or parameter panels) use
 * {@link #of(Class, Object)} with a lightweight per-instance key so concurrent instances coexist
 * and can be evicted individually without pinning closed UI objects.</p>
 */
record RetainedEventKey(Class<?> eventType, Object instanceKey) {

    private static final Object DEFAULT_INSTANCE_KEY = new Object();

    RetainedEventKey {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(instanceKey, "instanceKey");
    }

    static RetainedEventKey singleSlot(final Class<?> eventType) {
        return new RetainedEventKey(eventType, DEFAULT_INSTANCE_KEY);
    }

    static RetainedEventKey of(final Class<?> eventType, final Object instanceKey) {
        return new RetainedEventKey(eventType, instanceKey);
    }
}
