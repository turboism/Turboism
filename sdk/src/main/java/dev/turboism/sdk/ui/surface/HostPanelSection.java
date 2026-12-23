package dev.turboism.sdk.ui.surface;

import java.util.List;
import java.util.Objects;

/** Immutable description of one titled section mounted inside a native host panel slot. */
public record HostPanelSection(
        String id, String title, String tooltip, SectionTone tone, boolean clickableHeader, List<HostPanelItem> items) {

    public HostPanelSection {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(tone, "tone");
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }
}
