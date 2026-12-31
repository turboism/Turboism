package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection;
import dev.turboism.adapter.cubism.HostSnapshotSource.SdkDocumentObservation;
import dev.turboism.adapter.cubism.HostSnapshotSource.SdkRuntimeObservation;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.hostread.ProjectWorkspaceSnapshot;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * Session snapshot source selection seam: the source delegates to the wired live reader
 * on every query instead of serving a canned empty selection.
 */
class HostSessionSnapshotSourceTest {

    private final ProjectWorkspaceAdapter projectWorkspace = ProjectWorkspaceAdapter.Impl.safeMode();

    @Test
    void selectionIsEmptyWhenNoLiveReaderIsWired() {
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(projectWorkspace);

        assertEquals(HostSelection.empty(), source.selection());
    }

    @Test
    void selectionDelegatesToTheWiredLiveReader() {
        final HostSelection live =
                new HostSelection(List.of("WarpA", "MeshA"), Optional.empty(), Optional.empty(), Optional.empty());
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(projectWorkspace, () -> live);

        assertSame(live, source.selection());
    }

    @Test
    void selectionReflectsLiveReaderChangesAcrossQueries() {
        final HostSelection first =
                new HostSelection(List.of("WarpA"), Optional.empty(), Optional.empty(), Optional.empty());
        final HostSelection second =
                new HostSelection(List.of("MeshA"), Optional.empty(), Optional.empty(), Optional.empty());
        final HostSelection[] current = {first};
        final Supplier<HostSelection> reader = () -> current[0];
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(projectWorkspace, reader);

        assertSame(first, source.selection());
        final long before = source.versionOfSdkRuntime(source.observeSdkRuntime());
        current[0] = second;
        assertSame(second, source.selection());
        final long after = source.versionOfSdkDocument(source.observeSdkDocument());
        assertTrue(after > before);
        assertEquals(after, source.versionOfSdkRuntime(source.observeSdkRuntime()));
    }

    @Test
    void liveReaderFailurePropagatesInsteadOfMaskingAsEmpty() {
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(projectWorkspace, () -> {
            throw new IllegalStateException("live selection read failed");
        });

        assertThrows(IllegalStateException.class, source::selection);
        final MutableWorkspace workspace = new MutableWorkspace(Optional.empty(), Optional.empty());
        final HostSnapshotSource closed = HostSessionSnapshotSource.forSession(workspace, source::selection);
        assertTrue(closed.observeSdkDocument().selection().selectedObjectIds().isEmpty());
    }

    @Test
    void documentOnlyObservationTracksMonotonicTokenWithoutDisturbingProjectBaseline() {
        final DocumentSnapshot doc1 = modelDocument("doc-1", "model-1");
        final DocumentSnapshot doc2 = modelDocument("doc-2", "model-2");
        final ProjectSnapshot proj1 =
                new ProjectSnapshot("proj-1", "Project 1", Optional.empty(), List.of(doc1), List.of());
        final ProjectSnapshot proj2 =
                new ProjectSnapshot("proj-2", "Project 2", Optional.empty(), List.of(doc2), List.of());
        final MutableWorkspace workspace = new MutableWorkspace(Optional.of(proj1), Optional.of(doc1));
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace);

        // Full runtime observation establishes both project and document baselines.
        final SdkRuntimeObservation runtime1 = source.observeSdkRuntime();
        final long v1 = source.versionOfSdkRuntime(runtime1);
        assertEquals(1L, v1);
        assertEquals(1, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());

