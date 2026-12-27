package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpConfigOption;
import java.util.List;
import java.util.Objects;

/** Active ACP session identity plus the latest agent-owned configuration catalog. */
public record AcpSession(
        String sessionId,
        List<AcpConfigOption> configOptions,
        AcpClient.AcpCapabilities capabilities,
        AcpClient.McpAttachment mcpAttachment) {
    /**
     * Creates a new {@code AcpSession} instance.
     *
     * @param sessionId the session id
     * @param configOptions the config options
     * @param capabilities the capabilities
     * @param mcpAttachment the mcp attachment
     */
    public AcpSession {
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        if (sessionId.isBlank() || sessionId.length() > 512) {
            throw new IllegalArgumentException("sessionId is invalid");
        }
        configOptions = List.copyOf(Objects.requireNonNull(configOptions, "configOptions"));
        capabilities = Objects.requireNonNull(capabilities, "capabilities");
        mcpAttachment = Objects.requireNonNull(mcpAttachment, "mcpAttachment");
    }

    /**
     * Creates a new {@code AcpSession} instance.
     *
     * @param sessionId the session id
     * @param configOptions the config options
     * @param capabilities the capabilities
     */
    public AcpSession(
            final String sessionId,
            final List<AcpConfigOption> configOptions,
            final AcpClient.AcpCapabilities capabilities) {
        this(sessionId, configOptions, capabilities, AcpClient.McpAttachment.NONE);
    }

    /**
     * Creates a new {@code AcpSession} instance.
     *
     * @param sessionId the session id
     * @param configOptions the config options
     */
    public AcpSession(final String sessionId, final List<AcpConfigOption> configOptions) {
        this(sessionId, configOptions, AcpClient.AcpCapabilities.NONE);
    }

    /**
     * Returns a copy of this session with updated configuration options.
     *
     * @param options the updated configuration options
     * @return the updated session
     */
    public AcpSession withConfigOptions(final List<AcpConfigOption> options) {
        return new AcpSession(sessionId, options, capabilities, mcpAttachment);
    }

    /**
     * Handles durable sessions available.
     *
     * @return the result
     */
    public boolean durableSessionsAvailable() {
        return capabilities.loadSession() || capabilities.resumeSession();
    }

    /**
     * Handles option.
     *
     * @param id the id
     * @return the result
     */
    public AcpConfigOption option(final String id) {
        return configOptions.stream()
                .filter(option -> option.id().equals(id))
                .findFirst()
                .orElse(null);
    }
}
