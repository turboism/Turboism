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

    /** Whether loopback port binding falls back across consecutive ports when occupied. */
    public static final boolean DEFAULT_AUTO_PORT_FALLBACK = true;

    /** Default maximum number of consecutive fallback ports probed after the preferred port. */
    public static final int DEFAULT_MAX_PORT_PROBE_COUNT = 64;

    /** Minimum allowed number of consecutive fallback ports to probe. */
    public static final int MIN_MAX_PORT_PROBE_COUNT = 0;

    /** Maximum allowed number of consecutive fallback ports to probe. */
    public static final int MAX_MAX_PORT_PROBE_COUNT = 1024;

    private McpServerDefaults() {}
}
