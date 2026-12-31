package dev.turboism.plugin.mcp.domain.session.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotSlotState;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpModelingTempSnapshotDomainTest {

    @Test
    @SuppressWarnings("unchecked")
    void readWriteToolsAndResourceWorkEndToEnd() {
        final InMemoryTempSnapshotService service = new InMemoryTempSnapshotService(true);
        final McpModelingTempSnapshotDomain domain =
                new McpModelingTempSnapshotDomain(fakeFacade(service), directBridge());
        final McpToolCatalog tools = domain.tools();
        final McpResourceCatalog resources = domain.resources();

        // Initial read
        final Map<String, Object> readInitial = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.READ_TOOL, Map.of()).get("structuredContent");
        assertEquals(Boolean.TRUE, readInitial.get("ok"));
        assertEquals(Boolean.TRUE, readInitial.get("available"));
        final Map<String, Object> initialState = (Map<String, Object>) readInitial.get("state");
        assertEquals(-1, ((Number) initialState.get("visibleSlotIndex")).intValue());
        assertEquals(4, ((List<?>) initialState.get("slots")).size());

        // Show empty slot fails with SLOT_EMPTY
        final Map<String, Object> showEmptyEnvelope =
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "show", "slotIndex", 0));
        assertEquals(Boolean.TRUE, showEmptyEnvelope.get("isError"));
        final Map<String, Object> showEmpty = (Map<String, Object>) showEmptyEnvelope.get("structuredContent");
        assertEquals("SLOT_EMPTY", showEmpty.get("status"));

        // Save slot 1
        final Map<String, Object> saveRes = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "save", "slotIndex", 1))
                        .get("structuredContent");
        assertEquals(Boolean.TRUE, saveRes.get("ok"));
        assertEquals("SAVED", saveRes.get("status"));

        // Show slot 1 twice -> SHOWN then idempotent NO_OP
        final Map<String, Object> show1 = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "show", "slotIndex", 1))
                        .get("structuredContent");
        assertEquals("SHOWN", show1.get("status"));
        final Map<String, Object> show1Again = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "show", "slotIndex", 1))
                        .get("structuredContent");
        assertEquals("NO_OP", show1Again.get("status"));

        // Read-only resource reflects slot 1 saved & visible
        assertTrue(resources.supportsUri(McpModelingTempSnapshotDomain.TEMP_SNAPSHOT_RESOURCE));
        final List<Map<String, Object>> resourceContents =
                resources.read(McpModelingTempSnapshotDomain.TEMP_SNAPSHOT_RESOURCE);
        assertEquals(1, resourceContents.size());
        final Map<String, ?> resourcePayload =
                Json.parseObject(((String) resourceContents.get(0).get("text")).getBytes(StandardCharsets.UTF_8));
        assertEquals(Boolean.TRUE, resourcePayload.get("available"));
        final Map<String, ?> resState = (Map<String, ?>) resourcePayload.get("state");
        assertEquals(1, ((Number) resState.get("visibleSlotIndex")).intValue());

        // Hide slot 1 twice -> HIDDEN then idempotent NO_OP
        final Map<String, Object> hide1 = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "hide", "slotIndex", 1))
                        .get("structuredContent");
        assertEquals("HIDDEN", hide1.get("status"));
        final Map<String, Object> hide1Again = (Map<String, Object>)
                tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "hide", "slotIndex", 1))
                        .get("structuredContent");
        assertEquals("NO_OP", hide1Again.get("status"));

        // Out-of-bounds slot index and invalid action are rejected by inputSchema validation
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "save", "slotIndex", 4)));
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(McpModelingTempSnapshotDomain.WRITE_TOOL, Map.of("action", "toggle", "slotIndex", 0)));

        // Unknown resource URI throws ResourceNotFound
        assertThrows(McpResourceCatalog.ResourceNotFound.class, () -> resources.read("turboism://unknown/resource"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void reportsUnavailableWhenNoActiveModel() {
        final McpModelingTempSnapshotDomain domain =
                new McpModelingTempSnapshotDomain(fakeFacade(null), directBridge());
        final Map<String, Object> readEnvelope = domain.tools().call(McpModelingTempSnapshotDomain.READ_TOOL, Map.of());
        assertEquals(Boolean.TRUE, readEnvelope.get("isError"));
        final Map<String, Object> read = (Map<String, Object>) readEnvelope.get("structuredContent");
        assertEquals("NO_ACTIVE_MODEL", read.get("error"));

        final List<Map<String, Object>> resourceContents =
                domain.resources().read(McpModelingTempSnapshotDomain.TEMP_SNAPSHOT_RESOURCE);
        final Map<String, ?> resourcePayload =
                Json.parseObject(((String) resourceContents.get(0).get("text")).getBytes(StandardCharsets.UTF_8));
        assertEquals(Boolean.FALSE, resourcePayload.get("available"));
        assertNotNull(resourcePayload.get("reason"));
    }

    private static McpExecutionBridge directBridge() {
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

    private static CubismFacade fakeFacade(final ModelingTempSnapshotService service) {
        final CubismModel model = service == null
                ? null
                : (CubismModel) Proxy.newProxyInstance(
                        CubismModel.class.getClassLoader(),
                        new Class<?>[] {CubismModel.class},
                        (proxy, method, args) -> {
                            if ("modelingTempSnapshots".equals(method.getName())) {
                                return service;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> model != null;
                    case "active" -> {
                        if (model == null) {
                            throw new IllegalStateException("No active model");
                        }
                        yield model;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("model".equals(method.getName())) {
                        return modelAccess;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class InMemoryTempSnapshotService implements ModelingTempSnapshotService {
        private final boolean available;
        private final boolean[] saved = new boolean[SLOT_COUNT];
        private final AtomicReference<Integer> visibleSlot = new AtomicReference<>(-1);

        InMemoryTempSnapshotService(final boolean available) {
            this.available = available;
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public ModelingTempSnapshotState state() {
            if (!available) {
                return ModelingTempSnapshotState.empty(false);
            }
            final List<ModelingTempSnapshotSlotState> slots = new ArrayList<>(SLOT_COUNT);
            final int vis = visibleSlot.get();
            for (int i = 0; i < SLOT_COUNT; i++) {
                slots.add(new ModelingTempSnapshotSlotState(i, saved[i], vis == i, false));
            }
            return new ModelingTempSnapshotState(true, true, slots, vis, -1);
        }

        @Override
        public ModelingTempSnapshotOperationResult save(final int slotIndex) {
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            saved[slotIndex] = true;
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.SAVED, slotIndex, state(), "Saved slot " + slotIndex);
        }

        @Override
        public ModelingTempSnapshotOperationResult show(final int slotIndex) {
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            if (!saved[slotIndex]) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.SLOT_EMPTY, slotIndex, state(), "Slot empty");
            }
            if (visibleSlot.get() == slotIndex) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.NO_OP, slotIndex, state(), "Already visible");
            }
            visibleSlot.set(slotIndex);
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.SHOWN, slotIndex, state(), "Shown");
        }

        @Override
        public ModelingTempSnapshotOperationResult hide(final int slotIndex) {
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            if (visibleSlot.get() != slotIndex) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.NO_OP, slotIndex, state(), "Already hidden");
            }
            visibleSlot.set(-1);
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.HIDDEN, slotIndex, state(), "Hidden");
        }
    }
}
