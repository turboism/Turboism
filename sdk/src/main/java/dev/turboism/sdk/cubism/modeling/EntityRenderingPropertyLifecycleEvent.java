package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states for programmatic rendering and metadata property writes across
 * {@code Part}, {@code Drawable}, and {@code Deformer} entities.
 *
 * <p>{@link BeforeVeto} is dispatched synchronously on the calling thread inside a callback scope
 * before the underlying host write runs, allowing subscribers holding
 * {@code turboism.cubism.model.intercept} to cancel the mutation via {@link BeforeVeto#cancel(String)}.
 * When vetoed, the host write is aborted and no {@link Before}, {@link On}, or {@link After} state
 * is published. Once admitted, {@link Before} is published synchronously while {@link On} and
 * {@link After} are delivered asynchronously.</p>
 */
@CubismEditor
public sealed interface EntityRenderingPropertyLifecycleEvent extends TurboismEvent
        permits EntityRenderingPropertyLifecycleEvent.BeforeVeto,
                EntityRenderingPropertyLifecycleEvent.Before,
                EntityRenderingPropertyLifecycleEvent.On,
                EntityRenderingPropertyLifecycleEvent.After {

    /**
     * Returns the kind of model entity targeted by this property write.
     *
     * @return the entity kind
     */
    EntityKind entityKind();

    /**
     * Returns the rendering or metadata property write operation.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the identifier of the target entity.
     *
     * @return the target entity id
     */
    String targetId();

    /** Model entity category targeted by {@link EntityRenderingPropertyLifecycleEvent}. */
    enum EntityKind {
        /** A Cubism Part entity. */
        PART,
        /** A Cubism Drawable (ArtMesh) entity. */
        DRAWABLE,
        /** A Cubism Deformer or WarpDeformer entity. */
        DEFORMER
    }

    /** Rendering and metadata property write operations covered by this lifecycle event. */
    enum Operation {
        /** Setting a Part short name. */
        SET_SHORT_NAME,
        /** Setting a Part edit color. */
        SET_EDIT_COLOR,
        /** Setting a Part sketch flag. */
        SET_SKETCH,
        /** Setting a Part default draw order. */
        SET_DEFAULT_ORDER,
        /** Setting Part clipping mask IDs. */
        SET_MASK_IDS,
        /** Setting alpha composition mode on a Part or Drawable. */
        SET_ALPHA_COMPOSITION,
        /** Setting Part offscreen rendering flag. */
        SET_USE_OFFSCREEN,
        /** Setting Part clipping mask inversion flag. */
        SET_INVERT_CLIPPING_MASK,
        /** Setting Part draw-order group enable flag. */
        SET_ENABLE_DRAW_ORDER_GROUP,
        /** Setting multiply color on a Part, Drawable, or Deformer. */
        SET_MULTIPLY_COLOR,
        /** Setting screen color on a Part, Drawable, or Deformer. */
        SET_SCREEN_COLOR,
        /** Setting color composition mode on a Part or Drawable. */
        SET_COLOR_COMPOSITION,
        /** Setting Drawable clipping mask IDs. */
        SET_CLIPPING_MASK_IDS,
        /** Setting Drawable inverted mask flag. */
        SET_INVERTED_MASK,
        /** Setting Drawable draw order. */
        SET_DRAW_ORDER,
        /** Setting Drawable backface culling flag. */
        SET_CULLING,
        /** Setting Drawable user data string. */
        SET_USER_DATA,
        /** Setting Drawable smoothing flag. */
        SET_SMOOTHING,
        /** Setting Drawable mesh-locked flag. */
        SET_MESH_LOCKED,
        /** Setting Drawable stored auto-mesh options. */
        SET_STORED_AUTO_MESH_OPTIONS,
        /** Applying a named auto-mesh preset to a Drawable's stored options. */
        APPLY_AUTO_MESH_PRESET,
        /** Setting WarpDeformer global Bezier edit type. */
        SET_GLOBAL_BEZIER_EDIT_TYPE
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the property write before any
     * host state is mutated.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements EntityRenderingPropertyLifecycleEvent, CancellableEvent {
        private final EntityKind entityKind;
        private final Operation operation;
        private final String targetId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param entityKind the entity kind
         * @param operation the operation
         * @param targetId the target entity id
         */
        public BeforeVeto(final EntityKind entityKind, final Operation operation, final String targetId) {
            this(entityKind, operation, targetId, null);
        }

        private BeforeVeto(
                final EntityKind entityKind,
                final Operation operation,
                final String targetId,
                final CallbackScope callbackScope) {
            this.entityKind = Objects.requireNonNull(entityKind, "entityKind");
            this.operation = Objects.requireNonNull(operation, "operation");
            this.targetId = Objects.requireNonNull(targetId, "targetId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous veto.
         *
         * @param entityKind the entity kind
         * @param operation the operation
         * @param targetId the target entity id
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final EntityKind entityKind, final Operation operation, final String targetId) {
            return new Callback(entityKind, operation, targetId);
        }

        @Override
        public EntityKind entityKind() {
            return entityKind;
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String targetId() {
            return targetId;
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
        @CubismEditor
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final EntityKind entityKind, final Operation operation, final String targetId) {
                event = new BeforeVeto(entityKind, operation, targetId, scope);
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
                            "Entity rendering property before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published synchronously when an admitted entity property write starts.
     *
     * @param entityKind the entity kind
     * @param operation the operation
     * @param targetId the target entity id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(EntityKind entityKind, Operation operation, String targetId)
            implements EntityRenderingPropertyLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param entityKind the entity kind
         * @param operation the operation
         * @param targetId the target entity id
         */
        public Before {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
        }
    }

    /**
     * State published asynchronously when the entity property write succeeded.
     *
     * @param entityKind the entity kind
     * @param operation the operation
     * @param targetId the target entity id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(EntityKind entityKind, Operation operation, String targetId)
            implements EntityRenderingPropertyLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param entityKind the entity kind
         * @param operation the operation
         * @param targetId the target entity id
         */
        public On {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
        }
    }

    /**
     * State published asynchronously after the entity property write settled.
     *
     * @param entityKind the entity kind
     * @param operation the operation
     * @param targetId the target entity id
     * @param succeeded whether the write completed without error
     * @param durationNanos wall-clock duration of the host write in nanoseconds
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(EntityKind entityKind, Operation operation, String targetId, boolean succeeded, long durationNanos)
            implements EntityRenderingPropertyLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param entityKind the entity kind
         * @param operation the operation
         * @param targetId the target entity id
         * @param succeeded whether the write completed without error
         * @param durationNanos wall-clock duration of the host write in nanoseconds
         */
        public After {
            entityKind = Objects.requireNonNull(entityKind, "entityKind");
            operation = Objects.requireNonNull(operation, "operation");
            targetId = Objects.requireNonNull(targetId, "targetId");
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("durationNanos must not be negative");
            }
        }
    }
}
