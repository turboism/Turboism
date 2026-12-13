package dev.turboism.sdk.ui.settings;

import java.util.Objects;

/** Primary operation offered by a rejected settings change. */
public record SettingsDecisionAction(String label, SettingsAction action) {

    public SettingsDecisionAction {
        label = SettingsContracts.requireText(label, "label", SettingsContracts.MAX_LABEL_LENGTH);
        action = Objects.requireNonNull(action, "action");
    }
}
