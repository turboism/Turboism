package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Best-effort cancellation and bounded session-scoped write idempotency registry for MCP requests.
 *
 * <p>All expiration and eviction are strictly event-driven (triggered lazily on request entry,
 * lookup, completion, or session release) with no background timers or polling loops.</p>
 */
public final class McpRequestRegistry {

    static final int DEFAULT_MAX_ENTRIES_PER_SESSION = 64;
    static final int DEFAULT_MAX_RESPONSE_BYTES = 256 * 1024;
    static final int DEFAULT_MAX_SESSION_BYTES = 2 * 1024 * 1024;
    static final Duration DEFAULT_TTL = Duration.ofMinutes(30);
    static final Duration DEFAULT_IN_FLIGHT_WAIT_TIMEOUT = Duration.ofSeconds(5);

    private static final ThreadLocal<Token> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<String> FORWARDED_SESSION = new ThreadLocal<>();
    private static final ThreadLocal<ToolPolicyGuard> FORWARDED_POLICY = new ThreadLocal<>();

    private final Clock clock;
    private final int maxEntriesPerSession;
    private final int maxResponseBytes;
    private final int maxSessionBytes;
    private final Duration ttl;
    private final Duration inFlightWaitTimeout;

    private final Map<Key, Token> active = new LinkedHashMap<>();
    private final Map<Key, InFlightEntry> inFlight = new LinkedHashMap<>();
    private final Map<String, SessionCache> completed = new LinkedHashMap<>();

    /** Creates a request registry with default bounded idempotency limits and system UTC clock. */
    public McpRequestRegistry() {
        this(
                Clock.systemUTC(),
                DEFAULT_MAX_ENTRIES_PER_SESSION,
                DEFAULT_MAX_RESPONSE_BYTES,
                DEFAULT_MAX_SESSION_BYTES,
                DEFAULT_TTL);
    }

    McpRequestRegistry(final Clock clock) {
        this(
                clock,
                DEFAULT_MAX_ENTRIES_PER_SESSION,
                DEFAULT_MAX_RESPONSE_BYTES,
                DEFAULT_MAX_SESSION_BYTES,
                DEFAULT_TTL);
    }

    McpRequestRegistry(
            final Clock clock,
            final int maxEntriesPerSession,
            final int maxResponseBytes,
            final int maxSessionBytes,
            final Duration ttl) {
        this(clock, maxEntriesPerSession, maxResponseBytes, maxSessionBytes, ttl, DEFAULT_IN_FLIGHT_WAIT_TIMEOUT);
    }

