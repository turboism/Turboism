package dev.turboism.plugin.shapepasteworkbench.domain;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import java.util.List;
import java.util.Objects;

/**
 * Immutable shape paste preset bundling blend weight, overwrite mode, 11-attribute filter, and
 * mirror paste configuration.
 *
 * @param id stable unique preset identifier
 * @param name display name (or i18n key for built-in presets)
 * @param builtIn whether this preset is a read-only built-in preset
 * @param blendWeight blend weight in {@code [0.0, 1.0]}
 * @param overwriteKeyform whether existing keyform values are overwritten
 * @param attributeFilter selective 11-attribute filter
 * @param mirrorConfig mirrored-position paste configuration
 */
public record ShapePastePreset(
        String id,
        String name,
        boolean builtIn,
        float blendWeight,
        boolean overwriteKeyform,
        ShapePasteAttributeFilter attributeFilter,
        ShapeMirrorPasteConfig mirrorConfig) {

    /** Built-in preset ID: full attributes overwrite. */
    public static final String BUILTIN_FULL_OVERWRITE = "builtin.full-overwrite";
    /** Built-in preset ID: positions only with horizontal mirror. */
    public static final String BUILTIN_POSITIONS_MIRROR_HORIZONTAL = "builtin.positions-mirror-horizontal";
    /** Built-in preset ID: opacity only. */
    public static final String BUILTIN_OPACITY_ONLY = "builtin.opacity-only";
    /** Built-in preset ID: multiply and screen color only. */
    public static final String BUILTIN_COLORS_ONLY = "builtin.colors-only";
    /** Built-in preset ID: 50% soft blend. */
    public static final String BUILTIN_SOFT_BLEND_50 = "builtin.soft-blend-50";

    /** Built-in full-attribute overwrite preset. */
    public static final ShapePastePreset FULL_OVERWRITE = new ShapePastePreset(
            BUILTIN_FULL_OVERWRITE,
            "preset.builtin.fullOverwrite",
            true,
            1.0f,
            true,
            ShapePasteAttributeFilter.all(),
            ShapeMirrorPasteConfig.disabled());

    /** Built-in positions-only horizontal mirror preset. */
    public static final ShapePastePreset POSITIONS_MIRROR_HORIZONTAL = new ShapePastePreset(
            BUILTIN_POSITIONS_MIRROR_HORIZONTAL,
            "preset.builtin.positionsMirrorHorizontal",
            true,
            1.0f,
            true,
            new ShapePasteAttributeFilter(true, false, false, false, false, false, false, false, false, false, false),
            new ShapeMirrorPasteConfig(true, MirrorAxis.HORIZONTAL, 0.0f, true, true));

    /** Built-in opacity-only preset. */
    public static final ShapePastePreset OPACITY_ONLY = new ShapePastePreset(
            BUILTIN_OPACITY_ONLY,
            "preset.builtin.opacityOnly",
            true,
            1.0f,
            true,
            new ShapePasteAttributeFilter(false, true, false, false, false, false, false, false, false, false, false),
            ShapeMirrorPasteConfig.disabled());

    /** Built-in multiply and screen color only preset. */
    public static final ShapePastePreset COLORS_ONLY = new ShapePastePreset(
            BUILTIN_COLORS_ONLY,
            "preset.builtin.colorsOnly",
            true,
            1.0f,
            true,
            new ShapePasteAttributeFilter(false, false, false, true, true, false, false, false, false, false, false),
            ShapeMirrorPasteConfig.disabled());

    /** Built-in 50% soft blend preset. */
    public static final ShapePastePreset SOFT_BLEND_50 = new ShapePastePreset(
            BUILTIN_SOFT_BLEND_50,
            "preset.builtin.softBlend50",
            true,
            0.5f,
            false,
            ShapePasteAttributeFilter.all(),
            ShapeMirrorPasteConfig.disabled());

    private static final List<ShapePastePreset> BUILT_INS =
            List.of(FULL_OVERWRITE, POSITIONS_MIRROR_HORIZONTAL, OPACITY_ONLY, COLORS_ONLY, SOFT_BLEND_50);

    /**
     * Creates a validated preset.
     *
     * @param id stable unique preset identifier
     * @param name display name (or i18n key for built-in presets)
     * @param builtIn whether this preset is a read-only built-in preset
     * @param blendWeight blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether existing keyform values are overwritten
     * @param attributeFilter selective 11-attribute filter
     * @param mirrorConfig mirrored-position paste configuration
     */
    public ShapePastePreset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(attributeFilter, "attributeFilter");
        Objects.requireNonNull(mirrorConfig, "mirrorConfig");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
            throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
        }
    }

    /**
     * Returns the ordered list of immutable built-in read-only presets.
     *
     * @return built-in presets
     */
    public static List<ShapePastePreset> builtInPresets() {
        return BUILT_INS;
    }

    /**
     * Builds a {@link ShapeBlendPasteRequest} respecting the active host version capabilities.
     *
     * <p>When {@link ShapePasteCapabilities#supportsSelectiveAttributesAndMirror()} is {@code false}
     * ({@code 5.0.00}–{@code 5.1.03}), selective attribute filtering and mirror options are
     * automatically downgraded to full-attribute, non-mirrored defaults so core blend paste remains
     * operational.</p>
     *
     * @param sessionId active shape copy session ID
     * @param targetObjectIds target model object IDs
     * @param capabilities active host capabilities
     * @return validated blend paste request
     */
    public ShapeBlendPasteRequest toRequest(
            final String sessionId, final List<String> targetObjectIds, final ShapePasteCapabilities capabilities) {
        Objects.requireNonNull(capabilities, "capabilities");
        final ShapePasteAttributeFilter effectiveFilter =
                capabilities.supportsSelectiveAttributesAndMirror() ? attributeFilter : ShapePasteAttributeFilter.all();
        final ShapeMirrorPasteConfig effectiveMirror =
                capabilities.supportsSelectiveAttributesAndMirror() ? mirrorConfig : ShapeMirrorPasteConfig.disabled();
        return new ShapeBlendPasteRequest(
                sessionId, targetObjectIds, blendWeight, overwriteKeyform, effectiveFilter, effectiveMirror);
    }

    /**
     * Returns whether at least one attribute flag in {@code filter} is enabled.
     *
     * @param filter attribute filter to inspect
     * @return {@code true} if at least one attribute is selected
     */
    public static boolean hasAnyAttributeEnabled(final ShapePasteAttributeFilter filter) {
        Objects.requireNonNull(filter, "filter");
        return filter.positions()
                || filter.opacity()
                || filter.drawOrder()
                || filter.multiplyColor()
                || filter.screenColor()
                || filter.rotationAngle()
                || filter.rotationScale()
                || filter.artPathWidth()
                || filter.artPathColor()
                || filter.artPathOpacity()
                || filter.artPathCorner();
    }

    /**
     * Returns a copy of this custom preset with a new name.
     *
     * @param newName new display name
     * @return renamed preset
     */
    public ShapePastePreset withName(final String newName) {
        if (builtIn) {
            throw new IllegalStateException("Built-in presets cannot be renamed: " + id);
        }
        return new ShapePastePreset(id, newName, false, blendWeight, overwriteKeyform, attributeFilter, mirrorConfig);
    }
}
