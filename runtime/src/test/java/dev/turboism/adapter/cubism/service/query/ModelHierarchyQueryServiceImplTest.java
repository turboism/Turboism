package dev.turboism.adapter.cubism.service.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RecordingHostSnapshotSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ModelHierarchyQueryServiceImplTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-07-08T03:00:00Z"), ZoneOffset.UTC);

    private static final HostSnapshotSource.HostParameter PARAMETER =
            new HostSnapshotSource.HostParameter("param-angle-x", "Angle X", 0.0, 0.0, -30.0, 30.0, true, true);
    private static final HostSnapshotSource.HostArtMesh MESH =
            new HostSnapshotSource.HostArtMesh("mesh-face", "Face Mesh", Optional.empty(), true, true);

    @Test
    void currentHierarchyFindNodeAndChildrenOfReturnImmutableHierarchyWhenPermissionGranted()
            throws CubismServiceException {
        final RecordingHostSnapshotSource source = withModel();
        final ModelHierarchyQueryServiceImpl service = serviceWith(
                source,
                new ArrayList<>(),
                List.of(
                        permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(CubismFacadeImpl.MESH_READ_PERMISSION)));

        final ModelHierarchy hierarchy = service.currentHierarchy().orElseThrow();
        final Optional<HierarchyNode> deformer = service.findNode(new ModelObjectId("deformer-root"));
        final List<HierarchyNode> deformerChildren = service.childrenOf(new ModelObjectId("deformer-root"));

        assertEquals(new ModelObjectId("model-1"), hierarchy.rootNode().id());
        assertEquals(
                List.of(new ModelObjectId("param-angle-x"), new ModelObjectId("deformer-root")),
                hierarchy.rootNode().childIds());
        assertTrue(deformer.isPresent());
        assertEquals(HierarchyNode.Kind.DEFORMER, deformer.orElseThrow().kind());
        assertEquals(
                List.of(new ModelObjectId("mesh-face")),
                deformerChildren.stream().map(HierarchyNode::id).toList());
        assertThrows(
                UnsupportedOperationException.class, () -> hierarchy.nodes().add(deformer.orElseThrow()));
    }

    @Test
    void currentHierarchyUsesCachedHierarchyUntilSnapshotVersionChanges() throws CubismServiceException {
        final RecordingHostSnapshotSource source = withModel();
        final ModelHierarchyQueryServiceImpl service =
                serviceWith(source, new ArrayList<>(), List.of(permission(CubismFacadeImpl.MODEL_READ_PERMISSION)));

        final ModelHierarchy first = service.currentHierarchy().orElseThrow();
        source.setModel(model(List.of(new HostSnapshotSource.HostDeformer(
                "deformer-new", "New", DeformerType.WARP, Optional.empty(), List.of()))));
        final ModelHierarchy cached = service.currentHierarchy().orElseThrow();
        source.advanceInvalidationToken();
        final ModelHierarchy refreshed = service.currentHierarchy().orElseThrow();

        assertSame(first, cached);
        assertTrue(refreshed.findNode(new ModelObjectId("deformer-new")).isPresent());
    }

    @Test
    void noActiveModelReturnsEmptyHierarchyAndEmptyLookups() throws CubismServiceException {
        final ModelHierarchyQueryServiceImpl service = serviceWith(
                withoutModel(), new ArrayList<>(), List.of(permission(CubismFacadeImpl.MODEL_READ_PERMISSION)));

        assertTrue(service.currentHierarchy().isEmpty());
        assertTrue(service.findNode(new ModelObjectId("missing")).isEmpty());
        assertTrue(service.childrenOf(new ModelObjectId("missing")).isEmpty());
    }

    @Test
    void everyDeniedModelReadOperationRecordsItsOperationAndModelTreeCapability() {
        final List<CubismFacadeAuditEvent> auditEvents = new ArrayList<>();
        final ModelHierarchyQueryServiceImpl service = serviceWith(withModel(), auditEvents, List.of());

        assertDenied(
                service::currentHierarchy, auditEvents, ModelHierarchyQueryServiceImpl.CURRENT_HIERARCHY_OPERATION);
        assertDenied(
                () -> service.childrenOf(new ModelObjectId("model-1")),
                auditEvents,
                ModelHierarchyQueryServiceImpl.CHILDREN_OF_OPERATION);
        assertDenied(
                () -> service.findNode(new ModelObjectId("model-1")),
                auditEvents,
                ModelHierarchyQueryServiceImpl.FIND_NODE_OPERATION);
    }

    private static void assertDenied(
            final ThrowingHierarchyOperation operation,
            final List<CubismFacadeAuditEvent> auditEvents,
            final String expectedOperationId) {
        final CubismPermissionException error = assertThrows(CubismPermissionException.class, operation::run);

        assertTrue(error.getMessage().contains(CubismFacadeImpl.MODEL_READ_PERMISSION));
        assertEquals(1, auditEvents.size());
        final CubismFacadeAuditEvent event = auditEvents.remove(0);
        assertEquals(CubismFacadeImpl.MODEL_READ_PERMISSION, event.permissionId());
        assertEquals(expectedOperationId, event.operationId());
        assertEquals(ModelHierarchyQueryServiceImpl.MODEL_TREE_READ_CAPABILITY, event.capabilityId());
        assertEquals(FIXED_CLOCK.instant(), event.timestamp());
    }

    @FunctionalInterface
    private interface ThrowingHierarchyOperation {
        void run() throws CubismServiceException;
    }

    @Test
    void deniedMeshReadFiltersArtMeshNodesFromHierarchy() throws CubismServiceException {
        final RecordingHostSnapshotSource source = withModel();
        final ModelHierarchyQueryServiceImpl service =
                serviceWith(source, new ArrayList<>(), List.of(permission(CubismFacadeImpl.MODEL_READ_PERMISSION)));

        final ModelHierarchy hierarchy = service.currentHierarchy().orElseThrow();

        assertEquals(
                List.of(new ModelObjectId("param-angle-x"), new ModelObjectId("deformer-root")),
                hierarchy.rootNode().childIds());
        assertTrue(service.findNode(new ModelObjectId("mesh-face")).isEmpty());
        assertTrue(service.childrenOf(new ModelObjectId("deformer-root")).isEmpty());
    }

    @Test
    void parentedAndUnparentedArtMeshesResolveExpectedParentsAndRootChildren() throws CubismServiceException {
        final HostSnapshotSource.HostArtMesh parentedMesh =
                new HostSnapshotSource.HostArtMesh("mesh-parented", "Parented Mesh", Optional.empty(), true, true);
        final HostSnapshotSource.HostArtMesh unparentedMesh =
                new HostSnapshotSource.HostArtMesh("mesh-orphan", "Orphan Mesh", Optional.empty(), true, true);
        final RecordingHostSnapshotSource source = RecordingHostSnapshotSource.builder()
                .model(new HostSnapshotSource.HostModel(
                        "model-1",
                        "Model",
                        List.of(PARAMETER),
                        List.of(parentedMesh, unparentedMesh),
                        List.of(new HostSnapshotSource.HostDeformer(
                                "deformer-root",
                                "Root",
                                DeformerType.ROOT,
                                Optional.empty(),
                                List.of("mesh-parented")))))
                .hostPresent(true)
                .build();
        final ModelHierarchyQueryServiceImpl service = serviceWith(
                source,
                new ArrayList<>(),
                List.of(
                        permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(CubismFacadeImpl.MESH_READ_PERMISSION)));

        final ModelHierarchy hierarchy = service.currentHierarchy().orElseThrow();

        assertEquals(
                List.of(
                        new ModelObjectId("param-angle-x"),
                        new ModelObjectId("deformer-root"),
                        new ModelObjectId("mesh-orphan")),
                hierarchy.rootNode().childIds());
        assertEquals(
                Optional.of(new ModelObjectId("deformer-root")),
                service.findNode(new ModelObjectId("mesh-parented"))
                        .orElseThrow()
                        .parentId());
        assertEquals(
                Optional.of(new ModelObjectId("model-1")),
                service.findNode(new ModelObjectId("mesh-orphan")).orElseThrow().parentId());
        assertEquals(
                List.of(new ModelObjectId("mesh-parented")),
                service.childrenOf(new ModelObjectId("deformer-root")).stream()
                        .map(HierarchyNode::id)
                        .toList());
    }

    @Test
    void duplicateArtMeshChildReferencesAcrossDeformersKeepFirstParentByDeformerOrder() throws CubismServiceException {
        final HostSnapshotSource.HostArtMesh sharedMesh =
                new HostSnapshotSource.HostArtMesh("mesh-shared", "Shared Mesh", Optional.empty(), true, true);
        final RecordingHostSnapshotSource source = RecordingHostSnapshotSource.builder()
                .model(new HostSnapshotSource.HostModel(
                        "model-1",
                        "Model",
                        List.of(PARAMETER),
                        List.of(sharedMesh),
                        List.of(
                                new HostSnapshotSource.HostDeformer(
                                        "deformer-first",
                                        "First",
                                        DeformerType.WARP,
                                        Optional.empty(),
                                        List.of("mesh-shared")),
                                new HostSnapshotSource.HostDeformer(
                                        "deformer-second",
                                        "Second",
                                        DeformerType.WARP,
                                        Optional.empty(),
                                        List.of("mesh-shared")))))
                .hostPresent(true)
                .build();
        final ModelHierarchyQueryServiceImpl service = serviceWith(
                source,
                new ArrayList<>(),
                List.of(
                        permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(CubismFacadeImpl.MESH_READ_PERMISSION)));

        final ModelHierarchy hierarchy = service.currentHierarchy().orElseThrow();

        assertEquals(
                List.of(
                        new ModelObjectId("param-angle-x"),
                        new ModelObjectId("deformer-first"),
                        new ModelObjectId("deformer-second")),
                hierarchy.rootNode().childIds());
        assertEquals(
                Optional.of(new ModelObjectId("deformer-first")),
                service.findNode(new ModelObjectId("mesh-shared")).orElseThrow().parentId());
    }

    @Test
    void deniedMeshReadFiltersBothParentedAndUnparentedArtMeshes() throws CubismServiceException {
        final HostSnapshotSource.HostArtMesh parentedMesh =
                new HostSnapshotSource.HostArtMesh("mesh-parented", "Parented Mesh", Optional.empty(), true, true);
        final HostSnapshotSource.HostArtMesh unparentedMesh =
                new HostSnapshotSource.HostArtMesh("mesh-orphan", "Orphan Mesh", Optional.empty(), true, true);
        final RecordingHostSnapshotSource source = RecordingHostSnapshotSource.builder()
                .model(new HostSnapshotSource.HostModel(
                        "model-1",
                        "Model",
                        List.of(PARAMETER),
                        List.of(parentedMesh, unparentedMesh),
                        List.of(new HostSnapshotSource.HostDeformer(
                                "deformer-root",
                                "Root",
                                DeformerType.ROOT,
                                Optional.empty(),
                                List.of("mesh-parented")))))
                .hostPresent(true)
                .build();
        final ModelHierarchyQueryServiceImpl service =
                serviceWith(source, new ArrayList<>(), List.of(permission(CubismFacadeImpl.MODEL_READ_PERMISSION)));

        final ModelHierarchy hierarchy = service.currentHierarchy().orElseThrow();

        assertEquals(
                List.of(new ModelObjectId("param-angle-x"), new ModelObjectId("deformer-root")),
                hierarchy.rootNode().childIds());
        assertTrue(service.findNode(new ModelObjectId("mesh-parented")).isEmpty());
        assertTrue(service.findNode(new ModelObjectId("mesh-orphan")).isEmpty());
        assertTrue(service.childrenOf(new ModelObjectId("deformer-root")).isEmpty());
    }

    @Test
    void duplicateUnparentedArtMeshThrowsInvalidSnapshot() {
        final HostSnapshotSource.HostArtMesh duplicateMesh =
                new HostSnapshotSource.HostArtMesh("mesh-dup", "Dup Mesh", Optional.empty(), true, true);
        final RecordingHostSnapshotSource source = RecordingHostSnapshotSource.builder()
                .model(new HostSnapshotSource.HostModel(
                        "model-1", "Model", List.of(PARAMETER), List.of(duplicateMesh, duplicateMesh), List.of()))
                .hostPresent(true)
                .build();
        final ModelHierarchyQueryServiceImpl service = serviceWith(
                source,
                new ArrayList<>(),
                List.of(
                        permission(CubismFacadeImpl.MODEL_READ_PERMISSION),
                        permission(CubismFacadeImpl.MESH_READ_PERMISSION)));

        final CubismServiceException error = assertThrows(CubismServiceException.class, service::currentHierarchy);
        assertEquals(ServiceError.INVALID_SNAPSHOT, error.code());
    }

    private static ModelHierarchyQueryServiceImpl serviceWith(
            final HostSnapshotSource source,
            final List<CubismFacadeAuditEvent> auditEvents,
            final List<PluginPermission> permissions) {
        final CubismPermissionGate permissionGate =
                new CubismPermissionGate("plugin.demo", permissions, auditEvents::add, FIXED_CLOCK);
        return new ModelHierarchyQueryServiceImpl(
                CubismFacadeImpl.builder(source, permissionGate).build(), permissionGate);
    }

    private static PluginPermission permission(final String id) {
        return Stubs.permission(id);
    }

    private static RecordingHostSnapshotSource withModel() {
        return RecordingHostSnapshotSource.builder()
                .model(model(List.of(new HostSnapshotSource.HostDeformer(
                        "deformer-root", "Root", DeformerType.ROOT, Optional.empty(), List.of("mesh-face")))))
                .hostPresent(true)
                .build();
    }

    private static RecordingHostSnapshotSource withoutModel() {
        return RecordingHostSnapshotSource.builder().hostPresent(true).build();
    }

    private static HostSnapshotSource.HostModel model(final List<HostSnapshotSource.HostDeformer> deformers) {
        return new HostSnapshotSource.HostModel("model-1", "Model", List.of(PARAMETER), List.of(MESH), deformers);
    }
}
