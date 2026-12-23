package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.Optional;

/** One Cubism 5 ArtPath drawable object. */
@CubismEditor(from = "5.1.00")
public interface ArtPath {

    /**
     * Returns this ArtPath's stable identity within the model.
     *
     * @return stable ArtPath identity
     */
    ArtPathId id();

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

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
