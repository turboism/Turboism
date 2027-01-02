package dev.turboism.adapter.cubism.editor.texture.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link ModelImageLifecycleEvent} states for model-image and raw-image write boundaries
 * under editor texture access.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ModelImageLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Model-image lifecycle events");

    /**
     * Immutable domain context shared across all phases of one model-image lifecycle operation.
     *
     * @param operation model-image write operation kind
     * @param modelIdentity logical model identity
     * @param modelImageId optional target model-image ID
     * @param rawImageId optional target raw-image ID
     * @param artMeshId optional target ArtMesh ID
     * @param groupName optional target group name
     * @param syncSourceUvs optional UV-sync flag for rebind operations
     * @param removePreviousInputs optional previous-input removal flag for rebind operations
     */
    public record Context(
            ModelImageLifecycleEvent.Operation operation,
            String modelIdentity,
            Optional<ModelImageId> modelImageId,
            Optional<RawImageId> rawImageId,
            Optional<ArtMeshId> artMeshId,
            Optional<String> groupName,
            Optional<Boolean> syncSourceUvs,
            Optional<Boolean> removePreviousInputs) {

        /**
         * Validates non-null context fields.
         *
         * @param operation model-image write operation kind
         * @param modelIdentity logical model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         */
        public Context {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = Objects.requireNonNull(modelIdentity, "modelIdentity");
            modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            groupName = Objects.requireNonNull(groupName, "groupName");
            syncSourceUvs = Objects.requireNonNull(syncSourceUvs, "syncSourceUvs");
            removePreviousInputs = Objects.requireNonNull(removePreviousInputs, "removePreviousInputs");
        }

        /**
         * Creates a baseline context with only operation and model identity populated.
         *
         * @param operation model-image write operation kind
         * @param modelIdentity logical model identity
         * @return baseline context
         */
        public static Context of(final ModelImageLifecycleEvent.Operation operation, final String modelIdentity) {
            return new Context(
                    operation,
                    modelIdentity,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());
        }

        /**
         * Returns a copy carrying the supplied model-image ID.
         *
         * @param id target model-image ID
         * @return updated context
         */
        public Context withModelImageId(final ModelImageId id) {
            return new Context(
                    operation,
                    modelIdentity,
                    Optional.of(Objects.requireNonNull(id, "id")),
                    rawImageId,
                    artMeshId,
                    groupName,
                    syncSourceUvs,
                    removePreviousInputs);
        }

        /**
         * Returns a copy carrying the supplied raw-image ID.
         *
         * @param id target raw-image ID
         * @return updated context
         */
        public Context withRawImageId(final RawImageId id) {
            return new Context(
                    operation,
                    modelIdentity,
                    modelImageId,
                    Optional.of(Objects.requireNonNull(id, "id")),
                    artMeshId,
                    groupName,
                    syncSourceUvs,
                    removePreviousInputs);
        }

        /**
         * Returns a copy carrying the supplied ArtMesh ID.
         *
         * @param id target ArtMesh ID
         * @return updated context
         */
        public Context withArtMeshId(final ArtMeshId id) {
            return new Context(
                    operation,
                    modelIdentity,
                    modelImageId,
                    rawImageId,
                    Optional.of(Objects.requireNonNull(id, "id")),
                    groupName,
                    syncSourceUvs,
                    removePreviousInputs);
        }

        /**
         * Returns a copy carrying the supplied optional group name.
         *
         * @param name optional group name
         * @return updated context
         */
        public Context withGroupName(final Optional<String> name) {
            return new Context(
                    operation,
                    modelIdentity,
                    modelImageId,
                    rawImageId,
                    artMeshId,
                    Objects.requireNonNull(name, "name"),
                    syncSourceUvs,
                    removePreviousInputs);
        }

        /**
         * Returns a copy carrying the supplied group name.
         *
         * @param name group name
         * @return updated context
         */
        public Context withGroupName(final String name) {
            return withGroupName(Optional.of(Objects.requireNonNull(name, "name")));
        }

        /**
         * Returns a copy carrying rebind UV-sync and previous-input removal flags.
         *
         * @param syncUvs whether source UVs are synchronized
         * @param removePrevious whether previous inputs are removed
         * @return updated context
         */
        public Context withRebindFlags(final boolean syncUvs, final boolean removePrevious) {
            return new Context(
                    operation,
                    modelIdentity,
                    modelImageId,
                    rawImageId,
                    artMeshId,
                    groupName,
                    Optional.of(syncUvs),
                    Optional.of(removePrevious));
        }
    }

    /**
     * Attaches the session broker used for runtime-owned model-image observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Consults the synchronous {@link ModelImageLifecycleEvent.BeforeVeto} state.
     *
     * @param context domain context for the pending operation
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(final Context context) {
        final Context checked = Objects.requireNonNull(context, "context");
        return publisher.veto(ModelImageLifecycleEvent.BeforeVeto.class, () -> {
            final ModelImageLifecycleEvent.BeforeVeto.Callback callback =
                    ModelImageLifecycleEvent.BeforeVeto.openCallback(
                            checked.operation(),
                            checked.modelIdentity(),
                            checked.modelImageId(),
                            checked.rawImageId(),
                            checked.artMeshId(),
                            checked.groupName(),
                            checked.syncSourceUvs(),
                            checked.removePreviousInputs());
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelImageLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted model-image operation is starting.
     *
     * @param context domain context for the operation
     */
    public void before(final Context context) {
        final Context checked = Objects.requireNonNull(context, "context");
        publisher.publishSync(new ModelImageLifecycleEvent.Before(
                checked.operation(),
                checked.modelIdentity(),
                checked.modelImageId(),
                checked.rawImageId(),
                checked.artMeshId(),
                checked.groupName(),
                checked.syncSourceUvs(),
                checked.removePreviousInputs()));
    }

    /**
     * Announces asynchronously that a model-image operation took effect.
     *
     * @param context domain context for the operation
     */
    public void on(final Context context) {
        final Context checked = Objects.requireNonNull(context, "context");
        publisher.publish(new ModelImageLifecycleEvent.On(
                checked.operation(),
                checked.modelIdentity(),
                checked.modelImageId(),
                checked.rawImageId(),
                checked.artMeshId(),
                checked.groupName(),
                checked.syncSourceUvs(),
                checked.removePreviousInputs()));
    }

    /**
     * Announces asynchronously that a model-image operation settled.
     *
     * @param context domain context for the operation
     * @param succeeded whether the operation succeeded
     */
    public void after(final Context context, final boolean succeeded) {
        final Context checked = Objects.requireNonNull(context, "context");
        publisher.publish(new ModelImageLifecycleEvent.After(
                checked.operation(),
                checked.modelIdentity(),
                checked.modelImageId(),
                checked.rawImageId(),
                checked.artMeshId(),
                checked.groupName(),
                checked.syncSourceUvs(),
                checked.removePreviousInputs(),
                succeeded));
    }
}
