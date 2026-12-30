package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Optional;

/** One Cubism 5 ArtPath drawable object. */
@CubismEditor(from = "5.0.00")
public interface ArtPath {

    /**
     * Returns this ArtPath's stable identity within the model.
     *
     * @return stable ArtPath identity
     */
    ArtPathId id();

    /**
     * Stable ArtPath GUID (distinct from {@link #id()}); unavailable until the host access implements it.
     *
     * @return the guid
     */
    default String guid() {
        throw unavailable("ArtPath guid");
    }

    /**
     * Returns the Editor display name, or the ID text when no authoring name is available.
     *
     * @return ArtPath display name
     */
    default String name() {
        return id().value();
    }

    /**
     * Returns this ArtPath's position within the model's ArtPath list.
     *
     * @return zero-based ArtPath list index
     */
    default int index() {
        throw unavailable("ArtPath index");
    }

    /**
     * Returns the identity of the containing Part, or empty when attached to the root part.
     *
     * @return containing Part ID, or empty when directly under the root part
     */
    default Optional<PartId> parentPartId() {
        throw unavailable("ArtPath parent part");
    }

    /**
     * Returns the identity of the target Deformer, or empty when not deformed by a parent deformer.
     *
     * @return parent Deformer ID, or empty when undeformed
     */
    default Optional<DeformerId> parentDeformerId() {
        throw unavailable("ArtPath parent deformer");
    }

    /**
     * Returns whether this ArtPath is locally visible in the Editor palette.
     *
     * @return {@code true} when locally visible
     */
    default boolean visible() {
        throw unavailable("ArtPath visibility");
    }

    /**
     * Returns whether this ArtPath is locally locked in the Editor palette.
     *
     * @return {@code true} when locally locked
     */
    default boolean locked() {
        throw unavailable("ArtPath lock state");
    }

    /**
     * Returns whether this ArtPath is effectively visible considering its ancestor hierarchy.
     *
     * @return {@code true} when visible in the effective hierarchy
     */
    default boolean visibleInHierarchy() {
        throw unavailable("ArtPath effective visibility");
    }

    /**
     * Returns whether this ArtPath is effectively locked considering its ancestor hierarchy.
     *
     * @return {@code true} when locked in the effective hierarchy
     */
    default boolean lockedInHierarchy() {
        throw unavailable("ArtPath effective lock state");
    }

    /**
     * Returns the current opacity of this ArtPath in {@code [0, 1]}.
     *
     * @return current opacity value
     */
    default float getOpacity() {
        throw unavailable("ArtPath opacity");
    }

    /**
     * Returns the current draw order of this ArtPath.
     *
     * @return current draw order
     */
    default int drawOrder() {
        throw unavailable("ArtPath draw order");
    }

    /**
     * Returns the assigned brush GUID string, or empty when no brush GUID is set.
     *
     * @return assigned brush GUID, or empty when unset
     */
    default Optional<String> brushGuid() {
        throw unavailable("ArtPath brush GUID");
    }

    /**
     * Returns the ArtPath curve algorithm/type name, or empty when unavailable.
     *
     * @return curve algorithm name, or empty when unavailable
     */
    default Optional<String> curveType() {
        throw unavailable("ArtPath curve type");
    }

    /**
     * Returns the number of control points on the ArtPath's active or default form.
     *
     * @return non-negative control-point count
     */
    default int controlPointCount() {
        throw unavailable("ArtPath control-point count");
    }

    /**
     * Returns the ordered control points on the ArtPath's active or default form.
     *
     * @return immutable list of control-point records
     */
    default List<ArtPathPoint> controlPoints() {
        throw unavailable("ArtPath control points");
    }

    /**
     * Returns whether this ArtPath curve is closed.
     *
     * @return {@code true} when the curve is closed
     */
    default boolean closed() {
        throw unavailable("ArtPath closed state");
    }

    /**
     * Returns this ArtPath's line alignment, or empty when unavailable.
     *
     * @return line alignment, or empty when unavailable
     */
    @CubismEditor(from = "5.0.00")
    default Optional<ArtPathLineAlignment> lineAlignment() {
        throw unavailable("ArtPath line alignment");
    }

    /**
     * Returns this ArtPath's curve subdivision density ({@code divNum}) in {@code [1, 200]}.
     *
     * @return current curve subdivision density
     */
    @CubismEditor(from = "5.0.00")
    default int divNum() {
        throw unavailable("ArtPath divNum");
    }

