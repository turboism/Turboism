package dev.turboism.sdk.config;

/**
 * Why a declared {@link ConfigSchema} (or its migration chain) is itself malformed.
 *
 * <p>Covers identity and path collisions across schemas, per-key defects, and migration chains that
 * are incomplete ({@code MIGRATION_GAP}), ambiguous ({@code MIGRATION_BRANCH}) or looping
 * ({@code MIGRATION_CYCLE}).
 */
public enum ConfigSchemaValidationError {
    /** Invalid schema option. */
    INVALID_SCHEMA,
    /** Invalid config ID option. */
    INVALID_CONFIG_ID,
    /** Invalid path option. */
    INVALID_PATH,
    /** Invalid version option. */
    INVALID_VERSION,
    /** Duplicate config ID option. */
    DUPLICATE_CONFIG_ID,
    /** Duplicate path option. */
    DUPLICATE_PATH,
    /** Invalid key option. */
    INVALID_KEY,
    /** Duplicate key option. */
    DUPLICATE_KEY,
    /** Invalid codec option. */
    INVALID_CODEC,
    /** Invalid default value option. */
    INVALID_DEFAULT_VALUE,
    /** Invalid migration option. */
    INVALID_MIGRATION,
    /** Migration gap option. */
    MIGRATION_GAP,
    /** Migration branch option. */
    MIGRATION_BRANCH,
    /** Migration cycle option. */
    MIGRATION_CYCLE
}
