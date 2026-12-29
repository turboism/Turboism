package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One affected entity entry in a read-only deletion impact preview.
 *
 * @param category the high-level impact category
 * @param node the affected node in the reference graph
 * @param role the reference role connecting the deletion to this node
 * @param reason concise human-readable explanation of the impact
 */
@CubismEditor(from = "5.0.00")
public record ModelObjectDeleteImpactItem(
        ModelObjectDeleteImpactCategory category, ModelReferenceNode node, ModelReferenceRole role, String reason) {

    /**
     * Validates non-null fields and non-blank reason text.
     *
     * @param category the high-level impact category
     * @param node the affected node
     * @param role the reference role
     * @param reason concise explanation of the impact
     */
    public ModelObjectDeleteImpactItem {
        category = Objects.requireNonNull(category, "category");
        node = Objects.requireNonNull(node, "node");
        role = Objects.requireNonNull(role, "role");
        reason = RelationContracts.requireStrippedText(reason, "reason", 512);
    }
}
