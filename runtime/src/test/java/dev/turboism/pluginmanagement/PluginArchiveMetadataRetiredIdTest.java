package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Retired fake plugin ids must never surface through the plugin-management
 * metadata route either: {@link PluginArchiveMetadata} (installed-plugin
 * listing, pending-install matching) denies them with the same shared
 * {@link dev.turboism.core.plugin.PluginJarContract#RETIRED_PLUGIN_IDS} set
 * that the loader contract enforces, so a leftover retired JAR is neither
 * listed nor matched, on any distribution path.
 */
class PluginArchiveMetadataRetiredIdTest {

    private static final String RETIRED_ID = "dev.turboism.plugin.logfilter";
    private static final String SUCCESSOR_ID = "dev.turboism.plugin.clipmask-viewer";

    @TempDir
    Path home;

    @Test
    void retiredFakeIdsAreNeitherReadNorListedWhileRetainedIdsRemain() throws Exception {
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        Files.write(plugins.resolve("renamed-retired.jar"), archive(RETIRED_ID));
        Files.write(plugins.resolve("clipmask-viewer.jar"), archive(SUCCESSOR_ID));

        assertTrue(
                PluginArchiveMetadata.read(plugins.resolve("renamed-retired.jar"))
                        .isEmpty(),
                "retired id must not yield archive metadata");
        assertTrue(
                PluginArchiveMetadata.read(plugins.resolve("clipmask-viewer.jar"))
                        .isPresent(),
                "retained successor id must still yield archive metadata");

        final RuntimePluginManagementService service =
                RuntimePluginManagementService.withMetadataLocale(home, List::of, () -> Locale.ENGLISH, ignored -> {});
        final List<String> listed = service.plugins().stream()
                .map(RuntimePluginManagementService.PluginInfo::id)
                .filter(id -> !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(id))
                .toList();
        assertFalse(listed.contains(RETIRED_ID), "retired id must not be listed: " + listed);
        assertTrue(listed.contains(SUCCESSOR_ID), "retained successor id must be listed: " + listed);
    }

    /**
     * Plugin management must show one WebDAV row after the webdav-backup rename: an
     * upgraded install holding both the stale pre-rename {@code backup.jar} and the
     * replacement {@code webdav-backup.jar} lists only the replacement, so the user
     * never sees two entries for the same feature.
     */
    @Test
    void supersededWebdavBackupJarIsNotListedWhileItsReplacementIs() throws Exception {
        final Path plugins = Files.createDirectories(home.resolve("plugins"));
        Files.write(plugins.resolve("backup.jar"), archive("dev.turboism.plugin.backup"));
        Files.write(plugins.resolve("webdav-backup.jar"), archive("dev.turboism.plugin.webdav"));

        assertTrue(
                PluginArchiveMetadata.read(plugins.resolve("backup.jar")).isEmpty(),
                "the superseded id must not yield archive metadata");
        assertTrue(
                PluginArchiveMetadata.read(plugins.resolve("webdav-backup.jar")).isPresent(),
                "the replacement id must still yield archive metadata");

        final RuntimePluginManagementService service =
                RuntimePluginManagementService.withMetadataLocale(home, List::of, () -> Locale.ENGLISH, ignored -> {});
        final List<String> listed = service.plugins().stream()
                .map(RuntimePluginManagementService.PluginInfo::id)
                .filter(id -> !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(id))
                .toList();
        assertFalse(listed.contains("dev.turboism.plugin.backup"), "the superseded id must not be listed: " + listed);
        assertTrue(listed.contains("dev.turboism.plugin.webdav"), "the replacement id must be listed: " + listed);
        assertEquals(1, listed.size(), "exactly one WebDAV entry expected: " + listed);
    }

    @Test
    void corruptArchiveReturnsEmptyAndValidArchiveHandleIsClosedImmediately() throws Exception {
        final Path plugins = Files.createDirectories(home.resolve("plugins-corrupt"));
        final Path corrupt = plugins.resolve("corrupt.jar");
        Files.writeString(corrupt, "not a jar archive", StandardCharsets.UTF_8);
        assertTrue(PluginArchiveMetadata.read(corrupt).isEmpty(), "corrupt JAR must return empty metadata");

        final Path valid = plugins.resolve("valid.jar");
        Files.write(valid, archive(SUCCESSOR_ID));
        assertTrue(PluginArchiveMetadata.read(valid).isPresent(), "valid JAR must return metadata");
        Files.delete(valid);
        assertTrue(Files.notExists(valid), "metadata read must close plugin JAR handle immediately");
    }

    private static byte[] archive(final String id) throws Exception {
        final java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            jar.putNextEntry(new JarEntry("META-INF/turboism/plugin.json"));
            jar.write(descriptor(id));
            jar.closeEntry();
            jar.putNextEntry(new JarEntry("META-INF/turboism/i18n/messages.properties"));
            jar.write("plugin.name=Fixture\n".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        return output.toByteArray();
    }

    private static byte[] descriptor(final String id) {
        return ("{\n"
                        + "  \"format\": \"turboism.plugin.meta\",\n"
                        + "  \"schemaVersion\": 2,\n"
                        + "  \"id\": \"" + id + "\",\n"
                        + "  \"name\": \"Fixture\",\n"
                        + "  \"version\": \"1.0.0\",\n"
                        + "  \"description\": \"Fixture.\",\n"
                        + "  \"entrypoints\": [\"dev.example.FixturePlugin\"],\n"
                        + "  \"turboismApi\": \"[0.67.0,1.0.0)\",\n"
                        + "  \"authors\": [{\"name\": \"Turboism Contributors\"}],\n"
                        + "  \"license\": \"Project License\",\n"
                        + "  \"website\": \"https://turboism.dev\",\n"
                        + "  \"resources\": [],\n"
                        + "  \"i18n\": {\"baseName\": \"META-INF/turboism/i18n/messages\","
                        + " \"locales\": [\"en\", \"ja\", \"ko\", \"zh-Hans\", \"zh-Hant\"]},\n"
                        + "  \"dependencies\": [],\n"
                        + "  \"permissions\": [],\n"
                        + "  \"capabilities\": [],\n"
                        + "  \"environment\": {\"requiresCubism\": false, \"ui\": \"none\"}\n"
                        + "}\n")
                .getBytes(StandardCharsets.UTF_8);
    }
}
