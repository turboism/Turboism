package dev.turboism.plugin.mcp.transport;

import dev.turboism.sdk.plugin.Registration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Best-effort cancellation registry for MCP requests that have not committed to the host. */
public final class McpRequestRegistry {

    private static final ThreadLocal<Token> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<String> FORWARDED_SESSION = new ThreadLocal<>();

    private final Map<Key, Token> active = new LinkedHashMap<>();

    /**
     * Handles enter.
     *
     * @param sessionId the session id
     * @param requestId the request id
     * @return the result
     */
    public synchronized Scope enter(final String sessionId, final Object requestId) {
        final Key key = new Key(sessionId, requestId);
        if (active.containsKey(key)) {
            throw new IllegalArgumentException("MCP request is already active: " + requestId);
        }
        final Token token = new Token(sessionId);
        active.put(key, token);
        CURRENT.set(token);
        return () -> {
            CURRENT.remove();
            synchronized (McpRequestRegistry.this) {
                active.remove(key, token);
            }
        };
    }

    /**
     * Handles cancel.
     *
     * @param sessionId the session id
     * @param requestId the request id
     * @return the result
     */
    public synchronized boolean cancel(final String sessionId, final Object requestId) {
        final Token token = active.get(new Key(sessionId, requestId));
        return token != null && token.cancel();
    }

    /**
     * Handles current cancellation.
     *
     * @return the result
     */
    public static Cancellation currentCancellation() {
        final Token token = CURRENT.get();
        return token == null ? () -> false : token::cancelled;
    }

    /**
     * Preserve session ownership across the UI queue without forwarding mid-write cancellation.
     *
     * @return the result
     */
    public static String currentSessionId() {
        final Token token = CURRENT.get();
        return token != null ? token.sessionId : Objects.requireNonNullElse(FORWARDED_SESSION.get(), "");
    }

    /**
     * Handles in session.
     *
     * @param <T> the result type
     * @param sessionId the session id
     * @param work the work
     * @return the result
     */
    public static <T> T inSession(final String sessionId, final java.util.function.Supplier<T> work) {
        final String previous = FORWARDED_SESSION.get();
        FORWARDED_SESSION.set(Objects.requireNonNull(sessionId, "sessionId"));
        try {
            return work.get();
        } finally {
            if (previous == null) FORWARDED_SESSION.remove();
            else FORWARDED_SESSION.set(previous);
        }
    }

    /**
     * Handles cancelled.
     *
     * @return the result
     */
    public static boolean cancelled() {
        return currentCancellation().cancelled();
    }

    /**
     * Registers a cancellation listener for the current MCP request.
     *
     * @param action the callback to run when the current request is cancelled
     * @return a registration handle to unregister the listener
     */
    public static Registration onCancellation(final Runnable action) {
        final Token token = CURRENT.get();
        if (token == null) return () -> {};
        return token.onCancellation(action);
    }

    /** Handles throw if cancelled. */
    public static void throwIfCancelled() {
        if (cancelled()) throw new CancellationException("MCP request was cancelled");
    }

    /** Cross-package type {@code Cancellation}. */
    @FunctionalInterface
    public interface Cancellation {
        /**
         * Handles cancelled.
         *
         * @return the result
         */
        public boolean cancelled();
    }

    /** Cross-package type {@code Scope}. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    private record Key(String sessionId, Object requestId) {
        private Key {
            sessionId = Objects.requireNonNull(sessionId, "sessionId");
            requestId = Objects.requireNonNull(requestId, "requestId");
        }
    }

    private static final class Token {
        private final String sessionId;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

        private Token(final String sessionId) {
            this.sessionId = sessionId;
        }

        private boolean cancel() {
            if (!cancelled.compareAndSet(false, true)) return false;
            for (Runnable listener : listeners) listener.run();
            listeners.clear();
            return true;
        }

        private Registration onCancellation(final Runnable action) {
            final Runnable checked = Objects.requireNonNull(action, "action");
            if (cancelled()) {
                checked.run();
                return () -> {};
            }
            listeners.add(checked);
            if (cancelled() && listeners.remove(checked)) checked.run();
            return () -> listeners.remove(checked);
        }

        private boolean cancelled() {
            return cancelled.get();
        }
    }
}
