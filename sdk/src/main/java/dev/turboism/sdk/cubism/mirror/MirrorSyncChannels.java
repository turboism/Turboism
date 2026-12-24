package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Property channels synchronized between mirrored objects.
 *
 * @param geometry synchronize vertex positions, warp grids, or rotation transforms
 * @param opacity synchronize keyform opacity values where supported
 * @param drawOrder synchronize drawable draw-order values on ArtMeshes
 * @param blendShapes synchronize BlendShape morph target bindings and deformations
 */
@CubismEditor
public record MirrorSyncChannels(boolean geometry, boolean opacity, boolean drawOrder, boolean blendShapes) {
    /**
     * Returns a configuration enabling every supported channel.
     *
     * @return the all
     */
    public static MirrorSyncChannels all() {
        return new MirrorSyncChannels(true, true, true, true);
    }
}
