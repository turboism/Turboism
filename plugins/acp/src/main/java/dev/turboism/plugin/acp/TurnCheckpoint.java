package dev.turboism.plugin.acp;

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
    private final HistorySnapshot afterSnapshot;
    private final List<String> entryLabels;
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
            final HistorySnapshot afterSnapshot,
            final List<String> entryLabels,
            final List<String> expectedEntryIds,
            final boolean hasStableEntryIds) {
        this.id = Objects.requireNonNull(id, "id");
        this.startPosition = startPosition;
        this.endPosition = endPosition;
        this.generation = generation;
        this.revision = revision;
        this.documentBindingId = Objects.requireNonNull(documentBindingId, "documentBindingId");
        this.managerBindingId = Objects.requireNonNull(managerBindingId, "managerBindingId");
        this.afterSnapshot = Objects.requireNonNull(afterSnapshot, "afterSnapshot");
        this.entryLabels = List.copyOf(entryLabels);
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
        final List<String> labels = new ArrayList<>(after.position() - before.position());
        for (int index = before.position(); index < after.position(); index++) {
            final String raw = entries.get(index).label();
            final String cleaned = raw == null ? "" : raw.strip();
            if (!cleaned.isEmpty()) {
                labels.add(clipLabel(cleaned));
            }
        }
        final List<String> entryIds = new ArrayList<>(after.position());
        boolean allStable = true;
        for (int index = 0; index < after.position(); index++) {
            final Optional<HistoryEntryId> entryId = entries.get(index).entryId();
            if (entryId.isEmpty()) {
                allStable = false;
                break;
            }
            entryIds.add(entryId.orElseThrow().value());
        }
        return Optional.of(new TurnCheckpoint(
                UUID.randomUUID().toString(),
                before.position(),
                after.position(),
                after.generation(),
                after.revision(),
                after.documentBindingId(),
                after.managerBindingId(),
                after,
                labels,
                allStable ? entryIds : List.of(),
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

    HistorySnapshot afterSnapshot() {
        return afterSnapshot;
    }

    List<String> entryLabels() {
        return entryLabels;
    }

    List<String> expectedEntryIds() {
        return expectedEntryIds;
    }

    boolean hasStableEntryIds() {
        return hasStableEntryIds;
    }

    /** Formats up to {@code maxLabels} distinct representative operation labels for compact display. */
    String labelsSummary(final int maxLabels) {
        if (entryLabels.isEmpty() || maxLabels <= 0) {
            return "";
        }
        final LinkedHashSet<String> distinct = new LinkedHashSet<>();
        for (String label : entryLabels) {
            if (!label.isEmpty()) {
                distinct.add(label);
            }
        }
        if (distinct.isEmpty()) {
            return "";
        }
        final List<String> chosen = new ArrayList<>(Math.min(maxLabels, distinct.size()));
        for (String label : distinct) {
            if (chosen.size() >= maxLabels) {
                break;
            }
            chosen.add(label);
        }
        final String joined = String.join(", ", chosen);
        return distinct.size() > maxLabels ? joined + "…" : joined;
    }

    /**
     * Evaluates this checkpoint against the current host history state without mutating the stack.
     */
    TurnCheckpointState evaluate(final CubismHistory history, final HistorySnapshot current, final boolean busy) {
        final String summary = labelsSummary(MAX_SUMMARY_LABELS);
        if (history == null || current == null || current.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return invalidated(summary, TurnCheckpointState.InvalidationReason.UNAVAILABLE, busy);
        }
        if (!history.isCurrentBinding(afterSnapshot)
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
     * Verifies that {@code current} still contains this checkpoint's recorded entry prefix.
     */
    boolean matchesEntrySequence(final HistorySnapshot current) {
        if (current == null || current.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return false;
        }
        if (current.entries().size() < endPosition) {
            return false;
        }
        if (!hasStableEntryIds) {
            return true;
        }
        final List<HistoryEntry> entries = current.entries();
        for (int index = 0; index < expectedEntryIds.size(); index++) {
            final String currentId =
                    entries.get(index).entryId().map(HistoryEntryId::value).orElse(null);
            if (!expectedEntryIds.get(index).equals(currentId)) {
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
                || !history.isCurrentBinding(afterSnapshot)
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
