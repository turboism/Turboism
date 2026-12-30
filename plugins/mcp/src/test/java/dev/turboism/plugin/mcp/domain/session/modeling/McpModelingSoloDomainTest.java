package dev.turboism.plugin.mcp.domain.session.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.McpEventBusBridge;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpEventBroker;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.event.RecordingEventBus;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpModelingSoloDomainTest {

    private static final Color DEFAULT_MASK = new Color(0.1f, 0.2f, 0.3f, 0.7f);

    @Test
    @SuppressWarnings("unchecked")
    void readWriteAndResourceOperateOnModern53HostAndReportTemporaryLockSummary() {
        final AtomicReference<ModelingSoloState> current = new AtomicReference<>(
                new ModelingSoloState(false, List.of(), DEFAULT_MASK, true, Optional.of(true), Optional.of(false)));
        final ModelingSoloService service = new ModelingSoloService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public ModelingSoloState state() {
                return current.get();
            }

            @Override
            public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
                final ModelingSoloState prev = current.get();
                final ModelingSoloState next = new ModelingSoloState(
                        request.active().orElse(prev.active()),
                        request.targetObjectIds().orElse(prev.targetObjectIds()),
                        request.maskColorRgba().orElse(prev.maskColorRgba()),
                        true,
                        Optional.of(request.applyOpacity()
                                .orElse(prev.applyOpacity().orElseThrow())),
                        Optional.of(
                                request.applyColor().orElse(prev.applyColor().orElseThrow())));
                current.set(next);
                return next;
            }
        };

        final McpModelingSoloDomain domain = new McpModelingSoloDomain(facadeWithService(service), immediateBridge());
        final McpToolCatalog tools = domain.tools();
        final McpResourceCatalog resources = domain.resources();

        final Map<String, Object> readResult = tools.call(McpModelingSoloDomain.READ_TOOL, Map.of());
        assertEquals(Boolean.FALSE, readResult.get("isError"));
        final Map<String, Object> readStructured = (Map<String, Object>) readResult.get("structuredContent");
        assertEquals(Boolean.TRUE, readStructured.get("ok"));
        final Map<String, Object> readState = (Map<String, Object>) readStructured.get("state");
        assertEquals(Boolean.FALSE, readState.get("active"));
        assertEquals(Boolean.TRUE, readState.get("supportsDisplayControls"));
        assertEquals(Boolean.TRUE, readState.get("applyOpacity"));
        assertEquals(Boolean.FALSE, readState.get("applyColor"));

        final Map<String, Object> writeResult = tools.call(
                McpModelingSoloDomain.WRITE_TOOL,
                Map.of(
                        "active", true,
                        "targetObjectIds", List.of("ArtMesh1", "D_Warp1"),
                        "maskColorRgba", Map.of("red", 0.5, "green", 0.4, "blue", 0.3, "alpha", 0.9),
                        "applyOpacity", false,
                        "applyColor", true));
        assertEquals(Boolean.FALSE, writeResult.get("isError"));
        final Map<String, Object> writeStructured = (Map<String, Object>) writeResult.get("structuredContent");
        final Map<String, Object> updatedState = (Map<String, Object>) writeStructured.get("state");
        assertEquals(Boolean.TRUE, updatedState.get("active"));
        assertEquals(List.of("ArtMesh1", "D_Warp1"), updatedState.get("targetObjectIds"));
        assertEquals(Boolean.FALSE, updatedState.get("applyOpacity"));
        assertEquals(Boolean.TRUE, updatedState.get("applyColor"));
        final Map<String, Object> lockSummary = (Map<String, Object>) writeStructured.get("temporaryLockSummary");
        assertEquals(Boolean.TRUE, lockSummary.get("temporaryLocksActive"));
        assertEquals(2, ((Number) lockSummary.get("targetObjectCount")).intValue());
        assertEquals(Boolean.FALSE, lockSummary.get("persistedToModel"));
        assertEquals(Boolean.FALSE, lockSummary.get("recordedInUndoHistory"));

        final List<Map<String, Object>> resourceContents = resources.read(McpModelingSoloDomain.SOLO_RESOURCE);
        assertEquals(1, resourceContents.size());
        final Map<String, ?> parsed =
                Json.parseObject((String) resourceContents.get(0).get("text"));
        assertEquals(Boolean.TRUE, parsed.get("available"));
        assertNotNull(parsed.get("state"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void legacy52HostFailsClosedOnDisplayControlWritesAndNonModelingViewFailsClosed() {
        final ModelingSoloService legacyService = new ModelingSoloService() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public ModelingSoloState state() {
                return new ModelingSoloState(false, List.of(), DEFAULT_MASK, false, Optional.empty(), Optional.empty());
            }

            @Override
            public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
                if (request.modifiesDisplayControls()) {
                    throw new UnsupportedOperationException("Solo display controls require Cubism 5.3.00+");
                }
                return state();
            }
        };

        final McpModelingSoloDomain legacyDomain =
                new McpModelingSoloDomain(facadeWithService(legacyService), immediateBridge());
        final Map<String, Object> writeFailure =
                legacyDomain.tools().call(McpModelingSoloDomain.WRITE_TOOL, Map.of("applyOpacity", true));
        assertEquals(Boolean.TRUE, writeFailure.get("isError"));
        final Map<String, Object> writeStructured = (Map<String, Object>) writeFailure.get("structuredContent");
        assertEquals(Boolean.FALSE, writeStructured.get("ok"));
        assertEquals("UnsupportedOperationException", writeStructured.get("error"));

        final McpModelingSoloDomain unavailableDomain =
                new McpModelingSoloDomain(facadeWithService(ModelingSoloService.unavailable()), immediateBridge());
        final Map<String, Object> unavailableRead =
                unavailableDomain.tools().call(McpModelingSoloDomain.READ_TOOL, Map.of());
        assertEquals(Boolean.TRUE, unavailableRead.get("isError"));
        final Map<String, Object> unavailableStructured =
                (Map<String, Object>) unavailableRead.get("structuredContent");
        assertEquals("UNAVAILABLE", unavailableStructured.get("error"));
    }

    @Test
    void eventBusBridgePublishesSoloResourceUpdateOnModelingSoloStateChangedEvent() throws Exception {
        final RecordingEventBus eventBus = new RecordingEventBus();
        final ExecutorService reader = Executors.newSingleThreadExecutor();
        try (McpEventBroker broker = new McpEventBroker();
                McpEventBusBridge ignored = McpEventBusBridge.attach(eventBus, broker)) {
            broker.subscribe("session-solo", McpModelingSoloDomain.SOLO_RESOURCE);
            final McpEventBroker.StreamHandle stream = ((McpEventBroker.OpenResult.Opened)
                            broker.openStream("session-solo", OptionalLong.empty()))
                    .handle();
            final Future<McpEventBroker.StreamFrame> pending = reader.submit(stream::take);

            final ModelingSoloState before =
                    new ModelingSoloState(false, List.of(), DEFAULT_MASK, false, Optional.empty(), Optional.empty());
            final ModelingSoloState after = new ModelingSoloState(
                    true, List.of("ArtMesh1"), DEFAULT_MASK, false, Optional.empty(), Optional.empty());
            eventBus.publish(new ModelingSoloStateChangedEvent(before, after));

            final McpEventBroker.StreamFrame frame = pending.get(5, TimeUnit.SECONDS);
            assertNotNull(frame);
            assertEquals(McpEventBroker.FrameKind.EVENT, frame.kind());
            assertTrue(frame.data().contains("notifications/resources/updated"));
            assertTrue(frame.data().contains(McpModelingSoloDomain.SOLO_RESOURCE));
        } finally {
            reader.shutdownNow();
        }
    }

    private static McpExecutionBridge immediateBridge() {
        final UiScheduler immediate = (UiScheduler) Proxy.newProxyInstance(
                UiScheduler.class.getClassLoader(), new Class<?>[] {UiScheduler.class}, (proxy, method, args) -> {
                    if ("runOnUiThread".equals(method.getName()) && args != null && args.length == 1) {
                        ((Runnable) args[0]).run();
                        return (Registration) () -> {};
                    }
                    if ("runOnUiThreadLater".equals(method.getName()) && args != null && args.length >= 1) {
                        ((Runnable) args[0]).run();
                        return (Registration) () -> {};
                    }
                    return null;
                });
        return new McpExecutionBridge(immediate);
    }

    private static CubismFacade facadeWithService(final ModelingSoloService service) {
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> "modelingSolo".equals(method.getName()) ? service : null);
        final CubismModelAccess modelAccess = new CubismModelAccess() {
            @Override
            public CubismModel active() {
                return model;
            }
        };
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : null);
    }
}
