package dev.turboism.test.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SwingTestHygieneExtensionTest {

    private static final AtomicReference<JFrame> LEAKED_FRAME = new AtomicReference<>();

    @Test
    void cleanupDisposesRemainingWindowsAndClearsGlobalFocusOwner() {
        if (GraphicsEnvironment.isHeadless()) {
            SwingTestHygieneExtension.cleanup();
            return;
        }
        final JFrame frame = SwingSync.callOnEdt(() -> {
            final JFrame created = new JFrame("HygieneDirectFrame");
            created.setSize(240, 160);
            created.add(new JButton("OK"));
            created.setVisible(true);
            return created;
        });
        final JDialog dialog = SwingSync.callOnEdt(() -> {
            final JDialog created = new JDialog(frame, "HygieneDirectDialog", false);
            created.setSize(180, 120);
            created.setVisible(true);
            return created;
        });
        SwingSync.awaitWindowOpened(frame, SwingSync.DEFAULT_TIMEOUT);
        SwingSync.awaitWindowOpened(dialog, SwingSync.DEFAULT_TIMEOUT);
        assertTrue(SwingSync.callOnEdt(frame::isDisplayable));
        assertTrue(SwingSync.callOnEdt(dialog::isDisplayable));

        SwingTestHygieneExtension.cleanup();

        assertFalse(SwingSync.callOnEdt(frame::isDisplayable));
        assertFalse(SwingSync.callOnEdt(frame::isVisible));
        assertFalse(SwingSync.callOnEdt(dialog::isDisplayable));
        assertFalse(SwingSync.callOnEdt(dialog::isVisible));
        assertNull(SwingSync.callOnEdt(
                () -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()));
    }

    @Test
    @Order(1)
    void intentionallyLeaksFrameForAutodetectedAfterEachCleanup() {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final JFrame frame = SwingSync.callOnEdt(() -> {
            final JFrame created = new JFrame("HygieneAutodetectFrame");
            created.setSize(200, 140);
            created.setVisible(true);
            return created;
        });
        SwingSync.awaitWindowOpened(frame, SwingSync.DEFAULT_TIMEOUT);
        assertTrue(SwingSync.callOnEdt(frame::isDisplayable));
        LEAKED_FRAME.set(frame);
    }

    @Test
    @Order(2)
    void autodetectedExtensionDisposedFrameLeakedByPreviousTest() {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final JFrame previous = LEAKED_FRAME.getAndSet(null);
        assertTrue(previous != null, "previous test must have created a leaked frame");
        assertFalse(SwingSync.callOnEdt(previous::isDisplayable), "autodetected extension must dispose leaked frames");
        assertFalse(SwingSync.callOnEdt(previous::isVisible), "autodetected extension must hide leaked frames");
    }
}
