package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one model-image or raw-image library authoring operation on
 * {@link dev.turboism.sdk.cubism.model.ModelTextures}.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before host mutation, {@code AuthorizedImageContent.claim()}, or batch pre-decode begins, so a
 * subscriber holding {@code turboism.cubism.model-image.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write. {@link Before} is published synchronously
 * once the operation is admitted, while {@link On} and {@link After} are asynchronous observations.
 * Only {@code BeforeVeto} can veto.</p>
 *
 * <p>Scope covers the 11 model-image and raw-image write operations on
 * {@link dev.turboism.sdk.cubism.model.ModelTextures}: model-image group creation, model-image and
 * raw-image removal, batch image-group registration scoping, image registration and binding or
 * rebinding, model-image binding and rebinding, raw-source switching, layer-input updates, and
 * model-image memo updates. Texture-atlas layout and page operations remain governed by
 * {@link dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent}, and PSD replacement remains governed by
 * {@link dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent}.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ModelImageLifecycleEvent extends TurboismEvent
        permits ModelImageLifecycleEvent.Before,
                ModelImageLifecycleEvent.BeforeVeto,
                ModelImageLifecycleEvent.On,
                ModelImageLifecycleEvent.After {

    /**
     * Returns the model-image operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this operation.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the target model-image identifier when applicable.
     *
     * @return the model-image ID, or empty when the operation does not target an existing model image
     */
    Optional<ModelImageId> modelImageId();

    /**
     * Returns the target raw-image identifier when applicable.
     *
     * @return the raw-image ID, or empty when the operation does not target a specific raw image
     */
    Optional<RawImageId> rawImageId();

    /**
     * Returns the target ArtMesh identifier when applicable.
     *
     * @return the ArtMesh ID, or empty when the operation does not target an ArtMesh
     */
    Optional<ArtMeshId> artMeshId();

    /**
     * Returns the target model-image group name when applicable.
     *
     * @return the group name, or empty when the operation does not specify a group name
     */
    Optional<String> groupName();

    /**
     * Returns whether source UVs will be synchronized during a rebind operation.
     *
     * @return {@code Optional.of(boolean)} for rebind operations, or empty otherwise
     */
    Optional<Boolean> syncSourceUvs();

    /**
     * Returns whether previous texture inputs will be removed during a rebind operation.
     *
     * @return {@code Optional.of(boolean)} for rebind operations, or empty otherwise
     */
    Optional<Boolean> removePreviousInputs();

    /** The model-image and raw-image write operation identity. */
    enum Operation {
        /** A new model-image group is added to the model texture library. */
        ADD_MODEL_IMAGE_GROUP,
        /** An existing model image is removed from the model texture library. */
        REMOVE_MODEL_IMAGE,
        /** An existing raw image is removed from the model texture library. */
        REMOVE_RAW_IMAGE,
        /** A batch image-registration group scope is entered around grouped image writes. */
        WITH_IMAGE_GROUP,
        /** An authorized image is registered as a model image and bound to an ArtMesh. */
        REGISTER_IMAGE_AND_BIND,
        /** An authorized image is registered as a model image and rebound to an ArtMesh. */
        REGISTER_IMAGE_AND_REBIND,
        /** An existing model image is bound to an ArtMesh. */
        BIND_MODEL_IMAGE,
        /** An existing ArtMesh texture input is rebound to a model image. */
        REBIND_MODEL_IMAGE,
        /** A model image's active raw-image source is switched. */
        SWITCH_MODEL_IMAGE_RAW_SOURCE,
        /** A model image's raw-image layer inputs are updated. */
        UPDATE_MODEL_IMAGE_LAYER_INPUTS,
        /** A model image's memo text is updated. */
        SET_MODEL_IMAGE_MEMO
    }

    /**
     * State published synchronously when an admitted model-image operation starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param modelImageId optional target model-image ID
     * @param rawImageId optional target raw-image ID
     * @param artMeshId optional target ArtMesh ID
     * @param groupName optional target group name
     * @param syncSourceUvs optional UV-sync flag for rebind operations
     * @param removePreviousInputs optional previous-input removal flag for rebind operations
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Operation operation,
            String modelIdentity,
            Optional<ModelImageId> modelImageId,
            Optional<RawImageId> rawImageId,
            Optional<ArtMeshId> artMeshId,
            Optional<String> groupName,
            Optional<Boolean> syncSourceUvs,
            Optional<Boolean> removePreviousInputs)
            implements ModelImageLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            groupName = Objects.requireNonNull(groupName, "groupName");
            syncSourceUvs = Objects.requireNonNull(syncSourceUvs, "syncSourceUvs");
            removePreviousInputs = Objects.requireNonNull(removePreviousInputs, "removePreviousInputs");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model-image.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the model-image write before
     * host mutation, image grant consumption, or batch pre-decode begins. When vetoed, no
     * {@link Before}, {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelImageLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final Optional<ModelImageId> modelImageId;
        private final Optional<RawImageId> rawImageId;
        private final Optional<ArtMeshId> artMeshId;
        private final Optional<String> groupName;
        private final Optional<Boolean> syncSourceUvs;
        private final Optional<Boolean> removePreviousInputs;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         */
        public BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final Optional<ModelImageId> modelImageId,
                final Optional<RawImageId> rawImageId,
                final Optional<ArtMeshId> artMeshId,
                final Optional<String> groupName,
                final Optional<Boolean> syncSourceUvs,
                final Optional<Boolean> removePreviousInputs) {
            this(
                    operation,
                    modelIdentity,
                    modelImageId,
                    rawImageId,
                    artMeshId,
                    groupName,
                    syncSourceUvs,
                    removePreviousInputs,
                    null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final Optional<ModelImageId> modelImageId,
                final Optional<RawImageId> rawImageId,
                final Optional<ArtMeshId> artMeshId,
                final Optional<String> groupName,
                final Optional<Boolean> syncSourceUvs,
                final Optional<Boolean> removePreviousInputs,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
            this.rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
            this.artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            this.groupName = Objects.requireNonNull(groupName, "groupName");
            this.syncSourceUvs = Objects.requireNonNull(syncSourceUvs, "syncSourceUvs");
            this.removePreviousInputs = Objects.requireNonNull(removePreviousInputs, "removePreviousInputs");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous model-image veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation,
                final String modelIdentity,
                final Optional<ModelImageId> modelImageId,
                final Optional<RawImageId> rawImageId,
                final Optional<ArtMeshId> artMeshId,
                final Optional<String> groupName,
                final Optional<Boolean> syncSourceUvs,
                final Optional<Boolean> removePreviousInputs) {
            return new Callback(
                    operation,
                    modelIdentity,
                    modelImageId,
                    rawImageId,
                    artMeshId,
                    groupName,
                    syncSourceUvs,
                    removePreviousInputs);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String modelIdentity() {
            return modelIdentity;
        }

        @Override
        public Optional<ModelImageId> modelImageId() {
            return modelImageId;
        }

        @Override
        public Optional<RawImageId> rawImageId() {
            return rawImageId;
        }

        @Override
        public Optional<ArtMeshId> artMeshId() {
            return artMeshId;
        }

        @Override
        public Optional<String> groupName() {
            return groupName;
        }

        @Override
        public Optional<Boolean> syncSourceUvs() {
            return syncSourceUvs;
        }

        @Override
        public Optional<Boolean> removePreviousInputs() {
            return removePreviousInputs;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Operation operation,
                    final String modelIdentity,
                    final Optional<ModelImageId> modelImageId,
                    final Optional<RawImageId> rawImageId,
                    final Optional<ArtMeshId> artMeshId,
                    final Optional<String> groupName,
                    final Optional<Boolean> syncSourceUvs,
                    final Optional<Boolean> removePreviousInputs) {
                event = new BeforeVeto(
                        operation,
                        modelIdentity,
                        modelImageId,
                        rawImageId,
                        artMeshId,
                        groupName,
                        syncSourceUvs,
                        removePreviousInputs,
                        scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException(
                            "Model-image before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the model-image operation provably took effect.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param modelImageId optional target model-image ID
     * @param rawImageId optional target raw-image ID
     * @param artMeshId optional target ArtMesh ID
     * @param groupName optional target group name
     * @param syncSourceUvs optional UV-sync flag
     * @param removePreviousInputs optional previous-input removal flag
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Operation operation,
            String modelIdentity,
            Optional<ModelImageId> modelImageId,
            Optional<RawImageId> rawImageId,
            Optional<ArtMeshId> artMeshId,
            Optional<String> groupName,
            Optional<Boolean> syncSourceUvs,
            Optional<Boolean> removePreviousInputs)
            implements ModelImageLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            groupName = Objects.requireNonNull(groupName, "groupName");
            syncSourceUvs = Objects.requireNonNull(syncSourceUvs, "syncSourceUvs");
            removePreviousInputs = Objects.requireNonNull(removePreviousInputs, "removePreviousInputs");
        }
    }

    /**
     * State published asynchronously after the model-image operation settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param modelImageId optional target model-image ID
     * @param rawImageId optional target raw-image ID
     * @param artMeshId optional target ArtMesh ID
     * @param groupName optional target group name
     * @param syncSourceUvs optional UV-sync flag
     * @param removePreviousInputs optional previous-input removal flag
     * @param succeeded whether the operation reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Operation operation,
            String modelIdentity,
            Optional<ModelImageId> modelImageId,
            Optional<RawImageId> rawImageId,
            Optional<ArtMeshId> artMeshId,
            Optional<String> groupName,
            Optional<Boolean> syncSourceUvs,
            Optional<Boolean> removePreviousInputs,
            boolean succeeded)
            implements ModelImageLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the target model identity
         * @param modelImageId optional target model-image ID
         * @param rawImageId optional target raw-image ID
         * @param artMeshId optional target ArtMesh ID
         * @param groupName optional target group name
         * @param syncSourceUvs optional UV-sync flag
         * @param removePreviousInputs optional previous-input removal flag
         * @param succeeded whether the operation succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
            rawImageId = Objects.requireNonNull(rawImageId, "rawImageId");
            artMeshId = Objects.requireNonNull(artMeshId, "artMeshId");
            groupName = Objects.requireNonNull(groupName, "groupName");
            syncSourceUvs = Objects.requireNonNull(syncSourceUvs, "syncSourceUvs");
            removePreviousInputs = Objects.requireNonNull(removePreviousInputs, "removePreviousInputs");
        }
    }

    private static String requireNonBlank(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }
}
