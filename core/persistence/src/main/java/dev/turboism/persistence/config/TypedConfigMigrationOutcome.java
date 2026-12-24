package dev.turboism.persistence.config;

import java.util.Map;

/**
 * Classified result of one {@link TypedConfigMigrationPolicy} walk.
 *
 * <p>The outcome carries no revision, error code or user-facing message: the caller owns the
 * document revision and decides how a failure is presented. Only a
 * {@link TypedConfigMigrationStatus#MIGRATED} outcome carries values.
 *
 * @param status how the stored document was classified
 * @param encodedValues the migrated values when {@code status} is {@code MIGRATED}, otherwise empty
 */
public record TypedConfigMigrationOutcome(TypedConfigMigrationStatus status, Map<String, String> encodedValues) {
    /**
     * Creates a new {@code TypedConfigMigrationOutcome} instance.
     *
     * @param status the status
     * @param encodedValues the encoded values
     */
    public TypedConfigMigrationOutcome {
        encodedValues = Map.copyOf(encodedValues);
    }

    /**
     * Returns whether the document is at the registered schema version.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    public boolean migrated() {
        return status == TypedConfigMigrationStatus.MIGRATED;
    }
}
