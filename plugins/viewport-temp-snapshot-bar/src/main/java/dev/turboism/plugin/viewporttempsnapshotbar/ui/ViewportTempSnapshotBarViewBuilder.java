package dev.turboism.plugin.viewporttempsnapshotbar.ui;

import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds the declarative single-row {@link HorizontalStripView} for the Viewport Temp Snapshot Bar.
 */
public final class ViewportTempSnapshotBarViewBuilder {

    /** Global action IDs toggling display of temporary snapshot slots 1 through 4. */
    public static final List<String> ACTION_SLOT_TOGGLE = List.of(
            "viewport-temp-snapshot-bar.slot.1.toggle",
            "viewport-temp-snapshot-bar.slot.2.toggle",
            "viewport-temp-snapshot-bar.slot.3.toggle",
            "viewport-temp-snapshot-bar.slot.4.toggle");

    /** Global action IDs saving the modeling canvas into temporary snapshot slots 1 through 4. */
    public static final List<String> ACTION_SLOT_SAVE = List.of(
            "viewport-temp-snapshot-bar.slot.1.save",
            "viewport-temp-snapshot-bar.slot.2.save",
            "viewport-temp-snapshot-bar.slot.3.save",
            "viewport-temp-snapshot-bar.slot.4.save");

    /** Global action ID hiding whichever temporary snapshot slot is currently visible. */
    public static final String ACTION_HIDE = "viewport-temp-snapshot-bar.hide";

    /** Global action ID manually refreshing temporary snapshot state from the host. */
    public static final String ACTION_REFRESH = "viewport-temp-snapshot-bar.refresh";

    /** Internal widget action ID dispatched by the compact snapshot action menu button. */
    public static final String ACTION_MENU = "viewport-temp-snapshot-bar.menu";

    /** Menu item payload prefix for saving a specific slot ({@code "save:0"}..{@code "save:3"}). */
    public static final String MENU_VALUE_SAVE_PREFIX = "save:";

    /** Menu item payload for manually refreshing snapshot state. */
    public static final String MENU_VALUE_REFRESH = "refresh";

    /** Control IDs for slot chip buttons 1 through 4. */
    public static final List<String> CONTROL_SLOT_IDS = List.of(
            "viewport-temp-snapshot-bar.slot.1",
            "viewport-temp-snapshot-bar.slot.2",
            "viewport-temp-snapshot-bar.slot.3",
            "viewport-temp-snapshot-bar.slot.4");

    /** Chip button control identifier for hiding the active temporary snapshot overlay. */
    public static final String CONTROL_HIDE_ID = "viewport-temp-snapshot-bar.hide";

    /** Menu button control identifier for manual refresh and slot save menu actions. */
    public static final String CONTROL_MENU_ID = "viewport-temp-snapshot-bar.menu";

    private static final String DROPDOWN_GLYPH = " \u25BE";

    private final PluginLocalization localization;

