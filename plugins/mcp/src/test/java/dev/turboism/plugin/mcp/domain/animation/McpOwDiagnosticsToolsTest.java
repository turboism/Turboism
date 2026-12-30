package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.DiagnosticsCapabilities;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.ModelStatisticsSnapshot;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderEntry;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderItemType;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderSnapshot;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpOwDiagnosticsToolsTest {

    @Test
    void capabilitiesStatisticsAndRenderOrderWorkEndToEnd() {
        final McpOwDiagnosticsTools tools =
                new McpOwDiagnosticsTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> caps = call(catalog, Map.of("action", "capabilities"));
        assertEquals(true, caps.get("ok"));
        assertEquals(true, caps.get("renderOrderSupported"));

        final Map<?, ?> stats = call(catalog, Map.of("action", "read_statistics"));
        assertEquals(true, stats.get("ok"));
        assertEquals("Parameters: 42", stats.get("statisticsText"));
        assertEquals(42, stats.get("parameterCount"));
        assertEquals(2, stats.get("offscreenCount"));
        assertEquals(3, stats.get("maxOffscreenDepth"));
        assertEquals(true, stats.get("offscreenDepthSupported"));

        final Map<?, ?> order = call(catalog, Map.of("action", "read_render_order"));
        assertEquals(true, order.get("ok"));
        assertEquals(true, order.get("supported"));
        final List<?> entries = (List<?>) order.get("entries");
        assertEquals(2, entries.size());
        assertEquals("DRAWABLE", ((Map<?, ?>) entries.get(0)).get("type"));
        assertEquals("OFFSCREEN", ((Map<?, ?>) entries.get(1)).get("type"));
    }

    @Test
    void reportsNativeStatisticsAndNullOffscreenDepthOnPre5300Releases() {
        final OwDiagnosticsService pre5300 = new OwDiagnosticsService() {
            @Override
            public DiagnosticsCapabilities capabilities() {
                return new DiagnosticsCapabilities(true, false, false, "Pre-5.3.00");
            }

            @Override
            public ModelStatisticsSnapshot readStatistics() {
                return new ModelStatisticsSnapshot("Native Legacy Stats", 1024, 1024, 10, 4, 32, 0, null, false);
            }

            @Override
            public RenderOrderSnapshot readRenderOrder() {
                return new RenderOrderSnapshot(false, List.of(), "Pre-5.3.00");
            }
        };
        final McpToolCatalog catalog =
                new McpOwDiagnosticsTools(facade(pre5300), new McpExecutionBridge(directScheduler())).tools();

        final Map<?, ?> stats = call(catalog, Map.of("action", "read_statistics"));
        assertEquals(true, stats.get("ok"));
        assertEquals("Native Legacy Stats", stats.get("statisticsText"));
        assertEquals(false, stats.get("offscreenDepthSupported"));
        assertEquals(null, stats.get("maxOffscreenDepth"));
    }

    @Test
    void rejectsUnknownActionCleanly() {
        final McpOwDiagnosticsTools tools =
                new McpOwDiagnosticsTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog.SchemaMismatch ex =
                assertThrows(McpToolCatalog.SchemaMismatch.class, () -> call(tools.tools(), Map.of("action", "bogus")));
        assertTrue(ex.getMessage().contains("action"));
    }

    private static Map<?, ?> call(final McpToolCatalog catalog, final Map<String, Object> args) {
        return (Map<?, ?>)
                McpRequestRegistry.inSession("session-ow-diag", () -> catalog.call(McpOwDiagnosticsTools.TOOL, args))
                        .get("structuredContent");
    }

    private static CubismFacade facade(final OwDiagnosticsService svc) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("owDiagnostics".equals(method.getName())) {
                        return svc;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static UiScheduler directScheduler() {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable runnable) {
                runnable.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable runnable, final Duration delay) {
                runnable.run();
                return () -> {};
            }
        };
    }

    private static final class FakeService implements OwDiagnosticsService {
        @Override
        public DiagnosticsCapabilities capabilities() {
            return new DiagnosticsCapabilities(true, true, true, "");
        }

        @Override
        public ModelStatisticsSnapshot readStatistics() {
            return new ModelStatisticsSnapshot("Parameters: 42", 2048, 2048, 42, 12, 128, 2, 3, true);
        }

        @Override
        public RenderOrderSnapshot readRenderOrder() {
            return new RenderOrderSnapshot(
                    true,
                    List.of(
                            new RenderOrderEntry(0, "ArtMesh0", RenderOrderItemType.DRAWABLE, 500),
                            new RenderOrderEntry(1, "PartHead", RenderOrderItemType.OFFSCREEN, 510)),
                    "");
        }
    }
}
