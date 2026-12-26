package dev.turboism.adapter.cubism.editor.deformer;

import dev.turboism.sdk.cubism.deformpath.DeformPathService;

/** Runtime-internal provider exposing the session-bound Deform Path service. */
public interface RuntimeDeformPathProvider {

    /**
     * Returns a stable service view bound to the active Editor session's authoring writer.
     *
     * @return session-bound Deform Path service
     */
    DeformPathService deformPathService();
}
