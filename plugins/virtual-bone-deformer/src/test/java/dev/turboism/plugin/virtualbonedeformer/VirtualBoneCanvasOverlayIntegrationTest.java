package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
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
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class VirtualBoneCanvasOverlayIntegrationTest {

    @Test
    void publishesCanvasOverlaySceneRoutesPointerDragAndRestoresOnCancel() {
        final LiveOverlayHost host = new LiveOverlayHost(true);
        final PluginContext context = createContext("model-overlay-1", host.service);

        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(context);
        plugin.enable();

        assertTrue(plugin.isCanvasOverlayReady());
        assertNotNull(host.listener.get());

        final BoneDefinition root = new BoneDefinition(
                "b_root",
                "RootBone",
                Optional.empty(),
                80.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig-1",
                "model-overlay-1",
                "Rig",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        plugin.upsertRig(rig);

        final CanvasOverlayScene published = host.latestScene.get();
        assertNotNull(published);
        assertFalse(published.isEmpty());
        assertFalse(published.lineLayers().isEmpty());
        assertFalse(published.pointLayers().isEmpty());

        // Primary press on joint origin (0, 0) captures drag.
        final CanvasOverlayPointerListener listener = host.listener.get();
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerPress(new CanvasPointerEvent(
                        new Point2(0.0F, 0.0F), CanvasPointerButton.PRIMARY, false, false, false)));
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerMove(new CanvasPointerEvent(
                        new Point2(25.0F, 15.0F), CanvasPointerButton.PRIMARY, false, false, false)));
        assertEquals(
                25.0,
                plugin.rigsForModel("model-overlay-1")
                        .get(0)
                        .bones()
                        .get(0)
                        .poseTransform()
                        .x(),
                1e-3);

        // Cancel restores initial pose losslessly.
        assertTrue(listener.onDragCancel());
        assertEquals(
                0.0,
                plugin.rigsForModel("model-overlay-1")
                        .get(0)
                        .bones()
                        .get(0)
                        .poseTransform()
                        .x(),
                1e-3);

        // Drag and release commits pose.
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerPress(new CanvasPointerEvent(
                        new Point2(0.0F, 0.0F), CanvasPointerButton.PRIMARY, false, false, false)));
        assertEquals(
                CanvasPointerDisposition.CONSUMED,
                listener.onPointerRelease(new CanvasPointerEvent(
                        new Point2(40.0F, -10.0F), CanvasPointerButton.PRIMARY, false, false, false)));
        assertEquals(
                40.0,
                plugin.rigsForModel("model-overlay-1")
                        .get(0)
                        .bones()
                        .get(0)
                        .poseTransform()
                        .x(),
                1e-3);

        plugin.disable();
        assertFalse(plugin.isCanvasOverlayReady());
    }

    @Test
    void failsClosedWhenHostCanvasOverlayBridgeIsUnavailable() {
        final LiveOverlayHost host = new LiveOverlayHost(false);
        final PluginContext context = createContext("model-overlay-2", host.service);

        final VirtualBoneDeformerPlugin plugin = new VirtualBoneDeformerPlugin();
        plugin.init(context);
        plugin.enable();

        assertFalse(plugin.isCanvasOverlayReady());
        assertEquals(1, host.legacyOverlayContributions.size());
        plugin.disable();
    }

    private static final class LiveOverlayHost {
        final AtomicReference<CanvasOverlayScene> latestScene = new AtomicReference<>(CanvasOverlayScene.EMPTY);
        final AtomicReference<CanvasOverlayPointerListener> listener = new AtomicReference<>();
        final List<OverlayContribution> legacyOverlayContributions = new ArrayList<>();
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
                        case "contributeOverlay" -> {
                            legacyOverlayContributions.add((OverlayContribution) args[0]);
                            yield (Registration) () -> {};
                        }
                        case "notifyStatus" -> null;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static PluginContext createContext(final String modelGuid, final UiHostCapabilityService uiHost) {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final FakeDirectUiScheduler scheduler = new FakeDirectUiScheduler();
        final ActionRegistry actions = (ActionRegistry) Proxy.newProxyInstance(
                ActionRegistry.class.getClassLoader(), new Class<?>[] {ActionRegistry.class}, (p, m, a) ->
                        (Registration) () -> {});
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (p, m, a) -> "all".equals(m.getName()) ? List.of() : Optional.empty());
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> switch (m.getName()) {
                    case "id" -> new ModelId(modelGuid);
                    case "deformers" -> deformers;
                    default -> null;
                });
        final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (p, m, a) -> switch (m.getName()) {
                    case "isAvailable" -> true;
                    case "active" -> model;
                    default -> null;
                });
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (p, m, a) -> "model".equals(m.getName()) ? modelAccess : null);
        final var services = PluginServices.builder()
                .install(UiHostCapabilityService.class, uiHost)
                .build();
        final DisposableScope scope = new DisposableScope();

        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (p, m, a) -> switch (m.getName()) {
                    case "logger" -> NoopPluginLogger.INSTANCE;
                    case "localization" -> PluginLocalization.unavailable();
                    case "storage" -> storage;
                    case "uiScheduler" -> scheduler;
                    case "actions" -> actions;
                    case "cubism" -> cubism;
                    case "services" -> services;
                    case "disposableScope" -> scope;
                    default -> null;
                });
    }
}
