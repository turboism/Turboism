package dev.turboism.adapter.cubism.mesh;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;

/** Reads native component-space button bounds without invoking native actions. */
public final class NativeMeshControls {
    private NativeMeshControls() {}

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

    private static boolean isComponentButton(final GeneratedEditorMeshCallSites handles, final Object entity) {
        // Mesh-editor confirmation/cancel icons use a separate component-only hierarchy.
        return handles.guiIconButtonClass().isInstance(entity)
                || (handles.guiButtonClass().isInstance(entity)
                        && Boolean.TRUE.equals(handles.guiButtonOnComponent().invoke(entity)));
    }
}
