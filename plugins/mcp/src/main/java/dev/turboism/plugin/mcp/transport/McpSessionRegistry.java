package dev.turboism.plugin.mcp.transport;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** In-memory Streamable HTTP session lifecycle for the loopback server. */
public final class McpSessionRegistry {

    private static final Duration DEFAULT_IDLE_TIMEOUT = Duration.ofMinutes(30);

    private final SecureRandom random = new SecureRandom();
    private final Map<String, StoredSession> sessions = new LinkedHashMap<>();
    private Duration idleTimeout;
    private final Clock clock;
    private final java.util.function.Consumer<String> onExpired;

    /** Creates a new {@code McpSessionRegistry} instance. */
    public McpSessionRegistry() {
        this(DEFAULT_IDLE_TIMEOUT, Clock.systemUTC(), ignored -> {});
    }

    /**
     * Creates a new {@code McpSessionRegistry} instance.
     *
     * @param idleTimeout the idle timeout
     * @param clock the clock
     */
    public McpSessionRegistry(final Duration idleTimeout, final Clock clock) {
        this(idleTimeout, clock, ignored -> {});
    }

    /**
     * Creates a new {@code McpSessionRegistry} instance.
     *
     * @param idleTimeout the idle timeout
     * @param clock the clock
     * @param onExpired the on expired
     */
    public McpSessionRegistry(
            final Duration idleTimeout, final Clock clock, final java.util.function.Consumer<String> onExpired) {
        this.idleTimeout = java.util.Objects.requireNonNull(idleTimeout, "idleTimeout");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.onExpired = java.util.Objects.requireNonNull(onExpired, "onExpired");
        if (idleTimeout.isNegative() || idleTimeout.isZero()) {
            throw new IllegalArgumentException("idleTimeout must be positive");
        }
    }

    /**
     * Handles create.
     *
     * @param protocolVersion the protocol version
     * @return the result
     */
    public synchronized Session create(final String protocolVersion) {
        return create(protocolVersion, McpSessionToolPolicy.DEFAULT);
    }

    /**
     * Creates a new session bound to {@code protocolVersion} and {@code toolPolicy}.
     *
     * @param protocolVersion the negotiated MCP protocol version
     * @param toolPolicy the session-level tool shape, scope, and strictness policy
     * @return the newly created session
     */
    public synchronized Session create(final String protocolVersion, final McpSessionToolPolicy toolPolicy) {
        pruneExpired();
        final McpSessionToolPolicy checkedPolicy = java.util.Objects.requireNonNull(toolPolicy, "toolPolicy");
        final byte[] bytes = new byte[24];
        String id;
        do {
            random.nextBytes(bytes);
            id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } while (sessions.containsKey(id));
        final Session session = new Session(id, protocolVersion, false, checkedPolicy);
        sessions.put(id, new StoredSession(session, clock.instant()));
        return session;
    }

    /**
     * Handles find.
     *
     * @param id the id
     * @return the result
     */
    public synchronized Optional<Session> find(final String id) {
        pruneExpired();
        final StoredSession current = sessions.get(id);
        if (current == null) return Optional.empty();
        sessions.put(id, new StoredSession(current.session(), clock.instant()));
        return Optional.of(current.session());
    }

    synchronized boolean initialize(final String id) {
        pruneExpired();
        final StoredSession current = sessions.get(id);
        if (current == null) return false;
        final Session existing = current.session();
        sessions.put(
                id,
                new StoredSession(
                        new Session(id, existing.protocolVersion(), true, existing.toolPolicy()), clock.instant()));
        return true;
    }

    synchronized boolean remove(final String id) {
        pruneExpired();
        return sessions.remove(id) != null;
    }

    /** Updates the idle expiration threshold and immediately prunes sessions past the new cutoff. */
    synchronized void setIdleTimeout(final Duration idleTimeout) {
        final Duration checked = java.util.Objects.requireNonNull(idleTimeout, "idleTimeout");
        if (checked.isNegative() || checked.isZero()) {
            throw new IllegalArgumentException("idleTimeout must be positive");
        }
        this.idleTimeout = checked;
        pruneExpired();
    }

    synchronized Duration idleTimeout() {
        return idleTimeout;
    }

    private void pruneExpired() {
        final Instant cutoff = clock.instant().minus(idleTimeout);
        final java.util.ArrayList<String> expired = new java.util.ArrayList<>();
        sessions.entrySet().removeIf(entry -> {
            final boolean remove = entry.getValue().lastAccess().isBefore(cutoff);
            if (remove) expired.add(entry.getKey());
            return remove;
        });
        expired.forEach(onExpired);
    }

    /**
     * Cross-package type {@code Session}.
     *
     * @param id the session identifier
     * @param protocolVersion the negotiated protocol version
     * @param initialized whether the client has sent {@code notifications/initialized}
     * @param toolPolicy the session-level tool exposure and scope policy
     */
    public record Session(String id, String protocolVersion, boolean initialized, McpSessionToolPolicy toolPolicy) {
        /**
         * Normalizes a null {@code toolPolicy} to {@link McpSessionToolPolicy#DEFAULT}.
         *
         * @param id the session identifier
         * @param protocolVersion the negotiated protocol version
         * @param initialized whether the session is initialized
         * @param toolPolicy the session tool policy
         */
        public Session {
            toolPolicy = toolPolicy == null ? McpSessionToolPolicy.DEFAULT : toolPolicy;
        }

        /**
         * Creates a session with {@link McpSessionToolPolicy#DEFAULT}.
         *
         * @param id the session identifier
         * @param protocolVersion the negotiated protocol version
         * @param initialized whether the session is initialized
         */
        public Session(final String id, final String protocolVersion, final boolean initialized) {
            this(id, protocolVersion, initialized, McpSessionToolPolicy.DEFAULT);
        }
    }

    private record StoredSession(Session session, Instant lastAccess) {}
}
