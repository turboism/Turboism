package dev.turboism.mapping.verification;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Resolves the reviewed Cubism Editor JAR archive directory for 21-JAR static verification tests.
 *
 * <p>Checks explicit Gradle/CI configuration ({@code turboism.cubismRefRoot}, {@code
 * turboism.test.cubismRefDir}, {@code TURBOISM_CUBISM_REF_ROOT}, {@code TURBOISM_CUBISM_REF})
 * before falling back to the historical local developer path.
 */
public final class ReviewedCubismArtifactRoots {

    private static final String ROOT_PROPERTY = "turboism.cubismRefRoot";
    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String ROOT_ENV = "TURBOISM_CUBISM_REF_ROOT";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";

    private ReviewedCubismArtifactRoots() {}

    /** Returns the configured reviewed-artifacts directory if present, otherwise {@code fallback}. */
    public static Path resolveOrDefault(final Path fallback) {
        for (final String candidate : new String[] {
            System.getProperty(ROOT_PROPERTY),
            System.getProperty(REF_DIR_PROPERTY),
            System.getenv(ROOT_ENV),
            System.getenv(REF_ENV),
        }) {
            if (candidate != null && !candidate.isBlank()) {
                final Path path = Path.of(candidate.trim()).toAbsolutePath().normalize();
                if (Files.isDirectory(path)) {
                    return path;
                }
            }
        }
        return fallback;
    }
}
