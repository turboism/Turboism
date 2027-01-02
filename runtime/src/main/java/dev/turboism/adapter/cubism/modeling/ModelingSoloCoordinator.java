package dev.turboism.adapter.cubism.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.modeling.ModelingSoloService;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Objects;

/**
 * Session-scoped coordinator owning the verified {@link EditorModelingSoloAccess} instance and
 * bridging native modeling-view solo hooks to the runtime {@link RuntimeEventBroker}.
 */
public final class ModelingSoloCoordinator
        implements ModelingSoloService,
                NativeModelingSoloBridge.Handler,
                AutoCloseable,
                DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private static final String LOG_COMPONENT = "modeling-solo";

    private final Object lock = new Object();
    private final ModelingSoloLifecycleEvents lifecycleEvents;
    private final boolean ownsLifecycleEvents;
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private volatile EditorModelingSoloAccess activeAccess;
    private volatile boolean closed;

    /** Creates a standalone {@code ModelingSoloCoordinator} with its own lifecycle publisher. */
    public ModelingSoloCoordinator() {
        this.lifecycleEvents = new ModelingSoloLifecycleEvents();
        this.ownsLifecycleEvents = true;
    }

    /**
     * Creates a {@code ModelingSoloCoordinator} sharing a session-owned
     * {@link ModelingSoloLifecycleEvents} publisher.
     *
     * @param lifecycleEvents session-scoped lifecycle event publisher
     */
    public ModelingSoloCoordinator(final ModelingSoloLifecycleEvents lifecycleEvents) {
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.ownsLifecycleEvents = false;
    }

    /**
     * Attaches the session event broker used for asynchronous {@link ModelingSoloStateChangedEvent}
     * delivery.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        this.eventBroker = Objects.requireNonNull(broker, "broker");
        if (ownsLifecycleEvents) {
            lifecycleEvents.attachEventBroker(broker);
        }
    }

    /** Detaches the session event broker back to a safe fallback. */
    public void detachEventBroker() {
        this.eventBroker = RuntimeEventBroker.synchronousOnly();
        if (ownsLifecycleEvents) {
            lifecycleEvents.detachEventBroker();
        }
    }

    /**
     * Binds a verified {@code modeling-solo} slice resolver to this coordinator and schedules an
     * asynchronous EDT baseline observation for any currently active modeling view.
     *
     * @param soloResolver verified modeling-solo resolver
     */
    public void connect(final VerifiedMemberResolver soloResolver) {
        Objects.requireNonNull(soloResolver, "soloResolver");
        final EditorModelingSoloAccess previous;
        final EditorModelingSoloAccess nextAccess;
        synchronized (lock) {
            if (closed) {
                throw new IllegalStateException("ModelingSoloCoordinator is closed.");
            }
            previous = this.activeAccess;
            nextAccess = new EditorModelingSoloAccess(soloResolver, this::publishAsync, lifecycleEvents);
            this.activeAccess = nextAccess;
        }
        if (previous != null) {
            previous.close();
        }
        scheduleActiveViewBaseline(nextAccess);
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
    public boolean isVetoGuarded() {
        return !closed && DeferredSemanticLifecycleScope.isVetoGuarded(this.activeAccess);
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
    public void onBeforeSoloStateUpdate(final Object modelingView) {
        final EditorModelingSoloAccess access = this.activeAccess;
        if (!closed && access != null && modelingView != null) {
            access.onBeforeSoloStateUpdate(modelingView);
        }
    }

    @Override
    public void onSoloStateUpdated(final Object modelingView) {
        final EditorModelingSoloAccess access = this.activeAccess;
        if (!closed && access != null && modelingView != null) {
            access.onSoloStateUpdated(modelingView);
        }
    }

    /**
     * Observes an initial solo baseline snapshot when a modeling view becomes active, ignoring
     * non-modeling views and fail-opening safely when disconnected or closed.
     *
     * @param candidateView newly activated host view context, or {@code null}
     */
    public void onViewActivated(final Object candidateView) {
        final EditorModelingSoloAccess access = this.activeAccess;
        if (!closed && access != null && candidateView != null) {
            try {
                access.observeBaselineIfModelingView(candidateView);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.debug(
                        LOG_COMPONENT,
                        "Modeling solo view-activation baseline skipped: "
                                + failure.getClass().getSimpleName());
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        disconnect();
        detachEventBroker();
    }

    private void scheduleActiveViewBaseline(final EditorModelingSoloAccess access) {
        EdtDispatch.post("modeling-solo.connect-baseline", () -> {
            if (closed || this.activeAccess != access) {
                return;
            }
            try {
                access.observeActiveBaselineOnEdt();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.debug(
                        LOG_COMPONENT,
                        "Deferred modeling-solo baseline observation skipped: "
                                + failure.getClass().getSimpleName());
            }
        });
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
