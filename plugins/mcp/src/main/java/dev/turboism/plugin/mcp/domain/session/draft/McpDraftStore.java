package dev.turboism.plugin.mcp.domain.session.draft;

import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Bounded, session-owned, strictly event-driven store for staged MCP drafts.
 *
 * <p>Drafts are pinned to a {@link McpExpectedState.Snapshot} and a monotonically increasing
 * sequence number at creation. Expired drafts are pruned lazily on store access with zero
 * background timers or polling loops, and open drafts are marked stale by {@code EventBus}
 * listeners on {@link HistoryLifecycleEvent} and {@link ProjectDocumentLifecycleEvent}.</p>
 */
public final class McpDraftStore {

    /** Constant or field for ttl nanos. */
    public static final long TTL_NANOS = Duration.ofMinutes(15).toNanos();
    /** Constant or field for max drafts per session. */
    public static final int MAX_DRAFTS_PER_SESSION = 8;
    /** Constant or field for max total drafts. */
    public static final int MAX_TOTAL_DRAFTS = 32;
    /** Constant or field for max steps per draft. */
    public static final int MAX_STEPS_PER_DRAFT = McpTransactionDomain.MAX_STEPS;
    /** Constant or field for max draft bytes. */
    public static final int MAX_DRAFT_BYTES = 1024 * 1024;
    /** Constant or field for max total bytes. */
    public static final int MAX_TOTAL_BYTES = 16 * 1024 * 1024;

    private final LongSupplier clock;
    private final AtomicLong sequences = new AtomicLong();
    private final LinkedHashMap<String, Draft> drafts = new LinkedHashMap<>();
    private int totalBytes;
    private String activePublishingDraftId;
    private String activePreviewingDraftId;

    /** Creates a new {@code McpDraftStore} instance. */
    public McpDraftStore() {
        this(System::nanoTime);
    }

