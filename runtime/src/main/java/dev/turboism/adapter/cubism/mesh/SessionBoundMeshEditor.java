package dev.turboism.adapter.cubism.mesh;

import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mesh.MeshEditor;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.mesh.VertexSelection;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.Objects;

/** Selection-only editor whose operations are guarded by one exact activation lease. */
final class SessionBoundMeshEditor implements MeshEditor {
    private static final String OP_MESH = "mesh.mesh";
    private static final String OP_SELECTION = "mesh.selection";
    private static final String OP_SELECT = "mesh.select";

    private final MeshToolCoordinator.ActivationLease lease;
    private final PermissionChecker permissions;
    private final SessionBoundDrawable drawable;

    SessionBoundMeshEditor(final MeshToolCoordinator.ActivationLease lease, final PermissionChecker permissions) {
        this.lease = Objects.requireNonNull(lease, "lease");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.drawable = new SessionBoundDrawable(this);
    }

    @Override
    public Drawable mesh() {
        requireDrawable(OP_MESH);
        return drawable;
    }

    @Override
    public VertexSelection selection() {
        requireRead(OP_SELECTION);
        return Objects.requireNonNull(currentSession().selection(), "session.selection()");
    }

    @Override
    public void select(final VertexSelection selection) {
        select(selection, SelectionMode.REPLACE);
    }

    @Override
    public void select(final VertexSelection selection, final SelectionMode mode) {
        lease.requireCurrent();
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_SELECT);
        currentSession().select(Objects.requireNonNull(selection, "selection"), Objects.requireNonNull(mode, "mode"));
    }

    Drawable requireDrawable(final String operation) {
        requireRead(operation);
        final Drawable target = currentSession().drawable();
        if (target == null) {
            throw new IllegalStateException("active mesh drawable is unavailable");
        }
        return target;
    }

    private MeshToolCoordinator.Session currentSession() {
        return lease.session();
    }

    private void requireRead(final String operation) {
        lease.requireCurrent();
        permissions.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, operation);
    }
}
