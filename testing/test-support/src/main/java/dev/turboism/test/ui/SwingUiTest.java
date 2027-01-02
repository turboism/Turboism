package dev.turboism.test.ui;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Meta-annotation for JUnit 5 Swing/AWT UI test classes or methods.
 *
 * <p>Applies the {@value #TAG} JUnit tag so Gradle routes the suite into the serial X11/Swing lane,
 * and registers {@link SwingTestHygieneExtension} so leaked windows and keyboard focus state are
 * cleaned up according to {@link #cleanup()}.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag(SwingUiTest.TAG)
@ExtendWith(SwingTestHygieneExtension.class)
public @interface SwingUiTest {

    /** JUnit 5 tag applied to Swing/AWT UI tests. */
    String TAG = "swing-ui";

    /**
     * Controls when {@link SwingTestHygieneExtension} disposes open windows and clears global
     * keyboard focus.
     */
    enum CleanupScope {
        /** Cleans up leaked windows after every test method and again after the test class. */
        PER_METHOD,
        /**
         * Preserves windows across test methods (for suites that intentionally reuse a shared
         * {@code @BeforeAll} window) and disposes all remaining windows in {@code afterAll}.
         */
        PER_CLASS
    }

    /**
     * Configures whether window and focus hygiene runs after each test method or once after the
     * test class completes.
     *
     * @return configured cleanup scope, defaulting to {@link CleanupScope#PER_METHOD}
     */
    CleanupScope cleanup() default CleanupScope.PER_METHOD;
}
