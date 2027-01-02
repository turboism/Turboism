package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one parameterized modeling, batch keyform, or parameter/viewer
 * configuration write command.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the command opens a host write transaction or mutates model/viewer state, so a subscriber
 * holding {@code turboism.cubism.modeling-command.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the command before any host state is modified.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ModelingCommandLifecycleEvent extends TurboismEvent
        permits ModelingCommandLifecycleEvent.Before,
                ModelingCommandLifecycleEvent.BeforeVeto,
                ModelingCommandLifecycleEvent.On,
                ModelingCommandLifecycleEvent.After {

    /**
     * Returns the modeling command operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns an optional human-readable detail summarizing the command scope or parameters.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The modeling or keyform write command operation identity. */
    enum Operation {
        /** Applying model canvas size and anchor settings ({@code MODEL_SETTING}). */
        MODEL_SETTING,
        /** Resizing the entire model document by scale ({@code RESIZE_MODEL_DOCUMENT}). */
        RESIZE_MODEL_DOCUMENT,
        /** Reflecting selected modeling objects across an axis ({@code MODELING_REFLECTION}). */
        MODELING_REFLECTION,
        /** Automatically synthesizing four-corner keyform blends ({@code AUTO_BLEND_4_CORNER}). */
        AUTO_BLEND_4_CORNER,
        /** Applying extended interpolation to keyforms ({@code EDIT_EXTENSION_INTERPOLATION}). */
        EDIT_EXTENSION_INTERPOLATION,
        /** Inverting movement across selected keyforms ({@code INVERSION_OF_MOVEMENT}). */
        INVERSION_OF_MOVEMENT,
        /** Reversing all keyforms for a parameter ({@code EDIT_REVERSE_ALL_KEYS}). */
        EDIT_REVERSE_ALL_KEYS,
        /** Editing multi-key combinations across modeling objects ({@code EDIT_MULTIKEY}). */
        EDIT_MULTIKEY,
        /** Editing multi-key combinations for ArtPaths ({@code EDIT_MULTIKEY_FOR_ARTPATH}). */
        EDIT_MULTIKEY_FOR_ARTPATH,
        /** Updating morph target constraints ({@code SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG}). */
        SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
        /** Updating multi-paste shape settings ({@code DISPLAY_MULTI_PASTE_SHAPE_DIALOG}). */
        DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
        /** Updating parameter bookmark settings ({@code OPEN_PARAMETER_BOOKMARK_SETTING}). */
        OPEN_PARAMETER_BOOKMARK_SETTING,
        /** Reorganizing viewer track cursor settings via {@code SHOW_VIEWER}. */
        REORGANIZE_VIEWER_TRACK_CURSOR_SETTINGS,
        /** Merging selected points in modeling mode ({@code MODELING_MERGE_POINTS}). */
        MODELING_MERGE_POINTS
    }

    /**
     * State published synchronously when an admitted modeling command write starts.
     *
     * @param operation the operation that is starting
     * @param detail optional summary of command scope or parameters
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> detail) implements ModelingCommandLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param detail optional summary of command scope or parameters
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.modeling-command.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the modeling command before any
     * host mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is
     * published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelingCommandLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param detail optional summary of command scope or parameters
         */
        public BeforeVeto(final Operation operation, final Optional<String> detail) {
            this(operation, detail, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> detail, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous modeling command veto.
         *
         * @param operation the operation that is about to run
         * @param detail optional summary of command scope or parameters
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> detail) {
            return new Callback(operation, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> detail() {
            return detail;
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

            private Callback(final Operation operation, final Optional<String> detail) {
                event = new BeforeVeto(operation, detail, scope);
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
                            "Modeling command before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the modeling command write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param detail optional summary of command scope or parameters
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> detail) implements ModelingCommandLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param detail optional summary of command scope or parameters
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the modeling command write settles.
     *
     * @param operation the operation that settled
     * @param detail optional summary of command scope or parameters
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<String> detail, boolean succeeded)
            implements ModelingCommandLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param detail optional summary of command scope or parameters
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
