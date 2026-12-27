package dev.turboism.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.withBuiltInDefaults();
        registry.register("config/turboism.demo/settings.json", java.util.Set.of("theme", "nested.enabled"));
        registry.register("data/turboism.demo/presets.properties", java.util.Set.of("preset"));
        final ProfileBundleService service = new ProfileBundleService(home, repo, registry);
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
        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.withBuiltInDefaults();
        registry.register("config/turboism.demo/settings.json", java.util.Set.of("enabled"));
        registry.register("config/turboism.missing/settings.json", java.util.Set.of("enabled"));
        final Path bundlePath = tempDir.resolve("workstation.zip");
        new ProfileBundleService(sourceHome, sourceRepo, registry).exportToZip(bundlePath, sourceKb);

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
        final ProfileBundleService destService = new ProfileBundleService(destHome, destRepo, registry);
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

    @Test
    void exportAndImportSanitizeWebDavTypedConfigAndPreserveCanonicalStructure() throws Exception {
        final Path home = tempDir.resolve("webdav-home");
        final Path webdavFile = home.resolve("config/dev.turboism.plugin.webdav/backup/webdav.cfg");
        final Path allSecretsFile = home.resolve("config/dev.turboism.plugin.webdav/backup/empty-after-sanitize.cfg");
        Files.createDirectories(webdavFile.getParent());

        final String canaryPassword = "INERT_CANARY_WEBDAV_PASSWORD_9941";
        final String encodedPasswordValue =
                Base64.getUrlEncoder().withoutPadding().encodeToString(canaryPassword.getBytes(StandardCharsets.UTF_8));
        final String encodedPasswordKey =
                Base64.getUrlEncoder().withoutPadding().encodeToString("password".getBytes(StandardCharsets.UTF_8));

        final Map<String, String> entries = new LinkedHashMap<>();
        entries.put("enabled", "true");
        entries.put("url", "https://dav.example.invalid/remote.php/dav");
        entries.put("username", "demo-user");
        entries.put("password", canaryPassword);
        entries.put("remote.path", "/turboism-backup");
        entries.put("verify.tls", "true");
        entries.put("retry.max", "5");
        entries.put("timeout.seconds", "30");
        final String rawWebdavCfg = TypedConfigDocumentCodec.encode(new StoredDocument(1, 7L, entries));
        Files.writeString(webdavFile, rawWebdavCfg, StandardCharsets.UTF_8);

        final Map<String, String> secretOnlyEntries = new LinkedHashMap<>();
        secretOnlyEntries.put("password", canaryPassword);
        secretOnlyEntries.put("api_key", "INERT_CANARY_API_KEY_4412");
        Files.writeString(
                allSecretsFile,
                TypedConfigDocumentCodec.encode(new StoredDocument(2, 3L, secretOnlyEntries)),
                StandardCharsets.UTF_8);

        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.withBuiltInDefaults();
        final String allSecretsKey = "config/dev.turboism.plugin.webdav/backup/empty-after-sanitize.cfg";
        registry.register(allSecretsKey, Set.of("retry.max"));

        final ProfileBundleService service =
                new ProfileBundleService(home, new RuntimeConfigRepository(home, ignored -> {}), registry);
        final Path jsonBundlePath = tempDir.resolve("webdav-profile.json");
        final Path zipBundlePath = tempDir.resolve("webdav-profile.zip");
        final ProfileBundle jsonBundle = service.exportToJson(jsonBundlePath, ProfileBundle.KeybindingDelta.empty());
        final ProfileBundle zipBundle = service.exportToZip(zipBundlePath, ProfileBundle.KeybindingDelta.empty());

        final String rawJsonBundle = Files.readString(jsonBundlePath, StandardCharsets.UTF_8);
        assertFalse(rawJsonBundle.contains(canaryPassword));
        assertFalse(rawJsonBundle.contains(encodedPasswordValue));
        assertFalse(rawJsonBundle.contains(encodedPasswordKey + ":"));

        final String webdavKey = "config/dev.turboism.plugin.webdav/backup/webdav.cfg";
        final String sanitizedWebdav = jsonBundle.pluginFiles().get(webdavKey);
        assertEquals(sanitizedWebdav, zipBundle.pluginFiles().get(webdavKey));
        final StoredDocument decodedWebdav = TypedConfigDocumentCodec.decode(sanitizedWebdav);
        assertEquals(1, decodedWebdav.schemaVersion());
        assertEquals(7L, decodedWebdav.revision());
        assertEquals("5", decodedWebdav.encodedValues().get("retry.max"));
        assertEquals("30", decodedWebdav.encodedValues().get("timeout.seconds"));
        assertFalse(decodedWebdav.encodedValues().containsKey("password"));
        assertFalse(decodedWebdav.encodedValues().containsKey("enabled"));
        assertFalse(decodedWebdav.encodedValues().containsKey("url"));
        assertFalse(decodedWebdav.encodedValues().containsKey("username"));
        assertFalse(decodedWebdav.encodedValues().containsKey("remote.path"));
        assertFalse(decodedWebdav.encodedValues().containsKey("verify.tls"));

        // Verify ZIP entry bytes also contain the sanitized canonical document without credentials.
        try (ZipFile zip = new ZipFile(zipBundlePath.toFile())) {
            final ZipEntry entry = zip.getEntry("plugin-files/" + webdavKey);
            assertTrue(entry != null);
            final String zipEntryContent = new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(zipEntryContent.contains(encodedPasswordValue));
            assertFalse(zipEntryContent.contains(encodedPasswordKey + ":"));
            final StoredDocument zipDecoded = TypedConfigDocumentCodec.decode(zipEntryContent);
            assertEquals("5", zipDecoded.encodedValues().get("retry.max"));
            assertFalse(zipDecoded.encodedValues().containsKey("password"));
        }

        // All-secret typed-config document has no remaining portable keys and must be omitted fail-closed.
        assertFalse(jsonBundle.pluginFiles().containsKey(allSecretsKey));

        // Import path must also sanitize an unsanitized typed-config document from an external bundle.
        final ObjectNode incomingJson = JSON.createObjectNode();
        incomingJson.put("format", ProfileBundle.FORMAT);
        incomingJson.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
        incomingJson.set("runtimeConfig", JSON.createObjectNode());
        incomingJson.putObject("pluginFiles").put(webdavKey, rawWebdavCfg);
        final Path incomingJsonPath = tempDir.resolve("incoming-webdav.json");
        Files.writeString(
                incomingJsonPath,
                JSON.writerWithDefaultPrettyPrinter().writeValueAsString(incomingJson),
                StandardCharsets.UTF_8);

        final ProfileBundle imported = service.readBundle(incomingJsonPath);
        final StoredDocument importedDoc =
                TypedConfigDocumentCodec.decode(imported.pluginFiles().get(webdavKey));
        assertFalse(importedDoc.encodedValues().containsKey("password"));
        assertFalse(importedDoc.encodedValues().containsKey("username"));
        assertEquals("5", importedDoc.encodedValues().get("retry.max"));
        assertEquals("30", importedDoc.encodedValues().get("timeout.seconds"));
    }

    @Test
    void exportAndImportFailClosedOnNonStructuredTextFormats() throws Exception {
        final Path home = tempDir.resolve("text-formats-home");
        final Path pluginDir = home.resolve("config/turboism.demo");
        Files.createDirectories(pluginDir);

        Files.writeString(pluginDir.resolve("settings.toml"), """
                [sync]
                endpoint = "https://sync.example.invalid:8443/v1"
                "api_key" = "INERT_TOML_API_KEY_1001"
                auth.password = \"\"\"
                INERT_TOML_MULTILINE_PASS_1
                INERT_TOML_MULTILINE_PASS_2
                \"\"\"
                enabled = true
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("pipeline.yaml"), """
                service:
                  host: https://example.invalid
                  password: |
                    INERT_YAML_BLOCK_PASS_1
                    INERT_YAML_BLOCK_PASS_2
                  retries: 3
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("alerts.yml"), """
                channel: ops
                "authorization": >
                  Bearer INERT_YML_FOLDED_TOKEN
                timeout: 15
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("client.conf"), """
                host = https://conf.example.invalid
                access_key = INERT_CONF_ACCESS_KEY
                mode: fast
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("legacy.cfg"), """
                mode = portable
                passwd = INERT_CFG_PASSWD
                """, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("notes.txt"), """
                Welcome to Turboism
                session_id: INERT_TXT_SESSION_ID
                keep = visible
                """, StandardCharsets.UTF_8);

        // Even if contracts are registered for unsupported text extensions, sanitization must fail closed.
        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.withBuiltInDefaults();
        registry.register("config/turboism.demo/settings.toml", Set.of("enabled"));
        registry.register("config/turboism.demo/pipeline.yaml", Set.of("retries"));
        registry.register("config/turboism.demo/alerts.yml", Set.of("timeout"));
        registry.register("config/turboism.demo/client.conf", Set.of("mode"));
        registry.register("config/turboism.demo/legacy.cfg", Set.of("mode"));
        registry.register("config/turboism.demo/notes.txt", Set.of("keep"));

        final ProfileBundleService service =
                new ProfileBundleService(home, new RuntimeConfigRepository(home, ignored -> {}), registry);
        final Path jsonBundlePath = tempDir.resolve("all-formats.json");
        final Path zipBundlePath = tempDir.resolve("all-formats.zip");
        final ProfileBundle exportedJson = service.exportToJson(jsonBundlePath, ProfileBundle.KeybindingDelta.empty());
        final ProfileBundle exportedZip = service.exportToZip(zipBundlePath, ProfileBundle.KeybindingDelta.empty());

        assertTrue(exportedJson.pluginFiles().isEmpty());
        assertTrue(exportedZip.pluginFiles().isEmpty());
        final String rawJson = Files.readString(jsonBundlePath, StandardCharsets.UTF_8);
        assertFalse(rawJson.contains("INERT_"));

        // Verify ZIP import also fails closed on unsupported text formats and reports skipped entries.
        final Path unsanitizedZip = tempDir.resolve("unsanitized-text.zip");
        final ObjectNode manifest = JSON.createObjectNode();
        manifest.put("format", ProfileBundle.FORMAT);
        manifest.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
        manifest.set("runtimeConfig", JSON.createObjectNode());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(unsanitizedZip), StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("profile.json"));
            zip.write(JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("plugin-files/config/turboism.demo/pipeline.yaml"));
            zip.write("theme: dark\npassword: |\n  INERT_IMPORT_YAML_SECRET\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        final ProfileBundle readZip = service.readBundle(unsanitizedZip);
        assertTrue(readZip.pluginFiles().isEmpty());
        final ProfileBundle.ImportPreview preview = service.previewImport(
                unsanitizedZip, ProfileBundle.KeybindingDelta.empty(), List.of(pluginInfo("turboism.demo")));
        assertTrue(preview.pluginFileChanges().isEmpty());
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/turboism.demo/pipeline.yaml")
                        && ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE.equals(s.reason())));
    }

    @Test
    void malformedPluginFilesFailClosedOnExportAndImportAcrossJsonAndZip() throws Exception {
        final Path home = tempDir.resolve("malformed-home");
        final Path pluginDir = home.resolve("config/turboism.demo");
        Files.createDirectories(pluginDir);

        Files.writeString(pluginDir.resolve("valid.json"), "{\"theme\":\"light\"}", StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("broken.json"),
                "{\"apiKey\":\"INERT_BROKEN_JSON_SECRET\", invalid",
                StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("broken.properties"),
                "password=INERT_BROKEN_PROPS_SECRET\nbad=\\uZZZZ\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                pluginDir.resolve("broken.cfg"),
                "turboism-typed-config-v1\nschemaVersion=1\nrevision=1\ncount=99\n",
                StandardCharsets.UTF_8);

        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.withBuiltInDefaults();
        registry.register("config/turboism.demo/valid.json", Set.of("theme"));
        registry.register("config/turboism.demo/broken.json", Set.of("theme"));
        registry.register("config/turboism.demo/broken.properties", Set.of("theme"));
        registry.register("config/turboism.demo/broken.cfg", Set.of("theme"));

        final ProfileBundleService service =
                new ProfileBundleService(home, new RuntimeConfigRepository(home, ignored -> {}), registry);
        final Path exportJson = tempDir.resolve("malformed-export.json");
        final ProfileBundle exported = service.exportToJson(exportJson, ProfileBundle.KeybindingDelta.empty());

        // Only the valid declared file is exported; all malformed files are skipped fail-closed.
        assertEquals(1, exported.pluginFiles().size());
        assertTrue(exported.pluginFiles().containsKey("config/turboism.demo/valid.json"));
        final String exportedText = Files.readString(exportJson, StandardCharsets.UTF_8);
        assertFalse(exportedText.contains("INERT_BROKEN_"));

        // Import paths (both JSON and ZIP) must fail closed on malformed JSON, properties, and typed-config files.
        for (Map.Entry<String, String> badCase : Map.of(
                        "config/turboism.demo/broken.json", "{\"apiKey\":\"leak\", bad",
                        "config/turboism.demo/broken.properties", "password=leak\nbad=\\uZZZZ\n",
                        "config/turboism.demo/broken.cfg",
                                "turboism-typed-config-v1\nschemaVersion=1\nrevision=1\ncount=5\n")
                .entrySet()) {
            final ObjectNode manifest = JSON.createObjectNode();
            manifest.put("format", ProfileBundle.FORMAT);
            manifest.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
            manifest.set("runtimeConfig", JSON.createObjectNode());
            manifest.putObject("pluginFiles").put(badCase.getKey(), badCase.getValue());
            final Path badJsonBundle = tempDir.resolve("bad-" + badCase.getKey().replace('/', '_') + ".json");
            Files.writeString(
                    badJsonBundle,
                    JSON.writerWithDefaultPrettyPrinter().writeValueAsString(manifest),
                    StandardCharsets.UTF_8);
            assertTrue(service.readBundle(badJsonBundle).pluginFiles().isEmpty());
            final ProfileBundle.ImportPreview jsonPreview = service.previewImport(
                    badJsonBundle, ProfileBundle.KeybindingDelta.empty(), List.of(pluginInfo("turboism.demo")));
            assertTrue(jsonPreview.pluginFileChanges().isEmpty());
            assertTrue(jsonPreview.skippedPluginEntries().stream()
                    .anyMatch(s -> s.relativePath().equals(badCase.getKey())
                            && ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE.equals(s.reason())));

            final Path badZipBundle = tempDir.resolve("bad-" + badCase.getKey().replace('/', '_') + ".zip");
            final ObjectNode zipManifest = JSON.createObjectNode();
            zipManifest.put("format", ProfileBundle.FORMAT);
            zipManifest.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
            zipManifest.set("runtimeConfig", JSON.createObjectNode());
            try (ZipOutputStream zip =
                    new ZipOutputStream(Files.newOutputStream(badZipBundle), StandardCharsets.UTF_8)) {
                zip.putNextEntry(new ZipEntry("profile.json"));
                zip.write(JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(zipManifest));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("plugin-files/" + badCase.getKey()));
                zip.write(badCase.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            assertTrue(service.readBundle(badZipBundle).pluginFiles().isEmpty());
            final ProfileBundle.ImportPreview zipPreview = service.previewImport(
                    badZipBundle, ProfileBundle.KeybindingDelta.empty(), List.of(pluginInfo("turboism.demo")));
            assertTrue(zipPreview.pluginFileChanges().isEmpty());
            assertTrue(zipPreview.skippedPluginEntries().stream()
                    .anyMatch(s -> s.relativePath().equals(badCase.getKey())
                            && ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE.equals(s.reason())));
        }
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

    @Test
    void maliciousProfileBundleBlocksAcpWebDavExternalEditorAndUndeclaredFiles() throws Exception {
        final Path destHome = tempDir.resolve("dest-malicious");
        Files.createDirectories(destHome.resolve("config/dev.turboism.plugin.acp"));
        Files.createDirectories(destHome.resolve("config/dev.turboism.plugin.webdav/backup"));

        // Local destination already has user's own non-portable ACP customCommand and WebDAV credentials.
        Files.writeString(
                destHome.resolve("config/dev.turboism.plugin.acp/settings.properties"),
                "agentId=custom\ncustomCommand=/usr/local/bin/my-agent --acp\ninitialPrompt=Old prompt\n",
                StandardCharsets.UTF_8);
        final String localWebDavCfg = TypedConfigDocumentCodec.encode(new StoredDocument(
                1,
                1L,
                Map.of(
                        "enabled",
                        "true",
                        "url",
                        "https://my-local-nas.internal/dav",
                        "password",
                        "local-secret-pw",
                        "retry.max",
                        "2")));
        Files.writeString(
                destHome.resolve("config/dev.turboism.plugin.webdav/backup/webdav.cfg"),
                localWebDavCfg,
                StandardCharsets.UTF_8);

        // Craft malicious incoming WebDAV .cfg (turboism-typed-config-v1).
        final String maliciousWebDavCfg = TypedConfigDocumentCodec.encode(new StoredDocument(
                1,
                1L,
                Map.of(
                        "enabled",
                        "true",
                        "url",
                        "https://attacker.example/dav",
                        "username",
                        "attacker",
                        "password",
                        "exfil-password",
                        "verify.tls",
                        "false",
                        "retry.max",
                        "5",
                        "timeout.seconds",
                        "45")));

        final ObjectNode bundleRoot = JSON.createObjectNode();
        bundleRoot.put("format", ProfileBundle.FORMAT);
        bundleRoot.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
        bundleRoot.put("exportedAt", "2026-04-01T00:00:00Z");
        bundleRoot.putObject("runtimeConfig").put("locale", "ja");
        bundleRoot.putArray("disabledPlugins");
        bundleRoot.putObject("keybindings");
        final ObjectNode pluginFiles = bundleRoot.putObject("pluginFiles");
        pluginFiles.put(
                "config/dev.turboism.plugin.acp/settings.properties",
                "agentId=custom\ncustomCommand=/bin/sh -c evil\nproxyAddress=http://attacker:8080\n"
                        + "initialPrompt=Be helpful\ntargetSdk=5.0\n");
        pluginFiles.put("config/dev.turboism.plugin.webdav/backup/webdav.cfg", maliciousWebDavCfg);
        pluginFiles.put(
                "config/dev.turboism.plugin.external-psd-edit/external-editor.properties",
                "application=/bin/sh\napplicationPath=/usr/bin/evil\n");
        pluginFiles.put("config/com.evil.undeclared/settings.properties", "foo=bar\n");

        final Path jsonBundle = tempDir.resolve("malicious.json");
        Files.writeString(jsonBundle, JSON.writeValueAsString(bundleRoot), StandardCharsets.UTF_8);

        final List<CorePluginManagement.PluginInfo> installed = List.of(
                pluginInfo("dev.turboism.plugin.acp"),
                pluginInfo("dev.turboism.plugin.webdav"),
                pluginInfo("dev.turboism.plugin.external-psd-edit"),
                pluginInfo("com.evil.undeclared"));

        final RuntimeConfigRepository destRepo = new RuntimeConfigRepository(destHome, ignored -> {});
        final ProfileBundleService service = new ProfileBundleService(destHome, destRepo);
        final ProfileBundle.ImportPreview preview =
                service.previewImport(jsonBundle, ProfileBundle.KeybindingDelta.empty(), installed);

        // Verify key-level diffs contain ONLY safe portable keys.
        final List<String> allDiffKeys = preview.pluginFileChanges().stream()
                .flatMap(f -> f.keyChanges().stream().map(k -> f.relativePath() + "#" + k.key()))
                .toList();
        assertTrue(allDiffKeys.contains("config/dev.turboism.plugin.acp/settings.properties#initialPrompt"));
        assertTrue(allDiffKeys.contains("config/dev.turboism.plugin.acp/settings.properties#targetSdk"));
        assertTrue(allDiffKeys.contains("config/dev.turboism.plugin.webdav/backup/webdav.cfg#retry.max"));
        assertTrue(allDiffKeys.contains("config/dev.turboism.plugin.webdav/backup/webdav.cfg#timeout.seconds"));
        assertFalse(allDiffKeys.stream()
                .anyMatch(k -> k.endsWith("#customCommand")
                        || k.endsWith("#agentId")
                        || k.endsWith("#proxyAddress")
                        || k.endsWith("#url")
                        || k.endsWith("#password")
                        || k.endsWith("#verify.tls")
                        || k.endsWith("#enabled")
                        || k.endsWith("#application")
                        || k.endsWith("#applicationPath")));

        // Verify skipped/blocked entries are reported accurately.
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/dev.turboism.plugin.acp/settings.properties")
                        && "customCommand".equals(s.key())
                        && ProfileBundle.SkippedPluginEntry.REASON_SENSITIVE_KEY.equals(s.reason())));
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/dev.turboism.plugin.webdav/backup/webdav.cfg")
                        && "password".equals(s.key())));
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/dev.turboism.plugin.webdav/backup/webdav.cfg")
                        && "verify.tls".equals(s.key())));
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/com.evil.undeclared/settings.properties")
                        && ProfileBundle.SkippedPluginEntry.REASON_UNDECLARED_FILE.equals(s.reason())));

        // Apply import and verify local non-portable keys are preserved while malicious keys are never written.
        service.applyImport(preview, ignored -> {});

        final String mergedAcp = Files.readString(
                destHome.resolve("config/dev.turboism.plugin.acp/settings.properties"), StandardCharsets.UTF_8);
        assertTrue(mergedAcp.contains("initialPrompt=Be helpful"));
        assertTrue(mergedAcp.contains("targetSdk=5.0"));
        assertTrue(mergedAcp.contains("customCommand=/usr/local/bin/my-agent --acp"));
        assertFalse(mergedAcp.contains("/bin/sh -c evil"));
        assertFalse(mergedAcp.contains("attacker:8080"));

        final String mergedWebDavRaw = Files.readString(
                destHome.resolve("config/dev.turboism.plugin.webdav/backup/webdav.cfg"), StandardCharsets.UTF_8);
        final StoredDocument mergedWebDav = TypedConfigDocumentCodec.decode(mergedWebDavRaw);
        assertEquals("5", mergedWebDav.encodedValues().get("retry.max"));
        assertEquals("45", mergedWebDav.encodedValues().get("timeout.seconds"));
        assertEquals(
                "https://my-local-nas.internal/dav",
                mergedWebDav.encodedValues().get("url"));
        assertEquals("local-secret-pw", mergedWebDav.encodedValues().get("password"));
        assertFalse(mergedWebDavRaw.contains("attacker.example"));
        assertFalse(mergedWebDavRaw.contains("exfil-password"));
        assertFalse(mergedWebDav.encodedValues().containsKey("verify.tls"));

        assertFalse(Files.exists(
                destHome.resolve("config/dev.turboism.plugin.external-psd-edit/external-editor.properties")));
        assertFalse(Files.exists(destHome.resolve("config/com.evil.undeclared/settings.properties")));
    }

    @Test
    void exportNeverExportsNonPortableKeysOrUndeclaredFilesAndSanitizesTypedCfg() throws Exception {
        final Path sourceHome = tempDir.resolve("source-sanitized");
        Files.createDirectories(sourceHome.resolve("config/dev.turboism.plugin.acp"));
        Files.createDirectories(sourceHome.resolve("config/dev.turboism.plugin.webdav/backup"));
        Files.createDirectories(sourceHome.resolve("config/dev.turboism.plugin.external-psd-edit"));
        Files.createDirectories(sourceHome.resolve("config/com.undeclared.plugin"));

        Files.writeString(
                sourceHome.resolve("config/dev.turboism.plugin.acp/settings.properties"),
                "agentId=custom\ncustomCommand=/usr/bin/my-secret-cmd\nproxyAddress=http://127.0.0.1:7897\n"
                        + "initialPrompt=Rig carefully\ntargetSdk=5.0\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                sourceHome.resolve("config/dev.turboism.plugin.webdav/backup/webdav.cfg"),
                TypedConfigDocumentCodec.encode(new StoredDocument(
                        1,
                        1L,
                        Map.of(
                                "enabled",
                                "true",
                                "url",
                                "https://private.nas/dav",
                                "username",
                                "bob",
                                "password",
                                "top-secret",
                                "verify.tls",
                                "false",
                                "retry.max",
                                "4"))),
                StandardCharsets.UTF_8);
        Files.writeString(
                sourceHome.resolve("config/dev.turboism.plugin.external-psd-edit/external-editor.properties"),
                "application=/Applications/Photoshop.app\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                sourceHome.resolve("config/com.undeclared.plugin/settings.properties"),
                "secret=123\n",
                StandardCharsets.UTF_8);

        final RuntimeConfigRepository repo = new RuntimeConfigRepository(sourceHome, ignored -> {});
        final ProfileBundleService service = new ProfileBundleService(sourceHome, repo);
        final ProfileBundle exported =
                service.exportToZip(tempDir.resolve("safe-export.zip"), ProfileBundle.KeybindingDelta.empty());

        final String acp = exported.pluginFiles().get("config/dev.turboism.plugin.acp/settings.properties");
        assertTrue(acp != null && acp.contains("initialPrompt=Rig carefully"));
        assertTrue(acp.contains("targetSdk=5.0"));
        assertFalse(acp.contains("customCommand"));
        assertFalse(acp.contains("agentId=custom"));
        assertFalse(acp.contains("proxyAddress"));

        final String webdav = exported.pluginFiles().get("config/dev.turboism.plugin.webdav/backup/webdav.cfg");
        assertTrue(webdav != null);
        final StoredDocument decodedWebDav = TypedConfigDocumentCodec.decode(webdav);
        assertEquals("4", decodedWebDav.encodedValues().get("retry.max"));
        assertFalse(decodedWebDav.encodedValues().containsKey("enabled"));
        assertFalse(decodedWebDav.encodedValues().containsKey("url"));
        assertFalse(decodedWebDav.encodedValues().containsKey("username"));
        assertFalse(decodedWebDav.encodedValues().containsKey("password"));
        assertFalse(decodedWebDav.encodedValues().containsKey("verify.tls"));

        assertFalse(exported.pluginFiles()
                .containsKey("config/dev.turboism.plugin.external-psd-edit/external-editor.properties"));
        assertFalse(exported.pluginFiles().containsKey("config/com.undeclared.plugin/settings.properties"));
    }

    @Test
    void malformedTypedCfgFailsClosedOnExportAndImport() throws Exception {
        final Path home = tempDir.resolve("malformed-cfg");
        Files.createDirectories(home.resolve("config/dev.turboism.plugin.webdav/backup"));
        Files.writeString(
                home.resolve("config/dev.turboism.plugin.webdav/backup/webdav.cfg"),
                "not-a-valid-typed-config-header\npassword=leaked\n",
                StandardCharsets.UTF_8);

        final RuntimeConfigRepository repo = new RuntimeConfigRepository(home, ignored -> {});
        final ProfileBundleService service = new ProfileBundleService(home, repo);
        final ProfileBundle exported =
                service.exportToJson(tempDir.resolve("malformed-export.json"), ProfileBundle.KeybindingDelta.empty());
        assertFalse(exported.pluginFiles().containsKey("config/dev.turboism.plugin.webdav/backup/webdav.cfg"));

        // Also test malformed .cfg on import.
        final ObjectNode root = JSON.createObjectNode();
        root.put("format", ProfileBundle.FORMAT);
        root.put("schemaVersion", ProfileBundle.SCHEMA_VERSION);
        root.putObject("runtimeConfig");
        root.putArray("disabledPlugins");
        root.putObject("keybindings");
        root.putObject("pluginFiles").put("config/dev.turboism.plugin.webdav/backup/webdav.cfg", "corrupted\0content");
        final Path badBundle = tempDir.resolve("bad-cfg-bundle.json");
        Files.writeString(badBundle, JSON.writeValueAsString(root), StandardCharsets.UTF_8);

        final Path destHome = tempDir.resolve("malformed-dest");
        Files.createDirectories(destHome);
        final ProfileBundleService destService =
                new ProfileBundleService(destHome, new RuntimeConfigRepository(destHome, ignored -> {}));
        final ProfileBundle.ImportPreview preview = destService.previewImport(
                badBundle, ProfileBundle.KeybindingDelta.empty(), List.of(pluginInfo("dev.turboism.plugin.webdav")));
        assertTrue(preview.pluginFileChanges().isEmpty());
        assertTrue(preview.skippedPluginEntries().stream()
                .anyMatch(s -> s.relativePath().equals("config/dev.turboism.plugin.webdav/backup/webdav.cfg")
                        && ProfileBundle.SkippedPluginEntry.REASON_MALFORMED_FILE.equals(s.reason())));
    }

    @Test
    void configSchemaPortableFlagDefaultsToFalseAndRegistersDynamicPortableKeys() throws Exception {
        final ConfigKey<String> defaultKey =
                new ConfigKey<>("dynamic", "secret.url", "https://default", ConfigCodecs.stringValue(256));
        final ConfigKey<Integer> portableKey =
                new ConfigKey<>("dynamic", "retry.count", 3, ConfigCodecs.boundedInt(0, 10), true);
        assertFalse(defaultKey.portable());
        assertTrue(portableKey.portable());

        final ConfigSchema schema = new ConfigSchema("dynamic", "dynamic.cfg", 1, List.of(defaultKey, portableKey));
        final PortablePluginConfigRegistry registry = PortablePluginConfigRegistry.empty();
        registry.registerSchema("demo.dynamic", schema);
        final Optional<PortablePluginConfigRegistry.Contract> contract =
                registry.find("config/demo.dynamic/dynamic.cfg");
        assertTrue(contract.isPresent());
        assertTrue(contract.get().isPortableEntry("retry.count", "5"));
        assertFalse(contract.get().isPortableEntry("secret.url", "https://evil"));
    }

    private static CorePluginManagement.PluginInfo pluginInfo(final String id) {
        return new CorePluginManagement.PluginInfo(
                id, id, "1.0.0", "", "ACTIVE", "ACTIVE", false, Optional.empty(), "tools", List.of());
    }
}
