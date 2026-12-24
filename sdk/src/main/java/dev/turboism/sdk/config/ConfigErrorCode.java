package dev.turboism.sdk.config;

/**
 * Classification of a config read or write failure.
 *
 * <p>Which codes are legal is constrained by context: {@link ConfigReadResult} accepts only the
 * codes matching its {@link ConfigValueSource}, and {@link ConfigWriteResult} accepts only the
 * write-side subset (schema, validation, revision conflict, permission, persistence, runtime).
 */
public enum ConfigErrorCode {
    /** Schema not registered option. */
    SCHEMA_NOT_REGISTERED,
    /** Invalid value option. */
    INVALID_VALUE,
    /** Future schema version option. */
    FUTURE_SCHEMA_VERSION,
    /** Migration gap option. */
    MIGRATION_GAP,
    /** Migration failed option. */
    MIGRATION_FAILED,
    /** Revision conflict option. */
    REVISION_CONFLICT,
    /** Permission denied option. */
    PERMISSION_DENIED,
    /** Persistence failed option. */
    PERSISTENCE_FAILED,
    /** Runtime unavailable option. */
    RUNTIME_UNAVAILABLE
}
