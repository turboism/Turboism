package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Reads native component-space button bounds without invoking native actions. */
public final class NativeMeshControls {
    private NativeMeshControls() {}

    /**
     * Opens an event-driven cache of native component-space button bounds backed by a single bound
     * handle table for the lifetime of a brush session.
     *
     * @param resolver the verified member resolver
     * @return an auto-closeable bounds cache
     */
    public static BoundsCache openCache(final VerifiedMemberResolver resolver) {
        return new BoundsCache(GeneratedEditorMeshCallSites.bind(Objects.requireNonNull(resolver, "resolver")));
    }

    /**
     * Tests verified, enabled native controls at the supplied canvas-component position.
     *
     * @param resolver the resolver
     * @param view the view
     * @param x the x-coordinate
     * @param y the y-coordinate
     * @return {@code true} if contains
     */
    public static boolean contains(final VerifiedMemberResolver resolver, final Object view, final int x, final int y) {
        try (GeneratedEditorMeshCallSites handles = GeneratedEditorMeshCallSites.bind(resolver)) {
            return contains(handles, view, x, y);
        }
    }

    static boolean contains(final GeneratedEditorMeshCallSites handles, final Object view, final int x, final int y) {
        final Object scene = Objects.requireNonNull(handles.viewSceneGraph().invoke(view), "native scene graph");
        final Object root =
                Objects.requireNonNull(handles.sceneGraphComponentObjects().invoke(scene), "native component objects");
        final Object entities = handles.entityTraverseAll().invoke(root);
        if (!(entities instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("native component traversal is unavailable");
        }
        final Object point = handles.vectorCreate().construct((float) x, (float) y);
        for (Object entity : iterable) {
            if (!isComponentButton(handles, entity)
                    || !Boolean.TRUE.equals(handles.entityEnabledInHierarchy().invoke(entity))) {
                continue;
            }
            final Object bounds =
                    Objects.requireNonNull(handles.guiButtonComponentBounds().invoke(entity), "native button bounds");
            // This is the same component-space hit test, including the native default tolerance,
            // used by both native button families. Bounds are re-read after every layout change.
            if (Boolean.TRUE.equals(handles.guiBoundsContains().invokeStatic(bounds, point, 0.0f, 2, null))) {
                return true;
            }
        }
        return false;
    }

    static BoundsSnapshot capture(final GeneratedEditorMeshCallSites handles, final Object view) {
        final Object scene = Objects.requireNonNull(handles.viewSceneGraph().invoke(view), "native scene graph");
        final Object root =
                Objects.requireNonNull(handles.sceneGraphComponentObjects().invoke(scene), "native component objects");
        final Object entities = handles.entityTraverseAll().invoke(root);
        if (!(entities instanceof Iterable<?> iterable)) {
            throw new IllegalStateException("native component traversal is unavailable");
        }
        final ArrayList<ButtonEntry> entries = new ArrayList<>();
        for (Object entity : iterable) {
            if (!isComponentButton(handles, entity)
                    || !Boolean.TRUE.equals(handles.entityEnabledInHierarchy().invoke(entity))) {
                continue;
            }
            final Object bounds =
                    Objects.requireNonNull(handles.guiButtonComponentBounds().invoke(entity), "native button bounds");
            entries.add(new ButtonEntry(entity, bounds));
        }
        return new BoundsSnapshot(List.copyOf(entries));
    }

    private static boolean isComponentButton(final GeneratedEditorMeshCallSites handles, final Object entity) {
        // Mesh-editor confirmation/cancel icons use a separate component-only hierarchy.
        return handles.guiIconButtonClass().isInstance(entity)
                || (handles.guiButtonClass().isInstance(entity)
                        && Boolean.TRUE.equals(handles.guiButtonOnComponent().invoke(entity)));
    }

    static final class BoundsSnapshot {
        private final List<ButtonEntry> entries;

        private BoundsSnapshot(final List<ButtonEntry> entries) {
            this.entries = entries;
        }

        boolean contains(final GeneratedEditorMeshCallSites handles, final int x, final int y) {
            if (entries.isEmpty()) {
                return false;
            }
            final Object point = handles.vectorCreate().construct((float) x, (float) y);
            for (int index = 0; index < entries.size(); index++) {
                final ButtonEntry entry = entries.get(index);
                if (Boolean.TRUE.equals(handles.guiBoundsContains().invokeStatic(entry.bounds(), point, 0.0f, 2, null))
                        && Boolean.TRUE.equals(
                                handles.entityEnabledInHierarchy().invoke(entry.entity()))) {
                    return true;
                }
            }
            return false;
        }

        int size() {
            return entries.size();
        }
    }

    /**
     * Event-driven cache of native component-space button bounds backed by one bound call-site table.
     *
     * <p>The cache captures the native scene graph lazily on first hit test and reuses the snapshot
     * across pointer events until {@link #invalidate()} is called on layout, hierarchy, or pointer
     * entry changes. Live {@code entityEnabledInHierarchy} checks remain active on every hit.</p>
     */
    public static final class BoundsCache implements AutoCloseable {
        private final GeneratedEditorMeshCallSites handles;
        private final AtomicBoolean closed = new AtomicBoolean();
        private BoundsSnapshot cachedSnapshot;
        private Object cachedView;

        private BoundsCache(final GeneratedEditorMeshCallSites handles) {
            this.handles = Objects.requireNonNull(handles, "handles");
        }

        /**
         * Tests verified, enabled native controls at the supplied canvas-component position using
         * the cached snapshot when available.
         *
         * @param view the native modeling view
         * @param x the x-coordinate in canvas-component pixels
         * @param y the y-coordinate in canvas-component pixels
         * @return {@code true} if an enabled native control contains the point
         */
        public boolean contains(final Object view, final int x, final int y) {
            if (closed.get()) {
                throw new IllegalStateException("native mesh control bounds cache is closed");
            }
            Objects.requireNonNull(view, "view");
            BoundsSnapshot snapshot = cachedSnapshot;
            if (snapshot == null || cachedView != view) {
                snapshot = NativeMeshControls.capture(handles, view);
                cachedView = view;
                cachedSnapshot = snapshot;
            }
            return snapshot.contains(handles, x, y);
        }

        /** Invalidates the cached bounds snapshot so the next query re-reads the native scene graph. */
        public void invalidate() {
            cachedSnapshot = null;
            cachedView = null;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                invalidate();
                handles.close();
            }
        }
    }

    private record ButtonEntry(Object entity, Object bounds) {}
}
