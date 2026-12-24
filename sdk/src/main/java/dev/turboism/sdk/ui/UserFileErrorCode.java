package dev.turboism.sdk.ui;

/**
 * Why a user-file request, read, or write did not succeed.
 *
 * <p>These are the only failure classifications the SDK exposes; the runtime
 * maps host and I/O conditions onto them so plugins never see host detail.</p>
 */
public enum UserFileErrorCode {
    /** Permission denied option. */
    PERMISSION_DENIED,
    /** Invalid grant option. */
    INVALID_GRANT,
    /** Mode mismatch option. */
    MODE_MISMATCH,
    /** Grant expired option. */
    GRANT_EXPIRED,
    /** Grant revoked option. */
    GRANT_REVOKED,
    /** Foreign grant option. */
    FOREIGN_GRANT,
    /** Size limit exceeded option. */
    SIZE_LIMIT_EXCEEDED,
    /** Atomic replace unavailable option. */
    ATOMIC_REPLACE_UNAVAILABLE,
    /** Canceled option. */
    CANCELED,
    /** Runtime unavailable option. */
    RUNTIME_UNAVAILABLE,
    /** I/O failure option. */
    IO_FAILURE
}
