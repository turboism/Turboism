package dev.turboism.sdk.config;

import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one plugin configuration write.
 *
 * <p>{@link Before} runs synchronously on the writing thread inside a callback scope; a subscriber
 * that calls {@link CancellableEvent#cancel(String)} aborts the write before any byte reaches
 * storage. {@link On} and {@link After} are asynchronous observations delivered after the write
 * attempt resolved.</p>
 *
 * <p>Every state names the owning plugin, the document-relative path and the written key when the
 * write targets one key. Host paths never cross this contract.</p>
 */
public sealed interface PluginConfigChangedEvent extends TurboismEvent
        permits PluginConfigChangedEvent.Before, PluginConfigChangedEvent.On, PluginConfigChangedEvent.After {

    /**
     * Returns the plugin whose configuration this state describes.
     *
     * @return the plugin ID
     */
    String pluginId();

    /**
     * Synchronous pre-write state. A subscriber may veto the write through
     * {@link #cancel(String)}; the first supplied reason is retained.
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class Before implements PluginConfigChangedEvent, CancellableEvent {

        private final String pluginId;
        private final String documentPath;
        private final Optional<String> key;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * @param pluginId the plugin whose configuration is being written, never blank
         * @param documentPath the document-relative configuration path, never blank
         * @param key the written key, empty for a whole-document write
         */
        public Before(final String pluginId, final String documentPath, final Optional<String> key) {
            this(pluginId, documentPath, key, null);
        }

        private Before(
                final String pluginId,
                final String documentPath,
                final Optional<String> key,
                final CallbackScope callbackScope) {
            this.pluginId = ConfigContracts.requireText(pluginId, "pluginId");
            this.documentPath = ConfigContracts.requireText(documentPath, "documentPath");
            this.key = Objects.requireNonNull(key, "key");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous configuration veto.
         *
         * <p>Each subscriber receives a distinct event instance. {@link #cancel(String)} is valid
         * only on the opening thread and only until the returned scope is closed.</p>
         *
         * @param pluginId the plugin whose configuration is being written, never blank
         * @param documentPath the document-relative configuration path, never blank
         * @param key the written key, empty for a whole-document write
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final String pluginId, final String documentPath, final Optional<String> key) {
            return new Callback(pluginId, documentPath, key);
        }

        @Override
        public String pluginId() {
            return pluginId;
        }

        /** @return the document-relative configuration path of the pending write */
        public String documentPath() {
            return documentPath;
        }

        /** @return the written key, empty for a whole-document write */
        public Optional<String> key() {
            return key;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            cancellationReason = ConfigContracts.requireText(reason, "reason");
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
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final Before event;

            private Callback(final String pluginId, final String documentPath, final Optional<String> key) {
                event = new Before(pluginId, documentPath, key, scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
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
                            "Plugin config before-event cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when a configuration write committed.
     *
     * @param pluginId the plugin whose configuration was written, never blank
     * @param documentPath the document-relative configuration path, never blank
     * @param key the written key, empty for a whole-document write
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(String pluginId, String documentPath, Optional<String> key) implements PluginConfigChangedEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param pluginId the plugin ID
         * @param documentPath the document path
         * @param key the key
         */
        public On {
            pluginId = ConfigContracts.requireText(pluginId, "pluginId");
            documentPath = ConfigContracts.requireText(documentPath, "documentPath");
            key = Objects.requireNonNull(key, "key");
        }
    }

    /**
     * State published after a configuration write attempt settled.
     *
     * @param pluginId the plugin whose configuration was written, never blank
     * @param documentPath the document-relative configuration path, never blank
     * @param key the written key, empty for a whole-document write
     * @param succeeded whether the write committed
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(String pluginId, String documentPath, Optional<String> key, boolean succeeded)
            implements PluginConfigChangedEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param pluginId the plugin ID
         * @param documentPath the document path
         * @param key the key
         * @param succeeded the succeeded
         */
        public After {
            pluginId = ConfigContracts.requireText(pluginId, "pluginId");
            documentPath = ConfigContracts.requireText(documentPath, "documentPath");
            key = Objects.requireNonNull(key, "key");
        }
    }
}
