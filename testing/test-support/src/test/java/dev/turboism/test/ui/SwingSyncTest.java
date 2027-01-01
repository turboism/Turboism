package dev.turboism.test.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class SwingSyncTest {

    @Test
    void runOnEdtAndCallOnEdtExecuteOnEventDispatchThread() {
        final AtomicBoolean onEdt = new AtomicBoolean(false);
        SwingSync.runOnEdt(() -> onEdt.set(SwingUtilities.isEventDispatchThread()));
        assertTrue(onEdt.get());

        final Boolean calledOnEdt = SwingSync.callOnEdt(SwingUtilities::isEventDispatchThread);
        assertEquals(Boolean.TRUE, calledOnEdt);
        SwingSync.flushEdt();
    }

    @Test
    void eventDrivenWaitsObserveWindowOpenShowingResizeFocusAndClose() {
        if (GraphicsEnvironment.isHeadless()) {
            SwingSync.flushEdt();
            return;
        }
        final JFrame frame = SwingSync.callOnEdt(() -> {
            final JFrame created = new JFrame("SwingSyncTest");
            created.setSize(320, 200);
            created.setLocation(40, 40);
            return created;
        });
        final JPanel panel = SwingSync.callOnEdt(JPanel::new);
        final JButton button = SwingSync.callOnEdt(() -> new JButton("Focus Target"));
        try {
            SwingSync.runOnEdt(() -> {
                panel.add(button);
                frame.setContentPane(panel);
                frame.setVisible(true);
            });

            SwingSync.awaitWindowOpened(frame, SwingSync.DEFAULT_TIMEOUT);
            SwingSync.awaitShowing(button, SwingSync.DEFAULT_TIMEOUT);
            assertTrue(SwingSync.callOnEdt(frame::isShowing));
            assertTrue(SwingSync.callOnEdt(button::isShowing));

            SwingSync.awaitComponentResized(frame, () -> frame.setSize(420, 260), SwingSync.DEFAULT_TIMEOUT);
            assertEquals(420, SwingSync.callOnEdt(frame::getWidth));

            SwingSync.runOnEdt(() -> {
                frame.toFront();
                button.requestFocusInWindow();
            });
            SwingSync.awaitWindowActivated(frame, SwingSync.DEFAULT_TIMEOUT);
            SwingSync.awaitFocusOwner(button, SwingSync.DEFAULT_TIMEOUT);

            SwingSync.runOnEdt(frame::dispose);
            SwingSync.awaitWindowClosed(frame, SwingSync.DEFAULT_TIMEOUT);
            assertFalse(SwingSync.callOnEdt(frame::isDisplayable));
        } finally {
            SwingSync.runOnEdt(frame::dispose);
        }
    }

    @Test
    void awaitShowingFailsWhenCalledFromEdtOrWhenComponentNeverShows() {
        final JPanel detached = SwingSync.callOnEdt(JPanel::new);
        assertThrows(
                IllegalStateException.class,
                () -> SwingSync.runOnEdt(() -> SwingSync.awaitShowing(detached, Duration.ofMillis(50))));
        assertThrows(AssertionError.class, () -> SwingSync.awaitShowing(detached, Duration.ofMillis(25)));
    }
}
