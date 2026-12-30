package dev.turboism.plugin.commandpalette.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismServiceException;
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
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.test.plugin.FakePluginContext;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ModelEntityIndexTest {

    @Test
    void lazyBuildUsesSinglePassHierarchyAndCachesUntilInvalidatedOrCleared() {
        final AtomicInteger objectQueries = new AtomicInteger();
        final AtomicInteger hierarchyQueries = new AtomicInteger();
        final ModelObjectService objectService = new StubModelObjectService(() -> {
            objectQueries.incrementAndGet();
            return List.of(new ModelObjectDescriptor(
                    new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHair"), "Hair Front", Optional.empty()));
        });
        final HierarchyNode root = new HierarchyNode(
                new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
        final HierarchyNode artMeshNode = new HierarchyNode(
                new ModelObjectId("ArtMeshHair"),
                "Hair Front",
                HierarchyNode.Kind.ART_MESH,
                Optional.of(root.id()),
                List.of());
        final HierarchyNode deformerNode = new HierarchyNode(
                new ModelObjectId("D_Head"),
                "Head Warp",
                HierarchyNode.Kind.DEFORMER,
                Optional.of(root.id()),
                List.of());
        final HierarchyNode partNode = new HierarchyNode(
                new ModelObjectId("PartHead"), "Head Part", HierarchyNode.Kind.PART, Optional.of(root.id()), List.of());
        final HierarchyNode paramNode = new HierarchyNode(
                new ModelObjectId("ParamAngleX"),
                "Angle X",
                HierarchyNode.Kind.PARAMETER,
                Optional.of(root.id()),
                List.of());
        final ModelHierarchyQueryService hierarchyService = new StubHierarchyService(() -> {
            hierarchyQueries.incrementAndGet();
            return Optional.of(new ModelHierarchy(root, List.of(root, artMeshNode, deformerNode, partNode, paramNode)));
        });

        final FakePluginContext context = contextWith(objectService, hierarchyService);
        final ModelEntityIndex index = new ModelEntityIndex();

        // Zero host queries before first entries() call.
        assertEquals(0, objectQueries.get());
        assertEquals(0, hierarchyQueries.get());
        assertTrue(index.isDirty());

        // First call populates the cache in a single hierarchy pass without calling ModelObjectService.list().
        final List<CommandMatcher.Entry> first = index.entries(context);
        assertEquals(4, first.size());
        assertEquals(
                0, objectQueries.get(), "ModelObjectService.list() must not be called when hierarchy is available");
        assertEquals(1, hierarchyQueries.get());
        assertFalse(index.isDirty());
        assertTrue(first.stream()
                .anyMatch(e -> e.entityKind() == CommandMatcher.EntityKind.ART_MESH
                        && "Hair Front".equals(e.name())
                        && "ArtMesh".equals(e.shortcut())));
        assertTrue(first.stream()
                .anyMatch(e -> e.entityKind() == CommandMatcher.EntityKind.WARP_DEFORMER
                        && "Head Warp".equals(e.name())
                        && "Warp".equals(e.shortcut())));
        assertTrue(first.stream()
                .anyMatch(e -> e.entityKind() == CommandMatcher.EntityKind.PART
                        && "Head Part".equals(e.name())
                        && "Part".equals(e.shortcut())));
        assertTrue(first.stream()
                .anyMatch(e -> e.entityKind() == CommandMatcher.EntityKind.PARAMETER
                        && "Angle X".equals(e.name())
                        && "Param".equals(e.shortcut())));

        // Second call serves from cache with zero additional host queries.
        final List<CommandMatcher.Entry> second = index.entries(context);
        assertEquals(first, second);
        assertEquals(0, objectQueries.get());
        assertEquals(1, hierarchyQueries.get());

        // Invalidate forces lazy rebuild on next call (not eagerly).
        index.invalidate();
        assertTrue(index.isDirty());
        assertEquals(0, objectQueries.get());
        assertEquals(1, hierarchyQueries.get());

        index.entries(context);
        assertEquals(0, objectQueries.get());
        assertEquals(2, hierarchyQueries.get());
        assertFalse(index.isDirty());

        // Clear drops cached entries and marks dirty.
        index.clear();
        assertTrue(index.isDirty());
        assertEquals(0, objectQueries.get());
    }

    @Test
    void fallsBackToModelObjectServiceWhenHierarchyUnavailableOrThrowing() {
        final AtomicInteger objectQueries = new AtomicInteger();
        final ModelObjectService objectService = new StubModelObjectService(() -> {
            objectQueries.incrementAndGet();
            return List.of(
                    new ModelObjectDescriptor(
                            new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHair"),
                            "Hair Front",
                            Optional.empty()),
                    new ModelObjectDescriptor(
                            new ModelObjectReference(ModelObjectKind.ROTATION_DEFORMER, "R_Neck"),
                            "Neck Rotation",
                            Optional.empty()));
        });

        // Absent hierarchy service -> falls back to ModelObjectService.list().
        final ModelEntityIndex index = new ModelEntityIndex();
        final List<CommandMatcher.Entry> fromAbsent = index.entries(contextWith(objectService, null));
        assertEquals(2, fromAbsent.size());
        assertEquals(1, objectQueries.get());

        // Throwing hierarchy service -> falls back to ModelObjectService.list().
        final ModelHierarchyQueryService failingHierarchy = new StubHierarchyService(() -> {
            throw new CubismServiceException("cubism.query.unavailable", "unavailable");
        });
        index.invalidate();
        final List<CommandMatcher.Entry> fromThrowing = index.entries(contextWith(objectService, failingHierarchy));
        assertEquals(2, fromThrowing.size());
        assertEquals(2, objectQueries.get());
    }

    @Test
    void failsClosedWhenServicesAbsentOrThrowing() {
        final FakePluginContext emptyContext = contextWith(null, null);
        final ModelEntityIndex index = new ModelEntityIndex();
        assertTrue(index.entries(emptyContext).isEmpty());

        final ModelObjectService failingObjects = new StubModelObjectService(() -> {
            throw new IllegalStateException("no active document");
        });
        final ModelHierarchyQueryService failingHierarchy = new StubHierarchyService(() -> {
            throw new CubismServiceException("cubism.query.unavailable", "unavailable");
        });
        final FakePluginContext failingContext = contextWith(failingObjects, failingHierarchy);
        index.invalidate();
        assertTrue(index.entries(failingContext).isEmpty());
        assertFalse(index.hasActiveModel());
        assertEquals(CommandCatalog.ModelEntityStatus.NO_ACTIVE_MODEL, index.status());
    }

    @Test
    void distinguishesBlankActiveModelFromClosedDocumentAndResetsOnClear() {
        final HierarchyNode root = new HierarchyNode(
                new ModelObjectId("ModelRoot"), "Model", HierarchyNode.Kind.MODEL, Optional.empty(), List.of());
        final AtomicInteger objectQueries = new AtomicInteger();
        final AtomicInteger hierarchyQueries = new AtomicInteger();

        // Blank open model: hierarchy is present with no objects or parameters.
        final FakePluginContext blankModelContext = contextWith(
                new StubModelObjectService(() -> {
                    objectQueries.incrementAndGet();
                    return List.of();
                }),
                new StubHierarchyService(() -> {
                    hierarchyQueries.incrementAndGet();
                    return Optional.of(new ModelHierarchy(root, List.of(root)));
                }));
        final ModelEntityIndex index = new ModelEntityIndex();
        assertFalse(index.hasActiveModel());

        final CommandCatalog.ModelEntitySnapshot blankSnapshot = index.snapshot(blankModelContext);
        assertTrue(blankSnapshot.entries().isEmpty());
        assertTrue(blankSnapshot.hasActiveModel());
        assertTrue(index.hasActiveModel());
        assertEquals(CommandCatalog.ModelEntityStatus.AVAILABLE, index.status());
        assertEquals(0, objectQueries.get());
        assertEquals(1, hierarchyQueries.get());

        // Document close via clear() immediately resets active-model status without querying host services.
        index.clear();
        assertTrue(index.isDirty());
        assertFalse(index.hasActiveModel());
        assertEquals(CommandCatalog.ModelEntityStatus.NO_ACTIVE_MODEL, index.status());
        assertEquals(0, objectQueries.get());
        assertEquals(1, hierarchyQueries.get());

        // No active document: hierarchy is empty and object list is empty -> NO_ACTIVE_MODEL.
        final FakePluginContext closedModelContext =
                contextWith(new StubModelObjectService(List::of), new StubHierarchyService(Optional::empty));
        final CommandCatalog.ModelEntitySnapshot closedSnapshot = index.snapshot(closedModelContext);
        assertTrue(closedSnapshot.entries().isEmpty());
        assertFalse(closedSnapshot.hasActiveModel());
        assertFalse(index.hasActiveModel());
        assertEquals(CommandCatalog.ModelEntityStatus.NO_ACTIVE_MODEL, index.status());
    }

    private static FakePluginContext contextWith(
            final ModelObjectService objectService, final ModelHierarchyQueryService hierarchyService) {
        return new FakePluginContext(FakePluginContext.builder()) {
            @Override
            public PluginServiceDirectory services() {
                final PluginServices.Builder builder = PluginServices.builder();
                if (objectService != null) {
                    builder.supply(ModelObjectService.class, () -> objectService);
                }
                if (hierarchyService != null) {
                    builder.supply(ModelHierarchyQueryService.class, () -> hierarchyService);
                }
                return builder.fallback(PluginServices.of(this)).build();
            }
        };
    }

    private static final class StubModelObjectService implements ModelObjectService {
        private final java.util.function.Supplier<List<ModelObjectDescriptor>> supplier;

        StubModelObjectService(final java.util.function.Supplier<List<ModelObjectDescriptor>> supplier) {
            this.supplier = supplier;
        }

        @Override
        public List<ModelObjectDescriptor> list() {
            return supplier.get();
        }

        @Override
        public ModelObjectDescriptor rename(final ModelObjectReference target, final String name) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ModelObjectDescriptor reparent(
                final ModelObjectReference target, final ModelObjectReference parent, final int index) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ModelObjectDescriptor create(final ModelObjectCreateRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(final ModelObjectReference target, final ModelObjectDeletePolicy policy) {
            throw new UnsupportedOperationException();
        }
    }

    @FunctionalInterface
    private interface HierarchySupplier {
        Optional<ModelHierarchy> get() throws CubismServiceException;
    }

    private static final class StubHierarchyService implements ModelHierarchyQueryService {
        private final HierarchySupplier supplier;

        StubHierarchyService(final HierarchySupplier supplier) {
            this.supplier = supplier;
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
}
