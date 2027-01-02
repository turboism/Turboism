package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpEventBusBridge;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.event.RecordingEventBus;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link McpEventBusBridge} only broadcasts resource notifications for document
 * operations that actually settled successfully, and that a subscription sequence that fails
 * partway through releases the registrations it already created.
 */
class McpEventBusBridgeTest {

    @Test
    void failedDocumentAfterDoesNotPushResourceNotifications() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final ExecutorService reader = Executors.newSingleThreadExecutor();
        try (McpEventBroker broker = new McpEventBroker();
                McpEventBusBridge bridge = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-a", McpProductionDomainCatalog.ACTIVE_DOCUMENT);
            final McpEventBroker.StreamHandle stream =
                    ((McpEventBroker.OpenResult.Opened) broker.openStream("session-a", OptionalLong.empty())).handle();
            final Future<McpEventBroker.StreamFrame> pending = reader.submit(stream::take);

            eventBus.publish(after(ProjectDocumentLifecycleEvent.Operation.SAVE, false));
            assertThrows(
                    TimeoutException.class,
                    () -> pending.get(250L, TimeUnit.MILLISECONDS),
                    "a failed document After must not push notifications/resources/updated or list_changed");

            eventBus.publish(after(ProjectDocumentLifecycleEvent.Operation.SAVE, true));
            final McpEventBroker.StreamFrame frame = pending.get(5, TimeUnit.SECONDS);
            assertEquals(McpEventBroker.FrameKind.EVENT, frame.kind());
            assertTrue(
                    frame.data().contains("notifications/resources/updated"),
                    () -> "a successful document After must push a resource update, but saw " + frame.data());
        } catch (ExecutionException failure) {
            throw new AssertionError("the pending SSE read failed", failure);
        } finally {
            reader.shutdownNow();
        }
    }

    @Test
    void owViewerAfterOnlyPushesResourceNotificationsWhenSucceeded() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final ExecutorService reader = Executors.newSingleThreadExecutor();
        try (McpEventBroker broker = new McpEventBroker();
                McpEventBusBridge bridge = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-ow", McpProductionDomainCatalog.ACTIVE_DOCUMENT);
            final McpEventBroker.StreamHandle stream =
                    ((McpEventBroker.OpenResult.Opened) broker.openStream("session-ow", OptionalLong.empty())).handle();
            final Future<McpEventBroker.StreamFrame> pending = reader.submit(stream::take);

            eventBus.publish(new OwViewerLifecycleEvent.After(
                    OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, false, Optional.of("model.model3.json")));
            assertThrows(
                    TimeoutException.class,
                    () -> pending.get(250L, TimeUnit.MILLISECONDS),
                    "a failed OwViewerLifecycleEvent.After must not push resource notifications");

            eventBus.publish(new OwViewerLifecycleEvent.After(
                    OwViewerLifecycleEvent.Operation.SAVE_OW_PROJECT, true, Optional.of("model.model3.json")));
            final McpEventBroker.StreamFrame frame = pending.get(5, TimeUnit.SECONDS);
            assertEquals(McpEventBroker.FrameKind.EVENT, frame.kind());
            assertTrue(
                    frame.data().contains("notifications/resources/updated"),
                    () -> "a successful OwViewerLifecycleEvent.After must push a resource update, but saw "
                            + frame.data());
        } catch (ExecutionException failure) {
            throw new AssertionError("the pending SSE read failed", failure);
        } finally {
            reader.shutdownNow();
        }
    }

    @Test
    void failedSubscribeClosesEveryEarlierRegistrationInReverseOrder() {
        final ScriptedEventBus eventBus = new ScriptedEventBus(4);
        try (McpEventBroker broker = new McpEventBroker()) {
            final IllegalStateException propagated =
                    assertThrows(IllegalStateException.class, () -> McpEventBusBridge.attach(eventBus, broker));

            assertSame(
                    eventBus.subscribeFailure(),
                    propagated,
                    "the subscription that failed must stay the propagated failure");
            assertEquals(List.of(1, 2, 3), eventBus.opened(), "attach must stop at the failing subscription");
            assertEquals(List.of(3, 2, 1), eventBus.closed(), "rollback must release registrations in reverse order");
        }
    }

    @Test
    void rollbackSuppressesCleanupFailuresOntoTheSubscribeFailure() {
        final IllegalStateException cleanupFailure = new IllegalStateException("close denied");
        final ScriptedEventBus eventBus = new ScriptedEventBus(3).failClose(2, cleanupFailure);
        try (McpEventBroker broker = new McpEventBroker()) {
            final IllegalStateException propagated =
                    assertThrows(IllegalStateException.class, () -> McpEventBusBridge.attach(eventBus, broker));

            assertSame(eventBus.subscribeFailure(), propagated);
            assertArrayEquals(
                    new Throwable[] {cleanupFailure},
                    propagated.getSuppressed(),
                    "a cleanup failure must be suppressed onto the propagated subscribe failure");
            assertEquals(List.of(2, 1), eventBus.closed(), "a failing close must not abandon earlier registrations");
        }
    }

    @Test
    void fatalCleanupFailureOutranksTheSubscribeFailure() {
        final OutOfMemoryError fatal = new OutOfMemoryError("cleanup interrupted");
        final ScriptedEventBus eventBus = new ScriptedEventBus(2).failCloseFatally(1, fatal);
        try (McpEventBroker broker = new McpEventBroker()) {
            final OutOfMemoryError propagated =
                    assertThrows(OutOfMemoryError.class, () -> McpEventBusBridge.attach(eventBus, broker));

            assertSame(fatal, propagated, "a fatal cleanup failure must stay the primary failure");
            assertArrayEquals(
                    new Throwable[] {eventBus.subscribeFailure()},
                    propagated.getSuppressed(),
                    "the subscribe failure must be suppressed onto the fatal cleanup failure");
        }
    }

    @Test
    void closeReleasesEverySubscriptionOnceInReverseOrder() {
        // A failing attempt beyond the bridge's subscription count keeps the happy path intact.
        final ScriptedEventBus eventBus = new ScriptedEventBus(Integer.MAX_VALUE);
        try (McpEventBroker broker = new McpEventBroker()) {
            final McpEventBusBridge bridge = McpEventBusBridge.attach(eventBus, broker);
            final List<Integer> expected = new ArrayList<>(eventBus.opened());
            Collections.reverse(expected);

            bridge.close();
            bridge.close();

            assertEquals(expected, eventBus.closed(), "close must release subscriptions in reverse order");
            assertEquals(
                    eventBus.opened().size(),
                    eventBus.closed().size(),
                    "a repeated close must not release a registration twice");
        }
    }

    private static ProjectDocumentLifecycleEvent.After after(
            final ProjectDocumentLifecycleEvent.Operation operation, final boolean succeeded) {
        return new ProjectDocumentLifecycleEvent.After(
                operation, succeeded, Optional.of("document-a"), Optional.of(DocumentKind.MODEL));
    }

    /**
     * Event bus whose {@code failingAttempt}-th subscription throws, recording the subscriptions that
     * were created and released so a partial attach can be asserted.
     */
    private static final class ScriptedEventBus implements EventBus {

        private final int failingAttempt;
        private final RuntimeException subscribeFailure = new IllegalStateException("subscribe denied");
        private final List<Integer> opened = new ArrayList<>();
        private final List<Integer> closed = new ArrayList<>();
        private final Map<Integer, RuntimeException> closeFailures = new LinkedHashMap<>();
        private final Map<Integer, Error> fatalCloseFailures = new LinkedHashMap<>();
        private int attempts;

        ScriptedEventBus(final int failingAttempt) {
            this.failingAttempt = failingAttempt;
        }

        ScriptedEventBus failClose(final int subscription, final RuntimeException failure) {
            closeFailures.put(subscription, failure);
            return this;
        }

        ScriptedEventBus failCloseFatally(final int subscription, final Error failure) {
            fatalCloseFailures.put(subscription, failure);
            return this;
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            attempts++;
            if (attempts == failingAttempt) {
                throw subscribeFailure;
            }
            final int subscription = attempts;
            opened.add(subscription);
            return () -> {
                closed.add(subscription);
                final Error fatal = fatalCloseFailures.get(subscription);
                if (fatal != null) {
                    throw fatal;
                }
                final RuntimeException failure = closeFailures.get(subscription);
                if (failure != null) {
                    throw failure;
                }
            };
        }

        @Override
        public void publish(final TurboismEvent event) {
            // The rollback tests never dispatch through this fake.
        }

        List<Integer> opened() {
            return List.copyOf(opened);
        }

        List<Integer> closed() {
            return List.copyOf(closed);
        }

        RuntimeException subscribeFailure() {
            return subscribeFailure;
        }
    }
}
