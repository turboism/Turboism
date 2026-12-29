package dev.turboism.mapping.verification;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;

/**
 * Marks a host-artifact test class or test method that requires external Cubism {@code app/lib}
 * third-party JARs (such as {@code jogl-all.jar}, {@code jdom}, {@code log4j}, or full
 * {@code kotlin-stdlib} host linkage) or non-standard local evidence fixtures outside the pure
 * 21-JAR archive.
 *
 * <p>Tests carrying this meta-annotation are tagged {@code "host-app-lib"} and excluded from the
 * pure 21-JAR {@code reviewedCubismArtifactTest} CI lane while remaining explicitly accounted for
 * by the offline {@code checkReviewedArtifactTestWiring} audit gate.</p>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Tag("host-app-lib")
public @interface HostAppLibArtifactTest {

    /**
     * Explains why this test cannot execute in the pure 21-JAR archive environment without
     * external Cubism {@code app/lib} or local fixtures.
     *
     * @return non-blank dependency justification
     */
    String reason();
}
