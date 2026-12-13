package dev.turboism.sdk.ui.settings;

import java.util.Objects;
import java.util.OptionalInt;

/** One plugin-owned control placed inside a named settings tab. */
public record SettingsContribution(String id, SettingsTab tab, OptionalInt index, SettingsControl control) {
    public SettingsContribution {
        id = SettingsContracts.requireContributionId(id);
        tab = Objects.requireNonNull(tab, "tab");
        index = Objects.requireNonNull(index, "index");
        control = Objects.requireNonNull(control, "control");
    }

    public SettingsContribution(final String id, final SettingsTab tab, final SettingsControl control) {
        this(id, tab, OptionalInt.empty(), control);
    }
}
