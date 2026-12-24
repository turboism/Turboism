package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.ui.panel.RuntimeHostViewPanelRegistry;
import java.awt.Component;
import java.awt.Container;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.JTabbedPane;
import javax.swing.event.ChangeListener;

/** Binds the editor-session read service to the active host view and generation. */
public final class RuntimeTextureAtlasEditorUi implements AutoCloseable {

    private static final String ANCHOR = HostViewAnchors.TEXTURE_ATLAS_EDITOR;

    private final RuntimeHostViewPanelRegistry panels;
    private final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
    private final CopyOnWriteArrayList<Consumer<Object>> bindListeners = new CopyOnWriteArrayList<>();
    private final Registration panelBindRegistration;
    private final ChangeListener tabChangeListener =
            event -> lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED);
    private JTabbedPane observedTabbedPane;
    private long boundGeneration;
    private VerifiedMemberResolver boundResolver;
    private boolean closed;

    /** Creates an adapter over a private registry, for callers that own no host session. */
    public RuntimeTextureAtlasEditorUi() {
        this(new RuntimeHostViewPanelRegistry());
    }

    /**
     * Creates the adapter that contributes into {@code panels}' texture-atlas anchor.
     *
     * @param panels the host-session-owned panel registry, never {@code null}
     */
    public RuntimeTextureAtlasEditorUi(final RuntimeHostViewPanelRegistry panels) {
        this.panels = Objects.requireNonNull(panels, "panels");
        this.panelBindRegistration = this.panels.registerBindListener(ANCHOR, this::onHostViewPanelBound);
    }

    /**
     * Attaches the session broker used to publish texture-atlas view-bind lifecycle events.
     *
     * @param broker the runtime event broker, or {@code null} to detach
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    /** Loader-neutral ingress receiving the constructed host editor view. */
    public Consumer<Object> ingress() {
        return this::bindView;
    }

    /** Binds the verified resolver for the given host generation before its view is captured. */
    public synchronized void bind(final long generation, final VerifiedMemberResolver resolver) {
        if (closed) return;
        if (generation < 1) throw new IllegalArgumentException("generation must be positive");
        boundGeneration = generation;
        boundResolver = Objects.requireNonNull(resolver, "resolver");
    }

    /**
     * Registers a callback invoked whenever a host editor view is bound into this capability.
     *
     * @param listener consumer invoked with each newly bound host view
     * @return registration handle that unregisters the listener when closed
     */
    public Registration registerBindListener(final Consumer<Object> listener) {
        Objects.requireNonNull(listener, "listener");
        bindListeners.add(listener);
        return () -> bindListeners.remove(listener);
    }

    int bindListenerCountForTest() {
        return bindListeners.size();
    }

    private void bindView(final Object view) {
        final boolean bound;
        synchronized (this) {
            bound = !closed && boundResolver != null;
        }
        if (!bound || view == null) return;
        panels.bind(ANCHOR, view);
        for (final Consumer<Object> listener : bindListeners) {
            try {
                listener.accept(view);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    private void onHostViewPanelBound(final Object view) {
        if (view == null) {
            return;
        }
        synchronized (this) {
            if (closed) {
                return;
            }
            rebindTabbedPaneLocked(view);
        }
        lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty());
    }

    private void rebindTabbedPaneLocked(final Object view) {
        final JTabbedPane next = view instanceof Container container ? findTabbedPane(container) : null;
        if (observedTabbedPane == next) {
            return;
        }
        detachTabbedPaneLocked();
        if (next != null) {
            next.addChangeListener(tabChangeListener);
            observedTabbedPane = next;
        }
    }

    private void detachTabbedPaneLocked() {
        if (observedTabbedPane != null) {
            observedTabbedPane.removeChangeListener(tabChangeListener);
            observedTabbedPane = null;
        }
    }

    private static JTabbedPane findTabbedPane(final Container root) {
        if (root instanceof JTabbedPane tabs) {
            return tabs;
        }
        for (final Component child : root.getComponents()) {
            if (child instanceof JTabbedPane tabs) {
                return tabs;
            }
            if (child instanceof Container nested) {
                final JTabbedPane found = findTabbedPane(nested);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Atomically captured resolver/view pair for the active host generation. */
    public synchronized RuntimeTextureAtlasEditorSession.GenerationBinding binding() {
        if (closed || boundResolver == null) return null;
        final Object view = panels.view(ANCHOR);
        return view == null
                ? null
                : new RuntimeTextureAtlasEditorSession.GenerationBinding(boundGeneration, boundResolver, view);
    }

    /** Current host editor view, for callers that only need the native component. */
    public Object view() {
        return closed ? null : panels.view(ANCHOR);
    }

    /**
     * Detaches from the current host generation while keeping this capability open.
     * Unlike {@link #close()}, it accepts the next exact-host ingress.
     */
    public synchronized void deactivate() {
        if (closed) return;
        boundGeneration = 0;
        boundResolver = null;
        detachTabbedPaneLocked();
        panels.deactivate(ANCHOR);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        boundGeneration = 0;
        boundResolver = null;
        detachTabbedPaneLocked();
        panelBindRegistration.close();
        bindListeners.clear();
        panels.deactivate(ANCHOR);
    }
}
