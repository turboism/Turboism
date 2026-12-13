package dev.turboism.sdk.ui;

/** One structured label/value row rendered in a runtime choice-dialog detail panel. */
public record ChoiceDialogDetailRow(String label, String value, String url) {
    public ChoiceDialogDetailRow {
        label = UiContracts.requireRangeText(label, "label", UiContracts.MAX_LABEL_LENGTH);
        value = UiContracts.requireLengthAtMost(value, "value", UiContracts.MAX_TEXT_VALUE_LENGTH);
        url = UiContracts.requireLengthAtMost(url == null ? "" : url, "url", UiContracts.MAX_URL_LENGTH);
    }
}