    /**
     * Creates a new {@code McpDraftStore} instance.
     *
     * @param clock the clock
     */
    public McpDraftStore(final LongSupplier clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    synchronized Draft create(
            final String sessionId,
            final McpExpectedState.Snapshot baseState,
            final String label,
            final int baseBytes) {
        final String checkedSession = Objects.requireNonNull(sessionId, "sessionId");
        final McpExpectedState.Snapshot checkedBase = Objects.requireNonNull(baseState, "baseState");
        if (baseBytes < 0 || baseBytes > MAX_DRAFT_BYTES) {
            throw new BudgetExceededException("Draft payload exceeds per-draft byte budget");
        }
        pruneExpired();
        if (countForSession(checkedSession) >= MAX_DRAFTS_PER_SESSION) {
            throw new BudgetExceededException(
                    "Session draft limit reached (" + MAX_DRAFTS_PER_SESSION + " active drafts)");
        }
        if (drafts.size() >= MAX_TOTAL_DRAFTS) {
            throw new BudgetExceededException("Server draft limit reached (" + MAX_TOTAL_DRAFTS + " active drafts)");
        }
        if (totalBytes + baseBytes > MAX_TOTAL_BYTES) {
            throw new BudgetExceededException("Server draft byte budget exceeded");
        }
        final Draft created = new Draft(
                UUID.randomUUID().toString(),
                sequences.incrementAndGet(),
                checkedSession,
                label,
                checkedBase,
                List.of(),
                baseBytes,
                baseBytes,
                clock.getAsLong(),
                false,
                null);
        drafts.put(created.draftId(), created);
        totalBytes += baseBytes;
        return created;
    }

    /**
     * Handles get.
     *
     * @param draftId draft id
     * @param sessionId session id
     * @return result of get
     */
    public synchronized Draft get(final String draftId, final String sessionId) {
        return get(draftId, sessionId, null);
    }

    /**
     * Handles get.
     *
     * @param draftId draft id
     * @param sessionId session id
     * @param expectedDraftSequence expected draft sequence
     * @return result of get
     */
    public synchronized Draft get(final String draftId, final String sessionId, final Long expectedDraftSequence) {
        pruneExpired();
        final Draft draft = requireOwned(draftId, sessionId);
        verifySequence(draft, expectedDraftSequence);
        return draft;
    }

    synchronized Draft stage(
            final String draftId,
            final String sessionId,
            final List<McpTransactionDomain.StepPlan> additionalSteps,
            final int addedBytes) {
        return stage(draftId, sessionId, additionalSteps, addedBytes, null);
    }

    synchronized Draft stage(
            final String draftId,
            final String sessionId,
            final List<McpTransactionDomain.StepPlan> additionalSteps,
            final int addedBytes,
            final Long expectedDraftSequence) {
        Objects.requireNonNull(additionalSteps, "additionalSteps");
        if (addedBytes < 0) {
            throw new IllegalArgumentException("addedBytes must not be negative");
        }
        pruneExpired();
        final Draft current = requireOwned(draftId, sessionId);
        if (current.stale()) {
            throw new StaleDraftException(current.staleReason() == null ? "Draft is stale" : current.staleReason());
        }
        verifySequence(current, expectedDraftSequence);
        final int nextStepCount = current.steps().size() + additionalSteps.size();
        if (nextStepCount > MAX_STEPS_PER_DRAFT) {
            throw new BudgetExceededException(
                    "Draft step limit exceeded (max " + MAX_STEPS_PER_DRAFT + " steps per draft)");
        }
        final int nextDraftBytes = current.encodedBytes() + addedBytes;
        if (nextDraftBytes > MAX_DRAFT_BYTES) {
            throw new BudgetExceededException("Draft byte budget exceeded");
        }
        if (totalBytes + addedBytes > MAX_TOTAL_BYTES) {
            throw new BudgetExceededException("Server draft byte budget exceeded");
        }
        final List<McpTransactionDomain.StepPlan> combined = new ArrayList<>(nextStepCount);
        combined.addAll(current.steps());
        combined.addAll(additionalSteps);
        final Draft updated = new Draft(
                current.draftId(),
                current.draftSequence() + 1L,
                current.sessionId(),
                current.label(),
                current.baseState(),
                List.copyOf(combined),
                current.baseBytes(),
                nextDraftBytes,
                current.createdNanos(),
                false,
                null);
        drafts.put(updated.draftId(), updated);
        totalBytes += addedBytes;
        return updated;
    }

    synchronized Draft resetFromBaseline(
            final String draftId,
            final String sessionId,
            final List<McpTransactionDomain.StepPlan> replacementSteps,
            final int replacementBytes,
            final Long expectedDraftSequence) {
        Objects.requireNonNull(replacementSteps, "replacementSteps");
        if (replacementBytes < 0) {
            throw new IllegalArgumentException("replacementBytes must not be negative");
        }
        pruneExpired();
        final Draft current = requireOwned(draftId, sessionId);
        if (current.stale()) {
            throw new StaleDraftException(current.staleReason() == null ? "Draft is stale" : current.staleReason());
        }
        verifySequence(current, expectedDraftSequence);
        if (replacementSteps.size() > MAX_STEPS_PER_DRAFT) {
            throw new BudgetExceededException(
                    "Draft step limit exceeded (max " + MAX_STEPS_PER_DRAFT + " steps per draft)");
        }
        final int nextDraftBytes = current.baseBytes() + replacementBytes;
        if (nextDraftBytes > MAX_DRAFT_BYTES) {
            throw new BudgetExceededException("Draft byte budget exceeded");
        }
        final int nextTotalBytes = Math.max(0, totalBytes - current.encodedBytes()) + nextDraftBytes;
        if (nextTotalBytes > MAX_TOTAL_BYTES) {
            throw new BudgetExceededException("Server draft byte budget exceeded");
        }
        final Draft updated = new Draft(
                current.draftId(),
                current.draftSequence() + 1L,
                current.sessionId(),
                current.label(),
                current.baseState(),
                List.copyOf(replacementSteps),
                current.baseBytes(),
                nextDraftBytes,
                current.createdNanos(),
                false,
                null);
        drafts.put(updated.draftId(), updated);
        totalBytes = nextTotalBytes;
        return updated;
    }

    synchronized Draft cancel(final String draftId, final String sessionId) {
        pruneExpired();
        final Draft current = requireOwned(draftId, sessionId);
        drafts.remove(current.draftId());
        totalBytes = Math.max(0, totalBytes - current.encodedBytes());
        return current;
    }

    synchronized boolean removeIfPublished(final String draftId, final String sessionId) {
        pruneExpired();
        final Draft current = drafts.get(draftId);
        if (current == null || !current.sessionId().equals(sessionId)) {
            return false;
        }
        drafts.remove(draftId);
        totalBytes = Math.max(0, totalBytes - current.encodedBytes());
        return true;
    }

    synchronized void beginPublish(final String draftId) {
        activePublishingDraftId = Objects.requireNonNull(draftId, "draftId");
    }

    synchronized void endPublish(final String draftId) {
        if (Objects.equals(activePublishingDraftId, draftId)) {
            activePublishingDraftId = null;
        }
    }

    synchronized void beginPreview(final String draftId) {
        activePreviewingDraftId = Objects.requireNonNull(draftId, "draftId");
    }

    synchronized void endPreview(final String draftId) {
        if (Objects.equals(activePreviewingDraftId, draftId)) {
            activePreviewingDraftId = null;
        }
    }

    synchronized void markStale(final String draftId, final String sessionId, final String reason) {
        pruneExpired();
        final Draft current = drafts.get(draftId);
        if (current == null || !current.sessionId().equals(sessionId) || current.stale()) {
            return;
        }
        drafts.put(draftId, current.asStale(reason));
    }

    /**
     * Marks open drafts stale when native Undo history moves outside this draft's own publish or dry-run preview.
     *
     * @param event the event
     */
    public synchronized void onHistoryLifecycle(final HistoryLifecycleEvent event) {
        if (event == null || activePreviewingDraftId != null) {
            return;
        }
        final boolean moved;
        if (event instanceof HistoryLifecycleEvent.On) {
            moved = true;
        } else if (event instanceof HistoryLifecycleEvent.After after) {
            moved = after.succeeded();
        } else {
            moved = false;
        }
        if (!moved) {
            return;
        }
        pruneExpired();
        final String reason = "History changed (" + event.kind().name() + ")";
        for (var entry : drafts.entrySet()) {
            final Draft draft = entry.getValue();
            if (draft.draftId().equals(activePublishingDraftId) || draft.stale()) {
                continue;
            }
            entry.setValue(draft.asStale(reason));
        }
    }

    /**
     * Marks matching open drafts stale when active documents switch, close, open, or are created.
     *
     * @param event the event
     */
    public synchronized void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (event == null) {
            return;
        }
        final boolean effective;
        final ProjectDocumentLifecycleEvent.Operation operation = event.operation();
        final String eventDocumentId;
        if (event instanceof ProjectDocumentLifecycleEvent.On on) {
            effective = true;
            eventDocumentId = on.documentId().orElse(null);
        } else if (event instanceof ProjectDocumentLifecycleEvent.After after) {
            effective = after.succeeded();
            eventDocumentId = after.documentId().orElse(null);
        } else {
            effective = false;
            eventDocumentId = null;
        }
        if (!effective || operation == ProjectDocumentLifecycleEvent.Operation.SAVE) {
            return;
        }
        pruneExpired();
        final String reason = "Document lifecycle event (" + operation.name() + ")";
        for (var entry : drafts.entrySet()) {
            final Draft draft = entry.getValue();
            if (draft.stale()) {
                continue;
            }
            final boolean affectsDraft =
                    switch (operation) {
                        case CLOSE ->
                            eventDocumentId == null
                                    || eventDocumentId.equals(draft.baseState().documentId());
                        case SWITCH_ACTIVE, OPEN, CREATE ->
                            eventDocumentId == null
                                    || !eventDocumentId.equals(draft.baseState().documentId());
                        case SAVE -> false;
                    };
            if (affectsDraft) {
                entry.setValue(draft.asStale(reason));
            }
        }
    }

