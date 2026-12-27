package dev.turboism.plugin.mcp.support;

/** Default configuration bounds and values for the loopback MCP HTTP server. */
public final class McpServerDefaults {

    /** Default loopback HTTP port. */
    public static final int DEFAULT_PORT = 43123;

    /** Minimum allowed HTTP port (0 = ephemeral). */
    public static final int MIN_PORT = 0;

    /** Maximum allowed HTTP port. */
    public static final int MAX_PORT = 65535;

    /** Default per-session request rate limit (requests per minute). */
    public static final int DEFAULT_REQUESTS_PER_MINUTE = 2400;

    /** Minimum allowed request rate limit (requests per minute). */
    public static final int MIN_REQUESTS_PER_MINUTE = 10;

    /** Maximum allowed request rate limit (requests per minute). */
    public static final int MAX_REQUESTS_PER_MINUTE = 12000;

    /** Default idle timeout for MCP sessions in minutes. */
    public static final int DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES = 30;

    /** Minimum allowed idle timeout for MCP sessions in minutes. */
    public static final int MIN_SESSION_IDLE_TIMEOUT_MINUTES = 1;

    /** Maximum allowed idle timeout for MCP sessions in minutes. */
    public static final int MAX_SESSION_IDLE_TIMEOUT_MINUTES = 240;

    /** Whether read-only MCP requests require bearer authentication by default. */
    public static final boolean DEFAULT_REQUIRE_AUTH_FOR_READ = false;

    private McpServerDefaults() {}
}
