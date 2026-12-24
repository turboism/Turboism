package dev.turboism.sdk.ui;

import java.util.List;
import java.util.Objects;

/**
 * One bounded text, select, or color field of a runtime-rendered form dialog.
 *
 * @param id the ID
 * @param label the label
 * @param value the value
 * @param kind the kind
 * @param options the options
 */
public record FormDialogField(String id, String label, String value, FormFieldKind kind, List<String> options) {
    /**
     * Creates a new {@code FormDialogField} instance.
     *
     * @param id the ID
     * @param label the label
     * @param value the value
     * @param kind the kind
     * @param options the options
     */
    public FormDialogField {
        id = UiContracts.requireRangeText(id, "id", UiContracts.MAX_ID_LENGTH);
        label = UiContracts.requireRangeText(label, "label", UiContracts.MAX_LABEL_LENGTH);
        value = UiContracts.requireLengthAtMost(value, "value", UiContracts.MAX_TEXT_VALUE_LENGTH);
        kind = Objects.requireNonNull(kind, "kind");
        options = List.copyOf(Objects.requireNonNull(options, "options"));
        if (options.size() > UiContracts.MAX_FIELD_OPTIONS) {
            throw new IllegalArgumentException(
                    "options must contain at most " + UiContracts.MAX_FIELD_OPTIONS + " entries");
        }
        if (kind == FormFieldKind.SELECT && options.isEmpty()) {
            throw new IllegalArgumentException("select fields require at least one option");
        }
    }

    /**
     * Creates a new {@code FormDialogField} instance.
     *
     * @param id the ID
     * @param label the label
     * @param value the value
     * @param kind the kind
     */
    public FormDialogField(final String id, final String label, final String value, final FormFieldKind kind) {
        this(id, label, value, kind, List.of());
    }
}
