package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.appearance.UiColor;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.ui.RuntimeUiHostCapabilityService;
import dev.turboism.ui.UiHostStateSource;
import dev.turboism.ui.overlay.CanvasOverlayEntry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Regression tests verifying that lock-free {@link CanvasOverlaySurface#setScene} and
 * {@link CanvasOverlaySurface#clearScene} are exempt from {@code requiresUiThread} so Python
 * plugins can update overlay geometry inside synchronous Swing EDT
 * {@link CanvasOverlayPointerListener} callbacks while retaining write permission checks and
 * keeping other UI-thread-bound mutating RPCs rejected during active EDT callbacks.
 */
final class PythonSdkGatewayCanvasOverlayEdtCallbackTest {

    private static final String OWNER_ID = "exec:canvas-overlay-edt-callback-test";
    private static final String SURFACE_BINARY = CanvasOverlaySurface.class.getName();
    private static final String UI_HOST_BINARY = UiHostCapabilityService.class.getName();

    private static final String SET_SCENE_KEY =
            SURFACE_BINARY + "#setScene:(Ldev/turboism/sdk/ui/CanvasOverlayScene;)V:M";
    private static final String CLEAR_SCENE_KEY = SURFACE_BINARY + "#clearScene:()V:M";
    private static final String SET_POINTER_LISTENER_KEY = SURFACE_BINARY
            + "#setPointerListener:(Ldev/turboism/sdk/ui/CanvasOverlayPointerListener;)"
            + "Ldev/turboism/sdk/plugin/Registration;:M";
    private static final String NOTIFY_STATUS_KEY = UI_HOST_BINARY
            + "#notifyStatus:(Ldev/turboism/sdk/ui/StatusNotification;)Ldev/turboism/sdk/plugin/Registration;:M";
    private static final String OPEN_CANVAS_OVERLAY_KEY = UI_HOST_BINARY
            + "#openCanvasOverlay:(Ldev/turboism/sdk/ui/OverlayContribution;)"
            + "Ldev/turboism/sdk/ui/CanvasOverlaySurface;:M";

    @Test
    void generatedDispatcherExemptsCanvasOverlaySceneMutationsFromUiThreadOnly() {
        final GeneratedSdkDispatcher dispatcher = GeneratedSdkDispatcher.INSTANCE;

        final int setSceneId = dispatcher.resolveMethodIdByKey(SET_SCENE_KEY);
        final int clearSceneId = dispatcher.resolveMethodIdByKey(CLEAR_SCENE_KEY);
        final int setPointerListenerId = dispatcher.resolveMethodIdByKey(SET_POINTER_LISTENER_KEY);
        final int notifyStatusId = dispatcher.resolveMethodIdByKey(NOTIFY_STATUS_KEY);

        assertTrue(setSceneId >= 0, "Expected CanvasOverlaySurface#setScene methodId");
        assertTrue(clearSceneId >= 0, "Expected CanvasOverlaySurface#clearScene methodId");
        assertTrue(setPointerListenerId >= 0, "Expected CanvasOverlaySurface#setPointerListener methodId");
        assertTrue(notifyStatusId >= 0, "Expected UiHostCapabilityService#notifyStatus methodId");

        for (final int id : new int[] {setSceneId, clearSceneId}) {
            assertFalse(dispatcher.requiresUiThread(id), "Scene update must not require UI thread: " + id);
            assertFalse(dispatcher.forbidsUiThread(id), "Scene update must not forbid UI thread: " + id);
            assertFalse(dispatcher.isReadOnly(id), "Scene update must remain non-read-only: " + id);
        }

        // setPointerListener and other dev.turboism.sdk.ui.* mutating methods remain UI-thread-bound
        assertTrue(dispatcher.requiresUiThread(setPointerListenerId));
        assertFalse(dispatcher.isReadOnly(setPointerListenerId));
        assertTrue(dispatcher.requiresUiThread(notifyStatusId));
        assertFalse(dispatcher.isReadOnly(notifyStatusId));
    }

    @Test
    void pointerCallbacksOnEdtAllowSceneUpdatesAndRejectOtherUiMutations() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);

            final CanvasOverlayEntry entry =
                    new CanvasOverlayEntry(new OverlayContribution("py.overlay", "canvas", 100));
            final AtomicInteger repaintCount = new AtomicInteger();
            final CanvasOverlaySurface surface = new CanvasOverlaySurface() {
                @Override
                public OverlayContribution contribution() {
                    return entry.contribution();
                }

                @Override
                public void setScene(final CanvasOverlayScene scene) {
                    entry.updateScene(scene);
                    repaintCount.incrementAndGet();
                }

                @Override
                public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
                    entry.setPointerListener(listener);
                    return () -> entry.setPointerListener(null);
                }

                @Override
                public boolean isRenderReady() {
                    return true;
                }

                @Override
                public boolean isPointerDispatchReady() {
                    return true;
                }

                @Override
                public void close() {
                    entry.clear();
                }
            };

            final HandleCapabilityScope overlayScope =
                    HandleCapabilityScope.full(PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE);
            final long surfaceHandle = handles.register(OWNER_ID, surface, SURFACE_BINARY, overlayScope);

            final UiHostCapabilityService uiHost = new RuntimeUiHostCapabilityService(
                    (permissionId, action) -> {}, "plugin.py.overlay", UiHostStateSource.DEFAULT, scope);
            final long uiHostHandle = handles.register(OWNER_ID, uiHost, UI_HOST_BINARY);

            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE),
                            perm(PermissionIds.TURBOISM_UI_STATUS_NOTIFY)))
                    .build();

            final int setSceneId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(SET_SCENE_KEY);
            final int clearSceneId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(CLEAR_SCENE_KEY);
            final int setPointerListenerId =
                    GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(SET_POINTER_LISTENER_KEY);
            final int notifyStatusId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(NOTIFY_STATUS_KEY);

            final CanvasOverlayScene pressScene = new CanvasOverlayScene(
                    List.of(),
                    List.of(new CanvasOverlayScene.PointLayer(
                            List.of(new Point2(10.0F, 20.0F)),
                            8,
                            new UiColor(1.0F, 0.2F, 0.2F, 1.0F),
                            new UiColor(1.0F, 1.0F, 1.0F, 1.0F))));
            final CanvasOverlayScene moveScene = new CanvasOverlayScene(
                    List.of(new CanvasOverlayScene.LineLayer(
                            List.of(List.of(new Point2(10.0F, 20.0F), new Point2(35.0F, 45.0F))),
                            new UiColor(0.2F, 0.8F, 1.0F, 1.0F),
                            2.0F)),
                    List.of());

            final AtomicReference<PythonSdkGatewaySession> sessionRef = new AtomicReference<>();
            final AtomicReference<Object> pressSceneWire = new AtomicReference<>();
            final AtomicReference<Object> moveSceneWire = new AtomicReference<>();
            final AtomicReference<Object> statusWire = new AtomicReference<>();

            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public Object sendSyncCallback(
                        final int callbackId,
                        final long rootContextHandleId,
                        final List<Object> wireArgs,
                        final Duration timeout)
                        throws Exception {
                    final PythonSdkGatewaySession activeSession = sessionRef.get();
                    // Simulate Python's background RPC worker thread issuing host RPCs while the
                    // Swing EDT is blocked inside this synchronous pointer callback.
                    CompletableFuture.runAsync(() -> {
                                try {
                                    if (callbackId == 301) {
                                        activeSession.handleInvoke(
                                                setSceneId, surfaceHandle, List.of(pressSceneWire.get()));
                                        // Other UI-thread-bound mutating RPCs must still be rejected
                                        final IllegalStateException listenerErr = assertThrows(
                                                IllegalStateException.class,
                                                () -> activeSession.handleInvoke(
                                                        setPointerListenerId,
                                                        surfaceHandle,
                                                        List.of(Map.of("$cbm", Map.of("onDragCancel", 999)))));
                                        assertTrue(
                                                listenerErr.getMessage().contains("Nested EDT-bound host RPC"),
                                                "Unexpected error: " + listenerErr.getMessage());

                                        final IllegalStateException statusErr = assertThrows(
                                                IllegalStateException.class,
                                                () -> activeSession.handleInvoke(
                                                        notifyStatusId, uiHostHandle, List.of(statusWire.get())));
                                        assertTrue(
                                                statusErr.getMessage().contains("Nested EDT-bound host RPC"),
                                                "Unexpected error: " + statusErr.getMessage());
                                    } else if (callbackId == 302) {
                                        activeSession.handleInvoke(
                                                setSceneId, surfaceHandle, List.of(moveSceneWire.get()));
                                    } else if (callbackId == 303 || callbackId == 304) {
                                        activeSession.handleInvoke(clearSceneId, surfaceHandle, List.of());
                                    }
                                } catch (Exception ex) {
                                    throw new RuntimeException(ex);
                                }
                            })
                            .get(3, TimeUnit.SECONDS);

                    if (callbackId == 304) {
                        return Boolean.TRUE;
                    }
                    return activeSession.toWire(CanvasPointerDisposition.CONSUMED);
                }
            };

            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(PermissionIds.TURBOISM_UI_OVERLAY_CONTRIBUTE, PermissionIds.TURBOISM_UI_STATUS_NOTIFY),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    sender,
                    Duration.ofSeconds(3),
                    Duration.ofSeconds(2));
            sessionRef.set(session);
            pressSceneWire.set(session.toWire(pressScene));
            moveSceneWire.set(session.toWire(moveScene));
            statusWire.set(session.toWire(new StatusNotification("test.status", "INFO", "blocked")));

            final CanvasOverlayPointerListener listenerProxy = session.fromWire(
                    Map.of(
                            "$cbm",
                            Map.of(
                                    "onPointerPress", 301,
                                    "onPointerMove", 302,
                                    "onPointerRelease", 303,
                                    "onDragCancel", 304)),
                    CanvasOverlayPointerListener.class);

            final CanvasPointerEvent pressEvent =
                    new CanvasPointerEvent(new Point2(10.0F, 20.0F), CanvasPointerButton.PRIMARY, false, false, false);
            final CanvasPointerEvent moveEvent =
                    new CanvasPointerEvent(new Point2(35.0F, 45.0F), CanvasPointerButton.PRIMARY, false, false, false);

            // 1. onPointerPress on EDT -> setScene(pressScene) succeeds
            final AtomicReference<CanvasPointerDisposition> pressDisp = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> pressDisp.set(listenerProxy.onPointerPress(pressEvent)));
            assertEquals(CanvasPointerDisposition.CONSUMED, pressDisp.get());
            assertEquals(pressScene, entry.scene());
            assertEquals(1, repaintCount.get());

            // 2. onPointerMove on EDT -> setScene(moveScene) succeeds
            final AtomicReference<CanvasPointerDisposition> moveDisp = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> moveDisp.set(listenerProxy.onPointerMove(moveEvent)));
            assertEquals(CanvasPointerDisposition.CONSUMED, moveDisp.get());
            assertEquals(moveScene, entry.scene());
            assertEquals(2, repaintCount.get());

            // 3. onPointerRelease on EDT -> clearScene() succeeds
            final AtomicReference<CanvasPointerDisposition> releaseDisp = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> releaseDisp.set(listenerProxy.onPointerRelease(moveEvent)));
            assertEquals(CanvasPointerDisposition.CONSUMED, releaseDisp.get());
            assertEquals(CanvasOverlayScene.EMPTY, entry.scene());
            assertEquals(3, repaintCount.get());

            // 4. Re-publish a scene, then onDragCancel on EDT -> clearScene() succeeds
            entry.updateScene(pressScene);
            final AtomicReference<Boolean> cancelResult = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> cancelResult.set(listenerProxy.onDragCancel()));
            assertEquals(Boolean.TRUE, cancelResult.get());
            assertEquals(CanvasOverlayScene.EMPTY, entry.scene());
            assertEquals(4, repaintCount.get());

            // 5. Unauthorized session without TURBOISM_UI_OVERLAY_CONTRIBUTE is blocked from opening a surface
            final int openCanvasOverlayId =
                    GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(OPEN_CANVAS_OVERLAY_KEY);
            assertTrue(openCanvasOverlayId >= 0, "Expected UiHostCapabilityService#openCanvasOverlay methodId");
            assertTrue(GeneratedSdkDispatcher.INSTANCE.requiresUiThread(openCanvasOverlayId));
            assertFalse(GeneratedSdkDispatcher.INSTANCE.isReadOnly(openCanvasOverlayId));

            final PythonSdkGatewaySession unauthorizedSession = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    Set.of(),
                    handles,
                    GeneratedSdkDispatcher.INSTANCE,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final Object contributionWire =
                    unauthorizedSession.toWire(new OverlayContribution("unauth.overlay", "canvas", 100));
            assertThrows(
                    CubismPermissionException.class,
                    () -> unauthorizedSession.handleInvoke(
                            openCanvasOverlayId, uiHostHandle, List.of(contributionWire)));
            assertEquals(4, repaintCount.get(), "Unauthorized calls must never reach the surface");
        } finally {
            scope.close();
        }
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }
}
