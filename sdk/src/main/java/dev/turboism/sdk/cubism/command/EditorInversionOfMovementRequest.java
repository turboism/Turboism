package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Inverts movement on one or more parameters for the currently selected modeling objects without
 * opening a dialog.
 *
 * @param parameterId non-blank primary target parameter identifier (always equals the first entry of {@code parameterIds})
 * @param invertHorizontal whether to invert horizontal movement
 * @param invertVertical whether to invert vertical movement
 * @param parameterIds non-empty, deduplicated list of target parameter identifiers to invert atomically
 * @param skipSetupCulling whether to skip recalculating back-face culling after inversion
 * @param reflectRotDeformerPosition optional override for inverting rotation deformer pivot positions (supported on Cubism 5.3.00+; empty preserves host default)
 */
@CubismEditor
public record EditorInversionOfMovementRequest(
        String parameterId,
        boolean invertHorizontal,
        boolean invertVertical,
        List<String> parameterIds,
        boolean skipSetupCulling,
        Optional<Boolean> reflectRotDeformerPosition)
        implements EditorParameterizedRequest {

    /**
     * Validates and normalizes target parameter identifiers, inversion axes, and optional settings.
     *
     * @param parameterId optional primary target parameter identifier (merged first when non-blank; defaults to the first entry of {@code parameterIds})
     * @param invertHorizontal whether to invert horizontal movement
     * @param invertVertical whether to invert vertical movement
     * @param parameterIds target parameter identifiers to invert atomically (merged and deduplicated in order)
     * @param skipSetupCulling whether to skip recalculating back-face culling after inversion
     * @param reflectRotDeformerPosition optional override for inverting rotation deformer pivot positions ({@code null} is normalized to {@link Optional#empty()})
     */
    public EditorInversionOfMovementRequest {
        if (!invertHorizontal && !invertVertical) {
            throw new IllegalArgumentException("at least one inversion axis must be true");
        }
        if (parameterId == null && parameterIds == null) {
            throw new NullPointerException("parameterId");
        }
        final LinkedHashSet<String> deduplicated = new LinkedHashSet<>();
        if (parameterId != null) {
            final String trimmedPrimary = parameterId.trim();
            if (!trimmedPrimary.isEmpty()) {
                deduplicated.add(trimmedPrimary);
            } else if (parameterIds == null || parameterIds.isEmpty()) {
                throw new IllegalArgumentException("parameterId must not be blank");
            }
        }
        if (parameterIds != null) {
            for (String entry : parameterIds) {
                Objects.requireNonNull(entry, "parameterIds entry");
                final String trimmed = entry.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("parameterIds must not contain blank entries");
                }
                deduplicated.add(trimmed);
            }
        }
        if (deduplicated.isEmpty()) {
            throw new IllegalArgumentException("parameterIds must not be empty");
        }
        parameterIds = List.copyOf(deduplicated);
        parameterId = parameterIds.get(0);
        reflectRotDeformerPosition = reflectRotDeformerPosition == null ? Optional.empty() : reflectRotDeformerPosition;
    }

    /**
     * Creates a backward-compatible single-parameter inversion request with default options.
     *
     * @param parameterId non-blank target parameter identifier
     * @param invertHorizontal whether to invert horizontal movement
     * @param invertVertical whether to invert vertical movement
     */
    public EditorInversionOfMovementRequest(
            final String parameterId, final boolean invertHorizontal, final boolean invertVertical) {
        this(
                Objects.requireNonNull(parameterId, "parameterId"),
                invertHorizontal,
                invertVertical,
                List.of(),
                false,
                Optional.empty());
    }

    /**
     * Creates a multi-parameter inversion request with default options.
     *
     * @param parameterIds non-empty list of target parameter identifiers
     * @param invertHorizontal whether to invert horizontal movement
     * @param invertVertical whether to invert vertical movement
     */
    public EditorInversionOfMovementRequest(
            final List<String> parameterIds, final boolean invertHorizontal, final boolean invertVertical) {
        this(parameterIds, invertHorizontal, invertVertical, false, Optional.empty());
    }

    /**
     * Creates a multi-parameter inversion request with explicit option overrides.
     *
     * @param parameterIds non-empty list of target parameter identifiers
     * @param invertHorizontal whether to invert horizontal movement
     * @param invertVertical whether to invert vertical movement
     * @param skipSetupCulling whether to skip recalculating back-face culling after inversion
     * @param reflectRotDeformerPosition optional override for inverting rotation deformer pivot positions (supported on Cubism 5.3.00+)
     */
    public EditorInversionOfMovementRequest(
            final List<String> parameterIds,
            final boolean invertHorizontal,
            final boolean invertVertical,
            final boolean skipSetupCulling,
            final Optional<Boolean> reflectRotDeformerPosition) {
        this(
                null,
                invertHorizontal,
                invertVertical,
                Objects.requireNonNull(parameterIds, "parameterIds"),
                skipSetupCulling,
                reflectRotDeformerPosition);
    }

    /**
     * @return the parameterized command this request drives: inversion of movement
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.INVERSION_OF_MOVEMENT;
    }
}
