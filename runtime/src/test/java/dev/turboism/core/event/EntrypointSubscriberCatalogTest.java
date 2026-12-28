package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import org.junit.jupiter.api.Test;

class EntrypointSubscriberCatalogTest {

    @Test
    void catalogsAnnotatedMethodsInCanonicalOrder() {
        final List<EventSubscriberDescriptor> descriptors =
                new EntrypointSubscriberCatalog().inspect(List.of(new OrderedSubscriber()));

        assertEquals(2, descriptors.size());
        assertEquals("alpha", descriptors.get(0).method().getName());
        assertEquals(EventPriority.HIGH, descriptors.get(0).priority());
        assertEquals("zeta", descriptors.get(1).method().getName());
        assertEquals(0, descriptors.get(0).entrypointOrdinal());
        assertEquals(0, descriptors.get(0).methodOrdinal());
        assertEquals(1, descriptors.get(1).methodOrdinal());
    }

    @Test
    void rejectsInvalidSubscriberSignaturesBeforeRegistration() {
        final EntrypointSubscriberCatalog catalog = new EntrypointSubscriberCatalog();

        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new InvalidReturnSubscriber())));
        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new InvalidParameterSubscriber())));
        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new NonPublicSubscriber())));
    }

    @Test
    void catalogsValidCustomEventSubscribersAndRejectsInvalidCustomConfigurations() {
        final EntrypointSubscriberCatalog catalog = new EntrypointSubscriberCatalog();

        final List<EventSubscriberDescriptor> descriptors = catalog.inspect(List.of(new ValidCustomSubscriber()));
        assertEquals(1, descriptors.size());
        final EventSubscriberDescriptor descriptor = descriptors.get(0);
        assertTrue(descriptor.isCustomEvent());
        assertEquals(PluginCustomEvent.class, descriptor.eventType());
        assertEquals("dev.example.provider", descriptor.customProviderId());
        assertEquals("sync.completed", descriptor.customEventId());
        assertEquals(EventPriority.HIGH, descriptor.priority());
        assertEquals(EventThreadAffinity.UI, descriptor.threadAffinity());
        assertEquals("onCustom", descriptor.method().getName());

        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new BareCustomSubscriber())));
        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new MissingEventIdSubscriber())));
        assertThrows(IllegalArgumentException.class, () -> catalog.inspect(List.of(new BlankTopicSubscriber())));
        assertThrows(
                IllegalArgumentException.class,
                () -> catalog.inspect(List.of(new CustomTopicOnTypedEventSubscriber())));
    }

    public static final class OrderedSubscriber {

        @SubscribeEvent
        public void zeta(final TestEvent event) {}

        @SubscribeEvent(priority = EventPriority.HIGH)
        public void alpha(final TestEvent event) {}
    }

    public static final class ValidCustomSubscriber {

        @SubscribeEvent(
                providerId = "dev.example.provider",
                eventId = "sync.completed",
                priority = EventPriority.HIGH,
                thread = EventThreadAffinity.UI)
        public void onCustom(final PluginCustomEvent event) {}
    }

    public static final class BareCustomSubscriber {

        @SubscribeEvent
        public void onCustom(final PluginCustomEvent event) {}
    }

    public static final class MissingEventIdSubscriber {

        @SubscribeEvent(providerId = "dev.example.provider")
        public void onCustom(final PluginCustomEvent event) {}
    }

    public static final class BlankTopicSubscriber {

        @SubscribeEvent(providerId = "dev.example.provider", eventId = "   ")
        public void onCustom(final PluginCustomEvent event) {}
    }

    public static final class CustomTopicOnTypedEventSubscriber {

        @SubscribeEvent(providerId = "dev.example.provider", eventId = "sync.completed")
        public void onTyped(final TestEvent event) {}
    }

    public static final class InvalidReturnSubscriber {

        @SubscribeEvent
        public boolean invalid(final TestEvent event) {
            return false;
        }
    }

    public static final class InvalidParameterSubscriber {

        @SubscribeEvent
        public void invalid(final String value) {}
    }

    public static final class NonPublicSubscriber {

        @SubscribeEvent
        private void invalid(final TestEvent event) {}
    }

    private record TestEvent(String value) implements TurboismEvent {}
}
