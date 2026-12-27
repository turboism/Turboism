package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one custom {@code TemporaryDeformSession} tool transition.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@link Kind#ACTIVATE}, so a subscriber holding
 * {@code turboism.cubism.temporary-deform.intercept} may call {@link BeforeVeto#cancel(String)}
 * to block activation before the native temporary deform handler is bound. {@link Before} is
 * published synchronously once the transition is admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 *
 * <p>Tool unregistration ({@link Kind#UNREGISTER}), deactivation ({@link Kind#DEACTIVATE}), host
 * unbind ({@link Kind#HOST_UNBIND}), and switching back to a native tool
 * ({@link Kind#HOST_SWITCH_TO_NATIVE}) never publish {@link BeforeVeto}, so host and plugin
 * teardown paths are never blocked. High-frequency pointer and render callbacks remain direct EDT
 * invocations on {@code TemporaryDeformSession} and are never published to the event bus.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface TemporaryDeformLifecycleEvent extends TurboismEvent
        permits TemporaryDeformLifecycleEvent.Before,
                TemporaryDeformLifecycleEvent.BeforeVeto,
                TemporaryDeformLifecycleEvent.On,
                TemporaryDeformLifecycleEvent.After {

    /**
     * Returns the temporary-deform lifecycle operation this state describes.
     *
     * @return the kind
     */
    Kind kind();

    /**
     * Returns the identifier of the plugin that owns the temporary deform tool.
     *
     * @return the plugin ID
     */
    String pluginId();

    /**
     * Returns the plugin-local tool identifier.
     *
     * @return the tool ID
     */
    String toolId();

    /**
     * Returns the generation-qualified tool identifier managed by the coordinator.
     *
     * @return the qualified ID
     */
    String qualifiedId();

    /** The temporary-deform lifecycle transition identity. */
    enum Kind {
        /** A custom temporary deform tool was registered. */
        REGISTER,
        /** A custom temporary deform tool was unregistered. */
        UNREGISTER,
        /** A custom temporary deform tool is activating on the modeling view. */
        ACTIVATE,
        /** An active custom temporary deform tool is deactivating. */
        DEACTIVATE,
        /** The host unbound the active custom temporary deform handler. */
        HOST_UNBIND,
        /** The host switched from the custom temporary deform tool back to a native tool. */
        HOST_SWITCH_TO_NATIVE
    }

    /**
     * State published synchronously when an admitted temporary-deform transition starts.
     *
     * @param kind the transition that is starting
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Kind kind, String pluginId, String toolId, String qualifiedId)
            implements TemporaryDeformLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind the kind
         * @param pluginId the plugin ID
         * @param toolId the tool ID
         * @param qualifiedId the qualified ID
         */
        public Before {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireText(pluginId, "pluginId");
            toolId = requireText(toolId, "toolId");
            qualifiedId = requireText(qualifiedId, "qualifiedId");
        }
    }

    /**
     * Synchronous pre-activation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.temporary-deform.intercept} may call
     * {@link #cancel(String)} inside the callback scope to block {@link Kind#ACTIVATE} before the
     * host temporary deform handler is bound. When vetoed, no {@link Before}, {@link On} or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements TemporaryDeformLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final String pluginId;
        private final String toolId;
        private final String qualifiedId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind the transition that is about to run
         * @param pluginId the owning plugin identifier
         * @param toolId the plugin-local tool identifier
         * @param qualifiedId the generation-qualified tool identifier
         */
        public BeforeVeto(final Kind kind, final String pluginId, final String toolId, final String qualifiedId) {
            this(kind, pluginId, toolId, qualifiedId, null);
        }

        private BeforeVeto(
                final Kind kind,
                final String pluginId,
                final String toolId,
                final String qualifiedId,
                final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.pluginId = requireText(pluginId, "pluginId");
            this.toolId = requireText(toolId, "toolId");
            this.qualifiedId = requireText(qualifiedId, "qualifiedId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous temporary-deform veto.
         *
         * @param kind the transition that is about to run
         * @param pluginId the owning plugin identifier
         * @param toolId the plugin-local tool identifier
         * @param qualifiedId the generation-qualified tool identifier
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Kind kind, final String pluginId, final String toolId, final String qualifiedId) {
            return new Callback(kind, pluginId, toolId, qualifiedId);
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public String pluginId() {
            return pluginId;
        }

        @Override
        public String toolId() {
            return toolId;
        }

        @Override
        public String qualifiedId() {
            return qualifiedId;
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

            private Callback(final Kind kind, final String pluginId, final String toolId, final String qualifiedId) {
                event = new BeforeVeto(kind, pluginId, toolId, qualifiedId, scope);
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
                            "Temporary-deform before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the temporary-deform transition took effect.
     *
     * @param kind the transition that ran
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Kind kind, String pluginId, String toolId, String qualifiedId) implements TemporaryDeformLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param kind the kind
         * @param pluginId the plugin ID
         * @param toolId the tool ID
         * @param qualifiedId the qualified ID
         */
        public On {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireText(pluginId, "pluginId");
            toolId = requireText(toolId, "toolId");
            qualifiedId = requireText(qualifiedId, "qualifiedId");
        }
    }

    /**
     * State published after the temporary-deform transition settled.
     *
     * @param kind the transition that ran
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     * @param succeeded whether the transition reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Kind kind, String pluginId, String toolId, String qualifiedId, boolean succeeded)
            implements TemporaryDeformLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param kind the kind
         * @param pluginId the plugin ID
         * @param toolId the tool ID
         * @param qualifiedId the qualified ID
         * @param succeeded the succeeded flag
         */
        public After {
            kind = Objects.requireNonNull(kind, "kind");
            pluginId = requireText(pluginId, "pluginId");
            toolId = requireText(toolId, "toolId");
            qualifiedId = requireText(qualifiedId, "qualifiedId");
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
