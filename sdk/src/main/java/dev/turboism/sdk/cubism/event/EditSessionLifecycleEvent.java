package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one external {@code EditSession} transition.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before safe-to-intercept {@link Kind#OPEN} and plugin-initiated {@link Kind#COMMIT} or
 * {@link Kind#CANCEL} transitions, so a subscriber holding
 * {@code turboism.cubism.edit-session.intercept} may call {@link BeforeVeto#cancel(String)} to
 * refuse the transition before it engages the host edit scope or UI lock. {@link Before} is
 * published synchronously once the transition is admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 *
 * <p>Forced cancellation ({@link Kind#FORCE_CANCEL}), user-triggered cancellation, and host
 * cleanup paths never publish {@link BeforeVeto}, so teardown and plugin unloading cannot be
 * blocked.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface EditSessionLifecycleEvent extends TurboismEvent
        permits EditSessionLifecycleEvent.Before,
                EditSessionLifecycleEvent.BeforeVeto,
                EditSessionLifecycleEvent.On,
                EditSessionLifecycleEvent.After {

    /**
     * Returns the edit-session lifecycle operation this state describes.
     *
     * @return the kind
     */
    Kind kind();

    /**
     * Returns the target modeling document for this edit session.
     *
     * @return the document
     */
    DocumentId document();

    /**
     * Returns the identifier of the plugin that owns this edit session.
     *
     * @return the plugin ID
     */
    String pluginId();

    /** The edit-session lifecycle transition identity. */
    enum Kind {
        /** A new edit session is being admitted and engaging the UI lock. */
        OPEN,
        /** An active edit session is committing its native undo group. */
        COMMIT,
        /** An active edit session is cancelling and restoring pre-session state. */
        CANCEL,
        /** An active edit session is being forcibly cancelled by host or cleanup teardown. */
        FORCE_CANCEL
    }

    /**
     * State published synchronously when an admitted edit-session transition starts.
     *
     * @param kind the transition that is starting
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param cancelSource the cancellation source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Kind kind, DocumentId document, String pluginId, Optional<CancelSource> cancelSource)
            implements EditSessionLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind the kind
         * @param document the document
         * @param pluginId the plugin ID
         * @param cancelSource the cancel source
         */
        public Before {
            kind = Objects.requireNonNull(kind, "kind");
            document = Objects.requireNonNull(document, "document");
            pluginId = requirePluginId(pluginId);
            cancelSource = Objects.requireNonNull(cancelSource, "cancelSource");
        }
    }

    /**
     * Synchronous pre-transition veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.edit-session.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort {@link Kind#OPEN} or a
     * plugin-initiated {@link Kind#COMMIT} or {@link Kind#CANCEL} before the runtime acquires the
     * host edit scope or mutates session state. When vetoed, no {@link Before}, {@link On} or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements EditSessionLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final DocumentId document;
        private final String pluginId;
        private final Optional<CancelSource> cancelSource;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind the transition that is about to run
         * @param document the target modeling document
         * @param pluginId the owning plugin identifier
         * @param cancelSource the cancellation source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
         */
        public BeforeVeto(
                final Kind kind,
                final DocumentId document,
                final String pluginId,
                final Optional<CancelSource> cancelSource) {
            this(kind, document, pluginId, cancelSource, null);
        }

        private BeforeVeto(
                final Kind kind,
                final DocumentId document,
                final String pluginId,
                final Optional<CancelSource> cancelSource,
                final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.document = Objects.requireNonNull(document, "document");
            this.pluginId = requirePluginId(pluginId);
            this.cancelSource = Objects.requireNonNull(cancelSource, "cancelSource");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous edit-session veto.
         *
         * @param kind the transition that is about to run
         * @param document the target modeling document
         * @param pluginId the owning plugin identifier
         * @param cancelSource the cancellation source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Kind kind,
                final DocumentId document,
                final String pluginId,
                final Optional<CancelSource> cancelSource) {
            return new Callback(kind, document, pluginId, cancelSource);
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public DocumentId document() {
            return document;
        }

        @Override
        public String pluginId() {
            return pluginId;
        }

        /**
         * Returns the cancellation source for cancel transitions.
         *
         * @return the cancel source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
         */
        public Optional<CancelSource> cancelSource() {
            return cancelSource;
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
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Kind kind,
                    final DocumentId document,
                    final String pluginId,
                    final Optional<CancelSource> cancelSource) {
                event = new BeforeVeto(kind, document, pluginId, cancelSource, scope);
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
                            "Edit-session before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the edit-session transition took effect.
     *
     * @param kind the transition that ran
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param cancelSource the cancellation source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Kind kind, DocumentId document, String pluginId, Optional<CancelSource> cancelSource)
            implements EditSessionLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param kind the kind
         * @param document the document
         * @param pluginId the plugin ID
         * @param cancelSource the cancel source
         */
        public On {
            kind = Objects.requireNonNull(kind, "kind");
            document = Objects.requireNonNull(document, "document");
            pluginId = requirePluginId(pluginId);
            cancelSource = Objects.requireNonNull(cancelSource, "cancelSource");
        }
    }

    /**
     * State published after the edit-session transition settled.
     *
     * @param kind the transition that ran
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param succeeded whether the transition reached its requested result
     * @param cancelSource the cancellation source, empty for {@link Kind#OPEN} and {@link Kind#COMMIT}
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Kind kind, DocumentId document, String pluginId, boolean succeeded, Optional<CancelSource> cancelSource)
            implements EditSessionLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param kind the kind
         * @param document the document
         * @param pluginId the plugin ID
         * @param succeeded the succeeded flag
         * @param cancelSource the cancel source
         */
        public After {
            kind = Objects.requireNonNull(kind, "kind");
            document = Objects.requireNonNull(document, "document");
            pluginId = requirePluginId(pluginId);
            cancelSource = Objects.requireNonNull(cancelSource, "cancelSource");
        }
    }

    private static String requirePluginId(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        if (pluginId.isBlank()) {
            throw new IllegalArgumentException("pluginId must not be blank");
        }
        return pluginId;
    }
}
