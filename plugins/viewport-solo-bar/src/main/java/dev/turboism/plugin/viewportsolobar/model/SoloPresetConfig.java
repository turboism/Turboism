package dev.turboism.plugin.viewportsolobar.model;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Externalized configuration for viewport solo {@code Dim} and {@code Hide} background presets.
 *
 * <p>Loaded from {@value #RESOURCE_PATH} so RGBA mask parameters and 5.3.00+ display-control
 * defaults are never hardcoded in Java source.</p>
 */
public final class SoloPresetConfig {

    /** Classpath resource path containing the externalized JSON preset definitions. */
    public static final String RESOURCE_PATH = "META-INF/turboism/presets.json";

    /** Expected JSON format identifier. */
    public static final String FORMAT = "turboism.viewport-solo-bar.presets/v1";

    private final SoloPresetMode defaultMode;
    private final float hideAlphaThreshold;
    private final Map<SoloPresetMode, SoloPresetSpec> presets;

    /**
     * Creates a validated {@code SoloPresetConfig}.
     *
     * @param defaultMode default preset mode used before a host state is observed
     * @param hideAlphaThreshold alpha threshold at or below which a host mask color is classified as {@link SoloPresetMode#HIDE}
     * @param presets map containing specs for all {@link SoloPresetMode} values
     */
    public SoloPresetConfig(
            final SoloPresetMode defaultMode,
            final float hideAlphaThreshold,
            final Map<SoloPresetMode, SoloPresetSpec> presets) {
        this.defaultMode = Objects.requireNonNull(defaultMode, "defaultMode");
        if (!Float.isFinite(hideAlphaThreshold) || hideAlphaThreshold < 0.0f || hideAlphaThreshold > 1.0f) {
            throw new IllegalArgumentException("hideAlphaThreshold must be finite and within [0.0, 1.0]");
        }
        this.hideAlphaThreshold = hideAlphaThreshold;
        Objects.requireNonNull(presets, "presets");
        final EnumMap<SoloPresetMode, SoloPresetSpec> copy = new EnumMap<>(SoloPresetMode.class);
        for (final SoloPresetMode mode : SoloPresetMode.values()) {
            final SoloPresetSpec spec = presets.get(mode);
            if (spec == null) {
                throw new IllegalArgumentException("Missing solo preset specification for mode: " + mode.id());
            }
            copy.put(mode, spec);
        }
        this.presets = Map.copyOf(copy);
    }

    /**
     * Loads the bundled preset configuration from {@value #RESOURCE_PATH}.
     *
     * @return loaded {@link SoloPresetConfig}
     * @throws IllegalStateException if the resource is missing, unreadable, or malformed
     */
    public static SoloPresetConfig loadDefault() {
        return loadFromClassLoader(SoloPresetConfig.class.getClassLoader(), RESOURCE_PATH);
    }

    /**
     * Loads preset configuration from a classpath resource.
     *
     * @param classLoader class loader used to locate the JSON resource
     * @param resourcePath classpath resource path
     * @return parsed {@link SoloPresetConfig}
     * @throws IllegalStateException if the resource cannot be read or fails validation
     */
    public static SoloPresetConfig loadFromClassLoader(final ClassLoader classLoader, final String resourcePath) {
        Objects.requireNonNull(classLoader, "classLoader");
        Objects.requireNonNull(resourcePath, "resourcePath");
        try (InputStream stream = classLoader.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Missing solo preset resource: " + resourcePath);
            }
            return parse(stream.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read solo preset resource: " + resourcePath, failure);
        }
    }

    /**
     * Parses a UTF-8 JSON document into a {@link SoloPresetConfig}.
     *
     * @param jsonBytes raw UTF-8 JSON bytes
     * @return parsed {@link SoloPresetConfig}
     * @throws IllegalArgumentException if the JSON document is invalid or missing required fields
     */
    public static SoloPresetConfig parse(final byte[] jsonBytes) {
        final Map<String, ?> root = Json.parseObject(jsonBytes);
        final String format = requireString(root, "format");
        if (!FORMAT.equals(format)) {
            throw new IllegalArgumentException("Unsupported solo preset format: " + format);
        }
        final String defaultModeId = requireString(root, "defaultMode");
        final SoloPresetMode defaultMode = SoloPresetMode.fromId(defaultModeId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown defaultMode: " + defaultModeId));
        final float hideAlphaThreshold = requireUnitFloat(root, "hideAlphaThreshold");
        final Map<String, ?> presetsObj = requireObject(root, "presets");

        final EnumMap<SoloPresetMode, SoloPresetSpec> parsedPresets = new EnumMap<>(SoloPresetMode.class);
        for (final SoloPresetMode mode : SoloPresetMode.values()) {
            final Map<String, ?> presetObj = requireObject(presetsObj, mode.id());
            final Map<String, ?> colorObj = requireObject(presetObj, "maskColorRgba");
            final Color color = new Color(
                    requireUnitFloat(colorObj, "red"),
                    requireUnitFloat(colorObj, "green"),
                    requireUnitFloat(colorObj, "blue"),
                    requireUnitFloat(colorObj, "alpha"));
            final boolean applyOpacity = requireBoolean(presetObj, "applyOpacity");
            final boolean applyColor = requireBoolean(presetObj, "applyColor");
            parsedPresets.put(mode, new SoloPresetSpec(mode, color, applyOpacity, applyColor));
        }
        return new SoloPresetConfig(defaultMode, hideAlphaThreshold, parsedPresets);
    }

    /**
     * Returns the default preset mode.
     *
     * @return default {@link SoloPresetMode}
     */
    public SoloPresetMode defaultMode() {
        return defaultMode;
    }

    /**
     * Returns the alpha threshold below or equal to which a mask color represents {@link SoloPresetMode#HIDE}.
     *
     * @return alpha threshold within {@code [0.0, 1.0]}
     */
    public float hideAlphaThreshold() {
        return hideAlphaThreshold;
    }

    /**
     * Returns the preset specification for {@code mode}.
     *
     * @param mode target preset mode
     * @return matching {@link SoloPresetSpec}
     */
    public SoloPresetSpec preset(final SoloPresetMode mode) {
        Objects.requireNonNull(mode, "mode");
        return presets.get(mode);
    }

    /**
     * Infers the active preset mode from a live {@link ModelingSoloState} snapshot.
     *
     * @param state live solo state snapshot
     * @return inferred {@link SoloPresetMode}
     */
    public SoloPresetMode inferMode(final ModelingSoloState state) {
        Objects.requireNonNull(state, "state");
        return state.maskColorRgba().alpha() <= hideAlphaThreshold ? SoloPresetMode.HIDE : SoloPresetMode.DIM;
    }

    private static String requireString(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Expected non-blank string for key: " + key);
        }
        return text;
    }

    private static boolean requireBoolean(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException("Expected boolean for key: " + key);
        }
        return flag;
    }

    private static float requireUnitFloat(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("Expected number for key: " + key);
        }
        final float result = number.floatValue();
        if (!Float.isFinite(result) || result < 0.0f || result > 1.0f) {
            throw new IllegalArgumentException("Expected finite number in [0.0, 1.0] for key: " + key);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> requireObject(final Map<String, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof Map<?, ?> nested)) {
            throw new IllegalArgumentException("Expected object for key: " + key);
        }
        return (Map<String, ?>) nested;
    }
}
