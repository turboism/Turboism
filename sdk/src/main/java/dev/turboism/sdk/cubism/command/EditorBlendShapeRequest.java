package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Set;

/**
 * Executes a headless blend-shape operation on the active modeling selection without opening a
 * modal dialog.
 *
 * <p>Two explicit source modes are supported:
 * <ul>
 *   <li>{@link SourceMode#CLIPBOARD}: reads verified {@code CClipboardData_BlendShape} entries from
 *       the host clipboard and applies Cubism's native {@code ModelingUtil_CopyAndPaste} blend
 *       pipeline with the requested {@code blendWeight} and optional {@code properties} filter.
 *   <li>{@link SourceMode#CALCULATED_FORM}: headlessly interpolates each selected object's current
 *       keyform toward its calculated form with the requested {@code blendWeight} and optional
 *       {@code properties} filter.
 * </ul>
 *
 * @param sourceMode blend source mode ({@link SourceMode#CLIPBOARD} or {@link SourceMode#CALCULATED_FORM})
 * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
 * @param properties optional set of form properties to include in the blend; an empty set includes
 *     all properties supported by each target form
 */
@CubismEditor
public record EditorBlendShapeRequest(SourceMode sourceMode, float blendWeight, Set<Property> properties)
        implements EditorParameterizedRequest {

    /** Source data mode for headless {@code BLEND_SHAPE} execution. */
    @CubismEditor
    public enum SourceMode {
        /**
         * Reads {@code CClipboardData_BlendShape} from the host modeling clipboard and applies the
         * verified native {@code ModelingUtil_CopyAndPaste} blend path without opening a dialog.
         */
        CLIPBOARD,
        /**
         * Headlessly interpolates each selected object's {@code currentKeyform} toward its
         * {@code calculatedForm}.
         */
        CALCULATED_FORM
    }

    /** Form property categories that can be selectively included in a blend-shape operation. */
    @CubismEditor
    public enum Property {
        /** Vertex coordinates (ArtMesh/WarpDeformer/ArtPath) or rotation deformer origin. */
        POSITION,
        /** Rotation deformer angle. */
        ANGLE,
        /** Rotation deformer scale. */
        SCALE,
        /** Rotation deformer horizontal reflection flag. */
        REFLECT_X,
        /** Rotation deformer vertical reflection flag. */
        REFLECT_Y,
        /** Drawable or deformer opacity. */
        OPACITY,
        /** Drawable draw order. */
        DRAW_ORDER,
        /** Drawable or deformer multiply color. */
        MULTIPLY_COLOR,
        /** Drawable or deformer screen color. */
        SCREEN_COLOR,
        /** Glue form intensity. */
        GLUE_INTENSITY
    }

    /**
     * Creates a validated blend-shape request.
     *
     * @param sourceMode non-null blend source mode
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param properties optional property filter set ({@code null} or empty means all properties)
     */
    public EditorBlendShapeRequest {
        sourceMode = Objects.requireNonNull(sourceMode, "sourceMode");
        if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
            throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
        }
        properties = properties == null ? Set.of() : Set.copyOf(properties);
    }

    /**
     * Creates a backward-compatible default request that writes back the calculated form at full
     * weight ({@code 1.0f}) across all form properties.
     */
    public EditorBlendShapeRequest() {
        this(SourceMode.CALCULATED_FORM, 1.0f, Set.of());
    }

    /**
     * Creates a native clipboard blend-shape request at full weight ({@code 1.0f}) across all
     * properties.
     *
     * @return clipboard blend-shape request
     */
    public static EditorBlendShapeRequest clipboard() {
        return new EditorBlendShapeRequest(SourceMode.CLIPBOARD, 1.0f, Set.of());
    }

    /**
     * Creates a native clipboard blend-shape request with an explicit blend weight across all
     * properties.
     *
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @return clipboard blend-shape request
     */
    public static EditorBlendShapeRequest clipboard(final float blendWeight) {
        return new EditorBlendShapeRequest(SourceMode.CLIPBOARD, blendWeight, Set.of());
    }

    /**
     * Creates a native clipboard blend-shape request with an explicit blend weight and property
     * filter.
     *
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param properties optional property filter set ({@code null} or empty means all properties)
     * @return clipboard blend-shape request
     */
    public static EditorBlendShapeRequest clipboard(final float blendWeight, final Set<Property> properties) {
        return new EditorBlendShapeRequest(SourceMode.CLIPBOARD, blendWeight, properties);
    }

    /**
     * Creates a calculated-form writeback blend-shape request with an explicit blend weight across
     * all properties.
     *
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @return calculated-form blend-shape request
     */
    public static EditorBlendShapeRequest calculatedForm(final float blendWeight) {
        return new EditorBlendShapeRequest(SourceMode.CALCULATED_FORM, blendWeight, Set.of());
    }

    /**
     * Creates a calculated-form writeback blend-shape request with an explicit blend weight and
     * property filter.
     *
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param properties optional property filter set ({@code null} or empty means all properties)
     * @return calculated-form blend-shape request
     */
    public static EditorBlendShapeRequest calculatedForm(final float blendWeight, final Set<Property> properties) {
        return new EditorBlendShapeRequest(SourceMode.CALCULATED_FORM, blendWeight, properties);
    }

    /**
     * Returns the parameterized command driven by this request.
     *
     * @return {@link EditorParameterizedCommand#BLEND_SHAPE}
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.BLEND_SHAPE;
    }
}
