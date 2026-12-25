package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProfileBundleServiceTest {

    private static final ObjectMapper JSON = RuntimeJson.strict();

    @TempDir
    Path tempDir;

    @Test
    void exportToZipAndJsonStripsMachineLocalKeysSecretsAndNonPortableDirs() throws Exception {
        final Path home = tempDir.resolve("home-export");
        Files.createDirectories(home.resolve("config/turboism.demo"));
        Files.createDirectories(home.resolve("data/turboism.demo"));
        Files.createDirectories(home.resolve("config/turboism.mcp"));
        Files.createDirectories(home.resolve("state/turboism.mcp"));
        Files.createDirectories(home.resolve("cache/turboism.demo"));
        Files.createDirectories(home.resolve("logs/runtime"));
        Files.createDirectories(home.resolve("plugins"));

        final RuntimeConfigRepository repo = new RuntimeConfigRepository(home, ignored -> {});
        repo.update(root -> {
            root.put(RuntimeConfigKeys.WORKTREE_ID, "local-machine-wt");
            root.putArray(RuntimeConfigKeys.PLUGIN_DIRS).add("plugins").add("extra-local");
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS).add("turboism.demo");
            root.put(RuntimeConfigKeys.LOCALE, "ja");
            root.put(RuntimeConfigKeys.LOG_LEVEL, "DEBUG");
            root.put(RuntimeConfigKeys.SAFE_MODE, true);
            root.withObject(RuntimeConfigKeys.LAUNCHER)
                    .put(RuntimeConfigKeys.GRAAL_VM_PATH, "/opt/local/graalvm")
                    .put(RuntimeConfigKeys.GC, "zgc");
            root.withObject(RuntimeConfigKeys.HOOKS)
                    .withObject(RuntimeConfigKeys.STARTUP)
                    .put(RuntimeConfigKeys.SKIP_SPLASH, false);
            return root;
        });

        // Allowlisted plugin config with an embedded secret field that must be stripped.
        Files.writeString(
                home.resolve("config/turboism.demo/settings.json"),
                "{\"theme\":\"dark\",\"apiKey\":\"super-secret-123\",\"nested\":{\"bearerToken\":\"abc\",\"enabled\":true}}",
                StandardCharsets.UTF_8);
        Files.writeString(
                home.resolve("data/turboism.demo/presets.properties"),
                "preset=rigging\npassword=should-not-export\n",
                StandardCharsets.UTF_8);
        // Secret files and excluded directories that must never be exported.
        Files.writeString(home.resolve("config/turboism.mcp/mcp.token"), "secret-mcp-token", StandardCharsets.UTF_8);
        Files.writeString(home.resolve("state/turboism.mcp/mcp.token"), "state-secret-token", StandardCharsets.UTF_8);
        Files.writeString(home.resolve("cache/turboism.demo/cache.json"), "{\"cached\":true}", StandardCharsets.UTF_8);
        Files.writeString(home.resolve("logs/runtime/runtime.log"), "log line", StandardCharsets.UTF_8);
        Files.write(home.resolve("plugins/demo.jar"), new byte[] {1, 2, 3, 4});

        final ProfileBundle.KeybindingDelta kb = new ProfileBundle.KeybindingDelta(
                Map.of("turboism.demo\0run", "BOUND:Ctrl+Shift+R"),
                Map.of("native.save", "BOUND:Ctrl+Alt+S"),
                Map.of("native.save", "Ctrl+S"),
                List.of(new ProfileBundle.CustomNativeEntry("custom.1", "Custom Export", "Ctrl+E", 0)));

        final ProfileBundleService service = new ProfileBundleService(home, repo);
        final Path zipPath = tempDir.resolve("profile.zip");
        final Path jsonPath = tempDir.resolve("profile.json");
        final ProfileBundle exportedZip = service.exportToZip(zipPath, kb);
        final ProfileBundle exportedJson = service.exportToJson(jsonPath, kb);

        assertEquals(ProfileBundle.FORMAT, exportedZip.format());
        assertEquals(ProfileBundle.SCHEMA_VERSION, exportedZip.schemaVersion());
        assertFalse(exportedZip.runtimeConfig().has(RuntimeConfigKeys.WORKTREE_ID));
        assertFalse(exportedZip.runtimeConfig().has(RuntimeConfigKeys.PLUGIN_DIRS));
        assertFalse(exportedZip.runtimeConfig().path(RuntimeConfigKeys.LAUNCHER).has(RuntimeConfigKeys.GRAAL_VM_PATH));
        assertEquals(
                "ja", exportedZip.runtimeConfig().path(RuntimeConfigKeys.LOCALE).asText());
        assertEquals(
                "zgc",
                exportedZip
                        .runtimeConfig()
                        .path(RuntimeConfigKeys.LAUNCHER)
                        .path(RuntimeConfigKeys.GC)
                        .asText());
        assertEquals(List.of("turboism.demo"), exportedZip.disabledPlugins());

        // Secret keys stripped; secret files and state/cache/logs/plugins excluded.
        assertTrue(exportedZip.pluginFiles().containsKey("config/turboism.demo/settings.json"));
        assertTrue(exportedZip.pluginFiles().containsKey("data/turboism.demo/presets.properties"));
        assertEquals(2, exportedZip.pluginFiles().size());
        final String exportedSettings = exportedZip.pluginFiles().get("config/turboism.demo/settings.json");
        assertTrue(exportedSettings.contains("\"theme\""));
        assertFalse(exportedSettings.contains("super-secret-123"));
        assertFalse(exportedSettings.contains("apiKey"));
        assertFalse(exportedSettings.contains("bearerToken"));
        final String exportedProps = exportedZip.pluginFiles().get("data/turboism.demo/presets.properties");
        assertTrue(exportedProps.contains("preset=rigging"));
        assertFalse(exportedProps.contains("should-not-export"));

        // Verify ZIP entries do not include state/cache/logs/plugins/mcp.token.
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            assertTrue(zip.getEntry("profile.json") != null);
            assertTrue(zip.getEntry("plugin-files/config/turboism.demo/settings.json") != null);
            assertTrue(zip.getEntry("plugin-files/data/turboism.demo/presets.properties") != null);
            assertEquals(3, zip.size());
        }

        // Verify JSON bundle round-trips cleanly.
        final ProfileBundle readJson = service.readBundle(jsonPath);
        assertEquals(exportedJson.disabledPlugins(), readJson.disabledPlugins());
        assertEquals(exportedJson.keybindings(), readJson.keybindings());
        assertEquals(exportedJson.pluginFiles(), readJson.pluginFiles());
    }

    @Test
    void previewAndAtomicImportDetectsDiffsMissingPluginsAndPreservesLocalAndToleratedFields() throws Exception {
        // 1. Export from source workstation.
        final Path sourceHome = tempDir.resolve("source-home");
        Files.createDirectories(sourceHome.resolve("config/turboism.demo"));
        Files.createDirectories(sourceHome.resolve("config/turboism.missing"));
        final RuntimeConfigRepository sourceRepo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        sourceRepo.update(root -> {
            root.put(RuntimeConfigKeys.LOCALE, "zh-Hans");
            root.put(RuntimeConfigKeys.LOG_LEVEL, "WARN");
            root.putArray(RuntimeConfigKeys.DISABLED_PLUGINS)
                    .add("turboism.demo")
                    .add("turboism.missing");
            return root;
        });
        Files.writeString(
                sourceHome.resolve("config/turboism.demo/settings.json"), "{\"enabled\":true}", StandardCharsets.UTF_8);
        Files.writeString(
                sourceHome.resolve("config/turboism.missing/settings.json"),
                "{\"enabled\":true}",
                StandardCharsets.UTF_8);
        final ProfileBundle.KeybindingDelta sourceKb = new ProfileBundle.KeybindingDelta(
                Map.of(
                        "turboism.demo\0run", "BOUND:Ctrl+Shift+D",
                        "turboism.missing\0open", "BOUND:Ctrl+Shift+M"),
                Map.of(),
                Map.of(),
                List.of());
        final Path bundlePath = tempDir.resolve("workstation.zip");
        new ProfileBundleService(sourceHome, sourceRepo).exportToZip(bundlePath, sourceKb);

        // 2. Prepare destination workstation with machine-local fields AND a tolerated unsupported memoryProfile.
        final Path destHome = tempDir.resolve("dest-home");
        Files.createDirectories(destHome);
        final ObjectNode destInitial = RuntimeConfigRepository.defaults();
        destInitial.put(RuntimeConfigKeys.WORKTREE_ID, "dest-machine-wt");
        destInitial.putArray(RuntimeConfigKeys.PLUGIN_DIRS).add("custom-plugins");
        destInitial
                .withObject(RuntimeConfigKeys.LAUNCHER)
                .put(RuntimeConfigKeys.GRAAL_VM_PATH, "/local/dest/graalvm")
                .put(RuntimeConfigKeys.MEMORY_PROFILE, "futureTier64g");
        Files.writeString(
                destHome.resolve("config.json"),
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(destInitial),
                StandardCharsets.UTF_8);

        final RuntimeConfigRepository destRepo = new RuntimeConfigRepository(destHome, ignored -> {});
        final ProfileBundleService destService = new ProfileBundleService(destHome, destRepo);
        final List<CorePluginManagement.PluginInfo> installed = List.of(
                new CorePluginManagement.PluginInfo(
                        CorePluginManagement.CORE_PLUGIN_ID,
                        "Core",
                        "1.0.0",
                        "",
                        "ACTIVE",
                        "ACTIVE",
                        true,
                        Optional.empty(),
                        "system",
                        List.of()),
                new CorePluginManagement.PluginInfo(
                        "turboism.demo",
                        "Demo Plugin",
                        "1.0.0",
                        "Demo",
                        "ACTIVE",
                        "ACTIVE",
                        false,
                        Optional.empty(),
                        "modeling",
                        List.of()));

        final ProfileBundle.ImportPreview preview =
                destService.previewImport(bundlePath, ProfileBundle.KeybindingDelta.empty(), installed);

        assertTrue(preview.hasChanges());
        assertTrue(preview.restartRequired());
        assertTrue(preview.settingChanges().stream()
                .anyMatch(d -> d.key().equals("locale") && d.incomingValue().equals("zh-Hans")));
        assertTrue(preview.settingChanges().stream()
                .anyMatch(d -> d.key().equals("logLevel") && d.incomingValue().equals("WARN")));
        assertEquals(2, preview.keybindingChanges().size());
        assertEquals(1, preview.pluginStateChanges().size());
        assertEquals("turboism.demo", preview.pluginStateChanges().get(0).pluginId());
        assertTrue(preview.pluginStateChanges().get(0).currentEnabled());
        assertFalse(preview.pluginStateChanges().get(0).incomingEnabled());
        assertEquals(List.of("turboism.missing"), preview.missingPlugins());
        assertEquals(1, preview.pluginFileChanges().size());
        assertEquals(
                "config/turboism.demo/settings.json",
                preview.pluginFileChanges().get(0).relativePath());

        // Preview must not have modified disk yet.
        assertEquals("INFO", destRepo.read().path(RuntimeConfigKeys.LOG_LEVEL).asText());
        assertFalse(Files.exists(destHome.resolve("config/turboism.demo/settings.json")));

        // 3. Commit atomically.
        final AtomicReference<ProfileBundle.KeybindingDelta> committedKb = new AtomicReference<>();
        destService.applyImport(preview, committedKb::set);

        assertEquals(sourceKb, committedKb.get());
        final JsonNode diskConfig =
                JSON.readTree(Files.readString(destHome.resolve("config.json"), StandardCharsets.UTF_8));
        assertEquals("zh-Hans", diskConfig.path(RuntimeConfigKeys.LOCALE).asText());
        assertEquals("WARN", diskConfig.path(RuntimeConfigKeys.LOG_LEVEL).asText());
        assertEquals(
                "dest-machine-wt",
                diskConfig.path(RuntimeConfigKeys.WORKTREE_ID).asText());
        assertEquals(
                "custom-plugins",
                diskConfig.path(RuntimeConfigKeys.PLUGIN_DIRS).get(0).asText());
        assertEquals(
                "/local/dest/graalvm",
                diskConfig
                        .path(RuntimeConfigKeys.LAUNCHER)
                        .path(RuntimeConfigKeys.GRAAL_VM_PATH)
                        .asText());
        // Unrelated tolerated memoryProfile must be preserved on disk!
        assertEquals(
                "futureTier64g",
                diskConfig
                        .path(RuntimeConfigKeys.LAUNCHER)
                        .path(RuntimeConfigKeys.MEMORY_PROFILE)
                        .asText());
        // Installed plugin file written; missing plugin file skipped cleanly.
        assertTrue(Files.exists(destHome.resolve("config/turboism.demo/settings.json")));
        assertFalse(Files.exists(destHome.resolve("config/turboism.missing/settings.json")));
    }

    @Test
    void rejectsMalformedOversizedZipSlipSymlinkAndTooManyEntriesLeavingLocalFilesUnchanged() throws Exception {
        final Path home = tempDir.resolve("safe-home");
        final RuntimeConfigRepository repo = new RuntimeConfigRepository(home, ignored -> {});
        repo.read();
        final String originalConfig = Files.readString(home.resolve("config.json"), StandardCharsets.UTF_8);
        final ProfileBundleService service = new ProfileBundleService(home, repo);

        // 1. Malformed JSON.
        final Path malformed = tempDir.resolve("bad.json");
        Files.writeString(malformed, "{not-valid-json", StandardCharsets.UTF_8);
        final var malformedEx =
                assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(malformed));
        assertEquals(ProfileBundleService.ERROR_MALFORMED, malformedEx.errorCode());

        // 2. Unsupported schema version.
        final Path wrongSchema = tempDir.resolve("wrong-schema.json");
        Files.writeString(
                wrongSchema,
                "{\"format\":\"turboism.profile.bundle\",\"schemaVersion\":99,\"runtimeConfig\":{}}",
                StandardCharsets.UTF_8);
        final var schemaEx =
                assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(wrongSchema));
        assertEquals(ProfileBundleService.ERROR_UNSUPPORTED_SCHEMA, schemaEx.errorCode());

        // 3. Oversized file (> 2 MiB).
        final Path oversized = tempDir.resolve("huge.json");
        Files.write(oversized, new byte[(int) ProfileBundleService.MAX_TOTAL_BYTES + 16]);
        final var sizeEx = assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(oversized));
        assertEquals(ProfileBundleService.ERROR_TOO_LARGE, sizeEx.errorCode());

        // 4. Zip-slip traversal.
        final Path zipSlip = tempDir.resolve("zipslip.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipSlip), StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("../evil.txt"));
            zip.write("evil".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        final var slipEx = assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(zipSlip));
        assertEquals(ProfileBundleService.ERROR_PATH_TRAVERSAL, slipEx.errorCode());

        // 5. Too many ZIP entries (> 256).
        final Path tooMany = tempDir.resolve("toomany.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tooMany), StandardCharsets.UTF_8)) {
            for (int i = 0; i <= ProfileBundleService.MAX_ZIP_ENTRIES; i++) {
                zip.putNextEntry(new ZipEntry("plugin-files/config/turboism.demo/f" + i + ".txt"));
                zip.write('a');
                zip.closeEntry();
            }
        }
        final var countEx = assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(tooMany));
        assertEquals(ProfileBundleService.ERROR_TOO_MANY_ENTRIES, countEx.errorCode());

        // 6. ZIP containing Unix symlink entry.
        final Path symlinkZip = tempDir.resolve("symlink-entry.zip");
        Files.write(symlinkZip, buildMinimalZipWithUnixSymlinkEntry());
        final var zipSymEx =
                assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(symlinkZip));
        assertEquals(ProfileBundleService.ERROR_SYMLINK, zipSymEx.errorCode());

        // 7. Input path itself is a symlink.
        final Path symlinkFile = tempDir.resolve("link.json");
        Files.createSymbolicLink(symlinkFile, wrongSchema);
        final var fileSymEx =
                assertThrows(ProfileBundle.ValidationException.class, () -> service.readBundle(symlinkFile));
        assertEquals(ProfileBundleService.ERROR_SYMLINK, fileSymEx.errorCode());

        // Local config.json must remain byte-for-byte unchanged.
        assertEquals(originalConfig, Files.readString(home.resolve("config.json"), StandardCharsets.UTF_8));
    }

    /** Constructs a minimal valid ZIP byte stream whose single entry has Unix symlink mode 0120777. */
    private static byte[] buildMinimalZipWithUnixSymlinkEntry() throws IOException {
        final byte[] name = "profile.json".getBytes(StandardCharsets.UTF_8);
        final byte[] data = "/etc/passwd".getBytes(StandardCharsets.UTF_8);
        final CRC32 crc = new CRC32();
        crc.update(data);
        final int crcVal = (int) crc.getValue();

        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Local file header
        final ByteBuffer lfh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
        lfh.putInt(0x04034b50);
        lfh.putShort((short) 20);
        lfh.putShort((short) 0);
        lfh.putShort((short) 0); // stored
        lfh.putShort((short) 0);
        lfh.putShort((short) 0);
        lfh.putInt(crcVal);
        lfh.putInt(data.length);
        lfh.putInt(data.length);
        lfh.putShort((short) name.length);
        lfh.putShort((short) 0);
        out.write(lfh.array());
        out.write(name);
        out.write(data);

        final int cdOffset = out.size();
        // Central directory header with Unix symlink external file attributes (0120777 << 16)
        final ByteBuffer cdh = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
        cdh.putInt(0x02014b50);
        cdh.putShort((short) ((3 << 8) | 20)); // Unix + version 2.0
        cdh.putShort((short) 20);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putInt(crcVal);
        cdh.putInt(data.length);
        cdh.putInt(data.length);
        cdh.putShort((short) name.length);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putShort((short) 0);
        cdh.putInt(0120777 << 16);
        cdh.putInt(0);
        out.write(cdh.array());
        out.write(name);

        final int cdSize = out.size() - cdOffset;
        final ByteBuffer eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0x06054b50);
        eocd.putShort((short) 0);
        eocd.putShort((short) 0);
        eocd.putShort((short) 1);
        eocd.putShort((short) 1);
        eocd.putInt(cdSize);
        eocd.putInt(cdOffset);
        eocd.putShort((short) 0);
        out.write(eocd.array());
        return out.toByteArray();
    }
}
