package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Outcome of a model-object or parameter selection request issued through
 * {@link ModelSelectionService}.
 *
 * @param status the outcome status
 * @param detail optional human-readable diagnostic detail, never {@code null}
 */
@CubismEditor
public record ModelSelectionResult(Status status, String detail) {

    /**
     * Creates a new {@code ModelSelectionResult}.
     *
     * @param status the outcome status, never {@code null}
     * @param detail optional diagnostic detail
     */
    public ModelSelectionResult {
        status = Objects.requireNonNull(status, "status");
        detail = detail == null ? "" : detail.strip();
    }

    /**
     * Reports whether the selection request succeeded or degraded to showing the target palette.
     *
     * @return {@code true} for {@link Status#SELECTED}, {@link Status#SELECTED_AND_FOCUSED}, or
     *         {@link Status#DEGRADED_PALETTE_SHOWN}
     */
    public boolean isSuccess() {
        return status == Status.SELECTED
                || status == Status.SELECTED_AND_FOCUSED
                || status == Status.DEGRADED_PALETTE_SHOWN;
    }

    /**
     * Returns a {@link Status#SELECTED} result.
     *
     * @return the result
     */
    public static ModelSelectionResult selected() {
        return new ModelSelectionResult(Status.SELECTED, "");
    }

    /**
     * Returns a {@link Status#SELECTED_AND_FOCUSED} result.
     *
     * @return the result
     */
    public static ModelSelectionResult selectedAndFocused() {
        return new ModelSelectionResult(Status.SELECTED_AND_FOCUSED, "");
    }

    /**
     * Returns a {@link Status#DEGRADED_PALETTE_SHOWN} result.
     *
     * @param detail diagnostic detail explaining the fallback
     * @return the result
     */
    public static ModelSelectionResult degradedPaletteShown(final String detail) {
        return new ModelSelectionResult(Status.DEGRADED_PALETTE_SHOWN, detail);
    }

    /**
     * Returns a {@link Status#NOT_FOUND} result.
     *
     * @param detail diagnostic detail naming the missing target
     * @return the result
     */
    public static ModelSelectionResult notFound(final String detail) {
        return new ModelSelectionResult(Status.NOT_FOUND, detail);
    }

    /**
     * Returns a {@link Status#UNAVAILABLE} result.
     *
     * @param detail diagnostic detail explaining why the operation is unavailable
     * @return the result
     */
    public static ModelSelectionResult unavailable(final String detail) {
        return new ModelSelectionResult(Status.UNAVAILABLE, detail);
    }

    /**
     * Returns a {@link Status#DENIED} result.
     *
     * @param detail diagnostic detail naming the missing permission or policy denial
     * @return the result
     */
    public static ModelSelectionResult denied(final String detail) {
        return new ModelSelectionResult(Status.DENIED, detail);
    }

    /** Outcome status for {@link ModelSelectionResult}. */
    @CubismEditor
    public enum Status {
        /** The target object or parameter was selected. */
        SELECTED,
        /** The target object was selected and the viewport focused on it. */
        SELECTED_AND_FOCUSED,
        /** Direct parameter row selection was unavailable, so the Parameter Palette was shown instead. */
        DEGRADED_PALETTE_SHOWN,
        /** The requested object or parameter does not exist in the active modeling document. */
        NOT_FOUND,
        /** The selection route, host version, or active modeling document is unavailable. */
        UNAVAILABLE,
        /** The caller does not hold the permissions required for the requested target. */
        DENIED
    }
}
