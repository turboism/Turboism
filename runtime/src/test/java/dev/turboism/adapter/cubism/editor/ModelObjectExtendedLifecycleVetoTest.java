package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.object.EditorModelObjectBatchRenameLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Verifies extended {@link ModelObjectLifecycleEvent} and {@link ParameterStructureLifecycleEvent}
 * veto boundaries: {@code SET_ID} across all six model-object kinds, atomic batch veto for
 * {@code renameDeformers}/{@code replaceArtMeshClipMasks}/{@code shiftDrawOrders}, and
 * heterogeneous {@code renameObjects} batch veto + {@link PartNameEvent.Before} candidate rewrite.
 */
final class ModelObjectExtendedLifecycleVetoTest {

    @Test
    void setIdPublishesFourPhasesAndHonorsVetoAcrossAllSixModelObjectKinds() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.set-id.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean shouldVeto = new AtomicBoolean(true);
            final List<ModelObjectKind> kinds = List.of(
                    ModelObjectKind.ART_MESH,
                    ModelObjectKind.WARP_DEFORMER,
                    ModelObjectKind.PART,
                    ModelObjectKind.ART_PATH,
                    ModelObjectKind.ALIAS,
                    ModelObjectKind.GLUE);
            final CountDownLatch afterLatch = new CountDownLatch(kinds.size());

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (shouldVeto.get()) {
                    e.cancel("set-id-blocked-" + e.kind());
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelObjectLifecycleEvents events = new ModelObjectLifecycleEvents();
            events.attachEventBroker(broker);
            final AtomicInteger hostMutations = new AtomicInteger();

            // 1. Vetoed path across all 6 kinds -> 0 host mutations, 0 Before/On/After.
            for (final ModelObjectKind kind : kinds) {
                final ModelObjectReference ref = new ModelObjectReference(kind, kind.name() + "_1");
                final ModelObjectOperationException ex = assertThrows(
                        ModelObjectOperationException.class,
                        () -> EditorModelObjectLifecycleSupport.runSetId(
                                events, kind, ref, kind.name() + "_2", hostMutations::incrementAndGet));
                assertEquals(ModelObjectOperationException.Code.CONFLICT, ex.code());
            }
            assertEquals(0, hostMutations.get());
            assertEquals(kinds.size(), recorded.size());
            assertTrue(recorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));
            assertTrue(recorded.stream().allMatch(e -> e.operation() == ModelObjectLifecycleEvent.Operation.SET_ID));