        // Document-only observation with unchanged document does not regress or bump token,
        // and calls only activeDocument().
        final SdkDocumentObservation docObs1 = source.observeSdkDocument();
        final long v2 = source.versionOfSdkDocument(docObs1);
        assertEquals(v1, v2, "unchanged document must not bump or regress token");
        assertEquals(1, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(1, workspace.activeDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());

        // Document change increments the shared monotonic token without touching project baseline.
        workspace.document = Optional.of(doc2);
        final SdkDocumentObservation docObs2 = source.observeSdkDocument();
        final long v3 = source.versionOfSdkDocument(docObs2);
        assertTrue(v3 > v2, "document change must increment shared monotonic token");
        assertEquals(1, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(2, workspace.activeDocumentCalls.get());

        // Subsequent runtime observation with the same project (proj1) and already-recorded doc2
        // sees lastProjectObservation intact and does not spuriously bump the token.
        final SdkRuntimeObservation runtimeSameProject = source.observeSdkRuntime();
        final long v4 = source.versionOfSdkRuntime(runtimeSameProject);
        assertEquals(v3, v4, "lastProjectObservation must remain intact across document-only reads");

        // Subsequent runtime observation with a new project (proj2) still detects the project change.
        workspace.project = Optional.of(proj2);
        final SdkRuntimeObservation runtimeNewProject = source.observeSdkRuntime();
        final long v5 = source.versionOfSdkRuntime(runtimeNewProject);
        assertTrue(v5 > v4, "project change after document-only reads must increment token");

        // Another document-only read with unchanged doc2 must not regress v5.
        final SdkDocumentObservation docObs3 = source.observeSdkDocument();
        final long v6 = source.versionOfSdkDocument(docObs3);
        assertEquals(v5, v6, "document-only read must not regress token issued by versionOfSdkRuntime()");
    }

    @Test
    void observeSdkSelectionReadsLiveSelectionWithoutTouchingProjectWorkspace() {
        final DocumentSnapshot doc = modelDocument("doc-1", "model-1");
        final ProjectSnapshot proj =
                new ProjectSnapshot("proj-1", "Project 1", Optional.empty(), List.of(doc), List.of());
        final MutableWorkspace workspace = new MutableWorkspace(Optional.of(proj), Optional.of(doc));
        final HostSelection first = new HostSelection(
                List.of("WarpA", "MeshA"), Optional.of("ParamAngleX"), Optional.of("MeshA"), Optional.of("WarpA"));
        final HostSelection second =
                new HostSelection(List.of("MeshB"), Optional.empty(), Optional.of("MeshB"), Optional.empty());
        final HostSelection[] current = {first};
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> current[0]);

        final SelectionSnapshot snapshot1 = source.observeSdkSelection();
        assertEquals(List.of("WarpA", "MeshA"), snapshot1.selectedObjectIds());
        assertEquals(Optional.of("ParamAngleX"), snapshot1.activeParameterId());
        assertEquals(Optional.of("MeshA"), snapshot1.activeArtMeshId());
        assertEquals(Optional.of("WarpA"), snapshot1.activeDeformerId());

        current[0] = second;
        final SelectionSnapshot snapshot2 = source.observeSdkSelection();
        assertEquals(List.of("MeshB"), snapshot2.selectedObjectIds());
        assertEquals(Optional.empty(), snapshot2.activeParameterId());
        assertEquals(Optional.of("MeshB"), snapshot2.activeArtMeshId());
        assertEquals(Optional.empty(), snapshot2.activeDeformerId());

        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());
    }

    @Test
    void observeSdkSelectionPropagatesLiveReaderFailureWithoutTouchingProjectWorkspace() {
        final MutableWorkspace workspace = new MutableWorkspace(Optional.empty(), Optional.empty());
        final HostSnapshotSource source = HostSessionSnapshotSource.forSession(workspace, () -> {
            throw new IllegalStateException("live selection read failed");
        });

        assertThrows(IllegalStateException.class, source::observeSdkSelection);
        assertEquals(0, workspace.activeProjectAndDocumentCalls.get());
        assertEquals(0, workspace.activeProjectCalls.get());
        assertEquals(0, workspace.activeDocumentCalls.get());
    }

    private static DocumentSnapshot modelDocument(final String documentId, final String modelId) {
        return new DocumentSnapshot(
                documentId,
                documentId,
                documentId + ".cmo3",
                Optional.empty(),
                Optional.of(new ModelSnapshot(modelId, modelId, List.of(), List.of(), List.of(), List.of())),
                DocumentKind.MODEL,
                Optional.empty(),
                Optional.empty());
    }

    private static final class MutableWorkspace implements ProjectWorkspaceAdapter {
        final AtomicInteger activeProjectCalls = new AtomicInteger();
        final AtomicInteger activeDocumentCalls = new AtomicInteger();
        final AtomicInteger activeProjectAndDocumentCalls = new AtomicInteger();
        volatile Optional<ProjectSnapshot> project;
        volatile Optional<DocumentSnapshot> document;

        MutableWorkspace(final Optional<ProjectSnapshot> project, final Optional<DocumentSnapshot> document) {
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
