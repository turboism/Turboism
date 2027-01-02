package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpEventBusBridge;
import dev.turboism.plugin.mcp.domain.session.McpDiagnosticsDomain;
import dev.turboism.plugin.mcp.domain.session.McpProductionDomainCatalog;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterBindingLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.test.event.RecordingEventBus;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link McpEventBusBridge} only broadcasts resource notifications for document
 * operations that actually settled successfully.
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
    void parameterBindingAfterOnlyPushesResourceNotificationsWhenSucceeded() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final ExecutorService reader = Executors.newSingleThreadExecutor();
        try (McpEventBroker broker = new McpEventBroker();
                McpEventBusBridge bridge = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-binding", McpDiagnosticsDomain.PARAMETER_BINDINGS);
            final McpEventBroker.StreamHandle stream = ((McpEventBroker.OpenResult.Opened)
                            broker.openStream("session-binding", OptionalLong.empty()))
                    .handle();
            final Future<McpEventBroker.StreamFrame> pending = reader.submit(stream::take);

            eventBus.publish(new ParameterBindingLifecycleEvent.After(
                    ParameterBindingLifecycleEvent.Operation.BIND,
                    "model-a",
                    List.of(new ParameterId("ParamAngleX")),
                    List.of(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    false));
            assertThrows(
                    TimeoutException.class,
                    () -> pending.get(250L, TimeUnit.MILLISECONDS),
                    "a failed ParameterBindingLifecycleEvent.After must not push resource notifications");

            eventBus.publish(new ParameterBindingLifecycleEvent.After(
                    ParameterBindingLifecycleEvent.Operation.BIND,
                    "model-a",
                    List.of(new ParameterId("ParamAngleX")),
                    List.of(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    true));
            final McpEventBroker.StreamFrame frame = pending.get(5, TimeUnit.SECONDS);
            assertEquals(McpEventBroker.FrameKind.EVENT, frame.kind());
            assertTrue(
                    frame.data().contains("notifications/resources/updated"),
                    () -> "a successful ParameterBindingLifecycleEvent.After must push a resource update, but saw "
                            + frame.data());
            assertTrue(
                    frame.data().contains(McpDiagnosticsDomain.PARAMETER_BINDINGS),
                    () -> "expected parameter-bindings resource URI in notification, but saw " + frame.data());
        } catch (ExecutionException failure) {
            throw new AssertionError("the pending SSE read failed", failure);
        } finally {
            reader.shutdownNow();
        }
    }

    private static ProjectDocumentLifecycleEvent.After after(
            final ProjectDocumentLifecycleEvent.Operation operation, final boolean succeeded) {
        return new ProjectDocumentLifecycleEvent.After(
                operation, succeeded, Optional.of("document-a"), Optional.of(DocumentKind.MODEL));
    }
}