    /**
     * Creates a new view builder.
     *
     * @param localization plugin localization catalog
     */
    public ViewportTempSnapshotBarViewBuilder(final PluginLocalization localization) {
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
     * Builds the compact single-row temporary snapshot strip view for the current state.
     *
     * @param state live modeling temporary snapshot state
     * @return declarative {@link HorizontalStripView}
     */
    public HorizontalStripView build(final TempSnapshotState state) {
        Objects.requireNonNull(state, "state");

        final TempSnapshotSlotState[] orderedSlots = orderedSlots(state);
        final List<HorizontalStripView.Item> items = new ArrayList<>(ModelingTempSnapshotService.SLOT_COUNT + 2);

        for (int slotIndex = 0; slotIndex < ModelingTempSnapshotService.SLOT_COUNT; slotIndex++) {
            items.add(buildSlotChip(orderedSlots[slotIndex]));
        }

        final boolean anyVisible = state.visibleSlotIndex() >= 0;
        final String hideTooltip = anyVisible
                ? format(
                        "tempsnapshot.hide.tooltip.active",
                        "Hide temporary snapshot overlay (Slot {0} is currently visible).",
                        state.visibleSlotIndex() + 1)
                : text("tempsnapshot.hide.tooltip.inactive", "No temporary snapshot overlay is currently visible.");
        items.add(new HorizontalStripView.ChipButton(
                CONTROL_HIDE_ID,
                text("tempsnapshot.hide.label", "Hide"),
                null,
                hideTooltip,
                "hide",
                ACTION_HIDE,
                "",
                false,
                anyVisible));

        final List<HorizontalStripView.MenuItem> menuItems =
                new ArrayList<>(ModelingTempSnapshotService.SLOT_COUNT + 1);
        for (int slotIndex = 0; slotIndex < ModelingTempSnapshotService.SLOT_COUNT; slotIndex++) {
            final TempSnapshotSlotState slot = orderedSlots[slotIndex];
            final int displayNumber = slotIndex + 1;
            menuItems.add(new HorizontalStripView.MenuItem(
                    MENU_VALUE_SAVE_PREFIX + slotIndex,
                    format("tempsnapshot.menu.saveSlot", "Save Slot {0}", displayNumber),
                    null,
                    slot.savePending(),
                    true));
        }
        menuItems.add(new HorizontalStripView.MenuItem(
                MENU_VALUE_REFRESH, text("tempsnapshot.menu.refresh", "Refresh Snapshot State"), null, false, true));

        items.add(new HorizontalStripView.MenuButton(
                CONTROL_MENU_ID,
                text("tempsnapshot.menu.label", "Snap") + DROPDOWN_GLYPH,
                null,
                text("tempsnapshot.menu.tooltip", "Save a temporary snapshot slot or refresh status"),
                menuItems,
                ACTION_MENU,
                true));

        return new HorizontalStripView(items);
    }

    private HorizontalStripView.ChipButton buildSlotChip(final TempSnapshotSlotState slot) {
        final int slotIndex = slot.slotIndex();
        final int displayNumber = slotIndex + 1;
        final String label;
        final String tooltip;
        final boolean emphasized;

        if (slot.savePending()) {
            label = format("tempsnapshot.slot.pending", "S{0}...", displayNumber);
            tooltip = format(
                    "tempsnapshot.slot.tooltip.pending",
                    "Slot {0}: Capture pending on next render pass. Shift+Click or Right-Click to save again.",
                    displayNumber);
            emphasized = slot.visible();
        } else if (slot.visible()) {
            label = format("tempsnapshot.slot.visible", "S{0} \u25CF", displayNumber);
            tooltip = format(
                    "tempsnapshot.slot.tooltip.visible",
                    "Slot {0}: Visible. Click to hide; Shift+Click or Right-Click to overwrite.",
                    displayNumber);
            emphasized = true;
        } else if (slot.saved()) {
            label = format("tempsnapshot.slot.saved", "S{0}", displayNumber);
            tooltip = format(
                    "tempsnapshot.slot.tooltip.saved",
                    "Slot {0}: Saved. Click to show; Shift+Click or Right-Click to overwrite.",
                    displayNumber);
            emphasized = false;
        } else {
            label = format("tempsnapshot.slot.empty", "S{0} \u25CB", displayNumber);
            tooltip = format(
                    "tempsnapshot.slot.tooltip.empty",
                    "Slot {0}: Empty. Click to capture current modeling canvas.",
                    displayNumber);
            emphasized = false;
        }

        final String primaryActionId =
                slot.saved() ? ACTION_SLOT_TOGGLE.get(slotIndex) : ACTION_SLOT_SAVE.get(slotIndex);
        final String secondaryActionId = ACTION_SLOT_SAVE.get(slotIndex);

        return new HorizontalStripView.ChipButton(
                CONTROL_SLOT_IDS.get(slotIndex),
                label,
                null,
                tooltip,
                "slot:" + slotIndex,
                primaryActionId,
                secondaryActionId,
                emphasized,
                true);
    }

    private static TempSnapshotSlotState[] orderedSlots(final TempSnapshotState state) {
        final TempSnapshotSlotState[] ordered = new TempSnapshotSlotState[ModelingTempSnapshotService.SLOT_COUNT];
        for (final TempSnapshotSlotState slot : state.slots()) {
            if (slot != null && slot.slotIndex() >= 0 && slot.slotIndex() < ordered.length) {
                ordered[slot.slotIndex()] = slot;
            }
        }
        for (int i = 0; i < ordered.length; i++) {
            if (ordered[i] == null) {
                ordered[i] = new TempSnapshotSlotState(
                        i, false, state.visibleSlotIndex() == i, state.pendingSaveSlotIndex() == i);
            }
        }
        return ordered;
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
