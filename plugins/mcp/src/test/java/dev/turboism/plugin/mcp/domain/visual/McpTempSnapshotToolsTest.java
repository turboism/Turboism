package dev.turboism.plugin.mcp.domain.visual;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpTempSnapshotToolsTest {

    @Test
    void registersBothToolsAndReadsSlotStates() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService();
        final McpTempSnapshotTools tools =
                new McpTempSnapshotTools(facade(service), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final McpRegisteredTool getTool = catalog.registration(McpTempSnapshotTools.TOOL_GET);
        final McpRegisteredTool controlTool = catalog.registration(McpTempSnapshotTools.TOOL_CONTROL);
        assertNotNull(getTool);
        assertNotNull(controlTool);
        assertTrue(getTool.versionSupport().supportedVersions().contains("5.0.00"));
        assertTrue(getTool.versionSupport().supportedVersions().contains("5.3.05"));

        final Map<?, ?> state = call(catalog, McpTempSnapshotTools.TOOL_GET, Map.of());
        assertEquals(Boolean.TRUE, state.get("serviceAvailable"));
        assertEquals(Boolean.TRUE, state.get("available"));
        assertEquals(Boolean.TRUE, state.get("modelingViewActive"));
        assertEquals(4, state.get("slotCount"));
        assertEquals(-1, state.get("visibleSlotIndex"));
        assertEquals(4, ((List<?>) state.get("slots")).size());
    }

    @Test
    void controlsSaveShowToggleAndHideAcrossAllFourSlots() {
        final FakeTempSnapshotService service = new FakeTempSnapshotService();
        final McpTempSnapshotTools tools =
                new McpTempSnapshotTools(facade(service), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        for (int slot = 0; slot < ModelingTempSnapshotService.SLOT_COUNT; slot++) {
            final Map<?, ?> saveRes =
                    call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "SAVE", "slotIndex", slot));
            assertEquals(Boolean.TRUE, saveRes.get("ok"));
            assertEquals("APPLIED", saveRes.get("status"));
            assertEquals(slot, saveRes.get("slotIndex"));

            final Map<?, ?> showRes =
                    call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "SHOW", "slotIndex", slot));
            assertEquals(Boolean.TRUE, showRes.get("ok"));
            assertEquals("APPLIED", showRes.get("status"));
            assertEquals(slot, ((Map<?, ?>) showRes.get("state")).get("visibleSlotIndex"));

            final Map<?, ?> toggleOff =
                    call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "TOGGLE", "slotIndex", slot));
            assertEquals(Boolean.TRUE, toggleOff.get("ok"));
            assertEquals(-1, ((Map<?, ?>) toggleOff.get("state")).get("visibleSlotIndex"));
        }

        call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "SHOW", "slotIndex", 2));
        final Map<?, ?> hideRes = call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "HIDE"));
        assertEquals(Boolean.TRUE, hideRes.get("ok"));
        assertEquals("APPLIED", hideRes.get("status"));
        assertEquals(-1, ((Map<?, ?>) hideRes.get("state")).get("visibleSlotIndex"));
    }

    @Test
    void failsClosedWhenServiceUnavailableOrOutsideModelingView() {
        final McpTempSnapshotTools unavailableTools = new McpTempSnapshotTools(
                facade(ModelingTempSnapshotService.unavailable()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = unavailableTools.tools();

        final Map<?, ?> state = call(catalog, McpTempSnapshotTools.TOOL_GET, Map.of());
        assertEquals(Boolean.FALSE, state.get("serviceAvailable"));
        assertEquals(Boolean.FALSE, state.get("available"));

        final Map<?, ?> control =
                call(catalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "SAVE", "slotIndex", 0));
        assertEquals(Boolean.FALSE, control.get("ok"));
        assertEquals("UNAVAILABLE", control.get("status"));

        final FakeTempSnapshotService nonModeling = new FakeTempSnapshotService();
        nonModeling.modelingViewActive = false;
        final McpToolCatalog nonModelingCatalog =
                new McpTempSnapshotTools(facade(nonModeling), new McpExecutionBridge(directScheduler())).tools();
        final Map<?, ?> nonModelingRes =
                call(nonModelingCatalog, McpTempSnapshotTools.TOOL_CONTROL, Map.of("action", "HIDE"));
        assertEquals(Boolean.FALSE, nonModelingRes.get("ok"));
        assertEquals("NOT_MODELING_VIEW", nonModelingRes.get("status"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(
            final McpToolCatalog catalog, final String toolName, final Map<String, Object> args) {
        return (Map<String, Object>)
                McpRequestRegistry.inSession("session-tempsnapshot", () -> catalog.call(toolName, args))
                        .get("structuredContent");
    }

    private static CubismFacade facade(final ModelingTempSnapshotService service) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("tempSnapshots".equals(method.getName())) {
                        return service;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static UiScheduler directScheduler() {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                work.run();
                return () -> {};
            }
        };
    }

    private static final class FakeTempSnapshotService implements ModelingTempSnapshotService {
        boolean modelingViewActive = true;
        final boolean[] saved = new boolean[SLOT_COUNT];
        int visibleSlot = -1;

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public TempSnapshotState state() {
            if (!modelingViewActive) {
                return TempSnapshotState.notModelingView();
            }
            final List<TempSnapshotSlotState> slots = new ArrayList<>(SLOT_COUNT);
            for (int i = 0; i < SLOT_COUNT; i++) {
                slots.add(new TempSnapshotSlotState(i, saved[i], visibleSlot == i, false));
            }
            return new TempSnapshotState(true, true, slots, visibleSlot, -1);
        }

        @Override
        public TempSnapshotOperationResult save(final int slotIndex) {
            if (!modelingViewActive) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.NOT_MODELING_VIEW, slotIndex, state(), "Not modeling view");
            }
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            saved[slotIndex] = true;
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, slotIndex, state(), "Saved");
        }

        @Override
        public TempSnapshotOperationResult show(final int slotIndex) {
            if (!modelingViewActive) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.NOT_MODELING_VIEW, slotIndex, state(), "Not modeling view");
            }
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            if (!saved[slotIndex]) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.SLOT_EMPTY, slotIndex, state(), "Empty slot");
            }
            if (visibleSlot == slotIndex) {
                return new TempSnapshotOperationResult(TempSnapshotOperationStatus.NO_OP, slotIndex, state(), "No-op");
            }
            visibleSlot = slotIndex;
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, slotIndex, state(), "Shown");
        }

        @Override
        public TempSnapshotOperationResult toggle(final int slotIndex) {
            if (!modelingViewActive) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.NOT_MODELING_VIEW, slotIndex, state(), "Not modeling view");
            }
            if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.INVALID_SLOT, slotIndex, state(), "Invalid slot");
            }
            if (!saved[slotIndex]) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.SLOT_EMPTY, slotIndex, state(), "Empty slot");
            }
            visibleSlot = (visibleSlot == slotIndex) ? -1 : slotIndex;
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, slotIndex, state(), "Toggled");
        }

        @Override
        public TempSnapshotOperationResult hide() {
            if (!modelingViewActive) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.NOT_MODELING_VIEW, -1, state(), "Not modeling view");
            }
            if (visibleSlot < 0) {
                return new TempSnapshotOperationResult(
                        TempSnapshotOperationStatus.NO_OP, -1, state(), "Already hidden");
            }
            final int prev = visibleSlot;
            visibleSlot = -1;
            return new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, prev, state(), "Hidden");
        }
    }
}
