package dev.turboism.ui.menu;

import dev.turboism.internal.Requirements;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/**
 * Complete deterministic snapshot of one top-level menu (plugin-owned or shared reserved root).
 *
 * @param menuId the menu id
 * @param label the label
 * @param items the items
 */
public record TopMenuDescriptor(String menuId, String label, List<TopMenuItemDescriptor> items) {
    /**
     * Creates a new {@code TopMenuDescriptor} instance.
     *
     * @param menuId the menu id
     * @param label the label
     * @param items the items
     */
    public TopMenuDescriptor {
        menuId = Requirements.text(menuId, "menuId");
        label = Requirements.text(label, "label");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        if (items.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
    }

    static TopMenuDescriptor owned(final String rootLabel, final List<TopMenuItemDescriptor> items) {
        final String label = Requirements.text(rootLabel, "rootLabel");
        final List<TopMenuItemDescriptor> snapshot = List.copyOf(items);
        if (snapshot.isEmpty()
                || snapshot.stream().anyMatch(item -> !item.rootLabel().equals(label))) {
            throw new IllegalArgumentException("top-menu items must share one root label");
        }
        final String owner = snapshot.get(0).pluginId();
        final String encodedLabel =
                Base64.getUrlEncoder().withoutPadding().encodeToString(label.getBytes(StandardCharsets.UTF_8));
        return new TopMenuDescriptor("turboism.menu." + owner + "." + encodedLabel, label, snapshot);
    }

    /**
     * Reserved root menu aggregated across contributing plugins (the shared
     * Turboism root). Items keep their originating plugin identity and route
     * back to their owning plugin. {@code rootLabel} is the routing key items
     * were contributed under; {@code displayLabel} is the framework-localized
     * name actually shown in the menu bar.
     */
    static TopMenuDescriptor shared(
            final String rootLabel, final String displayLabel, final List<TopMenuItemDescriptor> items) {
        final String label = Requirements.text(rootLabel, "rootLabel");
        final String display = Requirements.text(displayLabel, "displayLabel");
        final List<TopMenuItemDescriptor> snapshot = List.copyOf(items);
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("items must not be empty");
        }
        if (snapshot.stream().anyMatch(item -> !item.rootLabel().equals(label))) {
            throw new IllegalArgumentException("shared top-menu items must share one root label");
        }
        final String encodedLabel =
                Base64.getUrlEncoder().withoutPadding().encodeToString(label.getBytes(StandardCharsets.UTF_8));
        return new TopMenuDescriptor("turboism.menu.shared." + encodedLabel, display, snapshot);
    }
}
