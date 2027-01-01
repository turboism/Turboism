package dev.turboism.adapter.cubism.editor.warp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorNativeObjectSummary;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlockerCode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditorWarpMirrorAccessTest {

    @Test
    void descendantsInTopologicalOrderReturnsBreadthFirstHierarchy() {
        final EditorNativeObjectSummary root = node("Root", "WARP", null);
        final EditorNativeObjectSummary childA = node("ChildA", "WARP", "Root");
        final EditorNativeObjectSummary childB = node("ChildB", "ROTATION", "Root");
        final EditorNativeObjectSummary grandA1 = node("GrandA1", "ART_MESH", "ChildA");
        final EditorNativeObjectSummary grandB1 = node("GrandB1", "WARP", "ChildB");
        final EditorNativeObjectSummary leaf = node("Leaf", "ART_MESH", "GrandB1");
        final EditorNativeObjectSummary unrelated = node("Unrelated", "WARP", null);

        final List<EditorNativeObjectSummary> all = List.of(root, childA, childB, grandA1, grandB1, leaf, unrelated);

        assertEquals(List.of(childA, childB, grandA1, grandB1, leaf), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsInReverseDeformerOrderResolvesFullChain() {
        final ArrayList<EditorNativeObjectSummary> all = new ArrayList<>();
        final int depth = 20;
        for (int i = depth; i >= 1; i--) {
            all.add(node("D" + i, i == depth ? "ART_MESH" : "WARP", "D" + (i - 1)));
        }
        all.add(node("D0", "WARP", null));

        final List<EditorNativeObjectSummary> descendants = EditorWarpMirrorAccess.descendants(all, "D0");

        assertEquals(depth, descendants.size());
        for (int i = 0; i < depth; i++) {
            assertEquals("D" + (i + 1), descendants.get(i).id());
        }
    }

    @Test
    void descendantsPreservesDirectChildEncounterOrderAndParentBeforeChildOrder() {
        final EditorNativeObjectSummary grandB = node("GrandB", "ART_MESH", "DirectB");
        final EditorNativeObjectSummary directB = node("DirectB", "WARP", "Root");
        final EditorNativeObjectSummary directMesh = node("DirectMesh", "ART_MESH", "Root");
        final EditorNativeObjectSummary grandA = node("GrandA", "ART_MESH", "DirectA");
        final EditorNativeObjectSummary directA = node("DirectA", "ROTATION", "Root");
        final EditorNativeObjectSummary root = node("Root", "WARP", null);

        final List<EditorNativeObjectSummary> all = List.of(grandB, directB, directMesh, grandA, directA, root);

        assertEquals(
                List.of(directB, directMesh, directA, grandB, grandA), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsSkipsSelfReferentialRootAndNullOrBlankParents() {
        final EditorNativeObjectSummary root = node("Root", "WARP", "Root");
        final EditorNativeObjectSummary direct = node("Direct", "ART_MESH", "Root");
        final EditorNativeObjectSummary nullParent = node("NullParent", "WARP", null);
        final EditorNativeObjectSummary blankParent = node("BlankParent", "WARP", "   ");

        final List<EditorNativeObjectSummary> all = List.of(root, direct, nullParent, blankParent);

        assertEquals(List.of(direct), EditorWarpMirrorAccess.descendants(all, "Root"));
    }

    @Test
    void descendantsTerminatesOnCyclesAndHandlesDuplicateIds() {
        final EditorNativeObjectSummary root = node("Root", "WARP", null);
        final EditorNativeObjectSummary childFirst = node("CycleA", "WARP", "Root");
        final EditorNativeObjectSummary childDuplicate = node("CycleA", "WARP", "Root");
        final EditorNativeObjectSummary cycleB = node("CycleB", "WARP", "CycleA");
        final EditorNativeObjectSummary backEdge = node("CycleA", "WARP", "CycleB");
        final EditorNativeObjectSummary disconnectedX = node("DisX", "WARP", "DisY");
        final EditorNativeObjectSummary disconnectedY = node("DisY", "WARP", "DisX");

        final List<EditorNativeObjectSummary> all =
                List.of(root, childFirst, childDuplicate, cycleB, backEdge, disconnectedX, disconnectedY);

        final List<EditorNativeObjectSummary> descendants = EditorWarpMirrorAccess.descendants(all, "Root");

        assertEquals(List.of(childFirst, childDuplicate, cycleB, backEdge), descendants);
    }

    @Test
    void ancestorsResolvesWarpAndRotationChainAndPreservesFindFirstForDuplicateIds() {
        final EditorNativeObjectSummary top = node("Top", "ROTATION", " ");
        final EditorNativeObjectSummary midFirst = node("Mid", "WARP", "Top");
        final EditorNativeObjectSummary midDuplicate = node("Mid", "ART_MESH", "Missing");
        final EditorNativeObjectSummary root = node("Root", "WARP", "Mid");

        final List<EditorNativeObjectSummary> all = List.of(root, midFirst, midDuplicate, top);

        assertEquals(List.of(midFirst, top), EditorWarpMirrorAccess.ancestors(all, root));
        assertTrue(EditorWarpMirrorAccess.ancestors(all, top).isEmpty());
    }

    @Test
    void ancestorsRejectsMissingParent() {
        final EditorNativeObjectSummary root = node("Root", "WARP", "MissingParent");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context could not be resolved.",
                failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsUnsupportedParentKind() {
        final EditorNativeObjectSummary meshParent = node("MeshParent", "ART_MESH", null);
        final EditorNativeObjectSummary root = node("Root", "WARP", "MeshParent");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(meshParent, root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent context contains an unsupported object kind.",
                failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsSelfLoop() {
        final EditorNativeObjectSummary root = node("Root", "WARP", "Root");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context is cyclic.", failure.blocker().reason());
    }

    @Test
    void ancestorsRejectsMultiNodeCycle() {
        final EditorNativeObjectSummary parentA = node("ParentA", "WARP", "ParentB");
        final EditorNativeObjectSummary parentB = node("ParentB", "ROTATION", "ParentA");
        final EditorNativeObjectSummary root = node("Root", "WARP", "ParentA");

        final EditorWarpMirrorAccess.BlockedException failure = assertThrows(
                EditorWarpMirrorAccess.BlockedException.class,
                () -> EditorWarpMirrorAccess.ancestors(List.of(parentA, parentB, root), root));

        assertEquals(WarpMirrorBlockerCode.UNAVAILABLE, failure.blocker().code());
        assertEquals(
                "The Warp parent-deformer context is cyclic.", failure.blocker().reason());
    }

    @Test
    void ambientEnvelopeJoinHonorsKillSwitchAndGroupUndoAuthorization() {
        final var authorized = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of(
                        dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract
                                .EDIT_BEGIN_CAPABILITY_ID),
                List.of(dev.turboism.mapping.verification.contract.StaticSelector.method(
                        "cubism.editor-model.undo.group-undo",
                        "java/lang/Object",
                        "toString",
                        "()Ljava/lang/String;",
                        0)),
                EditorWarpMirrorAccessTest.class.getClassLoader());
        final var unauthorized = dev.turboism.mapping.verification.TestVerifiedResolvers.create(
                "5.3.05",
                dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                java.util.Set.of("cubism.editor-model.read"),
                List.of(dev.turboism.mapping.verification.contract.StaticSelector.method(
                        "cubism.editor-model.read.dummy", "java/lang/Object", "hashCode", "()I", 0)),
                EditorWarpMirrorAccessTest.class.getClassLoader());

        assertTrue(CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(authorized));
        org.junit.jupiter.api.Assertions.assertFalse(
                CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(unauthorized));

        final String previous = System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
        try {
            System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, "false");
            org.junit.jupiter.api.Assertions.assertFalse(
                    CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(authorized));
        } finally {
            if (previous == null) {
                System.clearProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY);
            } else {
                System.setProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY, previous);
            }
        }
    }

    @Test
    void executeWithGridLifecycleEmitsBeforeOnAndAfterOnCommit() throws Exception {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.warp.mirror.grid.commit");
            owner.activate();

            final var phases = new java.util.concurrent.CopyOnWriteArrayList<String>();
            final var settled = new java.util.concurrent.CountDownLatch(2);
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.Before.class, e -> {
                phases.add("Before:" + e.deformer().id().value());
            });
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.On.class, e -> {
                phases.add("On:" + e.newGrid().controlPoints().get(1).x());
                settled.countDown();
            });
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.After.class, e -> {
                phases.add("After:" + e.finalGrid().controlPoints().get(1).x());
                settled.countDown();
            });

            final float[] before = new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f};
            final float[] after = new float[] {0f, 0f, -1f, 0f, 0f, 1f, -1f, 1f};
            final var result = EditorWarpMirrorAccess.executeWithGridLifecycle(
                    broker,
                    "WarpHead",
                    1,
                    1,
                    before,
                    after,
                    effective -> dev.turboism.sdk.cubism.mirror.WarpMirrorResult.applied(4, 0));

            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.APPLIED, result.outcome());
            assertTrue(settled.await(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(List.of("Before:WarpHead", "On:-1.0", "After:-1.0"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void executeWithGridLifecycleCancellationBlocksWithoutHostMutationOrDownstreamEvents() {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.warp.mirror.grid.cancel");
            owner.activate();

            final var downstream = new java.util.concurrent.CopyOnWriteArrayList<String>();
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.Before.class, e -> {
                e.cancel("grid locked");
            });
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.On.class,
                    e -> downstream.add("On"));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.After.class,
                    e -> downstream.add("After"));

            final var writeCalled = new java.util.concurrent.atomic.AtomicBoolean(false);
            final float[] before = new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f};
            final float[] after = new float[] {0f, 0f, -1f, 0f, 0f, 1f, -1f, 1f};
            final var result = EditorWarpMirrorAccess.executeWithGridLifecycle(
                    broker, "WarpHead", 1, 1, before, after, effective -> {
                        writeCalled.set(true);
                        return dev.turboism.sdk.cubism.mirror.WarpMirrorResult.applied(4, 0);
                    });

            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.BLOCKED, result.outcome());
            org.junit.jupiter.api.Assertions.assertFalse(writeCalled.get());
            assertTrue(downstream.isEmpty());
            assertTrue(result.blockers().stream().anyMatch(b -> b.reason().contains("grid locked")));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void executeWithGridLifecycleNoChangeEmitsBeforeAndAfterOldGridWithoutOn() throws Exception {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.warp.mirror.grid.nochange");
            owner.activate();

            final var phases = new java.util.concurrent.CopyOnWriteArrayList<String>();
            final var afterLatch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.Before.class, e -> {
                phases.add("Before");
            });
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.On.class, e -> {
                phases.add("On");
            });
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.After.class, e -> {
                phases.add("After:" + e.finalGrid().controlPoints().get(1).x());
                afterLatch.countDown();
            });

            final float[] before = new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f};
            final float[] after = new float[] {0f, 0f, -1f, 0f, 0f, 1f, -1f, 1f};
            final var result = EditorWarpMirrorAccess.executeWithGridLifecycle(
                    broker,
                    "WarpHead",
                    1,
                    1,
                    before,
                    after,
                    effective -> dev.turboism.sdk.cubism.mirror.WarpMirrorResult.noChange());

            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.NO_CHANGE, result.outcome());
            assertTrue(afterLatch.await(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(List.of("Before", "After:1.0"), phases);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void executeWithGridLifecyclePropagatesDeferredSemanticScopeAcrossEditorHostThread() {
        org.junit.jupiter.api.Assertions.assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler, 64, ignored -> {}, ignored -> {});
            final var owner = broker.admit("test.warp.mirror.cross.edt");
            owner.activate();

            final var vetoNext = new java.util.concurrent.atomic.AtomicBoolean(false);
            broker.subscribe(owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.Before.class, e -> {
                if (vetoNext.get()) {
                    e.cancel("grid locked on edt");
                }
            });

            final float[] before = new float[] {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f};
            final float[] after = new float[] {0f, 0f, -1f, 0f, 0f, 1f, -1f, 1f};

            // 1. Admitted APPLIED across EDT claims deferred scope with confirmed=true.
            final var claims = new java.util.concurrent.atomic.AtomicInteger();
            final var confirmed = new java.util.concurrent.atomic.AtomicBoolean(false);
            final var ranOnEdt = new java.util.concurrent.atomic.AtomicBoolean(false);
            final var applied = dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        claims.incrementAndGet();
                        confirmed.set(outcome.getAsBoolean());
                    },
                    () -> dev.turboism.adapter.cubism.editor.host.EditorHostThread.dispatch(
                            "warp-mirror-applied",
                            () -> EditorWarpMirrorAccess.executeWithGridLifecycle(
                                    broker, "WarpHead", 1, 1, before, after, effective -> {
                                        ranOnEdt.set(javax.swing.SwingUtilities.isEventDispatchThread());
                                        return dev.turboism.sdk.cubism.mirror.WarpMirrorResult.applied(4, 0);
                                    })));
            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.APPLIED, applied.outcome());
            assertTrue(ranOnEdt.get());
            assertEquals(1, claims.get());
            assertTrue(confirmed.get());

            // 2. NO_CHANGE across EDT claims deferred scope with confirmed=false.
            claims.set(0);
            confirmed.set(true);
            final var noChange = dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        claims.incrementAndGet();
                        confirmed.set(outcome.getAsBoolean());
                    },
                    () -> dev.turboism.adapter.cubism.editor.host.EditorHostThread.dispatch(
                            "warp-mirror-nochange",
                            () -> EditorWarpMirrorAccess.executeWithGridLifecycle(
                                    broker,
                                    "WarpHead",
                                    1,
                                    1,
                                    before,
                                    after,
                                    effective -> dev.turboism.sdk.cubism.mirror.WarpMirrorResult.noChange())));
            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.NO_CHANGE, noChange.outcome());
            assertEquals(1, claims.get());
            org.junit.jupiter.api.Assertions.assertFalse(confirmed.get());

            // 3. Cancelled Before event across EDT never claims deferred scope.
            vetoNext.set(true);
            claims.set(0);
            final var blocked = dev.turboism.core.event.DeferredSemanticLifecycleScope.withDeferredSemantic(
                    outcome -> {
                        claims.incrementAndGet();
                        outcome.getAsBoolean();
                    },
                    () -> dev.turboism.adapter.cubism.editor.host.EditorHostThread.dispatch(
                            "warp-mirror-vetoed",
                            () -> EditorWarpMirrorAccess.executeWithGridLifecycle(
                                    broker,
                                    "WarpHead",
                                    1,
                                    1,
                                    before,
                                    after,
                                    effective -> dev.turboism.sdk.cubism.mirror.WarpMirrorResult.applied(4, 0))));
            assertEquals(dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome.BLOCKED, blocked.outcome());
            assertEquals(0, claims.get());
        } finally {
            scheduler.shutdown();
        }
    }

    private static EditorNativeObjectSummary node(final String id, final String kind, final String targetDeformerId) {
        return new EditorNativeObjectSummary(id, new Object(), new Object(), kind, targetDeformerId, false);
    }
}
