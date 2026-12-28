package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberRegistrar;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.GeneratedSubscriberCatalog;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.io.ByteArrayInputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class PluginCustomEventRoutingTest {

    private static final String PROVIDER_A = "dev.example.provider-a";
    private static final String PROVIDER_B = "dev.example.provider-b";
    private static final String CONSUMER = "dev.example.consumer";
    private static final String TOPIC_PING = "demo.ping";
    private static final String TOPIC_PONG = "demo.pong";
    private static final String ENVELOPE_TYPE = PluginCustomEvent.class.getName();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-23T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void payloadSanitizationEnforcesImmutabilityPureDataAndBounds() {
        final byte[] rawBytes = new byte[] {1, 2, 3, 4};
        final List<Object> nestedList = new ArrayList<>();
        nestedList.add("alpha");
        nestedList.add(42);
        nestedList.add(null);
        final Map<String, Object> nestedMap = new LinkedHashMap<>();
        nestedMap.put("flag", true);
        nestedMap.put("empty", null);
        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("bytes", rawBytes);
        input.put("list", nestedList);
        input.put("nested", nestedMap);
        input.put("ratio", 1.5d);

        final PluginCustomEvent event = new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", input);

        // Mutating caller inputs must not affect the immutable envelope payload.
        rawBytes[0] = 99;
        nestedList.add("mutated");
        nestedMap.put("flag", false);
        input.put("extra", "mutated");

        assertArrayEquals(new byte[] {1, 2, 3, 4}, (byte[]) event.payload().get("bytes"));
        assertEquals(List.of("alpha", 42), ((List<?>) event.payload().get("list")).subList(0, 2));
        assertNull(((List<?>) event.payload().get("list")).get(2));
        assertEquals(3, ((List<?>) event.payload().get("list")).size());
        assertEquals(true, ((Map<?, ?>) event.payload().get("nested")).get("flag"));
        assertFalse(event.payload().containsKey("extra"));
        assertThrows(UnsupportedOperationException.class, () -> event.payload().remove("str"));

        // Reject forbidden types (Path, arbitrary Java objects, non-String keys).
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", Map.of("path", Path.of("/tmp"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", Map.of("obj", new Object())));
        final Map<Object, Object> nonStringKey = new HashMap<>();
        nonStringKey.put(123, "bad");
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", Map.of("badMap", nonStringKey)));

        // Reject exceeding MAX_PAYLOAD_DEPTH.
        Map<String, Object> deep = Map.of("leaf", "ok");
        for (int i = 0; i < PluginCustomEvent.MAX_PAYLOAD_DEPTH + 2; i++) {
            deep = Map.of("next", deep);
        }
        final Map<String, Object> tooDeep = deep;
        assertThrows(
                IllegalArgumentException.class, () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", tooDeep));

        // Reject exceeding MAX_PAYLOAD_ENTRIES.
        final Map<String, Object> tooMany = new LinkedHashMap<>();
        for (int i = 0; i <= PluginCustomEvent.MAX_PAYLOAD_ENTRIES; i++) {
            tooMany.put("k" + i, i);
        }
        assertThrows(
                IllegalArgumentException.class, () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", tooMany));

        // Reject exceeding MAX_PAYLOAD_BYTES.
        final byte[] oversized = new byte[PluginCustomEvent.MAX_PAYLOAD_BYTES + 1];
        assertThrows(
                IllegalArgumentException.class,
                () -> new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.0.0", Map.of("blob", oversized)));
    }

    @Test
    void manifestParserAdmitsMultipleEnvelopeExportsWithDistinctIds() throws Exception {
        final String json = """
                {
                  "schemaVersion": 4,
                  "format": "turboism.plugin.meta",
                  "id": "dev.example.multi-export",
                  "name": "Multi Export",
                  "version": "1.0.0",
                  "entrypoints": ["dev.example.MultiExportPlugin"],
                  "turboismApi": "[0.68.0,1.0.0)",
                  "authors": [{"name": "Example"}],
                  "website": "https://example.invalid",
                  "resources": [],
                  "license": "MIT",
                  "i18n": {
                    "baseName": "META-INF/turboism/i18n/messages",
                    "locales": ["base"]
                  },
                  "category": "modeling",
                  "tags": [],
                  "eventExports": [
                    {
                      "id": "demo.ping",
                      "contractVersion": "1.0.0",
                      "eventType": "dev.turboism.sdk.event.PluginCustomEvent"
                    },
                    {
                      "id": "demo.pong",
                      "contractVersion": "1.1.0",
                      "eventType": "dev.turboism.sdk.event.PluginCustomEvent"
                    }
                  ]
                }
                """;
        final PluginDescriptor parsed =
                new PluginDescriptorParser().parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, parsed.eventExports().size());
        assertEquals("demo.ping", parsed.eventExports().get(0).id());
        assertEquals("demo.pong", parsed.eventExports().get(1).id());
    }

    @Test
    void multipleProvidersAndTopicsRouteIndependentlyWithoutCrossTalk() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try {
            final PluginDescriptor providerADesc = descriptor(
                    PROVIDER_A,
                    "1.2.0",
                    List.of(),
                    List.of(
                            new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.0.0", ENVELOPE_TYPE),
                            new CorePluginDescriptor.CoreEventExport(TOPIC_PONG, "1.1.0", ENVELOPE_TYPE)),
                    List.of());
            final PluginDescriptor providerBDesc = descriptor(
                    PROVIDER_B,
                    "1.0.0",
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "2.0.0", ENVELOPE_TYPE)),
                    List.of());
            final PluginDescriptor consumerDesc = descriptor(
                    CONSUMER,
                    "1.0.0",
                    List.of(
                            new CorePluginDescriptor.CoreDependencyRef(
                                    PROVIDER_A, "required", "[1.0.0,2.0.0)", "after", Optional.empty()),
                            new CorePluginDescriptor.CoreDependencyRef(
                                    PROVIDER_B, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(
                            new CorePluginDescriptor.CoreEventImport(
                                    PROVIDER_A, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true),
                            new CorePluginDescriptor.CoreEventImport(
                                    PROVIDER_B, TOPIC_PING, "[2.0.0,3.0.0)", ENVELOPE_TYPE, true)));

            broker.preflight(providerADesc);
            broker.preflight(providerBDesc);
            broker.preflight(consumerDesc);

            final RuntimeEventBroker.Owner providerA = broker.admit(providerADesc);
            final RuntimeEventBroker.Owner providerB = broker.admit(providerBDesc);
            final RuntimeEventBroker.Owner consumer = broker.admit(consumerDesc);
            final RuntimeEventBroker.Owner rootListener = broker.admit("dev.example.root-listener");

            final CountDownLatch pingALatch = new CountDownLatch(1);
            final CountDownLatch pingBLatch = new CountDownLatch(1);
            final AtomicReference<PluginCustomEvent> receivedA = new AtomicReference<>();
            final AtomicReference<PluginCustomEvent> receivedB = new AtomicReference<>();
            final AtomicInteger rootCount = new AtomicInteger();

            broker.subscribeCustom(consumer.key(), PROVIDER_A, TOPIC_PING, EventPriority.NORMAL, event -> {
                receivedA.set(event);
                pingALatch.countDown();
            });
            broker.subscribeCustom(consumer.key(), PROVIDER_B, TOPIC_PING, EventPriority.NORMAL, event -> {
                receivedB.set(event);
                pingBLatch.countDown();
            });
            broker.subscribe(rootListener.key(), TurboismEvent.class, ignored -> rootCount.incrementAndGet());

            providerA.activate();
            providerB.activate();
            consumer.activate();
            rootListener.activate();

            broker.publishCustom(providerA.key(), TOPIC_PING, Map.of("source", "A"));
            broker.publishCustom(providerA.key(), TOPIC_PONG, Map.of("source", "A-pong"));
            broker.publishCustom(providerB.key(), TOPIC_PING, Map.of("source", "B"));

            assertTrue(pingALatch.await(1, TimeUnit.SECONDS));
            assertTrue(pingBLatch.await(1, TimeUnit.SECONDS));
            assertEquals(PROVIDER_A, receivedA.get().providerId());
            assertEquals(TOPIC_PING, receivedA.get().eventId());
            assertEquals("1.0.0", receivedA.get().contractVersion());
            assertEquals("A", receivedA.get().payload().get("source"));

            assertEquals(PROVIDER_B, receivedB.get().providerId());
            assertEquals(TOPIC_PING, receivedB.get().eventId());
            assertEquals("2.0.0", receivedB.get().contractVersion());
            assertEquals("B", receivedB.get().payload().get("source"));
            assertEquals(0, rootCount.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void undeclaredConsumerRawSubscriptionAndVersionMismatchAreRejected() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try {
            final PluginDescriptor providerDesc = descriptor(
                    PROVIDER_A,
                    "1.4.0",
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.2.0", ENVELOPE_TYPE)),
                    List.of());
            final RuntimeEventBroker.Owner provider = broker.admit(providerDesc);
            provider.activate();

            final RuntimeEventBroker.Owner undeclared =
                    broker.admit(descriptor("dev.example.undeclared", "1.0.0", List.of(), List.of(), List.of()));
            undeclared.activate();

            // Undeclared consumer cannot subscribe to custom topic.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.subscribeCustom(
                            undeclared.key(), PROVIDER_A, TOPIC_PING, EventPriority.NORMAL, ignored -> {}));

            // Raw subscribe(PluginCustomEvent.class, ...) is always rejected.
            final IllegalArgumentException rawSubscribeFailure = assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.subscribe(undeclared.key(), PluginCustomEvent.class, ignored -> {}));
            assertTrue(rawSubscribeFailure.getMessage().contains("@SubscribeEvent(providerId = ..., eventId = ...)"));
            assertTrue(rawSubscribeFailure.getMessage().contains("subscribeCustom(providerId, eventId, ...)"));

            // Undeclared provider cannot publish custom topic.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.publishCustom(undeclared.key(), TOPIC_PING, Map.of("forged", true)));

            // Consumer cannot forge a PluginCustomEvent under provider's identity.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.publish(
                            undeclared.key(), new PluginCustomEvent(PROVIDER_A, TOPIC_PING, "1.2.0", Map.of())));

            // Incompatible contractVersion range is rejected at admit.
            final PluginDescriptor badContractConsumer = descriptor(
                    "dev.example.bad-contract",
                    "1.0.0",
                    List.of(new CorePluginDescriptor.CoreDependencyRef(
                            PROVIDER_A, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventImport(
                            PROVIDER_A, TOPIC_PING, "[2.0.0,3.0.0)", ENVELOPE_TYPE, true)));
            assertThrows(IllegalArgumentException.class, () -> broker.admit(badContractConsumer));

            // Incompatible dependency version range is rejected at admit.
            final PluginDescriptor badDepConsumer = descriptor(
                    "dev.example.bad-dep",
                    "1.0.0",
                    List.of(new CorePluginDescriptor.CoreDependencyRef(
                            PROVIDER_A, "required", "[2.0.0,3.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventImport(
                            PROVIDER_A, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));
            assertThrows(IllegalArgumentException.class, () -> broker.admit(badDepConsumer));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void hotReloadFencesStaleProviderGenerationAndCleansUpClosedConsumer() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try {
            final PluginDescriptor providerDesc = descriptor(
                    PROVIDER_A,
                    "1.0.0",
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.0.0", ENVELOPE_TYPE)),
                    List.of());
            final PluginDescriptor consumerDesc = descriptor(
                    CONSUMER,
                    "1.0.0",
                    List.of(new CorePluginDescriptor.CoreDependencyRef(
                            PROVIDER_A, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventImport(
                            PROVIDER_A, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));

            final RuntimeEventBroker.Owner gen1 = broker.admit(providerDesc);
            final RuntimeEventBroker.Owner consumer = broker.admit(consumerDesc);
            final AtomicInteger deliveries = new AtomicInteger();
            final CountDownLatch afterReload = new CountDownLatch(1);
            final Registration reg =
                    broker.subscribeCustom(consumer.key(), PROVIDER_A, TOPIC_PING, EventPriority.NORMAL, event -> {
                        deliveries.incrementAndGet();
                        if ("gen2".equals(event.payload().get("gen"))) {
                            afterReload.countDown();
                        }
                    });
            gen1.activate();
            consumer.activate();

            // Admit and activate replacement generation 2.
            final RuntimeEventBroker.Owner gen2 = broker.admit(providerDesc);
            assertDoesNotThrow(() -> broker.publishCustom(gen1.key(), TOPIC_PING, Map.of("gen", "gen1-before")));
            gen2.activate();

            // Old generation 1 is fenced and cannot publish.
            assertThrows(
                    IllegalStateException.class,
                    () -> broker.publishCustom(gen1.key(), TOPIC_PING, Map.of("gen", "gen1-stale")));
            // New generation 2 resumes seamlessly.
            broker.publishCustom(gen2.key(), TOPIC_PING, Map.of("gen", "gen2"));
            assertTrue(afterReload.await(1, TimeUnit.SECONDS));

            // Closing consumer removes all custom topic subscriptions.
            reg.close();
            consumer.beginClosing();
            assertTrue(consumer.awaitQuiescence(Duration.ofSeconds(1)));
            consumer.close();

            final int countAfterClose = deliveries.get();
            broker.publishCustom(gen2.key(), TOPIC_PING, Map.of("gen", "after-close"));
            gen1.beginClosing();
            assertTrue(gen1.awaitQuiescence(Duration.ofSeconds(1)));
            gen1.close();
            gen2.beginClosing();
            assertTrue(gen2.awaitQuiescence(Duration.ofSeconds(1)));
            gen2.close();
            assertEquals(countAfterClose, deliveries.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void pluginEventBusEnforcesPublishAndSubscribePermissionsForCustomEvents() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try {
            final PluginDescriptor providerDesc = descriptor(
                    PROVIDER_A,
                    "1.0.0",
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.0.0", ENVELOPE_TYPE)),
                    List.of());
            final RuntimeEventBroker.Owner provider = broker.admit(providerDesc);
            provider.activate();

            final PluginEventBus subscribeOnlyBus = new PluginEventBus(
                    broker,
                    provider.key(),
                    PermissionChecker.from(List.of(permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> subscribeOnlyBus.publishCustom(TOPIC_PING, Map.of("k", "v")));

            final PluginEventBus publishOnlyBus = new PluginEventBus(
                    broker,
                    provider.key(),
                    PermissionChecker.from(List.of(permission(PermissionIds.TURBOISM_EVENT_PUBLISH))));
            assertThrows(
                    CubismPermissionException.class,
                    () -> publishOnlyBus.subscribeCustom(PROVIDER_A, TOPIC_PING, ignored -> {}));
            assertDoesNotThrow(() -> publishOnlyBus.publishCustom(TOPIC_PING, Map.of("k", "v")));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void annotatedCustomEventRoutesThroughGeneratedCatalogAndReflectionFallback() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(CLOCK, 1, 8);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try {
            final PluginDescriptor providerDesc = descriptor(
                    PROVIDER_A,
                    "1.0.0",
                    List.of(),
                    List.of(
                            new CorePluginDescriptor.CoreEventExport(TOPIC_PING, "1.0.0", ENVELOPE_TYPE),
                            new CorePluginDescriptor.CoreEventExport(TOPIC_PONG, "1.0.0", ENVELOPE_TYPE)),
                    List.of());
            final PluginDescriptor generatedConsumerDesc = descriptor(
                    "dev.example.consumer-generated",
                    "1.0.0",
                    List.of(new CorePluginDescriptor.CoreDependencyRef(
                            PROVIDER_A, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventImport(
                            PROVIDER_A, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));
            final PluginDescriptor reflectiveConsumerDesc = descriptor(
                    "dev.example.consumer-reflective",
                    "1.0.0",
                    List.of(new CorePluginDescriptor.CoreDependencyRef(
                            PROVIDER_A, "required", "[1.0.0,2.0.0)", "after", Optional.empty())),
                    List.of(),
                    List.of(new CorePluginDescriptor.CoreEventImport(
                            PROVIDER_A, TOPIC_PING, "[1.0.0,2.0.0)", ENVELOPE_TYPE, true)));
            final PluginDescriptor unauthorizedConsumerDesc =
                    descriptor("dev.example.consumer-unauthorized", "1.0.0", List.of(), List.of(), List.of());

            final RuntimeEventBroker.Owner provider = broker.admit(providerDesc);
            final RuntimeEventBroker.Owner generatedConsumer = broker.admit(generatedConsumerDesc);
            final RuntimeEventBroker.Owner reflectiveConsumer = broker.admit(reflectiveConsumerDesc);
            final RuntimeEventBroker.Owner unauthorizedConsumer = broker.admit(unauthorizedConsumerDesc);

            // Reflection fallback path via EntrypointSubscriberCatalog.
            final CountDownLatch reflectiveLatch = new CountDownLatch(1);
            final AtomicReference<PluginCustomEvent> reflectiveReceived = new AtomicReference<>();
            final ReflectiveCustomEntrypoint reflectiveEntrypoint =
                    new ReflectiveCustomEntrypoint(reflectiveReceived, reflectiveLatch);
            final List<EventSubscriberDescriptor> reflectiveDescriptors =
                    new EntrypointSubscriberCatalog().inspect(List.of(reflectiveEntrypoint));
            assertEquals(1, reflectiveDescriptors.size());
            assertTrue(reflectiveDescriptors.get(0).isCustomEvent());
            broker.registerAnnotated(reflectiveConsumer.key(), reflectiveDescriptors, List.of(reflectiveEntrypoint));

            // Unauthorized consumer fails PublicEventRouteCatalog.requireCustomSubscription during registerAnnotated.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> broker.registerAnnotated(
                            unauthorizedConsumer.key(), reflectiveDescriptors, List.of(reflectiveEntrypoint)));

            // Generated catalog path via GeneratedSubscriberCatalogLoader.
            final Path root = Files.createTempDirectory("generated-custom-routing");
            final Path serviceFile =
                    root.resolve("META-INF/services").resolve(GeneratedSubscriberCatalog.class.getName());
            Files.createDirectories(serviceFile.getParent());
            Files.writeString(serviceFile, GeneratedCustomCatalog.class.getName() + System.lineSeparator());
            final URL testClasses = GeneratedCustomEntrypoint.class
                    .getProtectionDomain()
                    .getCodeSource()
                    .getLocation();
            try (URLClassLoader loader =
                    new URLClassLoader(
                            new URL[] {root.toUri().toURL(), testClasses},
                            getClass().getClassLoader()) {
                        @Override
                        protected Class<?> loadClass(final String name, final boolean resolve)
                                throws ClassNotFoundException {
                            if (name.startsWith(PluginCustomEventRoutingTest.class.getName() + "$GeneratedCustom")) {
                                synchronized (getClassLoadingLock(name)) {
                                    Class<?> loaded = findLoadedClass(name);
                                    if (loaded == null) loaded = findClass(name);
                                    if (resolve) resolveClass(loaded);
                                    return loaded;
                                }
                            }
                            return super.loadClass(name, resolve);
                        }
                    }) {
                final CountDownLatch generatedLatch = new CountDownLatch(1);
                final AtomicReference<PluginCustomEvent> generatedReceived = new AtomicReference<>();
                final Object generatedEntrypoint = Class.forName(
                                GeneratedCustomEntrypoint.class.getName(), true, loader)
                        .getDeclaredConstructor(AtomicReference.class, CountDownLatch.class)
                        .newInstance(generatedReceived, generatedLatch);
                final List<EventSubscriberDescriptor> generatedDescriptors =
                        new GeneratedSubscriberCatalogLoader().inspect(List.of(generatedEntrypoint), loader);
                assertEquals(1, generatedDescriptors.size());
                assertTrue(generatedDescriptors.get(0).isCustomEvent());
                broker.registerAnnotated(generatedConsumer.key(), generatedDescriptors, List.of(generatedEntrypoint));

                provider.activate();
                generatedConsumer.activate();
                reflectiveConsumer.activate();

                broker.publishCustom(provider.key(), TOPIC_PONG, Map.of("ignored", true));
                broker.publishCustom(provider.key(), TOPIC_PING, Map.of("via", "declarative"));

                assertTrue(reflectiveLatch.await(1, TimeUnit.SECONDS));
                assertTrue(generatedLatch.await(1, TimeUnit.SECONDS));
                assertEquals(PROVIDER_A, reflectiveReceived.get().providerId());
                assertEquals(TOPIC_PING, reflectiveReceived.get().eventId());
                assertEquals("declarative", reflectiveReceived.get().payload().get("via"));
                assertEquals(PROVIDER_A, generatedReceived.get().providerId());
                assertEquals(TOPIC_PING, generatedReceived.get().eventId());
                assertEquals("declarative", generatedReceived.get().payload().get("via"));
            }
        } finally {
            scheduler.shutdown();
        }
    }

    public static final class ReflectiveCustomEntrypoint {
        private final AtomicReference<PluginCustomEvent> received;
        private final CountDownLatch latch;

        public ReflectiveCustomEntrypoint(
                final AtomicReference<PluginCustomEvent> received, final CountDownLatch latch) {
            this.received = received;
            this.latch = latch;
        }

        @SubscribeEvent(providerId = PROVIDER_A, eventId = TOPIC_PING, priority = EventPriority.HIGH)
        public void onPing(final PluginCustomEvent event) {
            received.set(event);
            latch.countDown();
        }
    }

    public static final class GeneratedCustomEntrypoint {
        private final AtomicReference<PluginCustomEvent> received;
        private final CountDownLatch latch;

        public GeneratedCustomEntrypoint(
                final AtomicReference<PluginCustomEvent> received, final CountDownLatch latch) {
            this.received = received;
            this.latch = latch;
        }

        public void onPing(final PluginCustomEvent event) {
            received.set(event);
            latch.countDown();
        }
    }

    public static final class GeneratedCustomCatalog implements GeneratedSubscriberCatalog {
        @Override
        public Class<?> entrypointType() {
            return GeneratedCustomEntrypoint.class;
        }

        @Override
        public void register(final Object entrypoint, final EventSubscriberRegistrar registrar) {
            final GeneratedCustomEntrypoint target = (GeneratedCustomEntrypoint) entrypoint;
            registrar.registerCustom(
                    PROVIDER_A,
                    TOPIC_PING,
                    EventPriority.HIGH,
                    EventThreadAffinity.ASYNC,
                    0,
                    GeneratedCustomEntrypoint.class.getName() + "#onPing(" + PluginCustomEvent.class.getName()
                            + "):void",
                    target::onPing);
        }
    }

    private static PluginPermission permission(final String id) {
        return new TestPermission(id, "", "");
    }

    private record TestPermission(String id, String scope, String reason) implements PluginPermission {}

    private static PluginDescriptor descriptor(
            final String id,
            final String version,
            final List<PluginDescriptor.DependencyRef> dependencies,
            final List<PluginDescriptor.EventExport> exports,
            final List<PluginDescriptor.EventImport> imports) {
        return new CorePluginDescriptor(
                id,
                id,
                version,
                "",
                List.of("dev.example.Plugin"),
                "[0.67.0,1.0.0)",
                List.of(new CorePluginDescriptor.CoreAuthor("Example", Optional.empty())),
                "",
                Optional.of("https://example.invalid"),
                List.of(),
                new CorePluginDescriptor.CoreI18n("example.messages", List.of()),
                dependencies,
                List.of(),
                List.of(),
                new CorePluginDescriptor.CoreEnvironment(false, "none"),
                Optional.of("development"),
                List.of(),
                exports,
                imports,
                List.of(),
                false);
    }
}
