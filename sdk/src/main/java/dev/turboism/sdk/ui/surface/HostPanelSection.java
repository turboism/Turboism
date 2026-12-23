package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/**
 * Immutable description of one titled section mounted inside a native host panel slot.
 *
 * @param id the stable section identifier, never {@code null}
 * @param title the visible section heading, never {@code null}
 * @param tooltip the optional header tooltip, may be {@code null}
 * @param tone the theme-adaptive accent tone, never {@code null}
 * @param clickableHeader whether clicking the header dispatches a toggle callback
 * @param items the ordered items rendered inside the section, never {@code null}
 */
public record HostPanelSection(
        String id, String title, String tooltip, SectionTone tone, boolean clickableHeader, List<HostPanelItem> items) {

    /**
     * Validates required fields and defensively copies the item list.
     *
     * @param id the stable section identifier, never {@code null}
     * @param title the visible section heading, never {@code null}
     * @param tooltip the optional header tooltip, may be {@code null}
     * @param tone the theme-adaptive accent tone, never {@code null}
     * @param clickableHeader whether clicking the header dispatches a toggle callback
     * @param items the ordered items rendered inside the section, never {@code null}
     */
    public HostPanelSection {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(tone, "tone");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }
}
