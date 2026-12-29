package dev.turboism.ui.partstree;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import dev.turboism.ui.customtree.CustomTreeRegistrySupport;

/**
 * Plugin-scoped, permission-enforced facade over {@link PartsTreeCustomObjectCoordinator}.
 */
public final class RuntimePartsTreeCustomObjectRegistry
        extends CustomTreeRegistrySupport<PartsTreeCustomObjectType, PartsTreeCustomObject>
        implements PartsTreeCustomObjectRegistry {

    /** Permission required to contribute custom objects to the Cubism Parts tree. */
    public static final String REQUIRED_PERMISSION = CustomTreeRegistrySupport.REQUIRED_PERMISSION;

    private static final String OPERATION_PREFIX = "parts-tree.custom-object.";
    private static final String CLOSED_MESSAGE = "Parts tree custom object registry is closed.";

    /**
     * Creates a plugin-scoped custom Parts tree registry bound to {@code scope}.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker enforcing manifest grants
     * @param coordinator shared session coordinator
     * @param scope plugin disposable scope triggering automatic cleanup on unload
     */
    public RuntimePartsTreeCustomObjectRegistry(
            final String pluginId,
            final PermissionChecker permissions,
            final PartsTreeCustomObjectCoordinator coordinator,
            final DisposableScope scope) {
        super(pluginId, permissions, coordinator, scope, OPERATION_PREFIX, CLOSED_MESSAGE);
    }
}
