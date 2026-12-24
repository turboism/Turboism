package dev.turboism.sdk.config;

/**
 * Why a typed config schema registration was refused by the runtime.
 *
 * <p>Distinct from {@link ConfigSchemaValidationError}, which covers schemas that are malformed in
 * themselves rather than rejected by the host.
 */
public enum ConfigRegistrationError {
    /** Permission denied option. */
    PERMISSION_DENIED,
    /** Runtime unavailable option. */
    RUNTIME_UNAVAILABLE,
    /** Registration failed option. */
    REGISTRATION_FAILED
}
