package dev.turboism.plugin.viewportsolobar.ui;

import dev.turboism.plugin.viewportsolobar.model.SoloPresetMode;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds the declarative single-row {@link HorizontalStripView} for the Viewport Solo Bar.
 */
public final class ViewportSoloBarViewBuilder {

    /** Global action ID toggling modeling-view solo mode. */
    public static final String ACTION_TOGGLE = "viewport-solo-bar.toggle";

    /** Global action ID updating solo targets from the current selection. */
    public static final String ACTION_UPDATE_TARGETS = "viewport-solo-bar.update-targets";

    /** Global action ID selecting the {@code Dim} background preset. */
    public static final String ACTION_MODE_DIM = "viewport-solo-bar.mode.dim";

    /** Global action ID selecting the {@code Hide} background preset. */
    public static final String ACTION_MODE_HIDE = "viewport-solo-bar.mode.hide";

    /** Internal widget action ID dispatched by the preset dropdown menu button. */
    public static final String ACTION_PRESET_MENU = "viewport-solo-bar.preset-menu";

    /** Menu item payload selecting the {@code Dim} preset. */
    public static final String MENU_VALUE_MODE_DIM = "mode:dim";

    /** Menu item payload selecting the {@code Hide} preset. */
    public static final String MENU_VALUE_MODE_HIDE = "mode:hide";

    /** Menu item payload toggling Cubism 5.3.00+ {@code applyOpacity}. */
    public static final String MENU_VALUE_TOGGLE_OPACITY = "toggle:applyOpacity";

    /** Menu item payload toggling Cubism 5.3.00+ {@code applyColor}. */
    public static final String MENU_VALUE_TOGGLE_COLOR = "toggle:applyColor";

    /** Chip button control identifier for solo toggling. */
    public static final String CONTROL_TOGGLE_ID = "viewport-solo-bar.toggle";

    /** Menu button control identifier for preset and display-control selection. */
    public static final String CONTROL_PRESET_ID = "viewport-solo-bar.preset";

    private static final String DROPDOWN_GLYPH = " \u25BE";

    private final PluginLocalization localization;

    /**
     * Creates a new view builder.
     *
     * @param localization plugin localization catalog
     */
    public ViewportSoloBarViewBuilder(final PluginLocalization localization) {
        this.localization = Objects.requireNonNull(localization, "localization");
    }

    /**
     * Returns an empty {@link HorizontalStripView} used when the strip is hidden.
     *
     * @return empty strip view
     */
    public static HorizontalStripView emptyView() {
        return HorizontalStripView.empty();
    }

    /**
     * Builds the compact single-row solo strip view for the current solo state and preset mode.
     *
     * @param state live modeling solo state snapshot
     * @param activeMode active preset mode ({@code Dim} or {@code Hide})
     * @param hasSelection whether at least one model object is currently selected
     * @return declarative {@link HorizontalStripView}
     */
    public HorizontalStripView build(
            final ModelingSoloState state, final SoloPresetMode activeMode, final boolean hasSelection) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(activeMode, "activeMode");

        final int targetCount = state.targetObjectIds().size();
        final String chipLabel = state.active()
                ? format("solo.chip.active", "Solo ({0})", targetCount)
                : text("solo.chip.inactive", "Solo");
        final String chipTooltip;
        if (state.active()) {
            chipTooltip = format(
                    "solo.chip.tooltip.active",
                    "Solo active ({0} targets). Click to exit solo; Shift+Click or Right-Click to replace targets"
                            + " with current selection.",
                    targetCount);
        } else if (hasSelection) {
            chipTooltip = text("solo.chip.tooltip.inactive", "Click to isolate current selection in solo mode.");
        } else {
            chipTooltip =
                    text("solo.chip.tooltip.empty", "Select one or more model objects to isolate in solo mode.");
        }

        final HorizontalStripView.ChipButton toggleChip = new HorizontalStripView.ChipButton(
                CONTROL_TOGGLE_ID,
                chipLabel,
                null,
                chipTooltip,
                "toggle",
                ACTION_TOGGLE,
                ACTION_UPDATE_TARGETS,
                state.active(),
                true);

        final List<HorizontalStripView.MenuItem> menuItems = new ArrayList<>();
        menuItems.add(new HorizontalStripView.MenuItem(
                MENU_VALUE_MODE_DIM,
                text("solo.preset.menu.dim", "Dim Background"),
                null,
                activeMode == SoloPresetMode.DIM,
                true));
        menuItems.add(new HorizontalStripView.MenuItem(
                MENU_VALUE_MODE_HIDE,
                text("solo.preset.menu.hide", "Hide Background"),
                null,
                activeMode == SoloPresetMode.HIDE,
                true));

        if (state.supportsDisplayControls()) {
            menuItems.add(new HorizontalStripView.MenuItem(
                    MENU_VALUE_TOGGLE_OPACITY,
                    text("solo.display.applyOpacity", "Apply Opacity (5.3+)"),
                    null,
                    state.applyOpacity().orElse(false),
                    true));
            menuItems.add(new HorizontalStripView.MenuItem(
                    MENU_VALUE_TOGGLE_COLOR,
                    text("solo.display.applyColor", "Apply Color (5.3+)"),
                    null,
                    state.applyColor().orElse(false),
                    true));
        }

        final String presetShortLabel = activeMode == SoloPresetMode.HIDE
                ? text("solo.preset.hide", "Hide")
                : text("solo.preset.dim", "Dim");
        final HorizontalStripView.MenuButton presetButton = new HorizontalStripView.MenuButton(
                CONTROL_PRESET_ID,
                presetShortLabel + DROPDOWN_GLYPH,
                null,
                text("solo.preset.tooltip", "Choose solo background preset (Dim or Hide)"),
                menuItems,
                ACTION_PRESET_MENU,
                true);

        return new HorizontalStripView(List.of(toggleChip, presetButton));
    }

    private String text(final String key, final String fallback) {
        if (localization.isAvailable() && localization.contains(key)) {
            final String resolved = localization.text(key, fallback);
            if (resolved != null && !resolved.isBlank()) {
                return resolved;
            }
        }
        return fallback;
    }

    private String format(final String key, final String fallbackPattern, final Object... args) {
        if (localization.isAvailable() && localization.contains(key)) {
            final String formatted = localization.format(key, args);
            if (formatted != null && !formatted.isBlank()) {
                return formatted;
            }
        }
        String result = fallbackPattern;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
    }
}
