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

    @Test
    void productionConstructorResolvesNativeStatisticsWidgetAndMultiLevelOffscreenDepthOn5305() {
        final OwPreviewDiagnosticsHostProfile profile5305 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        final FakeOffscreenView shallow = new FakeOffscreenView("Offscreen0", 0);
        final FakeOffscreenView nested = new FakeOffscreenView("Offscreen1", 1);
        final FakeOffscreenView deep = new FakeOffscreenView("Offscreen2", 2);
        final FakeCoreModel coreModel = new FakeCoreModel(
                new FakeIdItem[] {new FakeIdItem("ParamAngleX")},
                new FakeIdItem[] {new FakeIdItem("PartRoot"), new FakeIdItem("PartMid"), new FakeIdItem("PartLeaf")},
                new FakeIdItem[] {new FakeIdItem("ArtMesh0")},
                new int[] {500, 510, 520, 530},
                new FakeOffscreenView[] {shallow, nested, deep});
        final FakeModelSdk model = new FakeModelSdk(coreModel, 2048, 2048);
        final FakeProject project = new FakeProject(model);
        final FakePrivateDepthMapStatisticsWidget statsWidget = new FakePrivateDepthMapStatisticsWidget(
                "Model Statistics\nOffscreen Max Depth: 3", java.util.Map.of(shallow, 1, nested, 2, deep, 3));
        final FakeModernModelSetting modelSetting = new FakeModernModelSetting(statsWidget);
        final FakeViewer viewer =
                new FakeViewer(new FakeModernMainFrame(new FakeSettingWidget(new FakeSettingHolder(modelSetting))));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), viewer, project, null, null, null);

        final OwDiagnosticsService service = new NativeOwDiagnosticsBridge(() -> session, profile5305);
        final ModelStatisticsSnapshot stats = service.readStatistics();
        assertTrue(stats.offscreenDepthSupported());
        assertEquals(3, stats.offscreenCount());
        assertEquals(Integer.valueOf(3), stats.maxOffscreenDepth());
        assertEquals("Model Statistics\nOffscreen Max Depth: 3", stats.statisticsText());
    }

    @Test
    void productionConstructorResolvesNativeStatisticsAcrossPre5300BandsWithVersionGatedOffscreenDepth() {
        final OwPreviewDiagnosticsHostProfile profile5000 = OwPreviewDiagnosticsHostProfile.requireVersion("5.0.00");
        final FakeCoreModel coreModel = new FakeCoreModel(
                new FakeIdItem[] {new FakeIdItem("ParamA")},
                new FakeIdItem[] {new FakeIdItem("PartA")},
                new FakeIdItem[] {new FakeIdItem("ArtMeshA")},
                null,
                null);
        final FakeProject project = new FakeProject(new FakeModelSdk(coreModel, 1024, 1024));
        final FakePublicStatisticsWidget stats5000 = new FakePublicStatisticsWidget("Native 5.0.00 Stats");
        final FakeViewer viewer5000 = new FakeViewer(new FakeLegacyMainFrame(
                new FakeSettingWidget(new FakeSettingHolder(new FakeLegacyModelSetting(stats5000)))));
        final NativeOwWindowController.LiveOwSession session5000 =
                new NativeOwWindowController.LiveOwSession(new Object(), viewer5000, project, null, null, null);

        final ModelStatisticsSnapshot snap5000 =
                new NativeOwDiagnosticsBridge(() -> session5000, profile5000).readStatistics();
        assertEquals("Native 5.0.00 Stats", snap5000.statisticsText());
        assertFalse(snap5000.offscreenDepthSupported());
        assertNull(snap5000.maxOffscreenDepth());

        final OwPreviewDiagnosticsHostProfile profile5203 = OwPreviewDiagnosticsHostProfile.requireVersion("5.2.03");
        final FakePrivateStatisticsWidget stats5203 = new FakePrivateStatisticsWidget("Native 5.2.03 Stats");
        final FakeViewer viewer5203 = new FakeViewer(new FakeLegacyMainFrame(
                new FakeSettingWidget(new FakeSettingHolder(new FakeModernModelSetting(stats5203)))));
        final NativeOwWindowController.LiveOwSession session5203 =
                new NativeOwWindowController.LiveOwSession(new Object(), viewer5203, project, null, null, null);

        final ModelStatisticsSnapshot snap5203 =
                new NativeOwDiagnosticsBridge(() -> session5203, profile5203).readStatistics();
        assertEquals("Native 5.2.03 Stats", snap5203.statisticsText());
        assertFalse(snap5203.offscreenDepthSupported());
        assertNull(snap5203.maxOffscreenDepth());
    }

    @Test
    void computesMultiLevelOffscreenDepthFromCorePartsWhenModelSettingNotSelectedAndGuardsCycles() {
        final OwPreviewDiagnosticsHostProfile profile5305 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        // Hierarchy: Part0(offscreen 0) -> Part1(non-offscreen) -> Part2(offscreen 1) -> Part3(offscreen 2)
        // Expected depth for Offscreen2 (refPart=3): 3 (Part3 + Part2 + Part0)
        final FakePartView[] parts = new FakePartView[] {
            new FakePartView("PartRoot", -1, 0),
            new FakePartView("PartWrapper", 0, -1),
            new FakePartView("PartMid", 1, 1),
            new FakePartView("PartLeaf", 2, 2),
            // Cycle pair: Part4 <-> Part5
            new FakePartView("PartCycleA", 5, 3),
            new FakePartView("PartCycleB", 4, 4)
        };
        final FakeOffscreenView[] offscreens = new FakeOffscreenView[] {
            new FakeOffscreenView("Off0", 0),
            new FakeOffscreenView("Off1", 2),
            new FakeOffscreenView("Off2", 3),
            new FakeOffscreenView("OffCycle", 4)
        };
        final FakeCoreModel coreModel = new FakeCoreModel(
                new FakeIdItem[] {new FakeIdItem("ParamX")},
                parts,
                new FakeIdItem[] {new FakeIdItem("ArtMesh0")},
                new int[] {500, 510, 520, 530, 540},
                offscreens);
        final FakeProject project = new FakeProject(new FakeModelSdk(coreModel, 2048, 2048));
        // Viewer has a non-model setting panel selected, so statsWidget resolves to null.
        final FakeViewer viewer =
                new FakeViewer(new FakeModernMainFrame(new FakeSettingWidget(new FakeSettingHolder(new Object()))));
        final NativeOwWindowController.LiveOwSession session =
                new NativeOwWindowController.LiveOwSession(new Object(), viewer, project, null, null, null);

        final ModelStatisticsSnapshot stats =
                new NativeOwDiagnosticsBridge(() -> session, profile5305).readStatistics();
        assertTrue(stats.offscreenDepthSupported());
        assertEquals(4, stats.offscreenCount());
        assertEquals(Integer.valueOf(3), stats.maxOffscreenDepth());
        assertTrue(stats.statisticsText().contains("Canvas: 2048x2048"));
    }

    @Test
    void hostProfileExposesStatisticsResolutionKeysAcrossAllTwentyOneVersions() {
        for (final String version : OwPreviewDiagnosticsHostProfile.reviewedVersions()) {
            final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion(version);
            assertEquals("c", profile.viewerMainFrameGetter(), version);
            assertEquals("getCurSetting", profile.settingWidgetCurSettingGetter(), version);
            assertEquals("a", profile.settingHolderWidgetGetter(), version);
            assertEquals("getParentPartIndex", profile.corePartGetParentPartIndexMethod(), version);
            if (version.compareTo("5.3.00") >= 0) {
                assertEquals("v", profile.mainFrameSettingGetter(), version);
                assertNull(profile.modelSettingStatisticsGetter(), version);
                assertEquals("statisticsWidget", profile.modelSettingStatisticsField(), version);
                assertEquals("getOffscreenIndices", profile.corePartGetOffscreenIndicesMethod(), version);
                assertTrue(profile.offscreenDepthSupported(), version);
            } else {
                assertEquals("u", profile.mainFrameSettingGetter(), version);
                assertNull(profile.corePartGetOffscreenIndicesMethod(), version);
                assertFalse(profile.offscreenDepthSupported(), version);
                if (version.compareTo("5.2.00") >= 0) {
                    assertNull(profile.modelSettingStatisticsGetter(), version);
                    assertEquals("statisticsWidget", profile.modelSettingStatisticsField(), version);
                } else {
                    assertEquals("getStatisticsPanel", profile.modelSettingStatisticsGetter(), version);
                    assertEquals("statisticsPanel", profile.modelSettingStatisticsField(), version);
                }
            }
        }
    }

    public static final class FakeViewer {
        private final Object mainFrame;

        FakeViewer(final Object mainFrame) {
            this.mainFrame = mainFrame;
        }

        public Object c() {
            return mainFrame;
        }
    }

    public static final class FakeLegacyMainFrame {
        private final Object settingWidget;

        FakeLegacyMainFrame(final Object settingWidget) {
            this.settingWidget = settingWidget;
        }

        public Object u() {
            return settingWidget;
        }
    }

    public static final class FakeModernMainFrame {
        private final Object settingWidget;

        FakeModernMainFrame(final Object settingWidget) {
            this.settingWidget = settingWidget;
        }

        public Object v() {
            return settingWidget;
        }
    }

    public static final class FakeSettingWidget {
        private final Object curSetting;

        FakeSettingWidget(final Object curSetting) {
            this.curSetting = curSetting;
        }

        public Object getCurSetting() {
            return curSetting;
        }
    }

    public static final class FakeSettingHolder {
        private final Object widget;

        FakeSettingHolder(final Object widget) {
            this.widget = widget;
        }

        public Object a() {
            return widget;
        }
    }

    public static final class FakeLegacyModelSetting {
        private final Object statisticsPanel;

        FakeLegacyModelSetting(final Object statisticsPanel) {
            this.statisticsPanel = statisticsPanel;
        }

        public Object getStatisticsPanel() {
            return statisticsPanel;
        }
    }

    public static final class FakeModernModelSetting {
        @SuppressWarnings("unused")
        private final Object statisticsWidget;

        FakeModernModelSetting(final Object statisticsWidget) {
            this.statisticsWidget = statisticsWidget;
        }
    }

    public static final class FakePartView extends FakeIdItem {
        private final int parentPartIndex;
        private final int offscreenIndices;

        FakePartView(final String id, final int parentPartIndex, final int offscreenIndices) {
            super(id);
            this.parentPartIndex = parentPartIndex;
            this.offscreenIndices = offscreenIndices;
        }

        public int getParentPartIndex() {
            return parentPartIndex;
        }

        public int getOffscreenIndices() {
            return offscreenIndices;
        }
    }

    public static final class FakePrivateDepthMapStatisticsWidget {
        private final String text;
        private final java.util.Map<Object, Integer> depths;

        FakePrivateDepthMapStatisticsWidget(final String text, final java.util.Map<Object, Integer> depths) {
            this.text = text;
            this.depths = depths;
        }

        @SuppressWarnings("unused")
        private String getStatistics() {
            return text;
        }

        @SuppressWarnings("unused")
        private int getOffscreenDepth(final Object view) {
            return depths.getOrDefault(view, 0);
        }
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

    public static class FakeIdItem {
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
