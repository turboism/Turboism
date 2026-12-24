package dev.turboism.sdk.event;

/**
 * Service-provider contract implemented by compile-time generated subscriber catalogs.
 *
 * @param <T> the value type
 */
public interface GeneratedSubscriberCatalog<T> {

    /** @return the exact concrete entrypoint type this catalog binds */
    Class<T> entrypointType();

    /**
     * Registers every generated subscriber method for the supplied exact entrypoint instance.
     *
     * @param entrypoint the entrypoint
     * @param registrar the registrar
     */
    void register(T entrypoint, EventSubscriberRegistrar registrar);
}
