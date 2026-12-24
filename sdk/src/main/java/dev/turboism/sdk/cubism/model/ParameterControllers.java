package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Cubism 5.2+ Animation Parameter Controller inspection, Undo-safe authoring, and headless
 * {@code .paramctrl3.json} persistence handle.
 */
@CubismEditor(from = "5.2.00")
public interface ParameterControllers {

    /**
     * Returns all Parameter Controllers on the active animation model track in stable order.
     *
     * @return the controllers value
     */
    List<ParameterControllerMarker> controllers();

    /**
     * Creates or updates one Parameter Controller (Single-point or Direction), its controlled
     * parameters, and optional tracked target with weight {@code 0–100} inside a single native
     * Editor Undo step.
     *
     * @param spec immutable controller specification
     * @throws UnsupportedOperationException when Parameter Controller authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void upsertController(final ControllerSpec spec) {
        throw new UnsupportedOperationException("Cubism Parameter Controller authoring is unavailable.");
    }

    /**
     * Removes one Parameter Controller identified by {@code controllerGuid} inside a single native
     * Editor Undo step.
     *
     * @param controllerGuid non-blank controller marker GUID
     * @throws UnsupportedOperationException when Parameter Controller authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void removeController(final String controllerGuid) {
        throw new UnsupportedOperationException("Cubism Parameter Controller authoring is unavailable.");
    }

    /**
     * Exports the active track's Parameter Controllers as a {@code .paramctrl3.json} document
     * without opening any UI dialog.
     *
     * @return serialized {@code .paramctrl3.json} JSON text
     * @throws UnsupportedOperationException when Parameter Controller export is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default String exportJson() {
        throw new UnsupportedOperationException("Cubism Parameter Controller JSON export is unavailable.");
    }

    /**
     * Imports a {@code .paramctrl3.json} document into the active track inside a single native
     * Editor Undo step without opening any UI dialog.
     *
     * @param json non-blank {@code .paramctrl3.json} JSON payload
     * @throws UnsupportedOperationException when Parameter Controller import is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void importJson(final String json) {
        throw new UnsupportedOperationException("Cubism Parameter Controller JSON import is unavailable.");
    }

    /**
     * Converts two single-point Parameter Controllers into a Line Parameter Controller connecting
     * {@code startControllerGuid} to {@code endControllerGuid} inside a single native Editor Undo
     * step without relying on viewport selection or modal dialogs.
     *
     * @param startControllerGuid non-blank GUID of the start single-point controller
     * @param endControllerGuid non-blank GUID of the end single-point controller
     * @return the newly created line controller GUID
     * @throws UnsupportedOperationException when line-controller authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default String convertToLineController(final String startControllerGuid, final String endControllerGuid) {
        throw new UnsupportedOperationException("Cubism Parameter Controller line conversion is unavailable.");
    }

    /**
     * Splits an existing Line Parameter Controller into two single-point Parameter Controllers
     * inside a single native Editor Undo step without relying on viewport selection or modal
     * dialogs.
     *
     * @param lineControllerGuid non-blank GUID of the line controller to split
     * @return ordered list containing the two newly created single-point controller GUIDs
     * @throws UnsupportedOperationException when line-controller splitting is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default List<String> splitLineController(final String lineControllerGuid) {
        throw new UnsupportedOperationException("Cubism Parameter Controller line splitting is unavailable.");
    }

    /**
     * Reverses the start and end direction of an existing Line Parameter Controller inside a single
     * native Editor Undo step without relying on viewport selection or modal dialogs.
     *
     * @param lineControllerGuid non-blank GUID of the line controller to reverse
     * @return the resulting reversed line controller GUID
     * @throws UnsupportedOperationException when line-controller direction reversal is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default String reverseLineControllerDirection(final String lineControllerGuid) {
        throw new UnsupportedOperationException("Cubism Parameter Controller line direction reversal is unavailable.");
    }

    /**
     * Returns the ordered Parameter Controller calculation groups for the active animation scene.
     *
     * @return immutable list of calculation order entries in execution order
     * @throws UnsupportedOperationException when calculation-order inspection is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default List<CalculationOrderEntry> calculationOrder() {
        throw new UnsupportedOperationException(
                "Cubism Parameter Controller calculation order inspection is unavailable.");
    }

    /**
     * Reorders and/or toggles enabled state for Parameter Controller calculation groups inside a
     * single native Editor Undo step without opening the calculation-order dialog.
     *
     * @param order non-null ordered list of calculation-order updates
     * @throws UnsupportedOperationException when calculation-order authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void setCalculationOrder(final List<CalculationOrderUpdate> order) {
        throw new UnsupportedOperationException(
                "Cubism Parameter Controller calculation order authoring is unavailable.");
    }

    /**
     * Executes a headless Parameter Controller preview bake into the active animation scene's
     * timeline via the native animation baking pipeline.
     *
     * <p>This is a standalone animation-timeline write and does not join modeling undo envelopes.
     *
     * @return immutable summary of the preview bake execution
     * @throws UnsupportedOperationException when preview bake is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default PreviewBakeResult previewBake() {
        throw new UnsupportedOperationException("Cubism Parameter Controller preview bake is unavailable.");
    }

    /**
     * Immutable snapshot of one Parameter Controller calculation-order group.
     *
     * @param trackGuid non-blank animation track GUID owning the controller group
     * @param headControllerGuid non-blank head controller GUID identifying the group
     * @param controllerGuids immutable ordered list of controller GUIDs in the group
     * @param enabled whether calculation is enabled for this group
     */
    @CubismEditor(from = "5.2.00")
    record CalculationOrderEntry(
            String trackGuid, String headControllerGuid, List<String> controllerGuids, boolean enabled) {

        /**
         * Validates required fields and defensively copies the controller GUID list.
         *
         * @param trackGuid the trackGuid value
         * @param headControllerGuid the headControllerGuid value
         * @param controllerGuids the controllerGuids value
         * @param enabled the enabled value
         */
        public CalculationOrderEntry {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (headControllerGuid == null || headControllerGuid.isBlank()) {
                throw new IllegalArgumentException("headControllerGuid must be non-blank");
            }
            Objects.requireNonNull(controllerGuids, "controllerGuids");
            controllerGuids = List.copyOf(controllerGuids);
        }
    }