    /**
     * Releases every draft owned by a closed or expired session and reclaims its byte budget.
     *
     * @param sessionId the session id
     */
    public synchronized void dropSession(final String sessionId) {
        if (sessionId == null) {
            return;
        }
        pruneExpired();
        for (Iterator<Draft> iterator = drafts.values().iterator(); iterator.hasNext(); ) {
            final Draft draft = iterator.next();
            if (draft.sessionId().equals(sessionId)) {
                iterator.remove();
                totalBytes = Math.max(0, totalBytes - draft.encodedBytes());
            }
        }
    }

    synchronized int size() {
        pruneExpired();
        return drafts.size();
    }

    synchronized int totalBytes() {
        pruneExpired();
        return totalBytes;
    }

    private static void verifySequence(final Draft draft, final Long expectedDraftSequence) {
        if (expectedDraftSequence != null && draft.draftSequence() != expectedDraftSequence) {
            throw new StaleDraftSequenceException(expectedDraftSequence, draft.draftSequence());
        }
    }

    private Draft requireOwned(final String draftId, final String sessionId) {
        final Draft draft = draftId == null ? null : drafts.get(draftId);
        // Cross-session lookups fail closed identically to unknown or expired drafts.
        if (draft == null || !draft.sessionId().equals(sessionId)) {
            throw new NoSuchElementException("Unknown or expired draft");
        }
        return draft;
    }

