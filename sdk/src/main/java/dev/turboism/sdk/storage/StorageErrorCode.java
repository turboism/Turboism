package dev.turboism.sdk.storage;

/**
 * Classification of a {@link StorageError}. The set is closed so callers
 * can switch exhaustively; it covers path and policy rejection
 * ({@code INVALID_PATH}, {@code PERMISSION_DENIED}, {@code LINK_ESCAPE}),
 * limits ({@code SIZE_LIMIT_EXCEEDED}, {@code QUOTA_EXCEEDED}), atomicity
 * gaps, partial completion, and plain I/O failure.
 */
public enum StorageErrorCode {
    /** Invalid path option. */
    INVALID_PATH,
    /** Permission denied option. */
    PERMISSION_DENIED,
    /** Not found option. */
    NOT_FOUND,
    /** Already exists option. */
    ALREADY_EXISTS,
    /** Type mismatch option. */
    TYPE_MISMATCH,
    /** Size limit exceeded option. */
    SIZE_LIMIT_EXCEEDED,
    /** Quota exceeded option. */
    QUOTA_EXCEEDED,
    /** Link escape option. */
    LINK_ESCAPE,
    /** Atomic replace unavailable option. */
    ATOMIC_REPLACE_UNAVAILABLE,
    /** Cross root atomic move unsupported option. */
    CROSS_ROOT_ATOMIC_MOVE_UNSUPPORTED,
    /** Partial delete option. */
    PARTIAL_DELETE,
    /** Conflict option. */
    CONFLICT,
    /** Canceled option. */
    CANCELED,
    /** Runtime unavailable option. */
    RUNTIME_UNAVAILABLE,
    /** I/O failure option. */
    IO_FAILURE
}
