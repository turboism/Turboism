package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.HostSnapshotSource;
import dev.turboism.adapter.cubism.workspace.ProjectWorkspaceAdapter;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectResourceSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Canonical Cubism facade snapshot source projected from the active host-session
 * project-workspace adapter. Every field of the adapter's immutable snapshots is
 * preserved verbatim; no live model traversal is performed here. The direct
 * model API remains {@code PluginContext.cubism().model()}.
 */
public final class HostSessionSnapshotSource implements HostSnapshotSource {

    private final ProjectWorkspaceAdapter projectWorkspace;
    private final Supplier<HostSelection> selectionReader;
    private final BooleanSupplier foregroundReader;
    private final Object invalidationLock = new Object();
    private Optional<ProjectSnapshot> lastProjectObservation = Optional.empty();
    private Optional<DocumentSnapshot> lastDocumentObservation = Optional.empty();
    private List<String> lastSelection = List.of();
    private long invalidationToken;

    private HostSessionSnapshotSource(
            final ProjectWorkspaceAdapter projectWorkspace,
            final Supplier<HostSelection> selectionReader,
            final BooleanSupplier foregroundReader) {
        this.projectWorkspace = Objects.requireNonNull(projectWorkspace, "projectWorkspace");
        this.selectionReader = Objects.requireNonNull(selectionReader, "selectionReader");
        this.foregroundReader = Objects.requireNonNull(foregroundReader, "foregroundReader");
    }

    /**
     * @param projectWorkspace adapter whose immutable project and document snapshots are projected;
     *     it is read on every query rather than cached, so the source follows the live workspace
     * @return a snapshot source for this session whose selection stays empty (no live reader wired)
     * @throws NullPointerException if {@code projectWorkspace} is null
     */
    public static HostSnapshotSource forSession(final ProjectWorkspaceAdapter projectWorkspace) {
        return new HostSessionSnapshotSource(projectWorkspace, HostSelection::empty, () -> false);
    }

    /**
     * @param projectWorkspace adapter whose immutable project and document snapshots are projected;
     *     it is read on every query rather than cached, so the source follows the live workspace
     * @param selectionReader live host selection read, invoked on every {@link #selection()} query;
     *     its failures propagate to the caller rather than being masked as an empty selection
     * @return a snapshot source for this session
     * @throws NullPointerException if any argument is null
     */
    public static HostSnapshotSource forSession(
            final ProjectWorkspaceAdapter projectWorkspace, final Supplier<HostSelection> selectionReader) {
        return new HostSessionSnapshotSource(projectWorkspace, selectionReader, () -> false);
    }

    /**
     * @param projectWorkspace adapter whose immutable project and document snapshots are projected
     * @param selectionReader live host selection read
     * @param foregroundReader live desktop foreground probe
     * @return a snapshot source for this session
     * @throws NullPointerException if any argument is null
     */
    public static HostSnapshotSource forSession(
            final ProjectWorkspaceAdapter projectWorkspace,
            final Supplier<HostSelection> selectionReader,
            final BooleanSupplier foregroundReader) {
        return new HostSessionSnapshotSource(projectWorkspace, selectionReader, foregroundReader);
    }

    @Override
    public Optional<HostProject> activeProject() {
        return available(projectWorkspace.activeProject()).map(this::project);
    }

    @Override
    public Optional<String> activeProjectId() {
        final AdapterResult<Optional<String>> result = projectWorkspace.activeProjectId();
        return result.isAvailable() ? result.value().orElse(Optional.empty()) : Optional.empty();
    }

    @Override
    public Optional<HostDocument> activeDocument() {
        return available(projectWorkspace.activeDocument()).map(this::document);
    }

