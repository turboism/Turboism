package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Read payload of an {@link EditObjectKind#ART_PATH} object returned by {@code GetObject} in
 * {@link EditSession}.
 *
 * <p>Official Live2D External API 1.1.0 defines no wire payload for ArtPath objects, so external
 * API routes still reject ArtPath targets while typed {@link EditSession} callers can inspect
 * verified ArtPath metadata. Direct construction enforces {@code drawOrder} in {@code [0, 1000]}
 * and {@code opacity} in {@code [0.0, 100.0]} percent; runtime read paths clamp any out-of-range
 * Cubism host form values into these bounds with a warning diagnostic.</p>
 *
 * @param name the name
 * @param parentId the parent ID
 * @param parentDeformerId the parent deformer ID
 * @param drawOrder the draw order in {@code [0, 1000]}
 * @param opacity the opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
 * @param brushGuid the brush guid
 * @param curveType the curve type
 * @param controlPointCount the control point count
 * @param labelColor the label color
 * @param blendMode optional color blend mode
 * @param multiplyColor optional multiply (base) color
 * @param screenColor optional screen (effect) color
 * @param userData optional user data text
 * @param lineAlignment optional stroke alignment relative to the curve
 * @param divNum optional curve subdivision density
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public record EditArtPathData(
        String name,
        Optional<PartId> parentId,
        Optional<DeformerId> parentDeformerId,
        int drawOrder,
        double opacity,
        Optional<String> brushGuid,
        Optional<String> curveType,
        int controlPointCount,
        EditLabelColor labelColor,
        Optional<BlendMode> blendMode,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor,
        Optional<String> userData,
        Optional<ArtPathLineAlignment> lineAlignment,
        Optional<Integer> divNum)
        implements EditObjectData {

    /**
     * Compatibility constructor without subdivision density.
     *
     * @param name ArtPath display name
     * @param parentId containing Part ID, or empty when attached to the root part
     * @param parentDeformerId parent Deformer ID, or empty when undeformed
     * @param drawOrder ArtPath draw order
     * @param opacity finite ArtPath opacity
     * @param brushGuid assigned brush GUID, or empty when unset
     * @param curveType curve algorithm name, or empty when unavailable
     * @param controlPointCount non-negative control-point count
     * @param labelColor palette label color
     * @param blendMode optional color blend mode
     * @param multiplyColor optional multiply color
     * @param screenColor optional screen color
     * @param userData optional user data text
     * @param lineAlignment optional stroke alignment
     */
    public EditArtPathData(
            final String name,
            final Optional<PartId> parentId,
            final Optional<DeformerId> parentDeformerId,
            final int drawOrder,
            final double opacity,
            final Optional<String> brushGuid,
            final Optional<String> curveType,
            final int controlPointCount,
            final EditLabelColor labelColor,
            final Optional<BlendMode> blendMode,
            final Optional<Color> multiplyColor,
            final Optional<Color> screenColor,
            final Optional<String> userData,
            final Optional<ArtPathLineAlignment> lineAlignment) {
        this(
                name,
                parentId,
                parentDeformerId,
                drawOrder,
                opacity,
                brushGuid,
                curveType,
                controlPointCount,
                labelColor,
                blendMode,
                multiplyColor,
                screenColor,
                userData,
                lineAlignment,
                Optional.empty());
    }

    /**
     * Compatibility constructor without line alignment.
     *
     * @param name ArtPath display name
     * @param parentId containing Part ID, or empty when attached to the root part
     * @param parentDeformerId parent Deformer ID, or empty when undeformed
     * @param drawOrder ArtPath draw order
     * @param opacity finite ArtPath opacity
     * @param brushGuid assigned brush GUID, or empty when unset
     * @param curveType curve algorithm name, or empty when unavailable
     * @param controlPointCount non-negative control-point count
     * @param labelColor palette label color
     * @param blendMode optional color blend mode
     * @param multiplyColor optional multiply color
     * @param screenColor optional screen color
     * @param userData optional user data text
     */
    public EditArtPathData(
            final String name,
            final Optional<PartId> parentId,
            final Optional<DeformerId> parentDeformerId,
            final int drawOrder,
            final double opacity,
            final Optional<String> brushGuid,
            final Optional<String> curveType,
            final int controlPointCount,
            final EditLabelColor labelColor,
            final Optional<BlendMode> blendMode,
            final Optional<Color> multiplyColor,
            final Optional<Color> screenColor,
            final Optional<String> userData) {
        this(
                name,
                parentId,
                parentDeformerId,
                drawOrder,
                opacity,
                brushGuid,
                curveType,
                controlPointCount,
                labelColor,
                blendMode,
                multiplyColor,
                screenColor,
                userData,
                Optional.empty());
    }

    /**
     * Compatibility constructor without blend mode, multiply/screen colors, user data, or line alignment.
     *
     * @param name ArtPath display name
     * @param parentId containing Part ID, or empty when attached to the root part
     * @param parentDeformerId parent Deformer ID, or empty when undeformed
     * @param drawOrder ArtPath draw order
     * @param opacity finite ArtPath opacity
     * @param brushGuid assigned brush GUID, or empty when unset
     * @param curveType curve algorithm name, or empty when unavailable
     * @param controlPointCount non-negative control-point count
     * @param labelColor palette label color
     */
    public EditArtPathData(
            final String name,
            final Optional<PartId> parentId,
            final Optional<DeformerId> parentDeformerId,
            final int drawOrder,
            final double opacity,
            final Optional<String> brushGuid,
            final Optional<String> curveType,
            final int controlPointCount,
            final EditLabelColor labelColor) {
        this(
                name,
                parentId,
                parentDeformerId,
                drawOrder,
                opacity,
                brushGuid,
                curveType,
                controlPointCount,
                labelColor,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Validates non-null fields, draw order in {@code [0, 1000]}, opacity percentage in
     * {@code [0.0, 100.0]}, and non-negative control-point count.
     *
     * @param name ArtPath display name
     * @param parentId containing Part ID, or empty when attached to the root part
     * @param parentDeformerId parent Deformer ID, or empty when undeformed
     * @param drawOrder ArtPath draw order in {@code [0, 1000]}
     * @param opacity ArtPath opacity percentage in {@code [0.0, 100.0]} ({@code 100.0} = fully opaque)
     * @param brushGuid assigned brush GUID, or empty when unset
     * @param curveType curve algorithm name, or empty when unavailable
     * @param controlPointCount non-negative control-point count
     * @param labelColor palette label color
     * @param blendMode optional color blend mode
     * @param multiplyColor optional multiply color
     * @param screenColor optional screen color
     * @param userData optional user data text
     * @param lineAlignment optional stroke alignment
     * @param divNum optional curve subdivision density
     */
    public EditArtPathData {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(parentId, "parentId");
        Objects.requireNonNull(parentDeformerId, "parentDeformerId");
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be in [0, 1000], got: " + drawOrder);
        }
        if (!Double.isFinite(opacity) || opacity < 0.0 || opacity > 100.0) {
            throw new IllegalArgumentException("opacity must be in [0.0, 100.0] percent, got: " + opacity);
        }
        Objects.requireNonNull(brushGuid, "brushGuid");
        Objects.requireNonNull(curveType, "curveType");
        if (controlPointCount < 0) {
            throw new IllegalArgumentException("controlPointCount must be non-negative");
        }
        Objects.requireNonNull(labelColor, "labelColor");
        Objects.requireNonNull(blendMode, "blendMode");
        Objects.requireNonNull(multiplyColor, "multiplyColor");
        Objects.requireNonNull(screenColor, "screenColor");
        Objects.requireNonNull(userData, "userData");
        Objects.requireNonNull(lineAlignment, "lineAlignment");
        Objects.requireNonNull(divNum, "divNum");
        if (divNum.isPresent()) {
            final int value = divNum.orElseThrow();
            if (value < 1 || value > 200) {
                throw new IllegalArgumentException("divNum must be in [1, 200], got: " + value);
            }
        }
    }

    @Override
    public EditObjectKind kind() {
        return EditObjectKind.ART_PATH;
    }
}
