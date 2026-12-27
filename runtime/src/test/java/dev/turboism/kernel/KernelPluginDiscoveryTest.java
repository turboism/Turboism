package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KernelPluginDiscoveryTest {

    private static final String PLUGIN_ID = "dev.example.duplicate";

    @TempDir
    Path temporary;

    @Test
    void checksApiFloorsAndRejectsLegacyRangesWithActualRuntimeVersion() throws Exception {
        final String current =
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion().toString();
        for (String range : List.of("[" + current + ",1.0.0)", "[0.1.0,0.2.0)", "[99.0.0,100.0.0)")) {
            final Path home = temporary.resolve("api-" + range.hashCode());
            final Path plugins = home.resolve("plugins");
            writePlugin(plugins.resolve("fixture.jar"), "1.0.0", range);
            final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
            try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
                final var candidates = new KernelPluginDiscovery(plugins, log).discover(failures);
                if (range.startsWith("[" + current + ",")) {
                    assertNotNull(candidates.get(PLUGIN_ID));
                    assertTrue(failures.isEmpty());
                } else {
                    assertTrue(candidates.isEmpty());
                    assertEquals("TURBOISM_API_INCOMPATIBLE", failures.get(0).code());
                    assertTrue(failures.get(0).message().contains("runtime is " + current));
                }
            }
        }
    }

    @Test
    void selectsHighestSemanticVersionAndReportsEveryLosingArtifact() throws Exception {
        final Path home = temporary.resolve("home");
        final Path plugins = home.resolve("plugins");
        writePlugin(plugins.resolve("a-lower.jar"), "2.9.0");
        writePlugin(plugins.resolve("m-highest.jar"), "10.0.0");
        writePlugin(plugins.resolve("z-lowest.jar"), "1.0.0");
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final PreviewPluginCandidate winner =
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID);

            assertEquals("10.0.0", winner.descriptor().version());
            assertEquals("m-highest.jar", winner.jar().getFileName().toString());
            assertEquals(List.of("a-lower.jar", "z-lowest.jar"), failureFilenames(failures));
            assertEquals(
                    List.of("DUPLICATE_PLUGIN_ID", "DUPLICATE_PLUGIN_ID"),
                    failures.stream()
                            .map(LocalPluginRuntime.PluginFailure::code)
                            .toList());
        }
    }

    @Test
    void usesLexicographicallyFirstFilenameToBreakEqualVersionTie() throws Exception {
        final Path home = temporary.resolve("tie-home");
        final Path plugins = home.resolve("plugins");
        writePlugin(plugins.resolve("z-plugin.jar"), "3.4.5");
        writePlugin(plugins.resolve("a-plugin.jar"), "3.4.5");
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final PreviewPluginCandidate winner =
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID);

            assertEquals("a-plugin.jar", winner.jar().getFileName().toString());
            assertEquals(List.of("z-plugin.jar"), failureFilenames(failures));
            assertEquals("DUPLICATE_PLUGIN_ID", failures.get(0).code());
        }
    }

    @Test
    void parallelDiscoveryPreservesWinnersFailureOrderAndLogsAcrossMixedJars() throws Exception {
        final Path home = temporary.resolve("parallel-home");
        final Path plugins = home.resolve("plugins");
        // Create in reverse filename order so directory enumeration cannot supply the ordering.
        writePlugin(plugins.resolve("z-lower.jar"), "2.0.0");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(plugins.resolve("g-invalid.jar")))) {
            add(output, "META-INF/turboism/plugin.json", "not json".getBytes(StandardCharsets.UTF_8));
        }
        writePlugin(plugins.resolve("f-tied.jar"), "10.0.0");
        writeCubismPlugin(plugins.resolve("e-independent.jar"), "not json", "dev.example.independent");
        writePlugin(plugins.resolve("d-highest.jar"), "10.0.0");
        Files.writeString(plugins.resolve("c-corrupt.jar"), "not a ZIP archive");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(plugins.resolve("b-missing.jar")))) {
            add(output, "unrelated.txt", new byte[0]);
        }
        writeCubismPlugin(plugins.resolve("a-lowest.jar"), null);

        List<LocalPluginRuntime.PluginFailure> expectedFailures = null;
        for (int attempt = 0; attempt < 10; attempt++) {
            final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
            final List<String> records = new ArrayList<>();
            try (KernelLog log = new KernelLog(
                    home.resolve("logs/turboism.log"),
                    Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                    (level, component, message, failure) ->
                            records.add("[" + level + "][" + component + "] " + message))) {
                final var candidates = new KernelPluginDiscovery(plugins, log).discover(failures);
                assertEquals(List.of(PLUGIN_ID, "dev.example.independent"), new ArrayList<>(candidates.keySet()));
                assertEquals(
                        "d-highest.jar",
                        candidates.get(PLUGIN_ID).jar().getFileName().toString());
                assertEquals("10.0.0", candidates.get(PLUGIN_ID).descriptor().version());
                assertEquals(
                        "e-independent.jar",
                        candidates
                                .get("dev.example.independent")
                                .jar()
                                .getFileName()
                                .toString());
            }
            assertEquals(
                    List.of(
                            "b-missing.jar",
                            "c-corrupt.jar",
                            "g-invalid.jar",
                            "a-lowest.jar",
                            "f-tied.jar",
                            "z-lower.jar"),
                    failureFilenames(failures));
            assertEquals(
                    List.of(
                            "PLUGIN_DESCRIPTOR_MISSING",
                            "PLUGIN_JAR_READ_FAILED",
                            "PLUGIN_META_INVALID_JSON",
                            "DUPLICATE_PLUGIN_ID",
                            "DUPLICATE_PLUGIN_ID",
                            "DUPLICATE_PLUGIN_ID"),
                    failures.stream()
                            .map(LocalPluginRuntime.PluginFailure::code)
                            .toList());
            if (expectedFailures == null) {
                expectedFailures = List.copyOf(failures);
            } else {
                assertEquals(expectedFailures, failures);
            }
            assertEquals(
                    List.of(
                            "[INFO][plugin-loader] Plugin " + PLUGIN_ID
                                    + " declares no Cubism Editor version support (META-INF/turboism/cubism-versions.json absent);"
                                    + " treated as undeclared — see compatibility/cubism/compatibility-matrix.json for derived support",
                            "[WARN][plugin-loader] Plugin dev.example.independent ships an unreadable"
                                    + " META-INF/turboism/cubism-versions.json; treated as undeclared"),
                    records);
        }
    }

    @Test
    void rejectsEmbeddedContractWithoutDescriptorDeclaration() throws Exception {
        final Path home = temporary.resolve("embedded-contract");
        final Path plugins = home.resolve("plugins");
        writePlugin(
                plugins.resolve("fixture.jar"),
                "1.0.0",
                "[0.67.0,1.0.0)",
                Map.of("META-INF/turboism/contracts/undeclared.jar", new byte[] {0}));
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            assertTrue(
                    new KernelPluginDiscovery(plugins, log).discover(failures).isEmpty());
        }
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", failures.get(0).code());
        assertEquals(PLUGIN_ID, failures.get(0).pluginId());
    }

    @Test
    void allowsEmptyContractDirectory() throws Exception {
        final Path home = temporary.resolve("empty-contract-directory");
        final Path plugins = home.resolve("plugins");
        writePlugin(
                plugins.resolve("fixture.jar"),
                "1.0.0",
                "[0.67.0,1.0.0)",
                Map.of("META-INF/turboism/contracts/", new byte[0]));
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            assertNotNull(
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID));
        }
        assertTrue(failures.isEmpty());
    }

    /**
     * Drop-in discovery matches managed admission: embedded public-event-contract
     * artifacts were never shipped, so a schema-v5 plugin declaring one is rejected
     * fail-closed during discovery instead of binding any artifact.
     */
    @Test
    void rejectsSchemaV5PluginWithDeclaredContractArtifact() throws Exception {
        final Path home = temporary.resolve("home");
        final Path plugins = home.resolve("plugins");
        writeContractedPlugin(plugins.resolve("provider.jar"));
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();

        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final Map<String, PreviewPluginCandidate> candidates =
                    new KernelPluginDiscovery(plugins, log).discover(failures);

            assertTrue(candidates.isEmpty());
            assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", failures.get(0).code());
            assertEquals("dev.example.provider", failures.get(0).pluginId());
        }
    }

    private void writeContractedPlugin(final Path jar) throws Exception {
        Files.createDirectories(jar.getParent());
        final byte[] artifact = contractArtifact();
        final String descriptor = """
            {"format":"turboism.plugin.meta","schemaVersion":5,
            "id":"dev.example.provider","name":"Provider","version":"0.1.0",
            "description":"test","entrypoints":["dev.example.provider.ProviderPlugin"],
            "turboismApi":"[0.67.0,1.0.0)","authors":[{"name":"Tests"}],
            "license":"Test","website":"https://turboism.dev","resources":[],
            "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
            "dependencies":[],"permissions":[],"capabilities":[],
            "environment":{"requiresCubism":false,"ui":"none"},
            "category":"workflow",
            "eventContracts":[{"id":"acme.events","version":"1.0.0",
              "artifact":"META-INF/turboism/contracts/acme-events-1.0.0.jar",
              "sha256":"%s"}]}
            """.formatted(HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(artifact)));
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            add(output, "dev/example/provider/ProviderPlugin.class", new byte[] {0});
            add(output, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            add(output, "META-INF/turboism/i18n/messages.properties", new byte[0]);
            add(output, "META-INF/turboism/contracts/acme-events-1.0.0.jar", artifact);
        }
    }

    @Test
    void logsUndeclaredCubismVersionSupportForCubismPlugin() throws Exception {
        final Path home = temporary.resolve("home");
        final Path plugins = home.resolve("plugins");
        writeCubismPlugin(plugins.resolve("cubist.jar"), null);
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            final PreviewPluginCandidate candidate =
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID);

            assertNotNull(candidate);
            assertTrue(failures.isEmpty());
        }
        assertTrue(
                records.stream().anyMatch(line -> line.contains("declares no Cubism Editor version support")),
                () -> "undeclared-sidecar note must reach the log: " + records);
    }

    @Test
    void staysQuietWhenCubismVersionsSidecarIsPresent() throws Exception {
        final Path home = temporary.resolve("home");
        final Path plugins = home.resolve("plugins");
        writeCubismPlugin(plugins.resolve("cubist.jar"), """
                {"format":"turboism.plugin-cubism-versions/v1","plugin":"dev.example.duplicate",
                "supportedVersions":["5.2.03","5.3.02"],"fullFeatureVersions":["5.3.02"]}
                """);
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            assertNotNull(
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID));
        }
        assertTrue(
                records.stream().noneMatch(line -> line.contains("Cubism")),
                () -> "declared sidecar must not log: " + records);
    }

    @Test
    void warnsWhenCubismVersionsSidecarIsMalformed() throws Exception {
        final Path home = temporary.resolve("home");
        final Path plugins = home.resolve("plugins");
        writeCubismPlugin(plugins.resolve("cubist.jar"), "not json");
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            assertNotNull(
                    new KernelPluginDiscovery(plugins, log).discover(failures).get(PLUGIN_ID));
        }
        assertTrue(
                records.stream().anyMatch(line -> line.startsWith("[WARN]") && line.contains("unreadable")),
                () -> "malformed sidecar must warn: " + records);
    }

    @Test
    void pythonPluginDiscoveryReadsCubismVersionsSidecarAndLogsLegacyTurboismApiWarning() throws Exception {
        final Path home = temporary.resolve("py-discovery-home");
        final Path plugins = home.resolve("plugins");
        Files.createDirectories(plugins);

        // 1. Python plugin with valid cubism-versions.json -> no Cubism log
        final Path declaredDir = plugins.resolve("py-declared");
        Files.createDirectories(declaredDir);
        Files.writeString(declaredDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(declaredDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py-declared",
                  "name": "Py Declared",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "workflow",
                  "environment": {"requiresCubism": true}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(declaredDir.resolve("cubism-versions.json"), """
                {"format":"turboism.plugin-cubism-versions/v1","plugin":"dev.example.py-declared",
                "supportedVersions":["5.2.03","5.3.04"]}
                """, StandardCharsets.UTF_8);

        // 2. Python plugin with absent cubism-versions.json -> INFO log
        final Path absentDir = plugins.resolve("py-absent");
        Files.createDirectories(absentDir);
        Files.writeString(absentDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(absentDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 3,
                  "id": "dev.example.py-absent",
                  "name": "Py Absent",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.70.0,1.0.0)",
                  "category": "workflow",
                  "environment": {"requiresCubism": true}
                }
                """, StandardCharsets.UTF_8);

        // 3. Python plugin with malformed cubism-versions.json + legacy v2 missing turboismApi -> WARN logs
        final Path malformedDir = plugins.resolve("py-malformed");
        Files.createDirectories(malformedDir);
        Files.writeString(malformedDir.resolve("main.py"), "def init(ctx): pass\n", StandardCharsets.UTF_8);
        Files.writeString(malformedDir.resolve("plugin.json"), """
                {
                  "schemaVersion": 2,
                  "id": "dev.example.py-malformed",
                  "name": "Py Malformed",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "environment": {"requiresCubism": true}
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(malformedDir.resolve("cubism-versions.json"), "not json", StandardCharsets.UTF_8);

        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();
        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            final Map<String, PreviewPluginCandidate> candidates =
                    new KernelPluginDiscovery(plugins, log).discover(failures);

            assertTrue(failures.isEmpty(), () -> "unexpected failures: " + failures);
            assertNotNull(candidates.get("dev.example.py-declared"));
            assertNotNull(candidates.get("dev.example.py-absent"));
            assertNotNull(candidates.get("dev.example.py-malformed"));
        }

        assertTrue(
                records.stream().noneMatch(line -> line.contains("dev.example.py-declared")),
                () -> "declared Python sidecar must not log: " + records);
        assertTrue(
                records.stream()
                        .anyMatch(line -> line.startsWith("[INFO]")
                                && line.contains("dev.example.py-absent")
                                && line.contains("cubism-versions.json absent")),
                () -> "absent Python sidecar must log INFO: " + records);
        assertTrue(
                records.stream()
                        .anyMatch(line -> line.startsWith("[WARN]")
                                && line.contains("dev.example.py-malformed")
                                && line.contains("unreadable cubism-versions.json")),
                () -> "malformed Python sidecar must log WARN: " + records);
        assertTrue(
                records.stream()
                        .anyMatch(line -> line.startsWith("[WARN]")
                                && line.contains("dev.example.py-malformed")
                                && line.contains("turboismApi")),
                () -> "legacy v2 missing turboismApi must log WARN: " + records);
    }

    @Test
    void logsUndeclaredCubismVersionSupportForPythonCubismPlugin() throws Exception {
        final Path home = temporary.resolve("py-absent-sidecar");
        final Path plugins = home.resolve("plugins");
        writePythonCubismPlugin(plugins.resolve("py-cubist"), "dev.example.py.absent", true, null);
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            final PreviewPluginCandidate candidate =
                    new KernelPluginDiscovery(plugins, log).discover(failures).get("dev.example.py.absent");

            assertNotNull(candidate);
            assertTrue(failures.isEmpty());
        }
        assertTrue(
                records.stream()
                        .anyMatch(line -> line.startsWith("[INFO]")
                                && line.contains("declares no Cubism Editor version support")
                                && line.contains("cubism-versions.json absent")),
                () -> "undeclared python sidecar note must reach INFO log: " + records);
    }

    @Test
    void staysQuietWhenPythonCubismVersionsSidecarIsPresent() throws Exception {
        final Path home = temporary.resolve("py-valid-sidecar");
        final Path plugins = home.resolve("plugins");
        writePythonCubismPlugin(plugins.resolve("py-cubist"), "dev.example.py.declared", true, """
                {"format":"turboism.plugin-cubism-versions/v1","plugin":"dev.example.py.declared",
                 "supportedVersions":["5.2.03","5.3.05"],"fullFeatureVersions":["5.3.05"]}
                """);
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            assertNotNull(
                    new KernelPluginDiscovery(plugins, log).discover(failures).get("dev.example.py.declared"));
            assertTrue(failures.isEmpty());
        }
        assertTrue(
                records.stream().noneMatch(line -> line.contains("Cubism")),
                () -> "declared python sidecar must not log: " + records);
    }

    @Test
    void warnsWhenPythonCubismVersionsSidecarIsMalformedWithoutBlockingLoad() throws Exception {
        final Path home = temporary.resolve("py-malformed-sidecar");
        final Path plugins = home.resolve("plugins");
        writePythonCubismPlugin(plugins.resolve("py-cubist"), "dev.example.py.malformed", true, "{bad json");
        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        final List<String> records = new ArrayList<>();

        try (KernelLog log = new KernelLog(
                home.resolve("logs/turboism.log"),
                Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                (level, component, message, failure) -> records.add("[" + level + "][" + component + "] " + message))) {
            assertNotNull(
                    new KernelPluginDiscovery(plugins, log).discover(failures).get("dev.example.py.malformed"));
            assertTrue(failures.isEmpty());
        }
        assertTrue(
                records.stream()
                        .anyMatch(
                                line -> line.startsWith("[WARN]") && line.contains("unreadable cubism-versions.json")),
                () -> "malformed python sidecar must warn: " + records);
    }

    private static void writePythonCubismPlugin(
            final Path pluginDir, final String pluginId, final boolean requiresCubism, final String sidecar)
            throws Exception {
        Files.createDirectories(pluginDir);
        final String manifest = """
                {
                  "format": "turboism.plugin.meta",
                  "schemaVersion": 3,
                  "id": "%s",
                  "name": "Python Cubism Fixture",
                  "version": "1.0.0",
                  "category": "workflow",
                  "language": "py",
                  "entry": "main.py",
                  "turboismApi": "[0.67.0,2.0.0)",
                  "environment": {"requiresCubism": %s, "ui": "none"}
                }
                """.formatted(pluginId, requiresCubism);
        Files.writeString(pluginDir.resolve("plugin.json"), manifest, StandardCharsets.UTF_8);
        Files.writeString(pluginDir.resolve("main.py"), "def enable(): pass\n", StandardCharsets.UTF_8);
        if (sidecar != null) {
            Files.writeString(pluginDir.resolve("cubism-versions.json"), sidecar, StandardCharsets.UTF_8);
        }
    }

    private byte[] contractArtifact() throws Exception {
        final Path sourceRoot = Files.createDirectories(temporary.resolve("src"));
        final Path classes = Files.createDirectories(temporary.resolve("classes"));
        final List<String> files = new ArrayList<>();
        for (final Map.Entry<String, String> source :
                Map.of("com.acme.events.Greeting", """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """).entrySet()) {
            final Path file = sourceRoot.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            files.add(file.toString());
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> arguments = new ArrayList<>(List.of(
                "-classpath", System.getProperty("java.class.path"),
                "-d", classes.toString()));
        arguments.addAll(files);
        if (compiler.run(null, null, null, arguments.toArray(new String[0])) != 0) {
            throw new IllegalStateException("fixture compilation failed");
        }
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream output = new JarOutputStream(bytes)) {
            try (var paths = Files.walk(classes)) {
                for (final Path file : paths.filter(Files::isRegularFile)
                        .sorted(Comparator.naturalOrder())
                        .toList()) {
                    add(output, classes.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
                }
            }
        }
        return bytes.toByteArray();
    }

    @Test
    void readCandidateClosesPluginJarImmediatelyAndReportsCorruptArchiveFailure() throws Exception {
        final Path home = temporary.resolve("close-and-corrupt");
        final Path plugins = home.resolve("plugins");
        final Path valid = plugins.resolve("valid.jar");
        writePlugin(valid, "1.0.0");
        final Path corrupt = plugins.resolve("corrupt.jar");
        Files.writeString(corrupt, "truncated-not-a-jar", StandardCharsets.UTF_8);

        final List<LocalPluginRuntime.PluginFailure> failures = new ArrayList<>();
        try (KernelLog log = new KernelLog(home.resolve("logs/turboism.log"))) {
            final var candidates = new KernelPluginDiscovery(plugins, log).discover(failures);
            assertNotNull(candidates.get(PLUGIN_ID));
            assertEquals(1, failures.size());
            assertEquals("PLUGIN_JAR_READ_FAILED", failures.get(0).code());
            assertEquals("corrupt.jar", failures.get(0).jar().getFileName().toString());
        }
        Files.delete(valid);
        assertTrue(Files.notExists(valid), "discovery must close plugin JAR handle immediately");
    }

    private static List<String> failureFilenames(final List<LocalPluginRuntime.PluginFailure> failures) {
        return failures.stream()
                .map(LocalPluginRuntime.PluginFailure::jar)
                .map(path -> path.getFileName().toString())
                .toList();
    }

    private static void writePlugin(final Path jar, final String version) throws Exception {
        writePlugin(jar, version, "[0.67.0,1.0.0)");
    }

    private static void writePlugin(final Path jar, final String version, final String apiRange) throws Exception {
        writePlugin(jar, version, apiRange, Map.of());
    }

    private static void writePlugin(
            final Path jar, final String version, final String apiRange, final Map<String, byte[]> extraEntries)
            throws Exception {
        Files.createDirectories(jar.getParent());
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            add(output, "dev/example/Fixture.class", new byte[] {0});
            add(
                    output,
                    "META-INF/turboism/plugin.json",
                    descriptor(version).replace("[0.67.0,1.0.0)", apiRange).getBytes(StandardCharsets.UTF_8));
            add(output, "META-INF/turboism/i18n/messages.properties", new byte[0]);
            for (var entry : extraEntries.entrySet()) {
                add(output, entry.getKey(), entry.getValue());
            }
        }
    }

    private static void writeCubismPlugin(final Path jar, final String sidecar) throws Exception {
        writeCubismPlugin(jar, sidecar, PLUGIN_ID);
    }

    private static void writeCubismPlugin(final Path jar, final String sidecar, final String pluginId)
            throws Exception {
        Files.createDirectories(jar.getParent());
        final String descriptor = """
            {"format":"turboism.plugin.meta","schemaVersion":2,"id":"%s","name":"Fixture","version":"1.0.0",
            "description":"test","entrypoints":["dev.example.Fixture"],"turboismApi":"[0.67.0,1.0.0)",
            "authors":[{"name":"Tests"}],"license":"Test","website":"https://turboism.dev","resources":[],
            "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},"dependencies":[],"permissions":[],
            "capabilities":[],"environment":{"requiresCubism":true,"ui":"none"}}
            """.formatted(pluginId);
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            add(output, "dev/example/Fixture.class", new byte[] {0});
            add(output, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            add(output, "META-INF/turboism/i18n/messages.properties", new byte[0]);
            if (sidecar != null) {
                add(output, "META-INF/turboism/cubism-versions.json", sidecar.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static String descriptor(final String version) {
        return """
            {"format":"turboism.plugin.meta","schemaVersion":2,"id":"%s","name":"Fixture","version":"%s",
            "description":"test","entrypoints":["dev.example.Fixture"],"turboismApi":"[0.67.0,1.0.0)",
            "authors":[{"name":"Tests"}],"license":"Test","website":"https://turboism.dev","resources":[],
            "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},"dependencies":[],"permissions":[],
            "capabilities":[],"environment":{"requiresCubism":false,"ui":"none"}}
            """.formatted(PLUGIN_ID, version);
    }

    private static void add(final JarOutputStream output, final String name, final byte[] bytes) throws Exception {
        output.putNextEntry(new JarEntry(name));
        output.write(bytes);
        output.closeEntry();
    }
}
