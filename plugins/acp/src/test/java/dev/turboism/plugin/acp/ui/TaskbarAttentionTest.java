package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.acp.ui.theme.TaskbarAttention;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

@SwingUiTest
class TaskbarAttentionTest {

    private static final int ICON_SIZE = 32;
    private static final Color BASE_COLOR = new Color(0x203040);
    private static final Color ACCENT_COLOR = new Color(0xD02020);

    @Test
    void alertIconKeepsSizeAndBadgesTheCorner() {
        final BufferedImage base = solid(ICON_SIZE);
        final BufferedImage alert = (BufferedImage) TaskbarAttention.alertIcon(base, ACCENT_COLOR, Color.WHITE);
        assertEquals(base.getWidth(), alert.getWidth());
        assertEquals(base.getHeight(), alert.getHeight());
        assertEquals(base.getRGB(0, ICON_SIZE - 1), alert.getRGB(0, ICON_SIZE - 1));
        assertTrue(containsColor(alert, ACCENT_COLOR.getRGB()), "Alert icon must carry the accent badge");
    }

    @Test
    void requestAppliesStaticAlertIconAndRestoresOnActivationOrStop() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(() -> {
            final AtomicLong clock = new AtomicLong(1_000_000_000L);
            final JFrame frame = new JFrame("attention");
            final TaskbarAttention attention = new TaskbarAttention(clock::get);
            final BufferedImage base = solid(ICON_SIZE);
            try {
                frame.setIconImage(base);
                attention.request(frame);
                assertTrue(attention.isFlashing());
                assertNotSame(base, frame.getIconImage(), "Request must show the static alert icon");

                // Activation within the grace window keeps the badge active.
                clock.addAndGet(100_000_000L);
                for (var listener : frame.getWindowListeners()) {
                    listener.windowActivated(new WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED));
                }
                assertTrue(attention.isFlashing());
                assertNotSame(base, frame.getIconImage());

                // Activation after the grace window clears attention and restores the base icon.
                clock.addAndGet(300_000_000L);
                for (var listener : frame.getWindowListeners()) {
                    listener.windowActivated(new WindowEvent(frame, WindowEvent.WINDOW_ACTIVATED));
                }
                assertFalse(attention.isFlashing());
                assertSame(base, frame.getIconImage(), "Window activation must restore the untouched icon");

                // Closing the window also restores the base icon.
                attention.request(frame);
                assertTrue(attention.isFlashing());
                assertNotSame(base, frame.getIconImage());
                for (var listener : frame.getWindowListeners()) {
                    listener.windowClosing(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                }
                assertFalse(attention.isFlashing());
                assertSame(base, frame.getIconImage(), "Window closing must restore the untouched icon");

                // Explicit stop restores the base icon.
                attention.request(frame);
                assertTrue(attention.isFlashing());
                attention.stop();
                assertFalse(attention.isFlashing());
                assertSame(base, frame.getIconImage(), "Stopping must restore the untouched icon");
            } finally {
                frame.dispose();
            }
        });
    }

    private static BufferedImage solid(final int size) {
        final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(BASE_COLOR);
            graphics.fillRect(0, 0, size, size);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static boolean containsColor(final Image image, final int rgb) {
        final BufferedImage buffer =
                new BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = buffer.createGraphics();
        try {
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        for (int y = 0; y < buffer.getHeight(); y++) {
            for (int x = 0; x < buffer.getWidth(); x++) {
                if (buffer.getRGB(x, y) == rgb) return true;
            }
        }
        return false;
    }
}
