package dev.turboism.plugin.mcp.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.TurboismMcpBridge;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class McpStdioBridgeTest {

    @TempDir
    Path stateDir;

    @Test
    void liveBridgeRequiresExplicitProjectWriteAccess() throws Exception {
        final Path preference = stateDir.resolve("project-access");
        assertFalse(TurboismMcpBridge.permitsWrites(preference));
        Files.writeString(preference, "write");
        assertTrue(TurboismMcpBridge.permitsWrites(preference));
        Files.writeString(preference, "read");
        assertFalse(TurboismMcpBridge.permitsWrites(preference));
        assertTrue(TurboismMcpBridge.permitsWrites(null));
    }

    @Test
    void publishesABridgeSourceBoundToTheStateDirectory() throws Exception {
        final Path bridge = McpStdioBridge.publish(stateDir);

        assertEquals(stateDir.resolve(McpStdioBridge.FILE_NAME), bridge);
        final String source = Files.readString(bridge, StandardCharsets.UTF_8);
        assertTrue(source.contains(javaSourceLiteral(stateDir.toAbsolutePath().toString())));
        assertTrue(source.contains("mcp.token"));
        assertTrue(source.contains("mcp-connection.json"));
        assertTrue(source.contains("\"Authorization\""));
        assertTrue(source.contains("\"Bearer \""));
        assertTrue(source.contains("class TurboismMcpBridge"));

        // An unchanged source is not republished.
        final long written = Files.getLastModifiedTime(bridge).toMillis();
        assertEquals(bridge, McpStdioBridge.publish(stateDir));
        assertEquals(written, Files.getLastModifiedTime(bridge).toMillis());
    }

    /**
     * The published bridge must stay pure US-ASCII: external clients compile it with
     * {@code java TurboismMcpBridge.java} under their own platform codepage.
     */
    @Test
    void publishedBridgeStaysPureAsciiEvenUnderANonAsciiStateDirectory(@TempDir final Path root) throws Exception {
        final Path localized = Files.createDirectory(root.resolve("\u30e6\u30fc\u30b6\u30fc\u30d5\u30a9\u30eb\u30c0"));

        final String source = Files.readString(McpStdioBridge.publish(localized), StandardCharsets.UTF_8);

        assertTrue(source.chars().allMatch(codeUnit -> codeUnit < 0x80), "bridge source must not carry non-ASCII text");
        assertTrue(source.contains("\\u30e6"), "a non-ASCII path character must be escaped, not written raw");
    }

    @Test
    void publishedBridgeCompilesAsAStandaloneSourceFile() throws Exception {
        final javax.tools.JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        org.junit.jupiter.api.Assumptions.assumeTrue(compiler != null, "system Java compiler unavailable");
        final Path bridge = McpStdioBridge.publish(stateDir);
        assertEquals(0, compiler.run(null, null, null, bridge.toString()));
    }

    @Test
    void launchDescriptorTargetsTheCompiledBridgeInsideThePluginClasses() throws Exception {
        final CapturingPluginLogger logger = new CapturingPluginLogger();

        final Optional<dev.turboism.sdk.mcp.McpStdioLaunch> launch = McpStdioBridge.launch(stateDir, logger);

        assertTrue(launch.isPresent());
        final dev.turboism.sdk.mcp.McpStdioLaunch descriptor = launch.orElseThrow();
        final Path expectedLauncher = Path.of(System.getProperty("java.home"), "bin", javaExecutable());
        assertEquals(expectedLauncher.toAbsolutePath().normalize().toString(), descriptor.command());
        assertTrue(Files.isRegularFile(Path.of(descriptor.command())));
        assertEquals(4, descriptor.args().size());
        assertEquals("-cp", descriptor.args().get(0));
        assertTrue(Files.exists(Path.of(descriptor.args().get(1))));
        assertEquals(McpStdioBridge.MAIN_CLASS, descriptor.args().get(2));
        assertEquals(
                stateDir.toAbsolutePath().normalize().toString(),
                descriptor.args().get(3));
        assertTrue(logger.warnings.isEmpty());
    }

    @Test
    void launchDescriptorPinsExplicitInstanceIdWhenProvided() {
        final CapturingPluginLogger logger = new CapturingPluginLogger();

        final dev.turboism.sdk.mcp.McpStdioLaunch descriptor =
                McpStdioBridge.launch(stateDir, "inst-abc123", logger).orElseThrow();

        assertEquals(6, descriptor.args().size());
        assertEquals("-cp", descriptor.args().get(0));
        assertEquals(McpStdioBridge.MAIN_CLASS, descriptor.args().get(2));
        assertEquals(
                stateDir.toAbsolutePath().normalize().toString(),
                descriptor.args().get(3));
        assertEquals("--instance", descriptor.args().get(4));
        assertEquals("inst-abc123", descriptor.args().get(5));
        assertTrue(logger.warnings.isEmpty());
    }

    @Test
    void launchCarriesNoTokenMaterialInCommandOrArgs() throws Exception {
        final String token = "ab12cd34".repeat(8);
        Files.writeString(stateDir.resolve(McpAccessToken.FILE_NAME), token + "\n");

        final dev.turboism.sdk.mcp.McpStdioLaunch descriptor =
                McpStdioBridge.launch(stateDir, new CapturingPluginLogger()).orElseThrow();

        assertFalse(descriptor.command().contains(token));
        descriptor.args().forEach(arg -> assertFalse(arg.contains(token)));
        assertFalse(descriptor.toString().contains(token));
    }

    @Test
    void launchFailsClosedAndWarnsOnceWithoutPathsWhenInputsAreMissing() {
        final CapturingPluginLogger logger = new CapturingPluginLogger();
        final Path missing = stateDir.resolve("does-not-exist");

        assertTrue(McpStdioBridge.launch(stateDir, logger, null, temporaryCodeSource())
                .isEmpty());
        assertTrue(McpStdioBridge.launch(stateDir, logger, missing, temporaryCodeSource())
                .isEmpty());
        assertTrue(McpStdioBridge.launch(stateDir, logger, javaLauncher(), null).isEmpty());
        assertTrue(
                McpStdioBridge.launch(stateDir, logger, javaLauncher(), missing).isEmpty());

        assertEquals(4, logger.warnings.size());
        logger.warnings.forEach(warning -> {
            assertFalse(warning.contains(stateDir.toAbsolutePath().toString()));
            assertFalse(warning.contains("mcp.token"));
        });
    }

    @Test
    void launchDescriptorArgsSurviveAPathWithSpaces() throws Exception {
        final Path spacedState = Files.createDirectory(stateDir.resolve("spaced state dir"));
        final Path spacedCodeSource = Files.createDirectory(stateDir.resolve("code source"));
        final Path launcher = javaLauncher();
        org.junit.jupiter.api.Assumptions.assumeTrue(launcher != null, "no JVM launcher in test");

        final dev.turboism.sdk.mcp.McpStdioLaunch descriptor = McpStdioBridge.launch(
                        spacedState, new CapturingPluginLogger(), launcher, spacedCodeSource)
                .orElseThrow();

        assertEquals(
                spacedCodeSource.toAbsolutePath().normalize().toString(),
                descriptor.args().get(1));
        assertEquals(
                spacedState.toAbsolutePath().normalize().toString(),
                descriptor.args().get(3));
    }

    private static Path javaLauncher() {
        final String executable = System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("win")
                ? "java.exe"
                : "java";
        final Path launcher = Path.of(System.getProperty("java.home"), "bin", executable);
        return Files.isRegularFile(launcher) ? launcher : null;
    }

    private static String javaExecutable() {
        return System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("win")
                ? "java.exe"
                : "java";
    }

    private Path temporaryCodeSource() {
        return stateDir;
    }

    /** Encodes a path the way the publisher must: every non-printable or non-ASCII unit escaped. */
    private static String javaSourceLiteral(final String value) {
        final StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            final char c = value.charAt(index);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                default -> {
                    if (c < 0x20 || c >= 0x7F) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static final class CapturingPluginLogger implements dev.turboism.sdk.plugin.PluginLogger {
        private final List<String> warnings = new java.util.ArrayList<>();

        @Override
        public void debug(final String message) {}

        @Override
        public void info(final String message) {}

        @Override
        public void warn(final String message) {
            warnings.add(message);
        }

        @Override
        public void error(final String message) {}

        @Override
        public void error(final String message, final Throwable throwable) {}
    }

    @Test
    void clientConfigTargetsThePublishedBridge() {
        final Map<String, Object> config = McpStdioBridge.clientConfig(stateDir);
        assertEquals("java", config.get("command"));
        assertEquals(
                List.of(stateDir.resolve(McpStdioBridge.FILE_NAME)
                        .toAbsolutePath()
                        .toString()),
                config.get("args"));
        final String json = McpStdioBridge.clientConfigJson(stateDir);
        final Map<String, ?> parsed = Json.parseObject(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(config, parsed);
        assertTrue(json.startsWith("{") && json.endsWith("}"));
    }

    @Test
    void bridgeParsesNewShapeScopeFlagsWhileKeepingPositionalCompatibility() {
        final Path access = stateDir.resolve("project-access");
        final TurboismMcpBridge.Options legacy = TurboismMcpBridge.parseArguments(
                new String[] {stateDir.toString(), access.toString(), "--portable-tool-names"});
        assertEquals(stateDir, legacy.stateDir());
        assertEquals(access, legacy.accessFile());
        assertTrue(legacy.portableNames());
        assertNull(legacy.toolShape());
        assertNull(legacy.toolScope());
        assertFalse(legacy.strictScope());

        final TurboismMcpBridge.Options configured = TurboismMcpBridge.parseArguments(new String[] {
            stateDir.toString(),
            "--tool-shape=grouped",
            "--tool-scope=modeling",
            "--strict-scope",
            "--portable-tool-names"
        });
        assertEquals(stateDir, configured.stateDir());
        assertNull(configured.accessFile());
        assertTrue(configured.portableNames());
        assertEquals("grouped", configured.toolShape());
        assertEquals("modeling", configured.toolScope());
        assertTrue(configured.strictScope());

        final TurboismMcpBridge.Options flagsOnly = TurboismMcpBridge.parseArguments(
                new String[] {"--tool-shape=MINIMAL", "--tool-scope=READ_ONLY", "--strict-scope=false"});
        assertEquals("minimal", flagsOnly.toolShape());
        assertEquals("read_only", flagsOnly.toolScope());
        assertFalse(flagsOnly.strictScope());

        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.parseArguments(new String[] {"--tool-shape=unknown"}));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.parseArguments(new String[] {"--tool-scope=invalid"}));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.parseArguments(new String[] {"--strict-scope=maybe"}));
        assertThrows(
                IllegalArgumentException.class,
                () -> TurboismMcpBridge.parseArguments(new String[] {"--unknown-flag"}));
    }

    @Test
    void bridgePreservesLegacyBlankFirstPositionalStateDirAndMatchesProtocolConstants() {
        assertEquals(
                dev.turboism.plugin.mcp.support.McpProtocolConstants.PORTABLE_HEADER,
                TurboismMcpBridge.PORTABLE_HEADER);
        assertEquals(
                dev.turboism.plugin.mcp.support.McpProtocolConstants.TOOL_SHAPE_HEADER,
                TurboismMcpBridge.TOOL_SHAPE_HEADER);
        assertEquals(
                dev.turboism.plugin.mcp.support.McpProtocolConstants.TOOL_SCOPE_HEADER,
                TurboismMcpBridge.TOOL_SCOPE_HEADER);
        assertEquals(
                dev.turboism.plugin.mcp.support.McpProtocolConstants.STRICT_SCOPE_HEADER,
                TurboismMcpBridge.STRICT_SCOPE_HEADER);

        for (final McpToolShape shape : McpToolShape.values()) {
            final TurboismMcpBridge.Options parsed =
                    TurboismMcpBridge.parseArguments(new String[] {"--tool-shape=" + shape.wireName()});
            assertEquals(shape.wireName(), parsed.toolShape());
        }
        for (final McpCapabilityScope scope : McpCapabilityScope.values()) {
            final TurboismMcpBridge.Options parsed =
                    TurboismMcpBridge.parseArguments(new String[] {"--tool-scope=" + scope.wireName()});
            assertEquals(scope.wireName(), parsed.toolScope());
        }

        // Legacy blank first positional argument falls back to embedded default stateDir while
        // keeping the second positional argument bound to accessFile.
        final Path access = stateDir.resolve("project-access");
        final TurboismMcpBridge.Options blankStateDir = TurboismMcpBridge.parseArguments(
                new String[] {"", access.toString(), "--portable-tool-names", "--tool-shape=grouped"});
        assertEquals(Path.of("__TURBOISM_STATE_DIR__"), blankStateDir.stateDir());
        assertEquals(access, blankStateDir.accessFile());
        assertTrue(blankStateDir.portableNames());
        assertEquals("grouped", blankStateDir.toolShape());
    }

    @Test
    void publishesHelpCatalogAtomicallyAndSkipsRewriteWhenUnchanged() throws Exception {
        final Path catalog = McpStdioBridge.publishHelpCatalog(stateDir);
        assertEquals(stateDir.resolve(McpStdioBridge.HELP_CATALOG_FILE_NAME), catalog);
        assertTrue(Files.isRegularFile(catalog));

        final Map<String, ?> decoded = Json.parseObject(Files.readAllBytes(catalog));
        assertEquals(1, ((Number) decoded.get("schemaVersion")).intValue());
        assertTrue(((Number) decoded.get("operationCount")).intValue() > 0);
        assertTrue(((Number) decoded.get("guideCount")).intValue() >= 7);

        final long mtime = Files.getLastModifiedTime(catalog).toMillis();
        assertEquals(catalog, McpStdioBridge.publishHelpCatalog(stateDir));
        assertEquals(mtime, Files.getLastModifiedTime(catalog).toMillis());
    }

    @Test
    void publishedBridgeRunsOfflineHelpSubcommandsWithoutLiveServer() throws Exception {
        final Path launcher = javaLauncher();
        org.junit.jupiter.api.Assumptions.assumeTrue(launcher != null, "no JVM launcher in test");

        final Path bridge = McpStdioBridge.publish(stateDir);

        // Missing help-catalog.json yields non-zero exit code and actionable hint
        final Process missingProc = new ProcessBuilder(
                        launcher.toString(), bridge.toString(), "help", "domains", "--output", "json")
                .start();
        final String missingOut = new String(missingProc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(missingProc.waitFor(30, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(1, missingProc.exitValue());
        final Map<String, ?> missingJson = Json.parseObject(missingOut.getBytes(StandardCharsets.UTF_8));
        assertEquals(false, missingJson.get("ok"));
        final Map<?, ?> errObj = (Map<?, ?>) missingJson.get("error");
        assertEquals("HELP_CATALOG_MISSING", errObj.get("code"));
        assertTrue(String.valueOf(errObj.get("message")).contains("help-catalog.json"));

        // After publishing help-catalog.json, offline help subcommands work with zero network
        McpStdioBridge.publishHelpCatalog(stateDir);

        final Map<String, ?> domainsJson = runBridgeHelpJson(launcher, bridge, "help", "domains", "--output", "json");
        assertEquals(true, domainsJson.get("ok"));
        assertTrue(((Number) domainsJson.get("total")).intValue() > 0);

        final Map<String, ?> searchJson = runBridgeHelpJson(
                launcher, bridge, "help", "search", "blend", "shape", "--limit", "5", "--output", "json");
        assertEquals(true, searchJson.get("ok"));
        assertTrue(((Number) searchJson.get("total")).intValue() > 0);
        final List<?> results = (List<?>) searchJson.get("results");
        assertFalse(results.isEmpty());

        final Map<String, ?> guideJson = runBridgeHelpJson(
                launcher, bridge, "help", "guide", "modeling-reference", "--section", "Workflow", "--output", "json");
        assertEquals(true, guideJson.get("ok"));
        assertEquals("modeling-reference", guideJson.get("guideId"));
        assertTrue(String.valueOf(guideJson.get("content")).contains("turboism://active/document"));
    }

    private static Map<String, ?> runBridgeHelpJson(final Path launcher, final Path bridge, final String... args)
            throws Exception {
        final java.util.ArrayList<String> cmd = new java.util.ArrayList<>();
        cmd.add(launcher.toString());
        cmd.add(bridge.toString());
        cmd.addAll(List.of(args));
        final Process process = new ProcessBuilder(cmd).start();
        final byte[] stdout = process.getInputStream().readAllBytes();
        final byte[] stderr = process.getErrorStream().readAllBytes();
        assertTrue(process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS), "bridge help timed out");
        assertEquals(0, process.exitValue(), "bridge help failed: " + new String(stderr, StandardCharsets.UTF_8));
        return Json.parseObject(stdout);
    }
}
