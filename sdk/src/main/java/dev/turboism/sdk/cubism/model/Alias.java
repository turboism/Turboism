package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.Optional;

/** One Cubism 5.3+ Model Alias ({@code CAliasSource}) object. */
@CubismEditor(from = "5.3.00")
public interface Alias {

    /**
     * Returns this Alias's stable identity within the model.
     *
     * @return stable Alias identity
     */
    AliasId id();

    /**
     * Stable Alias GUID (distinct from {@link #id()}); unavailable until the host access implements it.
     *
     * @return the guid
     */
    default String guid() {
        throw unavailable("Alias guid");
    }

    /**
     * Returns this Alias's position within the model's Alias list.
     *
     * @return zero-based Alias list index
     */
    default int index() {
        throw unavailable("Alias index");
    }

    /**
     * Returns the Editor display name, or the ID text when no authoring name is available.
     *
     * @return Alias display name
     */
    default String name() {
        return id().value();
    }

    /**
     * Renames this Alias inside the native Undo envelope.
     *
     * @param name new non-empty display name
     */
    default void setName(final String name) {
        throw unavailable("Alias name editing");
    }

    /**
     * Renames this Alias's Cubism ID inside the native Undo envelope.
     *
     * @param id new Alias identifier
     */
    default void setId(final AliasId id) {
        throw unavailable("Alias ID editing");
    }

    /**
     * Returns the containing Part identity, or empty when attached to the root part.
     *
     * @return containing Part ID, or empty when directly under the root part
     */
    default Optional<PartId> parentPartId() {
        throw unavailable("Alias parent part");
    }

    /**
     * Reparents this Alias under {@code parent} at {@code index} ({@code -1} appends)
     * inside the native Undo envelope.
     *
     * @param parent destination Part (or {@code null} for model root)
     * @param index insertion index under {@code parent}, or {@code -1} to append
     */
    default void setParent(final Part parent, final int index) {
        throw unavailable("Alias reparenting");
    }

    /**
     * Returns the native GUID of the referenced source object, or empty when unset.
     *
     * @return referenced object GUID, or empty when unset
     */
    default Optional<String> referenceObjectGuid() {
        throw unavailable("Alias reference object GUID");
    }

    /**
     * Returns the resolved model-object reference targeted by this Alias, or empty when unresolved.
     *
     * @return resolved referenced model object, or empty when unset or unresolved
     */
    default Optional<ModelObjectReference> referenceObject() {
        throw unavailable("Alias reference object");
    }

    /**
     * Retargets this Alias to {@code target} inside the native Undo envelope after verifying
     * that the new reference does not introduce a circular dependency.
     *
     * @param target referenced Part, ArtMesh, Deformer, or Alias
     * @throws IllegalArgumentException when {@code target} is invalid, missing, or would form a cycle
     */
    default void setReferenceObject(final ModelObjectReference target) {
        throw unavailable("Alias reference-object editing");
    }

    /**
     * Returns whether this Alias currently participates in a circular reference ({@code CAliasSource#getCirculated}).
     *
     * @return {@code true} when a circular reference is detected
     */
    default boolean circulated() {
        throw unavailable("Alias circular-reference status");
    }

    /**
     * Returns whether this Alias is locally visible in the Editor palette.
     *
     * @return {@code true} when locally visible
     */
    default boolean visible() {
        throw unavailable("Alias visibility");
    }

    /**
     * Sets local palette visibility inside the native Undo envelope.
     *
     * @param visible {@code true} to mark the Alias visible
     */
    default void setVisible(final boolean visible) {
        throw unavailable("Alias visibility editing");
    }

    /**
     * Returns whether this Alias is locally locked in the Editor palette.
     *
     * @return {@code true} when locally locked
     */
    default boolean locked() {
        throw unavailable("Alias lock state");
    }

    /**
     * Sets local palette lock state inside the native Undo envelope.
     *
     * @param locked {@code true} to mark the Alias locked
     */
    default void setLocked(final boolean locked) {
        throw unavailable("Alias lock-state editing");
    }

    /**
     * Returns whether this Alias is effectively visible considering its ancestor hierarchy.
     *
     * @return {@code true} when visible in the effective hierarchy
     */
    default boolean visibleInHierarchy() {
        throw unavailable("Alias effective visibility");
    }

    /**
     * Returns whether this Alias is effectively locked considering its ancestor hierarchy.
     *
     * @return {@code true} when locked in the effective hierarchy
     */
    default boolean lockedInHierarchy() {
        throw unavailable("Alias effective lock state");
    }

    /**
     * Returns this Alias's opacity in {@code [0, 1]}.
     *
     * @return current opacity value
     */
    default float getOpacity() {
        throw unavailable("Alias opacity");
    }

    /**
     * Sets this Alias's opacity in {@code [0, 1]} inside the native Undo envelope.
     *
     * @param opacity new opacity in {@code [0, 1]}
     */
    default void setOpacity(final float opacity) {
        throw unavailable("Alias opacity editing");
    }

    /**
     * Returns this Alias's current draw order.
     *
     * @return current draw order
     */
    default int drawOrder() {
        throw unavailable("Alias draw order");
    }

    /**
     * Sets this Alias's draw order inside the native Undo envelope.
     *
     * @param drawOrder new draw order value in {@code [0, 1000]}
     */
    default void setDrawOrder(final int drawOrder) {
        throw unavailable("Alias draw-order editing");
    }

    /**
     * Returns whether this Alias renders through an offscreen buffer.
     *
     * @return {@code true} when offscreen rendering is enabled
     */
    default boolean useOffscreen() {
        throw unavailable("Alias offscreen rendering");
    }

