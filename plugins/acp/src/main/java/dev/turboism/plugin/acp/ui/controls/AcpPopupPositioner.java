package dev.turboism.plugin.acp.ui.controls;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntConsumer;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

/** Screen-clamped popup positioning, toggle-dismiss guards, and navigation key bindings. */
public final class AcpPopupPositioner {

    private static final int POPUP_GAP = 4;
    private static final String ACTIVE_POPUP_PROPERTY = "acp.active-popup";
    private static final String POPUP_TOGGLE_GUARD_PROPERTY = "acp.popup-toggle-guard";
    private static final String DISMISSED_PRESS_EVENT_PROPERTY = "acp.popup-dismissed-press";
    private static final String SUPPRESS_NEXT_SHOW_PROPERTY = "acp.popup-suppress-next-show";
    private static final String DISMISS_LISTENER_INSTALLED_PROPERTY = "acp.popup-dismiss-listener";

    /** Callbacks provided by the popup host to apply theming, work-area bounds, and animations. */
    public interface Host {
        /**
         * Applies the active theme palette to the popup component tree.
         *
         * @param popup popup menu to theme
         */
        void applyThemeTree(JPopupMenu popup);

        /**
         * Prepares the popup layout and content immediately before sizing and display.
         *
         * @param popup popup menu about to be shown
         */
        void prepareForShow(JPopupMenu popup);

        /**
         * Configures whether the popup opens upward relative to its invoker.
         *
         * @param popup popup menu
         * @param opensUpward {@code true} when opening above the invoker
         */
        void setOpensUpward(JPopupMenu popup, boolean opensUpward);

        /**
         * Invoked immediately after the popup becomes visible.
         *
         * @param popup popup menu that was shown
         * @param opensUpward {@code true} if the popup opened upward
         */
        void onShown(JPopupMenu popup, boolean opensUpward);

        /**
         * Computes the usable screen work area for the given graphics configuration.
         *
         * @param configuration target graphics configuration
         * @return usable screen rectangle excluding insets
         */
        Rectangle workArea(GraphicsConfiguration configuration);
    }

    private AcpPopupPositioner() {}

    /**
     * Shows or toggles a popup menu anchored to {@code invoker}, clamped to the screen work area.
     *
     * @param invoker triggering component
     * @param popup popup menu to display
     * @param host host callbacks for theming, layout preparation, and animation
     */
    public static void showPopup(final JComponent invoker, final JPopupMenu popup, final Host host) {
        if (invoker == null || popup == null || !invoker.isShowing()) return;
        if (Boolean.TRUE.equals(invoker.getClientProperty(SUPPRESS_NEXT_SHOW_PROPERTY))) {
            invoker.putClientProperty(SUPPRESS_NEXT_SHOW_PROPERTY, null);
            return;
        }
        final JPopupMenu active = activePopupFor(invoker);
        if (active != null && active.isShowing() && active.getInvoker() == invoker) {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            active.setVisible(false);
            return;
        }
        if (popup.isShowing() && popup.getInvoker() == invoker) {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            popup.setVisible(false);
            return;
        }
        installPopupToggleGuard(invoker, popup);
        host.applyThemeTree(popup);
        host.prepareForShow(popup);
        final Dimension size = popup.getPreferredSize();
        int x = 0;
        int y = invoker.getHeight() + POPUP_GAP;
        boolean opensUpward = false;
        final GraphicsConfiguration gc = invoker.getGraphicsConfiguration();
        if (gc != null) {
            final Rectangle usable = host.workArea(gc);
            final int usableTop = usable.y;
            final int usableBottom = usable.y + usable.height;
            final int usableRight = usable.x + usable.width;
            final Point onScreen = invoker.getLocationOnScreen();
            final int spaceBelow = usableBottom - (onScreen.y + invoker.getHeight() + POPUP_GAP);
            final int spaceAbove = onScreen.y - POPUP_GAP - usableTop;
            if (size.height > spaceBelow && spaceAbove > spaceBelow) {
                opensUpward = true;
                y = -Math.min(size.height, spaceAbove) - POPUP_GAP;
            }
            if (onScreen.x + size.width > usableRight) {
                x = Math.min(0, usableRight - (onScreen.x + size.width));
            }
        }
        host.setOpensUpward(popup, opensUpward);
        invoker.putClientProperty(ACTIVE_POPUP_PROPERTY, popup);
        popup.show(invoker, x, y);
        host.onShown(popup, opensUpward);
    }

    /**
     * Shows a popup menu at the requested coordinates relative to {@code invoker}, clamped to the work area.
     *
     * @param invoker triggering component
     * @param popup popup menu to display
     * @param x desired x coordinate relative to {@code invoker}
     * @param y desired y coordinate relative to {@code invoker}
     * @param host host callbacks for theming, layout preparation, and animation
     */
    public static void showPopupAt(
            final JComponent invoker, final JPopupMenu popup, final int x, final int y, final Host host) {
        if (invoker == null || popup == null || !invoker.isShowing()) return;
        host.applyThemeTree(popup);
        host.prepareForShow(popup);
        final Dimension size = popup.getPreferredSize();
        int clampedX = x;
        int clampedY = y;
        final GraphicsConfiguration gc = invoker.getGraphicsConfiguration();
        if (gc != null) {
            final Rectangle usable = host.workArea(gc);
            final int usableLeft = usable.x;
            final int usableTop = usable.y;
            final int usableRight = usable.x + usable.width;
            final int usableBottom = usable.y + usable.height;
            final Point onScreen = invoker.getLocationOnScreen();
            final int maxX = usableRight - onScreen.x - size.width;
            final int minX = usableLeft - onScreen.x;
            final int maxY = usableBottom - onScreen.y - size.height;
            final int minY = usableTop - onScreen.y;
            clampedX = Math.max(minX, Math.min(clampedX, Math.max(minX, maxX)));
            clampedY = Math.max(minY, Math.min(clampedY, Math.max(minY, maxY)));
        }
        popup.show(invoker, clampedX, clampedY);
        host.onShown(popup, false);
    }