    /**
     * Returns the clipping-mask ArtMesh IDs currently applied to this ArtPath.
     *
     * @return immutable list of clipping-mask ArtMesh IDs
     */
    default List<ArtMeshId> clippingMaskIds() {
        throw unavailable("ArtPath clipping masks");
    }

    /**
     * Returns whether this ArtPath's clipping mask is inverted.
     *
     * @return {@code true} when the clipping mask is inverted
     */
    default boolean invertClippingMask() {
        throw unavailable("ArtPath inverted clipping mask");
    }

    /**
     * Returns this ArtPath's color blend mode.
     *
     * @return current blend mode
     */
    default BlendMode blendMode() {
        throw unavailable("ArtPath blend mode");
    }

    /**
     * Returns this ArtPath's color-composition mode, or {@link ColorComposition#UNKNOWN} when the
     * backend does not expose it.
     *
     * @return current color composition
     */
    default ColorComposition colorComposition() {
        return ColorComposition.UNKNOWN;
    }

    /**
     * Returns this ArtPath's current multiply (base) color.
     *
     * @return current multiply color
     */
    default Color multiplyColor() {
        throw unavailable("ArtPath multiply color");
    }

    /**
     * Returns this ArtPath's current screen (effect) color.
     *
     * @return current screen color
     */
    default Color screenColor() {
        throw unavailable("ArtPath screen color");
    }

    /**
     * Returns this ArtPath's user data string (empty string when unset).
     *
     * @return current user data text
     */
    default String userData() {
        throw unavailable("ArtPath user data");
    }

    /**
     * Returns this ArtPath's generation-bound Editor authoring bindings: keyform grid bindings
     * followed by morph-target bindings, in stable host order.
     *
     * @return immutable list of parameter bindings targeting this ArtPath
     */
    default List<ParameterBinding> getParameterBindings() {
        throw unavailable("ArtPath parameter binding projection");
    }

    /**
     * Returns this ArtPath's morph-target ({@link ParameterBindingFamily#BLEND_SHAPE}) bindings only.
     *
     * @return immutable list of morph-target parameter bindings targeting this ArtPath
     */
    default List<ParameterBinding> getMorphParameterBindings() {
        return getParameterBindings().stream()
                .filter(binding -> binding.family() == ParameterBindingFamily.BLEND_SHAPE)
                .toList();
    }

    /**
     * Returns this ArtPath's normal bindings: keyform-grid bindings whose parameter is neither
     * a morph target nor Combined in the Editor.
     *
     * @return immutable list of normal parameter bindings targeting this ArtPath
     */
    default List<ParameterBinding> getNormalParameterBindings() {
        throw unavailable("Normal ArtPath parameter binding projection");
    }

    /**
     * Returns this ArtPath's keyform bindings whose parameter is Combined in the Editor.
     *
     * @return immutable list of combined parameter bindings targeting this ArtPath
     */
    default List<ParameterBinding> getCombinedParameterBindings() {
        throw unavailable("Combined ArtPath parameter binding projection");
    }

    /**
     * Renames this ArtPath (Inspector {@code name} entry) inside the native Undo envelope.
     * The Inspector requires a non-empty name.
     *
     * @param name new non-empty display name
     */
    default void setName(final String name) {
        throw unavailable("ArtPath name editing");
    }

    /**
     * Renames this ArtPath's Cubism ID (Inspector {@code id} entry) inside the native Undo
     * envelope, refreshing model instances and palettes.
     *
     * @param id new ArtPath identifier
     */
    default void setId(final ArtPathId id) {
        throw unavailable("ArtPath ID editing");
    }

    /**
     * Sets local palette visibility inside the native Undo envelope.
     *
     * @param visible {@code true} to mark the ArtPath visible
     */
    default void setVisible(final boolean visible) {
        throw unavailable("ArtPath visibility editing");
    }

    /**
     * Sets local palette lock state inside the native Undo envelope.
     *
     * @param locked {@code true} to mark the ArtPath locked
     */
    default void setLocked(final boolean locked) {
        throw unavailable("ArtPath lock-state editing");
    }

    /**
     * Sets the opacity of this ArtPath in {@code [0, 1]} inside the native Undo envelope.
     *
     * @param opacity new opacity in {@code [0, 1]}
     */
    default void setOpacity(final float opacity) {
        throw unavailable("ArtPath opacity editing");
    }

