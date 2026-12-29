package dev.turboism.plugin.mcp.transport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Shared-secret credential that gates mutating MCP operations on the loopback
 * endpoint. The token is generated once per installation, persisted owner-only
 * next to the connection file, and reused across restarts so configured clients
 * keep working. Read-only MCP methods never require it.
 */
public final class McpAccessToken {

    /** Cross-package constant or field for file name. */
    public static final String FILE_NAME = "mcp.token";

    private static final Pattern SHAPE = Pattern.compile("[0-9a-f]{64}");
    private static final String BEARER_PREFIX = "Bearer ";

    private final String value;
    private final Path file;

    private McpAccessToken(final String value, final Path file) {
        this.value = value;
        this.file = file;
    }

    /**
     * Reuses the persisted token when it is a well-formed, trusted file and
     * publishes a fresh 256-bit token otherwise. Unsafe existing files (symlinks,
     * foreign owners) are rejected rather than overwritten. {@code warning} is
     * invoked when the filesystem cannot express owner-only permissions.
     */
    static McpAccessToken loadOrCreate(final Path stateDir) throws IOException {
        return loadOrCreate(stateDir, warning -> {});
    }

    static McpAccessToken loadOrCreate(final Path stateDir, final java.util.function.Consumer<String> warning)
            throws IOException {
        final Path file = Objects.requireNonNull(stateDir, "stateDir").resolve(FILE_NAME);
        final String existing = readTrusted(file);
        if (existing != null) return new McpAccessToken(existing, file);
        return publishFreshToken(file, warning);
    }

    /**
     * Generates a fresh 256-bit random hex token and atomically replaces {@code mcp.token}.
     * Unsafe existing files (symlinks, non-regular files, or foreign owners) are rejected rather
     * than overwritten.
     */
    static McpAccessToken rotate(final Path stateDir) throws IOException {
        return rotate(stateDir, warning -> {});
    }

    static McpAccessToken rotate(final Path stateDir, final java.util.function.Consumer<String> warning)
            throws IOException {
        final Path file = Objects.requireNonNull(stateDir, "stateDir").resolve(FILE_NAME);
        return publishFreshToken(file, warning);
    }

    private static McpAccessToken publishFreshToken(final Path file, final java.util.function.Consumer<String> warning)
            throws IOException {
        final String token = generateHexToken();
        McpStateFiles.publish(file, ".mcp-token-", (token + "\n").getBytes(StandardCharsets.UTF_8), warning);
        return new McpAccessToken(token, file);
    }

    private static String generateHexToken() {
        final byte[] generated = new byte[32];
        new SecureRandom().nextBytes(generated);
        final StringBuilder hex = new StringBuilder(64);
        for (byte value : generated) {
            hex.append(Character.forDigit((value >> 4) & 0xF, 16));
            hex.append(Character.forDigit(value & 0xF, 16));
        }
        return hex.toString();
    }

    private static String readTrusted(final Path file) throws IOException {
        if (!Files.exists(file)) return null;
        McpStateFiles.requireTrustedFile(file);
        final String content = Files.readString(file, StandardCharsets.UTF_8).strip();
        return SHAPE.matcher(content).matches() ? content : null;
    }

    /** Constant-time check that a request carries {@code Authorization: Bearer <token>}. */
    boolean accepts(final String authorizationHeader) {
        if (authorizationHeader == null
                || !authorizationHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return false;
        }
        final String presented =
                authorizationHeader.substring(BEARER_PREFIX.length()).strip();
        return MessageDigest.isEqual(
                value.getBytes(StandardCharsets.UTF_8), presented.getBytes(StandardCharsets.UTF_8));
    }

    /** Package-private read-only accessor for connection snapshot display and explicit user copy. */
    String value() {
        return value;
    }

    Path file() {
        return file;
    }
}
