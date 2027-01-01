package dev.turboism.plugin.acp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.TaskCanceledException;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskFailure;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskOutcomeStatus;
import dev.turboism.sdk.task.TaskProgress;
import dev.turboism.sdk.task.TaskRunOutcome;
import dev.turboism.sdk.task.TaskRunOutcomeStatus;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.task.TaskSubmissionStatus;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

final class AcpModelEntityIndexTest {

    @Test
    void lazyBuildAggregatesHierarchyAndModelObjectsWithoutRedundantReadCapabilityAndCachesUntilInvalidated() {
        final AtomicInteger hierarchyCalls = new AtomicInteger();
        final AtomicInteger readCalls = new AtomicInteger();
        final AtomicInteger objectCalls = new AtomicInteger();

        final HierarchyNode root = new HierarchyNode(
                new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
        final HierarchyNode part = new HierarchyNode(
                new ModelObjectId("PartHead"), "Head", HierarchyNode.Kind.PART, Optional.of(root.id()), List.of());
        final HierarchyNode hairMesh = new HierarchyNode(
                new ModelObjectId("ArtMeshHair"),
                "Hair Front",
                HierarchyNode.Kind.ART_MESH,
                Optional.of(part.id()),
                List.of());
        final HierarchyNode rotDeformer = new HierarchyNode(
                new ModelObjectId("D_NeckRot"),
                "Neck Rotation",
                HierarchyNode.Kind.DEFORMER,
                Optional.of(part.id()),
                List.of());
        final HierarchyNode paramNode = new HierarchyNode(
                new ModelObjectId("ParamAngleX"),
                "Angle X",
                HierarchyNode.Kind.PARAMETER,
                Optional.of(root.id()),
                List.of());

        final ModelHierarchyQueryService hierarchyService = new StubHierarchyService(() -> {
            hierarchyCalls.incrementAndGet();
            return Optional.of(new ModelHierarchy(root, List.of(root, part, hairMesh, rotDeformer, paramNode)));
        });
        final CubismReadCapabilityService readService = stubReadService(
                () -> {
                    readCalls.incrementAndGet();
                    return List.of();
                },
                () -> {
                    readCalls.incrementAndGet();
                    return List.of();
                },
                () -> {
                    readCalls.incrementAndGet();
                    return List.of();
                });
        final ModelObjectService objectService = new StubModelObjectService(() -> {
            objectCalls.incrementAndGet();
            return List.of(
                    new ModelObjectDescriptor(
                            new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "D_NeckRot"),
                            "Neck Rotation",
                            Optional.of(new ModelObjectReference(ModelObjectKind.PART, "PartHead"))),
                    new ModelObjectDescriptor(
                            new ModelObjectReference(ModelObjectKind.WARP_DEFORMER, "D_HeadWarp"),
                            "Head Warp",
                            Optional.of(new ModelObjectReference(ModelObjectKind.PART, "PartHead"))),
                    new ModelObjectDescriptor(
                            new ModelObjectReference(ModelObjectKind.PART, "PartBody"), "Body", Optional.empty()));
        });

        final FakePluginContext context = contextWith(hierarchyService, readService, objectService, null);
        final AcpModelEntityIndex index = new AcpModelEntityIndex();

        assertTrue(index.isDirty());
        assertFalse(index.hasActiveModel());
        assertEquals(0, hierarchyCalls.get());
        assertEquals(0, readCalls.get());
        assertEquals(0, objectCalls.get());

        final AcpModelEntityIndex.ModelEntitySnapshot first = index.snapshot(context);
        assertTrue(first.hasActiveModel());
        assertFalse(index.isDirty());
        assertEquals(1, hierarchyCalls.get());
        assertEquals(
                0, readCalls.get(), "Read capability must be skipped when hierarchy/object services observe model");
        assertEquals(1, objectCalls.get());
        assertEquals(6, first.entities().size());

        final var hair = first.findById("ArtMeshHair").orElseThrow();
        assertEquals(AcpModelEntityIndex.EntityKind.ART_MESH, hair.kind());
        assertEquals("Hair Front", hair.name());
        assertEquals("Head", hair.parentSummary());

        final var neckRot = first.findById("D_NeckRot").orElseThrow();
        assertEquals(
                AcpModelEntityIndex.EntityKind.ROTATION_DEFORMER,
                neckRot.kind(),
                "ModelObjectService must refine generic hierarchy deformer kind to ROTATION_DEFORMER");
        assertEquals("Head", neckRot.parentSummary());

        final var headWarp = first.findById("D_HeadWarp").orElseThrow();
        assertEquals(AcpModelEntityIndex.EntityKind.WARP_DEFORMER, headWarp.kind());

        final var param = first.findById("ParamAngleX").orElseThrow();
        assertEquals(AcpModelEntityIndex.EntityKind.PARAMETER, param.kind());
        assertEquals("Angle X", param.name());

        assertTrue(first.findById("PartBody").isPresent());
        assertTrue(first.findById("PartHead").isPresent());

        // Cached second call performs zero additional host queries.
        final AcpModelEntityIndex.ModelEntitySnapshot second = index.snapshot(context);
        assertEquals(first, second);
        assertEquals(1, hierarchyCalls.get());
        assertEquals(0, readCalls.get());
        assertEquals(1, objectCalls.get());

        // Invalidate marks dirty without wiping cached entries until rebuild.
        index.invalidate();
        assertTrue(index.isDirty());
        assertEquals(6, index.cachedSnapshot().entities().size());

        // Clear wipes cached entries immediately and resets active-model status.
        index.clear();
        assertTrue(index.isDirty());
        assertFalse(index.hasActiveModel());
        assertTrue(index.cachedSnapshot().entities().isEmpty());
    }

