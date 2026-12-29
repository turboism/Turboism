package dev.turboism.pluginmanagement;

import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.descriptor.CubismVersionSidecar.Read;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.i18n.LocalizationDiagnosticSink;
import dev.turboism.i18n.RuntimePluginLocalization;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

record PluginArchiveMetadata(
        String id,
        String name,
        String version,
        String description,
        Optional<String> category,
        List<String> tags,
        String turboismApi,
        List<CorePluginManagement.Author> authors,
        String license,
        Optional<String> website,
        List<CorePluginManagement.Dependency> dependencies,
        List<CorePluginManagement.Permission> permissions,
        List<String> capabilities,
        boolean requiresCubism,
        String ui,
        List<String> entrypoints,
        List<String> resources,
        String i18nBaseName,
        List<String> locales,
        List<CorePluginManagement.EventExport> eventExports,
        List<CorePluginManagement.EventImport> eventImports,
        Optional<String> readme,
        boolean hotReload,
        Optional<CorePluginManagement.CubismCompatibility> cubismCompatibility) {
    private static final String DESCRIPTOR = "META-INF/turboism/plugin.json";
    private static final List<String> BASE_README_PATHS = List.of(
            "META-INF/turboism/readme/README.md",
            "README.md",
            "README.markdown",
            "README.txt",
            "readme.md",
            "readme.markdown",
            "readme.txt");
    private static final String CHINESE_README = "META-INF/turboism/readme/README_zh.md";
    private static final String JAPANESE_README = "META-INF/turboism/readme/README_ja.md";
    private static final String KOREAN_README = "META-INF/turboism/readme/README_ko.md";
    static final int MAX_README_BYTES = 1024 * 1024;
    private static final AtomicLong JAR_OPEN_COUNT = new AtomicLong();
    private static final AtomicLong CLASSLOADER_CREATE_COUNT = new AtomicLong();
    private static final AtomicLong README_READ_COUNT = new AtomicLong();

    /** Minimal plugin archive identity parsed solely from {@code META-INF/turboism/plugin.json}. */
    record Identity(String id, String version) {}

    static long jarOpenCount() {
        return JAR_OPEN_COUNT.get();
    }

    static long classLoaderCreateCount() {
        return CLASSLOADER_CREATE_COUNT.get();
    }

    static long readmeReadCount() {
        return README_READ_COUNT.get();
    }

    /**
     * Reads only the plugin {@code id} and {@code version} from a regular JAR's {@code META-INF/turboism/plugin.json}
     * without verifying JAR signatures, creating a {@link URLClassLoader}, loading localization resources,
     * decompressing README documentation, or parsing compatibility sidecars.
     */
    static Optional<Identity> readIdentity(final Path path) {
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
                return Optional.empty();
            }
            JAR_OPEN_COUNT.incrementAndGet();
            try (JarFile jar = new JarFile(path.toFile(), false)) {
                final JarEntry entry = jar.getJarEntry(DESCRIPTOR);
                if (entry == null || entry.isDirectory()) return Optional.empty();
                final PluginDescriptor descriptor;
                try (InputStream input = jar.getInputStream(entry)) {
                    descriptor = new PluginDescriptorParser().parse(input);
                }
                if (dev.turboism.core.plugin.PluginJarContract.RETIRED_PLUGIN_IDS.contains(descriptor.id())) {
                    return Optional.empty();
                }
                return Optional.of(new Identity(descriptor.id(), descriptor.version()));
            }
        } catch (Exception failure) {
            return Optional.empty();
        }
    }

    static Optional<PluginArchiveMetadata> read(final Path path) {
        return read(path, Locale.getDefault(Locale.Category.DISPLAY), ignored -> {});
    }

    static Optional<PluginArchiveMetadata> read(
            final Path path, final Locale locale, final LocalizationDiagnosticSink diagnostics) {
        return read(path, locale, diagnostics, true);
    }

    /** Reads list fields without decompressing documentation or compatibility details. */
    static Optional<PluginArchiveMetadata> readSummary(
            final Path path, final Locale locale, final LocalizationDiagnosticSink diagnostics) {
        return read(path, locale, diagnostics, false);
    }

    private static Optional<PluginArchiveMetadata> read(
            final Path path,
            final Locale locale,
            final LocalizationDiagnosticSink diagnostics,
            final boolean includeDetails) {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (PythonPluginZipInstaller.isPythonPluginDirectory(path)) {
            return PythonPluginZipInstaller.readMetadata(path, locale, includeDetails);
        }
        URLClassLoader loader = null;
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(path)) {
                return Optional.empty();
            }
            JAR_OPEN_COUNT.incrementAndGet();
            try (JarFile jar = new JarFile(path.toFile(), false)) {
                final JarEntry entry = jar.getJarEntry(DESCRIPTOR);
                if (entry == null || entry.isDirectory()) return Optional.empty();
                final PluginDescriptor descriptor;
                try (InputStream input = jar.getInputStream(entry)) {
                    descriptor = new PluginDescriptorParser().parse(input);
                }
                // Retired fake ids must not surface in management listings,
                // pending-install matching, or any metadata read: the same
                // shared boundary set the loader contract denies.
                if (dev.turboism.core.plugin.PluginJarContract.RETIRED_PLUGIN_IDS.contains(descriptor.id())) {
                    return Optional.empty();
                }
                CLASSLOADER_CREATE_COUNT.incrementAndGet();
                loader = new URLClassLoader(
                        new URL[] {path.toUri().toURL()}, PluginArchiveMetadata.class.getClassLoader());
                final RuntimePluginLocalization localization = RuntimePluginLocalization.create(
                        descriptor.id(),
                        loader,
                        descriptor.i18n(),
                        locale.toLanguageTag(),
                        locale,
                        locale,
                        diagnostics);
                return Optional.of(metadata(
                        descriptor,
                        localization,
                        includeDetails ? readme(jar, locale) : Optional.empty(),
                        includeDetails ? cubismCompatibility(jar, descriptor.id()) : Optional.empty()));
            }
        } catch (Exception failure) {
            return Optional.empty();
        } finally {
            if (loader != null) {
                try {
                    loader.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static PluginArchiveMetadata metadata(
            final PluginDescriptor descriptor,
            final RuntimePluginLocalization localization,
            final Optional<String> readme,
            final Optional<CorePluginManagement.CubismCompatibility> cubismCompatibility) {
        return new PluginArchiveMetadata(
                descriptor.id(),
                localized(localization, "plugin.name", descriptor.name()),
                descriptor.version(),
                localized(localization, "plugin.description", descriptor.description()),
                descriptor.category(),
                List.copyOf(descriptor.tags()),
                descriptor.turboismApi(),
                descriptor.authors().stream()
                        .map(author -> new CorePluginManagement.Author(author.name(), author.email()))
                        .toList(),
                descriptor.license(),
                descriptor.website(),
                descriptor.dependencies().stream()
                        .map(dependency -> new CorePluginManagement.Dependency(
                                dependency.id(),
                                dependency.type(),
                                dependency.version(),
                                dependency.ordering(),
                                dependency.reason()))
                        .toList(),
                descriptor.permissions().stream()
                        .map(permission -> new CorePluginManagement.Permission(
                                permission.id(), permission.scope(), permission.reason()))
                        .toList(),
                List.copyOf(descriptor.capabilities()),
                descriptor.environment().requiresCubism(),
                descriptor.environment().ui(),
                List.copyOf(descriptor.entrypoints()),
                List.copyOf(descriptor.resources()),
                descriptor.i18n().baseName(),
                List.copyOf(descriptor.i18n().locales()),
                descriptor.eventExports().stream()
                        .map(exported -> new CorePluginManagement.EventExport(
                                exported.id(), exported.contractVersion(), exported.eventType()))
                        .toList(),
                descriptor.eventImports().stream()
                        .map(imported -> new CorePluginManagement.EventImport(
                                imported.providerId(),
                                imported.eventId(),
                                imported.contractVersion(),
                                imported.eventType(),
                                imported.required()))
                        .toList(),
                readme,
                descriptor.hotReload(),
                cubismCompatibility);
    }

    private static Optional<CorePluginManagement.CubismCompatibility> cubismCompatibility(
            final JarFile jar, final String pluginId) {
        if (CubismVersionSidecar.read(jar, pluginId) instanceof Read.Declared declared) {
            return Optional.of(new CorePluginManagement.CubismCompatibility(
                    declared.declaration().supportedVersions(),
                    declared.declaration().fullFeatureVersions()));
        }
        // Optional display metadata must not hide an otherwise readable installed plugin.
        return Optional.empty();
    }

    private static Optional<String> readme(final JarFile jar, final Locale locale) {
        README_READ_COUNT.incrementAndGet();
        final String localized = localizedReadmePath(locale);
        if (localized != null) {
            final ReadmeLookup value = readme(jar, localized);
            if (value.content().isPresent()) return value.content();
        }
        for (String path : BASE_README_PATHS) {
            final ReadmeLookup value = readme(jar, path);
            if (value.content().isPresent()) return value.content();
            if (value.present()) return Optional.empty();
        }
        return Optional.empty();
    }

    private static ReadmeLookup readme(final JarFile jar, final String path) {
        final JarEntry entry = jar.getJarEntry(path);
        if (entry == null || entry.isDirectory()) return new ReadmeLookup(false, Optional.empty());
        if (entry.getSize() > MAX_README_BYTES) return new ReadmeLookup(true, Optional.empty());
        try (InputStream input = jar.getInputStream(entry)) {
            return new ReadmeLookup(true, readUtf8(input));
        } catch (Exception unavailable) {
            return new ReadmeLookup(true, Optional.empty());
        }
    }

    private static String localizedReadmePath(final Locale locale) {
        return switch (locale.getLanguage()) {
            case "zh" -> CHINESE_README;
            case "ja" -> JAPANESE_README;
            case "ko" -> KOREAN_README;
            default -> null;
        };
    }

    private record ReadmeLookup(boolean present, Optional<String> content) {}

    private static final int READ_BUFFER_BYTES = 8192;

    private static Optional<String> readUtf8(final InputStream input) throws java.io.IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final byte[] buffer = new byte[READ_BUFFER_BYTES];
        int count;
        while ((count = input.read(buffer)) >= 0) {
            if (output.size() + count > MAX_README_BYTES) return Optional.empty();
            output.write(buffer, 0, count);
        }
        try {
            return Optional.of(StrictUtf8.decodeStrict(output.toByteArray()));
        } catch (java.nio.charset.CharacterCodingException invalidUtf8) {
            return Optional.empty();
        }
    }

    CorePluginManagement.PluginDetails toDetails(final CorePluginManagement.PluginInfo plugin) {
        return new CorePluginManagement.PluginDetails(
                plugin,
                turboismApi,
                authors,
                license,
                website,
                dependencies,
                permissions,
                capabilities,
                requiresCubism,
                ui,
                entrypoints,
                resources,
                i18nBaseName,
                locales,
                eventExports,
                eventImports,
                readme,
                hotReload,
                cubismCompatibility);
    }

    private static String localized(
            final RuntimePluginLocalization localization, final String key, final String fallback) {
        try {
            if (localization.contains(key)) {
                final String value = localization.text(key);
                if (value != null && !value.isBlank()) return value;
            }
        } catch (RuntimeException ignored) {
        }
        return fallback;
    }
}
