package dev.turboism.distribution;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import dev.turboism.core.io.Sha256;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Filesystem-backed {@link FrameworkPackageInspector} for framework packages held on local disk.
 *
 * <p>Inspection copies the package into a private temporary snapshot (owner-only permissions where
 * the platform supports them) and works exclusively from that copy, so a concurrently mutated source
 * file cannot change what was validated. The source file's attributes are re-checked after hashing
 * and again after archive inspection; any change rejects the package. Packages larger than
 * {@code ArchivePolicy.PACKAGE_MAX} are rejected before being read. The snapshot is always deleted.
 */
public final class LocalFrameworkPackageInspector implements FrameworkPackageInspector {
    private static final StrictZipArchive.Limits ARCHIVE_LIMITS = new StrictZipArchive.Limits(
            ArchivePolicy.PACKAGE_MAX,
            ArchivePolicy.ENTRY_MAX,
            ArchivePolicy.TOTAL_MAX,
            ArchivePolicy.ENTRIES_MAX,
            ArchivePolicy.RATIO_MAX);
    private static final ArchivePathPolicy ARCHIVE_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(String name, boolean directory) throws ArchiveStructureException {
            try {
                ArchivePolicy.safeRelative(name, "ARCHIVE_PATH_UNSAFE", name);
            } catch (DistributionValidationException exception) {
                throw new ArchiveStructureException(exception.code(), exception.getMessage(), exception.problemPath());
            }
        }

        @Override
        public void validateCollisions(List<String> names) throws ArchiveStructureException {
            Set<String> folded = new HashSet<>();
            for (String name : names) {
                if (!folded.add(name.toLowerCase(Locale.ROOT))) {
                    throw new ArchiveStructureException(
                            "ARCHIVE_PATH_COLLISION", "Duplicate or path-identity-colliding archive path", name);
                }
            }
            String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", "Duplicate or path-identity-colliding archive path", collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };
    private final PackageAccess access;

    /** Creates a new {@code LocalFrameworkPackageInspector} instance. */
    public LocalFrameworkPackageInspector() {
        this(PackageAccess.FILE_SYSTEM);
    }

    LocalFrameworkPackageInspector(PackageAccess access) {
        this.access = Objects.requireNonNull(access, "access");
    }

    @Override
    public Result inspect(Path packagePath) {
        Objects.requireNonNull(packagePath, "packagePath");
        Path privateSnapshot = null;
        try {
            BasicFileAttributes initial = access.attributes(packagePath);
            ArchivePolicy.validatePackagePath(packagePath, initial);
            if (initial.size() > ArchivePolicy.PACKAGE_MAX) {
                throw ArchivePolicy.problem("PACKAGE_TOO_LARGE", "Package exceeds 64 MiB", packagePath.toString());
            }
            byte[] bytes = readBounded(packagePath);
            access.afterInitialHash(packagePath);
            requireUnchangedAttributes(packagePath, initial);
            privateSnapshot = createPrivateSnapshot(bytes);
            Snapshot snapshot = new Snapshot(initial, sha256(privateSnapshot), bytes.length);
            FrameworkInstallPlan plan = inspectArchive(privateSnapshot, snapshot);
            access.afterInspection(packagePath);
            requireUnchangedAttributes(packagePath, initial);
            return new Accepted(plan);
        } catch (DistributionValidationException exception) {
            return rejected(exception.code(), exception.getMessage(), exception.problemPath());
        } catch (ArchiveStructureException exception) {
            return rejected(exception.code(), exception.getMessage(), exception.problemPath());
        } catch (IOException exception) {
            return rejected(DistributionErrors.PACKAGE_IO, "Package I/O failed", packagePath.toString());
        } catch (Exception exception) {
            return rejected("PACKAGE_INVALID", "Package validation failed", packagePath.toString());
        } finally {
            if (privateSnapshot != null) {
                try {
                    Files.deleteIfExists(privateSnapshot);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private byte[] readBounded(Path path) throws Exception {
        try (InputStream input = access.open(path)) {
            byte[] bytes = dev.turboism.sdk.io.BoundedInput.readNBytes(
                    input,
                    ArchivePolicy.PACKAGE_MAX,
                    () -> ArchivePolicy.problem("PACKAGE_TOO_LARGE", "Package exceeds 64 MiB", path.toString()));
            return bytes;
        }
    }

    private static Path createPrivateSnapshot(byte[] bytes) throws IOException {
        Path path;
        try {
            path = Files.createTempFile(
                    "turboism-package-inspection-",
                    ".zip",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException exception) {
            path = Files.createTempFile("turboism-package-inspection-", ".zip");
        }
        boolean complete = false;
        try {
            Files.write(path, bytes);
            complete = true;
            return path;
        } finally {
            if (!complete) Files.deleteIfExists(path);
        }
    }

    private FrameworkInstallPlan inspectArchive(Path snapshotPath, Snapshot snapshot) throws Exception {
        try (StrictZipArchive archive = StrictZipArchive.open(snapshotPath, ARCHIVE_LIMITS, ARCHIVE_POLICY)) {
            JsonNode manifest = manifest(archive);
            List<PlannedFile> files = new ArtifactInspector(archive).inspect(manifest);
            PackageIdentity identity = identity(snapshot, manifest);
            return new FrameworkInstallPlan(
                    identity, files, FrameworkInstallPlan.Requirement.PREFLIGHT_REVALIDATION_REQUIRED);
        }
    }

    private static PackageIdentity identity(Snapshot snapshot, JsonNode manifest) {
        return new PackageIdentity(
                snapshot.hash(),
                snapshot.size(),
                manifest.path("id").textValue(),
                manifest.path("version").textValue(),
                manifest.path("apiVersion").textValue(),
                manifest.path("javaVersion").intValue());
    }

    private void requireUnchangedAttributes(Path path, BasicFileAttributes initial) throws Exception {
        BasicFileAttributes current = access.attributes(path);
        if (initial.size() != current.size()
                || !initial.lastModifiedTime().equals(current.lastModifiedTime())
                || !Objects.equals(initial.fileKey(), current.fileKey())) {
            throw ArchivePolicy.problem(
                    DistributionErrors.PACKAGE_CHANGED, "Package changed during inspection", path.toString());
        }
    }

    private static String sha256(Path path) throws Exception {
        return Sha256.hex(path, LinkOption.NOFOLLOW_LINKS);
    }

    private static JsonNode manifest(StrictZipArchive archive) throws Exception {
        StrictZipArchive.Entry entry = archive.entry(ManifestReader.NAME);
        if (entry == null || entry.directory()) {
            throw ArchivePolicy.problem("MANIFEST_MISSING", "Missing framework package manifest", ManifestReader.NAME);
        }
        JsonNode manifest;
        try (InputStream input = archive.stream(entry)) {
            manifest = ManifestReader.read(input);
        }
        archive.consume(entry, null);
        return manifest;
    }

    private static Rejected rejected(String code, String message, String path) {
        return new Rejected(List.of(new DistributionProblem(code, message, path)));
    }

    private record Snapshot(BasicFileAttributes attributes, String hash, long size) {}
}
