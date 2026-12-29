package dev.turboism.mapping.verification;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;

/**
 * Marks a test class or test method as a pure 21-JAR static verification test against reviewed
 * Cubism Editor JARs ({@code 5.0.00} through {@code 5.3.05}) without requiring external Cubism
 * {@code app/lib} third-party dependencies.
 *
 * <p>Tests carrying this meta-annotation are automatically discovered and executed by
 * {@code :runtime:reviewedCubismArtifactTest}, {@code :bootstrap:reviewedCubismArtifactTest}, and
 * the aggregate {@code verifyReviewedCubismArtifacts} task via JUnit 5 tag
 * {@code "reviewed-21jar"}.</p>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag("reviewed-21jar")
public @interface ReviewedCubismArtifactTest {}
