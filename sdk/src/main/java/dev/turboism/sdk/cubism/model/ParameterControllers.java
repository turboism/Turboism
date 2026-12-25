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
     * Returns all Parameter Controller control points on the active animation model track in stable
     * order.
     *
     * @return immutable list of control points
     * @throws UnsupportedOperationException when Parameter Controller point inspection is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default List<ParameterControllerPoint> points() {
        throw new UnsupportedOperationException("Cubism Parameter Controller point inspection is unavailable.");
    }

    /**
     * Creates or updates one Parameter Controller control point ({@code ArtMeshParamCtrlPoint} or
     * {@code InstantDragEditPoint}) inside a single native Editor Undo step.
     *
     * @param spec immutable control-point specification
     * @return normalized GUID of the created or updated control point
     * @throws UnsupportedOperationException when Parameter Controller point authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default String upsertPoint(final PointSpec spec) {
        throw new UnsupportedOperationException("Cubism Parameter Controller point authoring is unavailable.");
    }

    /**
     * Moves an existing Parameter Controller control point to a new ArtMesh triangle binding and/or
     * canvas position inside a single native Editor Undo step.
     *
     * @param pointGuid non-blank control point GUID
     * @param position immutable target position update
     * @throws UnsupportedOperationException when Parameter Controller point authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void movePoint(final String pointGuid, final PointPosition position) {
        throw new UnsupportedOperationException("Cubism Parameter Controller point authoring is unavailable.");
    }

    /**
     * Removes one Parameter Controller control point identified by {@code pointGuid} inside a
     * single native Editor Undo step. Rejects removal if any active controller marker still
     * references the point.
     *
     * @param pointGuid non-blank control point GUID
     * @throws UnsupportedOperationException when Parameter Controller point authoring is unavailable
     */
    @CubismEditor(from = "5.2.00")
    default void removePoint(final String pointGuid) {
        throw new UnsupportedOperationException("Cubism Parameter Controller point authoring is unavailable.");
    }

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
     * Immutable authoring specification for creating or updating one Parameter Controller control
     * point ({@code ArtMeshParamCtrlPoint} or {@code InstantDragEditPoint}).
     *
     * @param pointGuid existing point GUID when updating, or {@code null} to create new
     * @param kind control point kind ({@link ParameterControllerPointKind#ART_MESH} or
     *     {@link ParameterControllerPointKind#INSTANT_DRAG})
     * @param drawableId owning ArtMesh drawable ID (required for {@code ART_MESH}, must be
     *     {@code null} for {@code INSTANT_DRAG})
     * @param triangle barycentric triangle binding (required for {@code ART_MESH}, must be
     *     {@code null} for {@code INSTANT_DRAG})
     * @param canvasPosition canvas position (required for {@code INSTANT_DRAG}; optional recovery
     *     position for {@code ART_MESH}, defaulting to {@code (0, 0)} on creation)
     */
    @CubismEditor(from = "5.2.00")
    record PointSpec(
            String pointGuid,
            ParameterControllerPointKind kind,
            String drawableId,
            ParameterControllerTrianglePoint triangle,
            Point2 canvasPosition) {

        /**
         * Validates required fields for the selected control-point kind.
         *
         * @param pointGuid existing point GUID or {@code null}
         * @param kind control point kind
         * @param drawableId owning ArtMesh drawable ID
         * @param triangle barycentric triangle binding
         * @param canvasPosition canvas or recovery position
         */
        public PointSpec {
            if (pointGuid != null && pointGuid.isBlank()) {
                throw new IllegalArgumentException("pointGuid must not be blank when provided");
            }
            Objects.requireNonNull(kind, "kind");
            switch (kind) {
                case ART_MESH -> {
                    if (drawableId == null || drawableId.isBlank()) {
                        throw new IllegalArgumentException("drawableId must be non-blank for ART_MESH points");
                    }
                    Objects.requireNonNull(triangle, "triangle must be non-null for ART_MESH points");
                }
                case INSTANT_DRAG -> {
                    if (drawableId != null) {
                        throw new IllegalArgumentException("drawableId must be null for INSTANT_DRAG points");
                    }
                    if (triangle != null) {
                        throw new IllegalArgumentException("triangle must be null for INSTANT_DRAG points");
                    }
                    Objects.requireNonNull(canvasPosition, "canvasPosition must be non-null for INSTANT_DRAG points");
                }
                case OTHER -> throw new IllegalArgumentException("kind must be ART_MESH or INSTANT_DRAG");
            }
        }
    }

    /**
     * Immutable target position update for {@link #movePoint(String, PointPosition)}.
     *
     * @param drawableId optional replacement ArtMesh drawable ID (only valid for {@code ART_MESH}
     *     points; {@code null} leaves the current drawable unchanged)
     * @param triangle optional replacement barycentric triangle binding (only valid for
     *     {@code ART_MESH} points; {@code null} leaves the current triangle unchanged)
     * @param canvasPosition optional canvas position ({@code getCanvasPos} for {@code INSTANT_DRAG}
     *     points, or {@code getRecoveryPoint} for {@code ART_MESH} points)
     */
    @CubismEditor(from = "5.2.00")
    record PointPosition(String drawableId, ParameterControllerTrianglePoint triangle, Point2 canvasPosition) {

        /**
         * Validates that at least one position field is specified and {@code drawableId} is not
         * blank when provided.
         *
         * @param drawableId optional replacement ArtMesh drawable ID
         * @param triangle optional replacement triangle binding
         * @param canvasPosition optional canvas or recovery position
         */
        public PointPosition {
            if (drawableId != null && drawableId.isBlank()) {
                throw new IllegalArgumentException("drawableId must not be blank when provided");
            }
            if (drawableId == null && triangle == null && canvasPosition == null) {
                throw new IllegalArgumentException(
                        "At least one of drawableId, triangle, or canvasPosition must be provided");
            }
        }
    }

    /**
     * Immutable authoring specification for creating or updating one Parameter Controller.
     *
     * <p>Every optional component is null-protected: a {@code null} leaves the existing host
     * state untouched instead of clearing it.</p>
     *
     * @param controllerGuid existing controller GUID when updating, or {@code null} to create new
     * @param name non-blank display name
     * @param kind Single-point or Direction controller kind
     * @param standAlone whether the controller is standalone
     * @param controlParameterIds controlled parameter IDs
     * @param targetTracking optional tracked target with mode, contact clamps, and weight
     *     {@code 0–100} (may be {@code null})
     * @param pointGuids optional existing control-point GUIDs to bind (1 for {@code SINGLE}, 2 for
     *     {@code LINE}, or empty for unbound/unchanged)
     * @param points optional inline control-point specs to create/register and bind (1 for
     *     {@code SINGLE}, 2 for {@code LINE}, or empty)
     * @param markColor optional packed {@code 0xRRGGBB} mark colour ({@code null} keeps the current
     *     colour; Cubism 5.2.00+)
     * @param selectionLock optional selection-lock state ({@code null} keeps the current state;
     *     Cubism 5.3.00+)
     */
    @CubismEditor(from = "5.2.00")
    record ControllerSpec(
            String controllerGuid,
            String name,
            ParameterControllerKind kind,
            boolean standAlone,
            List<ParameterId> controlParameterIds,
            ParameterControllerTargetTracking targetTracking,
            List<String> pointGuids,
            List<PointSpec> points,
            Integer markColor,
            Boolean selectionLock) {

        /**
         * Backwards-compatible constructor without explicit point bindings, mark colour, or
         * selection lock.
         *
         * @param controllerGuid existing controller GUID when updating, or {@code null} to create new
         * @param name non-blank display name
         * @param kind Single-point or Direction controller kind
         * @param standAlone whether the controller is standalone
         * @param controlParameterIds controlled parameter IDs
         * @param targetTracking optional tracked target with weight {@code 0–100} (may be {@code null})
         */
        public ControllerSpec(
                final String controllerGuid,
                final String name,
                final ParameterControllerKind kind,
                final boolean standAlone,
                final List<ParameterId> controlParameterIds,
                final ParameterControllerTargetTracking targetTracking) {
            this(controllerGuid, name, kind, standAlone, controlParameterIds, targetTracking, List.of(), List.of());
        }

        /**
         * Backwards-compatible constructor without mark colour or selection lock.
         *
         * @param controllerGuid existing controller GUID when updating, or {@code null} to create new
         * @param name non-blank display name
         * @param kind Single-point or Direction controller kind
         * @param standAlone whether the controller is standalone
         * @param controlParameterIds controlled parameter IDs
         * @param targetTracking optional tracked target with weight {@code 0–100} (may be {@code null})
         * @param pointGuids optional existing control-point GUIDs to bind
         * @param points optional inline control-point specs to create and bind
         */
        public ControllerSpec(
                final String controllerGuid,
                final String name,
                final ParameterControllerKind kind,
                final boolean standAlone,
                final List<ParameterId> controlParameterIds,
                final ParameterControllerTargetTracking targetTracking,
                final List<String> pointGuids,
                final List<PointSpec> points) {
            this(
                    controllerGuid,
                    name,
                    kind,
                    standAlone,
                    controlParameterIds,
                    targetTracking,
                    pointGuids,
                    points,
                    null,
                    null);
        }

        /**
         * Validates required fields and defensively copies collection fields.
         *
         * @param controllerGuid the controllerGuid value
         * @param name the name value
         * @param kind the kind value
         * @param standAlone the standAlone value
         * @param controlParameterIds the controlParameterIds value
         * @param targetTracking the targetTracking value
         * @param pointGuids optional existing control-point GUIDs to bind
         * @param points optional inline control-point specs to create and bind
         * @param markColor optional packed {@code 0xRRGGBB} mark colour
         * @param selectionLock optional selection-lock state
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
            pointGuids = pointGuids == null ? List.of() : List.copyOf(pointGuids);
            points = points == null ? List.of() : List.copyOf(points);
            for (final String pointGuid : pointGuids) {
                if (pointGuid.isBlank()) {
                    throw new IllegalArgumentException("pointGuids entries must be non-blank");
                }
            }
            if (!pointGuids.isEmpty() && !points.isEmpty()) {
                throw new IllegalArgumentException("Specify either pointGuids or points, not both");
            }
            if (markColor != null && (markColor < 0 || markColor > 0xFFFFFF)) {
                throw new IllegalArgumentException("markColor must be a packed 0xRRGGBB value in [0, 0xFFFFFF]");
            }
            final int boundPointCount = !pointGuids.isEmpty() ? pointGuids.size() : points.size();
            if (boundPointCount > 0) {
                final int expectedCount =
                        switch (kind) {
                            case SINGLE_POINT -> 1;
                            case DIRECTION -> 2;
                        };
                if (boundPointCount != expectedCount) {
                    throw new IllegalArgumentException("Controller kind " + kind + " requires " + expectedCount
                            + " bound point(s), got " + boundPointCount);
                }
            }
        }
    }
}
