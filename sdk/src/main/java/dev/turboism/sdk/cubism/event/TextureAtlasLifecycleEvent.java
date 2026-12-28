package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one texture-atlas editor operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the native automatic-layout entry and before a plugin layout is applied, so a subscriber
 * holding the texture-atlas interception permission may call {@link BeforeVeto#cancel(String)} to
 * keep a hand-tuned UV arrangement. {@link Before} is published synchronously once the operation is
 * admitted, while {@link On} and {@link After} are asynchronous observations. Only
 * {@code BeforeVeto} can veto.</p>
 *
 * <p>The contract exists so a subscriber refreshes on the actual atlas change instead of polling
 * the host editor session. {@link Operation#DATA_MODEL_CHANGED} reports a captured host data-model
 * object, which means the atlas contents may have changed without a runtime-invoked operation.</p>
 *
 * <p>Scope is strictly limited to texture-atlas layout, atlas page management
 * ({@link Operation#ADD_TEXTURE_ATLAS}, {@link Operation#REMOVE_TEXTURE_ATLAS},
 * {@link Operation#RESIZE_TEXTURE_ATLAS}, {@link Operation#APPEND_TEXTURE_ATLAS_PAGES}),
 * model texture-input mode and preview reduction ratio
 * ({@link Operation#SET_TEXTURE_INPUT_MODE}, {@link Operation#SET_PREVIEW_REDUCTION_RATIO}),
 * headless atlas-to-raw-image restoration ({@link Operation#GENERATE_RAW_IMAGES_FROM_ATLAS}), and
 * ArtMesh atlas-region rebinding ({@link Operation#REBIND_TEXTURE_ATLAS_REGION}). Model-image and
 * raw-image library membership or model-image binding/input writes ({@code addModelImageGroup},
 * {@code removeModelImage}, {@code removeRawImage}, {@code registerImageAndBind},
 * {@code bindModelImage}, {@code rebindModelImage}, and model-image input writes such as
 * {@code EditorTextureModelImageInputAccess}) are outside atlas-layout scope and do not emit this
 * event family.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface TextureAtlasLifecycleEvent extends TurboismEvent
        permits TextureAtlasLifecycleEvent.Before,
                TextureAtlasLifecycleEvent.BeforeVeto,
                TextureAtlasLifecycleEvent.On,
                TextureAtlasLifecycleEvent.After {

    /**
     * Returns the texture-atlas operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /** The texture-atlas operation identity. */
    enum Operation {
        /** A texture-atlas editor data model was captured from the host. */
        OPEN_EDITOR,
        /** The authoring layout algorithm ran. */
        AUTO_LAYOUT,
        /** A validated layout plan was written to the atlas. */
        APPLY_LAYOUT,
        /** A host data-model object was captured, so atlas contents may have changed. */
        DATA_MODEL_CHANGED,
        /** The model texture input mode switched between model image and texture atlas. */
        SET_TEXTURE_INPUT_MODE,
        /** The model texture preview reduction ratio was updated. */
        SET_PREVIEW_REDUCTION_RATIO,
        /** Raw layered images were headlessly restored from a locked cached texture atlas. */
        GENERATE_RAW_IMAGES_FROM_ATLAS,
        /** A new texture atlas page was added to the model. */
        ADD_TEXTURE_ATLAS,
        /** An existing texture atlas page was removed from the model. */
        REMOVE_TEXTURE_ATLAS,
        /** An existing texture atlas page was resized. */
        RESIZE_TEXTURE_ATLAS,
        /** One or more new texture atlas pages and placements were appended to the model. */
        APPEND_TEXTURE_ATLAS_PAGES,
        /** An ArtMesh texture-input extension was rebound to a texture atlas region. */
        REBIND_TEXTURE_ATLAS_REGION
    }

    /**
     * State published when the operation starts.
     *
     * @param operation the operation that is starting
     * @param algorithmId the selected layout algorithm, empty when the operation selects none
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> algorithmId) implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param algorithmId the algorithm ID
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            algorithmId = Objects.requireNonNull(algorithmId, "algorithmId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.texture-atlas.intercept} may call
     * {@link #cancel(String)} inside the callback scope to keep the current atlas layout: the native
     * automatic-layout entry returns without packing, and no {@link Before}, {@link On} or
     * {@link After} is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements TextureAtlasLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> algorithmId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param algorithmId the selected layout algorithm, empty when the operation selects none
         */
        public BeforeVeto(final Operation operation, final Optional<String> algorithmId) {
            this(operation, algorithmId, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> algorithmId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.algorithmId = Objects.requireNonNull(algorithmId, "algorithmId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous texture-atlas veto.
         *
         * @param operation the operation that is about to run
         * @param algorithmId the selected layout algorithm, empty when the operation selects none
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> algorithmId) {
            return new Callback(operation, algorithmId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        /**
         * Returns the selected layout algorithm.
         *
         * @return the algorithm ID, empty when the operation selects none
         */
        public Optional<String> algorithmId() {
            return algorithmId;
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

            private Callback(final Operation operation, final Optional<String> algorithmId) {
                event = new BeforeVeto(operation, algorithmId, scope);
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
                            "Texture-atlas before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the operation provably took effect.
     *
     * @param operation the operation that ran
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation) implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published after the operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param algorithmId the selected layout algorithm, empty when the operation selects none
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, boolean succeeded, Optional<String> algorithmId)
            implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param succeeded the succeeded
         * @param algorithmId the algorithm ID
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            algorithmId = Objects.requireNonNull(algorithmId, "algorithmId");
        }
    }
}
