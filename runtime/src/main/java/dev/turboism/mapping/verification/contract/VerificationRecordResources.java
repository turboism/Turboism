package dev.turboism.mapping.verification.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads raw static verification record JSON bytes from classpath resources or the test override
 * directory.
 */
public final class VerificationRecordResources {

    private static final String TEST_VERIFICATION_DIR_PROPERTY = "turboism.test.verificationDir";

    private VerificationRecordResources() {}

    /**
     * Reads a verification record from classpath resources, falling back to the test verification
     * directory property or local workspace path when not bundled on the classpath.
     *
     * @param resourcePath classpath resource path
     * @param fileName verification record file name
     * @return raw record bytes, or {@code null} when unavailable
     */
    public static byte[] readBytes(final String resourcePath, final String fileName) {
        final ClassLoader loader = VerificationRecordResources.class.getClassLoader();
        try (InputStream stream = loader != null
                ? loader.getResourceAsStream(resourcePath)
                : ClassLoader.getSystemResourceAsStream(resourcePath)) {
            if (stream != null) {
                return stream.readAllBytes();
            }
        } catch (IOException ignored) {
            return null;
        }
        final String testDir = System.getProperty(TEST_VERIFICATION_DIR_PROPERTY);
        if (testDir != null && !testDir.isBlank()) {
            final Path path = Path.of(testDir, fileName);
            if (Files.isRegularFile(path)) {
                try {
                    return Files.readAllBytes(path);
                } catch (IOException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}
