package dev.turboism.sdk.permission;

/**
 * Declared permission as read from plugin meta.
 */
public interface PluginPermission {

    /**
     * Returns the permission's stable identifier.
     *
     * @return the ID
     */
    String id();

    /**
     * Returns the declared scope the permission applies to.
     *
     * @return the scope
     */
    String scope();

    /**
     * Returns the plugin-declared justification for the permission.
     *
     * @return the reason
     */
    String reason();
}
