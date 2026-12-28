package dev.turboism.sdk.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class SubscribeEventContractTest {

    @Test
    void annotationRetainsSubscriberOptionsAtRuntime() throws Exception {
        final Method method = Subscriber.class.getMethod("onEvent", SampleEvent.class);
        final SubscribeEvent annotation = method.getAnnotation(SubscribeEvent.class);

        assertEquals(EventPriority.HIGH, annotation.priority());
        assertEquals("", annotation.providerId());
        assertEquals("", annotation.eventId());

        final Method customMethod = Subscriber.class.getMethod("onCustom", PluginCustomEvent.class);
        final SubscribeEvent customAnnotation = customMethod.getAnnotation(SubscribeEvent.class);

        assertEquals(EventPriority.LOW, customAnnotation.priority());
        assertEquals(EventThreadAffinity.UI, customAnnotation.thread());
        assertEquals("dev.example.provider", customAnnotation.providerId());
        assertEquals("sync.completed", customAnnotation.eventId());
    }

    @Test
    void topLevelEventRemainsCompatibleWithLegacyEventBusMarker() {
        assertTrue(EventBus.TurboismEvent.class.isAssignableFrom(SampleEvent.class));
    }

    @Test
    void generatedCatalogSpiUsesTypedDirectHandlers() throws Exception {
        assertEquals(
                Class.class,
                GeneratedSubscriberCatalog.class.getMethod("entrypointType").getReturnType());
        assertTrue(EventSubscriberHandler.class.isAnnotationPresent(FunctionalInterface.class));
        assertEquals(
                void.class,
                EventSubscriberRegistrar.class
                        .getMethod(
                                "register",
                                Class.class,
                                EventPriority.class,
                                int.class,
                                String.class,
                                EventSubscriberHandler.class)
                        .getReturnType());
        assertEquals(
                void.class,
                EventSubscriberRegistrar.class
                        .getMethod(
                                "registerCustom",
                                String.class,
                                String.class,
                                EventPriority.class,
                                EventThreadAffinity.class,
                                int.class,
                                String.class,
                                EventSubscriberHandler.class)
                        .getReturnType());
    }

    private static final class Subscriber {

        @SubscribeEvent(priority = EventPriority.HIGH)
        public void onEvent(final SampleEvent event) {}

        @SubscribeEvent(
                priority = EventPriority.LOW,
                thread = EventThreadAffinity.UI,
                providerId = "dev.example.provider",
                eventId = "sync.completed")
        public void onCustom(final PluginCustomEvent event) {}
    }

    private record SampleEvent(String value) implements TurboismEvent {}
}
