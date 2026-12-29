package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.io.ConfinedPaths;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.script.host.PythonPluginManifestReader;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Safe ZIP validator, stager, installer, uninstaller, and metadata reader for full-lifecycle Python
 * plugins stored under {@code <turboism.home>/plugins/<plugin-dir>/}.
 */
final class PythonPluginZipInstaller {

    private static final long MAX_ZIP_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 2048;
    private static final double MAX_COMPRESSION_RATIO = 100.0;
    static final List<String> DISALLOWED_ARCHIVE_EXTENSIONS = List.of(".pyc", ".pyo", ".whl", ".egg");
    static final List<String> NATIVE_EXTENSION_SUFFIXES = List.of(".so", ".pyd", ".dll", ".dylib");
    private static final Pattern VERSIONED_SO_PATTERN = Pattern.compile("\\.so\\.\\d+(?:\\.\\d+)*$");
    private static final StrictZipArchive.Limits ARCHIVE_LIMITS = new StrictZipArchive.Limits(
            MAX_ZIP_BYTES, MAX_UNCOMPRESSED_BYTES, MAX_UNCOMPRESSED_BYTES, MAX_ENTRIES, MAX_COMPRESSION_RATIO);
    private static final ArchivePathPolicy ARCHIVE_PATH_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(value)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe ZIP entry path: " + name, name);
            }
            if (!directory) {
                final String lower = value.toLowerCase(Locale.ROOT);
                for (final String ext : DISALLOWED_ARCHIVE_EXTENSIONS) {
                    if (lower.endsWith(ext)) {
                        throw new ArchiveStructureException(
                                "ARCHIVE_DISALLOWED_EXTENSION",
                                "Disallowed archive extension in Python plugin ZIP: " + name,
                                name);
                    }
                }
                for (final String suffix : NATIVE_EXTENSION_SUFFIXES) {
                    if (lower.endsWith(suffix)) {
                        throw new ArchiveStructureException(
                                "ARCHIVE_NATIVE_BINARY_DISALLOWED",
                                "Disallowed native binary extension in Python plugin ZIP: " + name,
                                name);
                    }
                }
                if (VERSIONED_SO_PATTERN.matcher(lower).find()) {
                    throw new ArchiveStructureException(
                            "ARCHIVE_NATIVE_BINARY_DISALLOWED",
                            "Disallowed native binary extension in Python plugin ZIP: " + name,
                            name);
                }
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", "Conflicting ZIP entry path: " + collision, collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };
    private static final int COPY_BUFFER_BYTES = 8192;
    private static final String STAGING_PREFIX = ".py-staging-";
    private static final String ZIP_SUFFIX = ".zip";
    private static final List<String> README_CANDIDATES = List.of("README.md", "readme.md", "README.txt");
    private static final AtomicLong INSPECT_ZIP_COUNT = new AtomicLong();

    private PythonPluginZipInstaller() {}

    static long inspectZipCount() {
        return INSPECT_ZIP_COUNT.get();
    }

    static boolean isZipFile(final Path path) {
        return path != null
                && path.getFileName() != null
                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(ZIP_SUFFIX);
    }

    static boolean isPythonPluginDirectory(final Path path) {
        return path != null
                && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(path)
                && !path.getFileName().toString().startsWith(".")
                && Files.isRegularFile(
                        path.resolve(PythonPluginManifestReader.MANIFEST_FILE), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * Validates a Python plugin ZIP in memory without creating temporary directories or mutating
     * any live plugin directory. Enforces size, entry count, uncompressed byte bounds, ZIP-slip
     * safety, and manifest validity.
     */
    static InspectionResult inspectZip(final Path zipPath) {
        Objects.requireNonNull(zipPath, "zipPath");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normalizedZip)) {
            return InspectionResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        final Digest zipDigest;
        try {
            zipDigest = hashZipFile(normalizedZip);
        } catch (IOException failure) {
            return InspectionResult.rejected(
                    "PLUGIN_ZIP_EXTRACT_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to inspect Python plugin ZIP.");
        }
        return inspectZip(normalizedZip, zipDigest);
    }

    private static InspectionResult inspectZip(final Path normalizedZip, final Digest zipDigest) {
        INSPECT_ZIP_COUNT.incrementAndGet();
        if (zipDigest.size <= 0L || zipDigest.size > MAX_ZIP_BYTES) {
            return InspectionResult.rejected(
                    "PLUGIN_ZIP_TOO_LARGE", "Python plugin ZIP must be between 1 byte and 32 MiB.");
        }
        try (StrictZipArchive archive = StrictZipArchive.open(normalizedZip, ARCHIVE_LIMITS, ARCHIVE_PATH_POLICY)) {
            final ScannedZip scanned = scanZipInMemory(archive);
            final String descriptorSha256 = Sha256.hex(Sha256.bytes(scanned.manifestBytes()));
            final String sourceDescription =
                    normalizedZip + "!/" + scanned.rootPrefix() + PythonPluginManifestReader.MANIFEST_FILE;
            final PythonPluginManifestReader.ValidatedPythonManifest manifest =
                    PythonPluginManifestReader.validateInMemory(
                            scanned.manifestBytes(),
                            sourceDescription,
                            scanned.relativeFiles(),
                            scanned.relativeDirectories());
            final PluginDescriptor descriptor = manifest.descriptor();
            if (CorePluginManagement.CORE_PLUGIN_ID.equals(descriptor.id())) {
                return InspectionResult.rejected("PLUGIN_RESERVED_ID", "Python plugin cannot use reserved core ID.");
            }
            if (!descriptor.eventContracts().isEmpty()) {
                return InspectionResult.rejected(
                        "PLUGIN_CONTRACT_ARTIFACTS_REMOVED",
                        "Embedded public-event-contract artifacts were never shipped and are not supported.");
            }
            if (PluginJarContract.RETIRED_PLUGIN_IDS.contains(descriptor.id())) {
                return InspectionResult.rejected(
                        "PLUGIN_RETIRED_ID", "Plugin id " + descriptor.id() + " is retired and must not be installed.");
            }
            if (!VersionRange.isValid(descriptor.turboismApi())) {
                return InspectionResult.rejected(
                        "PLUGIN_META_BAD_VERSION_RANGE",
                        "Invalid turboismApi version range: " + descriptor.turboismApi());
            }
            final CubismVersionSidecar.Read cubismSidecar = evaluateSidecar(scanned, descriptor.id());
            return InspectionResult.valid(new ValidatedPythonZip(
                    descriptor,
                    manifest.requiresPython(),
                    descriptorSha256,
                    zipDigest.sha256,
                    zipDigest.size,
                    cubismSidecar));
        } catch (ArchiveStructureException invalid) {
            return InspectionResult.rejected("PYTHON_PLUGIN_ZIP_INVALID", archiveFailureMessage(invalid));
        } catch (IllegalArgumentException invalid) {
            return InspectionResult.rejected(
                    "PYTHON_PLUGIN_ZIP_INVALID",
                    invalid.getMessage() != null ? invalid.getMessage() : "Invalid Python plugin ZIP.");
        } catch (IOException failure) {
            return InspectionResult.rejected(
                    "PLUGIN_ZIP_EXTRACT_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to inspect Python plugin ZIP.");
        } catch (Exception failure) {
            return InspectionResult.rejected(
                    "PYTHON_PLUGIN_ZIP_INVALID",
                    failure.getMessage() != null ? failure.getMessage() : "Invalid Python plugin ZIP.");
        }
    }

    /**
     * Validates (including {@code python.requiresPython} against the configured CPython interpreter
     * for {@code turboismHome}) and stages a private copy of a Python plugin ZIP inside
     * {@code stagingDirectory} without mutating any live plugin directory.
     */
    static PreparationResult prepareZip(final Path zipPath, final Path stagingDirectory, final Path turboismHome) {
        Objects.requireNonNull(zipPath, "zipPath");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory");
        Objects.requireNonNull(turboismHome, "turboismHome");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        final Path normalizedStaging = stagingDirectory.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normalizedZip)) {
            return PreparationResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        Path tempCopy = null;
        try {
            Files.createDirectories(normalizedStaging);
            tempCopy = Files.createTempFile(normalizedStaging, STAGING_PREFIX, ZIP_SUFFIX);
            final Digest copied = copyAndHashZip(normalizedZip, tempCopy);
            if (copied.size <= 0L || copied.size > MAX_ZIP_BYTES) {
                return PreparationResult.rejected(
                        "PLUGIN_ZIP_TOO_LARGE", "Python plugin ZIP must be between 1 byte and 32 MiB.");
            }
            final InspectionResult inspected = inspectZip(tempCopy, copied);
            if (!inspected.valid() || inspected.value() == null) {
                return PreparationResult.rejected(inspected.code(), inspected.message());
            }
            final ValidatedPythonZip validated = inspected.value();
            final PythonInterpreterPreflight.CheckResult pyCheck =
                    PythonInterpreterPreflight.checkRequiresPython(turboismHome, validated.requiresPython());
            if (!pyCheck.compatible()) {
                return PreparationResult.rejected(pyCheck.code(), pyCheck.message());
            }
            final String fileName = sanitizeDirName(validated.descriptor().id()) + "-" + copied.sha256 + ZIP_SUFFIX;
            final Path stagedPath = normalizedStaging.resolve(fileName).normalize();
            if (!stagedPath.getParent().equals(normalizedStaging)) {
                return PreparationResult.rejected("PLUGIN_STAGE_REJECTED", "Unsafe staged filename.");
            }
            Files.move(tempCopy, stagedPath, StandardCopyOption.REPLACE_EXISTING);
            tempCopy = null;
            return PreparationResult.prepared(new PreparedPluginJar(
                    validated.descriptor(),
                    validated.descriptorSha256(),
                    stagedPath,
                    copied.sha256,
                    copied.size,
                    PreparedPluginJar.ArtifactType.PYTHON_ZIP));
        } catch (IOException failure) {
            return PreparationResult.rejected(
                    "PLUGIN_STAGE_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to stage Python plugin ZIP.");
        } finally {
            if (tempCopy != null) {
                try {
                    Files.deleteIfExists(tempCopy);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
        }
    }

    /**
     * Stages an already inspected and preflight-verified Python plugin ZIP by atomically moving it
     * within {@code stagingDirectory}, avoiding a redundant copy, full-archive SHA-256 pass,
     * {@link StrictZipArchive} re-scan, and duplicate {@link PythonInterpreterPreflight} check.
     *
     * <p>If {@code tempZip} is not a direct child of {@code stagingDirectory}, falls back to the
     * full isolated copy path {@link #prepareZip(Path, Path, Path)} to preserve directory
     * confinement. Symbolic links, non-regular files, and SHA-256 or size mismatches are rejected.</p>
     */
    static PreparationResult stageValidatedZip(
            final Path tempZip,
            final Path stagingDirectory,
            final ValidatedPythonZip validated,
            final String expectedSha256,
            final Path turboismHome) {
        Objects.requireNonNull(tempZip, "tempZip");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory");
        Objects.requireNonNull(validated, "validated");
        Objects.requireNonNull(expectedSha256, "expectedSha256");
        Objects.requireNonNull(turboismHome, "turboismHome");
        if (validated.zipSize() <= 0L || validated.zipSize() > MAX_ZIP_BYTES) {
            return PreparationResult.rejected(
                    "PLUGIN_ZIP_TOO_LARGE", "Python plugin ZIP must be between 1 byte and 32 MiB.");
        }
        if (!Sha256.isHex(expectedSha256)
                || !Sha256.isHex(validated.zipSha256())
                || !MessageDigest.isEqual(
                        java.util.HexFormat.of().parseHex(expectedSha256),
                        java.util.HexFormat.of().parseHex(validated.zipSha256()))) {
            return PreparationResult.rejected("PLUGIN_STAGE_REJECTED", "Validated ZIP digest mismatch.");
        }
        final Path normalizedZip = ConfinedPaths.normalize(tempZip);
        final Path normalizedStaging = ConfinedPaths.normalize(stagingDirectory);
        final BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(normalizedZip, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException failure) {
            return PreparationResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        if (!attrs.isRegularFile() || attrs.isSymbolicLink() || attrs.isOther()) {
            return PreparationResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        if (attrs.size() != validated.zipSize()) {
            return PreparationResult.rejected("PLUGIN_STAGE_REJECTED", "Validated ZIP size changed before staging.");
        }
        if (!normalizedStaging.equals(normalizedZip.getParent())) {
            return prepareZip(tempZip, stagingDirectory, turboismHome);
        }
        try {
            Files.createDirectories(normalizedStaging);
            final ConfinedPaths.ParentIdentity identity =
                    ConfinedPaths.captureDirectory(normalizedStaging, ConfinedPaths.SYSTEM_PROBE);
            final String fileName =
                    sanitizeDirName(validated.descriptor().id()) + "-" + validated.zipSha256() + ZIP_SUFFIX;
            final Path stagedPath = normalizedStaging.resolve(fileName).normalize();
            if (!normalizedStaging.equals(stagedPath.getParent())) {
                return PreparationResult.rejected("PLUGIN_STAGE_REJECTED", "Unsafe staged filename.");
            }
            DurableFile.at(stagedPath)
                    .guardedBy(ConfinedPaths.publishGuard(identity))
                    .adoptKeepingSource(normalizedZip);
            return PreparationResult.prepared(new PreparedPluginJar(
                    validated.descriptor(),
                    validated.descriptorSha256(),
                    stagedPath,
                    validated.zipSha256(),
                    validated.zipSize(),
                    PreparedPluginJar.ArtifactType.PYTHON_ZIP));
        } catch (IOException failure) {
            return PreparationResult.rejected(
                    "PLUGIN_STAGE_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to stage Python plugin ZIP.");
        }
    }

    /**
     * Verifies that a staged Python plugin ZIP matches its recorded identity, descriptor digest,
     * ZIP digest, and exact byte size.
     */
    static boolean matches(
            final Path zipPath,
            final String expectedPluginId,
            final String expectedVersion,
            final String expectedDescriptorSha256,
            final String expectedZipSha256,
            final long expectedZipSize) {
        if (zipPath == null
                || expectedPluginId == null
                || expectedVersion == null
                || !Sha256.isHex(expectedDescriptorSha256)
                || !Sha256.isHex(expectedZipSha256)
                || expectedZipSize <= 0L
                || expectedZipSize > MAX_ZIP_BYTES) {
            return false;
        }
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normalizedZip)) {
            return false;
        }
        final Digest zipDigest;
        try {
            if (Files.size(normalizedZip) != expectedZipSize) {
                return false;
            }
            zipDigest = hashZipFile(normalizedZip);
        } catch (IOException failure) {
            return false;
        }
        if (zipDigest.size != expectedZipSize
                || !Sha256.isHex(zipDigest.sha256)
                || !MessageDigest.isEqual(
                        java.util.HexFormat.of().parseHex(expectedZipSha256),
                        java.util.HexFormat.of().parseHex(zipDigest.sha256))) {
            return false;
        }
        final InspectionResult inspected = inspectZip(normalizedZip, zipDigest);
        if (!inspected.valid() || inspected.value() == null) {
            return false;
        }
        final ValidatedPythonZip v = inspected.value();
        return v.zipSize() == expectedZipSize
                && v.descriptor().id().equals(expectedPluginId)
                && v.descriptor().version().equals(expectedVersion)
                && MessageDigest.isEqual(
                        java.util.HexFormat.of().parseHex(expectedZipSha256),
                        java.util.HexFormat.of().parseHex(v.zipSha256()))
                && MessageDigest.isEqual(
                        java.util.HexFormat.of().parseHex(expectedDescriptorSha256),
                        java.util.HexFormat.of().parseHex(v.descriptorSha256()));
    }

    /**
     * Extracts a verified Python plugin ZIP into {@code stagingTempDir}, unwraps a single root
     * folder if present, validates the manifest, and returns the extracted plugin root directory.
     */
    static Path extractToDirectory(final Path zipPath, final Path stagingTempDir) throws IOException {
        Objects.requireNonNull(zipPath, "zipPath");
        Objects.requireNonNull(stagingTempDir, "stagingTempDir");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        final Path normalizedStaging = stagingTempDir.toAbsolutePath().normalize();
        Files.createDirectories(normalizedStaging);
        extractSafely(normalizedZip, normalizedStaging);
        final Path candidateRoot = unwrapSingleRootDirIfNeeded(normalizedStaging);
        PythonPluginManifestReader.read(normalizedStaging, candidateRoot);
        return candidateRoot;
    }

    static InstallResult installZip(final Path zipPath, final Path pluginsDirectory) {
        Objects.requireNonNull(zipPath, "zipPath");
        Objects.requireNonNull(pluginsDirectory, "pluginsDirectory");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        final Path normalizedPlugins = pluginsDirectory.toAbsolutePath().normalize();
        final InspectionResult inspected = inspectZip(normalizedZip);
        if (!inspected.valid() || inspected.value() == null) {
            return InstallResult.rejected(inspected.code(), inspected.message());
        }
        final PluginDescriptor descriptor = inspected.value().descriptor();
        if (!VersionRange.parse(descriptor.turboismApi())
                .contains(FrameworkBuildInfo.current().apiVersion())) {
            return InstallResult.rejected(
                    "TURBOISM_API_INCOMPATIBLE", "Plugin requires Turboism API " + descriptor.turboismApi());
        }
        final PythonInterpreterPreflight.CheckResult pyCheck = PythonInterpreterPreflight.checkRequiresPython(
                normalizedPlugins.getParent(), inspected.value().requiresPython());
        if (!pyCheck.compatible()) {
            return InstallResult.rejected(pyCheck.code(), pyCheck.message());
        }
        Path stagingDir = null;
        Path previousBackup = null;
        try {
            Files.createDirectories(normalizedPlugins);
            stagingDir = normalizedPlugins.resolve(STAGING_PREFIX + UUID.randomUUID());
            final Path candidateRoot = extractToDirectory(normalizedZip, stagingDir);
            final Path finalDir = normalizedPlugins.resolve(sanitizeDirName(descriptor.id()));
            if (Files.exists(finalDir, LinkOption.NOFOLLOW_LINKS)) {
                previousBackup = normalizedPlugins.resolve(".py-backup-" + UUID.randomUUID());
                Files.move(finalDir, previousBackup);
            }
            try {
                Files.move(candidateRoot, finalDir, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException swapFailure) {
                if (previousBackup != null && Files.exists(previousBackup, LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.move(previousBackup, finalDir);
                        previousBackup = null;
                    } catch (IOException ignored) {
                        // Best-effort rollback
                    }
                }
                throw swapFailure;
            }
            // Remove any differently-named directories belonging to the same plugin ID.
            uninstallOtherDirsById(normalizedPlugins, descriptor.id(), finalDir);
            return InstallResult.accepted(descriptor.id(), descriptor.version(), finalDir, descriptor.hotReload());
        } catch (IllegalArgumentException invalid) {
            return InstallResult.rejected(
                    "PYTHON_PLUGIN_ZIP_INVALID",
                    invalid.getMessage() != null ? invalid.getMessage() : "Invalid Python plugin ZIP.");
        } catch (IOException failure) {
            return InstallResult.rejected(
                    "PLUGIN_ZIP_EXTRACT_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to extract Python plugin ZIP.");
        } finally {
            deleteRecursively(previousBackup);
            deleteRecursively(stagingDir);
        }
    }

    private static void uninstallOtherDirsById(final Path pluginsDirectory, final String pluginId, final Path keepDir)
            throws IOException {
        try (var stream = Files.list(pluginsDirectory)) {
            final List<Path> dirs = stream.filter(PythonPluginZipInstaller::isPythonPluginDirectory)
                    .filter(dir -> !dir.toAbsolutePath()
                            .normalize()
                            .equals(keepDir.toAbsolutePath().normalize()))
                    .toList();
            for (Path dir : dirs) {
                try {
                    final var parsed = PythonPluginManifestReader.read(pluginsDirectory, dir);
                    if (pluginId.equals(parsed.descriptor().id())) {
                        deleteRecursively(dir);
                    }
                } catch (IOException | RuntimeException ignored) {
                    // Skip unreadable unrelated directories
                }
            }
        }
    }

    static boolean uninstallById(final Path pluginsDirectory, final String pluginId) throws IOException {
        final Path root = pluginsDirectory.toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        boolean removed = false;
        try (var stream = Files.list(root)) {
            final List<Path> dirs = stream.filter(PythonPluginZipInstaller::isPythonPluginDirectory)
                    .toList();
            for (Path dir : dirs) {
                try {
                    final var parsed = PythonPluginManifestReader.read(root, dir);
                    if (pluginId.equals(parsed.descriptor().id())) {
                        deleteRecursively(dir);
                        removed = true;
                    }
                } catch (IOException | RuntimeException ignored) {
                    // Skip unreadable unrelated directories
                }
            }
        }
        return removed;
    }

    static Optional<PluginArchiveMetadata> readMetadata(
            final Path pluginDir, final Locale locale, final boolean includeDetails) {
        if (!isPythonPluginDirectory(pluginDir)) {
            return Optional.empty();
        }
        final Path normalized = pluginDir.toAbsolutePath().normalize();
        final Path parent = normalized.getParent();
        if (parent == null) {
            return Optional.empty();
        }
        try {
            final var parsed = PythonPluginManifestReader.read(parent, normalized);
            final PluginDescriptor d = parsed.descriptor();
            if (PluginJarContract.RETIRED_PLUGIN_IDS.contains(d.id())) {
                return Optional.empty();
            }
            String displayName = d.name();
            String displayDescription = d.description();
            if (!d.i18n().baseName().isBlank()) {
                final Locale effectiveLocale = locale != null ? locale : Locale.ROOT;
                try (URLClassLoader loader = new URLClassLoader(
                        new URL[] {normalized.toUri().toURL()}, PythonPluginZipInstaller.class.getClassLoader())) {
                    final RuntimePluginLocalization localization = RuntimePluginLocalization.create(
                            d.id(),
                            loader,
                            d.i18n(),
                            effectiveLocale.toLanguageTag(),
                            effectiveLocale,
                            effectiveLocale,
                            diagnostic -> {});
                    displayName = localized(localization, "plugin.name", d.name());
                    displayDescription = localized(localization, "plugin.description", d.description());
                }
            }
            final Optional<String> readme = includeDetails ? readReadme(normalized, locale) : Optional.empty();
            final Optional<CorePluginManagement.CubismCompatibility> cubismCompatibility =
                    includeDetails ? readCubismCompatibility(parent, normalized, d.id()) : Optional.empty();
            return Optional.of(new PluginArchiveMetadata(
                    d.id(),
                    displayName,
                    d.version(),
                    displayDescription,
                    d.category(),
                    d.tags(),
                    d.turboismApi(),
                    d.authors().stream()
                            .map(a -> new CorePluginManagement.Author(a.name(), a.email()))
                            .toList(),
                    d.license(),
                    d.website(),
                    d.dependencies().stream()
                            .map(dep -> new CorePluginManagement.Dependency(
                                    dep.id(), dep.type(), dep.version(), dep.ordering(), dep.reason()))
                            .toList(),
                    d.permissions().stream()
                            .map(p -> new CorePluginManagement.Permission(p.id(), p.scope(), p.reason()))
                            .toList(),
                    d.capabilities(),
                    d.environment().requiresCubism(),
                    d.environment().ui(),
                    d.entrypoints(),
                    d.resources(),
                    d.i18n().baseName(),
                    d.i18n().locales(),
                    d.eventExports().stream()
                            .map(exported -> new CorePluginManagement.EventExport(
                                    exported.id(), exported.contractVersion(), exported.eventType()))
                            .toList(),
                    d.eventImports().stream()
                            .map(imported -> new CorePluginManagement.EventImport(
                                    imported.providerId(),
                                    imported.eventId(),
                                    imported.contractVersion(),
                                    imported.eventType(),
                                    imported.required()))
                            .toList(),
                    readme,
                    d.hotReload(),
                    cubismCompatibility));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private static ScannedZip scanZipInMemory(final StrictZipArchive archive) throws Exception {
        final Set<String> filePaths = new HashSet<>();
        final Set<String> directoryPaths = new HashSet<>();
        final Map<String, StrictZipArchive.Entry> manifestCandidates = new HashMap<>();
        final Map<String, StrictZipArchive.Entry> sidecarCandidates = new HashMap<>();

        for (final StrictZipArchive.Entry entry : archive.entries()) {
            final String normalizedPath = entry.directory() && entry.name().endsWith("/")
                    ? entry.name().substring(0, entry.name().length() - 1)
                    : entry.name();
            if (entry.directory()) {
                if (!normalizedPath.isEmpty()) {
                    if (filePaths.contains(normalizedPath)) {
                        throw new IllegalArgumentException("ZIP entry conflicts with existing file: " + entry.name());
                    }
                    directoryPaths.add(normalizedPath);
                    addAncestorDirectories(normalizedPath, directoryPaths, filePaths, entry.name());
                }
                continue;
            }
            if (directoryPaths.contains(normalizedPath)) {
                throw new IllegalArgumentException("ZIP entry conflicts with existing directory: " + entry.name());
            }
            addAncestorDirectories(normalizedPath, directoryPaths, filePaths, entry.name());
            filePaths.add(normalizedPath);
            if (isRootOrSingleFolderCandidatePath(normalizedPath, PythonPluginManifestReader.MANIFEST_FILE)) {
                manifestCandidates.put(normalizedPath, entry);
            } else if (isRootOrSingleFolderCandidatePath(normalizedPath, CubismVersionSidecar.PYTHON_ENTRY)) {
                sidecarCandidates.put(normalizedPath, entry);
            }
            archive.consume(entry, null);
        }

        final String rootPrefix = resolveRootPrefixInMemory(filePaths, directoryPaths);
        final String manifestKey = rootPrefix + PythonPluginManifestReader.MANIFEST_FILE;
        final StrictZipArchive.Entry manifestEntry = manifestCandidates.get(manifestKey);
        if (manifestEntry == null) {
            throw new IllegalArgumentException(
                    "ZIP archive must contain plugin.json at root or inside a single folder");
        }
        final byte[] manifestBytes;
        try {
            manifestBytes = archive.readBytes(manifestEntry, PythonPluginManifestReader.MAX_MANIFEST_BYTES);
        } catch (ArchiveStructureException exception) {
            if ("ARCHIVE_ENTRY_TOO_LARGE".equals(exception.code())) {
                throw new IllegalArgumentException(
                        "Python plugin.json exceeds " + PythonPluginManifestReader.MAX_MANIFEST_BYTES + " bytes");
            }
            throw exception;
        }

        final String sidecarKey = rootPrefix + CubismVersionSidecar.PYTHON_ENTRY;
        final StrictZipArchive.Entry sidecarEntry = sidecarCandidates.get(sidecarKey);
        byte[] sidecarBytes = null;
        boolean sidecarTooLarge = false;
        boolean sidecarUnreadable = false;
        if (sidecarEntry != null) {
            try {
                sidecarBytes = archive.readBytes(sidecarEntry, CubismVersionSidecar.MAX_SIDECAR_BYTES);
            } catch (ArchiveStructureException exception) {
                if ("ARCHIVE_ENTRY_TOO_LARGE".equals(exception.code())) {
                    sidecarTooLarge = true;
                } else {
                    throw exception;
                }
            }
        } else if (directoryPaths.contains(sidecarKey)) {
            sidecarUnreadable = true;
        }

        final Set<String> relativeFiles = new HashSet<>();
        for (String path : filePaths) {
            if (rootPrefix.isEmpty()) {
                relativeFiles.add(path);
            } else if (path.startsWith(rootPrefix)) {
                relativeFiles.add(path.substring(rootPrefix.length()));
            }
        }
        final Set<String> relativeDirectories = new HashSet<>();
        for (String path : directoryPaths) {
            if (rootPrefix.isEmpty()) {
                relativeDirectories.add(path);
            } else if (path.startsWith(rootPrefix)) {
                final String rel = path.substring(rootPrefix.length());
                if (!rel.isEmpty()) {
                    relativeDirectories.add(rel);
                }
            }
        }
        return new ScannedZip(
                rootPrefix,
                manifestBytes,
                relativeFiles,
                relativeDirectories,
                sidecarBytes,
                sidecarTooLarge,
                sidecarUnreadable);
    }

    private static CubismVersionSidecar.Read evaluateSidecar(final ScannedZip scanned, final String pluginId) {
        if (scanned.sidecarTooLarge()) {
            return new CubismVersionSidecar.Read.Malformed(
                    "CUBISM_SIDECAR_TOO_LARGE", "sidecar exceeds " + CubismVersionSidecar.MAX_SIDECAR_BYTES + " bytes");
        }
        if (scanned.sidecarUnreadable()) {
            return new CubismVersionSidecar.Read.Malformed(
                    "CUBISM_SIDECAR_UNREADABLE", "sidecar entry is not a regular file");
        }
        return CubismVersionSidecar.read(scanned.sidecarBytes(), pluginId);
    }

    private static Optional<CorePluginManagement.CubismCompatibility> readCubismCompatibility(
            final Path confinementRoot, final Path pluginDir, final String pluginId) {
        if (CubismVersionSidecar.read(confinementRoot, pluginDir, pluginId)
                instanceof CubismVersionSidecar.Read.Declared declared) {
            return Optional.of(new CorePluginManagement.CubismCompatibility(
                    declared.declaration().supportedVersions(),
                    declared.declaration().fullFeatureVersions()));
        }
        // Optional display metadata must not hide an otherwise readable installed plugin.
        return Optional.empty();
    }

    private static String archiveFailureMessage(final ArchiveStructureException exception) {
        final String code = exception.code();
        if ("ARCHIVE_ENTRY_LIMIT".equals(code)) {
            return "ZIP contains more than " + MAX_ENTRIES + " entries";
        }
        if ("ARCHIVE_DISALLOWED_EXTENSION".equals(code)) {
            return "Python plugin ZIP contains a disallowed bytecode or archive file extension (" + code + ").";
        }
        if ("ARCHIVE_NATIVE_BINARY_DISALLOWED".equals(code)) {
            return "Python plugin ZIP contains a disallowed native binary extension (" + code + ").";
        }
        if ("ARCHIVE_TOTAL_TOO_LARGE".equals(code)
                || "ARCHIVE_ENTRY_TOO_LARGE".equals(code)
                || "ARCHIVE_COMPRESSION_RATIO".equals(code)
                || "ARCHIVE_DESCRIPTOR_INVALID".equals(code)
                || "ARCHIVE_LOCAL_CENTRAL_MISMATCH".equals(code)
                || "ARCHIVE_CRC_SIZE_MISMATCH".equals(code)) {
            return "ZIP uncompressed size or metadata violates limit (" + MAX_UNCOMPRESSED_BYTES + " bytes): " + code;
        }
        return "Invalid Python plugin ZIP (" + code + "): " + exception.problemPath();
    }

    private static void addAncestorDirectories(
            final String normalizedPath,
            final Set<String> directoryPaths,
            final Set<String> filePaths,
            final String rawEntryName) {
        int slash = normalizedPath.indexOf('/');
        while (slash >= 0) {
            final String ancestor = normalizedPath.substring(0, slash);
            if (filePaths.contains(ancestor)) {
                throw new IllegalArgumentException("ZIP entry conflicts with existing file: " + rawEntryName);
            }
            directoryPaths.add(ancestor);
            slash = normalizedPath.indexOf('/', slash + 1);
        }
    }

    private static boolean isRootOrSingleFolderCandidatePath(final String normalizedPath, final String fileName) {
        if (fileName.equals(normalizedPath)) {
            return true;
        }
        final int slash = normalizedPath.indexOf('/');
        return slash > 0
                && normalizedPath.indexOf('/', slash + 1) < 0
                && fileName.equals(normalizedPath.substring(slash + 1));
    }

    private static String resolveRootPrefixInMemory(final Set<String> filePaths, final Set<String> directoryPaths) {
        if (filePaths.contains(PythonPluginManifestReader.MANIFEST_FILE)) {
            return "";
        }
        final Set<String> topLevel = new HashSet<>();
        for (String path : filePaths) {
            final String top = topLevelSegment(path);
            if (!"__MACOSX".equals(top)) {
                topLevel.add(top);
            }
        }
        for (String path : directoryPaths) {
            final String top = topLevelSegment(path);
            if (!"__MACOSX".equals(top)) {
                topLevel.add(top);
            }
        }
        if (topLevel.size() == 1) {
            final String singleRoot = topLevel.iterator().next();
            if (directoryPaths.contains(singleRoot)
                    && filePaths.contains(singleRoot + "/" + PythonPluginManifestReader.MANIFEST_FILE)) {
                return singleRoot + "/";
            }
        }
        throw new IllegalArgumentException("ZIP archive must contain plugin.json at root or inside a single folder");
    }

    private static String topLevelSegment(final String normalizedPath) {
        final int slash = normalizedPath.indexOf('/');
        return slash >= 0 ? normalizedPath.substring(0, slash) : normalizedPath;
    }

    private static void extractSafely(final Path zipPath, final Path stagingDir) throws IOException {
        try (StrictZipArchive archive = StrictZipArchive.open(zipPath, ARCHIVE_LIMITS, ARCHIVE_PATH_POLICY)) {
            for (final StrictZipArchive.Entry entry : archive.entries()) {
                final Path target = stagingDir.resolve(entry.name()).normalize();
                if (!target.startsWith(stagingDir)) {
                    throw new IllegalArgumentException("ZIP entry escapes target directory: " + entry.name());
                }
                if (entry.directory()) {
                    Files.createDirectories(target);
                    continue;
                }
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                try (OutputStream out = Files.newOutputStream(target)) {
                    archive.consume(entry, out);
                }
            }
        } catch (ArchiveStructureException invalid) {
            throw new IllegalArgumentException(archiveFailureMessage(invalid), invalid);
        } catch (IOException | IllegalArgumentException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalArgumentException(
                    failure.getMessage() != null ? failure.getMessage() : "Invalid Python plugin ZIP.", failure);
        }
    }

    private static Path unwrapSingleRootDirIfNeeded(final Path stagingDir) throws IOException {
        if (Files.isRegularFile(
                stagingDir.resolve(PythonPluginManifestReader.MANIFEST_FILE), LinkOption.NOFOLLOW_LINKS)) {
            return stagingDir;
        }
        final List<Path> children = new ArrayList<>();
        try (var stream = Files.list(stagingDir)) {
            stream.filter(p -> !"__MACOSX".equals(p.getFileName().toString())).forEach(children::add);
        }
        if (children.size() == 1
                && Files.isDirectory(children.get(0), LinkOption.NOFOLLOW_LINKS)
                && Files.isRegularFile(
                        children.get(0).resolve(PythonPluginManifestReader.MANIFEST_FILE), LinkOption.NOFOLLOW_LINKS)) {
            return children.get(0);
        }
        throw new IllegalArgumentException("ZIP archive must contain plugin.json at root or inside a single folder");
    }

    private static Optional<String> readReadme(final Path pluginDir, final Locale locale) {
        final List<String> candidates = new ArrayList<>();
        if (locale != null) {
            final String language = locale.getLanguage();
            if ("zh".equalsIgnoreCase(language)) {
                candidates.add("README_zh.md");
            } else if ("ja".equalsIgnoreCase(language)) {
                candidates.add("README_ja.md");
            } else if ("ko".equalsIgnoreCase(language)) {
                candidates.add("README_ko.md");
            }
        }
        candidates.addAll(README_CANDIDATES);
        for (String name : candidates) {
            final Path file = pluginDir.resolve(name).normalize();
            if (file.startsWith(pluginDir)
                    && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isSymbolicLink(file)) {
                try {
                    if (Files.size(file) <= PluginArchiveMetadata.MAX_README_BYTES) {
                        return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
                    }
                } catch (IOException ignored) {
                    // Best-effort README read
                }
            }
        }
        return Optional.empty();
    }

    private static String localized(
            final RuntimePluginLocalization localization, final String key, final String fallback) {
        if (!localization.contains(key)) {
            return fallback;
        }
        final String text = localization.text(key);
        return text == null || text.isBlank() ? fallback : text;
    }

    static String sanitizeDirName(final String pluginId) {
        return pluginId.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static Digest hashZipFile(final Path zipPath) throws IOException {
        final MessageDigest digest = Sha256.digest();
        long size = 0L;
        final byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (InputStream in = Files.newInputStream(zipPath, LinkOption.NOFOLLOW_LINKS)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (read == 0) continue;
                size += read;
                if (size > MAX_ZIP_BYTES) {
                    return new Digest("", size);
                }
                digest.update(buffer, 0, read);
            }
        }
        return new Digest(Sha256.hex(digest), size);
    }

    private static Digest copyAndHashZip(final Path source, final Path target) throws IOException {
        final MessageDigest digest = Sha256.digest();
        long size = 0L;
        final byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (InputStream in = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS);
                OutputStream out = Files.newOutputStream(target)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (read == 0) continue;
                size += read;
                if (size > MAX_ZIP_BYTES) {
                    return new Digest("", size);
                }
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
        }
        return new Digest(Sha256.hex(digest), size);
    }

    private record ScannedZip(
            String rootPrefix,
            byte[] manifestBytes,
            Set<String> relativeFiles,
            Set<String> relativeDirectories,
            byte[] sidecarBytes,
            boolean sidecarTooLarge,
            boolean sidecarUnreadable) {}

    private record Digest(String sha256, long size) {}

    record ValidatedPythonZip(
            PluginDescriptor descriptor,
            Optional<String> requiresPython,
            String descriptorSha256,
            String zipSha256,
            long zipSize,
            CubismVersionSidecar.Read cubismSidecar) {
        ValidatedPythonZip {
            Objects.requireNonNull(cubismSidecar, "cubismSidecar");
        }
    }

    record InspectionResult(boolean valid, String code, String message, ValidatedPythonZip value) {
        static InspectionResult valid(final ValidatedPythonZip value) {
            return new InspectionResult(true, "OK", "", value);
        }

        static InspectionResult rejected(final String code, final String message) {
            return new InspectionResult(false, code, message, null);
        }
    }

    record PreparationResult(boolean accepted, String code, String message, PreparedPluginJar prepared) {
        static PreparationResult prepared(final PreparedPluginJar prepared) {
            return new PreparationResult(true, "PREPARED", "", prepared);
        }

        static PreparationResult rejected(final String code, final String message) {
            return new PreparationResult(false, code, message, null);
        }
    }

    private static void deleteRecursively(final Path root) {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup
        }
    }

    record InstallResult(
            boolean accepted,
            String code,
            String message,
            String pluginId,
            String version,
            Path installedDir,
            boolean hotReload) {
        static InstallResult accepted(
                final String pluginId, final String version, final Path installedDir, final boolean hotReload) {
            return new InstallResult(
                    true,
                    "PLUGIN_INSTALLED",
                    "Installed Python plugin " + pluginId + " (" + version + ").",
                    pluginId,
                    version,
                    installedDir,
                    hotReload);
        }

        static InstallResult rejected(final String code, final String message) {
            return new InstallResult(false, code, message, "", "", null, false);
        }
    }
}
