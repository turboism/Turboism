package dev.turboism.sdk.ui.deformertree;

import java.util.function.Predicate;

/**
 * Declarative context-menu action shown when a user right-clicks a custom Deformer tree object.
 *
 * @param id action identifier passed back to {@link DeformerTreeCustomObjectHandler#onAction}
 * @param label localized display label shown in the popup menu
 * @param separatorBefore whether to render a menu separator directly above this item
 * @param visibleWhen predicate controlling whether this item appears for the target object
 * @param enabledWhen predicate controlling whether this item accepts clicks for the target object
 */
public record DeformerTreeCustomObjectAction(
        String id,
        String label,
        boolean separatorBefore,
        Predicate<DeformerTreeCustomObject> visibleWhen,
        Predicate<DeformerTreeCustomObject> enabledWhen) {

    private static final Predicate<DeformerTreeCustomObject> ALWAYS_TRUE = ignored -> true;

    /**
     * Validates action identity, label, and default predicates.
     *
     * @param id the ID
     * @param label the label
     * @param separatorBefore the separator before
     * @param visibleWhen the visible when predicate
     * @param enabledWhen the enabled when predicate
     */
    public DeformerTreeCustomObjectAction {
        id = DeformerTreeContracts.requireText(id, "id");
        label = DeformerTreeContracts.requireText(label, "label");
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
    public static DeformerTreeCustomObjectAction item(final String id, final String label) {
        return new DeformerTreeCustomObjectAction(id, label, false, ALWAYS_TRUE, ALWAYS_TRUE);
    }

    /**
     * Creates an action preceded by a visual separator.
     *
     * @param id action identifier
     * @param label display text
     * @return immutable action descriptor
     */
    public static DeformerTreeCustomObjectAction separatedItem(final String id, final String label) {
        return new DeformerTreeCustomObjectAction(id, label, true, ALWAYS_TRUE, ALWAYS_TRUE);
    }
}