    @Test
    void fallsBackToReadCapabilityWhenHierarchyAndModelObjectsAreUnavailable() {
        final AtomicInteger readCalls = new AtomicInteger();
        final CubismReadCapabilityService readService = stubReadService(
                () -> {
                    readCalls.incrementAndGet();
                    return List.of(new ArtMeshSnapshot("ArtMeshHair", "Hair Front", Optional.empty(), true, true));
                },
                () -> List.of(
                        new DeformerSnapshot(
                                "D_NeckRot",
                                "Neck Rotation",
                                DeformerType.ROTATION,
                                Optional.of("D_HeadWarp"),
                                List.of()),
                        new DeformerSnapshot(
                                "D_HeadWarp", "Head Warp", DeformerType.WARP, Optional.empty(), List.of())),
                () -> List.of(new ParameterSnapshot("ParamAngleX", "Angle X", -30.0, 30.0, 0.0, 0.0, false, false)));

        final FakePluginContext readOnlyContext = contextWith(null, readService, null, null);
        final AcpModelEntityIndex index = new AcpModelEntityIndex();

        final AcpModelEntityIndex.ModelEntitySnapshot snapshot = index.snapshot(readOnlyContext);
        assertTrue(snapshot.hasActiveModel());
        assertEquals(1, readCalls.get());
        assertEquals(4, snapshot.entities().size());
        assertEquals(
                AcpModelEntityIndex.EntityKind.ART_MESH,
                snapshot.findById("ArtMeshHair").orElseThrow().kind());
        assertEquals(
                AcpModelEntityIndex.EntityKind.ROTATION_DEFORMER,
                snapshot.findById("D_NeckRot").orElseThrow().kind());
        assertEquals("Head Warp", snapshot.findById("D_NeckRot").orElseThrow().parentSummary());
        assertEquals(
                AcpModelEntityIndex.EntityKind.WARP_DEFORMER,
                snapshot.findById("D_HeadWarp").orElseThrow().kind());
        assertEquals(
                AcpModelEntityIndex.EntityKind.PARAMETER,
                snapshot.findById("ParamAngleX").orElseThrow().kind());
    }

