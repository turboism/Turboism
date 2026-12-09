package dev.turboism.ui.partstree;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plugin-scoped, permission-enforced facade over {@link PartsTreeCustomObjectCoordinator}.
 */
public final class RuntimePartsTreeCustomObjectRegistry implements PartsTreeCustomObjectRegistry, AutoCloseable {

    /** Permission required to contribute custom objects to the Cubism Parts tree. */
    public static final String REQUIRED_PERMISSION = "turboism.ui.panel.contribute";

    private static final String OP_REGISTER_TYPE = "parts-tree.custom-object.register-type";
    private static final String OP_UPSERT_OBJECT = "parts-tree.custom-object.upsert";
    private static final String OP_REMOVE_OBJECT = "parts-tree.custom-object.remove";
    private static final String OP_REMOVE_MODEL = "parts-tree.custom-object.remove-model";
    private static final String OP_LIST_OBJECTS = "parts-tree.custom-object.list";

    private final String pluginId;
    private final PermissionChecker permissions;
    private final PartsTreeCustomObjectCoordinator coordinator;
    private final AtomicBoolean closed = new AtomicBoolean(false);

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
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        Objects.requireNonNull(scope, "scope").register(this::close);
    }

    @Override
    public Registration registerType(final PartsTreeCustomObjectType type) {
        Objects.requireNonNull(type, "type");
        requireOpen();
        permissions.check(REQUIRED_PERMISSION, OP_REGISTER_TYPE);
        coordinator.registerType(pluginId, type);
        final AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                coordinator.unregisterType(pluginId, type.typeId());
            }
        };
    }

    @Override
    public Registration upsertObject(final PartsTreeCustomObject object) {
        Objects.requireNonNull(object, "object");
        requireOpen();
        permissions.check(REQUIRED_PERMISSION, OP_UPSERT_OBJECT);
        coordinator.upsertObject(pluginId, object);
        final AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                coordinator.removeObject(pluginId, object.modelGuid(), object.objectId());
            }
        };
    }

    @Override
    public boolean removeObject(final String modelGuid, final String objectId) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(objectId, "objectId");
        if (closed.get()) {
            return false;
        }
        permissions.check(REQUIRED_PERMISSION, OP_REMOVE_OBJECT);
        return coordinator.removeObject(pluginId, modelGuid, objectId);
    }

    @Override
    public void removeAllForModel(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (closed.get()) {
            return;
        }
        permissions.check(REQUIRED_PERMISSION, OP_REMOVE_MODEL);
        coordinator.removeAllForPluginModel(pluginId, modelGuid);
    }

    @Override
    public List<PartsTreeCustomObject> listObjects(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (closed.get()) {
            return List.of();
        }
        permissions.check(REQUIRED_PERMISSION, OP_LIST_OBJECTS);
        return coordinator.listObjectsForPlugin(pluginId, modelGuid);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            coordinator.removePlugin(pluginId);
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Parts tree custom object registry is closed.");
        }
    }
}
