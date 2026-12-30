package dev.turboism.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.testkit.RuntimeTestKit;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

final class McpConnectionRegistryTest {

    @Test
    void staleRevocationCannotClearReplacementPublication() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final Registration first = registry.publish("mcp", connection(41001));
        final Registration replacement = registry.publish("mcp", connection(41002));

        first.close();

        assertEquals(41002, registry.current().orElseThrow().endpoint().getPort());
        replacement.close();
        assertTrue(registry.current().isEmpty());
    }

    @Test
    void rejectsPublicationAfterTerminalClose() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        registry.publish("mcp", connection(41001));

        registry.close();

        assertTrue(registry.current().isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.publish("mcp", connection(41002)));
        assertTrue(registry.current().isEmpty());
    }

    @Test
    void rejectsPublicationFromAnotherPlugin() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        registry.publish("mcp", connection(41001));

        assertThrows(IllegalStateException.class, () -> registry.publish("other", connection(41002)));
    }

    @Test
    void subscriberSeesInitialThenPublishRevokeInOrder() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();

        final Registration subscription = registry.subscribe(seen::add);
        assertEquals(List.of(Optional.empty()), seen);

        final Registration publication = registry.publish("mcp", connection(41001));
        assertEquals(41001, seen.get(1).orElseThrow().endpoint().getPort());

        publication.close();
        assertEquals(List.of(Optional.empty(), seen.get(1), Optional.empty()), seen);

        subscription.close();
        registry.publish("mcp", connection(41002));
        assertEquals(3, seen.size());
    }

    @Test
    void subscriberSeesReplacementAndRegistryClose() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        registry.publish("mcp", connection(41001));
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();
        registry.subscribe(seen::add);

        registry.publish("mcp", connection(41002));
        registry.close();

        assertEquals(3, seen.size());
        assertEquals(41001, seen.get(0).orElseThrow().endpoint().getPort());
        assertEquals(41002, seen.get(1).orElseThrow().endpoint().getPort());
        assertTrue(seen.get(2).isEmpty());
    }

    @Test
    void detachedSnapshotsPreserveTheStdioLaunchDescriptor() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final McpHttpConnection withLaunch = new McpHttpConnection(
                URI.create("http://127.0.0.1:41009/mcp"),
                "2025-11-25",
                new dev.turboism.sdk.mcp.McpStdioLaunch(
                        java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java")
                                .toAbsolutePath()
                                .toString(),
                        List.of("-cp", "plugin.jar", "dev.turboism.plugin.mcp.TurboismMcpBridge", "/state")));
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();

        registry.subscribe(seen::add);
        registry.publish("mcp", withLaunch);

        assertEquals(withLaunch.stdioLaunch(), registry.current().orElseThrow().stdioLaunch());
        assertEquals(withLaunch.stdioLaunch(), seen.get(1).orElseThrow().stdioLaunch());
    }

    @Test
    void subscribeAfterCloseReplaysEmptyOnly() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        registry.close();
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();

        registry.subscribe(seen::add);

        assertEquals(List.of(Optional.empty()), seen);
    }

    @Test
    void failingListenerDoesNotCorruptRegistryOrPeers() {
        final McpConnectionRegistry registry = new McpConnectionRegistry();
        final List<Optional<McpHttpConnection>> seen = new ArrayList<>();
        registry.subscribe(snapshot -> {
            throw new IllegalStateException("boom");
        });
        registry.subscribe(seen::add);

        registry.publish("mcp", connection(41001));

        assertEquals(41001, registry.current().orElseThrow().endpoint().getPort());
        assertEquals(2, seen.size());
        assertTrue(seen.get(0).isEmpty());
        assertEquals(41001, seen.get(1).orElseThrow().endpoint().getPort());
    }

    @Test
    void ownedSubscriptionStopsReceivingEventsAfterBrokerOwnerCloses() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try (McpConnectionRegistry registry = new McpConnectionRegistry()) {
            registry.attachEventBroker(broker);
            final RuntimeEventBroker.Owner ownerA = broker.admit("plugin.a");
            final RuntimeEventBroker.Owner ownerB = broker.admit("plugin.b");
            ownerA.activate();
            ownerB.activate();
            final List<Optional<McpHttpConnection>> seenA = new CopyOnWriteArrayList<>();
            final List<Optional<McpHttpConnection>> seenB = new CopyOnWriteArrayList<>();
            final CountDownLatch firstDelivered = new CountDownLatch(2);
            final CountDownLatch secondDeliveredToB = new CountDownLatch(1);

            registry.subscribe(ownerA.key(), snapshot -> {
                seenA.add(snapshot);
                if (snapshot.isPresent() && snapshot.get().endpoint().getPort() == 41001) {
                    firstDelivered.countDown();
                }
            });
            registry.subscribe(ownerB.key(), snapshot -> {
                seenB.add(snapshot);
                if (snapshot.isPresent() && snapshot.get().endpoint().getPort() == 41001) {
                    firstDelivered.countDown();
                }
                if (snapshot.isPresent() && snapshot.get().endpoint().getPort() == 41002) {
                    secondDeliveredToB.countDown();
                }
            });

            registry.publish("mcp", connection(41001));
            assertTrue(firstDelivered.await(2, TimeUnit.SECONDS));

            closeOwner(ownerA);
            registry.publish("mcp", connection(41002));
            assertTrue(secondDeliveredToB.await(2, TimeUnit.SECONDS));

            assertEquals(2, seenA.size());
            assertTrue(seenA.get(0).isEmpty());
            assertEquals(41001, seenA.get(1).orElseThrow().endpoint().getPort());
            assertEquals(3, seenB.size());
            assertEquals(41002, seenB.get(2).orElseThrow().endpoint().getPort());
            closeOwner(ownerB);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void ownedSubscriptionIsolatesFailingPluginFromHealthyPeers() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        try (McpConnectionRegistry registry = new McpConnectionRegistry()) {
            registry.attachEventBroker(broker);
            final RuntimeEventBroker.Owner failingOwner = broker.admit("plugin.failing");
            final RuntimeEventBroker.Owner healthyOwner = broker.admit("plugin.healthy");
            failingOwner.activate();
            healthyOwner.activate();
            final CountDownLatch healthyDelivered = new CountDownLatch(1);

            registry.subscribe(failingOwner.key(), snapshot -> {
                if (snapshot.isPresent()) {
                    throw new IllegalStateException("plugin failure");
                }
            });
            registry.subscribe(healthyOwner.key(), snapshot -> {
                if (snapshot.isPresent() && snapshot.get().endpoint().getPort() == 41001) {
                    healthyDelivered.countDown();
                }
            });

            registry.publish("mcp", connection(41001));
            assertTrue(healthyDelivered.await(2, TimeUnit.SECONDS));
            closeOwner(failingOwner);
            closeOwner(healthyOwner);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void asyncBrokerPublishDoesNotBlockPublisherThreadOnSlowSubscriber() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler(Clock.systemUTC(), 1, 4);
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final CountDownLatch slowEntered = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        try (McpConnectionRegistry registry = new McpConnectionRegistry()) {
            registry.attachEventBroker(broker);
            final RuntimeEventBroker.Owner slowOwner = broker.admit("plugin.slow");
            slowOwner.activate();
            registry.subscribe(slowOwner.key(), snapshot -> {
                if (snapshot.isPresent()) {
                    slowEntered.countDown();
                    try {
                        releaseSlow.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            });

            // Must return immediately without waiting for releaseSlow.
            final Registration publication = registry.publish("mcp", connection(41001));
            assertTrue(slowEntered.await(2, TimeUnit.SECONDS), "Slow subscriber should run asynchronously");
            releaseSlow.countDown();
            publication.close();
            closeOwner(slowOwner);
        } finally {
            releaseSlow.countDown();
            scheduler.shutdown();
        }
    }

    private static void closeOwner(final RuntimeEventBroker.Owner owner) {
        owner.beginClosing();
        assertTrue(owner.awaitQuiescence(Duration.ofSeconds(2)));
        owner.close();
    }

    private static McpHttpConnection connection(final int port) {
        return new McpHttpConnection(URI.create("http://127.0.0.1:" + port + "/mcp"), "2025-11-25");
    }
}
