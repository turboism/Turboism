package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Thread-safe manager for the active headless {@link ShapeCopySnapshot} session.
 *
 * <p>Guarantees that {@link ShapeCopyPasteService#releaseSession(String)} is invoked on recapture,
 * explicit clear, model document switch/close, and plugin disable/shutdown so the workbench never
 * leaks entries against the 64-session LRU cap.</p>
 */
public final class ShapePasteSessionManager {

    private final Object lock = new Object();
    private ActiveSession activeSession;

    /** Creates an empty session manager. */
    public ShapePasteSessionManager() {}

    /**
     * Immutable view of the currently captured shape copy session.
     *
     * @param snapshot underlying SDK copy snapshot
     * @param modelId owning model ID at capture time (may be empty)
     * @param stale whether model mutations occurred after capture
     */
    public record ActiveSession(ShapeCopySnapshot snapshot, String modelId, boolean stale) {
        /**
         * Creates a validated active session record.
         *
         * @param snapshot underlying SDK copy snapshot
         * @param modelId active model ID at capture time
         * @param stale whether an external model or history edit invalidated the session
         */
        public ActiveSession {
            Objects.requireNonNull(snapshot, "snapshot");
            modelId = modelId == null ? "" : modelId.trim();
        }

        /**
         * Returns the SDK session identifier.
         *
         * @return session ID
         */
        public String sessionId() {
            return snapshot.sessionId();
        }

        /**
         * Returns a copy marked stale.
         *
         * @return stale session copy
         */
        public ActiveSession markStale() {
            return stale ? this : new ActiveSession(snapshot, modelId, true);
        }
    }

    /**
     * Captures a fresh copy snapshot via {@link ShapeCopyPasteService#copyShapes(List)} and
     * releases any previously held session handle outside the internal lock.
     *
     * @param service active shape copy/paste service
     * @param objectIds ordered non-empty list of source model object IDs
     * @param modelId active model ID at capture time
     * @return newly captured active session
     */
    public ActiveSession capture(
            final ShapeCopyPasteService service, final List<String> objectIds, final String modelId) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(objectIds, "objectIds");
        final ShapeCopySnapshot nextSnapshot = service.copyShapes(objectIds);
        final ActiveSession next = new ActiveSession(nextSnapshot, modelId, false);
        final String previousSessionId;
        synchronized (lock) {
            previousSessionId = activeSession != null ? activeSession.sessionId() : null;
            activeSession = next;
        }
        if (previousSessionId != null && !previousSessionId.equals(next.sessionId())) {
            releaseQuietly(service, previousSessionId);
        }
        return next;
    }

    /**
     * Returns the currently active session, if any.
     *
     * @return optional active session
     */
    public Optional<ActiveSession> activeSession() {
        synchronized (lock) {
            return Optional.ofNullable(activeSession);
        }
    }

    /**
     * Marks the active session stale (for example after external history or model-object edits)
     * without releasing it so the user may still inspect or intentionally re-apply it.
     */
    public void markStale() {
        synchronized (lock) {
            if (activeSession != null && !activeSession.stale()) {
                activeSession = activeSession.markStale();
            }
        }
    }

    /**
     * Detaches and releases the active session via {@link ShapeCopyPasteService#releaseSession(String)}.
     *
     * @param service optional shape copy/paste service (may be null)
     * @return {@code true} if an active session was detached
     */
    public boolean releaseActiveSession(final ShapeCopyPasteService service) {
        final String sessionIdToRelease;
        synchronized (lock) {
            if (activeSession == null) {
                return false;
            }
            sessionIdToRelease = activeSession.sessionId();
            activeSession = null;
        }
        releaseQuietly(service, sessionIdToRelease);
        return true;
    }

    private static void releaseQuietly(final ShapeCopyPasteService service, final String sessionId) {
        if (service == null || sessionId == null || sessionId.isBlank()) {
            return;
        }
        try {
            service.releaseSession(sessionId);
        } catch (final RuntimeException ignored) {
            // Best-effort session release.
        }
    }
}
