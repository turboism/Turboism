package dev.turboism.adapter.cubism.workspace;

import dev.turboism.adapter.ui.AdapterCallGuard;
import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.diagnostics.AdapterResult;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.hostread.ProjectWorkspaceSnapshot;
import java.util.Objects;
import java.util.Optional;

/**
 * Adapter seam for read-only project/workspace snapshots.
 * Used by toolbar, project-panel, and workspace consumers.
 */
public interface ProjectWorkspaceAdapter {

    /** Project capability id. */
    String PROJECT_CAPABILITY_ID = "cubism.project.read";
    /** Document capability id. */
    String DOCUMENT_CAPABILITY_ID = PROJECT_CAPABILITY_ID;
    /** Workspace capability id. */
    String WORKSPACE_CAPABILITY_ID = "cubism.workspace.read";
    /** Adapter slice id. */
    String ADAPTER_SLICE_ID = "adapter.project-workspace.readonly";

    /**
     * @return an available result carrying the active project (empty when none is open),
     *         or an unavailable result whose diagnostic explains the failed read; never null
     */
    AdapterResult<Optional<ProjectSnapshot>> activeProject();

    /**
     * @return an available result carrying the active document (empty when none is active),
     *         or an unavailable result whose diagnostic explains the failed read; never null
     */
    AdapterResult<Optional<DocumentSnapshot>> activeDocument();

