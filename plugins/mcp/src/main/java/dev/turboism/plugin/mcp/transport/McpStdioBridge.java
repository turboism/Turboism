package dev.turboism.plugin.mcp.transport;

import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpHelpSnapshotCodec;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.mcp.McpStdioLaunch;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes the stdio↔HTTP bridge source next to the access token in the plugin
 * state directory and computes the credential-free launch descriptor offered to
 * trusted consumers through the runtime connection boundary. External MCP clients
 * spawn {@code java TurboismMcpBridge.java} on the published source; ACP agents
 * instead launch the compiled bridge class inside this plugin JAR with the state
 * directory as an argument. Either way the bridge forwards each stdin JSON-RPC
 * line to the loopback endpoint carrying the persisted bearer token, so users
 * never handle credentials themselves.
 */
public final class McpStdioBridge {

    static final String FILE_NAME = "TurboismMcpBridge.java";
    static final String HELP_CATALOG_FILE_NAME = "help-catalog.json";
    static final String CALL_LAUNCHER_POSIX_FILE_NAME = "turboism-mcp-call";
    static final String CALL_LAUNCHER_WINDOWS_FILE_NAME = "turboism-mcp-call.cmd";
    static final String MAIN_CLASS = "dev.turboism.plugin.mcp.TurboismMcpBridge";
    static final String CALL_CLI_MAIN_CLASS = "dev.turboism.plugin.mcp.support.McpCallCli";
    private static final String RESOURCE = "/META-INF/turboism/mcp/TurboismMcpBridge.java";
    private static final String STATE_DIR_PLACEHOLDER = "__TURBOISM_STATE_DIR__";
    /** Lowest code unit that stays verbatim in the published literal. */
    private static final int FIRST_PRINTABLE_CODE_UNIT = 0x20;
    /**
     * Lowest code unit that must be escaped. A Windows user profile can carry CJK characters in
     * its directory name, and the single-file launcher reads the source with the platform
     * codepage; a raw code unit above US-ASCII therefore fails to compile under GBK, Shift-JIS,
     * and CP949 alike.
     */
    private static final int FIRST_ESCAPED_CODE_UNIT = 0x7F;

    private McpStdioBridge() {}

    /**
     * Atomically publishes the standalone bridge source, bundled help catalog, and cross-platform
     * CLI call launchers into {@code stateDir}, returning the published bridge source path.
     */
    static Path publishAll(final Path stateDir, final java.util.function.Consumer<String> warning) throws IOException {
        final Path bridgeFile = publish(stateDir, warning);
        publishHelpCatalog(stateDir, warning);
        publishCallLaunchers(stateDir, warning);
        return bridgeFile;
    }

    /**
     * Writes the bridge source unless an identical file is already present.
     * {@code warning} is invoked when the filesystem cannot express owner-only
     * permissions for the published file.
     */
    static Path publish(final Path stateDir) throws IOException {
        return publish(stateDir, warning -> {});
    }

