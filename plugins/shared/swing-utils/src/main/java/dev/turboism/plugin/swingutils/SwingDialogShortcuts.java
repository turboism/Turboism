package dev.turboism.plugin.swingutils;

import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;

/**
 * Pure event-driven Swing keyboard-shortcut helpers for dialogs and windows.
 */
public final class SwingDialogShortcuts {

    /** Default action-map key used when registering Escape-to-dispose on a dialog root pane. */
    public static final String DEFAULT_ESCAPE_ACTION_KEY = "turboism.dialog.escape";

    private static final KeyStroke ESCAPE_KEY_STROKE = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);

    private SwingDialogShortcuts() {}

    /**
     * Installs an Escape shortcut on {@code window}'s root pane that disposes the window when
     * pressed anywhere inside the focused window.
     *
     * @param window dialog or frame implementing {@link RootPaneContainer}
     * @param <T> window type implementing {@link RootPaneContainer}
     */
    public static <T extends Window & RootPaneContainer> void installEscapeToDispose(final T window) {
        Objects.requireNonNull(window, "window");
        installEscapeToDispose(window, DEFAULT_ESCAPE_ACTION_KEY, window::dispose);
    }

    /**
     * Installs an Escape shortcut on {@code container}'s root pane that runs {@code onEscape} when
     * pressed anywhere inside the focused window.
     *
     * @param container root-pane container (such as a {@link javax.swing.JDialog})
     * @param onEscape action to invoke when Escape is pressed
     */
    public static void installEscapeToDispose(final RootPaneContainer container, final Runnable onEscape) {
        installEscapeToDispose(container, DEFAULT_ESCAPE_ACTION_KEY, onEscape);
    }

    /**
     * Installs an Escape shortcut on {@code container}'s root pane under {@code actionKey} that
     * runs {@code onEscape} when pressed anywhere inside the focused window.
     *
     * @param container root-pane container (such as a {@link javax.swing.JDialog})
     * @param actionKey non-blank key in the root pane's input and action maps
     * @param onEscape action to invoke when Escape is pressed
     */
    public static void installEscapeToDispose(
            final RootPaneContainer container, final String actionKey, final Runnable onEscape) {
        Objects.requireNonNull(container, "container");
        final JRootPane rootPane = Objects.requireNonNull(container.getRootPane(), "container.getRootPane()");
        installEscapeKey(rootPane, JComponent.WHEN_IN_FOCUSED_WINDOW, actionKey, onEscape);
    }

    /**
     * Binds the Escape key on {@code component} under {@code condition} and {@code actionKey}.
     *
     * @param component target Swing component
     * @param condition input-map condition (for example {@link JComponent#WHEN_IN_FOCUSED_WINDOW}
     *     or {@link JComponent#WHEN_FOCUSED})
     * @param actionKey non-blank key in the component's input and action maps
     * @param onEscape action to invoke when Escape is pressed
     */
    public static void installEscapeKey(
            final JComponent component, final int condition, final String actionKey, final Runnable onEscape) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(actionKey, "actionKey");
        Objects.requireNonNull(onEscape, "onEscape");
        if (actionKey.isBlank()) {
            throw new IllegalArgumentException("actionKey must not be blank");
        }
        component.getInputMap(condition).put(ESCAPE_KEY_STROKE, actionKey);
        component.getActionMap().put(actionKey, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                onEscape.run();
            }
        });
    }
}
