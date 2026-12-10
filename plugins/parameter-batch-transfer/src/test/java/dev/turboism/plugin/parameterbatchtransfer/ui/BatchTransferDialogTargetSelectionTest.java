package dev.turboism.plugin.parameterbatchtransfer.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.parameterbatchtransfer.domain.BoundParameterSnapshot;
import dev.turboism.plugin.parameterbatchtransfer.service.ParameterBatchTransferService;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingFamily;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BatchTransferDialogTargetSelectionTest {
    private final ParameterBatchTransferService service = new ParameterBatchTransferService();
    private final ParameterBatchTransferService.Session session = session();

    @Test
    void targetsStartAtTheirOwnParameterAndSelfDoesNotReserve() {
        final List<ParameterId> normalized = BatchTransferDialog.normalizeTargets(
                service, session, List.of(new ParameterId("a"), new ParameterId("b"), new ParameterId("c")));

        assertEquals(List.of(new ParameterId("a"), new ParameterId("b"), new ParameterId("c")), normalized);
        assertTrue(BatchTransferDialog.availableTargets(
                        service, session, session.bound().get(0), Set.of())
                .stream()
                .anyMatch(candidate -> candidate.parameterId().equals(new ParameterId("a"))));
    }

    @Test
    void earlierNonNoOpSelectionHidesDestinationAndLaterConflictResetsToSelf() {
        final List<ParameterId> normalized = BatchTransferDialog.normalizeTargets(
                service, session, List.of(new ParameterId("d"), new ParameterId("d"), new ParameterId("c")));

        assertEquals(List.of(new ParameterId("d"), new ParameterId("b"), new ParameterId("c")), normalized);
        assertFalse(
                BatchTransferDialog.availableTargets(
                                service, session, session.bound().get(1), Set.of(new ParameterId("d")))
                        .stream()
                        .anyMatch(candidate -> candidate.parameterId().equals(new ParameterId("d"))));
    }

    @Test
    void releasingEarlierDestinationMakesItAvailableAgain() {
        final List<ParameterId> normalized = BatchTransferDialog.normalizeTargets(
                service, session, List.of(new ParameterId("a"), new ParameterId("d"), new ParameterId("c")));

        assertEquals(List.of(new ParameterId("a"), new ParameterId("d"), new ParameterId("c")), normalized);
        assertTrue(BatchTransferDialog.availableTargets(
                        service, session, session.bound().get(1), Set.of())
                .stream()
                .anyMatch(candidate -> candidate.parameterId().equals(new ParameterId("d"))));
    }

    @Test
    void multiOwnerNormalizationAllowsDisjointOwnersToShareTargetWhileBlockingSharedOwnerCollision() {
        final ParameterBindingTarget owner1 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-1"));
        final ParameterBindingTarget owner2 = ParameterBindingTarget.warpDeformer(new DeformerId("warp-2"));
        final ParameterBatchTransferService.Session multiSession = new ParameterBatchTransferService.Session(
                List.of(bound("a", "A"), bound("b", "B"), bound("c", "C")),
                List.of(candidate("a", "A"), candidate("b", "B"), candidate("c", "C"), candidate("d", "D")),
                List.of(owner1, owner2),
                Map.of(
                        new ParameterId("a"), List.of(owner1),
                        new ParameterId("b"), List.of(owner2),
                        new ParameterId("c"), List.of(owner1, owner2)));

        // a (owner1) and b (owner2) are disjoint -> both may target d; c shares owner1 & owner2 -> resets to c.
        final List<ParameterId> normalized = BatchTransferDialog.normalizeTargets(
                service, multiSession, List.of(new ParameterId("d"), new ParameterId("d"), new ParameterId("d")));

        assertEquals(List.of(new ParameterId("d"), new ParameterId("d"), new ParameterId("c")), normalized);

        // Switching scope to owner1 returns only owner1's rows; null returns the full multi-owner session.
        assertEquals(multiSession, BatchTransferDialog.resolveScopeSession(multiSession, null));
        final ParameterBatchTransferService.Session scoped =
                BatchTransferDialog.resolveScopeSession(multiSession, owner1);
        assertEquals(List.of(owner1), scoped.owners());
        assertEquals(
                List.of(new ParameterId("a"), new ParameterId("c")),
                scoped.bound().stream().map(BoundParameterSnapshot::parameterId).toList());
    }

    private static ParameterBatchTransferService.Session session() {
        final List<BoundParameterSnapshot> bound = List.of(bound("a", "A"), bound("b", "B"), bound("c", "C"));
        final List<BoundParameterSnapshot> candidates =
                List.of(candidate("a", "A"), candidate("b", "B"), candidate("c", "C"), candidate("d", "D"));
        return new ParameterBatchTransferService.Session(bound, candidates);
    }

    private static BoundParameterSnapshot bound(final String id, final String label) {
        return new BoundParameterSnapshot(
                new ParameterId(id), label, label, "", false, false, ParameterBindingFamily.KEYFORM_GRID, null);
    }

    private static BoundParameterSnapshot candidate(final String id, final String label) {
        return new BoundParameterSnapshot(new ParameterId(id), label, label, "", false, false, null, null);
    }
}
