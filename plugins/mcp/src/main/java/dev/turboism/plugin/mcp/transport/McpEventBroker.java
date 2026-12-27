package dev.turboism.plugin.mcp.transport;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpProtocolConstants;
import dev.turboism.sdk.json.Json;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded, strictly event-driven per-session MCP subscription and SSE event broker.
 *
 * <p>Maintains per-session subscribed resource URIs, a bounded monotonic event ring buffer with
 * floor-cursor {@code EVENT_GAP} detection, and bounded active SSE stream handles. All pushes run
 * directly from event callbacks without timers or polling loops.
 */
public final class McpEventBroker implements AutoCloseable {

    /** Cross-package constant or field for default max buffered events. */
    public static final int DEFAULT_MAX_BUFFERED_EVENTS = 128;

    static final int MAX_SUBSCRIPTIONS_PER_SESSION = 64;
    static final int MAX_STREAMS_PER_SESSION = 4;
    static final int MAX_TOTAL_STREAMS = 16;
    static final int STREAM_QUEUE_CAPACITY = 128;

    private final int maxBufferedEvents;
    private final Map<String, SessionState> sessions = new HashMap<>();
    private int activeStreamCount;
    private boolean closed;

    /** Creates a new {@code McpEventBroker} instance. */
    public McpEventBroker() {
        this(DEFAULT_MAX_BUFFERED_EVENTS);
    }

    /**
     * Creates a new {@code McpEventBroker} instance.
     *
     * @param maxBufferedEvents the max buffered events
     */
    public McpEventBroker(final int maxBufferedEvents) {
        if (maxBufferedEvents < 1) {
            throw new IllegalArgumentException("maxBufferedEvents must be positive");
        }
        this.maxBufferedEvents = maxBufferedEvents;
    }

    /**
     * Handles subscribe.
     *
     * @param sessionId the session id
     * @param uri the uri
     */
    public synchronized void subscribe(final String sessionId, final String uri) {
        if (closed) return;
        final SessionState state = sessionState(Objects.requireNonNull(sessionId, "sessionId"));
        final String checkedUri = Objects.requireNonNull(uri, "uri");
        if (!state.subscriptions.contains(checkedUri) && state.subscriptions.size() >= MAX_SUBSCRIPTIONS_PER_SESSION) {
            throw new IllegalArgumentException(
                    "Session subscription limit exceeded (" + MAX_SUBSCRIPTIONS_PER_SESSION + ")");
        }
        state.subscriptions.add(checkedUri);
    }

    synchronized void unsubscribe(final String sessionId, final String uri) {
        final SessionState state = sessions.get(Objects.requireNonNull(sessionId, "sessionId"));
        if (state == null) return;
        state.subscriptions.remove(Objects.requireNonNull(uri, "uri"));
    }

    /**
     * Handles subscriptions.
     *
     * @param sessionId the session id
     * @return the result
     */
    public synchronized Set<String> subscriptions(final String sessionId) {
        final SessionState state = sessions.get(sessionId);
        return state == null ? Set.of() : Set.copyOf(state.subscriptions);
    }

    /**
     * Publishes {@code notifications/resources/updated} to every session subscribed to a URI
     * matching any of {@code affectedBaseUris}.
     *
     * @param affectedBaseUris set of affected base resource URIs
     */
    public synchronized void publishResourceUpdated(final Set<String> affectedBaseUris) {
        if (closed || affectedBaseUris == null || affectedBaseUris.isEmpty()) return;
        for (SessionState state : sessions.values()) {
            if (state.subscriptions.isEmpty()) continue;
            for (String subscribedUri : state.subscriptions) {
                if (matchesAny(subscribedUri, affectedBaseUris)) {
                    final Map<String, Object> notification = linked(
                            entry("jsonrpc", "2.0"),
                            entry("method", "notifications/resources/updated"),
                            entry("params", linked(entry("uri", subscribedUri))));
                    appendAndFanOut(state, Json.stringify(notification));
                }
            }
        }
    }

    /** Publishes {@code notifications/resources/list_changed} to sessions with subscriptions or streams. */
    public synchronized void publishResourceListChanged() {
        if (closed) return;
        final String payload = Json.stringify(
                linked(entry("jsonrpc", "2.0"), entry("method", "notifications/resources/list_changed")));
        for (SessionState state : sessions.values()) {
            if (state.subscriptions.isEmpty() && state.streams.isEmpty()) continue;
            appendAndFanOut(state, payload);
        }
    }