    private int countForSession(final String sessionId) {
        int count = 0;
        for (Draft draft : drafts.values()) {
            if (draft.sessionId().equals(sessionId)) {
                count++;
            }
        }
        return count;
    }

    private void pruneExpired() {
        final long now = clock.getAsLong();
        for (Iterator<Draft> iterator = drafts.values().iterator(); iterator.hasNext(); ) {
            final Draft draft = iterator.next();
            if (now - draft.createdNanos() >= TTL_NANOS) {
                iterator.remove();
                totalBytes = Math.max(0, totalBytes - draft.encodedBytes());
            }
        }
    }

    record Draft(
            String draftId,
            long draftSequence,
            String sessionId,
            String label,
            McpExpectedState.Snapshot baseState,
            List<McpTransactionDomain.StepPlan> steps,
            int baseBytes,
            int encodedBytes,
            long createdNanos,
            boolean stale,
            String staleReason) {
        Draft {
            draftId = Objects.requireNonNull(draftId, "draftId");
            sessionId = Objects.requireNonNull(sessionId, "sessionId");
            baseState = Objects.requireNonNull(baseState, "baseState");
            steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        }

        Draft asStale(final String reason) {
            return new Draft(
                    draftId,
                    draftSequence,
                    sessionId,
                    label,
                    baseState,
                    steps,
                    baseBytes,
                    encodedBytes,
                    createdNanos,
                    true,
                    reason == null || reason.isBlank() ? "Concurrent state change" : reason);
        }
    }

    static final class BudgetExceededException extends RuntimeException {
        BudgetExceededException(final String message) {
            super(message);
        }
    }

    static final class StaleDraftException extends RuntimeException {
        StaleDraftException(final String message) {
            super(message);
        }
    }

    static final class StaleDraftSequenceException extends RuntimeException {
        private final long expectedSequence;
        private final long actualSequence;

        StaleDraftSequenceException(final long expectedSequence, final long actualSequence) {
            super("Draft sequence mismatch: expected " + expectedSequence + " but current draftSequence is "
                    + actualSequence);
            this.expectedSequence = expectedSequence;
            this.actualSequence = actualSequence;
        }

        long expectedSequence() {
            return expectedSequence;
        }

        long actualSequence() {
            return actualSequence;
        }
    }
}
