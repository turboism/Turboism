package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.mesh.MeshBrush;
import dev.turboism.sdk.cubism.mesh.MeshEditor;
import dev.turboism.sdk.cubism.mesh.MeshTool;
import dev.turboism.sdk.cubism.mesh.SelectionMode;
import dev.turboism.sdk.cubism.mesh.VertexSelection;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JComponent;

/** Mesh activation wrapper over the shared runtime brush input/overlay route. */
final class RuntimeSelectionBrush implements MeshBrush {
    private final SelectionBrushRoute route;
    private final Runnable ownedResourcesCleanup;
    private final AtomicBoolean resourcesClosed = new AtomicBoolean();

    RuntimeSelectionBrush(final Host host) {
        this(host, null);
    }

    private RuntimeSelectionBrush(final Host host, final Runnable ownedResourcesCleanup) {
        this.route = new SelectionBrushRoute(host);
        this.ownedResourcesCleanup = ownedResourcesCleanup;
    }

    /**
     * Resolves the stroke mode a contributing tool declares for the exact press-time modifiers.
     *
     * <p>The runtime keeps no modifier policy of its own. A tool that declares nothing returns the
     * additive framework default, which preserves the behaviour of tools written before this
     * contract existed.</p>
     */
    static SelectionMode strokeModeFor(
            final MeshTool tool, final boolean shiftDown, final boolean controlDown, final boolean altDown) {
        final SelectionMode mode =
                Objects.requireNonNull(tool, "tool").strokeSelectionMode(shiftDown, controlDown, altDown);
        return mode == null ? SelectionMode.ADD : mode;
    }

    static RuntimeSelectionBrush production(
            final MeshEditor editor,
            final MeshToolCoordinator.ActivationLease lease,
            final Runnable deactivate,
            final MeshTool tool,
            final dev.turboism.permissions.PermissionChecker permissions) {
        Objects.requireNonNull(editor, "editor");
        Objects.requireNonNull(lease, "lease");
        Objects.requireNonNull(deactivate, "deactivate");
        lease.requireCurrent();
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(permissions, "permissions");
        if (!(lease.session() instanceof NativeMeshToolSession session)) {
            throw new IllegalStateException("selection brush requires an exact native mesh-tool session");
        }
        final VerifiedMemberResolver resolver = session.resolver();
        final Object rawComponent = session.identity().component();
        if (resolver == null || !(rawComponent instanceof JComponent component)) {
            throw new IllegalStateException("selection brush exact component or resolver is unavailable");
        }
        final GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver);
        boolean handedOff = false;
        try {
            final ProductionHost host =
                    new ProductionHost(editor, lease, deactivate, tool, permissions, session, component, handles);
            final RuntimeSelectionBrush brush = new RuntimeSelectionBrush(host, () -> {
                host.clearCaches();
                handles.close();
            });
            handedOff = true;
            return brush;
        } finally {
            if (!handedOff) {
                handles.close();
            }
        }
    }

    void install() {
        route.install();
    }

    @Override
    public int radiusPixels() {
        return route.radiusPixels();
    }

    @Override
    public void setRadiusPixels(int value) {
        route.setRadiusPixels(value);
    }

    @Override
    public void close() {
        try {
            route.close();
        } finally {
            if (ownedResourcesCleanup != null && resourcesClosed.compareAndSet(false, true)) {
                ownedResourcesCleanup.run();
            }
        }
    }

    JComponent overlayForTests() {
        return route.overlayForTests();
    }

    boolean previewVisibleForTests() {
        return route.previewVisibleForTests();
    }

    private static final class ProductionHost implements Host {
        private final MeshEditor editor;
        private final MeshToolCoordinator.ActivationLease lease;
        private final Runnable deactivate;
        private final MeshTool tool;
        private final dev.turboism.permissions.PermissionChecker permissions;
        private final NativeMeshToolSession session;
        private final JComponent component;
        private final GeneratedEditorMeshCallSites handles;
        private float[] strokeProjectedVertices;
        private NativeMeshControls.BoundsSnapshot cachedControlBounds;

        private ProductionHost(
                final MeshEditor editor,
                final MeshToolCoordinator.ActivationLease lease,
                final Runnable deactivate,
                final MeshTool tool,
                final dev.turboism.permissions.PermissionChecker permissions,
                final NativeMeshToolSession session,
                final JComponent component,
                final GeneratedEditorMeshCallSites handles) {
            this.editor = editor;
            this.lease = lease;
            this.deactivate = deactivate;
            this.tool = tool;
            this.permissions = permissions;
            this.session = session;
            this.component = component;
            this.handles = handles;
        }

        private void clearCaches() {
            strokeProjectedVertices = null;
            cachedControlBounds = null;
        }

        @Override
        public JComponent component() {
            lease.requireCurrent();
            return component;
        }

        @Override
        public boolean nativeControlAt(final int x, final int y) {
            lease.requireCurrent();
            NativeMeshControls.BoundsSnapshot snapshot = cachedControlBounds;
            if (snapshot == null) {
                snapshot =
                        NativeMeshControls.capture(handles, session.identity().modelingView());
                cachedControlBounds = snapshot;
            }
            return snapshot.contains(handles, x, y);
        }

        @Override
        public void invalidateNativeControls() {
            cachedControlBounds = null;
        }

        @Override
        public void beginStroke() {
            lease.requireCurrent();
            permissions.check(
                    dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                    "mesh.brush.vertex-positions");
            strokeProjectedVertices = NativeMeshVertexProjector.projectFlat(handles, session.identity());
        }

        @Override
        public void endStroke() {
            strokeProjectedVertices = null;
        }

        @Override
        public float[] projectedVerticesFlat() {
            lease.requireCurrent();
            if (strokeProjectedVertices == null) {
                throw new IllegalStateException("selection brush vertex snapshot is unavailable");
            }
            return strokeProjectedVertices;
        }

        @Override
        public List<Point2> projectedVertices() {
            final float[] flat = projectedVerticesFlat();
            final int vertexCount = flat.length / 2;
            if (vertexCount == 0) {
                return List.of();
            }
            final ArrayList<Point2> points = new ArrayList<>(vertexCount);
            for (int offset = 0; offset < flat.length; offset += 2) {
                points.add(new Point2(flat[offset], flat[offset + 1]));
            }
            return List.copyOf(points);
        }

        @Override
        public void commitSelection(final List<Integer> indices, final SelectionMode mode) {
            lease.requireCurrent();
            editor.select(new VertexSelection(indices), mode);
        }

        @Override
        public SelectionMode selectionMode(final boolean shiftDown, final boolean controlDown, final boolean altDown) {
            return strokeModeFor(tool, shiftDown, controlDown, altDown);
        }

        @Override
        public boolean revalidate() {
            return lease.revalidate();
        }

        @Override
        public void deactivate() {
            deactivate.run();
        }
    }

    interface Host extends SelectionBrushRoute.Host {}
}
