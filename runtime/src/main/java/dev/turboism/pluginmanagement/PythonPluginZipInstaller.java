package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.version.VersionRange;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.kernel.PythonPluginManifestReader;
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
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Safe ZIP validator, stager, installer, uninstaller, and metadata reader for full-lifecycle Python
 * plugins stored under {@code <turboism.home>/plugins/<plugin-dir>/}.
 */
final class PythonPluginZipInstaller {

    private static final long MAX_ZIP_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 2048;
    private static final int COPY_BUFFER_BYTES = 8192;
    private static final String STAGING_PREFIX = ".py-staging-";
    private static final String ZIP_SUFFIX = ".zip";
    private static final List<String> README_CANDIDATES = List.of("README.md", "readme.md", "README.txt");

    private PythonPluginZipInstaller() {}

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
     * Validates a Python plugin ZIP without mutating any live plugin directory.
     * Enforces size, entry count, uncompressed byte bounds, ZIP-slip safety, and manifest validity.
     */
    static InspectionResult inspectZip(final Path zipPath) {
        Objects.requireNonNull(zipPath, "zipPath");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normalizedZip)) {
            return InspectionResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        Path tempDir = null;
        try {
            final Digest zipDigest = hashZipFile(normalizedZip);
            if (zipDigest.size <= 0L || zipDigest.size > MAX_ZIP_BYTES) {
                return InspectionResult.rejected(
                        "PLUGIN_ZIP_TOO_LARGE", "Python plugin ZIP must be between 1 byte and 32 MiB.");
            }
            tempDir = Files.createTempDirectory(STAGING_PREFIX);
            extractSafely(normalizedZip, tempDir);
            final Path candidateRoot = unwrapSingleRootDirIfNeeded(tempDir);
            final Path manifestPath = candidateRoot.resolve(PythonPluginManifestReader.MANIFEST_FILE);
            final byte[] manifestBytes = Files.readAllBytes(manifestPath);
            final String descriptorSha256 = Sha256.hex(Sha256.bytes(manifestBytes));
            final PythonPluginManifestReader.ParsedPythonPlugin parsed =
                    PythonPluginManifestReader.read(tempDir, candidateRoot);
            final PluginDescriptor descriptor = parsed.descriptor();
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
            return InspectionResult.valid(
                    new ValidatedPythonZip(descriptor, descriptorSha256, zipDigest.sha256, zipDigest.size));
        } catch (IllegalArgumentException invalid) {
            return InspectionResult.rejected(
                    "PYTHON_PLUGIN_ZIP_INVALID",
                    invalid.getMessage() != null ? invalid.getMessage() : "Invalid Python plugin ZIP.");
        } catch (IOException failure) {
            return InspectionResult.rejected(
                    "PLUGIN_ZIP_EXTRACT_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to inspect Python plugin ZIP.");
        } finally {
            deleteRecursively(tempDir);
        }
    }

    /**
     * Validates and stages a private copy of a Python plugin ZIP inside {@code stagingDirectory}
     * without mutating any live plugin directory.
     */
    static PreparationResult prepareZip(final Path zipPath, final Path stagingDirectory) {
        Objects.requireNonNull(zipPath, "zipPath");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory");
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
            final InspectionResult inspected = inspectZip(tempCopy);
            if (!inspected.valid() || inspected.value() == null) {
                return PreparationResult.rejected(inspected.code(), inspected.message());
            }
            final ValidatedPythonZip validated = inspected.value();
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
                || expectedZipSize <= 0L) {
            return false;
        }
        final InspectionResult inspected = inspectZip(zipPath);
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
                    Optional.empty()));
        } catch (IOException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private static void extractSafely(final Path zipPath, final Path stagingDir) throws IOException {
        int entryCount = 0;
        long totalBytes = 0L;
        final byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (ZipFile zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            final Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                final ZipEntry entry = entries.nextElement();
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    throw new IllegalArgumentException("ZIP contains more than " + MAX_ENTRIES + " entries");
                }
                final String rawName = entry.getName().replace('\\', '/');
                if (rawName.isEmpty() || rawName.startsWith("/") || rawName.contains(":") || rawName.contains("..")) {
                    throw new IllegalArgumentException("Unsafe ZIP entry path: " + entry.getName());
                }
                final Path target = stagingDir.resolve(rawName).normalize();
                if (!target.startsWith(stagingDir)) {
                    throw new IllegalArgumentException("ZIP entry escapes target directory: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                if (target.getParent() != null) {
                    Files.createDirectories(target.getParent());
                }
                try (InputStream in = zip.getInputStream(entry);
                        OutputStream out = Files.newOutputStream(target)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        totalBytes += read;
                        if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                            throw new IllegalArgumentException(
                                    "ZIP uncompressed size exceeds " + MAX_UNCOMPRESSED_BYTES + " bytes");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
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

    private record Digest(String sha256, long size) {}

    record ValidatedPythonZip(PluginDescriptor descriptor, String descriptorSha256, String zipSha256, long zipSize) {}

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