    McpRequestRegistry(
            final Clock clock,
            final int maxEntriesPerSession,
            final int maxResponseBytes,
            final int maxSessionBytes,
            final Duration ttl,
            final Duration inFlightWaitTimeout) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxEntriesPerSession <= 0) {
            throw new IllegalArgumentException("maxEntriesPerSession must be positive");
        }
        if (maxResponseBytes <= 0) {
            throw new IllegalArgumentException("maxResponseBytes must be positive");
        }
        if (maxSessionBytes <= 0) {
            throw new IllegalArgumentException("maxSessionBytes must be positive");
        }
        this.ttl = Objects.requireNonNull(ttl, "ttl");
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        this.inFlightWaitTimeout = Objects.requireNonNull(inFlightWaitTimeout, "inFlightWaitTimeout");
        if (inFlightWaitTimeout.isNegative() || inFlightWaitTimeout.isZero()) {
            throw new IllegalArgumentException("inFlightWaitTimeout must be positive");
        }
        this.maxEntriesPerSession = maxEntriesPerSession;
        this.maxResponseBytes = maxResponseBytes;
        this.maxSessionBytes = maxSessionBytes;
    }

    Duration inFlightWaitTimeout() {
        return inFlightWaitTimeout;
    }

    synchronized boolean isInFlight(final String sessionId, final Object requestId) {
        if (sessionId == null || requestId == null) return false;
        return inFlight.containsKey(new Key(sessionId, requestId));
    }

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
     * Enters an idempotent non-read {@code tools/call} scope keyed by {@code (sessionId, requestId)}.
     *
     * <p>Returns one of four states:
     * <ul>
     *   <li>{@link IdempotentEntry.Execute} when the caller owns execution;</li>
     *   <li>{@link IdempotentEntry.Replay} when a non-expired completed response with matching digest exists;</li>
     *   <li>{@link IdempotentEntry.InFlight} when an identical request is currently executing;</li>
     *   <li>{@link IdempotentEntry.Conflict} when the same request ID is associated with a different digest.</li>
     * </ul>
     */
    synchronized IdempotentEntry enterIdempotent(
            final String sessionId, final Object requestId, final String requestDigest) {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(requestDigest, "requestDigest");
        final Key key = new Key(sessionId, requestId);
        final Instant now = clock.instant();
        pruneExpiredLocked(sessionId, now);

        final InFlightEntry running = inFlight.get(key);
        if (running != null) {
            if (!running.requestDigest.equals(requestDigest)) {
                return new IdempotentEntry.Conflict(
                        "Request id " + requestId + " is already in flight with a different payload");
            }
            return new IdempotentEntry.InFlight(running.future);
        }

        final SessionCache cache = completed.get(sessionId);
        if (cache != null) {
            final CompletedEntry existing = cache.entries.get(key.requestId());
            if (existing != null) {
                if (!existing.requestDigest.equals(requestDigest)) {
                    return new IdempotentEntry.Conflict(
                            "Request id " + requestId + " was already used with a different payload");
                }
                return new IdempotentEntry.Replay(existing.outcome);
            }
        }

        if (active.containsKey(key)) {
            return new IdempotentEntry.Conflict(
                    "Request id " + requestId + " is already active for a different request");
        }

        final Token token = new Token(sessionId);
        final InFlightEntry entry = new InFlightEntry(requestDigest, new CompletableFuture<>());
        active.put(key, token);
        inFlight.put(key, entry);
        CURRENT.set(token);
        return new IdempotentEntry.Execute(new IdempotentScopeImpl(key, requestId, token, entry));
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
     * Immediately clears all cached idempotency state, active tokens, and pending waiters for a
     * closed or expired session.
     *
     * @param sessionId session identifier
     */
    public void dropSession(final String sessionId) {
        if (sessionId == null) return;
        final List<Token> tokensToCancel = new ArrayList<>();
        final List<CompletableFuture<McpProtocol.Outcome>> futuresToFail = new ArrayList<>();
        synchronized (this) {
            completed.remove(sessionId);
            final Iterator<Map.Entry<Key, Token>> activeIt = active.entrySet().iterator();
            while (activeIt.hasNext()) {
                final Map.Entry<Key, Token> item = activeIt.next();
                if (sessionId.equals(item.getKey().sessionId())) {
                    tokensToCancel.add(item.getValue());
                    activeIt.remove();
                }
            }
            final Iterator<Map.Entry<Key, InFlightEntry>> inFlightIt =
                    inFlight.entrySet().iterator();
            while (inFlightIt.hasNext()) {
                final Map.Entry<Key, InFlightEntry> item = inFlightIt.next();
                if (sessionId.equals(item.getKey().sessionId())) {
                    futuresToFail.add(item.getValue().future);
                    inFlightIt.remove();
                }
            }
        }
        for (Token token : tokensToCancel) {
            token.cancel();
        }
        final SessionDroppedException dropped = new SessionDroppedException(sessionId);
        for (CompletableFuture<McpProtocol.Outcome> future : futuresToFail) {
            future.completeExceptionally(dropped);
        }
    }

    /** @return number of active request tokens for {@code sessionId}; test support only */
    synchronized int activeCount(final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        int count = 0;
        for (Key key : active.keySet()) {
            if (sessionId.equals(key.sessionId())) count++;
        }
        return count;
    }

    /** @return number of in-flight idempotent writes for {@code sessionId}; test support only */
    synchronized int inFlightCount(final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        int count = 0;
        for (Key key : inFlight.keySet()) {
            if (sessionId.equals(key.sessionId())) count++;
        }
        return count;
    }

    /** @return number of non-expired completed write outcomes cached for {@code sessionId}; test support only */
    synchronized int completedCount(final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        pruneExpiredLocked(sessionId, clock.instant());
        final SessionCache cache = completed.get(sessionId);
        return cache == null ? 0 : cache.entries.size();
    }

    /** @return total cached bytes for {@code sessionId}; test support only */
    synchronized int completedBytes(final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId");
        pruneExpiredLocked(sessionId, clock.instant());
        final SessionCache cache = completed.get(sessionId);
        return cache == null ? 0 : cache.totalBytes;
    }

    private void pruneExpiredLocked(final String sessionId, final Instant now) {
        final SessionCache cache = completed.get(sessionId);
        if (cache == null) return;
        final Instant cutoff = now.minus(ttl);
        final Iterator<Map.Entry<Object, CompletedEntry>> iterator =
                cache.entries.entrySet().iterator();
        while (iterator.hasNext()) {
            final Map.Entry<Object, CompletedEntry> item = iterator.next();
            if (item.getValue().completedAt.isBefore(cutoff)) {
                cache.totalBytes -= item.getValue().byteSize;
                iterator.remove();
            }
        }
        if (cache.entries.isEmpty()) {
            completed.remove(sessionId);
        }
    }

    private void storeCompletedLocked(
            final Key key,
            final Object originalRequestId,
            final String requestDigest,
            final McpProtocol.Outcome outcome) {
        final Instant now = clock.instant();
        pruneExpiredLocked(key.sessionId(), now);

        final int originalBytes = serializedByteLength(outcome);
        final McpProtocol.Outcome toStore;
        final int storedBytes;
        if (originalBytes <= maxResponseBytes) {
            toStore = outcome;
            storedBytes = originalBytes;
        } else {
            toStore = degradedOversizedOutcome(originalRequestId, outcome, originalBytes, maxResponseBytes);
            storedBytes = serializedByteLength(toStore);
        }

        final SessionCache cache = completed.computeIfAbsent(key.sessionId(), ignored -> new SessionCache());
        final CompletedEntry previous =
                cache.entries.put(key.requestId(), new CompletedEntry(requestDigest, toStore, storedBytes, now));
        if (previous != null) {
            cache.totalBytes -= previous.byteSize;
        }
        cache.totalBytes += storedBytes;

        final Iterator<Map.Entry<Object, CompletedEntry>> iterator =
                cache.entries.entrySet().iterator();
        while (iterator.hasNext()
                && (cache.entries.size() > maxEntriesPerSession
                        || (cache.totalBytes > maxSessionBytes && cache.entries.size() > 1))) {
            final Map.Entry<Object, CompletedEntry> eldest = iterator.next();
            cache.totalBytes -= eldest.getValue().byteSize;
            iterator.remove();
        }
        if (cache.entries.isEmpty()) {
            completed.remove(key.sessionId());
        }
    }

    private static int serializedByteLength(final McpProtocol.Outcome outcome) {
        if (outcome == null || outcome.body() == null) return 0;
        return Json.bytes(outcome.body()).length;
    }

    private static McpProtocol.Outcome degradedOversizedOutcome(
            final Object requestId, final McpProtocol.Outcome original, final int originalBytes, final int maxBytes) {
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", false),
                entry("replayed", true),
                entry("replayable", false),
                entry("originalResponseBytes", originalBytes),
                entry("maxReplayBytes", maxBytes));
        final Boolean originalOk = extractStructuredOk(original);
        if (originalOk != null) {
            output.put("originalOk", originalOk);
        }
        output.put(
                "error",
                linked(
                        entry("code", "REPLAY_PAYLOAD_TOO_LARGE"),
                        entry(
                                "message",
                                "The original write request already completed, but its response exceeded "
                                        + "the session replay size limit and was not cached verbatim. "
                                        + "Do not retry with a new id; inspect current document state instead.")));
        final Map<String, Object> toolEnvelope = linked(
                entry("content", List.of(linked(entry("type", "text"), entry("text", Json.stringify(output))))),
                entry("structuredContent", output),
                entry("isError", true));
        return McpProtocol.Outcome.response(
                200,
                linked(
                        entry("jsonrpc", "2.0"),
                        entry("id", normalizeResponseId(requestId)),
                        entry("result", toolEnvelope)));
    }

    private static Boolean extractStructuredOk(final McpProtocol.Outcome outcome) {
        if (outcome == null || outcome.body() == null) return null;
        if (!(outcome.body().get("result") instanceof Map<?, ?> result)) return null;
        if (!(result.get("structuredContent") instanceof Map<?, ?> structured)) return null;
        return structured.get("ok") instanceof Boolean ok ? ok : null;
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

    /** Returns a callback that marks the current request as submitted to the host UI boundary. */
    static Runnable currentHostSubmissionMarker() {
        final Token token = CURRENT.get();
        return token == null ? () -> {} : token::markHostSubmitted;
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
     * Returns the effective session tool policy and read-only guard active for the current thread.
     *
     * @return the active {@link ToolPolicyGuard}, or {@link ToolPolicyGuard#DEFAULT} when none is bound
     */
    public static ToolPolicyGuard currentToolPolicyGuard() {
        return Objects.requireNonNullElse(FORWARDED_POLICY.get(), ToolPolicyGuard.DEFAULT);
    }

    /**
     * Executes {@code work} with the supplied session tool policy and read-only guard bound to the
     * current thread, restoring the previous guard on exit.
     *
     * @param <T> the result type
     * @param policy the session tool policy
     * @param readOnly whether read-only enforcement is active
     * @param work the work to execute
     * @return the result of {@code work}
     */
    public static <T> T withToolPolicy(
            final McpSessionToolPolicy policy, final boolean readOnly, final java.util.function.Supplier<T> work) {
        final ToolPolicyGuard previous = FORWARDED_POLICY.get();
        FORWARDED_POLICY.set(new ToolPolicyGuard(policy == null ? McpSessionToolPolicy.DEFAULT : policy, readOnly));
        try {
            return Objects.requireNonNull(work, "work").get();
        } finally {
            if (previous == null) FORWARDED_POLICY.remove();
            else FORWARDED_POLICY.set(previous);
        }
    }

    /**
     * Effective session tool policy and read-only guard bound during MCP tool execution so nested
     * dispatchers ({@code turboism.transaction.execute}, {@code turboism.draft.*}, and
     * {@code McpToolCatalog.callRaw}) enforce the exact same boundary as {@link McpProtocol}.
     *
     * @param policy the session tool policy
     * @param readOnly whether read-only execution mode is active
     */
    public record ToolPolicyGuard(McpSessionToolPolicy policy, boolean readOnly) {
        /** Default permissive guard: full catalog, all capabilities, non-strict, writable. */
        public static final ToolPolicyGuard DEFAULT = new ToolPolicyGuard(McpSessionToolPolicy.DEFAULT, false);

        /**
         * Validates non-null policy.
         *
         * @param policy the session tool policy
         * @param readOnly whether read-only execution mode is active
         */
        public ToolPolicyGuard {
            Objects.requireNonNull(policy, "policy");
        }

        /**
         * Reports whether read-only execution enforcement is active.
         *
         * @return {@code true} when either {@code readOnly} or {@link McpCapabilityScope#READ_ONLY} is active
         */
        public boolean effectiveReadOnly() {
            return readOnly || policy.scope() == McpCapabilityScope.READ_ONLY;
        }

        /**
         * Reports whether a tool with the given {@code domain} and {@code effect} may execute under this guard.
         *
         * @param domain normalized tool domain prefix
         * @param effect tool operation side-effect class
         * @return {@code true} if the tool is permitted to execute
         */
        public boolean permits(final String domain, final McpOperationEffect effect) {
            Objects.requireNonNull(domain, "domain");
            Objects.requireNonNull(effect, "effect");
            if (effectiveReadOnly() && effect != McpOperationEffect.READ) {
                return false;
            }
            return !policy.strictScope() || policy.scope().matches(domain, effect);
        }

        /**
         * Reports whether the supplied registered tool may execute under this guard.
         *
         * @param tool the registered tool
         * @return {@code true} if the tool is permitted to execute
         */
        public boolean permits(final McpRegisteredTool tool) {
            Objects.requireNonNull(tool, "tool");
            return permits(tool.domain(), tool.effect());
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

    /** Scope for an active idempotent write execution. */
    interface IdempotentScope extends Scope {
        /** Marks the write as completed, caches its outcome (bounded), and notifies waiters. */
        void complete(McpProtocol.Outcome outcome);

        /** Marks the attempt as non-cacheable (e.g. validation error or pre-commit cancellation) and notifies waiters. */
        void fail(McpProtocol.Outcome outcome);

        /** Reports whether this request has already crossed the host UI submission boundary. */
        boolean isHostSubmitted();

        /** Reports whether cancellation was signaled on this request's active token. */
        boolean isCancelled();
    }

    static final class SessionDroppedException extends RuntimeException {
        SessionDroppedException(final String sessionId) {
            super("MCP session was closed while request was in flight: " + sessionId);
        }
    }

    /** Result of entering the idempotency gate for a non-read {@code tools/call} request. */
    sealed interface IdempotentEntry {
        record Execute(IdempotentScope scope) implements IdempotentEntry {}

        record Replay(McpProtocol.Outcome outcome) implements IdempotentEntry {}

        record InFlight(CompletableFuture<McpProtocol.Outcome> future) implements IdempotentEntry {}

        record Conflict(String message) implements IdempotentEntry {}
    }

    private final class IdempotentScopeImpl implements IdempotentScope {
        private final Key key;
        private final Object originalRequestId;
        private final Token token;
        private final InFlightEntry entry;
        private final AtomicBoolean closed = new AtomicBoolean();

        private IdempotentScopeImpl(
                final Key key, final Object originalRequestId, final Token token, final InFlightEntry entry) {
            this.key = key;
            this.originalRequestId = originalRequestId;
            this.token = token;
            this.entry = entry;
        }

        @Override
        public void complete(final McpProtocol.Outcome outcome) {
            Objects.requireNonNull(outcome, "outcome");
            if (!closed.compareAndSet(false, true)) return;
            CURRENT.remove();
            synchronized (McpRequestRegistry.this) {
                active.remove(key, token);
                // Only cache if the session was not dropped while this write was in flight.
                if (inFlight.remove(key, entry)) {
                    storeCompletedLocked(key, originalRequestId, entry.requestDigest, outcome);
                }
            }
            entry.future.complete(outcome);
        }

        @Override
        public void fail(final McpProtocol.Outcome outcome) {
            Objects.requireNonNull(outcome, "outcome");
            if (!closed.compareAndSet(false, true)) return;
            CURRENT.remove();
            synchronized (McpRequestRegistry.this) {
                active.remove(key, token);
                inFlight.remove(key, entry);
            }
            entry.future.complete(outcome);
        }

        @Override
        public boolean isHostSubmitted() {
            return token.hostSubmitted();
        }

        @Override
        public boolean isCancelled() {
            return token.cancelled();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            CURRENT.remove();
            synchronized (McpRequestRegistry.this) {
                active.remove(key, token);
                inFlight.remove(key, entry);
            }
            entry.future.completeExceptionally(new IllegalStateException("MCP request exited without outcome"));
        }
    }

    /**
     * Normalizes integral JSON-RPC numeric request IDs for JSON wire responses so equivalent
     * representations ({@code 42}, {@code 42L}, {@code 42.0}) emit a canonical integer value
     * accepted by {@link Json#stringify}.
     */
    static Object normalizeResponseId(final Object requestId) {
        if (requestId instanceof Number number) {
            try {
                final BigDecimal decimal = new BigDecimal(number.toString()).stripTrailingZeros();
                if (decimal.compareTo(BigDecimal.ZERO) == 0) {
                    return 0L;
                }
                if (decimal.scale() <= 0) {
                    try {
                        return decimal.longValueExact();
                    } catch (ArithmeticException ignored) {
                        return decimal.setScale(0);
                    }
                }
            } catch (NumberFormatException ignored) {
                // Fall through to raw value.
            }
        }
        return requestId;
    }

    private static Object normalizeRequestId(final Object requestId) {
        Objects.requireNonNull(requestId, "requestId");
        if (requestId instanceof Number number) {
            try {
                final BigDecimal decimal = new BigDecimal(number.toString()).stripTrailingZeros();
                if (decimal.scale() <= 0) {
                    return decimal.toBigIntegerExact();
                }
            } catch (NumberFormatException | ArithmeticException ignored) {
                // Fall through to raw value.
            }
        }
        return requestId;
    }

    private record Key(String sessionId, Object requestId) {
        private Key {
            sessionId = Objects.requireNonNull(sessionId, "sessionId");
            requestId = normalizeRequestId(requestId);
        }
    }

    private static final class InFlightEntry {
        private final String requestDigest;
        private final CompletableFuture<McpProtocol.Outcome> future;

        private InFlightEntry(final String requestDigest, final CompletableFuture<McpProtocol.Outcome> future) {
            this.requestDigest = requestDigest;
            this.future = future;
        }
    }

    private static final class CompletedEntry {
        private final String requestDigest;
        private final McpProtocol.Outcome outcome;
        private final int byteSize;
        private final Instant completedAt;

        private CompletedEntry(
                final String requestDigest,
                final McpProtocol.Outcome outcome,
                final int byteSize,
                final Instant completedAt) {
            this.requestDigest = requestDigest;
            this.outcome = outcome;
            this.byteSize = byteSize;
            this.completedAt = completedAt;
        }
    }

    private static final class SessionCache {
        private final LinkedHashMap<Object, CompletedEntry> entries = new LinkedHashMap<>(16, 0.75f, true);
        private int totalBytes;
    }

    private static final class Token {
        private static final System.Logger LOG = System.getLogger(Token.class.getName());

        private final String sessionId;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean hostSubmitted = new AtomicBoolean();
        private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();

        private Token(final String sessionId) {
            this.sessionId = sessionId;
        }

        private void markHostSubmitted() {
            hostSubmitted.set(true);
        }

        private boolean hostSubmitted() {
            return hostSubmitted.get();
        }

        private boolean cancel() {
            if (!cancelled.compareAndSet(false, true)) return false;
            final List<Runnable> snapshot = List.copyOf(listeners);
            listeners.clear();
            for (Runnable listener : snapshot) runListenerSafely(listener);
            return true;
        }

        private Registration onCancellation(final Runnable action) {
            final Runnable checked = Objects.requireNonNull(action, "action");
            if (cancelled()) {
                runListenerSafely(checked);
                return () -> {};
            }
            listeners.add(checked);
            if (cancelled() && listeners.remove(checked)) runListenerSafely(checked);
            return () -> listeners.remove(checked);
        }

        private boolean cancelled() {
            return cancelled.get();
        }

        private static void runListenerSafely(final Runnable listener) {
            try {
                listener.run();
            } catch (final ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (final Throwable failure) {
                if (failure instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                LOG.log(System.Logger.Level.WARNING, "MCP request cancellation listener failed", failure);
            }
        }
    }
}