    /**
     * Sets the draw order of this ArtPath inside the native Undo envelope.
     *
     * @param drawOrder new draw order value
     */
    default void setDrawOrder(final int drawOrder) {
        throw unavailable("ArtPath draw-order editing");
    }

    /**
     * Replaces the control points on this ArtPath's active or default form inside the native Undo
     * envelope.
     *
     * @param controlPoints non-empty ordered list of control points
     */
    default void setControlPoints(final List<ArtPathPoint> controlPoints) {
        throw unavailable("ArtPath control-point editing");
    }

    /**
     * Sets or clears the brush GUID assigned to this ArtPath inside the native Undo envelope.
     *
     * @param brushGuid new brush GUID, or empty to clear
     */
    default void setBrushGuid(final Optional<String> brushGuid) {
        throw unavailable("ArtPath brush GUID editing");
    }

    /**
     * Sets the ArtPath curve algorithm/type inside the native Undo envelope.
     *
     * @param curveType curve algorithm name (for example {@code "LCNS"} or {@code "CATMULL_ROM"})
     */
    default void setCurveType(final String curveType) {
        throw unavailable("ArtPath curve-type editing");
    }

    /**
     * Sets whether this ArtPath curve is closed inside the native Undo envelope.
     *
     * @param closed {@code true} to close the curve
     */
    default void setClosed(final boolean closed) {
        throw unavailable("ArtPath closed-state editing");
    }

    /**
     * Sets this ArtPath's line alignment inside the native Undo envelope.
     *
     * @param alignment new line alignment
     */
    @CubismEditor(from = "5.0.00")
    default void setLineAlignment(final ArtPathLineAlignment alignment) {
        throw unavailable("ArtPath line alignment editing");
    }

    /**
     * Sets this ArtPath's curve subdivision density ({@code divNum}) in {@code [1, 200]} inside
     * the native Undo envelope.
     *
     * @param divNum new curve subdivision density in {@code [1, 200]}
     */
    @CubismEditor(from = "5.0.00")
    default void setDivNum(final int divNum) {
        throw unavailable("ArtPath divNum editing");
    }

    /**
     * Replaces this ArtPath's clipping-mask ArtMesh list inside the native Undo envelope.
     *
     * @param maskIds ordered list of ArtMesh clipping-mask IDs
     */
    default void setClippingMaskIds(final List<ArtMeshId> maskIds) {
        throw unavailable("ArtPath clipping-mask editing");
    }

    /**
     * Sets whether this ArtPath's clipping mask is inverted inside the native Undo envelope.
     *
     * @param inverted {@code true} to invert the clipping mask
     */
    default void setInvertClippingMask(final boolean inverted) {
        throw unavailable("ArtPath inverted-clipping-mask editing");
    }

    /**
     * Sets this ArtPath's color composition (blend mode) inside the native Undo envelope.
     *
     * @param composition new color composition mode
     */
    default void setColorComposition(final ColorComposition composition) {
        throw unavailable("ArtPath color composition editing");
    }

    /**
     * Sets this ArtPath's multiply (base) color inside the native Undo envelope.
     *
     * @param color new multiply color
     */
    default void setMultiplyColor(final Color color) {
        throw unavailable("ArtPath multiply color editing");
    }

    /**
     * Sets this ArtPath's screen (effect) color inside the native Undo envelope.
     *
     * @param color new screen color
     */
    default void setScreenColor(final Color color) {
        throw unavailable("ArtPath screen color editing");
    }

    /**
     * Sets this ArtPath's user data string inside the native Undo envelope.
     *
     * @param userData new user data string (empty string clears user data)
     */
    default void setUserData(final String userData) {
        throw unavailable("ArtPath user data editing");
    }

    /**
     * Reparents this ArtPath under {@code parent} at {@code index} ({@code -1} appends)
     * inside the native Undo envelope.
     *
     * @param parent destination Part
     * @param index insertion index under {@code parent}, or {@code -1} to append
     */
    default void setParent(final Part parent, final int index) {
        throw unavailable("ArtPath part reparenting");
    }

    /**
     * Reparents this ArtPath under {@code parent} at {@code index} ({@code -1} appends)
     * inside the native Undo envelope.
     *
     * @param parent destination Deformer
     * @param index insertion index under {@code parent}, or {@code -1} to append
     */
    default void setParent(final Deformer parent, final int index) {
        throw unavailable("ArtPath deformer reparenting");
    }

