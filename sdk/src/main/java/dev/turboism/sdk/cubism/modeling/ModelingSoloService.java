package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.Color;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Service for inspecting and controlling Cubism's native modeling-view solo mode.
 *
 * <p>All reads and writes execute safely on the Swing EDT against the active
 * {@code CEViewContext_ModelingView}. Mutations synchronize native temporary solo locks via
 * {@code updateSoloState()} without writing to the model file or Undo history stack. When the
 * active view is not a modeling view, {@link #isAvailable()} returns {@code false} and read/write
 * calls fail closed with {@link UnsupportedOperationException}.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ModelingSoloService {

    /**
     * Returns whether modeling-view solo mode is currently available for the active view.
     *
     * @return {@code true} if the verified modeling-view solo adapter is bound and the active view
     *     is a modeling view
     */
    @CubismEditor(from = "5.0.00")
    boolean isAvailable();

    /**
     * Reads the current modeling-view solo state snapshot.
     *
     * @return immutable snapshot of the active modeling view's solo state
     * @throws UnsupportedOperationException when modeling-view solo access is unavailable or the
     *     active view is not a modeling view
     */
    @CubismEditor(from = "5.0.00")
    ModelingSoloState state();

    /**
     * Enables or disables modeling-view solo mode and synchronizes temporary solo locks.
     *
     * @param active {@code true} to enable solo mode, {@code false} to disable it
     * @return updated immutable solo state snapshot
     * @throws UnsupportedOperationException when modeling-view solo access is unavailable or the
     *     active view is not a modeling view
     */
    @CubismEditor(from = "5.0.00")
    default ModelingSoloState setActive(final boolean active) {
        return update(new ModelingSoloUpdateRequest(
                Optional.of(active), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    /**
     * Replaces the set of solo target object IDs and synchronizes temporary solo locks.
     *
     * @param targetObjectIds object IDs (ArtMesh, WarpDeformer, RotationDeformer, etc.) to include
     *     in the solo target set
     * @return updated immutable solo state snapshot
     * @throws IllegalArgumentException when {@code targetObjectIds} contains null, blank, or
     *     unknown object IDs
     * @throws UnsupportedOperationException when modeling-view solo access is unavailable or the
     *     active view is not a modeling view
     */
    @CubismEditor(from = "5.0.00")
    default ModelingSoloState setTargetObjectIds(final List<String> targetObjectIds) {
        Objects.requireNonNull(targetObjectIds, "targetObjectIds");
        return update(new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.of(targetObjectIds), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    /**
     * Sets the solo mask color applied to non-target objects.
     *
     * @param maskColorRgba RGBA mask color
     * @return updated immutable solo state snapshot
     * @throws UnsupportedOperationException when modeling-view solo access is unavailable or the
     *     active view is not a modeling view
     */
    @CubismEditor(from = "5.0.00")
    default ModelingSoloState setMaskColor(final Color maskColorRgba) {
        Objects.requireNonNull(maskColorRgba, "maskColorRgba");
        return update(new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.empty(), Optional.of(maskColorRgba), Optional.empty(), Optional.empty()));
    }

    /**
     * Enables or disables Cubism 5.3.00+ solo opacity application.
     *
     * @param enabled {@code true} to apply solo opacity masking, {@code false} to disable it
     * @return updated immutable solo state snapshot
     * @throws UnsupportedOperationException when running on Cubism 5.0.00 through 5.2.03, when
     *     modeling-view solo access is unavailable, or when the active view is not a modeling view
     */
    @CubismEditor(from = "5.3.00")
    default ModelingSoloState setApplyOpacity(final boolean enabled) {
        return update(new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(enabled), Optional.empty()));
    }

    /**
     * Enables or disables Cubism 5.3.00+ solo color application.
     *
     * @param enabled {@code true} to apply solo color tinting, {@code false} to disable it
     * @return updated immutable solo state snapshot
     * @throws UnsupportedOperationException when running on Cubism 5.0.00 through 5.2.03, when
     *     modeling-view solo access is unavailable, or when the active view is not a modeling view
     */
    @CubismEditor(from = "5.3.00")
    default ModelingSoloState setApplyColor(final boolean enabled) {
        return update(new ModelingSoloUpdateRequest(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(enabled)));
    }

    /**
     * Applies one or more declarative solo-state updates in a single EDT pass and returns the
     * resulting state snapshot.
     *
     * @param request declarative update request
     * @return updated immutable solo state snapshot
     * @throws IllegalArgumentException when {@code request} is null or references unknown object
     *     IDs
     * @throws UnsupportedOperationException when the active view is not a modeling view, when
     *     modeling-view solo access is unavailable, or when 5.3.00+ display controls are requested
     *     on Cubism 5.0.00 through 5.2.03
     */
    @CubismEditor(from = "5.0.00")
    ModelingSoloState update(ModelingSoloUpdateRequest request);

    /**
     * Returns a fail-closed unavailable {@code ModelingSoloService} instance.
     *
     * @return an unavailable service whose read and write methods throw {@link
     *     UnsupportedOperationException}
     */
    static ModelingSoloService unavailable() {
        return UnavailableModelingSoloService.INSTANCE;
    }
}

final class UnavailableModelingSoloService implements ModelingSoloService {
    static final UnavailableModelingSoloService INSTANCE = new UnavailableModelingSoloService();

    private UnavailableModelingSoloService() {}

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public ModelingSoloState state() {
        throw new UnsupportedOperationException("Cubism modeling solo access is unavailable.");
    }

    @Override
    public ModelingSoloState update(final ModelingSoloUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("Cubism modeling solo access is unavailable.");
    }
}
