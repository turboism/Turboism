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
