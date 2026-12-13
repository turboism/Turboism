package dev.turboism.distribution;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.version.VersionRange;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.Objects;

/** Safely inspects and stages a plugin JAR selected directly from local disk. */
public final class LocalPluginJarPreparer {
    private static final int COPY_BUFFER_BYTES = 64 * 1024;
    private static final String JAR_SUFFIX = ".jar";

    private final PackageAccess access;

    /** Creates a preparer backed by the local filesystem. */
    public LocalPluginJarPreparer() {
        this(PackageAccess.FILE_SYSTEM);
    }

    LocalPluginJarPreparer(final PackageAccess access) {
        this.access = Objects.requireNonNull(access, "access");
    }

    /**
     * Snapshots, strictly validates, and publishes a private staged copy of a direct plugin JAR.
     *
     * @param jarPath directly selected plugin JAR
     * @param stagingDirectory confined runtime-owned staging directory
     * @return prepared evidence or a stable rejection code; never throws
     */
    public Preparation prepare(final Path jarPath, final Path stagingDirectory) {
        Objects.requireNonNull(jarPath, "jarPath");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory");
        ConfinedStagingFiles.DeferredTarget deferred = null;
        try {
            final BasicFileAttributes initial = access.attributes(jarPath);
            ArchivePolicy.validatePackagePath(jarPath, initial);
            require(initial.size() <= PluginArchiveLimits.RAW_MAX, "PACKAGE_TOO_LARGE", jarPath.toString());

            deferred = ConfinedStagingFiles.createDeferred(stagingDirectory);
            final Digest observed = snapshot(jarPath, deferred.output());
            access.afterInitialHash(jarPath);
            unchanged(jarPath, initial);

            final PluginJarInspector.Inspected inspected =
                    new PluginJarInspector().inspect(deferred.temporary(), jarPath.toString());
            require(
                    strictApi(inspected.descriptor().turboismApi()),
                    "PLUGIN_META_BAD_VERSION_RANGE",
                    "META-INF/turboism/plugin.json");
            access.afterInspection(jarPath);
            unchanged(jarPath, initial);

            final String name = inspected.descriptor().id() + "-" + observed.sha256() + JAR_SUFFIX;
            final Path staged = deferred.publishAs(name);
            return new Prepared(new PreparedPluginJar(
                    inspected.descriptor(), inspected.descriptorSha256(), staged, observed.sha256(), observed.size()));
        } catch (DistributionValidationException rejected) {
            return new PreparationRejected(rejected.code());
        } catch (IOException rejected) {
            return new PreparationRejected(DistributionErrors.PACKAGE_IO);
        } catch (Exception rejected) {
            return new PreparationRejected("PLUGIN_STAGE_FAILED");
        } finally {
            if (deferred != null) {
                deferred.cleanup();
            }
        }
    }

    private Digest snapshot(final Path source, final OutputStream targetOutput) throws Exception {
        final MessageDigest digest = Sha256.digest();
        long size = 0L;
        final byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (InputStream input = access.open(source);
                OutputStream output = targetOutput) {
            for (int read; (read = input.read(buffer)) >= 0; ) {
                if (read == 0) continue;
                require(size <= PluginArchiveLimits.RAW_MAX - read, "PACKAGE_TOO_LARGE", source.toString());
                size += read;
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
        }
        return new Digest(Sha256.hex(digest), size);
    }

    private void unchanged(final Path path, final BasicFileAttributes initial) throws Exception {
        final BasicFileAttributes current = access.attributes(path);
        require(
                current.isRegularFile()
                        && initial.size() == current.size()
                        && initial.lastModifiedTime().equals(current.lastModifiedTime())
                        && Objects.equals(initial.fileKey(), current.fileKey()),
                DistributionErrors.PACKAGE_CHANGED,
                path.toString());
    }

    private static boolean strictApi(final String value) {
        return VersionRange.isValid(value);
    }

    private static void require(final boolean valid, final String code, final String path) throws Exception {
        if (!valid) throw ArchivePolicy.problem(code, "Invalid plugin JAR", path);
    }

    /** Result of direct plugin-JAR preparation. */
    public sealed interface Preparation permits Prepared, PreparationRejected {}

    /** Successfully validated and staged plugin JAR. */
    public record Prepared(PreparedPluginJar value) implements Preparation {
        /** Requires prepared evidence. */
        public Prepared {
            value = Objects.requireNonNull(value, "value");
        }
    }

    /** Safely rejected plugin JAR. */
    public record PreparationRejected(String code) implements Preparation {
        /** Requires a stable non-blank rejection code. */
        public PreparationRejected {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
        }
    }

    private record Digest(String sha256, long size) {}
}
