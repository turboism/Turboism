package dev.turboism.sdk.ui;

import java.util.List;
import java.util.Objects;

/**
 * One bounded SDK-owned option rendered by a runtime-owned choice dialog.
 *
 * @param id the ID
 * @param label the label
 * @param detail the detail
 * @param enabled the enabled
 * @param detailRows the detail rows
 */
public record ChoiceDialogOption(
        String id, String label, String detail, boolean enabled, List<ChoiceDialogDetailRow> detailRows) {
    /**
     * Creates a new {@code ChoiceDialogOption} instance.
     *
     * @param id the ID
     * @param label the label
     * @param detail the detail
     * @param enabled the enabled
     * @param detailRows the detail rows
     */
    public ChoiceDialogOption {
        id = UiContracts.requireBoundedText(id, "id", UiContracts.MAX_ID_LENGTH);
        label = UiContracts.requireBoundedText(label, "label", UiContracts.MAX_TITLE_LENGTH);
        detail = UiContracts.requireLengthAtMost(detail, "detail", UiContracts.MAX_TEXT_VALUE_LENGTH);
        detailRows = List.copyOf(Objects.requireNonNull(detailRows, "detailRows"));
        if (detailRows.size() > UiContracts.MAX_DETAIL_ROWS) {
            throw new IllegalArgumentException(
                    "detailRows must contain at most " + UiContracts.MAX_DETAIL_ROWS + " entries");
        }
    }

    /**
     * Creates a new {@code ChoiceDialogOption} instance.
     *
     * @param id the ID
     * @param label the label
     * @param detail the detail
     * @param enabled the enabled
     */
    public ChoiceDialogOption(final String id, final String label, final String detail, final boolean enabled) {
        this(id, label, detail, enabled, List.of());
    }
}