    @Test
    void failsClosedWhenNoActiveModelOrServicesThrow() {
        final ModelHierarchyQueryService emptyHierarchy = new StubHierarchyService(Optional::empty);
        final FakePluginContext noModelContext = contextWith(emptyHierarchy, null, null, null);
        final AcpModelEntityIndex index = new AcpModelEntityIndex();

        final AcpModelEntityIndex.ModelEntitySnapshot snapshot = index.snapshot(noModelContext);
        assertFalse(snapshot.hasActiveModel());
        assertTrue(snapshot.entities().isEmpty());
        assertFalse(index.isDirty());

        final ModelHierarchyQueryService failingHierarchy = new StubHierarchyService(() -> {
            throw new IllegalStateException("host unavailable");
        });
        final CubismReadCapabilityService failingRead = stubReadService(
                () -> {
                    throw new IllegalStateException("read unavailable");
                },
                List::of,
                List::of);
        final ModelObjectService failingObjects = new StubModelObjectService(() -> {
            throw new IllegalStateException("objects unavailable");
        });
        final FakePluginContext failingContext = contextWith(failingHierarchy, failingRead, failingObjects, null);
        index.invalidate();
        final AcpModelEntityIndex.ModelEntitySnapshot failed = index.snapshot(failingContext);
        assertFalse(failed.hasActiveModel());
        assertTrue(failed.entities().isEmpty());
    }

