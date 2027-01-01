package dev.turboism.test.ui;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Opt-in meta-annotation for JUnit 5 Swing/AWT UI test classes or methods.
 *
 * <p>Applies the {@value #TAG} JUnit tag and registers {@link SwingTestHygieneExtension} so leaked
 * windows and keyboard focus state are cleaned up after each test method without affecting suites
 * that intentionally create and reuse shared windows in {@code @BeforeAll}.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag(SwingUiTest.TAG)
@ExtendWith(SwingTestHygieneExtension.class)
public @interface SwingUiTest {

    /** JUnit 5 tag applied to opt-in Swing/AWT UI tests. */
    String TAG = "swing-ui";
}
