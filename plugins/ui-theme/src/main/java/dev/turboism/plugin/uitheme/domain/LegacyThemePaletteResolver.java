package dev.turboism.plugin.uitheme.domain;

import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearancePalette;
import dev.turboism.sdk.appearance.AppearanceRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Converts legacy package colors into the bounded semantic SDK appearance palette. */
public final class LegacyThemePaletteResolver {

    private static final Map<String, List<String>> SLOT_KEYS = Map.ofEntries(
            Map.entry("accent", List.of("accent", "CubismCommon.blue", "Component.accentColor")),
            Map.entry("background", List.of("CubismCommon.background", "Panel.background")),
            Map.entry("surface", List.of("CubismCommon.surface", "Table.background", "Button.background")),
            Map.entry("inputBackground", List.of("CubismCommon.inputBackground", "TextField.background")),
            Map.entry("foreground", List.of("CubismCommon.foreground", "Label.foreground")),
            Map.entry("mutedForeground", List.of("CubismCommon.mutedForeground")),
            Map.entry("selectionBackground", List.of("CubismCommon.selectionBackground", "Table.selectionBackground")),
            Map.entry("selectionForeground", List.of("CubismCommon.selectionForeground", "Table.selectionForeground")),
            Map.entry("border", List.of("CubismCommon.border", "Separator.foreground")),
            Map.entry("glViewportBackground", List.of("CubismCommon.gl.viewArea.background")));

    private LegacyThemePaletteResolver() {}

    /**
     * Projects a legacy theme package's free-form color map onto the bounded semantic palette the
     * SDK accepts.
     *
     * <p>Each semantic slot has an ordered list of legacy keys; the first non-blank value found
     * wins, and slots with no match keep the base-appropriate default, so the result is always a
     * complete palette. Values are then normalized through {@link ThemePaletteGenerator}. A
     * package's {@code ANY} base maps to the host's native appearance rather than to a fixed
     * light or dark.
     *
     * @param data the decoded legacy package; must not be null
     * @param expectedRevision the appearance revision the caller expects to still be current,
     *                         carried through for the host's optimistic-concurrency check
     * @return a complete appearance request for this theme
     * @throws NullPointerException if {@code data} is null
     */
    public static AppearanceRequest resolve(final ThemePackageData data, final long expectedRevision) {
        Objects.requireNonNull(data, "data");
        return resolve(data.metadata().id(), data.metadata().base(), data.colors(), expectedRevision);
    }

    /**
     * Keeps native interface colors while applying deformer overrides.
     *
     * @param colors the colors
     * @param revision the revision
     * @return the native deformers
     */
    public static AppearanceRequest nativeDeformers(Map<String, String> colors, long revision) {
        return resolve(AppearanceRequest.NATIVE_ID, ThemeBase.ANY, colors, revision);
    }

    private static AppearanceRequest resolve(
            String id, ThemeBase themeBase, Map<String, String> colors, long expectedRevision) {
        final LinkedHashMap<String, String> slots =
                new LinkedHashMap<>(ThemePaletteGenerator.fallbackDefaults(themeBase));
        for (String slot : ThemePaletteGenerator.slotOrder()) {
            first(colors, SLOT_KEYS.get(slot)).ifPresent(value -> slots.put(slot, value));
        }
        final ThemePaletteGenerator.Result normalized =
                ThemePaletteGenerator.generate(slots, Map.of(), java.util.Set.of());
        final Map<String, String> values = normalized.slotValues();
        return new AppearanceRequest(
                id,
                base(themeBase),
                new AppearancePalette(
                        values.get("accent"),
                        values.get("background"),
                        values.get("surface"),
                        values.get("inputBackground"),
                        values.get("foreground"),
                        values.get("mutedForeground"),
                        values.get("selectionBackground"),
                        values.get("selectionForeground"),
                        values.get("border"),
                        values.get("glViewportBackground")),
                expectedRevision,
                dev.turboism.sdk.appearance.DeformerPart.read(colors));
    }

    private static java.util.Optional<String> first(final Map<String, String> colors, final List<String> keys) {
        for (String key : keys) {
            final String value = colors.get(key);
            if (value != null && !value.isBlank()) {
                return java.util.Optional.of(value);
            }
        }
        return java.util.Optional.empty();
    }

    private static AppearanceBase base(final ThemeBase base) {
        return switch (base) {
            case LIGHT -> AppearanceBase.LIGHT;
            case DARK -> AppearanceBase.DARK;
            case ANY -> AppearanceBase.NATIVE;
        };
    }
}
