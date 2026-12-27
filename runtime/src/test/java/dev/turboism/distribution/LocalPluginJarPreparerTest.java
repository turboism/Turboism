package dev.turboism.distribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.descriptor.CubismVersionSidecar;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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

class LocalPluginJarPreparerTest {
    @TempDir
    Path root;

    @Test
    void stagesAValidDirectPluginJar() throws Exception {
        final Path source = root.resolve("sample.jar");
        Files.write(source, pluginJar("example.plugin", "1.0.0"));

        final LocalPluginJarPreparer.Prepared result = assertInstanceOf(
                LocalPluginJarPreparer.Prepared.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));

        assertEquals("example.plugin", result.value().descriptor().id());
        assertEquals("1.0.0", result.value().descriptor().version());
        assertTrue(Files.isRegularFile(result.value().stagedJar()));
        assertEquals(Files.size(source), result.value().jarSize());
        assertEquals(64, result.value().jarSha256().length());
    }

    @Test
    void stagesAPluginJarDeclaringAnUnboundedApiRange() throws Exception {
        final Path source = root.resolve("unbounded.jar");
        Files.write(source, pluginJar("example.plugin", "1.0.0", "[0.67.0,)"));

        final LocalPluginJarPreparer.Prepared result = assertInstanceOf(
                LocalPluginJarPreparer.Prepared.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));

        assertEquals("[0.67.0,)", result.value().descriptor().turboismApi());
    }

    @Test
    void rejectsAPluginJarWhoseApiRangeIsNotHalfOpen() throws Exception {
        final Path source = root.resolve("closed.jar");
        Files.write(source, pluginJar("example.plugin", "1.0.0", "[0.67.0,1.0.0]"));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));

        assertEquals("PLUGIN_META_BAD_VERSION_RANGE", rejected.code());
    }

    @Test
    void rejectsSourceMutationAfterSnapshot() throws Exception {
        final Path source = root.resolve("sample.jar");
        Files.write(source, pluginJar("example.plugin", "1.0.0"));
        final PackageAccess mutating = new PackageAccess() {
            @Override
            public void afterInitialHash(final Path path) throws java.io.IOException {
                Files.writeString(path, "changed");
            }
        };

        final LocalPluginJarPreparer.Preparation result =
                new LocalPluginJarPreparer(mutating).prepare(source, root.resolve("staging"));

        final LocalPluginJarPreparer.PreparationRejected rejected =
                assertInstanceOf(LocalPluginJarPreparer.PreparationRejected.class, result);
        assertEquals(DistributionErrors.PACKAGE_CHANGED, rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsSymbolicLinkSource() throws Exception {
        final Path target = root.resolve("target.jar");
        final Path source = root.resolve("linked.jar");
        Files.write(target, pluginJar("example.plugin", "1.0.0"));
        try {
            Files.createSymbolicLink(source, target);
        } catch (UnsupportedOperationException failure) {
            return;
        }

        final LocalPluginJarPreparer.Preparation result =
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging"));

        assertInstanceOf(LocalPluginJarPreparer.PreparationRejected.class, result);
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * A-1.R/R4 regression: an input shorter than an EOCD record fails the outer
     * raw-size gate with the historical {@code PACKAGE_TOO_LARGE} verdict —
     * never the structural {@code ARCHIVE_*} family wrapped as
     * {@code ARTIFACT_JAR_INVALID}.
     */
    @Test
    void rejectsArchiveShorterThanEocdAsPackageTooLarge() throws Exception {
        final Path source = root.resolve("short.jar");
        Files.write(source, new byte[21]);

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PACKAGE_TOO_LARGE", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * The same prologue verdict keeps the historical problem-path attribution:
     * the file itself, not the caller's logical display name.
     */
    @Test
    void shortArchiveAttributesTheFilePathNotTheLogicalName() throws Exception {
        final Path source = root.resolve("short.jar");
        Files.write(source, new byte[21]);

        final DistributionValidationException failure = assertThrows(
                DistributionValidationException.class,
                () -> new PluginJarInspector().inspect(source, "logical-name.jar"));
        assertEquals("PACKAGE_TOO_LARGE", failure.code());
        assertEquals(source.toString(), failure.problemPath());
    }

    /**
     * Embedded contract artifacts are unsupported: even a truncated one rejects
     * with the fail-closed verdict at entry scan, before any content rules apply.
     */
    @Test
    void rejectsTruncatedDeclaredContractArtifactAsRemoved() throws Exception {
        final byte[] artifact = new byte[21];
        final Path source = root.resolve("truncated-contract.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * A schema-v5 plugin embedding a declared contract artifact is no longer
     * admissible: the embedded contract machinery never shipped and admission
     * fails closed instead of binding any artifact.
     */
    @Test
    void rejectsSchemaV5PluginWithDeclaredContractArtifact() throws Exception {
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(com.acme.events.GreetingPayload payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """, "com.acme.events.GreetingPayload", """
                package com.acme.events;
                public record GreetingPayload(String text) {}
                """));
        final Path source = root.resolve("contracted.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));

        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * Any embedded contract artifact rejects at entry scan, so the declared-count
     * bound and per-artifact verification no longer apply: the first scanned
     * contract entry fails admission with the fail-closed verdict.
     */
    @Test
    void rejectsOversizedContractDeclarationCountAsRemoved() throws Exception {
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """));
        final String wrongSha = "0".repeat(64);
        final StringBuilder contracts = new StringBuilder();
        for (int i = 0; i < 33; i++) {
            if (i > 0) {
                contracts.append(',');
            }
            contracts.append("""
                {"id":"acme.events.c%d","version":"1.0.0",
                  "artifact":"META-INF/turboism/contracts/acme-%d.jar","sha256":"%s"}""".formatted(i, i, wrongSha));
        }
        final String descriptor = """
            {"format":"turboism.plugin.meta","schemaVersion":5,
            "id":"dev.example.provider","name":"dev.example.provider","version":"0.1.0",
            "description":"test","entrypoints":["dev.example.provider.ProviderPlugin"],
            "turboismApi":"[0.67.0,1.0.0)","authors":[{"name":"Tests"}],
            "license":"Test","website":"https://turboism.dev","resources":[],
            "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
            "dependencies":[],"permissions":[],"capabilities":[],
            "environment":{"requiresCubism":false,"ui":"none"},
            "category":"workflow","eventContracts":[%s]}
            """.formatted(contracts);
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            add(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            add(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Contracted\n".getBytes(StandardCharsets.UTF_8));
            add(jar, "dev/example/provider/ProviderPlugin.class", new byte[] {0});
            for (int i = 0; i < 33; i++) {
                add(jar, "META-INF/turboism/contracts/acme-" + i + ".jar", artifact);
            }
        }
        final Path source = root.resolve("overdeclared.jar");
        Files.write(source, output.toByteArray());

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsUndeclaredContractArtifact() throws Exception {
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """));
        final Path source = root.resolve("undeclared-contract.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, null, Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsNestedJarOutsideContractsDirectory() throws Exception {
        final Path source = root.resolve("nested-outside.jar");
        Files.write(
                source,
                v5ContractPluginJar(
                        "dev.example.provider", null, null, Map.of("lib/helper.jar", new byte[] {1, 2, 3})));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTENT_CONTAMINATION", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsContractArtifactWithMismatchedSha256() throws Exception {
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """));
        final Path source = root.resolve("wrong-hash.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, "0".repeat(64), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * A contract event type whose payload references a class that is neither part of
     * the artifact nor reachable through the SDK/JDK closure used to fail admission;
     * embedded artifacts are now rejected outright before any payload inspection.
     */
    @Test
    void rejectsContractArtifactViolatingPayloadClosure() throws Exception {
        final Path foreign = compileSources(root, Map.of("com.evil.External", """
                package com.evil;
                public record External(String marker) {}
                """));
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(com.evil.External smuggled)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """), foreign);
        final Path source = root.resolve("bad-payload.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsContractArtifactWithNonClassEntry() throws Exception {
        final byte[] artifact = contractArtifact(
                root,
                Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """),
                Map.of("com/acme/events/config.json", "{}".getBytes(StandardCharsets.UTF_8)));
        final Path source = root.resolve("non-class.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsContractArtifactWithMalformedClass() throws Exception {
        final byte[] artifact = contractArtifact(
                root,
                Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """),
                Map.of("com/acme/events/Broken.class", "not a class file".getBytes(StandardCharsets.UTF_8)));
        final Path source = root.resolve("malformed.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    @Test
    void rejectsOversizedContractArtifact() throws Exception {
        // The embedded artifact bytes are rejected before any size rule applies.
        final byte[] padding = new byte[9 * 1024 * 1024];
        new java.util.Random(7).nextBytes(padding);
        final byte[] artifact =
                contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(String payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """), Map.of("com/acme/events/Padding.class", padding));
        final Path source = root.resolve("oversized.jar");
        Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * A loose plugin class shadowing a contract member used to fail admission;
     * embedded artifacts now reject before any collision analysis.
     */
    @Test
    void rejectsLoosePluginClassShadowingContractMember() throws Exception {
        final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                package com.acme.events;
                public record Greeting(com.acme.events.GreetingPayload payload)
                    implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                """, "com.acme.events.GreetingPayload", """
                package com.acme.events;
                public record GreetingPayload(String text) {}
                """));
        final Path source = root.resolve("shadowed.jar");
        Files.write(
                source,
                v5ContractPluginJar(
                        "dev.example.provider",
                        artifact,
                        sha256Hex(artifact),
                        Map.of("com/acme/events/GreetingPayload.class", new byte[] {0})));

        final LocalPluginJarPreparer.PreparationRejected rejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
        assertEquals("PLUGIN_CONTRACT_ARTIFACTS_REMOVED", rejected.code());
        assertFalse(hasJar(root.resolve("staging")));
    }

    /**
     * Admission must never define, initialize, or execute contract classes — and it
     * no longer inspects embedded artifact bytes at all, so the armed initializer
     * stays untouched while the JAR rejects fail-closed.
     */
    @Test
    void contractPreflightDoesNotInitializeContractClasses() throws Exception {
        final String marker = "turboism.contract.preflight.clinit";
        System.clearProperty(marker);
        try {
            final byte[] artifact = contractArtifact(root, Map.of(EVENT_TYPE, """
                    package com.acme.events;
                    public record Greeting(String payload)
                        implements dev.turboism.sdk.event.EventBus.TurboismEvent {}
                    """, "com.acme.events.Armed", """
                    package com.acme.events;
                    public final class Armed {
                        static {
                            System.setProperty(
                                "turboism.contract.preflight.clinit", "fired");
                        }
                    }
                    """));
            final Path source = root.resolve("armed.jar");
            Files.write(source, v5ContractPluginJar("dev.example.provider", artifact, sha256Hex(artifact), Map.of()));

            assertInstanceOf(
                    LocalPluginJarPreparer.PreparationRejected.class,
                    new LocalPluginJarPreparer().prepare(source, root.resolve("staging")));
            assertNull(System.getProperty(marker), "admission must never initialize embedded contract classes");
        } finally {
            System.clearProperty(marker);
        }
    }

    private static boolean hasJar(final Path directory) throws Exception {
        if (!Files.isDirectory(directory)) return false;
        try (var paths = Files.list(directory)) {
            return paths.anyMatch(path -> path.getFileName().toString().endsWith(".jar"));
        }
    }

    private static byte[] pluginJar(final String id, final String version) throws Exception {
        return pluginJar(id, version, "[0.67.0,1.0.0)");
    }

    private static byte[] pluginJar(final String id, final String version, final String turboismApi) throws Exception {
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":2,"
                + "\"id\":\"" + id + "\",\"name\":\"Example\",\"version\":\"" + version + "\","
                + "\"description\":\"Example\",\"entrypoints\":[\"example.Plugin\"],"
                + "\"turboismApi\":\"" + turboismApi + "\",\"authors\":[{\"name\":\"Test\"}],"
                + "\"license\":\"Test\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"}}";
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            add(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            add(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Example\nplugin.description=Example\n".getBytes(StandardCharsets.UTF_8));
            add(jar, "example/Plugin.class", new byte[] {0});
        }
        return output.toByteArray();
    }

    private static void add(final JarOutputStream jar, final String name, final byte[] bytes) throws Exception {
        jar.putNextEntry(new JarEntry(name));
        jar.write(bytes);
        jar.closeEntry();
    }

    // -- schema-v5 contract fixtures, shared with PluginPackageRaceRegressionTest --

    static final String EVENT_TYPE = "com.acme.events.Greeting";
    static final String CONTRACT_ARTIFACT_PATH = "META-INF/turboism/contracts/acme-events-1.0.0.jar";

    /**
     * Builds a schema-v5 plugin JAR embedding {@code contractBytes} at
     * {@link #CONTRACT_ARTIFACT_PATH}. {@code declaredSha256} pins the artifact in the
     * descriptor; {@code null} embeds the bytes undeclared.
     */
    static byte[] v5ContractPluginJar(
            final String pluginId,
            final byte[] contractBytes,
            final String declaredSha256,
            final Map<String, byte[]> extraEntries)
            throws Exception {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            add(
                    jar,
                    "META-INF/turboism/plugin.json",
                    v5Descriptor(pluginId, declaredSha256).getBytes(StandardCharsets.UTF_8));
            add(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Contracted\n".getBytes(StandardCharsets.UTF_8));
            add(jar, "dev/example/provider/ProviderPlugin.class", new byte[] {0});
            if (contractBytes != null) {
                add(jar, CONTRACT_ARTIFACT_PATH, contractBytes);
            }
            for (final Map.Entry<String, byte[]> entry : extraEntries.entrySet()) {
                add(jar, entry.getKey(), entry.getValue());
            }
        }
        return output.toByteArray();
    }

    static String v5Descriptor(final String pluginId, final String declaredSha256) {
        final String contracts = declaredSha256 == null ? "" : """
            ,"eventExports":[{"id":"greeting","contractVersion":"1.0.0",
              "eventType":"com.acme.events.Greeting"}],
            "eventContracts":[{"id":"acme.events","version":"1.0.0",
              "artifact":"%s","sha256":"%s"}]
            """.formatted(CONTRACT_ARTIFACT_PATH, declaredSha256);
        return """
            {"format":"turboism.plugin.meta","schemaVersion":5,
            "id":"%s","name":"%s","version":"0.1.0",
            "description":"test","entrypoints":["dev.example.provider.ProviderPlugin"],
            "turboismApi":"[0.67.0,1.0.0)","authors":[{"name":"Tests"}],
            "license":"Test","website":"https://turboism.dev","resources":[],
            "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
            "dependencies":[],"permissions":[],"capabilities":[],
            "environment":{"requiresCubism":false,"ui":"none"},
            "category":"workflow"%s}
            """.formatted(pluginId, pluginId, contracts);
    }

    /** Compiles and packages a class-only contract artifact. */
    static byte[] contractArtifact(final Path workDir, final Map<String, String> sources, final Path... extraClasspath)
            throws Exception {
        return contractArtifact(workDir, sources, Map.of(), extraClasspath);
    }

    static byte[] contractArtifact(
            final Path workDir,
            final Map<String, String> sources,
            final Map<String, byte[]> extraEntries,
            final Path... extraClasspath)
            throws Exception {
        final Path classes = compileSources(workDir, sources, extraClasspath);
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            try (var paths = Files.walk(classes)) {
                for (final Path file : paths.filter(Files::isRegularFile)
                        .sorted(Comparator.naturalOrder())
                        .toList()) {
                    add(jar, classes.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
                }
            }
            for (final Map.Entry<String, byte[]> entry : extraEntries.entrySet()) {
                add(jar, entry.getKey(), entry.getValue());
            }
        }
        return output.toByteArray();
    }

    static Path compileSources(final Path workDir, final Map<String, String> sources, final Path... extraClasspath)
            throws Exception {
        final Path sourceRoot = Files.createDirectories(workDir.resolve("src-" + System.nanoTime()));
        final Path classes = Files.createDirectories(workDir.resolve("classes-" + System.nanoTime()));
        final List<String> files = new ArrayList<>();
        for (final Map.Entry<String, String> source : sources.entrySet()) {
            final Path file = sourceRoot.resolve(source.getKey().replace('.', '/') + ".java");
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            files.add(file.toString());
        }
        final StringBuilder classpath = new StringBuilder(System.getProperty("java.class.path"));
        for (final Path extra : extraClasspath) {
            classpath.append(java.io.File.pathSeparator).append(extra);
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> arguments =
                new ArrayList<>(List.of("-classpath", classpath.toString(), "-d", classes.toString()));
        arguments.addAll(files);
        if (compiler.run(null, null, null, arguments.toArray(new String[0])) != 0) {
            throw new IllegalStateException("fixture compilation failed");
        }
        return classes;
    }

    @Test
    void inspectForStagingReadsCubismSidecarInSingleScanAndPublishDoesNotRescan() throws Exception {
        final Path staging = Files.createDirectories(root.resolve("staging"));
        final byte[] jarBytes = pluginJarWithSidecar(
                "example.singlepass",
                "1.0.0",
                "[0.67.0,1.0.0)",
                "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\"example.singlepass\","
                        + "\"supportedVersions\":[\"5.3.05\"],\"fullFeatureVersions\":[\"5.3.05\"]}");
        final Path tempJar = Files.createTempFile(staging, "coord-download-", ".jar");
        Files.write(tempJar, jarBytes);
        final String jarSha = sha256Hex(jarBytes);

        final LocalPluginJarPreparer preparer = new LocalPluginJarPreparer();
        final long beforeInspect = PluginJarInspector.inspectCount();
        final LocalPluginJarPreparer.StagedInspectionPassed inspected = assertInstanceOf(
                LocalPluginJarPreparer.StagedInspectionPassed.class,
                preparer.inspectForStaging(tempJar, tempJar.toString()));
        assertEquals(beforeInspect + 1, PluginJarInspector.inspectCount());
        final CubismVersionSidecar.Read.Declared declared =
                assertInstanceOf(CubismVersionSidecar.Read.Declared.class, inspected.cubismSidecar());
        assertEquals(List.of("5.3.05"), declared.declaration().supportedVersions());

        final LocalPluginJarPreparer.Prepared published = assertInstanceOf(
                LocalPluginJarPreparer.Prepared.class,
                preparer.publishVerifiedStaged(tempJar, staging, inspected, jarSha, jarBytes.length));
        assertEquals(beforeInspect + 1, PluginJarInspector.inspectCount());
        assertFalse(Files.exists(tempJar), "Confined temp JAR should be atomically moved to final target");
        assertTrue(Files.isRegularFile(published.value().stagedJar()));
        assertEquals(jarSha, published.value().jarSha256());
        assertEquals(jarBytes.length, published.value().jarSize());

        // Malformed sidecar returns Read.Malformed without failing inspection
        final Path malformedJar = root.resolve("malformed-sidecar.jar");
        Files.write(
                malformedJar,
                pluginJarWithSidecar("example.malformed", "1.0.0", "[0.67.0,1.0.0)", "{\"format\":\"wrong\"}"));
        final LocalPluginJarPreparer.StagedInspectionPassed malformed = assertInstanceOf(
                LocalPluginJarPreparer.StagedInspectionPassed.class,
                preparer.inspectForStaging(malformedJar, malformedJar.toString()));
        final CubismVersionSidecar.Read.Malformed malformedVerdict =
                assertInstanceOf(CubismVersionSidecar.Read.Malformed.class, malformed.cubismSidecar());
        assertEquals("CUBISM_SIDECAR_BAD_FORMAT", malformedVerdict.code());

        // Oversized sidecar returns CUBISM_SIDECAR_TOO_LARGE without failing inspection
        final StringBuilder huge = new StringBuilder(CubismVersionSidecar.MAX_SIDECAR_BYTES + 16);
        final java.util.Random rng = new java.util.Random(7L);
        for (int i = 0; i < CubismVersionSidecar.MAX_SIDECAR_BYTES + 16; i++) {
            huge.append((char) ('a' + rng.nextInt(26)));
        }
        final Path oversizedJar = root.resolve("oversized-sidecar.jar");
        Files.write(
                oversizedJar, pluginJarWithSidecar("example.oversized", "1.0.0", "[0.67.0,1.0.0)", huge.toString()));
        final LocalPluginJarPreparer.StagedInspectionPassed oversized = assertInstanceOf(
                LocalPluginJarPreparer.StagedInspectionPassed.class,
                preparer.inspectForStaging(oversizedJar, oversizedJar.toString()));
        final CubismVersionSidecar.Read.Malformed oversizedVerdict =
                assertInstanceOf(CubismVersionSidecar.Read.Malformed.class, oversized.cubismSidecar());
        assertEquals("CUBISM_SIDECAR_TOO_LARGE", oversizedVerdict.code());
    }

    @Test
    void publishVerifiedStagedRejectsSymlinkAndSizeMismatchAndFallsBackOutsideStaging() throws Exception {
        final Path staging = Files.createDirectories(root.resolve("staging"));
        final byte[] jarBytes = pluginJar("example.confined", "1.0.0");
        final String jarSha = sha256Hex(jarBytes);
        final LocalPluginJarPreparer preparer = new LocalPluginJarPreparer();

        // External file (not inside stagingDirectory) falls back to safe isolated copy without moving source
        final Path externalJar = root.resolve("external.jar");
        Files.write(externalJar, jarBytes);
        final LocalPluginJarPreparer.StagedInspectionPassed inspected = assertInstanceOf(
                LocalPluginJarPreparer.StagedInspectionPassed.class,
                preparer.inspectForStaging(externalJar, externalJar.toString()));
        final LocalPluginJarPreparer.Prepared fallback = assertInstanceOf(
                LocalPluginJarPreparer.Prepared.class,
                preparer.publishVerifiedStaged(externalJar, staging, inspected, jarSha, jarBytes.length));
        assertTrue(Files.isRegularFile(externalJar), "Fallback copy must leave external source intact");
        assertTrue(Files.isRegularFile(fallback.value().stagedJar()));

        // Size mismatch rejected as PACKAGE_CHANGED
        final Path mismatched = Files.createTempFile(staging, "coord-download-", ".jar");
        Files.write(mismatched, jarBytes);
        final LocalPluginJarPreparer.PreparationRejected sizeRejected = assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                preparer.publishVerifiedStaged(mismatched, staging, inspected, jarSha, jarBytes.length - 1));
        assertEquals(DistributionErrors.PACKAGE_CHANGED, sizeRejected.code());

        // Symlink inside staging rejected
        final Path symlink = staging.resolve("linked.jar");
        try {
            Files.createSymbolicLink(symlink, externalJar);
        } catch (UnsupportedOperationException unsupported) {
            return;
        }
        assertInstanceOf(
                LocalPluginJarPreparer.PreparationRejected.class,
                preparer.publishVerifiedStaged(symlink, staging, inspected, jarSha, jarBytes.length));
    }

    private static byte[] pluginJarWithSidecar(
            final String pluginId, final String version, final String apiRange, final String sidecarJson)
            throws Exception {
        final String descriptor = """
                {"format":"turboism.plugin.meta","schemaVersion":3,
                "id":"%s","name":"%s","version":"%s",
                "description":"test","entrypoints":["example.Plugin"],
                "turboismApi":"%s","authors":[{"name":"Tests"}],
                "license":"Test","website":"https://turboism.dev","resources":[],
                "i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
                "dependencies":[],"permissions":[],"capabilities":[],
                "environment":{"requiresCubism":true,"ui":"none"},
                "category":"workflow"}
                """.formatted(pluginId, pluginId, version, apiRange);
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(output)) {
            add(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            add(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Test\n".getBytes(StandardCharsets.UTF_8));
            add(jar, "example/Plugin.class", new byte[] {0});
            if (sidecarJson != null) {
                add(jar, CubismVersionSidecar.ENTRY, sidecarJson.getBytes(StandardCharsets.UTF_8));
            }
        }
        return output.toByteArray();
    }

    static String sha256Hex(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
