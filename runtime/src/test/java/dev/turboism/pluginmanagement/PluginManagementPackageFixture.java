package dev.turboism.pluginmanagement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PluginManagementPackageFixture {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

    private PluginManagementPackageFixture() {}

    static byte[] packageBytes(final String id, final String version) throws Exception {
        final String entrypoint = "example.Plugin";
        final byte[] jar = jar(descriptor(id, version, entrypoint), entrypoint.replace('.', '/') + ".class");
        final String jarHash = sha256(jar);
        final Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("createdAt", Instant.parse("2026-07-30T00:00:00Z").toString());
        manifest.put(
                "files",
                List.of(Map.of(
                        "path", "plugin/plugin.jar", "role", "PLUGIN_JAR", "sha256", jarHash, "size", jar.length)));
        manifest.put("format", "turboism.distribution.plugin-package");
        manifest.put("packageId", id);
        manifest.put("packageKind", "PLUGIN");
        manifest.put("pluginDescriptorPath", "plugin/plugin.jar!/META-INF/turboism/plugin.json");
        manifest.put("schemaVersion", 1);
        manifest.put("version", version);
        return zip(
                Map.of("META-INF/turboism/package.json", JSON.writeValueAsBytes(manifest), "plugin/plugin.jar", jar));
    }

    static byte[] pluginJarBytes(final String id, final String version) throws Exception {
        final String entrypoint = "example.Plugin";
        return jar(descriptor(id, version, entrypoint), entrypoint.replace('.', '/') + ".class");
    }

    static byte[] pluginJarBytesWithReadme(final String id, final String version, final String readme)
            throws Exception {
        return pluginJarBytesWithReadmes(
                id, version, Map.of("META-INF/turboism/readme/README.md", readme.getBytes(StandardCharsets.UTF_8)));
    }

    static byte[] pluginJarBytesWithReadmes(final String id, final String version, final Map<String, byte[]> readmes)
            throws Exception {
        final String entrypoint = "example.Plugin";
        return jar(descriptor(id, version, entrypoint), entrypoint.replace('.', '/') + ".class", readmes);
    }

    static byte[] detailedPluginJarBytes(final String id, final String version) throws Exception {
        final String entrypoint = "example.Plugin";
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Detailed\",\"version\":\"" + version + "\",\"description\":\"Detail metadata\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test Author\",\"email\":\"test@example.test\"}],"
                + "\"license\":\"MIT\",\"website\":\"https://example.test/plugin\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[{\"id\":\"required.plugin\",\"type\":\"required\",\"version\":\"[1.0.0,2.0.0)\",\"ordering\":\"before\",\"reason\":\"Required feature\"}],"
                + "\"permissions\":[{\"id\":\"turboism.action.register\",\"scope\":\"application\",\"reason\":\"Test permission\"}],"
                + "\"capabilities\":[\"test.capability\"],\"environment\":{\"requiresCubism\":true,\"ui\":\"swing\"},"
                + "\"category\":\"development\",\"tags\":[\"detail\"]}";
        return jar(
                descriptor,
                entrypoint.replace('.', '/') + ".class",
                Map.of("README.md", "# Detailed plugin\n\nRendered **README**.".getBytes(StandardCharsets.UTF_8)));
    }

    /** Schema v3 plugin JAR with a declared classification, for installed-row tests. */
    static byte[] pluginJarBytesV3(
            final String id, final String version, final String category, final List<String> tags) throws Exception {
        final String entrypoint = "example.Plugin";
        return jar(descriptorV3(id, version, category, tags, entrypoint), entrypoint.replace('.', '/') + ".class");
    }

    /** Schema v3 plugin JAR with custom turboismApi, dependencies JSON array, and hotReload flag. */
    static byte[] pluginJarBytesWithManifest(
            final String id,
            final String version,
            final String turboismApi,
            final String dependenciesJson,
            final boolean hotReload)
            throws Exception {
        final String entrypoint = "example.Plugin";
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Example\",\"version\":\"" + version + "\",\"description\":\"Example\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"" + turboismApi + "\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"Test\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":" + dependenciesJson + ",\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"lifecycle\":{\"hotReload\":" + hotReload + "},"
                + "\"category\":\"workflow\",\"tags\":[\"test\"]}";
        return jar(descriptor, entrypoint.replace('.', '/') + ".class");
    }

    private static String descriptorV3(
            final String id,
            final String version,
            final String category,
            final List<String> tags,
            final String entrypoint) {
        final StringBuilder tagsJson = new StringBuilder();
        for (int index = 0; index < tags.size(); index++) {
            if (index > 0) tagsJson.append(',');
            tagsJson.append('\"').append(tags.get(index)).append('\"');
        }
        return "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Example\",\"version\":\"" + version + "\",\"description\":\"Example\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"Test\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"category\":\"" + category + "\",\"tags\":[" + tagsJson + "]}";
    }

    private static String descriptor(final String id, final String version, final String entrypoint) {
        return "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":2,\"id\":\"" + id
                + "\",\"name\":\"Example\",\"version\":\"" + version + "\",\"description\":\"Example\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"Test\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"}}";
    }

    private static byte[] jar(final String descriptor, final String entrypointPath) throws Exception {
        return jar(descriptor, entrypointPath, Map.of());
    }

    private static byte[] jar(
            final String descriptor, final String entrypointPath, final Map<String, byte[]> extraEntries)
            throws Exception {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            add(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            // The descriptor declares the base catalog; PluginJarContract requires it.
            add(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Example\nplugin.description=Example\n".getBytes(StandardCharsets.UTF_8));
            add(jar, entrypointPath, new byte[] {0});
            for (Map.Entry<String, byte[]> entry : extraEntries.entrySet()) {
                add(jar, entry.getKey(), entry.getValue());
            }
        }
        return output.toByteArray();
    }

    private static byte[] zip(final Map<String, byte[]> entries) throws Exception {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (var entry : entries.entrySet()) add(zip, entry.getKey(), entry.getValue());
        }
        return output.toByteArray();
    }

    private static void add(final java.util.zip.ZipOutputStream zip, final String name, final byte[] bytes)
            throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private static String sha256(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
