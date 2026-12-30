package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.appearance.model.DeformerAppearance;
import java.util.List;
import java.util.Optional;

/** One Cubism deformer. */
@CubismEditor
public interface Deformer {
    /**
     * Read-only ordinary stored writer prerequisites; success does not promise a write will apply.
     *
     * @return the ordinary keyform write support
     */
    default OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return OrdinaryKeyformWriteSupport.unknown();
    }

    /**
     * Returns this Deformer's stable identity within the model.
     *
     * @return the ID
     */
    DeformerId id();

    /**
     * Returns this Deformer's Cubism palette UI projection.
     *
     * @return the UI
     */
    default DeformerAppearance ui() {
        return DeformerAppearance.unavailable();
    }

    /**
     * Returns this Deformer's position within its owner's child list.
     *
     * @return the index
     */
    default int index() {
        throw unavailable("Deformer index");
    }

    /**
     * Returns the parent Part identity, or empty when this Deformer is not under a Part.
     *
     * @return an optional parent part ID
     */
    default Optional<PartId> parentPartId() {
        throw unavailable("Deformer parent Part");
    }

    /**
     * Returns the parent Deformer identity, or empty when this Deformer is at the model root.
     *
     * @return an optional parent deformer ID
     */
    default Optional<DeformerId> parentDeformerId() {
        throw unavailable("Deformer parent Deformer");
    }

    /**
     * Returns the identities of the parameters bound to this Deformer.
     *
     * @return the parameter IDs
     */
    default List<ParameterId> parameterIds() {
        throw unavailable("Deformer parameters");
    }

    /**
     * Editor display name, or the ID text when no authoring name is available.
     *
     * @return the name
     */
    default String name() {
        throw unavailable("Deformer name");
    }

    /**
     * Renames this Deformer (Inspector {@code name} entry) inside the native Undo
     * envelope, then refreshes the Part and Deformer palettes.
     *
     * @param name the name
     */
    default void setName(final String name) {
        throw unavailable("Deformer name editing");
    }

    /**
     * Renames this Deformer's Cubism ID (Inspector {@code id} entry) mirroring the
     * Inspector sequence (id rules, undo envelope, model instance refresh, verify,
     * palette refresh).
     *
     * @param id the ID
     */
    default void setId(final DeformerId id) {
        throw unavailable("Deformer ID editing");
    }

    /**
     * Moves this Deformer under a Part parent at {@code index} (negative = append).
     *
     * <p>The native Cubism Part tree owns the detach/attach semantics and Undo/Redo.</p>
     *
     * @throws IllegalArgumentException when {@code parent} is this Deformer or one of its descendants
     * @param parent the parent
     * @param index the index
     */
    default void setParent(Part parent, int index) {
        throw unavailable("Deformer reparenting");
    }

    /**
     * Moves this Deformer under another Deformer through the native target-deformer relation.
     *
     * <p>This is the canonical reparent entry; {@link #setTargetDeformer} is the
     * Inspector-shaped alias of {@code setParent(deformer, -1)}.</p>
     *
     * @throws IllegalArgumentException when {@code parent} is this Deformer or one of its descendants
     * @param parent the parent
     * @param index the index
     */
    default void setParent(Deformer parent, int index) {
        throw unavailable("Deformer reparenting");
    }

    /**
     * Reparents this Deformer to another Deformer (Inspector {@code targetDeformer}
     * entry, "所属变形器"). An empty value detaches it to the model root. The host's
     * undo-aware {@code changeTargetDeformer} is used, so nested Undo entries are
     * preserved; self-assignment, no-ops and descendant targets fail closed.
     *
     * <p>Alias of {@link #setParent(Deformer, int)} (empty = model root detach).</p>
     *
     * @param target the target
     */
    default void setTargetDeformer(final Optional<DeformerId> target) {
        throw unavailable("Deformer target-deformer editing");
    }
    /**
     * Returns this Deformer's own visibility flag.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean visible() {
        throw unavailable("Deformer visibility");
    }

    /**
     * Writes this Deformer's visibility flag through the Editor authoring path.
     *
     * @param visible the visible
     */
    default void setVisible(final boolean visible) {
        throw unavailable("Deformer visibility editing");
    }

    /**
     * Returns this Deformer's own lock flag.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean locked() {
        throw unavailable("Deformer lock state");
    }

    /**
     * Writes this Deformer's lock flag through the Editor authoring path.
     *
     * @param locked the locked
     */
    default void setLocked(final boolean locked) {
        throw unavailable("Deformer lock editing");
    }

    /**
     * Returns whether this Deformer is effectively visible, including ancestor state.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean visibleInHierarchy() {
        throw unavailable("Deformer effective visibility");
    }

    /**
     * Returns whether this Deformer is effectively locked, including ancestor state.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean lockedInHierarchy() {
        throw unavailable("Deformer effective lock state");
    }

    /**
     * Returns this Deformer's opacity in {@code [0,1]}.
     *
     * @return the opacity
     */
    default float getOpacity() {
        throw unavailable("Deformer opacity");
    }

    /**
     * Writes this Deformer's opacity through the Editor authoring path.
     *
     * @param opacity the opacity
     */
    default void setOpacity(final float opacity) {
        throw unavailable("Deformer opacity editing");
    }

    /**
     * Returns this Deformer's multiply (blend) color, channels in {@code [0,1]}.
     *
     * @return the multiply color
     */
    default Color multiplyColor() {
        throw unavailable("Deformer multiply color");
    }

    /**
     * Returns this Deformer's screen (additive) color, channels in {@code [0,1]}.
     *
     * @return the screen color
     */
    default Color screenColor() {
        throw unavailable("Deformer screen color");
    }

    /**
     * Writes the Deformer multiply color (Inspector {@code multiplyColor} entry)
     * inside the native Undo envelope. Requires a Cubism 4.2+ target version
     * (CUB3-3264 gate); channels must be within {@code [0,1]}.
     *
     * @param color the color
     */
    default void setMultiplyColor(final Color color) {
        throw unavailable("Deformer multiply-color editing");
    }

    /**
     * Writes the Deformer screen color (Inspector {@code screenColor} entry) inside
     * the native Undo envelope. Requires a Cubism 4.2+ target version (CUB3-3265
     * gate); channels must be within {@code [0,1]}.
     *
     * @param color the color
     */
    default void setScreenColor(final Color color) {
        throw unavailable("Deformer screen-color editing");
    }

    /**
     * Returns the Core index of the parent Part, or a negative value when there is none.
     *
     * @return the parent part index
     */
    default int parentPartIndex() {
        throw unavailable("Deformer parent Part");
    }

    /**
     * Returns the Core index of the parent Deformer, or a negative value when there is none.
     *
     * @return the parent deformer index
     */
    int parentDeformerIndex();

    /**
     * Returns the Core parameter indexes bound to this Deformer.
     *
     * @return the parameters
     */
    IntSequence parameters();

    /**
     * Returns this Deformer's generation-bound Editor authoring bindings: keyform
     * grid bindings ({@link ParameterBindingFamily#KEYFORM_GRID}) followed by
     * morph-target bindings ({@link ParameterBindingFamily#BLEND_SHAPE}), in
     * stable host order. Use {@link #getNormalParameterBindings()},
     * {@link #getMorphParameterBindings()} and {@link #getCombinedParameterBindings()}
     * to select one family.
     *
     * @return the get parameter bindings
     */
    default List<ParameterBinding> getParameterBindings() {
        throw unavailable("Deformer parameter binding projection");
    }

    /**
     * Returns this Deformer's morph-target (BLEND_SHAPE) bindings only.
     *
     * @return the get morph parameter bindings
     */
    default List<ParameterBinding> getMorphParameterBindings() {
        return getParameterBindings().stream()
                .filter(binding -> binding.family() == ParameterBindingFamily.BLEND_SHAPE)
                .toList();
    }

    /**
     * Returns this Deformer's normal bindings: keyform-grid bindings whose
     * parameter is neither a morph target nor Combined in the Editor. Requires
     * parameter-combined knowledge, so implementations that only project
     * bindings throw {@link UnsupportedOperationException}.
     *
     * @return the get normal parameter bindings
     */
    default List<ParameterBinding> getNormalParameterBindings() {
        throw unavailable("Normal Deformer parameter binding projection");
    }

    /**
     * Returns this Deformer's keyform bindings whose parameter is Combined in the
     * Editor. Requires parameter-combined knowledge, so implementations that
     * only project bindings throw {@link UnsupportedOperationException}.
     *
     * @return the get combined parameter bindings
     */
    default List<ParameterBinding> getCombinedParameterBindings() {
        throw unavailable("Combined Deformer parameter binding projection");
    }

    /**
     * Returns whether this Deformer currently has an available stored original shape, matching
     * Cubism's native {@code ACDeformerOriginalShape.isAvailable()} check (Cubism 5.2.00+).
     *
     * @return {@code true} if an available original shape is stored, otherwise {@code false}
     */
    @CubismEditor(from = "5.2.00")
    default boolean hasOriginalShape() {
        throw unavailable("Deformer original shape inspection");
    }

    /**
     * Returns an immutable read-only snapshot of this Deformer's stored original shape, or
     * {@link Optional#empty()} when no original shape record is attached (Cubism 5.2.00+).
     *
     * @return optional immutable original-shape snapshot
     */
    @CubismEditor(from = "5.2.00")
    default Optional<DeformerOriginalShape> originalShape() {
        throw unavailable("Deformer original shape inspection");
    }

    /**
     * Updates the auto-refresh availability flag on this Deformer's stored original shape inside
     * one native Undo entry without mutating editor selection state (Cubism 5.2.00+).
     *
     * @param autoRefreshAvailable {@code true} to enable auto-refresh, {@code false} to disable it
     * @throws IllegalStateException when no available original shape is stored on this Deformer
     */
    @CubismEditor(from = "5.2.00")
    default void setOriginalShapeAutoRefresh(final boolean autoRefreshAvailable) {
        throw unavailable("Deformer original shape auto-refresh editing");
    }

    /**
     * Locks (disables) auto-refresh on this Deformer's stored original shape via Cubism's native
     * {@code lockAutoRefresh()} inside one native Undo entry without mutating editor selection
     * state (Cubism 5.2.00+).
     *
     * @throws IllegalStateException when no available original shape is stored on this Deformer
     */
    @CubismEditor(from = "5.2.00")
    default void lockOriginalShapeAutoRefresh() {
        throw unavailable("Deformer original shape auto-refresh locking");
    }

    /**
     * Restores this Deformer to its stored original shape inside one native Undo entry
     * without mutating editor selection state (Cubism 5.2.00+).
     *
     * @throws IllegalStateException when no original shape is stored on this Deformer
     */
    @CubismEditor(from = "5.2.00")
    default void restoreOriginalShape() {
        throw unavailable("Deformer original shape restore");
    }

    /**
     * Updates or creates this Deformer's stored original shape from its current evaluated
     * form inside one native Undo entry without mutating editor selection state (Cubism 5.2.00+).
     */
    @CubismEditor(from = "5.2.00")
    default void updateOriginalShape() {
        throw unavailable("Deformer original shape update");
    }

    /**
     * Deletes this Deformer's stored original shape inside one native Undo entry without
     * mutating editor selection state (Cubism 5.2.00+).
     */
    @CubismEditor(from = "5.2.00")
    default void deleteOriginalShape() {
        throw unavailable("Deformer original shape deletion");
    }

    /**
     * Reflects this Deformer's deformation and bound parameter keyforms onto its direct child
     * objects, reparents those children to this Deformer's parent, and deletes this Deformer
     * inside one native Undo entry without mutating editor selection state (Cubism 5.0.00+).
     *
     * @return immutable summary of the deleted deformer, affected child objects, and reflected
     *     parameters
     * @throws IllegalStateException when this Deformer is locked in hierarchy or an uncommitted
     *     active edit blocks authoring
     * @throws java.util.NoSuchElementException when this Deformer is no longer present in the model
     */
    @CubismEditor(from = "5.0.00")
    default DeformerDeleteAndReflectResult deleteAndReflectToChildren() {
        throw unavailable("Deformer delete and reflect to children");
    }

    /**
     * Transforms one point from this Deformer's local coordinate space into Cubism canvas/world
     * space using the host's native deformer transform chain, including any outer Warp or
     * Rotation Deformer ancestors.
     *
     * @param localPoint finite point in this Deformer's local coordinate space
     * @return corresponding finite point in Cubism canvas/world space
     * @throws IllegalArgumentException when {@code localPoint} is null
     * @throws UnsupportedOperationException when the backend does not expose native canvas transforms
     */
    @CubismEditor(from = "5.0.00")
    default Point2 transformLocalToCanvas(final Point2 localPoint) {
        java.util.Objects.requireNonNull(localPoint, "localPoint");
        throw unavailable("Deformer local-to-canvas transform");
    }

    /**
     * Transforms one point from Cubism canvas/world space into this Deformer's local coordinate
     * space using the host's native inverse deformer transform chain, including any outer Warp or
     * Rotation Deformer ancestors.
     *
     * @param canvasPoint finite point in Cubism canvas/world space
     * @return corresponding finite point in this Deformer's local coordinate space
     * @throws IllegalArgumentException when {@code canvasPoint} is null
     * @throws UnsupportedOperationException when the backend does not expose native canvas transforms
     */
    @CubismEditor(from = "5.0.00")
    default Point2 transformCanvasToLocal(final Point2 canvasPoint) {
        java.util.Objects.requireNonNull(canvasPoint, "canvasPoint");
        throw unavailable("Deformer canvas-to-local transform");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
