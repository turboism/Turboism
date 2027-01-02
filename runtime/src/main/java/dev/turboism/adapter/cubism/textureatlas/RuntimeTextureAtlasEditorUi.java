package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HostViewAnchors;
import dev.turboism.ui.panel.RuntimeHostViewPanelRegistry;
import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;

/** Binds the editor-session read service to the active host view and generation. */
public final class RuntimeTextureAtlasEditorUi implements AutoCloseable {

    private static final String ANCHOR = HostViewAnchors.TEXTURE_ATLAS_EDITOR;
    private static final String INTERNAL_OWNER_ID = "turboism.runtime.texture-atlas-editor-ui";
    private static final Set<String> OK_LABELS = Set.of("ok", "确定", "確定", "확인");
    private static final Set<String> CANCEL_LABELS = Set.of("cancel", "取消", "キャンセル", "취소");
    private static final WeakReference<JTabbedPane> EMPTY_TABBED_PANE_REF = new WeakReference<>(null);
    private static final WeakReference<Window> EMPTY_WINDOW_REF = new WeakReference<>(null);

    private record ViewBoundEvent(RuntimeTextureAtlasEditorUi source, Object view) implements EventBus.TurboismEvent {}

    private record BindListenerBinding(long id, Consumer<Object> listener, Registration registration) {}

