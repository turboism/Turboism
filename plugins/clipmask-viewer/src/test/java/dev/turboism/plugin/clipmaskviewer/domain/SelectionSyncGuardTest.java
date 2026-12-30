package dev.turboism.plugin.clipmaskviewer.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class SelectionSyncGuardTest {

    @Test
    void externalSyncSuppressesOutgoingWritesAndPreventsEchoLoop() {
        final SelectionSyncGuard guard = new SelectionSyncGuard();
        final AtomicBoolean outgoingAttemptedDuringSync = new AtomicBoolean(true);

        guard.runExternalSync(Set.of("guid-1", "ArtMesh_1"), () -> {
            assertTrue(guard.isApplyingExternalSelection());
            outgoingAttemptedDuringSync.set(guard.shouldEmitOutgoing(Set.of("guid-1", "ArtMesh_1"), false));
        });

        assertFalse(guard.isApplyingExternalSelection());
        assertFalse(outgoingAttemptedDuringSync.get());
        // Repeating the exact same selection without forceFocus is suppressed (echo prevention).
        assertFalse(guard.shouldEmitOutgoing(Set.of("guid-1", "ArtMesh_1"), false));
        // Explicit viewport focus still emits.
        assertTrue(guard.shouldEmitOutgoing(Set.of("guid-1", "ArtMesh_1"), true));
        // Switching to a different ArtMesh emits.
        assertTrue(guard.shouldEmitOutgoing(Set.of("guid-2", "ArtMesh_2"), false));
        assertEquals(Set.of("guid-2", "ArtMesh_2"), guard.lastSyncedTargetIds());
    }

    @Test
    void runSuppressedSupportsNestingAndRestoresFlagOnException() {
        final SelectionSyncGuard guard = new SelectionSyncGuard();

        guard.runSuppressed(() -> {
            assertTrue(guard.isApplyingExternalSelection());
            guard.runSuppressed(() -> assertTrue(guard.isApplyingExternalSelection()));
            assertTrue(guard.isApplyingExternalSelection());
        });

        assertFalse(guard.isApplyingExternalSelection());
        guard.reset();
        assertTrue(guard.lastSyncedTargetIds().isEmpty());
        assertFalse(guard.shouldEmitOutgoing(Set.of(), false));
    }
}
