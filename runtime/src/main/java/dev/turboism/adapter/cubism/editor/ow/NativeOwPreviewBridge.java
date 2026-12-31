package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.owpreview.OwPreviewService;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Dual-generation runtime bridge for {@link OwPreviewService} backed by
 * {@link OwViewerSessionKernel} and {@link OwPreviewDiagnosticsHostProfile}.
 *
 * <p>Transparently dispatches between legacy {@code OWPreviewWidget} ({@code GCameraManager},
 * {@code setOpaqueBackgroundColor}, {@code updateFps}) and modern {@code OWPreviewWidget}
 * ({@code setCameraScale}, {@code getCameraScale}, {@code showFullModel}, {@code centerCamera},
 * {@code setBackgroundColorForNormalMode}, {@code setFps}, {@code setOnCameraScaleChanged}) with
 * explicit capability degradation and zero timers or polling loops.</p>
 */
public final class NativeOwPreviewBridge implements OwPreviewService {

    private static final String SERVICE_NAME = "owPreview";
    private static final String OP_CAPABILITIES = "owPreview.capabilities";
    private static final String OP_READ_STATE = "owPreview.readState";
    private static final String OP_GET_CAMERA_SCALE = "owPreview.getCameraScale";
    private static final String OP_SET_CAMERA_SCALE = "owPreview.setCameraScale";
    private static final String OP_SHOW_FULL_MODEL = "owPreview.showFullModel";
    private static final String OP_CENTER_CAMERA = "owPreview.centerCamera";
    private static final String OP_CLEAR_MOUSE_MOTION = "owPreview.clearMouseMotion";
    private static final String OP_READ_BG_COLOR = "owPreview.readBackgroundColor";
    private static final String OP_SET_BG_COLOR = "owPreview.setBackgroundColor";
    private static final String OP_SET_TRANSLUCENT_BG_COLOR = "owPreview.setTranslucentBackgroundColor";
    private static final String OP_SET_TRANSLUCENT = "owPreview.setTranslucent";
    private static final String OP_SET_FPS = "owPreview.setFps";
    private static final String OP_ON_CAMERA_SCALE_CHANGED = "owPreview.onCameraScaleChanged";
    static final String CAMERA_SCALE_OPERATION_ID = "cubism.ow.preview.camera-scale.observe";

    private static final String ERR_NO_PREVIEW_WIDGET =
            "OWPreviewWidget is unavailable in the active OWViewer session.";
    private static final String ERR_CAMERA_SCALE_READ_UNSUPPORTED =
            "OWPreviewWidget#getCameraScale() is not available in this Cubism Editor release.";
    private static final String ERR_SHOW_FULL_MODEL_UNSUPPORTED =
            "OWPreviewWidget#showFullModel() is not available in this Cubism Editor release.";
    private static final String ERR_FPS_UNSUPPORTED =
            "Target FPS control is not available in this Cubism Editor release.";
    private static final String ERR_CAMERA_SCALE_LISTENER_UNSUPPORTED =
            "OWPreviewWidget#setOnCameraScaleChanged is not available in this Cubism Editor release.";

    private static final Object SCALE_LOCK = new Object();
    private static final RuntimeEventBroker FALLBACK_BROKER = RuntimeEventBroker.synchronousOnly();
    private static volatile RuntimeEventBroker attachedBroker = FALLBACK_BROKER;
    private static final WeakHashMap<Object, WidgetScaleState> WIDGET_STATES = new WeakHashMap<>();
    private static final WeakHashMap<Object, Long> WIDGET_GENERATIONS = new WeakHashMap<>();
    private static final AtomicLong NEXT_WIDGET_GENERATION = new AtomicLong();

    private final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier;
    private final OwPreviewDiagnosticsHostProfile profile;
    private final ClassLoader hostLoader;
    private final RuntimeEventBroker explicitBroker;

    NativeOwPreviewBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwPreviewDiagnosticsHostProfile profile,
            final ClassLoader hostLoader) {
        this(sessionSupplier, profile, hostLoader, null);
    }

    NativeOwPreviewBridge(
            final Supplier<NativeOwWindowController.LiveOwSession> sessionSupplier,
            final OwPreviewDiagnosticsHostProfile profile,
            final ClassLoader hostLoader,
            final RuntimeEventBroker explicitBroker) {
        this.sessionSupplier = Objects.requireNonNull(sessionSupplier, "sessionSupplier");
        this.profile = Objects.requireNonNull(profile, "profile");
        this.hostLoader = hostLoader;
        this.explicitBroker = explicitBroker;
    }

    /**
     * Attaches the live {@link RuntimeEventBroker} for camera-scale change fanout.
     *
     * <p>Any active subscriptions registered before attachment are rebound seamlessly onto
     * {@code broker}. Closing the returned {@link Registration} restores the synchronous fallback
     * broker if {@code broker} is still attached.</p>
     *
     * @param broker live runtime event broker
     * @return registration that detaches {@code broker}
     */
    public static Registration attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        synchronized (SCALE_LOCK) {
            attachedBroker = broker;
            rebindSharedSubscriptionsLocked(broker);
        }
        return () -> {
            synchronized (SCALE_LOCK) {
                if (attachedBroker == broker) {
                    attachedBroker = FALLBACK_BROKER;
                    rebindSharedSubscriptionsLocked(FALLBACK_BROKER);
                }
            }
        };
    }

    private static void rebindSharedSubscriptionsLocked(final RuntimeEventBroker broker) {
        for (final WidgetScaleState state : WIDGET_STATES.values()) {
            if (!state.usesExplicitBroker) {
                state.rebindBrokerLocked(broker);
            }
        }
    }

    static void resetForTests() {
        synchronized (SCALE_LOCK) {
            for (final WidgetScaleState state : WIDGET_STATES.values()) {
                for (final ScaleSubscriptionHandle handle : List.copyOf(state.subscriptions)) {
                    handle.closeBrokerRegistration();
                }
                state.subscriptions.clear();
            }
            WIDGET_STATES.clear();
            WIDGET_GENERATIONS.clear();
            attachedBroker = FALLBACK_BROKER;
        }
        OwPreviewCameraScaleCallbackBridge.clearForTests();
    }

    /**
     * Creates a live runtime bridge for a reviewed Cubism version and host class loader.
     *
     * @param cubismVersion reviewed Cubism version string
     * @param hostLoader Cubism host class loader
     * @return optional bridge when both session and preview/diagnostics profiles are reviewed
     */
    public static Optional<OwPreviewService> createForHost(final String cubismVersion, final ClassLoader hostLoader) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<OwExpressionPoseHostProfile> windowProfile =
                OwExpressionPoseHostProfile.forVersion(cubismVersion);
        final Optional<OwPreviewDiagnosticsHostProfile> previewProfile =
                OwPreviewDiagnosticsHostProfile.forVersion(cubismVersion);
        if (windowProfile.isEmpty() || previewProfile.isEmpty()) {
            return Optional.empty();
        }
        final OwExpressionPoseHostProfile ow = windowProfile.get();
        return Optional.of(new NativeOwPreviewBridge(
                () -> NativeOwWindowController.findLiveSession(ow, hostLoader), previewProfile.get(), hostLoader));
    }

    /**
     * Creates a live delegating {@link OwPreviewService} bound to {@link OwViewerSessionKernel}.
     *
     * @return live delegating preview service
     */
    public static OwPreviewService createLiveService() {
        return new LiveDelegatingPreviewService();
    }

    private static final class LiveDelegatingPreviewService implements OwPreviewService {

        private OwPreviewService resolve() {
            return createForHost(OwViewerSessionKernel.activeHostVersion(), OwViewerSessionKernel.hostClassLoader())
                    .orElseGet(OwPreviewService::unavailable);
        }

        @Override
        public PreviewCapabilities capabilities() {
            return resolve().capabilities();
        }

        @Override
        public PreviewStateSnapshot readState() {
            return resolve().readState();
        }

        @Override
        public CameraScaleReadResult getCameraScale() {
            return resolve().getCameraScale();
        }

        @Override
        public PreviewActionResult setCameraScale(final float scale) {
            return resolve().setCameraScale(scale);
        }

        @Override
        public PreviewActionResult showFullModel() {
            return resolve().showFullModel();
        }

        @Override
        public PreviewActionResult centerCamera() {
            return resolve().centerCamera();
        }

        @Override
        public PreviewActionResult clearMouseMotion() {
            return resolve().clearMouseMotion();
        }

        @Override
        public BackgroundColorSnapshot readBackgroundColor() {
            return resolve().readBackgroundColor();
        }

        @Override
        public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
            return resolve().setBackgroundColor(color);
        }

        @Override
        public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
            return resolve().setTranslucentBackgroundColor(color);
        }

        @Override
        public PreviewActionResult setTranslucent(final boolean translucent) {
            return resolve().setTranslucent(translucent);
        }

        @Override
        public PreviewActionResult setFps(final int fps) {
            return resolve().setFps(fps);
        }

        @Override
        public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
            return resolve().onCameraScaleChanged(listener);
        }
    }

    @Override
    public PreviewCapabilities capabilities() {
        return OwViewerSessionKernel.onHostThread(OP_CAPABILITIES, () -> {
            requirePreviewWidget();
            return buildCapabilities();
        });
    }

    @Override
    public PreviewStateSnapshot readState() {
        return OwViewerSessionKernel.onHostThread(OP_READ_STATE, () -> {
            final Object widget = requirePreviewWidget();
            final PreviewCapabilities caps = buildCapabilities();
            Float scale = null;
            if (profile.cameraScaleReadSupported() && profile.previewGetCameraScaleMethod() != null) {
                final Object rawScale =
                        OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewGetCameraScaleMethod());
                if (rawScale instanceof Number number) {
                    scale = number.floatValue();
                }
            }
            final BackgroundColorSnapshot bg = readBackgroundColorFromWidget(widget);
            final Boolean translucent = readTranslucentModeOrNull(widget);
            return new PreviewStateSnapshot(scale, bg.currentColor(), translucent, caps);
        });
    }

    @Override
    public CameraScaleReadResult getCameraScale() {
        return OwViewerSessionKernel.onHostThread(OP_GET_CAMERA_SCALE, () -> {
            final Object widget = requirePreviewWidget();
            if (!profile.cameraScaleReadSupported() || profile.previewGetCameraScaleMethod() == null) {
                return new CameraScaleReadResult(false, null, ERR_CAMERA_SCALE_READ_UNSUPPORTED);
            }
            final Object raw = OwViewerSessionKernel.invokeRequired(
                    widget, profile.previewGetCameraScaleMethod(), new Class<?>[0], new Object[0]);
            if (raw instanceof Number number) {
                return new CameraScaleReadResult(true, number.floatValue(), "");
            }
            throw new IllegalStateException("OWPreviewWidget#getCameraScale() returned non-numeric value: " + raw);
        });
    }

    @Override
    public PreviewActionResult setCameraScale(final float scale) {
        if (!Float.isFinite(scale) || scale <= 0.0f) {
            throw new IllegalArgumentException("scale must be a positive finite number, got: " + scale);
        }
        return OwViewerSessionKernel.onHostThread(OP_SET_CAMERA_SCALE, () -> {
            final Object widget = requirePreviewWidget();
            if (profile.isModernPreview() && profile.previewSetCameraScaleMethod() != null) {
                OwViewerSessionKernel.invokeRequired(
                        widget, profile.previewSetCameraScaleMethod(), new Class<?>[] {float.class}, new Object[] {
                            Float.valueOf(scale)
                        });
                return PreviewActionResult.ok();
            }
            final Object cameraManager = requireCameraManager(widget);
            final Object viewportRect = OwViewerSessionKernel.invokeZeroArgOrNull(
                    cameraManager, profile.cameraManagerGetViewportRectMethod());
            final Object centerPoint = viewportRect == null
                    ? null
                    : OwViewerSessionKernel.invokeZeroArgOrNull(viewportRect, profile.rectGetCenterMethod());
            OwViewerSessionKernel.invokeTwoArgByName(
                    cameraManager, profile.cameraManagerSetScaleMethod(), Float.valueOf(scale), centerPoint);
            return PreviewActionResult.ok();
        });
    }

    @Override
    public PreviewActionResult showFullModel() {
        return OwViewerSessionKernel.onHostThread(OP_SHOW_FULL_MODEL, () -> {
            final Object widget = requirePreviewWidget();
            if (!profile.showFullModelSupported() || profile.previewShowFullModelMethod() == null) {
                return PreviewActionResult.unsupported(ERR_SHOW_FULL_MODEL_UNSUPPORTED);
            }
            OwViewerSessionKernel.invokeRequired(
                    widget, profile.previewShowFullModelMethod(), new Class<?>[0], new Object[0]);
            return PreviewActionResult.ok();
        });
    }

    @Override
    public PreviewActionResult centerCamera() {
        return OwViewerSessionKernel.onHostThread(OP_CENTER_CAMERA, () -> {
            final Object widget = requirePreviewWidget();
            if (profile.isModernPreview() && profile.previewCenterCameraMethod() != null) {
                OwViewerSessionKernel.invokeRequired(
                        widget, profile.previewCenterCameraMethod(), new Class<?>[0], new Object[0]);
                return PreviewActionResult.ok();
            }
            final Object cameraManager = requireCameraManager(widget);
            OwViewerSessionKernel.invokeRequired(
                    cameraManager, profile.cameraManagerCenterCanvasMethod(), new Class<?>[0], new Object[0]);
            return PreviewActionResult.ok();
        });
    }

    @Override
    public PreviewActionResult clearMouseMotion() {
        return OwViewerSessionKernel.onHostThread(OP_CLEAR_MOUSE_MOTION, () -> {
            final Object widget = requirePreviewWidget();
            OwViewerSessionKernel.invokeRequired(
                    widget, profile.previewClearMouseMotionMethod(), new Class<?>[0], new Object[0]);
            return PreviewActionResult.ok();
        });
    }

    @Override
    public BackgroundColorSnapshot readBackgroundColor() {
        return OwViewerSessionKernel.onHostThread(OP_READ_BG_COLOR, () -> {
            final Object widget = requirePreviewWidget();
            return readBackgroundColorFromWidget(widget);
        });
    }

    @Override
    public BackgroundColorSnapshot setBackgroundColor(final ColorRgba color) {
        Objects.requireNonNull(color, "color");
        return OwViewerSessionKernel.onHostThread(OP_SET_BG_COLOR, () -> {
            final Object widget = requirePreviewWidget();
            final Object hostColor = createHostColor(widget, color);
            OwViewerSessionKernel.invokeSingleArgByName(widget, profile.previewSetNormalBgColorMethod(), hostColor);
            return readBackgroundColorFromWidget(widget);
        });
    }

    @Override
    public BackgroundColorSnapshot setTranslucentBackgroundColor(final ColorRgba color) {
        Objects.requireNonNull(color, "color");
        return OwViewerSessionKernel.onHostThread(OP_SET_TRANSLUCENT_BG_COLOR, () -> {
            final Object widget = requirePreviewWidget();
            final Object hostColor = createHostColor(widget, color);
            OwViewerSessionKernel.invokeSingleArgByName(
                    widget, profile.previewSetTranslucentBgColorMethod(), hostColor);
            return readBackgroundColorFromWidget(widget);
        });
    }

    @Override
    public PreviewActionResult setTranslucent(final boolean translucent) {
        return OwViewerSessionKernel.onHostThread(OP_SET_TRANSLUCENT, () -> {
            final Object widget = requirePreviewWidget();
            OwViewerSessionKernel.invokeRequired(
                    widget, profile.previewSetTranslucentMethod(), new Class<?>[] {boolean.class}, new Object[] {
                        Boolean.valueOf(translucent)
                    });
            return PreviewActionResult.ok();
        });
    }

    @Override
    public PreviewActionResult setFps(final int fps) {
        if (fps <= 0) {
            throw new IllegalArgumentException("fps must be positive, got: " + fps);
        }
        return OwViewerSessionKernel.onHostThread(OP_SET_FPS, () -> {
            final Object widget = requirePreviewWidget();
            if (!profile.fpsSupported() || profile.previewSetFpsMethod() == null) {
                return PreviewActionResult.unsupported(ERR_FPS_UNSUPPORTED);
            }
            OwViewerSessionKernel.invokeRequired(
                    widget, profile.previewSetFpsMethod(), new Class<?>[] {int.class}, new Object[] {fps});
            return PreviewActionResult.ok();
        });
    }

    @Override
    public CameraScaleSubscription onCameraScaleChanged(final CameraScaleListener listener) {
        return subscribeCameraScale(null, listener);
    }

    /**
     * Subscribes a plugin-owned camera-scale listener bound to {@code owner} with failure
     * attribution under {@link #CAMERA_SCALE_OPERATION_ID}.
     *
     * @param owner calling plugin event owner key, never {@code null}
     * @param listener camera-scale listener, never {@code null}
     * @return active camera-scale subscription handle
     */
    public CameraScaleSubscription onCameraScaleChanged(
            final PluginEventOwnerKey owner, final CameraScaleListener listener) {
        return subscribeCameraScale(Objects.requireNonNull(owner, "owner"), listener);
    }

    private CameraScaleSubscription subscribeCameraScale(
            final PluginEventOwnerKey owner, final CameraScaleListener listener) {
        Objects.requireNonNull(listener, "listener");
        return OwViewerSessionKernel.onHostThread(OP_ON_CAMERA_SCALE_CHANGED, () -> {
            final Object widget = requirePreviewWidget();
            if (!profile.cameraScaleListenerSupported() || profile.previewSetOnCameraScaleChangedMethod() == null) {
                return new InactiveCameraScaleSubscription(ERR_CAMERA_SCALE_LISTENER_UNSUPPORTED);
            }
            final Method setter =
                    findSingleArgMethod(widget.getClass(), profile.previewSetOnCameraScaleChangedMethod());
            if (setter == null) {
                return new InactiveCameraScaleSubscription(ERR_CAMERA_SCALE_LISTENER_UNSUPPORTED);
            }
            final Class<?> callbackInterface = setter.getParameterTypes()[0];
            if (!callbackInterface.isInterface()) {
                throw new IllegalStateException(
                        "Expected interface parameter on " + profile.previewSetOnCameraScaleChangedMethod());
            }
            final Object proxyToInstall;
            final ScaleSubscriptionHandle handle;
            synchronized (SCALE_LOCK) {
                WidgetScaleState state = WIDGET_STATES.get(widget);
                if (state == null) {
                    final Object unitInstance = resolveKotlinUnitOrNull(callbackInterface.getClassLoader());
                    final RuntimeEventBroker initialBroker = explicitBroker != null ? explicitBroker : attachedBroker;
                    final long generation = NEXT_WIDGET_GENERATION.incrementAndGet();
                    state = createWidgetScaleState(
                            widget, generation, callbackInterface, unitInstance, initialBroker, explicitBroker != null);
                    WIDGET_GENERATIONS.put(widget, generation);
                    WIDGET_STATES.put(widget, state);
                    OwPreviewCameraScaleCallbackBridge.registerProxy(widget, state.proxy);
                    proxyToInstall = state.proxy;
                } else {
                    proxyToInstall = null;
                }
                handle = state.addSubscriptionLocked(owner, listener);
            }
            if (proxyToInstall != null) {
                try {
                    OwViewerSessionKernel.invokeSingleArgByName(
                            widget, profile.previewSetOnCameraScaleChangedMethod(), proxyToInstall);
                } catch (final RuntimeException failure) {
                    handle.close();
                    throw failure;
                }
            }
            return handle;
        });
    }

    private WidgetScaleState createWidgetScaleState(
            final Object widget,
            final long generation,
            final Class<?> callbackInterface,
            final Object unitInstance,
            final RuntimeEventBroker initialBroker,
            final boolean usesExplicitBroker) {
        final WeakReference<Object> widgetRef = new WeakReference<>(widget);
        final WidgetScaleState[] stateHolder = new WidgetScaleState[1];
        final Object callbackProxy = Proxy.newProxyInstance(
                callbackInterface.getClassLoader(), new Class<?>[] {callbackInterface}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(proxy, method, args);
                    }
                    final Object currentWidget = widgetRef.get();
                    if (currentWidget == null) {
                        return method.getReturnType() == void.class ? null : unitInstance;
                    }
                    final WidgetScaleState state = stateHolder[0];
                    if (state != null && args != null && args.length == 1 && args[0] instanceof Number number) {
                        final RuntimeEventBroker broker = state.currentBroker();
                        broker.publishRuntime(new OwPreviewCameraScaleEvent(currentWidget, number.floatValue()));
                    }
                    final Object hostDelegate =
                            OwPreviewCameraScaleCallbackBridge.currentHostDelegate(currentWidget, proxy);
                    if (hostDelegate != null && hostDelegate != proxy) {
                        invokeHostDelegateSafely(hostDelegate, method, args);
                    }
                    return method.getReturnType() == void.class ? null : unitInstance;
                });
        final WidgetScaleState state = new WidgetScaleState(
                widgetRef, generation, callbackProxy, initialBroker, usesExplicitBroker, this::unbindWidget);
        stateHolder[0] = state;
        return state;
    }

    private static void invokeHostDelegateSafely(
            final Object hostDelegate, final Method callbackMethod, final Object[] args) {
        try {
            if (callbackMethod.getDeclaringClass().isInstance(hostDelegate)) {
                HostHandleBinder.invokeMethod(callbackMethod, hostDelegate, args);
                return;
            }
            final Method invokeMethod = findSingleArgMethod(hostDelegate.getClass(), callbackMethod.getName());
            if (invokeMethod != null) {
                HostHandleBinder.invokeMethod(invokeMethod, hostDelegate, args);
            }
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private void unbindWidget(final Object widget, final Object proxy, final long expectedGeneration) {
        final Runnable restoreAction = () -> {
            final OwPreviewCameraScaleCallbackBridge.UnregisterResult result;
            synchronized (SCALE_LOCK) {
                if (WIDGET_STATES.containsKey(widget)
                        || !Long.valueOf(expectedGeneration).equals(WIDGET_GENERATIONS.get(widget))) {
                    return;
                }
                result = OwPreviewCameraScaleCallbackBridge.unregisterProxyResult(widget, proxy);
                if (!result.unregistered()) {
                    return;
                }
            }
            final Object capturedHostCallback = result.hostDelegate();
            final boolean removedFromCameraManager = tryRemoveFromCameraManager(widget, proxy);
            if (capturedHostCallback != null) {
                OwPreviewCameraScaleCallbackBridge.runRestoring(widget, () -> {
                    try {
                        OwViewerSessionKernel.invokeSingleArgByName(
                                widget, profile.previewSetOnCameraScaleChangedMethod(), capturedHostCallback);
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                    }
                });
            } else if (!removedFromCameraManager) {
                OwPreviewCameraScaleCallbackBridge.runRestoring(widget, () -> {
                    try {
                        final Method setter =
                                findSingleArgMethod(widget.getClass(), profile.previewSetOnCameraScaleChangedMethod());
                        if (setter != null) {
                            HostHandleBinder.invokeMethod(setter, widget, new Object[] {null});
                        }
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                    }
                });
            }
        };
        try {
            OwViewerSessionKernel.onHostThread(OP_ON_CAMERA_SCALE_CHANGED, () -> {
                restoreAction.run();
                return null;
            });
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private boolean tryRemoveFromCameraManager(final Object widget, final Object proxy) {
        final String removeMethodName = profile.cameraManagerRemoveOnCameraScaleChangedMethod();
        if (removeMethodName == null || removeMethodName.isBlank()) {
            return false;
        }
        try {
            final Object cameraManager = findCameraManagerOrNull(widget);
            if (cameraManager == null) {
                return false;
            }
            final Method removeMethod = findSingleArgMethod(cameraManager.getClass(), removeMethodName);
            if (removeMethod == null) {
                return false;
            }
            HostHandleBinder.invokeMethod(removeMethod, cameraManager, proxy);
            return true;
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    private Object findCameraManagerOrNull(final Object widget) {
        Object cameraManager = null;
        if (profile.previewCameraManagerGetter() != null) {
            cameraManager = OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewCameraManagerGetter());
        }
        if (cameraManager == null && profile.previewCameraManagerField() != null) {
            cameraManager = OwViewerSessionKernel.readFieldOrNull(widget, profile.previewCameraManagerField());
        }
        return cameraManager;
    }

    private Object requirePreviewWidget() {
        final NativeOwWindowController.LiveOwSession session =
                OwViewerSessionKernel.requireLoadedProjectSession(sessionSupplier, SERVICE_NAME);
        if (session.previewWidget() == null) {
            throw new IllegalStateException(ERR_NO_PREVIEW_WIDGET);
        }
        return session.previewWidget();
    }

    private Object requireCameraManager(final Object widget) {
        Object cameraManager = null;
        if (profile.previewCameraManagerGetter() != null) {
            cameraManager = OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewCameraManagerGetter());
        }
        if (cameraManager == null && profile.previewCameraManagerField() != null) {
            cameraManager = OwViewerSessionKernel.readFieldOrNull(widget, profile.previewCameraManagerField());
        }
        if (cameraManager == null) {
            throw new IllegalStateException("GCameraManager is unavailable on OWPreviewWidget.");
        }
        return cameraManager;
    }

    private PreviewCapabilities buildCapabilities() {
        final List<String> missing = new ArrayList<>();
        if (!profile.cameraScaleReadSupported()) {
            missing.add("getCameraScale");
        }
        if (!profile.showFullModelSupported()) {
            missing.add("showFullModel");
        }
        if (!profile.fpsSupported()) {
            missing.add("setFps");
        }
        if (!profile.cameraScaleListenerSupported()) {
            missing.add("setOnCameraScaleChanged");
        }
        final String reason =
                missing.isEmpty() ? "" : "Unavailable in this Cubism Editor release: " + String.join(", ", missing);
        return new PreviewCapabilities(
                profile.cameraScaleWriteSupported(),
                profile.cameraScaleReadSupported(),
                profile.showFullModelSupported(),
                profile.centerCameraSupported(),
                profile.clearMouseMotionSupported(),
                profile.backgroundColorSupported(),
                profile.translucentBackgroundColorSupported(),
                profile.translucentModeSupported(),
                profile.fpsSupported(),
                profile.cameraScaleListenerSupported(),
                reason);
    }

    private BackgroundColorSnapshot readBackgroundColorFromWidget(final Object widget) {
        final ColorRgba current = toColorRgba(
                OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewGetCurrentBgColorMethod()));
        final ColorRgba normal = profile.previewGetNormalBgColorMethod() == null
                ? null
                : toColorRgba(
                        OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewGetNormalBgColorMethod()));
        final ColorRgba translucent = profile.previewGetTranslucentBgColorMethod() == null
                ? null
                : toColorRgba(OwViewerSessionKernel.invokeZeroArgOrNull(
                        widget, profile.previewGetTranslucentBgColorMethod()));
        final ColorRgba effectiveCurrent = current != null ? current : normal;
        return new BackgroundColorSnapshot(true, effectiveCurrent, normal, translucent, "");
    }

    private Boolean readTranslucentModeOrNull(final Object widget) {
        if (profile.previewGetTranslucentMethod() != null) {
            final Object value =
                    OwViewerSessionKernel.invokeZeroArgOrNull(widget, profile.previewGetTranslucentMethod());
            if (value instanceof Boolean flag) {
                return flag;
            }
        }
        if (profile.previewTranslucentField() != null) {
            final Object value = OwViewerSessionKernel.readFieldOrNull(widget, profile.previewTranslucentField());
            if (value instanceof Boolean flag) {
                return flag;
            }
        }
        return null;
    }

    private Object createHostColor(final Object widget, final ColorRgba color) {
        final Class<?> colorType = resolveColorClass(widget);
        try {
            final Constructor<?> ctor =
                    HostHandleBinder.declaredConstructorMember(colorType, int.class, int.class, int.class, int.class);
            return HostHandleBinder.newInstance(ctor, color.red(), color.green(), color.blue(), color.alpha());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(
                    "Unable to construct host color type " + colorType.getName() + "(int,int,int,int).", failure);
        }
    }

    private Class<?> resolveColorClass(final Object widget) {
        final Method setter = findSingleArgMethod(widget.getClass(), profile.previewSetNormalBgColorMethod());
        if (setter != null) {
            return setter.getParameterTypes()[0];
        }
        return OwViewerSessionKernel.loadHostClass(hostLoader, profile.colorClass());
    }

    private ColorRgba toColorRgba(final Object hostColor) {
        if (hostColor == null) {
            return null;
        }
        final Integer r = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(hostColor, profile.colorGetRed255Method()));
        final Integer g = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(hostColor, profile.colorGetGreen255Method()));
        final Integer b = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(hostColor, profile.colorGetBlue255Method()));
        final Integer a = OwViewerSessionKernel.asInteger(
                OwViewerSessionKernel.invokeZeroArgOrNull(hostColor, profile.colorGetAlpha255Method()));
        if (r == null || g == null || b == null) {
            return null;
        }
        return new ColorRgba(clamp255(r), clamp255(g), clamp255(b), clamp255(a == null ? 255 : a));
    }

    private static int clamp255(final int value) {
        return Math.max(0, Math.min(255, value));
    }

    private Object resolveKotlinUnitOrNull(final ClassLoader loader) {
        try {
            final Class<?> unitClass =
                    HostClassCache.load(loader != null ? loader : hostLoader, profile.kotlinUnitClass(), false);
            final Field instanceField = HostHandleBinder.publicField(unitClass, profile.kotlinUnitInstanceField());
            return instanceField.get(null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Method findSingleArgMethod(final Class<?> owner, final String methodName) {
        if (owner == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        for (final Method method : HostHandleBinder.publicMethods(owner)) {
            if (method.getName().equals(methodName) && method.getParameterCount() == 1) {
                return method;
            }
        }
        for (Class<?> cursor = owner; cursor != null; cursor = cursor.getSuperclass()) {
            for (final Method method : HostHandleBinder.declaredMethods(cursor)) {
                if (method.getName().equals(methodName) && method.getParameterCount() == 1) {
                    return method;
                }
            }
        }
        return null;
    }

    private static Object handleObjectMethod(final Object proxy, final Method method, final Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "TurboismCameraScaleCallbackProxy";
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> args != null && args.length == 1 && proxy == args[0];
            default -> null;
        };
    }

    private record InactiveCameraScaleSubscription(String unavailableReason) implements CameraScaleSubscription {

        @Override
        public boolean active() {
            return false;
        }

        @Override
        public void close() {
            // No-op for inactive degraded subscription.
        }
    }

    private record OwPreviewCameraScaleEvent(Object widget, float scale) implements EventBus.TurboismEvent {}

    @FunctionalInterface
    private interface WidgetUnbinder {
        void unbind(Object widget, Object proxy, long expectedGeneration);
    }

    private static final class WidgetScaleState {
        private final WeakReference<Object> widgetRef;
        private final long generation;
        private final Object proxy;
        private final boolean usesExplicitBroker;
        private final WidgetUnbinder unbinder;
        private final List<ScaleSubscriptionHandle> subscriptions = new ArrayList<>();
        private volatile RuntimeEventBroker broker;

        private WidgetScaleState(
                final WeakReference<Object> widgetRef,
                final long generation,
                final Object proxy,
                final RuntimeEventBroker broker,
                final boolean usesExplicitBroker,
                final WidgetUnbinder unbinder) {
            this.widgetRef = widgetRef;
            this.generation = generation;
            this.proxy = proxy;
            this.broker = broker;
            this.usesExplicitBroker = usesExplicitBroker;
            this.unbinder = unbinder;
        }

        RuntimeEventBroker currentBroker() {
            return broker;
        }

        ScaleSubscriptionHandle addSubscriptionLocked(
                final PluginEventOwnerKey owner, final CameraScaleListener listener) {
            final ScaleSubscriptionHandle handle = new ScaleSubscriptionHandle(
                    this, owner, owner != null ? CAMERA_SCALE_OPERATION_ID : null, listener);
            handle.bindToBrokerLocked(broker);
            subscriptions.add(handle);
            return handle;
        }

        void rebindBrokerLocked(final RuntimeEventBroker newBroker) {
            this.broker = newBroker;
            for (final ScaleSubscriptionHandle handle : subscriptions) {
                handle.bindToBrokerLocked(newBroker);
            }
        }

        void removeSubscription(final ScaleSubscriptionHandle handle) {
            final Object widget;
            final boolean shouldUnbind;
            synchronized (SCALE_LOCK) {
                handle.closeBrokerRegistration();
                subscriptions.remove(handle);
                widget = widgetRef.get();
                if (subscriptions.isEmpty() && widget != null && WIDGET_STATES.get(widget) == this) {
                    WIDGET_STATES.remove(widget);
                    shouldUnbind = true;
                } else {
                    shouldUnbind = false;
                }
            }
            if (shouldUnbind) {
                unbinder.unbind(widget, proxy, generation);
            }
        }
    }

    private static final class ScaleSubscriptionHandle implements CameraScaleSubscription {

        private static final String OWNER_ID = "turboism.runtime.ow-preview-camera-scale";
        private final WidgetScaleState state;
        private final PluginEventOwnerKey owner;
        private final String operationId;
        private final CameraScaleListener listener;
        private final AtomicBoolean active = new AtomicBoolean(true);
        private Registration brokerRegistration;

        private ScaleSubscriptionHandle(
                final WidgetScaleState state,
                final PluginEventOwnerKey owner,
                final String operationId,
                final CameraScaleListener listener) {
            this.state = state;
            this.owner = owner;
            this.operationId = operationId;
            this.listener = listener;
        }

        void bindToBrokerLocked(final RuntimeEventBroker broker) {
            closeBrokerRegistration();
            if (!active.get()) {
                return;
            }
            final java.util.function.Consumer<OwPreviewCameraScaleEvent> callback = event -> {
                final Object expectedWidget = state.widgetRef.get();
                if (expectedWidget != null && event.widget() == expectedWidget && active.get()) {
                    listener.onCameraScaleChanged(event.scale());
                }
            };
            if (owner == null) {
                this.brokerRegistration = broker.subscribeInternal(
                        broker.pluginOwner(OWNER_ID), OwPreviewCameraScaleEvent.class, EventPriority.NORMAL, callback);
                return;
            }
            if (broker.isSynchronousOnly()) {
                try {
                    this.brokerRegistration = broker.subscribeInternal(
                            owner, OwPreviewCameraScaleEvent.class, EventPriority.NORMAL, operationId, callback);
                } catch (IllegalStateException unknownOnFallback) {
                    this.brokerRegistration = broker.subscribeInternal(
                            broker.pluginOwner(owner.pluginId()),
                            OwPreviewCameraScaleEvent.class,
                            EventPriority.NORMAL,
                            operationId,
                            callback);
                }
                return;
            }
            this.brokerRegistration = broker.subscribeInternal(
                    owner, OwPreviewCameraScaleEvent.class, EventPriority.NORMAL, operationId, callback);
        }

        void closeBrokerRegistration() {
            final Registration reg = this.brokerRegistration;
            this.brokerRegistration = null;
            if (reg != null) {
                reg.close();
            }
        }

        @Override
        public boolean active() {
            return active.get();
        }

        @Override
        public String unavailableReason() {
            return "";
        }

        @Override
        public void close() {
            if (!active.compareAndSet(true, false)) {
                return;
            }
            state.removeSubscription(this);
        }
    }
}
