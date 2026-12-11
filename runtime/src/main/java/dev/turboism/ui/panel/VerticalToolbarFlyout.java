package dev.turboism.ui.panel;

import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Optional;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** Owns a modeless panel beside its vertical-toolbar button. */
final class VerticalToolbarFlyout {
    private static final String PLACEMENT_PREFIX = "vertical-toolbar:";
    private static final String PLACEMENT_SEPARATOR = ":";
    private static final int PLACEMENT_PARTS = 2;
    private static final int WIDTH = 340;
    private static final int HEIGHT = 320;
    private static final int ANCHOR_GAP = 4;

    private final JDialog window;

    VerticalToolbarFlyout(final FlyoutAnchor anchor, final String title, final JComponent content) {
        final JComponent button = anchor.component();
        final Window owner = SwingUtilities.getWindowAncestor(button);
        window = new JDialog(owner, title, ModalityType.MODELESS);
        window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        window.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                anchor.toggle().run();
            }
        });
        window.getRootPane()
                .registerKeyboardAction(
                        ignored -> anchor.toggle().run(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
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
