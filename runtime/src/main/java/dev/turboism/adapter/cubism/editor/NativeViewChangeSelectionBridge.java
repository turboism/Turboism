package dev.turboism.adapter.cubism.editor;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;

/**
 * Session-owned bridge subscribing to Cubism's native {@code currentViewContextChangedListeners}
 * list ({@code cubism.editor-model.app-controller.view-change-listeners}) so active-view and
 * document-tab switches trigger push-based selection observation without any timer or polling loop.
 *
 * <p>All native list operations run on the Swing EDT. If the host build does not expose
 * {@code view-change-listeners} or {@code CEAppCtrl} is not yet initialized at initial connect
 * time, the bridge degrades safely without throwing; {@link #retryConnect()} re-attempts binding
 * on document open/create lifecycle events.</p>
 */
public final class NativeViewChangeSelectionBridge implements AutoCloseable {

    static final String APP_ALIAS = "cubism.editor-model.app-controller.instance";
    static final String VIEW_LISTENERS_ALIAS = "cubism.editor-model.app-controller.view-change-listeners";

    private static final String CONNECT_EDT_LABEL = "selection view-change connect";
    private static final String DISCONNECT_EDT_LABEL = "selection view-change disconnect";

    private final Runnable onViewChanged;
    private VerifiedMemberResolver pendingResolver;
    private long generation;
    private List<Object> viewListeners;
    private Object viewCallback;
    private boolean closed;
    private volatile boolean everConnected;

    /**
     * Creates a view-change selection bridge that signals {@code onViewChanged} when Cubism
     * switches active view contexts.
     *
     * @param onViewChanged fail-open callback invoked when the active view context changes
     */
    public NativeViewChangeSelectionBridge(final Runnable onViewChanged) {
        this.onViewChanged = Objects.requireNonNull(onViewChanged, "onViewChanged");
    }

    /**
     * Binds to the host's native view-change listener list for {@code hostGeneration}.
     *
     * @param resolver verified host member resolver for the active Cubism build
     * @param hostGeneration monotonic host-connection generation guarding stale callbacks
     */
    public void connect(final VerifiedMemberResolver resolver, final long hostGeneration) {
        Objects.requireNonNull(resolver, "resolver");
        everConnected = true;
        EdtDispatch.post(CONNECT_EDT_LABEL, () -> {
            disconnectOnEdt();
            if (closed) {
                return;
            }
            generation = hostGeneration;
            pendingResolver = resolver;
            tryAttachOnEdt(resolver);
        });
    }

    /**
     * Event-driven recovery when {@code CEAppCtrl} was not yet initialized at initial connect time.
     * Invoked on document open/create completion; performs no work if already attached or closed.
     */
    public void retryConnect() {
        if (!everConnected) {
            return;
        }
        EdtDispatch.post(CONNECT_EDT_LABEL, () -> {
            if (closed || viewListeners != null || pendingResolver == null) {
                return;
            }
            tryAttachOnEdt(pendingResolver);
        });
    }

    /** Detaches the native listener while keeping the bridge reusable for the next connection. */
    public void disconnect() {
        if (!everConnected) {
            return;
        }
        EdtDispatch.post(DISCONNECT_EDT_LABEL, () -> {
            pendingResolver = null;
            disconnectOnEdt();
        });
    }

    @Override
    public void close() {
        if (!everConnected) {
            closed = true;
            return;
        }
        EdtDispatch.post(DISCONNECT_EDT_LABEL, () -> {
            closed = true;
            pendingResolver = null;
            disconnectOnEdt();
        });
    }

    private void tryAttachOnEdt(final VerifiedMemberResolver resolver) {
        try {
            final Object app = resolver.invokeStatic(APP_ALIAS);
            if (app == null) {
                return;
            }
            final Object callbacks = resolver.invoke(VIEW_LISTENERS_ALIAS, app);
            if (!(callbacks instanceof List<?> list)) {
                return;
            }
            @SuppressWarnings("unchecked")
            final List<Object> typed = (List<Object>) list;
            final long boundGeneration = generation;
            final Object proxy = resolver.createBiFunctionalListElementProxy(VIEW_LISTENERS_ALIAS, (previous, next) -> {
                if (!closed && generation == boundGeneration) {
                    try {
                        onViewChanged.run();
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                    }
                }
                return null;
            });
            typed.add(proxy);
            viewListeners = typed;
            viewCallback = proxy;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Fail-open: host may be mid-startup or unsupported for view-change listeners.
        }
    }

    private void disconnectOnEdt() {
        final List<Object> listeners = viewListeners;
        final Object callback = viewCallback;
        viewListeners = null;
        viewCallback = null;
        if (listeners != null && callback != null) {
            try {
                listeners.remove(callback);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }
}
