package dev.turboism.adapter.cubism.modeling;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import java.util.Objects;

/**
 * Session-scoped coordinator owning the verified {@link EditorModelingSoloAccess} instance and
 * bridging native modeling-view solo exit hooks to the runtime {@link RuntimeEventBroker}.
 */
public final class ModelingSoloCoordinator
        implements ModelingSoloService, NativeModelingSoloBridge.Handler, AutoCloseable {

    private final Object lock = new Object();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private volatile EditorModelingSoloAccess activeAccess;
    private volatile boolean closed;

    /**
     * Attaches the session event broker used for asynchronous {@link ModelingSoloStateChangedEvent}
     * delivery.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
    }

    /** Detaches the session event broker back to a safe fallback. */
    public void detachEventBroker() {
        this.eventBroker = RuntimeEventBroker.synchronousOnly();
    }

    /**
     * Binds a verified {@code modeling-solo} slice resolver to this coordinator.
     *
     * @param soloResolver verified modeling-solo resolver
     */
    public void connect(final VerifiedMemberResolver soloResolver) {
        Objects.requireNonNull(soloResolver, "soloResolver");
        final EditorModelingSoloAccess previous;
        synchronized (lock) {
            if (closed) {
                throw new IllegalStateException("ModelingSoloCoordinator is closed.");
            }
            previous = this.activeAccess;
            this.activeAccess = new EditorModelingSoloAccess(soloResolver, this::publishAsync);
        }
        if (previous != null) {
            previous.close();
        }
    }

    /** Disconnects and closes any currently bound {@link EditorModelingSoloAccess}. */
    public void disconnect() {
        final EditorModelingSoloAccess previous;
        synchronized (lock) {
            previous = this.activeAccess;
            this.activeAccess = null;
        }
        if (previous != null) {
            previous.close();
        }
    }

    @Override
    public boolean isAvailable() {
        final EditorModelingSoloAccess access = this.activeAccess;
        return !closed && access != null && access.isAvailable();
    }

    @Override
    public ModelingSoloState state() {
        return requireActive().state();
    }

    @Override
    public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        return requireActive().update(request);
    }

    @Override
    public void onSoloStateUpdated(final Object modelingView) {
        final EditorModelingSoloAccess access = this.activeAccess;
        if (!closed && access != null && modelingView != null) {
            access.onSoloStateUpdated(modelingView);
        }
    }

    @Override
    public void close() {
        closed = true;
        disconnect();
        detachEventBroker();
    }

    private EditorModelingSoloAccess requireActive() {
        if (closed) {
            throw new IllegalStateException("ModelingSoloCoordinator is closed.");
        }
        final EditorModelingSoloAccess access = this.activeAccess;
        if (access == null) {
            throw new UnsupportedOperationException("Modeling solo mode is unavailable in the current host session.");
        }
        return access;
    }

    private void publishAsync(final ModelingSoloStateChangedEvent event) {
        final RuntimeEventBroker broker = this.eventBroker;
        if (broker != null && event != null) {
            broker.publishRuntime(event);
        }
    }
}
