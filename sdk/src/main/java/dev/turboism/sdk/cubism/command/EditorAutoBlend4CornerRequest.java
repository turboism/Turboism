package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Synthesizes 4-corner keyform blends for modeling objects without opening a dialog.
 *
 * <p>Backward-compatible 4-argument, 6-argument, and 10-argument constructors default to
 * {@link TargetScope#SELECTED_OBJECT}, {@link BaseType#USE_DEFAULT_VALUE_OF_PARAM},
 * {@code ignoreLocked = false}, and {@code ignoreInvisible = false}.</p>
 *
 * @param blendMesh whether to blend ArtMesh vertex shapes
 * @param blendDeformer whether to blend deformer shapes
 * @param blendOpacity whether to blend opacity values
 * @param blendDrawOrder whether to blend draw-order values
 * @param parameter1Id optional explicit first parameter identifier; when {@code null}, defaults to the first available parameter
 * @param parameter2Id optional explicit second parameter identifier; when {@code null}, defaults to the next distinct available parameter
 * @param applyTopLeft whether to synthesize the top-left corner ({@code min1, max2})
 * @param applyTopRight whether to synthesize the top-right corner ({@code max1, max2})
 * @param applyBottomLeft whether to synthesize the bottom-left corner ({@code min1, min2})
 * @param applyBottomRight whether to synthesize the bottom-right corner ({@code max1, min2})
 * @param targetScope target object scope matching native {@code ModelingUtil_AutoShapeBlend.TargetType}
 * @param baseType base keyform coordinate source matching native {@code ModelingUtil_AutoShapeBlend.BaseType}
 * @param ignoreLocked whether to skip locked objects when resolving blend targets
 * @param ignoreInvisible whether to skip invisible objects when resolving blend targets
 */
@CubismEditor
public record EditorAutoBlend4CornerRequest(
        boolean blendMesh,
        boolean blendDeformer,
        boolean blendOpacity,
        boolean blendDrawOrder,
        String parameter1Id,
        String parameter2Id,
        boolean applyTopLeft,
        boolean applyTopRight,
        boolean applyBottomLeft,
        boolean applyBottomRight,
        TargetScope targetScope,
        BaseType baseType,
        boolean ignoreLocked,
        boolean ignoreInvisible)
        implements EditorParameterizedRequest {

    /** Target object scope mirroring native {@code ModelingUtil_AutoShapeBlend.TargetType}. */
    @CubismEditor
    public enum TargetScope {
        /** Blend only the currently selected modeling objects. */
        SELECTED_OBJECT,
        /** Blend all modeling objects (both drawables and deformers) in the model. */
        ALL_OBJECT,
        /** Blend all drawable objects in the model. */
        ALL_DRAWABLE,
        /** Blend all deformer objects in the model. */
        ALL_DEFORMER
    }

    /** Base keyform coordinate selection mirroring native {@code ModelingUtil_AutoShapeBlend.BaseType}. */
    @CubismEditor
    public enum BaseType {
        /** Use each parameter's default value as the base keyform coordinate. */
        USE_DEFAULT_VALUE_OF_PARAM,
        /** Use the midpoint {@code (min + max) / 2} of each parameter as the base keyform coordinate. */
        USE_CENTER_OF_PARAM
    }

    /**
     * Validates blend targets, corner switches, optional parameter identifiers, and required enums.
     *
     * @param blendMesh whether to blend ArtMesh vertex shapes
     * @param blendDeformer whether to blend deformer shapes
     * @param blendOpacity whether to blend opacity values
     * @param blendDrawOrder whether to blend draw-order values
     * @param parameter1Id optional explicit first parameter identifier
     * @param parameter2Id optional explicit second parameter identifier
     * @param applyTopLeft whether to synthesize the top-left corner
     * @param applyTopRight whether to synthesize the top-right corner
     * @param applyBottomLeft whether to synthesize the bottom-left corner
     * @param applyBottomRight whether to synthesize the bottom-right corner
     * @param targetScope target object scope (must not be {@code null})
     * @param baseType base keyform coordinate source (must not be {@code null})
     * @param ignoreLocked whether to skip locked objects
     * @param ignoreInvisible whether to skip invisible objects
     */
    public EditorAutoBlend4CornerRequest {
        if (!blendMesh && !blendDeformer && !blendOpacity && !blendDrawOrder) {
            throw new IllegalArgumentException("at least one blend option must be true");
        }
        if (!applyTopLeft && !applyTopRight && !applyBottomLeft && !applyBottomRight) {
            throw new IllegalArgumentException("at least one corner must be true");
        }
        if (parameter1Id != null) {
            parameter1Id = parameter1Id.trim();
            if (parameter1Id.isEmpty()) {
                throw new IllegalArgumentException("parameter1Id must not be blank when provided");
            }
        }
        if (parameter2Id != null) {
            parameter2Id = parameter2Id.trim();
            if (parameter2Id.isEmpty()) {
                throw new IllegalArgumentException("parameter2Id must not be blank when provided");
            }
        }
        if (parameter1Id != null && parameter1Id.equals(parameter2Id)) {
            throw new IllegalArgumentException("parameter1Id and parameter2Id must be distinct");
        }
        Objects.requireNonNull(targetScope, "targetScope");
        Objects.requireNonNull(baseType, "baseType");
    }

    /**
     * Creates a backward-compatible request blending all four corners of the currently selected
     * objects with default parameter selection.
     *
     * @param blendMesh whether to blend ArtMesh vertex shapes
     * @param blendDeformer whether to blend deformer shapes
     * @param blendOpacity whether to blend opacity values
     * @param blendDrawOrder whether to blend draw-order values
     */
    public EditorAutoBlend4CornerRequest(
            final boolean blendMesh,
            final boolean blendDeformer,
            final boolean blendOpacity,
            final boolean blendDrawOrder) {
        this(
                blendMesh,
                blendDeformer,
                blendOpacity,
                blendDrawOrder,
                null,
                null,
                true,
                true,
                true,
                true,
                TargetScope.SELECTED_OBJECT,
                BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                false,
                false);
    }

    /**
     * Creates a backward-compatible request blending all four corners of the currently selected
     * objects for an explicit pair of parameters.
     *
     * @param blendMesh whether to blend ArtMesh vertex shapes
     * @param blendDeformer whether to blend deformer shapes
     * @param blendOpacity whether to blend opacity values
     * @param blendDrawOrder whether to blend draw-order values
     * @param parameter1Id first parameter identifier (or {@code null} for default)
     * @param parameter2Id second parameter identifier (or {@code null} for default)
     */
    public EditorAutoBlend4CornerRequest(
            final boolean blendMesh,
            final boolean blendDeformer,
            final boolean blendOpacity,
            final boolean blendDrawOrder,
            final String parameter1Id,
            final String parameter2Id) {
        this(
                blendMesh,
                blendDeformer,
                blendOpacity,
                blendDrawOrder,
                parameter1Id,
                parameter2Id,
                true,
                true,
                true,
                true,
                TargetScope.SELECTED_OBJECT,
                BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                false,
                false);
    }

    /**
     * Creates a backward-compatible request blending the specified corners of the currently
     * selected objects for an explicit pair of parameters.
     *
     * @param blendMesh whether to blend ArtMesh vertex shapes
     * @param blendDeformer whether to blend deformer shapes
     * @param blendOpacity whether to blend opacity values
     * @param blendDrawOrder whether to blend draw-order values
     * @param parameter1Id optional explicit first parameter identifier
     * @param parameter2Id optional explicit second parameter identifier
     * @param applyTopLeft whether to synthesize the top-left corner
     * @param applyTopRight whether to synthesize the top-right corner
     * @param applyBottomLeft whether to synthesize the bottom-left corner
     * @param applyBottomRight whether to synthesize the bottom-right corner
     */
    public EditorAutoBlend4CornerRequest(
            final boolean blendMesh,
            final boolean blendDeformer,
            final boolean blendOpacity,
            final boolean blendDrawOrder,
            final String parameter1Id,
            final String parameter2Id,
            final boolean applyTopLeft,
            final boolean applyTopRight,
            final boolean applyBottomLeft,
            final boolean applyBottomRight) {
        this(
                blendMesh,
                blendDeformer,
                blendOpacity,
                blendDrawOrder,
                parameter1Id,
                parameter2Id,
                applyTopLeft,
                applyTopRight,
                applyBottomLeft,
                applyBottomRight,
                TargetScope.SELECTED_OBJECT,
                BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                false,
                false);
    }

    /**
     * @return the parameterized command this request drives: synthesize 4 corners
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.AUTO_BLEND_4_CORNER;
    }
}