            // 2. Allowed path across all 6 kinds -> 4 phases each.
            recorded.clear();
            shouldVeto.set(false);
            for (final ModelObjectKind kind : kinds) {
                final ModelObjectReference ref = new ModelObjectReference(kind, kind.name() + "_1");
                EditorModelObjectLifecycleSupport.runSetId(
                        events, kind, ref, kind.name() + "_2", hostMutations::incrementAndGet);
            }
            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(kinds.size(), hostMutations.get());
            assertEquals(
                    kinds.size(),
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    kinds.size(),
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(kinds.size(), afters.size());
            assertTrue(afters.stream().allMatch(ModelObjectLifecycleEvent.After::succeeded));
            assertTrue(afters.stream().allMatch(e -> e.operation() == ModelObjectLifecycleEvent.Operation.SET_ID));

            // 3. Active scope suppresses double publish.
            recorded.clear();
            events.runWithinActiveScope(() -> EditorModelObjectLifecycleSupport.runSetId(
                    events,
                    ModelObjectKind.ART_MESH,
                    new ModelObjectReference(ModelObjectKind.ART_MESH, "MeshA"),
                    "MeshB",
                    hostMutations::incrementAndGet));
            assertEquals(kinds.size() + 1, hostMutations.get());
            assertTrue(recorded.isEmpty());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void batchOperationsVetoAtomicallyOnSecondItemAndEmitSingleTransactionOnAllow() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.batch-ops.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<ModelObjectLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicReference<String> vetoTargetId = new AtomicReference<>("D2");
            final CountDownLatch afterLatch = new CountDownLatch(6);

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                final String targetToVeto = vetoTargetId.get();
                if (targetToVeto != null
                        && e.target().map(ModelObjectReference::id).orElse("").equals(targetToVeto)) {
                    e.cancel("blocked-" + targetToVeto);
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelObjectLifecycleEvents events = new ModelObjectLifecycleEvents();
            events.attachEventBroker(broker);
            final AtomicInteger hostTransactions = new AtomicInteger();

            final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> deformerRenames = List.of(
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.WARP_DEFORMER,
                            new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D1"),
                            Optional.of("WarpA")),
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ROTATION_DEFORMER,
                            new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "D2"),
                            Optional.of("RotB")));
            final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> clipMaskTargets = List.of(
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH,
                            new ModelObjectReference(ModelObjectKind.ART_MESH, "M1"),
                            Optional.empty()),
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH,
                            new ModelObjectReference(ModelObjectKind.ART_MESH, "M2"),
                            Optional.empty()));
            final List<EditorModelObjectLifecycleSupport.BatchTargetRequest> drawOrderTargets = List.of(
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH,
                            new ModelObjectReference(ModelObjectKind.ART_MESH, "M1"),
                            Optional.empty()),
                    new EditorModelObjectLifecycleSupport.BatchTargetRequest(
                            ModelObjectKind.ART_MESH,
                            new ModelObjectReference(ModelObjectKind.ART_MESH, "M2"),
                            Optional.empty()));

            // 1. Veto on 2nd item of each batch aborts atomically: 0 host mutations, 0 Before/On/After.
            vetoTargetId.set("D2");
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runRenameBatch(
                            events, deformerRenames, hostTransactions::incrementAndGet));
            vetoTargetId.set("M2");
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runReplaceClipMasks(
                            events, clipMaskTargets, hostTransactions::incrementAndGet));
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectLifecycleSupport.runShiftDrawOrders(
                            events, drawOrderTargets, hostTransactions::incrementAndGet));

            assertEquals(0, hostTransactions.get(), "vetoed batches must perform zero host transactions");
            assertEquals(6, recorded.size(), "each 2-item batch fires BeforeVeto for item 1 then item 2");
            assertTrue(recorded.stream().allMatch(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance));

            // 2. Allowed batches each execute host action ONCE and emit 4 phases per target.
            recorded.clear();
            vetoTargetId.set(null);
            EditorModelObjectLifecycleSupport.runRenameBatch(
                    events, deformerRenames, hostTransactions::incrementAndGet);
            EditorModelObjectLifecycleSupport.runReplaceClipMasks(
                    events, clipMaskTargets, hostTransactions::incrementAndGet);
            EditorModelObjectLifecycleSupport.runShiftDrawOrders(
                    events, drawOrderTargets, hostTransactions::incrementAndGet);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(3, hostTransactions.get(), "each allowed batch must run in a single transaction");
            assertEquals(
                    6,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    6,
                    recorded.stream()
                            .filter(ModelObjectLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelObjectLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelObjectLifecycleEvent.After.class::isInstance)
                    .map(ModelObjectLifecycleEvent.After.class::cast)
                    .toList();
            assertEquals(6, afters.size());
            assertTrue(afters.stream().allMatch(ModelObjectLifecycleEvent.After::succeeded));
            assertEquals(
                    List.of(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS,
                            ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS,
                            ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS,
                            ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS),
                    afters.stream()
                            .map(ModelObjectLifecycleEvent.After::operation)
                            .toList());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void heterogeneousRenameBatchSupportsAtomicVetoAndPartNameCandidateRewrite() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.heterogeneous-rename.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

            final List<Object> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoPart = new AtomicBoolean(false);
            final AtomicBoolean vetoModelObject = new AtomicBoolean(false);
            final AtomicBoolean vetoParameter = new AtomicBoolean(false);
            final AtomicReference<String> rewritePartName = new AtomicReference<>(null);
            final CountDownLatch allowedAfterLatch =
                    new CountDownLatch(5); // 3 ModelObject.After + 1 Param.After + 1 PartName.After

            bus.subscribe(PartNameEvent.Before.class, e -> {
                recorded.add(e);
                if (vetoPart.get()) {
                    e.cancel("part-vetoed");
                } else if (rewritePartName.get() != null) {
                    e.setName(rewritePartName.get());
                }
            });
            bus.subscribe(PartNameEvent.On.class, recorded::add);
            bus.subscribe(PartNameEvent.After.class, e -> {
                recorded.add(e);
                allowedAfterLatch.countDown();
            });

            bus.subscribe(ModelObjectLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (vetoModelObject.get()
                        && e.target().map(ModelObjectReference::id).orElse("").equals("Warp1")) {
                    e.cancel("deformer-vetoed");
                }
            });
            bus.subscribe(ModelObjectLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelObjectLifecycleEvent.After.class, e -> {
                recorded.add(e);
                allowedAfterLatch.countDown();
            });

            bus.subscribe(ParameterStructureLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (vetoParameter.get()) {
                    e.cancel("param-vetoed");
                }
            });
            bus.subscribe(ParameterStructureLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ParameterStructureLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ParameterStructureLifecycleEvent.After.class, e -> {
                recorded.add(e);
                allowedAfterLatch.countDown();
            });

            final ModelObjectLifecycleEvents modelEvents = new ModelObjectLifecycleEvents();
            modelEvents.attachEventBroker(broker);
            final ParameterStructureLifecycleEvents parameterEvents = new ParameterStructureLifecycleEvents();
            parameterEvents.attachEventBroker(broker);

            final List<EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem> items = List.of(
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.PART, "Part1", new Object(), "OldPart", "NewPart"),
                            ModelObjectKind.PART),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.DEFORMER, "Warp1", new Object(), "OldWarp", "NewWarp"),
                            ModelObjectKind.WARP_DEFORMER),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.ART_MESH, "Mesh1", new Object(), "OldMesh", "NewMesh"),
                            ModelObjectKind.ART_MESH),
                    new EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem(
                            new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    ObjectRename.Kind.PARAMETER, "Param1", new Object(), "OldParam", "NewParam"),
                            null));

            final AtomicInteger hostTransactions = new AtomicInteger();

            // 1. Veto via PartNameEvent.Before -> 0 host mutations, 0 post-veto events.
            vetoPart.set(true);
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                            modelEvents,
                            parameterEvents,
                            broker,
                            "Model1",
                            items,
                            ignored -> hostTransactions.incrementAndGet()));
            assertEquals(0, hostTransactions.get());
            assertTrue(recorded.stream()
                    .noneMatch(e -> e instanceof ModelObjectLifecycleEvent.Before
                            || e instanceof ModelObjectLifecycleEvent.On
                            || e instanceof ModelObjectLifecycleEvent.After
                            || e instanceof PartNameEvent.On
                            || e instanceof PartNameEvent.After
                            || e instanceof ParameterStructureLifecycleEvent.Before));

            // 2. Veto via ModelObjectLifecycleEvent.BeforeVeto on 2nd item (DEFORMER) -> 0 host mutations.
            recorded.clear();
            vetoPart.set(false);
            vetoModelObject.set(true);
            assertThrows(
                    ModelObjectOperationException.class,
                    () -> EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                            modelEvents,
                            parameterEvents,
                            broker,
                            "Model1",
                            items,
                            ignored -> hostTransactions.incrementAndGet()));
            assertEquals(0, hostTransactions.get());
            assertTrue(recorded.stream()
                    .noneMatch(e -> e instanceof ModelObjectLifecycleEvent.Before
                            || e instanceof ModelObjectLifecycleEvent.On
                            || e instanceof PartNameEvent.On));

            // 3. Veto via ParameterStructureLifecycleEvent.BeforeVeto on 4th item (PARAMETER) -> atomic abort.
            recorded.clear();
            vetoModelObject.set(false);
            vetoParameter.set(true);
            assertThrows(
                    ParameterStructureVetoedException.class,
                    () -> EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                            modelEvents,
                            parameterEvents,
                            broker,
                            "Model1",
                            items,
                            ignored -> hostTransactions.incrementAndGet()));
            assertEquals(0, hostTransactions.get());
            assertTrue(recorded.stream()
                    .noneMatch(e -> e instanceof ModelObjectLifecycleEvent.Before
                            || e instanceof ParameterStructureLifecycleEvent.Before
                            || e instanceof PartNameEvent.On));

            // 4. Allowed path with PartNameEvent.Before rewrite -> rewritten name propagates everywhere.
            recorded.clear();
            vetoParameter.set(false);
            rewritePartName.set("RewrittenPart");
            final AtomicReference<List<EditorObjectBatchRenameAccess.ObjectRenameTarget>> capturedTargets =
                    new AtomicReference<>();
            EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                    modelEvents, parameterEvents, broker, "Model1", items, targets -> {
                        hostTransactions.incrementAndGet();
                        capturedTargets.set(targets);
                    });

            assertTrue(allowedAfterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(1, hostTransactions.get(), "heterogeneous batch must execute in one host transaction");
            assertEquals("RewrittenPart", capturedTargets.get().get(0).replacementName());

            // Verify ModelObjectLifecycleEvent.BeforeVeto for Part1 saw the rewritten name.
            assertTrue(recorded.stream()
                    .filter(ModelObjectLifecycleEvent.BeforeVeto.class::isInstance)
                    .map(ModelObjectLifecycleEvent.BeforeVeto.class::cast)
                    .anyMatch(e -> e.kind() == ModelObjectKind.PART
                            && e.requestedName().equals(Optional.of("RewrittenPart"))));

            // Verify PartNameEvent.On & After saw the rewritten name.
            assertTrue(recorded.stream()
                    .filter(PartNameEvent.On.class::isInstance)
                    .map(PartNameEvent.On.class::cast)
                    .anyMatch(e -> "OldPart".equals(e.oldName()) && "RewrittenPart".equals(e.newName())));
            assertTrue(recorded.stream()
                    .filter(PartNameEvent.After.class::isInstance)
                    .map(PartNameEvent.After.class::cast)
                    .anyMatch(e -> "RewrittenPart".equals(e.finalName())));

            // Verify ParameterStructureLifecycleEvent.After fired with RENAME_PARAMETER for Param1.
            assertTrue(recorded.stream()
                    .filter(ParameterStructureLifecycleEvent.After.class::isInstance)
                    .map(ParameterStructureLifecycleEvent.After.class::cast)
                    .anyMatch(e -> e.operation() == ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER
                            && e.parameterIds().equals(List.of(new ParameterId("Param1")))
                            && e.succeeded()));
        } finally {
            scheduler.shutdown();
        }
    }
}
