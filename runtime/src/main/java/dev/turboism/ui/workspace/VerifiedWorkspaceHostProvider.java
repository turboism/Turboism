package dev.turboism.ui.workspace;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.ui.workspace.WorkspaceId;
import dev.turboism.sdk.ui.workspace.WorkspaceOperationResult;
import dev.turboism.sdk.ui.workspace.WorkspaceStatus;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Workspace host provider admitted by exact-version data in {@link WorkspaceControlAdmission}
 * rather than by a version-bearing type name.
 */
public final class VerifiedWorkspaceHostProvider implements WorkspaceHostProvider, AutoCloseable {

    /** Catalog hook identity owned by the workspace-control UI seam. */
    public static final String RUNTIME_HOOK_ID = "workspace-control";

    private static final WorkspaceStatus WITHDRAWN_STATUS = new WorkspaceStatus(
            WorkspaceStatus.Availability.UNAVAILABLE,
            Optional.empty(),
            List.of(),
            Optional.of("workspace.host.unavailable"));

    private final VerifiedMemberResolver resolver;
    private final WorkspaceReflectionEngine engine;
    private final AtomicBoolean withdrawn = new AtomicBoolean();

    VerifiedWorkspaceHostProvider(final VerifiedMemberResolver resolver) {
        if (!WorkspaceControlAdmission.authorizes(resolver)) {
            throw new IllegalArgumentException("resolver is not admitted for exact Cubism workspace control");
        }
        this.resolver = resolver;
        this.engine = new WorkspaceReflectionEngine(resolver, this::withdraw);
    }

    @Override
    public WorkspaceStatus readStatus() {
        if (!isAuthorized()) {
            return WITHDRAWN_STATUS;
        }
        return engine.readStatus();
    }

    @Override
    public WorkspaceOperationResult.Outcome switchTo(WorkspaceId id) {
        if (!isAuthorized()) {
            return WorkspaceOperationResult.Outcome.FAILED;
        }
        return engine.switchTo(id);
    }

    @Override
    public WorkspaceOperationResult.Outcome updateDefault() {
        if (!isAuthorized()) {
            return WorkspaceOperationResult.Outcome.FAILED;
        }
        return engine.updateDefault();
    }

    @Override
    public WorkspaceOperationResult.Outcome resetToDefault() {
        if (!isAuthorized()) {
            return WorkspaceOperationResult.Outcome.FAILED;
        }
        return engine.resetToDefault();
    }

    @Override
    public void onUnavailable() {
        withdraw();
    }

    @Override
    public void close() {
        withdraw();
    }

    private boolean isAuthorized() {
        return !withdrawn.get() && WorkspaceControlAdmission.authorizes(resolver);
    }

    private void withdraw() {
        if (withdrawn.compareAndSet(false, true)) {
            resolver.disableCapabilitiesRequiringHook(RUNTIME_HOOK_ID);
        }
    }
}
