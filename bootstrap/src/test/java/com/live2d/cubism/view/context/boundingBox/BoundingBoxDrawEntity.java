package com.live2d.cubism.view.context.boundingBox;

import com.live2d.cubism.view.context.actionManager.N;
import com.live2d.cubism.view.context.guiEntity.GIconButtonEntity;
import com.live2d.graphics3d.sceneGraph.GSceneGraph;
import com.live2d.graphics3d.type.GVector2;
import java.util.List;

/**
 * Exact-owner fixture for the bounding-box overlay hook: one straight-line update method with
 * exactly three private static setup-helper calls.
 */
public final class BoundingBoxDrawEntity {

    /** Three native setup-helper calls, matching the reviewed update body. */
    public final void update(final Object first, final Object second) {
        update$setupButton(null, null, null, null, null, null);
        update$setupButton(null, null, null, null, null, null);
        update$setupButton(null, null, null, null, null, null);
    }

    private static final void update$setupButton(
            final N a,
            final ACBoundingBox b,
            final List<?> c,
            final GSceneGraph d,
            final GIconButtonEntity e,
            final GVector2 f) {}
}