    @Override
    public boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        return projectWorkspace.controlModelTab(expectedId, targetId, action);
    }

    @Override
    public java.util.List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        return projectWorkspace.activeCanvasHints();
    }

    @Override
    public boolean isForeground() {
        return foregroundReader.getAsBoolean();
    }

    @Override
    public Optional<HostModel> activeModel() {
        return activeDocument()
                .filter(document -> document.kind() == DocumentKind.MODEL)
                .flatMap(HostDocument::model);
    }

    @Override
    public HostSelection selection() {
        return selectionReader.get();
    }

    @Override
    public SelectionSnapshot observeSdkSelection() {
        final HostSelection selected = Objects.requireNonNull(selection(), "selection");
        return new SelectionSnapshot(
                selected.selectedObjectIds(),
                selected.activeParameterId(),
                selected.activeArtMeshId(),
                selected.activeDeformerId());
    }

    @Override
    public boolean isHostPresent() {
        final ProjectWorkspaceAdapter.ActiveProjectDocument pair = observedPair();
        return pair.project().isPresent() || pair.document().isPresent();
    }

    @Override
    public long invalidationToken() {
        final ProjectWorkspaceAdapter.ActiveProjectDocument pair = observedPair();
        synchronized (invalidationLock) {
            return tokenFor(pair.project(), pair.document(), lastSelection);
        }
    }

    @Override
    public SdkRuntimeObservation observeSdkRuntime() {
        // The adapter pair is already SDK snapshots; carry them verbatim so callers never pay
        // the intermediate Host* projection nor the SDK re-projection it feeds. The selection
        // comes from the verified selection read wired at construction.
        final ProjectWorkspaceAdapter.ActiveProjectDocument pair = observedPair();
        return new SdkRuntimeObservation(
                null,
                pair.project().orElse(null),
                pair.document().orElse(null),
                new dev.turboism.sdk.cubism.SelectionSnapshot(
                        selectionReader.get().selectedObjectIds(),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty()),
                new ObservationEvidence(pair.project(), pair.document()));
    }

    @Override
    public long versionOfSdkRuntime(final SdkRuntimeObservation observed) {
        Objects.requireNonNull(observed, "observed");
        if (observed.evidence() instanceof ObservationEvidence evidence) {
            return tokenFor(
                    evidence.project(),
                    evidence.document(),
                    observed.selection().selectedObjectIds());
        }
        if (observed.host() != null) {
            return versionOf(observed.host());
        }
        return invalidationToken();
    }

    @Override
    public SdkDocumentObservation observeSdkDocument() {
        final AdapterResult<Optional<DocumentSnapshot>> result = projectWorkspace.activeDocument();
        final Optional<DocumentSnapshot> document = available(result);
        final HostSelection selection =
                result.isAvailable() && document.isEmpty() ? HostSelection.empty() : selectionReader.get();
        return new SdkDocumentObservation(
                null,
                document.orElse(null),
                new dev.turboism.sdk.cubism.SelectionSnapshot(
                        selection.selectedObjectIds(),
                        selection.activeParameterId(),
                        selection.activeArtMeshId(),
                        selection.activeDeformerId()),
                new DocumentObservationEvidence(document));
    }

    @Override
    public long versionOfSdkDocument(final SdkDocumentObservation observed) {
        Objects.requireNonNull(observed, "observed");
        if (observed.evidence() instanceof DocumentObservationEvidence evidence) {
            return tokenForDocument(evidence.document(), observed.selection().selectedObjectIds());
        }
        if (observed.host() != null) {
            return versionOf(observed.host());
        }
        return invalidationToken();
    }

    @Override
    public Observation observe() {
        // One adapter traversal supplies the project, the document and the model; the unprojected
        // pair rides along as evidence so versionOf can compare exactly what was observed.
        final ProjectWorkspaceAdapter.ActiveProjectDocument pair = observedPair();
        final Optional<ProjectSnapshot> project = pair.project();
        final Optional<DocumentSnapshot> document = pair.document();
        final Optional<HostDocument> projected = document.map(this::document);
        final Optional<HostModel> model =
                projected.filter(active -> active.kind() == DocumentKind.MODEL).flatMap(HostDocument::model);
        return new Observation(
                project.map(this::project),
                projected,
                model,
                selectionReader.get(),
                new ObservationEvidence(project, document));
    }

    @Override
    public long versionOf(final Observation observation) {
        Objects.requireNonNull(observation, "observation");
        if (!(observation.evidence() instanceof ObservationEvidence evidence)) {
            // Foreign observation: fall back to the source's own fresh read.
            return invalidationToken();
        }
        return tokenFor(
                evidence.project(), evidence.document(), observation.selection().selectedObjectIds());
    }

    /** Selection changes need a new revision even when the host keeps the same document. */
    private long tokenFor(
            final Optional<ProjectSnapshot> project,
            final Optional<DocumentSnapshot> document,
            final List<String> selection) {
        synchronized (invalidationLock) {
            if (!project.equals(lastProjectObservation)
                    || !document.equals(lastDocumentObservation)
                    || !selection.equals(lastSelection)) {
                lastProjectObservation = project;
                lastDocumentObservation = document;
                lastSelection = selection;
                invalidationToken++;
            }
            return invalidationToken;
        }
    }

    /** Document reads preserve the project baseline without another host query. */
    private long tokenForDocument(final Optional<DocumentSnapshot> document, final List<String> selection) {
        synchronized (invalidationLock) {
            return tokenFor(lastProjectObservation, document, selection);
        }
    }

    /** The unprojected pair behind one observation, comparable with the recorded baseline. */
    private record ObservationEvidence(Optional<ProjectSnapshot> project, Optional<DocumentSnapshot> document) {}

    /** The unprojected document behind one document-only observation. */
    private record DocumentObservationEvidence(Optional<DocumentSnapshot> document) {}

    /** One adapter read of the project/document pair; unavailable flattens to two empty halves. */
    private ProjectWorkspaceAdapter.ActiveProjectDocument observedPair() {
        final AdapterResult<ProjectWorkspaceAdapter.ActiveProjectDocument> result =
                projectWorkspace.activeProjectAndDocument();
        return result.isAvailable()
                ? result.value().orElseThrow()
                : new ProjectWorkspaceAdapter.ActiveProjectDocument(Optional.empty(), Optional.empty());
    }

    private HostProject project(final ProjectSnapshot source) {
        return new HostProject(
                source.projectId(),
                source.name(),
                source.projectDirectory(),
                source.contents().stream().map(this::content).toList(),
                source.documents().stream().map(this::document).toList());
    }

    private HostProjectContent content(final ProjectContentSnapshot source) {
        return new HostProjectContent(
                source.contentId(),
                source.name(),
                source.kind(),
                source.filePath(),
                source.documentIds(),
                source.resources().stream().map(this::resource).toList());
    }

    private HostProjectResource resource(final ProjectResourceSnapshot source) {
        return new HostProjectResource(source.resourceId(), source.name(), source.kind(), source.relativePath());
    }

    private HostDocument document(final DocumentSnapshot source) {
        return new HostDocument(
                source.documentId(),
                source.name(),
                source.kind(),
                source.relativePath(),
                source.filePath(),
                source.contentId(),
                source.model().map(this::model),
                source.animation().map(this::animation));
    }

    private HostAnimation animation(final AnimationSnapshot source) {
        return new HostAnimation(
                source.animationId(),
                source.name(),
                source.filePath(),
                source.sceneDocumentIds(),
                source.activeSceneDocumentId());
    }

    private HostModel model(final ModelSnapshot source) {
        return new HostModel(
                source.modelId(),
                source.name(),
                source.parameters().stream().map(this::parameter).toList(),
                source.artMeshes().stream().map(this::artMesh).toList(),
                source.deformers().stream().map(this::deformer).toList());
    }

    private HostParameter parameter(final ParameterSnapshot source) {
        return new HostParameter(
                source.id(),
                source.name(),
                source.value(),
                source.defaultValue(),
                source.minValue(),
                source.maxValue(),
                source.visible(),
                source.editable());
    }

    private HostArtMesh artMesh(final ArtMeshSnapshot source) {
        return new HostArtMesh(source.id(), source.name(), source.textureId(), source.visible(), source.renderable());
    }

    private HostDeformer deformer(final DeformerSnapshot source) {
        return new HostDeformer(source.id(), source.name(), source.type(), source.parentId(), source.childIds());
    }

    private static <T> Optional<T> available(final AdapterResult<Optional<T>> result) {
        return result.isAvailable() ? result.value().orElse(Optional.empty()) : Optional.empty();
    }
}
