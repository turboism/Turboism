package dev.turboism.sdk.ui;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Bounded single-choice dialog descriptor without host widget exposure.
 *
 * @param id the ID
 * @param title the title
 * @param notice the notice
 * @param options the options
 * @param selectedOptionId the selected option ID
 * @param acceptLabel the accept label
 * @param cancelLabel the cancel label
 * @param actions the actions
 * @param refresher the refresher
 * @param reloadLabel the reload label
 */
public record ChoiceDialogRequest(
        String id,
        String title,
        String notice,
        List<ChoiceDialogOption> options,
        Optional<String> selectedOptionId,
        String acceptLabel,
        String cancelLabel,
        List<ChoiceDialogAction> actions,
        Optional<ChoiceDialogRefresher> refresher,
        String reloadLabel) {
    /**
     * Creates a new {@code ChoiceDialogRequest} instance.
     *
     * @param id the ID
     * @param title the title
     * @param notice the notice
     * @param options the options
     * @param selectedOptionId the selected option ID
     * @param acceptLabel the accept label
     * @param cancelLabel the cancel label
     * @param actions the actions
     * @param refresher the refresher
     * @param reloadLabel the reload label
     */
    public ChoiceDialogRequest {
        id = UiContracts.requireBoundedText(id, "id", UiContracts.MAX_ID_LENGTH);
        title = UiContracts.requireBoundedText(title, "title", UiContracts.MAX_TITLE_LENGTH);
        notice = UiContracts.requireLengthAtMost(notice, "notice", UiContracts.MAX_TEXT_VALUE_LENGTH);
        options = List.copyOf(Objects.requireNonNull(options, "options"));
        if (options.isEmpty() || options.size() > UiContracts.MAX_CHOICES) {
            throw new IllegalArgumentException(
                    "options must contain between 1 and " + UiContracts.MAX_CHOICES + " entries");
        }
        if (options.stream().map(ChoiceDialogOption::id).distinct().count() != options.size()) {
            throw new IllegalArgumentException("option ids must be unique");
        }
        selectedOptionId = Objects.requireNonNull(selectedOptionId, "selectedOptionId");
        if (selectedOptionId.isPresent()) {
            final String selected = selectedOptionId.orElseThrow();
            boolean found = false;
            for (ChoiceDialogOption option : options) {
                if (option.id().equals(selected)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                throw new IllegalArgumentException("selectedOptionId must reference an option");
            }
        }
        acceptLabel = UiContracts.requireBoundedText(acceptLabel, "acceptLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
        cancelLabel = UiContracts.requireBoundedText(cancelLabel, "cancelLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        if (actions.size() > UiContracts.MAX_ACTIONS) {
            throw new IllegalArgumentException("actions must contain at most " + UiContracts.MAX_ACTIONS + " entries");
        }
        if (actions.stream().map(ChoiceDialogAction::id).distinct().count() != actions.size()) {
            throw new IllegalArgumentException("action ids must be unique");
        }
        refresher = Objects.requireNonNull(refresher, "refresher");
        reloadLabel = UiContracts.requireLengthAtMost(reloadLabel, "reloadLabel", UiContracts.MAX_ACTION_LABEL_LENGTH);
    }

    /**
     * Creates a new {@code ChoiceDialogRequest} instance.
     *
     * @param id the ID
     * @param title the title
     * @param notice the notice
     * @param options the options
     * @param selectedOptionId the selected option ID
     * @param acceptLabel the accept label
     * @param cancelLabel the cancel label
     * @param actions the actions
     */
    public ChoiceDialogRequest(
            final String id,
            final String title,
            final String notice,
            final List<ChoiceDialogOption> options,
            final Optional<String> selectedOptionId,
            final String acceptLabel,
            final String cancelLabel,
            final List<ChoiceDialogAction> actions) {
        this(id, title, notice, options, selectedOptionId, acceptLabel, cancelLabel, actions, Optional.empty(), "");
    }

    /**
     * Creates a new {@code ChoiceDialogRequest} instance.
     *
     * @param id the ID
     * @param title the title
     * @param notice the notice
     * @param options the options
     * @param selectedOptionId the selected option ID
     * @param acceptLabel the accept label
     * @param cancelLabel the cancel label
     */
    public ChoiceDialogRequest(
            final String id,
            final String title,
            final String notice,
            final List<ChoiceDialogOption> options,
            final Optional<String> selectedOptionId,
            final String acceptLabel,
            final String cancelLabel) {
        this(id, title, notice, options, selectedOptionId, acceptLabel, cancelLabel, List.of());
    }
}
