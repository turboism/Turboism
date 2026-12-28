package dev.turboism.distribution;

import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.version.VersionRange;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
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

    /**
     * Performs a single strict inspection pass over a plugin JAR file, returning its parsed
     * descriptor, descriptor SHA-256, and Cubism version sidecar verdict without copying or
     * re-hashing the archive.
     *
     * @param jarPath plugin JAR file to inspect
     * @param logicalPath logical display path used for validation diagnostics
     * @return inspection result or a stable rejection code; never throws
     */
    public StagedInspection inspectForStaging(final Path jarPath, final String logicalPath) {
        Objects.requireNonNull(jarPath, "jarPath");
        Objects.requireNonNull(logicalPath, "logicalPath");
        try {
            final BasicFileAttributes attrs = access.attributes(jarPath);
            ArchivePolicy.validatePackagePath(jarPath, attrs);
            require(attrs.size() <= PluginArchiveLimits.RAW_MAX, "PACKAGE_TOO_LARGE", jarPath.toString());
            final PluginJarInspector.Inspected inspected = new PluginJarInspector().inspect(jarPath, logicalPath);
            return new StagedInspectionPassed(
                    inspected.descriptor(), inspected.descriptorSha256(), inspected.cubismSidecar());
        } catch (DistributionValidationException rejected) {
            return new StagedInspectionRejected(rejected.code());
        } catch (IOException rejected) {
            return new StagedInspectionRejected(DistributionErrors.PACKAGE_IO);
        } catch (Exception rejected) {
            return new StagedInspectionRejected("PLUGIN_STAGE_FAILED");
        }
    }

    /**
     * Atomically publishes an already hash-verified and strictly inspected temporary JAR inside a
     * confined staging directory without copying, re-hashing, or re-scanning the archive.
     *
     * <p>If {@code tempJarPath} is not a direct child of {@code stagingDirectory}, this method
     * safely falls back to {@link #prepare(Path, Path)} to maintain staging directory confinement.
     * Symbolic links, non-regular files, and directory escapes are always rejected.</p>
     *
     * @param tempJarPath temporary JAR file already written and verified
     * @param stagingDirectory confined runtime-owned staging directory
     * @param inspected result from {@link #inspectForStaging(Path, String)}
     * @param verifiedSha256 lowercase 64-hex SHA-256 verified during download
     * @param verifiedSize exact byte size verified during download
     * @return prepared evidence or a stable rejection code; never throws
     */
    public Preparation publishVerifiedStaged(
            final Path tempJarPath,
            final Path stagingDirectory,
            final StagedInspectionPassed inspected,
            final String verifiedSha256,
            final long verifiedSize) {
        Objects.requireNonNull(tempJarPath, "tempJarPath");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory");
        Objects.requireNonNull(inspected, "inspected");
        Objects.requireNonNull(verifiedSha256, "verifiedSha256");
        try {
            if (!Sha256.isHex(verifiedSha256) || verifiedSize <= 0L || verifiedSize > PluginArchiveLimits.RAW_MAX) {
                return new PreparationRejected("PLUGIN_STAGE_FAILED");
            }
            require(
                    strictApi(inspected.descriptor().turboismApi()),
                    "PLUGIN_META_BAD_VERSION_RANGE",
                    "META-INF/turboism/plugin.json");
            final BasicFileAttributes attrs = access.attributes(tempJarPath);
            ArchivePolicy.validatePackagePath(tempJarPath, attrs);
            require(attrs.size() == verifiedSize, DistributionErrors.PACKAGE_CHANGED, tempJarPath.toString());

            final Path normalizedStaging = ConfinedPaths.normalize(stagingDirectory);
            final Path normalizedTemp = ConfinedPaths.normalize(tempJarPath);
            if (!normalizedStaging.equals(normalizedTemp.getParent())) {
                return prepare(tempJarPath, stagingDirectory);
            }

            Files.createDirectories(normalizedStaging);
            final ConfinedPaths.ParentIdentity identity =
                    ConfinedPaths.captureDirectory(normalizedStaging, ConfinedPaths.SYSTEM_PROBE);
            final String name = inspected.descriptor().id() + "-" + verifiedSha256 + JAR_SUFFIX;
            final Path target = normalizedStaging.resolve(name).normalize();
            if (!normalizedStaging.equals(target.getParent())) {
                throw new IOException("staging target escaped");
            }
            DurableFile.at(target)
                    .guardedBy(ConfinedPaths.publishGuard(identity))
                    .adoptKeepingSource(normalizedTemp);
            return new Prepared(new PreparedPluginJar(
                    inspected.descriptor(), inspected.descriptorSha256(), target, verifiedSha256, verifiedSize));
        } catch (DistributionValidationException rejected) {
            return new PreparationRejected(rejected.code());
        } catch (IOException rejected) {
            return new PreparationRejected(DistributionErrors.PACKAGE_IO);
        } catch (Exception rejected) {
            return new PreparationRejected("PLUGIN_STAGE_FAILED");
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

    /**
     * Successfully validated and staged plugin JAR.
     *
     * @param value the value
     */
    public record Prepared(PreparedPluginJar value) implements Preparation {
        /**
         * Requires prepared evidence.
         *
         * @param value the value
         */
        public Prepared {
            value = Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Safely rejected plugin JAR.
     *
     * @param code the code
     */
    public record PreparationRejected(String code) implements Preparation {
        /**
         * Requires a stable non-blank rejection code.
         *
         * @param code the code
         */
        public PreparationRejected {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
        }
    }

    /** Result of a single-pass JAR inspection prior to confined staging publication. */
    public sealed interface StagedInspection permits StagedInspectionPassed, StagedInspectionRejected {}

    /**
     * Successfully inspected plugin JAR metadata produced from a single archive scan.
     *
     * @param descriptor parsed plugin descriptor
     * @param descriptorSha256 lowercase hex SHA-256 of {@code META-INF/turboism/plugin.json}
     * @param cubismSidecar optional Cubism version sidecar verdict
     */
    public record StagedInspectionPassed(
            PluginDescriptor descriptor, String descriptorSha256, CubismVersionSidecar.Read cubismSidecar)
            implements StagedInspection {
        /**
         * Requires non-null inspection fields.
         *
         * @param descriptor parsed plugin descriptor
         * @param descriptorSha256 lowercase hex SHA-256 of {@code META-INF/turboism/plugin.json}
         * @param cubismSidecar optional Cubism version sidecar verdict
         */
        public StagedInspectionPassed {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            descriptorSha256 = Objects.requireNonNull(descriptorSha256, "descriptorSha256");
            cubismSidecar = Objects.requireNonNull(cubismSidecar, "cubismSidecar");
        }
    }

    /**
     * Safely rejected single-pass plugin JAR inspection.
     *
     * @param code stable non-blank rejection code
     */
    public record StagedInspectionRejected(String code) implements StagedInspection {
        /**
         * Requires a stable non-blank rejection code.
         *
         * @param code stable non-blank rejection code
         */
        public StagedInspectionRejected {
            if (code == null || code.isBlank()) throw new IllegalArgumentException("code must not be blank");
        }
    }

    private record Digest(String sha256, long size) {}
}
