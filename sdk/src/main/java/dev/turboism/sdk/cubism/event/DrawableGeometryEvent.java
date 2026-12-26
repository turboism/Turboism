package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/** Typed states of the semantic ArtMesh geometry replacement event family. */
@CubismEditor
public sealed interface DrawableGeometryEvent extends TurboismEvent
        permits DrawableGeometryEvent.Before, DrawableGeometryEvent.On, DrawableGeometryEvent.After {

    /**
     * Returns the detached ArtMesh projection participating in the operation.
     *
     * @return the drawable
     */
    Drawable drawable();

    /** Synchronous state published before the host geometry replacement. */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements DrawableGeometryEvent, CancellableEvent {
        private final Drawable drawable;
        private final ArtMeshGeometry requestedGeometry;
        private final CallbackScope callbackScope;
        private ArtMeshGeometry geometry;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code Before} instance.
         *
         * @param drawable the drawable
         * @param requestedGeometry the requested geometry
         * @param geometry the geometry
         */
        public Before(
                final Drawable drawable, final ArtMeshGeometry requestedGeometry, final ArtMeshGeometry geometry) {
            this(drawable, requestedGeometry, geometry, null);
        }

        private Before(
                final Drawable drawable,
                final ArtMeshGeometry requestedGeometry,
                final ArtMeshGeometry geometry,
                final CallbackScope callbackScope) {
            this.drawable = Objects.requireNonNull(drawable, "drawable");
            this.requestedGeometry = Objects.requireNonNull(requestedGeometry, "requestedGeometry");
            this.geometry = Objects.requireNonNull(geometry, "geometry");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens a callback-scoped mutable candidate for the intercepted geometry edit.
         *
         * @param drawable the drawable
         * @param requestedGeometry the requested geometry
         * @param geometry the geometry
         * @return the open callback
         */
        public static Callback openCallback(
                final Drawable drawable, final ArtMeshGeometry requestedGeometry, final ArtMeshGeometry geometry) {
            return new Callback(drawable, requestedGeometry, geometry);
        }

        @Override
        public Drawable drawable() {
            return drawable;
        }
        /**
         * Returns the geometry value originally requested by the write call.
         *
         * @return the requested geometry
         */
        public ArtMeshGeometry requestedGeometry() {
            return requestedGeometry;
        }
        /**
         * Returns the candidate geometry value that will be applied.
         *
         * @return the geometry
         */
        public ArtMeshGeometry geometry() {
            return geometry;
        }

        /**
         * Replaces the candidate geometry value for the current callback.
         *
         * @param geometry the geometry
         */
        public void setGeometry(final ArtMeshGeometry geometry) {
            if (callbackScope != null) callbackScope.requireOpen();
            this.geometry = Objects.requireNonNull(geometry, "geometry");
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
            private final Before event;

            private Callback(
                    final Drawable drawable, final ArtMeshGeometry requestedGeometry, final ArtMeshGeometry geometry) {
                event = new Before(drawable, requestedGeometry, geometry, scope);
            }

            /**
             * Returns the mutable event while this callback scope remains open.
             *
             * @return the event
             */
            public Before event() {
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
                            "Drawable geometry before-event mutation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published after a successful geometry replacement that changed the value.
     *
     * @param drawable the drawable
     * @param oldGeometry the old geometry
     * @param newGeometry the new geometry
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Drawable drawable, ArtMeshGeometry oldGeometry, ArtMeshGeometry newGeometry)
            implements DrawableGeometryEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param drawable the drawable
         * @param oldGeometry the old geometry
         * @param newGeometry the new geometry
         */
        public On {
            drawable = Objects.requireNonNull(drawable, "drawable");
            oldGeometry = Objects.requireNonNull(oldGeometry, "oldGeometry");
            newGeometry = Objects.requireNonNull(newGeometry, "newGeometry");
        }
    }

    /**
     * State published after every successful geometry replacement.
     *
     * @param drawable the drawable
     * @param finalGeometry the final geometry
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Drawable drawable, ArtMeshGeometry finalGeometry) implements DrawableGeometryEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param drawable the drawable
         * @param finalGeometry the final geometry
         */
        public After {
            drawable = Objects.requireNonNull(drawable, "drawable");
            finalGeometry = Objects.requireNonNull(finalGeometry, "finalGeometry");
        }
    }
}