    /**
     * Rejects tab changes when the host cannot confirm the active document.
     *
     * @param expectedId the expected id
     * @param targetId the target id
     * @param action the action
     * @return {@code true} if control model tab succeeds
     */
    default boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        return false;
    }

    /**
     * Returns active canvas overlay hints for the focused document.
     *
     * @return the active canvas hints
     */
    default java.util.List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        return java.util.List.of();
    }

    /**
     * Returns the active project identity without building a full project snapshot.
     *
     * <p>Connected implementations admit the same reviewed version and project-read capability
     * as {@link #activeProject()}; the default composes that full read and extracts the id.</p>
     *
     * @return an available result carrying the identity (empty when no project is open), or an
     *         unavailable result whose diagnostic explains the failed read; never null
     */
    default AdapterResult<Optional<String>> activeProjectId() {
        final AdapterResult<Optional<ProjectSnapshot>> project = activeProject();
        return new AdapterResult<>(
                project.value().map(value -> value.map(ProjectSnapshot::projectId)), project.diagnostic());
    }

    /**
     * @return an available result carrying the current workspace (empty when the host has
     *         none to report), or an unavailable result whose diagnostic explains the failed
     *         read; never null
     */
    AdapterResult<Optional<WorkspaceSnapshot>> workspace();

    /**
     * One ordered adapter admission for a coherent serialized project/workspace observation.
     *
     * @return the project workspace snapshot
     */
    AdapterResult<ProjectWorkspaceSnapshot> projectWorkspaceSnapshot();

    /**
     * One adapter call that observes the active project and the active document together.
     *
     * <p>The default composes the two individual reads; connected adapters pair them under one
     * admission so implementations that can resolve both from one host traversal do so. A half
     * that the host could not supply is empty while the other half still reports, matching the
     * per-call behaviour of {@link #activeProject()} and {@link #activeDocument()}.</p>
     *
     * @return the observed pair; never null
     */
    default AdapterResult<ActiveProjectDocument> activeProjectAndDocument() {
        final AdapterResult<Optional<ProjectSnapshot>> project = activeProject();
        final AdapterResult<Optional<DocumentSnapshot>> document = activeDocument();
        final Optional<SafeModeDiagnostic> diagnostic =
                project.diagnostic().isPresent() && document.diagnostic().isPresent()
                        ? project.diagnostic()
                        : Optional.empty();
        return new AdapterResult<>(
                Optional.of(new ActiveProjectDocument(
                        project.value().orElse(Optional.empty()),
                        document.value().orElse(Optional.empty()))),
                diagnostic);
    }

    /**
     * The raw host call surface this adapter guards.
     *
     * <p>Implementations talk to the real Editor; callers must go through
     * {@link ProjectWorkspaceAdapter} so the capability check is applied and host failures become
     * diagnostics instead of exceptions.</p>
     */
    interface HostOperations {
        /**
         * @return the host application version string reported in diagnostics
         */
        String hostVersion();

        /**
         * @return {@code true} when the bound contract admitted this host's project/workspace read surface
         */
        boolean supportsProjectWorkspaceRead();

        /**
         * @return the project currently open on the host; empty when none is open
         * @throws AdapterHostException when the host call fails with a known diagnostic
         */
        Optional<ProjectSnapshot> activeProject();

        /**
         * Returns the active project identity without traversing the project's documents.
         *
         * @return the active project identity, empty when no project is open
         */
        default Optional<String> activeProjectId() {
            return activeProject().map(ProjectSnapshot::projectId);
        }

        /**
         * @return the document currently active on the host; the default reports none,
         *         for hosts that cannot resolve the active document
         */
        default Optional<DocumentSnapshot> activeDocument() {
            return Optional.empty();
        }

        /**
         * Rejects tab changes when the host cannot confirm the active document.
         *
         * @param expectedId the expected id
         * @param targetId the target id
         * @param action the action
         * @return {@code true} if control model tab succeeds
         */
        default boolean controlModelTab(
                String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
            return false;
        }

        /**
         * Returns active canvas overlay hints for the focused document.
         *
         * @return the active canvas hints
         */
        default java.util.List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
            return java.util.List.of();
        }

        /**
         * One host traversal that observes the active project and document together.
         *
         * <p>The default performs the two individual reads; implementations that resolve both
         * from one controller traversal override it. A half that fails is empty while the other
         * half still reports.</p>
         *
         * @return the observed pair; never null
         */
        default ActiveProjectDocument activeProjectAndDocument() {
            return new ActiveProjectDocument(activeProject(), activeDocument());
        }

        /**
         * @return the workspace currently in effect on the host; empty when the host has
         *         none to report
         * @throws AdapterHostException when the host call fails with a known diagnostic
         */
        Optional<WorkspaceSnapshot> workspace();
    }

    /**
     * One paired observation of the active project and document.
     *
     * @param project the observed project, empty when none is active or the read failed
     * @param document the observed document, empty when none is active or the read failed
     */
    record ActiveProjectDocument(Optional<ProjectSnapshot> project, Optional<DocumentSnapshot> document) {
        /**
         * Creates a new {@code ActiveProjectDocument} instance.
         *
         * @param project the project
         * @param document the document
         */
        public ActiveProjectDocument {
            project = Objects.requireNonNull(project, "project");
            document = Objects.requireNonNull(document, "document");
        }
    }

    /**
     * Guarded implementation of {@link ProjectWorkspaceAdapter}.
     *
     * <p>Every read checks the reviewed host version and the corresponding capability before
     * issuing the data read — the gate itself already calls
     * {@link HostOperations#hostVersion()} and the capability probe, so admission gates the
     * data read, not all host access. {@link AdapterHostException} and unexpected runtime
     * failures become unavailable results.</p>
     */
    final class Impl implements ProjectWorkspaceAdapter {
        private final Optional<HostOperations> host;

        private Impl(final Optional<HostOperations> host) {
            this.host = Objects.requireNonNull(host, "host");
        }

        /**
         * An adapter that reads through the given host operations.
         *
         * <p>Calls are still guarded: the host version is checked and the capability probed before
         * any read, so a connected adapter can still answer unavailable.
         *
         * @param host the live host operations, non-null
         * @return an adapter bound to that host
         * @throws NullPointerException if {@code host} is null
         */
        public static ProjectWorkspaceAdapter connected(final HostOperations host) {
            return new Impl(Optional.of(Objects.requireNonNull(host, "host")));
        }

        /**
         * An adapter for when no host is attached.
         *
         * <p>Every read returns an unavailable result carrying a safe-mode diagnostic; nothing is
         * ever called on the project/workspace host.
         *
         * @return a host-free adapter that never fails
         */
        public static ProjectWorkspaceAdapter safeMode() {
            return new Impl(Optional.empty());
        }

        private static final String FAILURE_MESSAGE = "Host project/workspace adapter call failed safely.";

        @Override
        public AdapterResult<Optional<ProjectSnapshot>> activeProject() {
            return AdapterCallGuard.call(
                    host,
                    PROJECT_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    HostOperations::activeProject,
                    FAILURE_MESSAGE);
        }

        @Override
        public AdapterResult<Optional<DocumentSnapshot>> activeDocument() {
            return AdapterCallGuard.call(
                    host,
                    DOCUMENT_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    HostOperations::activeDocument,
                    FAILURE_MESSAGE);
        }

        @Override
        public boolean controlModelTab(
                String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
            return host.filter(HostOperations::supportsProjectWorkspaceRead)
                    .map(ops -> ops.controlModelTab(expectedId, targetId, action))
                    .orElse(false);
        }

        @Override
        public java.util.List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
            return host.filter(HostOperations::supportsProjectWorkspaceRead)
                    .map(HostOperations::activeCanvasHints)
                    .orElseGet(java.util.List::of);
        }

        @Override
        public AdapterResult<Optional<String>> activeProjectId() {
            return AdapterCallGuard.call(
                    host,
                    PROJECT_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    HostOperations::activeProjectId,
                    FAILURE_MESSAGE);
        }

        @Override
        public AdapterResult<Optional<WorkspaceSnapshot>> workspace() {
            return AdapterCallGuard.call(
                    host,
                    WORKSPACE_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    HostOperations::workspace,
                    FAILURE_MESSAGE);
        }

        @Override
        public AdapterResult<ActiveProjectDocument> activeProjectAndDocument() {
            return AdapterCallGuard.call(
                    host,
                    PROJECT_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    HostOperations::activeProjectAndDocument,
                    FAILURE_MESSAGE);
        }

        @Override
        public AdapterResult<ProjectWorkspaceSnapshot> projectWorkspaceSnapshot() {
            return AdapterCallGuard.call(
                    host,
                    PROJECT_CAPABILITY_ID,
                    HostOperations::supportsProjectWorkspaceRead,
                    operations -> new ProjectWorkspaceSnapshot(operations.activeProject(), operations.workspace()),
                    FAILURE_MESSAGE);
        }
    }
}
