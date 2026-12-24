package dev.turboism.sdk.ui;

import java.util.List;
import java.util.Objects;

/**
 * Bounded form dialog descriptor (text and color fields) rendered by the runtime.
 *
 * @param id the ID
 * @param title the title
 * @param fields the fields
 * @param acceptLabel the accept label
 * @param cancelLabel the cancel label
 * @param actions the actions
 */
public record FormDialogRequest(
        String id,
        String title,
        List<FormDialogField> fields,
        String acceptLabel,
        String cancelLabel,
        List<ChoiceDialogAction> actions) {
    /**
     * Creates a new {@code FormDialogRequest} instance.
     *
     * @param id the ID
     * @param title the title
     * @param fields the fields
     * @param acceptLabel the accept label
     * @param cancelLabel the cancel label
     * @param actions the actions
     */
    public FormDialogRequest {
        id = UiContracts.requireRangeText(id, "id", UiContracts.MAX_ID_LENGTH);
        title = UiContracts.requireRangeText(title, "title", UiContracts.MAX_TITLE_LENGTH);
        fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
        if (fields.isEmpty() || fields.size() > UiContracts.MAX_FIELDS) {
            throw new IllegalArgumentException(
                    "fields must contain between 1 and " + UiContracts.MAX_FIELDS + " entries");
        }
        if (fields.stream().map(FormDialogField::id).distinct().count() != fields.size()) {
            throw new IllegalArgumentException("field ids must be unique");
        }
        acceptLabel = UiContracts.requireRangeText(acceptLabel, "acceptLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
        cancelLabel = UiContracts.requireRangeText(cancelLabel, "cancelLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        if (actions.size() > UiContracts.MAX_ACTIONS) {
            throw new IllegalArgumentException("actions must contain at most " + UiContracts.MAX_ACTIONS + " entries");
        }
    }

    /**
     * Creates a new {@code FormDialogRequest} instance.
     *
     * @param id the ID
     * @param title the title
     * @param fields the fields
     * @param acceptLabel the accept label
     * @param cancelLabel the cancel label
     */
    public FormDialogRequest(
            final String id,
            final String title,
            final List<FormDialogField> fields,
            final String acceptLabel,
            final String cancelLabel) {
        this(id, title, fields, acceptLabel, cancelLabel, List.of());
    }
}
