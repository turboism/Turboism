package dev.turboism.plugin.clipmaskviewer.domain;

import java.util.Objects;
import java.util.Set;

/**
 * Pure-Java echo-prevention guard for bidirectional selection synchronization between the viewer
 * window and Cubism Editor.
 *
 * <p>Prevents infinite feedback loops when a viewer-initiated selection triggers a host
 * {@code SelectionChangedEvent}, or when applying an external selection updates Swing selection
 * models and fires Swing {@code ListSelectionEvent} callbacks.</p>
 */
public final class SelectionSyncGuard {

    private int externalSyncDepth;
    private Set<String> lastSyncedTargetIds = Set.of();

    /**
     * Runs {@code applyUi} while marking the guard as applying an external host selection.
     *
     * <p>Nested calls are supported safely via a depth counter. While active, {@link
     * #isApplyingExternalSelection()} returns {@code true} and {@link #shouldEmitOutgoing(Set,
     * boolean)} always returns {@code false}.</p>
     *
     * @param incomingTargetIds normalized target IDs/GUIDs from the external selection
     * @param applyUi UI update callback to execute under the guard
     */
    public void runExternalSync(final Set<String> incomingTargetIds, final Runnable applyUi) {
        Objects.requireNonNull(applyUi, "applyUi");
        final Set<String> normalized = incomingTargetIds == null ? Set.of() : Set.copyOf(incomingTargetIds);
        externalSyncDepth++;
        try {
            lastSyncedTargetIds = normalized;
            applyUi.run();
        } finally {
            externalSyncDepth--;
        }
    }

    /**
     * Runs a local UI refresh (such as table model reload) that may fire Swing selection events
     * without changing the last synchronized target set.
     *
     * @param uiWork UI callback to execute without triggering outgoing selection writes
     */
    public void runSuppressed(final Runnable uiWork) {
        Objects.requireNonNull(uiWork, "uiWork");
        externalSyncDepth++;
        try {
            uiWork.run();
        } finally {
            externalSyncDepth--;
        }
    }

    /**
     * @return {@code true} while an external selection or suppressed UI refresh is being applied
     */
    public boolean isApplyingExternalSelection() {
        return externalSyncDepth > 0;
    }

    /**
     * Checks whether a viewer-originated selection of {@code targetIds} should be emitted to
     * {@code ModelSelectionService}.
     *
     * <p>Returns {@code false} if an external sync is currently running, if {@code targetIds} is
     * empty, or if {@code targetIds} matches the last synchronized set and {@code forceFocus} is
     * {@code false}. Otherwise records {@code targetIds} as the latest synchronized set and returns
     * {@code true}.</p>
     *
     * @param targetIds non-empty set of target IDs/GUIDs to select in the host
     * @param forceFocus whether the user explicitly requested viewport focus (e.g. double-click)
     * @return {@code true} if the outgoing selection call should proceed
     */
    public boolean shouldEmitOutgoing(final Set<String> targetIds, final boolean forceFocus) {
        if (externalSyncDepth > 0 || targetIds == null || targetIds.isEmpty()) {
            return false;
        }
        final Set<String> normalized = Set.copyOf(targetIds);
        if (!forceFocus && normalized.equals(lastSyncedTargetIds)) {
            return false;
        }
        lastSyncedTargetIds = normalized;
        return true;
    }

    /**
     * @return immutable snapshot of the last synchronized target ID set
     */
    public Set<String> lastSyncedTargetIds() {
        return lastSyncedTargetIds;
    }

    /** Clears the remembered synchronized selection set. */
    public void reset() {
        lastSyncedTargetIds = Set.of();
    }
}
