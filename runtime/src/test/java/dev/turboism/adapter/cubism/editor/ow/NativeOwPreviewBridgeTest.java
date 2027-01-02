package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleReadResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.CameraScaleSubscription;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.ColorRgba;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewActionResult;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewCapabilities;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService.PreviewStateSnapshot;
import dev.turboism.sdk.plugin.Registration;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class NativeOwPreviewBridgeTest {

    @AfterEach
    void resetBridgeState() {
        NativeOwPreviewBridge.resetForTests();
    }

    @Test
    void hostProfileCoversAllTwentyOneReviewedCubismVersionsAndExactBands() {
        final Set<String> reviewed = ReviewedHostArtifacts.reviewedCubismVersions();
        assertTrue(!reviewed.isEmpty());
        assertEquals(reviewed, OwPreviewDiagnosticsHostProfile.reviewedVersions());

        for (final String version : reviewed) {
            final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion(version);
            assertEquals(version, profile.version());
            assertNotNull(profile.previewWidgetClass());
            assertNotNull(profile.projectClass());
            assertNotNull(profile.statisticsWidgetClass());
        }

        // Verify the 6 distinct capability bands via profile flags
        final OwPreviewDiagnosticsHostProfile v5000 = OwPreviewDiagnosticsHostProfile.requireVersion("5.0.00");
        assertTrue(v5000.isLegacyPreview());
        assertTrue(v5000.fpsSupported());
        assertFalse(v5000.showFullModelSupported());
        assertFalse(v5000.cameraScaleReadSupported());
        assertFalse(v5000.cameraScaleListenerSupported());
        assertFalse(v5000.renderOrderSupported());
        assertFalse(v5000.offscreenDepthSupported());

        final OwPreviewDiagnosticsHostProfile v5100 = OwPreviewDiagnosticsHostProfile.requireVersion("5.1.00");
        assertTrue(v5100.isLegacyPreview());
        assertFalse(v5100.fpsSupported());
        assertNotNull(v5100.previewGetTranslucentMethod());

        final OwPreviewDiagnosticsHostProfile v5202 = OwPreviewDiagnosticsHostProfile.requireVersion("5.2.02");
        assertTrue(v5202.isLegacyPreview());
        assertFalse(v5202.fpsSupported());
        assertNull(v5202.previewGetTranslucentMethod());
        assertNotNull(v5202.previewTranslucentField());

        final OwPreviewDiagnosticsHostProfile v5203 = OwPreviewDiagnosticsHostProfile.requireVersion("5.2.03");
        assertTrue(v5203.isModernPreview());
        assertTrue(v5203.fpsSupported());
        assertTrue(v5203.showFullModelSupported());
        assertTrue(v5203.cameraScaleListenerSupported());
        assertFalse(v5203.cameraScaleReadSupported());
        assertFalse(v5203.renderOrderSupported());
        assertFalse(v5203.offscreenDepthSupported());

        final OwPreviewDiagnosticsHostProfile v5300 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.00");
        assertTrue(v5300.isModernPreview());
        assertTrue(v5300.renderOrderSupported());
        assertTrue(v5300.offscreenDepthSupported());
        assertFalse(v5300.cameraScaleReadSupported());

        final OwPreviewDiagnosticsHostProfile v5305 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        assertTrue(v5305.isModernPreview());
        assertTrue(v5305.cameraScaleReadSupported());
        assertEquals("getCameraScale", v5305.previewGetCameraScaleMethod());
    }

    @Test
    void failsClosedWhenViewerClosedOrProjectMissing() {
        final OwPreviewDiagnosticsHostProfile profile = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");

        final OwPreviewService closed =
                new NativeOwPreviewBridge(() -> null, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, closed::readState);
        assertThrows(IllegalStateException.class, closed::getCameraScale);
        assertThrows(IllegalStateException.class, () -> closed.setCameraScale(1.5f));
        assertThrows(IllegalStateException.class, closed::showFullModel);
        assertThrows(IllegalStateException.class, closed::centerCamera);
        assertThrows(IllegalStateException.class, closed::clearMouseMotion);
        assertThrows(IllegalStateException.class, closed::readBackgroundColor);
        assertThrows(IllegalStateException.class, () -> closed.setBackgroundColor(new ColorRgba(1, 2, 3, 255)));
        assertThrows(
                IllegalStateException.class, () -> closed.setTranslucentBackgroundColor(new ColorRgba(1, 2, 3, 128)));
        assertThrows(IllegalStateException.class, () -> closed.setTranslucent(true));
        assertThrows(IllegalStateException.class, () -> closed.setFps(60));
        assertThrows(IllegalStateException.class, () -> closed.onCameraScaleChanged(scale -> {}));

        final NativeOwWindowController.LiveOwSession noProject =
                new NativeOwWindowController.LiveOwSession(new Object(), new Object(), null, new Object(), null, null);
        final OwPreviewService missingProject =
                new NativeOwPreviewBridge(() -> noProject, profile, getClass().getClassLoader());
        assertThrows(IllegalStateException.class, missingProject::readState);
    }

    @Test
    void modernV2BridgeSupportsAllOperationsAndDegradesScaleReadOn5203() {
        final OwPreviewDiagnosticsHostProfile profile5305 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.05");
        final FakeV2PreviewWidget widget = new FakeV2PreviewWidget();
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), new Object(), widget, null, null);

        final OwPreviewService service =
                new NativeOwPreviewBridge(() -> session, profile5305, getClass().getClassLoader());

        final PreviewCapabilities caps = service.capabilities();
        assertTrue(caps.cameraScaleWriteSupported());
        assertTrue(caps.cameraScaleReadSupported());
        assertTrue(caps.showFullModelSupported());
        assertTrue(caps.cameraScaleListenerSupported());

        final PreviewActionResult scaled = service.setCameraScale(2.5f);
        assertTrue(scaled.applied());
        assertEquals(2.5f, widget.cameraScale, 1e-5f);

        final CameraScaleReadResult scaleRead = service.getCameraScale();
        assertTrue(scaleRead.supported());
        assertEquals(2.5f, scaleRead.scale(), 1e-5f);

        assertTrue(service.showFullModel().applied());
        assertEquals(1, widget.showFullModelCalls);

        assertTrue(service.centerCamera().applied());
        assertEquals(1, widget.centerCameraCalls);

        assertTrue(service.clearMouseMotion().applied());
        assertEquals(1, widget.clearMouseMotionCalls);

        assertTrue(service.setTranslucent(true).applied());
        assertTrue(widget.translucent);

        assertTrue(service.setFps(30).applied());
        assertEquals(30, widget.fps);

        final PreviewStateSnapshot state = service.readState();
        assertTrue(state.capabilities().cameraScaleReadSupported());
        assertEquals(2.5f, state.cameraScale(), 1e-5f);

        // Verify explicit degradation of getCameraScale on 5.2.03
        final OwPreviewDiagnosticsHostProfile profile5203 = OwPreviewDiagnosticsHostProfile.requireVersion("5.2.03");
        final OwPreviewService service5203 =
                new NativeOwPreviewBridge(() -> session, profile5203, getClass().getClassLoader());
        final CameraScaleReadResult degradedScale = service5203.getCameraScale();
        assertFalse(degradedScale.supported());
        assertNull(degradedScale.scale());
        assertFalse(degradedScale.unavailableReason().isBlank());
    }

    @Test
    void legacyV1BridgeUsesCameraManagerAndDegradesUnsupportedOperationsExplicitly() {
        final OwPreviewDiagnosticsHostProfile profile5000 = OwPreviewDiagnosticsHostProfile.requireVersion("5.0.00");
        final FakeV1PreviewWidget widget = new FakeV1PreviewWidget();
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), new Object(), widget, null, null);

        final OwPreviewService v5000 =
                new NativeOwPreviewBridge(() -> session, profile5000, getClass().getClassLoader());

        assertTrue(v5000.setCameraScale(1.75f).applied());
        assertEquals(1.75f, widget.cameraManager.scale, 1e-5f);

        assertTrue(v5000.centerCamera().applied());
        assertTrue(widget.cameraManager.centered);

        final PreviewActionResult fullModel = v5000.showFullModel();
        assertFalse(fullModel.applied());
        assertFalse(fullModel.unavailableReason().isBlank());

        assertTrue(v5000.setFps(45).applied());
        assertEquals(45, widget.fps);

        assertTrue(v5000.setTranslucent(true).applied());
        assertTrue(widget.translucentMode);

        final PreviewStateSnapshot state5000 = v5000.readState();
        assertEquals(Boolean.TRUE, state5000.translucent());

        final List<Float> observed = new ArrayList<>();
        try (CameraScaleSubscription sub = v5000.onCameraScaleChanged(observed::add)) {
            assertFalse(sub.active());
            assertFalse(sub.unavailableReason().isBlank());
        }

        // On 5.2.02, FPS is not supported and translucent is read via field fallback
        final OwPreviewDiagnosticsHostProfile profile5202 = OwPreviewDiagnosticsHostProfile.requireVersion("5.2.02");
        final OwPreviewService v5202 =
                new NativeOwPreviewBridge(() -> session, profile5202, getClass().getClassLoader());
        final PreviewActionResult fps5202 = v5202.setFps(60);
        assertFalse(fps5202.applied());
        assertFalse(fps5202.unavailableReason().isBlank());
        assertEquals(Boolean.TRUE, v5202.readState().translucent());
    }

    @Test
    void cameraScaleFanoutUsesSharedProxyIsolatesExceptionsAndSurvivesHostRebind() {
        final FakeV2PreviewWidget widget = new FakeV2PreviewWidget();
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), new Object(), widget, null, null);
        final OwPreviewDiagnosticsHostProfile profile5304 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.04");
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final Registration brokerReg = NativeOwPreviewBridge.attachEventBroker(broker);
        try {
            final NativeOwPreviewBridge bridge = new NativeOwPreviewBridge(
                    () -> session, profile5304, getClass().getClassLoader());

            final List<Float> subscriber1Scales = new ArrayList<>();
            final List<Float> subscriber2Scales = new ArrayList<>();
            final List<Float> hostScales = new ArrayList<>();
            final AtomicInteger throwingCalls = new AtomicInteger();

            final CameraScaleSubscription subThrowing = bridge.onCameraScaleChanged(scale -> {
                throwingCalls.incrementAndGet();
                throw new RuntimeException("subscriber failure");
            });
            final CameraScaleSubscription sub1 = bridge.onCameraScaleChanged(subscriber1Scales::add);
            final CameraScaleSubscription sub2 = bridge.onCameraScaleChanged(subscriber2Scales::add);

            assertTrue(subThrowing.active());
            assertTrue(sub1.active());
            assertTrue(sub2.active());
            assertEquals(1, widget.setOnCameraScaleChangedCalls, "must install one shared proxy per widget");

            // Host re-invokes setOnCameraScaleChanged; ASM guard must preserve Turboism's proxy and chain host
            // callback.
            final kotlin.jvm.functions.Function1<Float, kotlin.Unit> hostCallback = scale -> {
                hostScales.add(scale);
                return kotlin.Unit.INSTANCE;
            };
            widget.setOnCameraScaleChanged(hostCallback);

            widget.fireCameraScaleChanged(1.75f);
            assertEquals(1, throwingCalls.get());
            assertEquals(List.of(1.75f), subscriber1Scales);
            assertEquals(List.of(1.75f), subscriber2Scales);
            assertEquals(List.of(1.75f), hostScales);

            // Closing sub1 leaves sub2 active.
            sub1.close();
            assertFalse(sub1.active());
            widget.fireCameraScaleChanged(2.25f);
            assertEquals(List.of(1.75f), subscriber1Scales);
            assertEquals(List.of(1.75f, 2.25f), subscriber2Scales);
            assertEquals(List.of(1.75f, 2.25f), hostScales);

            // Closing the remaining subscribers restores the latest host callback cleanly.
            subThrowing.close();
            sub2.close();
            assertFalse(sub2.active());
            assertEquals(hostCallback, widget.cameraScaleCallback, "last close must restore host callback");

            widget.fireCameraScaleChanged(3.0f);
            assertEquals(List.of(1.75f, 2.25f), subscriber2Scales);
            assertEquals(List.of(1.75f, 2.25f, 3.0f), hostScales);

            // Re-subscribing after close must install a fresh proxy and deliver events cleanly.
            final List<Float> resubscribedScales = new ArrayList<>();
            final OwPreviewService.CameraScaleSubscription sub3 = bridge.onCameraScaleChanged(resubscribedScales::add);
            assertTrue(sub3.active());
            widget.fireCameraScaleChanged(4.0f);
            assertEquals(List.of(4.0f), resubscribedScales);
            sub3.close();
            assertFalse(sub3.active());
        } finally {
            brokerReg.close();
        }
    }

    @Test
    void cameraScaleIsolatesPluginOwnersDispatchesAsyncAndPreservesOwnerAcrossBrokerMigration() throws Exception {
        final FakeV2PreviewWidget widget = new FakeV2PreviewWidget();
        final NativeOwWindowController.LiveOwSession session = new NativeOwWindowController.LiveOwSession(
                new Object(), new Object(), new Object(), widget, null, null);
        final OwPreviewDiagnosticsHostProfile profile5304 = OwPreviewDiagnosticsHostProfile.requireVersion("5.3.04");
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final List<RuntimeEventBroker.SubscriberFailure> failures = new java.util.concurrent.CopyOnWriteArrayList<>();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler, 64, ignored -> {}, failures::add);
        final RuntimeEventBroker.Owner ownerA = broker.admit("ow-preview-plugin-a");
        final RuntimeEventBroker.Owner ownerB = broker.admit("ow-preview-plugin-b");
        ownerA.activate();
        ownerB.activate();

        Registration brokerReg = null;
        try {
            final NativeOwPreviewBridge bridge = new NativeOwPreviewBridge(
                    () -> session, profile5304, getClass().getClassLoader());

            final java.util.concurrent.CountDownLatch pluginABlocked = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch releasePluginA = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch pluginBFirst = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch pluginBSecond = new java.util.concurrent.CountDownLatch(1);
            final List<Float> pluginBScales = new java.util.concurrent.CopyOnWriteArrayList<>();
            final AtomicInteger pluginACalls = new AtomicInteger();

            // Subscribe BEFORE attaching the scheduled broker to verify attachEventBroker preserves exact owner keys.
            final CameraScaleSubscription subA = bridge.onCameraScaleChanged(ownerA.key(), scale -> {
                pluginACalls.incrementAndGet();
                pluginABlocked.countDown();
                try {
                    releasePluginA.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                throw new RuntimeException("plugin-a camera scale failure");
            });
            final CameraScaleSubscription subB = bridge.onCameraScaleChanged(ownerB.key(), scale -> {
                pluginBScales.add(scale);
                if (pluginBScales.size() == 1) {
                    pluginBFirst.countDown();
                } else if (pluginBScales.size() == 2) {
                    pluginBSecond.countDown();
                }
            });

            brokerReg = NativeOwPreviewBridge.attachEventBroker(broker);

            // Firing on the host thread must return immediately without blocking on plugin A's slow callback.
            widget.fireCameraScaleChanged(1.5f);
            assertTrue(
                    pluginABlocked.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "plugin A callback should start on its async mailbox");
            assertTrue(
                    pluginBFirst.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "plugin B must receive camera scale asynchronously while plugin A is blocked");
            assertEquals(List.of(1.5f), pluginBScales);

            // Release plugin A so its failure is recorded against ownerA + exact operationId.
            releasePluginA.countDown();
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(1, failures.size());
            assertEquals(ownerA.key(), failures.get(0).owner());
            assertEquals(
                    NativeOwPreviewBridge.CAMERA_SCALE_OPERATION_ID,
                    failures.get(0).operationId());

            // Retiring ownerA stops further delivery to plugin A while plugin B keeps receiving events.
            ownerA.beginClosing();
            widget.fireCameraScaleChanged(2.25f);
            assertTrue(pluginBSecond.await(2, java.util.concurrent.TimeUnit.SECONDS));
            broker.awaitPendingDeliveries(java.time.Duration.ofSeconds(2));
            assertEquals(1, pluginACalls.get(), "retired ownerA must not receive further events");
            assertEquals(List.of(1.5f, 2.25f), pluginBScales);

            subA.close();
            subB.close();
        } finally {
            if (brokerReg != null) {
                brokerReg.close();
            }
            scheduler.shutdown();
        }
    }

    public static final class FakeOwMainFrame {
        @SuppressWarnings("unused")
        private final Object previewWidget;

        FakeOwMainFrame(final Object previewWidget) {
            this.previewWidget = previewWidget;
        }
    }

    public static final class FakeViewportRect {
        public Point2D.Double getCenter() {
            return new Point2D.Double(640.0, 360.0);
        }
    }

    public static final class FakeCameraManager {
        float scale = 1.0f;
        boolean centered;

        public FakeViewportRect getViewportRectOnComponent() {
            return new FakeViewportRect();
        }

        public void setCameraScale(final float scale, final Point2D center) {
            this.scale = scale;
        }

        public void setCameraPositionCanvasCenter() {
            this.centered = true;
        }
    }

    public static final class FakeV1PreviewWidget {
        final FakeCameraManager cameraManager = new FakeCameraManager();
        boolean translucentMode;
        int fps = 60;

        public FakeCameraManager getCameraManager() {
            return cameraManager;
        }

        public boolean getTranslucentMode() {
            return translucentMode;
        }

        public void setTranslucent(final boolean value) {
            this.translucentMode = value;
        }

        public void updateFps(final int fps) {
            this.fps = fps;
        }

        public void clearMouseMotion() {}
    }

    public static final class FakeV2PreviewWidget {
        float cameraScale = 1.0f;
        int showFullModelCalls;
        int centerCameraCalls;
        int clearMouseMotionCalls;
        boolean translucent;
        int fps = 60;
        int setOnCameraScaleChangedCalls;
        Object cameraScaleCallback;

        public float getCameraScale() {
            return cameraScale;
        }

        public void setCameraScale(final float scale) {
            this.cameraScale = scale;
        }

        @SuppressWarnings("unchecked")
        public void setOnCameraScaleChanged(final kotlin.jvm.functions.Function1<Float, kotlin.Unit> callback) {
            setOnCameraScaleChangedCalls++;
            this.cameraScaleCallback =
                    OwPreviewCameraScaleCallbackBridge.interceptSetOnCameraScaleChanged(this, callback);
        }

        @SuppressWarnings("unchecked")
        void fireCameraScaleChanged(final float scale) {
            this.cameraScale = scale;
            if (cameraScaleCallback instanceof kotlin.jvm.functions.Function1<?, ?> fn) {
                ((kotlin.jvm.functions.Function1<Float, Object>) fn).invoke(scale);
            }
        }

        public void showFullModel() {
            showFullModelCalls++;
        }

        public void centerCamera() {
            centerCameraCalls++;
        }

        public void clearMouseMotion() {
            clearMouseMotionCalls++;
        }

        public void setTranslucent(final boolean value) {
            this.translucent = value;
        }

        public void setFps(final int fps) {
            this.fps = fps;
        }
    }
}
