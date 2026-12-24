package dev.turboism.sdk.hostread;

/**
 * Classification of why an asynchronous host read was rejected at submission time or did not
 * complete successfully.
 *
 * <p>The set is closed: callers may switch over it exhaustively. {@code CANCELED} is reserved —
 * {@link AsyncHostReadResult} requires it for, and only for, a {@code CANCELED} status.
 */
public enum AsyncHostReadErrorCode {
    /** Capability unavailable option. */
    CAPABILITY_UNAVAILABLE,
    /** Permission denied option. */
    PERMISSION_DENIED,
    /** Host version unsupported option. */
    HOST_VERSION_UNSUPPORTED,
    /** Mapping not verified option. */
    MAPPING_NOT_VERIFIED,
    /** Validation failure option. */
    VALIDATION_FAILURE,
    /** Timeout option. */
    TIMEOUT,
    /** Canceled option. */
    CANCELED,
    /** Backpressure option. */
    BACKPRESSURE,
    /** Runtime unavailable option. */
    RUNTIME_UNAVAILABLE,
    /** Runtime failure option. */
    RUNTIME_FAILURE
}
