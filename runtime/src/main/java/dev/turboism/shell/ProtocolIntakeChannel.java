package dev.turboism.shell;

import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Strictly event-driven per-user loopback intake channel for {@code turboism://plugin/<id>} handoffs.
 *
 * <p>Binds a loopback-only {@link ServerSocket} on an ephemeral port and publishes the port and
 * per-session 256-bit secret token under {@code <home>/state/runtime/protocol-intake.json}. A single
 * daemon thread blocks in {@link ServerSocket#accept()} with zero timers or polling loops. On startup,
 * any pending handoff recorded in {@code <home>/state/runtime/pending-protocol-plugin.txt} while
 * Cubism was closed is consumed and dispatched once.
 */
final class ProtocolIntakeChannel implements Registration {

    static final String INTAKE_FILE_NAME = "protocol-intake.json";
    static final String PENDING_FILE_NAME = "pending-protocol-plugin.txt";
    private static final String THREAD_NAME = "turboism-protocol-intake";
    private static final int BACKLOG = 16;
    private static final int CLIENT_SOCKET_TIMEOUT_MILLIS = 2_000;
    private static final int MAX_REQUEST_LINE_CHARS = 512;
    private static final int TOKEN_BYTES = 32;

    private final Path runtimeStateDir;
    private final Path intakeFile;
    private final Path pendingFile;
    private final Consumer<String> onPluginRequested;
    private final PluginLogger logger;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final String token;
    private final byte[] tokenBytes;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    ProtocolIntakeChannel(
            final Path homeDirectory, final Consumer<String> onPluginRequested, final PluginLogger logger) {
        final Path home = Objects.requireNonNull(homeDirectory, "homeDirectory")
                .toAbsolutePath()
                .normalize();
        this.runtimeStateDir = home.resolve("state").resolve("runtime");
        this.intakeFile = runtimeStateDir.resolve(INTAKE_FILE_NAME);
        this.pendingFile = runtimeStateDir.resolve(PENDING_FILE_NAME);
        this.onPluginRequested = Objects.requireNonNull(onPluginRequested, "onPluginRequested");
        this.logger = logger;
        final byte[] random = new byte[TOKEN_BYTES];
        new SecureRandom().nextBytes(random);
        this.token = HexFormat.of().formatHex(random);
        this.tokenBytes = token.getBytes(StandardCharsets.UTF_8);
    }

    /** Starts the loopback listener, writes endpoint metadata, and consumes any pending handoff. */
    void start() throws IOException {
        if (closed.get()) {
            return;
        }
        Files.createDirectories(runtimeStateDir);
        final ServerSocket server = new ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress());
        this.serverSocket = server;
        writeIntakeMetadata(server.getLocalPort());
        final Thread thread = new Thread(() -> acceptLoop(server), THREAD_NAME);
        thread.setDaemon(true);
        this.acceptThread = thread;
        thread.start();
        consumePendingHandoff();
    }

    /** Returns the bound loopback port, or {@code -1} if not started. */
    int port() {
        final ServerSocket server = serverSocket;
        return server == null ? -1 : server.getLocalPort();
    }

    /** Returns the per-session authentication token. */
    String token() {
        return token;
    }

    /** Returns the path to {@code protocol-intake.json}. */
    Path intakeFile() {
        return intakeFile;
    }

    /** Returns the path to {@code pending-protocol-plugin.txt}. */
    Path pendingFile() {
        return pendingFile;
    }

    private void acceptLoop(final ServerSocket server) {
        while (!closed.get() && !server.isClosed()) {
            try (Socket client = server.accept()) {
                handleClient(client);
            } catch (IOException failure) {
                if (closed.get() || server.isClosed()) {
                    return;
                }
                if (logger != null) {
                    logger.warn("Protocol intake accept failed: " + failure.getMessage());
                }
            }
        }
    }

    private void handleClient(final Socket client) throws IOException {
        client.setSoTimeout(CLIENT_SOCKET_TIMEOUT_MILLIS);
        final BufferedReader reader =
                new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
        final BufferedWriter writer =
                new BufferedWriter(new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8));
        final String line = readBoundedLine(reader);
        if (line == null) {
            writeReply(writer, "ERR empty");
            return;
        }
        final int space = line.indexOf(' ');
        if (space <= 0 || space == line.length() - 1) {
            writeReply(writer, "ERR format");
            return;
        }
        final String suppliedToken = line.substring(0, space);
        final String rawTarget = line.substring(space + 1).trim();
        if (!MessageDigest.isEqual(tokenBytes, suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            writeReply(writer, "ERR unauthorized");
            return;
        }
        final Optional<String> validated = resolveTarget(rawTarget);
        if (validated.isEmpty()) {
            writeReply(writer, "ERR invalid-plugin-id");
            return;
        }
        writeReply(writer, "OK");
        dispatchPlugin(validated.orElseThrow());
    }

    private static Optional<String> resolveTarget(final String rawTarget) {
        if (ProtocolDeepLink.isValidPluginId(rawTarget)) {
            return Optional.of(rawTarget);
        }
        return ProtocolDeepLink.parsePluginId(rawTarget);
    }

    private static String readBoundedLine(final BufferedReader reader) throws IOException {
        final StringBuilder line = new StringBuilder();
        int ch;
        while ((ch = reader.read()) != -1) {
            if (ch == '\n') {
                break;
            }
            if (ch == '\r') {
                continue;
            }
            if (line.length() >= MAX_REQUEST_LINE_CHARS) {
                return null;
            }
            line.append((char) ch);
        }
        return line.isEmpty() && ch == -1 ? null : line.toString();
    }

    private static void writeReply(final BufferedWriter writer, final String reply) throws IOException {
        writer.write(reply);
        writer.write('\n');
        writer.flush();
    }

    private void consumePendingHandoff() {
        if (!Files.isRegularFile(pendingFile)) {
            return;
        }
        final String raw;
        try {
            raw = Files.readString(pendingFile, StandardCharsets.UTF_8);
            Files.deleteIfExists(pendingFile);
        } catch (IOException failure) {
            if (logger != null) {
                logger.warn("Failed to read pending protocol handoff: " + failure.getMessage());
            }
            return;
        }
        final String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        final Optional<String> pluginId = resolveTarget(trimmed);
        if (pluginId.isEmpty()) {
            if (logger != null) {
                logger.warn("Rejected malformed pending protocol handoff");
            }
            return;
        }
        dispatchPlugin(pluginId.orElseThrow());
    }

    private void dispatchPlugin(final String pluginId) {
        if (closed.get()) {
            return;
        }
        try {
            onPluginRequested.accept(pluginId);
        } catch (RuntimeException failure) {
            if (logger != null) {
                logger.warn("Failed to dispatch protocol plugin request: " + failure.getMessage());
            }
        }
    }

    private void writeIntakeMetadata(final int boundPort) throws IOException {
        final long pid = ProcessHandle.current().pid();
        final String json = "{\"port\":" + boundPort + ",\"token\":\"" + token + "\",\"pid\":" + pid + "}\n";
        final Path temp = runtimeStateDir.resolve(INTAKE_FILE_NAME + "." + pid + ".tmp");
        Files.writeString(temp, json, StandardCharsets.UTF_8);
        try {
            Files.move(temp, intakeFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicUnsupported) {
            Files.move(temp, intakeFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final ServerSocket server = serverSocket;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // Closing during shutdown.
            }
        }
        final Thread thread = acceptThread;
        if (thread != null) {
            thread.interrupt();
        }
        try {
            if (Files.isRegularFile(intakeFile)) {
                final String content = Files.readString(intakeFile, StandardCharsets.UTF_8);
                if (content.contains("\"token\":\"" + token + "\"")) {
                    Files.deleteIfExists(intakeFile);
                }
            }
        } catch (IOException ignored) {
            // Best-effort cleanup on shutdown.
        }
    }
}
