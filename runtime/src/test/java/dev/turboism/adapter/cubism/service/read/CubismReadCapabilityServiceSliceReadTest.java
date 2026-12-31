package dev.turboism.adapter.cubism.service.read;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.adapter.cubism.CubismReadPermissionGate;
import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection;
import dev.turboism.adapter.cubism.workspace.ClipMaskReadAdapter;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.adapter.cubism.workspace.RenderStatusAdapter;
import dev.turboism.adapter.host.HostSessionSnapshotSource;
import dev.turboism.adapter.ui.ThemeStatusAdapterImpl;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.hostread.ProjectWorkspaceSnapshot;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CubismReadCapabilityServiceSliceReadTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-07-08T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void selectionUsesLightweightPathWithZeroProjectWorkspaceCalls() {
        final CountingProjectWorkspace workspace = workspaceWithSampleModel();
        final HostSelection liveSelection = new HostSelection(
                List.of("mesh-face", "param-angle-x"),
                Optional.of("param-angle-x"),
                Optional.of("mesh-face"),
                Optional.empty());
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> liveSelection);
        final CubismPermissionGate gate = gate(List.of(CubismFacadeImpl.MODEL_READ_PERMISSION), new ArrayList<>());
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate).build();
        final CubismReadCapabilityServiceImpl service = CubismReadCapabilityServiceTestSupport.withThemeAdapter(
                facade, M12ReadSnapshotSource.EMPTY, ThemeStatusAdapterImpl.safeMode(), gate);

        final SelectionSnapshot selection = service.selection();

        assertEquals(List.of("mesh-face", "param-angle-x"), selection.selectedObjectIds());
        assertEquals(Optional.of("param-angle-x"), selection.activeParameterId());
        assertEquals(Optional.of("mesh-face"), selection.activeArtMeshId());
        assertEquals(Optional.empty(), selection.activeDeformerId());
        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());
    }

    @Test
    void modelSliceAndActiveDocumentReadsUseSingleDocumentObservationWithoutProjectTraversal() {
        final CountingProjectWorkspace workspace = workspaceWithSampleModel();
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);
        final CubismPermissionGate gate = gate(List.of(CubismFacadeImpl.MODEL_READ_PERMISSION), new ArrayList<>());
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate).build();
        final CubismReadCapabilityServiceImpl service = CubismReadCapabilityServiceTestSupport.withThemeAdapter(
                facade, M12ReadSnapshotSource.EMPTY, ThemeStatusAdapterImpl.safeMode(), gate);

        final List<ParameterSnapshot> parameters = service.parameters();
        final List<ModelObjectSnapshot> modelObjects = service.modelObjects();
        final List<ArtMeshSnapshot> meshes = service.meshes();
        final List<DeformerSnapshot> deformers = service.deformers();

        assertEquals(1, parameters.size());
        assertEquals("param-angle-x", parameters.get(0).id());
        assertEquals(3, modelObjects.size());
        assertEquals(1, meshes.size());
        assertEquals("mesh-face", meshes.get(0).id());
        assertEquals(1, deformers.size());
        assertEquals("deformer-root", deformers.get(0).id());
        assertEquals("doc-1", facade.activeDocument().orElseThrow().documentId());
        assertEquals("model-1", facade.activeModel().orElseThrow().modelId());

        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(6, workspace.activeDocumentCalls.get());
    }

    @Test
    void sliceReadsFailClosedWhenNoActiveModelDocumentExists() {
        final DocumentSnapshot animationDoc = new DocumentSnapshot(
                "anim-1",
                "Anim",
                "animations/anim.can3",
                Optional.empty(),
                Optional.empty(),
                DocumentKind.ANIMATION_SCENE,
                Optional.empty(),
                Optional.empty());
        final CountingProjectWorkspace workspace = new CountingProjectWorkspace(
                Optional.of(
                        new ProjectSnapshot("proj-1", "Project", Optional.empty(), List.of(animationDoc), List.of())),
                Optional.of(animationDoc));
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);
        final CubismPermissionGate gate = gate(List.of(CubismFacadeImpl.MODEL_READ_PERMISSION), new ArrayList<>());
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate).build();
        final CubismReadCapabilityServiceImpl service = CubismReadCapabilityServiceTestSupport.withThemeAdapter(
                facade, M12ReadSnapshotSource.EMPTY, ThemeStatusAdapterImpl.safeMode(), gate);

        assertTrue(service.selection().selectedObjectIds().isEmpty());
        assertTrue(service.parameters().isEmpty());
        assertTrue(service.modelObjects().isEmpty());
        assertTrue(service.meshes().isEmpty());
        assertTrue(service.deformers().isEmpty());
        assertTrue(facade.activeModel().isEmpty());
        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
    }

    @Test
    void disabledScopeThrowsIllegalStateExceptionBeforeTouchingWorkspace() {
        final CountingProjectWorkspace workspace = workspaceWithSampleModel();
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);
        final CubismPermissionGate gate = gate(List.of(CubismFacadeImpl.MODEL_READ_PERMISSION), new ArrayList<>());
        final AtomicBoolean scopeActive = new AtomicBoolean(false);
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate)
                .activeScope(scopeActive::get)
                .build();
        final CubismReadCapabilityServiceImpl service = new CubismReadCapabilityServiceImpl(
                facade,
                M12ReadSnapshotSource.EMPTY,
                ThemeStatusAdapterImpl.safeMode(),
                RenderStatusAdapter.Impl.safeMode(),
                ProjectWorkspaceAdapter.Impl.safeMode(),
                ClipMaskReadAdapter.Impl.safeMode(),
                "plugin.slice.test",
                CubismReadPermissionGate.from(gate),
                scopeActive::get);

        assertThrows(IllegalStateException.class, service::selection);
        assertThrows(IllegalStateException.class, service::parameters);
        assertThrows(IllegalStateException.class, service::modelObjects);
        assertThrows(IllegalStateException.class, service::meshes);
        assertThrows(IllegalStateException.class, service::deformers);
        assertThrows(IllegalStateException.class, facade::activeDocument);
        assertThrows(IllegalStateException.class, facade::activeModel);
        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());
    }

    @Test
    void missingModelReadPermissionThrowsAndAuditsForAllFiveSliceMethods() {
        final CountingProjectWorkspace workspace = workspaceWithSampleModel();
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);
        final List<CubismFacadeAuditEvent> auditEvents = new ArrayList<>();
        final CubismPermissionGate gate = gate(List.of(CubismFacadeImpl.PROJECT_READ_PERMISSION), auditEvents);
        final CubismFacadeImpl facade = CubismFacadeImpl.builder(source, gate).build();
        final CubismReadCapabilityServiceImpl service = CubismReadCapabilityServiceTestSupport.withThemeAdapter(
                facade, M12ReadSnapshotSource.EMPTY, ThemeStatusAdapterImpl.safeMode(), gate);

        assertDenied(service::selection, auditEvents, "cubismRead.selection", "cubism.selection.read");
        assertDenied(service::parameters, auditEvents, "cubismRead.parameters", "cubism.parameter.read");
        assertDenied(service::modelObjects, auditEvents, "cubismRead.modelObjects", "cubism.model-tree.read");
        assertDenied(service::meshes, auditEvents, "cubismRead.meshes", "cubism.mesh.read");
        assertDenied(service::deformers, auditEvents, "cubismRead.deformers", "cubism.deformer.read");
        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());
    }

    @Test
    void runtimeAndActiveProjectPreserveFullSnapshotConsistencyAndRedaction() {
        final CountingProjectWorkspace workspace = workspaceWithSampleModel();
        final HostSelection liveSelection =
                new HostSelection(List.of("mesh-face"), Optional.empty(), Optional.empty(), Optional.empty());
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> liveSelection);
        final CubismPermissionGate fullGate = gate(
                List.of(CubismFacadeImpl.MODEL_READ_PERMISSION, CubismFacadeImpl.PROJECT_READ_PERMISSION),
                new ArrayList<>());
        final CubismFacadeImpl fullFacade =
                CubismFacadeImpl.builder(source, fullGate).build();

        final CubismRuntimeSnapshot runtime = fullFacade.runtime();
        assertEquals("proj-1", runtime.project().orElseThrow().projectId());
        assertEquals("doc-1", runtime.document().orElseThrow().documentId());
        assertEquals("model-1", runtime.model().orElseThrow().modelId());
        assertEquals(List.of("mesh-face"), runtime.selection().selectedObjectIds());
        assertEquals("proj-1", fullFacade.activeProject().orElseThrow().projectId());
        assertTrue(fullFacade.runtimeWithVersion().version() > 0L);

        final List<CubismFacadeAuditEvent> redactionAudits = new ArrayList<>();
        final CubismPermissionGate modelOnlyGate =
                gate(List.of(CubismFacadeImpl.MODEL_READ_PERMISSION), redactionAudits);
        final CubismFacadeImpl modelOnlyFacade =
                CubismFacadeImpl.builder(source, modelOnlyGate).build();
        final CubismRuntimeSnapshot redacted = modelOnlyFacade.runtime();
        assertTrue(redacted.project().isEmpty());
        assertEquals("doc-1", redacted.document().orElseThrow().documentId());
        assertEquals(1, redactionAudits.size());
        assertEquals(
                CubismFacadeImpl.PROJECT_READ_PERMISSION, redactionAudits.get(0).permissionId());
    }

    private static void assertDenied(
            final Runnable call,
            final List<CubismFacadeAuditEvent> auditEvents,
            final String expectedOperationId,
            final String expectedCapabilityId) {
        final CubismPermissionException error = assertThrows(CubismPermissionException.class, call::run);
        assertTrue(error.getMessage().contains(CubismFacadeImpl.MODEL_READ_PERMISSION));
        assertEquals(1, auditEvents.size());
        final CubismFacadeAuditEvent event = auditEvents.remove(0);
        assertEquals(CubismFacadeImpl.MODEL_READ_PERMISSION, event.permissionId());
        assertEquals(expectedOperationId, event.operationId());
        assertEquals(expectedCapabilityId, event.capabilityId());
    }

    private static CubismPermissionGate gate(
            final List<String> permissionIds, final List<CubismFacadeAuditEvent> auditEvents) {
        final List<PluginPermission> permissions =
                permissionIds.stream().map(Stubs::permission).toList();
        return new CubismPermissionGate("plugin.slice.test", permissions, auditEvents::add, FIXED_CLOCK);
    }

    private static CountingProjectWorkspace workspaceWithSampleModel() {
        final ParameterSnapshot param =
                new ParameterSnapshot("param-angle-x", "Angle X", 0.0, 0.0, -30.0, 30.0, true, true);
        final ArtMeshSnapshot mesh = new ArtMeshSnapshot("mesh-face", "Face Mesh", Optional.empty(), true, true);
        final DeformerSnapshot deformer = new DeformerSnapshot(
                "deformer-root", "Root", DeformerType.ROOT, Optional.empty(), List.of("mesh-face"));
        final List<ModelObjectSnapshot> objects = List.of(param, mesh, deformer);
        final ModelSnapshot model =
                new ModelSnapshot("model-1", "Model 1", objects, List.of(param), List.of(mesh), List.of(deformer));
        final DocumentSnapshot doc = new DocumentSnapshot(
                "doc-1",
                "Model 1",
                "models/model1.cmo3",
                Optional.empty(),
                Optional.of(model),
                DocumentKind.MODEL,
                Optional.empty(),
                Optional.empty());
        final ProjectSnapshot project =
                new ProjectSnapshot("proj-1", "Project 1", Optional.empty(), List.of(doc), List.of());
        return new CountingProjectWorkspace(Optional.of(project), Optional.of(doc));
    }

    private static final class CountingProjectWorkspace implements ProjectWorkspaceAdapter {
        final AtomicInteger activeProjectCalls = new AtomicInteger();
        final AtomicInteger activeDocumentCalls = new AtomicInteger();
        final AtomicInteger activeProjectAndDocumentCalls = new AtomicInteger();
        private final Optional<ProjectSnapshot> project;
        private final Optional<DocumentSnapshot> document;

        CountingProjectWorkspace(final Optional<ProjectSnapshot> project, final Optional<DocumentSnapshot> document) {
            this.project = project;
            this.document = document;
        }

        @Override
        public AdapterResult<Optional<ProjectSnapshot>> activeProject() {
            activeProjectCalls.incrementAndGet();
            return AdapterResult.available(project);
        }

        @Override
        public AdapterResult<Optional<DocumentSnapshot>> activeDocument() {
            activeDocumentCalls.incrementAndGet();
            return AdapterResult.available(document);
        }

        @Override
        public AdapterResult<ActiveProjectDocument> activeProjectAndDocument() {
            activeProjectAndDocumentCalls.incrementAndGet();
            return AdapterResult.available(new ActiveProjectDocument(project, document));
        }

        @Override
        public AdapterResult<Optional<WorkspaceSnapshot>> workspace() {
            return AdapterResult.available(Optional.empty());
        }

        @Override
        public AdapterResult<ProjectWorkspaceSnapshot> projectWorkspaceSnapshot() {
            return AdapterResult.unavailable(SafeModeDiagnostic.capabilityUnavailable(WORKSPACE_CAPABILITY_ID));
        }
    }
}
