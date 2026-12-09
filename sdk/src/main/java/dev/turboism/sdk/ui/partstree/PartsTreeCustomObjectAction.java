package dev.turboism.sdk.ui.partstree;

import java.util.Objects;
import java.util.function.Predicate;

/**
 * Declarative context-menu action shown when a user right-clicks a custom Parts tree object.
 *
 * @param id action identifier passed back to {@link PartsTreeCustomObjectHandler#onAction}
 * @param label localized display label shown in the popup menu
 * @param separatorBefore whether to render a menu separator directly above this item
 * @param visibleWhen predicate controlling whether this item appears for the target object
 * @param enabledWhen predicate controlling whether this item accepts clicks for the target object
 */
public record PartsTreeCustomObjectAction(
        String id,
        String label,
        boolean separatorBefore,
        Predicate<PartsTreeCustomObject> visibleWhen,
        Predicate<PartsTreeCustomObject> enabledWhen) {

    private static final Predicate<PartsTreeCustomObject> ALWAYS_TRUE = ignored -> true;

    /**
     * Validates action identity, label, and default predicates.
     */
    public PartsTreeCustomObjectAction {
        id = requireText(id, "id");
        label = requireText(label, "label");
        visibleWhen = visibleWhen == null ? ALWAYS_TRUE : visibleWhen;
        enabledWhen = enabledWhen == null ? ALWAYS_TRUE : enabledWhen;
    }

    /**
     * Creates an always-visible and enabled menu action.
     *
     * @param id action identifier
     * @param label display text
     * @return immutable action descriptor
     */
    public static PartsTreeCustomObjectAction item(final String id, final String label) {
        return new PartsTreeCustomObjectAction(id, label, false, ALWAYS_TRUE, ALWAYS_TRUE);
    }

    /**
     * Creates an action preceded by a visual separator.
     *
     * @param id action identifier
     * @param label display text
     * @return immutable action descriptor
     */
    public static PartsTreeCustomObjectAction separatedItem(final String id, final String label) {
        return new PartsTreeCustomObjectAction(id, label, true, ALWAYS_TRUE, ALWAYS_TRUE);
    }

    private static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
