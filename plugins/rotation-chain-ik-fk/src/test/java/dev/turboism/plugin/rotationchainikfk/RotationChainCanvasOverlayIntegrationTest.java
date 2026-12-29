package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.PluginTestEnvironment;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.compat.VirtualBoneCompatPolicy;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class RotationChainCanvasOverlayIntegrationTest {

    @Test
    void publishesIkOverlaySceneAndRoutesDragCancelAndPriorityYield() {
        final RigHarness rig = new RigHarness();
        final FakeRotation upper = rig.addRotation("upper_arm", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation lower = rig.addRotation("lower_arm", "upper_arm", 0f, 100f, 0f, 1f, false);
        rig.addRotation("hand", "lower_arm", 0f, 80f, 0f, 1f, false);
        final String virtualBoneId = VirtualBoneCompatPolicy.BONE_DEFORMER_ID_PREFIX + "arm_01";
        rig.addWarp(virtualBoneId, null, false, p -> p);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final LiveOverlayHost host = new LiveOverlayHost(true);
        final PluginContext wrappedContext = wrapContextWithUiHost(env.context, host.service);

        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(wrappedContext);
        plugin.enable();

        assertTrue(plugin.isCanvasOverlayReady());
        assertNotNull(host.listener.get());

        // Select native rotation chain -> publishes lines, reach circles, joints, and IK handle.
        env.selectionQuery.selected = List.of(lower.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        final CanvasOverlayScene scene = host.latestScene.get();
        assertNotNull(scene);
        assertFalse(scene.isEmpty());
        assertFalse(scene.lineLayers().isEmpty());
        assertFalse(scene.circleLayers().isEmpty());
        assertFalse(scene.pointLayers().isEmpty());

        final Point2 handlePos =
                plugin.currentOverlayScene().ikHandle().orElseThrow().canvasPosition();
        final CanvasOverlayPointerListener listener = host.listener.get();

        // Press on IK handle consumes event, move previews, cancel restores with zero Undo commits.
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerPress(
                        new CanvasPointerEvent(handlePos, CanvasPointerButton.PRIMARY, false, false, false)));
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerMove(new CanvasPointerEvent(
                        new Point2(handlePos.x() - 20f, handlePos.y() + 40f),
                        CanvasPointerButton.PRIMARY,
                        false,
                        false,
                        false)));
        assertTrue(listener.onDragCancel());

        // Selecting turboism_bone_deformer_* suppresses scene and returns YIELDED so priority 100 handles it.
        env.selectionQuery.selected = List.of(new DeformerId(virtualBoneId));
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));
        assertTrue(host.latestScene.get().isEmpty());
        assertEquals(
                CanvasPointerDisposition.YIELDED,
                listener.onPointerPress(
                        new CanvasPointerEvent(new Point2(0f, 0f), CanvasPointerButton.PRIMARY, false, false, false)));

        plugin.disable();
        assertFalse(plugin.isCanvasOverlayReady());
    }

    @Test
    void showsFailClosedPanelNoticeWhenCanvasOverlayUnavailable() {
        final RigHarness rig = new RigHarness();
        rig.addRotation("upper_arm", null, 0f, 0f, 0f, 1f, false);
        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final LiveOverlayHost host = new LiveOverlayHost(false);
        final PluginContext wrappedContext = wrapContextWithUiHost(env.context, host.service);

        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(wrappedContext);
        plugin.enable();

        assertFalse(plugin.isCanvasOverlayReady());
        final String rendered = flattenText(plugin.currentPanelView());
        assertTrue(
                rendered.contains("Canvas overlay bridge unavailable"),
                "Expected fail-closed notice in panel, got: " + rendered);
        plugin.disable();
    }

    private static PluginContext wrapContextWithUiHost(
            final PluginContext delegate, final UiHostCapabilityService uiHost) {
        final var wrappedServices = PluginServices.builder()
                .install(UiHostCapabilityService.class, uiHost)
                .build();
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if ("services".equals(method.getName())) {
                        return wrappedServices;
                    }
                    return method.invoke(delegate, args);
                });
    }

    private static final class LiveOverlayHost {
        final AtomicReference<CanvasOverlayScene> latestScene = new AtomicReference<>(CanvasOverlayScene.EMPTY);
        final AtomicReference<CanvasOverlayPointerListener> listener = new AtomicReference<>();
        final UiHostCapabilityService service;

        LiveOverlayHost(final boolean ready) {
            this.service = (UiHostCapabilityService) Proxy.newProxyInstance(
                    UiHostCapabilityService.class.getClassLoader(),
                    new Class<?>[] {UiHostCapabilityService.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isAvailable" -> true;
                        case "canvasOverlayCapabilities" ->
                            ready
                                    ? new CanvasOverlayCapabilityStatus(true, true)
                                    : CanvasOverlayCapabilityStatus.UNAVAILABLE;
                        case "openCanvasOverlay" -> {
                            final OverlayContribution contribution = (OverlayContribution) args[0];
                            yield new CanvasOverlaySurface() {
                                @Override
                                public OverlayContribution contribution() {
                                    return contribution;
                                }

                                @Override
                                public void setScene(final CanvasOverlayScene scene) {
                                    latestScene.set(scene);
                                }

                                @Override
                                public Registration setPointerListener(final CanvasOverlayPointerListener l) {
                                    listener.set(l);
                                    return () -> listener.compareAndSet(l, null);
                                }

                                @Override
                                public boolean isRenderReady() {
                                    return ready;
                                }

                                @Override
                                public boolean isPointerDispatchReady() {
                                    return ready;
                                }

                                @Override
                                public void close() {
                                    listener.set(null);
                                    latestScene.set(CanvasOverlayScene.EMPTY);
                                }
                            };
                        }
                        case "contributeOverlay", "contributeEmbeddedPanel" -> (Registration) () -> {};
                        case "notifyStatus" -> null;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static String flattenText(final PanelView view) {
        if (view instanceof PanelView.Text text) {
            return text.value() + "\n";
        }
        if (view instanceof PanelView.Column col) {
            final StringBuilder sb = new StringBuilder();
            for (final PanelView child : col.children()) {
                sb.append(flattenText(child));
            }
            return sb.toString();
        }
        if (view instanceof PanelView.Row row) {
            final StringBuilder sb = new StringBuilder();
            for (final PanelView child : row.children()) {
                sb.append(flattenText(child));
            }
            return sb.toString();
        }
        if (view instanceof PanelView.Scroll scroll) {
            return flattenText(scroll.child());
        }
        if (view instanceof PanelView.CollapsibleSection section) {
            final StringBuilder sb = new StringBuilder(section.title()).append("\n");
            for (final PanelView child : section.children()) {
                sb.append(flattenText(child));
            }
            return sb.toString();
        }
        return "";
    }
}