    private final RuntimeHostViewPanelRegistry panels;
    private final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
    private final List<BindListenerBinding> bindListenerBindings = new ArrayList<>();
    private final Registration panelBindRegistration;
    private RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private PluginEventOwnerKey internalOwner = eventBroker.pluginOwner(INTERNAL_OWNER_ID);
    private long nextBindListenerId;
    private final ChangeListener tabChangeListener = this::onObservedTabChanged;
    private final HierarchyListener tabHierarchyListener = this::onObservedTabbedPaneHierarchyChanged;
    private final WindowListener windowCloseListener = new WindowAdapter() {
        @Override
        public void windowClosed(final WindowEvent event) {
            onObservedWindowClosed(event.getWindow());
        }
    };
    private WeakReference<JTabbedPane> observedTabbedPane = EMPTY_TABBED_PANE_REF;
    private WeakReference<Window> observedWindow = EMPTY_WINDOW_REF;
    private boolean observedTabbedPaneWasDisplayable;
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
        final RuntimeEventBroker target = broker != null ? broker : RuntimeEventBroker.synchronousOnly();
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (this) {
            if (closed || eventBroker == target) {
                return;
            }
            final PluginEventOwnerKey owner = target.pluginOwner(INTERNAL_OWNER_ID);
            eventBroker = target;
            internalOwner = owner;
            final List<BindListenerBinding> existing = List.copyOf(bindListenerBindings);
            bindListenerBindings.clear();
            for (BindListenerBinding binding : existing) {
                previousRegistrations.add(binding.registration());
                bindListenerBindings.add(bindListenerLocked(binding.id(), binding.listener()));
            }
        }
        for (Registration previous : previousRegistrations) {
            previous.close();
        }
    }

    /**
     * Loader-neutral ingress receiving the constructed host editor view.
     *
     * @return the ingress
     */
    public Consumer<Object> ingress() {
        return this::bindView;
    }

    /**
     * Binds the verified resolver for the given host generation before its view is captured.
     *
     * @param generation the generation
     * @param resolver the resolver
     */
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
        final Consumer<Object> target = Objects.requireNonNull(listener, "listener");
        final long id;
        synchronized (this) {
            if (closed) {
                return () -> {};
            }
            id = ++nextBindListenerId;
            bindListenerBindings.add(bindListenerLocked(id, target));
        }
        return () -> removeBindListener(id);
    }

    synchronized int bindListenerCountForTest() {
        return bindListenerBindings.size();
    }

    private BindListenerBinding bindListenerLocked(final long id, final Consumer<Object> listener) {
        final Registration registration =
                eventBroker.subscribeInternal(internalOwner, ViewBoundEvent.class, EventPriority.NORMAL, event -> {
                    if (event.source() == this) {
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

    private void bindView(final Object view) {
        final boolean bound;
        final RuntimeEventBroker broker;
        synchronized (this) {
            bound = !closed && boundResolver != null;
            broker = eventBroker;
        }
        if (!bound || view == null) return;
        panels.bind(ANCHOR, view);
        broker.publishRuntimeSync(new ViewBoundEvent(this, view));
    }

    private void onHostViewPanelBound(final Object view) {
        if (view == null) {
            return;
        }
        if (!rebindTabbedPane(view)) {
            return;
        }
        // Binding the host editor view makes the atlas editor observable, which is the same
        // transition the data-model capture reports. Exactly one of them announces the complete
        // OPEN_EDITOR trio per session, so a repeated bind never repeats or orphans a phase.
        if (!lifecycleEvents.claimOpenEditorAnnouncement()) {
            return;
        }
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, Optional.empty());
        lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR);
        lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.OPEN_EDITOR, true, Optional.empty());
    }

    private void onObservedTabChanged(final ChangeEvent event) {
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, Optional.empty());
        lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED);
        lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.DATA_MODEL_CHANGED, true, Optional.empty());
    }

    private boolean rebindTabbedPane(final Object view) {
        final JTabbedPane next = view instanceof Container container ? findTabbedPane(container) : null;
        final boolean initiallyDisplayable = next != null && next.isDisplayable();
        final Window nextWindow = next != null ? SwingUtilities.getWindowAncestor(next) : null;
        final DetachedTargets previous;
        final boolean alreadyObserved;
        synchronized (this) {
            if (closed) {
                return false;
            }
            if (next != null && observedTabbedPane.get() == next) {
                if (initiallyDisplayable) {
                    observedTabbedPaneWasDisplayable = true;
                }
                alreadyObserved = true;
                previous = null;
            } else {
                alreadyObserved = false;
                previous = clearObservedLocked();
                if (next != null) {
                    observedTabbedPane = new WeakReference<>(next);
                    observedTabbedPaneWasDisplayable = initiallyDisplayable;
                }
            }
        }
        if (alreadyObserved) {
            if (nextWindow != null) {
                attachWindowCloseListenerIfObserved(next, nextWindow);
            }
            return true;
        }
        detachListeners(previous);
        if (next == null) {
            return true;
        }
        next.addChangeListener(tabChangeListener);
        next.addHierarchyListener(tabHierarchyListener);
        final boolean displayableNow = next.isDisplayable();
        final Window windowNow = nextWindow != null ? nextWindow : SwingUtilities.getWindowAncestor(next);
        final boolean superseded;
        final boolean tornDownDuringAttach;
        synchronized (this) {
            if (closed || observedTabbedPane.get() != next) {
                superseded = true;
                tornDownDuringAttach = false;
            } else {
                superseded = false;
                if (displayableNow) {
                    observedTabbedPaneWasDisplayable = true;
                    tornDownDuringAttach = false;
                } else if (observedTabbedPaneWasDisplayable) {
                    clearObservedLocked();
                    tornDownDuringAttach = true;
                } else {
                    tornDownDuringAttach = false;
                }
            }
        }
        if (superseded || tornDownDuringAttach) {
            next.removeChangeListener(tabChangeListener);
            next.removeHierarchyListener(tabHierarchyListener);
            return true;
        }
        if (windowNow != null) {
            attachWindowCloseListenerIfObserved(next, windowNow);
        }
        return true;
    }

    private void attachWindowCloseListenerIfObserved(final JTabbedPane tabs, final Window window) {
        final Window previousWindow;
        synchronized (this) {
            if (closed || observedTabbedPane.get() != tabs) {
                return;
            }
            final Window currentWindow = observedWindow.get();
            if (currentWindow == window) {
                return;
            }
            previousWindow = currentWindow;
            observedWindow = new WeakReference<>(window);
        }
        if (previousWindow != null) {
            previousWindow.removeWindowListener(windowCloseListener);
        }
        window.addWindowListener(windowCloseListener);
        final boolean stillCurrent;
        synchronized (this) {
            stillCurrent = !closed && observedTabbedPane.get() == tabs && observedWindow.get() == window;
        }
        if (!stillCurrent) {
            window.removeWindowListener(windowCloseListener);
        }
    }

    private void onObservedTabbedPaneHierarchyChanged(final HierarchyEvent event) {
        if ((event.getChangeFlags() & HierarchyEvent.DISPLAYABILITY_CHANGED) == 0) {
            return;
        }
        if (!(event.getComponent() instanceof JTabbedPane tabs)) {
            return;
        }
        final boolean displayable = tabs.isDisplayable();
        final DetachedTargets toDetach;
        final boolean shouldAttachWindow;
        synchronized (this) {
            if (observedTabbedPane.get() != tabs) {
                return;
            }
            if (displayable) {
                observedTabbedPaneWasDisplayable = true;
                shouldAttachWindow = true;
                toDetach = null;
            } else if (observedTabbedPaneWasDisplayable) {
                toDetach = clearObservedLocked();
                shouldAttachWindow = false;
            } else {
                return;
            }
        }
        if (toDetach != null) {
            detachListeners(toDetach);
            return;
        }
        if (shouldAttachWindow) {
            final Window window = SwingUtilities.getWindowAncestor(tabs);
            if (window != null) {
                attachWindowCloseListenerIfObserved(tabs, window);
            }
        }
    }

    private void onObservedWindowClosed(final Window window) {
        if (window == null) {
            return;
        }
        final DetachedTargets toDetach;
        synchronized (this) {
            if (observedWindow.get() != window) {
                return;
            }
            toDetach = clearObservedLocked();
        }
        detachListeners(toDetach);
    }

    private DetachedTargets clearObservedLocked() {
        final JTabbedPane tabs = observedTabbedPane.get();
        final Window window = observedWindow.get();
        observedTabbedPane = EMPTY_TABBED_PANE_REF;
        observedWindow = EMPTY_WINDOW_REF;
        observedTabbedPaneWasDisplayable = false;
        return tabs == null && window == null ? null : new DetachedTargets(tabs, window);
    }

    private void detachListeners(final DetachedTargets targets) {
        if (targets == null) {
            return;
        }
        if (targets.tabs != null) {
            targets.tabs.removeChangeListener(tabChangeListener);
            targets.tabs.removeHierarchyListener(tabHierarchyListener);
        }
        if (targets.window != null) {
            targets.window.removeWindowListener(windowCloseListener);
        }
    }

    private record DetachedTargets(JTabbedPane tabs, Window window) {}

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

    /**
     * Atomically captured resolver/view pair for the active host generation.
     *
     * @return the binding
     */
    public synchronized RuntimeTextureAtlasEditorSession.GenerationBinding binding() {
        if (closed || boundResolver == null) return null;
        final Object view = panels.view(ANCHOR);
        return view == null
                ? null
                : new RuntimeTextureAtlasEditorSession.GenerationBinding(boundGeneration, boundResolver, view);
    }

    /**
     * Current host editor view, for callers that only need the native component.
     *
     * @return the view
     */
    public Object view() {
        return closed ? null : panels.view(ANCHOR);
    }

    /**
     * Detaches from the current host generation while keeping this capability open.
     * Unlike {@link #close()}, it accepts the next exact-host ingress.
     */
    public void deactivate() {
        final DetachedTargets toDetach;
        synchronized (this) {
            if (closed) return;
            boundGeneration = 0;
            boundResolver = null;
            toDetach = clearObservedLocked();
        }
        detachListeners(toDetach);
        panels.deactivate(ANCHOR);
    }

    @Override
    public void close() {
        final DetachedTargets toDetach;
        final List<Registration> listenerRegistrations = new ArrayList<>();
        synchronized (this) {
            if (closed) return;
            closed = true;
            boundGeneration = 0;
            boundResolver = null;
            toDetach = clearObservedLocked();
            for (BindListenerBinding binding : bindListenerBindings) {
                listenerRegistrations.add(binding.registration());
            }
            bindListenerBindings.clear();
        }
        detachListeners(toDetach);
        panelBindRegistration.close();
        listenerRegistrations.forEach(Registration::close);
        panels.deactivate(ANCHOR);
    }

    static void repaintView(final Object view) {
        if (view instanceof Component component) {
            component.revalidate();
            component.repaint();
            final JTabbedPane tabs = findTabbedPane(view);
            if (tabs != null) {
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    final Component tab = tabs.getComponentAt(i);
                    if (tab != null) {
                        tab.revalidate();
                        tab.repaint();
                    }
                }
            }
        }
    }

    static JTabbedPane findTabbedPane(final Object root) {
        if (!(root instanceof Component component)) return null;
        if (component instanceof JTabbedPane tabs) return tabs;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                final JTabbedPane found = findTabbedPane(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    static JMenuItem findMenuItem(final String actionCommand) {
        for (Window window : Window.getWindows()) {
            if (!window.isShowing() || !(window instanceof JFrame frame)) continue;
            final JMenuBar bar = frame.getJMenuBar();
            if (bar == null) continue;
            for (int index = 0; index < bar.getMenuCount(); index++) {
                final JMenuItem found = findMenuItem(bar.getMenu(index), actionCommand);
                if (found != null) return found;
            }
        }
        return null;
    }

    static JMenuItem findMenuItem(final JMenuItem item, final String actionCommand) {
        if (item == null) return null;
        if (actionCommand.equals(item.getActionCommand())) return item;
        if (item instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) {
                if (child instanceof JMenuItem menuItem) {
                    final JMenuItem found = findMenuItem(menuItem, actionCommand);
                    if (found != null) return found;
                }
            }
        }
        return null;
    }

    static AbstractButton findDialogButton(final Window window, final boolean confirm) {
        if (confirm && window instanceof JDialog dialog) {
            final JRootPane root = dialog.getRootPane();
            if (root != null
                    && root.getDefaultButton() != null
                    && root.getDefaultButton().isShowing()) {
                return root.getDefaultButton();
            }
        }
        final Set<String> targets = confirm ? OK_LABELS : CANCEL_LABELS;
        return findButtonByLabel(window, targets);
    }

    private static AbstractButton findButtonByLabel(final Container container, final Set<String> labels) {
        for (Component child : container.getComponents()) {
            if (child instanceof AbstractButton button && button.isShowing()) {
                final String text = button.getText();
                if (text != null && labels.contains(text.strip().toLowerCase(Locale.ROOT))) {
                    return button;
                }
            }
            if (child instanceof Container nested) {
                final AbstractButton found = findButtonByLabel(nested, labels);
                if (found != null) return found;
            }
        }
        return null;
    }
}
