package dev.turboism.plugin.acp.protocol;
/** Checked failure crossing the external ACP agent process boundary. */
public final class AcpException extends Exception {

    /** Optional protocol error code. */
    private final Long code;

    /**
     * Creates a new {@code AcpException} instance.
     *
     * @param message the message
     */
    public AcpException(final String message) {
        this(message, (Long) null);
    }

    /**
     * Creates a new {@code AcpException} instance.
     *
     * @param message the message
     * @param cause the cause
     */
    public AcpException(final String message, final Throwable cause) {
        this(message, null, cause);
    }

    /**
     * Creates a new {@code AcpException} instance.
     *
     * @param message the message
     * @param code the code
     */
    public AcpException(final String message, final Long code) {
        this(message, code, null);
    }

    private AcpException(final String message, final Long code, final Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /** Returns the JSON-RPC error code reported by the agent, when the failure carried one. */
    Long code() {
        return code;
    }

    /**
     * Returns whether the agent rejected the call until {@code authenticate} succeeds.
     *
     * @return the result
     */
    public boolean authRequired() {
        return code != null && code == AcpClient.AUTH_REQUIRED_CODE;
    }
}
