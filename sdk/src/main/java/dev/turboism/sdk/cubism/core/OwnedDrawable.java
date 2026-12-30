package dev.turboism.sdk.cubism.core;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import java.util.List;
import java.util.Objects;

/**
 * Immutable adapter-owned projection of one evaluated Core drawable.
 *
 * <p>The blend mode is version-normalized by the runtime: Cubism 5.3+ decodes the
 * bit-packed {@code getBlendModes()} array into {@link #colorComposition()},
 * {@link #alphaComposition()}, and {@link #blendMode()}; Cubism 5.0–5.2 derives
 * {@link #blendMode()} and {@link #colorComposition()} from the drawable constant
 * flags ({@code BLEND_ADDITIVE=1}, {@code BLEND_MULTIPLICATIVE=2}) and reports
 * {@link AlphaComposition#UNKNOWN}.</p>
 *
 * @param id the ID
 * @param constantFlag the constant flag
 * @param dynamicFlag the dynamic flag
 * @param blendMode the blend mode
 * @param textureIndex the texture index
 * @param drawOrder the draw order
 * @param renderOrder the render order
 * @param opacity the opacity
 * @param masks the masks
 * @param vertexPositions the vertex positions
 * @param vertexUvs the vertex uvs
 * @param indices the indices
 * @param multiplyColor the multiply color
 * @param screenColor the screen color
 * @param parentPartIndex the parent part index
 * @param parentDeformerIndex the parent deformer index
 * @param parameters the parameters
 * @param colorComposition the decoded color composition mode
 * @param alphaComposition the decoded alpha composition mode
 */
@CubismEditor
public record OwnedDrawable(
        String id,
        byte constantFlag,
        byte dynamicFlag,
        BlendMode blendMode,
        int textureIndex,
        int drawOrder,
        int renderOrder,
        float opacity,
        List<Integer> masks,
        List<Float> vertexPositions,
        List<Float> vertexUvs,
        List<Integer> indices,
        Color multiplyColor,
        Color screenColor,
        int parentPartIndex,
        int parentDeformerIndex,
        List<Integer> parameters,
        ColorComposition colorComposition,
        AlphaComposition alphaComposition) {

    /**
     * Compatibility constructor for callers constructing the original 17 fields.
     *
     * @param id the ID
     * @param constantFlag the constant flag
     * @param dynamicFlag the dynamic flag
     * @param blendMode the blend mode
     * @param textureIndex the texture index
     * @param drawOrder the draw order
     * @param renderOrder the render order
     * @param opacity the opacity
     * @param masks the masks
     * @param vertexPositions the vertex positions
     * @param vertexUvs the vertex uvs
     * @param indices the indices
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param parentPartIndex the parent part index
     * @param parentDeformerIndex the parent deformer index
     * @param parameters the parameters
     */
    public OwnedDrawable(
            final String id,
            final byte constantFlag,
            final byte dynamicFlag,
            final BlendMode blendMode,
            final int textureIndex,
            final int drawOrder,
            final int renderOrder,
            final float opacity,
            final List<Integer> masks,
            final List<Float> vertexPositions,
            final List<Float> vertexUvs,
            final List<Integer> indices,
            final Color multiplyColor,
            final Color screenColor,
            final int parentPartIndex,
            final int parentDeformerIndex,
            final List<Integer> parameters) {
        this(
                id,
                constantFlag,
                dynamicFlag,
                blendMode,
                textureIndex,
                drawOrder,
                renderOrder,
                opacity,
                masks,
                vertexPositions,
                vertexUvs,
                indices,
                multiplyColor,
                screenColor,
                parentPartIndex,
                parentDeformerIndex,
                parameters,
                defaultColorComposition(Objects.requireNonNull(blendMode, "blendMode")),
                AlphaComposition.UNKNOWN);
    }

    /**
     * Creates a new {@code OwnedDrawable} instance.
     *
     * @param id the ID
     * @param constantFlag the constant flag
     * @param dynamicFlag the dynamic flag
     * @param blendMode the blend mode
     * @param textureIndex the texture index
     * @param drawOrder the draw order
     * @param renderOrder the render order
     * @param opacity the opacity
     * @param masks the masks
     * @param vertexPositions the vertex positions
     * @param vertexUvs the vertex uvs
     * @param indices the indices
     * @param multiplyColor the multiply color
     * @param screenColor the screen color
     * @param parentPartIndex the parent part index
     * @param parentDeformerIndex the parent deformer index
     * @param parameters the parameters
     * @param colorComposition the decoded color composition mode
     * @param alphaComposition the decoded alpha composition mode
     */
    public OwnedDrawable {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(blendMode, "blendMode");
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        Objects.requireNonNull(colorComposition, "colorComposition");
        Objects.requireNonNull(alphaComposition, "alphaComposition");
        masks = List.copyOf(masks);
        vertexPositions = List.copyOf(vertexPositions);
        vertexUvs = List.copyOf(vertexUvs);
        indices = List.copyOf(indices);
        parameters = List.copyOf(parameters);
        if (id.isBlank()
                || textureIndex < 0
                || !Float.isFinite(opacity)
                || parentPartIndex < -1
                || parentDeformerIndex < -1) {
            throw new IllegalArgumentException("invalid OwnedDrawable definition");
        }
    }

    private static ColorComposition defaultColorComposition(final BlendMode blendMode) {
        return switch (blendMode) {
            case NORMAL -> ColorComposition.NORMAL;
            case ADDITIVE -> ColorComposition.ADD;
            case MULTIPLICATIVE -> ColorComposition.MULTIPLY;
            case ADVANCED, UNKNOWN -> ColorComposition.UNKNOWN;
        };
    }
}
