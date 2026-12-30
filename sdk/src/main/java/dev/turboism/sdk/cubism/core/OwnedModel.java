package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/**
 * Evaluated read-only view of one plugin-owned Core {@code CubismModel}.
 *
 * <p>Every read returns immutable adapter-owned copies of the evaluated surface
 * (canvas, parameters, parts, drawables, glues, deformers). {@link #update()} runs the
 * Core evaluation step; the projection never exposes Core writes
 * ({@code setValue}/{@code setOpacity} stay unavailable). Closing the model releases
 * the Core instance.</p>
 *
 * <p>Legacy Core profiles can provide canvas, parameters and parts while lacking
 * complete drawable relations, glues and deformers. Unsupported read families throw
 * {@link UnsupportedOperationException}; they never report missing native data as empty lists.</p>
 */
@CubismEditor
public interface OwnedModel extends AutoCloseable {

    /**
     * Core native handle of the owned {@code CubismModel} instance.
     *
     * <p>Opaque identity only: it is a value, not a dereferenceable reference, and
     * no Turboism API accepts it back as a host object. This is the documented
     * exception in {@code ARCHITECTURE.md} section 3; no other SDK type exposes a
     * native handle.</p>
     *
     * @return the native handle
     */
    long nativeHandle();

    /**
     * Evaluated canvas information.
     *
     * @return the canvas info
     */
    OwnedCanvasInfo canvasInfo();

    /**
     * Evaluated parameter definitions and current values.
     *
     * @return the parameters
     */
    List<OwnedParameter> parameters();

    /**
     * Evaluated part definitions and current opacities.
     *
     * @return the parts
     */
    List<OwnedPart> parts();

    /**
     * Evaluated drawable definitions, including relations; unavailable families throw {@link UnsupportedOperationException}.
     *
     * @return the drawables
     */
    List<OwnedDrawable> drawables();

    /**
     * Evaluated glue definitions; unavailable families throw {@link UnsupportedOperationException}.
     *
     * @return the glues
     */
    List<OwnedGlue> glues();

    /**
     * Evaluated deformer definitions; unavailable families throw {@link UnsupportedOperationException}.
     *
     * @return the deformers
     */
    List<OwnedDeformer> deformers();

    /**
     * Evaluated offscreen rendering definitions (Cubism 5.3.00+); unavailable profiles throw
     * {@link UnsupportedOperationException}.
     *
     * @return immutable list of offscreen rendering nodes
     */
    @CubismEditor(from = "5.3.00")
    default List<OwnedOffscreenRendering> offscreenRenderings() {
        throw new UnsupportedOperationException("Core offscreen rendering reads are unavailable on this Core profile.");
    }

    /**
     * Runs the Core evaluation step ({@code CubismModel.update()}).
     *
     * <p>Read-only projection: this controls evaluation only; no Core value is
     * written through this projection.</p>
     */
    void update();

    /**
     * Runs an event-driven partial Core evaluation step ({@code CubismModel.partialUpdate(...)}).
     *
     * <p>Available on Cubism 5.2.00+ hosts. Unavailable profiles throw
     * {@link UnsupportedOperationException}; out-of-range indices throw
     * {@link IllegalArgumentException}.</p>
     *
     * @param request immutable selection of part, drawable, deformer, glue, and optional offscreen indices
     */
    @CubismEditor(from = "5.2.00")
    default void partialUpdate(final OwnedPartialUpdateRequest request) {
        throw new UnsupportedOperationException("Core partial update is unavailable on this Core profile.");
    }

    /**
     * Releases the owned Core model instance.
     *
     * <p>After close every read and {@link #update()} fail closed.</p>
     */
    @Override
    void close();
}
