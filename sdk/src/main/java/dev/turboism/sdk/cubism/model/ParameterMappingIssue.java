package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * One parameter-mapping diagnostic issue detected on a drawable or deformer without opening a
 * modal Swing dialog.
 *
 * @param kind the category of parameter-mapping issue
 * @param objectKind the object kind ({@code "art_mesh"}, {@code "warp_deformer"}, or {@code "rotation_deformer"})
 * @param objectId the object ID text
 * @param boundParameterIds the parameter IDs bound to the object
 * @param detail human-readable diagnostic detail
 */
@CubismEditor(from = "5.0.00")
public record ParameterMappingIssue(
        IssueKind kind, String objectKind, String objectId, List<ParameterId> boundParameterIds, String detail) {

    /** Categories of parameter-mapping validation issues. */
    @CubismEditor(from = "5.0.00")
    public enum IssueKind {
        /** Object is bound to more parameters than recommended (e.g. 3 or more, matching Cubism's native dialog). */
        EXCESSIVE_PARAMETER_BINDINGS,
        /** Object references a parameter ID that is not defined in the model. */
        UNKNOWN_PARAMETER_REFERENCE,
        /** Object lists the same parameter ID more than once in its bindings. */
        DUPLICATE_PARAMETER_BINDING
    }

    /**
     * Creates a new {@code ParameterMappingIssue} instance.
     *
     * @param kind the category of parameter-mapping issue
     * @param objectKind the object kind
     * @param objectId the object ID text
     * @param boundParameterIds the parameter IDs bound to the object
     * @param detail human-readable diagnostic detail
     */
    public ParameterMappingIssue {
        Objects.requireNonNull(kind, "kind");
        objectKind = ModelContracts.requireText(objectKind, "objectKind");
        objectId = ModelContracts.requireText(objectId, "objectId");
        boundParameterIds = List.copyOf(Objects.requireNonNull(boundParameterIds, "boundParameterIds"));
        detail = ModelContracts.requireText(detail, "detail");
    }
}
