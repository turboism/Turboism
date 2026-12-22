package dev.turboism.pluginmanagement;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.version.VersionRange;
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
 * Safe ZIP installer, uninstaller, and metadata reader for full-lifecycle Python plugins stored
 * under {@code <turboism.home>/plugins/<plugin-dir>/}.
 */
final class PythonPluginZipInstaller {

    private static final long MAX_ZIP_BYTES = 32L * 1024L * 1024L;
    private static final long MAX_UNCOMPRESSED_BYTES = 128L * 1024L * 1024L;
    private static final int MAX_ENTRIES = 2048;
    private static final int COPY_BUFFER_BYTES = 8192;
    private static final String STAGING_PREFIX = ".py-staging-";
    private static final List<String> README_CANDIDATES = List.of("README.md", "readme.md", "README.txt");

    private PythonPluginZipInstaller() {}

    static boolean isZipFile(final Path path) {
        return path != null
                && path.getFileName() != null
                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
    }

    static boolean isPythonPluginDirectory(final Path path) {
        return path != null
                && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(path)
                && !path.getFileName().toString().startsWith(".")
                && Files.isRegularFile(
                        path.resolve(PythonPluginManifestReader.MANIFEST_FILE), LinkOption.NOFOLLOW_LINKS);
    }

    static InstallResult installZip(final Path zipPath, final Path pluginsDirectory) {
        Objects.requireNonNull(zipPath, "zipPath");
        Objects.requireNonNull(pluginsDirectory, "pluginsDirectory");
        final Path normalizedZip = zipPath.toAbsolutePath().normalize();
        final Path normalizedPlugins = pluginsDirectory.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normalizedZip)) {
            return InstallResult.rejected("PLUGIN_ZIP_UNREADABLE", "Selected ZIP file is missing or unreadable.");
        }
        try {
            final long zipSize = Files.size(normalizedZip);
            if (zipSize <= 0L || zipSize > MAX_ZIP_BYTES) {
                return InstallResult.rejected(
                        "PLUGIN_ZIP_TOO_LARGE", "Python plugin ZIP must be between 1 byte and 32 MiB.");
            }
            Files.createDirectories(normalizedPlugins);
            final Path stagingDir = normalizedPlugins.resolve(STAGING_PREFIX + UUID.randomUUID());
            Files.createDirectories(stagingDir);
            try {
                extractSafely(normalizedZip, stagingDir);
                final Path candidateRoot = unwrapSingleRootDirIfNeeded(stagingDir);
                final PythonPluginManifestReader.ParsedPythonPlugin parsed =
                        PythonPluginManifestReader.read(normalizedPlugins, candidateRoot);
                final PluginDescriptor descriptor = parsed.descriptor();
                if (CorePluginManagement.CORE_PLUGIN_ID.equals(descriptor.id())) {
                    return InstallResult.rejected("PLUGIN_RESERVED_ID", "Python plugin cannot use reserved core ID.");
                }
                if (!descriptor.eventContracts().isEmpty()) {
                    return InstallResult.rejected(
                            "PLUGIN_CONTRACT_ARTIFACTS_REMOVED",
                            "Embedded public-event-contract artifacts were never shipped and are not supported.");
                }
                if (PluginJarContract.RETIRED_PLUGIN_IDS.contains(descriptor.id())) {
                    return InstallResult.rejected(
                            "PLUGIN_RETIRED_ID",
                            "Plugin id " + descriptor.id() + " is retired and must not be installed.");
                }
                if (!VersionRange.parse(descriptor.turboismApi())
                        .contains(FrameworkBuildInfo.current().apiVersion())) {
                    return InstallResult.rejected(
                            "TURBOISM_API_INCOMPATIBLE", "Plugin requires Turboism API " + descriptor.turboismApi());
                }
                // Remove any existing directory belonging to the same plugin ID before moving the new one in.
                uninstallById(normalizedPlugins, descriptor.id());
                final Path finalDir = normalizedPlugins.resolve(sanitizeDirName(descriptor.id()));
                if (Files.exists(finalDir, LinkOption.NOFOLLOW_LINKS)) {
                    deleteRecursively(finalDir);
                }
                Files.move(candidateRoot, finalDir, StandardCopyOption.REPLACE_EXISTING);
                return InstallResult.accepted(descriptor.id(), descriptor.version(), finalDir, descriptor.hotReload());
            } finally {
                deleteRecursively(stagingDir);
            }
        } catch (IllegalArgumentException invalid) {
            return InstallResult.rejected(
                    "PYTHON_PLUGIN_ZIP_INVALID",
                    invalid.getMessage() != null ? invalid.getMessage() : "Invalid Python plugin ZIP.");
        } catch (IOException failure) {
            return InstallResult.rejected(
                    "PLUGIN_ZIP_EXTRACT_FAILED",
                    failure.getMessage() != null ? failure.getMessage() : "Failed to extract Python plugin ZIP.");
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

    private static String sanitizeDirName(final String pluginId) {
        return pluginId.replaceAll("[^A-Za-z0-9._-]", "_");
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
