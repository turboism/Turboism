package dev.turboism.test.ui;

import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.Optional;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

/**
 * JUnit 5 extension that cleans up leaked Swing/AWT windows and global keyboard focus state.
 *
 * <p>Enable on Swing UI test classes or methods via {@link SwingUiTest} or {@code
 * @ExtendWith(SwingTestHygieneExtension.class)}. By default ({@link
 * SwingUiTest.CleanupScope#PER_METHOD}), cleanup runs after each test method and again after the
 * test class completes. Suites that intentionally share a window created in {@code @BeforeAll} can
 * specify {@code @SwingUiTest(cleanup = SwingUiTest.CleanupScope.PER_CLASS)} so cleanup runs only
 * in {@code afterAll}. In headless environments, cleanup is a no-op.
 */
public final class SwingTestHygieneExtension implements AfterEachCallback, AfterAllCallback {

    /** Creates a new Swing test hygiene extension instance. */
    public SwingTestHygieneExtension() {}

    @Override
    public void afterEach(final ExtensionContext context) {
        if (resolveCleanupScope(context) == SwingUiTest.CleanupScope.PER_METHOD) {
            cleanup();
        }
    }

    @Override
    public void afterAll(final ExtensionContext context) {
        cleanup();
    }

    private static SwingUiTest.CleanupScope resolveCleanupScope(final ExtensionContext context) {
        if (context == null) {
            return SwingUiTest.CleanupScope.PER_METHOD;
        }
        final Optional<SwingUiTest> onMethod =
                context.getTestMethod().flatMap(method -> AnnotationSupport.findAnnotation(method, SwingUiTest.class));
        if (onMethod.isPresent()) {
            return onMethod.get().cleanup();
        }
        for (Class<?> candidate = context.getTestClass().orElse(null);
                candidate != null;
                candidate = candidate.getEnclosingClass()) {
            final Optional<SwingUiTest> onClass = AnnotationSupport.findAnnotation(candidate, SwingUiTest.class);
            if (onClass.isPresent()) {
                return onClass.get().cleanup();
            }
        }
        return SwingUiTest.CleanupScope.PER_METHOD;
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
