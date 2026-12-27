package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Objects;
import java.util.Optional;

/**
 * One structural or hierarchy issue detected while validating a model's deformers without opening
 * any UI dialog.
 *
 * @param kind the category of deformer issue
 * @param deformerId the deformer ID where the issue was detected
 * @param relatedDeformerId optional related parent or conflicting deformer ID
 * @param detail human-readable diagnostic detail
 */
@CubismEditor(from = "5.0.00")
public record DeformerHierarchyIssue(
        IssueKind kind, DeformerId deformerId, Optional<DeformerId> relatedDeformerId, String detail) {

    /** Categories of structural deformer validation issues. */
    @CubismEditor(from = "5.0.00")
    public enum IssueKind {
        /** Deformer references a parent deformer ID that does not exist in the model. */
        MISSING_PARENT,
        /** Deformer parent chain forms a cycle. */
        PARENT_CYCLE,
        /** Deformer hierarchy depth exceeds the recommended threshold. */
        EXCESSIVE_DEPTH,
        /** Warp deformer control grid has invalid dimensions or non-finite control points. */
        INVALID_WARP_GRID
    }

    /**
     * Creates a new {@code DeformerHierarchyIssue} instance.
     *
     * @param kind the category of deformer issue
     * @param deformerId the deformer ID where the issue was detected
     * @param relatedDeformerId optional related parent or conflicting deformer ID
     * @param detail human-readable diagnostic detail
     */
    public DeformerHierarchyIssue {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(deformerId, "deformerId");
        relatedDeformerId = Objects.requireNonNull(relatedDeformerId, "relatedDeformerId");
        detail = ModelContracts.requireText(detail, "detail");
    }
}
