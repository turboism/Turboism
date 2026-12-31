package dev.turboism.plugin.viewportsolobar.model;

import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.modeling.ModelingSoloUpdateRequest;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable display preset specification loaded from externalized JSON configuration.
 *
 * @param mode preset mode identifier
 * @param maskColorRgba RGBA mask color applied to non-target objects on Cubism 5.0.00+
 * @param applyOpacity Cubism 5.3.00+ opacity-application toggle for this preset
 * @param applyColor Cubism 5.3.00+ color-application toggle for this preset
 */
public record SoloPresetSpec(SoloPresetMode mode, Color maskColorRgba, boolean applyOpacity, boolean applyColor) {

    /**
     * Validates record fields.
     *
     * @param mode preset mode
     * @param maskColorRgba RGBA mask color
     * @param applyOpacity opacity-application toggle
     * @param applyColor color-application toggle
     */
    public SoloPresetSpec {
        mode = Objects.requireNonNull(mode, "mode");
        maskColorRgba = Objects.requireNonNull(maskColorRgba, "maskColorRgba");
    }

    /**
     * Builds an atomic {@link ModelingSoloUpdateRequest} applying this preset, omitting Cubism
     * 5.3.00+ display-control fields whenever {@code supportsDisplayControls} is {@code false}.
     *
     * @param active optional solo active state override
     * @param targetObjectIds optional solo target object IDs replacement
     * @param supportsDisplayControls whether the host supports Cubism 5.3.00+ display controls
     * @return declarative solo update request safe for the active host version
     */
    public ModelingSoloUpdateRequest toUpdateRequest(
            final Optional<Boolean> active,
            final Optional<List<String>> targetObjectIds,
            final boolean supportsDisplayControls) {
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(targetObjectIds, "targetObjectIds");
        if (supportsDisplayControls) {
            return new ModelingSoloUpdateRequest(
                    active,
                    targetObjectIds,
                    Optional.of(maskColorRgba),
                    Optional.of(applyOpacity),
                    Optional.of(applyColor));
        }
        return new ModelingSoloUpdateRequest(
                active, targetObjectIds, Optional.of(maskColorRgba), Optional.empty(), Optional.empty());
    }
}
