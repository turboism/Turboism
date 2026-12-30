package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Color;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable snapshot of Cubism's native modeling-view solo mode state.
 *
 * <p>On Cubism Editor {@code 5.0.00} through {@code 5.2.03}, {@link #supportsDisplayControls()} is
 * {@code false} and both {@link #applyOpacity()} and {@link #applyColor()} are {@link
 * Optional#empty()}. On Cubism Editor {@code 5.3.00} and later, {@link #supportsDisplayControls()}
 * is {@code true} and both display-control flags are populated.</p>
 *
 * @param active whether modeling-view solo mode is currently active
 * @param targetObjectIds deduplicated identifiers of objects included in the solo target set
 * @param maskColorRgba mask color applied to non-target objects while solo mode is active
 * @param supportsDisplayControls whether the host exposes Cubism 5.3.00+ solo opacity/color
 *     application toggles
 * @param applyOpacity whether solo opacity application is enabled on Cubism 5.3.00+, or empty on
 *     earlier versions
 * @param applyColor whether solo color application is enabled on Cubism 5.3.00+, or empty on
 *     earlier versions
 */
@CubismEditor(from = "5.0.00")
public record ModelingSoloState(
        boolean active,
        List<String> targetObjectIds,
        Color maskColorRgba,
        boolean supportsDisplayControls,
        Optional<Boolean> applyOpacity,
        Optional<Boolean> applyColor) {

    /**
     * Validates and normalizes an immutable {@code ModelingSoloState} snapshot.
     *
     * @param active whether modeling-view solo mode is currently active
     * @param targetObjectIds identifiers of objects included in the solo target set
     * @param maskColorRgba mask color applied to non-target objects while solo mode is active
     * @param supportsDisplayControls whether Cubism 5.3.00+ display controls are supported
     * @param applyOpacity optional opacity-application toggle (must be empty when unsupported)
     * @param applyColor optional color-application toggle (must be empty when unsupported)
     */
    public ModelingSoloState {
        Objects.requireNonNull(targetObjectIds, "targetObjectIds");
        final LinkedHashSet<String> normalized = new LinkedHashSet<>(targetObjectIds.size());
        for (String id : targetObjectIds) {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("targetObjectIds must not contain null or blank entries.");
            }
            normalized.add(id);
        }
        targetObjectIds = List.copyOf(normalized);
        maskColorRgba = Objects.requireNonNull(maskColorRgba, "maskColorRgba");
        applyOpacity = Objects.requireNonNull(applyOpacity, "applyOpacity");
        applyColor = Objects.requireNonNull(applyColor, "applyColor");
        if (!supportsDisplayControls) {
            if (applyOpacity.isPresent() || applyColor.isPresent()) {
                throw new IllegalArgumentException(
                        "applyOpacity and applyColor must be empty when supportsDisplayControls is false.");
            }
        } else if (applyOpacity.isEmpty() || applyColor.isEmpty()) {
            throw new IllegalArgumentException(
                    "applyOpacity and applyColor must be present when supportsDisplayControls is true.");
        }
    }
}
