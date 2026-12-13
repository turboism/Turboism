package com.live2d.cubism.doc.model.extension.controller;

/**
 * Stub of the Deform Path controller drag actions ({@code CEAct_Controller_ModifyTarget$b} and
 * {@code y}). Tests call {@link #writeArtMesh} so the controller package frame is on the stack.
 */
public final class DeformPathDragStub {

    private DeformPathDragStub() {}

    public static void writeArtMesh(final Object ref, final Object target, final float weight) throws Exception {
        if (!dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.move(ref, target, weight)) {
            ref.getClass().getMethod("a", target.getClass(), float.class).invoke(ref, target, weight);
        }
    }
}
