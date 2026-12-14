package dev.turboism.ui.panel;

import dev.turboism.ui.toolbar.RightDockPanel;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.util.Objects;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/**
 * Reusable modeless flyout window anchored beside a vertical-toolbar button.
 *
 * <p>A single {@link SharedHost} owns one reusable {@link JDialog} so switching between
 * vertical-toolbar tabs swaps content in place and cleanly releases the previous occupant.</p>
 */
final class VerticalToolbarFlyout {

    static final int DEFAULT_WIDTH = 340;
    static final int DEFAULT_HEIGHT = 320;
    static final Dimension DEFAULT_SIZE = new Dimension(DEFAULT_WIDTH, DEFAULT_HEIGHT);
    static final Dimension PALETTE_SIZE = new Dimension(360, 480);
    public static final String FLYOUT_WINDOW_PROPERTY = "turboism.verticalToolbar.flyoutWindow";
    static final String FLYOUT_HEADER_PROPERTY = "turboism.verticalToolbar.flyoutHeader";

    private static final String PLACEMENT_PREFIX = "vertical-toolbar:";
    private static final String PLACEMENT_SEPARATOR = ":";
    private static final int PLACEMENT_PARTS = 2;
    private static final int ANCHOR_GAP = 4;
    private static final int CONTENT_PADDING = 6;
    private static final String BORDER_COLOR_KEY = "Separator.foreground";

    private final SharedHost host;
    private final Object token;

    VerticalToolbarFlyout(
            final SharedHost host,
            final FlyoutAnchor anchor,
            final String title,
            final JComponent content,
            final Dimension size,
            final Runnable onRelease) {
        this.host = Objects.requireNonNull(host, "host");
        this.token = host.show(anchor, title, content, size, onRelease);
    }

    static Optional<Target> target(final String placement) {
        if (!placement.startsWith(PLACEMENT_PREFIX)) {
            return Optional.empty();
        }
        final String[] parts =
                placement.substring(PLACEMENT_PREFIX.length()).split(PLACEMENT_SEPARATOR, PLACEMENT_PARTS);
        if (parts.length != PLACEMENT_PARTS || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Vertical toolbar placement requires a toolbar and button ID");
        }
        return Optional.of(new Target(parts[0], parts[1]));
    }

    void show() {
        host.bringToFront(token);
    }

    void close() {
        host.close(token);
    }

    record Target(String toolbar, String button) {
        FlyoutAnchor requireAnchor(final String pluginId) {
            return VerifiedVerticalToolbarHostOperations.flyoutAnchor(pluginId, toolbar, button)
                    .orElseThrow(() -> new IllegalStateException("Vertical toolbar button is unavailable"));
        }
    }

    /** Owns one reusable modeless JDialog (and optional docked expanded host) shared by all flyout occupants. */
    static final class SharedHost {
        private JDialog window;
        private Window currentOwner;
        private JPanel frameRoot;
        private Object activeToken;
        private Runnable activeRelease;
        private JComponent activeContent;
        private RightDockPanel activeDock;

        Object show(
                final FlyoutAnchor anchor,
                final String title,
                final JComponent content,
                final Dimension preferredSize,
                final Runnable onRelease) {
            Objects.requireNonNull(anchor, "anchor");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(content, "content");
            Objects.requireNonNull(preferredSize, "preferredSize");

            releaseActive();

            final JComponent button = anchor.component();
            final RightDockPanel dock = RightDockPanel.findFor(button).orElse(null);
            if (dock != null) {
                dock.setModeChangeHandler(expanded -> onDockModeChanged(dock, expanded));
            }

            final Object token = new Object();
            activeToken = token;
            activeRelease = onRelease;
            activeContent = content;

            if (dock != null && dock.isExpanded()) {
                activeDock = dock;
                dock.markActiveAnchor(button);
                if (window != null) {
                    window.setVisible(false);
                }
                setFlyoutHeaderVisible(content, false);
                dock.mountContent(content);
                return token;
            }

            activeDock = null;
            setFlyoutHeaderVisible(content, true);
            final Window owner = SwingUtilities.getWindowAncestor(button);
            ensureDialog(owner, title);
            window.setTitle(title);

            frameRoot.removeAll();
            frameRoot.add(content, BorderLayout.CENTER);
            applyBorder(frameRoot);

            final Dimension size = clampSize(button, preferredSize);
            window.setSize(size);
            positionBesideAnchor(window, anchor, size);

            frameRoot.revalidate();
            frameRoot.repaint();
            window.setVisible(true);
            window.toFront();
            return token;
        }

