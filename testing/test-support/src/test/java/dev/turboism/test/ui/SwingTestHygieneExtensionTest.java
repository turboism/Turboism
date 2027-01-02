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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
import org.junit.jupiter.api.TestMethodOrder;

@SwingUiTest(cleanup = SwingUiTest.CleanupScope.PER_CLASS)
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
class SwingTestHygieneExtensionTest {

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

    @Nested
    @SwingUiTest
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class OptInSwingUiTestSuite {

        private static final AtomicReference<JFrame> LEAKED_FRAME = new AtomicReference<>();

        @Test
        @Order(1)
        void intentionallyLeaksFrameForOptInAfterEachCleanup() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            final JFrame frame = SwingSync.callOnEdt(() -> {
                final JFrame created = new JFrame("HygieneOptInFrame");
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
        void optInExtensionDisposedFrameLeakedByPreviousTest() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            final JFrame previous = LEAKED_FRAME.getAndSet(null);
            assertTrue(previous != null, "previous test must have created a leaked frame");
            assertFalse(SwingSync.callOnEdt(previous::isDisplayable), "opt-in extension must dispose leaked frames");
            assertFalse(SwingSync.callOnEdt(previous::isVisible), "opt-in extension must hide leaked frames");
        }
    }

    @Nested
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class UnannotatedBeforeAllSharedWindowSuite {

        private static JFrame sharedFrame;

        @BeforeAll
        static void createSharedFrame() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            sharedFrame = SwingSync.callOnEdt(() -> {
                final JFrame created = new JFrame("BeforeAllSharedFrame");
                created.setSize(220, 140);
                created.setVisible(true);
                return created;
            });
            SwingSync.awaitWindowOpened(sharedFrame, SwingSync.DEFAULT_TIMEOUT);
        }

        @AfterAll
        static void disposeSharedFrame() {
            if (sharedFrame != null) {
                final JFrame toDispose = sharedFrame;
                sharedFrame = null;
                SwingSync.runOnEdt(toDispose::dispose);
            }
        }

        @Test
        @Order(1)
        void firstTestSeesSharedFrame() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            assertTrue(SwingSync.callOnEdt(sharedFrame::isDisplayable));
            assertTrue(SwingSync.callOnEdt(sharedFrame::isVisible));
        }

        @Test
        @Order(2)
        void secondTestStillSeesSharedFrameWithoutHygieneInterference() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            assertTrue(
                    SwingSync.callOnEdt(sharedFrame::isDisplayable),
                    "unannotated @BeforeAll shared window must remain displayable across tests");
            assertTrue(
                    SwingSync.callOnEdt(sharedFrame::isVisible),
                    "unannotated @BeforeAll shared window must remain visible across tests");
        }
    }

    private static final AtomicReference<JFrame> PER_CLASS_LEAKED_FRAME = new AtomicReference<>();

    @Nested
    @Order(1)
    @SwingUiTest(cleanup = SwingUiTest.CleanupScope.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    class PerClassCleanupSuite {

        private static JFrame sharedFrame;

        @BeforeAll
        static void createSharedFrame() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            sharedFrame = SwingSync.callOnEdt(() -> {
                final JFrame created = new JFrame("PerClassSharedFrame");
                created.setSize(220, 140);
                created.setVisible(true);
                return created;
            });
            SwingSync.awaitWindowOpened(sharedFrame, SwingSync.DEFAULT_TIMEOUT);
            PER_CLASS_LEAKED_FRAME.set(sharedFrame);
        }

        @Test
        @Order(1)
        void firstTestSeesSharedFrame() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            assertTrue(SwingSync.callOnEdt(sharedFrame::isDisplayable));
            assertTrue(SwingSync.callOnEdt(sharedFrame::isVisible));
        }

        @Test
        @Order(2)
        void secondTestStillSeesSharedFrameBeforeAfterAllCleanup() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            assertTrue(
                    SwingSync.callOnEdt(sharedFrame::isDisplayable),
                    "PER_CLASS shared window must remain displayable across test methods");
            assertTrue(
                    SwingSync.callOnEdt(sharedFrame::isVisible),
                    "PER_CLASS shared window must remain visible across test methods");
        }
    }

    @Nested
    @Order(2)
    class PerClassCleanupVerificationSuite {

        @Test
        void afterAllDisposedSharedFrameFromPerClassSuite() {
            if (GraphicsEnvironment.isHeadless()) {
                return;
            }
            final JFrame leaked = PER_CLASS_LEAKED_FRAME.getAndSet(null);
            assertTrue(leaked != null, "previous PER_CLASS suite must have created a shared frame");
            assertFalse(
                    SwingSync.callOnEdt(leaked::isDisplayable),
                    "PER_CLASS extension must dispose shared windows in afterAll");
            assertFalse(
                    SwingSync.callOnEdt(leaked::isVisible), "PER_CLASS extension must hide shared windows in afterAll");
        }
    }
}
