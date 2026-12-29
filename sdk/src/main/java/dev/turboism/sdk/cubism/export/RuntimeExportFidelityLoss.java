package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.Comparator;
import java.util.Objects;

/**
 * One per-object cross-version fidelity degradation entry reported by
 * {@link RuntimeExportPreflightEngine}.
 *
 * @param stage preflight stage that detected this degradation
 * @param objectId identifier of the affected model object (empty when model-wide)
 * @param objectKind semantic kind of the affected object (e.g. {@code "art_mesh"}, {@code "parameter"}, {@code "part"})
 * @param objectName display name of the affected object (empty when unavailable)
 * @param feature stable machine-readable capability matrix feature identifier
 * @param requiredFormat minimum MOC3 format that natively supports {@code feature}
 * @param targetFormat resolved target MOC3 format being evaluated
 * @param handling degradation classification ({@link RuntimeExportFidelityHandling#BAKED},
 *     {@link RuntimeExportFidelityHandling#APPROXIMATED}, or {@link RuntimeExportFidelityHandling#DROPPED})
 * @param note human-readable explanation of the degradation impact
 * @param suggestion actionable remediation guidance
 */
@CubismEditor
public record RuntimeExportFidelityLoss(
        RuntimeExportPreflightStage stage,
        String objectId,
        String objectKind,
        String objectName,
        String feature,
        CubismMocFormat requiredFormat,
        CubismMocFormat targetFormat,
        RuntimeExportFidelityHandling handling,
        String note,
        String suggestion) {

    /** Canonical deterministic ordering for fidelity loss lists and persisted reports. */
    public static final Comparator<RuntimeExportFidelityLoss> CANONICAL_ORDER = Comparator.comparing(
                    (RuntimeExportFidelityLoss loss) -> loss.stage().ordinal())
            .thenComparing(RuntimeExportFidelityLoss::objectKind)
            .thenComparing(RuntimeExportFidelityLoss::objectId)
            .thenComparing(RuntimeExportFidelityLoss::feature)
            .thenComparing(loss -> loss.handling().severityRank())
            .thenComparing(RuntimeExportFidelityLoss::note);

    /**
     * Validates required fields and normalizes optional strings.
     *
     * @param stage preflight stage that detected this degradation
     * @param objectId identifier of the affected model object
     * @param objectKind semantic kind of the affected object
     * @param objectName display name of the affected object
     * @param feature stable machine-readable capability matrix feature identifier
     * @param requiredFormat minimum MOC3 format that natively supports {@code feature}
     * @param targetFormat resolved target MOC3 format being evaluated
     * @param handling degradation classification
     * @param note human-readable explanation of the degradation impact
     * @param suggestion actionable remediation guidance
     */
    public RuntimeExportFidelityLoss {
        Objects.requireNonNull(stage, "stage");
        objectId = objectId == null ? "" : objectId;
        objectKind = objectKind == null ? "" : objectKind;
        objectName = objectName == null ? "" : objectName;
        Objects.requireNonNull(feature, "feature");
        if (feature.isBlank()) {
            throw new IllegalArgumentException("feature must not be blank");
        }
        Objects.requireNonNull(requiredFormat, "requiredFormat");
        Objects.requireNonNull(targetFormat, "targetFormat");
        Objects.requireNonNull(handling, "handling");
        Objects.requireNonNull(note, "note");
        suggestion = suggestion == null ? "" : suggestion;
    }
}