    /**
     * Publishes {@code notifications/turboism/job_completed} to the owning session.
     *
     * @param event the event
     */
    public synchronized void publishJobCompleted(final McpJobEvent event) {
        if (closed || event == null || event.sessionId().isBlank()) return;
        final SessionState state = sessionState(event.sessionId());
        final Map<String, Object> notification = linked(
                entry("jsonrpc", "2.0"),
                entry("method", "notifications/turboism/job_completed"),
                entry(
                        "params",
                        linked(
                                entry("domain", event.domain()),
                                entry("operationId", event.operationId()),
                                entry("state", event.state()),
                                entry("code", event.code()),
                                entry("ok", event.ok()))));
        appendAndFanOut(state, Json.stringify(notification));
    }

    /**
     * Opens an SSE stream handle for {@code sessionId}, optionally replaying events after
     * {@code lastEventId}. Returns {@link OpenResult.Gap} when {@code lastEventId} fell behind the
     * bounded ring-buffer floor or exceeds the latest issued sequence ID.
     * @param sessionId the session id
     * @param lastEventId the last event id
     * @return the result
     */
    public synchronized OpenResult openStream(final String sessionId, final OptionalLong lastEventId) {
        if (closed) {
            return new OpenResult.CapacityExceeded("MCP server is closed");
        }
        final SessionState state = sessionState(Objects.requireNonNull(sessionId, "sessionId"));
        if (lastEventId.isPresent()) {
            final long requested = lastEventId.getAsLong();
            if (requested < state.evictedThroughId || requested > state.nextSequence - 1L) {
                final long earliest = state.buffer.isEmpty()
                        ? state.evictedThroughId + 1L
                        : state.buffer.peekFirst().id();
                return new OpenResult.Gap(requested, earliest, state.nextSequence - 1L);
            }
        }
        if (state.streams.size() >= MAX_STREAMS_PER_SESSION) {
            return new OpenResult.CapacityExceeded("Session SSE stream limit exceeded");
        }
        if (activeStreamCount >= MAX_TOTAL_STREAMS) {
            return new OpenResult.CapacityExceeded("Server SSE stream limit exceeded");
        }
        final List<SequencedEvent> replay = new ArrayList<>();
        if (lastEventId.isPresent()) {
            final long after = lastEventId.getAsLong();
            for (SequencedEvent event : state.buffer) {
                if (event.id() > after) {
                    replay.add(event);
                }
            }
        }
        final StreamHandle handle = new StreamHandle(this, sessionId, List.copyOf(replay));
        state.streams.add(handle);
        activeStreamCount++;
        return new OpenResult.Opened(handle);
    }

    synchronized void unregisterStream(final String sessionId, final StreamHandle handle) {
        final SessionState state = sessions.get(sessionId);
        if (state != null && state.streams.remove(handle)) {
            activeStreamCount = Math.max(0, activeStreamCount - 1);
        }
    }

    /**
     * Handles active stream count.
     *
     * @return the result
     */
    public synchronized int activeStreamCount() {
        return activeStreamCount;
    }

    synchronized int activeSessionStreamCount(final String sessionId) {
        final SessionState state = sessions.get(sessionId);
        return state == null ? 0 : state.streams.size();
    }

