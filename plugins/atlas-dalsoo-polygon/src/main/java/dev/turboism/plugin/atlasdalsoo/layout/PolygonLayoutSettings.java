package dev.turboism.plugin.atlasdalsoo.layout;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.util.Map;
import java.util.Objects;

/**
 * Confirmed polygon-layout settings persisted by this plugin.
 *
 * @param backend the backend
 * @param rotation the rotation
 * @param quality the quality
 * @param automaticScale whether automatic scale is enabled
 * @param fixedScale the fixed scale
 * @param useAbey whether use abey
 * @param parallel whether parallel is enabled
 * @param lockPreset the lock preset
 * @param autoScaleTolerance the auto scale tolerance
 * @param autoScaleMaxTry the auto scale max try
 * @param itemPolicies the item policies
 */
public record PolygonLayoutSettings(
        TextureAtlasLayoutBackend backend,
        TextureAtlasRotationMode rotation,
        TextureAtlasLayoutQuality quality,
        boolean automaticScale,
        double fixedScale,
        boolean useAbey,
        boolean parallel,
        PolygonLayoutLockPreset lockPreset,
        double autoScaleTolerance,
        int autoScaleMaxTry,
        Map<String, TextureAtlasItemLayoutPolicy> itemPolicies) {

    /** Default automatic-scale tolerance, matching the planner's built-in value. */
    public static final double DEFAULT_AUTO_SCALE_TOLERANCE = 0.005;
    /** Sentinel: derive the attempt bound from the quality preset. */
    public static final int AUTO_SCALE_MAX_TRY_QUALITY = 0;

    /**
     * Creates a new {@code PolygonLayoutSettings} instance.
     *
     * @param backend the backend
     * @param rotation the rotation
     * @param quality the quality
     * @param automaticScale whether automatic scale is enabled
     * @param fixedScale the fixed scale
     * @param useAbey whether use abey
     * @param parallel whether parallel is enabled
     * @param lockPreset the lock preset
     * @param autoScaleTolerance the auto scale tolerance
     * @param autoScaleMaxTry the auto scale max try
     * @param itemPolicies the item policies
     */
    public PolygonLayoutSettings {
        Objects.requireNonNull(backend, "backend");
        Objects.requireNonNull(rotation, "rotation");
        Objects.requireNonNull(quality, "quality");
        Objects.requireNonNull(lockPreset, "lockPreset");
        if (!(fixedScale > 0) || !Double.isFinite(fixedScale)) {
            throw new IllegalArgumentException("fixedScale must be positive");
        }
        if (!(autoScaleTolerance > 0) || !Double.isFinite(autoScaleTolerance)) {
            throw new IllegalArgumentException("autoScaleTolerance must be positive");
        }
        if (autoScaleMaxTry < 0) {
            throw new IllegalArgumentException("autoScaleMaxTry must be >= 0 (0 = quality preset)");
        }
        itemPolicies = itemPolicies == null ? Map.of() : Map.copyOf(itemPolicies);
    }

    /**
     * Confirmed defaults preserving the pre-dialog behavior.
     *
     * @return the defaults
     */
    public static PolygonLayoutSettings defaults() {
        return new PolygonLayoutSettings(
                TextureAtlasLayoutBackend.AUTO,
                TextureAtlasRotationMode.QUARTER,
                TextureAtlasLayoutQuality.BALANCED,
                true,
                1.0,
                true,
                false,
                PolygonLayoutLockPreset.NONE,
                DEFAULT_AUTO_SCALE_TOLERANCE,
                AUTO_SCALE_MAX_TRY_QUALITY,
                Map.of());
    }

    /**
     * Effective per-item policy: an explicit {@code itemPolicies} entry wins;
     * otherwise the global lock preset supplies the default layer.
     *
     * @param modelId the model id
     * @param textureId the texture id
     * @return the policy for
     */
    public TextureAtlasItemLayoutPolicy policyFor(final String modelId, final String textureId) {
        return itemPolicies.getOrDefault(modelId + "/" + textureId, lockPreset.toPolicy(textureId));
    }
}
