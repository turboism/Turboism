package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.DiagnosticsCapabilities;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.ModelStatisticsSnapshot;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderEntry;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderItemType;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderSnapshot;
import org.junit.jupiter.api.Test;

final class NativeOwDiagnosticsBridgeTest {

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");

        final OwDiagnosticsService closed = new NativeOwDiagnosticsBridge(() -> null, profile);
        assertThrows(IllegalStateException.class, closed::readStatistics);
        assertThrows(IllegalStateException.class, closed::readRenderOrder);

        final NativeOwWindowController.LiveOwSession noProject =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, new Object(), null, null);
        final OwDiagnosticsService missingProject = new NativeOwDiagnosticsBridge(() -> noProject, profile);
        assertThrows(IllegalStateException.class, missingProject::readStatistics);
        assertThrows(IllegalStateException.class, missingProject::readRenderOrder);
    }

    @Test
    void readsStatisticsAndOnDemandRenderOrderOn5305WithPrivateWidgetMethodAndZeroTimers() {
        final OwPreviewDiagnosticsHostProfile profile5305 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        final FakeCoreModel coreModel = new FakeCoreModel(
                new FakeIdItem[] {new FakeIdItem("ParamAngleX"), new FakeIdItem("ParamAngleY")},
                new FakeIdItem[] {new FakeIdItem("PartHead"), new FakeIdItem("PartBody")},
                new FakeIdItem[] {new FakeIdItem("ArtMesh0"), new FakeIdItem("ArtMesh1")},
                new int[] {500, 100, 300},
                new FakeOffscreenView[] {new FakeOffscreenView("Offscreen0", 0)});
        final FakeModelSdk model = new FakeModelSdk(coreModel, 2048, 2048);
        final FakeProject project = new FakeProject(model);
        final FakePrivateStatisticsWidget statsWidget = new FakePrivateStatisticsWidget("Parameters: 2\nParts: 2");
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, statsWidget, null, null);

        final OwDiagnosticsService service =
                new NativeOwDiagnosticsBridge(() -> session, profile5305, s -> statsWidget);
        final DiagnosticsCapabilities caps = service.capabilities();
        assertTrue(caps.statisticsSupported());
        assertTrue(caps.offscreenDepthSupported());
        assertTrue(caps.renderOrderSupported());

        final ModelStatisticsSnapshot stats = service.readStatistics();
        assertTrue(stats.offscreenDepthSupported());
        assertEquals(2, stats.parameterCount());
        assertEquals(2, stats.partCount());
        assertEquals(2, stats.drawableCount());
        assertEquals(1, stats.offscreenCount());
        assertEquals(2048, stats.canvasWidth());
        assertEquals(2048, stats.canvasHeight());
        assertEquals(Integer.valueOf(2), stats.maxOffscreenDepth());
        assertEquals("Parameters: 2\nParts: 2", stats.statisticsText());

        final RenderOrderSnapshot order = service.readRenderOrder();
        assertTrue(order.supported());
        assertEquals("", order.unavailableReason());
        assertEquals(3, order.entries().size());

        final RenderOrderEntry first = order.entries().get(0);
        assertEquals(RenderOrderItemType.DRAWABLE, first.type());
        assertEquals("ArtMesh0", first.id());
        assertEquals(500, first.renderOrder());

        final RenderOrderEntry second = order.entries().get(1);
        assertEquals(RenderOrderItemType.DRAWABLE, second.type());
        assertEquals("ArtMesh1", second.id());
        assertEquals(100, second.renderOrder());

        final RenderOrderEntry offscreen = order.entries().get(2);
        assertEquals(RenderOrderItemType.OFFSCREEN, offscreen.type());
        assertEquals("PartHead", offscreen.id());
        assertEquals(300, offscreen.renderOrder());
    }

    @Test
    void degradesRenderOrderAndOffscreenDepthExplicitlyOnPre5300Versions() {
        final OwPreviewDiagnosticsHostProfile profile5000 = OwPreviewDiagnosticsHostProfile.requireVersion("5.0.00");
        final FakeCoreModel coreModel = new FakeCoreModel(
                new FakeIdItem[] {new FakeIdItem("ParamA")},
                new FakeIdItem[] {new FakeIdItem("PartA")},
                new FakeIdItem[] {new FakeIdItem("ArtMeshA")},
                null,
                null);
        final FakeModelSdk model = new FakeModelSdk(coreModel, 1024, 1024);
        final FakeProject project = new FakeProject(model);
        final FakePublicStatisticsWidget statsWidget = new FakePublicStatisticsWidget("Legacy Stats");
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), project, statsWidget, null, null);

        final OwDiagnosticsService service =
                new NativeOwDiagnosticsBridge(() -> session, profile5000, s -> statsWidget);
        assertFalse(service.capabilities().renderOrderSupported());
        assertFalse(service.capabilities().offscreenDepthSupported());

        final ModelStatisticsSnapshot stats = service.readStatistics();
        assertEquals(1, stats.parameterCount());
        assertEquals(1, stats.partCount());
        assertEquals(1, stats.drawableCount());
        assertEquals(0, stats.offscreenCount());
        assertNull(stats.maxOffscreenDepth());
        assertFalse(stats.offscreenDepthSupported());
        assertEquals("Legacy Stats", stats.statisticsText());

        final RenderOrderSnapshot order = service.readRenderOrder();
        assertFalse(order.supported());
        assertTrue(order.entries().isEmpty());
        assertFalse(order.unavailableReason().isBlank());
    }

    public static final class FakeMainFrame {
        @SuppressWarnings("unused")
        private final Object statsWidget;

        FakeMainFrame(final Object statsWidget) {
            this.statsWidget = statsWidget;
        }
    }

    public static final class FakeProject {
        private final FakeModelSdk model;

        FakeProject(final FakeModelSdk model) {
            this.model = model;
        }

        public FakeModelSdk getModel() {
            return model;
        }
    }

    public static final class FakeModelSdk {
        private final FakeCoreModel sdkModel;
        private final int width;
        private final int height;

        FakeModelSdk(final FakeCoreModel sdkModel, final int width, final int height) {
            this.sdkModel = sdkModel;
            this.width = width;
            this.height = height;
        }

        public FakeCoreModel getSdkModel() {
            return sdkModel;
        }

        public int getCanvasWidth() {
            return width;
        }

        public int getCanvasHeight() {
            return height;
        }
    }

    public static final class FakeIdItem {
        private final String id;

        FakeIdItem(final String id) {
            this.id = id;
        }

        public String getId() {
            return id;
        }
    }

    public static final class FakeOffscreenView {
        private final String id;
        private final int referenceObjectIndex;

        FakeOffscreenView(final String id, final int referenceObjectIndex) {
            this.id = id;
            this.referenceObjectIndex = referenceObjectIndex;
        }

        public String getId() {
            return id;
        }

        public int getReferenceObjectIndices() {
            return referenceObjectIndex;
        }
    }

    public static final class FakeCoreModel {
        private final FakeIdItem[] parameters;
        private final FakeIdItem[] parts;
        private final FakeIdItem[] drawables;
        private final int[] renderOrders;
        private final FakeOffscreenView[] offscreens;

        FakeCoreModel(
                final FakeIdItem[] parameters,
                final FakeIdItem[] parts,
                final FakeIdItem[] drawables,
                final int[] renderOrders,
                final FakeOffscreenView[] offscreens) {
            this.parameters = parameters;
            this.parts = parts;
            this.drawables = drawables;
            this.renderOrders = renderOrders;
            this.offscreens = offscreens;
        }

        public FakeIdItem[] getParameterViews() {
            return parameters;
        }

        public FakeIdItem[] getPartViews() {
            return parts;
        }

        public FakeIdItem[] getDrawableViews() {
            return drawables;
        }

        public int[] getRenderOrders() {
            return renderOrders;
        }

        public FakeOffscreenView[] getOffscreenRenderingViews() {
            return offscreens;
        }
    }

    public static final class FakePublicStatisticsWidget {
        private final String text;

        FakePublicStatisticsWidget(final String text) {
            this.text = text;
        }

        public String getStatistics() {
            return text;
        }
    }

    public static final class FakePrivateStatisticsWidget {
        private final String text;

        FakePrivateStatisticsWidget(final String text) {
            this.text = text;
        }

        @SuppressWarnings("unused")
        private String getStatistics() {
            return text;
        }

        @SuppressWarnings("unused")
        private int getOffscreenDepth(final Object view) {
            return 2;
        }
    }
}
