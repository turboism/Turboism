package dev.turboism.ui.panel;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.sdk.ui.HostViewPanel;
import dev.turboism.sdk.ui.HostViewPanelHandle;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.HierarchyEvent;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSplitPane;

/**
 * Runtime {@link HostViewPanel}: attaches plugin-owned {@link PanelView} content to a named host
 * view anchor.
 *
 * <p>One registry instance is owned by the host session and outlives host generations. A host
 * adapter hands the constructed view to {@link #ingress(String)}; the registry renders every
 * attached panel into one container it adds at the host view's south edge, and re-renders that
 * container after a host rebuild. Plugins only ever see {@link HostViewPanelHandle}: the host
 * components, the container and the ordering stay runtime-owned.</p>
 *
 * <p>Threading: panel content is rendered and attached on the host event dispatch thread only.
 * {@link HostViewPanelHandle#setContent} may be called from any thread and is marshalled there. An
 * update that arrives after its handle was closed — a retired plugin generation, or a closed anchor
 * — is dropped silently: a plugin's late write must never surface in the host as an exception.</p>
 */
public final class RuntimeHostViewPanelRegistry implements HostViewPanel, AutoCloseable {

    /** Anchors the runtime has an adapter for; a new host window adds a constant and an ingress. */
    private static final Set<String> SUPPORTED_ANCHORS = Set.of(HostViewAnchors.TEXTURE_ATLAS_EDITOR);

    private static final Comparator<Handle> ORDER =
            Comparator.comparingInt(Handle::order).thenComparingLong(Handle::sequence);

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.host-view-panel-registry";
    private static final BiConsumer<String, Optional<UiActionEvent>> NOOP_ACTION = (actionId, event) -> {};

    private record HostViewBoundEvent(RuntimeHostViewPanelRegistry source, String anchor, Object view)
            implements EventBus.TurboismEvent {}

    private record BindListenerBinding(long id, Consumer<Object> listener, Registration registration) {}

    private final Map<String, AnchorSurface> anchors = new HashMap<>();
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private volatile boolean closed;