    /**
     * Installs up/down/enter/escape keyboard navigation bindings on {@code target}.
     *
     * @param target component receiving keyboard focus
     * @param actionPrefix prefix for input/action map keys
     * @param moveHighlight callback moving highlight by {@code +1} or {@code -1}
     * @param commitHighlighted callback activating the highlighted item
     * @param closePopup callback dismissing the popup
     */
    public static void installNavigationKeys(
            final JComponent target,
            final String actionPrefix,
            final IntConsumer moveHighlight,
            final Runnable commitHighlighted,
            final Runnable closePopup) {
        final var inputMap = target.getInputMap(JComponent.WHEN_FOCUSED);
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), actionPrefix + ".down");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), actionPrefix + ".up");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), actionPrefix + ".commit");
        inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), actionPrefix + ".close");
        final var actions = target.getActionMap();
        actions.put(actionPrefix + ".down", new AbstractAction() {
            @Override
            public void actionPerformed(final java.awt.event.ActionEvent event) {
                moveHighlight.accept(1);
            }
        });
        actions.put(actionPrefix + ".up", new AbstractAction() {
            @Override
            public void actionPerformed(final java.awt.event.ActionEvent event) {
                moveHighlight.accept(-1);
            }
        });
        actions.put(actionPrefix + ".commit", new AbstractAction() {
            @Override
            public void actionPerformed(final java.awt.event.ActionEvent event) {
                commitHighlighted.run();
            }
        });
        actions.put(actionPrefix + ".close", new AbstractAction() {
            @Override
            public void actionPerformed(final java.awt.event.ActionEvent event) {
                closePopup.run();
            }
        });
    }

    private static JPopupMenu activePopupFor(final JComponent invoker) {
        final Object active = invoker.getClientProperty(ACTIVE_POPUP_PROPERTY);
        return active instanceof JPopupMenu popup ? popup : null;
    }

    /** Prevents the trigger button from reopening a popup that Swing's mouse grabber just dismissed. */
    private static void installPopupToggleGuard(final JComponent invoker, final JPopupMenu popup) {
        if (!Boolean.TRUE.equals(invoker.getClientProperty(POPUP_TOGGLE_GUARD_PROPERTY))) {
            invoker.putClientProperty(POPUP_TOGGLE_GUARD_PROPERTY, Boolean.TRUE);
            invoker.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent event) {
                    if (invoker.getClientProperty(DISMISSED_PRESS_EVENT_PROPERTY) == event) {
                        invoker.putClientProperty(DISMISSED_PRESS_EVENT_PROPERTY, null);
                        invoker.putClientProperty(SUPPRESS_NEXT_SHOW_PROPERTY, Boolean.TRUE);
                    }
                }

                @Override
                public void mouseReleased(final MouseEvent event) {
                    if (Boolean.TRUE.equals(invoker.getClientProperty(SUPPRESS_NEXT_SHOW_PROPERTY))) {
                        SwingUtilities.invokeLater(() -> invoker.putClientProperty(SUPPRESS_NEXT_SHOW_PROPERTY, null));
                    }
                }
            });
        }
        if (!Boolean.TRUE.equals(popup.getClientProperty(DISMISS_LISTENER_INSTALLED_PROPERTY))) {
            popup.putClientProperty(DISMISS_LISTENER_INSTALLED_PROPERTY, Boolean.TRUE);
            popup.addPopupMenuListener(new PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {}

                @Override
                public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {
                    recordInvokerDismissal(popup);
                }

                @Override
                public void popupMenuCanceled(final PopupMenuEvent event) {}
            });
        }
    }

    private static void recordInvokerDismissal(final JPopupMenu popup) {
        final Component rawInvoker = popup.getInvoker();
        if (!(rawInvoker instanceof JComponent invoker)) return;
        if (invoker.getClientProperty(ACTIVE_POPUP_PROPERTY) == popup) {
            invoker.putClientProperty(ACTIVE_POPUP_PROPERTY, null);
        }
        final AWTEvent currentEvent = EventQueue.getCurrentEvent();
        if (currentEvent instanceof MouseEvent mouse
                && mouse.getID() == MouseEvent.MOUSE_PRESSED
                && invoker.isShowing()) {
            final Component source = mouse.getComponent();
            if (source != null && source.isShowing()) {
                final Point point = SwingUtilities.convertPoint(source, mouse.getPoint(), invoker);
                if (invoker.contains(point)) {
                    invoker.putClientProperty(DISMISSED_PRESS_EVENT_PROPERTY, mouse);
                    SwingUtilities.invokeLater(() -> {
                        if (invoker.getClientProperty(DISMISSED_PRESS_EVENT_PROPERTY) == mouse) {
                            invoker.putClientProperty(DISMISSED_PRESS_EVENT_PROPERTY, null);
                        }
                    });
                }
            }
        }
    }
}