    static Path publish(final Path stateDir, final java.util.function.Consumer<String> warning) throws IOException {
        final Path file = Objects.requireNonNull(stateDir, "stateDir").resolve(FILE_NAME);
        final byte[] content = sourceFor(stateDir).getBytes(StandardCharsets.UTF_8);
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Arrays.equals(Files.readAllBytes(file), content)) {
            return file;
        }
        McpStateFiles.publish(file, ".mcp-bridge-", content, warning);
        return file;
    }

    /**
     * Atomically publishes the bundled {@code help-catalog.json} snapshot next to
     * {@code TurboismMcpBridge.java} unless an identical snapshot is already present.
     */
    static Path publishHelpCatalog(final Path stateDir) throws IOException {
        return publishHelpCatalog(stateDir, warning -> {});
    }

    static Path publishHelpCatalog(final Path stateDir, final java.util.function.Consumer<String> warning)
            throws IOException {
        final Path file = Objects.requireNonNull(stateDir, "stateDir").resolve(HELP_CATALOG_FILE_NAME);
        final byte[] content = helpCatalogBytes();
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] existing = Files.readAllBytes(file);
            if (McpDigests.sha256Hex(existing).equals(McpDigests.sha256Hex(content))) {
                return file;
            }
        }
        McpStateFiles.publish(file, ".mcp-help-catalog-", content, warning);
        return file;
    }

    /**
     * Atomically publishes thin cross-platform launcher scripts ({@code turboism-mcp-call} and
     * {@code turboism-mcp-call.cmd}) pointing at the installed plugin JAR and running JRE so
     * terminal agents can invoke {@code McpCallCli} without extra host tools.
     *
     * <p>Fails closed with a single warning when the JVM launcher or plugin code source cannot be
     * resolved.</p>
     */
    static Optional<List<Path>> publishCallLaunchers(
            final Path stateDir, final java.util.function.Consumer<String> warning) throws IOException {
        return publishCallLaunchers(stateDir, javaLauncher(), codeSource(), warning);
    }

    static Optional<List<Path>> publishCallLaunchers(
            final Path stateDir,
            final Path launcher,
            final Path codeSource,
            final java.util.function.Consumer<String> warning)
            throws IOException {
        Objects.requireNonNull(stateDir, "stateDir");
        Objects.requireNonNull(warning, "warning");
        if (launcher == null
                || codeSource == null
                || !Files.isRegularFile(launcher, LinkOption.NOFOLLOW_LINKS)
                || (!Files.isRegularFile(codeSource, LinkOption.NOFOLLOW_LINKS)
                        && !Files.isDirectory(codeSource, LinkOption.NOFOLLOW_LINKS))) {
            warning.accept("MCP call CLI launcher scripts unavailable");
            return Optional.empty();
        }
        final String normalizedJava = launcher.toAbsolutePath().normalize().toString();
        final String normalizedCodeSource =
                codeSource.toAbsolutePath().normalize().toString();
        final String normalizedStateDir = stateDir.toAbsolutePath().normalize().toString();
        if (containsUnsafeLauncherChars(normalizedJava)
                || containsUnsafeLauncherChars(normalizedCodeSource)
                || containsUnsafeLauncherChars(normalizedStateDir)) {
            warning.accept("MCP call CLI launcher scripts skipped due to unsupported control characters in path");
            return Optional.empty();
        }

        final Path posixFile = stateDir.resolve(CALL_LAUNCHER_POSIX_FILE_NAME);
        final byte[] posixContent = posixCallLauncherScript(normalizedJava, normalizedCodeSource, normalizedStateDir)
                .getBytes(StandardCharsets.UTF_8);
        if (!Files.isRegularFile(posixFile, LinkOption.NOFOLLOW_LINKS)
                || !Arrays.equals(Files.readAllBytes(posixFile), posixContent)) {
            McpStateFiles.publishExecutable(posixFile, ".mcp-call-sh-", posixContent, warning);
        }

        final Path windowsFile = stateDir.resolve(CALL_LAUNCHER_WINDOWS_FILE_NAME);
        final byte[] windowsContent = windowsCallLauncherScript(
                        normalizedJava, normalizedCodeSource, normalizedStateDir)
                .getBytes(StandardCharsets.UTF_8);
        if (!Files.isRegularFile(windowsFile, LinkOption.NOFOLLOW_LINKS)
                || !Arrays.equals(Files.readAllBytes(windowsFile), windowsContent)) {
            McpStateFiles.publish(windowsFile, ".mcp-call-cmd-", windowsContent, warning);
        }
        return Optional.of(List.of(posixFile, windowsFile));
    }

    private static boolean containsUnsafeLauncherChars(final String path) {
        for (int i = 0; i < path.length(); i++) {
            final char c = path.charAt(i);
            if (c == '\r' || c == '\n' || c == '\0' || c == '"') {
                return true;
            }
        }
        return false;
    }

    private static String posixCallLauncherScript(
            final String javaPath, final String codeSourcePath, final String stateDirPath) {
        return "#!/usr/bin/env sh\n"
                + "set -eu\n"
                + "exec "
                + posixSingleQuote(javaPath)
                + " -cp "
                + posixSingleQuote(codeSourcePath)
                + " "
                + CALL_CLI_MAIN_CLASS
                + " --state-dir "
                + posixSingleQuote(stateDirPath)
                + " \"$@\"\n";
    }

    private static String windowsCallLauncherScript(
            final String javaPath, final String codeSourcePath, final String stateDirPath) {
        return "@echo off\r\n"
                + "\""
                + windowsBatchQuoteContent(javaPath)
                + "\" -cp \""
                + windowsBatchQuoteContent(codeSourcePath)
                + "\" "
                + CALL_CLI_MAIN_CLASS
                + " --state-dir \""
                + windowsBatchQuoteContent(stateDirPath)
                + "\" %*\r\n";
    }

    private static String posixSingleQuote(final String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String windowsBatchQuoteContent(final String value) {
        return value.replace("%", "%%");
    }

    private static byte[] helpCatalogBytes() throws IOException {
        try (InputStream stream =
                McpStdioBridge.class.getResourceAsStream(McpHelpSnapshotCodec.BUNDLED_RESOURCE_PATH)) {
            if (stream == null) {
                throw new IOException("MCP help catalog snapshot resource is missing");
            }
            return stream.readAllBytes();
        }
    }

    static Map<String, Object> clientConfig(final Path stateDir) {
        return Map.of(
                "command",
                "java",
                "args",
                List.of(stateDir.resolve(FILE_NAME).toAbsolutePath().toString()));
    }

    /** Single-line client configuration snippet shown in the connection window. */
    static String clientConfigJson(final Path stateDir) {
        return Json.stringify(clientConfig(stateDir));
    }

    /**
     * Computes the stdio launch descriptor for the compiled bridge inside this
     * plugin JAR (or its build classes directory in development). The command is
     * the running JVM's own launcher, so the descriptor does not depend on PATH
     * or on a {@code jdk.compiler} module being present. It fails closed to
     * empty — never a guessed path — when the launcher or the plugin code source
     * is not a regular file or directory, and logs a single warning that carries
     * no paths or token material.
     * @param stateDir the state dir
     * @param logger the logger
     * @return the result
     */
    public static Optional<McpStdioLaunch> launch(final Path stateDir, final PluginLogger logger) {
        return launch(stateDir, null, logger, javaLauncher(), codeSource());
    }

    /**
     * Computes the stdio launch descriptor pinned to a specific MCP server instance.
     *
     * @param stateDir the state dir
     * @param instanceId the owning MCP instance identifier (may be {@code null} for unpinned launch)
     * @param logger the logger
     * @return the result
     */
    public static Optional<McpStdioLaunch> launch(
            final Path stateDir, final String instanceId, final PluginLogger logger) {
        return launch(stateDir, instanceId, logger, javaLauncher(), codeSource());
    }

    /**
     * Launch seam that lets tests exercise the fail-closed branches deterministically.
     *
     * @param stateDir the state dir
     * @param logger the logger
     * @param launcher the launcher
     * @param codeSource the code source
     * @return the result
     */
    public static Optional<McpStdioLaunch> launch(
            final Path stateDir, final PluginLogger logger, final Path launcher, final Path codeSource) {
        return launch(stateDir, null, logger, launcher, codeSource);
    }

    /**
     * Launch seam with optional instance pinning for deterministic tests.
     *
     * @param stateDir the state dir
     * @param instanceId optional owning instance identifier
     * @param logger the logger
     * @param launcher the launcher
     * @param codeSource the code source
     * @return the result
     */
    public static Optional<McpStdioLaunch> launch(
            final Path stateDir,
            final String instanceId,
            final PluginLogger logger,
            final Path launcher,
            final Path codeSource) {
        Objects.requireNonNull(logger, "logger");
        final Optional<McpStdioLaunch> descriptor =
                launchDescriptor(launcher, codeSource, Objects.requireNonNull(stateDir, "stateDir"), instanceId);
        if (descriptor.isEmpty()) {
            logger.warn("MCP stdio launch unavailable");
        }
        return descriptor;
    }

    /**
     * Combines the resolved launcher and code source into a validated descriptor, failing closed
     * unless the launcher is a regular file and the code source is a regular file or directory.
     */
    static Optional<McpStdioLaunch> launchDescriptor(final Path launcher, final Path codeSource, final Path stateDir) {
        return launchDescriptor(launcher, codeSource, stateDir, null);
    }

    static Optional<McpStdioLaunch> launchDescriptor(
            final Path launcher, final Path codeSource, final Path stateDir, final String instanceId) {
        if (launcher == null || codeSource == null) {
            return Optional.empty();
        }
        if (!Files.isRegularFile(launcher, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        if (!Files.isRegularFile(codeSource, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(codeSource, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        final List<String> args = instanceId != null && !instanceId.isBlank()
                ? List.of(
                        "-cp",
                        codeSource.toAbsolutePath().normalize().toString(),
                        MAIN_CLASS,
                        stateDir.toAbsolutePath().normalize().toString(),
                        "--instance",
                        instanceId)
                : List.of(
                        "-cp",
                        codeSource.toAbsolutePath().normalize().toString(),
                        MAIN_CLASS,
                        stateDir.toAbsolutePath().normalize().toString());
        return Optional.of(
                new McpStdioLaunch(launcher.toAbsolutePath().normalize().toString(), args));
    }

    private static Path javaLauncher() {
        final String javaHome = System.getProperty("java.home");
        if (javaHome == null || javaHome.isBlank()) {
            return null;
        }
        final String executable =
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
        return Path.of(javaHome).resolve("bin").resolve(executable);
    }

    private static Path codeSource() {
        try {
            final URL location =
                    McpStdioBridge.class.getProtectionDomain().getCodeSource().getLocation();
            if (location == null || !"file".equals(location.getProtocol())) {
                return null;
            }
            return Path.of(location.toURI());
        } catch (URISyntaxException | RuntimeException failure) {
            return null;
        }
    }

    private static String sourceFor(final Path stateDir) throws IOException {
        try (InputStream stream = McpStdioBridge.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IOException("MCP stdio bridge resource is missing");
            }
            final String source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            if (!source.contains(STATE_DIR_PLACEHOLDER)) {
                throw new IOException("MCP stdio bridge resource is malformed");
            }
            // The absolute path lands inside a Java string literal in the published
            // bridge source, so every character that could escape the literal or
            // confuse the single-file launcher is mapped to a standard escape.
            return source.replace(
                    STATE_DIR_PLACEHOLDER, javaLiteral(stateDir.toAbsolutePath().toString()));
        }
    }

    /** Encodes {@code value} so the result stays legal inside a Java string literal on any codepage. */
    private static String javaLiteral(final String value) {
        final StringBuilder out = new StringBuilder(value.length() + 8);
        for (int index = 0; index < value.length(); index++) {
            final char c = value.charAt(index);
            switch (c) {
                case '\\':
                    out.append("\\\\");
                    break;
                case '"':
                    out.append("\\\"");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < FIRST_PRINTABLE_CODE_UNIT || c >= FIRST_ESCAPED_CODE_UNIT) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }
}
