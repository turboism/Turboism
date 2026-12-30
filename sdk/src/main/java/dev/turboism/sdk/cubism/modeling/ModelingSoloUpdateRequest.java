package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Color;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Declarative partial update for Cubism's native modeling-view solo mode state.
 *
 * <p>Any omitted ({@link Optional#empty()}) field leaves the corresponding host property
 * unchanged. When multiple fields are supplied, the runtime applies all requested mutations in a
 * single EDT pass and calls {@code updateSoloState()} once so temporary solo locks stay
 * consistent.</p>
 *
 * @param active optional new solo-active state
 * @param targetObjectIds optional replacement list of solo target object IDs
 * @param maskColorRgba optional new solo mask RGBA color
 * @param applyOpacity optional new Cubism 5.3.00+ solo opacity-application flag
 * @param applyColor optional new Cubism 5.3.00+ solo color-application flag
 */
@CubismEditor(from = "5.0.00")
public record ModelingSoloUpdateRequest(
        Optional<Boolean> active,
        Optional<List<String>> targetObjectIds,
        Optional<Color> maskColorRgba,
        Optional<Boolean> applyOpacity,
        Optional<Boolean> applyColor) {

    /**
     * Validates and normalizes a declarative {@code ModelingSoloUpdateRequest}.
     *
     * @param active optional new solo-active state
     * @param targetObjectIds optional replacement list of solo target object IDs
     * @param maskColorRgba optional new solo mask RGBA color
     * @param applyOpacity optional new Cubism 5.3.00+ solo opacity-application flag
     * @param applyColor optional new Cubism 5.3.00+ solo color-application flag
     */
    public ModelingSoloUpdateRequest {
        active = Objects.requireNonNull(active, "active");
        Objects.requireNonNull(targetObjectIds, "targetObjectIds");
        if (targetObjectIds.isPresent()) {
            final LinkedHashSet<String> normalized =
                    new LinkedHashSet<>(targetObjectIds.get().size());
            for (String id : targetObjectIds.get()) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("targetObjectIds must not contain null or blank entries.");
                }
                normalized.add(id);
            }
            targetObjectIds = Optional.of(List.copyOf(normalized));
        }
        maskColorRgba = Objects.requireNonNull(maskColorRgba, "maskColorRgba");
        applyOpacity = Objects.requireNonNull(applyOpacity, "applyOpacity");
        applyColor = Objects.requireNonNull(applyColor, "applyColor");
    }

    /**
     * Returns whether this request specifies at least one field to update.
     *
     * @return {@code true} if any field is present, {@code false} if all fields are empty
     */
    public boolean hasChanges() {
        return active.isPresent()
                || targetObjectIds.isPresent()
                || maskColorRgba.isPresent()
                || applyOpacity.isPresent()
                || applyColor.isPresent();
    }

    /**
     * Returns whether this request touches Cubism 5.3.00+ solo display controls.
     *
     * @return {@code true} when {@link #applyOpacity()} or {@link #applyColor()} is present
     */
    public boolean modifiesDisplayControls() {
        return applyOpacity.isPresent() || applyColor.isPresent();
    }
}
