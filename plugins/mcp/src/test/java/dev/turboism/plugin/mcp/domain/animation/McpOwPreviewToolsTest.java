package dev.turboism.plugin.mcp.domain.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.BackgroundColorSnapshot;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleListener;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleReadResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleSubscription;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.ColorRgba;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewActionResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewCapabilities;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewStateSnapshot;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpOwPreviewToolsTest {

    @Test
    void allPreviewActionsWorkEndToEnd() {
        final FakeService svc = new FakeService();
        final McpOwPreviewTools tools = new McpOwPreviewTools(facade(svc), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog catalog = tools.tools();

        final Map<?, ?> caps = call(catalog, Map.of("action", "capabilities"));
        assertEquals(true, caps.get("ok"));
        assertEquals(true, ((Map<?, ?>) caps.get("capabilities")).get("cameraScaleReadSupported"));

        final Map<?, ?> state = call(catalog, Map.of("action", "read_state"));
        assertEquals(true, state.get("ok"));
        assertEquals(1.0f, ((Number) state.get("cameraScale")).floatValue(), 1e-5f);

        final Map<?, ?> scaled = call(catalog, Map.of("action", "set_camera_scale", "scale", 2.0));
        assertEquals(true, scaled.get("ok"));
        assertEquals(2.0f, svc.scale, 1e-5f);

        final Map<?, ?> scaleRead = call(catalog, Map.of("action", "get_camera_scale"));
        assertEquals(true, scaleRead.get("ok"));
        assertEquals(2.0f, ((Number) scaleRead.get("scale")).floatValue(), 1e-5f);

        assertEquals(true, call(catalog, Map.of("action", "show_full_model")).get("applied"));
        assertEquals(true, call(catalog, Map.of("action", "center_camera")).get("applied"));
        assertEquals(true, call(catalog, Map.of("action", "clear_mouse_motion")).get("applied"));

        final Map<?, ?> bgSet = call(
                catalog, Map.of("action", "set_background_color", "red", 10, "green", 20, "blue", 30, "alpha", 255));
        assertEquals(true, bgSet.get("ok"));
        assertEquals(10, svc.bg.red());

        final Map<?, ?> tbgSet = call(
                catalog,
                Map.of("action", "set_translucent_background_color", "red", 40, "green", 50, "blue", 60, "alpha", 128));
        assertEquals(true, tbgSet.get("ok"));
        assertEquals(128, svc.translucentBg.alpha());

        assertEquals(
                true, call(catalog, Map.of("action", "read_background_color")).get("ok"));
        assertEquals(
                true,
                call(catalog, Map.of("action", "set_translucent", "translucent", true))
                        .get("applied"));
        assertTrue(svc.translucent);

        assertEquals(true, call(catalog, Map.of("action", "set_fps", "fps", 30)).get("applied"));
        assertEquals(30, svc.fps);
    }

    @Test
    void rejectsUnknownActionCleanly() {
        final McpOwPreviewTools tools =
                new McpOwPreviewTools(facade(new FakeService()), new McpExecutionBridge(directScheduler()));
        final McpToolCatalog.SchemaMismatch ex =
                assertThrows(McpToolCatalog.SchemaMismatch.class, () -> call(tools.tools(), Map.of("action", "bogus")));
        assertTrue(ex.getMessage().contains("action"));
    }

    private static Map<?, ?> call(final McpToolCatalog catalog, final Map<String, Object> args) {
        return (Map<?, ?>)
                McpRequestRegistry.inSession("session-ow-preview", () -> catalog.call(McpOwPreviewTools.TOOL, args))
                        .get("structuredContent");
    }

    private static CubismFacade facade(final OwPreviewService svc) {
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("owPreview".equals(method.getName())) {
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

    private static final class FakeService implements OwPreviewService {
        float scale = 1.0f;
        ColorRgba bg = new ColorRgba(0, 0, 0, 255);
        ColorRgba translucentBg = new ColorRgba(0, 0, 0, 0);
        boolean translucent;
        int fps = 60;

        @Override
        public PreviewCapabilities capabilities() {
            return new PreviewCapabilities(true, true, true, true, true, true, true, true, true, true, "");
        }

        @Override
        public PreviewStateSnapshot readState() {
            return new PreviewStateSnapshot(scale, bg, translucent, capabilities());
        }

        @Override
        public CameraScaleReadResult getCameraScale() {
            return new CameraScaleReadResult(true, scale, "");
        }

        @Override
        public PreviewActionResult setCameraScale(final float scale) {
            this.scale = scale;
            return PreviewActionResult.ok();
        }

        @Override
        public PreviewActionResult showFullModel() {
            return PreviewActionResult.ok();
        }

        @Override
        public PreviewActionResult centerCamera() {
            return PreviewActionResult.ok();
        }

        @Override
        public PreviewActionResult clearMouseMotion() {
            return PreviewActionResult.ok();
        }

        @Override
        public BackgroundColorSnapshot readBackgroundColor() {
            return new BackgroundColorSnapshot(true, bg, bg, translucentBg, "");
        }

        @Override
        public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
            this.bg = color;
            return readBackgroundColor();
        }

        @Override
        public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
            this.translucentBg = color;
            return readBackgroundColor();
        }

        @Override
        public PreviewActionResult setTranslucent(final boolean translucent) {
            this.translucent = translucent;
            return PreviewActionResult.ok();
        }

        @Override
        public PreviewActionResult setFps(final int fps) {
            this.fps = fps;
            return PreviewActionResult.ok();
        }

        @Override
        public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
            return new CameraScaleSubscription() {
                @Override
                public boolean active() {
                    return true;
                }

                @Override
                public String unavailableReason() {
                    return "";
                }

                @Override
                public void close() {}
            };
        }
    }
}
