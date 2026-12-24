package dev.turboism.sdk.ui;

import java.util.Objects;

/**
 * Injects a collapsible section into an existing embedded panel, including the
 * Turboism tab {@code turboism.panel.main}.
 *
 * <p>Injected sections ("B") are appended after the target panel's declared
 * content ("A") during render synthesis; B sections are ordered by
 * {@code order} ascending, then {@code sectionId} lexicographically, regardless
 * of plugin load order.</p>
 *
 * @param targetPanelId the target panel ID
 * @param sectionId the section ID
 * @param title the title
 * @param order the order
 * @param expandedByDefault the expanded by default
 * @param content the content
 */
public record CollapsibleSectionContribution(
        EmbeddedPanelId targetPanelId,
        String sectionId,
        String title,
        int order,
        boolean expandedByDefault,
        PanelView content) {

    /**
     * Creates a new {@code CollapsibleSectionContribution} instance.
     *
     * @param targetPanelId the target panel ID
     * @param sectionId the section ID
     * @param title the title
     * @param order the order
     * @param expandedByDefault the expanded by default
     * @param content the content
     */
    public CollapsibleSectionContribution {
        Objects.requireNonNull(targetPanelId, "targetPanelId");
        sectionId = UiContracts.requireText(sectionId, "sectionId");
        title = UiContracts.requireText(title, "title");
        if (order < 0) {
            throw new IllegalArgumentException("order must not be negative");
        }
        content = Objects.requireNonNull(content, "content");
    }
}
