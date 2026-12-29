package dev.turboism.ui.deformertree;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.ui.customtree.CustomTreeRegistrySupport;

/**
 * Plugin-scoped, permission-enforced facade over {@link DeformerTreeCustomObjectCoordinator}.
 */
public final class RuntimeDeformerTreeCustomObjectRegistry
        extends CustomTreeRegistrySupport<DeformerTreeCustomObjectType, DeformerTreeCustomObject>
        implements DeformerTreeCustomObjectRegistry {

    /** Permission required to contribute custom objects to the Cubism Deformer tree. */
    public static final String REQUIRED_PERMISSION = CustomTreeRegistrySupport.REQUIRED_PERMISSION;

    private static final String OPERATION_PREFIX = "deformer-tree.custom-object.";
    private static final String CLOSED_MESSAGE = "Deformer tree custom object registry is closed.";

    /**
     * Creates a plugin-scoped custom Deformer tree registry bound to {@code scope}.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker enforcing manifest grants
     * @param coordinator shared session coordinator
     * @param scope plugin disposable scope triggering automatic cleanup on unload
     */
    public RuntimeDeformerTreeCustomObjectRegistry(
            final String pluginId,
            final PermissionChecker permissions,
            final DeformerTreeCustomObjectCoordinator coordinator,
            final DisposableScope scope) {
        super(pluginId, permissions, coordinator, scope, OPERATION_PREFIX, CLOSED_MESSAGE);
    }
}