        private void onDockModeChanged(final RightDockPanel dock, final boolean expanded) {
            if (expanded) {
                if (activeToken != null && activeContent != null) {
                    if (frameRoot != null) {
                        frameRoot.remove(activeContent);
                        frameRoot.revalidate();
                        frameRoot.repaint();
                    }
                    if (window != null) {
                        window.setVisible(false);
                    }
                    activeDock = dock;
                    setFlyoutHeaderVisible(activeContent, false);
                    dock.mountContent(activeContent);
                }
                return;
            }
            if (activeDock == dock) {
                releaseActive();
            }
        }

        private static void setFlyoutHeaderVisible(final JComponent content, final boolean visible) {
            for (final java.awt.Component child : content.getComponents()) {
                if (child instanceof JComponent swing
                        && Boolean.TRUE.equals(swing.getClientProperty(FLYOUT_HEADER_PROPERTY))) {
                    swing.setVisible(visible);
                }
            }
        }

        void bringToFront(final Object token) {
            if (activeToken == token && activeDock == null && window != null) {
                window.setVisible(true);
                window.toFront();
            }
        }

        void close(final Object token) {
            if (activeToken != token) {
                return;
            }
            releaseActive();
            if (window != null) {
                window.setVisible(false);
            }
        }

        void dispose() {
            final RightDockPanel dock = activeDock;
            releaseActive();
            if (dock != null) {
                dock.setModeChangeHandler(null);
            }
            if (window != null) {
                window.dispose();
                window = null;
                currentOwner = null;
                frameRoot = null;
            }
        }

        boolean isActive(final Object token) {
            return activeToken == token;
        }

        JDialog dialogForTest() {
            return window;
        }

        private void releaseActive() {
            final Runnable release = activeRelease;
            final RightDockPanel dock = activeDock;
            activeToken = null;
            activeRelease = null;
            activeContent = null;
            activeDock = null;
            if (dock != null) {
                dock.clearContent();
            }
            if (frameRoot != null) {
                frameRoot.removeAll();
            }
            if (release != null) {
                release.run();
            }
        }

        private void ensureDialog(final Window owner, final String title) {
            if (window != null && currentOwner == owner && window.isDisplayable()) {
                return;
            }
            if (window != null) {
                window.dispose();
            }
            currentOwner = owner;
            window = new JDialog(owner, title, ModalityType.MODELESS);
            window.setUndecorated(true);
            window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            window.getRootPane().putClientProperty(FLYOUT_WINDOW_PROPERTY, Boolean.TRUE);
            frameRoot = new JPanel(new BorderLayout());
            applyBorder(frameRoot);
            window.setContentPane(frameRoot);
        }

        private static void applyBorder(final JPanel panel) {
            final Color borderColor = UIManager.getColor(BORDER_COLOR_KEY);
            panel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderColor == null ? Color.GRAY : borderColor),
                    BorderFactory.createEmptyBorder(
                            CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING)));
        }

        private static Dimension clampSize(final JComponent button, final Dimension preferred) {
            final GraphicsConfiguration screen = button.getGraphicsConfiguration();
            if (screen == null) {
                return new Dimension(preferred);
            }
            final Rectangle bounds = screen.getBounds();
            final Insets insets = button.getToolkit().getScreenInsets(screen);
            final int maxWidth = Math.max(DEFAULT_WIDTH, bounds.width - insets.left - insets.right - ANCHOR_GAP * 2);
            final int maxHeight = Math.max(DEFAULT_HEIGHT, bounds.height - insets.top - insets.bottom - ANCHOR_GAP * 2);
            return new Dimension(Math.min(preferred.width, maxWidth), Math.min(preferred.height, maxHeight));
        }

        private static void positionBesideAnchor(
                final JDialog dialog, final FlyoutAnchor anchor, final Dimension size) {
            final JComponent button = anchor.component();
            if (!button.isShowing()) {
                return;
            }
            final Point point = button.getLocationOnScreen();
            final GraphicsConfiguration screen = button.getGraphicsConfiguration();
            if (screen == null) {
                dialog.setLocation(point.x - size.width - ANCHOR_GAP, point.y);
                return;
            }
            final Rectangle bounds = screen.getBounds();
            final Insets insets = button.getToolkit().getScreenInsets(screen);
            final int firstX = bounds.x + insets.left;
            final int lastX = bounds.x + bounds.width - insets.right - size.width;
            final int leftX = point.x - size.width - ANCHOR_GAP;
            final int rightX = point.x + button.getWidth() + ANCHOR_GAP;
            final boolean openLeft =
                    anchor.opensLeft() ? leftX >= firstX || rightX > lastX : rightX > lastX && leftX >= firstX;
            dialog.setLocation(
                    Math.max(firstX, Math.min(openLeft ? leftX : rightX, lastX)),
                    Math.max(
                            bounds.y + insets.top,
                            Math.min(point.y, bounds.y + bounds.height - insets.bottom - size.height)));
        }
    }
}
