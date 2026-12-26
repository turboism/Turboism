package dev.turboism.adapter.cubism.editor.deformer;

import dev.turboism.sdk.cubism.skinning.SkinningService;

/** Runtime-internal provider exposing the session-bound Glue Skinning service. */
public interface RuntimeSkinningProvider {

    /**
     * Returns a stable service view bound to the active Editor session's authoring writer.
     *
     * @return session-bound skinning service
     */
    SkinningService skinningService();
}
