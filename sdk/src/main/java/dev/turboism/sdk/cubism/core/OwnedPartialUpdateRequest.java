package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable selection specification for an event-driven Cubism Core partial model update.
 *
 * <p>Each list contains zero-based indices of elements to re-evaluate during
 * {@link OwnedModel#partialUpdate(OwnedPartialUpdateRequest)}. On Cubism 5.2 hosts
 * (four-factor Core surface), {@link #offscreenRenderingIndices()} must be empty.</p>
 *
 * @param partIndices zero-based part indices to update
 * @param drawableIndices zero-based drawable indices to update
 * @param deformerIndices zero-based deformer indices to update
 * @param glueIndices zero-based glue indices to update
 * @param offscreenRenderingIndices zero-based offscreen rendering indices to update (Cubism 5.3.00+)
 */
@CubismEditor(from = "5.2.00")
public record OwnedPartialUpdateRequest(
        List<Integer> partIndices,
        List<Integer> drawableIndices,
        List<Integer> deformerIndices,
        List<Integer> glueIndices,
        List<Integer> offscreenRenderingIndices) {

    /**
     * Convenience constructor for Cubism 5.2 four-family partial updates (no offscreen indices).
     *
     * @param partIndices zero-based part indices to update
     * @param drawableIndices zero-based drawable indices to update
     * @param deformerIndices zero-based deformer indices to update
     * @param glueIndices zero-based glue indices to update
     */
    public OwnedPartialUpdateRequest(
            final List<Integer> partIndices,
            final List<Integer> drawableIndices,
            final List<Integer> deformerIndices,
            final List<Integer> glueIndices) {
        this(partIndices, drawableIndices, deformerIndices, glueIndices, List.of());
    }

    /**
     * Creates a new {@code OwnedPartialUpdateRequest} instance with defensive copies.
     *
     * @param partIndices zero-based part indices to update
     * @param drawableIndices zero-based drawable indices to update
     * @param deformerIndices zero-based deformer indices to update
     * @param glueIndices zero-based glue indices to update
     * @param offscreenRenderingIndices zero-based offscreen rendering indices to update
     */
    public OwnedPartialUpdateRequest {
        partIndices = copyNonNegative(partIndices, "partIndices");
        drawableIndices = copyNonNegative(drawableIndices, "drawableIndices");
        deformerIndices = copyNonNegative(deformerIndices, "deformerIndices");
        glueIndices = copyNonNegative(glueIndices, "glueIndices");
        offscreenRenderingIndices = copyNonNegative(offscreenRenderingIndices, "offscreenRenderingIndices");
    }

    private static List<Integer> copyNonNegative(final List<Integer> values, final String name) {
        final List<Integer> copy = List.copyOf(Objects.requireNonNull(values, name));
        for (int index : copy) {
            if (index < 0) {
                throw new IllegalArgumentException(name + " must not contain negative indices");
            }
        }
        return copy;
    }
}
