package dev.turboism.sdk.ui.deformertree;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.permission.RequiresPermission;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;

/**
 * Registry allowing plugins to display and interact with synthetic custom objects inside Cubism's
 * Deformer palette object tree without mutating native {@code CModelSource} data.
 *
 * <p>All registrations tie automatically to the plugin's disposable scope so unloading a plugin
 * cleanly removes every synthetic node and type it contributed.</p>
 */
@CubismEditor
@RequiresPermission("turboism.ui.panel.contribute")
public interface DeformerTreeCustomObjectRegistry {

    /**
     * Registers a custom object type definition.
     *
     * @param type immutable custom object type descriptor
     * @return registration whose closure unregisters the type and all objects using it
     */
    Registration registerType(DeformerTreeCustomObjectType type);

    /**
     * Inserts or updates one custom object inside the Deformer tree for its owning model.
     *
     * @param object immutable custom object snapshot
     * @return registration whose closure removes this object from the Deformer tree
     */
    Registration upsertObject(DeformerTreeCustomObject object);

    /**
     * Removes one previously registered custom object.
     *
     * @param modelGuid owning model GUID
     * @param objectId object identifier within the model
     * @return {@code true} if an object was removed
     */
    boolean removeObject(String modelGuid, String objectId);

    /**
     * Removes every custom object registered by the calling plugin for one model.
     *
     * @param modelGuid owning model GUID
     */
    void removeAllForModel(String modelGuid);

    /**
     * Lists all custom objects currently registered by the calling plugin for one model.
     *
     * @param modelGuid owning model GUID
     * @return immutable snapshot in registration order
     */
    List<DeformerTreeCustomObject> listObjects(String modelGuid);

    /**
     * Reports whether a live Deformer tree custom object host backs this registry.
     *
     * @return {@code false} only for {@link #unavailable()}
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed unavailable sentinel.
     *
     * @return shared unavailable registry sentinel
     */
    static DeformerTreeCustomObjectRegistry unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Fail-closed sentinel throwing {@link UnsupportedOperationException} on writes. */
    enum Unavailable implements DeformerTreeCustomObjectRegistry {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration registerType(final DeformerTreeCustomObjectType type) {
            Objects.requireNonNull(type, "type");
            throw new UnsupportedOperationException("Deformer tree custom object registry is unavailable.");
        }

        @Override
        public Registration upsertObject(final DeformerTreeCustomObject object) {
            Objects.requireNonNull(object, "object");
            throw new UnsupportedOperationException("Deformer tree custom object registry is unavailable.");
        }

        @Override
        public boolean removeObject(final String modelGuid, final String objectId) {
            Objects.requireNonNull(modelGuid, "modelGuid");
            Objects.requireNonNull(objectId, "objectId");
            return false;
        }

        @Override
        public void removeAllForModel(final String modelGuid) {
            Objects.requireNonNull(modelGuid, "modelGuid");
        }

        @Override
        public List<DeformerTreeCustomObject> listObjects(final String modelGuid) {
            Objects.requireNonNull(modelGuid, "modelGuid");
            return List.of();
        }
    }
}