    /**
     * Writes whether this Alias renders through an offscreen buffer inside the native Undo envelope.
     *
     * @param value {@code true} to enable offscreen rendering
     */
    default void setUseOffscreen(final boolean value) {
        throw unavailable("Alias offscreen-rendering editing");
    }

    /**
     * Returns whether this Alias's clipping mask is inverted.
     *
     * @return {@code true} when the clipping mask is inverted
     */
    default boolean invertClippingMask() {
        throw unavailable("Alias inverted clipping mask");
    }

    /**
     * Writes whether this Alias's clipping mask is inverted inside the native Undo envelope.
     *
     * @param value {@code true} to invert the clipping mask
     */
    default void setInvertClippingMask(final boolean value) {
        throw unavailable("Alias inverted-clipping-mask editing");
    }

    /**
     * Returns the ArtMesh IDs this Alias clips, in stable host order.
     *
     * @return immutable list of clipping-mask ArtMesh IDs
     */
    default List<ArtMeshId> maskIds() {
        throw unavailable("Alias clipping masks");
    }

    /**
     * Replaces this Alias's clipping-mask ArtMesh list inside the native Undo envelope.
     *
     * @param ids ordered list of ArtMesh clipping-mask IDs
     */
    default void setMaskIds(final List<ArtMeshId> ids) {
        throw unavailable("Alias clipping-mask editing");
    }

    /**
     * Returns this Alias's blend mode derived from its color composition.
     *
     * @return the blend mode
     */
    default BlendMode blendMode() {
        throw unavailable("Alias blend mode");
    }

    /**
     * Returns this Alias's color-composition mode, or {@link ColorComposition#UNKNOWN} when unavailable.
     *
     * @return the color composition
     */
    default ColorComposition colorComposition() {
        return ColorComposition.UNKNOWN;
    }

    /**
     * Writes this Alias's color-composition mode inside the native Undo envelope.
     *
     * @param composition the color composition
     */
    default void setColorComposition(final ColorComposition composition) {
        throw unavailable("Alias color-composition editing");
    }

    /**
     * Returns this Alias's alpha-composition mode, or {@link AlphaComposition#UNKNOWN} when unavailable.
     *
     * @return the alpha composition
     */
    default AlphaComposition alphaComposition() {
        return AlphaComposition.UNKNOWN;
    }

    /**
     * Writes this Alias's alpha-composition mode inside the native Undo envelope.
     *
     * @param composition the alpha composition
     */
    default void setAlphaComposition(final AlphaComposition composition) {
        throw unavailable("Alias alpha-composition editing");
    }

    /**
     * Returns this Alias's multiply color, channels in {@code [0, 1]}.
     *
     * @return the multiply color
     */
    default Color multiplyColor() {
        throw unavailable("Alias multiply color");
    }

    /**
     * Writes this Alias's multiply color inside the native Undo envelope.
     *
     * @param color the multiply color
     */
    default void setMultiplyColor(final Color color) {
        throw unavailable("Alias multiply-color editing");
    }

    /**
     * Returns this Alias's screen color, channels in {@code [0, 1]}.
     *
     * @return the screen color
     */
    default Color screenColor() {
        throw unavailable("Alias screen color");
    }

    /**
     * Writes this Alias's screen color inside the native Undo envelope.
     *
     * @param color the screen color
     */
    default void setScreenColor(final Color color) {
        throw unavailable("Alias screen-color editing");
    }

    /**
     * Returns this Alias's generation-bound Editor authoring parameter bindings in stable host order.
     *
     * @return immutable list of parameter bindings targeting this Alias
     */
    default List<ParameterBinding> getParameterBindings() {
        throw unavailable("Alias parameter binding projection");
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
     * Reads detached stored Alias forms, bound parameter axes, grid rows, and morph keys
     * together without moving Editor sliders.
     *
     * @return detached stored authoring snapshot
     * @throws UnsupportedOperationException when exact-version stored authoring reads are unavailable
     */
    default AliasAuthoringSnapshot authoringSnapshot() {
        throw unavailable("Alias stored authoring snapshot");
    }

    /**
     * Locates one existing ordinary Alias keyform by its complete parameter-GUID tuple.
     *
     * @param coordinates every bound ordinary parameter's GUID and exact key value
     * @return generation-bound stored-form reference, not an evaluated shape
     * @throws IllegalArgumentException for invalid or ambiguous coordinates/layout
     * @throws java.util.NoSuchElementException when the existing tuple is missing
     * @throws UnsupportedOperationException when exact-version keyform access is unavailable
     */
    default AliasKeyform ordinaryKeyform(final List<AliasAuthoringSnapshot.Coordinate> coordinates) {
        throw unavailable("Alias ordinary keyform");
    }

    /**
     * Writes sparse opacity, draw order, multiply color, and/or screen color for a bounded batch
     * of existing independent, non-default ordinary Alias forms in one native Undo contribution.
     *
     * @param expected detached state read from this Alias before planning the edits
     * @param edits bounded list of sparse non-default ordinary keyform value edits
     * @throws IllegalStateException when the expected state or owning generation is stale
     * @throws IllegalArgumentException for invalid, duplicate, shared, or mismatched targets
     * @throws UnsupportedOperationException for default forms or unavailable verified authoring
     */
    default void setOrdinaryKeyformValues(final AliasAuthoringSnapshot expected, final List<AliasKeyformValues> edits) {
        throw unavailable("Alias ordinary keyform values batch");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
