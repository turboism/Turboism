package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.NativeLabelColorState;
import dev.turboism.sdk.ui.appearance.PaletteEntry;
import dev.turboism.sdk.ui.appearance.PaletteEntryState;
import dev.turboism.sdk.ui.appearance.PresetColor;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Parses, serializes, and tracks native Cubism label colors and optional Turboism palette label
 * text-color overrides for MCP tools.
 */
public final class McpLabelStyleSupport implements AutoCloseable {

    /** Cross-package constant or field for field label color. */
    public static final String FIELD_LABEL_COLOR = "labelColor";
    /** Cross-package constant or field for field label text color. */
    public static final String FIELD_LABEL_TEXT_COLOR = "labelTextColor";

    /** Cross-package constant or field for palette parameter group. */
    public static final String PALETTE_PARAMETER_GROUP = "PARAMETER_GROUP";
    /** Cross-package constant or field for palette parameter. */
    public static final String PALETTE_PARAMETER = "PARAMETER";
    /** Cross-package constant or field for palette part. */
    public static final String PALETTE_PART = "PART";
    /** Cross-package constant or field for palette deformer. */
    public static final String PALETTE_DEFORMER = "DEFORMER";
    /** Cross-package constant or field for palette art mesh. */
    public static final String PALETTE_ART_MESH = "ART_MESH";

    private static final String TYPE_DEFAULT = "default";
    private static final String TYPE_NONE = "none";
    private static final String TYPE_PRESET = "preset";
    private static final String TYPE_CUSTOM = "custom";

    private static final String KEY_TYPE = "type";
    private static final String KEY_PRESET = "preset";
    private static final String KEY_HEX = "hex";
    private static final String KEY_COLOR = "color";
    private static final String KEY_ACTUAL_HEX = "actualHex";
    private static final String KEY_ACTUAL_COLOR = "actualColor";
    private static final String KEY_OVERRIDDEN = "overridden";
    private static final String KEY_RED = "red";
    private static final String KEY_GREEN = "green";
    private static final String KEY_BLUE = "blue";
    private static final String KEY_ALPHA = "alpha";

    private static final String PRESET_RED = "red";
    private static final String PRESET_ORANGE = "orange";
    private static final String PRESET_YELLOW = "yellow";
    private static final String PRESET_GREEN = "green";
    private static final String PRESET_BLUE = "blue";
    private static final String PRESET_PURPLE = "purple";
    private static final String PRESET_GRAY = "gray";

    private static final Map<String, PresetColor> NATIVE_PRESETS = Map.of(
            PRESET_RED, PresetColor.RED,
            PRESET_ORANGE, PresetColor.ORANGE,
            PRESET_YELLOW, PresetColor.YELLOW,
            PRESET_GREEN, PresetColor.GREEN,
            PRESET_BLUE, PresetColor.BLUE,
            PRESET_PURPLE, PresetColor.PURPLE,
            PRESET_GRAY, PresetColor.GRAY);

    private static final Map<String, String> TEXT_PRESET_HEX = Map.of(
            PRESET_RED, "#E53935",
            PRESET_ORANGE, "#FF9800",
            PRESET_YELLOW, "#FDD835",
            PRESET_GREEN, "#4CAF50",
            PRESET_BLUE, "#2196F3",
            PRESET_PURPLE, "#9C27B0",
            PRESET_GRAY, "#9E9E9E");

    private static final List<String> PRESET_NAMES = List.of(
            PRESET_RED,
            PRESET_ORANGE,
            PRESET_YELLOW,
            PRESET_GREEN,
            PRESET_BLUE,
            PRESET_PURPLE,
            PRESET_GRAY,
            PRESET_RED.toUpperCase(Locale.ROOT),
            PRESET_ORANGE.toUpperCase(Locale.ROOT),
            PRESET_YELLOW.toUpperCase(Locale.ROOT),
            PRESET_GREEN.toUpperCase(Locale.ROOT),
            PRESET_BLUE.toUpperCase(Locale.ROOT),
            PRESET_PURPLE.toUpperCase(Locale.ROOT),
            PRESET_GRAY.toUpperCase(Locale.ROOT));

