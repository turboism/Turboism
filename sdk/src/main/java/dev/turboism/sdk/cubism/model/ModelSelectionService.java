package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Fail-closed model selection and viewport focus service for the active Cubism Editor document.
 *
 * <p>Implementations select single or multiple model objects ({@link ModelObjectKind#PART},
 * {@link ModelObjectKind#ART_MESH}, {@link ModelObjectKind#WARP_DEFORMER},
 * {@link ModelObjectKind#ROTATION_DEFORMER}, {@link ModelObjectKind#GLUE},
 * {@link ModelObjectKind#ART_PATH}, {@link ModelObjectKind#ALIAS}), clear the active object
 * selection, or select parameters on the Editor host thread, optionally framing the viewport on
 * the selected objects, and synchronizing selection observation.
 *
 * <p>When a host route is unauthorized, unsupported (such as {@link ModelObjectKind#ALIAS} on
 * Cubism Editor releases before {@code 5.3.00}), or no active modeling document is open,
 * implementations fail closed and return a typed {@link ModelSelectionResult} instead of mutating
 * host state.
 */
@CubismEditor
public interface ModelSelectionService {

    /**
     * Selects a single model object in the active modeling document, optionally focusing the
     * viewport on the selected object.
     *
     * @param target the model object to select, never {@code null}
     * @param focusViewport whether to invoke the Editor's focus-on-selected-objects command after
     *        selecting the target
     * @return the selection outcome, never {@code null}
     */
    ModelSelectionResult selectObject(ModelObjectReference target, boolean focusViewport);

    /**
     * Selects one or more model objects in the active modeling document in a single operation,
     * optionally focusing the viewport on the selected objects.
     *
     * <p>Passing an empty list delegates to {@link #clearSelection()} without focusing the
     * viewport. If any target does not exist in the active document, implementations return
     * {@link ModelSelectionResult.SelectionStatus#NOT_FOUND} without committing a partial
     * selection.
     *
     * @param targets the model objects to select, never {@code null} and containing no
     *        {@code null} elements
     * @param focusViewport whether to invoke the Editor's focus-on-selected-objects command after
     *        selecting a non-empty target list
     * @return the selection outcome, never {@code null}
     */
    default ModelSelectionResult selectObjects(final List<ModelObjectReference> targets, final boolean focusViewport) {
        Objects.requireNonNull(targets, "targets");
        for (final ModelObjectReference target : targets) {
            Objects.requireNonNull(target, "target");
        }
        return ModelSelectionResult.unavailable(
                "Multi-object selection is not supported by this ModelSelectionService implementation");
    }

    /**
     * Clears the current model object selection in the active modeling document.
     *
     * @return the selection outcome, never {@code null}
     */
    default ModelSelectionResult clearSelection() {
        return ModelSelectionResult.unavailable(
                "Clearing selection is not supported by this ModelSelectionService implementation");
    }

    /**
     * Selects a single parameter row in the Editor Parameter Palette and scrolls it into view.
     *
     * <p>When direct parameter-row selection is unsupported on the active host but the Parameter
     * Palette command is available, implementations degrade to showing the Parameter Palette and
     * return {@link ModelSelectionResult.SelectionStatus#DEGRADED_PALETTE_SHOWN}.
     *
     * @param parameterId the parameter identifier to select, never {@code null}
     * @return the selection outcome, never {@code null}
     */
    ModelSelectionResult selectParameter(ParameterId parameterId);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is unavailable, including the
     *         {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the fail-closed service whose calls all return
     * {@link ModelSelectionResult.SelectionStatus#UNAVAILABLE}.
     *
     * @return the unavailable sentinel
     */
    static ModelSelectionService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Singleton fail-closed implementation returned by {@link #unavailable()}. */
    enum Unavailable implements ModelSelectionService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public ModelSelectionResult selectObject(final ModelObjectReference target, final boolean focusViewport) {
            Objects.requireNonNull(target, "target");
            return ModelSelectionResult.unavailable("Model selection service is unavailable");
        }

        @Override
        public ModelSelectionResult selectObjects(
                final List<ModelObjectReference> targets, final boolean focusViewport) {
            Objects.requireNonNull(targets, "targets");
            for (final ModelObjectReference target : targets) {
                Objects.requireNonNull(target, "target");
            }
            return ModelSelectionResult.unavailable("Model selection service is unavailable");
        }

        @Override
        public ModelSelectionResult clearSelection() {
            return ModelSelectionResult.unavailable("Model selection service is unavailable");
        }

        @Override
        public ModelSelectionResult selectParameter(final ParameterId parameterId) {
            Objects.requireNonNull(parameterId, "parameterId");
            return ModelSelectionResult.unavailable("Model selection service is unavailable");
        }
    }
}
