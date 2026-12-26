package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * One diagnostic issue reported by {@link RuntimeExportPreflightEngine}.
 *
 * @param stage preflight stage that emitted this issue
 * @param objectId identifier of the affected model or asset object (empty when model-wide)
 * @param objectKind semantic kind of the affected object (e.g. {@code "art_mesh"}, {@code "parameter"}, {@code "part"})
 * @param objectName display name of the affected object (empty when unavailable)
 * @param code stable machine-readable diagnostic code
 * @param severity severity classification
 * @param message human-readable diagnostic summary
 * @param suggestion actionable remediation guidance
 * @param relatedIds additional related object identifiers (e.g. missing parameter or part IDs)
 */
@CubismEditor
public record RuntimeExportPreflightIssue(
        RuntimeExportPreflightStage stage,
        String objectId,
        String objectKind,
        String objectName,
        String code,
        RuntimeExportPreflightSeverity severity,
        String message,
        String suggestion,
        List<String> relatedIds) {

    /**
     * Validates required fields and defensively copies {@code relatedIds}.
     *
     * @param stage preflight stage that emitted this issue
     * @param objectId identifier of the affected model or asset object
     * @param objectKind semantic kind of the affected object
     * @param objectName display name of the affected object
     * @param code stable machine-readable diagnostic code
     * @param severity severity classification
     * @param message human-readable diagnostic summary
     * @param suggestion actionable remediation guidance
     * @param relatedIds additional related object identifiers
     */
    public RuntimeExportPreflightIssue {
        Objects.requireNonNull(stage, "stage");
        objectId = objectId == null ? "" : objectId;
        objectKind = objectKind == null ? "" : objectKind;
        objectName = objectName == null ? "" : objectName;
        Objects.requireNonNull(code, "code");
        if (code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        suggestion = suggestion == null ? "" : suggestion;
        relatedIds = relatedIds == null ? List.of() : List.copyOf(relatedIds);
    }
}
