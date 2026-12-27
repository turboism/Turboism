package dev.turboism.plugin.acp.session;

import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable native Undo checkpoint bound to a single ACP conversation turn.
 *
 * <p>Covers only the primary document's native Undo stack exposed by {@link CubismHistory#snapshot()}.
 * Sub-editor independent {@code UndoManager}s are intentionally excluded.</p>
 */
final class TurnCheckpoint {

    static final int MAX_SUMMARY_LABELS = 3;
    private static final int MAX_LABEL_CHARS = 48;

    private final String id;
    private final int startPosition;
    private final int endPosition;
    private final long generation;
    private final long revision;
    private final String documentBindingId;
    private final String managerBindingId;
    private final List<String> summaryLabels;
    private final boolean hasMoreLabels;
    private final String anchorEntryId;
    private final List<String> expectedEntryIds;
    private final boolean hasStableEntryIds;

    private TurnCheckpoint(
            final String id,
            final int startPosition,
            final int endPosition,
            final long generation,
            final long revision,
            final String documentBindingId,
            final String managerBindingId,
            final List<String> summaryLabels,
            final boolean hasMoreLabels,
            final String anchorEntryId,
            final List<String> expectedEntryIds,
            final boolean hasStableEntryIds) {
        this.id = Objects.requireNonNull(id, "id");
        this.startPosition = startPosition;
        this.endPosition = endPosition;
        this.generation = generation;
        this.revision = revision;
        this.documentBindingId = Objects.requireNonNull(documentBindingId, "documentBindingId");
        this.managerBindingId = Objects.requireNonNull(managerBindingId, "managerBindingId");
        this.summaryLabels = List.copyOf(summaryLabels);
        this.hasMoreLabels = hasMoreLabels;
        this.anchorEntryId = Objects.requireNonNull(anchorEntryId, "anchorEntryId");
        this.expectedEntryIds = List.copyOf(expectedEntryIds);
        this.hasStableEntryIds = hasStableEntryIds;
    }

    /**
     * Captures a turn checkpoint when {@code before} and {@code after} belong to the same bound
     * primary document history generation and the Undo cursor advanced.
     */
    static Optional<TurnCheckpoint> capture(
            final CubismHistory history, final HistorySnapshot before, final HistorySnapshot after) {
        if (history == null || before == null || after == null) {
            return Optional.empty();
        }
        if (before.availability() != HistorySnapshot.Availability.AVAILABLE
                || after.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return Optional.empty();
        }
        if (!before.documentBindingId().equals(after.documentBindingId())
                || !before.managerBindingId().equals(after.managerBindingId())
                || before.generation() != after.generation()) {
            return Optional.empty();
        }
        if (after.position() <= before.position()
                || after.position() > after.entries().size()) {
            return Optional.empty();
        }
        if (!history.isCurrentBinding(after)) {
            return Optional.empty();
        }
        final List<HistoryEntry> entries = after.entries();
        final LinkedHashSet<String> distinctLabels = new LinkedHashSet<>();
        boolean truncated = false;
        for (int index = before.position(); index < after.position(); index++) {
            final String raw = entries.get(index).label();
            final String cleaned = raw == null ? "" : raw.strip();
            if (!cleaned.isEmpty()) {
                final String clipped = clipLabel(cleaned);
                if (distinctLabels.size() < MAX_SUMMARY_LABELS) {
                    distinctLabels.add(clipped);
                } else if (!distinctLabels.contains(clipped)) {
                    truncated = true;
                }
            }
        }
        boolean allStable = true;
        String anchorId = "";
        if (before.position() > 0) {
            final Optional<HistoryEntryId> anchor =
                    entries.get(before.position() - 1).entryId();
            if (anchor.isEmpty()) {
                allStable = false;
            } else {
                anchorId = anchor.orElseThrow().value();
            }
        }
        final List<String> turnEntryIds = new ArrayList<>(after.position() - before.position());
        if (allStable) {
            for (int index = before.position(); index < after.position(); index++) {
                final Optional<HistoryEntryId> entryId = entries.get(index).entryId();
                if (entryId.isEmpty()) {
                    allStable = false;
                    break;
                }
                turnEntryIds.add(entryId.orElseThrow().value());
            }
        }
        return Optional.of(new TurnCheckpoint(
                UUID.randomUUID().toString(),
                before.position(),
                after.position(),
                after.generation(),
                after.revision(),
                after.documentBindingId(),
                after.managerBindingId(),
                List.copyOf(distinctLabels),
                truncated,
                allStable ? anchorId : "",
                allStable ? turnEntryIds : List.of(),
                allStable));
    }

    String id() {
        return id;
    }

    int startPosition() {
        return startPosition;
    }

    int endPosition() {
        return endPosition;
    }

    int stepCount() {
        return endPosition - startPosition;
    }

    long generation() {
        return generation;
    }

    long revision() {
        return revision;
    }

    String documentBindingId() {
        return documentBindingId;
    }

    String managerBindingId() {
        return managerBindingId;
    }

    String anchorEntryId() {
        return anchorEntryId;
    }

    List<String> expectedEntryIds() {
        return expectedEntryIds;
    }

