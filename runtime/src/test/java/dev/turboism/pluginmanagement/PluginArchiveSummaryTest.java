package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginArchiveSummaryTest {
    @TempDir
    Path home;

    @Test
    void listingKeepsMetadataButLeavesDocumentationToTheDetailsRead() throws Exception {
        final Path jar = Files.write(
                home.resolve("plugin.jar"),
                PluginManagementPackageFixture.pluginJarBytesWithReadme("dev.example", "1.0.0", "# Documentation"));
        final var summary = PluginArchiveMetadata.readSummary(jar, Locale.ENGLISH, ignored -> {})
                .orElseThrow();
        final var details =
                PluginArchiveMetadata.read(jar, Locale.ENGLISH, ignored -> {}).orElseThrow();
        assertEquals(details.id(), summary.id());
        assertEquals(details.name(), summary.name());
        assertEquals(details.version(), summary.version());
        assertEquals(details.description(), summary.description());
        assertEquals(details.category(), summary.category());
        assertEquals(details.tags(), summary.tags());
        assertEquals(details.authors(), summary.authors());
        assertTrue(summary.readme().isEmpty());
        assertTrue(summary.cubismCompatibility().isEmpty());
        assertEquals("# Documentation", details.readme().orElseThrow());
    }

    @Test
    void readIdentityAndResolverAvoidClassLoaderCreationAndReadmeDecompression() throws Exception {
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        final Path jar = Files.write(
                pluginsDir.resolve("plugin.jar"),
                PluginManagementPackageFixture.pluginJarBytesWithReadme("dev.example", "1.2.3", "# Large Readme"));
        final Path retiredJar = Files.write(
                pluginsDir.resolve("retired.jar"),
                PluginManagementPackageFixture.pluginJarBytesWithReadme(
                        "dev.turboism.plugin.logfilter", "1.0.0", "# Retired"));

        final long classLoadersBefore = PluginArchiveMetadata.classLoaderCreateCount();
        final long readmeReadsBefore = PluginArchiveMetadata.readmeReadCount();

        final var identity = PluginArchiveMetadata.readIdentity(jar).orElseThrow();
        assertEquals("dev.example", identity.id());
        assertEquals("1.2.3", identity.version());
        assertTrue(PluginArchiveMetadata.readIdentity(retiredJar).isEmpty(), "retired plugin id must be rejected");

        final Path symlinkJar = pluginsDir.resolve("symlink-plugin.jar");
        try {
            Files.createSymbolicLink(symlinkJar, jar);
            assertTrue(PluginArchiveMetadata.readIdentity(symlinkJar).isEmpty(), "symlinked jar must be rejected");
        } catch (UnsupportedOperationException | SecurityException ignored) {
            // Symlinks unavailable on this filesystem.
        }

        final var resolved = InstalledPluginResolver.resolve(new ConfinedPluginFiles(home), pluginsDir, "dev.example");
        assertEquals(List.of(jar), resolved.jars());
        assertEquals(
                0L,
                PluginArchiveMetadata.classLoaderCreateCount() - classLoadersBefore,
                "lightweight identity read and resolver must not create URLClassLoader");
        assertEquals(
                0L,
                PluginArchiveMetadata.readmeReadCount() - readmeReadsBefore,
                "lightweight identity read and resolver must not decompress README");
    }
}
