package dev.turboism.sdk.config;

/**
 * Where a {@link ConfigValue} came from: the store, or a default and the reason it was substituted.
 *
 * <p>{@code STORED} and {@code DEFAULT_MISSING} are clean outcomes with no accompanying error; the
 * remaining constants each admit a specific set of {@link ConfigErrorCode} values, enforced by
 * {@link ConfigReadResult}.
 */
public enum ConfigValueSource {
    /** Stored option. */
    STORED,
    /** Default missing option. */
    DEFAULT_MISSING,
    /** Default invalid option. */
    DEFAULT_INVALID,
    /** Default future version option. */
    DEFAULT_FUTURE_VERSION,
    /** Default migration failed option. */
    DEFAULT_MIGRATION_FAILED,
    /** Default unavailable option. */
    DEFAULT_UNAVAILABLE
}