    /**
     * Observes stored ordinary keyform writer prerequisites without probing setters or starting
     * a transaction.
     *
     * @return read-only observation of stored ordinary keyform writer prerequisites
     */
    default OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return OrdinaryKeyformWriteSupport.unknown();
    }

    /**
     * Reads detached stored ArtPath forms, bound parameter axes, grid rows, and morph keys
     * together without moving Editor sliders.
     *
     * @return detached stored authoring snapshot
     * @throws UnsupportedOperationException when exact-version stored authoring reads are unavailable
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathAuthoringSnapshot authoringSnapshot() {
        throw unavailable("ArtPath stored authoring snapshot");
    }

    /**
     * Locates one existing ordinary ArtPath keyform by its complete parameter-GUID tuple.
     * Coordinate order is irrelevant; omitted, duplicate, and undeclared keys are rejected.
     * No keys are created and no sliders are moved.
     *
     * @param coordinates every bound ordinary parameter's GUID and exact key value
     * @return generation-bound stored-form reference, not an evaluated shape
     * @throws IllegalArgumentException for invalid or ambiguous coordinates/layout
     * @throws java.util.NoSuchElementException when the existing tuple is missing
     * @throws UnsupportedOperationException when exact-version keyform access is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathKeyform ordinaryKeyform(final List<ArtPathAuthoringSnapshot.Coordinate> coordinates) {
        throw unavailable("ArtPath ordinary keyform");
    }

    /**
     * Writes sparse control points (positions, widths, opacities, colors, and corner flags),
     * draw order, and/or absolute ordinary opacity for a bounded batch of existing independent,
     * non-default ordinary ArtPath forms in one native Undo contribution.
     *
     * @param expected detached state read from this ArtPath before planning the edits
     * @param edits bounded list of sparse non-default ordinary keyform value edits
     * @throws IllegalStateException when the expected state or owning generation is stale
     * @throws IllegalArgumentException for invalid, duplicate, shared, or mismatched targets
     * @throws UnsupportedOperationException for default forms or unavailable verified authoring
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformValues(
            final ArtPathAuthoringSnapshot expected, final List<ArtPathKeyformValues> edits) {
        throw unavailable("ArtPath ordinary keyform values batch");
    }

    /**
     * Returns all active control-point-to-ArtMesh surface bindings on this ArtPath, ordered by
     * ascending control-point index.
     *
     * @return immutable list of control-point surface bindings
     */
    @CubismEditor(from = "5.0.00")
    default List<ArtPathPointBinding> pointBindings() {
        throw unavailable("ArtPath point bindings");
    }

    /**
     * Returns the ArtMesh surface binding for the control point at {@code pointIndex}, or empty
     * when that control point is unbound.
     *
     * @param pointIndex zero-based control-point index on this ArtPath
     * @return surface binding for the control point, or empty when unbound
     */
    @CubismEditor(from = "5.0.00")
    default Optional<ArtPathPointBinding> pointBinding(final int pointIndex) {
        throw unavailable("ArtPath point binding");
    }

    /**
     * Binds the control point at {@code pointIndex} to the given triangle surface location on
     * {@code targetArtMeshId} inside the native Editor Undo envelope.
     *
     * @param pointIndex zero-based control-point index on this ArtPath
     * @param targetArtMeshId target ArtMesh identifier in the active model
     * @param surfacePoint triangle vertex indices and finite barycentric weights on the target ArtMesh
     */
    @CubismEditor(from = "5.0.00")
    default void bindPointToArtMesh(
            final int pointIndex, final ArtMeshId targetArtMeshId, final TriangleSurfacePoint surfacePoint) {
        throw unavailable("ArtPath point binding editing");
    }

    /**
     * Removes any ArtMesh surface binding from the control point at {@code pointIndex} inside the
     * native Editor Undo envelope.
     *
     * @param pointIndex zero-based control-point index on this ArtPath
     */
    @CubismEditor(from = "5.0.00")
    default void unbindPoint(final int pointIndex) {
        throw unavailable("ArtPath point unbinding");
    }

    /**
     * Removes all ArtMesh surface bindings from this ArtPath inside the native Editor Undo
     * envelope.
     */
    @CubismEditor(from = "5.0.00")
    default void unbindAllPoints() {
        throw unavailable("ArtPath point unbinding");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
