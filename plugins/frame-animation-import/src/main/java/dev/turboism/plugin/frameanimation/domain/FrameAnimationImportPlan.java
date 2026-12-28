package dev.turboism.plugin.frameanimation.domain;

import java.util.List;
import java.util.Objects;

/**
 * Validated execution plan for importing a sequence of animation frames into a Cubism model.
 *
 * @param partName the part name
 * @param frames the frames
 * @param parameterConfig the parameter config
 * @param displayStrategy the display strategy
 * @param bindingMode the binding mode
 * @param anchor the anchor
 * @param centerX the center x
 * @param centerY the center y
 * @param drawOrder the draw order
 * @param flipVertical whether flip vertical is enabled
 */
public record FrameAnimationImportPlan(
        String partName,
        List<? extends FrameSource> frames,
        ParameterConfig parameterConfig,
        DisplayStrategy displayStrategy,
        KeyformBindingMode bindingMode,
        AnchorPoint anchor,
        float centerX,
        float centerY,
        int drawOrder,
        boolean flipVertical) {

    /**
     * Creates a new {@code FrameAnimationImportPlan} instance.
     *
     * @param partName the part name
     * @param frames the frames
     * @param parameterConfig the parameter config
     * @param displayStrategy the display strategy
     * @param bindingMode the binding mode
     * @param anchor the anchor
     * @param centerX the center x
     * @param centerY the center y
     * @param drawOrder the draw order
     */
    public FrameAnimationImportPlan(
            final String partName,
            final List<? extends FrameSource> frames,
            final ParameterConfig parameterConfig,
            final DisplayStrategy displayStrategy,
            final KeyformBindingMode bindingMode,
            final AnchorPoint anchor,
            final float centerX,
            final float centerY,
            final int drawOrder) {
        this(
                partName,
                frames,
                parameterConfig,
                displayStrategy,
                bindingMode,
                anchor,
                centerX,
                centerY,
                drawOrder,
                false);
    }

    /**
     * Creates a new {@code FrameAnimationImportPlan} instance.
     *
     * @param partName the part name
     * @param frames the frames
     * @param parameterConfig the parameter config
     * @param displayStrategy the display strategy
     * @param bindingMode the binding mode
     * @param anchor the anchor
     * @param centerX the center x
     * @param centerY the center y
     * @param drawOrder the draw order
     * @param flipVertical whether flip vertical is enabled
     */
    public FrameAnimationImportPlan {
        partName = Objects.requireNonNull(partName, "partName").strip();
        if (partName.isEmpty()) {
            throw new IllegalArgumentException("partName must not be blank");
        }
        frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("frames must not be empty");
        }
        Objects.requireNonNull(parameterConfig, "parameterConfig");
        Objects.requireNonNull(displayStrategy, "displayStrategy");
        Objects.requireNonNull(bindingMode, "bindingMode");
        Objects.requireNonNull(anchor, "anchor");
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be between 0 and 1000: " + drawOrder);
        }
    }
}