    /**
     * Attaches the session event broker used to dispatch host view bind notifications.
     * Existing bind subscriptions across all anchors are migrated cleanly onto {@code broker}.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        final List<AnchorSurface> existingSurfaces;
        final PluginEventOwnerKey owner;
        synchronized (this) {
            if (closed || eventBroker == target) {
                return;
            }
            owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            existingSurfaces = List.copyOf(anchors.values());
        }
        for (AnchorSurface surface : existingSurfaces) {
            surface.migrateEventBroker(target, owner);
        }
    }

    @Override
    public boolean isAvailable() {
        return !closed;
    }

    @Override
    public HostViewPanelHandle attach(final String anchor, final PanelView content, final int order) {
        return attach(anchor, content, order, NOOP_ACTION);
    }

    /**
     * Attaches plugin-owned content to one host view anchor with an action dispatch sink.
     *
     * @param anchor host view anchor identifier
     * @param content toolkit-neutral panel value to render
     * @param order ascending position among panels attached to the same anchor
     * @param actionHandler callback invoked when rendered controls fire an action
     * @return handle that updates content, reports visibility, and detaches the panel
     */
    public HostViewPanelHandle attach(
            final String anchor,
            final PanelView content,
            final int order,
            final BiConsumer<String, Optional<UiActionEvent>> actionHandler) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(actionHandler, "actionHandler");
        return surface(anchor).attach(content, order, actionHandler);
    }

    /**
     * Returns the loader-neutral ingress that receives the host view constructed for {@code anchor}.
     * A runtime adapter wires it where it observes the host window come alive.
     *
     * @param anchor the host view anchor to bind, one of the {@link HostViewAnchors} constants
     * @return the sink receiving the constructed host view, never {@code null}
     * @throws IllegalArgumentException when this registry has no adapter for {@code anchor}
     * @throws IllegalStateException when this registry is already closed
     */
    public Consumer<Object> ingress(final String anchor) {
        surface(anchor);
        return view -> bind(anchor, view);
    }

    /**
     * Binds the current host view for {@code anchor} and renders the attached panels into it.
     * Panels attached earlier move to the new view; the retired view is cleaned up afterwards.
     *
     * @param anchor the host view anchor
     * @param view the constructed host view; {@code null} is ignored
     */
    public void bind(final String anchor, final Object view) {
        surface(anchor).bind(view);
    }

    /**
     * Registers a listener notified whenever a host view is bound or becomes showing for
     * {@code anchor}.
     *
     * @param anchor the host view anchor to observe
     * @param listener callback receiving the bound host view, never {@code null}
     * @return registration handle that unregisters the listener when closed
     */
    public Registration registerBindListener(final String anchor, final Consumer<Object> listener) {
        Objects.requireNonNull(listener, "listener");
        return surface(anchor).registerBindListener(listener);
    }

    /**
     * Detaches the current host view for {@code anchor} while preserving attached panels for the
     * next host generation.
     *
     * @param anchor the host view anchor
     */
    public void deactivate(final String anchor) {
        final AnchorSurface surface = surfaceOrNull(anchor);
        if (surface != null) surface.deactivate();
    }

    /**
     * Detaches every panel from {@code anchor} and refuses further attachment there; other anchors
     * stay live.
     *
     * @param anchor the host view anchor
     */
    public void closeAnchor(final String anchor) {
        final AnchorSurface surface = surfaceOrNull(anchor);
        if (surface != null) surface.close();
    }

    /**
     * @param anchor the host view anchor
     * @return the bound host view, or {@code null} when none is bound
     */
    public Object view(final String anchor) {
        final AnchorSurface surface = surfaceOrNull(anchor);
        return surface == null ? null : surface.view();
    }

    @Override
    public void close() {
        final List<AnchorSurface> surfaces;
        synchronized (this) {
            if (closed) return;
            closed = true;
            surfaces = List.copyOf(anchors.values());
        }
        surfaces.forEach(AnchorSurface::close);
    }

    private AnchorSurface surface(final String anchor) {
        Objects.requireNonNull(anchor, "anchor");
        if (!SUPPORTED_ANCHORS.contains(anchor)) {
            throw new IllegalArgumentException("host view panel anchor is not supported: " + anchor);
        }
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("host view panel registry is closed");
            }
            return anchors.computeIfAbsent(anchor, AnchorSurface::new);
        }
    }

    private AnchorSurface surfaceOrNull(final String anchor) {
        Objects.requireNonNull(anchor, "anchor");
        synchronized (this) {
            return anchors.get(anchor);
        }
    }

    /** Attachment state of one host view anchor; the registry's unit of generation fencing. */
    private final class AnchorSurface {

        private final String anchor;
        private final List<Handle> handles = new ArrayList<>();
        private final List<BindListenerBinding> bindListenerBindings = new ArrayList<>();
        private WeakReference<Object> view = new WeakReference<>(null);
        private long sequence;
        private long nextBindListenerId;
        private boolean closed;

        private AnchorSurface(final String anchor) {
            this.anchor = anchor;
        }

        private HostViewPanelHandle attach(
                final PanelView content,
                final int order,
                final BiConsumer<String, Optional<UiActionEvent>> actionHandler) {
            final Handle handle;
            final Object current;
            synchronized (this) {
                if (closed) {
                    throw new IllegalStateException("host view panel anchor is closed: " + anchor);
                }
                handle = new Handle(this, content, order, ++sequence, actionHandler);
                handles.add(handle);
                handles.sort(ORDER);
                current = view.get();
            }
            if (current != null) {
                onEdt("host view panel attach", () -> sync(current));
            }
            return handle;
        }

        private void bind(final Object next) {
            final Object previous;
            synchronized (this) {
                if (closed || next == null) return;
                previous = view.get();
                view = new WeakReference<>(next);
            }
            if (previous != null && previous != next) {
                onEdtEventually("host view panel detach", () -> detach(previous));
            }
            onEdt("host view panel attach", () -> sync(next));
            notifyBindListeners(next);
        }

        private Registration registerBindListener(final Consumer<Object> listener) {
            final long id;
            final RuntimeEventBroker broker;
            final PluginEventOwnerKey owner;
            synchronized (RuntimeHostViewPanelRegistry.this) {
                broker = eventBroker;
                owner = internalOwner;
            }
            synchronized (this) {
                if (closed) {
                    throw new IllegalStateException("host view panel anchor is closed: " + anchor);
                }
                id = ++nextBindListenerId;
                bindListenerBindings.add(bindListener(broker, owner, id, listener));
            }
            return () -> removeBindListener(id);
        }

        private void migrateEventBroker(final RuntimeEventBroker broker, final PluginEventOwnerKey owner) {
            final List<Registration> previousRegistrations = new ArrayList<>();
            synchronized (this) {
                if (closed) {
                    return;
                }
                final List<BindListenerBinding> existing = List.copyOf(bindListenerBindings);
                bindListenerBindings.clear();
                for (BindListenerBinding binding : existing) {
                    previousRegistrations.add(binding.registration());
                    bindListenerBindings.add(bindListener(broker, owner, binding.id(), binding.listener()));
                }
            }
            for (Registration previous : previousRegistrations) {
                previous.close();
            }
        }

        private BindListenerBinding bindListener(
                final RuntimeEventBroker broker,
                final PluginEventOwnerKey owner,
                final long id,
                final Consumer<Object> listener) {
            final Registration registration =
                    broker.subscribeInternal(owner, HostViewBoundEvent.class, EventPriority.NORMAL, event -> {
                        if (event.source() == RuntimeHostViewPanelRegistry.this && anchor.equals(event.anchor())) {
                            listener.accept(event.view());
                        }
                    });
            return new BindListenerBinding(id, listener, registration);
        }

        private void removeBindListener(final long id) {
            Registration toClose = null;
            synchronized (this) {
                for (int i = 0; i < bindListenerBindings.size(); i++) {
                    if (bindListenerBindings.get(i).id() == id) {
                        toClose = bindListenerBindings.remove(i).registration();
                        break;
                    }
                }
            }
            if (toClose != null) {
                toClose.close();
            }
        }

        private void notifyBindListeners(final Object boundView) {
            if (boundView == null || isClosed()) {
                return;
            }
            final RuntimeEventBroker broker;
            synchronized (RuntimeHostViewPanelRegistry.this) {
                broker = eventBroker;
            }
            broker.publishRuntimeSync(new HostViewBoundEvent(RuntimeHostViewPanelRegistry.this, anchor, boundView));
        }

        private void deactivate() {
            final Object current;
            synchronized (this) {
                if (closed) return;
                current = view.get();
                view = new WeakReference<>(null);
            }
            if (current != null) {
                onEdtEventually("host view panel detach", () -> detach(current));
            }
        }

        private void close() {
            final List<Handle> registered;
            final List<Registration> listenerRegistrations = new ArrayList<>();
            final Object current;
            synchronized (this) {
                if (closed) return;
                closed = true;
                registered = List.copyOf(handles);
                handles.clear();
                for (BindListenerBinding binding : bindListenerBindings) {
                    listenerRegistrations.add(binding.registration());
                }
                bindListenerBindings.clear();
                current = view.get();
                view = new WeakReference<>(null);
            }
            registered.forEach(Handle::close);
            listenerRegistrations.forEach(Registration::close);
            if (current != null) {
                onEdtEventually("host view panel detach", () -> detach(current));
            }
        }

        private Object view() {
            synchronized (this) {
                return closed ? null : view.get();
            }
        }

        private List<Handle> snapshot() {
            synchronized (this) {
                return List.copyOf(handles);
            }
        }

        private boolean isClosed() {
            synchronized (this) {
                return closed;
            }
        }

        private void remove(final Handle handle) {
            final Object current;
            synchronized (this) {
                if (!handles.remove(handle)) return;
                current = view.get();
            }
            if (current != null) {
                onEdtEventually("host view panel removal", () -> sync(current));
            }
        }

        /** Renders every live panel into the bound view's plugin container, in attach order. */
        private void sync(final Object hostView) {
            if (!(hostView instanceof Container container) || isClosed()) return;
            // A queued update may reach the EDT after the host moved on; a retired view is never
            // repopulated, so a fenced panel cannot reappear on a stale host window.
            if (view() != hostView) return;
            final Container mountContainer = resolveMountContainer(container);
            final List<JComponent> rendered = new ArrayList<>();
            for (Handle handle : snapshot()) {
                final JComponent component = handle.rendered();
                if (component != null) rendered.add(component);
            }
            final JPanel existing = pluginPanels(mountContainer);
            if (rendered.isEmpty()) {
                if (existing != null) {
                    mountContainer.remove(existing);
                    existing.removeAll();
                    refresh(mountContainer);
                }
                return;
            }
            final JPanel target = existing != null ? existing : createPluginPanels(mountContainer);
            if (!Arrays.asList(target.getComponents()).equals(rendered)) {
                target.removeAll();
                for (JComponent component : rendered) {
                    target.add(component);
                }
                refresh(mountContainer);
            }
        }

        /** Removes this anchor's plugin container, and the content it held, from a retired host view. */
        private void detach(final Object hostView) {
            if (!(hostView instanceof Container container)) return;
            final Container mountContainer = resolveMountContainer(container);
            final JPanel existing = pluginPanels(mountContainer);
            if (existing == null) return;
            mountContainer.remove(existing);
            existing.removeAll();
            refresh(mountContainer);
        }

        /**
         * Places texture-atlas editor panels in the right split pane's south slot so both sides
         * share the same bottom alignment; falls back to the root container otherwise.
         */
        private Container resolveMountContainer(final Container hostContainer) {
            if (!HostViewAnchors.TEXTURE_ATLAS_EDITOR.equals(anchor)) {
                return hostContainer;
            }
            final JSplitPane splitPane = findSplitPane(hostContainer);
            if (splitPane == null) {
                return hostContainer;
            }
            final Component right = splitPane.getRightComponent();
            if (!(right instanceof Container rightContainer)
                    || !(rightContainer.getLayout() instanceof BorderLayout borderLayout)) {
                return hostContainer;
            }
            final Component south = borderLayout.getLayoutComponent(BorderLayout.SOUTH);
            if (south == null
                    || (south instanceof JPanel panel && Boolean.TRUE.equals(panel.getClientProperty(this)))) {
                return rightContainer;
            }
            return hostContainer;
        }

        private static JSplitPane findSplitPane(final Container root) {
            for (final Component child : root.getComponents()) {
                if (child instanceof JSplitPane splitPane) {
                    return splitPane;
                }
                if (child instanceof Container nested) {
                    final JSplitPane found = findSplitPane(nested);
                    if (found != null) {
                        return found;
                    }
                }
            }
            return null;
        }

        private JPanel pluginPanels(final Container container) {
            for (Component component : container.getComponents()) {
                if (component instanceof JPanel panel && Boolean.TRUE.equals(panel.getClientProperty(this))) {
                    return panel;
                }
            }
            return null;
        }

        private JPanel createPluginPanels(final Container container) {
            final JPanel panel = new JPanel();
            panel.putClientProperty(this, Boolean.TRUE);
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            container.add(panel, BorderLayout.SOUTH);
            return panel;
        }
    }

    /** One plugin-owned attachment: the registry's unit of visibility reporting and fencing. */
    private final class Handle implements HostViewPanelHandle {

        private final AnchorSurface surface;
        private final int order;
        private final long sequence;
        private final BiConsumer<String, Optional<UiActionEvent>> actionHandler;
        private PanelView content;
        private volatile JComponent rendered;
        private volatile boolean visible;
        private volatile boolean closed;

        private Handle(
                final AnchorSurface surface,
                final PanelView content,
                final int order,
                final long sequence,
                final BiConsumer<String, Optional<UiActionEvent>> actionHandler) {
            this.surface = surface;
            this.content = content;
            this.order = order;
            this.sequence = sequence;
            this.actionHandler = actionHandler;
        }

        @Override
        public void setContent(final PanelView next) {
            Objects.requireNonNull(next, "content");
            final Object current;
            synchronized (this) {
                if (closed) return;
                content = next;
                if (rendered == null) return;
            }
            current = surface.view();
            if (current == null) return;
            onEdt("host view panel content", () -> {
                rebuild();
                surface.sync(current);
            });
        }

        @Override
        public boolean isVisible() {
            return !closed && visible;
        }

        @Override
        public void close() {
            synchronized (this) {
                if (closed) return;
                closed = true;
            }
            surface.remove(this);
        }

        private int order() {
            return order;
        }

        private long sequence() {
            return sequence;
        }

        /**
         * Renders the current content once and reports visibility from the rendered component.
         * Must run on the host event dispatch thread: it builds live components.
         */
        private void rebuild() {
            final PanelView value;
            synchronized (this) {
                if (closed) return;
                value = content;
            }
            final JComponent component = SwingPanelViewRenderer.render(value, actionHandler);
            // The renderer is Swing-owned, so show/hide transitions are observed on the host
            // thread and published as one volatile flag. A polling plugin then reads a plain
            // boolean instead of touching the host component from its own thread. Hierarchy
            // events are posted, so a rebuilt component ignores the retired tree's late events
            // instead of overwriting the new component's visibility.
            component.addHierarchyListener(event -> {
                if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && rendered == component) {
                    final boolean showing = component.isShowing();
                    visible = showing;
                    if (showing) {
                        surface.notifyBindListeners(surface.view());
                    }
                }
            });
            synchronized (this) {
                if (closed) return;
                rendered = component;
                visible = component.isShowing();
            }
        }

        private JComponent rendered() {
            if (closed) return null;
            synchronized (this) {
                if (rendered == null) {
                    rebuild();
                }
                return rendered;
            }
        }
    }

    private static void refresh(final Object hostView) {
        if (hostView instanceof Component component) {
            component.revalidate();
            component.repaint();
        }
    }

    private static void onEdt(final String label, final Runnable task) {
        EdtDispatch.call(label, () -> {
            task.run();
            return null;
        });
    }

    /**
     * Idempotent detach/removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a detached or closed panel is never orphaned on a stale
     * host view.
     */
    private static void onEdtEventually(final String label, final Runnable task) {
        EdtDispatch.runEventually(label, task);
    }
}
