package dev.turboism.adapter.cubism.integration;

/**
 * Error codes emitted inside an official-shaped response envelope.
 *
 * <p>The wire names match the host's {@code j$e} enum
 * ({@code host-evidence/integration-54compat/dispatcher-internals.md} §7): the host serializes
 * them as {@code { "ErrorType" : "<wireName>" }} in the {@code Data} field of a
 * {@code Type="Error"} envelope. {@link #INVALID_EDIT_OPERATION} is an editing-API code the
 * low-version enum does not carry; it is minted by this layer and never written back into host
 * state.</p>
 */
public enum EditApiErrorCode {
    /** Invalid json. */
    INVALID_JSON("InvalidJson"),
    /** Unsupported version. */
    UNSUPPORTED_VERSION("UnsupportedVersion"),
    /** Method not found. */
    METHOD_NOT_FOUND("MethodNotFound"),
    /** Invalid type. */
    INVALID_TYPE("InvalidType"),
    /** Invalid data. */
    INVALID_DATA("InvalidData"),
    /** Invalid parameter. */
    INVALID_PARAMETER("InvalidParameter"),
    /** Invalid model. */
    INVALID_MODEL("InvalidModel"),
    /** Invalid document. */
    INVALID_DOCUMENT("InvalidDocument"),
    /** Invalid view. */
    INVALID_VIEW("InvalidView"),
    /** Plugin not registered. */
    PLUGIN_NOT_REGISTERED("PluginNotRegistered"),
    /** Invalid edit operation. */
    INVALID_EDIT_OPERATION("InvalidEditOperation"),
    /** No error. */
    NO_ERROR("NoError");

    private final String wireName;

    EditApiErrorCode(final String wireName) {
        this.wireName = wireName;
    }

    /**
     * The exact string the official responder places in {@code Data.ErrorType}.
     *
     * @return the wire name
     */
    public String wireName() {
        return wireName;
    }
}