    private static final int MAX_COLOR_TEXT_LENGTH = 64;
    private static final int MAX_HEX_TEXT_LENGTH = 16;
    private static final int RGB_HEX_LENGTH = 6;
    private static final int RGBA_HEX_LENGTH = 8;
    private static final int HEX_RADIX = 16;
    private static final int BYTE_MASK = 0xFF;
    private static final float CHANNEL_MAX = 255.0F;
    private static final float MIN_UNIT = 0.0F;
    private static final float MAX_UNIT = 1.0F;
    private static final String KEY_SEPARATOR = ":";

    private final ConcurrentHashMap<String, Registration> textColorRegistrations = new ConcurrentHashMap<>();

    /**
     * Parses a native Cubism label-color payload into a typed {@link NativeLabelColor}.
     *
     * @param raw the raw
     * @return the result
     */
    public static NativeLabelColor parseNativeLabelColor(final Object raw) {
        if (raw == null) {
            return new NativeLabelColor.Default();
        }
        if (raw instanceof String text) {
            final String trimmed = text.strip();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("labelColor must not be blank");
            }
            final String lower = trimmed.toLowerCase(Locale.ROOT);
            if (TYPE_DEFAULT.equals(lower) || TYPE_NONE.equals(lower)) {
                return new NativeLabelColor.Default();
            }
            final PresetColor preset = NATIVE_PRESETS.get(lower);
            if (preset != null) {
                return new NativeLabelColor.Preset(preset);
            }
            if (trimmed.startsWith("#")) {
                return new NativeLabelColor.Custom(parseHexColor(trimmed, FIELD_LABEL_COLOR));
            }
            throw new IllegalArgumentException(
                    "labelColor must be default, none, a preset (red..gray), or #RRGGBB[#AA]");
        }
        final Map<?, ?> map = requireMap(raw, FIELD_LABEL_COLOR);
        if (!map.containsKey(KEY_TYPE)) {
            return new NativeLabelColor.Custom(parseRgbaMap(map, FIELD_LABEL_COLOR));
        }
        final String type = requireString(map.get(KEY_TYPE), "labelColor.type").toLowerCase(Locale.ROOT);
        return switch (type) {
            case TYPE_DEFAULT, TYPE_NONE -> new NativeLabelColor.Default();
            case TYPE_PRESET -> {
                final String name =
                        requireString(map.get(KEY_PRESET), "labelColor.preset").toLowerCase(Locale.ROOT);
                final PresetColor preset = NATIVE_PRESETS.get(name);
                if (preset == null) {
                    throw new IllegalArgumentException("Unsupported labelColor preset: " + name);
                }
                yield new NativeLabelColor.Preset(preset);
            }
            case TYPE_CUSTOM -> {
                if (map.containsKey(KEY_HEX)) {
                    yield new NativeLabelColor.Custom(
                            parseHexColor(requireString(map.get(KEY_HEX), "labelColor.hex"), FIELD_LABEL_COLOR));
                }
                yield new NativeLabelColor.Custom(parseRgbaMap(map, FIELD_LABEL_COLOR));
            }
            default -> throw new IllegalArgumentException("labelColor.type must be default, none, preset, or custom");
        };
    }

    /**
     * Parses an optional palette label text-color override; empty clears any active override.
     *
     * @param raw the raw
     * @return the result
     */
    public static Optional<UiColor> parseOptionalTextColor(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (raw instanceof String text) {
            final String trimmed = text.strip();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("labelTextColor must not be blank");
            }
            final String lower = trimmed.toLowerCase(Locale.ROOT);
            if (TYPE_DEFAULT.equals(lower) || TYPE_NONE.equals(lower)) {
                return Optional.empty();
            }
            final String presetHex = TEXT_PRESET_HEX.get(lower);
            if (presetHex != null) {
                return Optional.of(parseHexColor(presetHex, FIELD_LABEL_TEXT_COLOR));
            }
            if (trimmed.startsWith("#")) {
                return Optional.of(parseHexColor(trimmed, FIELD_LABEL_TEXT_COLOR));
            }
            throw new IllegalArgumentException(
                    "labelTextColor must be default, none, a preset (red..gray), or #RRGGBB[#AA]");
        }
        final Map<?, ?> map = requireMap(raw, FIELD_LABEL_TEXT_COLOR);
        if (!map.containsKey(KEY_TYPE)) {
            return Optional.of(parseRgbaMap(map, FIELD_LABEL_TEXT_COLOR));
        }
        final String type =
                requireString(map.get(KEY_TYPE), "labelTextColor.type").toLowerCase(Locale.ROOT);
        return switch (type) {
            case TYPE_DEFAULT, TYPE_NONE -> Optional.empty();
            case TYPE_PRESET -> {
                final String name = requireString(map.get(KEY_PRESET), "labelTextColor.preset")
                        .toLowerCase(Locale.ROOT);
                final String presetHex = TEXT_PRESET_HEX.get(name);
                if (presetHex == null) {
                    throw new IllegalArgumentException("Unsupported labelTextColor preset: " + name);
                }
                yield Optional.of(parseHexColor(presetHex, FIELD_LABEL_TEXT_COLOR));
            }
            case TYPE_CUSTOM -> {
                if (map.containsKey(KEY_HEX)) {
                    yield Optional.of(parseHexColor(
                            requireString(map.get(KEY_HEX), "labelTextColor.hex"), FIELD_LABEL_TEXT_COLOR));
                }
                yield Optional.of(parseRgbaMap(map, FIELD_LABEL_TEXT_COLOR));
            }
            default ->
                throw new IllegalArgumentException("labelTextColor.type must be default, none, preset, or custom");
        };
    }

    /**
     * Installs or clears the MCP-owned label text-color override on one palette entry.
     *
     * <p>Replaces any earlier registration for the same target so repeated writes never leak
     * overrides inside {@code PaletteAppearanceCoordinator}.</p>
     * @param paletteKey the palette key
     * @param objectId the object id
     * @param entry the entry
     * @param color the color
     */
    public void applyTextColor(
            final String paletteKey,
            final String objectId,
            final Optional<PaletteEntry> entry,
            final Optional<UiColor> color) {
        Objects.requireNonNull(paletteKey, "paletteKey");
        Objects.requireNonNull(objectId, "objectId");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(color, "color");
        final String key = paletteKey + KEY_SEPARATOR + objectId;
        if (color.isEmpty()) {
            closeQuietly(textColorRegistrations.remove(key));
            return;
        }
        final PaletteEntry resolved = entry.orElseThrow(() -> new UnsupportedOperationException(
                "Palette label text color is unavailable for " + paletteKey + ":" + objectId));
        final Registration replacement = resolved.overrideTextColor(color.orElseThrow());
        final Registration previous = textColorRegistrations.put(key, replacement);
        closeQuietly(previous);
    }

    /**
     * Reads a native label-color state without failing when the host does not expose it.
     *
     * @param reader the reader
     * @return the result
     */
    public static Map<String, Object> safeReadNativeLabelColor(final Supplier<Optional<NativeLabelColorState>> reader) {
        try {
            return reader.get()
                    .map(McpLabelStyleSupport::serializeNativeLabelColor)
                    .orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Reads a palette entry's text-color override state without failing when unavailable.
     *
     * @param reader the reader
     * @return the result
     */
    public static Map<String, Object> safeReadTextColor(final Supplier<Optional<PaletteEntry>> reader) {
        try {
            return reader.get().map(McpLabelStyleSupport::serializeTextColor).orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Serializes one host {@link NativeLabelColorState} into a compact wire map. */
    static Map<String, Object> serializeNativeLabelColor(final NativeLabelColorState state) {
        Objects.requireNonNull(state, "state");
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        final NativeLabelColor value = state.labelColor();
        if (value instanceof NativeLabelColor.Default) {
            out.put(KEY_TYPE, TYPE_DEFAULT);
        } else if (value instanceof NativeLabelColor.Preset preset) {
            out.put(KEY_TYPE, TYPE_PRESET);
            out.put(KEY_PRESET, preset.color().name().toLowerCase(Locale.ROOT));
        } else if (value instanceof NativeLabelColor.Custom custom) {
            out.put(KEY_TYPE, TYPE_CUSTOM);
            out.put(KEY_HEX, toHex(custom.color()));
            out.put(KEY_COLOR, colorMap(custom.color()));
        }
        state.actualColor().ifPresent(actual -> {
            out.put(KEY_ACTUAL_HEX, toHex(actual));
            out.put(KEY_ACTUAL_COLOR, colorMap(actual));
        });
        return Map.copyOf(out);
    }

    /** Serializes one {@link PaletteEntry}'s resolved and observed text-color state. */
    static Map<String, Object> serializeTextColor(final PaletteEntry entry) {
        Objects.requireNonNull(entry, "entry");
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        final Optional<UiColor> resolved = entry.resolved().textColor();
        out.put(KEY_OVERRIDDEN, resolved.isPresent());
        resolved.ifPresent(color -> {
            out.put(KEY_HEX, toHex(color));
            out.put(KEY_COLOR, colorMap(color));
        });
        entry.actual().flatMap(PaletteEntryState::textColor).ifPresent(actual -> {
            out.put(KEY_ACTUAL_HEX, toHex(actual));
            out.put(KEY_ACTUAL_COLOR, colorMap(actual));
        });
        return Map.copyOf(out);
    }

    /**
     * Input schema accepting string shortcuts, typed objects, or RGBA objects for native label colors.
     *
     * @return the result
     */
    public static Map<String, Object> labelColorInputSchema() {
        return colorInputSchema(false);
    }

    /**
     * Input schema accepting string shortcuts, typed objects, RGBA objects, or null to clear text color.
     *
     * @return the result
     */
    public static Map<String, Object> labelTextColorInputSchema() {
        return colorInputSchema(true);
    }

    /**
     * Output schema matching {@link #serializeNativeLabelColor(NativeLabelColorState)}.
     *
     * @return the result
     */
    public static Map<String, Object> labelColorOutputSchema() {
        final Map<String, Object> rgba = rgbaSchema();
        return object(
                properties(
                        entry(KEY_TYPE, enumSchema(List.of(TYPE_DEFAULT, TYPE_PRESET, TYPE_CUSTOM))),
                        entry(KEY_PRESET, enumSchema(PRESET_NAMES)),
                        entry(KEY_HEX, stringSchema()),
                        entry(KEY_COLOR, rgba),
                        entry(KEY_ACTUAL_HEX, stringSchema()),
                        entry(KEY_ACTUAL_COLOR, rgba)),
                List.of(KEY_TYPE));
    }

    /**
     * Output schema matching {@link #serializeTextColor(PaletteEntry)}.
     *
     * @return the result
     */
    public static Map<String, Object> labelTextColorOutputSchema() {
        final Map<String, Object> rgba = rgbaSchema();
        return object(
                properties(
                        entry(KEY_OVERRIDDEN, booleanSchema()),
                        entry(KEY_HEX, stringSchema()),
                        entry(KEY_COLOR, rgba),
                        entry(KEY_ACTUAL_HEX, stringSchema()),
                        entry(KEY_ACTUAL_COLOR, rgba)),
                List.of(KEY_OVERRIDDEN));
    }

    /** Releases every tracked MCP text-color override registration on server shutdown. */
    @Override
    public void close() {
        final List<Registration> active = new ArrayList<>(textColorRegistrations.values());
        textColorRegistrations.clear();
        for (Registration registration : active) {
            closeQuietly(registration);
        }
    }

    private static Map<String, Object> colorInputSchema(final boolean nullable) {
        final Map<String, Object> unit = Map.of("type", "number", "minimum", MIN_UNIT, "maximum", MAX_UNIT);
        final List<Map<String, Object>> branches = new ArrayList<>();
        branches.add(text(MAX_COLOR_TEXT_LENGTH));
        branches.add(object(
                properties(entry(KEY_TYPE, enumSchema(List.of(TYPE_DEFAULT, TYPE_NONE)))), List.of(KEY_TYPE)));
        branches.add(object(
                properties(entry(KEY_TYPE, constant(TYPE_PRESET)), entry(KEY_PRESET, enumSchema(PRESET_NAMES))),
                List.of(KEY_TYPE, KEY_PRESET)));
        branches.add(object(
                properties(entry(KEY_TYPE, constant(TYPE_CUSTOM)), entry(KEY_HEX, text(MAX_HEX_TEXT_LENGTH))),
                List.of(KEY_TYPE, KEY_HEX)));
        branches.add(object(
                properties(
                        entry(KEY_TYPE, constant(TYPE_CUSTOM)),
                        entry(KEY_RED, unit),
                        entry(KEY_GREEN, unit),
                        entry(KEY_BLUE, unit),
                        entry(KEY_ALPHA, unit)),
                List.of(KEY_TYPE, KEY_RED, KEY_GREEN, KEY_BLUE)));
        branches.add(object(
                properties(entry(KEY_RED, unit), entry(KEY_GREEN, unit), entry(KEY_BLUE, unit), entry(KEY_ALPHA, unit)),
                List.of(KEY_RED, KEY_GREEN, KEY_BLUE)));
        if (nullable) {
            branches.add(Map.of("type", "null"));
        }
        return Map.of("oneOf", List.copyOf(branches));
    }

    private static Map<String, Object> rgbaSchema() {
        return object(
                properties(
                        entry(KEY_RED, numberSchema()),
                        entry(KEY_GREEN, numberSchema()),
                        entry(KEY_BLUE, numberSchema()),
                        entry(KEY_ALPHA, numberSchema())),
                List.of(KEY_RED, KEY_GREEN, KEY_BLUE, KEY_ALPHA));
    }

    private static UiColor parseHexColor(final String hex, final String field) {
        final String trimmed = hex.strip();
        if (!trimmed.startsWith("#")) {
            throw new IllegalArgumentException(field + " hex color must start with '#'");
        }
        final String digits = trimmed.substring(1);
        if (digits.length() != RGB_HEX_LENGTH && digits.length() != RGBA_HEX_LENGTH) {
            throw new IllegalArgumentException(field + " hex color must be #RRGGBB or #RRGGBBAA");
        }
        final int red = parseHexByte(digits, 0, field);
        final int green = parseHexByte(digits, 2, field);
        final int blue = parseHexByte(digits, 4, field);
        final int alpha = digits.length() == RGBA_HEX_LENGTH ? parseHexByte(digits, 6, field) : BYTE_MASK;
        return new UiColor(red / CHANNEL_MAX, green / CHANNEL_MAX, blue / CHANNEL_MAX, alpha / CHANNEL_MAX);
    }

    private static int parseHexByte(final String digits, final int offset, final String field) {
        try {
            return Integer.parseInt(digits.substring(offset, offset + 2), HEX_RADIX);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException(field + " contains invalid hexadecimal digits", failure);
        }
    }

    private static UiColor parseRgbaMap(final Map<?, ?> map, final String field) {
        final float red = unitChannel(map.get(KEY_RED), field + ".red");
        final float green = unitChannel(map.get(KEY_GREEN), field + ".green");
        final float blue = unitChannel(map.get(KEY_BLUE), field + ".blue");
        final float alpha = map.containsKey(KEY_ALPHA) && map.get(KEY_ALPHA) != null
                ? unitChannel(map.get(KEY_ALPHA), field + ".alpha")
                : MAX_UNIT;
        return new UiColor(red, green, blue, alpha);
    }

    private static float unitChannel(final Object raw, final String field) {
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(field + " must be a number in [0, 1]");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value) || value < MIN_UNIT || value > MAX_UNIT) {
            throw new IllegalArgumentException(field + " must be finite and in [0, 1]");
        }
        return value;
    }

    private static Map<?, ?> requireMap(final Object raw, final String field) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be a string or object");
        }
        return map;
    }

    private static String requireString(final Object raw, final String field) {
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(field + " must be a non-blank string");
        }
        return text.strip();
    }

    private static Map<String, Object> colorMap(final UiColor color) {
        return linked(
                entry(KEY_RED, (double) color.red()),
                entry(KEY_GREEN, (double) color.green()),
                entry(KEY_BLUE, (double) color.blue()),
                entry(KEY_ALPHA, (double) color.alpha()));
    }

    static String toHex(final UiColor color) {
        final int red = Math.round(color.red() * CHANNEL_MAX) & BYTE_MASK;
        final int green = Math.round(color.green() * CHANNEL_MAX) & BYTE_MASK;
        final int blue = Math.round(color.blue() * CHANNEL_MAX) & BYTE_MASK;
        final int alpha = Math.round(color.alpha() * CHANNEL_MAX) & BYTE_MASK;
        return alpha == BYTE_MASK
                ? String.format(Locale.ROOT, "#%02X%02X%02X", red, green, blue)
                : String.format(Locale.ROOT, "#%02X%02X%02X%02X", red, green, blue, alpha);
    }

    private static void closeQuietly(final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (Exception ignored) {
            // Replacement or shutdown cleanup stays best-effort so later overrides proceed.
        }
    }
}