    @Test
    void refreshAsyncUsesSingleFlightAndDiscardsStaleGenerationResults() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger submitted = new AtomicInteger();
        final AtomicInteger callbacks = new AtomicInteger();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final ModelHierarchyQueryService blockingHierarchy = new StubHierarchyService(() -> {
                entered.countDown();
                try {
                    if (!release.await(2, TimeUnit.SECONDS)) {
                        throw new AssertionError("blocking hierarchy timed out");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                final HierarchyNode root = new HierarchyNode(
                        new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
                final HierarchyNode mesh = new HierarchyNode(
                        new ModelObjectId("ArtMeshStale"),
                        "Stale Mesh",
                        HierarchyNode.Kind.ART_MESH,
                        Optional.of(root.id()),
                        List.of());
                return Optional.of(new ModelHierarchy(root, List.of(root, mesh)));
            });
            final RecordingScheduler scheduler = new RecordingScheduler(executor, submitted);
            final FakePluginContext context = contextWith(blockingHierarchy, null, null, scheduler);
            final AcpModelEntityIndex index = new AcpModelEntityIndex();

            assertTrue(index.refreshAsync(context, callbacks::incrementAndGet));
            assertTrue(entered.await(2, TimeUnit.SECONDS));

            // Second concurrent request coalesces onto the single in-flight task.
            assertTrue(index.refreshAsync(context, callbacks::incrementAndGet));
            assertEquals(1, submitted.get());

            // Invalidate while the first refresh is in flight; its result must be discarded.
            index.clear();
            release.countDown();
            scheduler.awaitCompletion();

            assertTrue(index.isDirty(), "stale async result must not clear dirty flag");
            assertTrue(index.cachedSnapshot().entities().isEmpty(), "stale async result must be discarded");
            assertEquals(0, callbacks.get(), "stale async result must not invoke onRefreshed callback");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void refreshAsyncCommitsFreshSnapshotAndInvokesCallback() throws Exception {
        final AtomicInteger submitted = new AtomicInteger();
        final CountDownLatch refreshed = new CountDownLatch(1);
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final HierarchyNode root = new HierarchyNode(
                    new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
            final HierarchyNode mesh = new HierarchyNode(
                    new ModelObjectId("ArtMeshEyeL"),
                    "Left Eye",
                    HierarchyNode.Kind.ART_MESH,
                    Optional.of(root.id()),
                    List.of());
            final ModelHierarchyQueryService hierarchy =
                    new StubHierarchyService(() -> Optional.of(new ModelHierarchy(root, List.of(root, mesh))));
            final RecordingScheduler scheduler = new RecordingScheduler(executor, submitted);
            final FakePluginContext context = contextWith(hierarchy, null, null, scheduler);
            final AcpModelEntityIndex index = new AcpModelEntityIndex();

            assertTrue(index.refreshAsync(context, refreshed::countDown));
            assertTrue(refreshed.await(2, TimeUnit.SECONDS));
            assertFalse(index.isDirty());
            assertTrue(index.hasActiveModel());
            assertEquals(1, index.cachedSnapshot().entities().size());
            assertEquals("ArtMeshEyeL", index.cachedSnapshot().entities().get(0).id());

            // Clean index does not submit another task.
            assertFalse(index.refreshAsync(context, () -> {}));
            assertEquals(1, submitted.get());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void snapshotFindByIdPreservesFirstHitSemanticsHandlesNullAndScalesToLargeEntitySets() {
        final AcpModelEntityIndex.ModelEntity firstDup = new AcpModelEntityIndex.ModelEntity(
                "DupId", "First Hair", AcpModelEntityIndex.EntityKind.ART_MESH, "PartHead");
        final AcpModelEntityIndex.ModelEntity secondDup = new AcpModelEntityIndex.ModelEntity(
                "DupId", "Second Hair", AcpModelEntityIndex.EntityKind.PARAMETER, "PartBody");
        final AcpModelEntityIndex.ModelEntitySnapshot dupSnapshot = new AcpModelEntityIndex.ModelEntitySnapshot(
                List.of(firstDup, secondDup), AcpModelEntityIndex.ModelEntityStatus.AVAILABLE);

        assertEquals(Optional.of(firstDup), dupSnapshot.findById("DupId"));
        assertEquals(Optional.empty(), dupSnapshot.findById(null));
        assertEquals(Optional.empty(), dupSnapshot.findById("   "));
        assertEquals(Optional.empty(), dupSnapshot.findById("MissingId"));

        final AcpModelEntityIndex.ModelEntitySnapshot nullEntities = new AcpModelEntityIndex.ModelEntitySnapshot(
                null, AcpModelEntityIndex.ModelEntityStatus.NO_ACTIVE_MODEL);
        assertEquals(AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL, nullEntities);
        assertEquals(AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL.hashCode(), nullEntities.hashCode());
        assertEquals(AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL.toString(), nullEntities.toString());
        assertEquals(Optional.empty(), nullEntities.findById("DupId"));

        final var largeEntities = new java.util.ArrayList<AcpModelEntityIndex.ModelEntity>(4_000);
        for (int i = 0; i < 4_000; i++) {
            largeEntities.add(new AcpModelEntityIndex.ModelEntity(
                    "Entity_" + i,
                    "Display " + i,
                    i % 2 == 0 ? AcpModelEntityIndex.EntityKind.ART_MESH : AcpModelEntityIndex.EntityKind.PARAMETER,
                    "Part_" + (i / 100)));
        }
        final AcpModelEntityIndex.ModelEntitySnapshot largeSnapshot = new AcpModelEntityIndex.ModelEntitySnapshot(
                largeEntities, AcpModelEntityIndex.ModelEntityStatus.AVAILABLE);
        assertEquals(4_000, largeSnapshot.entities().size());
        assertEquals(
                "Display 0", largeSnapshot.findById("Entity_0").orElseThrow().name());
        assertEquals(
                "Display 1999",
                largeSnapshot.findById("Entity_1999").orElseThrow().name());
        assertEquals(
                "Display 3999",
                largeSnapshot.findById("Entity_3999").orElseThrow().name());
        assertEquals(Optional.empty(), largeSnapshot.findById("Entity_4000"));
    }

    private static FakePluginContext contextWith(
            final ModelHierarchyQueryService hierarchyService,
            final CubismReadCapabilityService readService,
            final ModelObjectService objectService,
            final PluginTaskScheduler scheduler) {
        final PluginServices.Builder services = PluginServices.builder();
        if (hierarchyService != null) {
            services.install(ModelHierarchyQueryService.class, hierarchyService);
        }
        if (readService != null) {
            services.install(CubismReadCapabilityService.class, readService);
        }
        if (objectService != null) {
            services.install(ModelObjectService.class, objectService);
        }
        final PluginServiceDirectory directory = services.build();
        return new FakePluginContext() {
            @Override
            public PluginServiceDirectory services() {
                return directory;
            }

            @Override
            public PluginTaskScheduler tasks() {
                return scheduler;
            }
        };
    }

    private static CubismReadCapabilityService stubReadService(
            final Supplier<List<ArtMeshSnapshot>> artMeshes,
            final Supplier<List<DeformerSnapshot>> deformers,
            final Supplier<List<ParameterSnapshot>> parameters) {
        return (CubismReadCapabilityService) Proxy.newProxyInstance(
                CubismReadCapabilityService.class.getClassLoader(),
                new Class<?>[] {CubismReadCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAvailable" -> true;
                    case "meshes" -> artMeshes.get();
                    case "deformers" -> deformers.get();
                    case "parameters" -> parameters.get();
                    case "selection" ->
                        new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty());
                    default -> Optional.empty();
                });
    }

    private record StubHierarchyService(Supplier<Optional<ModelHierarchy>> supplier)
            implements ModelHierarchyQueryService {
        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Optional<ModelHierarchy> currentHierarchy() throws CubismServiceException {
            return supplier.get();
        }

        @Override
        public List<HierarchyNode> childrenOf(final ModelObjectId id) {
            return List.of();
        }

        @Override
        public Optional<HierarchyNode> findNode(final ModelObjectId id) {
            return Optional.empty();
        }
    }

    private record StubModelObjectService(Supplier<List<ModelObjectDescriptor>> supplier)
            implements ModelObjectService {
        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public List<ModelObjectDescriptor> list() {
            return supplier.get();
        }

        @Override
        public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ModelObjectDescriptor rename(final ModelObjectReference reference, final String newName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ModelObjectDescriptor reparent(
                final ModelObjectReference target, final ModelObjectReference parent, final int index) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(final ModelObjectReference reference, final ModelObjectDeletePolicy policy) {
            throw new UnsupportedOperationException();
        }
    }

    private static final class RecordingScheduler implements PluginTaskScheduler {
        private final ExecutorService executor;
        private final AtomicInteger submitted;
        private final AtomicReference<CompletableFuture<TaskOutcome>> lastTask = new AtomicReference<>();

        private RecordingScheduler(final ExecutorService executor, final AtomicInteger submitted) {
            this.executor = executor;
            this.submitted = submitted;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            submitted.incrementAndGet();
            final AtomicBoolean cancelled = new AtomicBoolean();
            final CompletableFuture<TaskOutcome> completion = new CompletableFuture<>();
            lastTask.set(completion);
            executor.submit(() -> {
                try {
                    request.action().run(new CancellationToken() {
                        @Override
                        public boolean isCancellationRequested() {
                            return cancelled.get();
                        }

                        @Override
                        public void checkCanceled() {
                            if (cancelled.get()) {
                                throw new TaskCanceledException("cancelled");
                            }
                        }
                    });
                    final TaskRunOutcome runOutcome =
                            new TaskRunOutcome(1, TaskRunOutcomeStatus.SUCCEEDED, Optional.empty());
                    completion.complete(new TaskOutcome(
                            request.id(), TaskOutcomeStatus.SUCCEEDED, 1, Optional.of(runOutcome), Optional.empty()));
                } catch (Exception failure) {
                    final TaskFailure detail = new TaskFailure("TEST_FAILURE", String.valueOf(failure.getMessage()));
                    final TaskRunOutcome runOutcome =
                            new TaskRunOutcome(1, TaskRunOutcomeStatus.FAILED, Optional.of(detail));
                    completion.complete(new TaskOutcome(
                            request.id(), TaskOutcomeStatus.FAILED, 1, Optional.of(runOutcome), Optional.of(detail)));
                }
            });
            final TaskHandle handle = new TaskHandle() {
                @Override
                public TaskId id() {
                    return request.id();
                }

                @Override
                public TaskProgress progress() {
                    return new TaskProgress(0, Optional.empty());
                }

                @Override
                public boolean cancel() {
                    return cancelled.compareAndSet(false, true);
                }

                @Override
                public CompletionStage<TaskOutcome> completion() {
                    return completion;
                }

                @Override
                public void close() {}
            };
            return new TaskSubmission(TaskSubmissionStatus.ACCEPTED, handle, Optional.empty());
        }

        @Override
        @Deprecated
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            throw new UnsupportedOperationException("fixed-delay tasks must never be used by AcpModelEntityIndex");
        }

        void awaitCompletion() throws Exception {
            final CompletableFuture<?> future = lastTask.get();
            if (future != null) {
                future.get(2, TimeUnit.SECONDS);
            }
        }
    }
}
