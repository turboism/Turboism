package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Render kind of one Editor model instance.
 *
 * <p>Mirrors the exact host enum {@code com.live2d.graphics3d.rendering.RenderType}
 * observed in Cubism 5.2.03 and 5.3.02. {@link #ONION_SKIN_FOR_MODELING} exists
 * only in 5.3.02; adapters fail closed instead of inventing host values.</p>
 */
@CubismEditor
public enum InstanceRenderType {
    /** Normal option. */
    NORMAL,
    /** PSD export option. */
    PSD_EXPORT,
    /** Art path option. */
    ART_PATH,
    /** Art path illegal option. */
    ART_PATH_ILLEGAL,
    /** Onion skin for modeling option. */
    ONION_SKIN_FOR_MODELING
}
