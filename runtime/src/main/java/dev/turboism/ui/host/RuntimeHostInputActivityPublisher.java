package dev.turboism.ui.host;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.ui.surface.HostInputActivityEvent;
import java.awt.AWTEvent;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Single session-scoped runtime event source for {@link HostInputActivityEvent}.
 *
 * <p>Mounts at most one global {@link AWTEventListener} only while at least one plugin subscribes
 * to {@link HostInputActivityEvent} on the attached {@link RuntimeEventBroker}. Input state is
 * tracked locally on the EDT without acquiring any plugin lock, and state transitions
 * ({@code idle -> active} and {@code active -> idle}) are published asynchronously through
 * {@link RuntimeEventBroker#publishRuntime}.</p>
 */
public final class RuntimeHostInputActivityPublisher implements AutoCloseable {

    static final long INPUT_EVENT_MASK =
            AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK;

    private static final int ACTIVE_MOUSE_BUTTON_MASK =
            InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;

    private final SharedHostReadinessObserver.AwtListenerRegistrar registrar;
    private final AWTEventListener awtListener = this::onAwtEvent;
    private final java.util.function.Consumer<Class<?>> demandListener = this::onSubscriptionDemand;
    private final Set<Integer> pressedKeys = new HashSet<>();
    private final Object stateLock = new Object();
    private RuntimeEventBroker eventBroker;
    private boolean mounted;
    private boolean closed;
    private int activeMouseButtons;
    private boolean lastPublishedActive;

    /** Creates a session-scoped host input activity publisher backed by {@link Toolkit}. */
    public RuntimeHostInputActivityPublisher() {
        this(new SharedHostReadinessObserver.AwtListenerRegistrar() {
            @Override
            public boolean add(final AWTEventListener listener, final long eventMask) {
                if (GraphicsEnvironment.isHeadless()) {
                    return false;
                }
                Toolkit.getDefaultToolkit().addAWTEventListener(listener, eventMask);
                return true;
            }

            @Override
            public void remove(final AWTEventListener listener) {
                if (!GraphicsEnvironment.isHeadless()) {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
                }
            }
        });
    }

    RuntimeHostInputActivityPublisher(final SharedHostReadinessObserver.AwtListenerRegistrar registrar) {
        this.registrar = Objects.requireNonNull(registrar, "registrar");
    }

    /**
     * Attaches the session {@link RuntimeEventBroker} and reconciles demand-driven AWT listener
     * registration.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final RuntimeEventBroker previous;
        synchronized (stateLock) {
            if (closed || eventBroker == target) {
                return;
            }
            previous = eventBroker;
            eventBroker = target;
            resetInputStateLocked();
        }
        if (previous != null) {
            previous.removeSubscriptionDemandListener(demandListener);
        }
        target.addSubscriptionDemandListener(demandListener);
        reconcileDemand();
    }

    /** Detaches from the current event broker and unmounts any global AWT listener. */
    public void detachEventBroker() {
        final RuntimeEventBroker previous;
        synchronized (stateLock) {
            previous = eventBroker;
            eventBroker = null;
            unmountLocked();
        }
        if (previous != null) {
            previous.removeSubscriptionDemandListener(demandListener);
        }
    }

    @Override
    public void close() {
        final RuntimeEventBroker previous;
        synchronized (stateLock) {
            if (closed) {
                return;
            }
            closed = true;
            previous = eventBroker;
            eventBroker = null;
            unmountLocked();
        }
        if (previous != null) {
            previous.removeSubscriptionDemandListener(demandListener);
        }
    }

    private void onSubscriptionDemand(final Class<?> eventType) {
        if (eventType == HostInputActivityEvent.class
                || eventType.isAssignableFrom(HostInputActivityEvent.class)) {
            reconcileDemand();
        }
    }

    boolean isMounted() {
        synchronized (stateLock) {
            return mounted;
        }
    }

    private void reconcileDemand() {
        synchronized (stateLock) {
            if (closed || eventBroker == null) {
                unmountLocked();
                return;
            }
            final boolean hasObservers = eventBroker.hasObserversFor(HostInputActivityEvent.class);
            if (hasObservers && !mounted) {
                resetInputStateLocked();
                mounted = registrar.add(awtListener, INPUT_EVENT_MASK);
            } else if (!hasObservers && mounted) {
                unmountLocked();
            }
        }
    }

    private void unmountLocked() {
        resetInputStateLocked();
        if (!mounted) {
            return;
        }
        mounted = false;
        registrar.remove(awtListener);
    }

    private void resetInputStateLocked() {
        activeMouseButtons = 0;
        pressedKeys.clear();
        lastPublishedActive = false;
    }

    private void onAwtEvent(final AWTEvent event) {
        final RuntimeEventBroker broker;
        final Boolean nextState;
        synchronized (stateLock) {
            if (!mounted || closed || eventBroker == null) {
                return;
            }
            if (event instanceof WindowEvent windowEvent) {
                if (windowEvent.getID() != WindowEvent.WINDOW_LOST_FOCUS) {
                    return;
                }
                activeMouseButtons = 0;
                pressedKeys.clear();
            } else if (event instanceof MouseEvent mouseEvent) {
                final int id = mouseEvent.getID();
                if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_RELEASED) {
                    return;
                }
                activeMouseButtons = mouseEvent.getModifiersEx() & ACTIVE_MOUSE_BUTTON_MASK;
            } else if (event instanceof KeyEvent keyEvent) {
                final int id = keyEvent.getID();
                if (id == KeyEvent.KEY_PRESSED) {
                    pressedKeys.add(keyEvent.getKeyCode());
                } else if (id == KeyEvent.KEY_RELEASED) {
                    pressedKeys.remove(keyEvent.getKeyCode());
                } else {
                    return;
                }
            } else {
                return;
            }
            final boolean currentlyActive = activeMouseButtons != 0 || !pressedKeys.isEmpty();
            if (currentlyActive == lastPublishedActive) {
                return;
            }
            lastPublishedActive = currentlyActive;
            broker = eventBroker;
            nextState = currentlyActive;
        }
        if (!broker.isSynchronousOnly() && broker.hasObserversFor(HostInputActivityEvent.class)) {
            broker.publishRuntime(new HostInputActivityEvent(nextState));
        }
    }
}
