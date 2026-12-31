package dev.turboism.adapter.cubism.mesh;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.Container;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.HierarchyBoundsListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelListener;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * Package-private compositional controller that owns the Swing overlay lifecycle shared by mesh
 * canvas interaction tools: EDT attachment and rollback, bounded event-driven positioning, Z-order
 * maintenance, Space/Escape keyboard dispatch, and idempotent EDT cleanup.
 */
final class MeshCanvasOverlayController {
    static final int MAX_POSITION_RETRIES = 20;
    private static final KeyStroke ESCAPE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);

    private final JComponent overlay;
    private final String escapeActionKey;
    private final String installOperationName;
    private final String cleanupOperationName;
    private final MouseListener mouseListener;
    private final MouseMotionListener mouseMotionListener;
    private final MouseWheelListener mouseWheelListener;
    private final BooleanSupplier operational;
    private final Runnable onEscapePressed;
    private final Runnable onEscapeDeactivate;
    private final Runnable onPositioned;
    private final Runnable onBoundsChanged;
    private final Runnable onHierarchyChanged;
    private final Runnable onCleanupState;
    private final boolean allowOwnedFocusedWindow;
    private final boolean verifyEscapeBindingOwnership;
    private final boolean revalidateOnCleanup;

    private boolean installed;
    private int positionRetries;
    private JComponent component;
    private Object previousEscapeBinding;
    private Action previousEscapeAction;
    private KeyboardFocusManager keyboard;
    private boolean escapePressed;
    private boolean navigationPressed;

    private final KeyEventDispatcher keyboardDispatcher = this::dispatchKeyEvent;

    private final AbstractAction escapeAction = new AbstractAction() {
        @Override
        public void actionPerformed(final ActionEvent event) {
            if (!operational.getAsBoolean()) return;
            try {
                onEscapeDeactivate.run();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Swing host ingress must never observe plugin/runtime callback failure.
            }
        }
    };

    private final ComponentAdapter bounds = new ComponentAdapter() {
        @Override
        public void componentMoved(final ComponentEvent event) {
            positionOverlay();
            if (onBoundsChanged != null) {
                onBoundsChanged.run();
            }
        }

        @Override
        public void componentResized(final ComponentEvent event) {
            positionOverlay();
            if (onBoundsChanged != null) {
                onBoundsChanged.run();
            }
        }
    };

    private final ContainerAdapter children = new ContainerAdapter() {
        @Override
        public void componentAdded(final ContainerEvent event) {
            keepTopmost();
            if (onHierarchyChanged != null) {
                onHierarchyChanged.run();
            }
        }

        @Override
        public void componentRemoved(final ContainerEvent event) {
            if (onHierarchyChanged != null) {
                onHierarchyChanged.run();
            }
        }
    };

    private final HierarchyListener hierarchyListener = this::notifyHierarchyChanged;

    private final HierarchyBoundsListener hierarchyBoundsListener = new HierarchyBoundsListener() {
        @Override
        public void ancestorMoved(final HierarchyEvent event) {
            notifyHierarchyChanged(event);
        }

        @Override
        public void ancestorResized(final HierarchyEvent event) {
            notifyHierarchyChanged(event);
        }
    };

    private void notifyHierarchyChanged(final HierarchyEvent event) {
        if (onHierarchyChanged != null) {
            onHierarchyChanged.run();
        }
    }

    private MeshCanvasOverlayController(final Builder builder) {
        this.overlay = Objects.requireNonNull(builder.overlay, "overlay");
        this.escapeActionKey = Objects.requireNonNull(builder.escapeActionKey, "escapeActionKey");
        this.installOperationName = Objects.requireNonNull(builder.installOperationName, "installOperationName");
        this.cleanupOperationName = Objects.requireNonNull(builder.cleanupOperationName, "cleanupOperationName");
        this.mouseListener = Objects.requireNonNull(builder.mouseListener, "mouseListener");
        this.mouseMotionListener = Objects.requireNonNull(builder.mouseMotionListener, "mouseMotionListener");
        this.mouseWheelListener = Objects.requireNonNull(builder.mouseWheelListener, "mouseWheelListener");
        this.operational = Objects.requireNonNull(builder.operational, "operational");
        this.onEscapePressed = builder.onEscapePressed;
        this.onEscapeDeactivate = Objects.requireNonNull(builder.onEscapeDeactivate, "onEscapeDeactivate");
        this.onPositioned = builder.onPositioned;
        this.onBoundsChanged = builder.onBoundsChanged;
        this.onHierarchyChanged = builder.onHierarchyChanged;
        this.onCleanupState = builder.onCleanupState;
        this.allowOwnedFocusedWindow = builder.allowOwnedFocusedWindow;
        this.verifyEscapeBindingOwnership = builder.verifyEscapeBindingOwnership;
        this.revalidateOnCleanup = builder.revalidateOnCleanup;
    }

    static Builder builder(final JComponent overlay, final String escapeActionKey) {
        return new Builder(overlay, escapeActionKey);
    }

    void install(final Supplier<JComponent> targetSupplier) {
        install(targetSupplier, null);
    }

    void install(final Supplier<JComponent> targetSupplier, final Runnable onAttached) {
        Objects.requireNonNull(targetSupplier, "targetSupplier");
        EdtDispatch.call(installOperationName, () -> {
            if (installed) return null;
            final JComponent target = Objects.requireNonNull(targetSupplier.get(), "host.component()");
            component = target;
            final InputMap inputMap = overlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
            final ActionMap actionMap = overlay.getActionMap();
            previousEscapeBinding = inputMap.get(ESCAPE);
            previousEscapeAction = actionMap.get(escapeActionKey);
            overlay.addMouseListener(mouseListener);
            overlay.addMouseMotionListener(mouseMotionListener);
            overlay.addMouseWheelListener(mouseWheelListener);
            inputMap.put(ESCAPE, escapeActionKey);
            actionMap.put(escapeActionKey, escapeAction);
            target.addComponentListener(bounds);
            target.addContainerListener(children);
            if (onHierarchyChanged != null) {
                overlay.addHierarchyListener(hierarchyListener);
                overlay.addHierarchyBoundsListener(hierarchyBoundsListener);
            }
            installed = true;
            try {
                keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();
                keyboard.addKeyEventDispatcher(keyboardDispatcher);
                target.add(overlay);
                keepTopmost();
                positionOverlay();
                if (onAttached != null) {
                    onAttached.run();
                }
                // Deliberately no `revalidate()` here: the modeling-view container has a layout
                // manager, and a layout pass would overwrite the overlay bounds just set, leaving
                // a correctly registered overlay that can never receive input.
                target.repaint();
            } catch (RuntimeException | Error failure) {
                cleanupOnEdt();
                throw failure;
            }
            return null;
        });
    }

    void cleanupEventually() {
        EdtDispatch.runEventually(cleanupOperationName, this::cleanupOnEdt);
    }

    void cleanupOnEdt() {
        if (!installed) return;
        installed = false;
        if (keyboard != null) {
            keyboard.removeKeyEventDispatcher(keyboardDispatcher);
            keyboard = null;
        }
        escapePressed = false;
        navigationPressed = false;
        positionRetries = 0;
        if (onCleanupState != null) {
            try {
                onCleanupState.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        overlay.removeMouseListener(mouseListener);
        overlay.removeMouseMotionListener(mouseMotionListener);
        overlay.removeMouseWheelListener(mouseWheelListener);
        if (onHierarchyChanged != null) {
            overlay.removeHierarchyListener(hierarchyListener);
            overlay.removeHierarchyBoundsListener(hierarchyBoundsListener);
        }
        final InputMap inputMap = overlay.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (!verifyEscapeBindingOwnership || Objects.equals(inputMap.get(ESCAPE), escapeActionKey)) {
            if (previousEscapeBinding == null) inputMap.remove(ESCAPE);
            else inputMap.put(ESCAPE, previousEscapeBinding);
        }
        final ActionMap actionMap = overlay.getActionMap();
        if (!verifyEscapeBindingOwnership || actionMap.get(escapeActionKey) == escapeAction) {
            if (previousEscapeAction == null) actionMap.remove(escapeActionKey);
            else actionMap.put(escapeActionKey, previousEscapeAction);
        }
        previousEscapeBinding = null;
        previousEscapeAction = null;
        final JComponent target = component;
        component = null;
        if (target != null) {
            target.removeComponentListener(bounds);
            target.removeContainerListener(children);
        }
        final Container parent = overlay.getParent();
        if (revalidateOnCleanup) {
            if (parent != null) {
                parent.remove(overlay);
                if (target != null) {
                    target.revalidate();
                    target.repaint();
                }
            }
        } else if (target != null && parent == target) {
            target.remove(overlay);
            target.repaint();
        }
    }

    boolean isInstalled() {
        return installed;
    }

    JComponent component() {
        return component;
    }

    boolean isNavigationPressed() {
        return navigationPressed;
    }

    int positionRetriesForTests() {
        return positionRetries;
    }

    void positionOverlay() {
        if (!installed || component == null) return;
        if (component.getWidth() <= 0 || component.getHeight() <= 0) {
            // The component can still be unlaid-out when the tool is activated; retry a bounded
            // number of times on the event queue instead of leaving a zero-sized overlay behind.
            if (positionRetries < MAX_POSITION_RETRIES) {
                positionRetries++;
                EdtDispatch.postDeferred("mesh-canvas-overlay-controller", this::positionOverlay);
            }
            return;
        }
        keepTopmost();
        if (overlay.getX() == 0
                && overlay.getY() == 0
                && overlay.getWidth() == component.getWidth()
                && overlay.getHeight() == component.getHeight()) return;
        overlay.setBounds(0, 0, component.getWidth(), component.getHeight());
        overlay.repaint();
        if (onPositioned != null) {
            onPositioned.run();
        }
    }

    void keepTopmost() {
        if (!installed || component == null || overlay.getParent() != component) return;
        if (component.getComponentZOrder(overlay) != 0) {
            component.setComponentZOrder(overlay, 0);
        }
    }

    private boolean dispatchKeyEvent(final KeyEvent event) {
        if ((event.getKeyCode() != KeyEvent.VK_ESCAPE && event.getKeyCode() != KeyEvent.VK_SPACE)
                || keyboard == null
                || component == null) return false;
        final Window window = SwingUtilities.getWindowAncestor(component);
        final Window focused = keyboard.getFocusedWindow();
        final boolean relevantWindow = window != null
                && (focused == window || (allowOwnedFocusedWindow && focused != null && focused.getOwner() == window));
        if (!relevantWindow || !overlay.isShowing() || !operational.getAsBoolean()) {
            navigationPressed = false;
            return false;
        }
        if (event.getKeyCode() == KeyEvent.VK_SPACE) {
            if (event.getID() == KeyEvent.KEY_PRESSED) navigationPressed = true;
            if (event.getID() == KeyEvent.KEY_RELEASED) navigationPressed = false;
            // Preserve native Space handling. A subsequent press must go straight to the canvas.
            return false;
        }
        if (event.getID() == KeyEvent.KEY_PRESSED) {
            event.consume();
            if (!escapePressed) {
                escapePressed = true;
                if (onEscapePressed != null) {
                    try {
                        onEscapePressed.run();
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        // Contain callback failures at the runtime-owned keyboard ingress.
                    }
                }
            }
            return true;
        }
        if (event.getID() == KeyEvent.KEY_RELEASED && escapePressed) {
            event.consume();
            escapePressed = false;
            // Cubism also handles Escape on release. Keep the interceptor installed through that
            // event, then deactivate, so native cancellation cannot clear the previous point set.
            escapeAction.actionPerformed(null);
            return true;
        }
        return false;
    }

    static final class Builder {
        private final JComponent overlay;
        private final String escapeActionKey;
        private String installOperationName;
        private String cleanupOperationName;
        private MouseListener mouseListener;
        private MouseMotionListener mouseMotionListener;
        private MouseWheelListener mouseWheelListener;
        private BooleanSupplier operational;
        private Runnable onEscapePressed;
        private Runnable onEscapeDeactivate;
        private Runnable onPositioned;
        private Runnable onBoundsChanged;
        private Runnable onHierarchyChanged;
        private Runnable onCleanupState;
        private boolean allowOwnedFocusedWindow;
        private boolean verifyEscapeBindingOwnership = true;
        private boolean revalidateOnCleanup;

        private Builder(final JComponent overlay, final String escapeActionKey) {
            this.overlay = Objects.requireNonNull(overlay, "overlay");
            this.escapeActionKey = Objects.requireNonNull(escapeActionKey, "escapeActionKey");
        }

        Builder installOperationName(final String installOperationName) {
            this.installOperationName = Objects.requireNonNull(installOperationName, "installOperationName");
            return this;
        }

        Builder cleanupOperationName(final String cleanupOperationName) {
            this.cleanupOperationName = Objects.requireNonNull(cleanupOperationName, "cleanupOperationName");
            return this;
        }

        Builder mouseListeners(
                final MouseListener mouseListener,
                final MouseMotionListener mouseMotionListener,
                final MouseWheelListener mouseWheelListener) {
            this.mouseListener = Objects.requireNonNull(mouseListener, "mouseListener");
            this.mouseMotionListener = Objects.requireNonNull(mouseMotionListener, "mouseMotionListener");
            this.mouseWheelListener = Objects.requireNonNull(mouseWheelListener, "mouseWheelListener");
            return this;
        }

        Builder operational(final BooleanSupplier operational) {
            this.operational = Objects.requireNonNull(operational, "operational");
            return this;
        }

        Builder onEscapePressed(final Runnable onEscapePressed) {
            this.onEscapePressed = onEscapePressed;
            return this;
        }

        Builder onEscapeDeactivate(final Runnable onEscapeDeactivate) {
            this.onEscapeDeactivate = Objects.requireNonNull(onEscapeDeactivate, "onEscapeDeactivate");
            return this;
        }

        Builder onPositioned(final Runnable onPositioned) {
            this.onPositioned = onPositioned;
            return this;
        }

        Builder onBoundsChanged(final Runnable onBoundsChanged) {
            this.onBoundsChanged = onBoundsChanged;
            return this;
        }

        Builder onHierarchyChanged(final Runnable onHierarchyChanged) {
            this.onHierarchyChanged = onHierarchyChanged;
            return this;
        }

        Builder onCleanupState(final Runnable onCleanupState) {
            this.onCleanupState = onCleanupState;
            return this;
        }

        Builder allowOwnedFocusedWindow(final boolean allowOwnedFocusedWindow) {
            this.allowOwnedFocusedWindow = allowOwnedFocusedWindow;
            return this;
        }

        Builder verifyEscapeBindingOwnership(final boolean verifyEscapeBindingOwnership) {
            this.verifyEscapeBindingOwnership = verifyEscapeBindingOwnership;
            return this;
        }

        Builder revalidateOnCleanup(final boolean revalidateOnCleanup) {
            this.revalidateOnCleanup = revalidateOnCleanup;
            return this;
        }

        MeshCanvasOverlayController build() {
            return new MeshCanvasOverlayController(this);
        }
    }
}
