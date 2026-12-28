package dev.turboism.distribution;

import dev.turboism.core.io.Sha256;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Objects;
import java.util.Optional;

/** Revalidates a staged JAR against the immutable strict inspection plan before publication. */
public final class PluginJarPreflight {
    private static final String INVALID_ARCHIVE_CODE = "ARTIFACT_JAR_INVALID";
    private static final String INVALID_ARCHIVE_MESSAGE = "Invalid plugin JAR";

    /**
     * Structured inspection failure reported by {@link #inspectContent(Path, String)}.
     *
     * @param code the code
     * @param message the message
     * @param path the path
     */
    public record InspectionFailure(String code, String message, String path) {}

    private PluginJarPreflight() {}

    /**
     * Validates archive structure, descriptor contract, and content contamination rules for a JAR.
     *
     * @param jar path to the plugin JAR to inspect
     * @param logicalPath logical archive path reported in diagnostics
     * @return first inspection failure, or empty when the package passes strict inspection
     */
    public static Optional<InspectionFailure> inspectContent(final Path jar, final String logicalPath) {
        Objects.requireNonNull(jar, "jar");
        Objects.requireNonNull(logicalPath, "logicalPath");
        try {
            new PluginJarInspector().inspect(jar, logicalPath);
            return Optional.empty();
        } catch (DistributionValidationException rejected) {
            return Optional.of(new InspectionFailure(rejected.code(), rejected.getMessage(), rejected.problemPath()));
        } catch (Exception failure) {
            final String message = failure.getMessage() == null ? INVALID_ARCHIVE_MESSAGE : failure.getMessage();
            return Optional.of(new InspectionFailure(INVALID_ARCHIVE_CODE, message, logicalPath));
        }
    }

    /**
     * Re-reads a staged JAR from disk and checks it still matches what inspection recorded.
     *
     * <p>Verifies, in order: the path is a regular file and not a symbolic link (resolved with
     * {@link java.nio.file.LinkOption#NOFOLLOW_LINKS}), its length and SHA-256 equal the expected
     * values, and re-inspecting it yields the same descriptor hash, plugin id, and version. This
     * closes the window between inspection and publication in which the staged file could have been
     * swapped.
     *
     * <p>Never throws: any I/O or inspection failure is treated as a mismatch.
     *
     * @param jar path to the staged JAR to revalidate
     * @param pluginId plugin id the descriptor must declare
     * @param version plugin version the descriptor must declare
     * @param descriptorSha256 expected SHA-256 of the descriptor bytes inside the JAR
     * @param jarSha256 expected SHA-256 of the whole JAR file
     * @param jarSize expected byte length of the JAR file
     * @return {@code true} only if every check passes; {@code false} on any mismatch or failure
     */
    public static boolean matches(
            final Path jar,
            final String pluginId,
            final String version,
            final String descriptorSha256,
            final String jarSha256,
            final long jarSize) {
        try {
            if (!Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(jar)) return false;
            final Digest identity = digest(jar);
            if (identity.size() != jarSize || !identity.sha256().equals(jarSha256)) return false;
            final PluginJarInspector.Inspected actual = new PluginJarInspector().inspect(jar, "plugin/plugin.jar");
            return actual.descriptorSha256().equals(descriptorSha256)
                    && actual.descriptor().id().equals(pluginId)
                    && actual.descriptor().version().equals(version);
        } catch (Exception failure) {
            return false;
        }
    }

    private static Digest digest(final Path path) throws Exception {
        final MessageDigest digest = Sha256.digest();
        long size = 0;
        try (FileChannel input =
                FileChannel.open(path, java.nio.file.StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            final ByteBuffer buffer = ByteBuffer.allocateDirect(64 * 1024);
            for (int read; (read = input.read(buffer)) >= 0; ) {
                if (read == 0) continue;
                size += read;
                buffer.flip();
                digest.update(buffer);
                buffer.clear();
            }
        }
        return new Digest(size, Sha256.hex(digest));
    }

    private record Digest(long size, String sha256) {}
}
