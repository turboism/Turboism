package dev.turboism.ui.customtree;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared plugin-scoped, permission-enforced registry base over a
 * {@link CustomTreeObjectCoordinator}.
 *
 * @param <T> custom object type definition
 * @param <O> custom object snapshot
 */
public abstract class CustomTreeRegistrySupport<T, O> implements AutoCloseable {

    /** Permission required to contribute custom objects to Cubism tree palettes. */
    public static final String REQUIRED_PERMISSION = "turboism.ui.panel.contribute";

    private final String pluginId;
    private final PermissionChecker permissions;
    private final CustomTreeObjectCoordinator<T, O, ?> coordinator;
    private final String opRegisterType;
    private final String opUpsertObject;
    private final String opRemoveObject;
    private final String opRemoveModel;
    private final String opListObjects;
    private final String closedMessage;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    /**
     * Creates a plugin-scoped registry support instance bound to {@code scope}.
     *
     * @param pluginId owning plugin identifier
     * @param permissions permission checker enforcing manifest grants
     * @param coordinator shared session coordinator
     * @param scope plugin disposable scope triggering automatic cleanup on unload
     * @param operationPrefix permission operation prefix
     * @param closedMessage exception message thrown when mutating a closed registry
     */
    protected CustomTreeRegistrySupport(
            final String pluginId,
            final PermissionChecker permissions,
            final CustomTreeObjectCoordinator<T, O, ?> coordinator,
            final DisposableScope scope,
            final String operationPrefix,
            final String closedMessage) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        Objects.requireNonNull(scope, "scope").register(this::close);
        final String prefix = Objects.requireNonNull(operationPrefix, "operationPrefix");
        this.opRegisterType = prefix + "register-type";
        this.opUpsertObject = prefix + "upsert";
        this.opRemoveObject = prefix + "remove";
        this.opRemoveModel = prefix + "remove-model";
        this.opListObjects = prefix + "list";
        this.closedMessage = Objects.requireNonNull(closedMessage, "closedMessage");
    }

    /**
     * Registers a custom object type and returns an idempotent cleanup handle.
     *
     * @param type custom object type definition
     * @return idempotent registration handle
     */
    public final Registration registerType(final T type) {
        Objects.requireNonNull(type, "type");
        requireOpen();
        permissions.check(REQUIRED_PERMISSION, opRegisterType);
        coordinator.registerType(pluginId, type);
        final String typeId = coordinator.descriptor().typeIdOfType(type);
        final AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                coordinator.unregisterType(pluginId, typeId);
            }
        };
    }

    /**
     * Inserts or replaces one custom object and returns an idempotent cleanup handle.
     *
     * @param object custom object snapshot
     * @return idempotent registration handle
     */
    public final Registration upsertObject(final O object) {
        Objects.requireNonNull(object, "object");
        requireOpen();
        permissions.check(REQUIRED_PERMISSION, opUpsertObject);
        coordinator.upsertObject(pluginId, object);
        final String modelGuid = coordinator.descriptor().modelGuidOf(object);
        final String objectId = coordinator.descriptor().objectIdOf(object);
        final AtomicBoolean active = new AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true, false)) {
                coordinator.removeObject(pluginId, modelGuid, objectId);
            }
        };
    }

    /**
     * Removes one custom object for the owning plugin.
     *
     * @param modelGuid model GUID
     * @param objectId object ID
     * @return {@code true} if removed
     */
    public final boolean removeObject(final String modelGuid, final String objectId) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(objectId, "objectId");
        if (closed.get()) {
            return false;
        }
        permissions.check(REQUIRED_PERMISSION, opRemoveObject);
        return coordinator.removeObject(pluginId, modelGuid, objectId);
    }

    /**
     * Removes every custom object owned by this plugin for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public final void removeAllForModel(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (closed.get()) {
            return;
        }
        permissions.check(REQUIRED_PERMISSION, opRemoveModel);
        coordinator.removeAllForPluginModel(pluginId, modelGuid);
    }

    /**
     * Lists all custom objects owned by this plugin for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable snapshot list
     */
    public final List<O> listObjects(final String modelGuid) {
        Objects.requireNonNull(modelGuid, "modelGuid");
        if (closed.get()) {
            return List.of();
        }
        permissions.check(REQUIRED_PERMISSION, opListObjects);
        return coordinator.listObjectsForPlugin(pluginId, modelGuid);
    }

    @Override
    public final void close() {
        if (closed.compareAndSet(false, true)) {
            coordinator.removePlugin(pluginId);
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException(closedMessage);
        }
    }
}