    boolean hasStableEntryIds() {
        return hasStableEntryIds;
    }

    /** Formats up to {@code maxLabels} distinct representative operation labels for compact display. */
    String labelsSummary(final int maxLabels) {
        if (summaryLabels.isEmpty() || maxLabels <= 0) {
            return "";
        }
        final int limit = Math.min(maxLabels, summaryLabels.size());
        final String joined = String.join(", ", summaryLabels.subList(0, limit));
        return (hasMoreLabels || summaryLabels.size() > maxLabels) ? joined + "…" : joined;
    }

    /**
     * Evaluates this checkpoint against the current host history state without mutating the stack.
     */
    TurnCheckpointState evaluate(final CubismHistory history, final HistorySnapshot current, final boolean busy) {
        final String summary = labelsSummary(MAX_SUMMARY_LABELS);
        if (history == null || current == null || current.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.UNAVAILABLE, busy);
        }
        if (!history.isCurrentBinding(bindingProbe())
                || !current.documentBindingId().equals(documentBindingId)
                || !current.managerBindingId().equals(managerBindingId)) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.DOCUMENT_CHANGED, busy);
        }
        if (current.generation() != generation) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.HISTORY_CHANGED, busy);
        }
        if (!matchesEntrySequence(current)) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.DIVERGED, busy);
        }
        final int position = current.position();
        if (position < startPosition) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.CURSOR_BEFORE_TURN, busy);
        }
        if (position == startPosition) {
            return new TurnCheckpointState(
                    id,
                    stepCount(),
                    summary,
                    TurnCheckpointState.Status.ROLLED_BACK,
                    TurnCheckpointState.InvalidationReason.NONE,
                    0,
                    busy);
        }
        if (position > endPosition) {
            return new TurnCheckpointState(
                    id,
                    stepCount(),
                    summary,
                    TurnCheckpointState.Status.SUBSEQUENT_EDITS,
                    TurnCheckpointState.InvalidationReason.NONE,
                    position - endPosition,
                    busy);
        }
        return new TurnCheckpointState(
                id,
                stepCount(),
                summary,
                TurnCheckpointState.Status.READY,
                TurnCheckpointState.InvalidationReason.NONE,
                0,
                busy);
    }

    /**
     * Verifies that {@code current} still contains this checkpoint's recorded entry sequence.
     * Fails closed whenever stable {@link HistoryEntryId} values were unavailable at capture time.
     */
    boolean matchesEntrySequence(final HistorySnapshot current) {
        if (current == null || current.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return false;
        }
        if (!hasStableEntryIds || expectedEntryIds.size() != stepCount()) {
            return false;
        }
        final List<HistoryEntry> entries = current.entries();
        if (entries.size() < endPosition) {
            return false;
        }
        if (startPosition > 0) {
            final String currentAnchor = entries.get(startPosition - 1)
                    .entryId()
                    .map(HistoryEntryId::value)
                    .orElse(null);
            if (!anchorEntryId.equals(currentAnchor)) {
                return false;
            }
        }
        for (int offset = 0; offset < expectedEntryIds.size(); offset++) {
            final String currentId = entries.get(startPosition + offset)
                    .entryId()
                    .map(HistoryEntryId::value)
                    .orElse(null);
            if (!expectedEntryIds.get(offset).equals(currentId)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Verifies strict optimistic concurrency between two successive navigation batches.
     */
    boolean matchesBatchExpectation(
            final CubismHistory history, final HistorySnapshot expected, final HistorySnapshot current) {
        if (history == null || expected == null || current == null) {
            return false;
        }
        if (current.availability() != HistorySnapshot.Availability.AVAILABLE
                || !history.isCurrentBinding(bindingProbe())
                || !history.isCurrentBinding(current)
                || current.generation() != generation
                || current.generation() != expected.generation()
                || current.revision() != expected.revision()
                || !current.documentBindingId().equals(documentBindingId)
                || !current.managerBindingId().equals(managerBindingId)) {
            return false;
        }
        return matchesEntrySequence(current);
    }

    TurnCheckpointState invalidated(final TurnCheckpointState.InvalidationReason reason, final boolean busy) {
        return invalidated(labelsSummary(MAX_SUMMARY_LABELS), reason, busy);
    }

    private HistorySnapshot bindingProbe() {
        return new HistorySnapshot(
                HistorySnapshot.Availability.AVAILABLE,
                generation,
                0,
                0,
                List.of(),
                false,
                false,
                documentBindingId,
                managerBindingId);
    }

    private TurnCheckpointState invalidated(
            final String summary, final TurnCheckpointState.InvalidationReason reason, final boolean busy) {
        return new TurnCheckpointState(
                id, stepCount(), summary, TurnCheckpointState.Status.INVALIDATED, reason, 0, busy);
    }

    private static String clipLabel(final String value) {
        if (value.length() <= MAX_LABEL_CHARS) {
            return value;
        }
        final int end =
                Character.isHighSurrogate(value.charAt(MAX_LABEL_CHARS - 1)) ? MAX_LABEL_CHARS - 1 : MAX_LABEL_CHARS;
        return value.substring(0, end) + "…";
    }
}
