package dev.turboism.test.ui;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Opt-in JUnit 5 extension that cleans up leaked Swing/AWT windows and global keyboard focus state
 * after each test method.
 *
 * <p>Enable on individual Swing UI test classes or methods via {@link SwingUiTest} or {@code
 * @ExtendWith(SwingTestHygieneExtension.class)}. Keeping registration opt-in avoids disposing
 * windows created in {@code @BeforeAll} and shared across test methods in unrelated suites. In
 * headless environments, cleanup is a no-op.
 */
public final class SwingTestHygieneExtension implements AfterEachCallback {

    /** Creates a new Swing test hygiene extension instance. */
    public SwingTestHygieneExtension() {}

    @Override
    public void afterEach(final ExtensionContext context) {
        cleanup();
    }

    /**
     * Drains the EDT, clears global keyboard focus, and disposes every remaining displayable or
     * visible AWT/Swing {@link Window}.
     */
    public static void cleanup() {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        SwingSync.flushEdt();
        SwingSync.runOnEdt(() -> {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().clearGlobalFocusOwner();
            RuntimeException firstFailure = null;
            for (final Window window : Window.getWindows()) {
                try {
                    if (window.isVisible()) {
                        window.setVisible(false);
                    }
                    if (window.isDisplayable()) {
                        window.dispose();
                    }
                } catch (RuntimeException failure) {
                    if (firstFailure == null) {
                        firstFailure = failure;
                    } else {
                        firstFailure.addSuppressed(failure);
                    }
                }
            }
            KeyboardFocusManager.getCurrentKeyboardFocusManager().clearGlobalFocusOwner();
            if (firstFailure != null) {
                throw firstFailure;
            }
        });
        SwingSync.flushEdt();
    }
}
