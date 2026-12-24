package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;

/**
 * Packing backend for a texture-atlas layout.
 *
 * <p>{@code AUTO} lets the planner pick a backend per input shape: near-rectangular
 * inputs take the rectangle path while genuinely irregular outlines take the polygon
 * path. {@code HOST_NATIVE} names the host editor's own packing engine; it is a
 * reserved capability slot - selecting it delegates to the host exactly like the
 * pass-through algorithm and produces no Turboism plan.</p>
 */
@CubismEditor
public enum TextureAtlasLayoutBackend {
    /** Auto option. */
    AUTO,
    /** Maxrects rectangle option. */
    MAXRECTS_RECTANGLE,
    /** Dalsoo polygon option. */
    DALSOO_POLYGON,
    /** Host native option. */
    HOST_NATIVE
}
