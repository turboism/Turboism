package com.live2d.cubism.view.context.action;

import com.live2d.cubism.view.palette.tool.toolMode.deformBrush.DeformBrushSetting;
import dev.turboism.adapter.cubism.warpalt.NativeWarpAltMirrorBridge;

/** Test stub for a Cubism modeling action carrying a {@link DeformBrushSetting} field. */
public final class DeformBrushActionStub {
    @SuppressWarnings("unused")
    private final DeformBrushSetting setting = new DeformBrushSetting();

    public boolean skipNativePointWrite(final Object ref, final Object target, final float blendWeight) {
        return NativeWarpAltMirrorBridge.handlePointMove(ref, target, blendWeight);
    }
}