    /**
     * Immutable update entry specifying target calculation order and enabled state for one
     * Parameter Controller group.
     *
     * @param headControllerGuid non-blank head controller GUID identifying the group
     * @param enabled whether calculation should be enabled for this group
     */
    @CubismEditor(from = "5.2.00")
    record CalculationOrderUpdate(String headControllerGuid, boolean enabled) {

        /**
         * Validates required fields.
         *
         * @param headControllerGuid the headControllerGuid value
         * @param enabled the enabled value
         */
        public CalculationOrderUpdate {
            if (headControllerGuid == null || headControllerGuid.isBlank()) {
                throw new IllegalArgumentException("headControllerGuid must be non-blank");
            }
        }
    }

    /**
     * Immutable result returned after executing a headless Parameter Controller preview bake.
     *
     * @param bakedGroupCount number of controller groups passed to the bake
     * @param bakedHeadControllerGuids immutable list of head controller GUIDs baked
     * @param succeeded whether the host preview bake call reported success
     */
    @CubismEditor(from = "5.2.00")
    record PreviewBakeResult(int bakedGroupCount, List<String> bakedHeadControllerGuids, boolean succeeded) {

        /**
         * Validates required fields and defensively copies the baked head controller GUID list.
         *
         * @param bakedGroupCount the bakedGroupCount value
         * @param bakedHeadControllerGuids the bakedHeadControllerGuids value
         * @param succeeded the succeeded value
         */
        public PreviewBakeResult {
            if (bakedGroupCount < 0) {
                throw new IllegalArgumentException("bakedGroupCount must be >= 0");
            }
            Objects.requireNonNull(bakedHeadControllerGuids, "bakedHeadControllerGuids");
            bakedHeadControllerGuids = List.copyOf(bakedHeadControllerGuids);
        }
    }

    /**
     * Immutable authoring specification for creating or updating one Parameter Controller.
     *
     * @param controllerGuid existing controller GUID when updating, or {@code null} to create new
     * @param name non-blank display name
     * @param kind Single-point or Direction controller kind
     * @param standAlone whether the controller is standalone
     * @param controlParameterIds controlled parameter IDs
     * @param targetTracking optional tracked target with weight {@code 0–100} (may be {@code null})
     */
    @CubismEditor(from = "5.2.00")
    record ControllerSpec(
            String controllerGuid,
            String name,
            ParameterControllerKind kind,
            boolean standAlone,
            List<ParameterId> controlParameterIds,
            ParameterControllerTargetTracking targetTracking) {

        /**
         * Validates required fields and defensively copies the parameter ID list.
         *
         * @param controllerGuid the controllerGuid value
         * @param name the name value
         * @param kind the kind value
         * @param standAlone the standAlone value
         * @param controlParameterIds the controlParameterIds value
         * @param targetTracking the targetTracking value
         */
        public ControllerSpec {
            if (controllerGuid != null && controllerGuid.isBlank()) {
                throw new IllegalArgumentException("controllerGuid must not be blank when provided");
            }
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must be non-blank");
            }
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(controlParameterIds, "controlParameterIds");
            controlParameterIds = List.copyOf(controlParameterIds);
        }
    }
}
