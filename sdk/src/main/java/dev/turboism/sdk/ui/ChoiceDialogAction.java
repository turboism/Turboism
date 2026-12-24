package dev.turboism.sdk.ui;

/**
 * One secondary action button rendered inside a runtime choice dialog.
 *
 * @param id the ID
 * @param label the label
 */
public record ChoiceDialogAction(String id, String label) {
    /**
     * Creates a new {@code ChoiceDialogAction} instance.
     *
     * @param id the ID
     * @param label the label
     */
    public ChoiceDialogAction {
        id = UiContracts.requireRangeText(id, "id", UiContracts.MAX_ACTION_LABEL_LENGTH);
        label = UiContracts.requireRangeText(label, "label", UiContracts.MAX_ACTION_LABEL_LENGTH);
    }
}
