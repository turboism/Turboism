package dev.turboism.ui.panel;

import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.Color;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.Window;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/** Owns a modeless panel beside its vertical-toolbar button. */
final class VerticalToolbarFlyout {
    private static final String PLACEMENT_PREFIX = "vertical-toolbar:";
    private static final String PLACEMENT_SEPARATOR = ":";
    private static final int PLACEMENT_PARTS = 2;
    private static final int WIDTH = 340;
    private static final int HEIGHT = 320;
    private static final int ANCHOR_GAP = 4;
    private static final int CONTENT_PADDING = 6;
    private static final String BORDER_COLOR_KEY = "Separator.foreground";

    private final JDialog window;

    VerticalToolbarFlyout(final FlyoutAnchor anchor, final String title, final JComponent content) {
        final JComponent button = anchor.component();
        final Window owner = SwingUtilities.getWindowAncestor(button);
        window = new JDialog(owner, title, ModalityType.MODELESS);
        window.setUndecorated(true);
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        final Color borderColor = UIManager.getColor(BORDER_COLOR_KEY);
        content.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor == null ? Color.GRAY : borderColor),
                BorderFactory.createEmptyBorder(CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING)));
        window.setContentPane(content);
        window.setSize(new Dimension(WIDTH, HEIGHT));

        final var point = button.getLocationOnScreen();
        final var screen = button.getGraphicsConfiguration();
        final var bounds = screen.getBounds();
        final var insets = button.getToolkit().getScreenInsets(screen);
        final int firstX = bounds.x + insets.left;
        final int lastX = bounds.x + bounds.width - insets.right - WIDTH;
        final int leftX = point.x - WIDTH - ANCHOR_GAP;
        final int rightX = point.x + button.getWidth() + ANCHOR_GAP;
        final boolean openLeft =
                anchor.opensLeft() ? leftX >= firstX || rightX > lastX : rightX > lastX && leftX >= firstX;
        window.setLocation(
                Math.max(firstX, Math.min(openLeft ? leftX : rightX, lastX)),
                Math.max(bounds.y + insets.top, Math.min(point.y, bounds.y + bounds.height - insets.bottom - HEIGHT)));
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
        window.setVisible(true);
        window.toFront();
    }

    void close() {
        window.dispose();
    }

    record Target(String toolbar, String button) {
        FlyoutAnchor requireAnchor(final String pluginId) {
            return VerifiedVerticalToolbarHostOperations.flyoutAnchor(pluginId, toolbar, button)
                    .orElseThrow(() -> new IllegalStateException("Vertical toolbar button is unavailable"));
        }
    }
}
