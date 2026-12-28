package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.plugin.Registration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded in-memory ring buffer of recent WebDAV sync events (newest first).
 * Retains non-temporary {@link BackupArtifactHandle} references for failed
 * uploads so the user can retry them from the WebDAV Backup window; handles
 * are cleared on eviction or {@link #clearRetryHandles()}.
 */
public final class WebDavSyncHistory {

    /** Default capacity. */
    public static final int DEFAULT_CAPACITY = 50;

    private final int capacity;
    private final AtomicLong sequence = new AtomicLong();
    private final ArrayDeque<WebDavSyncEvent> events = new ArrayDeque<>();
    private final Map<Long, BackupArtifactHandle> retryHandles = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** Creates a new {@code WebDavSyncHistory} instance. */
    public WebDavSyncHistory() {
        this(DEFAULT_CAPACITY);
    }

    /**
     * Creates a new {@code WebDavSyncHistory} instance.
     *
     * @param capacity the capacity
     */
    public WebDavSyncHistory(final int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be >= 1");
        }
        this.capacity = capacity;
    }

    /**
     * Records a successful upload event.
     *
     * @param fileName the file name
     * @param sizeBytes the size bytes
     * @return the record success
     */
    public WebDavSyncEvent recordSuccess(final String fileName, final long sizeBytes) {
        return append(
                new WebDavSyncEvent(
                        sequence.incrementAndGet(),
                        Instant.now(),
                        fileName,
                        sizeBytes,
                        WebDavSyncEvent.Status.SUCCESS,
                        "",
                        false),
                null);
    }

    /**
     * Records a failed upload or save-backup event with an optional non-temporary retry handle.
     *
     * @param fileName the file name
     * @param sizeBytes the size bytes
     * @param sanitizedReason the sanitized reason
     * @param retryHandle the retry handle
     * @return the record failure
     */
    public WebDavSyncEvent recordFailure(
            final String fileName,
            final long sizeBytes,
            final String sanitizedReason,
            final BackupArtifactHandle retryHandle) {
        final BackupArtifactHandle retained = retryHandle != null && !retryHandle.temporary() ? retryHandle : null;
        return append(
                new WebDavSyncEvent(
                        sequence.incrementAndGet(),
                        Instant.now(),
                        fileName,
                        sizeBytes,
                        WebDavSyncEvent.Status.FAILED,
                        sanitizedReason,
                        true),
                retained);
    }

    private WebDavSyncEvent append(final WebDavSyncEvent event, final BackupArtifactHandle handle) {
        synchronized (this) {
            events.addFirst(event);
            if (handle != null) {
                retryHandles.put(event.id(), handle);
            }
            while (events.size() > capacity) {
                final WebDavSyncEvent evicted = events.removeLast();
                retryHandles.remove(evicted.id());
            }
        }
        notifyListeners();
        return event;
    }

    /**
     * Returns an immutable snapshot of recent events, newest first.
     *
     * @return the snapshot
     */
    public synchronized List<WebDavSyncEvent> snapshot() {
        return List.copyOf(events);
    }

    /**
     * Looks up a recorded event by id.
     *
     * @param eventId the event id
     * @return the event
     */
    public synchronized Optional<WebDavSyncEvent> findEvent(final long eventId) {
        for (WebDavSyncEvent event : events) {
            if (event.id() == eventId) {
                return Optional.of(event);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the retained non-temporary artifact handle for a failed event, if present.
     *
     * @param eventId the event id
     * @return the retry handle
     */
    public synchronized Optional<BackupArtifactHandle> retryHandle(final long eventId) {
        return Optional.ofNullable(retryHandles.get(eventId));
    }

    /**
     * Returns all currently retained failed events (newest first).
     *
     * @return the failed events
     */
    public synchronized List<WebDavSyncEvent> failedEvents() {
        final List<WebDavSyncEvent> failed = new ArrayList<>();
        for (WebDavSyncEvent event : events) {
            if (event.status() == WebDavSyncEvent.Status.FAILED && event.retryable()) {
                failed.add(event);
            }
        }
        return List.copyOf(failed);
    }

    /** Releases all retained artifact handles (called on plugin disable/unload). */
    public synchronized void clearRetryHandles() {
        retryHandles.clear();
    }

    /**
     * Registers a listener notified whenever a new sync event is appended.
     *
     * @param listener the listener
     * @return the add listener
     */
    public Registration addListener(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (RuntimeException | Error ignored) {
                // Listener failures must never break sync recording.
            }
        }
    }
}
