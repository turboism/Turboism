package dev.turboism.ui.panel;

import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Protects the main dock when a different component receives the final mouse release. */
final class PaletteDragGuard extends ContainerAdapter implements AWTEventListener {
    private static final long END_EVENTS =
            AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK;
    private static final StackWalker CALLERS = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private final Set<Component> previews = Collections.newSetFromMap(new IdentityHashMap<>());
    private JLayeredPane pane;
    private Class<?> managerType;
    private long revision;

    void attach(final JLayeredPane target, final Class<?> manager) {
        if (target == pane && manager == managerType) {
            return;
        }
        detach();
        pane = target;
        managerType = manager;
        pane.addContainerListener(this);
    }

    void detach() {
        if (pane != null) {
            pane.removeContainerListener(this);
            pane = null;
            managerType = null;
            previews.clear();
            stopListening();
        }
    }

    @Override
    public void componentAdded(final ContainerEvent event) {
        final Component child = event.getChild();
        if (!(child instanceof JPanel)
                || pane.getLayer(child) != JLayeredPane.DRAG_LAYER
                || !CALLERS.walk(frames -> frames.anyMatch(frame -> frame.getDeclaringClass() == managerType))) {
            return;
        }
        if (previews.isEmpty()) {
            Toolkit.getDefaultToolkit().addAWTEventListener(this, END_EVENTS);
        }
        previews.add(child);
        revision++;
    }

    @Override
    public void componentRemoved(final ContainerEvent event) {
        if (previews.remove(event.getChild()) && previews.isEmpty()) {
            stopListening();
        }
    }

    private void stopListening() {
        revision++;
        Toolkit.getDefaultToolkit().removeAWTEventListener(this);
    }

    @Override
    public void eventDispatched(final AWTEvent event) {
        if (previews.isEmpty()) {
            return;
        }
        if (event instanceof MouseEvent mouse) {
            if (mouse.getID() != MouseEvent.MOUSE_MOVED
                    && !(mouse.getID() == MouseEvent.MOUSE_RELEASED && SwingUtilities.isLeftMouseButton(mouse))) {
                return;
            }
            if ((mouse.getModifiersEx() & MouseEvent.BUTTON1_DOWN_MASK) != 0) {
                return;
            }
        } else if (!(event instanceof WindowEvent window)
                || window.getID() != WindowEvent.WINDOW_DEACTIVATED
                || window.getWindow() != SwingUtilities.getWindowAncestor(pane)) {
            return;
        }
        // Native drop handling takes priority. A new drag can reuse the same two panels.
        final long pending = revision;
        EdtDispatch.postDeferred("palette-drag-guard", () -> {
            if (pending != revision) {
                return;
            }
            for (final Component preview : Set.copyOf(previews)) {
                if (preview.getParent() == pane && pane.getLayer(preview) == JLayeredPane.DRAG_LAYER) {
                    pane.remove(preview);
                    pane.repaint(preview.getBounds());
                }
            }
        });
    }
}