    /**
     * Handles drop session.
     *
     * @param sessionId the session id
     */
    public synchronized void dropSession(final String sessionId) {
        if (sessionId == null) return;
        final SessionState removed = sessions.remove(sessionId);
        if (removed == null) return;
        final List<StreamHandle> active = List.copyOf(removed.streams);
        removed.streams.clear();
        removed.subscriptions.clear();
        removed.buffer.clear();
        activeStreamCount = Math.max(0, activeStreamCount - active.size());
        for (StreamHandle handle : active) {
            handle.signalClose();
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        final List<StreamHandle> active = new ArrayList<>();
        for (SessionState state : sessions.values()) {
            active.addAll(state.streams);
            state.streams.clear();
            state.subscriptions.clear();
            state.buffer.clear();
        }
        sessions.clear();
        activeStreamCount = 0;
        for (StreamHandle handle : active) {
            handle.signalClose();
        }
    }

    private SessionState sessionState(final String sessionId) {
        return sessions.computeIfAbsent(sessionId, ignored -> new SessionState());
    }

    private void appendAndFanOut(final SessionState state, final String jsonPayload) {
        final long id = state.nextSequence++;
        final SequencedEvent event = new SequencedEvent(id, jsonPayload);
        if (state.buffer.size() >= maxBufferedEvents) {
            final SequencedEvent evicted = state.buffer.pollFirst();
            if (evicted != null) {
                state.evictedThroughId = evicted.id();
            }
        }
        state.buffer.addLast(event);
        final List<StreamHandle> overflowed = new ArrayList<>();
        for (StreamHandle stream : state.streams) {
            if (!stream.offerEvent(event)) {
                overflowed.add(stream);
            }
        }
        for (StreamHandle slow : overflowed) {
            if (state.streams.remove(slow)) {
                activeStreamCount = Math.max(0, activeStreamCount - 1);
            }
            slow.signalGapAndClose(id);
        }
    }

    static boolean matchesAny(final String subscribedUri, final Set<String> affectedBaseUris) {
        if (affectedBaseUris.contains(subscribedUri)) {
            return true;
        }
        final int queryIndex = subscribedUri.indexOf('?');
        final String base = queryIndex >= 0 ? subscribedUri.substring(0, queryIndex) : subscribedUri;
        if (affectedBaseUris.contains(base)) {
            return true;
        }
        if (affectedBaseUris.contains(McpProtocolConstants.PARAMETERS_URI)
                && base.startsWith(McpProtocolConstants.PARAMETERS_URI + "/")) {
            return true;
        }
        return false;
    }

    record SequencedEvent(long id, String data) {}

    /** Cross-package type {@code OpenResult}. */
    public sealed interface OpenResult permits OpenResult.Opened, OpenResult.Gap, OpenResult.CapacityExceeded {
        /** Cross-package type {@code Opened}. */
        record Opened(StreamHandle handle) implements OpenResult {}

        /** Cross-package type {@code Gap}. */
        record Gap(long requestedLastEventId, long earliestAvailableEventId, long latestEventId)
                implements OpenResult {}

        /** Cross-package type {@code CapacityExceeded}. */
        record CapacityExceeded(String reason) implements OpenResult {}
    }

    /** Cross-package type {@code StreamHandle}. */
    public static final class StreamHandle implements AutoCloseable {
        private static final StreamFrame CLOSE_SENTINEL = new StreamFrame(FrameKind.CLOSE, 0L, "");

        private final McpEventBroker broker;
        private final String sessionId;
        private final List<SequencedEvent> replay;
        private final BlockingQueue<StreamFrame> queue = new ArrayBlockingQueue<>(STREAM_QUEUE_CAPACITY);
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile Runnable onForceClose;

        private StreamHandle(final McpEventBroker broker, final String sessionId, final List<SequencedEvent> replay) {
            this.broker = broker;
            this.sessionId = sessionId;
            this.replay = replay;
        }

        List<SequencedEvent> replay() {
            return replay;
        }

        void setOnForceClose(final Runnable onForceClose) {
            this.onForceClose = onForceClose;
            if (closed.get() && onForceClose != null) {
                onForceClose.run();
            }
        }

        /**
         * Blocks without polling until the next event, gap frame, or close sentinel arrives.
         *
         * @return the result
         * @throws InterruptedException if interrupted while waiting for the next frame
         */
        public StreamFrame take() throws InterruptedException {
            return queue.take();
        }

        private boolean offerEvent(final SequencedEvent event) {
            if (closed.get()) return false;
            return queue.offer(new StreamFrame(FrameKind.EVENT, event.id(), event.data()));
        }

        private void signalGapAndClose(final long latestEventId) {
            if (!closed.compareAndSet(false, true)) return;
            queue.clear();
            final String gapPayload = Json.stringify(
                    linked(
                            entry("jsonrpc", "2.0"),
                            entry("method", "notifications/turboism/event_gap"),
                            entry(
                                    "params",
                                    linked(
                                            entry("code", "EVENT_GAP"),
                                            entry("latestEventId", latestEventId),
                                            entry(
                                                    "message",
                                                    "SSE consumer fell behind bounded stream buffer; refresh resource snapshots.")))));
            queue.offer(new StreamFrame(FrameKind.GAP, latestEventId, gapPayload));
            queue.offer(CLOSE_SENTINEL);
        }

        void signalClose() {
            if (!closed.compareAndSet(false, true)) return;
            queue.clear();
            queue.offer(CLOSE_SENTINEL);
            final Runnable closer = onForceClose;
            if (closer != null) {
                closer.run();
            }
        }

        @Override
        public void close() {
            closed.set(true);
            broker.unregisterStream(sessionId, this);
        }
    }

    /** Cross-package type {@code FrameKind}. */
    public enum FrameKind {
        /** Enum constant representing event. */
        EVENT,
        /** Enum constant representing gap. */
        GAP,
        /** Enum constant representing close. */
        CLOSE
    }

    /** Cross-package type {@code StreamFrame}. */
    public record StreamFrame(FrameKind kind, long id, String data) {}

    private static final class SessionState {
        public final Set<String> subscriptions = new LinkedHashSet<>();
        final Deque<SequencedEvent> buffer = new ArrayDeque<>();
        final List<StreamHandle> streams = new ArrayList<>();
        long nextSequence = 1L;
        long evictedThroughId = 0L;
    }
}
